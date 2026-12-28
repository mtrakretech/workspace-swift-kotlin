package com.violakrd.workspace.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.*
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.AddForm
import com.violakrd.workspace.ui.planning.Adding
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private const val middle = 1200

@Composable
fun CalendarScreen(person: SignedIn, openArea: (Area) -> Unit) {
    val model = person.calendar
    val scope = rememberCoroutineScope()
    val now by rememberNow(30_000)
    val today = Clock.local(now).toLocalDate()
    val base = remember { YearMonth.now(WorkspaceZone) }
    val pager = rememberPagerState(middle + base.until(model.shown, ChronoUnit.MONTHS).toInt()) { middle * 2 }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    var filtering by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<Adding?>(null) }
    var task by remember { mutableStateOf<WorkspaceTask?>(null) }
    var reminder by remember { mutableStateOf<Reminder?>(null) }
    fun monthAt(place: Int): YearMonth = base.plusMonths((place - middle).toLong())

    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { model.show(monthAt(it)) } }
    LaunchedEffect(model.dayToOpen) {
        val wanted = model.dayToOpen ?: return@LaunchedEffect
        pager.scrollToPage(middle + base.until(YearMonth.from(wanted), ChronoUnit.MONTHS).toInt())
        day = wanted
        model.dayToOpen = null
    }

    val room = LocalRoom.current
    val month = monthAt(pager.currentPage)
    val page = model.month(month).value
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(month.format(Clock.month)) {
            if (month != base) RoundButton(Icons.Undo, "This month", size = 42.dp) { scope.launch { pager.animateScrollToPage(middle) } }
            RoundButton(Icons.Left, "Month before", size = 42.dp) { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }
            RoundButton(Icons.Right, "Next month", size = 42.dp) { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }
        }
        Sections(person.access, person.updates.value?.production ?: 0, openArea) {
            AddMenu(model.lists, person.access, today) { adding = it }
            if (page?.canFilterOverview == true) RoundButton(Icons.Filter, "Filter", size = 42.dp, tint = if (model.filter.isEmpty) Viola.text else Viola.cream) { filtering = true }
        }
        HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 0) { place ->
            val shown = monthAt(place)
            val remote = model.month(shown)
            LaunchedEffect(shown, model.filter) { if (remote.value == null) remote.refresh() }
            MonthContent(shown, today, remote.value, remote.error, room.calculateBottomPadding(), remote::refresh) { day = it }
        }
    }

    day?.let { chosen ->
        ModalBottomSheet(onDismissRequest = { day = null }, containerColor = Color(0xFF131416)) {
            DayContent(chosen, model.month(YearMonth.from(chosen)).value, person.access, now, onTask = { task = it }, onReminder = { reminder = it }) {
                AddMenu(model.lists, person.access, chosen) { adding = it }
            }
        }
    }
    val lists = model.lists
    adding?.let { if (lists != null) AddForm(it, lists, person) { adding = null } }
    task?.let { open ->
        val fresh = page?.days?.values?.asSequence()?.flatMap { it.post + it.prepare + it.production }?.firstOrNull { it.id == open.id }
        TaskSheet(fresh ?: open, person, onClose = { task = null })
    }
    reminder?.let { ReminderSheet(it, person, onClose = { reminder = null }) }
    if (filtering && page != null) FilterSheet(page, model.filter, onChoose = { model.choose(it) }, onClose = { filtering = false })
}

/** What this person can add to a day. */
@Composable
private fun AddMenu(lists: CalendarPage?, access: Access, day: LocalDate, onAdd: (Adding) -> Unit) {
    if (lists == null) return
    var open by remember { mutableStateOf(false) }
    Box {
        RoundButton(Icons.Plus, "Add", size = 42.dp, tint = Viola.cream) { open = true }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium, containerColor = Color(0xFF26282B)) {
            fun choose(adding: Adding) { open = false; onAdd(adding) }
            if (lists.canCreateTasks) DropdownMenuItem({ Text("New work") }, { choose(Adding.Work(day)) }, leadingIcon = { Icon(Icons.Calendar, null, Modifier.size(20.dp)) })
            if (access.canAddReminders) DropdownMenuItem({ Text("Reminder") }, { choose(Adding.Remind(day)) }, leadingIcon = { Icon(Icons.Alarm, null, Modifier.size(20.dp)) })
            DropdownMenuItem({ Text("Extra work") }, { choose(Adding.Extra(day)) }, leadingIcon = { Icon(Icons.Sparkles, null, Modifier.size(20.dp)) })
        }
    }
}

