package com.violakrd.workspace.ui.reports

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.LateWorkPage
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.ChoiceRow
import com.violakrd.workspace.ui.planning.Chips
import com.violakrd.workspace.ui.planning.Option
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch

private class Question(val tasks: List<Int>, val from: LateWorkPage.Face?, val isHandover: Boolean)

@Composable
fun LateWorkScreen(person: SignedIn, onBack: () -> Unit) {
    val model = person.reports
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(emptySet<Int>()) }
    var question by remember { mutableStateOf<Question?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(model) { model.late.refresh() }
    LateWorkContent(
        model.late.value, model.late.error, chosen, onBack, { chosen = it }, { question = Question(it, null, false) },
        { tasks, from -> question = Question(tasks, from, true) }, { model.late.refresh() },
    )
    fun send(work: suspend () -> Boolean) {
        busy = true
        scope.launch {
            if (work()) {
                chosen = emptySet()
                question = null
            }
            busy = false
        }
    }
    val asked = question ?: return
    val count = if (asked.tasks.size == 1) "1 task" else "${asked.tasks.size} tasks"
    if (!asked.isHandover) AlertDialog(
        onDismissRequest = { if (!busy) question = null },
        title = { Text("Mark $count done?") },
        text = { Text("They count as finished in Reports for the people on them. Nobody gets a notification.") },
        confirmButton = { TextButton(enabled = !busy, onClick = { send { model.finish(asked.tasks) } }) { Text("Mark done", color = Viola.cream) } },
        dismissButton = { TextButton(enabled = !busy, onClick = { question = null }) { Text("Cancel", color = Viola.quiet) } },
        containerColor = Viola.raised,
    ) else ModalBottomSheet(onDismissRequest = { if (!busy) question = null }, containerColor = Viola.raised) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
                    Text("Give $count to", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        (if (asked.from != null) "The new person takes ${asked.from.name}'s place." else "The new person takes the place of each task's owner.") + " Others on a task stay. Nobody gets a notification.",
                        style = MaterialTheme.typography.bodyMedium, color = Viola.quiet,
                    )
                }
            }
            items(model.late.value?.employees.orEmpty().filter { it.id != asked.from?.id }, key = { it.id }) { one ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = !busy, role = Role.Button) { send { model.give(asked.tasks, one, asked.from?.id) } }.padding(8.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Portrait(one.image, one.name, 40.dp)
                    Words(one.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun LateWorkContent(
    page: LateWorkPage?, problem: String?, chosen: Set<Int>, onBack: () -> Unit, onChoose: (Set<Int>) -> Unit,
    onDone: (List<Int>) -> Unit, onGive: (List<Int>, LateWorkPage.Face?) -> Unit, onRetry: () -> Unit,
) {
    val room = LocalRoom.current
    var lateOnly by rememberSaveable { mutableStateOf(true) }
    var person by rememberSaveable { mutableIntStateOf(0) }
    var client by rememberSaveable { mutableIntStateOf(0) }
    val shown = page?.shown(lateOnly, person.takeIf { it != 0 }, client.takeIf { it != 0 }).orEmpty()
    // Only what is on screen can be changed, so a filter also takes tasks out of the choice.
    val picked = shown.map { it.id }.filter { it in chosen }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
            Header("Late work", onBack = onBack)
            LazyColumn(
                Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 0.dp, room.calculateBottomPadding() + 100.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (page == null) {
                    item { if (problem != null) Quiet(Icons.Offline, "Late work could not be loaded", problem, retry = onRetry) else Waiting() }
                    return@LazyColumn
                }
                if (problem != null) item { OldNews(problem) }
                item {
                    Column(Modifier.widthIn(max = 720.dp), Arrangement.spacedBy(8.dp)) {
                        Chips(listOf(true to "Late ${page.tasks.count { it.isLate }}", false to "All open ${page.tasks.size}"), lateOnly) { lateOnly = it }
                        Panel(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), padding = PaddingValues(4.dp)) {
                            ChoiceRow("Person", listOf(Option(0, "Everyone")) + page.people.map { Option(it.id, it.name, it.image) }, setOf(person)) { person = it.firstOrNull() ?: 0 }
                            ChoiceRow("Client", listOf(Option(0, "All clients")) + page.clients.map { Option(it.id, it.name, it.image, isClient = true) }, setOf(client)) { client = it.firstOrNull() ?: 0 }
                        }
                    }
                }
                if (shown.isEmpty()) item { Quiet(Icons.Done, if (person == 0 && client == 0) "Nothing is late" else "No tasks for this choice") }
                else item { GroupTitle("Select all", shown.map { it.id }, chosen, onChoose) }
                for ((month, tasks) in shown.groupBy { it.due?.format(Clock.month) ?: "No date" }) {
                    item(month) { GroupTitle(month, tasks.map { it.id }, chosen, onChoose, Modifier.padding(top = 8.dp)) }
                    items(tasks, key = { it.id }) { task -> TaskRow(task, task.id in chosen) { onChoose(if (task.id in chosen) chosen - task.id else chosen + task.id) } }
                }
            }
        }
        AnimatedVisibility(
            picked.isNotEmpty(), Modifier.align(Alignment.BottomCenter).padding(bottom = room.calculateBottomPadding() + 6.dp),
            enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp).widthIn(max = 520.dp).clip(CircleShape).background(Color(0xFF26282C)).padding(8.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                RoundButton(Icons.Close, "Choose none", size = 40.dp) { onChoose(emptySet()) }
                Text("${picked.size}", Modifier.padding(end = 4.dp), style = MaterialTheme.typography.titleMedium)
                QuietButton("Give to", Modifier.weight(1f), icon = Icons.Person) { onGive(picked, page?.people?.firstOrNull { it.id == person }) }
                MainButton("Done", Modifier.weight(1f), icon = Icons.Check) { onDone(picked) }
            }
        }
    }
}

