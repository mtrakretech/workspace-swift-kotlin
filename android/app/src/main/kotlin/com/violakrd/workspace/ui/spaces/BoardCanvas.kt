package com.violakrd.workspace.ui.spaces

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.data.VideoFrame
import com.violakrd.workspace.ui.clients.colorOf
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.*
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class BoardActions(
    val onOpen: (BoardItem) -> Unit = {},
    val onHold: (BoardItem) -> Unit = {},
    val onDrop: (BoardItem, Spot, Spot) -> Unit = { _, _, _ -> },
    val onConnect: (BoardItem, Boolean, BoardItem) -> Unit = { _, _, _ -> },
    /** A line was touched, at this place of the screen in dp. */
    val onWire: (BoardWire, BoardPoint) -> Unit = { _, _ -> },
)

private sealed interface Touched {
    data class Handle(val item: BoardItem, val isRight: Boolean) : Touched
    data class Card(val item: BoardItem, val canDrag: Boolean) : Touched
    data class Line(val wire: BoardWire) : Touched
}

private const val HEADING = 44f

private fun BoardScene.touched(point: BoardPoint, spots: Map<BoardItem, Spot>, wires: List<BoardWire>, zoom: Float): Touched? {
    val near = (22f / zoom).coerceIn(18f, 28f)
    // The last one lies on top.
    for (item in spots.keys.reversed()) {
        val place = place(spots, item)
        for (isRight in listOf(true, false)) if (BoardShape.handle(place, isRight).to(point) <= near) return Touched.Handle(item, isRight)
        val box = box(spots, item)
        // A card is held by its first line, so the board can be moved from everywhere else. From far away that line is too thin.
        if (box.holds(point)) return Touched.Card(item, zoom < 0.6f || point.y <= box.top + HEADING)
    }
    return wires.map { it to BoardShape.distance(BoardShape.wire(place(spots, it.from), place(spots, it.to)), point) }.filter { it.second <= 16f / zoom }.minByOrNull { it.second }?.let { Touched.Line(it.first) }
}

