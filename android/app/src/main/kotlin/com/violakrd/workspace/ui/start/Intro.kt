package com.violakrd.workspace.ui.start

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.violakrd.workspace.data.AppGraph
import com.violakrd.workspace.ui.parts.MainButton
import com.violakrd.workspace.ui.parts.QuietButton
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.ViolaFace
import com.violakrd.workspace.ui.theme.rememberMoves
import kotlin.random.Random

private val rows = listOf(
    listOf("Ideas start here.", "Let’s create something bold.", "Made with Viola."),
    listOf("Your next big idea?", "Create. Connect. Inspire.", "A little creative magic."),
)
private val welcomes = listOf("Welcome to Viola Agency", "Meet other creative minds.", "Workspace for creative minds to connect")

/** Ten faces under each other, and six moments of a smile next to each other: where they are in the picture. */
private val faceRows = listOf(25 to 152, 193 to 152, 362 to 158, 536 to 160, 708 to 158, 872 to 170, 1047 to 145, 1200 to 135, 1338 to 137, 1480 to 139)
private val faceColumns = listOf(22, 179, 334, 489)
private const val faceWidth = 150
private val smiles = listOf("12321", "123321", "122321", "1232321", "123321", "1232121", "122321", "12321", "123321", "1232321").map { it.map(Char::digitToInt) }
private val faceColors = listOf(Color(0xFFDCCBAA), Color(0xFFC1CDBB), Color(0xFFD8BEB4), Color(0xFFB6C8CF), Color(0xFFCBC1D4))

/** The moment of the smile at [progress] of one round that lasts [seconds]. Most of the round the face rests. */
internal fun smileAt(face: Int, seconds: Float, progress: Float): Int {
    val smile = smiles[face]
    val step = (0.10f + (face % 4) * 0.012f) / seconds
    val start = 0.25f + (face % 4) * 0.08f
    if (progress < start) return smile[0]
    return smile.getOrElse(1 + ((progress - start) / step).toInt()) { smile[0] }
}

/** The faces come from the website, like the fonts, and stay on the phone afterwards. */
@Composable
fun rememberIntroFaces(graph: AppGraph, wanted: Boolean): ImageBitmap? = produceState<ImageBitmap?>(null, wanted) {
    if (!wanted || value != null) return@produceState
    val address = graph.workspace.http.resolve("/images/intro/happy-sequence.webp")?.toString() ?: return@produceState
    val request = ImageRequest.Builder(graph.context).data(address).size(coil3.size.Size.ORIGINAL).allowHardware(false).build()
    value = graph.pictures.execute(request).image?.toBitmap()?.asImageBitmap()
}.value

/** Conversations that drift by. A new person makes an account here; everybody else only passes through. */
@Composable
fun Intro(returning: Boolean, faces: ImageBitmap?, onContinue: () -> Unit, onSignIn: (() -> Unit)? = null) {
    val moves = rememberMoves()
    Column(Modifier.fillMaxSize().background(Color(0xFF080808)).safeDrawingPadding().verticalScroll(rememberScrollState()), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
        Spacer(Modifier.height(24.dp))
        Column(Modifier.fillMaxWidth().clipToBounds().clearAndSetSemantics {}, Arrangement.spacedBy(12.dp)) {
            for (row in 0..1) Drift(row, moves) { for (place in 0..5) Conversation(rows[row][place % 3], (place + row * 5) % 10, (place + row) % 2 == 1, faces, moves) }
        }
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(ViolaFace, null, Modifier.size(32.dp), Viola.cream)
                Text("Viola Workspace", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
            }
            Spacer(Modifier.height(16.dp))
            if (returning) Text("A workspace for creative minds to connect.", style = MaterialTheme.typography.bodyLarge, color = Color(0xFFAAA99F), textAlign = TextAlign.Center)
            else Welcomes(moves)
            Spacer(Modifier.height(30.dp))
            MainButton(if (returning) "Open Workspace" else "Create account", Modifier.fillMaxWidth(), onClick = onContinue)
            if (onSignIn != null) {
                Spacer(Modifier.height(10.dp))
                QuietButton("I have an account", Modifier.fillMaxWidth(), onClick = onSignIn)
            }
        }
    }
}

