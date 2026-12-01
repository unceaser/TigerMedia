package com.tplayer.app

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File

/**
 * yt-dlp kept running in one Python process.
 *
 * Starting yt-dlp for every link costs most of a second on a phone (Python start-up plus
 * importing yt-dlp), and every fresh start looks like a new visitor to YouTube, which then
 * asks more often to "confirm you're not a bot". This process is started once, keeps
 * yt-dlp imported, and keeps one YoutubeDL object (with its connections and session
 * cookies) per set of options.
 *
 * Protocol: one JSON array of command-line arguments per line in, one JSON object per line
 * out: {"ok": true, "info": {...}} or {"ok": false, "error": "..."}.
 */
object YtDlpServer {
    private const val TAG = "TPlayerYtServer"
    private const val SCRIPT_VERSION = "3"

    private val SCRIPT = """
import sys, os, json
out = os.fdopen(os.dup(sys.stdout.fileno()), 'w', encoding='utf-8')
sys.stdout = sys.stderr          # anything yt-dlp prints must not reach the protocol channel
sys.path.insert(0, sys.argv[1])
import yt_dlp
from yt_dlp.utils import DownloadError
out.write(json.dumps({'ready': yt_dlp.version.__version__}) + '\n'); out.flush()
instances = {}
for line in sys.stdin:
    try:
        args = json.loads(line)
        url = args[-1]
        key = json.dumps(args[:-1])
        ydl = instances.get(key)
        if ydl is None:
            opts = yt_dlp.parse_options(args[:-1]).ydl_opts
            opts.update(quiet=True, no_warnings=True, simulate=True, forcejson=False, noprogress=True)
            ydl = yt_dlp.YoutubeDL(opts)
            instances[key] = ydl
        info = ydl.sanitize_info(ydl.extract_info(url, download=False))
        reply = {'ok': True, 'info': info}
    except BaseException as e:
        if isinstance(e, KeyboardInterrupt): raise
        reply = {'ok': False, 'error': str(e)[-600:]}
    out.write(json.dumps(reply) + '\n'); out.flush()
""".trimIndent()

    private val mutex = Mutex()
    private var process: Process? = null
    private var input: BufferedWriter? = null
    private var output: BufferedReader? = null

    class Failed(message: String) : Exception(message)

    private fun scriptFile(context: Context): File {
        val file = File(context.noBackupFilesDir, "ytdlp_server.py")
        val marker = File(context.noBackupFilesDir, "ytdlp_server.version")
        if (!file.isFile || !marker.isFile || marker.readText() != SCRIPT_VERSION) {
            file.writeText(SCRIPT)
            marker.writeText(SCRIPT_VERSION)
        }
        return file
    }

    /** Starts the process if needed and waits until yt-dlp is imported. */
    private fun ensureStarted(context: Context, source: File, builder: ProcessBuilder.() -> Unit) {
        if (process?.isAlive == true) return
        stop()
        val native = File(context.applicationInfo.nativeLibraryDir)
        val started = System.currentTimeMillis()
        val proc = ProcessBuilder(File(native, "libpython.so").absolutePath, scriptFile(context).absolutePath, source.absolutePath)
            .apply(builder)
            .start()
        // Errors are only read so the pipe never fills up and blocks yt-dlp.
        Thread { runCatching { proc.errorStream.bufferedReader().forEachLine { } } }.apply { isDaemon = true; start() }
        val reader = proc.inputStream.bufferedReader()
        val hello = reader.readLine() ?: throw Failed("yt-dlp server did not start")
        process = proc
        input = proc.outputStream.bufferedWriter()
        output = reader
        Diag.log(context, "link: yt-dlp server started in ${System.currentTimeMillis() - started} ms ($hello)")
    }

    fun stop() {
        runCatching { input?.close() }
        process?.destroyForcibly()
        process = null
        input = null
        output = null
    }

    /** Starts the server ahead of time, so the first link does not wait for it. */
    suspend fun warmUp(context: Context, source: File, builder: ProcessBuilder.() -> Unit) = withContext(Dispatchers.IO) {
        mutex.withLock { ensureStarted(context, source, builder) }
    }

    /**
     * Runs one extraction and returns yt-dlp's JSON for it. A cancelled call (another link
     * was opened) kills the process, because a running extraction cannot be interrupted.
     */
    suspend fun extract(
        context: Context,
        source: File,
        arguments: List<String>,
        builder: ProcessBuilder.() -> Unit,
    ): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureStarted(context, source, builder)
            val writer = input!!
            val reader = output!!
            try {
                withTimeout(45_000) {
                    coroutineScope {
                        writer.write(JSONArray(arguments).toString())
                        writer.newLine()
                        writer.flush()
                        val line = async(Dispatchers.IO) { reader.readLine() }
                        val reply = JSONObject(line.await() ?: throw Failed("yt-dlp server stopped"))
                        if (!reply.optBoolean("ok")) throw Streams.YtDlpError(reply.optString("error"))
                        reply.getJSONObject("info").toString()
                    }
                }
            } catch (cancelled: CancellationException) {
                Log.i(TAG, "extraction cancelled, restarting the server")
                stop()
                throw cancelled
            } catch (error: Streams.YtDlpError) {
                throw error
            } catch (error: Exception) {
                stop()
                throw error
            }
        }
    }
}
