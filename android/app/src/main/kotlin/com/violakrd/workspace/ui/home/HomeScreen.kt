package com.violakrd.workspace.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.ReminderEditor
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.LocalWinter
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Winter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/** Everything Home draws. The screen fills it from the server, and the picture tests from invented answers. */
@Immutable
data class HomeState(
    val account: Account,
    val access: Access,
    val page: DashboardPage?,
    val problem: String? = null,
    val now: Instant = Instant.now(),
    val attendance: Attendance? = null,
    val attendanceFailed: Boolean = false,
    val weather: Weather? = null,
    val weatherFailed: Boolean = false,
    val city: City = City.Erbil,
    val refreshing: Boolean = false,
    val asked: RemindersAsked? = null,
    /** How much of a new story is sent, from 0 to 1. */
    val sending: Float? = null,
)

class HomeActions(
    val refresh: () -> Unit = {},
    val openTask: (WorkspaceTask) -> Unit = {},
    val openStory: (StoryPerson) -> Unit = {},
    val addStory: () -> Unit = {},
    val chooseCity: (City) -> Unit = {},
    val reminders: ReminderActions = ReminderActions(),
    val remindersShown: () -> Unit = {},
)

@Composable
fun HomeScreen(person: SignedIn) {
    val model = person.home
    val scope = rememberCoroutineScope()
    val now by rememberNow(15_000)
    var pulling by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<WorkspaceTask?>(null) }
    var editing by remember { mutableStateOf<Reminder?>(null) }
    val page = model.page.value

    // The server says when a story is ready, but a circle that waits should not stand still for a minute.
    val waits = page?.stories?.hasPreparing == true
    LaunchedEffect(waits) { while (waits) { delay(6_000); model.page.refresh() } }

    HomeContent(
        HomeState(
            person.account, person.access, page, model.page.error, now, model.attendance.value, model.attendance.error != null,
            model.weather.value, model.weather.error != null, model.city, pulling, model.asked, person.stories.progress,
        ),
        HomeActions(
            refresh = { scope.launch { pulling = true; model.pull(); pulling = false } },
            openTask = { task = it },
            openStory = { one -> page?.stories?.let { person.stories.watch(it, one.id) } },
            addStory = { person.stories.add() },
            chooseCity = { scope.launch { model.choose(it) } },
            reminders = ReminderActions(
                finish = { person.scope.launch { model.finish(it) } }, edit = { editing = it }, delete = { person.scope.launch { model.delete(it) } },
            ),
            remindersShown = { model.asked = null },
        ),
    )

    task?.let { open ->
        // After a change the sheet shows the server's fresh copy of the same task.
        val all = page?.let { it.yesterdayTasks + it.todayTasks + it.tomorrowTasks }.orEmpty()
        TaskSheet(all.firstOrNull { it.id == open.id } ?: open, person, onClose = { task = null })
    }
    editing?.let { ReminderEditor(it, person) { editing = null } }
}

@Composable
fun HomeContent(state: HomeState, actions: HomeActions) {
    val room = LocalRoom.current
    val pull = rememberPullToRefreshState()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val page = state.page
    val asked = state.asked
    LaunchedEffect(asked, page != null) {
        if (asked == null || page == null) return@LaunchedEffect
        // Only what is on the screen or near it exists in a long list, so the card comes first and its row then.
        val last = list.layoutInfo.totalItemsCount - 1
        if (last >= 0) list.animateScrollToItem(last)
        if (page.calendarReminders.named(asked.reminder) == null) actions.remindersShown()
    }
    PullToRefreshBox(
        isRefreshing = state.refreshing, onRefresh = actions.refresh, state = pull,
        indicator = { PullToRefreshDefaults.LoadingIndicator(pull, state.refreshing, Modifier.align(Alignment.TopCenter).padding(top = room.calculateTopPadding()), color = Viola.cream, containerColor = Viola.raised) },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            val side = if (wide) 32.dp else 16.dp
            LazyColumn(
                Modifier.fillMaxSize(), list,
                contentPadding = PaddingValues(side, room.calculateTopPadding() + 12.dp, side, room.calculateBottomPadding() + 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val stories = page?.stories?.takeIf { !it.isEmpty }
                if (stories != null) item("stories") { Box(Modifier.bleed(side)) { StoriesRow(stories, actions.openStory, actions.addStory, state.sending) } }
                if (page == null) {
                    item("empty") {
                        if (state.problem == null) Waiting()
                        else Quiet(Icons.Offline, "Home could not be loaded", state.problem, retry = actions.refresh)
                    }
                    return@LazyColumn
                }
                if (state.problem != null) item("old") { OldNews(state.problem) }
                if (state.access.hasAttendance) item("attendance") { AttendanceCard(state.attendance, state.attendanceFailed) }
                item("weather") { WeatherCards(state.weather, state.weatherFailed, state.city, state.now, actions.chooseCity) }
                item("stats") { Stats(page.stats, wide) }
                val days = listOf(
                    DayOfWork("Yesterday", page.yesterdayTasks, "No tasks yesterday"), DayOfWork("Today", page.todayTasks, "No tasks today"), DayOfWork("Tomorrow", page.tomorrowTasks, "No tasks tomorrow"),
                )
                if (wide) item("days") {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        days.forEachIndexed { index, day -> DayCard(day, index, state, actions.openTask, Modifier.weight(1f)) }
                    }
                } else days.forEachIndexed { index, day -> item(day.title) { DayCard(day, index, state, actions.openTask) } }
                if (page.calendarReminders.isNotEmpty()) item("reminders") {
                    RemindersCard(page.calendarReminders, state.now, state.account.id, actions.reminders, page.calendarReminders.named(asked?.reminder), actions.remindersShown)
                }
            }
        }
        val fresh = page?.stories?.others.orEmpty().filter { it.hasNew }
        val isAway by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
        AnimatedVisibility(
            isAway && fresh.isNotEmpty(), Modifier.align(Alignment.TopCenter).padding(top = room.calculateTopPadding() + 6.dp),
            enter = fadeIn() + slideInVertically { -it / 2 }, exit = fadeOut() + slideOutVertically { -it / 2 },
        ) { NewStories(fresh) { scope.launch { list.animateScrollToItem(0) } } }
    }
}

