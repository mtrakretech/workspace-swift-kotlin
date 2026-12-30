package com.violakrd.workspace.ui.time

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class TotalsSpan(val title: String) { Week("Week"), Month("Month"), Dates("Dates") }

private val gone = Color(0xFFFF8790)
private val weekday = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val LocalDate.words get() = "${format(weekday)}, ${format(Clock.shortDay)}"

/** Each person's hours over a week, a month or any days, for a manager and an administrator. */
@Composable
fun WorkTotalsScreen(person: SignedIn, onBack: () -> Unit) {
    val model = person.workTime
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(model) { model.totals.refresh(); if (model.team.value == null) model.team.refresh() }
    WorkTotalsContent(
        model.totals.value, model.team.value?.items.orEmpty(), model.span, model.range, LocalDate.now(WorkspaceZone), model.totals.error, model.pulling, onBack,
        onSpan = { if (it == TotalsSpan.Dates) choosing = true else model.show(it) }, onStep = model::step, onDays = { choosing = true }, onRetry = { model.totals.refresh() }, onPull = model::pull,
    )
    if (choosing) DaysSheet(model.range, model::choose) { choosing = false }
}

@Composable
fun WorkTotalsContent(
    totals: WorkTotals?, team: List<TeamDay.Member>, span: TotalsSpan, range: DayRange, today: LocalDate, problem: String?, pulling: Boolean, onBack: () -> Unit,
    onSpan: (TotalsSpan) -> Unit, onStep: (Long) -> Unit, onDays: () -> Unit, onRetry: () -> Unit, onPull: () -> Unit,
) {
    val room = LocalRoom.current
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Work totals", onBack = onBack)
        val pull = rememberPullToRefreshState()
        PullToRefreshBox(
            pulling, onPull, Modifier.fillMaxSize(), pull,
            indicator = { PullToRefreshDefaults.LoadingIndicator(pull, pulling, Modifier.align(Alignment.TopCenter), color = Viola.cream, containerColor = Viola.raised) },
        ) {
            LazyColumn(
                Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 8.dp, room.calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val wide = Modifier.fillMaxWidth().widthIn(max = 720.dp)
                item("span") {
                    Column(wide, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                        Spans(span, onSpan)
                        Days(range, today, onStep, onDays)
                    }
                }
                if (totals == null) {
                    item("wait") { if (problem != null) Quiet(Icons.Offline, "Work totals could not be loaded", problem, retry = onRetry) else Waiting() }
                    return@LazyColumn
                }
                if (problem != null) item("old") { OldNews(problem) }
                if (totals.people.isEmpty()) {
                    item("none") { Quiet(Icons.Calendar, "No hours in these days") }
                    return@LazyColumn
                }
                item("sum") { Panel(wide, padding = PaddingValues(20.dp)) { TotalsRing(totals.worked, totals.required, totals.part); Figures(totals.short, totals.credit, totals.overtime) } }
                item("people") { SectionTitle("Each person", wide.padding(top = 10.dp), totals.people.size) }
                items(totals.people, key = { it.id }) { one -> PersonRow(one, totals.photo(one, team), wide) { opened = one.id } }
                item("days") { SectionTitle("Day by day", wide.padding(top = 10.dp)) }
                item("chart") { Panel(wide, padding = PaddingValues(20.dp)) { HoursChart(totals.lines) } }
                item("rule") {
                    Text(
                        "Target: 8 hours a day, Saturday to Thursday. Paid leave counts, unpaid leave lowers it. Short is counted until today.",
                        wide.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.faint,
                    )
                }
            }
        }
    }
    val one = totals?.people?.firstOrNull { it.id == opened } ?: return
    ModalBottomSheet(onDismissRequest = { opened = null }, containerColor = Viola.raised, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        PersonTotals(one, totals.photo(one, team), today, range.words)
    }
}

