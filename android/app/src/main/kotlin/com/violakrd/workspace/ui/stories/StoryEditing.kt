package com.violakrd.workspace.ui.stories

import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.unit.*
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.parts.Portrait
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.*
import kotlin.math.*

// Moving what lies on a story

private const val WORDS = 0

/** What the finger holds, and whether it is over the bin. */
@Stable
internal class StoryHands(val making: StoryMaking) {
    val sizes = mutableMapOf<Int, IntSize>()
    var held: Int? by mutableStateOf(null)
    var isOnBin by mutableStateOf(false)
    var room = Size0
        private set
    fun measured(size: IntSize) { room = size }
    val ratio: Float get() = if (room.height > 0) room.width / room.height.toFloat() else 9f / 16

    /** A sticker can go while a finger or a drawing still asks for it. */
    fun spot(key: Int): Spot = if (key == WORDS) making.at else making.stickers.firstOrNull { it.key == key }?.spot ?: Spot()
    fun put(key: Int, spot: Spot) { if (key == WORDS) making.at = spot else making.stickers.firstOrNull { it.key == key }?.spot = spot }
    fun range(key: Int): ClosedFloatingPointRange<Float> = if (key == WORDS) 10f..99f else StoryLimits.size(making.stickers.firstOrNull { it.key == key }?.look?.type.orEmpty())
    fun remove(key: Int) { if (key == WORDS) { making.caption = ""; making.words = StoryWords(back = making.words.back); making.at = StoryMaking.START } else making.stickers.removeAll { it.key == key } }
    fun toFront(key: Int) { val one = making.stickers.firstOrNull { it.key == key } ?: return; if (making.stickers.lastOrNull() !== one) { making.stickers.remove(one); making.stickers.add(one) } }

    /** The 9 by 16 field in the middle of the room. */
    fun field(): androidx.compose.ui.geometry.Rect {
        val wide = min(room.width.toFloat(), room.height * 9 / 16f); val high = wide * 16 / 9
        return androidx.compose.ui.geometry.Rect(Offset((room.width - wide) / 2, (room.height - high) / 2), androidx.compose.ui.geometry.Size(wide, high))
    }

    /** The topmost thing under a finger. Small ones are caught a little beside them too. */
    fun under(at: Offset, least: Float): Int? {
        val (own, typed) = making.stickers.asReversed().partition { it.picture != null }
        val keys = typed.map { it.key } + (if (making.caption.isNotBlank()) listOf(WORDS) else emptyList()) + own.map { it.key }
        val field = field()
        return keys.firstOrNull { key ->
            val size = sizes[key] ?: return@firstOrNull false
            val spot = spot(key)
            val away = at - Offset(field.left + field.width * spot.x / 100, field.top + field.height * spot.y / 100)
            val turn = -spot.turn * PI / 180
            val across = away.x * cos(turn) - away.y * sin(turn); val down = away.x * sin(turn) + away.y * cos(turn)
            abs(across) <= max(size.width / 2f, least) && abs(down) <= max(size.height / 2f, least)
        }
    }

    private companion object { val Size0 = IntSize.Zero }
}

/** Where a thing goes when two or one fingers went from one place to another. Pure, so it can be tested. */
internal fun moved(from: Spot, by: Offset, field: androidx.compose.ui.geometry.Size, grown: Float, turned: Float, range: ClosedFloatingPointRange<Float>): Spot {
    var x = from.x + by.x / field.width * 100
    val y = from.y + by.y / field.height * 100
    if (abs(x - 50) < 1.5f) x = 50f
    var turn = from.turn + turned
    if (abs((((turn + 45) % 90) + 90) % 90 - 45) < 4) turn = round(turn / 90) * 90
    return Spot(x.coerceIn(2f, 98f), y.coerceIn(3f, 97f), (from.size * grown).coerceIn(range), turn)
}

