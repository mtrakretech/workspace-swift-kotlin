package com.violakrd.workspace.ui.assistant

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.ui.theme.LocalBrand
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.delay

private val lines = listOf("What can I help you with?", "Bring your ideas to life.", "Create something with Viola Ai", "Creative Viola")

/** A line that writes itself, goes away and makes room for the next. A screen reader hears only the first. */
@Composable
fun TypedLines(modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(lines[0]) }
    LaunchedEffect(Unit) {
        var place = 0
        while (true) {
            delay(2_200)
            while (shown.isNotEmpty()) { shown = shown.dropLast(1); delay(35) }
            place = (place + 1) % lines.size
            for (end in 1..lines[place].length) { shown = lines[place].take(end); delay(75) }
        }
    }
    val blink by rememberInfiniteTransition(label = "sign").animateFloat(1f, 0f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "sign")
    Box(modifier.clearAndSetSemantics { contentDescription = lines[0] }, Alignment.Center) {
        // The longest line keeps the place, so nothing moves while it writes.
        Text(lines[2], style = MaterialTheme.typography.headlineSmall, color = Color.Transparent, textAlign = TextAlign.Center)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(shown, style = MaterialTheme.typography.headlineSmall, color = Color(0xFFFAF8F0), textAlign = TextAlign.Center)
            Text("|", style = MaterialTheme.typography.headlineSmall, color = Viola.cream.copy(alpha = blink))
        }
    }
}

private val soft = CubicBezierEasing(0.37f, 0f, 0.22f, 1f)

/** Where something is at each part of the ten seconds: opacity, right, down, size, turn. */
private class Course(vararg val stops: Pair<Float, FloatArray>) {
    fun at(time: Float): FloatArray {
        val next = stops.indexOfFirst { it.first >= time }
        if (next < 0) return stops.last().second
        if (next == 0) return stops[0].second
        val (from, a) = stops[next - 1]
        val (to, b) = stops[next]
        val part = soft.transform(((time - from) / (to - from)).coerceIn(0f, 1f))
        return FloatArray(a.size) { a[it] + (b[it] - a[it]) * part }
    }
}

private fun stops(vararg all: Any): Course {
    val found = mutableListOf<Pair<Float, FloatArray>>()
    var place = 0
    while (place < all.size) {
        val values = all[place + 1] as FloatArray
        for (time in all[place] as List<*>) found += (time as Number).toFloat() / 100f to values
        place += 2
    }
    return Course(*found.toTypedArray())
}

private fun f(vararg values: Number) = FloatArray(values.size) { values[it].toFloat() }

private val hero = stops(
    listOf(0, 6), f(1, 0, 0, 1, -4), listOf(11, 28), f(1, -75, -75, .3839, 3), listOf(33.5, 50.5), f(1, 0, 0, 1, -3),
    listOf(56, 71), f(1, -106, -102, .2143, 0), listOf(76.5, 100), f(1, 0, 0, 1, -4),
)
private val heroEyes = stops(
    listOf(0, 6), f(8, -3, -3), listOf(11, 18), f(-4, 2.5, 3), listOf(22, 28), f(6, -2, -2), listOf(33.5, 38), f(7, 0, 0),
    listOf(42, 50.5), f(-10, 1.5, -2), listOf(56, 71), f(6, -1.5, 0), listOf(76.5, 100), f(8, -3, -3),
)
private val heroBlink = stops(
    listOf(0, 2.8), f(1), listOf(4), f(.1), listOf(5.2, 21.5), f(1), listOf(23), f(.1), listOf(24.5, 38), f(1), listOf(39.5), f(.1), listOf(41, 63), f(1), listOf(64.5), f(.1),
    listOf(66, 74.5), f(1), listOf(76.5), f(.1), listOf(78.5, 80.5), f(1), listOf(82.2), f(.1), listOf(84, 89), f(1), listOf(91), f(.1), listOf(93, 100), f(1),
)
private val otherBlink = stops(listOf(0, 19), f(1), listOf(20.5), f(.08), listOf(22, 61), f(1), listOf(62.5), f(.08), listOf(64, 100), f(1))

private class Friend(val light: Color, val mid: Color, val dark: Color, val ring: Color, val ringLine: Color, val course: Course, val ringCourse: Course, val eyes: Course)

private fun friend(light: Long, mid: Long, dark: Long, ring: Long, x: Int, y: Int, start: IntArray, middle: IntArray, late: IntArray, turn: Int, from: Double, eyes: Course): Friend {
    val out = f(.45, x, y + 12, .36, 0)
    return Friend(
        Color(light), Color(mid), Color(dark), Color(ring), Color(mid).copy(alpha = .38f),
        stops(
            listOf(0, from), f(0, start[0], start[1], .18, 0), listOf(from + 5, 24.5), f(1, x, y, .3839, turn), listOf(27.5), out,
            listOf(32.5, from + 45), f(0, middle[0], middle[1], .16, 0), listOf(from + 50, 71), f(1, -106, late[0], .2143, 0), listOf(75.5, 100), f(0, -85, late[0] + 22, .12, 0),
        ),
        stops(listOf(0, from), f(0, start[0], start[1], .5), listOf(from + 5, 24.5), f(1, x, y, 1), listOf(27.5), f(.45, x, y + 12, .95), listOf(32.5, 100), f(0, middle[0], middle[1], .45)),
        eyes,
    )
}

