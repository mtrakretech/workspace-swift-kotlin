package com.violakrd.workspace.ui.home

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.ui.theme.LocalWinter
import com.violakrd.workspace.ui.theme.Winter
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.planning.EditForm
import com.violakrd.workspace.ui.planning.ReminderEditor
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.DockIcons
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch
import java.time.Instant

val WorkKind.color: Color get() = when (this) {
    WorkKind.Design -> Viola.design
    WorkKind.Reel -> Viola.reel
    WorkKind.Other -> Viola.quiet
}

val WorkKind.icon get() = when (this) {
    WorkKind.Design -> Icons.Palette
    WorkKind.Reel -> Icons.Video
    WorkKind.Other -> Icons.Briefcase
}

/** The server calls a design a "post"; people here call it a design. */
val WorkType.shownName: String get() = when (slug) {
    "post" -> "Design"
    "over-post" -> "Extra design"
    "over-reel" -> "Extra reel"
    else -> name.ifBlank { "Task" }
}

fun parseColor(text: String?): Color? = text?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

@Composable
fun KindTag(type: WorkType?, modifier: Modifier = Modifier) {
    val kind = type?.kind ?: WorkKind.Other
    Row(modifier.clip(CircleShape).background(kind.color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(kind.icon, null, Modifier.size(14.dp), kind.color)
        Text(type?.shownName ?: "Task", style = MaterialTheme.typography.labelMedium, color = kind.color, maxLines = 1)
    }
}

/** One piece of work in a list, as on the website: the plain logo, the people, and a round mark for its kind. */
@Composable
fun TaskRow(task: WorkspaceTask, showPeople: Boolean, status: TaskStatus = task.status, onClick: () -> Unit) {
    val isDone = status == TaskStatus.Completed
    val isWinter = LocalWinter.current
    val shape = RoundedCornerShape(16.dp)
    val view = LocalView.current
    val kind = task.workType?.kind ?: WorkKind.Other
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (isWinter) Winter.inset else Color(0xFF1D1D1D)).border(1.dp, if (isWinter) Color(0x1ABCD9F0) else Color(0x12FFFFFF), shape)
            .clickable(role = Role.Button) { view.tick(); onClick() }
            // Finished work steps back, as the grey rows of the website do.
            .graphicsLayer { alpha = if (isDone) 0.55f else 1f }.padding(12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Logo(task.client?.mainLogoUrl, task.clientName, 36.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
            Words(task.clientName, maxLines = 2, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            val days = listOfNotNull(
                task.prepareDay?.let { "Preparing Day: ${it.format(Clock.shortDay)}" to Viola.quiet },
                task.productionDay?.let { "Production: ${it.format(Clock.shortDay)}" to Viola.quiet },
                parseWorkspaceDay(task.cgiRaw)?.let { "CGI Day: ${it.format(Clock.shortDay)}" to Color(0xFFF97316) },
            )
            val people = if (showPeople) task.people else emptyList()
            if (people.isNotEmpty() || days.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (people.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Faces(people.map { it.name to it.avatarUrl }, size = 26.dp)
                    if (people.size == 1) Words(people.first().name, style = MaterialTheme.typography.bodySmall, color = Color(0xFFB5B5BD), maxLines = 1)
                }
                for ((words, color) in days) Text(
                    words, Modifier.clip(CircleShape).background(color.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = color,
                )
            }
        }
        if (isDone) Icon(Icons.Done, "Done", Modifier.size(20.dp), Viola.done)
        val color = if (isDone) Viola.quiet else kind.color
        Box(Modifier.size(32.dp).clip(CircleShape).background(color.copy(alpha = 0.08f)).border(1.dp, color.copy(alpha = 0.25f), CircleShape), Alignment.Center) {
            Icon(kind.icon, task.workType?.shownName ?: "Task", Modifier.size(18.dp), color)
        }
    }
}

/** One task in full, with every step this person can take on it. */
@Composable
fun TaskSheet(task: WorkspaceTask, person: SignedIn, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<TaskPhase?>(null) }
    var editing by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Viola.raised, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        TaskDetails(
            task, person.access, busy,
            onFinish = { phase, notes, tellTeam -> scope.launch { busy = phase; if (person.home.finish(task, phase, notes, tellTeam)) onClose(); busy = null } },
            onReopen = { phase -> scope.launch { busy = phase; person.home.reopen(task, phase); busy = null } },
            onPublish = { published -> scope.launch { person.home.publish(task, published) } },
            onFile = { address, name -> person.workspace.file(address)?.takeIf { it.host == person.graph.site.host }?.let { person.openFile(it, name) } },
            onBoard = { node -> onClose(); person.graph.links.open("/clients-calendar/spaces/${node.spaceId}#node-${node.id}") },
            onEdit = { editing = true },
            onDelete = { scope.launch { if (person.home.delete(task)) onClose() } },
        )
    }
    if (editing) EditForm(task, person.calendar.lists, person) { editing = false }
}

