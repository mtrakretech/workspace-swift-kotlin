package com.violakrd.workspace.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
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
    val weather: Weather? = null,
    val city: City = City.Erbil,
    val refreshing: Boolean = false,
)

class HomeActions(
    val refresh: () -> Unit = {},
    val openTask: (WorkspaceTask) -> Unit = {},
    val openReminder: (Reminder) -> Unit = {},
    val chooseCity: (City) -> Unit = {},
)

@Composable
fun HomeScreen(person: SignedIn) {
    val model = person.home
    val scope = rememberCoroutineScope()
    val now by rememberNow(15_000)
    var pulling by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<WorkspaceTask?>(null) }
    var reminder by remember { mutableStateOf<Reminder?>(null) }
    val page = model.page.value

    HomeContent(
        HomeState(person.account, person.access, page, model.page.error, now, model.attendance.value, model.weather.value, model.city, pulling),
        HomeActions(
            refresh = { scope.launch { pulling = true; model.pull(); pulling = false } },
            openTask = { task = it },
            openReminder = { reminder = it },
            chooseCity = { scope.launch { model.choose(it) } },
        ),
    )

    task?.let { open ->
        // After a change the sheet shows the server's fresh copy of the same task.
        val all = page?.let { it.yesterdayTasks + it.todayTasks + it.tomorrowTasks }.orEmpty()
        TaskSheet(all.firstOrNull { it.id == open.id } ?: open, person, onClose = { task = null })
    }
    reminder?.let { ReminderSheet(it, person, onClose = { reminder = null }) }
}

private enum class Day(val title: String) { Yesterday("Yesterday"), Today("Today"), Tomorrow("Tomorrow") }

private fun DashboardPage.on(day: Day) = when (day) {
    Day.Yesterday -> yesterdayTasks
    Day.Today -> todayTasks
    Day.Tomorrow -> tomorrowTasks
}

@Composable
fun HomeContent(state: HomeState, actions: HomeActions) {
    val room = LocalRoom.current
    val pull = rememberPullToRefreshState()
    var day by rememberSaveable { mutableStateOf(Day.Today) }
    PullToRefreshBox(
        isRefreshing = state.refreshing, onRefresh = actions.refresh, state = pull,
        indicator = { PullToRefreshDefaults.LoadingIndicator(pull, state.refreshing, Modifier.align(Alignment.TopCenter).padding(top = room.calculateTopPadding()), color = Viola.cream, containerColor = Viola.raised) },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            val side = if (wide) 32.dp else 16.dp
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(side, room.calculateTopPadding() + 12.dp, side, room.calculateBottomPadding() + 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item("hello") { Hello(state.account, state.now) }
                val page = state.page
                if (page == null) {
                    item("empty") {
                        if (state.problem == null) Waiting()
                        else Quiet(Icons.Offline, "Home could not be loaded", state.problem, retry = actions.refresh)
                    }
                    return@LazyColumn
                }
                if (state.problem != null) item("old") { OldNews(state.problem) }
                if (state.access.hasAttendance) item("attendance") { AttendanceCard(state.attendance) }
                if (state.weather != null) item("weather") { WeatherCard(state.weather, state.city, actions.chooseCity) }
                item("stats") { Stats(page.stats) }
                reminders(page, state, actions)
                if (wide) item("days") {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        for (one in Day.entries) Column(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) {
                            val tasks = page.on(one).inOrderFor(state.account)
                            SectionTitle(one.title, count = tasks.size)
                            TaskList(tasks, one, state.access, actions.openTask)
                        }
                    }
                } else item("days") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        DayPicker(day, Day.entries.map { it.title to page.on(it).size }) { day = Day.entries[it] }
                        AnimatedContent(
                            day,
                            transitionSpec = {
                                val way = if (targetState > initialState) 1 else -1
                                (fadeIn() + slideInHorizontally { it / 6 * way } togetherWith fadeOut() + slideOutHorizontally { -it / 6 * way }) using SizeTransform(clip = false)
                            },
                            label = "day",
                        ) { shown -> TaskList(page.on(shown).inOrderFor(state.account), shown, state.access, actions.openTask) }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.reminders(page: DashboardPage, state: HomeState, actions: HomeActions) {
    val list = page.calendarReminders.sortedBy { it.at }
    if (list.isEmpty()) return
    item("reminders") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle("Reminders", count = list.size)
            for (reminder in list) ReminderRow(reminder, state.now) { actions.openReminder(reminder) }
        }
    }
}