/** One finger moves, two size and turn, wherever the second one lands. The picture below is moved the same way when nothing else is held. */
internal suspend fun PointerInputScope.moveThings(hands: StoryHands, hasPicture: () -> Boolean, onTap: (Int?) -> Unit, onTick: () -> Unit) = awaitEachGesture {
    val making = hands.making
    val down = awaitFirstDown()
    val key = hands.under(down.position, 22.dp.toPx())
    val field = hands.field()
    var fingers = listOf(down.id)
    var start = if (key != null) hands.spot(key) else Spot()
    var startView = making.view
    var from = down.position; var gap = 0f; var angle = 0f
    var moved = false
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.filter { it.pressed }
        if (pressed.isEmpty()) break
        val now = pressed.take(2)
        val middle = now.fold(Offset.Zero) { sum, one -> sum + one.position } / now.size.toFloat()
        val across = if (now.size > 1) now[1].position - now[0].position else Offset.Zero
        if (now.map { it.id } != fingers) {
            if (now.size > 1) moved = true
            fingers = now.map { it.id }; start = if (key != null) hands.spot(key) else start; startView = making.view
            from = middle; gap = across.getDistance(); angle = atan2(across.y, across.x)
            continue
        }
        if (!moved && (middle - from).getDistance() < 6.dp.toPx()) continue
        // One finger moves a picture only when it is larger than the screen.
        if (key == null && (!hasPicture() || !moved && startView.zoom == 1f)) { if (now.size == 1) moved = moved || (middle - from).getDistance() > 12.dp.toPx(); continue }
        moved = true
        event.changes.forEach { it.consume() }
        val grown = if (gap > 0) across.getDistance() / gap else 1f
        if (key == null) {
            fun share(at: Offset) = Offset(at.x / size.width - .5f, at.y / size.height - .5f)
            val a = share(from); val b = share(middle)
            making.view = startView.follow(startView.zoom * grown, a.x, a.y, b.x, b.y).bound(making.ratio, hands.ratio)
            continue
        }
        hands.held = key
        val turned = if (gap > 0) ((atan2(across.y, across.x) - angle) * 180 / PI).toFloat() else 0f
        val before = hands.spot(key)
        val next = moved(start, middle - from, field.size, grown, turned, hands.range(key))
        if (next.x == 50f && abs(before.x - 50) >= .1f) onTick()
        val onBin = now.size == 1 && middle.y > size.height - 170.dp.toPx() && abs(middle.x - size.width / 2f) < 60.dp.toPx()
        if (onBin != hands.isOnBin) { hands.isOnBin = onBin; onTick() }
        hands.put(key, next)
    }
    val wasOnBin = hands.isOnBin
    hands.held = null; hands.isOnBin = false
    when {
        key == null && moved -> if (hasPicture()) making.view = making.view.rest(making.ratio, hands.ratio)
        !moved -> onTap(key)
        wasOnBin -> hands.remove(key!!)
        else -> hands.toFront(key!!)
    }
}

/** Follows the spot without composing again. */
private fun Modifier.liveSpot(spot: () -> Spot): Modifier = layout { item, limits ->
    val placed = item.measure(Constraints())
    layout(limits.maxWidth, limits.maxHeight) { val at = spot(); placed.place((limits.maxWidth * at.x / 100 - placed.width / 2f).roundToInt(), (limits.maxHeight * at.y / 100 - placed.height / 2f).roundToInt()) }
}

