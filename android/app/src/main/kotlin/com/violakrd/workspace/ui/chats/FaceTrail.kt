package com.violakrd.workspace.ui.chats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot

/** Remembers under which message each small face stands and where on the screen, so it can glide on from there. */
internal class FaceTrail {
    private class Place(val message: String, val at: Offset, var leftAt: Long? = null)
    private val places = mutableMapOf<Int, Place>()

    /** Null when it stood nowhere on the screen a moment ago, or comes back under the same message after a scroll. */
    fun from(person: Int, message: String, now: Long): Offset? = places[person]?.takeIf { it.message != message && now - (it.leftAt ?: now) < 400 }?.at
    fun stands(person: Int, message: String, place: Offset) { places[person] = Place(message, place) }
    fun left(person: Int, message: String, now: Long) { places[person]?.let { if (it.message == message) it.leftAt = now } }
}

/** The face starts where it stood before and glides to its new place. One that is new here only appears. */
@Composable
internal fun Modifier.glides(person: Int, message: String, trail: FaceTrail): Modifier {
    val from = remember(message) { trail.from(person, message, now()) }
    val way = remember(message) { Animatable(0f) }
    LaunchedEffect(message) { way.animateTo(1f, spring(.86f, 170f)) }
    DisposableEffect(message) { onDispose { trail.left(person, message, now()) } }
    return layout { face, room ->
        val drawn = face.measure(room)
        layout(drawn.width, drawn.height) {
            val here = coordinates?.takeIf { it.isAttached }?.positionInRoot()
            if (here != null) trail.stands(person, message, here)
            drawn.placeWithLayer(0, 0) {
                if (from != null && here != null) {
                    translationX = (from.x - here.x) * (1 - way.value)
                    translationY = (from.y - here.y) * (1 - way.value)
                } else alpha = way.value.coerceIn(0f, 1f)
            }
        }
    }
}
private fun now() = System.nanoTime() / 1_000_000