/** The board itself: one finger moves it or a card, two bring it closer, and a round handle pulls a line to another card. It is drawn [above] its own top too, under the bar. */
@Composable
fun BoardCanvas(page: BoardPage, scene: BoardScene, taskPlaces: Map<Int, Spot>, hasGrid: Boolean, isHand: Boolean, actions: BoardActions, modifier: Modifier = Modifier, above: Dp = 0.dp) {
    val spots = remember(page, taskPlaces) { page.spots(taskPlaces) }
    val wires = remember(page) { page.wires() }
    val scope = rememberCoroutineScope()
    val screen = LocalView.current
    val nowSpots by rememberUpdatedState(spots)
    val nowWires by rememberUpdatedState(wires)
    val nowActions by rememberUpdatedState(actions)
    val nowHand by rememberUpdatedState(isHand)
    val canEdit by rememberUpdatedState(page.canEdit)
    val spark = remember { Animatable(0f) }
    LaunchedEffect(scene.joined) {
        if (scene.joined == null) return@LaunchedEffect
        spark.snapTo(0f)
        spark.animateTo(1f, tween(650, easing = LinearEasing))
        screen.tick()
        spark.animateTo(2f, tween(900))
        scene.joined = null
    }

    Box(
        modifier
            .drawWithContent { clipRect(top = -above.toPx()) {
                drawRect(Color(0xFF101012), Offset(0f, -above.toPx()), Size(size.width, size.height + above.toPx()))
                val view = scene.view
                if (view != null) {
                    if (hasGrid) points(view, above.toPx())
                    onBoard(view) { lines(scene, spots, wires, view.zoom, spark.value) }
                }
                this@drawWithContent.drawContent()
                val joined = scene.joined
                if (view != null && joined != null && spark.value > 1f) onBoard(view) {
                    val box = scene.box(spots, joined.to)
                    drawRoundRect((colorOf(joined.color) ?: Viola.cream).copy(alpha = 2f - spark.value), Offset(box.left.dp.toPx(), box.top.dp.toPx()), Size(box.width.dp.toPx(), box.height.dp.toPx()), CornerRadius(16.dp.toPx()), Stroke(3.dp.toPx()))
                }
            } }
            .pointerInput(scene) {
                fun point(at: Offset) = BoardPoint(at.x / density, at.y / density)
                var gliding: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = scene.view ?: return@awaitEachGesture
                    gliding?.cancel()
                    val held = if (nowHand) null else scene.touched(start.toBoard(point(down.position)), nowSpots, nowWires, start.zoom)
                    val speed = VelocityTracker().apply { addPointerInputChange(down) }
                    val latest = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
                    var clock = down.uptimeMillis
                    var moved = false
                    var isLong = false
                    var canBeLong = canEdit && (held is Touched.Card || held is Touched.Line)
                    // Two fingers: the view they began with, the point between them and how far apart they were.
                    var pinch: Triple<BoardView, BoardPoint, Float>? = null
                    val dragged = (held as? Touched.Card)?.takeIf { canEdit && it.canDrag }?.item
                    val from = dragged?.let { scene.held[it] ?: nowSpots[it] }
                    fun letGo() { scene.pulled = null; if (dragged != null && moved) scene.held.remove(dragged) }
                    while (true) {
                        val waits = canBeLong && !moved && pinch == null
                        val event = if (waits) withTimeoutOrNull((latest - clock).coerceAtLeast(1)) { awaitPointerEvent() } else awaitPointerEvent()
                        if (event == null) {
                            canBeLong = false
                            isLong = true
                            screen.tick()
                            if (held is Touched.Card) nowActions.onHold(held.item) else if (held is Touched.Line) nowActions.onWire(held.wire, point(down.position))
                            continue
                        }
                        val fingers = event.changes.filter { it.pressed }
                        event.changes.forEach { it.consume() }
                        if (fingers.isEmpty()) {
                            val end = event.changes.first().position
                            when {
                                isLong || pinch != null -> Unit
                                !moved -> tapped(scene, held, point(end), canEdit, nowActions)
                                held is Touched.Handle && canEdit -> {
                                    val at = scene.view!!.toBoard(point(end))
                                    scene.pulled = null
                                    // As on the website, the room beside a card counts too.
                                    nowSpots.keys.reversed().firstOrNull { it != held.item && scene.box(nowSpots, it).holds(at, 52f) }?.let { nowActions.onConnect(held.item, held.isRight, it) }
                                }
                                dragged != null && from != null -> nowActions.onDrop(dragged, from, scene.held[dragged] ?: from)
                                else -> gliding = scope.glide(scene, speed, density)
                            }
                            break
                        }
                        if (isLong) continue
                        if (fingers.size >= 2) {
                            val a = point(fingers[0].position)
                            val b = point(fingers[1].position)
                            val middle = BoardPoint((a.x + b.x) / 2, (a.y + b.y) / 2)
                            val began = pinch ?: Triple(scene.view!!, middle, a.to(b).coerceAtLeast(1f)).also { letGo(); pinch = it }
                            scene.view = began.first.pinched(began.second, middle, a.to(b) / began.third)
                            continue
                        }
                        // After two fingers the last one does nothing, so the board does not jump.
                        if (pinch != null) continue
                        val finger = fingers.first()
                        clock = finger.uptimeMillis
                        speed.addPointerInputChange(finger)
                        if (!moved && (finger.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                        if (!moved) continue
                        val across = (finger.position.x - down.position.x) / density
                        val along = (finger.position.y - down.position.y) / density
                        when {
                            held is Touched.Handle && canEdit -> scene.pulled = Triple(held.item, held.isRight, start.toBoard(point(finger.position)))
                            dragged != null && from != null -> scene.held[dragged] = Spot((from.x + across / start.zoom).roundToInt(), (from.y + along / start.zoom).roundToInt())
                            else -> scene.view = start.moved(across, along)
                        }
                    }
                }
            },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            val view = scene.view
            alpha = if (view == null) 0f else 1f
            transformOrigin = TransformOrigin(0f, 0f)
            if (view != null) { translationX = view.x.dp.toPx(); translationY = view.y.dp.toPx(); scaleX = view.zoom; scaleY = view.zoom }
        }) {
            for (card in page.ideas) key(card.id) {
                val item = BoardItem(card.id)
                Placed(scene, spots, item, card.shownTitle, page.canEdit, actions) { IdeaCard(card) }
            }
            for ((task, _) in page.taskCards) key("task", task.id) {
                val item = BoardItem(task.id, isTask = true)
                Placed(scene, spots, item, "Task for ${task.clientName}", page.canEdit, actions) { TaskCard(task) }
            }
        }
    }
}

