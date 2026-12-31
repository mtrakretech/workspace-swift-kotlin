package com.violakrd.workspace.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.ReminderFilter
import com.violakrd.workspace.core.ReminderHistory
import com.violakrd.workspace.core.ReminderStatus
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.ChoiceRow
import com.violakrd.workspace.ui.planning.Chips
import com.violakrd.workspace.ui.planning.Option
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.stories.Segments
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/** What the person looks at in the list. */
data class PastView(val isForOthers: Boolean = false, val filter: ReminderFilter = ReminderFilter.All)

@Composable
fun PastRemindersScreen(person: SignedIn, onBack: () -> Unit) {
    var who by rememberSaveable { mutableStateOf<Int?>(null) }
    var others by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(ReminderFilter.All) }
    val list = remember(person, who) { Remote(person) { person.workspace.reminderHistory(who) } }
    // The people stay in the choice while another person's list is on its way.
    var team by remember { mutableStateOf(emptyList<ReminderHistory.Person>()) }
    LaunchedEffect(list.value) { list.value?.let { team = it.team } }
    // Home hears of every change to reminders, also from another phone.
    LaunchedEffect(list, person.home.page.value) { list.refreshNow() }
    var saving by remember { mutableStateOf<String?>(null) }
    val view = LocalView.current
    PastRemindersContent(
        list.value, team, person.account.id, who, list.error, PastView(others, filter), saving, onBack, { who = it.takeIf { id -> id != person.account.id } },
        { others = it.isForOthers; filter = it.filter }, { list.refresh() },
    ) { past ->
        if (saving == null) {
            saving = past.key
            person.scope.launch {
                if (person.attempt { person.workspace.finish(past) }) {
                    view.success()
                    list.refreshNow()
                    person.home.page.refresh()
                }
                saving = null
            }
        }
    }
}

private const val PAGE = 30

@Composable
fun PastRemindersContent(
    page: ReminderHistory?, team: List<ReminderHistory.Person>, me: Int, who: Int?, problem: String?, look: PastView, saving: String?, onBack: () -> Unit,
    onWho: (Int) -> Unit, onLook: (PastView) -> Unit, onRetry: () -> Unit, onFinish: (ReminderHistory.Past) -> Unit,
) {
    val room = LocalRoom.current
    var shown by remember(who, look) { mutableIntStateOf(PAGE) }
    var asking by remember { mutableStateOf<String?>(null) }
    val column = Modifier.widthIn(max = 640.dp).fillMaxWidth()
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Reminders", onBack = onBack)
        LazyColumn(
            Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 0.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("words") { Text("What you were asked, and what happened", column.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }
            if (team.isNotEmpty()) item("who") {
                Panel(column, padding = PaddingValues(4.dp)) { ChoiceRow("Reminders of", team.map { Option(it.id, it.name, it.avatar) }, setOf(who ?: me)) { it.firstOrNull()?.let(onWho) } }
            }
            if (page == null) {
                item("wait") { if (problem == null) Waiting() else Quiet(Icons.Offline, "The reminders could not be loaded", problem, retry = onRetry) }
                return@LazyColumn
            }
            if (problem != null) item("old") { OldNews(problem) }
            val mine = page.forThem
            val others = page.forOthers
            item("counts") {
                Row(column.height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                    fun count(status: ReminderStatus) = mine.count { it.status == status }
                    Figure("Upcoming", count(ReminderStatus.Upcoming), Viola.text)
                    Figure("Not done yet", count(ReminderStatus.Waiting), if (count(ReminderStatus.Waiting) > 0) lateRed else Viola.text)
                    Figure("Done", count(ReminderStatus.Done), Viola.text)
                }
            }
            item("side") { Segments(listOf("${if (who == null) "For me" else "For them"}  ${mine.size}", "Set for others  ${others.size}"), if (look.isForOthers) 1 else 0, column) { onLook(look.copy(isForOthers = it == 1)) } }
            item("filter") { Box(column) { Chips(ReminderFilter.entries.map { it to it.words }, look.filter) { onLook(look.copy(filter = it)) } } }
            val list = (if (look.isForOthers) others else mine).filter { look.filter.takes(it.status) }
            if (list.isEmpty()) item("none") { Quiet(Icons.Alarm, if (look.filter == ReminderFilter.All) "No reminders here yet" else "No reminders with this status") }
            items(list.take(shown), key = { it.key }) { past ->
                PastCard(past, look.isForOthers, { page.name(it, me) }, asking == past.key, saving == past.key, column, { asking = if (it) past.key else null }) { onFinish(past) }
            }
            if (list.size > shown) item("more") { QuietButton("Show more", column) { shown += PAGE } }
        }
    }
}

