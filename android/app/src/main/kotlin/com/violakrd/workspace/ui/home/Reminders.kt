package com.violakrd.workspace.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.LocalWinter
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val red = Color(0xFFF07171)
private val redBack = Color(0xFF401F22)
private val redText = Color(0xFFFFB4B4)
private val withoutHalf = DateTimeFormatter.ofPattern("h:mm", Locale.ENGLISH)
private val withSeconds = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.ENGLISH)

/** What a person can do with a reminder. The questions before it are asked here. */
class ReminderActions(val finish: (Reminder) -> Unit = {}, val edit: (Reminder) -> Unit = {}, val delete: (Reminder) -> Unit = {})

/** Every reminder in one card: the clock with the clients' logos, and the list under it. */
@Composable
fun RemindersCard(reminders: List<Reminder>, now: Instant, me: Int, actions: ReminderActions, asked: Reminder? = null, onShown: () -> Unit = {}) {
    val days = remember(reminders, now) { reminders.byDay(now) }
    val due = reminders.count { it.isOverdue(now) }
    var open by remember { mutableStateOf<Int?>(null) }
    var finishing by remember { mutableStateOf<Reminder?>(null) }
    var deleting by remember { mutableStateOf<Reminder?>(null) }
    var people by remember { mutableStateOf<Reminder?>(null) }
    Panel(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), padding = PaddingValues(14.dp), snow = 1, fill = if (LocalWinter.current) null else plain) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Alarm, null, Modifier.size(18.dp), red)
                    Text("Reminders", style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
                }
                Text(
                    if (reminders.isEmpty()) "Keep track of what's coming up" else "${reminders.size} upcoming" + if (due > 0) " · $due due now" else "",
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFF939393),
                )
            }
            Box(Modifier.defaultMinSize(32.dp, 32.dp).clip(CircleShape).background(redBack).border(1.dp, Color(0x44F07171), CircleShape).padding(horizontal = 9.dp), Alignment.Center) {
                Text("${reminders.size}", style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = redText)
            }
        }
        if (reminders.isEmpty()) {
            Text("No reminders yet. Add one from a day in the calendar.", Modifier.padding(vertical = 18.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            return@Panel
        }
        ReminderClock(reminders, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            for (day in days) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.padding(bottom = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(day.title.uppercase(), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold), color = if (LocalWinter.current) Color(0xFFB9CBDC) else Color(0xFFC9C4B5))
                    Text(
                        "${day.reminders.size}", Modifier.clip(CircleShape).background(Color(0x10FFFFFF)).padding(horizontal = 7.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = if (LocalWinter.current) Color(0xFFD5E4F1) else Color(0xFF9A968C),
                    )
                }
                for (reminder in day.reminders) key(reminder.id) {
                    SwipeReminder(
                        reminder, now, isOpen = open == reminder.id, isAsked = asked?.id == reminder.id, onShown = onShown,
                        onOpen = { open = if (it) reminder.id else null }, onPeople = { people = reminder },
                        actions = ReminderActions({ finishing = it }, actions.edit, { deleting = it }),
                    )
                }
            }
        }
    }
    finishing?.let { one ->
        Question("Mark this reminder done?", { About(one, one.doneWords(me)) }, "Mark done", onNo = { finishing = null }) { finishing = null; actions.finish(one) }
    }
    deleting?.let { one ->
        Question("Delete this reminder?", { About(one, one.deleteWords()) }, "Delete", isDanger = true, onNo = { deleting = null }) { deleting = null; actions.delete(one) }
    }
    people?.let { one -> PeopleList(one) { people = null } }
}

private val plain = Brush.linearGradient(listOf(Color(0xFF121212), Color(0xFF121212)))

@Composable
private fun About(reminder: Reminder, words: String) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Words("${reminder.client ?: "Reminder"} · ${reminder.note}", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = Viola.text)
    Words(words, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
}

@Composable
private fun PeopleList(reminder: Reminder, onClose: () -> Unit) {
    val people = reminder.everyone
    AlertDialog(
        onDismissRequest = onClose, containerColor = Color(0xFF1C1C1C), shape = RoundedCornerShape(18.dp),
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = Viola.cream) } },
        title = { Text(if (people.size == 1) "Assigned to" else "${people.size} people assigned", style = MaterialTheme.typography.titleMedium) },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(people) { one ->
                    Row(Modifier.heightIn(min = 48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Portrait(one.avatar, one.name, 36.dp)
                        Words(one.name, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Viola.text)
                    }
                }
            }
        },
    )
}

private val Reminder.everyone: List<ReminderPerson> get() = employees.ifEmpty { listOf(ReminderPerson(0, employee)) }

