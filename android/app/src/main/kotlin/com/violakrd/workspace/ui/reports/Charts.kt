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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.ReportPage
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** One part of a chart. A color means the same thing on every screen: yellow is a design, red a reel, green is done. */
class Part(val name: String, val count: Int, val color: Color)

val EditedColor = Color(0xFF3B82F6)
val BothColor = Color(0xFFF97316)
/** The website's charts have their own red. */
val ReelColor = Color(0xFFEF4444)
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
                wave(points.mapIndexed { place, it -> it.designs.toFloat() / steps.top * chartPart(time.value, place, 0) }, Viola.design)
                wave(points.mapIndexed { place, it -> it.reels.toFloat() / steps.top * chartPart(time.value, place, 1) }, ReelColor)
                read?.let { place ->
                    val x = if (points.size == 1) size.width / 2 else size.width * place / (points.size - 1)
                    drawLine(Viola.quiet, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    for ((value, color) in listOf(points[place].designs to Viola.design, points[place].reels to ReelColor)) {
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

enum class Slices { Pie, Ring, Polar }

/** A whole in slices: a pie, a ring, or slices of one width whose length is the number. The legend under it speaks for it. */
@Composable
fun SliceChart(kind: Slices, parts: List<Part>) {
    val (time, seen) = rememberArrival(parts.map { it.count })
    val steps = AxisSteps(parts.maxOfOrNull { it.count } ?: 0)
    val total = maxOf(1, parts.sumOf { it.count })
    Box(seen.fillMaxWidth(), Alignment.Center) {
        Canvas(Modifier.size(188.dp)) {
            val radius = size.width / 2
            if (kind == Slices.Polar) for (step in steps.all.drop(1)) drawCircle(Color(0x1AFFFFFF), radius * step / steps.top, style = Stroke(1.dp.toPx()))
            var before = 0
            parts.forEachIndexed { place, part ->
                val grown = chartPart(time.value, place)
                val from = if (kind == Slices.Polar) place.toFloat() / parts.size else before.toFloat() / total
                val share = if (kind == Slices.Polar) 1f / parts.size else part.count.toFloat() / total
                before += part.count
                val reach = radius * grown * if (kind == Slices.Polar) part.count.toFloat() / steps.top else 1f
                if (reach <= 0f || share <= 0f) return@forEachIndexed
                val start = 360 * from * grown - 90; val sweep = 360 * share * grown
                fun box(size: Float) = Rect(center, size)
                val slice = Path().apply {
                    // A whole circle would close onto itself and draw nothing.
                    val turn = sweep.coerceAtMost(359.99f)
                    arcTo(box(reach), start, turn, forceMoveTo = true)
                    if (kind == Slices.Ring) arcTo(box(reach * 0.5f), start + turn, -turn, forceMoveTo = false) else lineTo(center.x, center.y)
                    close()
                }
                drawPath(slice, if (kind == Slices.Polar) part.color.copy(alpha = 0.73f) else part.color)
                drawPath(slice, if (kind == Slices.Polar) part.color else Color(0x1AFFFFFF), style = Stroke(if (kind == Slices.Polar) 1.dp.toPx() else 0.5.dp.toPx()))
            }
        }
    }
}

class Web(val counts: List<Int>, val color: Color, val fill: Color)

/** Finished and open work of everybody, on one axis for each person. */
@Composable
fun RadarChart(names: List<String>, sets: List<Web>) {
    val (time, seen) = rememberArrival(sets.map { it.counts })
    val steps = AxisSteps(sets.flatMap { it.counts }.maxOrNull() ?: 0)
    fun angle(place: Int) = place.toDouble() / maxOf(1, names.size) * 2 * PI - PI / 2
    BoxWithConstraints(seen.fillMaxWidth().height(250.dp)) {
        val reach = minOf(maxWidth / 2 - 66.dp, maxHeight / 2 - 26.dp)
        Canvas(Modifier.fillMaxSize()) {
            val radius = reach.toPx()
            fun point(place: Int, share: Float) = Offset(center.x + radius * share * cos(angle(place)).toFloat(), center.y + radius * share * sin(angle(place)).toFloat())
            fun web(share: (Int) -> Float) = Path().apply { names.indices.forEach { place -> point(place, share(place)).let { if (place == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
            for (step in steps.all.drop(1)) drawPath(web { step.toFloat() / steps.top }, Color(0x1AFFFFFF), style = Stroke(1.dp.toPx()))
            for (place in names.indices) drawLine(Color(0x1AFFFFFF), center, point(place, 1f), 1.dp.toPx())
            sets.forEachIndexed { set, one ->
                fun share(place: Int) = one.counts[place].toFloat() / steps.top * chartPart(time.value, place, set)
                val shape = web(::share)
                drawPath(shape, one.fill)
                drawPath(shape, one.color, style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round))
                for (place in names.indices) drawCircle(one.color, 3.dp.toPx(), point(place, share(place)))
            }
        }
        for ((place, name) in names.withIndex()) {
            val x = (reach + 12.dp) * cos(angle(place)).toFloat(); val y = (reach + 12.dp) * sin(angle(place)).toFloat()
            val isMiddle = abs(x.value) < 8
            Box(Modifier.align(Alignment.Center).offset(x + if (isMiddle) 0.dp else if (x > 0.dp) 34.dp else (-34).dp, y).size(68.dp, 20.dp), if (isMiddle) Alignment.Center else if (x > 0.dp) Alignment.CenterStart else Alignment.CenterEnd) {
                Words(name, Modifier.clearAndSetSemantics {}, style = smallest, color = Color(0xFFD6D6D6), maxLines = 1)
            }
        }
    }
}