private fun tapped(scene: BoardScene, held: Touched?, at: BoardPoint, canEdit: Boolean, actions: BoardActions) {
    val waiting = scene.waiting
    scene.waiting = null
    val item = when (held) { is Touched.Card -> held.item; is Touched.Handle -> held.item; else -> null }
    when {
        waiting != null && item != null -> if (item != waiting.first) actions.onConnect(waiting.first, waiting.second, item)
        waiting != null -> Unit
        held is Touched.Handle && canEdit -> scene.waiting = held.item to held.isRight
        item != null -> actions.onOpen(item)
        held is Touched.Line && canEdit -> actions.onWire(held.wire, at)
    }
}

/** The board goes on a little after a quick finger, as a list does. */
private fun CoroutineScope.glide(scene: BoardScene, speed: VelocityTracker, density: Float): Job = launch {
    val fast = speed.calculateVelocity()
    if (kotlin.math.hypot(fast.x, fast.y) < 300 * density) return@launch
    val decay = splineBasedDecay<Float>(androidx.compose.ui.unit.Density(density))
    launch { var last = 0f; AnimationState(0f, fast.x).animateDecay(decay) { scene.view = scene.view?.moved((value - last) / density, 0f); last = value } }
    launch { var last = 0f; AnimationState(0f, fast.y).animateDecay(decay) { scene.view = scene.view?.moved(0f, (value - last) / density); last = value } }
}

/** Puts a card where it lies. A move only places it again and never draws or measures it again. */
@Composable
private fun Placed(scene: BoardScene, spots: Map<BoardItem, Spot>, item: BoardItem, words: String, canEdit: Boolean, actions: BoardActions, content: @Composable () -> Unit) {
    DisposableEffect(item) { onDispose { scene.sizes.remove(item) } }
    Box(
        Modifier.layout { measurable, _ ->
            val card = measurable.measure(Constraints.fixedWidth(BoardShape.WIDTH.dp.roundToPx()))
            layout(0, 0) { val at = scene.place(spots, item); card.place(at.x.dp.roundToPx(), at.y.dp.roundToPx()) }
        }.onSizeChanged { scene.sizes[item] = BoardPoint(BoardShape.WIDTH, it.height / (it.width / BoardShape.WIDTH)) }
            .semantics(mergeDescendants = true) {
                contentDescription = words
                onClick("Open") { tapped(scene, Touched.Card(item, false), BoardPoint(0f, 0f), canEdit, actions); true }
                if (canEdit) onLongClick("More") { actions.onHold(item); true }
            },
    ) { content() }
}

// Behind the cards

private fun DrawScope.onBoard(view: BoardView, draw: DrawScope.() -> Unit) {
    val left = view.x.dp.toPx()
    val top = view.y.dp.toPx()
    withTransform({ translate(left, top); scale(view.zoom, view.zoom, Offset.Zero) }) { draw() }
}

private fun DrawScope.points(view: BoardView, above: Float) {
    val step = (36 * view.zoom).coerceIn(18f, 60f).dp.toPx()
    val left = view.x.dp.toPx().mod(step)
    val top = view.y.dp.toPx().mod(step) - kotlin.math.ceil(above / step) * step
    val area = size
    val points = buildList {
        var x = left
        while (x < area.width) {
            var y = top
            while (y < area.height) { add(Offset(x, y)); y += step }
            x += step
        }
    }
    drawPoints(points, PointMode.Points, Color(0xFF35353C), 1.6.dp.toPx(), StrokeCap.Round)
}

