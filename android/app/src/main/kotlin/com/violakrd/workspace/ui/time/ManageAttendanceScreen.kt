package com.violakrd.workspace.ui.time

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class ManagePart(val title: String) { Day("Attendance"), Corrections("Corrections"), Leave("Leave & overtime"), Sync("Import & sync") }

private sealed interface Editing {
    data object Correction : Editing
    data object Leave : Editing
    class Times(val of: ManagedDay.Correction) : Editing
    class Cancel(val of: ManagedDay.Correction) : Editing
}

@Composable
fun ManageAttendanceScreen(person: SignedIn, onBack: () -> Unit) {
    val model = person.workTime
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var editing by remember { mutableStateOf<Editing?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(model) { model.managed.refresh() }
    fun send(done: (Int) -> String, work: suspend () -> Int) {
        if (busy) return
        busy = true
        scope.launch {
            person.attempt { person.tell(done(work())); model.changed() }
            busy = false
        }
    }
    val table = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen ->
        if (chosen != null) scope.launch {
            val file = withContext(Dispatchers.IO) { context.asItIs(chosen) }
            when {
                file == null -> person.tell("This file could not be opened.", isProblem = true)
                file.name.substringAfterLast('.', "").lowercase() !in setOf("csv", "tsv", "xls", "xlsx") -> person.tell("Choose a CSV, TSV or Excel file.", isProblem = true)
                file.size > 7812L * 1024 -> person.tell("The file can be 7.6 MB at most.", isProblem = true)
                else -> send({ "Imported $it scans." }) { person.workspace.importScans(file) }
            }
        }
    }
    ManageAttendanceContent(
        model.managed.value, model.managed.error, model.day, person.access.isAdmin, busy, onBack, model::show, { model.managed.refresh() },
        onCorrect = { editing = Editing.Correction }, onLeave = { editing = Editing.Leave }, onEdit = { editing = Editing.Times(it) }, onCancel = { editing = Editing.Cancel(it) },
        onImport = { table.launch(arrayOf("*/*")) }, onSync = { send({ "Device sync queued." }) { person.workspace.syncClock(); 0 } },
    )
    val page = model.managed.value ?: return
    val close = { editing = null }
    when (val now = editing) {
        null -> Unit
        Editing.Correction -> CorrectionForm(page, model.day, person, close)
        Editing.Leave -> LeaveForm(page, model.day, person, close)
        is Editing.Times -> EditTimesForm(page, now.of, person, close)
        is Editing.Cancel -> CancelForm(page, now.of, person, close)
    }
}

@Composable
fun ManageAttendanceContent(
    page: ManagedDay?, problem: String?, day: LocalDate, isAdmin: Boolean, busy: Boolean, onBack: () -> Unit, onDay: (LocalDate) -> Unit, onRetry: () -> Unit,
    onCorrect: () -> Unit = {}, onLeave: () -> Unit = {}, onEdit: (ManagedDay.Correction) -> Unit = {}, onCancel: (ManagedDay.Correction) -> Unit = {}, onImport: () -> Unit = {}, onSync: () -> Unit = {},
    startsWith: ManagePart = ManagePart.Day,
) {
    val room = LocalRoom.current
    var part by rememberSaveable { mutableStateOf(startsWith) }
    var employee by rememberSaveable { mutableStateOf<String?>(null) }
    fun shows(id: String) = employee == null || employee == id
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Manage attendance", onBack = onBack)
        LazyColumn(
            Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 8.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("parts") { Chips(ManagePart.entries.filter { it != ManagePart.Sync || isAdmin }.map { it to it.title }, part) { part = it } }
            if (part != ManagePart.Sync) item("which") {
                Panel(Modifier.fillMaxWidth().widthIn(max = 720.dp), shape = RoundedCornerShape(20.dp), padding = PaddingValues(4.dp)) {
                    DayRow("Day", day, onChange = onDay)
                    EmployeeRow(page, employee, "Everyone") { employee = it }
                }
            }
            if (page == null) {
                item("wait") { if (problem != null) Quiet(Icons.Offline, "Attendance could not be loaded", problem, retry = onRetry) else Waiting() }
                return@LazyColumn
            }
            if (problem != null) item("old") { OldNews(problem) }
            when (part) {
                ManagePart.Day -> {
                    if (page.employees.isEmpty()) item("none") { Quiet(Icons.People, "No employees in the attendance service") }
                    items(page.employees.filter { shows(it.id) }, key = { it.id }) { one -> DayRecord(one, page.records.firstOrNull { it.employee == one.id }) }
                }
                ManagePart.Corrections -> {
                    item("add") { MainButton("New correction", Modifier.fillMaxWidth().widthIn(max = 720.dp), icon = Icons.Plus, onClick = onCorrect) }
                    val shown = page.corrections.filter { shows(it.employee) }
                    if (shown.isEmpty()) item("none") { Quiet(Icons.Pencil, "No corrections for this day") }
                    items(shown, key = { "c${it.id}" }) { CorrectionCard(it, page.name(it.employee), onEdit, onCancel) }
                }
                ManagePart.Leave -> {
                    item("add") { MainButton("Add leave or overtime", Modifier.fillMaxWidth().widthIn(max = 720.dp), icon = Icons.Plus, onClick = onLeave) }
                    val shown = page.statuses.filter { shows(it.employee) }
                    if (shown.isEmpty()) item("none") { Quiet(Icons.Calendar, "No leave or overtime on this day") }
                    items(shown, key = { "s${it.id}" }) { one ->
                        Panel(Modifier.fillMaxWidth().widthIn(max = 720.dp), padding = PaddingValues(14.dp)) {
                            Words(page.name(one.employee), style = MaterialTheme.typography.titleSmall)
                            Text("${one.type} · ${one.minutes} min", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                        }
                    }
                }
                ManagePart.Sync -> item("sync") { SyncCard(page.sync, busy, onImport, onSync) }
            }
        }
    }
}