/** Production, Spaces and Reports stand beside the calendar, for those who may open them. */
@Composable
fun Sections(access: Access, productionBadge: Int, openArea: (Area) -> Unit, actions: @Composable () -> Unit = {}) {
    val sections = listOf(
        Triple(Area.Production, "Production", Icons.Clapper), Triple(Area.Spaces, "Spaces", Icons.Panels),
        Triple(Area.Reports, "Reports", Icons.Chart), Triple(Area.LateWork, "Late work", Icons.Clock),
    ).filter { access.canOpen(it.first) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        actions()
        for ((area, title, icon) in sections) SectionChip(title, icon, if (area == Area.Production) productionBadge else 0) { openArea(area) }
    }
}

@Composable
private fun SectionChip(title: String, icon: ImageVector, badge: Int, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(Viola.raised).border(1.dp, Viola.lineSoft, CircleShape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(17.dp), Viola.cream)
        Text(title, style = MaterialTheme.typography.titleSmall)
        Unread(badge)
    }
}

private val week = listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)

@Composable
fun MonthContent(month: YearMonth, today: LocalDate, page: CalendarPage?, problem: String?, bottom: androidx.compose.ui.unit.Dp, onRetry: () -> Unit, onDay: (LocalDate) -> Unit) {
    var kind by remember { mutableStateOf<Summary?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(top = 8.dp, bottom = bottom + 12.dp), Arrangement.spacedBy(12.dp)) {
        if (problem != null && page != null) OldNews(problem)
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(8.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                for (day in week) Text(
                    day.name.take(1) + day.name.substring(1, 3).lowercase(), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall, color = if (day == DayOfWeek.FRIDAY) Viola.reel else Viola.quiet, textAlign = TextAlign.Center,
                )
            }
            val first = month.atDay(1)
            val start = first.minusDays((first.dayOfWeek.value % 7).toLong())
            val rows = ((first.dayOfWeek.value % 7) + month.lengthOfMonth() + 6) / 7
            repeat(rows) { row ->
                Row(Modifier.fillMaxWidth()) {
                    repeat(7) { column ->
                        val date = start.plusDays((row * 7 + column).toLong())
                        val entries = page?.entriesOn(date).orEmpty().filter { it.phase == TaskPhase.Post && (kind == null || kind!!.fits(it.workType)) }
                        val reminders = page?.calendarReminders.orEmpty().count { it.day == date }
                        DayCell(date, YearMonth.from(date) == month, date == today, entries, reminders, Modifier.weight(1f)) { onDay(date) }
                    }
                }
            }
        }
        when {
            page != null -> SummaryTiles(page.summary(), kind) { kind = if (kind == it) null else it }
            problem != null -> Quiet(Icons.Offline, "This month could not be loaded", problem, retry = onRetry)
            else -> Waiting()
        }
    }
}

enum class Summary(val title: String) {
    Designs("Designs"), Reels("Reels"), Stories("Stories");

    fun fits(type: WorkType?): Boolean = when (this) {
        Designs -> type?.slug in setOf("post", "over-post")
        Reels -> type?.slug in setOf("reel", "over-reel")
        Stories -> type?.slug in setOf("story", "over-story")
    }
}

@Composable
private fun DayCell(date: LocalDate, inMonth: Boolean, isToday: Boolean, entries: List<CalendarEntry>, reminders: Int, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val words = "${date.format(Clock.day)}, ${entries.size} tasks" + if (reminders > 0) ", $reminders reminders" else ""
    Column(
        modifier.padding(2.dp).height(74.dp).clip(shape).background(if (isToday) Viola.cream.copy(alpha = 0.12f) else if (inMonth) Viola.inset else Color.Transparent)
            .then(if (isToday) Modifier.border(1.dp, Viola.cream, shape) else Modifier)
            .clickable(onClick = onClick).semantics(mergeDescendants = true) { contentDescription = words }.padding(4.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
    ) {
        val color = when {
            !inMonth -> Viola.faint.copy(alpha = 0.5f)
            isToday -> Viola.cream
            date.dayOfWeek == DayOfWeek.FRIDAY -> Viola.reel
            else -> Viola.text
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("${date.dayOfMonth}", style = MaterialTheme.typography.labelMedium, color = color, fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium)
            if (reminders > 0) Box(Modifier.size(5.dp).clip(CircleShape).background(Viola.cream))
        }
        // Two by two logos. A fourth place says how many more there are.
        val shown = if (entries.size > 4) entries.take(3) else entries
        FlowRow(maxItemsInEachRow = 2, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (entry in shown) Portrait(entry.logoUrl ?: entry.client?.mainLogoUrl, entry.client?.name.orEmpty(), 18.dp, ring = entry.workType?.kind?.color ?: Viola.line)
            if (entries.size > 4) Box(Modifier.size(18.dp).clip(CircleShape).background(Viola.line), Alignment.Center) {
                Text("+${entries.size - 3}", style = MaterialTheme.typography.labelSmall.copy(fontSize = androidx.compose.ui.unit.TextUnit(8f, androidx.compose.ui.unit.TextUnitType.Sp)))
            }
        }
    }
}

@Composable
private fun SummaryTiles(summary: CalendarSummary, chosen: Summary?, onChoose: (Summary) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((kind, count, color) in listOf(
                Triple(Summary.Designs, summary.designs, Viola.design), Triple(Summary.Reels, summary.reels, Viola.reel), Triple(Summary.Stories, summary.stories, Viola.quiet),
            )) {
                val on = chosen == kind
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if (on) color.copy(alpha = 0.18f) else Viola.raised)
                        .border(1.dp, if (on) color else Viola.lineSoft, RoundedCornerShape(20.dp)).clickable { onChoose(kind) }.padding(14.dp),
                ) {
                    Text("$count", style = MaterialTheme.typography.headlineMedium, color = color)
                    Text(kind.title, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                }
            }
        }
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
            val part = if (summary.total == 0) 0f else summary.completed.toFloat() / summary.total
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${summary.completed} of ${summary.total} done", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text("${summary.clients} clients", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            LinearWavyProgressIndicator(progress = { part }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), color = Viola.done, trackColor = Viola.line)
            if (summary.extraDesigns + summary.extraReels > 0) Text(
                "Extra: ${summary.extraDesigns} designs, ${summary.extraReels} reels", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet,
            )
        }
    }
}

