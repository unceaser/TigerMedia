package com.tplayer.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Small avatars from the web, kept in memory once loaded. */
private object Avatars {
    val cache = LruCache<String, ImageBitmap>(300)
    private val limit = Semaphore(4)

    suspend fun load(url: String, transparent: Boolean = false): ImageBitmap? {
        cache.get(url)?.let { return it }
        return limit.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val connection = URL(url).openConnection() as HttpURLConnection
                    connection.connectTimeout = 8000
                    connection.readTimeout = 8000
                    try {
                        val bytes = connection.inputStream.use { it.readBytes() }
                        val options = BitmapFactory.Options().apply {
                            inPreferredConfig = if (transparent) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
                        }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
                    } finally {
                        connection.disconnect()
                    }
                }.getOrNull()?.also { cache.put(url, it) }
            }
        }
    }
}

/** A small picture from the web (chat emoji); empty until it loads. */
@Composable
fun WebPicture(url: String, modifier: Modifier) {
    val image by produceState(Avatars.cache.get(url), url) {
        if (value == null) value = Avatars.load(url, transparent = true)
    }
    image?.let { Image(it, null, modifier, contentScale = ContentScale.Fit) } ?: Box(modifier)
}

private val avatarColors = listOf(0xFF2BBF5B, 0xFF0A84FF, 0xFFFF9F0A, 0xFFBF5AF2, 0xFFFF375F, 0xFF64D2FF, 0xFFFFD60A)

/** A round avatar; the author's initial on a colour while it loads or when there is none. */
@Composable
fun Avatar(url: String?, name: String, size: Dp) {
    val image by produceState<ImageBitmap?>(url?.let { Avatars.cache.get(it) }, url) {
        if (url != null && value == null) value = Avatars.load(url)
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(avatarColors[(name.hashCode() and 0x7fffffff) % avatarColors.size])),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = image
        if (bitmap != null) {
            Image(bitmap, null, Modifier.size(size), contentScale = ContentScale.Crop)
        } else {
            val initial = name.trimStart('@').firstOrNull()?.uppercase() ?: "?"
            Text(initial, color = Color.White, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold)
        }
    }
}