private fun DrawScope.curve(wire: List<BoardPoint>): Path {
    val (a, b, c, d) = wire.map { Offset(it.x.dp.toPx(), it.y.dp.toPx()) }
    return Path().apply { moveTo(a.x, a.y); cubicTo(b.x, b.y, c.x, c.y, d.x, d.y) }
}

private fun DrawScope.lines(scene: BoardScene, spots: Map<BoardItem, Spot>, wires: List<BoardWire>, zoom: Float, spark: Float) {
    // Far away the lines stay thick enough to be seen.
    val thick = maxOf(2.dp.toPx(), 1.2.dp.toPx() / zoom)
    for (wire in wires) drawPath(curve(BoardShape.wire(scene.place(spots, wire.from), scene.place(spots, wire.to))), colorOf(wire.color) ?: Color(0xFFA78BFA), style = Stroke(thick, cap = StrokeCap.Round))
    scene.joined?.takeIf { spark <= 1f }?.let { joined ->
        val whole = PathMeasure().apply { setPath(curve(BoardShape.wire(scene.place(spots, joined.from), scene.place(spots, joined.to))), false) }
        val part = Path()
        whole.getSegment((spark - 0.25f).coerceAtLeast(0f) * whole.length, spark * whole.length, part, true)
        drawPath(part, Color.White, style = Stroke(thick * 2.2f, cap = StrokeCap.Round))
    }
    scene.pulled?.let { (item, isRight, finger) ->
        val start = BoardShape.handle(scene.place(spots, item), isRight)
        val out = if (isRight) 90f else -90f
        drawPath(curve(listOf(start, BoardPoint(start.x + out, start.y), BoardPoint(finger.x - out, finger.y), finger)), Viola.cream, style = Stroke(thick * 1.3f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(thick * 5, thick * 4))))
    }
}

// The cards

val CardKind.icon: ImageVector
    get() = when (this) {
        CardKind.Text -> Icons.Letters; CardKind.Note -> Icons.Sticky; CardKind.Comment -> Icons.Message; CardKind.Todo -> Icons.Bullets
        CardKind.Reference -> Icons.Picture; CardKind.Link -> Icons.Link; CardKind.File -> Icons.File; CardKind.Task -> Icons.Calendar
    }

private val CardShape = RoundedCornerShape(16.dp)

@Composable
private fun OnBoard(icon: ImageVector, color: Color, content: @Composable ColumnScope.() -> Unit) = Box {
    Column(Modifier.fillMaxWidth().clip(CardShape).background(Color(0xFF171719)).border(1.dp, Color(0xFF38383C), CardShape), content = content)
    for (x in listOf(-48, 276)) Box(Modifier.offset(x.dp, 49.dp).size(32.dp).background(Color(0xFF26262A), CircleShape).border(1.5.dp, color.copy(alpha = 0.7f), CircleShape), Alignment.Center) {
        Icon(icon, null, Modifier.size(15.dp), Color(0xFFD9D9D9))
    }
}

