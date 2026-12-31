package com.violakrd.workspace.ui.chats

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.Question
import com.violakrd.workspace.ui.parts.rememberKeeper
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola

internal const val STILL_GOING = "This file is still on its way."

/** What a bubble asks about its files: whether they arrived, whether they are on this phone, and what a finger on them does. */
internal class BubbleFiles(private val desk: ChatDesk, private val chat: String) {
    fun waiting(message: ChatMessage): Int? = desk.waiting(message)
    fun isHere(media: ChatMedia): Boolean = desk.isHere(media)
    fun coming(media: ChatMedia): Int? = desk.coming(media)
    /** To this phone, or not after all. */
    fun fetch(media: ChatMedia) = desk.fetch(media, chat)
    /** Taken back for everybody. */
    fun cancel(message: ChatMessage) = desk.delete(setOf(message.id), chat)
}

/** A circle that fills from the top. */
@Composable
internal fun FileRing(percent: Int, size: Dp, line: Dp, track: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Box(modifier.size(size), Alignment.Center) {
    Canvas(Modifier.matchParentSize()) {
        val wide = line.toPx(); val from = Offset(wide / 2, wide / 2); val inside = Size(this.size.width - wide, this.size.height - wide)
        drawArc(track, 0f, 360f, false, from, inside, style = Stroke(wide))
        if (percent > 0) drawArc(Viola.cream, -90f, 3.6f * percent.coerceAtMost(100), false, from, inside, style = Stroke(wide, cap = StrokeCap.Round))
    }
    content()
}
@Composable
private fun Number(percent: Int, size: Int) = Text("$percent%", style = letters(size, FontWeight.SemiBold).copy(fontFeatureSettings = "tnum"), color = Color.White, maxLines = 1, softWrap = false)

/** Over the picture of a file that is still on its way to the server. */
@Composable
internal fun WaitingCover(percent: Int, isMine: Boolean, onCancel: () -> Unit, modifier: Modifier = Modifier) = Box(modifier.background(Color(0x59000000)), Alignment.Center) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0x73000000)), Alignment.Center) {
            if (percent < 0) Icon(Icons.Triangle, null, Modifier.size(24.dp), Color.White)
            else FileRing(percent, 64.dp, 4.dp, Color(0x40FFFFFF), Modifier.semantics(true) { contentDescription = "On its way" }) { Number(percent, 15) }
        }
        if (percent < 0) Capsule("Could not be prepared") else if (percent >= 100) Capsule("Getting ready") else if (isMine) Capsule("Cancel", onCancel)
    }
}
@Composable
private fun Capsule(words: String, onClick: (() -> Unit)? = null) = Box(
    Modifier.height(30.dp).clip(CircleShape).background(Color(0x80000000)).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(horizontal = 14.dp), Alignment.Center,
) { Text(words, style = letters(13, FontWeight.SemiBold), color = Color.White, maxLines = 1) }

/** In the corner of a video that is not on this phone: how big it is, or how far it has come. */
@Composable
internal fun FetchCapsule(media: ChatMedia, coming: Int?, onClick: () -> Unit) = Row(
    Modifier.clip(CircleShape).background(Color(0x80000000)).clickable(onClickLabel = if (coming == null) "Download" else "Stop", role = Role.Button, onClick = onClick).padding(horizontal = 7.dp, vertical = 3.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
) {
    val style = letters(12, FontWeight.Medium).copy(fontFeatureSettings = "tnum")
    if (coming == null) { Icon(Icons.ArrowDown, "Download", Modifier.size(11.dp), Color.White); Text(ChatWords.size(media.bytes), style = style, color = Color.White, maxLines = 1) }
    else { Text("$coming%", style = style, color = Color.White, maxLines = 1); Icon(Icons.Close, "Stop", Modifier.size(10.dp), Color.White) }
}

/** The round key in front of a file that is on its way, to the server or to this phone. */
@Composable
internal fun FileProgress(percent: Int, isToHere: Boolean) = FileRing(percent, 46.dp, 3.5.dp, Color(0x38FFFFFF)) {
    if (isToHere) Icon(Icons.Close, "Stop", Modifier.size(16.dp), Color.White) else if (percent < 0) Icon(Icons.Triangle, null, Modifier.size(19.dp), Color.White) else Number(percent, 12)
}

/** The second line of a file that others cannot open yet. */
@Composable
internal fun WaitingLine(media: ChatMedia, percent: Int, isMine: Boolean, onCancel: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(if (percent < 0) "Could not be prepared" else if (percent >= 100) "Getting ready" else "On its way • ${ChatWords.size(media.bytes)}", Modifier.weight(1f, fill = false), style = letters(14), color = ChatLook.soft, maxLines = 1)
    if (isMine && percent in 0..99) Text("Cancel", Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onCancel).padding(horizontal = 4.dp, vertical = 3.dp), style = letters(13, FontWeight.SemiBold), color = Viola.cream, maxLines = 1)
}

/** The server could not give a file just now. */
@Composable
internal fun TroubleQuestion(desk: ChatDesk) = desk.trouble?.let { trouble ->
    Question("This file could not be opened", { Text(trouble.words, color = ChatLook.soft) }, "Try again", "Close", onNo = { desk.trouble = null }) { desk.trouble = null; trouble.again() }
}

/** Into the phone's own folder, from here when the file is here already. */
@Composable
internal fun rememberChatSaver(person: SignedIn): (ChatMedia) -> Unit {
    val keep = rememberKeeper(person)
    return { media ->
        val name = media.name?.takeIf { '.' in it } ?: when (media.kind) { ChatMedia.Kind.Video -> "video.mp4"; ChatMedia.Kind.Photo -> "photo.jpg"; else -> "file" }
        keep {
            val downloads = person.graph.downloads
            person.tell("Saving the file.")
            val saved = person.graph.shelf.here(media)?.let { downloads.keep(name, it) } ?: person.workspace.file(media.address)?.let { downloads.keep(it, name) }
            if (saved == null) person.tell("This file could not be saved.", isProblem = true) else person.tell("Saved to Downloads/Viola: $saved")
        }
    }
}

/** What an opened file is read from: this phone, or the server. */
internal fun SignedIn.addressOf(media: ChatMedia): String? = graph.shelf.here(media)?.let { Uri.fromFile(it).toString() } ?: workspace.file(media.address)?.toString()

/** A document opens in the app made for it. When it is not here yet it comes first; a big one then waits for another tap. */
internal fun SignedIn.openDocument(media: ChatMedia, chat: String) {
    val shelf = graph.shelf
    fun show() { shelf.here(media)?.let { file -> shelf.opened(media); graph.downloads.open(file)?.let { tell(it, isProblem = true) } } }
    val address = workspace.file(media.address)
    when {
        shelf.isHere(media) -> show()
        // A small one can always be looked at, also on a phone that is nearly full.
        media.bytes <= SMALL && !shelf.hasRoom(media) && address != null -> openFile(address, media.name ?: "file")
        else -> chats.fetch(media, chat) { if (media.bytes <= SMALL && graph.ahead.isWatched) show() }
    }
}
private const val SMALL = 20L shl 20