private val lateRed = Color(0xFFFF9BA2)
private val doneGreen = Color(0xFF6EE7B7)

@Composable
private fun RowScope.Figure(words: String, count: Int, color: Color) = Panel(Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) {}, padding = PaddingValues(14.dp)) {
    Text("$count", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), color = color)
    Text(words, style = MaterialTheme.typography.labelMedium.copy(hyphens = androidx.compose.ui.text.style.Hyphens.Auto), color = Viola.quiet)
}

private val moment = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm\u00A0a", Locale.ENGLISH)
private fun Instant.words() = Clock.local(this).format(moment)

private fun icon(status: ReminderStatus): ImageVector = when (status) {
    ReminderStatus.Upcoming -> Icons.Clock
    ReminderStatus.Waiting -> Icons.Hourglass
    ReminderStatus.Done -> Icons.Check
    ReminderStatus.Removed -> Icons.Trash
    ReminderStatus.Sent -> Icons.Bell
}

@Composable
private fun PastCard(past: ReminderHistory.Past, isForOthers: Boolean, name: (ReminderHistory.Person?) -> String, isAsking: Boolean, isSaving: Boolean, modifier: Modifier, onAsk: (Boolean) -> Unit, onDone: () -> Unit) {
    val color = when (past.status) {
        ReminderStatus.Done, ReminderStatus.Sent -> doneGreen
        ReminderStatus.Waiting -> lateRed
        ReminderStatus.Upcoming -> Viola.cream
        ReminderStatus.Removed -> Viola.text
    }
    Panel(modifier, padding = PaddingValues(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (past.logo != null) Logo(past.logo, past.title, 42.dp)
            else Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF242529)), Alignment.Center) { Icon(Icons.Alarm, null, Modifier.size(20.dp), Viola.quiet) }
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Words(past.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp))
                    Row(Modifier.clip(CircleShape).background(color.copy(alpha = 0.12f)).padding(horizontal = 9.dp, vertical = 4.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                        Icon(icon(past.status), null, Modifier.size(13.dp), color)
                        Text(past.status.words, style = MaterialTheme.typography.labelMedium, color = color)
                    }
                }
                if (past.note.isNotBlank()) Words(past.note, Modifier.padding(top = 3.dp).fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = Color(0xFFD4D4D8))
                Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(4.dp)) {
                    past.at?.let { Fact("Time", it.words()) }
                    if (isForOthers) Fact("For", name(past.forWhom))
                    Fact("Set by", listOfNotNull(name(past.setBy), past.set?.words()).joinToString(" · "))
                    val closed = past.closed
                    if (closed != null && past.status != ReminderStatus.Sent) {
                        val isDone = past.status == ReminderStatus.Done
                        Fact(if (isDone) "Marked done" else "Removed", listOfNotNull(name(past.closedBy), closed.words(), past.lateness.takeIf { isDone }).joinToString(" · "))
                    }
                }
                if (past.finish != null) Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                    if (isAsking) Text("Is it finished?", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isAsking) Press("Not yet", null, Color(0xFF2B2C30), !isSaving) { onAsk(false) }
                        Press(if (isSaving) "Saving…" else if (isAsking) "Yes, done" else "Done", Icons.Check.takeIf { !isAsking }, Color(0xFF1F7A55), !isSaving) { if (isAsking) onDone() else onAsk(true) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Fact(title: String, words: String) = Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp)) {
    Text(title, Modifier.widthIn(min = 82.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    Words(words, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Press(text: String, icon: ImageVector?, fill: Color, isOn: Boolean, onClick: () -> Unit) {
    val view = LocalView.current
    Row(
        Modifier.clip(RoundedCornerShape(13.dp)).background(fill).clickable(isOn, role = Role.Button) { view.tick(); onClick() }.heightIn(min = 44.dp).padding(horizontal = 18.dp),
        Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(16.dp), Color.White)
        Text(text, style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}
