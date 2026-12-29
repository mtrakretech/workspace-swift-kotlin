package com.violakrd.workspace.ui.stories

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.LocalBrand
import com.violakrd.workspace.ui.theme.brandText
import com.violakrd.workspace.ui.theme.rememberMoves
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Whether what lies on a story moves. It stands still in small pictures, on the turning side and when a story is saved. */
internal val LocalStoryMoves = staticCompositionLocalOf { true }

internal fun hex(value: String): Color = value.removePrefix("#").toLongOrNull(16)?.takeIf { value.length == 7 }?.let { Color(0xFF000000 or it) } ?: Color.White

/** The slanted colours behind a story of words, the same 145 degrees as on the website. */
internal fun storyGround(colors: List<String>): Brush = object : ShaderBrush() {
    private val both = colors.map(::hex).let { if (it.size > 1) it else it + it }
    override fun createShader(size: Size): Shader {
        val angle = 145 * PI / 180
        val x = sin(angle).toFloat(); val y = -cos(angle).toFloat()
        val reach = (kotlin.math.abs(size.width * x) + kotlin.math.abs(size.height * y)) / 2
        val middle = Offset(size.width / 2, size.height / 2)
        return LinearGradientShader(middle - Offset(x, y) * reach, middle + Offset(x, y) * reach, both)
    }
}

/** The 9 by 16 field in the middle of the screen. Everything on a story is measured by its width, so every phone shows the same. */
@Composable
internal fun StoryField(modifier: Modifier = Modifier, content: @Composable StoryFieldScope.() -> Unit) = BoxWithConstraints(modifier, Alignment.Center) {
    val width = min(maxWidth, maxHeight * 9 / 16)
    val density = LocalDensity.current
    Box(Modifier.requiredSize(width, width * 16 / 9)) {
        // The phone's text size must not change where words end on a picture.
        CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) { StoryFieldScope(width, this).content() }
    }
}

internal class StoryFieldScope(val width: Dp, private val box: BoxScope) {
    /** One em of something of this size: quarters of a percent of the width. */
    fun em(size: Float): Dp = width * (size / 400f)
    val fill: Modifier get() = with(box) { Modifier.matchParentSize() }
}

/** Puts something with its middle on a spot, in percent of the field. */
internal fun Modifier.spot(x: Float, y: Float): Modifier = layout { item, limits ->
    val placed = item.measure(Constraints())
    layout(limits.maxWidth, limits.maxHeight) { placed.place((limits.maxWidth * x / 100 - placed.width / 2f).toInt(), (limits.maxHeight * y / 100 - placed.height / 2f).toInt()) }
}

/** All that lies on a picture, from below to above: words, drawing, stickers. */
@Composable
internal fun StoryFieldScope.StoryLayers(caption: String?, words: StoryWords?, extras: StoryExtras?, answering: Answering? = null, onPlace: ((StoryExtras.Sticker) -> Unit)? = null) {
    if (words != null && !caption.isNullOrBlank()) PlacedWords(caption, words, extras?.tags.orEmpty())
    if (!extras?.lines.isNullOrEmpty()) DrawnLines(extras.lines, fill)
    for (sticker in extras?.stickers.orEmpty()) Box(Modifier.spot(sticker.x, sticker.y).graphicsLayer { rotationZ = sticker.turn }) { StickerLook(sticker, em(sticker.size), answering, onPlace) }
}

// Words

private fun isBright(color: Color) = color.red * .299f + color.green * .587f + color.blue * .114f > 150 / 255f

internal class Ink(words: StoryWords) {
    private val color = hex(words.color)
    val back: Color = when (words.fill) { 1 -> color; 2 -> Color(0xA6000000); else -> Color.Transparent }
    val text: Color = if (words.fill == 1) (if (isBright(color)) Color.Black else Color.White) else color
    val glow: Color? = color.takeIf { words.font == 5 }
}

