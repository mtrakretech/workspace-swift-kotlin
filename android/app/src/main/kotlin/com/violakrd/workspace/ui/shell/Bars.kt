package com.violakrd.workspace.ui.shell

import com.violakrd.workspace.ui.parts.tight
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.Area
import com.violakrd.workspace.ui.parts.Unread
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.DockIcons
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.LocalWinter
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.ViolaFace
import com.violakrd.workspace.ui.theme.Winter
import kotlinx.coroutines.delay

/** The website's own curve for everything that slides. */
private val glide = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val piece = 52.dp

/** Search, the bell and the alarm: three pieces of glass of their own. */
@Composable
fun TopBar(unread: Int, reminders: Int, modifier: Modifier = Modifier, surface: (Shape) -> Modifier, onSearch: () -> Unit, onInbox: () -> Unit, onReminders: () -> Unit) {
    val view = LocalView.current
    Row(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Row(
            Modifier.size(200.dp, piece).then(surface(CircleShape)).clickable(role = Role.Button) { view.tick(); onSearch() }.padding(horizontal = 16.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.Search, null, Modifier.size(22.dp), Viola.text)
            Text("Search", style = MaterialTheme.typography.bodyLarge, color = Viola.quiet, maxLines = 1)
        }
        Piece(Icons.Bell, if (unread > 0) "Notifications, $unread unread" else "Notifications", unread, surface(CircleShape), Viola.text, onClick = onInbox)
        val active = reminders > 0
        Piece(
            Icons.Alarm, if (active) "Reminders, $reminders" else "Reminders", reminders,
            if (active) Modifier.clip(CircleShape).background(Color(0xFF2B1B20)).border(1.dp, Color(0xFF74424A), CircleShape) else surface(CircleShape),
            if (active) Color(0xFFFF8790) else Viola.text, rings = active, onClick = onReminders,
        )
    }
}

@Composable
private fun Piece(icon: ImageVector, words: String, count: Int, surface: Modifier, tint: Color, rings: Boolean = false, onClick: () -> Unit) {
    val view = LocalView.current
    val turn = remember { Animatable(0f) }
    // The alarm shakes for a moment every five seconds while there is something to remember.
    LaunchedEffect(rings) {
        if (!rings) return@LaunchedEffect turn.snapTo(0f)
        delay(600)
        while (true) {
            turn.animateTo(0f, keyframes {
                durationMillis = 900
                listOf(0f, -14f, 13f, -12f, 11f, -9f, 7f, -4f, 0f).forEachIndexed { index, angle -> angle at index * 900 / 8 }
            })
            delay(4_100)
        }
    }
    Box {
        Box(
            Modifier.size(piece).then(surface).clickable(role = Role.Button) { view.tick(); onClick() }.semantics { contentDescription = words },
            Alignment.Center,
        ) { Icon(icon, null, Modifier.size(23.dp).graphicsLayer { rotationZ = turn.value }, tint) }
        Unread(count, Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp))
    }
}

/**
 * Folds the dock while a list moves down and brings it back on the way up. Each place keeps how far it was scrolled,
 * because the lists tell only how much they move.
 */
@Stable
class DockFold : NestedScrollConnection {
    var folded: Boolean by mutableStateOf(false)
        private set
    private val tops = mutableMapOf<Any, Float>()
    private var place: Any = Unit
    private var way = 0f
    var density: Density = Density(1f)

    fun at(place: Any) {
        this.place = place
        unfold()
    }

    fun unfold() {
        folded = false
        way = 0f
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val moved = -consumed.y
        // Something is left over on the way up only when the list stands at its top.
        val top = if (available.y > 0.5f) 0f else ((tops[place] ?: 0f) + moved).coerceAtLeast(0f)
        tops[place] = top
        if (moved != 0f) way = if (way * moved >= 0) way + moved else moved
        with(density) {
            if (top < 32.dp.toPx() || way < -16.dp.toPx()) folded = false
            else if (top > 80.dp.toPx() && way > 24.dp.toPx()) folded = true
        }
        return Offset.Zero
    }
}

