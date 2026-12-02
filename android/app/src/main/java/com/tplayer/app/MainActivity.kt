package com.tplayer.app

import android.app.PictureInPictureParams
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import com.tplayer.app.ui.HomeScreen
import com.tplayer.app.ui.LibraryScreen
import com.tplayer.app.ui.PlayerScreen
import com.tplayer.app.ui.PlayerUi
import com.tplayer.app.ui.SettingsScreen
import com.tplayer.app.ui.TPlayerTheme
import com.tplayer.app.ui.UrlDialog

class MainActivity : AppCompatActivity() {
    private enum class Screen { Home, Library, Settings, SignIn }

    private var screen by mutableStateOf(Screen.Home)
    private var urlDialog by mutableStateOf(false)

    /** The playing media came from another app ("Open with", a shared link) rather than from TPlayer's own screens. */
    private var openedFromOutside = false

    private val isTv: Boolean by lazy {
        (getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    private val pipSupported: Boolean by lazy {
        !isTv && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) openedFromOutside = false
        if (uris.isNotEmpty()) Player.play(uris.map { MediaLibrary.fromUri(this, it) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Stay on the same page when the activity is recreated (e.g. after a language change).
        savedInstanceState?.getString("screen")?.let { name ->
            Screen.entries.firstOrNull { it.name == name }?.let { screen = it }
        }
        openedFromOutside = savedInstanceState?.getBoolean("outside") ?: false

        setContent {
            TPlayerTheme {
                when (screen) {
                    Screen.Home -> HomeScreen(
                        isTv = isTv,
                        onLibrary = { screen = Screen.Library },
                        onOpenFile = { runCatching { filePicker.launch(arrayOf("video/*", "audio/*")) } },
                        onOpenUrl = { urlDialog = true },
                        onSettings = { screen = Screen.Settings },
                    )
                    Screen.Library -> LibraryScreen(isTv, onBack = { screen = Screen.Home }) { items, index ->
                        openedFromOutside = false
                        Player.play(items, index)
                    }
                    Screen.Settings -> SettingsScreen(
                        isTv, pipSupported,
                        onSignIn = { screen = Screen.SignIn },
                        onBack = { screen = Screen.Home },
                    )
                    Screen.SignIn -> SignInScreen { signedIn ->
                        if (signedIn) Toast.makeText(this, R.string.signed_in_toast, Toast.LENGTH_SHORT).show()
                        screen = Screen.Settings
                    }
                }

                if (urlDialog) {
                    UrlDialog(
                        onOpen = { url ->
                            urlDialog = false
                            openedFromOutside = false
                            Player.play(listOf(MediaLibrary.fromUrl(url)))
                        },
                        onDismiss = { urlDialog = false },
                    )
                }

                if (Player.active) {
                    PlayerScreen(isTv, pipSupported, onPip = ::enterPip) {
                        Player.stop()
                        // Opened from another app: Back returns there, not to TPlayer's home screen.
                        if (openedFromOutside) {
                            openedFromOutside = false
                            moveTaskToBack(true)
                        }
                    }
                } else {
                    BackHandler(enabled = screen != Screen.Home && screen != Screen.SignIn) {
                        screen = if (screen == Screen.Settings || screen == Screen.Library) Screen.Home else Screen.Settings
                    }
                }
            }
        }

        if (savedInstanceState == null) handleIntent(intent)

        // Debug builds only: lets the test script change the playback speed.
        if (BuildConfig.DEBUG) {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                object : android.content.BroadcastReceiver() {
                    override fun onReceive(context: android.content.Context, intent: Intent) {
                        Player.changeSpeed(intent.getFloatExtra("speed", 1f).toDouble())
                    }
                },
                android.content.IntentFilter("com.tplayer.app.DEBUG_SPEED"),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
            )
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                object : android.content.BroadcastReceiver() {
                    override fun onReceive(context: android.content.Context, intent: Intent) {
                        Player.debugHwdec = intent.getStringExtra("hwdec")
                        Player.debugNoProxy = intent.getBooleanExtra("noproxy", false)
                        Player.debugOptions = intent.getStringExtra("options").orEmpty()
                            .split(';').filter { '=' in it }.map { it.substringBefore('=') to it.substringAfter('=') }
                    }
                },
                android.content.IntentFilter("com.tplayer.app.DEBUG_ENGINE"),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
            )
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                object : android.content.BroadcastReceiver() {
                    override fun onReceive(context: android.content.Context, intent: Intent) {
                        Player.seekTo(intent.getFloatExtra("seconds", 0f).toDouble())
                    }
                },
                android.content.IntentFilter("com.tplayer.app.DEBUG_SEEK"),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("screen", (if (screen == Screen.SignIn) Screen.Settings else screen).name)
        outState.putBoolean("outside", openedFromOutside)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** "Open with", links opened from other apps and links shared to TPlayer. */
    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data?.let { uri ->
                openedFromOutside = true
                Player.play(listOf(MediaLibrary.fromUri(this, uri)))
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                Regex("https?://\\S+").find(text)?.value?.let { url ->
                    openedFromOutside = true
                    Player.play(listOf(MediaLibrary.fromUrl(url)))
                }
            }
        }
    }

    // ------------------------------------------------------------ picture in picture

    private fun enterPip() {
        if (!pipSupported || !Player.active || !Player.hasVideo) return
        val width = Player.videoWidth.takeIf { it > 0 } ?: 16
        val height = Player.videoHeight.takeIf { it > 0 } ?: 9
        // Android accepts aspect ratios between 1:2.39 and 2.39:1 only.
        val ratio = (width.toFloat() / height).coerceIn(0.42f, 2.39f)
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
            .build()
        runCatching { enterPictureInPictureMode(params) }
    }

    /** Leaving the app (Home, recent apps) while a video plays shrinks it into a small window. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Prefs.pip.value && Player.active && Player.hasVideo && !Player.paused) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PlayerUi.inPip = isInPictureInPictureMode
        if (!isInPictureInPictureMode) PlayerUi.show()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (Player.active && PlayerUi.handleKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** Back on screen (unlocked, returned from another app): make sure the picture is back too. */
    override fun onStart() {
        super.onStart()
        Player.onForeground()
    }

    override fun onStop() {
        super.onStop()
        // Without background playback, leaving the screen pauses.
        if (Player.active && !isChangingConfigurations && !Prefs.background.value) Player.pause()
    }

    override fun onDestroy() {
        if (isFinishing) Player.stop()
        super.onDestroy()
    }
}
