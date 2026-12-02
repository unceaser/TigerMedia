package com.tplayer.app

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class Track(
    val id: Int,
    val type: String,
    val title: String?,
    val lang: String?,
    val codec: String?,
    val selected: Boolean,
    val albumArt: Boolean,
)

/** The mpv engine plus the playlist. All state is observable from Compose. */
object Player : MPVLib.EventObserver {
    private const val TAG = "TPlayer"

    var active by mutableStateOf(false)
        private set
    var items by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    var title by mutableStateOf("")
        private set
    var paused by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var position by mutableDoubleStateOf(0.0)
        private set
    var duration by mutableDoubleStateOf(0.0)
        private set
    var buffered by mutableDoubleStateOf(0.0)
        private set
    var speed by mutableDoubleStateOf(1.0)
        private set
    var tracks by mutableStateOf<List<Track>>(emptyList())
        private set
    var failed by mutableStateOf(false)

    var videoWidth by mutableIntStateOf(0)
        private set
    var videoHeight by mutableIntStateOf(0)
        private set
    var boosted by mutableStateOf(false)
        private set

    /** A real video stream (cover art of an audio file does not count). */
    val hasVideo: Boolean get() = tracks.any { it.type == "video" && !it.albumArt }

    /** Something to look at: a video or the cover art of an audio file. */
    val hasPicture: Boolean get() = tracks.any { it.type == "video" }

    /** Called on the main thread whenever title, pause state or activity changes (notification). */
    var onChange: (() -> Unit)? = null
    val isLive: Boolean get() = active && !loading && duration <= 0.0 && tracks.isNotEmpty()

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var mpv: MPVLib? = null
    private var resolveJob: Job? = null
    private var fileLoaded = false
    private var surfaceAttached = false
    private var pendingLoad: String? = null
    const val BROWSER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Mobile Safari/537.36"

    private var backgrounded = false
    private var stallStarted = 0L
    private var lastStallRecovery = 0L
    private var artworkJob: Job? = null

    /** Track name and performer from the file's tags, and a picture for the lock screen. */
    var artist by mutableStateOf("")
        private set
    var artwork by mutableStateOf<Bitmap?>(null)
        private set

    private var isTv = false

    fun init(context: Context) {
        app = context.applicationContext
        main.postDelayed(statsLogger, 3000)
        val uiMode = app.getSystemService(Context.UI_MODE_SERVICE) as android.app.UiModeManager
        isTv = uiMode.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    }

    // ------------------------------------------------------------ engine

