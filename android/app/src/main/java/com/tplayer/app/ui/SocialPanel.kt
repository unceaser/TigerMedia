package com.tplayer.app.ui

import android.icu.text.CompactDecimalFormat
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tplayer.app.ChatMessage
import com.tplayer.app.Comment
import com.tplayer.app.Player
import com.tplayer.app.R
import com.tplayer.app.Social
import java.util.Locale

private val PanelBg = Color(0xF0161618)
private val Line = Color(0x1FFFFFFF)
private val Secondary = Color(0xFF98989F)

/** Names coloured by their owners (Twitch) lightened so dark colours stay legible on the panel. */
private fun readable(color: Color): Color {
    val l = color.luminance()
    return if (l >= 0.25f) color else lerp(color, Color.White, (0.25f - l) / 0.25f * 0.55f)
}

/** Like counts the way people read them: 1.2K, 3,4 тис., … */
private fun compact(value: Long): String =
    if (value < 1000) value.toString()
    else CompactDecimalFormat.getInstance(Locale.getDefault(), CompactDecimalFormat.CompactStyle.SHORT).format(value)

/** "7 months ago", "3 дні тому", … in the app's language, like YouTube shows it. */
private fun ago(timestamp: Long): String {
    val seconds = System.currentTimeMillis() / 1000 - timestamp
    val formatter = android.icu.text.RelativeDateTimeFormatter.getInstance(Locale.getDefault())
    fun format(value: Long, u: android.icu.text.RelativeDateTimeFormatter.RelativeUnit) =
        formatter.format(value.toDouble(), android.icu.text.RelativeDateTimeFormatter.Direction.LAST, u)
    return when {
        seconds < 3600 -> format(maxOf(1, seconds / 60), android.icu.text.RelativeDateTimeFormatter.RelativeUnit.MINUTES)
        seconds < 86_400 -> format(seconds / 3600, android.icu.text.RelativeDateTimeFormatter.RelativeUnit.HOURS)
        seconds < 7 * 86_400 -> format(seconds / 86_400, android.icu.text.RelativeDateTimeFormatter.RelativeUnit.DAYS)
        seconds < 30 * 86_400 -> format(seconds / (7 * 86_400), android.icu.text.RelativeDateTimeFormatter.RelativeUnit.WEEKS)
        seconds < 365 * 86_400 -> format(seconds / (30 * 86_400), android.icu.text.RelativeDateTimeFormatter.RelativeUnit.MONTHS)
        else -> format(seconds / (365 * 86_400), android.icu.text.RelativeDateTimeFormatter.RelativeUnit.YEARS)
    }
}

/**
 * The comments / chat panel. It sits beside the picture in landscape and below it in
 * portrait; [shape] rounds the side that faces the video.
 */
@Composable
fun SocialPanel(modifier: Modifier, shape: Shape, glass: Boolean = false, blurred: Boolean = false, onClose: () -> Unit) {
    val hasComments = Social.commentsState != Social.State.Off
    val hasChat = Social.chatState != Social.State.Off
    // Chat first while a stream is live; comments first otherwise.
    var tab by rememberSaveable { mutableStateOf(if (hasChat && !Social.chatIsReplay) "chat" else "comments") }
    if (tab == "comments" && !hasComments && hasChat) tab = "chat"
    if (tab == "chat" && !hasChat && hasComments) tab = "comments"

    Column(
        if (glass) {
            // The window itself is the frosted glass; only a soft sheen on top is drawn here.
            modifier.clip(shape).background(
                Brush.verticalGradient(0f to Color(if (blurred) 0x1AFFFFFF else 0x0DFFFFFF), 0.35f to Color.Transparent)
            )
        } else {
            modifier.clip(shape).background(PanelBg).border(0.5.dp, Line, shape)
        },
    ) {
        // Header: tabs and close
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0x1AFFFFFF))
                    .border(0.5.dp, Color(0x14FFFFFF), RoundedCornerShape(14.dp)).padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (hasComments) {
                    // Only a real total: yt-dlp otherwise reports the number it downloaded.
                    val count = Social.commentCount.takeIf { it > Social.comments.size }?.let { "  " + compact(it) }.orEmpty()
                    TabPill(stringResource(R.string.comments) + count, tab == "comments", Modifier.weight(1f)) { tab = "comments" }
                }
                if (hasChat) {
                    TabPill(stringResource(R.string.chat), tab == "chat", Modifier.weight(1f), live = !Social.chatIsReplay) { tab = "chat" }
                }
            }
            IconBtn(R.drawable.ic_close, stringResource(R.string.close), onClose, size = 40.dp, tint = Color.White)
        }
        if (!glass) Box(Modifier.fillMaxWidth().height(0.5.dp).background(Line))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab == "comments") CommentList() else ChatList()
        }
    }
}

@Composable
private fun TabPill(text: String, selected: Boolean, modifier: Modifier, live: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) Color(0x33FFFFFF) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (live) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFFF3B30)))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text, color = if (selected) Color.White else Secondary, fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
        )
    }
}