@Composable
internal fun wordsStyle(words: StoryWords, em: TextUnit): TextStyle {
    val brand = LocalBrand.current
    val (family, weight) = when (words.font) {
        0 -> brand.latin to 600; 1 -> brand.latin to 900; 2 -> brand.latin to 300; 3 -> FontFamily.Monospace to 700; 4 -> FontFamily.Serif to 400; else -> brand.latin to 500
    }
    val ink = Ink(words)
    val size = with(LocalDensity.current) { em.toPx() }
    return TextStyle(
        color = ink.text, fontSize = em, lineHeight = em * 1.42f, fontFamily = family, fontWeight = FontWeight(weight), fontStyle = if (words.font == 4) FontStyle.Italic else FontStyle.Normal,
        textAlign = when (words.align) { 1 -> TextAlign.Left; 2 -> TextAlign.Right; else -> TextAlign.Center }, textDirection = TextDirection.Content,
        shadow = when { ink.glow != null -> Shadow(ink.glow, blurRadius = size * .5f); words.fill > 0 -> null; else -> Shadow(Color(0x66000000), Offset(0f, size * .03f), size * .12f) },
        platformStyle = PlatformTextStyle(includeFontPadding = false), lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
}

/** The names of tagged people are underlined. */
internal fun taggedText(text: String, tags: List<StoryExtras.Tag>, arabic: FontFamily): AnnotatedString {
    val plain = brandText(text, arabic)
    val names = StoryNames.places(text, tags)
    if (names.isEmpty()) return plain
    return AnnotatedString.Builder(plain).apply { for (name in names) addStyle(SpanStyle(textDecoration = TextDecoration.Underline), name.first, name.last + 1) }.toAnnotatedString()
}

/** The fill hugs every line, and the lines grow into one shape. */
internal fun DrawScope.drawFill(lines: TextLayoutResult?, back: Color, em: Float, at: Offset = Offset.Zero) {
    if (lines == null || back.alpha == 0f) return
    val shape = Path()
    for (line in 0 until lines.lineCount) {
        val left = lines.getLineLeft(line); val right = lines.getLineRight(line)
        if (right - left < 1f) continue
        val middle = (lines.getLineTop(line) + lines.getLineBottom(line)) / 2
        val one = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(at.x + left - em * .2f, at.y + middle - em * .79f, at.x + right + em * .2f, at.y + middle + em * .79f, CornerRadius(em * .4f))) }
        shape.op(shape, one, PathOperation.Union)
    }
    drawPath(shape, back)
}

@Composable
internal fun StoryFieldScope.WordsLook(text: String, words: StoryWords, tags: List<StoryExtras.Tag>, modifier: Modifier = Modifier) {
    val arabic = LocalBrand.current.arabic
    val size = with(LocalDensity.current) { em(words.size.toFloat()).toSp() }
    val written = remember(text, tags, arabic) { taggedText(text, tags, arabic) }
    var lines by remember { mutableStateOf<TextLayoutResult?>(null) }
    val ink = remember(words) { Ink(words) }
    val style = wordsStyle(words, size)
    androidx.compose.foundation.text.BasicText(
        written, modifier.widthIn(max = width * .88f).drawBehind {
            drawFill(lines, ink.back, size.toPx())
            // The wide light around a neon tube.
            if (ink.glow != null) lines?.let { drawText(it, shadow = Shadow(ink.glow, blurRadius = size.toPx() * .9f)) }
        }, style, onTextLayout = { lines = it },
    )
}

@Composable
private fun StoryFieldScope.PlacedWords(text: String, words: StoryWords, tags: List<StoryExtras.Tag>) =
    WordsLook(text, words, tags, Modifier.spot(words.x.toFloat(), words.y.toFloat()).graphicsLayer { rotationZ = words.turn.toFloat() })

// Drawing