@Composable
private fun EmployeeRow(page: ManagedDay?, chosen: String?, everyone: String?, onChoose: (String?) -> Unit) {
    val all = page?.employees.orEmpty()
    // The clock names people by text, and a choice is a number.
    val options = listOfNotNull(everyone?.let { Option(0, it) }) + all.mapIndexed { place, one -> Option(place + 1, one.name) }
    val picked = all.indexOfFirst { it.id == chosen } + 1
    ChoiceRow("Employee", options, if (picked == 0 && everyone == null) emptySet() else setOf(picked)) { onChoose(it.firstOrNull()?.let { id -> all.getOrNull(id - 1)?.id }) }
}

@Composable
private fun DayRecord(employee: ManagedDay.Employee, record: ManagedDay.Record?) = Panel(Modifier.fillMaxWidth().widthIn(max = 720.dp), padding = PaddingValues(14.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Words(employee.name, style = MaterialTheme.typography.titleSmall)
            Text(record?.status?.ifBlank { null } ?: "No record", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        if (record != null) Text(record.total, style = MaterialTheme.typography.titleMedium)
    }
    if (record != null) Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
        Punch("Arrival", record.arrival, Modifier.weight(1f))
        Punch("Departure", record.departure, Modifier.weight(1f))
    }
}

@Composable
private fun CorrectionCard(one: ManagedDay.Correction, name: String, onEdit: (ManagedDay.Correction) -> Unit, onCancel: (ManagedDay.Correction) -> Unit) = Panel(Modifier.fillMaxWidth().widthIn(max = 720.dp), padding = PaddingValues(14.dp)) {
    Words(name, style = MaterialTheme.typography.titleSmall)
    Text("${one.title} · ${one.start}" + if (one.end != one.start) " to ${one.end}" else "", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    val times = listOfNotNull(one.checkIn?.ifBlank { null }, one.checkOut?.ifBlank { null }).joinToString(" – ")
    if (times.isNotEmpty()) Text(times, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, color = Viola.cream)
    one.reason?.ifBlank { null }?.let { Paragraph(it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium) }
    if (one.cancelledAt != null) Text("Cancelled", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium, color = Viola.late)
    else Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
        if (one.canEdit) SmallButton("Edit", Icons.Pencil) { onEdit(one) }
        SmallButton("Cancel correction", Icons.Close, Viola.late) { onCancel(one) }
    }
}

