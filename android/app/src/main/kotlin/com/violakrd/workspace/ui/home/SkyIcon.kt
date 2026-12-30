package com.violakrd.workspace.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import com.violakrd.workspace.core.Sky
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/** The website's own weather icons with their movement, drawn on a field of 48 by 48. Only the drawing runs again, never the page. */
@Composable
fun SkyIcon(sky: Sky, size: Dp, daylight: Boolean = true, clock: State<Float?>? = null, drift: Float = 0.8f) = Canvas(Modifier.size(size)) {
    scale(this.size.width / 48f, pivot = Offset.Zero) { sky(sky, daylight, clock?.value, drift) }
}

private fun outline(words: String) = PathParser().parsePathString(words).toPath()
private val cloud = outline("M14 37a9 9 0 0 1-1.2-17.9A12 12 0 0 1 36 17.5 9.8 9.8 0 0 1 35 37Z")
private val moon = outline("M22 8a16.5 16.5 0 1 0 18 22A14 14 0 0 1 22 8Z")
private val bolt = outline("m26 25-7 10.5h5L21.5 45l9-12.5H25l3.5-7.5Z")
private val mist = outline("M10 37h24M16 42.5h22")
private val drop = outline("M0 0l-1.5 5")
private val flake = outline("M0 0v5.2m-2.25-3.9l4.5 2.6m0-2.6l-4.5 2.6")
private val gusts = listOf("M6 19h23a5.5 5.5 0 1 0-5.2-7.3", "M6 27h31a5 5 0 1 1-4.7 6.7", "M6 35h15a4.5 4.5 0 1 1-4.2 6").map(::outline)

private val lightCloud = Brush.verticalGradient(listOf(Color(0xFFF5F9FC), Color(0xFFA9BBCA)), 7f, 37f)
private val darkCloud = Brush.verticalGradient(listOf(Color(0xFFB3C0CE), Color(0xFF65778B)), 7f, 37f)
private val moonlight = Color(0xFFE5EDF7)
private val air = Color(0xFFB8CBD6)

private fun round(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** Without a [time] everything rests in its place. */
private fun DrawScope.sky(sky: Sky, isDay: Boolean, time: Float?, drift: Float) {
    fun part(seconds: Float, ahead: Float = 0f): Float? = time?.let { (it + ahead) / seconds % 1f }
    /** From side to side and back, slower at the ends. */
    fun swing(seconds: Float, ahead: Float = 0f): Float = part(seconds, ahead)?.let { -cos(it * 2 * PI.toFloat()) * drift } ?: 0f

    fun sun(x: Float, y: Float, radius: Float) = translate(x, y) {
        for (ray in 0 until 8) rotate(ray * 45f + (part(24f) ?: 0f) * 360f, Offset.Zero) {
            drawLine(Color(0xFFFFC53D), Offset(0f, -radius - 4), Offset(0f, -radius - 7.6f), 2.6f, StrokeCap.Round)
        }
        drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFDF70), Color(0xFFFFAD1F)), -radius, radius), radius, Offset.Zero)
    }
    /** Rain and snow fall eleven steps and are only seen in between. */
    fun falling(seconds: Float, places: List<Pair<Float, Float>>, what: Path, color: Color, width: Float) {
        for ((x, ahead) in places) {
            val part = part(seconds, ahead)
            translate(x, 34f + (part?.let { -5 + 11 * it } ?: 0f)) { drawPath(what, color, part?.let { minOf(1f, it / 0.25f, (1 - it) / 0.35f) } ?: 1f, round(width)) }
        }
    }
    fun rain(vararg places: Pair<Float, Float>) = falling(1.3f, places.toList(), drop, Color(0xFF58B4FF), 2.6f)

    when (sky) {
        Sky.Clear -> if (isDay) sun(24f, 24f, 10f) else drawPath(moon, moonlight)
        Sky.PartlyCloudy -> {
            if (isDay) sun(18f, 17f, 7.5f) else translate(2f, 0f) { scale(0.62f, Offset.Zero) { drawPath(moon, moonlight) } }
            translate(8.5f + swing(6f), 10f) { scale(0.86f, Offset.Zero) { drawPath(cloud, lightCloud) } }
        }
        Sky.Cloudy -> translate(swing(6f), 0f) { drawPath(cloud, lightCloud) }
        Sky.Fog -> {
            translate(swing(5f), 0f) { drawPath(mist, air, style = round(2.4f)) }
            translate(0f, -5f) { drawPath(cloud, lightCloud) }
        }
        Sky.Drizzle, Sky.Rain -> {
            rain(15f to 0f, 24.5f to 0.5f, 34f to 0.95f)
            translate(0f, -5f) { drawPath(cloud, darkCloud) }
        }
        Sky.Thunder -> {
            rain(14f to 0f, 35f to 0.5f)
            translate(0f, -5f) { drawPath(cloud, darkCloud) }
            // Two short flickers in 3.2 seconds.
            val flash = part(3.2f)?.let { maxOf(0f, 1 - minOf(abs(it - 0.64f), abs(it - 0.72f)) / 0.04f) } ?: 0f
            drawPath(bolt, Color(0xFFFFD34D), 1 - 0.75f * flash)
        }
        Sky.Snow -> {
            falling(2.8f, listOf(15f to 0f, 24.5f to 1.1f, 34f to 2f), flake, Color(0xFFD8F0FF), 1.7f)
            translate(0f, -5f) { drawPath(cloud, lightCloud) }
        }
        Sky.Wind -> gusts.forEachIndexed { place, line -> translate(swing(3f, place.toFloat()), 0f) { drawPath(line, air, style = round(2.8f)) } }
    }
}