internal fun penPath(points: List<Float>): Path = Path().apply {
    if (points.size < 2) return@apply
    moveTo(points[0], points[1])
    if (points.size < 4) { lineTo(points[0] + .1f, points[1]); return@apply }
    for (at in 2 until points.size - 2 step 2) quadraticTo(points[at], points[at + 1], (points[at] + points[at + 2]) / 2, (points[at + 1] + points[at + 3]) / 2)
    lineTo(points[points.size - 2], points[points.size - 1])
}

internal fun DrawScope.drawLine(path: Path, color: Color, width: Float) =
    scale(size.width / 1000, size.height / 1778, Offset.Zero) { drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)) }

@Composable
internal fun DrawnLines(lines: List<StoryExtras.Line>, modifier: Modifier) {
    val paths = remember(lines) { lines.map { Triple(penPath(it.points), hex(it.color), it.width) } }
    Canvas(modifier) { for ((path, color, width) in paths) drawLine(path, color, width) }
}

// Stickers

/** The player's answers. While a story is made its stickers are only pictures. */
internal class Answering(val story: Story, val onVote: (String, Int) -> Unit, val onAsk: (StoryExtras.Sticker) -> Unit)

/** Where a moving thing is at a moment: its size, its turn and how far it went, in em. [wide] and [high] press and stretch it. */
internal class Motion(val scale: Float = 1f, val turn: Float = 0f, val down: Float = 0f, val across: Float = 0f, val wide: Float = 1f, val high: Float = 1f)

private fun between(part: Float, vararg steps: Pair<Float, Float>): Float {
    val next = steps.indexOfFirst { it.first >= part }.takeIf { it > 0 } ?: return steps.first().second
    val (from, a) = steps[next - 1]; val (to, b) = steps[next]
    val way = (part - from) / (to - from)
    return a + (b - a) * (way * way * (3 - 2 * way))
}

/** The website's six movements by name, with more life in them, in milliseconds since they began. */
internal fun motion(move: String?, time: Long): Motion {
    fun part(length: Int) = (time % length) / length.toFloat()
    fun wave(length: Int, shift: Float = 0f) = sin((part(length) + shift) * 2 * PI.toFloat())
    return when (move) {
        // Two beats and a rest, like a heart.
        "beat" -> part(1300).let { now -> Motion(scale = between(now, 0f to 1f, .12f to 1.22f, .24f to 1.02f, .36f to 1.14f, .52f to 1f, 1f to 1f), turn = between(now, 0f to 0f, .12f to -3f, .36f to 3f, .52f to 0f, 1f to 0f)) }
        // A ball: high, then pressed flat where it lands.
        "bounce" -> part(950).let { now ->
            val flight = ((now - .14f) / .86f).coerceAtLeast(0f); val pressed = if (now < .14f) sin(now / .14f * PI.toFloat()) else 0f
            val rises = 4 * flight * (1 - flight)
            Motion(down = .14f - .62f * rises + .08f * pressed, wide = 1 + .14f * pressed - .04f * rises, high = 1 - .2f * pressed + .05f * rises)
        }
        // Once around with a little too much, then it rests.
        "spin" -> part(2600).let { now -> Motion(turn = between(now, 0f to 0f, .08f to -14f, .46f to 378f, .56f to 354f, .64f to 360f, 1f to 360f), scale = between(now, 0f to 1f, .08f to .94f, .28f to 1.12f, .56f to 1f, 1f to 1f)) }
        // It rings out.
        "shake" -> part(1500).let { now -> val left = (1 - now / .55f).coerceAtLeast(0f); val swing = sin(now * 2 * PI.toFloat() * 9) * left; Motion(turn = 11 * swing, across = .1f * swing, scale = 1 + .08f * left * (now / .06f).coerceAtMost(1f)) }
        // Along a lying eight, as on water.
        "float" -> Motion(turn = 4 * wave(4200, .1f), down = -.16f * wave(2100), across = .2f * wave(4200))
        "swing" -> Motion(turn = 11 * wave(2000), across = .04f * wave(2000))
        else -> Motion()
    }
}

