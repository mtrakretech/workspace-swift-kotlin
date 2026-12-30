package com.violakrd.workspace.ui.time

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.AttendanceCard
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import com.violakrd.workspace.ui.tools.workTime
import kotlinx.coroutines.delay
import java.time.Instant

@Composable
fun WorkTimerScreen(person: SignedIn, onManage: () -> Unit, onTalk: () -> Unit, onTotals: () -> Unit, onBack: () -> Unit) {
    val model = person.workTime
    val seesTeam = person.access.canOpen(Area.TeamAttendance)
    val now by rememberNow()
    LaunchedEffect(model) {
        while (true) {
            person.home.refreshAttendance()
            if (seesTeam) model.team.refresh()
            delay(60_000)
        }
    }
    WorkTimerContent(
        if (person.access.hasAttendance) person.home.attendance.value else null, person.home.attendanceAt, person.access.hasAttendance, person.home.attendance.error != null,
        model.team.value, model.team.error, model.answeredAt, now, seesTeam, onBack,
        onManage = if (seesTeam) onManage else null, onTalk = if (person.access.canOpen(Area.AttendanceRequests)) onTalk else null, onRetry = { model.team.refresh() }, onTotals = onTotals,
    )
}

@Composable
fun WorkTimerContent(
    own: Attendance?, ownAt: Long, isLinked: Boolean, ownFailed: Boolean, team: TeamDay?, problem: String?, teamAt: Long, now: Instant, seesTeam: Boolean, onBack: () -> Unit,
    onManage: (() -> Unit)?, onTalk: (() -> Unit)?, onRetry: () -> Unit, onTotals: () -> Unit = {},
) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(if (seesTeam) "Team work time" else "Work Timer", onBack = onBack) {
            if (onTalk != null) RoundButton(Icons.Message, "Talk with Manager", size = 42.dp, tint = Viola.cream, onClick = onTalk)
            if (onManage != null) RoundButton(Icons.Settings, "Manage attendance", size = 42.dp, onClick = onManage)
        }
        LazyColumn(
            Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (isLinked) {
                item("ring") { OwnRing(own, ownAt, now) }
                item("day") { Box(Modifier.widthIn(max = 720.dp)) { AttendanceCard(own, ownFailed) } }
            } else if (!seesTeam) item("unlinked") { Quiet(Icons.Fingerprint, "Your account has no attendance yet", "Ask your manager to link it to the fingerprint clock.") }
            if (!seesTeam) return@LazyColumn
            item("totals") { TotalsDoor(onTotals) }
            if (team == null) {
                item("wait") { if (problem != null) Quiet(Icons.Offline, "Work time could not be loaded", problem, retry = onRetry) else Waiting() }
                return@LazyColumn
            }
            if (problem != null) item("old") { OldNews(problem) }
            if (team.items.isEmpty()) item("none") { Quiet(Icons.People, "No employees found in the attendance service") }
            else item("title") { SectionTitle("Today", Modifier.fillMaxWidth().widthIn(max = 720.dp), team.items.size) }
            items(team.items, key = { it.id }) { MemberRow(it, teamAt, now) }
        }
    }
}

@Composable
private fun OwnRing(own: Attendance?, at: Long, now: Instant) {
    val ready = own?.takeIf { it.state == AttendanceState.Ready }
    val seconds = WorkDay.seconds(ready?.seconds ?: 0, ready?.estimated == true, at, now.toEpochMilli())
    val isOver = seconds >= WorkDay.overtime
    val color = if (isOver) Color(0xFFF07171) else Viola.cream
    Box(Modifier.padding(vertical = 12.dp).size(210.dp), Alignment.Center) {
        CircularProgressIndicator({ (seconds / WorkDay.full.toFloat()).coerceIn(0f, 1f) }, Modifier.fillMaxSize(), color, 12.dp, color.copy(alpha = 0.14f), StrokeCap.Round, 0.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(workTime(seconds), style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), color = if (isOver) color else Viola.text)
            Text(if (isOver) "Overtime" else "of 8 hours", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        }
    }
}

@Composable
private fun TotalsDoor(onClick: () -> Unit) = Panel(Modifier.fillMaxWidth().widthIn(max = 720.dp), onClick = onClick, padding = PaddingValues(14.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(Viola.cream.copy(alpha = 0.12f)), Alignment.Center) { Icon(Icons.Chart, null, Modifier.size(20.dp), Viola.cream) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text("Work totals", style = MaterialTheme.typography.titleSmall)
            Text("Each person by week, month or dates", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        Icon(Icons.Right, null, Modifier.size(14.dp), Viola.faint)
    }
}

@Composable
private fun MemberRow(member: TeamDay.Member, at: Long, now: Instant) {
    Panel(Modifier.fillMaxWidth().widthIn(max = 720.dp), padding = PaddingValues(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Portrait(member.avatar, member.name, 44.dp, ring = if (member.estimated) Viola.done else Viola.line)
            Words(member.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2)
            if (member.onLeave) Box(Modifier.clip(CircleShape).background(Viola.cream.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 5.dp)) { Words(TeamDay.leave, style = MaterialTheme.typography.labelMedium, color = Viola.cream) }
            member.seconds?.let { known ->
                val seconds = WorkDay.seconds(known, member.estimated, at, now.toEpochMilli())
                Text(workTime(seconds), style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), color = if (seconds >= WorkDay.overtime) Color(0xFFF07171) else Viola.text)
            }
        }
        if (member.hasRecord) Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
            Punch("Arrival", member.arrival, Modifier.weight(1f))
            Punch("Departure", member.departure, Modifier.weight(1f))
        } else if (!member.onLeave) Words(TeamDay.nothing, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    }
}

@Composable
internal fun Punch(title: String, at: String?, modifier: Modifier = Modifier) = Inset(modifier) {
    Text(title, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
    Text(WorkDay.punch(at) ?: "—", style = MaterialTheme.typography.titleSmall)
}
