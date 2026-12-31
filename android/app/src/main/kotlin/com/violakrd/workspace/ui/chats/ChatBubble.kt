package com.violakrd.workspace.ui.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.stories.MapSpot
import com.violakrd.workspace.ui.stories.PlaceMap
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.LocalBrand
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import com.violakrd.workspace.ui.theme.brandText
import okhttp3.OkHttpClient

/** What a press inside a bubble does. The lifted copy over the menu has none of it. */
internal class BubbleActions(
    val react: (String) -> Unit = {}, val vote: (Int) -> Unit = {}, val openReply: (String) -> Unit = {}, val openMedia: (ChatMedia) -> Unit = {}, val openSpot: (ChatSpot) -> Unit = {},
    val files: BubbleFiles? = null,
)

private val Wide = 276.dp
private val shadow = Color(0x80000000)

/** One message in its bubble. */
@Composable
internal fun ChatBubble(message: ChatMessage, chat: Chat, me: Int, isFirst: Boolean, quoted: ChatMessage?, player: ChatPlayer?, tiles: OkHttpClient?, actions: BubbleActions, modifier: Modifier = Modifier) {
    val isMine = message.from == me
    if (message.isLargeEmoji) return Column(modifier, Arrangement.spacedBy(2.dp), if (isMine) Alignment.End else Alignment.Start) {
        val size = if (message.text.codePointCount(0, message.text.length) <= 2) 84 else 58
        Text(message.text, style = letters(size), color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (message.reactions.isNotEmpty()) Pills(message, chat, me, actions.react)
            Time(message, isMine, Color.White, Modifier.clip(CircleShape).background(Color(0x73000000)).padding(horizontal = 8.dp, vertical = 3.dp))
        }
    }
    val seen = remember(message.media) { message.media.filter { it.isSeen } }
    val others = remember(message.media) { message.media.filter { !it.isSeen } }
    // Pictures alone fill the whole bubble, and the time stands on them.
    val isBare = seen.isNotEmpty() && others.isEmpty() && message.text.isEmpty() && message.reactions.isEmpty()
    // The button for reactions hangs at the right corner of the pictures of others, until I reacted.
    val timeIsLeft = seen.isNotEmpty() && !isMine && message.reactions.none { me in it.people }
    val hasPills = message.reactions.isNotEmpty()
    val hasTimeInWords = message.text.isNotEmpty() && message.reactions.isEmpty()
    val hasHead = isFirst && !isMine || message.forwardedFrom != null || quoted != null
    val shape = RoundedCornerShape(22.dp)
    Box(modifier.clip(shape).then(if (isMine) Modifier.ownGround() else Modifier.background(ChatLook.other))) {
        Column(Modifier.widthIn(max = Wide).then(if (seen.isEmpty()) Modifier.width(IntrinsicSize.Max) else Modifier.width(Wide)).padding(bottom = if (isBare) 0.dp else if (hasPills) 8.dp else 11.dp), Arrangement.spacedBy(5.dp)) {
            if (hasHead) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 11.dp), Arrangement.spacedBy(3.dp)) {
                val from = message.from
                if (isFirst && !isMine && from != null) Head(from, message, chat)
                message.forwardedFrom?.let { Words("Forwarded from $it", style = letters(14), color = if (isMine || from == null) Viola.cream else ChatLook.name(from), maxLines = 1) }
                if (quoted != null) Quote(quoted, chat, me, isMine) { actions.openReply(quoted.id) }
            }
            if (seen.isNotEmpty()) Mosaic(seen, message, isMine, actions)
            if (others.isNotEmpty() || message.poll != null || message.spot != null) Things(message, others, chat, me, player, tiles, hasHead, actions)
            if (message.text.isNotEmpty()) WordsAndTime(message.text, if ('@' in message.text) chat.people.map { it.name } else emptyList(), Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = if (hasHead || message.media.isNotEmpty()) 0.dp else 12.dp)) { if (hasTimeInWords) Time(message, isMine, ChatLook.soft) }
            if (!hasTimeInWords && !isBare) Row(
                // The same space on every side of the reactions, and the first picture stands under the first letter.
                Modifier.fillMaxWidth().padding(start = if (hasPills) 8.dp else 16.dp, end = 16.dp, top = if (hasPills && message.text.isEmpty()) 3.dp else 0.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                if (hasPills) Pills(message, chat, me, actions.react)
                if (!timeIsLeft) Spacer(Modifier.weight(1f))
                Time(message, isMine, ChatLook.soft)
            }
        }
        if (isBare) Time(message, isMine, Color.White, Modifier.align(if (timeIsLeft) Alignment.BottomStart else Alignment.BottomEnd).padding(7.dp).clip(CircleShape).background(shadow).padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

@Composable
private fun Head(from: Int, message: ChatMessage, chat: Chat) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val one = chat.person(from)
    PersonFace(one, message.writer(chat), 22.dp, Modifier.clearAndSetSemantics {})
    Words(message.writer(chat), Modifier.weight(1f), letters(14, FontWeight.SemiBold), ChatLook.name(from), 1)
}