@Composable
internal fun Moving(move: String?, em: Dp, content: @Composable () -> Unit) {
    val moves = LocalStoryMoves.current && rememberMoves() && move != null
    val time = remember { mutableLongStateOf(0) }
    if (moves) LaunchedEffect(move) { val start = withInfiniteAnimationFrameMillis { it }; while (true) withInfiniteAnimationFrameMillis { time.longValue = it - start } }
    Box(Modifier.graphicsLayer {
        if (!moves) return@graphicsLayer
        val now = motion(move, time.longValue)
        transformOrigin = when (move) { "swing" -> TransformOrigin(.5f, 0f); "bounce" -> TransformOrigin(.5f, 1f); else -> TransformOrigin.Center }
        scaleX = now.scale * now.wide; scaleY = now.scale * now.high; rotationZ = now.turn; translationX = now.across * em.toPx(); translationY = now.down * em.toPx()
    }) { content() }
}

private val badgeColors = listOf(
    0xFFFDE047 to 0xFF111111, 0xFFED4956 to 0xFFFFFFFF, 0xFF111111 to 0xFFFDE047, 0xFFFFFFFF to 0xFF111111,
    0xFFDC2626 to 0xFFFEF08A, 0xFF4F46E5 to 0xFFFFFFFF, 0xFFF9A8D4 to 0xFF500724, 0xFF34D399 to 0xFF052E16,
).map { Color(it.first) to Color(it.second) }

/** Text whose size is a share of its sticker. */
@Composable
private fun Letter(text: String, em: Dp, size: Float = 1f, color: Color = Color(0xFF111111), weight: Int = 700, line: Float = 1.15f, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center, maxLines: Int = Int.MAX_VALUE, spacing: Float = 0f, shadow: Shadow? = null) {
    val brand = LocalBrand.current
    val letter = with(LocalDensity.current) { (em * size).toSp() }
    androidx.compose.foundation.text.BasicText(
        remember(text, brand) { brandText(text, brand.arabic) }, modifier,
        TextStyle(
            color = color, fontSize = letter, lineHeight = letter * line, fontFamily = brand.latin, fontWeight = FontWeight(weight), textAlign = align, letterSpacing = letter * spacing, shadow = shadow,
            textDirection = TextDirection.Content, platformStyle = PlatformTextStyle(includeFontPadding = false), lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        ), overflow = TextOverflow.Ellipsis, maxLines = maxLines,
    )
}

