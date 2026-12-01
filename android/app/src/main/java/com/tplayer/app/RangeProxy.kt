package com.tplayer.app

import android.util.Log
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * A small HTTP server on 127.0.0.1 that the player reads network files through.
 *
 * Many video hosts limit how fast a single connection may download (for example about
 * 0.5–0.9 MB/s), while the player reads a file over exactly one connection. Before an MP4
 * starts, its index (often several megabytes) has to arrive in full, and after every seek
 * the next seconds of video too — so the player waits for that one slow connection.
 * This proxy answers the player's requests by downloading the requested part in pieces
 * over several connections at once, and hands the pieces over in order.
 */
object RangeProxy {
    private const val TAG = "TPlayerProxy"
    private const val PARALLEL = 6

    /** Piece sizes: small at first so the picture can start early, then larger. */
    private fun pieceSize(index: Int): Long = when (index) {
        0 -> 96L * 1024
        1, 2 -> 256L * 1024
        3, 4, 5 -> 512L * 1024
        else -> 1024L * 1024
    }

    private class Target(val url: String, val headers: List<String>) {
        @Volatile var length: Long = -1
        @Volatile var type: String = "application/octet-stream"
        @Volatile var ranges: Boolean? = null
    }

    private class Piece(val code: Int, val bytes: ByteArray, val total: Long, val type: String?)

    private val targets = ConcurrentHashMap<String, Target>()
    @Volatile private var server: ServerSocket? = null