@Composable
private fun Spans(span: TotalsSpan, onSpan: (TotalsSpan) -> Unit) {
    val view = LocalView.current
    Row(Modifier.fillMaxWidth().widthIn(max = 720.dp), Arrangement.spacedBy(8.dp)) {
        for (one in TotalsSpan.entries) {
            val isOn = one == span
            Box(
                Modifier.weight(1f).clip(CircleShape).background(if (isOn) Viola.cream else Viola.raised).border(1.dp, if (isOn) Viola.cream else Viola.line, CircleShape)
                    .clickable(role = Role.Tab) { view.tick(); onSpan(one) }.semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = isOn }.heightIn(min = 48.dp),
                Alignment.Center,
            ) { Text(one.title, style = MaterialTheme.typography.titleSmall, color = if (isOn) Viola.onCream else Viola.text) }
        }
    }
}

@Composable
private fun Days(range: DayRange, today: LocalDate, onStep: (Long) -> Unit, onDays: () -> Unit) {
    val view = LocalView.current
    val isLast = range.to >= today
    Row(Modifier.fillMaxWidth().widthIn(max = 720.dp).clip(CircleShape).background(Viola.raised).border(1.dp, Viola.line, CircleShape), verticalAlignment = Alignment.CenterVertically) {
        MonthStep(Icons.Left, "Earlier") { onStep(-1) }
        Box(Modifier.weight(1f).clip(CircleShape).clickable(onClickLabel = "Choose the days", role = Role.Button) { view.tick(); onDays() }.heightIn(min = 50.dp), Alignment.Center) {
            Text(range.words, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 2)
        }
        Box(Modifier.alpha(if (isLast) 0.3f else 1f)) { MonthStep(Icons.Right, "Later") { if (!isLast) onStep(1) } }
    }
}

@Composable
private fun TotalsRing(worked: Int, required: Int, part: Float) {
    val color = if (part >= 1) Viola.done else Viola.cream
    Box(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Alignment.Center) {
        Box(Modifier.size(210.dp), Alignment.Center) {
            CircularProgressIndicator({ part }, Modifier.fillMaxSize(), color, 12.dp, color.copy(alpha = 0.14f), StrokeCap.Round, 0.dp)
            Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
                Text(WorkTotals.words(worked), style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1)
                Text("of ${WorkTotals.words(required)}", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                Text("${(part * 100).toInt()}%", style = MaterialTheme.typography.titleSmall, color = color)
            }
        }
    }
}

@Composable
private fun Figures(short: Int, credit: Int, overtime: Int) = Row(Modifier.fillMaxWidth().padding(top = 20.dp).height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
    for ((name, seconds, color) in listOf(Triple("Short", short, if (short > 0) Viola.late else Viola.done), Triple("Paid leave", credit, Viola.text), Triple("Overtime", overtime, Viola.text))) {
        Inset(Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) {}) {
            Text(WorkTotals.words(seconds), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), color = color)
            Text(name, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
        }
    }
}

