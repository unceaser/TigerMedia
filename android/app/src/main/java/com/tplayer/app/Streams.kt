package com.tplayer.app

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

/** Timing notes for troubleshooting: logcat always, plus tplayer.log when the diagnostic log is on. */
object Diag {
    fun log(context: Context, message: String) {
        Log.i("TPlayerDiag", message)
        if (!Prefs.debugLog) return
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            val stamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
            File(dir, "tplayer.log").appendText("$stamp $message\n")
        }
    }
}

/** Turns a page link (YouTube, Twitch, …) into something mpv can play, using yt-dlp. */
object Streams {
    private const val TAG = "TPlayerStreams"
    private const val UPDATE_INTERVAL_MS = 24L * 60 * 60 * 1000

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mutex = Mutex()
    private var ready = false

    /**
     * A playable address. [headers] are the HTTP headers the site insists on (browser
     * User-Agent, Referer, session cookies); without them TikTok and many other sites refuse
     * the stream or serve it very slowly.
     */
    class Resolved(
        val url: String,
        val title: String?,
        val thumbnail: String? = null,
        val uploader: String? = null,
        val headers: List<String> = emptyList(),
        /** "Youtube", "Twitch", … (yt-dlp's extractor key); null for plain media addresses. */
        val site: String? = null,
        /** "is_live", "was_live", "not_live", … */
        val liveStatus: String? = null,
        /** The page has a chat that yt-dlp can follow (live or recorded). */
        val hasChat: Boolean = false,
        val commentCount: Long = -1,
    )

    /** Runs yt-dlp once in its own process and returns what it printed (used for comments). */
    internal suspend fun runYtDlp(context: Context, arguments: List<String>): String = withContext(Dispatchers.IO) {
        init(context)
        runUnpacked(context, arguments)
    }

    /** Starts a long-running yt-dlp process (used to follow a live or recorded chat). */
    internal suspend fun startYtDlp(context: Context, arguments: List<String>): Process = withContext(Dispatchers.IO) {
        init(context)
        val native = File(context.applicationInfo.nativeLibraryDir)
        val command = mutableListOf(File(native, "libpython.so").absolutePath, unpackedSource(context).absolutePath)
        command += arguments
        command += listOf("--js-runtimes", "quickjs:${File(native, "libqjs.so").absolutePath}")
        val builder = ProcessBuilder(command).redirectErrorStream(true)
        pythonEnvironment(context, builder)
        builder.start().also { process ->
            // Read the output so the process never blocks on a full pipe.
            Thread { runCatching { process.inputStream.bufferedReader().forEachLine { } } }.apply { isDaemon = true; start() }
        }
    }

    /** The headers yt-dlp used, as "Name: value" lines, cookies included. */
    private fun requestHeaders(format: JSONObject, top: JSONObject): List<String> {
        val headers = mutableListOf<String>()
        val fields = format.optJSONObject("http_headers") ?: top.optJSONObject("http_headers")
        fields?.keys()?.forEach { name ->
            // Headers that describe a web page request, not a media request, only get in the way.
            if (name.equals("Accept", true) || name.equals("Sec-Fetch-Mode", true) ||
                name.equals("Accept-Language", true)
            ) return@forEach
            val value = fields.optString(name)
            if (value.isNotEmpty()) headers += "$name: $value"
        }
        // yt-dlp reports cookies as "a=1; Domain=...; Path=/; Secure; b=2; ...": keep the pairs.
        val cookieText = format.optString("cookies").ifEmpty { top.optString("cookies") }
        val attributes = setOf("domain", "path", "expires", "max-age", "secure", "httponly", "samesite")
        val cookies = cookieText.split(';').map { it.trim() }
            .filter { '=' in it && it.substringBefore('=').lowercase() !in attributes }
            // yt-dlp prints some values in quotes, sometimes escaped (tt_chain_token="…" or
            // \"…\"); servers expect them bare.
            .map { it.substringBefore('=') + "=" + it.substringAfter('=').replace("\\\"", "\"").removeSurrounding("\"") }
        if (cookies.isNotEmpty()) headers += "Cookie: " + cookies.joinToString("; ")
        return headers
    }

