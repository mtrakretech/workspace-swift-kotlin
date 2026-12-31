package com.violakrd.workspace.ui.assistant

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Cream, gold, honey, bronze and olive that go from left to right over a lower edge which moves like a slow wave. */
internal object GlowNet {
    const val WIDTH = 28
    const val HEIGHT = 56
    /** One round of the colours: the cream of the app, and only its near neighbours. The cream stays longest. */
    private val round = listOf(0.0 to 0xB5A472, .2 to 0xB5A472, .36 to 0xB98F3A, .52 to 0xB87430, .66 to 0x9C5F3C, .8 to 0xA88A4A, .9 to 0x8C8A55, 1.0 to 0xB5A472)
    /** How far down each row of the net lies, and how much colour is left there. */
    private val rows = listOf(0.0 to .95, .19 to .44, .41 to .13, .66 to .0)

    private fun ease(part: Double) = part * part * (3 - 2 * part)

    fun tone(way: Double): Int {
        val place = if (way <= 0) 0.0 else way % 1
        val next = round.indexOfFirst { it.first >= place }.coerceAtLeast(1)
        val (from, a) = round[next - 1]; val (to, b) = round[next]
        val part = ease((place - from) / (to - from))
        fun mix(shift: Int): Int { val low = a shr shift and 255; return (low + ((b shr shift and 255) - low) * part).roundToInt() shl shift }
        return mix(16) or mix(8) or mix(0)
    }

    /** A small picture of the colours after [seconds]. Drawn large, it is as soft as it should be. */
    fun paint(seconds: Double, into: IntArray) {
        for (column in 0 until WIDTH) {
            val x = column / (WIDTH - 1.0)
            val wave = sin(seconds * .85 + x * 4.6) * .08 + sin(seconds * .53 - x * 2.8) * .06
            // The right side follows the left one.
            val tone = tone(seconds / 9 - x * .13)
            for (line in 0 until HEIGHT) {
                val y = line / (HEIGHT - 1.0)
                val next = (1..3).firstOrNull { rows[it].first + wave * it / 3 >= y }
                val light = if (next == null) 0.0 else {
                    val above = rows[next - 1].first + wave * (next - 1) / 3
                    val part = ((y - above) / (rows[next].first + wave * next / 3 - above)).coerceIn(0.0, 1.0)
                    rows[next - 1].second + (rows[next].second - rows[next - 1].second) * ease(part)
                }
                into[line * WIDTH + column] = ((light * 255).roundToInt() shl 24) or tone
            }
        }
    }
}

/** While Viola AI answers, colour pours down from the upper edge: full while it thinks, calmer as soon as there are words to read. */
@Composable
internal fun AnswerGlow(isAnswering: Boolean, isCalm: Boolean, modifier: Modifier = Modifier) {
    val light = remember { Animatable(0f) }
    val open = remember { Animatable(.35f) }
    LaunchedEffect(isAnswering) {
        if (isAnswering) light.animateTo(1f, tween(900)) else { light.animateTo(0f, tween(1_800)); open.snapTo(.35f) }
    }
    LaunchedEffect(isAnswering) { if (isAnswering) open.animateTo(1f, tween(1_300)) }
    // Nothing is drawn once the colour has gone.
    if (light.value == 0f && !isAnswering) return
    val calm by animateFloatAsState(if (isCalm) 1f else 0f, tween(1_400), label = "calm")
    val small = remember { Bitmap.createBitmap(GlowNet.WIDTH, GlowNet.HEIGHT, Bitmap.Config.ARGB_8888) }
    val picture = remember { small.asImageBitmap() }
    val colours = remember { IntArray(GlowNet.WIDTH * GlowNet.HEIGHT) }
    var seconds by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(Unit) {
        // Somebody who turned movement off sees the colours stand still.
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) { seconds = (withFrameNanos { it } - start) / 1e9; delay(24) }
    }
    Canvas(modifier.fillMaxSize()) {
        GlowNet.paint(seconds, colours)
        small.setPixels(colours, 0, GlowNet.WIDTH, 0, 0, GlowNet.WIDTH, GlowNet.HEIGHT)
        val high = size.height * open.value * (1 - .26f * calm)
        drawImage(picture, dstSize = IntSize(size.width.roundToInt(), high.roundToInt()), alpha = light.value * (1 - .38f * calm), filterQuality = FilterQuality.High)
    }
}