/** The message that this one answers. */
@Composable
private fun Quote(one: ChatMessage, chat: Chat, me: Int, isMine: Boolean, onClick: () -> Unit) {
    val color = if (isMine) Viola.cream else one.from?.let(ChatLook::name) ?: Viola.cream
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 44.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x17FFFFFF)).clickable(onClick = onClick).padding(end = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(color))
        one.media.firstOrNull { it.isSeen }?.let { ChatPicture(it.preview ?: it.address, Modifier.size(34.dp).clip(RoundedCornerShape(5.dp))) }
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Words(if (one.from == me) "You" else one.writer(chat), style = letters(13, FontWeight.SemiBold), color = color, maxLines = 1)
            Words(one.summary, style = letters(14), color = Color(0xD9FFFFFF), maxLines = 1)
        }
    }
}

@Composable
private fun Time(message: ChatMessage, isMine: Boolean, color: Color, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
    if (message.isPinned) Icon(Icons.Needle, "Pinned", Modifier.size(10.dp), color)
    Text((if (message.isEdited) "edited " else "") + ChatWords.time(message.at), style = letters(12), color = color, maxLines = 1, softWrap = false)
    if (isMine) Ticks(message, color)
}

/** The words, and the time beside a single line or under a longer text. */
@Composable
private fun WordsAndTime(text: String, names: List<String>, modifier: Modifier, time: @Composable () -> Unit) {
    val arabic = LocalBrand.current.arabic
    val isRight = remember(text) { text.readsFromRight }
    val shown = remember(text, arabic, names) {
        val links = ChatMessage(from = null, text = text).links
        val called = ChatCall.ranges(text, names)
        if (links.isEmpty() && called.isEmpty()) brandText(text, arabic) else buildAnnotatedString {
            append(brandText(text, arabic))
            // Somebody who is called stands out.
            for (range in called) addStyle(SpanStyle(color = Viola.cream, fontWeight = FontWeight.SemiBold), range.first, range.last + 1)
            for ((range, address) in links) addLink(LinkAnnotation.Url(address, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))), range.first, range.last + 1)
        }
    }
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val line = with(LocalDensity.current) { (17.sp * 1.3f).toPx() }
    Layout({ Text(shown, style = letters(17), color = Color.White, textAlign = if (isRight) TextAlign.Right else TextAlign.Left); Box { time() } }, modifier) { (words, clock), limits ->
        val at = clock.measure(limits.copy(minWidth = 0, minHeight = 0))
        val said = words.measure(limits.copy(minWidth = 0, minHeight = 0))
        val beside = if (at.width > 0) at.width + gap else 0
        val isOneLine = said.height < line * 1.7f && said.width + beside <= limits.maxWidth
        val width = (if (isOneLine) said.width + beside else maxOf(said.width, at.width)).coerceIn(limits.minWidth, limits.maxWidth)
        val height = if (isOneLine) maxOf(said.height, at.height) else said.height + if (at.height > 0) at.height + 5.dp.roundToPx() else 0
        layout(width, height) {
            said.place(if (!isRight) 0 else width - said.width - if (isOneLine) beside else 0, 0)
            at.place(width - at.width, height - at.height)
        }
    }
}

@Composable
private fun Pills(message: ChatMessage, chat: Chat, me: Int, onPress: (String) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    val view = LocalView.current
    // More than three kinds do not fit beside the time.
    for (one in message.reactions.take(4)) {
        val isMine = me in one.people
        Row(
            Modifier.height(30.dp).clip(CircleShape).background(if (isMine) Viola.cream.copy(alpha = .34f) else Color(0x1FFFFFFF)).clickable(role = Role.Button) { view.tick(); onPress(one.emoji) }
                .semantics(true) { contentDescription = "${one.emoji}, ${one.people.size}"; selected = isMine }.padding(start = 8.dp, end = 5.dp),
            Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
        ) {
            Text(one.emoji, fontSize = 15.sp, color = Color.White)
            if (one.people.size <= 3) Faces(one.people, chat, 21.dp, 7.dp) else Text("${one.people.size}", style = letters(13, FontWeight.SemiBold), color = Color.White)
        }
    }
}

