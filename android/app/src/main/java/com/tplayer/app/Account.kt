package com.tplayer.app

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.tplayer.app.ui.IconBtn
import com.tplayer.app.ui.LocalPalette
import java.io.File

/**
 * The user's YouTube sign-in. Signing in happens on Google's own page inside a web view;
 * TPlayer only keeps the resulting cookies (in its private storage) and hands them to yt-dlp
 * for videos that need an account: Premium, members-only, age-restricted.
 */
object YouTubeAccount {
    private const val YOUTUBE = "https://www.youtube.com"
    private const val GOOGLE = "https://accounts.google.com"

    var signedIn by mutableStateOf(false)
        private set

    fun cookieFile(context: Context) = File(context.filesDir, "youtube-cookies.txt")

    fun init(context: Context) {
        signedIn = cookieFile(context).isFile
    }

    /** True when the web view's cookies show a signed-in YouTube session. */
    fun hasSession(): Boolean {
        val cookies = CookieManager.getInstance().getCookie(YOUTUBE).orEmpty()
        return "SAPISID=" in cookies && ("LOGIN_INFO=" in cookies || "SID=" in cookies)
    }

    /** Writes the web view's cookies as a Netscape cookie file, the format yt-dlp reads. */
    fun save(context: Context): Boolean {
        val manager = CookieManager.getInstance()
        manager.flush()
        val expiry = System.currentTimeMillis() / 1000 + 365L * 24 * 60 * 60
        val lines = mutableListOf("# Netscape HTTP Cookie File")
        for ((url, domain) in listOf(YOUTUBE to ".youtube.com", GOOGLE to ".google.com")) {
            manager.getCookie(url).orEmpty().split(';').forEach { pair ->
                val name = pair.substringBefore('=').trim()
                val value = pair.substringAfter('=', "").trim()
                if (name.isNotEmpty()) lines += listOf(domain, "TRUE", "/", "TRUE", expiry.toString(), name, value).joinToString("\t")
            }
        }
        if (lines.size < 3) return false
        cookieFile(context).writeText(lines.joinToString("\n") + "\n")
        signedIn = true
        return true
    }

    fun signOut(context: Context) {
        cookieFile(context).delete()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        signedIn = false
    }
}

/** Google's sign-in page; closes by itself as soon as the YouTube session exists. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SignInScreen(onDone: (signedIn: Boolean) -> Unit) {
    val p = LocalPalette.current
    var finished by remember { mutableStateOf(false) }
    BackHandler { onDone(false) }

    Column(Modifier.fillMaxSize().background(p.background).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_back, stringResource(R.string.back), { onDone(false) })
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.youtube_account), color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    // Google refuses to sign in inside an app's web view unless it presents itself
                    // as a regular browser.
                    settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(Regex("Version/\\S+\\s"), "")
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                    val check = {
                        // Signed in and back on YouTube: keep the cookies and leave.
                        if (!finished && url.orEmpty().contains("youtube.com") && YouTubeAccount.hasSession()) {
                            finished = true
                            val saved = YouTubeAccount.save(context)
                            stopLoading()
                            onDone(saved)
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) = check()
                        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = check()
                    }
                    loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F")
                }
            },
        )
    }
}