@Composable
internal fun StickerLook(sticker: StoryExtras.Sticker, em: Dp, answering: Answering? = null, onPlace: ((StoryExtras.Sticker) -> Unit)? = null) {
    fun round(size: Float) = RoundedCornerShape(em * size)
    val dark = Color(0xFF111111)
    when (sticker.type) {
        "emoji" -> Moving(sticker.move, em) { Letter(sticker.text, em, maxLines = 1) }
        "badge" -> Moving(sticker.move, em) {
            val (back, ink) = badgeColors[sticker.look.coerceIn(badgeColors.indices)]
            Letter(sticker.text, em, color = ink, weight = 900, spacing = .03f, maxLines = 1, modifier = Modifier.clip(round(.4f)).background(back).padding(horizontal = em * .7f, vertical = em * .34f))
        }
        "time" -> Letter(sticker.text, em, color = Color.White, weight = 800, spacing = .02f, maxLines = 1, shadow = with(LocalDensity.current) { Shadow(Color(0x99000000), Offset(0f, em.toPx() * .03f), em.toPx() * .14f) })
        "mention" -> Row(Modifier.clip(round(.45f)).background(Color.White).padding(horizontal = em * .75f, vertical = em * .4f)) {
            Letter("@", em, color = Color(0xFFFD8D32)); Spacer(Modifier.width(em * .08f)); Letter(sticker.text, em, color = Color(0xFFD10869), maxLines = 1, modifier = Modifier.widthIn(max = em * 14))
        }
        "place", "link" -> {
            val isLink = sticker.type == "link"
            Row(
                Modifier.clip(round(.5f)).background(Color.White)
                    .then(if (onPlace == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = if (isLink) "Open the link" else "Show it on the map") { onPlace(sticker) })
                    .padding(horizontal = em * .75f, vertical = em * .42f),
                Arrangement.spacedBy(em * .3f), Alignment.CenterVertically,
            ) {
                Icon(if (isLink) Icons.Link else Icons.Pin, null, Modifier.size(em), if (isLink) dark else Color(0xFFED4956))
                Letter(sticker.text, em, maxLines = 1, modifier = Modifier.widthIn(max = em * 14))
            }
        }
        "date" -> {
            val day = remember(sticker.text) { try { LocalDate.parse(sticker.text) } catch (_: DateTimeParseException) { LocalDate.now(WorkspaceZone) } }
            fun part(form: String) = day.format(DateTimeFormatter.ofPattern(form, Locale.ENGLISH))
            Column(Modifier.width(em * 5.4f).clip(round(.6f)).background(Color.White), horizontalAlignment = Alignment.CenterHorizontally) {
                Letter(part("MMMM"), em, .72f, Color.White, modifier = Modifier.fillMaxWidth().background(Color(0xFFED4956)).padding(vertical = em * .25f))
                Letter(part("d"), em, 2.4f)
                Letter(part("EEEE"), em, .66f, Color(0xFF52525B), 400, modifier = Modifier.padding(bottom = em * .36f))
            }
        }
        "weather" -> Row(Modifier.clip(round(.7f)).background(Color(0xFF0B3A67)).padding(horizontal = em * .75f, vertical = em * .4f), Arrangement.spacedBy(em * .4f), Alignment.CenterVertically) {
            Moving("float", em * 1.5f) { Letter(sticker.icon.orEmpty(), em, 1.5f) }
            Letter("${sticker.temp ?: 0}°", em, 1.5f, Color.White)
            Column { Letter(sticker.text, em, .6f, Color.White, align = TextAlign.Start); Letter("Apple Weather", em, .42f, Color(0xFFCBD5E1), 400, align = TextAlign.Start) }
        }
        "countdown" -> Countdown(sticker, em, ::round)
        "poll" -> Column(Modifier.width(em * 13).clip(round(.9f)).background(Color.White).padding(em * .75f), Arrangement.spacedBy(em * .45f), Alignment.CenterHorizontally) {
            if (sticker.text.isNotBlank()) Letter(sticker.text, em)
            val given = answering?.story?.choice(sticker.id)
            sticker.options.forEachIndexed { index, option ->
                val chosen = given == index
                Choice(option, em, round(.6f), if (chosen) Color(0xFF5B3DF5) else Color(0xFFECECF0), if (chosen) Color.White else dark, 700, if (given != null && !chosen) .55f else 1f,
                    answering?.takeIf { sticker.id != null }?.let { { if (given == null) it.onVote(sticker.id!!, index) } })
            }
        }
        "question" -> Column(Modifier.width(em * 13).clip(round(.9f)).background(Color.White).padding(em * .75f), Arrangement.spacedBy(em * .45f), Alignment.CenterHorizontally) {
            Letter(sticker.text, em)
            val sent = answering?.story?.hasAnswered(sticker.id) == true
            Choice(if (sent) "Answer sent ✓" else "Type something…", em, round(.6f), Color(0xFFECECF0), Color(0xFF6B6B73), 400, 1f, answering?.takeIf { sticker.id != null && !sent }?.let { { it.onAsk(sticker) } })
        }
    }
}

@Composable
private fun Choice(text: String, em: Dp, shape: Shape, back: Color, ink: Color, weight: Int, alpha: Float, onClick: (() -> Unit)?) = Box(
    Modifier.fillMaxWidth().heightIn(min = em * 2.3f).graphicsLayer { this.alpha = alpha }.clip(shape).background(back).then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)).padding(horizontal = em * .6f, vertical = em * .5f),
    Alignment.Center,
) { Letter(text, em, color = ink, weight = weight, line = 1.3f) }

