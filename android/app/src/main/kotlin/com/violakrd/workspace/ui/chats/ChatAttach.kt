package com.violakrd.workspace.ui.chats

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.MainButton
import com.violakrd.workspace.ui.parts.rememberPhotoTaker
import com.violakrd.workspace.ui.stories.MapSpot
import com.violakrd.workspace.ui.stories.PlaceMap
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch

internal enum class AttachPart(val title: String, val icon: ImageVector) { Gallery("Gallery", Icons.Pictures), File("File", Icons.Page), Location("Location", Icons.Pin), Checklist("Checklist", Icons.CheckAll) }
private const val MOST = 10

/** Pictures and films go in one message, each other file in its own. */
internal fun messagesOf(media: List<ChatMedia>, words: String = ""): List<ChatMessage> {
    val (seen, others) = media.partition { it.isSeen }
    return listOfNotNull(if (seen.isEmpty()) null else ChatMessage(from = null, text = words.trim(), media = seen)) + others.map { ChatMessage(from = null, media = listOf(it)) }
}

/** Those that can be sent. Why one cannot is said once, and the others go all the same. True when there was such a one. */
private suspend fun readable(person: SignedIn, all: List<Uri>, read: suspend (Uri) -> ChatMedia?): Pair<List<ChatMedia>, Boolean> {
    var refused: String? = null
    val media = all.mapNotNull { try { read(it) } catch (error: Refused) { refused = error.message; null } }
    refused?.let { person.tell(it, isProblem = true) }
    return media to (refused != null)
}

/** What can be sent beside words: four parts on top, the chosen one under them. */
@Composable
internal fun AttachSheet(person: SignedIn, chat: Chat, onClose: () -> Unit, onSend: (List<ChatMessage>) -> Unit) = ChatSheet("Share", "To ${chat.name}", onClose, share = .82f) { AttachBody(person, chat, AttachPart.Gallery, onSend) }

@Composable
internal fun ColumnScope.AttachBody(person: SignedIn, chat: Chat, start: AttachPart, onSend: (List<ChatMessage>) -> Unit) {
    var part by remember { mutableStateOf(start) }
    Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp)) { for (one in AttachPart.entries) ChatKey(one.title, one.icon, Modifier.weight(1f), part == one) { part = one } }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        when (part) {
            AttachPart.Gallery -> GalleryPart(person) { media, words -> onSend(messagesOf(media, words)) }
            AttachPart.File -> FilePart(person, chat, { part = AttachPart.Gallery }) { onSend(messagesOf(it)) }
            AttachPart.Location -> LocationPart(person) { onSend(listOf(ChatMessage(from = null, spot = it))) }
            AttachPart.Checklist -> ChecklistPart { onSend(listOf(ChatMessage(from = null, poll = it))) }
        }
    }
}

@Composable
private fun BoxScope.GalleryPart(person: SignedIn, onSend: (List<ChatMedia>, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(emptyList<Uri>()) }
    var words by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    val gallery = rememberLauncherForActivityResult(PickMultipleVisualMedia(MOST)) { picked = (picked + it).distinct().take(MOST) }
    val camera = rememberPhotoTaker(person, "chat") { shot -> scope.launch { ChatFiles.photo(shot.address, context)?.let { onSend(listOf(it), "") } ?: person.tell("This photo could not be read.", isProblem = true) } }
    fun isFilm(one: Uri) = context.contentResolver.getType(one)?.startsWith("video") == true
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 90.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(span = { GridItemSpan(2) }) { BigKey("Photos and videos", if (picked.isEmpty()) "Choose up to $MOST" else "${picked.size} of $MOST chosen", Icons.Pictures) { gallery.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) } }
        item { BigKey("Camera", null, Icons.Camera, camera) }
        itemsIndexed(picked, { _, one -> one.toString() }) { place, one ->
            Box(Modifier.animateItem().aspectRatio(1f).clip(RoundedCornerShape(22.dp)).background(ChatLook.other).border(3.dp, Viola.cream, RoundedCornerShape(22.dp)).clickable(onClickLabel = "Take away") { picked = picked - one }) {
                val still by produceState<Any?>(null, one) { value = if (isFilm(one)) ChatFiles.still(one, context) else one }
                AsyncImage(still, if (isFilm(one)) "Video" else "Photo", Modifier.fillMaxSize().padding(3.dp).clip(RoundedCornerShape(19.dp)), contentScale = ContentScale.Crop)
                Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(25.dp).clip(CircleShape).background(Viola.cream), Alignment.Center) { Text("${place + 1}", style = letters(13, FontWeight.Bold), color = Viola.onCream) }
                if (isFilm(one)) Icon(Icons.Play, null, Modifier.align(Alignment.BottomEnd).padding(11.dp).size(18.dp), Color.White)
            }
        }
    }
    if (picked.isNotEmpty()) Row(Modifier.align(Alignment.BottomCenter).padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(ChatLook.cards[1]).padding(horizontal = 16.dp, vertical = 11.dp)) { ChatField(words, "Add a caption", { words = it }, Modifier.fillMaxWidth(), lines = 4, most = 1000) }
        Box(Modifier.size(44.dp).clip(CircleShape).background(Viola.cream).clickable(!isBusy, role = Role.Button) {
            isBusy = true
            scope.launch {
                val (media, refused) = readable(person, picked) { if (isFilm(it)) ChatFiles.film(it, context, person.chats.limits) else ChatFiles.photo(it, context) }
                isBusy = false
                if (media.isEmpty() && refused) picked = emptyList() else if (media.isEmpty()) person.tell("These could not be read.", isProblem = true) else onSend(media, words)
            }
        }.semantics { contentDescription = "Send ${picked.size}" }, Alignment.Center) { if (isBusy) CircularProgressIndicator(Modifier.size(20.dp), Viola.onCream, 2.dp) else Icon(Icons.Up, null, Modifier.size(21.dp), Viola.onCream) }
    }
}