@Composable
private fun StateMessage(state: Social.State, loading: Int, empty: Int, failed: Int) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (state == Social.State.Loading) {
            CircularProgressIndicator(color = DarkPalette.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(12.dp))
        }
        Text(
            stringResource(
                when (state) {
                    Social.State.Loading -> loading
                    Social.State.Failed -> failed
                    else -> empty
                }
            ),
            color = Secondary, fontSize = 13.sp, textAlign = TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------- comments

@Composable
private fun CommentList() {
    val state = Social.commentsState
    if (state != Social.State.Ready) {
        StateMessage(state, R.string.comments_loading, R.string.comments_empty, R.string.comments_failed)
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(Social.comments) { CommentRow(it) }
    }
}

@Composable
private fun CommentRow(comment: Comment) {
    var expanded by remember { mutableStateOf(false) }
    val time = remember(comment.timestamp) { if (comment.timestamp > 0) ago(comment.timestamp) else comment.timeText }
    // Each comment is a small pane of lighter glass.
    val card = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(card)
            .background(if (comment.pinned) Color(0x1A2BBF5B) else Color(0x12FFFFFF))
            .border(0.5.dp, if (comment.pinned) Color(0x332BBF5B) else Color(0x0FFFFFFF), card)
            .clickable { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 11.dp),
    ) {
        Avatar(comment.avatar, comment.author, 34.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f).animateContentSize()) {
            if (comment.pinned) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_pin), null, Modifier.size(12.dp), tint = Secondary)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.pinned), color = Secondary, fontSize = 11.5.sp)
                }
                Spacer(Modifier.height(2.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val name = comment.author
                if (comment.byUploader) {
                    Text(
                        name, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x332BBF5B)).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                } else if (name.isNotEmpty()) {
                    Text(name, color = Color(0xFFD8D8DC), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
                if (comment.verified) {
                    if (name.isNotEmpty()) Spacer(Modifier.width(4.dp))
                    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(13.dp), tint = Secondary)
                }
                if (time.isNotEmpty()) {
                    val lead = if (name.isNotEmpty() || comment.verified) "  ·  " else ""
                    Text(lead + time, color = Secondary, fontSize = 12.sp, maxLines = 1)
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                comment.text, color = Color(0xFFF2F2F7), fontSize = 14.sp, lineHeight = 19.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
            )
            if (comment.likes > 0) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_like), null, Modifier.size(14.dp), tint = Secondary)
                    Spacer(Modifier.width(5.dp))
                    Text(compact(comment.likes), color = Secondary, fontSize = 12.sp)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- chat

@Composable
private fun ChatList() {
    val state = Social.chatState
    // A recorded chat follows the video: only messages up to the current moment are shown.
    val visible by remember {
        derivedStateOf {
            val all = Social.chat
            if (!Social.chatIsReplay) all
            else {
                val now = (Player.position * 1000).toLong()
                val upTo = all.indexOfLast { it.offsetMs <= now }
                if (upTo < 0) emptyList() else all.subList(maxOf(0, upTo - 199), upTo + 1)
            }
        }
    }
    if (visible.isEmpty()) {
        val shown = if (state == Social.State.Ready && Social.chatIsReplay) Social.State.Empty else state
        StateMessage(
            shown,
            R.string.chat_loading,
            if (Social.chatIsReplay) R.string.chat_replay_empty else R.string.chat_empty,
            R.string.chat_failed,
        )
        return
    }
    val list = rememberLazyListState()
    // Stay at the newest message unless the reader scrolled up to read older ones.
    val atBottom by remember {
        derivedStateOf {
            val info = list.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(visible.size, visible.lastOrNull()?.id) {
        if (atBottom || list.firstVisibleItemIndex == 0) list.scrollToItem(maxOf(0, visible.size - 1))
    }
    LazyColumn(state = list, contentPadding = PaddingValues(vertical = 6.dp)) {
        items(visible, key = { it.id }) { ChatRow(it) }
    }
}

private val nameColors = listOf(0xFF7EE3A0, 0xFF64D2FF, 0xFFFFB340, 0xFFDA8FFF, 0xFFFF8A9A, 0xFFFFE066, 0xFF8AB4FF)

@Composable
private fun ChatRow(message: ChatMessage) {
    val nameColor = message.color?.let { readable(Color(it)) } ?:Color(nameColors[(message.author.hashCode() and 0x7fffffff) % nameColors.size])
    val paid = message.highlight != null
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .then(
                if (paid) Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x33FFB340)) else Modifier
            )
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (message.avatar != null) {
            Avatar(message.avatar, message.author, 22.dp)
            Spacer(Modifier.width(8.dp))
        }
        val emojis = message.emojis
        Text(
            buildAnnotatedString {
                if (paid) {
                    withStyle(SpanStyle(color = Color(0xFFFFB340), fontWeight = FontWeight.Bold)) { append(message.highlight + "  ") }
                }
                withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.SemiBold)) { append(message.author.removePrefix("@")) }
                append("  ")
                withStyle(SpanStyle(color = Color(0xFFEDEDF2))) {
                    if (emojis.isEmpty()) {
                        append(message.text)
                    } else {
                        // Channel emoji are drawn as small pictures in the line.
                        var rest = message.text
                        while (rest.isNotEmpty()) {
                            val hit = emojis.keys.mapNotNull { k -> rest.indexOf(k).takeIf { it >= 0 }?.let { it to k } }.minByOrNull { it.first }
                            if (hit == null) { append(rest); break }
                            append(rest.substring(0, hit.first))
                            appendInlineContent(hit.second, hit.second)
                            rest = rest.substring(hit.first + hit.second.length)
                        }
                    }
                }
            },
            inlineContent = emojis.mapValues { (_, url) ->
                InlineTextContent(Placeholder(1.35.em, 1.35.em, PlaceholderVerticalAlign.TextCenter)) {
                    WebPicture(url, Modifier.fillMaxSize())
                }
            },
            fontSize = 13.5.sp, lineHeight = 18.sp,
        )
    }
}
