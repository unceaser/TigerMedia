package com.tplayer.app

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import javax.net.ssl.SSLSocketFactory

class Comment(
    val author: String,
    val avatar: String?,
    val text: String,
    val likes: Long,
    val timestamp: Long,
    val timeText: String,
    val pinned: Boolean,
    val byUploader: Boolean,
    val verified: Boolean,
)

class ChatMessage(
    val id: String,
    val author: String,
    val text: String,
    /** Position in the recording, in milliseconds; -1 for messages of a live stream. */
    val offsetMs: Long,
    val avatar: String? = null,
    val color: Int? = null,
    /** Super Chat amount, membership or gift label. */
    val highlight: String? = null,
    /** Channel emoji in [text]: shortcut such as ":hand-pink-waving:" → picture. */
    val emojis: Map<String, String> = emptyMap(),
)

/**
 * Read-only comments and chat for what is playing:
 * - YouTube comments (top comments, via yt-dlp);
 * - YouTube live chat, live and recorded (via yt-dlp, which writes the messages to a file
 *   as they arrive — for a recording each one carries its time in the video);
 * - Twitch live chat (anonymous connection to Twitch's chat server).
 */
object Social {
    private const val TAG = "TPlayerSocial"
    private const val MAX_COMMENTS = 80
    private const val MAX_LIVE_MESSAGES = 300

    enum class State { Off, Loading, Ready, Empty, Failed }

    var comments by mutableStateOf<List<Comment>>(emptyList())
        private set
    var commentsState by mutableStateOf(State.Off)
        private set
    var commentCount by mutableLongStateOf(-1)
        private set

    var chat by mutableStateOf<List<ChatMessage>>(emptyList())
        private set
    var chatState by mutableStateOf(State.Off)
        private set
    /** Recorded chat (messages have a time in the video) rather than a live one. */
    var chatIsReplay by mutableStateOf(false)
        private set
    /** Bumped whenever new chat messages arrived. */
    var chatVersion by mutableIntStateOf(0)
        private set

    val available: Boolean get() = commentsState != State.Off || chatState != State.Off

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var jobs = mutableListOf<Job>()
    private var chatProcess: Process? = null
    private var twitchSocket: java.net.Socket? = null
    private var session = 0

    /** Called when a link has been resolved and starts playing. */
    fun start(context: Context, pageUrl: String, resolved: Streams.Resolved) {
        stop()
        val site = resolved.site.orEmpty()
        val id = ++session
        if (Prefs.comments.value && site.equals("Youtube", true) && resolved.liveStatus != "is_live") {
            commentsState = State.Loading
            commentCount = resolved.commentCount
            jobs += scope.launch { loadComments(context, pageUrl, id) }
        }
        if (Prefs.chat.value) {
            when {
                site.equals("Youtube", true) && resolved.hasChat -> {
                    chatState = State.Loading
                    chatIsReplay = resolved.liveStatus != "is_live"
                    jobs += scope.launch { followYouTubeChat(context, pageUrl, id) }
                }
                site.startsWith("Twitch", true) && resolved.liveStatus == "is_live" -> {
                    val channel = Regex("twitch\\.tv/([A-Za-z0-9_]+)").find(pageUrl)?.groupValues?.get(1)
                    if (channel != null && channel !in setOf("videos", "directory")) {
                        chatState = State.Loading
                        chatIsReplay = false
                        jobs += scope.launch(Dispatchers.IO) { followTwitchChat(channel.lowercase(), id) }
                    }
                }
            }
        }
    }

    fun stop() {
        session++
        jobs.forEach { it.cancel() }
        jobs.clear()
        chatProcess?.destroyForcibly()
        chatProcess = null
        runCatching { twitchSocket?.close() }
        twitchSocket = null
        comments = emptyList()
        commentsState = State.Off
        commentCount = -1
        chat = emptyList()
        chatState = State.Off
        chatIsReplay = false
    }

    // ---------------------------------------------------------------- comments

