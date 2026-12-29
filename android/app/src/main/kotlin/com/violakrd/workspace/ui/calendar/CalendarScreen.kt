package com.violakrd.workspace.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.*
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.AddForm
import com.violakrd.workspace.ui.planning.Adding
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
fun CalendarScreen(person: SignedIn) {
    val model = person.calendar
    val scope = rememberCoroutineScope()
    val now by rememberNow(30_000)
    val today = Clock.local(now).toLocalDate()
    val base = remember { YearMonth.now(WorkspaceZone) }
    val pager = rememberPagerState(middle + base.until(model.shown, ChronoUnit.MONTHS).toInt()) { middle * 2 }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    var picking by remember { mutableStateOf<Picking?>(null) }
    var adding by remember { mutableStateOf<Adding?>(null) }
    var task by remember { mutableStateOf<WorkspaceTask?>(null) }
    var reminder by remember { mutableStateOf<Reminder?>(null) }
    var importing by remember { mutableStateOf(false) }
    var printing by remember { mutableStateOf<YearMonth?>(null) }
    fun monthAt(place: Int): YearMonth = base.plusMonths((place - middle).toLong())

    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { model.show(monthAt(it)) } }
    LaunchedEffect(model.dayToOpen) {
        val wanted = model.dayToOpen ?: return@LaunchedEffect
        pager.scrollToPage(middle + base.until(YearMonth.from(wanted), ChronoUnit.MONTHS).toInt())
        day = wanted
        model.dayToOpen = null
    }

    // Search and alerts can name a task as well. It opens as soon as its month is here.
    val named = model.taskToOpen
    val loaded = model.month(model.shown).value
    LaunchedEffect(named, loaded) {
        if (named == null || loaded == null) return@LaunchedEffect
        loaded.days.values.asSequence().flatMap { it.post + it.prepare + it.production }.firstOrNull { it.id == named }?.let { task = it }
        model.taskToOpen = null
    }

    val month = monthAt(pager.currentPage)
    val page = model.month(month).value
    val lists = model.lists
    fun turn(by: Int) = scope.launch { pager.animateScrollToPage(pager.currentPage + by) }
    HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 0) { place ->
        val shown = monthAt(place)
        val remote = model.month(shown)
        LaunchedEffect(shown, model.filter) { if (remote.value == null) remote.refresh() }
        MonthContent(shown, today, remote.value, remote.error, person.access.isClient, remote::refresh, { day = it }) {
            CalendarHeader(
                shown, lists, model.filter, person.access.isClient, isNow = shown == base,
                onTurn = { turn(it) }, onNow = { scope.launch { pager.animateScrollToPage(middle) } },
                onAdd = { adding = Adding.Work(if (shown == base) today else shown.atDay(1)) }, onPick = { picking = it }, onClear = { model.choose(CalendarModel.Filter()) },
                onPrint = { printing = shown }.takeIf { remote.value != null }, onImport = { importing = true }.takeIf { person.access.isAdmin && lists != null },
            )
        }
    }

    day?.let { chosen ->
        ModalBottomSheet(onDismissRequest = { day = null }, containerColor = Color(0xFF131416)) {
            DayContent(chosen, model.month(YearMonth.from(chosen)).value, person.access, now, onTask = { task = it }, onReminder = { reminder = it }) {
                DayButtons(lists, person.access) { adding = if (it) Adding.Extra(chosen) else Adding.Remind(chosen) }
            }
        }
    }
    adding?.let { if (lists != null) AddForm(it, lists, person) { adding = null } }
    task?.let { open ->
        val fresh = page?.days?.values?.asSequence()?.flatMap { it.post + it.prepare + it.production }?.firstOrNull { it.id == open.id }
        TaskSheet(fresh ?: open, person, onClose = { task = null })
    }
    reminder?.let { ReminderSheet(it, person, onClose = { reminder = null }) }
    if (importing && lists != null) ImportForm(lists, month, person) { importing = false }
    printing?.let { wanted -> model.month(wanted).value?.let { PrintMonth(it, person) { printing = null } } }
    picking?.let { which -> if (lists != null) PickerSheet(which, lists, model.filter, onChoose = { model.choose(it) }, onClose = { picking = null }) }
}

/** Extra work and a reminder are added from inside a day, as on the website. */
@Composable
private fun DayButtons(lists: CalendarPage?, access: Access, onAdd: (extra: Boolean) -> Unit) {
    if (lists == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!access.isClient) RoundButton(Icons.Plus, "Extra Task", size = 44.dp, tint = Viola.cream) { onAdd(true) }
        if (access.canAddReminders) RoundButton(Icons.Alarm, "Add Reminder", size = 44.dp, tint = Viola.cream) { onAdd(false) }
    }
}

internal enum class Picking(val title: String) { Clients("Clients"), Employees("Employees") }