private val friends = listOf(
    friend(0xFFBCA4FF, 0xFF7C4DFF, 0xFF4B24B8, 0x94191134, 75, 75, intArrayOf(105, 115), intArrayOf(35, 50), intArrayOf(102), -5, 7.5, stops(listOf(0, 12.5), f(-5, 2.5, 3), listOf(16.5, 50), f(9, -3, -4), listOf(56, 100), f(6, -1.5, 1))),
    friend(0xFFFF8A8E, 0xFFE13A3E, 0xFF991B1E, 0x942E0E12, -75, 75, intArrayOf(-25, 125), intArrayOf(-35, 50), intArrayOf(34), -3, 7.0, stops(listOf(0, 14), f(8, 2, 2), listOf(18, 50), f(-5, -2, -2), listOf(56, 100), f(5, 1.5, 0))),
    friend(0xFFFFC078, 0xFFE88B2D, 0xFFA6560E, 0x942B190B, 75, -75, intArrayOf(65, -20), intArrayOf(35, -30), intArrayOf(-34), 4, 6.5, stops(listOf(0, 12), f(6, -2, -3), listOf(16, 50), f(-6, 2, 3), listOf(56, 100), f(6, -1.5, 0))),
)
private val heroRing = stops(listOf(0, 6.5), f(0, -75, -75, .7), listOf(11, 28), f(1, -75, -75, 1), listOf(32.5, 100), f(0, 0, 0, 1.2))
private val pillCourse = stops(listOf(0, 54.5), f(0, 0, 12), listOf(58.5, 70.5), f(1, 1, 0), listOf(74.5, 100), f(0, 0, 14))
private val restBadge = stops(listOf(0, 6), f(1, 1), listOf(9.5, 72.5), f(0, .2), listOf(76.5, 100), f(1, 1))
private val waveBadge = stops(listOf(0, 29), f(0, .2), listOf(33.5, 50.5), f(1, 1), listOf(54.5, 100), f(0, .2))

private class Pill(val words: String, val top: Float, val width: Float, val fill: Color, val line: Color, val ink: Color)
private val pills = listOf(
    Pill("Viola Ai", 36f, 236f, Color(0xFF242320), Color(0x47F5EABE), Color(0xFFF5EABE)),
    Pill("Viola Agency", 104f, 266f, Color(0xAD261609), Color(0x6BE88B2D), Color(0xFFE59849)),
    Pill("Creative Viola", 172f, 276f, Color(0xAD2A0C11), Color(0x6BE13A3E), Color(0xFFD96B70)),
    Pill("Viola Clients", 240f, 258f, Color(0xAD160F2E), Color(0x6B7C4DFF), Color(0xFF8C6FF7)),
)

private fun path(data: String) = PathParser().parsePathString(data).toPath()
private val visorDeep = path("M56 70 112 102 168 70V120L112 154 56 120Z")
private val visorShine = path("M58 73 112 103 166 73V94L112 124 58 94Z")
private val faceFront = path("M58 28 112 60 166 28V72L112 102 58 72Z")
private val faceLight = path("M58 28 112 60V102L58 72Z")
private val faceEdge = path("M58 66 112 96 166 66V72L112 102 58 72Z")
private val bodyFront = path("M16 52 58 78V118L112 151 166 118V78L208 52V130L112 198 16 130Z")
private val bodyLight = path("M16 52 58 78V118L112 151V198L16 130Z")
private val bodyEdge = path("M16 121 112 189 208 121V130L112 198 16 130Z")
private val visor = path("M58 71.9 112 101.9 166 71.9V118L112 152.1 58 118Z")

