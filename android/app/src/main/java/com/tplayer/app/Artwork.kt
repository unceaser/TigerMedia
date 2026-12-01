package com.tplayer.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** The picture shown on the lock screen and in the playback notification. */
object Artwork {
    private const val MAX_SIDE = 640

    /**
     * Cover art of an audio file, a frame of a video file, or the thumbnail of a link.
     * Returns null when there is nothing to show.
     */
    suspend fun load(context: Context, item: MediaItem, thumbnail: String?): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = if (thumbnail != null) fromUrl(thumbnail) else if (item.isStream) null else fromFile(context, item)
            bitmap?.let(::shrink)
        }.getOrNull()
    }

    private fun fromUrl(address: String): Bitmap? {
        val connection = URL(address).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 6000
            connection.readTimeout = 6000
            connection.inputStream.use(BitmapFactory::decodeStream)
        } finally {
            connection.disconnect()
        }
    }

    private fun fromFile(context: Context, item: MediaItem): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            val source = item.source
            when {
                source.startsWith("content://") -> retriever.setDataSource(context, Uri.parse(source))
                File(source).canRead() -> retriever.setDataSource(source)
                item.uri != null -> retriever.setDataSource(context, Uri.parse(item.uri))
                else -> return null
            }
            // Embedded cover first; for videos a frame from a third of the way in.
            retriever.embeddedPicture?.let { return BitmapFactory.decodeByteArray(it, 0, it.size) }
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            if (!hasVideo) return null
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            retriever.getFrameAtTime(duration * 1000 / 3, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun shrink(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= MAX_SIDE) return bitmap
        val factor = MAX_SIDE.toFloat() / longest
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * factor).toInt(), (bitmap.height * factor).toInt(), true)
    }
}