    private val directExtensions = setOf(
        "m3u8", "mpd", "mp4", "mkv", "webm", "mov", "avi", "ts", "flv", "m4v",
        "mp3", "flac", "ogg", "opus", "m4a", "aac", "wav", "wma",
    )

    /**
     * Gets yt-dlp ready in the background: unpacked, up to date (sites like YouTube change
     * every few weeks and an old yt-dlp is the main reason links fail or take long), and run
     * once so that Python has compiled it before the first link is opened.
     */
    fun warmUp(context: Context) {
        scope.launch {
            delay(4_000)
            runCatching {
                init(context)
                val prefs = context.getSharedPreferences("streams", Context.MODE_PRIVATE)
                if (System.currentTimeMillis() - prefs.getLong("updated", 0) > UPDATE_INTERVAL_MS) update(context)
                // Compiling is CPU work: not while something is playing (TV chips are weak).
                while (Player.active) delay(15_000)
                YtDlpServer.warmUp(context, unpackedSource(context)) { pythonEnvironment(context, this) }
                Diag.log(context, "link: yt-dlp ready")
            }.onFailure { Log.w(TAG, "warm-up failed", it) }
        }
    }

    /** Like runCatching, but never swallows a cancellation (a newer link was opened). */
    private inline fun <T> attempt(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }

    private suspend fun init(context: Context) = mutex.withLock {
        if (!ready) {
            YoutubeDL.getInstance().init(context.applicationContext)
            ready = true
        }
    }

