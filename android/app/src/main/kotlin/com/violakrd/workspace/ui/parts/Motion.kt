package com.violakrd.workspace.ui.parts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.violakrd.workspace.ui.theme.rememberMoves

/** The website's curve for what comes onto a page. */
val Glide: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** Starts fast and settles, as the website's numbers do. */
val Settle: Easing = Easing { 1 - (1 - it) * (1 - it) * (1 - it) }

/** Comes up into its place as on the website, 65 ms after the one before it. Once: whoever comes back finds it there. */
@Composable
fun Modifier.arriving(place: Int, step: Int = 65): Modifier {
    val moves = rememberMoves()
    var isHere by rememberSaveable { mutableStateOf(!moves) }
    val part = remember { Animatable(if (isHere) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!isHere) part.animateTo(1f, tween(320, place.coerceAtMost(12) * step, Glide))
        isHere = true
    }
    return graphicsLayer {
        val now = part.value
        alpha = now.coerceIn(0f, 1f)
        translationY = (1 - now) * 12.dp.toPx()
        scaleX = 0.97f + 0.03f * now
        scaleY = scaleX
    }
}

/** A number that runs up to its value the first time, and from the old to the new one when it changes. */
@Composable
fun counting(value: Int, first: Int = 1100, change: Int = 900, wait: Int = 400): Int {
    val moves = rememberMoves()
    // What was shown last, so that coming back or turning the phone does not count again.
    var known by rememberSaveable { mutableIntStateOf(-1) }
    val shown = remember { Animatable(if (moves) known.coerceAtLeast(0).toFloat() else value.toFloat()) }
    LaunchedEffect(value) {
        val isFirst = known < 0
        known = value
        if (moves) shown.animateTo(value.toFloat(), tween(if (isFirst) first else change, if (isFirst) wait else 0, Settle)) else shown.snapTo(value.toFloat())
    }
    return Math.round(shown.value)
}

/**
 * Seconds since what repeats itself began to move, or nothing while it rests: out of sight, behind another app, or without animations.
 * One clock for all of it, 30 steps a second as on the website. The modifier belongs to what holds the moving parts.
 */
@Composable
fun rememberClock(): Pair<State<Float?>, Modifier> {
    val moves = rememberMoves()
    val time = remember { mutableStateOf<Float?>(null) }
    var isSeen by remember { mutableStateOf(false) }
    val phase by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val runs = moves && isSeen && phase.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(runs) {
        if (!runs) return@LaunchedEffect
        var last = -1L
        while (true) withInfiniteAnimationFrameMillis { now ->
            if (last < 0) last = now
            // A frame that comes a hair early still counts, or a 60 Hz screen would drop to 20 steps.
            else if (now - last >= 30) { time.value = (time.value ?: 0f) + (now - last).coerceAtMost(100) / 1000f; last = now }
        }
    }
    return time to Modifier.onVisibilityChanged(minFractionVisible = 0.02f) { isSeen = it }
}

/** How long a whole chart draws itself, in seconds. */
const val ChartTime = 1.2f

/** How far one part of a chart is at a time: each draws for 0.9 seconds and begins a moment after the one before it. */
fun chartPart(time: Float, place: Int, set: Int = 0): Float {
    val share = ((time - minOf(place * 0.035f + set * 0.065f, 0.3f)) / 0.9f).coerceIn(0f, 1f)
    return if (share < 0.5f) 4 * share * share * share else 1 - (2 - 2 * share).let { it * it * it } / 2
}

/** Runs from 0 to [seconds] when the part comes on screen, again when it comes back, and again when its numbers change. */
@Composable
fun rememberArrival(key: Any?, seconds: Float = ChartTime, once: Boolean = false): Pair<State<Float>, Modifier> {
    val moves = rememberMoves()
    val time = remember { Animatable(if (moves) 0f else seconds) }
    var isSeen by remember { mutableStateOf(false) }
    LaunchedEffect(isSeen, key) {
        if (!moves || once && time.value > 0f) time.snapTo(seconds)
        else if (!isSeen) time.snapTo(0f)
        else { time.snapTo(0f); time.animateTo(seconds, tween((seconds * 1000).toInt(), easing = LinearEasing)) }
    }
    return time.asState() to Modifier.onVisibilityChanged(minFractionVisible = 0.15f) { isSeen = it || once && isSeen }
}
