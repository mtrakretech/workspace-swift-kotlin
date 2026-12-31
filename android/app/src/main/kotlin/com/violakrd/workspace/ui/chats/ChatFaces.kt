package com.violakrd.workspace.ui.chats

import androidx.compose.animation.*
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.parts.LocalFileAddress
import com.violakrd.workspace.ui.parts.Logo
import com.violakrd.workspace.ui.parts.Portrait
import com.violakrd.workspace.ui.parts.initials
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.ViolaLogo
import com.violakrd.workspace.ui.theme.Words
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The picture of a chat. A client's logo stands whole inside its circle and is never cut. */
@Composable
internal fun ChatFace(chat: Chat, size: Dp, modifier: Modifier = Modifier) = Box(modifier.size(size).clearAndSetSemantics {}, Alignment.Center) {
    if (chat.hasOwnPhoto) ChatPicture(chat.photo!!, Modifier.fillMaxSize().clip(CircleShape)) else when (chat.kind) {
        Chat.Kind.Team -> Box(Modifier.fillMaxSize().clip(CircleShape).background(Viola.cream), Alignment.Center) { Icon(ViolaLogo, null, Modifier.size(size * .5f), Viola.onCream) }
        Chat.Kind.Client -> Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0x26FFFFFF)), Alignment.Center) { Logo(chat.photo, chat.name, size * .62f) }
        Chat.Kind.Group -> {
            val color = ChatLook.name(chat.id.sumOf { it.code })
            Box(Modifier.fillMaxSize().clip(CircleShape).background(Brush.verticalGradient(listOf(color, lerp(color, Color.Black, .4f)))), Alignment.Center) {
                Words(initials(chat.name), style = letters(size.value * .36f, FontWeight.SemiBold), color = Color.White, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun PersonFace(one: ChatPerson?, name: String, size: Dp, modifier: Modifier = Modifier) = Portrait(one?.photo, name, size, modifier, ring = Color.Transparent, fill = ChatLook.face)

/** A picture of a chat, from the server or from this phone while it is on its way. It fills its place. */
@Composable
internal fun ChatPicture(address: String, modifier: Modifier = Modifier, words: String? = null) {
    val full = if (address.startsWith("file:")) address else LocalFileAddress.current(address)
    Box(modifier.background(ChatLook.cards[0])) { AsyncImage(full, words, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
}

/** One tick when it was sent, two when somebody has seen it. */
@Composable
internal fun Ticks(message: ChatMessage, color: Color, modifier: Modifier = Modifier) = when (message.state) {
    ChatMessage.State.Sending -> Icon(Icons.Clock, "Sending", modifier.size(11.dp), color)
    ChatMessage.State.Failed -> Icon(Icons.Warning, "Not sent", modifier.size(13.dp), Viola.late)
    ChatMessage.State.Sent -> {
        val isSeen = message.seen.isNotEmpty()
        Canvas(modifier.size(if (isSeen) 15.dp else 10.dp, 8.dp).semantics { contentDescription = if (isSeen) "Seen" else "Sent" }) {
            val d = 1.dp.toPx(); val high = size.height
            val path = Path().apply {
                moveTo(.5f * d, high * .55f); lineTo(3.4f * d, high - .5f * d); lineTo(9.4f * d, .5f * d)
                if (isSeen) { moveTo(7.2f * d, high - 1.6f * d); lineTo(8.2f * d, high - .5f * d); lineTo(14.4f * d, .5f * d) }
            }
            drawPath(path, color, style = Stroke(1.3f * d, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** The chat's picture with some of its people floating around it. */
@Composable
internal fun FaceCloud(chat: Chat, size: Dp) = Box(Modifier.fillMaxWidth().height(size).clearAndSetSemantics {}, Alignment.Center) {
    // Across, down and size, all as parts of the big picture.
    val places = listOf(Triple(-.9f, .2f, .48f), Triple(.9f, -.32f, .42f), Triple(-.92f, -.37f, .38f), Triple(.94f, .26f, .36f), Triple(-1.32f, -.14f, .26f), Triple(1.34f, .04f, .24f))
    for ((one, place) in chat.people.take(6).zip(places)) PersonFace(one, one.name, size * place.third, Modifier.offset(size * place.first, size * place.second))
    ChatFace(chat, size)
}

@Composable
internal fun PersonRow(one: ChatPerson, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
    PersonFace(one, one.name, 44.dp)
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Words(one.name, style = letters(16.5f, FontWeight.Medium), color = Color.White, maxLines = 1)
        Text(ChatWords.presence(one), style = letters(14), color = if (one.isOnline) Viola.cream else ChatLook.soft, maxLines = 1)
    }
}

/** The last words of a chat, after the small face of who wrote them. */
@Composable
internal fun ChatPreview(chat: Chat, draft: String, me: Int, modifier: Modifier = Modifier, doing: ChatDoing.Group? = null) = Row(modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
    val last = chat.last
    if (doing != null) DoingPill(doing) else if (draft.isNotBlank()) {
        Text("Draft:", style = letters(15), color = Viola.late)
        Words(draft.replace('\n', ' '), style = letters(15), color = ChatLook.soft, maxLines = 1)
    } else if (last != null) {
        last.from?.let { from ->
            val name = if (from == me) "You" else last.writer(chat)
            PersonFace(chat.person(from), chat.person(from)?.name ?: name, 20.dp, Modifier.clearAndSetSemantics { contentDescription = name })
        }
        if (last.forwardedFrom != null) Icon(Icons.Forward, null, Modifier.size(13.dp), ChatLook.faint)
        for (one in last.media.filter { it.isSeen }.take(3)) ChatPicture(one.preview ?: one.address, Modifier.size(18.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)))
        if (last.media.firstOrNull()?.kind == ChatMedia.Kind.Voice) Icon(Icons.Mic, null, Modifier.size(14.dp), ChatLook.faint)
        Words(last.summary, style = letters(15), color = ChatLook.soft, maxLines = 1)
    }
}

/** What somebody does right now, as a small moving sign: dots that roll for words, a voice that swings, an arrow that rises. */
@Composable
internal fun DoingMark(what: ChatDoing.What, size: Dp) {
    val now by rememberInfiniteTransition(label = "doing").animateFloat(0f, 600f, infiniteRepeatable(tween(600_000, easing = LinearEasing)), label = "seconds")
    Canvas(Modifier.size(size * 1.5f, size).clearAndSetSemantics {}) {
        val unit = this.size.height
        when (what) {
            // One after the other they hop and rest until the next round.
            ChatDoing.What.Typing -> {
                val wide = unit * .32f; val step = (this.size.width - wide) / 2
                for (dot in 0..2) {
                    val part = (now / 1.15f - dot * .13f).mod(1f)
                    val hop = if (part < .45f) sin(part / .45f * PI.toFloat()) else 0f
                    drawCircle(Viola.cream.copy(alpha = .45f + .55f * hop), wide / 2, Offset(wide / 2 + dot * step, unit / 2 + unit * .12f - hop * unit * .3f))
                }
            }
            ChatDoing.What.Recording, ChatDoing.What.Voice -> {
                val wide = unit * .15f; val step = (this.size.width - wide) / 4
                for (bar in 0..4) {
                    val swing = abs(sin(now * (3.1f + bar % 3 * .9f) + bar * 1.7f)); val high = unit * (.24f + .72f * swing)
                    drawRoundRect(Viola.cream.copy(alpha = .6f + .4f * swing), Offset(bar * step, (unit - high) / 2), Size(wide, high), CornerRadius(wide / 2))
                }
            }
            // In a ring that goes round, an arrow comes up from below and leaves at the top.
            ChatDoing.What.Photo, ChatDoing.What.Video, ChatDoing.What.File -> {
                val line = maxOf(1.4.dp.toPx(), unit * .1f); val round = unit / 2 - line / 2
                val stroke = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawArc(Viola.cream, (now * 230f).mod(360f), 240f, false, Offset(center.x - round, center.y - round), Size(round * 2, round * 2), style = stroke)
                val part = (now / 1.2f).mod(1f); val high = round * .5f; val y = center.y + (.5f - part) * round * 1.1f
                drawPath(Path().apply { moveTo(center.x, y + high); lineTo(center.x, y - high); moveTo(center.x - high * .8f, y - high * .2f); lineTo(center.x, y - high); lineTo(center.x + high * .8f, y - high * .2f) }, Viola.cream.copy(alpha = sin(part * PI.toFloat()).coerceIn(0f, 1f)), style = stroke)
            }
        }
    }
}

/** "Sara is typing" behind its sign, in place of what stands there otherwise. */
@Composable
internal fun DoingLine(group: ChatDoing.Group, size: Float = 15f, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
    DoingMark(group.what, (size * .95f).dp)
    Words(group.words, style = letters(size, FontWeight.Medium), color = Viola.cream, maxLines = 1)
}

/** On a card in the list: the faces, the sign and the words in one small light field. It is higher than the line and moves nothing. */
@Composable
internal fun DoingPill(group: ChatDoing.Group) = Box(Modifier.height(22.dp).wrapContentHeight(unbounded = true).offset(y = (-5).dp)) {
    Row(Modifier.heightIn(min = 30.dp).clip(CircleShape).background(Viola.cream.copy(alpha = .13f)).padding(start = 4.dp, end = 13.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        DoingFaces(group.people, 22.dp)
        DoingLine(group)
    }
}

/** Under the last message, where the next one will come: a bubble with the sign in it for each thing that is being done. */
@Composable
internal fun DoingBubbles(groups: List<ChatDoing.Group>) = Column {
    for (what in ChatDoing.What.entries) {
        val group = groups.firstOrNull { it.what == what }
        var shown by remember { mutableStateOf(group) }
        if (group != null) shown = group
        AnimatedVisibility(group != null, enter = expandVertically(spring(.9f, 420f)) + fadeIn() + scaleIn(initialScale = .6f, transformOrigin = TransformOrigin(0f, 1f)), exit = shrinkVertically(spring(.95f, 500f)) + fadeOut()) {
            shown?.let { DoingBubble(it) }
        }
    }
}

@Composable
private fun DoingBubble(group: ChatDoing.Group) = Row(
    Modifier.padding(top = 9.dp).height(44.dp).clip(RoundedCornerShape(22.dp)).background(ChatLook.other).padding(start = 9.dp, end = 17.dp).clearAndSetSemantics { contentDescription = group.words }, Arrangement.spacedBy(11.dp), Alignment.CenterVertically,
) {
    DoingFaces(group.people, 26.dp)
    DoingMark(group.what, 20.dp)
    val words = when (group.what) {
        ChatDoing.What.Typing -> null
        ChatDoing.What.Recording -> "Recording"
        ChatDoing.What.Photo -> "Photo"
        ChatDoing.What.Video -> "Video"
        ChatDoing.What.File -> "File"
        ChatDoing.What.Voice -> "Voice message"
    }
    if (words != null) Text(words, style = letters(15, FontWeight.Medium), color = ChatLook.soft, maxLines = 1)
}

@Composable
private fun DoingFaces(people: List<ChatPerson>, size: Dp) = Row(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(size * -.32f)) { for (one in people.take(3)) PersonFace(one, one.name, size) }

/** A tap beside the field takes the keyboard away. What lies under the finger still gets its tap. */
@Composable
internal fun Modifier.tapHidesKeyboard(also: () -> Unit = {}): Modifier {
    val focus = LocalFocusManager.current
    val now by rememberUpdatedState(also)
    return pointerInput(focus) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            while (true) {
                val one = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if ((one.position - down.position).getDistance() > viewConfiguration.touchSlop || one.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) break
                if (!one.pressed) { focus.clearFocus(); now(); break }
            }
        }
    }
}