    private fun engine(): MPVLib {
        mpv?.let { return it }
        val engineStarted = System.currentTimeMillis()
        val fonts = installFonts()
        configureFontCache(fonts)
        val m = MPVLib.create(app) ?: error("mpv could not be created")
        val options = mutableListOf(
            "config" to "no",
            // Mobile graphics chips cannot keep up with mpv's desktop-quality defaults
            // (16-bit intermediate buffers, dithering, high-quality scaling): use the fast path.
            "profile" to "fast",
            "vd-lavc-film-grain" to "cpu",
            "hwdec-codecs" to "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1",
            "vo" to "gpu",
            "gpu-context" to "android",
            "opengl-es" to "yes",
            "force-window" to "no",
            "hwdec" to hwdecValue(),
            "ao" to "audiotrack,opensles",
            "idle" to "yes",
            "keep-open" to "yes",
            "osd-level" to "0",
            "input-default-bindings" to "no",
            // Cover art embedded in (or lying next to) an audio file is shown as the picture.
            "audio-display" to "embedded-first",
            "loop-file" to if (Prefs.loop.value) "inf" else "no",
            "sub-auto" to "fuzzy",
            "sub-font" to "Montserrat",
            "sub-fonts-dir" to fonts.absolutePath,
            // Size and place subtitles relative to the picture, not the (possibly portrait) screen.
            "sub-scale-with-window" to "no",
            "sub-use-margins" to "no",
            "cache" to "yes",
            "demuxer-max-bytes" to "64MiB",
            "demuxer-max-back-bytes" to "32MiB",
            // Some servers throttle or refuse unknown players: introduce ourselves as a browser.
            "user-agent" to BROWSER_AGENT,
            // Start network streams after a short look at the data instead of analysing several
            // seconds of it first (each extra second can mean another segment download).
            "demuxer-lavf-analyzeduration" to "1",
            "demuxer-lavf-probesize" to "1000000",
            "demuxer-readahead-secs" to "20",
            // When the picture cannot keep up (double speed, weak chip) frames are skipped
            // already in the decoder instead of piling up into stutter.
            "framedrop" to "decoder+vo",
            // Network trouble: give up on a dead connection sooner (a broken stream is reloaded
            // by recoverStream), and after a stall wait for a little buffer before resuming.
            // ffmpeg's own "reconnect" options are deliberately not used: with segmented
            // streams they add seconds of waiting after every segment.
            "network-timeout" to "20",
            // One second of buffer is enough to resume: network files come through the parallel
            // proxy, which fills the buffer faster than it plays.
            "cache-pause-wait" to "1",
        )
        // Certificate bundle shipped with yt-dlp's Python (available after its first start).
        val certs = File(app.noBackupFilesDir, "youtubedl-android/packages/python/usr/etc/tls/cert.pem")
        if (certs.isFile) {
            options += "tls-verify" to "yes"
            options += "tls-ca-file" to certs.absolutePath
        }
        options += debugOptions
        if (Prefs.debugLog) {
            app.getExternalFilesDir(null)?.let { dir -> options += "log-file" to File(dir, "mpv.log").absolutePath }
        }
        options.forEach { (name, value) -> m.setOptionString(name, value) }
        m.init()

        m.addObserver(this)
        // mpv gives up on a network stream after repeated read errors and then never reads it
        // again (the picture freezes while the other stream plays on). That moment is only
        // visible in its log, so the log is watched for it.
        m.addLogObserver(object : MPVLib.LogObserver {
            override fun logMessage(prefix: String, level: Int, text: String) {
                when {
                    "treating it as fatal error" in text -> main.post { recoverStream() }
                    // Without a connection mpv takes the last downloaded part for the end of
                    // the file and then spins trying to show a "last frame" it cannot load.
                    "seeking to last frame" in text -> main.post {
                        if (duration > 0.0 && buffered < duration - 10) recoverStream()
                    }
                }
            }
        })
        m.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        m.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        m.observeProperty("demuxer-cache-time", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        m.observeProperty("speed", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        m.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        m.observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        m.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        // Not "track-list": it changes on every frame (bitrate fields), which would flood the UI
        // thread. The selected tracks only change on these three properties.
        m.observeProperty("vid", MPVLib.MpvFormat.MPV_FORMAT_STRING)
        m.observeProperty("aid", MPVLib.MpvFormat.MPV_FORMAT_STRING)
        m.observeProperty("sid", MPVLib.MpvFormat.MPV_FORMAT_STRING)
        mpv = m
        Diag.log(app, "player: engine created in ${System.currentTimeMillis() - engineStarted} ms")
        return m
    }

    /**
     * Without a configuration, the subtitle renderer scans every system font on each start
     * (most of a second on a phone) because it has nowhere to keep the result. This gives
     * it a cache folder, so the scan happens once.
     */
    private fun configureFontCache(fonts: File) {
        runCatching {
            val cache = File(app.cacheDir, "fontconfig").apply { mkdirs() }
            val config = File(app.filesDir, "fonts.conf")
            val text = """
                <?xml version="1.0"?>
                <!DOCTYPE fontconfig SYSTEM "fonts.dtd">
                <fontconfig>
                  <dir>/system/fonts</dir>
                  <dir>/product/fonts</dir>
                  <dir>${fonts.absolutePath}</dir>
                  <cachedir>${cache.absolutePath}</cachedir>
                </fontconfig>
            """.trimIndent()
            if (!config.isFile || config.readText() != text) config.writeText(text)
            android.system.Os.setenv("FONTCONFIG_FILE", config.absolutePath, true)
        }
    }

    /** Subtitle fonts live in assets; libass needs them as real files. */
    private fun installFonts(): File {
        val dir = File(app.filesDir, "fonts")
        dir.mkdirs()
        runCatching {
            app.assets.list("fonts")?.forEach { name ->
                val target = File(dir, name)
                if (!target.exists()) {
                    app.assets.open("fonts/$name").use { input -> target.outputStream().use(input::copyTo) }
                }
            }
        }
        return dir
    }

    // TV chips are slow at copying decoded frames, so a TV tries zero-copy decoding first
    // and falls back to the copying mode that phones use.
    // Zero-copy decoding first (copying every decoded frame is what makes fast playback and weak
    // chips stutter), with the copying mode as a fallback where zero-copy is not available.
    // On TV chips zero-copy decoding is tried first (copying frames is too slow there);
    // phones keep the copying mode, which has proven reliable on them.
    private fun hwdecValue() = when {
        !Prefs.hwdec -> "no"
        else -> debugHwdec ?: "mediacodec,mediacodec-copy"
    }

    /** Debug builds: the test script can force a decoder mode (null = normal choice) and extra options. */
    var debugHwdec: String? = null
    var debugOptions: List<Pair<String, String>> = emptyList()
    var debugNoProxy = false

    fun applyHwdec() {
        mpv?.setPropertyString("hwdec", hwdecValue())
    }

    /** Playback health, written to logcat every few seconds while something plays (tag TPlayerStats). */
    private val statsLogger = object : Runnable {
        override fun run() {
            val m = mpv
            if (m != null && active && !paused) {
                Log.i(
                    "TPlayerStats",
                    "t=${position.toInt()} speed=$speed hwdec=${m.getPropertyString("hwdec-current")} " +
                        "codec=${m.getPropertyString("video-codec")?.substringBefore(' ')} " +
                        "size=${m.getPropertyInt("width")}x${m.getPropertyInt("height")} " +
                        "fps=${m.getPropertyDouble("container-fps")?.let { "%.1f".format(it) }} " +
                        "vo_fps=${m.getPropertyDouble("estimated-display-fps")?.let { "%.1f".format(it) }} " +
                        "drop_dec=${m.getPropertyInt("decoder-frame-drop-count")} drop_vo=${m.getPropertyInt("frame-drop-count")} " +
                        "avsync=${m.getPropertyDouble("avsync")?.let { "%.3f".format(it) }} cache=${m.getPropertyDouble("demuxer-cache-duration")?.toInt()} " +
                        "delayed=${m.getPropertyInt("vo-delayed-frame-count")} mistimed=${m.getPropertyInt("mistimed-frame-count")}",
                )
            }
            main.postDelayed(this, 3000)
        }
    }

    fun applyLoop() {
        mpv?.setPropertyString("loop-file", if (Prefs.loop.value) "inf" else "no")
    }

    /** Temporary double speed while the screen is held down. */
    private var speedBeforeBoost = 1.0
    fun boost(enabled: Boolean) {
        val m = mpv ?: return
        if (enabled == boosted) return
        if (enabled) {
            speedBeforeBoost = speed
            m.setPropertyDouble("speed", 2.0)
        } else {
            m.setPropertyDouble("speed", speedBeforeBoost)
        }
        boosted = enabled
    }

    // ------------------------------------------------------------ audio focus

    private val audioManager by lazy { app.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            // A call or another player taking over pauses playback.
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    main.post { pause() }
                }
            }
            .build()
    }