    /** A local address that serves [url]; [headers] are sent to the real server. */
    @Synchronized
    fun wrap(url: String, headers: List<String>): String {
        val socket = server ?: ServerSocket(0, 16, InetAddress.getByName("127.0.0.1")).also { s ->
            server = s
            Thread({ acceptLoop(s) }, "TPlayerProxy").apply { isDaemon = true; start() }
        }
        val id = UUID.randomUUID().toString()
        targets[id] = Target(url, headers)
        // Keep the name and extension: the player uses them for the title and format guess.
        val name = url.substringBefore('?').substringAfterLast('/').ifEmpty { "media" }
        return "http://127.0.0.1:${socket.localPort}/$id/$name"
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: continue
            Thread({
                runCatching { handle(client) }.onFailure { Log.d(TAG, "request ended: ${it.message}") }
                runCatching { client.close() }
            }, "TPlayerProxyReq").apply { isDaemon = true; start() }
        }
    }

    private fun readLine(input: InputStream): String {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) line.append(c.toChar())
        }
        return line.toString()
    }

    private fun handle(client: Socket) {
        client.soTimeout = 30_000
        val input = BufferedInputStream(client.getInputStream())
        val requestLine = readLine(input)
        var rangeStart = 0L
        var rangeEnd: Long? = null
        while (true) {
            val header = readLine(input)
            if (header.isEmpty()) break
            if (header.startsWith("Range:", ignoreCase = true)) {
                Regex("bytes=(\\d*)-(\\d*)").find(header)?.let { m ->
                    rangeStart = m.groupValues[1].toLongOrNull() ?: 0
                    rangeEnd = m.groupValues[2].toLongOrNull()
                }
            }
        }
        val out = client.getOutputStream()
        val id = requestLine.split(' ').getOrNull(1)?.trimStart('/')?.substringBefore('/')
        val target = id?.let { targets[it] }
        if (target == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        if (target.ranges == false) {
            passThrough(open(target, null, null), out, requestLine.startsWith("HEAD"))
            return
        }
        Log.i(TAG, "request bytes=$rangeStart-${rangeEnd ?: ""}")
        streamRange(target, rangeStart, rangeEnd, out, requestLine.startsWith("HEAD"))
    }

    /**
     * All pieces of the first stretch are requested at once; the first one to be written
     * also tells the file size. Pieces are written in order as they complete, and a new
     * one is requested for each one written, so [PARALLEL] downloads are always running.
     */
    private fun streamRange(target: Target, start: Long, requestedEnd: Long?, out: OutputStream, head: Boolean) {
        val pool: ExecutorService = Executors.newFixedThreadPool(PARALLEL) { r -> Thread(r, "TPlayerProxyGet").apply { isDaemon = true } }
        val queue = ArrayDeque<Pair<LongRange, Future<Piece>>>()
        // Open downloads of this request: closed right away when the player seeks elsewhere,
        // otherwise they would keep downloading parts nobody needs and slow down the new ones.
        val live = java.util.Collections.newSetFromMap(ConcurrentHashMap<HttpURLConnection, Boolean>())
        val begun = System.currentTimeMillis()
        var next = start
        var pieceIndex = 0
        // Upper bound until the size is known (pieces past the end come back empty).
        var end = requestedEnd ?: (if (target.length > 0) target.length - 1 else Long.MAX_VALUE)
        fun submitNext() {
            if (next > end) return
            val a = next
            val b = minOf(a + pieceSize(pieceIndex++) - 1, end)
            next = b + 1
            queue.addLast(a..b to pool.submit<Piece> { fetch(target, a, b, live) })
        }
        try {
            repeat(PARALLEL) { submitNext() }
            var headerSent = false
            while (queue.isNotEmpty()) {
                val (range, future) = queue.removeFirst()
                val piece = future.get(60, TimeUnit.SECONDS)
                if (!headerSent) {
                    if (piece.code != HttpURLConnection.HTTP_PARTIAL) {
                        // The server does not do ranges: one plain connection it is.
                        target.ranges = false
                        queue.forEach { it.second.cancel(true) }
                        queue.clear()
                        passThrough(open(target, null, null), out, head)
                        return
                    }
                    target.ranges = true
                    if (piece.total > 0) target.length = piece.total
                    piece.type?.let { target.type = it }
                    end = minOf(requestedEnd ?: Long.MAX_VALUE, if (piece.total > 0) piece.total - 1 else Long.MAX_VALUE)
                    // Drop pieces that were requested beyond the end of the file.
                    while (queue.isNotEmpty() && queue.last().first.first > end) queue.removeLast().second.cancel(true)
                    if (end == Long.MAX_VALUE) end = range.last // size unknown: serve what we have
                    val header = StringBuilder()
                        .append("HTTP/1.1 206 Partial Content\r\n")
                        .append("Content-Type: ${target.type}\r\n")
                        .append("Accept-Ranges: bytes\r\n")
                        .append("Content-Range: bytes $start-$end/${if (piece.total > 0) piece.total else "*"}\r\n")
                        .append("Content-Length: ${end - start + 1}\r\n")
                        .append("Connection: close\r\n\r\n")
                    out.write(header.toString().toByteArray())
                    headerSent = true
                    Log.i(TAG, "  first data after ${System.currentTimeMillis() - begun} ms")
                    if (head) return
                }
                val bytes = if (range.last > end) piece.bytes.copyOf((end - range.first + 1).toInt()) else piece.bytes
                out.write(bytes) // throws when the player closed the connection (seek or stop)
                submitNext()
            }
            out.flush()
        } finally {
            queue.forEach { it.second.cancel(true) }
            pool.shutdownNow()
            live.forEach { runCatching { it.disconnect() } }
        }
    }

    private fun fetch(target: Target, a: Long, b: Long, live: MutableSet<HttpURLConnection>): Piece {
        var last: Exception? = null
        repeat(3) { attempt ->
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            try {
                val connection = open(target, a, b)
                live += connection
                try {
                    val code = connection.responseCode
                    if (code == 416) return Piece(HttpURLConnection.HTTP_PARTIAL, ByteArray(0), target.length, null)
                    val total = connection.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1
                    if (code != HttpURLConnection.HTTP_PARTIAL) return Piece(code, ByteArray(0), total, connection.contentType)
                    val bytes = connection.inputStream.use { it.readBytes() }
                    val expected = if (total > 0) minOf(b, total - 1) - a + 1 else b - a + 1
                    if (bytes.size.toLong() != expected) error("short read ${bytes.size}/$expected")
                    return Piece(code, bytes, total, connection.contentType)
                } finally {
                    live -= connection
                    connection.disconnect()
                }
            } catch (interrupted: InterruptedException) {
                throw interrupted
            } catch (error: Exception) {
                last = error
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                Thread.sleep(300L * (attempt + 1))
            }
        }
        throw last ?: IllegalStateException("download failed")
    }

    private fun open(target: Target, a: Long?, b: Long?): HttpURLConnection {
        val connection = URL(target.url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.instanceFollowRedirects = true
        var agent = Player.BROWSER_AGENT
        for (header in target.headers) {
            val name = header.substringBefore(':').trim()
            val value = header.substringAfter(':').trim()
            if (name.equals("User-Agent", true)) agent = value else connection.setRequestProperty(name, value)
        }
        connection.setRequestProperty("User-Agent", agent)
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (a != null) connection.setRequestProperty("Range", "bytes=$a-${b ?: ""}")
        return connection
    }

    private fun passThrough(connection: HttpURLConnection, out: OutputStream, head: Boolean) {
        val code = connection.responseCode
        val status = if (code in 200..299) "200 OK" else "$code Error"
        val sb = StringBuilder("HTTP/1.1 $status\r\n")
        connection.contentType?.let { sb.append("Content-Type: $it\r\n") }
        if (connection.contentLengthLong >= 0) sb.append("Content-Length: ${connection.contentLengthLong}\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray())
        if (!head && code in 200..299) connection.inputStream.use { it.copyTo(out, 64 * 1024) }
        connection.disconnect()
    }
}
