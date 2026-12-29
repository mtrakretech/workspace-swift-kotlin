package com.violakrd.workspace.ui.planning

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.violakrd.workspace.core.CalendarPage
import com.violakrd.workspace.core.ClientRef
import com.violakrd.workspace.core.ExtraWork
import com.violakrd.workspace.core.Member
import com.violakrd.workspace.core.Reminder
import com.violakrd.workspace.core.ReminderPlan
import com.violakrd.workspace.core.WorkDays
import com.violakrd.workspace.core.WorkEdit
import com.violakrd.workspace.core.WorkPlan
import com.violakrd.workspace.core.WorkType
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.core.WorkspaceTask
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.shownName
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** What a person can add to a day. */
sealed interface Adding {
    val day: LocalDate
    data class Work(override val day: LocalDate) : Adding
    data class Extra(override val day: LocalDate) : Adding
    data class Remind(override val day: LocalDate) : Adding
}

@Composable
fun AddForm(adding: Adding, lists: CalendarPage, person: SignedIn, onClose: () -> Unit) = when (adding) {
    is Adding.Work -> PlanForm(adding.day, lists, person, onClose)
    is Adding.Extra -> ExtraForm(adding.day, lists.clients, person, onClose)
    is Adding.Remind -> ReminderForm(freshReminder(adding.day, Instant.now()), lists.clients, lists.employees, lists.canCreateTasks, person, onClose)
}

/** A whole-screen form: close, a button that saves, and what is wrong in the server's or our own words. */
@Composable
fun FormSheet(title: String, action: String, problem: () -> String?, person: SignedIn, done: String, send: suspend () -> Unit, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = { if (!busy) onClose() }, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler(busy) {}
        FormBody(title, action, shown, busy, onClose, {
            shown = problem()
            if (shown == null && !busy) scope.launch {
                busy = true
                try {
                    send()
                    person.changed(done)
                    onClose()
                } catch (_: WorkspaceError.SignedOut) {
                    person.expired()
                } catch (error: WorkspaceError) {
                    shown = error.message
                } catch (_: java.io.IOException) {
                    shown = "One of the files could not be read. Choose it again."
                }
                busy = false
            }
        }, content)
    }
}

@Composable
fun FormBody(title: String, action: String, problem: String?, busy: Boolean, onClose: () -> Unit, onSave: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(problem) { if (problem != null) scroll.animateScrollTo(0) }
    Column(Modifier.fillMaxSize().background(Viola.night).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            RoundButton(Icons.Close, "Close", size = 44.dp) { if (!busy) onClose() }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        }
        Column(Modifier.weight(1f).widthIn(max = 640.dp).verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp)) {
            AnimatedVisibility(problem != null) {
                Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Warning, null, Modifier.size(20.dp), Viola.late)
                        Words(problem.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            content()
        }
        MainButton(action, Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), busy = busy, onClick = onSave)
    }
}

@Composable
internal fun Group(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) SectionTitle(title)
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) { Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = content) }
    }
}

@Composable
private fun NoteField(notes: String, label: String = "Note", onChange: (String) -> Unit) =
    Field(label, notes, { onChange(it.take(1000)) }, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), lines = 2)

@Composable
private fun WorkTypes(types: List<WorkType>, chosen: Int?, onChoose: (Int?) -> Unit) = Chips(types.map { it.id to it.shownName }, chosen, onChoose)

private fun List<Chosen>.uploads() = map { it.upload }