    // ------------------------------------------------------------ video surface

    fun attachSurface(surface: Surface) {
        val m = engine()
        m.attachSurface(surface)
        m.setOptionString("force-window", "yes")
        m.setPropertyString("vo", "gpu")
        surfaceAttached = true
        backgrounded = false
        val waiting = pendingLoad
        pendingLoad = null
        if (waiting != null) {
            loadFile(waiting, pendingHeaders)
        } else if (active) {
            // The surface was recreated (app returned to the foreground): bring the picture back.
            m.setPropertyString("vid", "auto")
            refreshVideo()
        }
    }

    /**
     * Makes the decoder start over at the current position. Needed when the picture has to
     * come back without the user seeking: after the screen was off, after a network stall.
     */
    fun refreshVideo() {
        main.removeCallbacks(videoRefresh)
        main.postDelayed(videoRefresh, 250)
    }

    private val videoRefresh = Runnable {
        val m = mpv ?: return@Runnable
        if (!active || !surfaceAttached || !hasPicture) return@Runnable
        if (m.getPropertyString("vid") == "no") m.setPropertyString("vid", "auto")
        if (duration > 0.0) m.command(arrayOf("seek", "0", "relative", "exact"))
    }

    /** The app is visible again (unlocked, returned from another app). */
    fun onForeground() {
        if (active && surfaceAttached) refreshVideo()
    }