@Composable
fun DayContent(day: LocalDate, page: CalendarPage?, access: Access, now: java.time.Instant, onTask: (WorkspaceTask) -> Unit, onReminder: (Reminder) -> Unit, actions: @Composable () -> Unit = {}) {
    val tasks = page?.tasksOn(day) ?: CalendarDay()
    val reminders = page?.calendarReminders.orEmpty().filter { it.day == day }.sortedBy { it.at }
    val groups = listOf(TaskPhase.Post to tasks.post, TaskPhase.Prepare to tasks.prepare, TaskPhase.Production to tasks.production).filter { it.second.isNotEmpty() }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(day.format(Clock.day), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                actions()
            }
        }
        if (page == null) item { Waiting() }
        else if (groups.isEmpty() && reminders.isEmpty()) item { Quiet(Icons.Calendar, "Nothing on this day") }
        for ((phase, list) in groups) {
            item(phase) { SectionTitle(phase.label, Modifier.padding(top = 6.dp), list.size) }
            items(list, key = { "$phase${it.id}" }) { task -> TaskRow(task, access.seesTeamDetails, task.status(phase)) { onTask(task) } }
        }
        if (reminders.isNotEmpty()) {
            item("reminders") { SectionTitle("Reminders", Modifier.padding(top = 6.dp), reminders.size) }
            items(reminders, key = { "r${it.id}" }) { ReminderRow(it, now) { onReminder(it) } }
        }
    }
}

@Composable
private fun FilterSheet(page: CalendarPage, filter: CalendarModel.Filter, onChoose: (CalendarModel.Filter) -> Unit, onClose: () -> Unit) {
    // The list of a filtered month can be shorter, so the first full one stays while the sheet is open.
    val clients = remember { page.clientPreviewClients.ifEmpty { page.clients } }
    val people = remember { page.employees }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Viola.raised) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Show only", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    if (!filter.isEmpty) TextButton(onClick = { onChoose(CalendarModel.Filter()); onClose() }) { Text("Show all", color = Viola.cream) }
                }
            }
            if (clients.isNotEmpty()) item { SectionTitle("Client", Modifier.padding(top = 8.dp)) }
            items(clients, key = { "c${it.id}" }) { client ->
                Choice(client.name, client.mainLogoUrl, client.id == filter.clientId) {
                    onChoose(filter.copy(clientId = client.id.takeIf { it != filter.clientId }))
                }
            }
            if (people.isNotEmpty()) item { SectionTitle("Person", Modifier.padding(top = 8.dp)) }
            items(people, key = { "p${it.id}" }) { one ->
                Choice(one.name, one.avatarUrl, one.id == filter.personId) {
                    onChoose(filter.copy(personId = one.id.takeIf { it != filter.personId }))
                }
            }
        }
    }
}

@Composable
private fun Choice(name: String, picture: String?, isChosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (isChosen) Viola.cream.copy(alpha = 0.12f) else Color.Transparent).clickable(onClick = onClick).padding(8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Portrait(picture, name, 38.dp)
        Words(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        if (isChosen) Icon(Icons.Check, "Chosen", Modifier.size(20.dp), Viola.cream)
    }
}