@Composable
private fun Hello(account: Account, now: Instant) {
    val here = Clock.local(now)
    val greeting = when (here.hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
    Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(2.dp)) {
        Text("${here.format(Clock.day)} · ${here.format(Clock.time)}", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        Words("$greeting, ${account.name.substringBefore(' ')}", style = MaterialTheme.typography.headlineLarge, maxLines = 2)
    }
}

/** Shown over the last known data when a fresh answer did not come. */
@Composable
fun OldNews(problem: String) {
    Row(Modifier.clip(CircleShape).background(Viola.late.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(Icons.Offline, null, Modifier.size(16.dp), Viola.late)
        Text("$problem Showing the last update.", style = MaterialTheme.typography.bodySmall)
    }
}

/** The four numbers of today as two rings: done out of all. */
@Composable
private fun Stats(stats: DashboardStats) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Stat("Designs", stats.designsDone, stats.designsToday, Viola.design, Modifier.weight(1f))
        Stat("Reels", stats.reelsDone, stats.reelsToday, Viola.reel, Modifier.weight(1f))
    }
}

@Composable
private fun Stat(name: String, done: Int, all: Int, color: Color, modifier: Modifier) {
    Panel(modifier, padding = PaddingValues(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                val part = if (all == 0) 0f else (done.toFloat() / all).coerceIn(0f, 1f)
                CircularWavyProgressIndicator(progress = { part }, modifier = Modifier.size(58.dp), color = color, trackColor = color.copy(alpha = 0.18f))
                Text("$all", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Column {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(if (all == 0) "None today" else "$done of $all done", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
        }
    }
}

/** Yesterday, today or tomorrow. The cream field slides under the chosen one. */
@Composable
private fun DayPicker(selected: Day, days: List<Pair<String, Int>>, onSelect: (Int) -> Unit) {
    val view = LocalView.current
    BoxWithConstraints(Modifier.fillMaxWidth().height(52.dp).clip(CircleShape).background(Viola.raised).padding(5.dp)) {
        val width = maxWidth / days.size
        val place by animateDpAsState(width * selected.ordinal, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "day")
        Box(Modifier.offset { IntOffset(place.roundToPx(), 0) }.size(width, 42.dp).clip(CircleShape).background(Viola.cream))
        Row(Modifier.fillMaxSize()) {
            days.forEachIndexed { index, (title, count) ->
                val color by animateColorAsState(if (index == selected.ordinal) Viola.onCream else Viola.quiet, label = "color")
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { view.tick(); onSelect(index) },
                    Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
                ) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = color, maxLines = 1)
                    Text("$count", style = MaterialTheme.typography.labelMedium, color = color.copy(alpha = 0.7f))
                }
            }
        }
    }
}

@Composable
private fun TaskList(tasks: List<WorkspaceTask>, day: Day, access: Access, onOpen: (WorkspaceTask) -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        if (tasks.isEmpty()) Panel(Modifier.fillMaxWidth()) {
            Text(
                when (day) { Day.Yesterday -> "Nothing was planned yesterday."; Day.Today -> "Nothing planned for today."; Day.Tomorrow -> "Nothing planned for tomorrow yet." },
                style = MaterialTheme.typography.bodyMedium, color = Viola.quiet,
            )
        }
        for (task in tasks) TaskRow(task, access.seesTeamDetails) { onOpen(task) }
    }
}