/** Words and stickers while a story is made. [onTap] is also what a screen reader's double tap does. */
@Composable
internal fun StoryFieldScope.LiveThings(hands: StoryHands, hidesWords: Boolean, onTap: (Int) -> Unit) {
    val making = hands.making
    val moves = com.violakrd.workspace.ui.theme.rememberMoves() && LocalStoryMoves.current
    fun Modifier.live(key: Int, words: String) = liveSpot { hands.spot(key) }
        .graphicsLayer { rotationZ = hands.spot(key).turn; if (hands.held == key && hands.isOnBin) { alpha = .5f; scaleX = .5f; scaleY = .5f } }
        .onSizeChanged { hands.sizes[key] = it }
        .semantics(mergeDescendants = true) {
            contentDescription = words
            onClick { onTap(key); true }
            customActions = listOf(CustomAccessibilityAction("Remove") { hands.remove(key); true })
        }
    // Only a new size is laid out again; where something lies is read when it is placed.
    @Composable fun Lies(one: Placed) = key(one.key) {
        val size by remember(one) { derivedStateOf { one.spot.size } }
        val born = remember(one) { Animatable(if (hands.sizes.containsKey(one.key) || !moves) 1f else .3f) }
        LaunchedEffect(one) { born.animateTo(1f, spring(.5f, 420f)) }
        val look = one.look; val picture = one.picture
        Box(Modifier.live(one.key, if (picture != null) look.text else "${look.type} sticker: ${look.text}")) {
            Box(Modifier.graphicsLayer { scaleX = born.value; scaleY = born.value }) { if (picture != null) Image(picture, null, Modifier.size(em(size))) else StickerLook(look, em(size)) }
        }
    }
    for (one in making.stickers) if (one.picture != null) Lies(one)
    if (!hidesWords && making.caption.isNotBlank()) {
        // From where it was typed to where it stands.
        val glide = remember { Animatable(if (hands.sizes.containsKey(WORDS)) 1f else 0f) }
        LaunchedEffect(Unit) { glide.animateTo(1f, tween(260)) }
        val size by remember { derivedStateOf { making.at.size.roundToInt() } }
        Box(Modifier.graphicsLayer { translationY = (40 - making.at.y) / 100 * this.size.height * (1 - glide.value) }) {
            Box(Modifier.live(WORDS, "Edit text: ${making.caption}")) {
                WordsLook(making.caption.trim(), making.words.copy(size = size), making.tags, Modifier.graphicsLayer { val fine = making.at.size / size; scaleX = fine; scaleY = fine })
            }
        }
    }
    if (making.lines.isNotEmpty()) DrawnLines(making.lines, fill)
    for (one in making.stickers) if (one.picture == null) Lies(one)
}

@Composable
internal fun Bin(isOver: Boolean, modifier: Modifier) {
    val size by androidx.compose.animation.core.animateFloatAsState(if (isOver) 1.25f else 1f, tween(150), label = "bin")
    Box(modifier.graphicsLayer { scaleX = size; scaleY = size }.size(52.dp).clip(CircleShape).background(if (isOver) Color(0xFFED4956) else Color(0x99000000)).border(2.dp, Color.White, CircleShape), Alignment.Center) { Icon(Icons.Trash, null, Modifier.size(24.dp), Color.White) }
}

// Tools of the pens and letters

/** A thin upright slider at the left edge. */
@Composable
internal fun SideSlider(value: Float, range: ClosedFloatingPointRange<Float>, words: String, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    Canvas(
        modifier.size(44.dp, 200.dp).pointerInput(range) {
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                fun at(y: Float) = change(range.start + (range.endInclusive - range.start) * (1 - (y / size.height).coerceIn(0f, 1f)))
                at(down.position.y)
                drag(down.id) { it.consume(); at(it.position.y) }
            }
        }.semantics { contentDescription = words; progressBarRangeInfo = ProgressBarRangeInfo(value, range); setProgress { change(it.coerceIn(range)); true } },
    ) {
        val share = (value - range.start) / (range.endInclusive - range.start); val middle = size.width / 2
        val line = Path().apply { moveTo(middle - 7.dp.toPx(), 0f); lineTo(middle + 7.dp.toPx(), 0f); lineTo(middle + 1.5.dp.toPx(), size.height); lineTo(middle - 1.5.dp.toPx(), size.height); close() }
        drawPath(line, Color(0x80FFFFFF))
        drawCircle(Color.White, 11.dp.toPx(), Offset(middle, size.height * (1 - share)))
    }
}

@Composable
internal fun Inks(chosen: String, onChoose: (String) -> Unit) {
    val view = LocalView.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(1.dp)) {
        for (ink in StoryWords.inks) Box(
            Modifier.size(38.dp, 44.dp).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.RadioButton) { view.tick(); onChoose(ink) }
                .semantics { contentDescription = "Colour $ink"; selected = ink == chosen }, Alignment.Center,
        ) { Box(Modifier.size(if (ink == chosen) 34.dp else 28.dp).clip(CircleShape).background(hex(ink)).border(2.dp, Color.White, CircleShape)) }
    }
}

@Composable
internal fun DoneButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    Box(modifier.height(44.dp).widthIn(min = 58.dp).clickable(role = Role.Button) { view.tick(); onClick() }.padding(horizontal = 10.dp), Alignment.Center) { Text("Done", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, shadow = StoryGlass.shadow), color = Color.White) }
}