@Composable
private fun Countdown(sticker: StoryExtras.Sticker, em: Dp, round: (Float) -> Shape) {
    val until = remember(sticker.until) { parseWorkspaceTime(sticker.until) ?: Instant.EPOCH }
    var now by remember { mutableStateOf(Instant.now()) }
    val left = floor((until.toEpochMilli() - now.toEpochMilli()) / 1000.0).toLong().coerceAtLeast(0)
    if (LocalStoryMoves.current && left > 0) LaunchedEffect(until) { while (true) { delay(1000 - System.currentTimeMillis() % 1000); now = Instant.now() } }
    Column(Modifier.width(em * 14.8f).clip(round(.9f)).background(Color.White).padding(horizontal = em * .9f, vertical = em * .8f), Arrangement.spacedBy(em * .55f), Alignment.CenterHorizontally) {
        if (sticker.text.isNotBlank()) Letter(sticker.text, em)
        if (left == 0L) Letter("It’s time!", em, 1.4f)
        else Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(em * .4f)) {
            for ((value, name) in listOf(left / 86400 to "days", left / 3600 % 24 to "hours", left / 60 % 60 to "min", left % 60 to "sec"))
                Column(Modifier.weight(1f).clip(round(.45f)).background(Color(0xFF111111)).padding(vertical = em * .35f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Letter("%02d".format(Locale.ROOT, value), em, 1.35f, Color.White); Letter(name, em, .6f, Color(0xFFD4D4D8), 400)
                }
        }
    }
}

/** A story of the old kind has its words at the bottom of the picture, or large in the middle of its colours. */
@Composable
internal fun StoryFieldScope.PlainCaption(story: Story, bottom: Dp) {
    val text = story.caption?.takeIf { story.words == null && it.isNotBlank() } ?: return
    val isText = story.kind == StoryKind.Text
    val brand = LocalBrand.current
    Box(fill.padding(start = if (isText) 28.dp else 20.dp, end = if (isText) 28.dp else 20.dp, bottom = if (isText) 0.dp else bottom), if (isText) Alignment.Center else Alignment.BottomCenter) {
        androidx.compose.foundation.text.BasicText(
            remember(text, brand) { brandText(text, brand.arabic) }, maxLines = if (isText) 16 else 8, overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = Color.White, fontSize = if (isText) 26.sp else 15.sp, lineHeight = if (isText) 36.sp else 23.sp, fontWeight = if (isText) FontWeight.Bold else FontWeight.Normal, fontFamily = brand.latin, textAlign = TextAlign.Center,
                textDirection = TextDirection.Content, shadow = Shadow(Color.Black, Offset(0f, 2f), 8f),
            ),
        )
    }
}

/** A story as it was, small. */
@Composable
internal fun SmallStory(story: Story, poster: Any?, modifier: Modifier = Modifier) = CompositionLocalProvider(LocalStoryMoves provides false) {
    Box(modifier.background(if (story.kind == StoryKind.Text) storyGround(story.back) else SolidColor(Color(0xFF18181B)))) {
        if (story.kind != StoryKind.Text && poster != null) coil3.compose.AsyncImage(poster, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        StoryField(Modifier.fillMaxSize()) {
            StoryLayers(story.caption, story.words, story.extras)
            val text = story.caption?.takeIf { story.words == null && it.isNotBlank() }
            if (text != null) Box(fill.padding(width * .06f, width * if (story.kind == StoryKind.Text) .06f else .2f), if (story.kind == StoryKind.Text) Alignment.Center else Alignment.BottomCenter) {
                Letter(text, width * if (story.kind == StoryKind.Text) .09f else .07f, color = Color.White, weight = if (story.kind == StoryKind.Text) 700 else 400, line = 1.4f, maxLines = 6)
            }
        }
    }
}