    private fun update(context: Context): Boolean = runCatching {
        YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE)
        YtDlpServer.stop() // the running one still has the old version loaded
        context.getSharedPreferences("streams", Context.MODE_PRIVATE)
            .edit().putLong("updated", System.currentTimeMillis()).apply()
        true
    }.getOrElse {
        Log.w(TAG, "yt-dlp update failed", it)
        false
    }

    /** Addresses that point straight at a media file or playlist need no extraction. */
    private fun isDirect(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return true
        val path = lower.substringBefore('?').substringBefore('#')
        return path.substringAfterLast('.', "") in directExtensions
    }

    /**
     * Only codecs this device decodes in hardware. Without a hardware AV1 decoder (most
     * phones and TV boxes before 2022) AV1 is decoded on the CPU, which stutters at 1080p.
     */
    private val codecFilter: String by lazy {
        val hardwareAv1 = runCatching {
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals("video/av01", true) } &&
                    (android.os.Build.VERSION.SDK_INT < 29 || info.isHardwareAccelerated)
            }
        }.getOrDefault(false)
        if (hardwareAv1) "" else "[vcodec!^=av01]"
    }

    /**
     * The height limit has to be strict: with "height<=?" formats that do not state their
     * height pass too, and YouTube's HLS list contains 4K/60 fps streams like that, which a
     * phone cannot decode smoothly. Each step falls back to the next one if nothing fits.
     */
    private fun videoFilter(quality: String): List<String> {
        val c = codecFilter
        if (quality == "best") {
            // "Best" means the best this device plays smoothly in hardware, not the best the
            // site has: 4K at 60 fps on a phone that decodes 4K at 30 at most only stutters.
            // Most high resolutions on YouTube are 60 fps, so the limit is the height the
            // decoder handles at 60 fps.
            val height = deviceLimit.first
            return listOf("[height<=$height]$c", "[height<=$height]", c, "")
        }
        return listOf("[height<=$quality]$c", "[height<=$quality]", "[height<=?$quality]$c")
    }

    /** The largest video height the hardware VP9/H.264 decoders handle at 60 frames a second. */
    private val deviceLimit: Pair<Int, Int> by lazy {
        val candidates = listOf(2160 to 60, 1440 to 60, 1080 to 60, 720 to 60)
        val decoders = runCatching {
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
                !info.isEncoder && (android.os.Build.VERSION.SDK_INT < 29 || info.isHardwareAccelerated) &&
                    info.supportedTypes.any { it.equals("video/x-vnd.on2.vp9", true) || it.equals("video/avc", true) }
            }
        }.getOrDefault(emptyList())
        val limit = candidates.firstOrNull { (height, fps) ->
            val width = height * 16 / 9
            decoders.any { info ->
                info.supportedTypes.filter { it.equals("video/x-vnd.on2.vp9", true) || it.equals("video/avc", true) }.any { type ->
                    runCatching {
                        val video = info.getCapabilitiesForType(type).videoCapabilities
                        video.areSizeAndRateSupported(width, height, fps.toDouble())
                    }.getOrDefault(false)
                }
            }
        } ?: (1080 to 60)
        // No point decoding more lines than the screen has: a 1080-pixel-wide phone shows 1440p
        // no sharper than 1080p, but has to decode almost twice as much (which is what makes
        // fast playback stutter). TVs get their own panel size here too.
        val metrics = android.content.res.Resources.getSystem().displayMetrics
        val screen = minOf(metrics.widthPixels, metrics.heightPixels)
        val screenStep = listOf(720, 1080, 1440, 2160).firstOrNull { it >= screen * 0.95 } ?: 2160
        val result = minOf(limit.first, screenStep) to limit.second
        Log.i(TAG, "quality limit: ${result.first}p (decoder ${limit.first}p at ${limit.second} fps, screen $screen px)")
        result
    }

    // HLS (m3u8) formats first: YouTube answers "403 Forbidden" for most plain https formats.
    private fun format(quality: String): String {
        val hls = "[protocol*=m3u8]"
        val steps = mutableListOf<String>()
        for (v in videoFilter(quality)) steps += listOf("bestvideo$v$hls+bestaudio$hls", "best$v$hls")
        for (v in videoFilter(quality)) steps += listOf("bestvideo$v+bestaudio", "best$v")
        steps += "best"
        return steps.distinct().joinToString("/")
    }

    private fun hlsOnly(quality: String): String {
        val hls = "[protocol*=m3u8]"
        return videoFilter(quality).flatMap { listOf("bestvideo$it$hls+bestaudio$hls", "best$it$hls") }.distinct().joinToString("/")
    }

    // Recently resolved links: stream addresses stay valid for hours, so reopening is instant.
    private const val CACHE_TTL_MS = 30L * 60 * 1000
    private val recent = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Resolved>>()

    private fun isYouTube(url: String): Boolean {
        val host = url.substringAfter("://").substringBefore('/').lowercase()
        return host.endsWith("youtube.com") || host.endsWith("youtu.be") || host.endsWith("youtube-nocookie.com")
    }

    private fun needsExtractor(url: String): Boolean {
        val host = url.substringAfter("://").substringBefore('/').lowercase()
        return isYouTube(url) || host.endsWith("twitch.tv")
    }

    private class Probe(val playable: Boolean, val url: String)

    /**
     * One small request that tells a media address from a web page, so yt-dlp (slow to start)
     * only runs for real pages. For an HLS master playlist it also picks the single variant
     * matching the quality setting: otherwise the player opens every variant before starting.
     */
    private fun probe(url: String, quality: String): Probe? = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) TPlayer")
            connection.setRequestProperty("Range", "bytes=0-65535")
            if (connection.responseCode >= 400) return@runCatching null
            val type = connection.contentType.orEmpty().lowercase()
            val finalUrl = connection.url.toString()

            val buffer = ByteArray(65536)
            var size = 0
            connection.inputStream.use { input ->
                while (size < buffer.size) {
                    val read = input.read(buffer, size, buffer.size - size)
                    if (read <= 0) break
                    size += read
                }
            }
            val text = String(buffer, 0, size)
            if (text.trimStart().startsWith("#EXTM3U")) {
                return@runCatching Probe(true, pickVariant(text, finalUrl, quality) ?: url)
            }
            val media = type.startsWith("video/") || type.startsWith("audio/") || "mpegurl" in type ||
                "dash+xml" in type || "octet-stream" in type
            Probe(media, url)
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    /** The variant of an HLS master playlist that best fits the quality setting, or null. */
    private fun pickVariant(playlist: String, base: String, quality: String): String? {
        val lines = playlist.lines().map { it.trim() }
        fun attribute(line: String, name: String) =
            Regex("(?:^|[:,])$name=(?:\"([^\"]*)\"|([^,]*))").find(line)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

        class Variant(val height: Int, val bandwidth: Long, val uri: String, val audioGroup: String?)
        val variants = mutableListOf<Variant>()
        for ((i, line) in lines.withIndex()) {
            if (!line.startsWith("#EXT-X-STREAM-INF")) continue
            val uri = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: continue
            val height = attribute(line, "RESOLUTION")?.substringAfter('x')?.toIntOrNull() ?: 0
            val bandwidth = attribute(line, "BANDWIDTH")?.toLongOrNull() ?: 0
            variants += Variant(height, bandwidth, uri, attribute(line, "AUDIO"))
        }
        if (variants.size < 2) return null

        val limit = quality.toIntOrNull()
        val allowed = if (limit == null) variants else variants.filter { it.height in 1..limit }
        val best = (allowed.ifEmpty { variants }).let { list ->
            if (allowed.isEmpty()) list.minByOrNull { if (it.height > 0) it.height.toLong() else it.bandwidth }
            else list.maxWithOrNull(compareBy<Variant> { it.height }.thenBy { it.bandwidth })
        } ?: return null
        val video = runCatching { URL(URL(base), best.uri).toString() }.getOrNull() ?: return null

        // Audio delivered as a separate rendition: take the default one of the variant's group
        // and join it with the video, the same way separate YouTube streams are joined.
        val renditions = lines.filter {
            it.startsWith("#EXT-X-MEDIA") && attribute(it, "TYPE") == "AUDIO" && attribute(it, "GROUP-ID") == best.audioGroup
        }
        val rendition = renditions.firstOrNull { attribute(it, "DEFAULT") == "YES" } ?: renditions.firstOrNull()
        val audioUri = rendition?.let { attribute(it, "URI") }?.takeIf { it.isNotEmpty() } ?: return video
        val audio = runCatching { URL(URL(base), audioUri).toString() }.getOrNull() ?: return video
        return joinStreams(listOf(video, audio))
    }

    /** An mpv EDL that plays several single-track streams as one file. */
    private fun joinStreams(urls: List<String>): String =
        if (urls.size == 1) urls[0] else "edl://" + urls.joinToString(";") {
            "!new_stream;!no_clip;!no_chapters;%${it.toByteArray().size}%$it"
        }

    suspend fun resolve(context: Context, url: String, quality: String): Resolved = withContext(Dispatchers.IO) {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return@withContext Resolved(url, null)

        val key = "$quality|$url"
        recent[key]?.let { (time, resolved) ->
            if (System.currentTimeMillis() - time < CACHE_TTL_MS) {
                Diag.log(context, "link: cached")
                return@withContext resolved
            }
        }

        val started = System.currentTimeMillis()
        if (!needsExtractor(url)) {
            val isPlaylist = lower.substringBefore('?').substringBefore('#').endsWith(".m3u8")
            // Plain media files need no request of ours; playlists and unknown links get one.
            if (isDirect(url) && !isPlaylist) {
                Diag.log(context, "link: direct media file")
                return@withContext Resolved(url, null)
            }
            val probed = probe(url, quality)
            Diag.log(context, "link: probe took ${System.currentTimeMillis() - started} ms, playable=${probed?.playable}, variant=${probed != null && probed.url != url}")
            if (probed?.playable == true || (probed == null && isDirect(url))) {
                val resolved = Resolved(probed?.url ?: url, null)
                recent[key] = System.currentTimeMillis() to resolved
                return@withContext resolved
            }
        }

        init(context)
        val resolved = run {
            // Fast path for YouTube: this client answers with HLS streams directly, without the
            // page download and JavaScript challenge that take most of the time otherwise.
            if (isYouTube(url)) {
                attempt { extract(context, url, quality, fast = true) }
                    .onFailure { Diag.log(context, "link: fast YouTube path failed: ${it.message?.lines()?.lastOrNull { l -> l.isNotBlank() }}") }
                    .getOrNull()?.let { return@run it }
                // Not available anonymously (Premium, members-only, age-restricted): ask again
                // as the signed-in user. The fast client does not accept cookies.
                if (YouTubeAccount.signedIn) {
                    Diag.log(context, "link: retrying with the YouTube account")
                    attempt { extract(context, url, quality, fast = false, cookies = true) }
                        .onFailure { Log.w(TAG, "extraction with account failed", it) }
                        .getOrNull()?.let { return@run it }
                }
            }
            try {
                extract(context, url, quality, fast = false)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (first: Exception) {
                // Sites change often; an outdated yt-dlp is the usual reason for a failure. But an
                // update is slow, so it is only tried when the last one is more than a day old.
                val prefs = context.getSharedPreferences("streams", Context.MODE_PRIVATE)
                val stale = System.currentTimeMillis() - prefs.getLong("updated", 0) > 24L * 60 * 60 * 1000
                Diag.log(context, "link: yt-dlp failed after ${System.currentTimeMillis() - started} ms, update=$stale")
                if (stale && update(context)) extract(context, url, quality, fast = false) else throw first
            }
        }
        Diag.log(context, "link: yt-dlp resolved in ${System.currentTimeMillis() - started} ms")
        recent[key] = System.currentTimeMillis() to resolved
        resolved
    }

    private suspend fun extract(context: Context, url: String, quality: String, fast: Boolean, cookies: Boolean = false): Resolved {
        val request = YoutubeDLRequest(url)
            .addOption("--no-playlist")
            .addOption("--no-warnings")
            .addOption("--cache-dir", java.io.File(context.cacheDir, "yt-dlp").absolutePath)
            .addOption("-f", if (fast) hlsOnly(quality) else format(quality))
            .addOption("--dump-json")
        // Fast path: a YouTube client that answers with HLS streams without the slow JavaScript
        // challenge. Only its HLS formats are accepted: its plain https ones are refused (403),
        // and when there is no HLS the full path below takes over instead of a broken result.
        if (fast) {
            request.addOption("--extractor-args", "youtube:player_client=visionos")
        }
        if (cookies) {
            // yt-dlp rewrites the cookie file when it exits, so it works on a copy.
            val copy = File(context.cacheDir, "yt-cookies.txt")
            YouTubeAccount.cookieFile(context).copyTo(copy, overwrite = true)
            request.addOption("--cookies", copy.absolutePath)
        }

        // Best: the yt-dlp process that is already running.
        val arguments = request.buildCommand().filter { it != "--dump-json" } +
            listOf("--js-runtimes", "quickjs:${File(context.applicationInfo.nativeLibraryDir, "libqjs.so").absolutePath}")
        val viaServer = try {
            YtDlpServer.extract(context, unpackedSource(context), moveUrlLast(arguments, url)) { pythonEnvironment(context, this) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failed: YtDlpError) {
            throw failed // yt-dlp ran and said no
        } catch (error: Exception) {
            Log.w(TAG, "yt-dlp server unavailable", error)
            null
        }
        if (viaServer != null) return parse(viaServer)

        // Next best: our own launcher running the unpacked yt-dlp (much faster to start).
        val direct = try {
            runUnpacked(context, request.buildCommand())
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failed: YtDlpError) {
            throw failed // yt-dlp ran and said no: running it a second time will not help
        } catch (error: Exception) {
            Log.w(TAG, "unpacked yt-dlp could not be started", error)
            null
        }
        if (direct != null) return parse(direct)
        return parse(YoutubeDL.getInstance().execute(request, null, null).out)
    }

    class YtDlpError(message: String) : Exception(message)

    /**
     * yt-dlp ships as a zip that Python has to compile again on every start. Unpacked into a
     * folder, Python keeps the compiled code between runs, which makes each start much faster.
     */
    @Synchronized
    private fun unpackedSource(context: Context): File {
        val base = File(context.noBackupFilesDir, "youtubedl-android")
        val zip = File(base, "yt-dlp/yt-dlp")
        val dir = File(context.noBackupFilesDir, "yt-dlp-src")
        val marker = File(dir, ".version")
        val version = "${zip.length()}-${zip.lastModified()}"
        if (!marker.isFile || marker.readText() != version) {
            dir.deleteRecursively()
            dir.mkdirs()
            // The file starts with a "#!/usr/bin/env python3" line that Android's zip reader
            // rejects: copy everything from the first zip record on into a clean archive.
            val bytes = zip.readBytes()
            var start = 0
            while (start < bytes.size - 4 && !(bytes[start] == 'P'.code.toByte() && bytes[start + 1] == 'K'.code.toByte() &&
                    bytes[start + 2] == 3.toByte() && bytes[start + 3] == 4.toByte())
            ) start++
            val clean = File(context.cacheDir, "yt-dlp.zip")
            clean.outputStream().use { it.write(bytes, start, bytes.size - start) }
            ZipFile(clean).use { archive ->
                for (entry in archive.entries()) {
                    val target = File(dir, entry.name)
                    if (!target.canonicalPath.startsWith(dir.canonicalPath + File.separator)) continue
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        archive.getInputStream(entry).use { input -> target.outputStream().use(input::copyTo) }
                    }
                }
            }
            clean.delete()
            marker.writeText(version)
        }
        return dir
    }

    /** yt-dlp's command line puts the URL wherever; the server expects it as the last item. */
    private fun moveUrlLast(arguments: List<String>, url: String): List<String> {
        val index = arguments.indexOf(url)
        return if (index < 0) arguments + url else arguments.toMutableList().apply { removeAt(index); add(url) }
    }

    private fun pythonEnvironment(context: Context, builder: ProcessBuilder) {
        val native = File(context.applicationInfo.nativeLibraryDir)
        val home = File(context.noBackupFilesDir, "youtubedl-android/packages/python/usr")
        builder.environment().apply {
            this["LD_LIBRARY_PATH"] = "${home.absolutePath}/lib"
            this["SSL_CERT_FILE"] = "${home.absolutePath}/etc/tls/cert.pem"
            this["PATH"] = System.getenv("PATH") + ":" + native.absolutePath
            this["PYTHONHOME"] = home.absolutePath
            this["HOME"] = home.absolutePath
            this["TMPDIR"] = context.cacheDir.absolutePath
        }
    }

    private suspend fun runUnpacked(context: Context, arguments: List<String>): String {
        val native = File(context.applicationInfo.nativeLibraryDir)
        val python = File(native, "libpython.so")
        val command = mutableListOf(python.absolutePath, unpackedSource(context).absolutePath)
        command += arguments
        command += listOf("--js-runtimes", "quickjs:${File(native, "libqjs.so").absolutePath}")

        val builder = ProcessBuilder(command)
        pythonEnvironment(context, builder)
        val process = builder.start()
        var errors = ""
        var output = ""
        val errorReader = Thread { errors = process.errorStream.bufferedReader().readText() }.apply { start() }
        val outputReader = Thread { output = process.inputStream.bufferedReader().readText() }.apply { start() }
        try {
            // Waiting in small steps keeps this cancellable: when another link is opened (or
            // the player is closed) the old yt-dlp is stopped instead of eating the CPU.
            while (process.isAlive) delay(40)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            process.destroyForcibly()
            throw cancelled
        }
        errorReader.join()
        outputReader.join()
        if (process.exitValue() != 0) throw YtDlpError(errors.takeLast(600))
        return output
    }

    private fun parse(output: String): Resolved {
        val json = JSONObject(output.lineSequence().first { it.trimStart().startsWith("{") })

        val urls = mutableListOf<String>()
        var format: JSONObject = json
        json.optJSONArray("requested_formats")?.let { formats ->
            for (i in 0 until formats.length()) {
                val entry = formats.getJSONObject(i)
                if (i == 0) format = entry
                entry.optString("url").takeIf { it.isNotEmpty() }?.let(urls::add)
            }
        }
        if (urls.isEmpty()) urls += json.getString("url")

        // Separate video and audio streams are joined with an mpv EDL, like mpv's own ytdl hook does.
        return Resolved(
            joinStreams(urls),
            headers = requestHeaders(format, json),
            site = json.optString("extractor_key").takeIf { it.isNotEmpty() },
            liveStatus = json.optString("live_status").takeIf { it.isNotEmpty() },
            hasChat = json.optJSONObject("subtitles")?.has("live_chat") == true,
            commentCount = json.optLong("comment_count", -1),
            thumbnail = json.optString("thumbnail").takeIf { it.startsWith("http") },
            uploader = json.optString("uploader").takeIf { it.isNotEmpty() },
            title = json.optString("title").takeIf { it.isNotEmpty() })
    }
}