/** Drawing with a finger. The lines are points, so they stay sharp on every screen. */
@Composable
internal fun BoxScope.DrawingPad(lines: List<StoryExtras.Line>, onLines: (List<StoryExtras.Line>) -> Unit, onDone: () -> Unit) {
    var color by remember { mutableStateOf(StoryWords.inks[0]) }
    var width by remember { mutableFloatStateOf(14f) }
    val isFull = remember(lines) { StoryLimits.isFull(lines) }
    val points = remember { mutableStateListOf<Float>() }
    val now by rememberUpdatedState(lines); val change by rememberUpdatedState(onLines); val full by rememberUpdatedState(isFull)
    Box(
        Modifier.matchParentSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                if (full) return@awaitEachGesture
                val wide = min(size.width.toFloat(), size.height * 9 / 16f); val high = wide * 16 / 9
                val left = (size.width - wide) / 2; val top = (size.height - high) / 2
                fun add(at: Offset) {
                    val x = ((at.x - left) / wide * 1000).coerceIn(-100f, 1100f); val y = ((at.y - top) / high * 1778).coerceIn(-100f, 1900f)
                    if (points.size < 4000 && (points.isEmpty() || hypot(x - points[points.size - 2], y - points[points.size - 1]) >= 3)) { points.add(x); points.add(y) }
                }
                points.clear(); add(down.position)
                drag(down.id) { change -> change.historical.forEach { add(it.position) }; add(change.position); change.consume() }
                change(now + StoryExtras.Line(color, width, StoryPen.thin(points.toList())))
                points.clear()
            }
        }.semantics { contentDescription = "Drawing" },
    ) { StoryField(Modifier.fillMaxSize()) { Canvas(fill) { if (points.size > 1) drawLine(penPath(points), hex(color), width) } } }
    Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(8.dp), Arrangement.SpaceBetween) {
        GlassIcon(Icons.Undo, "Undo", isOn = lines.isNotEmpty()) { onLines(lines.dropLast(1)) }
        DoneButton(onClick = onDone)
    }
    SideSlider(width, 4f..60f, "Line thickness", Modifier.align(Alignment.CenterStart).padding(start = 6.dp)) { width = it }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        if (isFull) Notice("The drawing is full. Undo a line to draw more.")
        Inks(color) { color = it }
    }
}

@Composable
internal fun Notice(text: String, modifier: Modifier = Modifier, isProblem: Boolean = false) = Text(
    text, modifier.semantics { liveRegion = LiveRegionMode.Polite }.clip(RoundedCornerShape(18.dp)).background(Color(0xF027272A)).padding(16.dp, 10.dp),
    style = MaterialTheme.typography.bodyMedium, color = if (isProblem) Color(0xFFFFB4B4) else Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
)