/** New work for a client: one or several tasks, also repeated on weekdays of the month. */
@Composable
fun PlanForm(day: LocalDate, lists: CalendarPage, person: SignedIn, onClose: () -> Unit) {
    var plan by remember {
        val clients = lists.clients.mapNotNull { it.id }
        mutableStateOf(WorkPlan(lists.selectedClientId ?: clients.singleOrNull(), rows = listOf(WorkPlan.Row(WorkDays(day), lists.workTypes.firstOrNull { it.slug == "post" }?.id))))
    }
    // The files with their addresses on the phone, row by row.
    var files by remember { mutableStateOf(listOf(emptyList<Chosen>())) }
    fun row(place: Int, change: (WorkPlan.Row) -> WorkPlan.Row) { plan = plan.copy(rows = plan.rows.mapIndexed { index, row -> if (index == place) change(row) else row }) }

    val count = plan.count
    FormSheet("New task", if (count == 1) "Add the task" else "Add $count tasks", { plan.problem }, person, if (count == 1) "The task is planned." else "$count tasks are planned.", { person.workspace.add(plan) }, onClose) {
        Group {
            ChoiceRow("Client", lists.clients.asOptions(), setOfNotNull(plan.clientId)) { plan = plan.copy(clientId = it.first()) }
            ChoiceRow("Person", lists.employees.asOptions(), setOfNotNull((plan.assignee as? WorkPlan.Assignee.Person)?.id)) { plan = plan.copy(assignee = WorkPlan.Assignee.Person(it.first())) }
            if (lists.assignmentRoles.isNotEmpty()) ChoiceRow("Or a whole role", lists.assignmentRoles.map { Option(it.id, it.name) }, setOfNotNull((plan.assignee as? WorkPlan.Assignee.Role)?.id)) { plan = plan.copy(assignee = WorkPlan.Assignee.Role(it.first())) }
            if (plan.assignee is WorkPlan.Assignee.Role) Text("One shared task for everyone with this role.", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        plan.rows.forEachIndexed { place, row ->
            Group(if (plan.rows.size > 1) "Task ${place + 1}" else null) {
                WorkTypes(lists.workTypes, row.workTypeId) { type -> row(place) { it.copy(workTypeId = type) } }
                DaysRows(row.days) { days -> row(place) { it.copy(days = days) } }
                if (row.canRepeat) {
                    Text(
                        if (row.weekdays.isEmpty()) "Repeat this month on" else "Repeat this month on, ${row.planned.size} tasks",
                        Modifier.padding(start = 12.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet,
                    )
                    WeekdayRow(row.weekdays) { days -> row(place) { it.copy(weekdays = days) } }
                }
                NoteField(row.notes) { notes -> row(place) { it.copy(notes = notes) } }
                UploadRows(files[place]) { chosen ->
                    files = files.mapIndexed { index, old -> if (index == place) chosen else old }
                    row(place) { it.copy(files = chosen.uploads()) }
                }
                LinkRows(row.links) { links -> row(place) { it.copy(links = links) } }
                if (plan.rows.size > 1) Box(Modifier.padding(8.dp)) {
                    SmallButton("Remove this task", Icons.Trash, Viola.late) {
                        plan = plan.copy(rows = plan.rows.filterIndexed { index, _ -> index != place })
                        files = files.filterIndexed { index, _ -> index != place }
                    }
                }
            }
        }
        SmallButton("Another task for this client", Icons.Plus) {
            val last = plan.rows.last()
            plan = plan.copy(rows = plan.rows + WorkPlan.Row(WorkDays(last.days.post), last.workTypeId))
            files = files + listOf(emptyList())
        }
    }
}

@Composable
fun EditForm(task: WorkspaceTask, lists: CalendarPage?, person: SignedIn, onClose: () -> Unit) {
    var edit by remember { mutableStateOf(WorkEdit.of(task, Clock.local(Instant.now()).toLocalDate())) }
    var files by remember { mutableStateOf(emptyList<Chosen>()) }
    FormSheet("Edit task", "Save", { edit.problem }, person, "The task is changed.", { person.workspace.save(edit) }, onClose) {
        if (lists != null && person.access.canReassignTasks) Group {
            ChoiceRow("Client", lists.clients.asOptions(), setOfNotNull(edit.clientId)) { edit = edit.copy(clientId = it.first()) }
            ChoiceRow("Person", lists.employees.asOptions(), setOfNotNull(edit.personId)) { edit = edit.copy(personId = it.first()) }
        }
        Group("Plan") {
            if (lists != null && lists.workTypes.any { it.id == edit.workTypeId }) WorkTypes(lists.workTypes, edit.workTypeId) { edit = edit.copy(workTypeId = it) }
            DaysRows(edit.days) { edit = edit.copy(days = it) }
        }
        Group {
            NoteField(edit.notes) { edit = edit.copy(notes = it) }
            if (person.access.canEditSpaceNotes) for (node in task.spaceNodes.filter { it.isText }) Field(
                node.title?.ifBlank { null } ?: "Space note", edit.spaceNotes[node.id].orEmpty(), { edit = edit.copy(spaceNotes = edit.spaceNotes + (node.id to it.take(10_000))) },
                Modifier.padding(horizontal = 8.dp, vertical = 4.dp), lines = 2,
            )
        }
        Group("Files and links") {
            for (reference in edit.remaining) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(if (reference.kind == "file") Icons.File else Icons.Link, null, Modifier.size(18.dp), Viola.cream)
                Words(reference.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                RoundButton(Icons.Close, "Remove ${reference.name}", size = 34.dp, tint = Viola.quiet) { edit = edit.copy(removed = edit.removed + reference.id) }
            }
            UploadRows(files, most = 10 - edit.remaining.count { it.kind == "file" }) { files = it; edit = edit.copy(files = it.uploads()) }
            LinkRows(edit.links) { edit = edit.copy(links = it) }
        }
    }
}

/** Work outside a client's package. */
@Composable
fun ExtraForm(day: LocalDate, clients: List<ClientRef>, person: SignedIn, onClose: () -> Unit) {
    var extra by remember { mutableStateOf(ExtraWork(day, clients.singleOrNull()?.id)) }
    var forName by remember { mutableStateOf(false) }
    var pictures by remember { mutableStateOf(emptyList<Chosen>()) }
    FormSheet("Extra work", "Add", { extra.problem }, person, "The extra work is added.", { person.workspace.add(extra) }, onClose) {
        Group {
            if (!person.access.isClient) SwitchRow("For someone who is not a client", forName) { forName = it; extra = extra.copy(clientId = null, name = "") }
            if (forName) Field("Name", extra.name, { extra = extra.copy(name = it.take(255)) }, Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            else ChoiceRow("Client", clients.asOptions(), setOfNotNull(extra.clientId)) { extra = extra.copy(clientId = it.first()) }
            Chips(listOf(false to "Design", true to "Reel"), extra.isReel) { extra = extra.copy(isReel = it) }
            DayRow("Day", extra.day) { extra = extra.copy(day = it) }
        }
        Group {
            NoteField(extra.notes) { extra = extra.copy(notes = it) }
            UploadRows(pictures, picturesOnly = true) { pictures = it; extra = extra.copy(pictures = it.uploads()) }
        }
    }
}

/** A new one for a day: on the next full hour today, at ten on any other day. */
internal fun freshReminder(day: LocalDate, now: Instant): ReminderPlan {
    val here = Clock.local(now)
    return ReminderPlan(day, LocalTime.of(if (day == here.toLocalDate() && here.hour < 23) here.hour + 1 else 10, 0))
}

@Composable
fun ReminderForm(start: ReminderPlan, clients: List<ClientRef>, people: List<Member>, canAssign: Boolean, person: SignedIn, onClose: () -> Unit) {
    var plan by remember { mutableStateOf(start) }
    var forName by remember { mutableStateOf(start.id != null && start.clientId == null) }
    val isNew = start.id == null
    FormSheet(
        if (isNew) "New reminder" else "Edit reminder", if (isNew) "Set the reminder" else "Save", { plan.problem(Instant.now(), canAssign) }, person,
        if (isNew) "The reminder is set." else "The reminder is changed.", { person.workspace.save(plan, canAssign) }, onClose,
    ) {
        Group {
            SwitchRow("For another person or place", forName) { forName = it; plan = plan.copy(clientId = null, subject = "") }
            if (forName) Field("Name or place", plan.subject, { plan = plan.copy(subject = it.take(200)) }, Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            else ChoiceRow("Client", clients.asOptions(), setOfNotNull(plan.clientId)) { plan = plan.copy(clientId = it.first()) }
            if (canAssign) ChoiceRow("Remind", people.asOptions(), plan.people, most = 50) { plan = plan.copy(people = it) }
        }
        Group {
            NoteField(plan.note, "What is it about?") { plan = plan.copy(note = it) }
            DayRow("Day", plan.day) { plan = plan.copy(day = it) }
            TimeRow("Time in Erbil", plan.time) { plan = plan.copy(time = it) }
        }
    }
}

/** Changing a reminder. Its lists come with it, because Home does not have them. */
@Composable
fun ReminderEditor(reminder: Reminder, person: SignedIn, onClose: () -> Unit) {
    val draft = remember(reminder.id) { Remote(person) { person.workspace.reminderDraft(reminder) } }
    LaunchedEffect(draft) { draft.refresh() }
    val value = draft.value
    val problem = draft.error
    if (value != null) ReminderForm(value.plan, value.clients, value.employees, value.canAssign, person, onClose)
    else if (problem != null) LaunchedEffect(problem) { person.tell(problem, isProblem = true); onClose() }
}