/** The figure of Viola AI and its three friends, drawn from the same shapes and times as on the website. */
@Composable
fun WelcomeFigure(size: Dp, modifier: Modifier = Modifier) {
    val move = rememberInfiniteTransition(label = "figure")
    val time by move.animateFloat(0f, 1f, infiniteRepeatable(tween(10_000, easing = LinearEasing)), label = "time")
    val beat by move.animateFloat(0f, 1f, infiniteRepeatable(tween(450), RepeatMode.Reverse), label = "beat")
    val family = LocalBrand.current.latin
    // Its words belong to the drawing, so they do not grow with the phone's text size.
    val measurer = rememberTextMeasurer()
    val names = remember(family) { pills.map { measurer.measure(it.words, TextStyle(it.ink, 20.sp, FontWeight.Medium, fontFamily = family), density = Density(1f)) } }
    Canvas(modifier.size(size).clearAndSetSemantics { contentDescription = "Viola AI" }) {
        val scale = this.size.width / 340f
        withTransform({ scale(scale, scale, Offset.Zero) }) {
            glow()
            ring(heroRing.at(time), Color(0x0DF5EABE), Color(0x40F5EABE))
            for (one in friends) ring(one.ringCourse.at(time), one.ring, one.ringLine)
            pills.forEachIndexed { place, one -> pill(one, names[place], pillCourse.at(time)) }
            for (one in friends) figure(one.course.at(time), one.light, one.mid, one.dark, one.eyes.at(time), otherBlink.at(time)[0])
            figure(hero.at(time), Color(0xFFF8F4E1), Color(0xFFF5EABE), Color(0xFFCFC79E), heroEyes.at(time), heroBlink.at(time)[0]) {
                badge(restBadge.at(time), Offset(190f, 198f), 18f) { drawCircle(Brush.radialGradient(listOf(Color(0xFFF8F4E1), Color(0xFFF5EABE), Color(0xFFCFC79E)), Offset(187f, 194f), 14f), 10f, Offset(190f, 198f)) }
                badge(waveBadge.at(time), Offset(190f, 198f), 22f) {
                    for (bar in 0..2) {
                        val height = 14f * (.55f + .7f * if (bar == 1) 1 - beat else beat)
                        drawRoundRect(Color(0xFFF5EABE), Offset(181f + bar * 7f, 198f - height / 2), Size(4f, height), CornerRadius(2f))
                    }
                }
            }
        }
    }
}

private fun DrawScope.glow() = drawOval(Brush.radialGradient(listOf(Color(0x2EF5EABE), Color(0x0FF5EABE), Color.Transparent), Offset(170f, 264f), 112f), Offset(58f, 238f), Size(224f, 51f))

private fun DrawScope.ring(now: FloatArray, fill: Color, line: Color) {
    if (now[0] < .01f) return
    val middle = Offset(170f + now[1], 170f + now[2])
    drawCircle(fill, 69f * now[3], middle, now[0])
    drawCircle(line, 69f * now[3], middle, now[0], Stroke(1.6f))
}

private fun DrawScope.pill(one: Pill, name: TextLayoutResult, now: FloatArray) {
    if (now[0] < .01f) return
    val top = one.top + now[2]
    val width = 64f + (one.width - 64f) * now[1]
    drawRoundRect(one.fill, Offset(28f, top), Size(width, 64f), CornerRadius(32f), alpha = now[0])
    drawRoundRect(one.line, Offset(28f, top), Size(width, 64f), CornerRadius(32f), Stroke(1.5f), now[0])
    clipRect(28f, top, 28f + width - 12f, top + 64f) { drawText(name, topLeft = Offset(98f, top + 32f - name.size.height / 2f), alpha = now[0]) }
}

private fun DrawScope.figure(now: FloatArray, light: Color, mid: Color, dark: Color, eyes: FloatArray, open: Float, more: DrawScope.() -> Unit = {}) {
    val alpha = now[0]
    if (alpha < .01f) return
    withTransform({
        translate(58f + now[1], 58f + now[2])
        rotate(now[4], Offset(112f, 112f))
        scale(now[3], now[3], Offset(112f, 112f))
    }) {
        drawPath(visorDeep, Color(0xFF121318), alpha)
        drawPath(visorShine, Color(0x0DFFFFFF), alpha)
        clipPath(visor) {
            withTransform({ translate(112f + eyes[0], 113f + eyes[1]); rotate(eyes[2], Offset.Zero) }) {
                for (side in listOf(-21f, 21f)) {
                    drawOval(Brush.radialGradient(listOf(Color(0x66FFECB3), Color.Transparent), Offset(side, 0f), 18f), Offset(side - 18f, -18f), Size(36f, 36f), alpha)
                    drawRoundRect(Color(0xFFFFF6D6), Offset(side - 6f, -10f * open), Size(12f, 20f * open), CornerRadius(6f, 6f * open), alpha = alpha)
                }
            }
        }
        drawPath(faceFront, mid, alpha)
        drawPath(faceLight, light, alpha * .4f)
        drawPath(faceEdge, dark, alpha)
        drawPath(bodyFront, mid, alpha)
        drawPath(bodyLight, light, alpha * .34f)
        drawPath(bodyEdge, dark, alpha)
        more()
    }
}

private fun DrawScope.badge(now: FloatArray, middle: Offset, radius: Float, inside: DrawScope.() -> Unit) {
    if (now[0] < .05f) return
    withTransform({ scale(now[1], now[1], middle) }) {
        drawCircle(Color(0xFF0E0E0E), radius, middle)
        drawCircle(Color(0x47F5EABE), radius, middle, style = Stroke(1.5f))
        inside()
    }
}
