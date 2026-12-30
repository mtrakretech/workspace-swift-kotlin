package com.violakrd.workspace.ui.reports

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.ReportPage
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlin.math.hypot

/** One part of a chart. */
class Part(val name: String, val count: Int, val color: Color)

/** One calm set of colours for Reports: gold for designs, coral for reels, mint for what is done. Everything else is dark. */
val DesignBar = Color(0xFFEFC25A)
val ReelBar = Color(0xFFEE6C75)
val DoneBar = Color(0xFF55CDA5)
val EditedColor = Color(0xFF78A9F5)
val BothColor = Color(0xFFE99A63)
/** What is still open in a bar. */
val RestColor = Color(0xFF34343A)
private val grid = Color(0x0DFFFFFF)

@Composable
fun Legend(parts: List<Part>, modifier: Modifier = Modifier, counts: Boolean = false) {
    FlowRow(modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp)) {
        for (part in parts) Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(part.color))
            Words(part.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, color = Color(0xFFD6D6D6), maxLines = 2)
            if (counts) Text("${counting(part.count)}", Modifier.clearAndSetSemantics { contentDescription = "${part.count}" }, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Whole steps for an axis, five at most. */
internal class AxisSteps(most: Int) {
    private val step = generateSequence(1) { it * 10 }.flatMap { sequenceOf(it, it * 2, it * 5) }.first { most <= it * 5 }
    val top: Int = maxOf(1, (most + step - 1) / step) * step
    val all: List<Int> = (0..top step step).toList()
}

private val smallest @Composable get() = MaterialTheme.typography.labelSmall

/** The axis on the left, its lines, and the chart between them. */
@Composable
private fun Plot(steps: AxisSteps, modifier: Modifier, content: @Composable BoxScope.() -> Unit) = Row(modifier) {
    Box(Modifier.width(26.dp).fillMaxHeight()) {
        for (step in steps.all) Box(Modifier.fillMaxSize(), BiasAlignment(1f, 1 - 2f * step / steps.top)) {
            Text("$step", Modifier.clearAndSetSemantics {}.padding(end = 7.dp), style = smallest, color = Viola.quiet, maxLines = 1)
        }
    }
    Box(Modifier.weight(1f).fillMaxHeight()) {
        Canvas(Modifier.fillMaxSize().padding(vertical = 8.dp)) { for (step in steps.all) (size.height * (1 - step.toFloat() / steps.top)).let { drawLine(grid, Offset(0f, it), Offset(size.width, it), 1.dp.toPx()) } }
        content()
    }
}

/** Designs and reels day by day. A finger on it reads one day. */
@Composable
fun TimelineChart(points: List<ReportPage.Point>, modifier: Modifier = Modifier) {
    if (points.isEmpty()) return
    var read by remember(points) { mutableStateOf<Int?>(null) }
    val (time, seen) = rememberArrival(points)
    val steps = remember(points) { AxisSteps(points.maxOf { maxOf(it.designs, it.reels) }) }
    Column(modifier) {
        val shown = read?.let(points::getOrNull)
        Text(
            shown?.let { "${it.day?.format(Clock.shortDay).orEmpty()}: ${it.designs} designs, ${it.reels} reels" } ?: "Hold a day to read it",
            Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = if (shown == null) Viola.faint else Viola.text,
        )
        Plot(steps, seen.height(190.dp)) {
            Canvas(
                Modifier.fillMaxSize().padding(vertical = 8.dp)
                    .semantics { contentDescription = "Designs and reels each day, from ${points.first().day?.format(Clock.shortDay)} to ${points.last().day?.format(Clock.shortDay)}" }
                    .pointerInput(points) { detectTapGestures(onPress = { read = Math.round(it.x / size.width * (points.size - 1)).coerceIn(0, points.lastIndex) }) }
                    .pointerInput(points) {
                        detectHorizontalDragGestures { change, _ -> read = Math.round(change.position.x / size.width * (points.size - 1)).coerceIn(0, points.lastIndex); change.consume() }
                    },
            ) {
                wave(points.mapIndexed { place, it -> it.designs.toFloat() / steps.top * chartPart(time.value, place, 0) }, DesignBar)
                wave(points.mapIndexed { place, it -> it.reels.toFloat() / steps.top * chartPart(time.value, place, 1) }, ReelBar)
                read?.let { place ->
                    val x = if (points.size == 1) size.width / 2 else size.width * place / (points.size - 1)
                    drawLine(Viola.quiet, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    for ((value, color) in listOf(points[place].designs to DesignBar, points[place].reels to ReelBar)) {
                        val y = size.height * (1 - value.toFloat() / steps.top)
                        drawCircle(Viola.raised, 7.dp.toPx(), Offset(x, y))
                        drawCircle(color, 5.dp.toPx(), Offset(x, y))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 26.dp, top = 6.dp), Arrangement.SpaceBetween) {
            for (point in listOf(points.first(), points[points.size / 3], points[points.size * 2 / 3], points.last()).distinct()) Text(point.day?.format(Clock.shortDay).orEmpty(), style = smallest, color = Viola.quiet)
        }
    }
}

/** A line bent as softly as on the website, with its light area under it and a dot for each day. */
private fun DrawScope.wave(shares: List<Float>, color: Color) {
    val points = shares.mapIndexed { place, share -> Offset(if (shares.size == 1) size.width / 2 else size.width * place / (shares.size - 1), size.height * (1 - share)) }
    if (points.size > 1) {
        fun held(x: Float, y: Float) = Offset(x.coerceIn(0f, size.width), y.coerceIn(0f, size.height))
        /** The handles before and after a point, with a tension of 0.4. */
        fun handles(place: Int): Pair<Offset, Offset> {
            val here = points[place]; val last = points[maxOf(0, place - 1)]; val next = points[minOf(points.lastIndex, place + 1)]
            val before = hypot(here.x - last.x, here.y - last.y); val after = hypot(next.x - here.x, next.y - here.y); val whole = maxOf(before + after, 0.001f)
            val x = (next.x - last.x) * 0.4f; val y = (next.y - last.y) * 0.4f
            return held(here.x - x * before / whole, here.y - y * before / whole) to held(here.x + x * after / whole, here.y + y * after / whole)
        }
        val line = Path().apply {
            moveTo(points[0].x, points[0].y)
            for (place in 1..points.lastIndex) {
                val from = handles(place - 1).second; val to = handles(place).first
                cubicTo(from.x, from.y, to.x, to.y, points[place].x, points[place].y)
            }
        }
        drawPath(Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, color.copy(alpha = 0.1f))
        drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    for (point in points) drawCircle(color, 2.25.dp.toPx(), point)
}

class BarRow(val name: String, val counts: List<Int>, val words: String) {
    override fun equals(other: Any?): Boolean = other is BarRow && name == other.name && counts == other.counts && words == other.words
    override fun hashCode(): Int = name.hashCode() * 31 + counts.hashCode()
}

/** Bars side by side for every name. A tap on a name reads its numbers. Many names scroll to the side. */
@Composable
fun BarGroups(rows: List<BarRow>, colors: List<Color>) {
    val (time, seen) = rememberArrival(rows)
    var chosen by remember(rows) { mutableStateOf<Int?>(null) }
    val steps = remember(rows) { AxisSteps(rows.flatMap { it.counts }.maxOrNull() ?: 0) }
    val view = LocalView.current
    val read = chosen?.let(rows::getOrNull)
    Words(read?.words ?: "Tap a name to read it", Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = if (read == null) Viola.faint else Viola.text)
    BoxWithConstraints(seen.fillMaxWidth()) {
        val wide = maxOf(60.dp, (maxWidth - 26.dp) / maxOf(1, rows.size))
        Plot(steps, Modifier.fillMaxWidth().height(190.dp)) {}
        Row(Modifier.padding(start = 26.dp).fillMaxWidth().horizontalScroll(rememberScrollState())) {
            rows.forEachIndexed { place, row ->
                Column(
                    Modifier.width(wide).clip(RoundedCornerShape(10.dp)).background(if (chosen == place) grid else Color.Transparent)
                        .clickable(role = Role.Button) { view.tick(); chosen = if (chosen == place) null else place }.clearAndSetSemantics { contentDescription = row.words; role = Role.Button; onClick { chosen = place; true } },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Canvas(Modifier.width(minOf(wide * 0.78f, 84.dp)).height(190.dp).padding(vertical = 8.dp)) {
                        val gap = 2.dp.toPx(); val width = (size.width - gap * (colors.size - 1)) / colors.size
                        row.counts.forEachIndexed { set, count ->
                            val high = size.height * count / steps.top * chartPart(time.value, place, set)
                            val round = CornerRadius(minOf(4.dp.toPx(), high, width / 2))
                            if (high > 0) drawPath(Path().apply { addRoundRect(RoundRect(Rect(Offset(set * (width + gap), size.height - high), Size(width, high)), topLeft = round, topRight = round)) }, colors[set])
                        }
                    }
                    Words(row.name, Modifier.fillMaxWidth().padding(horizontal = 3.dp).heightIn(min = 32.dp), style = smallest, color = if (chosen == place) Viola.text else Viola.quiet, maxLines = 2, align = TextAlign.Center)
                }
            }
        }
    }
}

/** One line in parts, which fills from the left when it comes on screen. What the parts leave stays dark. */
@Composable
fun PartBar(parts: List<Part>, whole: Int, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val (time, seen) = rememberArrival(parts.map { it.count }, 1.1f, once = true)
    val all = maxOf(1, whole, parts.sumOf { it.count })
    Canvas(seen.then(modifier).fillMaxWidth().height(height).clip(CircleShape)) {
        drawRect(RestColor)
        val gap = 2.dp.toPx()
        clipRect(right = size.width * Glide.transform((time.value / 1.1f).coerceIn(0f, 1f))) {
            var x = 0f
            for (part in parts) if (part.count > 0) {
                val wide = maxOf(gap, size.width * part.count / all - gap)
                drawRect(part.color, Offset(x, 0f), Size(wide, size.height))
                x += wide + gap
            }
        }
    }
}

/** Names under each other, the longest line first, each with its number. */
@Composable
fun ShareRows(parts: List<Part>) = Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(14.dp)) {
    val sorted = parts.sortedByDescending { it.count }
    for (part in sorted) Column(Modifier.clearAndSetSemantics { contentDescription = "${part.name}: ${part.count}" }, Arrangement.spacedBy(7.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Words(part.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE2E2E5), maxLines = 1)
            Text("${counting(part.count)}", style = MaterialTheme.typography.titleSmall)
        }
        PartBar(listOf(part), maxOf(1, sorted.first().count), height = 7.dp)
    }
}

/** How much is done, as a ring with the percent in it. */
@Composable
fun DoneRing(done: Int, whole: Int, color: Color, size: Dp) {
    val (time, seen) = rememberArrival(done to whole, 1.3f, once = true)
    val share = if (whole > 0) (done.toFloat() / whole).coerceIn(0f, 1f) else 0f
    Box(seen.size(size).clearAndSetSemantics {}, Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val line = Stroke(8.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(RestColor, style = line)
            // A round end would leave a dot where nothing is done.
            val shown = share * Glide.transform((time.value / 1.3f).coerceIn(0f, 1f))
            if (shown > 0) drawArc(color, -90f, 360 * shown, false, style = line)
        }
        Text("${counting(Math.round(share * 100))}%", style = MaterialTheme.typography.titleMedium.copy(fontSize = with(LocalDensity.current) { 17.dp.toSp() }, fontWeight = FontWeight.Bold))
    }
}