    /**
     * Keeps the picture clear of the comments/chat panel: the video is fitted into the part
     * of the screen the panel leaves free (right side in landscape, top part in portrait).
     */
    fun reserveForPanel(right: Double, bottom: Double) {
        val m = mpv ?: return
        m.setPropertyDouble("video-margin-ratio-right", right)
        m.setPropertyDouble("video-margin-ratio-bottom", bottom)
    }

    /** Lifts subtitles above the control panel while it is visible. */
    fun raiseSubtitles(raised: Boolean) {
        mpv?.setPropertyInt("sub-pos", if (raised) 80 else 100)
    }

    fun surfaceSize(width: Int, height: Int) {
        mpv?.setPropertyString("android-surface-size", "${width}x$height")
    }

    fun detachSurface() {
        val m = mpv ?: return
        if (!surfaceAttached) return
        surfaceAttached = false
        backgrounded = active
        // Playing on in the background: no point in decoding pictures nobody sees.
        if (active) m.setPropertyString("vid", "no")
        m.setPropertyString("vo", "null")
        m.setOptionString("force-window", "no")
        m.detachSurface()
    }

    // ------------------------------------------------------------ playlist

    fun play(list: List<MediaItem>, start: Int = 0) {
        if (list.isEmpty()) return
        items = list
        index = start.coerceIn(0, list.lastIndex)
        active = true
        audioManager.requestAudioFocus(focusRequest)
        if (Prefs.background.value) PlaybackService.start(app)
        load()
    }

    fun playIndex(i: Int) {
        if (i !in items.indices) return
        index = i
        load()
    }

    val hasNext: Boolean get() = index < items.lastIndex
    val hasPrevious: Boolean get() = index > 0

    fun next() = playIndex(index + 1)
    fun previous() = playIndex(index - 1)

    private var requestedAt = 0L
    private var firstFrameLogged = true
    private fun elapsed() = System.currentTimeMillis() - requestedAt

