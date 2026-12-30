package com.violakrd.workspace.ui.stories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp

/** Where everybody's circle stands on Home, and below its own number, less than 0, each story in the archive. A story grows out of it and goes back into it. */
internal object StoryCircles {
    private val places = HashMap<Int, LayoutCoordinates>()

    fun put(person: Int, place: LayoutCoordinates) { places[person] = place }
    fun forget(person: Int, place: LayoutCoordinates?) { if (places[person] === place) places -= person }

    fun of(watch: StoryWatch): Rect? = if (watch.isArchive) watch.story?.let { of(-it.id) } else watch.owner?.let { of(it.id) }

    /** Nothing when it was moved off the screen. */
    fun of(person: Int): Rect? = places[person]?.takeIf { it.isAttached }?.let { place ->
        val whole = Rect(place.positionInRoot(), place.size.toSize()); val seen = place.boundsInRoot()
        whole.takeIf { it.width > 0 && seen.width > it.width * .6f && seen.height > it.height * .6f }
    }
}

@Composable
internal fun Modifier.storyCircle(person: Int?): Modifier {
    if (person == null) return this
    val last = remember(person) { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(person) { onDispose { StoryCircles.forget(person, last[0]) } }
    return onGloballyPositioned { last[0] = it; StoryCircles.put(person, it) }
}

/** The part of a story that is seen on its way: a circle at 0, the whole page at 1. */
internal class CircleToPage(private val share: Float, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val high = lerp(minOf(size.width, size.height), size.height, share); val wide = lerp(minOf(size.width, size.height), size.width, share)
        val round = lerp(minOf(size.width, size.height) / 2, corner, share)
        return Outline.Rounded(RoundRect(Rect(Offset((size.width - wide) / 2, (size.height - high) / 2), Size(wide, high)), androidx.compose.ui.geometry.CornerRadius(round)))
    }
}
