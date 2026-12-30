package com.violakrd.workspace.ui.notes

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.Note
import com.violakrd.workspace.core.Notes
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun NotesScreen(person: SignedIn, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val model = person.notes
    var gone by remember { mutableStateOf<Note?>(null) }
    LaunchedEffect(model) { model.list.refresh() }
    NotesContent(model.shown, model.list.error, model::isUnsaved, onBack, onNew = { onOpen(model.create()) }, onOpen = { onOpen(it.id) }, onDelete = { gone = it }, onRetry = { model.list.refresh() })
    gone?.let { note ->
        Question("Delete this note?", { Words(note.title.ifBlank { "Its text, drawing and files go with it." }) }, yes = "Delete", isDanger = true, onNo = { gone = null }) { gone = null; model.delete(note) }
    }
}

private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val fullDay = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val hour = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

@Composable
fun NotesContent(
    notes: Notes?, problem: String?, isUnsaved: (String) -> Boolean, onBack: () -> Unit, onNew: () -> Unit, onOpen: (Note) -> Unit, onDelete: (Note) -> Unit, onRetry: () -> Unit,
    now: Instant = remember { Instant.now() },
) {
    val room = LocalRoom.current
    var search by rememberSaveable { mutableStateOf("") }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
            Header("Notes", onBack = onBack)
            if (notes == null) {
                if (problem != null) Quiet(Icons.Offline, "Your notes could not be loaded", problem, retry = onRetry) else Waiting()
                return@Column
            }
            val groups = remember(notes, search, now) { notes.groups(search, now) }
            LazyColumn(
                Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 8.dp, room.calculateBottomPadding() + 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (notes.notes.isNotEmpty()) item("search") { OutlinedTextField(
                    search, { search = it.take(100) }, Modifier.fillMaxWidth(), placeholder = { Text("Search notes", color = Viola.faint) }, visualTransformation = com.violakrd.workspace.ui.theme.brandLetters(),
                    leadingIcon = { Icon(Icons.Search, null, Modifier.size(20.dp), Viola.quiet) }, singleLine = true, shape = CircleShape,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Viola.cream, unfocusedBorderColor = Viola.line, cursorColor = Viola.cream),
                ) }
                if (problem != null) item("old") { OldNews(problem) }
                if (notes.notes.isEmpty()) item("none") { Quiet(Icons.Note, "A little space for your ideas", "Only you can see your notes.") }
                else if (groups.isEmpty()) item("nothing") { Quiet(Icons.Search, "Nothing found") }
                for ((title, some) in groups) {
                    item(title) { SectionTitle(title, Modifier.fillMaxWidth().widthIn(max = 720.dp).padding(top = 8.dp), some.size) }
                    items(some, key = { it.id }) { NoteRow(it, isUnsaved(it.id), now, { onOpen(it) }) { onDelete(it) } }
                }
            }
        }
        if (notes != null) MainButton("New note", Modifier.align(Alignment.BottomCenter).padding(bottom = room.calculateBottomPadding() + 10.dp), icon = Icons.Compose, onClick = onNew)
    }
}

@Composable
private fun NoteRow(note: Note, isUnsaved: Boolean, now: Instant, onOpen: () -> Unit, onDelete: () -> Unit) = Panel(Modifier.fillMaxWidth().widthIn(max = 720.dp), onClick = onOpen, onLongClick = onDelete, padding = PaddingValues(start = 16.dp, top = 12.dp, end = 6.dp, bottom = 12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            val lines = remember(note.plain) { note.plain.lineSequence().filter { it.isNotBlank() }.take(2).map { it.trim().take(160) }.toList() }
            Paragraph(note.title.ifBlank { lines.firstOrNull() ?: if (note.sketch != null) "Drawing" else "Untitled note" }, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            (if (note.title.isBlank()) lines.getOrNull(1) else lines.firstOrNull())?.let { Paragraph(it, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, maxLines = 1) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val at = (note.moment ?: Instant.EPOCH).atZone(ZoneId.systemDefault())
                val today = LocalDate.ofInstant(now, ZoneId.systemDefault())
                Text(at.format(if (at.toLocalDate() == today) hour else if (at.year == today.year) shortDay else fullDay), style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
                if (note.sketch != null) Icon(Icons.Pencil, "Has a drawing", Modifier.size(13.dp), Viola.quiet)
                if (note.files.isNotEmpty()) { Icon(Icons.Clip, "Files", Modifier.size(13.dp), Viola.quiet); Text("${note.files.size}", style = MaterialTheme.typography.labelSmall, color = Viola.quiet) }
                if (isUnsaved) Text("Not saved yet", style = MaterialTheme.typography.labelSmall, color = Viola.late)
            }
        }
        IconButton(onClick = onDelete) { Icon(Icons.Trash, "Delete note", Modifier.size(19.dp), Viola.quiet) }
    }
}
