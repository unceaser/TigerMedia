package com.tplayer.app

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File

/** One entry of the playlist. `source` is a file path, a content:// URI or a web address. */
data class MediaItem(
    val title: String,
    val source: String,
    val isStream: Boolean = false,
    val isVideo: Boolean = true,
    val durationMs: Long = 0,
    /** content:// address of a library file, used when the path itself is not readable (Android 10). */
    val uri: String? = null,
)

class MediaFolder(val path: String, val name: String, val items: List<MediaItem>)

object MediaLibrary {
    /** All audio and video files known to the system, grouped by folder (naturally sorted). */
    fun load(context: Context): List<MediaFolder> {
        val files = query(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true) +
            query(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, false)

        return files
            .groupBy { File(it.source).parent ?: "" }
            .map { (path, items) ->
                MediaFolder(
                    path = path,
                    name = File(path).name.ifEmpty { path },
                    // Folder order follows the file names (album order), whatever is displayed.
                    items = items.sortedWith { a, b -> naturalCompare(File(a.source).name, File(b.source).name) },
                )
            }
            .sortedWith { a, b -> naturalCompare(a.name, b.name) }
    }

    private fun query(context: Context, collection: Uri, video: Boolean): List<MediaItem> {
        val columns = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.TITLE,
        ) + if (video) emptyArray() else arrayOf(MediaStore.Audio.AudioColumns.ARTIST)
        val result = mutableListOf<MediaItem>()
        runCatching {
            context.contentResolver.query(collection, columns, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val path = cursor.getString(0) ?: continue
                    val fileName = cursor.getString(1) ?: File(path).name
                    // Audio is listed by its tags, "Artist — Title", when the file has them.
                    val artist = if (video) "" else cursor.getString(5).orEmpty().takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty()
                    val tagTitle = cursor.getString(4).orEmpty()
                    result += MediaItem(
                        title = if (artist.isNotEmpty() && tagTitle.isNotEmpty()) "$artist — $tagTitle" else fileName,
                        source = path,
                        isVideo = video,
                        durationMs = cursor.getLong(2),
                        uri = ContentUris.withAppendedId(collection, cursor.getLong(3)).toString(),
                    )
                }
            }
        }
        return result
    }

    /** A playable item for a URI handed over by another app or the system file picker. */
    fun fromUri(context: Context, uri: Uri): MediaItem {
        if (uri.scheme == "http" || uri.scheme == "https") return fromUrl(uri.toString())
        if (uri.scheme == "file") {
            val path = uri.path.orEmpty()
            return MediaItem(File(path).name, path)
        }
        var name: String? = null
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0)
            }
        }
        return MediaItem(name ?: uri.lastPathSegment ?: uri.toString(), uri.toString())
    }

    fun fromUrl(url: String): MediaItem {
        val title = url.substringAfter("://").removePrefix("www.")
        return MediaItem(title, url, isStream = true)
    }

    /** "track 2" sorts before "track 10". */
    fun naturalCompare(a: String, b: String): Int {
        val x = a.lowercase()
        val y = b.lowercase()
        var i = 0
        var j = 0
        while (i < x.length && j < y.length) {
            if (x[i].isDigit() && y[j].isDigit()) {
                var ei = i
                while (ei < x.length && x[ei].isDigit()) ei++
                var ej = j
                while (ej < y.length && y[ej].isDigit()) ej++
                val na = x.substring(i, ei).trimStart('0')
                val nb = y.substring(j, ej).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val cmp = na.compareTo(nb)
                if (cmp != 0) return cmp
                i = ei
                j = ej
            } else {
                if (x[i] != y[j]) return x[i].compareTo(y[j])
                i++
                j++
            }
        }
        return (x.length - i) - (y.length - j)
    }
}
