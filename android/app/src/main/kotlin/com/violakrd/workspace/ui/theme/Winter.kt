package com.violakrd.workspace.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import coil3.compose.AsyncImage
import com.violakrd.workspace.ui.parts.LocalFileAddress
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** The website's winter look: a blue night, snow on the cards and a small house. In December and the first week of January. */
val LocalWinter = staticCompositionLocalOf { false }

/** False when the person switched off the phone's animations. */
@Composable
fun rememberMoves(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
}

fun isSnowSeason(day: LocalDate): Boolean = day.monthValue == 12 || day.monthValue == 1 && day.dayOfMonth <= 7

object Winter {
    val text = Color(0xFFE8F6FF)
    val quiet = Color(0xFFBBCEDD)
    val line = Color(0x36BCD9F0)
    val panel = Brush.linearGradient(listOf(Color(0x1FB0CFEB), Color(0x33142332)))
    val inset = Color(0x0DBEDCF5)
    val bar = Color(0xE6111923)
    val selected = Brush.linearGradient(listOf(Color(0xFFEE5363), Color(0xFFB71E39)))
}

/** The page behind everything. */
fun Modifier.night(isWinter: Boolean): Modifier = if (!isWinter) drawBehind { drawRect(Viola.night) } else drawWithCache {
    val sky = Brush.radialGradient(0f to Color(0xFF121A23), 0.65f to Color(0xFF0D1218), 1f to Color(0xFF0F1821), center = Offset(size.width / 2, 0f), radius = size.height)
    onDrawBehind { drawRect(sky) }
}

/** Snow lying on the upper corners of a card. [place] gives neighbours different shares of it. */
fun Modifier.snowCaps(place: Int = 0): Modifier = composed {
    if (!LocalWinter.current) Modifier else Modifier.drawWithCache {
        val (left, right) = when (place % 3) { 0 -> 0.28f to 0.23f; 1 -> 0.22f to 0.31f; else -> 0.34f to 0.18f }
        val wide = (size.width * left).coerceIn(40.dp.toPx(), 120.dp.toPx())
        val small = (size.width * right).coerceIn(36.dp.toPx(), 100.dp.toPx())
        val first = Size(wide, wide / 3.6f)
        val second = Size(small, small / 3.2f)
        val shapes = bank(first) to bank(second)
        onDrawWithContent {
            drawContent()
            translate(-1f, -first.height * 0.28f) { drawPath(shapes.first, snow(first)) }
            translate(size.width - second.width + 1f, -second.height * 0.28f) { scale(-1f, 1f, Offset(second.width / 2, 0f)) { drawPath(shapes.second, snow(second)) } }
        }
    }
}

private fun snow(size: Size) = Brush.linearGradient(
    0.12f to Color(0xFFFAFDFF), 0.38f to Color(0xFFEDF5FF), 0.64f to Color(0xFFC8DBEF), 0.86f to Color(0xFF8EAECB), 1f to Color(0xFF7192B3),
    start = Offset(size.width * 0.45f, 0f), end = Offset(size.width * 0.55f, size.height),
)

/** One bank of snow: high at the corner, thin towards the middle of the card. */
private fun bank(size: Size) = Path().apply {
    fun x(part: Float) = size.width * part / 100
    fun y(part: Float) = size.height * part / 100
    fun curve(x1: Float, y1: Float, x2: Float, y2: Float, toX: Float, toY: Float) = cubicTo(x(x1), y(y1), x(x2), y(y2), x(toX), y(toY))
    moveTo(0f, size.height)
    curve(1f, 63f, 7f, 36f, 17f, 22f)
    curve(25f, 9f, 34f, 7f, 43f, 11f)
    curve(53f, 12f, 57f, 24f, 68f, 25f)
    curve(83f, 24f, 94f, 35f, 100f, 44f)
    curve(93f, 51f, 84f, 58f, 73f, 57f)
    curve(61f, 59f, 59f, 50f, 47f, 53f)
    curve(36f, 53f, 32f, 65f, 23f, 68f)
    curve(11f, 77f, 5f, 88f, 0f, 100f)
    close()
}

private class Flake(random: Random) {
    val isStar = random.nextFloat() < 0.22f
    private val base = 1.5f + random.nextFloat().let { it * it } * 9
    val size = if (isStar) 8 + base * 1.5f else base
    val x = random.nextFloat()
    val alpha = 0.18f + random.nextFloat() * 0.65f
    val seconds = 11 + random.nextFloat() * 18
    val start = random.nextFloat()
    val drift = -35 + random.nextFloat() * 70
    val turn = random.nextFloat() * 60
}

/** Falling snow, and the wintry hills at the bottom. It draws over everything and takes no touches. */
@Composable
fun Snowfall(moves: Boolean, modifier: Modifier = Modifier) {
    val flakes = remember { Random(7).let { random -> List(28) { Flake(random) } } }
    var time by remember { mutableLongStateOf(0L) }
    if (moves) LaunchedEffect(Unit) {
        val began = androidx.compose.runtime.withFrameNanos { it }
        while (true) androidx.compose.runtime.withFrameNanos { time = it - began }
    }
    // Only the drawing reads the time, so a frame of snow composes and measures nothing.
    Canvas(modifier.fillMaxSize().clearAndSetSemantics {}) { for (flake in flakes) fall(flake, time / 1e9f) }
}

private fun DrawScope.fall(flake: Flake, seconds: Float) {
    val way = (flake.start + seconds / flake.seconds) % 1f
    val place = Offset(size.width * flake.x + sin(way * PI).toFloat() * flake.drift.dp.toPx(), way * (size.height + 60.dp.toPx()) - 30.dp.toPx())
    val radius = flake.size.dp.toPx() / 2
    val color = Color(0xFFE3EFFB).copy(alpha = flake.alpha)
    if (!flake.isStar) drawCircle(color, radius, place)
    else for (arm in 0..2) rotate(flake.turn + arm * 60f, place) {
        drawLine(color, place - Offset(0f, radius), place + Offset(0f, radius), 1.2.dp.toPx(), StrokeCap.Round)
        for (end in listOf(-1, 1)) for (side in listOf(-1, 1)) drawLine(color, place + Offset(0f, end * radius * 0.55f), place + Offset(side * radius * 0.3f, end * radius * 0.88f), 1.dp.toPx(), StrokeCap.Round)
    }
}

/** The picture of the hills, the tree and the house. It comes from the website, so it is not in this repository. */
@Composable
fun WinterHills(modifier: Modifier = Modifier) = BoxWithConstraints(modifier.fillMaxWidth(), Alignment.BottomCenter) {
    AsyncImage(LocalFileAddress.current("/seasonal/uploaded-winter-landscape.webp"), null, Modifier.fillMaxWidth().height(min(maxWidth / 3, 144.dp)), alignment = Alignment.BottomCenter, contentScale = ContentScale.Fit)
}
