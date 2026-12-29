package com.violakrd.workspace.ui.calendar

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.data.readSchedule
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private val monthName = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

/** The team's schedule from a PDF. Everything it says can be changed before it goes into the calendar. */
@Composable
fun ImportForm(lists: CalendarPage, month: YearMonth, person: SignedIn, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var schedule by remember { mutableStateOf<Schedule?>(null) }
    var plan by remember { mutableStateOf<ScheduleImport?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    var undoing by remember { mutableStateOf<PastImport?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { address ->
        if (address != null) scope.launch {
            reading = true
            trouble = null
            try {
                val (name, read) = readSchedule(context, address)
                schedule = read
                plan = ScheduleImport(
                    UUID.randomUUID().toString(), name, month, lists.workTypes.firstOrNull { it.slug == "post" }?.id,
                    matchPerson(read.firstName, lists.employees)?.id, matchPerson(read.secondName, lists.employees)?.id, read.rows(month), lists.clients,
                )
            } catch (problem: UnreadableSchedule) {
                trouble = problem.message
            }
            reading = false
        }
    }
    val count = plan?.count ?: 0
    FormSheet(
        "Import PDF", if (count == 0) "Add to the calendar" else "Add $count tasks", { if (plan == null) "Choose the PDF of the schedule first." else plan?.problem },
        person, "$count tasks are planned.", { plan?.let { person.workspace.add(it) } }, onClose,
    ) {
        ImportContent(plan, schedule, trouble, reading, lists, onPick = { pick.launch(arrayOf("application/pdf")) }, onUndo = { undoing = it }) { plan = it }
    }
    undoing?.let { past ->
        Question(
            "Take this import back?", { Text("The ${past.created} tasks that came from ${past.fileName} leave the calendar.") }, "Take it back", isDanger = true, onNo = { undoing = null },
        ) {
            undoing = null
            scope.launch { if (person.attempt { person.workspace.remove(past) }) { person.changed("The import is taken back."); onClose() } }
        }
    }
}

@Composable
fun ColumnScope.ImportContent(
    plan: ScheduleImport?, schedule: Schedule?, trouble: String?, reading: Boolean, lists: CalendarPage, onPick: () -> Unit, onUndo: (PastImport) -> Unit, onChange: (ScheduleImport) -> Unit,
) {
    Group("Schedule") {
        Text("A PDF with a date, a day and a column of clients for each of two people. Nothing is added until you confirm.", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        if (plan != null) FormRow("File") { Words(plan.fileName, Modifier.widthIn(max = 220.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1) }
        if (trouble != null) Text(trouble, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.late)
        Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { if (reading) Text("Reading…", Modifier.padding(8.dp), color = Viola.quiet) else SmallButton(if (plan == null) "Choose a PDF" else "Another PDF", Icons.File, onClick = onPick) }
    }
    if (plan != null) {
        Group {
            FormRow("Month") {
                RoundButton(Icons.Left, "Month before", size = 40.dp) { onChange(plan.moved(plan.month.minusMonths(1))) }
                Text(plan.month.format(monthName), style = MaterialTheme.typography.bodyLarge)
                RoundButton(Icons.Right, "Month after", size = 40.dp) { onChange(plan.moved(plan.month.plusMonths(1))) }
            }
            val people = lists.employees.asOptions()
            ChoiceRow(schedule?.firstName?.ifBlank { null } ?: "First column", people, setOfNotNull(plan.firstPerson)) { onChange(plan.copy(firstPerson = it.first())) }
            ChoiceRow(schedule?.secondName?.ifBlank { null } ?: "Second column", people, setOfNotNull(plan.secondPerson)) { onChange(plan.copy(secondPerson = it.first())) }
            FormRow("${plan.rows.size} days, ${plan.count} tasks") {
                Text(if (plan.unmatched == 0) "All clients found" else "${plan.unmatched} without a client", style = MaterialTheme.typography.labelLarge, color = if (plan.unmatched == 0) Viola.done else Viola.late)
            }
        }
        for (row in plan.rows) key(row.id) {
            fun change(new: ScheduleRow) = onChange(plan.copy(rows = plan.rows.map { if (it.id == row.id) new else it }))
            Group {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if (row.date != null) DayRow("Day", row.date!!) { change(row.copy(date = it, day = it.dayOfMonth)) }
                        else FormRow("Day ${row.day} is not in this month") { SmallButton("Set a day", Icons.Calendar) { change(row.copy(date = plan.month.atEndOfMonth(), day = plan.month.lengthOfMonth())) } }
                    }
                    RoundButton(Icons.Trash, "Remove this day", size = 40.dp, tint = Viola.quiet) { onChange(plan.copy(rows = plan.rows - row)) }
                }
                Column(row.first, schedule?.firstName?.ifBlank { null } ?: "First column", plan, onChange) { change(row.copy(first = it)) }
                Column(row.second, schedule?.secondName?.ifBlank { null } ?: "Second column", plan, onChange) { change(row.copy(second = it)) }
            }
        }
        SmallButton("Add a day", Icons.Plus) {
            val day = plan.rows.mapNotNull { it.date }.maxOrNull()?.plusDays(1)?.takeIf { YearMonth.from(it) == plan.month } ?: plan.month.atDay(1)
            onChange(plan.copy(rows = plan.rows + ScheduleRow((plan.rows.maxOfOrNull { it.id } ?: 0) + 1, day.dayOfMonth, day, emptyList(), emptyList())))
        }
    }
    if (lists.recentScheduleImports.isNotEmpty()) Group("Before") {
        for (past in lists.recentScheduleImports) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Words(past.fileName, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                val month = runCatching { YearMonth.parse(past.month.take(7)).format(monthName) }.getOrDefault(past.month)
                Text("$month, ${past.created} added" + (if (past.skipped > 0) ", ${past.skipped} were there already" else ""), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            if (past.isRemoved) Text("Taken back", style = MaterialTheme.typography.labelMedium, color = Viola.faint) else SmallButton("Undo", Icons.Undo) { onUndo(past) }
        }
    }
}

/** What one person has on one day: each name with its client, and a way to add one. */
@Composable
private fun Column(names: List<String>, person: String, plan: ScheduleImport, onPlan: (ScheduleImport) -> Unit, onNames: (List<String>) -> Unit) {
    val clients = plan.clients.asOptions()
    Text(person, Modifier.padding(start = 12.dp, top = 6.dp), style = MaterialTheme.typography.labelMedium, color = Viola.cream)
    names.forEachIndexed { place, name ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ChoiceRow(name, clients, setOfNotNull(plan.client(name)?.id)) { onPlan(plan.copy(chosen = plan.chosen + (scheduleKey(name) to it.first()))) } }
            RoundButton(Icons.Close, "Remove $name", size = 36.dp, tint = Viola.quiet) { onNames(names.filterIndexed { index, _ -> index != place }) }
        }
    }
    ChoiceRow("Add a client", clients, emptySet()) { chosen -> plan.clients.firstOrNull { it.id == chosen.first() }?.let { onNames(names + it.name) } }
}
