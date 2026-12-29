package com.violakrd.workspace.ui.spaces

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.shownName
import com.violakrd.workspace.ui.notes.RichCursor
import com.violakrd.workspace.ui.notes.RichField
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import java.time.Instant

@Composable
fun TextForm(person: SignedIn, model: BoardModel, card: BoardCard?, spot: Spot, onClose: () -> Unit) {
    // The card as it was when the writing began. What others change in the meantime is not covered.
    val first = remember { card }
    val start = remember { BoardText.read(first?.words.orEmpty()) }
    val cursor = remember { RichCursor(start) }
    var asks by remember { mutableStateOf(false) }
    var isSaved by remember { mutableStateOf(false) }
    val isChanged = cursor.note != start
    FormSheet(
        first?.shownTitle ?: "Add text", "Save", { if (first == null && cursor.note.text.isBlank()) "Write something first." else if (BoardText.write(cursor.note).length > 10_000) "This is too long. A card holds 10,000 letters." else null }, person,
        if (first == null) "The text is on the board." else "The card is saved.",
        {
            val words = BoardText.write(cursor.note)
            if (first == null) model.addText(words, spot) else if (isChanged) model.write(first, words)
            isSaved = true
        }, { if (isChanged && !isSaved) asks = true else onClose() },
    ) { TextFields(cursor) }
    if (asks) Question("Leave without saving?", { Text("What you wrote here is lost.") }, yes = "Leave", no = "Stay", isDanger = true, onNo = { asks = false }, onYes = onClose)
}

@Composable
fun TextFields(cursor: RichCursor) = Panel(Modifier.fillMaxWidth()) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((mark, icon, words) in listOf(Triple(Mark.BOLD, Icons.Bold, "Bold"), Triple(Mark.ITALIC, Icons.Italic, "Italic")))
                RoundButton(icon, words, size = 42.dp, tint = if (cursor.has(mark)) Viola.cream else Viola.quiet) { cursor.mark(mark) }
        }
        RichField(cursor, "Words of the card", MaterialTheme.typography.bodyLarge, Modifier.fillMaxWidth().heightIn(min = 220.dp), hint = "Write an idea…", onFocus = {}) {}
    }
}

@Composable
fun ReferenceForm(person: SignedIn, model: BoardModel, card: BoardCard?, spot: Spot, onClose: () -> Unit) {
    var files by remember { mutableStateOf(emptyList<Chosen>()) }
    var link by rememberSaveable { mutableStateOf("") }
    // What already arrived when a later part failed, so a second try does not send it twice.
    var made by rememberSaveable { mutableStateOf(card?.id) }
    val sent = remember { mutableSetOf<Uri>() }
    var step by remember { mutableStateOf<String?>(null) }
    FormSheet(
        if (card == null) "Add files or links" else "Add to “${card.shownTitle}”", "Add",
        {
            when {
                files.isEmpty() && link.isBlank() -> "Add a file or a link."
                files.any { it.upload.size > WorkLimits.FILE_SIZE } -> "Each file must be 50 MB or smaller."
                link.isNotBlank() && !link.trim().startsWith("https://") && !link.trim().startsWith("http://") -> "The link needs to start with https://."
                else -> null
            }
        },
        person, "It is on the board.",
        {
            try {
                val id = made ?: model.addReference(spot).also { made = it }
                files.forEachIndexed { place, file ->
                    if (file.address !in sent) {
                        step = if (files.size > 1) "Sending file ${place + 1} of ${files.size}…" else "Sending the file…"
                        model.attach(id, file.upload)
                        sent += file.address
                    }
                }
                if (link.isNotBlank()) { step = "Adding the link…"; model.attach(id, link) }
            } finally { step = null; model.page.refresh() }
        }, onClose,
    ) { ReferenceFields(files, { files = it }, link, { link = it }, step) }
}

@Composable
fun ReferenceFields(files: List<Chosen>, onFiles: (List<Chosen>) -> Unit, link: String, onLink: (String) -> Unit, step: String?) {
    if (step != null) Text(step, style = MaterialTheme.typography.bodyMedium, color = Viola.cream)
    Group("Files") {
        UploadRows(files, 20, asTheyAre = true, onChange = onFiles)
        Text("Up to 20 files, 50 MB each.", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    }
    Panel(Modifier.fillMaxWidth()) { Field("Link", link, { onLink(it.take(2048)) }, hint = "https://", keyboard = KeyboardType.Uri) }
}

@Composable
fun TaskForm(person: SignedIn, model: BoardModel, page: BoardPage, changed: Pair<WorkspaceTask, BoardCard>?, spot: Spot, onClose: () -> Unit) {
    var task by remember { mutableStateOf(Clock.local(Instant.now()).toLocalDate().let { today -> changed?.let { BoardTask.of(it.first, today) } ?: BoardTask(workTypeId = page.workTypes.firstOrNull()?.id, day = today) }) }
    FormSheet(
        if (changed == null) "New task" else "Edit the task", if (changed == null) "Create" else "Save", { task.problem }, person,
        if (changed == null) "The task is on the board and in the calendar." else "The task is changed.", { model.save(task, changed?.second, spot) }, onClose,
    ) { TaskFields(task, page) { task = it } }
}

@Composable
fun TaskFields(task: BoardTask, page: BoardPage, onChange: (BoardTask) -> Unit) = Group {
    ChoiceRow("Client", page.clients.asOptions(), setOfNotNull(task.clientId)) { onChange(task.copy(clientId = it.first())) }
    ChoiceRow("Person", page.employees.asOptions(), setOfNotNull(task.personId)) { onChange(task.copy(personId = it.first())) }
    Chips(page.workTypes.map { it.id to it.shownName }, task.workTypeId) { onChange(task.copy(workTypeId = it)) }
    DayRow("Day", task.day) { onChange(task.copy(day = it)) }
}