@Composable
private fun SyncCard(sync: ManagedDay.Sync?, busy: Boolean, onImport: () -> Unit, onSync: () -> Unit) = Column(Modifier.widthIn(max = 720.dp), Arrangement.spacedBy(14.dp)) {
    Panel(Modifier.fillMaxWidth()) {
        Text("Fingerprint clock", style = MaterialTheme.typography.titleMedium)
        Text(if (sync?.queued == true) "Queued" else sync?.state ?: "Unavailable", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        sync?.lastSuccess?.let { last ->
            val words = parseWorkspaceTime(last)?.let { Clock.local(it).run { "${format(Clock.day)}, ${format(Clock.time)}" } } ?: last
            Text("Last success $words", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        MainButton("Sync now", Modifier.fillMaxWidth().padding(top = 14.dp), enabled = sync?.queued != true, busy = busy, icon = Icons.Refresh, onClick = onSync)
    }
    Panel(Modifier.fillMaxWidth()) {
        Text("Records from a file", style = MaterialTheme.typography.titleMedium)
        Text("CSV, TSV or Excel", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        QuietButton("Choose a file", Modifier.fillMaxWidth().padding(top = 14.dp), Icons.Upload) { if (!busy) onImport() }
    }
}

/** A time that can be written with its seconds, or taken from a clock. */
@Composable
private fun ClockField(label: String, value: String, modifier: Modifier = Modifier, hint: String = "10:00", onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.Bottom) {
        Field(listOfNotNull(label, WorkDay.clock(value)).joinToString(" · "), value, { typed -> onChange(typed.filter { it.isDigit() || it == ':' }.take(8)) }, Modifier.weight(1f), hint = hint)
        RoundButton(Icons.Clock, "Choose $label", Modifier.padding(bottom = 4.dp), tint = Viola.cream) { open = true }
    }
    if (open) {
        val start = value.split(':').mapNotNull { it.toIntOrNull() }
        val state = rememberTimePickerState((start.getOrNull(0) ?: 10).coerceIn(0, 23), (start.getOrNull(1) ?: 0).coerceIn(0, 59), is24Hour = false)
        TimePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { onChange("%02d:%02d".format(java.util.Locale.ROOT, state.hour, state.minute)); open = false }) { Text("Choose", color = Viola.cream) } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel", color = Viola.quiet) } },
            title = { TimePickerDialogDefaults.Title(TimePickerDisplayMode.Picker) },
        ) { TimePicker(state) }
    }
}

@Composable
private fun CorrectionForm(page: ManagedDay, day: LocalDate, person: SignedIn, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(CorrectionDraft(start = day)) }
    FormSheet("New correction", "Save correction", { draft.problem }, person, "Saved.", { person.workspace.save(draft); person.workTime.changed() }, onClose) { CorrectionFields(page, draft) { draft = it } }
}

@Composable
fun CorrectionFields(page: ManagedDay, draft: CorrectionDraft, onChange: (CorrectionDraft) -> Unit) {
    val kind = draft.kind
    Panel(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), padding = PaddingValues(4.dp)) {
        EmployeeRow(page, draft.employee, null) { onChange(draft.copy(employee = it)) }
        var open by remember { mutableStateOf(false) }
        FormRow("Correction", onClick = { open = true }) { Text(kind.title, Modifier.widthIn(max = 200.dp), style = MaterialTheme.typography.titleSmall, color = Viola.cream) }
        if (open) ChoiceSheet("Correction", CorrectionKind.entries.map { Option(it.ordinal, it.title) }, setOf(kind.ordinal), 1, { onChange(draft.copy(kind = CorrectionKind.entries[it.first()])) }) { open = false }
        DayRow(if (kind.isOneDay) "Day" else "First day", draft.start) { onChange(draft.copy(start = it, end = maxOf(it, draft.end))) }
        if (!kind.isOneDay) DayRow("Last day", draft.end, from = draft.start) { onChange(draft.copy(end = it)) }
        if (kind.asksFriday) SwitchRow("Approve Friday work", draft.friday) { onChange(draft.copy(friday = it)) }
    }
    Panel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (kind == CorrectionKind.Hours) Field("Hours for each day", draft.hours, { typed -> onChange(draft.copy(hours = typed.replace(',', '.').take(6))) }, hint = "8", keyboard = KeyboardType.Decimal)
            if (kind == CorrectionKind.Ignore) Field("Exact time of the scan", draft.timestamp, { onChange(draft.copy(timestamp = it.take(19))) }, hint = "${draft.start}T10:07:12")
            if (kind == CorrectionKind.Intervals) {
                draft.intervals.forEachIndexed { place, (from, to) ->
                    fun set(value: Pair<String, String>) = onChange(draft.copy(intervals = draft.intervals.toMutableList().also { it[place] = value }))
                    ClockField("From", from) { set(it to to) }
                    ClockField("Until", to, hint = "18:00") { set(from to it) }
                    if (draft.intervals.size > 1) TextButton(onClick = { onChange(draft.copy(intervals = draft.intervals.filterIndexed { other, _ -> other != place })) }) { Text("Remove this interval", color = Viola.late) }
                }
                SmallButton("Another interval", Icons.Plus) { onChange(draft.copy(intervals = draft.intervals + ("" to ""))) }
            }
            if (kind.asksArrival) ClockField("Arrival", draft.checkIn) { onChange(draft.copy(checkIn = it)) }
            if (kind.asksDeparture) ClockField("Departure", draft.checkOut, hint = "18:00") { onChange(draft.copy(checkOut = it)) }
            Field("Reason", draft.reason, { onChange(draft.copy(reason = it.take(500))) }, lines = 2)
        }
    }
}

