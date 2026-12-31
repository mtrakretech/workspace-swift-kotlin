package com.violakrd.workspace.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Immutable
data class ActivityState(val logs: List<ActivityLog>?, val hasMore: Boolean = false, val problem: String? = null, val people: List<ActivityPerson> = emptyList(), val categories: List<String> = emptyList(), val filter: ActivityFilter = ActivityFilter(), val loadsOlder: Boolean = false)
class ActivityActions(val onFilter: (ActivityFilter) -> Unit = {}, val onOlder: () -> Unit = {}, val onFile: (ActivityLog, ActivityFile) -> Unit = { _, _ -> }, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {})

private const val EVERY = 10_000L

@Composable
fun ActivityScreen(person: SignedIn, onBack: () -> Unit) {
    val admin = person.workspace.admin
    var state by remember { mutableStateOf(ActivityState(null)) }
    var again by remember { mutableIntStateOf(0) }
    val life = LocalLifecycleOwner.current
    val save = rememberSaver(person)
    /** Nobody's screen should lose what it shows because one answer did not come. */
    suspend fun ask(work: suspend () -> Unit) = try { work() } catch (stop: CancellationException) { throw stop } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (problem: WorkspaceError) { state = state.copy(problem = problem.message) }
    LaunchedEffect(again) { if (state.people.isEmpty()) ask { val page = admin.activity(); state = state.copy(people = page.users, categories = page.categories) } }
    LaunchedEffect(state.filter, again) {
        val filter = state.filter
        // A search waits until the words are written.
        if (filter.words.isNotBlank()) delay(400)
        life.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                ask {
                    val fresh = admin.activity(filter).logs
                    val oldest = fresh.items.lastOrNull()
                    // Older ones that were loaded by hand stay under the new ones.
                    val older = if (oldest == null) emptyList() else state.logs.orEmpty().filter { it.id < oldest.id }
                    state = state.copy(logs = fresh.items + older, hasMore = if (older.isEmpty()) fresh.hasMore else state.hasMore, problem = null)
                }
                delay(EVERY)
            }
        }
    }
    ActivityContent(state, ActivityActions(
        onFilter = { state = state.copy(filter = it, logs = null, problem = null) },
        onOlder = {
            val last = state.logs?.lastOrNull()
            if (last != null && !state.loadsOlder) {
                state = state.copy(loadsOlder = true)
                val filter = state.filter
                person.scope.launch {
                    ask { val more = admin.activity(filter, last.id).logs; if (state.filter == filter) state = state.copy(logs = (state.logs.orEmpty() + more.items).distinctBy { it.id }, hasMore = more.hasMore) }
                    state = state.copy(loadsOlder = false)
                }
            }
        },
        onFile = { log, file -> save(person.workspace.http.address("activity-logs/${log.id}/files/${file.id}"), file.name) }, onRetry = { again++ }, onBack = onBack,
    ))
}

