package com.violakrd.workspace.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.shell.isBuilt
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola

val Tool.icon: ImageVector get() = when (this) {
    Tool.WorkTimer -> Icons.Timer
    Tool.Inspiration -> Icons.Brain
    Tool.Passwords -> Icons.Key
    Tool.MonthlyReport -> Icons.Chart
    Tool.ClientAssets -> Icons.Drive
    Tool.Notes -> Icons.Note
    Tool.LogoBrief -> Icons.Sparkles
    Tool.SocialBrief -> Icons.Page
    Tool.Services -> Icons.Panels
    Tool.Packages -> Icons.Crown
    Tool.Support -> Icons.Headset
    Tool.Feedback -> Icons.Star
    Tool.LiveSponsor -> Icons.Megaphone
    Tool.BrandingPresentation -> Icons.Presentation
    Tool.FontStudio -> Icons.Letters
    Tool.BioLink -> Icons.Link
    Tool.Portfolio -> Icons.Pictures
    Tool.Team -> Icons.People
    Tool.Jobs -> Icons.Briefcase
}

@Composable
fun ToolsScreen(person: SignedIn, openArea: (Area) -> Unit) {
    ToolsContent(person.access, person.toolOrder.value.orEmpty(), person.updates.value, person.home.attendance.value, person.home.attendanceAt, openArea)
}

private val ToolGroup.title: String? get() = when (this) {
    ToolGroup.Workspace -> null
    ToolGroup.Clients -> "Clients"
    ToolGroup.Admin -> "Super Admin"
    ToolGroup.ComingSoon -> "Coming soon"
}

@Composable
fun ToolsContent(access: Access, order: List<String>, updates: SectionUpdates?, attendance: Attendance?, attendanceAt: Long, openArea: (Area) -> Unit) {
    val room = LocalRoom.current
    val groups = remember(access.account, order) { toolsFor(access, order) }
    LazyVerticalGrid(
        GridCells.Adaptive(152.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, room.calculateTopPadding() + 12.dp, 16.dp, room.calculateBottomPadding() + 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for ((group, tools) in groups) {
            group.title?.let { title -> item("title$group", span = { GridItemSpan(maxLineSpan) }) { SectionTitle(title, Modifier.padding(top = 14.dp)) } }
            items(tools, key = { it.id }) { tool ->
                val area = tool.area
                if (tool == Tool.WorkTimer) TimerCard(attendance, attendanceAt) { openArea(Area.WorkTimer) }
                else ToolCard(tool, updates?.unread(tool) ?: 0, Modifier.animateItem(), if (area?.isBuilt == false) "Being built" else if (area == null) "Coming soon" else null, if (area == null) null else ({ openArea(area) }))
            }
        }
    }
}

@Composable
private fun ToolCard(tool: Tool, unread: Int, modifier: Modifier, later: String?, onClick: (() -> Unit)?) {
    Box(modifier.alpha(if (later == null) 1f else 0.5f)) {
        Panel(Modifier.fillMaxWidth().height(148.dp), onClick = onClick) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(16.dp)).background(Viola.cream.copy(alpha = 0.10f)), Alignment.Center) {
                Icon(tool.icon, null, Modifier.size(23.dp), Viola.cream)
            }
            Spacer(Modifier.weight(1f))
            Text(tool.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            if (later != null) Text(later, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
        }
        Unread(unread, Modifier.align(Alignment.TopEnd).padding(14.dp))
    }
}

/** Today's time at work on an eight hour ring. It goes on counting between two answers while the person is there. */
@Composable
private fun TimerCard(attendance: Attendance?, at: Long, onClick: () -> Unit) {
    val now by rememberNow()
    val base = attendance?.takeIf { it.state == AttendanceState.Ready }
    val counts = base != null && base.estimated && at > 0
    val seconds = (base?.seconds ?: 0) + if (counts) ((now.toEpochMilli() - at) / 1000).coerceAtLeast(0).toInt() else 0
    val overtime = seconds >= 8.5 * 3600
    val color = if (overtime) Viola.reel else Viola.cream
    Panel(Modifier.fillMaxWidth().height(148.dp), onClick = onClick) {
        Box(Modifier.size(46.dp), Alignment.Center) {
            val part = (seconds / (8f * 3600)).coerceIn(0f, 1f)
            CircularWavyProgressIndicator(progress = { part }, modifier = Modifier.fillMaxSize(), color = color, trackColor = color.copy(alpha = 0.16f))
            Icon(Icons.Timer, null, Modifier.size(18.dp), color)
        }
        Spacer(Modifier.weight(1f))
        if (base != null) Text(workTime(seconds), style = MaterialTheme.typography.titleLarge, color = if (overtime) Viola.reel else Viola.text)
        Text("Work Timer", style = if (base == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall, color = if (base == null) Viola.text else Viola.quiet)
    }
}

internal fun workTime(seconds: Int): String = "%d:%02d:%02d".format(java.util.Locale.ENGLISH, seconds / 3600, seconds % 3600 / 60, seconds % 60)
