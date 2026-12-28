package com.violakrd.workspace.ui.reports

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.ReportPage
import com.violakrd.workspace.ui.parts.Clock
import com.violakrd.workspace.ui.theme.Viola

/** One stretch of a bar. A color means the same thing on every screen: yellow is a design, red a reel, green is done. */
class Part(val name: String, val count: Int, val color: Color)

val EditedColor = Color(0xFF3B82F6)
val BothColor = Color(0xFF8B7CF6)

/** Grows once when it comes on screen. */
@Composable
private fun rememberGrowth(): Float {
    val growth = remember { Animatable(0f) }
    LaunchedEffect(Unit) { growth.animateTo(1f, androidx.compose.animation.core.tween(600)) }
    return growth.value
}

/** Parts of one whole, side by side. What is left of [total] stays empty. */
@Composable
fun SplitBar(parts: List<Part>, total: Int, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val growth = rememberGrowth()
    val shown = parts.filter { it.count > 0 }
    val rest = maxOf(0, total - shown.sumOf { it.count })
    Row(
        modifier.fillMaxWidth().height(height).semantics { contentDescription = parts.joinToString { "${it.count} ${it.name.lowercase()}" } + ", of $total" },
        Arrangement.spacedBy(2.dp),
    ) {
        for (part in shown) Box(Modifier.weight(part.count * maxOf(0.02f, growth)).fillMaxHeight().clip(CircleShape).background(part.color))
        val empty = rest + shown.sumOf { it.count } * (1 - maxOf(0.02f, growth))
        if (empty > 0f || shown.isEmpty()) Box(Modifier.weight(maxOf(0.001f, empty)).fillMaxHeight().clip(CircleShape).background(Viola.lineSoft))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Legend(parts: List<Part>, modifier: Modifier = Modifier, counts: Boolean = false) {
    FlowRow(modifier, Arrangement.spacedBy(16.dp), Arrangement.spacedBy(6.dp)) {
        for (part in parts) Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(part.color))
            Text(part.name, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            if (counts) Text("${part.count}", style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Designs and reels day by day. A finger on it reads one day. */
@Composable
fun TimelineChart(points: List<ReportPage.Point>, modifier: Modifier = Modifier) {
    if (points.isEmpty()) return
    var read by remember(points) { mutableStateOf<Int?>(null) }
    val growth = rememberGrowth()
    val most = maxOf(4, points.maxOf { maxOf(it.designs, it.reels) })
    val ceiling = if (most % 2 == 0) most else most + 1
    val step = MaterialTheme.typography.labelSmall
    Column(modifier) {
        val shown = read?.let(points::getOrNull)
        Text(
            shown?.let { "${it.day?.format(Clock.shortDay).orEmpty()}: ${it.designs} designs, ${it.reels} reels" } ?: "Hold a day to read it",
            Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = if (shown == null) Viola.faint else Viola.text,
        )
        Row {
            Column(Modifier.height(170.dp).padding(end = 8.dp), Arrangement.SpaceBetween, Alignment.End) {
                for (value in listOf(ceiling, ceiling / 2, 0)) Text("$value", style = step, color = Viola.faint)
            }
            Canvas(
                Modifier.weight(1f).height(170.dp).padding(vertical = 7.dp)
                    .semantics { contentDescription = "Designs and reels each day, from ${points.first().day?.format(Clock.shortDay)} to ${points.last().day?.format(Clock.shortDay)}" }
                    .pointerInput(points) {
                        fun place(x: Float) = (x / size.width * (points.size - 1)).let { Math.round(it) }.coerceIn(0, points.lastIndex)
                        detectTapGestures(onPress = { read = place(it.x) })
                    }
                    .pointerInput(points) {
                        detectHorizontalDragGestures { change, _ ->
                            read = Math.round(change.position.x / size.width * (points.size - 1)).coerceIn(0, points.lastIndex)
                            change.consume()
                        }
                    },
            ) {
                for (line in 0..2) drawLine(Viola.lineSoft, Offset(0f, size.height * line / 2), Offset(size.width, size.height * line / 2), 1.dp.toPx())
                series(points.map { it.designs * growth / ceiling }, Viola.design)
                series(points.map { it.reels * growth / ceiling }, Viola.reel)
                read?.let { place ->
                    val x = if (points.size == 1) size.width / 2 else size.width * place / (points.size - 1)
                    drawLine(Viola.quiet, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    for ((value, color) in listOf(points[place].designs to Viola.design, points[place].reels to Viola.reel)) {
                        val y = size.height * (1 - value.toFloat() / ceiling)
                        drawCircle(Viola.raised, 7.dp.toPx(), Offset(x, y))
                        drawCircle(color, 5.dp.toPx(), Offset(x, y))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, top = 6.dp), Arrangement.SpaceBetween) {
            for (point in listOf(points.first(), points[points.size / 2], points.last()).distinct()) Text(point.day?.format(Clock.shortDay).orEmpty(), style = step, color = Viola.faint)
        }
    }
}

private fun DrawScope.series(values: List<Float>, color: Color) {
    if (values.size == 1) {
        drawCircle(color, 4.dp.toPx(), Offset(size.width / 2, size.height * (1 - values[0])))
        return
    }
    val line = Path()
    values.forEachIndexed { place, value ->
        val x = size.width * place / (values.size - 1)
        val y = size.height * (1 - value)
        if (place == 0) line.moveTo(x, y) else line.lineTo(x, y)
    }
    val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
    drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.16f), color.copy(alpha = 0f))))
    drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}