/** A few faces that lie on each other. */
@Composable
internal fun Faces(people: List<Int>, chat: Chat, size: Dp, over: Dp) = Row(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(-over)) { for (id in people) PersonFace(chat.person(id), chat.person(id)?.name.orEmpty(), size) }

@Composable
private fun Things(message: ChatMessage, others: List<ChatMedia>, chat: Chat, me: Int, player: ChatPlayer?, tiles: OkHttpClient?, hasHead: Boolean, actions: BubbleActions) =
    Column(Modifier.padding(horizontal = 16.dp).padding(top = if (hasHead) 2.dp else 14.dp), Arrangement.spacedBy(8.dp)) {
        for (one in others) if (one.kind == ChatMedia.Kind.Voice) VoiceRow(one, player) else FileRow(one, player, files = actions.files, message = message, isMine = message.from == me) { actions.openMedia(one) }
        message.poll?.let { PollView(it, chat, me, actions.vote) }
        message.spot?.let { spot ->
            Column(Modifier.clickable(onClickLabel = "Open the map") { actions.openSpot(spot) }, Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(Wide - 32.dp, 140.dp).clip(RoundedCornerShape(12.dp)).background(ChatLook.cards[1])) {
                    if (tiles != null) PlaceMap(remember(spot) { MapSpot(spot.latitude, spot.longitude, 15f) }, moves = false, client = tiles, words = spot.name.ifEmpty { "Location" }, modifier = Modifier.fillMaxSize())
                }
                if (spot.name.isNotEmpty()) Words(spot.name, style = letters(16, FontWeight.SemiBold), color = Color.White, maxLines = 1)
            }
        }
    }

/** One to ten pictures as one block, without holes. */
@Composable
private fun Mosaic(media: List<ChatMedia>, message: ChatMessage, isMine: Boolean, actions: BubbleActions) {
    val files = actions.files
    val waiting = files?.waiting(message)
    val rows = remember(media) { if (media.size <= 2) listOf(media) else if (media.size % 2 == 1) listOf(media.take(1)) + media.drop(1).chunked(2) else media.chunked(2) }
    Column(Modifier.width(Wide), Arrangement.spacedBy(2.dp)) {
        for (row in rows) Row(Modifier.fillMaxWidth().height(if (media.size == 1) minOf(350.dp, Wide / media[0].shape) else if (row.size == 1) 168.dp else 130.dp), Arrangement.spacedBy(2.dp)) {
            for (one in row) Box(Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Image) { actions.openMedia(one) }.semantics(true) { contentDescription = if (one.kind == ChatMedia.Kind.Video) "Video" else "Photo" }) {
                ChatPicture(one.preview ?: one.address, Modifier.fillMaxSize())
                if (waiting != null) WaitingCover(waiting, isMine, { files.cancel(message) }, Modifier.matchParentSize())
                if (one.kind == ChatMedia.Kind.Video) {
                    if (waiting == null) Box(Modifier.align(Alignment.Center).size(48.dp).clip(CircleShape).background(Color(0x73000000)), Alignment.Center) { Icon(Icons.Play, null, Modifier.size(22.dp), Color.White) }
                    Column(Modifier.padding(6.dp), Arrangement.spacedBy(4.dp)) {
                        one.seconds?.let { Text(ChatWords.length(it), Modifier.clip(CircleShape).background(shadow).padding(horizontal = 7.dp, vertical = 3.dp), style = letters(12, FontWeight.Medium), color = Color.White) }
                        if (files != null && waiting == null && one.source != null && one.bytes > 0 && !files.isHere(one)) FetchCapsule(one, files.coming(one)) { files.fetch(one) }
                    }
                }
            }
        }
    }
}

/** [words] say who sent it and when, where it stands outside its message. */
@Composable
internal fun VoiceRow(media: ChatMedia, player: ChatPlayer?, words: String? = null) {
    val isOn = player?.playing == media.id
    val isPlaying = isOn && !player.isPaused
    val view = LocalView.current
    Row(Modifier.padding(end = 4.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        Box(Modifier.clip(CircleShape).clickable(role = Role.Button) { view.tick(); player?.press(media) }.semantics { contentDescription = if (isPlaying) "Pause" else "Play the voice message" }) { SoundKey(player, isOn) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SoundWave(media, player)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val length = ChatWords.length(media.seconds ?: 0.0)
                Text(if (isOn) "${ChatWords.length(player.seconds.toDouble())} of $length" else length, style = letters(12), color = ChatLook.soft, maxLines = 1)
                if (isOn) SpeedKey(player)
            }
            if (words != null) Words(words, style = letters(13), color = ChatLook.soft, maxLines = 1)
        }
    }
}

