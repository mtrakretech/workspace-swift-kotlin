package com.violakrd.workspace.ui.shell

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Knows whether the page has gone up under its [Header]. */
class HeaderFold(top: Float = 0f) : NestedScrollConnection {
    private var top by mutableFloatStateOf(top)
    val isOver: Boolean get() = top > 6f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        // Something is left over on the way up only when the list stands at its top.
        top = if (available.y > 0.5f) 0f else (top - consumed.y).coerceAtLeast(0f)
        return Offset.Zero
    }

    companion object { val saver = Saver<HeaderFold, Float>({ it.top }, { HeaderFold(it) }) }
}

val LocalHeaderFold = staticCompositionLocalOf<HeaderFold?> { null }

/** How far the content of a page under a [Header] begins below the top of the screen, and [more]. */
@Composable
fun underHeader(more: Dp = 0.dp): Dp = LocalRoom.current.calculateTopPadding() + 68.dp + more

/** The space inside a list that reaches up under the [Header]. */
@Composable
fun roomUnderHeader(side: Dp, top: Dp, bottom: Dp): PaddingValues = PaddingValues(side, underHeader(top), side, bottom)

/** Lets a list that stands below the [Header] reach up to the edge of the screen. Its content begins at [underHeader]. */
@Composable
fun Modifier.reachesUp(): Modifier {
    val more = underHeader()
    return layout { part, limits ->
        val up = more.roundToPx()
        val high = if (limits.maxHeight == Constraints.Infinity) limits else limits.copy(minHeight = if (limits.minHeight == 0) 0 else limits.minHeight + up, maxHeight = limits.maxHeight + up)
        val placed = part.measure(high)
        layout(placed.width, (placed.height - up).coerceAtLeast(0)) { placed.place(0, -up) }
    }
}
