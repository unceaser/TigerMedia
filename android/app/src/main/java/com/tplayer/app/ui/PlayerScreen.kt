package com.tplayer.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.Settings
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.BoxWithConstraints
import com.tplayer.app.Social
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tplayer.app.PlaybackService
import com.tplayer.app.Player
import com.tplayer.app.Prefs
import com.tplayer.app.R
import com.tplayer.app.Track
import kotlinx.coroutines.delay
import java.util.Date

/** State of the on-screen controls, shared with the Activity (keys, picture-in-picture). */
object PlayerUi {
    var controls by mutableStateOf(true)
    var dialogOpen by mutableStateOf(false)
    var locked by mutableStateOf(false)
    var inPip by mutableStateOf(false)
    /** The comments / chat panel is open (remembered between videos). */
    var socialOpen by mutableStateOf(false)
    var activity by mutableIntStateOf(0)
        private set

    private var swallowedKey = -1

    /** Shows the controls and restarts the auto-hide timer. */
    fun show() {
        controls = true
        activity++
    }

    /** Remote-control and media keys. Returns true when the key was handled here. */
    fun handleKey(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (down && event.repeatCount == 0) { Player.togglePause(); show() }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (down && Player.hasNext) Player.next(); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (down && Player.hasPrevious) Player.previous(); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down) { Player.seekBy(30); show() }; return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down) { Player.seekBy(-30); show() }; return true }
        }
        // A key whose press was handled while the controls were hidden must not reach the
        // (now visible) focused button on release, or it would act twice.
        if (!down && swallowedKey == event.keyCode) {
            swallowedKey = -1
            return true
        }
        if (dialogOpen) return false
        if (down && !controls) swallowedKey = event.keyCode
        if (controls) {
            if (down) activity++
            return false
        }
        // Controls are hidden: the D-pad drives playback directly.
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE -> {
                if (down && event.repeatCount == 0) { Player.togglePause(); show() }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) Player.seekBy(-Prefs.seekSeconds.value); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) Player.seekBy(Prefs.seekSeconds.value); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> {
                if (down) show()
                return true
            }
        }
        swallowedKey = -1
        return false
    }
}

/** What a swipe is currently changing: "volume" or "brightness", and how far (0..1). */
private class GestureState {
    var kind by mutableStateOf<String?>(null)
    var level by mutableFloatStateOf(0f)

    // Double-tap seeking: which side (-1 left, +1 right, 0 none), the total jumped so far in
    // this series of taps, and a counter that restarts the fade-out on every tap.
    var seekSide by mutableIntStateOf(0)
    var seekTotal by mutableIntStateOf(0)
    var seekTick by mutableIntStateOf(0)
    var seekAt = 0L

    // Play/pause toggled by a double tap in the middle: a short icon pulse, no controls.
    var pulse by mutableStateOf<Boolean?>(null)
    var pulseTick by mutableIntStateOf(0)

    fun seek(side: Int) {
        val step = Prefs.seekSeconds.value
        val now = System.currentTimeMillis()
        // Taps in quick succession on the same side add up (10 s, 20 s, 30 s …).
        seekTotal = if (side == seekSide && now - seekAt < 900) seekTotal + step else step
        seekSide = side
        seekAt = now
        seekTick++
        Player.seekBy(side * step)
    }

    /** A single tap right after a double-tap seek continues the series instead of toggling. */
    fun continuesSeek(side: Int) = side != 0 && side == seekSide && System.currentTimeMillis() - seekAt < 900
    var tick by mutableIntStateOf(0)
}