private class Swipe(val key: String, val icon: ImageVector, val label: String, val words: String, val color: Color, val enabled: Boolean = true, val run: () -> Unit)

private val room = 66.dp
private val glide = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** A row that slides left under the finger and shows round buttons one after the other. A tap opens it too. */
@Composable
private fun SwipeReminder(
    reminder: Reminder, now: Instant, isOpen: Boolean, isAsked: Boolean, onShown: () -> Unit, onOpen: (Boolean) -> Unit, onPeople: () -> Unit, actions: ReminderActions,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val isDue = reminder.isOverdue(now)
    val at = Clock.local(reminder.at)
    val clock = at.format(withoutHalf)
    val swipes = buildList {
        if (reminder.canComplete) add(Swipe("done", Icons.Check, if (isDue) "Done" else "At $clock", if (isDue) "Mark done" else "Can be marked done from $clock", Color(0xFF2F7D55), isDue) { actions.finish(reminder) })
        if (reminder.canEdit) {
            add(Swipe("edit", Icons.Pencil, "Edit", "Edit", Color(0xFF5B5BD6)) { actions.edit(reminder) })
            add(Swipe("delete", Icons.Trash, "Delete", "Delete", Color(0xFFE5383B)) { actions.delete(reminder) })
        }
    }
    // How many buttons are uncovered. The drawing alone reads it, so a slide composes nothing.
    val swipe = remember { Animatable(0f) }
    LaunchedEffect(isOpen, swipes.size) { swipe.animateTo(if (isOpen) swipes.size.toFloat() else 0f, tween(320, easing = glide)) }

    val asked = remember { BringIntoViewRequester() }
    var isLit by remember { mutableStateOf(false) }
    LaunchedEffect(isAsked) {
        if (!isAsked) return@LaunchedEffect
        delay(350)
        asked.bringIntoView()
        isLit = true
        delay(4_000)
        isLit = false
        onShown()
    }

    val step = with(LocalDensity.current) { room.toPx() }
    val drag = rememberDraggableState { moved ->
        val wanted = swipe.value - moved / step
        // Past the last button it gets heavier.
        scope.launch { swipe.snapTo(if (wanted > swipes.size) swipe.value - moved / step * 0.25f else wanted.coerceAtLeast(0f)) }
    }
    fun settle(open: Boolean) {
        if (open && !isOpen) view.tick()
        if (open == isOpen) scope.launch { swipe.animateTo(if (open) swipes.size.toFloat() else 0f, tween(320, easing = glide)) } else onOpen(open)
    }
    val shape = RoundedCornerShape(14.dp)
    val isWinter = LocalWinter.current
    Box(Modifier.fillMaxWidth().clip(shape).bringIntoViewRequester(asked)) {
        Row(Modifier.matchParentSize().clearAndSetSemantics {}, Arrangement.End, Alignment.CenterVertically) {
            swipes.forEachIndexed { index, one ->
                Column(
                    Modifier.width(room).graphicsLayer {
                        val near = (swipe.value * 1.15f - (swipes.lastIndex - index) - 0.15f).coerceIn(0f, 1f)
                        alpha = near
                        scaleX = 0.35f + 0.65f * near
                        scaleY = scaleX
                    }.clickable(remember { MutableInteractionSource() }, null, isOpen && one.enabled) { view.tick(); onOpen(false); one.run() },
                    Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(if (one.enabled) one.color else Color(0xFF333333)), Alignment.Center) {
                        Icon(one.icon, null, Modifier.size(19.dp), if (one.enabled) Color.White else Color(0xFF8A8A8A))
                    }
                    Text(one.label, style = MaterialTheme.typography.labelSmall, color = Color(0xFFA8A39A), maxLines = 1)
                }
            }
        }
        val line = when { isLit -> Viola.cream; isDue -> Color(0x40F07171); isWinter -> Color(0x2EBCD9F0); else -> Color(0xFF262626) }
        // In winter the row keeps a full colour too: the buttons wait right behind it.
        val divider = if (isWinter) Color(0x24BCD9F0) else Color(0xFF262626)
        val back = if (isWinter) Color(0xFF17222E) else Color(0xFF1A1A1A)
        Row(
            Modifier.fillMaxWidth().offset { IntOffset(-(swipe.value * step).roundToInt(), 0) }.clip(shape).background(back)
                .then(if (isDue) Modifier.background(Brush.horizontalGradient(0f to Color(0x1FF07171), 0.4f to Color.Transparent)) else Modifier)
                .border(if (isLit) 2.dp else 1.dp, line, shape)
                .draggable(
                    drag, Orientation.Horizontal, enabled = swipes.isNotEmpty(),
                    onDragStopped = { speed -> settle(if (abs(speed) > step * 5) speed < 0 else swipe.value > swipes.size / 2f) },
                )
                .clickable(remember { MutableInteractionSource() }, null, swipes.isNotEmpty(), if (isOpen) "Close" else "Show what you can do") { settle(!isOpen) }
                .semantics(mergeDescendants = true) {
                    contentDescription = "${reminder.client ?: "Reminder"}, $clock ${if (at.hour < 12) "AM" else "PM"}${if (isDue) ", due" else ""}. ${reminder.note}"
                    customActions = swipes.filter { it.enabled }.map { one -> CustomAccessibilityAction(one.words) { one.run(); true } }
                }
                // The line beside the time is drawn, so the row is as high as its words at every text size.
                .drawBehind { drawLine(divider, Offset(52.dp.toPx(), 0f), Offset(52.dp.toPx(), size.height), 1.dp.toPx()) }
                .heightIn(min = 76.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.width(52.dp), Arrangement.spacedBy(1.dp), Alignment.CenterHorizontally) {
                Text(clock, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false)
                Words(dayPart(at.hour), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = red, maxLines = 1)
            }
            Row(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(11.dp)).background(Color(0x0CFFFFFF)).padding(3.dp)) { Logo(reminder.clientLogo, reminder.client ?: "Reminder", 38.dp) }
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FlowRow(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(3.dp)) {
                            Words(reminder.client ?: "Reminder", style = MaterialTheme.typography.labelSmall, color = if (isWinter) Color(0xFFB9CBDC) else Color(0xFF9A968C))
                            if (isDue) Text("Due", Modifier.clip(CircleShape).background(redBack).padding(horizontal = 7.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = redText)
                        }
                        Box(Modifier.heightIn(min = 36.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Show everyone", onClick = onPeople).padding(horizontal = 4.dp), Alignment.Center) {
                            Faces(reminder.everyone.map { it.name to it.avatar }, size = 26.dp, most = 2)
                        }
                    }
                    Words(reminder.note, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp))
                }
            }
        }
    }
}