private val circle = 54.dp
private val gap = 4.dp
private val rim = 7.dp
private val capsule = circle * 4 + gap * 3 + rim * 2
private val height = circle + rim * 2

private class Section(val area: Area, val title: String, val icon: DockIcons.Pair, val color: Color)

private val sections = listOf(
    Section(Area.Calendar, "Calendar", DockIcons.Calendar, Color(0xFF49C1FA)), Section(Area.Production, "Production", DockIcons.Production, Color(0xFFFB6478)),
    Section(Area.Spaces, "Spaces", DockIcons.Spaces, Color(0xFFC79AFA)), Section(Area.Reports, "Reports", DockIcons.Reports, Color(0xFF70D4C9)),
)

/** The parts of the calendar tab this person may open, in the menu's order. */
fun calendarSections(canOpen: (Area) -> Boolean): List<Area> = sections.map { it.area }.filter(canOpen)

/**
 * Home, Calendar, Tools and Profile in one capsule, and Viola AI in a circle of its own. Calendar opens a small menu in
 * the same glass. While a list moves down only the open circle stays, at the left.
 */
@Composable
fun Dock(
    selected: Tab,
    modifier: Modifier = Modifier,
    surface: (Shape) -> Modifier,
    section: Area = Area.Calendar,
    parts: List<Area> = listOf(Area.Calendar),
    badge: Int = 0,
    folded: Boolean = false,
    open: Boolean = false,
    onOpen: (Boolean) -> Unit = {},
    onUnfold: () -> Unit = {},
    onSection: (Area) -> Unit = {},
    onSelect: (Tab) -> Unit,
) {
    val isWinter = LocalWinter.current
    val tabs = Tab.entries - Tab.Assistant
    val small = folded && !open
    val fold = animateFloatAsState(if (small) 1f else 0f, tween(360, easing = glide), label = "fold")
    val index = tabs.indexOf(selected)
    val place = animateDpAsState((circle + gap) * index.coerceAtLeast(0), tween(460, easing = glide), label = "place")
    val shown = animateFloatAsState(if (index < 0) 0f else 1f, tween(200), label = "shown")
    val corner by animateDpAsState(if (open) 28.dp else height / 2, tween(320, easing = glide), label = "corner")
    val mark = if (isWinter) Winter.selected else SolidColor(Viola.cream)

    BoxWithConstraints(modifier.fillMaxWidth(), Alignment.BottomStart) {
        val whole = capsule + 8.dp + height
        val start = (maxWidth - whole) / 2
        val room = maxWidth
        Row(
            Modifier.offset { IntOffset(androidx.compose.ui.unit.lerp(start, minOf(16.dp, room), fold.value).roundToPx(), 0) },
            Arrangement.spacedBy(8.dp), Alignment.Bottom,
        ) {
            Column(
                Modifier.layout { measurable, limits ->
                    val width = lerp(capsule, height, fold.value).roundToPx()
                    val placeable = measurable.measure(limits.copy(minWidth = width, maxWidth = width))
                    layout(width, placeable.height) { placeable.place(0, 0) }
                }.then(surface(RoundedCornerShape(corner))).clip(RoundedCornerShape(corner)),
            ) {
                AnimatedVisibility(
                    open,
                    enter = expandVertically(tween(340, easing = glide), Alignment.Top) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(260, easing = glide), Alignment.Top) + fadeOut(tween(140)),
                ) { Menu(parts, section.takeIf { selected == Tab.Calendar }, badge, onSection) }
                Box(
                    Modifier.fillMaxWidth().height(height).layout { measurable, limits ->
                        // The whole row stays as wide as it is, and moves so that the open circle is the part that remains.
                        val width = capsule.roundToPx()
                        val placeable = measurable.measure(limits.copy(minWidth = width, maxWidth = width))
                        layout(limits.maxWidth, placeable.height) { placeable.place(-((circle + gap).toPx() * index.coerceAtLeast(0) * fold.value).toInt(), 0) }
                    }.padding(rim),
                ) {
                    Box(Modifier.offset { IntOffset(place.value.roundToPx(), 0) }.graphicsLayer { alpha = shown.value }.size(circle).clip(CircleShape).background(mark))
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        for (tab in tabs) {
                            val isSelected = tab == selected
                            val icon = when (tab) {
                                Tab.Home -> DockIcons.Home
                                Tab.Calendar -> sections.first { it.area == section }.icon
                                Tab.Tools -> DockIcons.Tools
                                else -> DockIcons.Profile
                            }
                            DockItem(tab, isSelected, if (tab == Tab.Calendar) badge else 0, if (tab == Tab.Calendar && parts.size > 1) open else null, enabled = !small || isSelected, Modifier.graphicsLayer { alpha = if (isSelected) 1f else 1f - fold.value }, {
                                if (isSelected) Icon(if (isWinter) icon.filled(Color.White, Color(0xFFD23A50)) else icon.filled(), null, Modifier.size(24.dp), Color.Unspecified)
                                else Icon(icon.outline, null, Modifier.size(24.dp), Viola.text)
                            }) {
                                when {
                                    small -> onUnfold()
                                    tab == Tab.Calendar && parts.size > 1 -> onOpen(!open)
                                    else -> { onOpen(false); onSelect(tab) }
                                }
                            }
                        }
                    }
                }
            }
            val isAssistant = selected == Tab.Assistant
            if (!small) Box(Modifier.graphicsLayer { alpha = 1f - fold.value }.then(surface(CircleShape)).size(height), Alignment.Center) {
                if (isAssistant) Box(Modifier.size(circle).clip(CircleShape).background(mark))
                DockItem(Tab.Assistant, isAssistant, 0, null, true, Modifier, {
                    Icon(ViolaFace, null, Modifier.size(28.dp), if (!isAssistant) Viola.cream else if (isWinter) Color.White else Viola.onCream)
                }) { onOpen(false); onSelect(Tab.Assistant) }
            }
        }
    }
    BackHandler(open) { onOpen(false) }
}