@Composable
fun ActivityContent(state: ActivityState, actions: ActivityActions, open: Int? = null, filters: Boolean = false) {
    var opened by remember { mutableStateOf(open) }
    var showsFilters by remember { mutableStateOf(filters) }
    val filter = state.filter
    val count = listOfNotNull(filter.from, filter.to, filter.person, filter.category).size
    ListPage("Activity log", actions.onBack, { RoundButton(Icons.Filter, "Filters", size = 44.dp, badge = count) { showsFilters = !showsFilters } }) {
        item("words") { Text("A clear record of workspace actions. Visible for two months, then automatically deleted.", Wide.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }
        item("search") { Box(Wide) { SearchField(filter.words, "Search user, IP, action") { actions.onFilter(filter.copy(words = it.take(100))) } } }
        if (showsFilters) item("filters") { Box(Wide) { Filters(state, actions.onFilter) } }
        val logs = state.logs
        if (logs == null) { item("wait") { Loaded(logs, state.problem, "The activity", actions.onRetry) {} }; return@ListPage }
        if (state.problem != null) item("old") { OldNews(state.problem) }
        if (logs.isEmpty()) item("none") { Quiet(Icons.Activity, "No matching activity", "New events will appear here automatically.") }
        items(logs, key = { it.id }) { log -> LogCard(log, opened == log.id, { opened = log.id.takeIf { it != opened } }) { actions.onFile(log, it) } }
        if (state.hasMore && logs.isNotEmpty()) item("older") { QuietButton(if (state.loadsOlder) "Loading…" else "Load older activity", Wide, onClick = actions.onOlder) }
    }
}

@Composable
private fun Filters(state: ActivityState, onFilter: (ActivityFilter) -> Unit) = Group {
    val filter = state.filter
    val people = listOf(Option(-1, "All users", isPlain = true)) + state.people.map { Option(it.id, it.name, isPlain = true) }
    if (state.people.size > 1) ChoiceRow("User", people, setOf(filter.person ?: -1)) { picked -> onFilter(filter.copy(person = picked.first().takeIf { it >= 0 })) }
    PickRow("Category", listOf<Pair<String?, String>>(null to "All categories") + state.categories.map { it to it.replaceFirstChar(Char::uppercase) }, filter.category) { onFilter(filter.copy(category = it)) }
    Moment("From", filter.from, LocalTime.MIN) { from -> onFilter(filter.copy(from = from, to = filter.to?.let { to -> if (from != null && to < from) null else to })) }
    Moment("To", filter.to, LocalTime.of(23, 59)) { to -> onFilter(filter.copy(to = to, from = filter.from?.let { from -> if (to != null && to < from) null else from })) }
    if (filter != ActivityFilter(words = filter.words)) Box(Modifier.padding(8.dp)) { SmallButton("Reset filters", Icons.Undo) { onFilter(ActivityFilter()) } }
}

@Composable
private fun Moment(title: String, value: LocalDateTime?, start: LocalTime, onChange: (LocalDateTime?) -> Unit) {
    if (value == null) return ButtonRow(title, "Any time") { onChange(LocalDate.now(WorkspaceZone).atTime(start)) }
    DayRow("$title, day", value.toLocalDate()) { onChange(it.atTime(value.toLocalTime())) }
    TimeRow("$title, time", value.toLocalTime()) { onChange(value.toLocalDate().atTime(it)) }
}

private val ActivityKind.icon: ImageVector get() = when (this) {
    ActivityKind.Refused, ActivityKind.Role -> Icons.Shield
    ActivityKind.Deleted -> Icons.Trash
    ActivityKind.LeftWork -> Icons.SignOut
    ActivityKind.Checked -> Icons.Check
    ActivityKind.Added -> Icons.Plus
    ActivityKind.Changed -> Icons.Pencil
    ActivityKind.Alert -> Icons.Bell
    ActivityKind.SignIn -> Icons.SignIn
    ActivityKind.Task -> Icons.Done
    ActivityKind.Client -> Icons.People
    ActivityKind.Person -> Icons.Person
    ActivityKind.Setting -> Icons.Settings
    ActivityKind.Design -> Icons.Palette
    ActivityKind.Other -> Icons.Activity
}
private val ActivityKind.color: Color get() = when (this) { ActivityKind.Refused, ActivityKind.Deleted -> Viola.late; ActivityKind.Checked, ActivityKind.Task -> Viola.done; else -> Viola.cream }
private val moment = DateTimeFormatter.ofPattern("d MMM, h:mm:ss a", Locale.ENGLISH)

@Composable
private fun LogCard(log: ActivityLog, isOpen: Boolean, onTap: () -> Unit, onFile: (ActivityFile) -> Unit) = Panel(Wide, onClick = onTap, padding = PaddingValues(14.dp)) {
    // Reading an event means going through all of its parts, so it is done once.
    val title = remember(log) { log.title }; val kind = remember(log) { log.kind }; val client = remember(log) { log.client }; val task = remember(log) { log.task }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Portrait(log.avatar, log.person ?: "?", 38.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Words(log.person ?: "Guest / unknown user", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(parseWorkspaceTime(log.at)?.let { Clock.local(it).format(moment) }.orEmpty(), style = MaterialTheme.typography.labelSmall, color = Viola.faint)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(kind.icon, null, Modifier.padding(top = 2.dp).size(16.dp), kind.color)
                Words(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Tag(log.shownCategory); if (log.failed) Tag("Unsuccessful", Viola.late) }
        }
    }
    if (client != null || task != null) Context(client, task, Modifier.padding(top = 10.dp))
    if (isOpen) SelectionContainer { Details(log, onFile) }
}

@Composable
private fun Context(client: ActivityClient?, task: ActivityTask?, modifier: Modifier = Modifier) = Inset(modifier.fillMaxWidth()) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (client != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Logo(client.logo, client.name, 30.dp); Words(client.name, style = MaterialTheme.typography.titleSmall) }
        if (task != null) {
            Words("${task.name} · Task #${task.id}", style = MaterialTheme.typography.bodyMedium)
            Pair("Scheduled for", task.day ?: "Unscheduled").let { Line(it.first, it.second) }
            Line("Assigned to", task.people.joinToString().ifEmpty { "Unassigned" })
            for ((words, day) in task.days) Line(words, day)
            task.notes?.let { Words(it, style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
        }
    }
}

@Composable
private fun Line(name: String, value: String) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
    Text(name, Modifier.weight(0.4f), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    Words(value, Modifier.weight(0.6f), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Details(log: ActivityLog, onFile: (ActivityFile) -> Unit) = Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(12.dp)) {
    val records = remember(log) { log.records }; val files = remember(log) { log.files }
    Text("Event details #${log.id}", style = MaterialTheme.typography.titleSmall, color = Viola.cream)
    if (log.failed) Text("Request unsuccessful. Submitted values below are not confirmed changes.", style = MaterialTheme.typography.bodySmall, color = Viola.late)
    for (record in records) Inset(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Words(record.title + if (record.kind.isEmpty()) "" else "  (${record.kind})", style = MaterialTheme.typography.titleSmall)
            if ((record.client != null || record.task != null) && (record.client != log.client || record.task != log.task)) Context(record.client, record.task)
            for (change in record.changes) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(change.field, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
                Words(change.before, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Viola.late.copy(alpha = 0.10f)).padding(8.dp, 5.dp), style = MaterialTheme.typography.bodySmall)
                Words(change.after, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Viola.done.copy(alpha = 0.10f)).padding(8.dp, 5.dp), style = MaterialTheme.typography.bodySmall)
            }
            if (record.values.isNotEmpty()) {
                if (record.kind.isNotEmpty()) Text(when (record.kind) { "deleted" -> "Deleted record · preserved content"; "created" -> "Created record"; else -> "Record after this action" }, style = MaterialTheme.typography.labelMedium, color = Viola.cream)
                for ((name, value) in record.values) Line(name, value)
            }
        }
    }
    if (files.isNotEmpty()) Text("Preserved files", style = MaterialTheme.typography.titleSmall)
    for (file in files) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onFile(file) }.heightIn(min = 48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (file.isPicture) Logo("/clients-calendar/activity-logs/${log.id}/files/${file.id}?preview=1", file.name, 44.dp) else Box(Modifier.size(44.dp).clip(CircleShape).background(Viola.inset), Alignment.Center) { Icon(Icons.Download, null, Modifier.size(18.dp), Viola.cream) }
        Column(Modifier.weight(1f)) { Words(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1); Text("${StorageReport.size(file.size)} · retained with this event", style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
    }
    if (records.isEmpty()) Text("This earlier event has no saved content snapshot." + if (log.fields.isEmpty()) "" else " Recorded fields: ${log.fields.joinToString()}.", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Line("IP address", log.address ?: "Unavailable"); Line("Device", log.device); Line("Request", log.request); Line("Response", "HTTP ${log.status ?: "—"}")
        log.agent?.let { Line("Browser details", it) }
    }
}