    private suspend fun loadComments(context: Context, url: String, id: Int) {
        val result = runCatching {
            val output = Streams.runYtDlp(
                context,
                listOf(
                    "--no-warnings", "--no-playlist", "--skip-download", "--ignore-no-formats-error",
                    "--write-comments",
                    "--extractor-args", "youtube:player_client=visionos;max_comments=$MAX_COMMENTS,$MAX_COMMENTS,0,0;comment_sort=top",
                    "--cache-dir", File(context.cacheDir, "yt-dlp").absolutePath,
                    "-J", url,
                ),
            )
            withContext(Dispatchers.Default) { parseComments(output) }
        }
        if (id != session) return
        result.onSuccess { (list, total) ->
            comments = list
            if (total >= 0) commentCount = total
            commentsState = if (list.isEmpty()) State.Empty else State.Ready
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            Log.w(TAG, "comments failed", it)
            commentsState = State.Failed
        }
    }

    private fun parseComments(output: String): Pair<List<Comment>, Long> {
        val json = JSONObject(output.lineSequence().first { it.trimStart().startsWith("{") })
        val array = json.optJSONArray("comments") ?: JSONArray()
        val list = (0 until array.length()).mapNotNull { i ->
            val c = array.optJSONObject(i) ?: return@mapNotNull null
            if (c.optString("parent", "root") != "root") return@mapNotNull null
            Comment(
                // Some channels come without a name; the row then shows only the badge and the time.
                author = c.optString("author"),
                avatar = c.optString("author_thumbnail").takeIf { it.startsWith("http") },
                text = c.optString("text"),
                likes = c.optLong("like_count", 0),
                timestamp = c.optLong("timestamp", 0),
                timeText = c.optString("_time_text"),
                pinned = c.optBoolean("is_pinned"),
                byUploader = c.optBoolean("author_is_uploader"),
                verified = c.optBoolean("author_is_verified"),
            )
        }
        // Pinned first, then as YouTube ranks them ("top").
        return list.sortedByDescending { it.pinned } to json.optLong("comment_count", -1)
    }

    // ---------------------------------------------------------------- YouTube chat

    private suspend fun followYouTubeChat(context: Context, url: String, id: Int) {
        val dir = File(context.cacheDir, "chat").apply { deleteRecursively(); mkdirs() }
        val process = runCatching {
            Streams.startYtDlp(
                context,
                listOf(
                    "--no-warnings", "--no-playlist", "--skip-download", "--ignore-no-formats-error",
                    "--write-subs", "--sub-langs", "live_chat",
                    "--extractor-args", "youtube:player_client=visionos",
                    "--cache-dir", File(context.cacheDir, "yt-dlp").absolutePath,
                    "-o", File(dir, "chat").absolutePath,
                    url,
                ),
            )
        }.getOrElse {
            Log.w(TAG, "chat could not start", it)
            if (id == session) chatState = State.Failed
            return
        }
        if (id != session) {
            process.destroyForcibly()
            return
        }
        chatProcess = process

        // yt-dlp writes the chat in pieces ("….part-Frag1", "-Frag2", …) and joins them at the
        // end; every piece is read as it grows.
        val offsets = HashMap<String, Long>()
        val seen = HashSet<String>()
        val messages = ArrayList<ChatMessage>()
        val started = System.currentTimeMillis()
        while (scope.isActive && id == session) {
            val fresh = withContext(Dispatchers.IO) {
                val found = ArrayList<ChatMessage>()
                val files = dir.listFiles().orEmpty()
                    .filter { it.name.contains("live_chat") && it.isFile }
                    .sortedBy { it.name.substringAfterLast("Frag", "0").toIntOrNull() ?: Int.MAX_VALUE }
                for (file in files) {
                    val from = offsets[file.name] ?: 0L
                    if (file.length() <= from) continue
                    RandomAccessFile(file, "r").use { raf ->
                        raf.seek(from)
                        val bytes = ByteArray((file.length() - from).toInt())
                        raf.readFully(bytes)
                        // Only complete lines; the rest is read next time.
                        val end = bytes.lastIndexOf('\n'.code.toByte())
                        if (end < 0) return@use
                        offsets[file.name] = from + end + 1
                        String(bytes, 0, end, Charsets.UTF_8).lineSequence().forEach { line ->
                            parseChatLine(line).forEach { if (seen.add(it.id)) found += it }
                        }
                    }
                }
                found
            }
            if (fresh.isNotEmpty() && id == session) {
                messages += fresh
                if (chatIsReplay) {
                    messages.sortBy { it.offsetMs }
                    chat = ArrayList(messages)
                } else {
                    if (messages.size > MAX_LIVE_MESSAGES) messages.subList(0, messages.size - MAX_LIVE_MESSAGES).clear()
                    chat = ArrayList(messages)
                }
                chatVersion++
                chatState = State.Ready
            } else if (chatState == State.Loading && !process.isAlive) {
                chatState = if (messages.isEmpty()) State.Empty else State.Ready
            } else if (chatState == State.Loading && System.currentTimeMillis() - started > 45_000) {
                chatState = State.Empty
            }
            delay(if (chatIsReplay) 1500 else 1000)
        }
    }