private val control = RoundedCornerShape(12.dp)
private val controlFill = Brush.linearGradient(listOf(Color(0xFF232323), Color(0xFF141414)))

/** A field or button of the calendar's head. */
@Composable
private fun Control(words: String, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 40.dp, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val view = LocalView.current
    // The website's height, inside a place that is easy to touch.
    Box(modifier.heightIn(min = 48.dp).clip(control).clickable(role = Role.Button, onClickLabel = words) { view.tick(); onClick() }.semantics { contentDescription = words }, Alignment.Center) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = height).clip(control).background(controlFill).border(1.dp, Color(0x1AFFFFFF), control).padding(horizontal = 10.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically, content = content,
        )
    }
}

@Composable
internal fun CalendarHeader(
    month: YearMonth, lists: CalendarPage?, filter: CalendarModel.Filter, isClient: Boolean, isNow: Boolean,
    onTurn: (Int) -> Unit, onNow: () -> Unit, onAdd: () -> Unit, onPick: (Picking) -> Unit, onClear: () -> Unit, onPrint: (() -> Unit)? = null, onImport: (() -> Unit)? = null,
) {
    Panel(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Control("Previous month", Modifier.width(44.dp), 36.dp, { onTurn(-1) }) { Icon(Icons.Left, null, Modifier.size(18.dp)) }
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(control).clickable(!isNow, "Go to this month", Role.Button, onClick = onNow),
                Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(month.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH), Modifier.alignByBaseline(), Viola.cream, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    Text("${month.year}", Modifier.alignByBaseline(), Viola.quiet, style = MaterialTheme.typography.titleSmall)
                }
            }
            Control("Next month", Modifier.width(44.dp), 36.dp, { onTurn(1) }) { Icon(Icons.Right, null, Modifier.size(18.dp)) }
        }
        if (lists?.canCreateTasks == true) Box(
            Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 44.dp).clip(control).background(Viola.cream).clickable(role = Role.Button, onClick = onAdd), Alignment.Center,
        ) { Text("+ Add Task", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Color(0xFF111111)) }
        if (lists?.canFilterOverview == true && !isClient) Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
            val client = (lists.clientPreviewClients.ifEmpty { lists.clients }).firstOrNull { it.id == filter.clientId }
            val person = lists.employees.firstOrNull { it.id == filter.personId }
            PickerField(Picking.Clients, client?.name, client?.mainLogoUrl, Modifier.weight(1f), onClear) { onPick(Picking.Clients) }
            PickerField(Picking.Employees, person?.name, person?.avatarUrl, Modifier.weight(1f), onClear) { onPick(Picking.Employees) }
        }
        if (onPrint != null || onImport != null) Row(Modifier.padding(top = if (lists?.canFilterOverview == true && !isClient) 0.dp else 6.dp), Arrangement.spacedBy(8.dp)) {
            if (onPrint != null) Control("Print this month", Modifier.weight(1f), onClick = onPrint) { Icon(Icons.Printer, null, Modifier.size(17.dp), Viola.cream); Text("Print", style = MaterialTheme.typography.labelLarge, color = Viola.cream) }
            if (onImport != null) Control("Import a schedule from a PDF", Modifier.weight(1f), onClick = onImport) { Icon(Icons.Upload, null, Modifier.size(17.dp), Viola.cream); Text("Import PDF", style = MaterialTheme.typography.labelLarge, color = Viola.cream, maxLines = 1) }
        }
    }
}

@Composable
private fun PickerField(which: Picking, name: String?, picture: String?, modifier: Modifier, onClear: () -> Unit, onOpen: () -> Unit) = Row(modifier, Arrangement.spacedBy(6.dp)) {
    Control(if (name == null) which.title else "${which.title}: $name", Modifier.weight(1f), onClick = onOpen) {
        if (name != null) { if (which == Picking.Clients) Logo(picture, name, 26.dp) else Portrait(picture, name, 26.dp) }
        Words(name ?: which.title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = Viola.cream, maxLines = 1)
        if (name == null) Icon(Icons.Down, null, Modifier.size(16.dp), Viola.quiet)
    }
    if (name != null) Control("Show all", Modifier.width(44.dp), onClick = onClear) { Icon(Icons.Close, null, Modifier.size(16.dp)) }
}

private val week = listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)
private val fridayText = Color(0xFFFCA5A5)