@Composable
private fun BigKey(title: String, words: String?, icon: ImageVector, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(ChatLook.round)).background(ChatLook.cards[0]).clickable(role = Role.Button, onClick = onClick).padding(16.dp), Arrangement.SpaceBetween,
) {
    Icon(icon, null, Modifier.size(27.dp), Viola.cream)
    Column { Text(title, style = letters(16, FontWeight.Medium), color = Color.White, maxLines = 1); if (words != null) Text(words, style = letters(13), color = ChatLook.soft, maxLines = 1) }
}

/** Files of the phone, and the ones that were sent here before. */
@Composable
private fun FilePart(person: SignedIn, chat: Chat, onPhotos: () -> Unit, onSend: (List<ChatMedia>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(OpenMultipleDocuments()) { all ->
        if (all.isNotEmpty()) scope.launch { readable(person, all.take(MOST)) { ChatFiles.file(it, context, person.chats.limits) }.let { (files, refused) -> if (files.isNotEmpty()) onSend(files) else if (!refused) person.tell("This file could not be read.", isProblem = true) } }
    }
    val before = remember(person.chats.messages(chat.id)) { person.chats.messages(chat.id).asReversed().flatMap { one -> one.media.filter { it.waiting == null && (it.kind == ChatMedia.Kind.File || it.kind == ChatMedia.Kind.Music) }.map { it to one.at } } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 30.dp)) {
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Box(Modifier.weight(1f)) { BigKey("Choose a file", null, Icons.Folder) { pick.launch(arrayOf("*/*")) } }; Box(Modifier.weight(1f)) { BigKey("From the gallery", null, Icons.Picture, onPhotos) } } }
        if (before.isNotEmpty()) item { Text("In this chat", Modifier.padding(start = 6.dp, top = 22.dp, bottom = 10.dp), style = letters(23, FontWeight.Bold), color = Color.White) }
        items(before, { it.first.id }) { (file, at) ->
            val isFirst = file === before.first().first; val isLast = file === before.last().first
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(if (isFirst) 28.dp else 0.dp, if (isFirst) 28.dp else 0.dp, if (isLast) 28.dp else 0.dp, if (isLast) 28.dp else 0.dp)).background(ChatLook.cards[0]).clickable(role = Role.Button) { onSend(listOf(file.again)) }.padding(horizontal = 12.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(Viola.cream), Alignment.Center) { Icon(if (file.kind == ChatMedia.Kind.File) Icons.Page else Icons.Play, null, Modifier.size(20.dp), Viola.onCream) }
                Column(Modifier.weight(1f)) {
                    Words(file.name ?: "File", style = letters(16, FontWeight.SemiBold), color = Color.White, maxLines = 1)
                    Text("${ChatWords.size(file.bytes)} • ${ChatWords.moment(at)}", style = letters(14), color = ChatLook.soft, maxLines = 1)
                }
            }
        }
    }
}

/** The map under a fixed pin. */
@Composable
private fun LocationPart(person: SignedIn, onSend: (ChatSpot) -> Unit) {
    var name by remember { mutableStateOf("") }
    // It begins in Erbil.
    val map = remember { MapSpot(36.1911, 44.0092, 13f) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(ChatLook.cards[0])) { PlaceMap(map, moves = true, client = person.graph.tiles, words = "Move the map under the pin", modifier = Modifier.fillMaxSize()) }
        Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape).background(ChatLook.cards[0]).padding(horizontal = 16.dp), Alignment.CenterStart) { ChatField(name, "Name of the place", { name = it }, Modifier.fillMaxWidth(), most = 80) }
            GlassCircle(Icons.Up, "Send this place", look = Glassy.Main) { onSend(ChatSpot(map.lat, map.lng, name.trim())) }
        }
    }
}

@Composable
private fun ChecklistPart(onSend: (ChatPoll) -> Unit) {
    var title by remember { mutableStateOf("") }
    val tasks = remember { mutableStateListOf("") }
    val list = ChatPoll.of(title.trim(), tasks.toList(), isChecklist = true)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 30.dp), Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) { ChatField(title, "What is it for?", { title = it }, Modifier.fillMaxWidth(), letters(22, FontWeight.SemiBold), lines = 4, most = 250) }
        tasks.forEachIndexed { place, task ->
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(20.dp)).background(ChatLook.cards[0]).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(if (task.isEmpty()) Icons.Plus else Icons.Circle, null, Modifier.size(19.dp), Viola.cream)
                // There is always one empty row at the end until twelve are written.
                ChatField(task, if (place == tasks.lastIndex) "Add a task" else "Task", { tasks[place] = it; if (tasks.last().isNotEmpty() && tasks.size < ChatPoll.MOST) tasks += "" }, Modifier.weight(1f), most = 100, action = androidx.compose.ui.text.input.ImeAction.Next)
            }
        }
        Text("You can add ${ChatPoll.MOST - list.options.size} more tasks.", Modifier.padding(start = 6.dp), style = letters(13), color = ChatLook.soft)
        MainButton("Send", Modifier.fillMaxWidth(), enabled = list.isReady) { onSend(list) }
    }
}