@Composable
fun PlayerScreen(isTv: Boolean, pipSupported: Boolean, onPip: () -> Unit, onClose: () -> Unit) {
    val activity = LocalContext.current as Activity
    var menu by remember { mutableStateOf<String?>(null) }
    var unlockHint by remember { mutableIntStateOf(0) }
    val gesture = remember { GestureState() }
    PlayerUi.dialogOpen = menu != null

    // Back: unlock hint when locked, hide the controls when they are visible, leave otherwise.
    BackHandler {
        when {
            PlayerUi.locked -> unlockHint++
            PlayerUi.socialOpen && Social.available -> PlayerUi.socialOpen = false
            PlayerUi.controls && !isTv -> PlayerUi.controls = false
            else -> onClose()
        }
    }

    // Full screen, screen stays on; everything is restored when the player is closed.
    DisposableEffect(Unit) {
        val window = activity.window
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets.hide(WindowInsetsCompat.Type.systemBars())
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        PlayerUi.locked = false
        PlayerUi.show()
        onDispose {
            insets.show(WindowInsetsCompat.Type.systemBars())
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            PlayerUi.locked = false
        }
    }

    // Auto-hide while a video is playing. A tap can hide the controls at any time.
    LaunchedEffect(PlayerUi.activity, PlayerUi.controls, Player.paused, Player.loading, menu, Player.hasVideo) {
        val stay = Player.paused || Player.ended || Player.loading || menu != null || Player.failed || !Player.hasVideo
        if (PlayerUi.controls && !stay) {
            delay(4000)
            PlayerUi.controls = false
        }
    }
    // A new file or an error brings the controls back.
    LaunchedEffect(Player.index, Player.failed) { PlayerUi.show() }
    LaunchedEffect(PlayerUi.controls, Player.loading) { Player.raiseSubtitles(PlayerUi.controls && !PlayerUi.locked) }
    LaunchedEffect(gesture.tick) {
        if (gesture.kind != null) {
            delay(900)
            gesture.kind = null
        }
    }
    LaunchedEffect(unlockHint) {
        if (unlockHint > 0) {
            delay(3000)
            unlockHint = 0
        }
    }

    TPlayerTheme(forceDark = true) {
      BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        // Comments / chat panel: beside the picture in landscape, below it in portrait.
        val landscape = maxWidth > maxHeight
        val panelOpen = PlayerUi.socialOpen && Social.available && !PlayerUi.inPip
        val panelWidth = minOf(maxWidth * 0.4f, 420.dp)
        val panelHeight = maxHeight * 0.56f
        // Frosted glass floats over the picture in landscape; the plain panel pushes it aside.
        val glass = remember(isTv) { glassSupported(isTv) }
        LaunchedEffect(panelOpen, landscape) {
            Player.reserveForPanel(
                right = if (panelOpen && landscape && !glass) (panelWidth / maxWidth).toDouble() else 0.0,
                bottom = if (panelOpen && !landscape) (panelHeight / maxHeight).toDouble() else 0.0,
            )
        }
        val controlsArea = when {
            !panelOpen -> Modifier.fillMaxSize()
            landscape -> Modifier.fillMaxSize().padding(end = if (glass) panelWidth + 12.dp else panelWidth)
            else -> Modifier.fillMaxSize().padding(bottom = panelHeight)
        }
        Box(Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    SurfaceView(context).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) = Player.attachSurface(holder.surface)
                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                                Player.surfaceSize(width, height)
                            override fun surfaceDestroyed(holder: SurfaceHolder) = Player.detachSurface()
                        })
                    }
                },
            )

            // Audio without cover art gets a placeholder; cover art is drawn by the player itself.
            if (!Player.hasPicture && Player.tracks.isNotEmpty()) AudioPlaceholder()

            if (!PlayerUi.inPip) {
                if (PlayerUi.locked) {
                    // Locked: touches do nothing except reveal the unlock button.
                    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { unlockHint++ } })
                } else {
                    GestureLayer(activity, gesture)
                }
            }

            if (Player.loading || Player.buffering) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(46.dp))
                    if (Player.loading && Player.items.getOrNull(Player.index)?.isStream == true && !PlayerUi.inPip) {
                        Spacer(Modifier.height(14.dp))
                        Text(stringResource(R.string.loading_stream), color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
                    }
                }
            }

            if (Player.failed) {
                Text(
                    stringResource(R.string.err_open),
                    color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
            }

            if (!PlayerUi.inPip) {
                val controlsVisible = PlayerUi.controls && !PlayerUi.locked

                // Clock and battery stay on screen while the controls are hidden.
                if (Prefs.clock.value && !controlsVisible) {
                    ClockBadge(Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 18.dp))
                }

                // Both sit below the top bar so they never run into the title, clock or buttons.
                if (Player.boosted) Badge("2×", Modifier.align(Alignment.TopCenter).padding(top = 84.dp))
                gesture.kind?.let { GestureIndicator(it, gesture.level, Modifier.align(Alignment.TopCenter).padding(top = 132.dp)) }
                SeekFeedback(gesture)

                AnimatedVisibility(controlsVisible, modifier = controlsArea, enter = fadeIn(tween(150)), exit = fadeOut(tween(120))) {
                    Controls(isTv, pipSupported, activity, onClose, onPip) { menu = it }
                }

                AnimatedVisibility(
                    PlayerUi.locked && unlockHint > 0,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 20.dp),
                    enter = fadeIn(tween(150)), exit = fadeOut(tween(200)),
                ) {
                    Box(Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))) {
                        IconBtn(R.drawable.ic_unlock, stringResource(R.string.unlock), {
                            PlayerUi.locked = false
                            unlockHint = 0
                            PlayerUi.show()
                        }, size = 56.dp, tint = Color.White)
                    }
                }
            }
        }

        // The panel slides in from the side (landscape) or from below (portrait).
        if (glass) {
            if (panelOpen && !PlayerUi.locked) {
                val margin = 12.dp
                GlassWindow(
                    landscape = landscape,
                    width = if (landscape) panelWidth else maxWidth - margin * 2,
                    height = if (landscape) maxHeight - margin * 2 else panelHeight - margin,
                    margin = margin,
                ) { blurred ->
                    SocialPanel(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(GlassRadius),
                        glass = true,
                        blurred = blurred,
                        onClose = { PlayerUi.socialOpen = false },
                    )
                }
            }
        } else AnimatedVisibility(
            panelOpen && !PlayerUi.locked,
            modifier = Modifier.align(if (landscape) Alignment.CenterEnd else Alignment.BottomCenter),
            enter = if (landscape) slideInHorizontally(tween(220)) { it } + fadeIn(tween(220))
            else slideInVertically(tween(220)) { it } + fadeIn(tween(220)),
            exit = if (landscape) slideOutHorizontally(tween(180)) { it } + fadeOut(tween(180))
            else slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
        ) {
            SocialPanel(
                modifier = if (landscape) Modifier.width(panelWidth).fillMaxHeight().padding(vertical = 8.dp).padding(end = 8.dp)
                else Modifier.fillMaxWidth().height(panelHeight),
                shape = if (landscape) RoundedCornerShape(20.dp) else RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                onClose = { PlayerUi.socialOpen = false },
            )
        }
      }

        when (menu) {
            "subtitles" -> {
                val subs = Player.tracks.filter { it.type == "sub" }
                ChoiceDialog(
                    stringResource(R.string.subtitles),
                    listOf("" to stringResource(R.string.off)) + subs.map { it.id.toString() to trackLabel(it) },
                    subs.firstOrNull { it.selected }?.id?.toString() ?: "",
                    { Player.selectTrack("sid", it.toIntOrNull()) },
                ) { menu = null }
            }
            "audio" -> {
                val audio = Player.tracks.filter { it.type == "audio" }
                ChoiceDialog(
                    stringResource(R.string.audio_track),
                    audio.map { it.id.toString() to trackLabel(it) }.ifEmpty { listOf("" to stringResource(R.string.audio_none)) },
                    audio.firstOrNull { it.selected }?.id?.toString(),
                    { value -> value.toIntOrNull()?.let { Player.selectTrack("aid", it) } },
                ) { menu = null }
            }
            "speed" -> {
                val normal = stringResource(R.string.speed_normal)
                ChoiceDialog(
                    stringResource(R.string.speed),
                    listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0).map {
                        it.toString() to if (it == 1.0) "1× — $normal" else "${trim(it)}×"
                    },
                    Player.speed.toString(),
                    { Player.changeSpeed(it.toDouble()) },
                ) { menu = null }
            }
            "playlist" -> ChoiceDialog(
                stringResource(R.string.playlist),
                Player.items.mapIndexed { i, item -> i.toString() to "${i + 1}.  ${item.title}" },
                Player.index.toString(),
                { Player.playIndex(it.toInt()) },
            ) { menu = null }
            "settings" -> Dialog(onDismissRequest = { menu = null }) {
                DialogPanel(stringResource(R.string.player_settings)) {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                        PlayerSettingRows(isTv, pipSupported)
                    }
                }
            }
        }
    }
}

