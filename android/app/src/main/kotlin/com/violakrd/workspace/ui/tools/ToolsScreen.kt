package com.violakrd.workspace.ui.tools

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.shell.isBuilt
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

val Tool.icon: ImageVector get() = when (this) {
    Tool.WorkTimer -> Icons.Timer
    Tool.Inspiration -> Icons.Bulb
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
    // What this administrator just moved, until the server's own list comes back.
    var moved by remember { mutableStateOf<List<String>?>(null) }
    ToolsContent(
        person.access, moved ?: person.toolOrder.value.orEmpty(), person.updates.value, person.home.attendance.value, person.home.attendanceAt,
        onOrder = if (!person.access.isAdmin) null else { order ->
            val before = moved
            moved = order
            person.scope.launch {
                try {
                    person.workspace.saveToolOrder(order)
                } catch (stopped: CancellationException) {
                    throw stopped
                } catch (_: Exception) {
                    moved = before
                    person.tell("The new order could not be saved.", isProblem = true)
                }
            }
        },
        openArea = openArea,
    )
}

private val ToolGroup.title: String? get() = when (this) {
    ToolGroup.Workspace -> null
    ToolGroup.Clients -> "Clients"
    ToolGroup.Admin -> "Super Admin"
    ToolGroup.ComingSoon -> "Coming soon"
}

/** Work Timer and Inspiration always stand first, and only everyday cards can change places. */
private val Tool.canMove: Boolean get() = this != Tool.WorkTimer && this != Tool.Inspiration

@Composable
fun ToolsContent(
    access: Access, order: List<String>, updates: SectionUpdates?, attendance: Attendance?, attendanceAt: Long, onOrder: ((List<String>) -> Unit)? = null, openArea: (Area) -> Unit,
) {
    val room = LocalRoom.current
    val view = LocalView.current
    val grid = rememberLazyGridState()
    var held by remember { mutableStateOf<Tool?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var grip by remember { mutableStateOf(Offset.Zero) }
    var trial by remember { mutableStateOf<List<String>?>(null) }
    val shown = trial ?: order
    val groups = remember(access.account, shown) { toolsFor(access, shown) }
    val now by rememberUpdatedState(groups)
    val current by rememberUpdatedState(order)
    val save by rememberUpdatedState(onOrder)
    fun groupOf(tool: Tool) = now.entries.firstOrNull { tool in it.value }?.key
    fun cardAt(place: Offset): Pair<Tool, Offset>? {
        val y = place.y + grid.layoutInfo.viewportStartOffset
        val one = grid.layoutInfo.visibleItemsInfo.firstOrNull { place.x.toInt() in it.offset.x..it.offset.x + it.size.width && y.toInt() in it.offset.y..it.offset.y + it.size.height } ?: return null
        return Tool.entries.firstOrNull { it.id == one.key }?.takeIf { it.canMove && groupOf(it) in movable }?.let { it to one.offset.toOffset() }
    }
    fun follow() {
        val tool = held ?: return
        val target = cardAt(finger)?.first ?: return
        if (target != tool && groupOf(target) == groupOf(tool)) { trial = movedToolOrder(trial ?: current, tool, target); view.tick() }
    }
    // Near an end the list moves on under the finger.
    LaunchedEffect(held) {
        while (held != null) {
            withFrameNanos {}
            val height = grid.layoutInfo.viewportSize.height
            val by = if (finger.y < height * 0.14f) -14f else if (finger.y > height * 0.86f) 14f else continue
            grid.scrollBy(by)
            follow()
        }
    }
    val open = { area: Area -> if (held == null) openArea(area) }
    LazyVerticalGrid(
        GridCells.Adaptive(152.dp),
        Modifier.fillMaxSize().then(
            if (onOrder == null) Modifier else Modifier.pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { place -> cardAt(place)?.let { (tool, corner) -> finger = place; grip = place - corner; held = tool; view.tick() } },
                    onDrag = { change, by -> if (held != null) { change.consume(); finger += by; follow() } },
                    onDragEnd = { trial?.let { if (it != current) save?.invoke(it) }; held = null; trial = null },
                    onDragCancel = { held = null; trial = null },
                )
            },
        ),
        grid, contentPadding = PaddingValues(16.dp, room.calculateTopPadding() + 12.dp, 16.dp, room.calculateBottomPadding() + 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), userScrollEnabled = held == null,
    ) {
        for ((group, tools) in groups) {
            group.title?.let { title -> item("title$group", span = { GridItemSpan(maxLineSpan) }) { SectionTitle(title, Modifier.padding(top = 14.dp)) } }
            itemsIndexed(tools, key = { _, tool -> tool.id }) { index, tool ->
                val area = tool.area
                val isHeld = held == tool
                val place = if (!isHeld) Modifier.animateItem() else Modifier.zIndex(1f).graphicsLayer {
                    val corner = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == tool.id }?.offset?.toOffset() ?: return@graphicsLayer
                    val away = finger - grip - corner
                    translationX = away.x
                    translationY = away.y
                    scaleX = 1.04f
                    scaleY = 1.04f
                }
                // The same for someone who cannot drag.
                val moves = if (onOrder == null || group !in movable || !tool.canMove) emptyList() else listOfNotNull(
                    tools.getOrNull(index - 1)?.takeIf { it.canMove }?.let { before -> CustomAccessibilityAction("Move earlier") { onOrder(movedToolOrder(order, tool, before)); true } },
                    tools.getOrNull(index + 1)?.let { after -> CustomAccessibilityAction("Move later") { onOrder(movedToolOrder(order, tool, after)); true } },
                )
                Box(if (moves.isEmpty()) place else place.semantics { customActions = moves }) {
                    if (tool == Tool.WorkTimer) TimerCard(attendance, attendanceAt, if (access.canOpen(Area.AttendanceRequests)) ({ open(Area.AttendanceRequests) }) else null) { open(Area.WorkTimer) }
                    else ToolCard(tool, group, updates?.unread(tool) ?: 0, area?.isBuilt == false, if (area == null) null else ({ open(area) }))
                }
            }
        }
    }
}