@Composable
fun MonthContent(
    month: YearMonth, today: LocalDate, page: CalendarPage?, problem: String?, isClient: Boolean, onRetry: () -> Unit, onDay: (LocalDate) -> Unit, header: @Composable () -> Unit = {},
) {
    val room = LocalRoom.current
    var chosen by remember { mutableStateOf<String?>(null) }
    val figures = remember(page, isClient) { page?.figures(isClient).orEmpty() }
    val slugs = figures.firstOrNull { it.title == chosen }?.slugs.orEmpty()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(top = room.calculateTopPadding() + 8.dp, bottom = room.calculateBottomPadding() + 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 860.dp), Arrangement.spacedBy(12.dp)) {
            header()
            if (problem != null && page != null) OldNews(problem)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), Arrangement.spacedBy(4.dp)) {
                    for (day in week) {
                        val isFriday = day == DayOfWeek.FRIDAY
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            Modifier.weight(1f).clip(shape).background(if (isFriday) Color(0xFF2A1518) else Color(0xFF171717))
                                .border(1.dp, if (isFriday) Color(0x33EF4444) else Viola.cream.copy(alpha = 0.32f), shape).padding(vertical = 7.dp),
                            Alignment.Center,
                        ) {
                            Text(
                                day.name.take(1) + day.name.substring(1, 3).lowercase(), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isFriday) fridayText else Viola.cream, maxLines = 1, softWrap = false,
                            )
                        }
                    }
                }
                val before = month.atDay(1).dayOfWeek.value % 7
                repeat((before + month.lengthOfMonth() + 6) / 7) { row ->
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                        repeat(7) { column ->
                            val number = row * 7 + column - before + 1
                            if (number !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                            else {
                                val date = month.atDay(number)
                                val entries = page?.entriesOn(date).orEmpty().filter { it.phase == TaskPhase.Post && (slugs.isEmpty() || it.workType?.slug in slugs) }
                                DayCell(date, date == today, entries, page?.calendarReminders.orEmpty().count { it.day == date }, Modifier.weight(1f)) { onDay(date) }
                            }
                        }
                    }
                }
            }
            when {
                page != null -> {
                    val person = page.employees.firstOrNull { it.id == page.selectedUserId }?.takeIf { page.canFilterOverview }
                    val client = page.previewClient ?: page.clientPreviewClients.firstOrNull { it.id == page.selectedClientId }
                    Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        if (client != null && !isClient) Logo(client.mainLogoUrl, client.name, 36.dp) else if (person != null) Portrait(person.avatarUrl, person.name, 36.dp)
                        Words(if (isClient) "Your calendar" else client?.name ?: person?.name ?: "All clients", style = MaterialTheme.typography.titleLarge)
                    }
                    Figures(figures, chosen) { chosen = if (chosen == it) null else it }
                }
                problem != null -> Quiet(Icons.Offline, "This month could not be loaded", problem, retry = onRetry)
                else -> Waiting()
            }
        }
    }
}

