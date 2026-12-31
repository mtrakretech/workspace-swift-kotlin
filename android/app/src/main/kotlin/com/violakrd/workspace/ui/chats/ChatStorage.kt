package com.violakrd.workspace.ui.chats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.MainButton
import com.violakrd.workspace.ui.parts.Question
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words

private val ChatUsage.Part.color: Color get() = when (this) {
    ChatUsage.Part.Photos -> Color(0xFFE6B455); ChatUsage.Part.Videos -> Color(0xFF6FC7C0); ChatUsage.Part.Voices -> Color(0xFFE98A9F); ChatUsage.Part.Files -> Color(0xFF8FB4F5)
}

@Composable
internal fun ChatStorageSheet(person: SignedIn, onClose: () -> Unit) = ChatSheet("Storage", "Files of chats on this phone", onClose) { ChatStorageBody(person) }

/** What the chats keep on this phone: by kind, by chat, and for how long. */
@Composable
internal fun ColumnScope.ChatStorageBody(person: SignedIn) {
    val shelf = person.graph.shelf
    val desk = person.chats
    val view = LocalView.current
    val usage = shelf.usage
    val chats = usage.chats.mapNotNull { (id, bytes) -> desk.chat(id)?.let { it to bytes } }
    var keep by remember { mutableStateOf(shelf.keep) }
    /** The chat whose files should go, or an empty name for all. */
    var clearing by remember { mutableStateOf<String?>(null) }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 24.dp)) {
        UsageRing(usage, shelf.limit, Modifier.align(Alignment.CenterHorizontally))
        Column(Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(ChatLook.round)).background(ChatLook.cards[0]).padding(horizontal = 16.dp, vertical = 4.dp)) {
            for ((part, bytes) in usage.parts) Row(Modifier.fillMaxWidth().height(48.dp).semantics(true) {}, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Box(Modifier.size(11.dp).clip(CircleShape).background(part.color))
                Text(part.name, Modifier.weight(1f), style = letters(16.5f, FontWeight.Medium), color = Color.White, maxLines = 1)
                Text(usage.share(bytes), style = letters(14), color = ChatLook.faint, maxLines = 1)
                Text(sizeOf(bytes), style = letters(15), color = ChatLook.soft, maxLines = 1)
            }
        }
        Small("Your limit is ${shelf.limit} GB. Only an administrator can change it. At least 5 GB of the phone always stay free.")
        Title("Keep media")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (one in KeepMedia.entries) Box(
                Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(20.dp)).background(if (one == keep) Viola.cream else ChatLook.cards[0]).clickable(role = Role.RadioButton) { view.tick(); keep = one; shelf.keep = one }.semantics { selected = one == keep }, Alignment.Center,
            ) { Text(one.title, style = letters(15.5f, FontWeight.Medium), color = if (one == keep) Viola.onCream else Color.White, maxLines = 1) }
        }
        Small("Files that you did not open for this long leave the phone. They stay in Viola cloud.")
        Title("Chats")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(ChatLook.round)).background(ChatLook.cards[0])) {
            if (chats.isEmpty()) Box(Modifier.fillMaxWidth().height(64.dp), Alignment.Center) { Text("No files on this phone yet", style = letters(15), color = ChatLook.soft) }
            for ((chat, bytes) in chats) Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                ChatFace(chat, 42.dp)
                Column(Modifier.weight(1f)) { Words(chat.name, style = letters(16.5f, FontWeight.Medium), color = Color.White, maxLines = 1); Text(sizeOf(bytes), style = letters(14), color = ChatLook.soft, maxLines = 1) }
                // The capsule is small, and the finger has the whole height of the row.
                Box(Modifier.fillMaxHeight().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Button) { view.tick(); clearing = chat.id }.semantics { contentDescription = "Clear the files of ${chat.name}" }, Alignment.Center) {
                    Box(Modifier.height(32.dp).clip(CircleShape).background(Viola.cream.copy(alpha = .16f)).padding(horizontal = 14.dp), Alignment.Center) { Text("Clear", style = letters(14.5f, FontWeight.SemiBold), color = Viola.cream, maxLines = 1) }
                }
            }
        }
        MainButton("Clear all", Modifier.fillMaxWidth().padding(top = 24.dp), enabled = usage.all > 0) { clearing = "" }
    }
    clearing?.let { id ->
        val name = desk.chat(id)?.name
        Question(if (name != null) "Clear the files of “$name”?" else "Clear the files of all chats?", { Text("They leave this phone only. They stay in Viola cloud and come back when you open them.", color = ChatLook.soft) }, "Clear", isDanger = true, onNo = { clearing = null }) { clearing = null; shelf.clear(id.ifEmpty { null }) }
    }
}

private fun sizeOf(bytes: Long) = if (bytes == 0L) "0 MB" else ChatWords.size(bytes)
@Composable
private fun Small(words: String) = Text(words, Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp), style = letters(13), color = ChatLook.soft)
@Composable
private fun Title(words: String) = Text(words, Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp).semantics { heading() }, style = letters(23, FontWeight.Bold), color = Color.White)

@Composable
private fun UsageRing(usage: ChatUsage, limit: Int, modifier: Modifier) = Box(modifier.size(196.dp).semantics(true) {}, Alignment.Center) {
    Canvas(Modifier.matchParentSize()) {
        val wide = 22.dp.toPx(); val from = Offset(wide / 2, wide / 2); val inside = Size(size.width - wide, size.height - wide)
        val shown = usage.parts.filter { it.second > 0 }
        if (shown.isEmpty()) drawArc(Color(0x1AFFFFFF), 0f, 360f, false, from, inside, style = Stroke(wide))
        val gap = if (shown.size > 1) 2f else 0f
        var at = -90f
        for ((part, bytes) in shown) {
            val way = 360f * bytes / usage.all
            // Also a very small part is seen.
            drawArc(part.color, at + gap / 2, (way - gap).coerceAtLeast(.8f), false, from, inside, style = Stroke(wide))
            at += way
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(sizeOf(usage.all), style = letters(32, FontWeight.Bold), color = Color.White, maxLines = 1)
        Text("of $limit GB", style = letters(15), color = ChatLook.soft, maxLines = 1)
    }
}
