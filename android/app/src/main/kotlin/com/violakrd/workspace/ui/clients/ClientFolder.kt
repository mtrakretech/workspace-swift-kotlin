package com.violakrd.workspace.ui.clients

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.Client
import com.violakrd.workspace.core.ClientSection
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.FolderIcons
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import com.violakrd.workspace.ui.theme.rememberMoves
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** The website's folder and its times: the flap leans further, a sheet comes up, and the labels fly out one after the other. */
internal object FolderMotion {
    const val OUT = 520
    const val BACK = 312
    const val STEP = 45
    val glide = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    val bounce = CubicBezierEasing(0.34f, 1.57f, 0.64f, 1f)

    /** Until the last label is out. */
    fun whole(labels: Int): Long = OUT + maxOf(0, labels - 1) * STEP.toLong()
}

/** Leans something around its lower edge. Above zero the upper edge goes away from the eye, under zero it comes nearer. */
private fun Modifier.lean(distance: Dp, degrees: () -> Float) = drawWithContent {
    val angle = degrees() * PI.toFloat() / 180
    val matrix = Matrix().apply { this[1, 1] = cos(angle); this[1, 3] = -sin(angle) / distance.toPx() }
    withTransform({ translate(size.width / 2, size.height); transform(matrix); translate(-size.width / 2, -size.height) }) { this@drawWithContent.drawContent() }
}

internal val Client.folderColor: Color get() = (if (isActive) colorOf(primaryColor) else null) ?: Color(0xFF303036)

/** One client. A press opens the folder, and [onOpen] is for who holds it to follow. */
@Composable
internal fun ClientFolder(
    client: Client, sections: List<ClientSection>, unread: Int, isOpen: Boolean, modifier: Modifier = Modifier, onLongPress: (() -> Unit)? = null, onSection: (ClientSection) -> Unit, onOpen: () -> Unit,
) {
    val moves = rememberMoves()
    val up by animateFloatAsState(if (isOpen) 1f else 0f, tween(if (!moves) 0 else if (isOpen) FolderMotion.OUT else FolderMotion.BACK, easing = FolderMotion.glide), label = "folder")
    val touch = remember { MutableInteractionSource() }
    val isPressed by touch.collectIsPressedAsState()
    val press by animateFloatAsState(if (isPressed) 0.97f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "press")
    val view = LocalView.current
    val state = listOfNotNull(if (sections.isEmpty()) "Empty" else if (sections.size == 1) "1 folder in use" else "${sections.size} folders in use", if (unread > 0) "$unread unread" else null).joinToString()
    Box(modifier.graphicsLayer { scaleX = press; scaleY = press }) {
        BoxWithConstraints(
            // Every length grows with the folder, which is 136 wide on the website's phone page.
            Modifier.fillMaxWidth().aspectRatio(136 / (14 + 136 * 0.74f))
                .combinedClickable(touch, null, role = Role.Button, onLongClick = onLongPress) { view.tick(); onOpen() }
                .clearAndSetSemantics {
                    contentDescription = client.name; stateDescription = state; role = Role.Button
                    onClick { onOpen(); true }
                    customActions = sections.map { CustomAccessibilityAction(it.title) { onSection(it); true } }
                    if (onLongPress != null) onLongClick("Manage the client") { onLongPress(); true }
                },
        ) {
            val unit = maxWidth / 136
            val high = maxWidth * 0.74f
            val radius = 14 * unit
            val color = client.folderColor
            val front = lerp(color, Color(0xFF202127), 0.55f)
            Box(Modifier.fillMaxSize().lean(600 * unit) { 8f }.drawBehind {
                val round = CornerRadius(radius.toPx())
                val tab = 14 * unit.toPx()
                drawPath(Path().apply {
                    addRoundRect(RoundRect(Rect(0f, tab, size.width, size.height), round))
                    addRoundRect(RoundRect(Rect(0f, 0f, size.width * 0.42f, tab + round.x), round, round, CornerRadius.Zero, CornerRadius.Zero))
                }, color)
            })
            PeekingLogo(client, 40 * unit, Modifier.offset(9 * unit, 19 * unit).graphicsLayer { rotationZ = -5 * up; translationY = 7 * unit.toPx() * up })
            Box(
                Modifier.offset(maxWidth * 0.08f, 14 * unit + high * 0.1f).size(maxWidth * 0.84f, high * 0.5f)
                    .graphicsLayer { alpha = (up * 2.6f).coerceAtMost(1f); translationY = 10 * unit.toPx() * (1 - up) }.clip(RoundedCornerShape(6 * unit)).background(Color(0xFFF5F5F5)),
            )
            val shape = RoundedCornerShape(radius)
            Box(
                Modifier.align(Alignment.BottomCenter).size(maxWidth, high * 0.76f).lean(600 * unit) { -16 - 18 * up }
                    .dropShadow(shape, Shadow(24 * unit, Color.Black.copy(alpha = 0.28f), offset = DpOffset(0.dp, -10 * unit)))
                    .clip(shape).background(Brush.verticalGradient(0f to lerp(front, Color.White, 0.08f), 0.6f to front)),
                Alignment.BottomStart,
            ) {
                Words(
                    client.name, Modifier.fillMaxWidth().padding(start = 16 * unit, end = 16 * unit, bottom = 26 * unit),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = tight(15, 1.35f), lineHeight = tight(19, 1.35f), fontWeight = FontWeight.Medium), color = Color(0xFFF5F5F5), maxLines = 3,
                )
            }
        }
        Unread(unread, Modifier.align(Alignment.TopEnd).padding(2.dp))
        FolderLabels(sections, isOpen, Modifier.align(Alignment.TopCenter).padding(top = 16.dp), onSection)
    }
}