    private fun parseChatLine(line: String): List<ChatMessage> {
        if (line.isBlank()) return emptyList()
        val root = runCatching { JSONObject(line) }.getOrNull() ?: return emptyList()
        val replay = root.optJSONObject("replayChatItemAction")
        val offset = replay?.optString("videoOffsetTimeMsec")?.toLongOrNull() ?: -1
        val live = replay?.optBoolean("isLive") == true || root.optBoolean("isLive")
        val actions = replay?.optJSONArray("actions") ?: JSONArray().put(root)
        val result = ArrayList<ChatMessage>()
        for (i in 0 until actions.length()) {
            val item = actions.optJSONObject(i)?.optJSONObject("addChatItemAction")?.optJSONObject("item") ?: continue
            chatItem(item, if (live) -1 else offset)?.let(result::add)
        }
        return result
    }

    /** Text of a message; custom emoji become their shortcut, with its picture put in [images]. */
    private fun runsText(message: JSONObject?, images: MutableMap<String, String>? = null): String {
        val runs = message?.optJSONArray("runs") ?: return message?.optString("simpleText").orEmpty()
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            val run = runs.optJSONObject(i) ?: continue
            when {
                run.has("text") -> sb.append(run.optString("text"))
                run.has("emoji") -> {
                    val emoji = run.optJSONObject("emoji")!!
                    val idText = emoji.optString("emojiId")
                    // Standard emoji have the character itself as id; channel emoji a code.
                    if (idText.isNotEmpty() && idText.codePointCount(0, idText.length) <= 4 && !idText.contains('/')) {
                        sb.append(idText)
                    } else {
                        val shortcut = emoji.optJSONArray("shortcuts")?.optString(0)?.takeIf { it.isNotEmpty() }
                            ?: emoji.optJSONObject("image")?.optJSONObject("accessibility")?.optJSONObject("accessibilityData")
                                ?.optString("label")?.let { ":$it:" }
                            ?: continue
                        val thumbs = emoji.optJSONObject("image")?.optJSONArray("thumbnails")
                        val url = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")
                        if (images != null && !url.isNullOrEmpty()) images[shortcut] = url
                        sb.append(shortcut)
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun avatar(renderer: JSONObject): String? =
        renderer.optJSONObject("authorPhoto")?.optJSONArray("thumbnails")?.let { t ->
            t.optJSONObject(t.length() - 1)?.optString("url")
        }?.let { if (it.startsWith("//")) "https:$it" else it }

    private fun chatItem(item: JSONObject, offset: Long): ChatMessage? {
        val images = HashMap<String, String>()
        item.optJSONObject("liveChatTextMessageRenderer")?.let { r ->
            return ChatMessage(
                id = r.optString("id"),
                author = r.optJSONObject("authorName")?.optString("simpleText").orEmpty(),
                text = runsText(r.optJSONObject("message"), images),
                offsetMs = offset,
                avatar = avatar(r),
                emojis = images,
            )
        }
        item.optJSONObject("liveChatPaidMessageRenderer")?.let { r ->
            return ChatMessage(
                id = r.optString("id"),
                author = r.optJSONObject("authorName")?.optString("simpleText").orEmpty(),
                text = runsText(r.optJSONObject("message"), images),
                offsetMs = offset,
                avatar = avatar(r),
                highlight = r.optJSONObject("purchaseAmountText")?.optString("simpleText"),
                emojis = images,
            )
        }
        item.optJSONObject("liveChatMembershipItemRenderer")?.let { r ->
            return ChatMessage(
                id = r.optString("id"),
                author = r.optJSONObject("authorName")?.optString("simpleText").orEmpty(),
                text = runsText(r.optJSONObject("message"), images).ifEmpty { runsText(r.optJSONObject("headerSubtext"), images) },
                offsetMs = offset,
                avatar = avatar(r),
                highlight = "★",
                emojis = images,
            )
        }
        return null
    }

    // ---------------------------------------------------------------- Twitch chat

    private suspend fun followTwitchChat(channel: String, id: Int) {
        val socket = runCatching { SSLSocketFactory.getDefault().createSocket("irc.chat.twitch.tv", 6697) }.getOrElse {
            Log.w(TAG, "twitch chat unavailable", it)
            withContext(Dispatchers.Main) { if (id == session) chatState = State.Failed }
            return
        }
        twitchSocket = socket
        val out = socket.getOutputStream().bufferedWriter()
        val input = socket.getInputStream().bufferedReader()
        fun send(line: String) {
            out.write(line + "\r\n")
            out.flush()
        }
        runCatching {
            send("CAP REQ :twitch.tv/tags")
            send("NICK justinfan${(10000..99999).random()}")
            send("JOIN #$channel")
            withContext(Dispatchers.Main) { if (id == session) chatState = State.Empty }
            val messages = ArrayList<ChatMessage>()
            var counter = 0
            while (id == session) {
                val line = input.readLine() ?: break
                if (line.startsWith("PING")) {
                    send("PONG" + line.removePrefix("PING"))
                    continue
                }
                val message = parseTwitchLine(line, counter++) ?: continue
                messages += message
                if (messages.size > MAX_LIVE_MESSAGES) messages.removeAt(0)
                val snapshot = ArrayList(messages)
                withContext(Dispatchers.Main) {
                    if (id == session) {
                        chat = snapshot
                        chatVersion++
                        chatState = State.Ready
                    }
                }
            }
        }.onFailure { Log.d(TAG, "twitch chat ended: ${it.message}") }
        runCatching { socket.close() }
    }

    private fun parseTwitchLine(line: String, counter: Int): ChatMessage? {
        // @tags :nick!nick@nick.tmi.twitch.tv PRIVMSG #channel :text
        val privmsg = line.indexOf(" PRIVMSG #")
        if (privmsg < 0) return null
        val tags = if (line.startsWith("@")) line.substring(1, line.indexOf(' ')).split(';').associate {
            it.substringBefore('=') to it.substringAfter('=', "")
        } else emptyMap()
        val text = line.substring(line.indexOf(" :", privmsg) + 2)
        val nick = line.substringAfter(" :").substringBefore('!').ifEmpty { line.substringAfter(':').substringBefore('!') }
        val color = tags["color"]?.takeIf { it.startsWith("#") && it.length == 7 }?.let { (0xFF000000 or it.substring(1).toLong(16)).toInt() }
        return ChatMessage(
            id = tags["id"] ?: "tw$counter",
            author = tags["display-name"]?.ifEmpty { null } ?: nick,
            text = text.removePrefix("\u0001ACTION ").removeSuffix("\u0001"),
            offsetMs = -1,
            color = color,
            highlight = tags["bits"]?.let { "$it bits" },
        )
    }
}
