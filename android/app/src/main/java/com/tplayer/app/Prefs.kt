package com.tplayer.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.LocaleListCompat

class TPlayerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        YouTubeAccount.init(this)
        Player.init(this)
        Streams.warmUp(this)
    }
}

/** User settings, observable from Compose and persisted in SharedPreferences. */
object Prefs {
    val languages = listOf("en", "uk", "de", "es", "it")
    val qualities = listOf("best", "2160", "1440", "1080", "720", "480")

    private lateinit var store: SharedPreferences

    var theme by mutableStateOf("auto")
        private set
    var quality by mutableStateOf("1080")
        private set
    var hwdec by mutableStateOf(true)
        private set
    var tapPause by mutableStateOf(false)
        private set

    /** A persisted on/off setting. */
    class Flag(private val key: String, private val default: Boolean) {
        var value by mutableStateOf(default)
            private set

        fun load(store: SharedPreferences) {
            value = store.getBoolean(key, default)
        }

        fun set(enabled: Boolean) {
            value = enabled
            store.edit().putBoolean(key, enabled).apply()
        }

        fun toggle() = set(!value)
    }

    /** A persisted whole-number setting. */
    class Number(private val key: String, private val default: Int) {
        var value by mutableStateOf(default)
            private set

        fun load(store: SharedPreferences) {
            value = store.getInt(key, default)
        }

        fun set(number: Int) {
            value = number
            store.edit().putInt(key, number).apply()
        }
    }

    // Player behaviour
    val background = Flag("background", false)
    val pip = Flag("pip", false)
    val loop = Flag("loop", false)
    val clock = Flag("clock", false)
    val gestures = Flag("gestures", true)
    val swapGestures = Flag("swapGestures", false)
    val holdSpeed = Flag("holdSpeed", true)
    val clockOpacity = Number("clockOpacity", 70)
    val seekSeconds = Number("seekSeconds", 10)

    // Read-only comments (YouTube) and chat (YouTube live and recorded, Twitch live)
    val comments = Flag("comments", false)
    val chat = Flag("chat", false)

    // Optional buttons in the player
    val buttonBackground = Flag("buttonBackground", false)
    val buttonPip = Flag("buttonPip", true)
    val buttonLoop = Flag("buttonLoop", false)

    private val flags = listOf(
        background, pip, loop, clock, gestures, swapGestures, holdSpeed, buttonBackground, buttonPip, buttonLoop,
        comments, chat,
    )

    var debugLog by mutableStateOf(false)
        private set

    fun updateDebugLog(value: Boolean) {
        debugLog = value
        store.edit().putBoolean("debugLog", value).apply()
    }

    fun init(context: Context) {
        store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        theme = store.getString("theme", "auto") ?: "auto"
        // 1080p by default: 4K streams start noticeably slower on phones and TV boxes.
        quality = store.getString("quality", "1080") ?: "1080"
        hwdec = store.getBoolean("hwdec", true)
        // A single tap shows or hides the controls; pausing by tap is opt-in.
        tapPause = store.getBoolean("tapPauseV2", false)
        debugLog = store.getBoolean("debugLog", false)
        flags.forEach { it.load(store) }
        clockOpacity.load(store)
        seekSeconds.load(store)
    }

    fun updateTheme(value: String) {
        theme = value
        store.edit().putString("theme", value).apply()
    }

    fun updateQuality(value: String) {
        quality = value
        store.edit().putString("quality", value).apply()
    }

    fun updateHwdec(value: Boolean) {
        hwdec = value
        store.edit().putBoolean("hwdec", value).apply()
        Player.applyHwdec()
    }

    fun updateTapPause(value: Boolean) {
        tapPause = value
        store.edit().putBoolean("tapPauseV2", value).apply()
    }

    /** "" means: follow the system language. */
    val language: String
        get() = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-').substringBefore(',')

    fun updateLanguage(tag: String) {
        AppCompatDelegate.setApplicationLocales(
            if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
        )
    }
}