/** The logo behind the flap: whole, at the upper edge of its place so a wide one is not hidden. */
@Composable
private fun PeekingLogo(client: Client, size: Dp, modifier: Modifier) {
    val full = LocalFileAddress.current(client.logoUrl)
    var loaded by remember(full) { mutableStateOf(false) }
    Box(modifier.size(size), Alignment.TopStart) {
        if (!loaded) Words(initials(client.name).take(1), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = Viola.cream, maxLines = 1)
        if (full != null) AsyncImage(full, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Fit, onSuccess = { loaded = true })
    }
}

private class Spot(val x: Float, val y: Float, val turn: Float)

/** Where the website puts them: rows of at most 200, each a little out of line. In dp, from the middle of the folder's upper edge. */
private fun spots(widths: List<Float>): List<Spot> {
    val rows = mutableListOf<MutableList<Int>>()
    fun wide(row: List<Int>) = row.sumOf { widths[it].toDouble() }.toFloat() + 12 * (row.size - 1)
    for (place in widths.indices) if (rows.isNotEmpty() && wide(rows.last()) + 12 + widths[place] <= 200) rows.last() += place else rows += mutableListOf(place)
    val found = arrayOfNulls<Spot>(widths.size)
    rows.forEachIndexed { number, row ->
        var x = -wide(row) / 2
        for (place in row) {
            val chance = sin(place * 12.9898 + 4.1414) * 43758.5453
            val loose = (chance - floor(chance)).toFloat()
            found[place] = Spot(x + widths[place] / 2 + (if (number % 2 == 0) -10 else 10) + (loose - 0.5f) * 6, -26 - number * 52 - loose * 6, 8 * (loose * 2 - 1))
            x += widths[place] + 12
        }
    }
    return found.map { it!! }
}

