package com.violakrd.workspace.ui.stories

import com.violakrd.workspace.ui.parts.tight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola

/** The see-through layers of the editor's pages, with a light upper edge. */
internal val Pane: Brush = Brush.linearGradient(0f to Color(0x2EFFFFFF), .45f to Color(0x12FFFFFF), 1f to Color(0x1CFFFFFF))
internal val PaneEdge: Brush = Brush.verticalGradient(0f to Color(0x59FFFFFF), .3f to Color(0x1FFFFFFF), 1f to Color(0x14FFFFFF))
internal val Cream: Brush = Brush.verticalGradient(0f to Color(0xFFFFFBE9), .55f to Viola.cream)
internal val OnCream = Color(0xFF12100E)

internal fun Modifier.pane(shape: Shape): Modifier = clip(shape).background(Pane).border(1.dp, PaneEdge, shape)

/** The ground of the sticker, sound and colour pages. */
internal val PaneGround: Brush = Brush.verticalGradient(0f to Color(0xFF2A2822), .45f to Color(0xFF131312), 1f to Color(0xFF0B0B0B))

/** One of a few, side by side. */
@Composable
internal fun Segments(names: List<String>, chosen: Int, modifier: Modifier = Modifier, onChoose: (Int) -> Unit) {
    val view = LocalView.current
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).pane(RoundedCornerShape(22.dp)).padding(3.dp)) {
        names.forEachIndexed { index, name ->
            Box(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 38.dp).clip(CircleShape).then(if (index == chosen) Modifier.background(Cream) else Modifier).clickable(role = Role.Tab) { view.tick(); onChoose(index) }.semantics { selected = index == chosen },
                Alignment.Center,
            ) { Text(name, style = MaterialTheme.typography.labelLarge.copy(fontSize = tight(15, 1.4f), fontWeight = if (index == chosen) FontWeight.SemiBold else FontWeight.Normal), color = if (index == chosen) OnCream else Color.White, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp)) }
        }
    }
}

/** A row of small round choices that goes on to the side. */
@Composable
internal fun Pills(names: List<String>, chosen: Int, modifier: Modifier = Modifier, height: Dp = 36.dp, onChoose: (Int) -> Unit) {
    val view = LocalView.current
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { index, name ->
            Box(
                Modifier.height(height).then(if (index == chosen) Modifier.clip(CircleShape).background(Cream) else Modifier.pane(CircleShape)).clickable(role = Role.RadioButton) { view.tick(); onChoose(index) }.semantics { selected = index == chosen }.padding(horizontal = 15.dp),
                Alignment.Center,
            ) { Text(name, style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (index == chosen) FontWeight.SemiBold else FontWeight.Normal), color = if (index == chosen) OnCream else Color.White, maxLines = 1) }
        }
    }
}

/** Two large buttons in each row. */
@Composable
internal fun Tiles(tiles: List<Triple<String, ImageVector?, () -> Unit>>, isOn: Boolean = true) {
    val view = LocalView.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in tiles.chunked(2)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
            for ((name, icon, go) in row) Row(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 54.dp).pane(RoundedCornerShape(20.dp)).clickable(enabled = isOn, role = Role.Button) { view.tick(); go() }.padding(horizontal = 15.dp, vertical = 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                if (icon != null) Icon(icon, null, Modifier.size(22.dp), Color.White)
                Text(name, style = MaterialTheme.typography.titleSmall.copy(fontSize = tight(15, 1.4f)), color = Color.White, maxLines = 2)
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
internal fun PaneInput(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, words: String = hint, most: Int = 120, action: ImeAction = ImeAction.Done, onDone: () -> Unit = {}, after: @Composable () -> Unit = {}) =
    LineInput(value, onChange, hint, words, modifier.fillMaxWidth().height(50.dp).pane(RoundedCornerShape(16.dp)), most, action, onDone, after)

/** A line to search with. The button stands in it once there is something to search for. */
@Composable
internal fun FindLine(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, onFind: (() -> Unit)? = null) = Row(
    modifier.height(44.dp).pane(CircleShape).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.Search, null, Modifier.size(18.dp), Color(0xB3FFFFFF))
    Box(Modifier.weight(1f).offset(x = (-6).dp)) {
        LineInput(value, onChange, hint, hint, Modifier.fillMaxSize(), 120, if (onFind == null) ImeAction.Done else ImeAction.Search, { onFind?.invoke() }) {
            if (onFind != null && value.trim().length > 1) GlassButton("Search", height = 34.dp, onClick = onFind)
            else if (value.isNotEmpty()) GlassIcon(Icons.Close, "Clear", size = 16.dp) { onChange("") }
        }
    }
}

/** A thin line with a round knob. */
@Composable
internal fun Level(value: Float, range: ClosedFloatingPointRange<Float>, words: String, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    androidx.compose.foundation.Canvas(
        modifier.height(44.dp).pointerInput(range) {
            val knob = 11.dp.toPx()
            fun at(x: Float) = change(range.start + (range.endInclusive - range.start) * ((x - knob) / (size.width - 2 * knob)).coerceIn(0f, 1f))
            awaitEachGesture {
                val down = awaitFirstDown()
                // A page under it still scrolls: only a movement to the side, or a tap, belongs to the line.
                val first = awaitHorizontalTouchSlopOrCancellation(down.id) { finger, _ -> finger.consume() }
                if (first == null) { if (currentEvent.changes.none { it.pressed || it.isConsumed }) at(down.position.x); return@awaitEachGesture }
                at(first.position.x)
                horizontalDrag(first.id) { it.consume(); at(it.position.x) }
            }
        }.semantics { contentDescription = words; progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range), range); setProgress { change(it.coerceIn(range)); true } },
    ) {
        val knob = 11.dp.toPx(); val share = ((value - range.start) / (range.endInclusive - range.start).coerceAtLeast(.001f)).coerceIn(0f, 1f)
        val here = Offset(knob + (size.width - 2 * knob) * share, center.y)
        drawLine(Color(0x33FFFFFF), Offset(0f, center.y), Offset(size.width, center.y), 4.dp.toPx(), StrokeCap.Round)
        drawLine(Viola.cream, Offset(0f, center.y), here, 4.dp.toPx(), StrokeCap.Round)
        drawCircle(Viola.cream, knob, here)
    }
}

@Composable
internal fun Problem(text: String?) { if (!text.isNullOrEmpty()) Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = Viola.late) }