private fun trim(value: Double): String = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()

@Composable
private fun trackLabel(track: Track): String {
    val parts = mutableListOf<String>()
    track.title?.takeIf { it.isNotBlank() }?.let(parts::add)
    track.lang?.takeIf { it.isNotBlank() }?.let { parts += it.uppercase() }
    if (parts.isEmpty()) parts += "${stringResource(R.string.track)} ${track.id}"
    if (track.type == "audio") track.codec?.let { parts += it.uppercase() }
    return parts.joinToString(" · ")
}

// ---------------------------------------------------------------- touch gestures

/**
 * Tap: show/hide the controls (or play/pause when that option is on). Double tap on the
 * sides: seek. Press and hold: double speed. Vertical swipe: brightness and volume.
 */
@Composable
private fun GestureLayer(activity: Activity, gesture: GestureState) {
    val audio = remember { activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        val side = when {
                            offset.x < size.width / 3f -> -1
                            offset.x > size.width * 2f / 3f -> 1
                            else -> 0
                        }
                        if (gesture.continuesSeek(side)) {
                            gesture.seek(side)
                        } else if (Prefs.tapPause && PlayerUi.controls) {
                            Player.togglePause()
                            PlayerUi.show()
                        } else if (PlayerUi.controls) {
                            PlayerUi.controls = false
                        } else {
                            PlayerUi.show()
                        }
                    },
                    // A double tap never brings up the controls: the picture stays clear and
                    // only a light hint on that side shows what happened.
                    onDoubleTap = { offset ->
                        when {
                            offset.x < size.width / 3f -> gesture.seek(-1)
                            offset.x > size.width * 2f / 3f -> gesture.seek(1)
                            else -> {
                                val wasPlaying = !Player.paused && !Player.ended
                                Player.togglePause()
                                gesture.pulse = wasPlaying // true: now paused
                                gesture.pulseTick++
                            }
                        }
                    },
                    onLongPress = { if (Prefs.holdSpeed.value && !Player.paused) Player.boost(true) },
                    onPress = {
                        tryAwaitRelease()
                        Player.boost(false)
                    },
                )
            }
            .pointerInput(Unit) {
                var kind = ""
                var level = 0f
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        if (!Prefs.gestures.value) {
                            kind = ""
                            return@detectVerticalDragGestures
                        }
                        val left = offset.x < size.width / 2f
                        kind = if (left != Prefs.swapGestures.value) "brightness" else "volume"
                        level = if (kind == "volume") {
                            audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        } else {
                            currentBrightness(activity)
                        }
                    },
                    onDragEnd = { Player.boost(false) },
                    onDragCancel = { Player.boost(false) },
                ) { change, dragAmount ->
                    if (kind.isEmpty()) return@detectVerticalDragGestures
                    change.consume()
                    // A swipe across 70% of the screen height covers the whole range.
                    level = (level - dragAmount / (size.height * 0.7f)).coerceIn(0f, 1f)
                    if (kind == "volume") {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(level * max), 0)
                    } else {
                        activity.window.attributes = activity.window.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) }
                    }
                    gesture.kind = kind
                    gesture.level = level
                    gesture.tick++
                }
            }
    )
}