    private fun load() {
        val item = items[index]
        requestedAt = System.currentTimeMillis()
        firstFrameLogged = false
        wantPlaying = true
        Diag.log(app, "player: open requested (${if (item.isStream) "link" else "file"})")
        resolveJob?.cancel()
        Social.stop()
        title = item.title
        artist = ""
        artwork = null
        artworkJob?.cancel()
        if (!item.isStream) loadArtwork(item, null)
        position = 0.0
        duration = 0.0
        buffered = 0.0
        tracks = emptyList()
        ended = false
        failed = false
        loading = true

        if (!item.isStream) {
            loadFile(localSource(item))
            return
        }
        // Stop whatever is playing while the stream address is being looked up.
        engine().command(arrayOf("stop"))
        resolveJob = scope.launch {
            try {
                val resolved = Streams.resolve(app, item.source, Prefs.quality)
                resolved.title?.let { name ->
                    title = name
                    items = items.toMutableList().also { it[index] = item.copy(title = name) }
                }
                resolved.uploader?.let { artist = it }
                loadArtwork(item, resolved.thumbnail)
                loadFile(resolved.url, resolved.headers)
                Social.start(app, item.source, resolved)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "could not resolve ${item.source}", error)
                Diag.log(app, "link: could not be resolved: ${error.message?.lines()?.lastOrNull { it.isNotBlank() }}")
                // A web page that yt-dlp could not read will not play either: say so right away
                // instead of letting the player chew on the page for a minute.
                loading = false
                failed = true
            }
        }
    }

    /**
     * content:// URIs are handed to mpv as an open file descriptor. Library files are opened
     * by path when possible (so subtitles next to them are found) and through their
     * content:// address when the system does not allow path access (Android 10).
     */
    private fun loadArtwork(item: MediaItem, thumbnail: String?) {
        artworkJob = scope.launch {
            artwork = Artwork.load(app, item, thumbnail)
            onChange?.invoke()
        }
    }

    /**
     * For audio, the name shown is the track title and performer from the file's tags
     * ("Artist — Title"); the file name is only the fallback.
     */
    private fun readTags() {
        val m = mpv ?: return
        val item = items.getOrNull(index) ?: return
        if (item.isStream) return
        val count = m.getPropertyInt("track-list/count") ?: 0
        val realVideo = (0 until count).any {
            m.getPropertyString("track-list/$it/type") == "video" && m.getPropertyBoolean("track-list/$it/albumart") != true
        }
        if (realVideo) return
        val tagTitle = m.getPropertyString("metadata/by-key/title")?.trim().orEmpty()
        val tagArtist = m.getPropertyString("metadata/by-key/artist")?.trim().orEmpty()
        if (tagTitle.isEmpty()) return
        artist = tagArtist
        title = if (tagArtist.isEmpty()) tagTitle else "$tagArtist — $tagTitle"
        onChange?.invoke()
    }

    private fun localSource(item: MediaItem): String {
        val source = item.source
        val address = when {
            source.startsWith("content://") -> source
            source.startsWith("/") && !File(source).canRead() && item.uri != null -> item.uri
            else -> return source
        }
        return runCatching {
            val fd = app.contentResolver.openFileDescriptor(Uri.parse(address), "r")!!.detachFd()
            "fdclose://$fd"
        }.getOrDefault(source)
    }

    // ------------------------------------------------------------ recovery of broken streams

    private var currentTarget: String? = null
    private var recovering = false
    private var recoveryAttempts = 0
    private var resumeAt = 0.0

    /** Reloads the current link at the position where its connection died. */
    private fun recoverStream() {
        val item = items.getOrNull(index) ?: return
        if (!active || !item.isStream || recovering || currentTarget == null || duration <= 0.0) return
        recovering = true
        recoveryAttempts = 0
        ended = false
        loading = true
        // Where to continue: the place the user just jumped to, else where playback stood.
        resumeAt = when {
            System.currentTimeMillis() - wantedAt < 60_000 -> wantedPosition
            position < duration - 2 -> position
            else -> buffered
        }.coerceIn(0.0, (duration - 5).coerceAtLeast(0.0))
        Diag.log(app, "player: stream broke, reloading at ${resumeAt.toInt()} s")
        main.postDelayed(recoveryAttempt, 1500)
    }

    private val recoveryAttempt = Runnable {
        val m = mpv
        val target = currentTarget
        if (m == null || target == null || !active || !recovering) {
            recovering = false
            return@Runnable
        }
        recoveryAttempts++
        loading = true
        m.setPropertyString("start", resumeAt.toInt().toString())
        applyHeaders(m, currentHeaders)
        m.command(arrayOf("loadfile", target, "replace"))
    }

    private var currentHeaders: List<String> = emptyList()
    private var pendingHeaders: List<String> = emptyList()

    /**
     * The HTTP headers for the next file: the ones the site requires, or none. Each header is
     * appended on its own, because cookie and user-agent values may contain commas.
     */
    private fun applyHeaders(m: MPVLib, headers: List<String>) {
        var agent = BROWSER_AGENT
        val fields = mutableListOf<String>()
        for (header in headers) {
            if (header.startsWith("User-Agent:", ignoreCase = true)) {
                agent = header.substringAfter(':').trim()
            } else {
                fields += header
            }
        }
        // Set as one comma-separated list (adding items one by one with change-list does not
        // reach the network layer). A comma inside a value would split it, so it is written
        // URL-encoded, which is harmless in the URLs and cookies that end up here.
        m.setPropertyString("http-header-fields", fields.joinToString(",") { it.replace(",", "%2C") })
        m.setPropertyString("user-agent", agent)
        // Names only: cookie values are private.
        if (fields.isNotEmpty()) Diag.log(app, "player: request headers ${fields.map { it.substringBefore(':') }}")
    }

    private fun loadFile(target: String, headers: List<String> = emptyList()) {
        // Video output can only start once the surface exists; until then the load waits.
        // (Not while playing in the background: there the next track must start without one.)
        if (!surfaceAttached && !backgrounded) {
            pendingLoad = target
            pendingHeaders = headers
            return
        }
        // Plain network files (not HLS/DASH playlists, not joined streams) go through the
        // local proxy, which downloads them over several connections at once.
        var target = target
        var headers = headers
        val path = target.substringBefore('?').lowercase()
        if (!debugNoProxy && (target.startsWith("http://") || target.startsWith("https://")) && !target.startsWith("http://127.0.0.1") &&
            !path.endsWith(".m3u8") && !path.endsWith(".mpd") && !path.endsWith(".m3u")
        ) {
            runCatching { RangeProxy.wrap(target, headers) }.getOrNull()?.let {
                Diag.log(app, "player: reading through the parallel proxy")
                target = it
                headers = emptyList()
            }
        }
        currentTarget = target
        currentHeaders = headers
        recovering = false
        main.removeCallbacks(recoveryAttempt)
        val m = engine()
        m.setPropertyString("start", "none")
        applyHeaders(m, headers)
        Diag.log(app, "player: loadfile sent after ${elapsed()} ms")
        m.command(arrayOf("loadfile", target, "replace"))
        m.setPropertyBoolean("pause", false)
    }

    fun stop() {
        resolveJob?.cancel()
        Social.stop()
        pendingLoad = null
        backgrounded = false
        recovering = false
        currentTarget = null
        main.removeCallbacks(recoveryAttempt)
        mpv?.command(arrayOf("stop"))
        active = false
        loading = false
        boosted = false
        items = emptyList()
        tracks = emptyList()
        audioManager.abandonAudioFocusRequest(focusRequest)
        PlaybackService.stop(app)
        onChange?.invoke()
    }

    fun resume() {
        if (paused) togglePause()
    }

    // ------------------------------------------------------------ transport

    /** What the user wants: playing or paused (mpv also pauses on its own, e.g. at the end). */
    private var wantPlaying = true

    fun togglePause() {
        val m = mpv ?: return
        wantPlaying = paused || ended
        if (ended) {
            m.command(arrayOf("seek", "0", "absolute"))
            m.setPropertyBoolean("pause", false)
        } else {
            m.setPropertyBoolean("pause", !paused)
        }
    }

    fun pause() {
        wantPlaying = false
        mpv?.setPropertyBoolean("pause", true)
    }

    // The last position the user asked for (used when a broken stream is reloaded).
    private var wantedPosition = 0.0
    private var wantedAt = 0L

    fun seekTo(seconds: Double) {
        if (duration <= 0.0) return
        position = seconds.coerceIn(0.0, duration)
        wantedPosition = position
        wantedAt = System.currentTimeMillis()
        mpv?.command(arrayOf("seek", position.toString(), "absolute"))
    }

    fun seekBy(seconds: Int) {
        if (duration <= 0.0) return
        val from = if (System.currentTimeMillis() - wantedAt < 1500) wantedPosition else position
        wantedPosition = (from + seconds).coerceIn(0.0, duration)
        wantedAt = System.currentTimeMillis()
        mpv?.command(arrayOf("seek", seconds.toString(), "relative"))
    }

    fun changeSpeed(value: Double) {
        mpv?.setPropertyDouble("speed", value)
    }

    /** kind: "sid" (subtitles) or "aid" (audio); id null switches the track off. */
    fun selectTrack(kind: String, id: Int?) {
        mpv?.setPropertyString(kind, id?.toString() ?: "no")
    }

    // ------------------------------------------------------------ mpv events (mpv thread)

    private val trackProperties = setOf("vid", "aid", "sid")

    private fun scheduleTrackRefresh() {
        main.removeCallbacks(trackRefresh)
        main.postDelayed(trackRefresh, 50)
    }

    private val trackRefresh = Runnable { refreshTracks() }

    override fun eventProperty(property: String) {
        if (property in trackProperties) scheduleTrackRefresh()
    }

    override fun eventProperty(property: String, value: Long) = Unit

    // mpv reports the position and buffer on every frame (60 times a second for 60 fps video).
    // Passing each one on would redraw the interface just as often and cost a whole CPU core
    // on a phone; four updates a second are plenty for a clock and a seek bar.
    @Volatile private var lastPositionPost = 0L
    @Volatile private var lastCachePost = 0L

    override fun eventProperty(property: String, value: Double) {
        val now = android.os.SystemClock.uptimeMillis()
        when (property) {
            "time-pos" -> {
                if (now - lastPositionPost < 250 && kotlin.math.abs(value - position) < 1.5) return
                lastPositionPost = now
            }
            "demuxer-cache-time" -> {
                if (now - lastCachePost < 1000) return
                lastCachePost = now
            }
        }
        main.post {
            when (property) {
                "time-pos" -> position = value
                "duration" -> duration = value
                "demuxer-cache-time" -> buffered = value
                "speed" -> speed = value
            }
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        main.post {
            when (property) {
                "pause" -> {
                    paused = value
                    if (!value && active) audioManager.requestAudioFocus(focusRequest)
                    onChange?.invoke()
                }
                "paused-for-cache" -> {
                    buffering = value
                    val now = System.currentTimeMillis()
                    if (value) {
                        stallStarted = now
                    } else if (stallStarted > 0 && hasVideo && !loading &&
                        now - stallStarted > 1500 && now - lastStallRecovery > 15_000
                    ) {
                        // After a real network stall the picture can stay frozen while the sound
                        // goes on: restart the decoder at the current position.
                        lastStallRecovery = now
                        Diag.log(app, "player: refreshing the picture after a ${now - stallStarted} ms stall")
                        refreshVideo()
                    }
                }
                "eof-reached" -> {
                    // A link that "ends" long before its real end did not end: the connection
                    // was lost and mpv took the last downloaded part for the end of the file.
                    val cutShort = value && active && !recovering && duration > 0.0 && buffered < duration - 10 &&
                        items.getOrNull(index)?.isStream == true
                    if (value) {
                        Diag.log(app, "player: end reached at ${position.toInt()} s, buffered ${buffered.toInt()} of ${duration.toInt()} s, cut short=$cutShort")
                    }
                    when {
                        cutShort -> recoverStream()
                        value && active && hasNext && !recovering -> next()
                        else -> ended = value && !recovering
                    }
                }
            }
        }
    }

    override fun eventProperty(property: String, value: String) {
        if (property in trackProperties) scheduleTrackRefresh()
    }

    override fun event(eventId: Int) {
        main.post {
            when (eventId) {
                MPVLib.MpvEvent.MPV_EVENT_VIDEO_RECONFIG -> scheduleTrackRefresh()
                MPVLib.MpvEvent.MPV_EVENT_START_FILE -> {
                    fileLoaded = false
                    loading = true
                }
                MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                    fileLoaded = true
                    loading = false
                    if (recovering) {
                        recovering = false
                        mpv?.setPropertyString("start", "none")
                        // mpv paused itself when it thought the file had ended.
                        if (wantPlaying) mpv?.setPropertyBoolean("pause", false)
                        Diag.log(app, "player: stream reloaded after $recoveryAttempts attempt(s)")
                    }
                    refreshTracks()
                    readTags()
                    Diag.log(app, "player: stream opened after ${elapsed()} ms")
                }
                MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                    loading = false
                    if (!firstFrameLogged) {
                        firstFrameLogged = true
                        Diag.log(app, "player: playback started after ${elapsed()} ms")
                    }
                }
                MPVLib.MpvEvent.MPV_EVENT_END_FILE -> {
                    // A file that ends without ever having been loaded could not be opened.
                    if (!fileLoaded && active && recovering) {
                        // Still offline: keep trying for about a minute before giving up.
                        if (recoveryAttempts < 20) {
                            main.postDelayed(recoveryAttempt, 3000)
                        } else {
                            recovering = false
                            loading = false
                            failed = true
                        }
                    } else if (!fileLoaded && active && resolveJob?.isActive != true) {
                        loading = false
                        failed = true
                    }
                    fileLoaded = true
                }
            }
        }
    }

    private fun refreshTracks() {
        val m = mpv ?: return
        if (!active) return
        val count = m.getPropertyInt("track-list/count") ?: 0
        videoWidth = m.getPropertyInt("dwidth") ?: 0
        videoHeight = m.getPropertyInt("dheight") ?: 0
        onChange?.invoke()
        tracks = (0 until count).mapNotNull { i ->
            val type = m.getPropertyString("track-list/$i/type") ?: return@mapNotNull null
            Track(
                id = m.getPropertyInt("track-list/$i/id") ?: return@mapNotNull null,
                type = type,
                title = m.getPropertyString("track-list/$i/title"),
                lang = m.getPropertyString("track-list/$i/lang"),
                codec = m.getPropertyString("track-list/$i/codec"),
                selected = m.getPropertyBoolean("track-list/$i/selected") ?: false,
                albumArt = m.getPropertyBoolean("track-list/$i/albumart") ?: false,
            )
        }
    }
}