@Composable
internal fun FileRow(media: ChatMedia, player: ChatPlayer?, words: String? = null, files: BubbleFiles? = null, message: ChatMessage? = null, isMine: Boolean = false, onOpen: () -> Unit) {
    val waiting = message?.let { files?.waiting(it) }
    val coming = if (waiting == null) files?.coming(media) else null
    val isMusic = media.kind == ChatMedia.Kind.Music
    val isOn = isMusic && player?.playing == media.id
    val view = LocalView.current
    Row(Modifier.clickable(role = Role.Button) { view.tick(); if (isMusic && player != null && waiting == null) player.press(media) else if (coming != null && !isMusic) files?.fetch(media) else onOpen() }, Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        if (waiting != null) FileProgress(waiting, isToHere = false) else if (isMusic) SoundKey(player, isOn) else if (coming != null) FileProgress(coming, isToHere = true)
        else Box(Modifier.size(46.dp).clip(CircleShape).background(Viola.cream), Alignment.Center) { Icon(if (files?.isHere(media) == false) Icons.ArrowDown else Icons.Page, null, Modifier.size(21.dp), Viola.onCream) }
        Column(if (words == null) Modifier.widthIn(max = 187.dp) else Modifier, Arrangement.spacedBy(2.dp)) {
            Text(media.name ?: "File", style = letters(16, FontWeight.SemiBold), color = Viola.cream, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            if (isOn) SoundTrack(media, player, Modifier.width(178.dp))
            if (waiting != null) WaitingLine(media, waiting, isMine) { files?.cancel(message) }
            else Text(if (isOn) "${ChatWords.length(player.seconds.toDouble())} of ${ChatWords.length(player.length)}" else if (coming != null && !isMusic) "$coming% of ${ChatWords.size(media.bytes)}" else ChatWords.size(media.bytes), style = letters(14), color = ChatLook.soft)
            if (words != null) Words(words, style = letters(13), color = ChatLook.soft, maxLines = 1)
        }
    }
}

@Composable
private fun PollView(poll: ChatPoll, chat: Chat, me: Int, onVote: (Int) -> Unit) = Column(Modifier.width(Wide - 32.dp), Arrangement.spacedBy(6.dp)) {
    val hasVoted = me in poll.voters
    Paragraph(poll.question, style = letters(18, FontWeight.SemiBold), color = Color.White)
    Text(if (poll.isChecklist) "Checklist" else if (poll.showsVoters) "Poll" else "Anonymous poll", style = letters(14), color = ChatLook.soft)
    for (one in poll.options) {
        val isDone = poll.isChecklist && one.voters.isNotEmpty()
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable(role = Role.Checkbox) { onVote(one.id) }.semantics(true) { selected = me in one.voters }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (hasVoted && !poll.isChecklist) Text("${(poll.share(one) * 100).toInt()}%", Modifier.width(38.dp), style = letters(13, FontWeight.SemiBold), color = Color.White, textAlign = TextAlign.End) else Choice(isDone, 22.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words(one.text, Modifier.weight(1f), letters(16).copy(textDecoration = if (isDone) TextDecoration.LineThrough else null), Color.White)
                    if ((poll.showsVoters || poll.isChecklist) && (hasVoted || poll.isChecklist)) Faces(one.voters.take(3), chat, 18.dp, 6.dp)
                }
                if (hasVoted && !poll.isChecklist) Box(Modifier.fillMaxWidth(poll.share(one).coerceAtLeast(.02f)).height(4.dp).clip(CircleShape).background(if (me in one.voters) Viola.cream else Color(0x73FFFFFF)))
            }
        }
    }
    Text(
        if (poll.isChecklist) "${poll.options.count { it.voters.isNotEmpty() }} of ${poll.options.size} done" else if (poll.voters.isEmpty()) "No votes yet" else "${poll.voters.size} ${if (poll.voters.size == 1) "vote" else "votes"}",
        Modifier.fillMaxWidth(), style = letters(14), color = ChatLook.soft, textAlign = TextAlign.Center,
    )
}