/** Two copies behind each other move by exactly one of them, so the seam never shows. */
@Composable
private fun Drift(row: Int, moves: Boolean, content: @Composable RowScope.() -> Unit) {
    var width by remember { mutableIntStateOf(0) }
    val time = rememberInfiniteTransition(label = "drift").animateFloat(0f, 1f, infiniteRepeatable(tween(if (row == 0) 46_000 else 52_000, easing = LinearEasing)), label = "drift")
    val screen = with(androidx.compose.ui.platform.LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    Row(
        Modifier.wrapContentWidth(Alignment.Start, unbounded = true).graphicsLayer {
            val part = if (!moves) 0f else if (row == 0) time.value else 1 - time.value
            translationX = -part * width
        },
    ) {
        repeat(2) { copy ->
            Row(Modifier.widthIn(min = screen).then(if (copy == 0) Modifier.onSizeChanged { width = it.width } else Modifier).padding(end = 26.dp), Arrangement.spacedBy(26.dp), Alignment.CenterVertically, content)
        }
    }
}

private val pointer = GenericShape { size, _ -> moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width * 0.3f, size.height); close() }
private val bubble = Color(0xFF1B1B19)

@Composable
private fun Conversation(words: String, face: Int, isFaceBelow: Boolean, faces: ImageBitmap?, moves: Boolean) {
    val avatar = @Composable { Face(face, faces, moves) }
    Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!isFaceBelow) { avatar(); Spacer(Modifier.height(4.dp)); Box(Modifier.size(21.dp, 13.dp).rotate(180f).clip(pointer).background(bubble)) }
        Text(words, Modifier.clip(RoundedCornerShape(26.dp)).background(bubble).padding(horizontal = 19.dp, vertical = 13.dp), style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), maxLines = 1, softWrap = false)
        if (isFaceBelow) { Box(Modifier.size(21.dp, 13.dp).clip(pointer).background(bubble)); Spacer(Modifier.height(4.dp)); avatar() }
    }
}

@Composable
private fun Face(face: Int, faces: ImageBitmap?, moves: Boolean) {
    val seconds = remember { 2.8f + Random.nextFloat() * 2.4f }
    val delay = remember { Random.nextInt(6_000) }
    val time = rememberInfiniteTransition(label = "smile").animateFloat(
        0f, 1f, infiniteRepeatable(tween((seconds * 1000).toInt(), easing = LinearEasing), initialStartOffset = StartOffset(delay, StartOffsetType.FastForward)), label = "smile",
    )
    val moment by remember(moves) { derivedStateOf { if (moves) smileAt(face, seconds, time.value) else 1 } }
    Box(Modifier.size(56.dp).clip(CircleShape).background(faceColors[face % 5]), Alignment.Center) {
        if (faces == null) Icon(ViolaFace, null, Modifier.size(30.dp), Color(0x66000000))
        else Canvas(Modifier.fillMaxSize(0.76f)) {
            val (top, height) = faceRows[face]
            val scale = minOf(size.width / faceWidth, size.height / height)
            val drawn = Size(faceWidth * scale, height * scale)
            drawImage(
                faces, IntOffset(faceColumns[moment], top), IntSize(faceWidth, height),
                IntOffset(((size.width - drawn.width) / 2).toInt(), ((size.height - drawn.height) / 2).toInt()), IntSize(drawn.width.toInt(), drawn.height.toInt()), filterQuality = FilterQuality.Medium,
            )
        }
    }
}

/** Three greetings after each other, four seconds each. */
@Composable
private fun Welcomes(moves: Boolean) {
    val time = rememberInfiniteTransition(label = "welcome").animateFloat(0f, 1f, infiniteRepeatable(tween(12_000, easing = LinearEasing)), label = "welcome")
    Box(contentAlignment = Alignment.Center) {
        welcomes.forEachIndexed { place, words ->
            Text(
                words, Modifier.graphicsLayer {
                    val own = (time.value - place / 3f + 1f) % 1f
                    alpha = if (!moves) { if (place == 0) 1f else 0f } else when { own < 0.04f -> own / 0.04f; own < 0.29f -> 1f; own < 0.3333f -> 1 - (own - 0.29f) / 0.0433f; else -> 0f }
                }.then(if (place == 0) Modifier else Modifier.clearAndSetSemantics {}),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.Normal), color = Color(0xFFAAA99F), textAlign = TextAlign.Center,
            )
        }
    }
}