@Composable
private fun IdeaCard(card: BoardCard) = OnBoard(card.kind.icon, colorOf(card.color) ?: Color(0xFFA78BFA)) {
    Row(Modifier.fillMaxWidth().height(HEADING.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon(card.kind.icon, null, Modifier.size(16.dp), Viola.quiet)
        Words(card.shownTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF303034)))
    Column(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(12.dp), Arrangement.spacedBy(8.dp)) {
        when {
            card.isText -> if (card.words.isBlank()) Text("Nothing written yet", style = MaterialTheme.typography.bodyMedium, color = Viola.faint) else BoardWords(card.words, maxLines = 24)
            else -> {
                val shown = card.assets.filter { it.isPicture || it.isFilm }
                for (pair in shown.take(6).chunked(if (shown.size == 1) 1 else 2)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (asset in pair) AssetPicture(asset, Modifier.weight(1f).aspectRatio(if (shown.size == 1) 1.2f else 1f))
                    if (pair.size == 1 && shown.size > 1) Spacer(Modifier.weight(1f))
                }
                card.fileName?.let { Named(Icons.File, it) }
                for (asset in (card.assets - shown.toSet()).take(6)) Named(if (asset.kind == "file") Icons.File else Icons.Outside, asset.name.removePrefix("https://"))
                val more = (shown.size - 6).coerceAtLeast(0) + (card.assets.size - shown.size - 6).coerceAtLeast(0)
                if (more > 0) Text("and $more more", style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
                if (card.words.isNotBlank()) Named(Icons.Outside, card.words.removePrefix("https://"))
                if (card.assets.isEmpty() && card.fileName == null && card.words.isBlank()) Text("No files or links yet", style = MaterialTheme.typography.bodyMedium, color = Viola.faint)
            }
        }
    }
}

internal val SpaceNode.Asset.media: MediaKind? get() = if (kind == "file") MediaKind.of(name) else null
internal val SpaceNode.Asset.isPicture: Boolean get() = media == MediaKind.Image
internal val SpaceNode.Asset.isFilm: Boolean get() = media == MediaKind.Video

@Composable
internal fun AssetPicture(asset: SpaceNode.Asset, modifier: Modifier) = Box(modifier.clip(RoundedCornerShape(12.dp)).background(Viola.inset), Alignment.Center) {
    val address = LocalFileAddress.current(asset.url)
    Icon(if (asset.isFilm) Icons.Video else Icons.Picture, null, Modifier.size(22.dp), Viola.faint)
    if (address != null) AsyncImage(if (asset.isFilm) VideoFrame(address) else address, asset.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    if (asset.isFilm && address != null) Box(Modifier.size(34.dp).background(Color(0x99000000), CircleShape), Alignment.Center) { Icon(Icons.Play, null, Modifier.size(16.dp), Color.White) }
}

@Composable
private fun Named(icon: ImageVector, words: String) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(15.dp), Viola.cream)
    Words(words, style = MaterialTheme.typography.bodySmall, maxLines = 1)
}

@Composable
private fun TaskCard(task: WorkspaceTask) {
    val color = when (task.workType?.kind) { WorkKind.Design -> Viola.design; WorkKind.Reel -> Viola.reel; else -> Viola.quiet }
    OnBoard(Icons.Calendar, color) {
        Row(Modifier.fillMaxWidth().heightIn(min = 116.dp).padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Logo(task.client?.mainLogoUrl, task.clientName, 44.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Words(task.clientName, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(color, CircleShape))
                    Text(task.workType?.name ?: "Task", style = MaterialTheme.typography.bodySmall, color = Viola.text, maxLines = 1)
                }
                Words(task.user?.name ?: "Unassigned", style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
                (task.scheduledDay ?: task.prepareDay ?: task.productionDay)?.let { Text(it.format(Clock.day), style = MaterialTheme.typography.labelSmall, color = Viola.quiet) }
            }
        }
    }
}

/** Words with bold and italic letters, in both of Viola's fonts. */
@Composable
fun BoardWords(words: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    val arabic = LocalBrand.current.arabic
    Text(remember(words, arabic) { lookOf(BoardText.read(words), arabic) }, modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

private fun lookOf(note: NoteText, arabic: FontFamily): AnnotatedString = buildAnnotatedString {
    append(brandText(note.text, arabic))
    note.marks.indices.filter { note.marks[it] != '0' }.forEach { place ->
        addStyle(SpanStyle(fontWeight = FontWeight.Bold.takeIf { note.hasMark(place, Mark.BOLD) }, fontStyle = FontStyle.Italic.takeIf { note.hasMark(place, Mark.ITALIC) }), place, place + 1)
    }
}