private val movable = setOf(ToolGroup.Workspace, ToolGroup.Clients)
private val adminFill = Brush.linearGradient(listOf(Color(0xFF321B22), Color(0xFF211519)))
private val cardShape = RoundedCornerShape(18.dp)

/** A card is as high as it is wide, unless the letters are so large that they need more. */
@Composable
private fun square() = Modifier.fillMaxWidth().then(if (LocalDensity.current.fontScale > 1.3f) Modifier.heightIn(min = 152.dp) else Modifier.aspectRatio(1f))

@Composable
private fun inside() = Modifier.fillMaxWidth().then(if (LocalDensity.current.fontScale > 1.3f) Modifier.heightIn(min = 132.dp) else Modifier.fillMaxHeight())

@Composable
private fun ToolCard(tool: Tool, group: ToolGroup, unread: Int, isLater: Boolean, onClick: (() -> Unit)?) {
    val isAdmin = group == ToolGroup.Admin
    val isSoon = group == ToolGroup.ComingSoon
    val color = when { isSoon -> Color(0xFF62656D); isAdmin -> Color(0xFFE7A4B1); tool == Tool.Inspiration -> Color(0xFFFFC2CB); else -> Color(0xFFC9E5EE) }
    val back = if (isSoon) color.copy(alpha = 0.09f) else if (isAdmin || tool == Tool.Inspiration) Color(0xFF7A2430) else Color(0xFF2B5561)
    Box {
        Panel(
            square(), onClick = onClick, shape = cardShape, padding = PaddingValues(10.dp),
            fill = if (isAdmin) adminFill else if (isSoon) SolidColor(Color(0xFF101113)) else null, line = if (isAdmin) Color(0x4DA34B57) else if (isSoon) Color(0x0FFFFFFF) else null,
        ) {
            Column(inside(), Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                val tile = RoundedCornerShape(12.dp)
                Box(Modifier.size(44.dp).clip(tile).background(back.copy(alpha = back.alpha * 0.34f)).border(1.dp, back.copy(alpha = back.alpha * 0.5f), tile), Alignment.Center) {
                    Icon(tool.icon, null, Modifier.size(24.dp), color)
                }
                Text(tool.title, Modifier.padding(top = 5.dp), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), textAlign = TextAlign.Center, color = if (isSoon) Color(0xFF8C8F98) else Viola.text)
                val words = when { isSoon -> "Coming soon"; isLater -> "Not ready yet"; isAdmin -> "Super Admin only"; else -> null }
                if (words != null) Text(words, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = if (isAdmin) Color(0xFFD69AA7) else Color(0xFF8C8F98))
            }
        }
        Unread(unread, Modifier.align(Alignment.TopEnd).padding(10.dp))
    }
}

/** Today's time at work on an eight hour ring. It goes on counting between two answers while the person is there. */
@Composable
private fun TimerCard(attendance: Attendance?, at: Long, onTalk: (() -> Unit)?, onClick: () -> Unit) {
    val now by rememberNow()
    val base = attendance?.takeIf { it.state == AttendanceState.Ready }
    val seconds = com.violakrd.workspace.core.WorkDay.seconds(base?.seconds ?: 0, base?.estimated == true, at, now.toEpochMilli())
    val overtime = seconds >= com.violakrd.workspace.core.WorkDay.overtime
    val color = if (overtime) Color(0xFFF07171) else Viola.cream
    Box {
        Panel(square(), onClick = onClick, shape = cardShape, padding = PaddingValues(10.dp)) {
            Column(inside(), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Box(Modifier.size(54.dp), Alignment.Center) {
                    val part = (seconds / (8f * 3600)).coerceIn(0f, 1f)
                    CircularProgressIndicator({ part }, Modifier.fillMaxSize(), color, 5.dp, color.copy(alpha = 0.16f), StrokeCap.Round, 0.dp)
                    Icon(Icons.Timer, null, Modifier.size(18.dp), color)
                }
                val time = if (attendance?.state == AttendanceState.Unlinked) "Link attendance" else workTime(seconds)
                Text(time, style = MaterialTheme.typography.titleLarge.copy(fontSize = 23.sp, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum"), textAlign = TextAlign.Center, color = if (overtime) color else Viola.text)
                Text("Work Timer", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Viola.text)
            }
        }
        // Small to look at, and still easy to touch.
        if (onTalk != null) Box(
            Modifier.align(Alignment.TopEnd).size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onTalk).semantics { contentDescription = "Talk with Manager" }, Alignment.Center,
        ) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Viola.cream.copy(alpha = 0.12f)).border(1.dp, Viola.cream.copy(alpha = 0.3f), CircleShape), Alignment.Center) {
                Icon(Icons.Message, null, Modifier.size(14.dp), Viola.cream)
            }
        }
    }
}

internal fun workTime(seconds: Int): String = "%d:%02d:%02d".format(java.util.Locale.ENGLISH, seconds / 3600, seconds % 3600 / 60, seconds % 60)