@Composable
private fun EditTimesForm(page: ManagedDay, one: ManagedDay.Correction, person: SignedIn, onClose: () -> Unit) {
    var edit by remember { mutableStateOf(CorrectionEdit(one)) }
    FormSheet("Edit correction", "Save edit", { edit.problem }, person, "Saved.", { person.workspace.save(edit); person.workTime.changed() }, onClose) {
        Words(page.name(one.employee), style = MaterialTheme.typography.titleMedium)
        Panel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (one.type?.asksArrival == true) ClockField("Arrival. Empty keeps ${WorkDay.clock(one.checkIn) ?: one.checkIn}", edit.checkIn, hint = one.checkIn.orEmpty()) { edit = edit.copy(checkIn = it) }
                if (one.type?.asksDeparture == true) ClockField("Departure. Empty keeps ${WorkDay.clock(one.checkOut) ?: one.checkOut}", edit.checkOut, hint = one.checkOut.orEmpty()) { edit = edit.copy(checkOut = it) }
                Field("Reason", edit.reason, { edit = edit.copy(reason = it.take(500)) }, lines = 2)
            }
        }
    }
}

@Composable
private fun CancelForm(page: ManagedDay, one: ManagedDay.Correction, person: SignedIn, onClose: () -> Unit) {
    var reason by remember { mutableStateOf("") }
    FormSheet("Cancel correction", "Confirm cancellation", { CorrectionDraft.reasonProblem(reason) }, person, "The correction is cancelled.", { person.workspace.cancel(one, reason); person.workTime.changed() }, onClose) {
        Words(page.name(one.employee), style = MaterialTheme.typography.titleMedium)
        Text("${one.title} · ${one.start}", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        Panel(Modifier.fillMaxWidth()) { Field("Reason", reason, { reason = it.take(500) }, lines = 2) }
    }
}

@Composable
private fun LeaveForm(page: ManagedDay, day: LocalDate, person: SignedIn, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(LeaveDraft(start = day)) }
    FormSheet("Leave or overtime", "Save", { draft.problem }, person, "Saved.", { person.workspace.save(draft); person.workTime.changed() }, onClose) {
        Panel(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), padding = PaddingValues(4.dp)) {
            EmployeeRow(page, draft.employee, null) { draft = draft.copy(employee = it) }
            var open by remember { mutableStateOf(false) }
            FormRow("Type", onClick = { open = true }) { Text(draft.type, style = MaterialTheme.typography.titleSmall, color = Viola.cream) }
            if (open) ChoiceSheet("Type", LeaveDraft.types.mapIndexed { place, name -> Option(place, name) }, setOf(LeaveDraft.types.indexOf(draft.type)), 1, { draft = draft.copy(type = LeaveDraft.types[it.first()]) }) { open = false }
            DayRow("First day", draft.start) { draft = draft.copy(start = it, end = maxOf(it, draft.end)) }
            DayRow("Last day", draft.end, from = draft.start) { draft = draft.copy(end = it) }
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("Minutes for each day", draft.minutes, { typed -> draft = draft.copy(minutes = typed.filter(Char::isDigit).take(4)) }, keyboard = KeyboardType.Number)
                Field("Note", draft.note, { draft = draft.copy(note = it.take(500)) }, lines = 2)
            }
        }
    }
}