/** Typing on the story: the letters look at once as they will. */
@Composable
internal fun BoxScope.WordsEditor(making: StoryMaking, hands: StoryHands, people: List<StoryMember>, onDone: () -> Unit) {
    var field by remember { mutableStateOf(TextFieldValue(making.caption, TextRange(making.caption.length))) }
    val focus = remember { FocusRequester() }
    val view = LocalView.current
    val words = making.words
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(making.caption, people) { if (people.isNotEmpty()) making.tags = StoryNames.tags(making.caption, people) }
    fun set(next: TextFieldValue) { if (next.text.length > StoryLimits.CAPTION) return; field = next; making.caption = next.text }
    val query = StoryNames.query(field.text.take(field.selection.start))
    val offered = if (query == null || people.any { query == "${it.name} " }) emptyList() else StoryNames.match(people, query).take(12)
    // As wide as on the story, also when the keyboard takes half of the height.
    val whole = with(LocalDensity.current) { min(hands.room.width.toFloat(), hands.room.height * 9 / 16f).toDp() }
    Column(Modifier.matchParentSize().background(Color(0x99000000)).statusBarsPadding().imePadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(58.dp))
            Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                GlassIcon(listOf(Icons.AlignCenter, Icons.AlignLeft, Icons.AlignRight)[words.align], "Alignment") { making.words = words.copy(align = (words.align + 1) % 3) }
                Box(
                    Modifier.size(44.dp).clickable(role = Role.Button) { view.tick(); making.words = words.copy(fill = (words.fill + 1) % 3) }.semantics { contentDescription = listOf("Text background: none", "Text background: filled", "Text background: dark")[words.fill.coerceIn(0, 2)] },
                    Alignment.Center,
                ) {
                    val shape = RoundedCornerShape(7.dp)
                    Box(Modifier.size(28.dp).clip(shape).background(listOf(Color.Transparent, Color.White, Color(0x99000000))[words.fill.coerceIn(0, 2)]).then(if (words.fill == 2) Modifier else Modifier.border(2.dp, Color.White, shape)), Alignment.Center) {
                        Text("A", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = if (words.fill == 1) Color.Black else Color.White)
                    }
                }
                if (making.kind == StoryKind.Text) Box(
                    Modifier.size(44.dp).clickable(role = Role.Button) { view.tick(); making.words = words.copy(back = (words.back + 1) % StoryWords.backs.size) }.semantics { contentDescription = "Change background" }, Alignment.Center,
                ) { Box(Modifier.size(28.dp).clip(CircleShape).background(storyGround(StoryWords.backs[words.back].split(','))).border(2.dp, Color.White, CircleShape)) }
            }
            DoneButton(onClick = onDone)
        }
        Box(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) { detectTapGestures { onDone() } }, Alignment.Center) {
            CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(LocalDensity.current.density, 1f)) { with(StoryFieldScope(if (whole > 0.dp) whole else 360.dp, this)) {
                val density = LocalDensity.current
                // While typing the letters are never larger than what leaves room for a word or two.
                val em = with(density) { em(making.at.size.coerceIn(12f, 80f)).toSp() }
                val style = wordsStyle(words, em)
                val ink = Ink(words)
                val arabic = LocalBrand.current.arabic
                var lines by remember { mutableStateOf<TextLayoutResult?>(null) }
                Box(fill, Alignment.Center) {
                    BasicTextField(
                        field, ::set, Modifier.widthIn(min = 40.dp, max = width * .88f).focusRequester(focus).semantics { contentDescription = "Story text" }, textStyle = style,
                        cursorBrush = SolidColor(if (words.fill == 1) ink.text else hex(words.color)), onTextLayout = { lines = it },
                        visualTransformation = { TransformedText(taggedText(it.text, making.tags, arabic), OffsetMapping.Identity) },
                        decorationBox = { inner ->
                            Box(Modifier.drawBehind { if (field.text.isNotEmpty()) drawFill(lines, ink.back, em.toPx()) }, Alignment.Center) {
                                if (field.text.isEmpty()) Text("Type something…", style = style.copy(color = Color(0xB3FFFFFF), shadow = null), maxLines = 1, softWrap = false, modifier = Modifier.wrapContentWidth(unbounded = true))
                                inner()
                            }
                        },
                    )
                }
            } }
            SideSlider(making.at.size.coerceIn(12f, 80f), 12f..80f, "Text size", Modifier.align(Alignment.CenterStart).padding(start = 6.dp)) { making.at = making.at.copy(size = it) }
        }
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp)) {
            if (offered.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp)) {
                for (person in offered) Column(
                    Modifier.width(68.dp).clickable(role = Role.Button) {
                        val caret = field.selection.start; val start = caret - query!!.length
                        val written = field.text.take(start) + person.name + " "
                        view.tick(); set(TextFieldValue(written + field.text.drop(caret), TextRange(written.length)))
                    }, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
                ) { Portrait(person.avatar, person.name, 44.dp); Words(person.name, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
            } else {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(9.dp)) {
                    StoryWords.fonts.forEachIndexed { index, name ->
                        val isOn = words.font == index
                        Box(
                            Modifier.height(36.dp).clip(CircleShape).background(if (isOn) Color.White else Color(0x66000000)).border(1.dp, Color(0x66FFFFFF), CircleShape)
                                .clickable(role = Role.RadioButton) { view.tick(); making.words = words.copy(font = index) }.semantics { selected = isOn }.padding(horizontal = 14.dp),
                            Alignment.Center,
                        ) { Text(name, style = wordsStyle(StoryWords(font = index, fill = 0), 14.sp).copy(shadow = null), color = if (isOn) Color.Black else Color.White, maxLines = 1) }
                    }
                }
                Inks(words.color) { making.words = words.copy(color = it) }
            }
        }
    }
}