@Composable
private fun PersonRow(one: WorkTotals.Person, photo: String?, modifier: Modifier, onClick: () -> Unit) = Panel(modifier, onClick = onClick, padding = PaddingValues(14.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Portrait(photo, one.name, 42.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Words(one.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(if (one.daysWorked == 1) "1 day" else "${one.daysWorked} days", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(WorkTotals.words(one.worked), style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
            Text(if (one.short > 0) "${WorkTotals.words(one.short)} short" else "Nothing missing", style = MaterialTheme.typography.bodySmall, color = if (one.short > 0) Viola.late else Viola.done)
        }
        Icon(Icons.Right, null, Modifier.size(14.dp), Viola.faint)
    }
    Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(Color(0x14FFFFFF))) {
        Box(Modifier.fillMaxWidth(one.part).fillMaxHeight().clip(CircleShape).background(if (one.part >= 1) Viola.done else Viola.cream))
    }
}

/** Hours day by day against the target. A finger on it reads one day. */
@Composable
private fun HoursChart(lines: List<WorkTotals.Line>) {
    if (lines.isEmpty()) return
    var read by remember(lines) { mutableStateOf<Int?>(null) }
    val target = lines.maxOf { it.required }
    // Whole steps of hours, three at most.
    val most = maxOf(target, lines.maxOf { it.worked }, 3600) / 3600f
    val step = generateSequence(1) { it * 10 }.flatMap { sequenceOf(it, it * 2, it * 5) }.first { most <= it * 3 }
    val top = step * kotlin.math.ceil(most / step).toInt()
    val shown = read?.let(lines::getOrNull)
    Text(
        shown?.let { "${it.day.words}: ${WorkTotals.words(it.worked)} of ${WorkTotals.words(it.required)}" } ?: "Hold a day to read it",
        Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = if (shown == null) Viola.faint else Viola.text,
    )
    val small = MaterialTheme.typography.labelSmall
    Row(Modifier.fillMaxWidth().height(140.dp)) {
        Box(Modifier.width(36.dp).fillMaxHeight()) {
            for (hours in 0..top step step) Box(Modifier.fillMaxSize(), BiasAlignment(-1f, 1 - 2f * hours / top)) { Text("${hours}h", Modifier.clearAndSetSemantics {}, style = small, color = Viola.faint, maxLines = 1) }
        }
        Canvas(
            Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp).semantics { contentDescription = "Hours each day, from ${lines.first().day.words} to ${lines.last().day.words}" }
                .pointerInput(lines) { detectTapGestures(onPress = { read = (it.x / size.width * lines.size).toInt().coerceIn(0, lines.lastIndex) }) }
                .pointerInput(lines) { detectHorizontalDragGestures { change, _ -> read = (change.position.x / size.width * lines.size).toInt().coerceIn(0, lines.lastIndex); change.consume() } },
        ) {
            for (hours in 0..top step step) (size.height * (1 - hours / top.toFloat())).let { drawLine(Color(0x14FFFFFF), Offset(0f, it), Offset(size.width, it), 1.dp.toPx()) }
            val wide = size.width / lines.size
            lines.forEachIndexed { place, one ->
                val high = size.height * one.worked / 3600f / top
                if (high > 0) drawRoundRect(Viola.cream.copy(alpha = if (read == null || read == place) 1f else 0.35f), Offset(wide * (place + 0.15f), size.height - high), Size(wide * 0.7f, high), CornerRadius(minOf(3.dp.toPx(), high / 2)))
            }
            if (target > 0) (size.height * (1 - target / 3600f / top)).let { drawLine(Viola.quiet, Offset(0f, it), Offset(size.width, it), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 36.dp, top = 6.dp), Arrangement.SpaceBetween) {
        for (day in listOf(0, lines.lastIndex / 3, lines.lastIndex * 2 / 3, lines.lastIndex).distinct().map { lines[it].day }) Text(day.format(Clock.shortDay), style = small, color = Viola.faint)
    }
}

/** One person's days, the newest first. */
@Composable
fun PersonTotals(one: WorkTotals.Person, photo: String?, today: LocalDate, words: String) = LazyColumn(
    Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    item("who") {
        Row(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Portrait(photo, one.name, 52.dp)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Words(one.name, style = MaterialTheme.typography.titleLarge)
                Text(words, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            }
        }
    }
    item("sum") {
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp)) {
            TotalsRing(one.worked, one.required, one.part)
            Figures(one.short, one.credit, one.overtime)
            Spacer(Modifier.height(20.dp))
            HoursChart(one.lines)
        }
    }
    item("title") { SectionTitle("Every day", Modifier.padding(top = 10.dp)) }
    items(one.lines.asReversed().filter { it.day <= today }, key = { "${it.day}" }) { DayLine(it) }
}

@Composable
private fun DayLine(line: WorkTotals.Line) {
    val isOff = line.isFriday && line.worked == 0
    Inset(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(line.day.words, style = MaterialTheme.typography.titleSmall)
                Text(line.leave ?: if (isOff) "Friday off" else line.status.ifEmpty { "No record" }, style = MaterialTheme.typography.bodySmall, color = if (line.leave == null) Viola.quiet else Viola.cream)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (isOff) "–" else WorkTotals.words(line.worked), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), color = if (isOff) Viola.faint else if (line.missing > 0) Viola.late else Viola.text)
                if (line.arrival != null || line.departure != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(WorkDay.punch(line.arrival) ?: "–", style = MaterialTheme.typography.bodySmall, color = Viola.done)
                    Text(WorkDay.punch(line.departure) ?: "–", style = MaterialTheme.typography.bodySmall, color = gone)
                }
            }
        }
    }
}