@Composable
private fun GroupTitle(title: String, tasks: List<Int>, chosen: Set<Int>, onChoose: (Set<Int>) -> Unit, modifier: Modifier = Modifier) {
    val count = tasks.count { it in chosen }
    val state = if (count == 0) ToggleableState.Off else if (count == tasks.size) ToggleableState.On else ToggleableState.Indeterminate
    Row(
        modifier.widthIn(max = 720.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .triStateToggleable(state, role = Role.Checkbox) { onChoose(if (state == ToggleableState.On) chosen - tasks.toSet() else chosen + tasks) }.padding(end = 8.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
    ) {
        TriStateCheckbox(state, null, Modifier.padding(12.dp), colors = boxColors())
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Counter(tasks.size)
    }
}

@Composable
private fun boxColors() = CheckboxDefaults.colors(checkedColor = Viola.cream, checkmarkColor = Viola.onCream, uncheckedColor = Viola.faint)

@Composable
private fun TaskRow(task: LateWorkPage.Item, isChosen: Boolean, onClick: () -> Unit) {
    Panel(Modifier.widthIn(max = 720.dp).fillMaxWidth(), onClick = onClick, shape = RoundedCornerShape(20.dp), padding = PaddingValues(end = 14.dp, top = 10.dp, bottom = 10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(isChosen, null, Modifier.padding(start = 12.dp, end = 2.dp), colors = boxColors())
            Logo(task.client?.image, task.name, 38.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Words(task.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                if (task.notes.isNotBlank()) Paragraph(task.notes, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    task.type?.let { type ->
                        Box(Modifier.size(7.dp).clip(CircleShape).background(task.color?.takeIf { Regex("#[0-9a-fA-F]{6}").matches(it) }?.let { Color(android.graphics.Color.parseColor(it)) } ?: Viola.quiet))
                        Text(type, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
                    }
                    if (task.people.isNotEmpty()) Words(task.people.joinToString { it.name }, style = MaterialTheme.typography.labelSmall, color = Viola.faint, maxLines = 1)
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(task.due?.format(Clock.shortDay) ?: "No date", style = MaterialTheme.typography.labelMedium, color = if (task.isLate) Viola.late else Viola.quiet)
                Faces(task.people.map { it.name to it.image }, size = 20.dp, most = 3)
            }
        }
    }
}