/**
 * The hint for double-tap seeking: a soft half-oval on the tapped side with animated arrows
 * and the total jump ("+30 s"), fading out shortly after the last tap. It sits at the screen
 * edge and is mostly transparent, so the picture stays visible.
 */
@Composable
private fun SeekFeedback(gesture: GestureState) {
    var visibleSide by remember { mutableIntStateOf(0) }
    LaunchedEffect(gesture.seekTick) {
        if (gesture.seekTick == 0) return@LaunchedEffect
        visibleSide = gesture.seekSide
        delay(650)
        visibleSide = 0
    }
    var pulse by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(gesture.pulseTick) {
        if (gesture.pulseTick == 0) return@LaunchedEffect
        pulse = gesture.pulse
        delay(450)
        pulse = null
    }

    Box(Modifier.fillMaxSize()) {
        for (side in listOf(-1, 1)) {
            AnimatedVisibility(
                visible = visibleSide == side,
                modifier = Modifier.align(if (side < 0) Alignment.CenterStart else Alignment.CenterEnd)
                    .fillMaxHeight().fillMaxWidth(0.34f),
                enter = fadeIn(tween(90)),
                exit = fadeOut(tween(260)),
            ) {
                SeekSide(side, gesture.seekTotal, gesture.seekTick)
            }
        }
        AnimatedVisibility(
            visible = pulse != null,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(tween(80)) + scaleIn(tween(160), initialScale = 0.7f),
            exit = fadeOut(tween(260)) + scaleOut(tween(260), targetScale = 1.25f),
        ) {
            val paused = pulse ?: true
            Box(
                Modifier.size(76.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (paused) R.drawable.ic_pause else R.drawable.ic_play),
                    null, Modifier.size(36.dp), tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun SeekSide(side: Int, total: Int, tick: Int) {
    // Three arrows lighting up one after another, restarted by every tap.
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(tick) {
        sweep.snapTo(0f)
        sweep.animateTo(1f, tween(520))
    }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                // Half-oval reaching in from the edge of the screen.
                val width = size.width * 2f
                val left = if (side < 0) -size.width else 0f
                drawOval(
                    Color.White.copy(alpha = 0.10f),
                    topLeft = Offset(left, -size.height * 0.15f),
                    size = Size(width, size.height * 1.3f),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row {
                for (i in 0 until 3) {
                    // Arrow i lights up in its own third of the sweep, in the seek direction.
                    val order = if (side > 0) i else 2 - i
                    val phase = ((sweep.value * 3f) - order).coerceIn(0f, 1f)
                    val alpha = 0.3f + 0.7f * (1f - kotlin.math.abs(phase * 2f - 1f))
                    Icon(
                        painterResource(if (side > 0) R.drawable.ic_play else R.drawable.ic_play),
                        null,
                        Modifier.size(18.dp).alpha(alpha).graphicsLayer { scaleX = side.toFloat() },
                        tint = Color.White,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                (if (side < 0) "−" else "+") + stringResource(R.string.seconds, total),
                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun currentBrightness(activity: Activity): Float {
    val window = activity.window.attributes.screenBrightness
    if (window >= 0f) return window
    val system = runCatching { Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
    return (system / 255f).coerceIn(0.01f, 1f)
}

@Composable
private fun GestureIndicator(kind: String, level: Float, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(if (kind == "volume") R.drawable.ic_volume else R.drawable.ic_brightness),
            stringResource(if (kind == "volume") R.string.volume else R.string.brightness),
            Modifier.size(24.dp), tint = Color.White,
        )
        Spacer(Modifier.width(12.dp))
        Box(Modifier.width(120.dp).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxWidth(level).height(4.dp).background(DarkPalette.accent))
        }
        Spacer(Modifier.width(12.dp))
        Text("${Math.round(level * 100)}%", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(44.dp))
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier = Modifier) {
    Text(
        text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

// ---------------------------------------------------------------- clock and battery

@Composable
private fun ClockBadge(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var time by remember { mutableStateOf("") }
    var battery by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) {
        while (true) {
            time = DateFormat.getTimeFormat(context).format(Date())
            val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val present = status?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) ?: false
            battery = if (present && level >= 0 && scale > 0) level * 100 / scale else -1
            delay(15_000)
        }
    }
    Row(modifier.alpha(Prefs.clockOpacity.value / 100f), verticalAlignment = Alignment.CenterVertically) {
        Text(time, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (battery >= 0) {
            Spacer(Modifier.width(10.dp))
            Canvas(Modifier.size(width = 22.dp, height = 11.dp)) {
                val body = Size(size.width - 3.dp.toPx(), size.height)
                drawRoundRect(Color.White, size = body, cornerRadius = CornerRadius(2.5.dp.toPx()), style = Stroke(1.2.dp.toPx()))
                drawRoundRect(
                    Color.White, Offset(body.width + 1.dp.toPx(), size.height * 0.3f),
                    Size(2.dp.toPx(), size.height * 0.4f), CornerRadius(1.dp.toPx()),
                )
                val inset = 2.2.dp.toPx()
                drawRoundRect(
                    if (battery <= 15) Color(0xFFFF453A) else Color.White,
                    Offset(inset, inset),
                    Size((body.width - inset * 2) * battery / 100f, body.height - inset * 2),
                    CornerRadius(1.dp.toPx()),
                )
            }
            Spacer(Modifier.width(5.dp))
            Text("$battery%", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ---------------------------------------------------------------- audio placeholder

/** Shown for audio without cover art: the note icon in the exact centre of its glow. */
@Composable
private fun AudioPlaceholder() {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF232326), Color(0xFF0C0C0E))))
            .background(Brush.radialGradient(listOf(Color(0xFF14522E), Color.Transparent))),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(150.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF6FE38B), Color(0xFF12A150)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_music), null, Modifier.size(72.dp), tint = Color.White)
        }
    }
}

// ---------------------------------------------------------------- controls

@Composable
private fun Controls(
    isTv: Boolean,
    pipSupported: Boolean,
    activity: Activity,
    onClose: () -> Unit,
    onPip: () -> Unit,
    openMenu: (String) -> Unit,
) {
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (isTv) runCatching { playFocus.requestFocus() }
    }
    val act: (() -> Unit) -> () -> Unit = { block -> { block(); PlayerUi.show() } }

    Box(Modifier.fillMaxSize()) {
        // Top bar
        Row(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
                .padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(R.drawable.ic_back, stringResource(R.string.back), onClose, tint = Color.White)
            Spacer(Modifier.width(6.dp))
            Text(
                Player.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (Prefs.clock.value) {
                ClockBadge(Modifier.padding(horizontal = 10.dp))
            }
            if (!isTv) {
                IconBtn(R.drawable.ic_lock, stringResource(R.string.lock_controls), {
                    PlayerUi.locked = true
                    PlayerUi.controls = false
                }, tint = Color.White)
                IconBtn(R.drawable.ic_rotate, stringResource(R.string.rotate), act {
                    val landscape = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                    activity.requestedOrientation = if (landscape) {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                }, tint = Color.White)
            }
        }

        // Transport
        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(R.drawable.ic_prev, stringResource(R.string.prev), act { Player.previous() }, size = 52.dp, tint = Color.White, enabled = Player.hasPrevious)
            val playing = !Player.paused && !Player.ended
            Box(
                Modifier
                    .size(76.dp)
                    .focusRequester(playFocus)
                    .focusRing(CircleShape, width = 3.dp, color = Color.White)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = act { Player.togglePause() }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                    stringResource(if (playing) R.string.pause else R.string.play),
                    Modifier.size(40.dp), tint = Color.White,
                )
            }
            IconBtn(R.drawable.ic_next, stringResource(R.string.next), act { Player.next() }, size = 52.dp, tint = Color.White, enabled = Player.hasNext)
        }

        // Bottom panel
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                .padding(start = 16.dp, end = 16.dp, top = 30.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 900.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatTime(Player.position), color = Color.White.copy(alpha = 0.8f), fontSize = 12.5.sp, modifier = Modifier.width(54.dp))
                    if (Player.isLive) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            stringResource(R.string.live), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xFFFF3B30)).padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    } else {
                        SeekBar(Modifier.weight(1f))
                        Text(
                            formatTime(Player.duration), color = Color.White.copy(alpha = 0.8f), fontSize = 12.5.sp,
                            textAlign = TextAlign.End, modifier = Modifier.width(54.dp),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), reverseScrolling = true),
                    horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
                ) {
                    val on = DarkPalette.accent
                    // Optional buttons, chosen in the settings.
                    if (Prefs.buttonLoop.value) {
                        IconBtn(R.drawable.ic_loop, stringResource(R.string.loop), act {
                            Prefs.loop.toggle()
                            Player.applyLoop()
                        }, tint = if (Prefs.loop.value) on else Color.White)
                    }
                    if (Prefs.buttonBackground.value) {
                        IconBtn(R.drawable.ic_headphones, stringResource(R.string.background), act {
                            Prefs.background.toggle()
                            if (Prefs.background.value) PlaybackService.start(activity) else PlaybackService.stop(activity)
                        }, tint = if (Prefs.background.value) on else Color.White)
                    }
                    if (Prefs.buttonPip.value && pipSupported && Player.hasVideo) {
                        IconBtn(R.drawable.ic_pip, stringResource(R.string.pip), onPip, tint = Color.White)
                    }
                    val subsOn = Player.tracks.any { it.type == "sub" && it.selected }
                    IconBtn(
                        R.drawable.ic_subtitles, stringResource(R.string.subtitles), { openMenu("subtitles") },
                        tint = if (subsOn) on else Color.White,
                    )
                    IconBtn(R.drawable.ic_audio, stringResource(R.string.audio_track), { openMenu("audio") }, tint = Color.White)
                    Box(
                        Modifier
                            .height(44.dp)
                            .focusRing(CircleShape)
                            .clip(CircleShape)
                            .clickable { openMenu("speed") }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${trim(Player.speed)}×", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            color = if (Player.speed != 1.0) on else Color.White,
                        )
                    }
                    if (Social.available) {
                        IconBtn(R.drawable.ic_comments, stringResource(R.string.show_social), act {
                            PlayerUi.socialOpen = !PlayerUi.socialOpen
                        }, tint = if (PlayerUi.socialOpen) on else Color.White)
                    }
                    IconBtn(R.drawable.ic_playlist, stringResource(R.string.playlist), { openMenu("playlist") }, tint = Color.White)
                    IconBtn(R.drawable.ic_settings, stringResource(R.string.player_settings), { openMenu("settings") }, tint = Color.White)
                }
            }
        }
    }
}