/** Lets a row that slides sideways reach the edges of the screen, although the list around it has a margin. */
private fun Modifier.bleed(side: androidx.compose.ui.unit.Dp) = layout { measurable, limits ->
    val extra = side.roundToPx()
    val placeable = measurable.measure(limits.copy(maxWidth = limits.maxWidth + extra * 2, minWidth = 0))
    layout(limits.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

/** Shown over the last known data when a fresh answer did not come. */
@Composable
fun OldNews(problem: String) {
    Row(Modifier.clip(CircleShape).background(Viola.late.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(Icons.Offline, null, Modifier.size(16.dp), Viola.late)
        Text("$problem Showing the last update.", style = MaterialTheme.typography.bodySmall)
    }
}

private val doneFill = Brush.linearGradient(0f to Color(0xFF20362B), 0.55f to Color(0xFF17251E), 1f to Color(0xFF171B18))

@Composable
private fun Stats(stats: DashboardStats, wide: Boolean) {
    val tiles = listOf<@Composable (Modifier) -> Unit>(
        { Tile("Today’s designs", stats.designsToday, Viola.design, null, 0, it) }, { Tile("Today’s reels", stats.reelsToday, Viola.reel, null, 1, it) },
        { Tile("Designs completed", stats.designsDone, null, doneFill, 2, it) }, { Tile("Reels completed", stats.reelsDone, null, doneFill, 0, it) },
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in tiles.chunked(if (wide) 4 else 2)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
            for (tile in row) tile(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun Tile(name: String, count: Int, accent: Color?, fill: Brush?, snow: Int, modifier: Modifier) {
    val isWinter = LocalWinter.current
    Panel(
        modifier.heightIn(min = 96.dp), shape = RoundedCornerShape(24.dp), snow = snow,
        fill = if (isWinter) null else accent?.let { SolidColor(it.copy(alpha = 0.08f)) } ?: fill,
        line = if (isWinter) null else accent?.copy(alpha = 0.25f) ?: Color(0x5553735E),
    ) {
        Text("${counted(count)}", style = MaterialTheme.typography.displaySmall.copy(fontSize = 36.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold), color = if (isWinter) Winter.text else accent ?: Color(0xFFC6E6CE))
        Spacer(Modifier.height(5.dp))
        Text(name.uppercase(), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.8.sp, fontWeight = FontWeight.SemiBold), color = if (isWinter) Winter.quiet else Viola.quiet)
    }
}

/** A number that runs up to its value once, and from the old to the new one when it changes. */
@Composable
private fun counted(value: Int): Int {
    var known by rememberSaveable { mutableIntStateOf(0) }
    val shown = remember { Animatable(known.toFloat()) }
    LaunchedEffect(value) {
        known = value
        shown.animateTo(value.toFloat(), tween(600))
    }
    return shown.value.toInt()
}

private class DayOfWork(val title: String, val tasks: List<WorkspaceTask>, val empty: String)

@Composable
private fun DayCard(day: DayOfWork, index: Int, state: HomeState, onOpen: (WorkspaceTask) -> Unit, modifier: Modifier = Modifier) {
    val isToday = index == 1
    val isWinter = LocalWinter.current
    // A client reads the list as the team planned it. Everyone else finds their own work first.
    val tasks = remember(day.tasks, state.account) { if (state.access.isClient) day.tasks else day.tasks.inOrderFor(state.account) }
    Panel(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), snow = index, line = if (isToday && !isWinter) Color(0x4DD4A017) else null) {
        Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(day.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = if (isToday) Color(0xFFD4A017) else Viola.text)
            GoldCount(tasks.size)
        }
        if (tasks.isEmpty()) Column(Modifier.fillMaxWidth().padding(vertical = 22.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Icon(Icons.Inbox, null, Modifier.size(36.dp), Viola.faint.copy(alpha = 0.6f))
            Text(day.empty, style = MaterialTheme.typography.titleMedium, color = Viola.quiet, textAlign = TextAlign.Center)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (task in tasks) key(task.id) { TaskRow(task, state.access.seesTeamDetails) { onOpen(task) } }
        }
    }
}
