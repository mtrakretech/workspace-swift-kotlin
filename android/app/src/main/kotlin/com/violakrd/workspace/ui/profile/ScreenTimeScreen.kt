package com.violakrd.workspace.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.violakrd.workspace.core.ScreenTime
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.stories.Segments
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun ScreenTimeScreen(person: SignedIn, onBack: () -> Unit) {
    val page = remember(person) { Remote(person) { person.workspace.screenTime() } }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(page, owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { page.refreshNow(); delay(5 * 60_000) } } }
    var period by rememberSaveable { mutableStateOf(ScreenTime.Period.Day) }
    ScreenTimeContent(page.value, page.error, person.access.leadsTeam, period, { period = it }, onBack) { page.refresh() }
}

private val dayWords = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val meter = Brush.horizontalGradient(listOf(Color(0xFFD4C990), Viola.cream))
private val onlineFill = Brush.linearGradient(listOf(Color(0xFF14251E), Color(0xFF18231E)))

@Composable
fun ScreenTimeContent(page: ScreenTime?, problem: String?, isTeam: Boolean, period: ScreenTime.Period, onPeriod: (ScreenTime.Period) -> Unit, onBack: () -> Unit, onRetry: () -> Unit) {
    val room = LocalRoom.current
    var search by rememberSaveable { mutableStateOf("") }
    val column = Modifier.widthIn(max = 640.dp).fillMaxWidth()
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Screen Time", onBack = onBack)
        LazyColumn(
            Modifier.reachesUp().fillMaxSize().imePadding(), contentPadding = roomUnderHeader(16.dp, 0.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("words") { Text(if (isTeam) "Team active time in Viola Workspace" else "Your active time in Viola Workspace", column.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }
            item("period") { Segments(ScreenTime.Period.entries.map { it.words }, period.ordinal, column) { onPeriod(ScreenTime.Period.entries[it]) } }
            if (page == null) {
                item("wait") { if (problem == null) Waiting() else Quiet(Icons.Offline, "Screen time could not be loaded", problem, retry = onRetry) }
                return@LazyColumn
            }
            if (problem != null) item("old") { OldNews(problem) }
            if (isTeam && page.items.size > 8) item("search") { Field("Search by name", search, { search = it }, column, hint = "Search name…", next = ImeAction.Done) }
            val people = page.items.filter { it.name.contains(search.trim(), ignoreCase = true) }
            if (people.isEmpty()) item("none") { Quiet(Icons.People, if (page.items.isEmpty()) "No active workspace members were found" else "Nobody with this name") }
            items(people, key = { it.id }) { one -> PersonTime(one, page, period, column) }
            item("foot") {
                Column(column.padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(4.dp)) {
                    page.since(period)?.let { Text((if (period == ScreenTime.Period.Day) "" else "Since ") + it.format(dayWords) + page.moment?.let { at -> " · Updated ${Clock.local(at).format(Clock.time)}" }.orEmpty(), style = MaterialTheme.typography.bodySmall, color = Viola.faint) }
                    Text("Times use Asia/Baghdad and leave out idle or hidden periods.", style = MaterialTheme.typography.bodySmall, color = Viola.faint)
                }
            }
        }
    }
}

@Composable
private fun PersonTime(one: ScreenTime.Person, page: ScreenTime, period: ScreenTime.Period, modifier: Modifier) {
    val seconds = page.seconds(one, period)
    Panel(modifier.semantics(mergeDescendants = true) {}, padding = PaddingValues(13.dp), fill = onlineFill.takeIf { one.online }, line = Color(0xFF315847).takeIf { one.online }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Portrait(one.avatar, one.name, 44.dp)
            Column(Modifier.weight(1f)) {
                Words(one.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                Words(one.role, style = MaterialTheme.typography.labelSmall, color = Viola.quiet, maxLines = 1)
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0xFF30363D))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(page.share(one, period).coerceIn(0f, 1f)).clip(CircleShape).background(meter))
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(ScreenTime.words(seconds), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (one.online) Color(0xFF55CA95) else Color(0xFF69717A)))
                    Text(if (one.online) "Active now" else if (seconds > 0) "Recorded" else "No activity", style = MaterialTheme.typography.labelSmall, color = if (one.online) Color(0xFF81C6A4) else Viola.quiet)
                }
            }
        }
    }
}