/** Seek bar: drag or tap on touch screens, left/right on a remote control. */
@Composable
private fun SeekBar(modifier: Modifier = Modifier) {
    var drag by remember { mutableStateOf<Float?>(null) }
    var focused by remember { mutableStateOf(false) }
    val duration = Player.duration
    val ratio = drag ?: if (duration > 0) (Player.position / duration).toFloat().coerceIn(0f, 1f) else 0f
    val buffered = if (duration > 0) (Player.buffered / duration).toFloat().coerceIn(0f, 1f) else 0f

    Canvas(
        modifier
            .height(36.dp)
            .padding(horizontal = 4.dp)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> { Player.seekBy(-Prefs.seekSeconds.value); PlayerUi.show(); true }
                    Key.DirectionRight -> { Player.seekBy(Prefs.seekSeconds.value); PlayerUi.show(); true }
                    else -> false
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    Player.seekTo((offset.x / size.width).coerceIn(0f, 1f) * Player.duration)
                    PlayerUi.show()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset -> drag = (offset.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        drag?.let { Player.seekTo(it * Player.duration) }
                        drag = null
                        PlayerUi.show()
                    },
                    onDragCancel = { drag = null },
                ) { change, _ ->
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                    PlayerUi.show()
                }
            },
    ) {
        val centerY = size.height / 2f
        val thickness = 4.dp.toPx()
        val radius = CornerRadius(thickness / 2f)
        val top = centerY - thickness / 2f
        drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(0f, top), Size(size.width, thickness), radius)
        drawRoundRect(Color.White.copy(alpha = 0.3f), Offset(0f, top), Size(size.width * buffered, thickness), radius)
        drawRoundRect(DarkPalette.accent, Offset(0f, top), Size(size.width * ratio, thickness), radius)
        drawCircle(Color.White, (if (drag != null) 9.dp else 7.dp).toPx(), Offset(size.width * ratio, centerY))
        if (focused) drawCircle(Color.White.copy(alpha = 0.35f), 13.dp.toPx(), Offset(size.width * ratio, centerY))
    }
}