/** Twelve hours, with each client's logo at the time of the reminder and the time now in the middle. */
@Composable
private fun ReminderClock(reminders: List<Reminder>, modifier: Modifier) {
    val now by rememberNow(1_000)
    val texts = rememberTextMeasurer()
    val hours = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFB9BEAF))
    BoxWithConstraints(modifier.widthIn(max = 260.dp).fillMaxWidth().aspectRatio(1f).clearAndSetSemantics { contentDescription = "Clock with the times of your reminders" }, Alignment.Center) {
        val side = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            // The website draws it on a field of 600.
            val one = size.width / 600f
            drawCircle(Color(0xFF4D342C), 250 * one, style = Stroke(64 * one))
            drawCircle(Color(0xFF30251C), 250 * one, style = Stroke(60 * one))
            drawCircle(Color(0x9976503A), 250 * one, style = Stroke(2 * one, cap = StrokeCap.Butt, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * one, 10 * one))))
            for (hour in 0 until 12) {
                val angle = hour * PI / 6 - PI / 2
                fun point(radius: Float) = Offset(center.x + (cos(angle) * radius * one).toFloat(), center.y + (sin(angle) * radius * one).toFloat())
                drawLine(Color(0xFF736B53), point(235f), point(265f), 2 * one)
                val text = texts.measure(if (hour == 0) "12" else "$hour", hours)
                drawText(text, topLeft = point(195f) - Offset(text.size.width / 2f, text.size.height / 2f))
            }
        }
        Text(Clock.local(now).format(withSeconds), style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), maxLines = 1)
        val places = remember(reminders) {
            val taken = mutableMapOf<Int, Int>()
            reminders.map { reminder ->
                val at = Clock.local(reminder.at)
                val minute = at.hour % 12 * 60 + at.minute
                // Reminders at one time stand behind each other, towards the middle.
                val before = taken.merge(minute, 1, Int::plus)!! - 1
                Triple(reminder, minute / 720.0 * 2 * PI - PI / 2, maxOf(0.12f, 0.416667f - before * 0.09f))
            }
        }
        for ((reminder, angle, part) in places) {
            Box(
                Modifier.offset(side * (cos(angle) * part).toFloat(), side * (sin(angle) * part).toFloat()).size(32.dp).clip(CircleShape).background(Color(0xFF20251F))
                    .border(2.dp, parseColor(reminder.clientColor) ?: Color(0xFF777D86), CircleShape),
                Alignment.Center,
            ) { Logo(reminder.clientLogo, reminder.client ?: "Reminder", 22.dp) }
        }
    }
}