@Composable
fun TaskDetails(
    task: WorkspaceTask, access: Access, busy: TaskPhase? = null,
    onFinish: (TaskPhase, String?, Boolean) -> Unit = { _, _, _ -> }, onReopen: (TaskPhase) -> Unit = {}, onPublish: (Boolean) -> Unit = {}, onBoard: (SpaceNode) -> Unit = {},
    onFile: (String, String) -> Unit = { _, _ -> }, onEdit: () -> Unit = {}, onDelete: () -> Unit = {},
) {
    val links = LocalUriHandler.current
    // Finishing sends the note back in place of the old one, so it starts as the task's own.
    var notes by remember(task.id) { mutableStateOf(task.notes.orEmpty()) }
    var tellTeam by remember(task.id) { mutableStateOf(false) }
    var asking by remember(task.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp).navigationBarsPadding(), Arrangement.spacedBy(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Portrait(task.client?.mainLogoUrl, task.clientName, 58.dp, ring = parseColor(task.client?.primaryColor) ?: Viola.line)
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                Words(task.clientName, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
                KindTag(task.workType)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((phase, day) in listOf(TaskPhase.Prepare to task.prepareDay, TaskPhase.Production to task.productionDay, TaskPhase.Post to task.scheduledDay)) {
                if (day == null || phase == TaskPhase.Post && task.mode in setOf(TaskMode.Prepare, TaskMode.Production)) continue
                val done = task.status(phase) == TaskStatus.Completed
                Inset(Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (done) Icons.Done else Icons.Calendar, null, Modifier.size(20.dp), if (done) Viola.done else Viola.quiet)
                        FlowRow(Modifier.weight(1f), Arrangement.SpaceBetween) {
                            Text(phase.label, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium)
                            Text(day.format(Clock.day), style = MaterialTheme.typography.titleSmall)
                        }
                        if (done && access.isAdmin) TextButton(onClick = { onReopen(phase) }) { Text("Undo", color = Viola.cream) }
                    }
                }
            }
        }

        if (access.seesTeamDetails) {
            if (task.people.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("For", style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
                for (one in task.people) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Portrait(one.avatarUrl, one.name, 30.dp)
                    Words(one.name, style = MaterialTheme.typography.bodyMedium)
                }
            }
            // While the task can still be finished with a note, the field below shows it.
            val note = task.notes
            if (!note.isNullOrBlank() && (task.openSteps.isEmpty() || !access.canNoteWhenFinishing)) Said("Note", note)
            for (node in task.spaceNodes) {
                val words = node.content
                if (node.isText && !words.isNullOrBlank()) Said(node.title?.ifBlank { null } ?: "From the Space", words)
                if (!node.url.isNullOrBlank()) Opener(node.fileName ?: node.url.orEmpty(), node.url.orEmpty(), node.fileName != null, onFile, links)
                for (asset in node.assets) Opener(asset.name, asset.url, asset.kind == "file", onFile, links)
            }
            if (access.canOpen(Area.Spaces)) for (node in task.spaceNodes.filter { it.spaceId != null }.distinctBy { it.spaceId }) QuietButton("Open its space", Modifier.fillMaxWidth(), DockIcons.Spaces.outline) { onBoard(node) }
            for (reference in task.references) Opener(reference.name, reference.url, reference.kind == "file", onFile, links)
        }

        if (task.workType?.kind == WorkKind.Design && task.status(TaskPhase.Post) == TaskStatus.Completed && task.canEdit) Inset(Modifier.fillMaxWidth()) {
            Row(Modifier.toggleable(task.isPublished, role = Role.Switch, onValueChange = onPublish), verticalAlignment = Alignment.CenterVertically) {
                Text("Published", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(task.isPublished, null, Modifier.minimumInteractiveComponentSize(), colors = SwitchDefaults.colors(checkedTrackColor = Viola.cream, checkedThumbColor = Viola.onCream))
            }
        }

        val steps = task.openSteps
        if (steps.isNotEmpty()) {
            if (access.canNoteWhenFinishing) Field("Note", notes, { notes = it.take(2000) }, hint = "Optional", lines = 2)
            if (TaskPhase.Post in steps) Row(Modifier.toggleable(tellTeam, role = Role.Switch) { tellTeam = it }, verticalAlignment = Alignment.CenterVertically) {
                Text("Tell the team it is done", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(tellTeam, null, Modifier.minimumInteractiveComponentSize(), colors = SwitchDefaults.colors(checkedTrackColor = Viola.cream, checkedThumbColor = Viola.onCream))
            }
            for (phase in steps) MainButton(
                when (phase) { TaskPhase.Prepare -> "Preparing is done"; TaskPhase.Production -> "Production is done"; else -> "Mark as done" },
                Modifier.fillMaxWidth(), enabled = busy == null || busy == phase, busy = busy == phase, icon = Icons.Check,
            ) { onFinish(phase, notes.ifBlank { null }, tellTeam && phase == TaskPhase.Post) }
        }

        val canDelete = access.canDelete(task)
        if (task.canEdit || canDelete) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (task.canEdit) QuietButton("Edit", Modifier.weight(1f), Icons.Pencil, onClick = onEdit)
            if (canDelete) QuietButton("Delete", Modifier.weight(1f), Icons.Trash, Viola.late) { asking = true }
        }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        confirmButton = { TextButton(onClick = { asking = false; onDelete() }) { Text("Delete the task", color = Viola.late) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep it", color = Viola.cream) } },
        title = { Text("Delete this task?") },
        text = { Text("Its files go with it. This cannot be undone.") },
        containerColor = Color(0xFF1D1F22),
    )
}

@Composable
private fun Said(title: String, words: String) = Inset(Modifier.fillMaxWidth()) {
    Text(title, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
    Spacer(Modifier.height(4.dp))
    Words(words, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Opener(name: String, address: String, isFile: Boolean, onFile: (String, String) -> Unit, links: UriHandler) =
    QuietButton(name.ifBlank { "Link" }, Modifier.fillMaxWidth(), if (isFile) Icons.File else Icons.Link) {
        // A file is on our own site and needs the session. A link that someone typed can lead anywhere, so only web addresses open.
        if (isFile) onFile(address, name)
        else if (address.startsWith("https://") || address.startsWith("http://")) runCatching { links.openUri(address) }
    }

@Composable
fun ReminderRow(reminder: Reminder, now: Instant, onClick: () -> Unit) {
    val late = reminder.isOverdue(now)
    val at = Clock.local(reminder.at)
    Panel(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Portrait(reminder.clientLogo, reminder.client ?: "Reminder", 46.dp, ring = parseColor(reminder.clientColor) ?: Viola.line)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Words(reminder.client ?: "Reminder", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Words(reminder.note, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 2)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(at.format(Clock.time), style = MaterialTheme.typography.titleSmall, color = if (late) Viola.late else Viola.cream)
                Text(Clock.distance(now, reminder.at), style = MaterialTheme.typography.labelSmall, color = if (late) Viola.late else Viola.quiet)
            }
        }
    }
}

@Composable
fun ReminderSheet(reminder: Reminder, person: SignedIn, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val now by rememberNow(5_000)
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Viola.raised, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        ReminderDetails(
            reminder, now, busy,
            onDone = { scope.launch { busy = true; if (person.home.finish(reminder)) onClose(); busy = false } },
            onDelete = { scope.launch { if (person.home.delete(reminder)) onClose() } },
            onEdit = { editing = true },
        )
    }
    if (editing) ReminderEditor(reminder, person) { editing = false }
}

@Composable
fun ReminderDetails(reminder: Reminder, now: Instant, busy: Boolean = false, onDone: () -> Unit = {}, onDelete: () -> Unit = {}, onEdit: () -> Unit = {}) {
    var asking by remember { mutableStateOf(false) }
    val late = reminder.isOverdue(now)
    val at = Clock.local(reminder.at)
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 28.dp).navigationBarsPadding(), Arrangement.spacedBy(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Portrait(reminder.clientLogo, reminder.client ?: "Reminder", 58.dp, ring = parseColor(reminder.clientColor) ?: Viola.line)
            Column(Modifier.weight(1f)) {
                Words(reminder.client ?: "Reminder", style = MaterialTheme.typography.headlineSmall, maxLines = 2)
                Text("${at.format(Clock.day)}, ${at.format(Clock.time)}", style = MaterialTheme.typography.bodyMedium, color = if (late) Viola.late else Viola.quiet)
            }
        }
        if (reminder.note.isNotBlank()) Inset(Modifier.fillMaxWidth()) { Words(reminder.note, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge) }
        if (reminder.employees.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Faces(reminder.employees.map { it.name to it.avatar }, size = 30.dp)
            Words(reminder.employees.joinToString(", ") { it.name }, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, maxLines = 2)
        }
        if (reminder.canComplete) {
            MainButton("Done", Modifier.fillMaxWidth(), enabled = reminder.canFinish(now), busy = busy, icon = Icons.Check, onClick = onDone)
            if (!late) Text("You can finish it ${Clock.distance(now, reminder.at)}, when its time has come.", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        if (reminder.canEdit && !asking) QuietButton("Edit", Modifier.fillMaxWidth(), Icons.Pencil, onClick = onEdit)
        if (reminder.canEdit) QuietButton(if (asking) "Delete it for everyone?" else "Delete", Modifier.fillMaxWidth(), Icons.Trash, Viola.late) {
            if (asking) onDelete() else asking = true
        }
    }
}