@Composable
private fun DayCell(date: LocalDate, isToday: Boolean, entries: List<CalendarEntry>, reminders: Int, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val isFriday = date.dayOfWeek == DayOfWeek.FRIDAY
    val words = "${date.format(Clock.day)}, ${entries.size} tasks" + if (reminders > 0) ", $reminders reminders" else ""
    Column(
        modifier.height(60.dp).clip(shape).background(if (isFriday) Color(0xFF211114) else Color(0xFF171717))
            .border(1.dp, if (isToday) Viola.cream else if (isFriday) Color(0xFF442E31) else Color(0xFF292929), shape)
            .clickable(role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = words; role = Role.Button; onClick { onClick(); true } }.padding(3.dp),
        Arrangement.spacedBy(2.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Box(
                Modifier.size(17.dp).clip(CircleShape).background(if (isToday) { if (isFriday) fridayText else Viola.cream } else if (isFriday) Color(0x1AF87171) else Color(0x10FFFFFF)),
                Alignment.Center,
            ) {
                // The circle is part of the picture of a month, so its number keeps its size.
                Text("${date.dayOfMonth}", style = MaterialTheme.typography.labelSmall.copy(fontSize = fixed(9), lineHeight = fixed(11), fontWeight = FontWeight.Bold), color = if (isToday) Color(0xFF111111) else if (isFriday) fridayText else Viola.text, maxLines = 1, softWrap = false)
            }
            if (reminders > 0) Icon(Icons.Alarm, null, Modifier.size(11.dp), Color(0xFFF07171))
        }
        if (entries.isNotEmpty()) {
            val columns = logoColumns(entries.size)
            Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
                for (row in entries.chunked(columns)) Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
                    for (entry in row) BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
                        Logo(entry.logoUrl ?: entry.client?.mainLogoUrl, entry.client?.name.orEmpty(), minOf(maxWidth, maxHeight))
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** A text size that does not grow with the phone's setting, for numbers inside a fixed picture. */
@Composable
private fun fixed(size: Int) = with(androidx.compose.ui.platform.LocalDensity.current) { size.dp.toSp() }

@Composable
private fun Figures(figures: List<CalendarFigure>, chosen: String?, onChoose: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val shape = RoundedCornerShape(12.dp)
    for (row in figures.chunked(2)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        for (one in row) {
            val color = when (one.title) { "Designs" -> Viola.design; "Reels" -> Viola.reel; else -> null }
            val fill = when (one.title) {
                "Completed", "Posts done" -> Brush.horizontalGradient(listOf(Color(0xFF234231), Color(0xFF151D18)))
                "Pending", "XAM" -> Brush.horizontalGradient(listOf(Color(0xFF43262A), Color(0xFF201619)))
                else -> SolidColor(color?.copy(alpha = 0.08f) ?: Color(0x08FFFFFF))
            }
            val line = when (one.title) { "Completed", "Posts done" -> Color(0x3372B88A); "Pending", "XAM" -> Color(0x33CC7A80); else -> color?.copy(alpha = 0.25f) ?: Color(0x10FFFFFF) }
            val icon = when (one.title) {
                "Clients scheduled" -> Icons.Person; "Total scheduled" -> Icons.Calendar; "Designs", "Extra Design" -> Icons.Palette; "Stories" -> Icons.Sparkles
                "Completed", "Posts done", "Reels posted" -> Icons.Check; "Pending" -> Icons.Clock; "Reels editing" -> Icons.Clapper; else -> Icons.Video
            }
            val isOn = chosen == one.title
            Row(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clip(shape).background(fill).border(if (isOn) 2.dp else 1.dp, if (isOn) color ?: Viola.cream else line, shape)
                    .then(if (one.slugs.isEmpty()) Modifier else Modifier.toggleable(isOn, role = Role.Switch) { onChoose(one.title) }).semantics(mergeDescendants = true) {}.padding(horizontal = 11.dp, vertical = 9.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(15.dp), color ?: Viola.quiet)
                Text(one.title, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall.copy(hyphens = androidx.compose.ui.text.style.Hyphens.Auto), color = color ?: Viola.quiet)
                Text("${one.count}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = color ?: Viola.text)
            }
        }
        if (row.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
fun DayContent(day: LocalDate, page: CalendarPage?, access: Access, now: java.time.Instant, onTask: (WorkspaceTask) -> Unit, onReminder: (Reminder) -> Unit, actions: @Composable () -> Unit = {}) {
    val tasks = page?.tasksOn(day) ?: CalendarDay()
    val reminders = page?.calendarReminders.orEmpty().filter { it.day == day }.sortedBy { it.at }
    val work = remember(tasks, access.account) { if (access.isClient) tasks.post else tasks.post.inOrderFor(access.account) }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("DAY OVERVIEW", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp), color = Viola.quiet)
                    Text(day.format(Clock.day), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                }
                actions()
            }
        }
        if (page == null) { item { Waiting() }; return@LazyColumn }
        if (reminders.isNotEmpty()) {
            item("reminders") { SectionTitle("Reminders", Modifier.padding(top = 6.dp), reminders.size) }
            items(reminders, key = { "r${it.id}" }) { ReminderRow(it, now) { onReminder(it) } }
        }
        item("work") { SectionTitle("Tasks Day", Modifier.padding(top = 6.dp), work.size) }
        if (work.isEmpty()) item("none") { Quiet(Icons.Calendar, "No tasks scheduled.") }
        items(work, key = { it.id }) { task -> TaskRow(task, access.seesTeamDetails, task.status(TaskPhase.Post)) { onTask(task) } }
    }
}

/** The clients or the people of the calendar, with a search. Only one of the two can be chosen at a time. */
@Composable
private fun PickerSheet(which: Picking, page: CalendarPage, filter: CalendarModel.Filter, onChoose: (CalendarModel.Filter) -> Unit, onClose: () -> Unit) {
    // The list of a filtered month can be shorter, so the first full one stays while the sheet is open.
    val all = remember {
        if (which == Picking.Clients) page.clientPreviewClients.ifEmpty { page.clients }.map { Triple(it.id, it.name, it.mainLogoUrl) } else page.employees.map { Triple(it.id, it.name, it.avatarUrl) }
    }
    var search by remember { mutableStateOf("") }
    val now = if (which == Picking.Clients) filter.clientId else filter.personId
    fun choose(id: Int?) { onChoose(if (which == Picking.Clients) CalendarModel.Filter(clientId = id) else CalendarModel.Filter(personId = id)); onClose() }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Viola.raised) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item { Text(which.title, Modifier.padding(4.dp), style = MaterialTheme.typography.titleLarge) }
            if (all.size > 8) item { Field("Search", search, { search = it }, Modifier.fillMaxWidth().padding(bottom = 6.dp)) }
            item { Choice(if (which == Picking.Clients) "All clients" else "All employees", null, now == null) { choose(null) } }
            items(all.filter { it.second.contains(search.trim(), ignoreCase = true) }, key = { it.first ?: 0 }) { (id, name, picture) -> Choice(name, picture, id == now) { choose(id) } }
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