/** The names of the filled folders, flying out over the folder. Each one opens its part of the client. They take no room. */
@Composable
private fun FolderLabels(sections: List<ClientSection>, isOpen: Boolean, modifier: Modifier, onSection: (ClientSection) -> Unit) {
    val moves = rememberMoves()
    // A list of many clients holds none of them until one opens.
    var isThere by remember { mutableStateOf(false) }
    if (isOpen) isThere = true
    if (!isThere) return
    val out = remember(sections) { sections.map { Animatable(if (moves) 0f else 1f) } }
    LaunchedEffect(isOpen) {
        if (!moves) { isThere = isOpen; return@LaunchedEffect }
        coroutineScope {
            out.forEachIndexed { place, one ->
                launch {
                    if (isOpen) one.animateTo(1f, tween(FolderMotion.OUT, place * FolderMotion.STEP, FolderMotion.bounce))
                    else one.animateTo(0f, tween(FolderMotion.BACK, (out.lastIndex - place) * FolderMotion.STEP / 2, FolderMotion.glide))
                }
            }
        }
        if (!isOpen) isThere = false
    }
    val drift = if (moves && isOpen) rememberInfiniteTransition(label = "drift").animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "drift") else remember { mutableFloatStateOf(0f) }
    Layout({
        for (section in sections) Box(
            Modifier.dropShadow(CircleShape, Shadow(12.dp, Color.Black.copy(alpha = 0.14f), offset = DpOffset(0.dp, 4.dp))).clip(CircleShape).background(Color(0xFFF5F5F5))
                .clickable(enabled = isOpen, role = Role.Button) { onSection(section) }.heightIn(min = 36.dp).padding(horizontal = 14.dp),
            Alignment.Center,
        ) { Text(section.title, style = MaterialTheme.typography.labelLarge.copy(fontSize = tight(13, 1.2f), fontWeight = FontWeight.Medium), color = Color(0xFF18181B), maxLines = 1) }
    }, modifier.clearAndSetSemantics {}) { labels, _ ->
        val made = labels.map { it.measure(Constraints()) }
        val places = spots(made.map { it.width.toDp().value })
        layout(0, 0) {
            made.forEachIndexed { place, one ->
                val spot = places[place]
                one.placeWithLayer(-one.width / 2, 0) {
                    val part = out[place].value
                    alpha = (part * 3).coerceIn(0f, 1f)
                    scaleX = 0.6f + 0.4f * part; scaleY = scaleX
                    rotationZ = spot.turn * part
                    translationX = spot.x * part * density
                    // Three up and down in 3.2 seconds, each label at another moment.
                    translationY = (44 + (spot.y - 44) * part - 1.5f * (1 - cos((drift.value + place * 0.22f) * 2 * PI.toFloat()))) * density
                }
            }
        }
    }
}

private val outline by lazy { PathParser().parsePathString("M18 54C18 42 27 32 40 32H108C117 32 123 36 129 43L140 55C144 60 149 62 156 62H280C293 62 302 71 302 84V188C302 201 293 210 280 210H40C27 210 18 201 18 188Z").toPath() }

val ClientSection.webIcon get() = when (this) {
    ClientSection.Brief -> FolderIcons.Clipboard
    ClientSection.Logos -> FolderIcons.Image
    ClientSection.Fonts -> FolderIcons.Text
    ClientSection.BrandAssets -> FolderIcons.Layers
    ClientSection.VideoOutro -> FolderIcons.Film
    ClientSection.Notes -> FolderIcons.Note
    ClientSection.Links -> Icons.Link
}

/** The outlined folder inside a client, with its coloured icon, and its name under it. Under the finger the outline turns cream. */
@Composable
internal fun Subfolder(section: ClientSection, count: Int, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val isPressed by touch.collectIsPressedAsState()
    val press by animateFloatAsState(if (isPressed) 0.96f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "press")
    val view = LocalView.current
    Column(
        modifier.graphicsLayer { scaleX = press; scaleY = press }.clickable(touch, null, role = Role.Button) { view.tick(); onOpen() }.clearAndSetSemantics {
            contentDescription = "${section.title}, $count"; role = Role.Button; onClick { onOpen(); true }
        },
        Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(320 / 224f).drawBehind {
            scale(size.width / 320, size.height / 224, androidx.compose.ui.geometry.Offset.Zero) {
                drawPath(outline, Color(0xFF191B1F))
                drawPath(outline, if (isPressed) Color(0xFFC4BD9B) else Color(0xFF44464D), style = Stroke(320 / size.width * 0.9.dp.toPx()))
            }
        }, Alignment.TopCenter) {
            val shape = RoundedCornerShape(12.dp)
            Box(
                Modifier.offset(y = maxHeight * 0.54f - 18.dp).size(36.dp).clip(shape).background(section.color.copy(alpha = 0.1f)).border(1.dp, section.color.copy(alpha = 0.25f), shape),
                Alignment.Center,
            ) { Icon(section.webIcon, null, Modifier.size(21.dp), section.color) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(section.title, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            if (count > 0) Text("$count", style = MaterialTheme.typography.bodyMedium, color = Viola.faint)
        }
    }
}