@Composable
private fun DockItem(tab: Tab, isSelected: Boolean, badge: Int, isOpen: Boolean?, enabled: Boolean, modifier: Modifier, icon: @Composable () -> Unit, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        modifier.size(circle).clip(CircleShape)
            .clickable(remember { MutableInteractionSource() }, ripple(color = Viola.cream), enabled, role = Role.Tab) { view.tick(); onClick() }
            .semantics {
                contentDescription = if (badge > 0) "${tab.title}, $badge new" else tab.title
                selected = isSelected
                if (isOpen != null) stateDescription = if (isOpen) "Menu open" else "Menu closed"
            },
        Alignment.Center,
    ) {
        icon()
        Unread(badge, Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 3.dp))
    }
}

@Composable
private fun Menu(parts: List<Area>, current: Area?, badge: Int, onSection: (Area) -> Unit) {
    val view = LocalView.current
    Row(Modifier.width(capsule).padding(start = 14.dp, end = 14.dp, top = 20.dp, bottom = 8.dp), Arrangement.spacedBy(10.dp)) {
        for (one in sections) {
            if (one.area !in parts) continue
            val isCurrent = one.area == current
            Column(
                Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { view.tick(); onSection(one.area) }
                    .semantics(mergeDescendants = true) { selected = isCurrent },
                Arrangement.spacedBy(9.dp), Alignment.CenterHorizontally,
            ) {
                Box {
                    Box(
                        Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
                            .background(Brush.linearGradient(if (isCurrent) listOf(Color(0x38F4E8BE), Color(0x1FF4E8BE)) else listOf(Color(0x17FFFFFF), Color(0x0AFFFFFF)))),
                        Alignment.Center,
                    ) { Icon(one.icon.filled(one.color, Color(0xFF222225)), null, Modifier.size(26.dp), Color.Unspecified) }
                    if (one.area == Area.Production) Unread(badge, Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-5).dp))
                }
                Text(
                    one.title, Modifier.wrapContentWidth(unbounded = true), maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = tight(10, 1.1f), fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (isCurrent) Color(0xFFFFF1B8) else Color(0xFFF4F4F5),
                )
            }
        }
    }
}

/** While the menu is open, a touch anywhere else only closes it. */
@Composable
fun MenuBackdrop(onClose: () -> Unit) = Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } })
