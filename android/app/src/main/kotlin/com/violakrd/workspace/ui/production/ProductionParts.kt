package com.violakrd.workspace.ui.production

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.Video
import com.violakrd.workspace.core.VideoStep
import com.violakrd.workspace.ui.parts.LocalFileAddress
import com.violakrd.workspace.ui.parts.initials
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words

/** The four steps as the website draws them, each with a colour of its own. */
internal val VideoStep.color: Color get() = when (this) {
    VideoStep.Named -> Color(0xFFE62C3D)
    VideoStep.Registered -> Color(0xFFA855F7)
    VideoStep.Edited -> Color(0xFF3B82F6)
    VideoStep.Posted -> Color(0xFF22C55E)
}

/** The word under a finished step: all but the first are mixed with white. */
internal val VideoStep.wordColor: Color get() = when (this) {
    VideoStep.Named -> color
    VideoStep.Registered -> Color(0xFFCFA2FB)
    VideoStep.Edited -> Color(0xFF93BAFA)
    VideoStep.Posted -> Color(0xFF85DFA6)
}

internal val VideoStep.title: String get() = if (this == VideoStep.Named) "Xam" else name

/** A client's whole logo in a place that is wider than it is high. The name stands beside it, so it is not read twice. */
@Composable
internal fun WideLogo(address: String?, name: String, width: Dp, height: Dp) {
    val full = LocalFileAddress.current(address)
    var loaded by remember(full) { mutableStateOf(false) }
    Box(Modifier.size(width, height).clearAndSetSemantics {}, Alignment.CenterStart) {
        if (!loaded) Words(initials(name), color = Viola.cream, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp), maxLines = 1)
        if (full != null) AsyncImage(full, null, Modifier.fillMaxSize(), alignment = Alignment.CenterStart, contentScale = ContentScale.Fit, onSuccess = { loaded = true })
    }
}

/** The colours of what waits: red for the editor, blue for the post. */
internal class QueueTone(val from: Color, val to: Color, val line: Color, val cardLine: Color, val badge: Color)
internal val RedQueue = QueueTone(Color(0x6B7F1D1D), Color(0x4D44121C), Color(0x3DF87171), Color(0x29F87171), Color(0xFFE60026))
internal val BlueQueue = QueueTone(Color(0x6B1D417F), Color(0x4D122544), Color(0x4D60A5FA), Color(0x2960A5FA), Color(0xFF2563EB))

/** One line of a panel that is as long as its list. Each line draws its own piece of it, so only what is seen is made. */
internal fun Modifier.panelPiece(tone: QueueTone, place: Int, count: Int): Modifier = drawBehind {
    val round = CornerRadius(24.dp.toPx())
    val above = if (place == 0) 0f else round.y * 2
    val below = if (place == count - 1) 0f else round.y * 2
    val fill = Brush.verticalGradient(listOf(lerp(tone.from, tone.to, place / count.toFloat()), lerp(tone.from, tone.to, (place + 1) / count.toFloat())))
    clipRect {
        drawRoundRect(fill, Offset(0f, -above), Size(size.width, size.height + above + below), round)
        val half = 0.5.dp.toPx()
        drawRoundRect(tone.line, Offset(half, half - above), Size(size.width - 2 * half, size.height + above + below - 2 * half), round, Stroke(2 * half))
    }
}

/** Four small bars in the colours of the steps: named, day known, edited, posted. */
@Composable
fun Steps(video: Video, modifier: Modifier = Modifier) {
    val done = VideoStep.entries.count(video::has)
    Row(modifier.fillMaxWidth().semantics { contentDescription = "$done of 4 steps done" }, Arrangement.spacedBy(4.dp)) {
        for (step in VideoStep.entries) Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (video.has(step)) step.color else Color(0x24FFFFFF)))
    }
}
