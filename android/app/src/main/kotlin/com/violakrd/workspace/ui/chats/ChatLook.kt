package com.violakrd.workspace.ui.chats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.readsFromRight
import com.violakrd.workspace.ui.parts.LocalBehind
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import com.violakrd.workspace.ui.theme.brandLetters
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import kotlin.math.abs
import kotlin.math.pow
import kotlinx.coroutines.delay
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** The one look of all chat screens, as on the iPhone: black that ends in the app's cream, and cards in shades of it. */
object ChatLook {
    /** Words beside the main ones, and those that matter least. */
    val soft = Color(0xB8FFFFFF)
    val faint = Color(0x80FFFFFF)
    /** The cards, from deep to light. */
    val cards = listOf(Color(0xFF3F3826), Color(0xFF564C34), Color(0xFF6D6144), Color(0xFF807251))
    /** Down the steps and up again, so that neighbours always differ. */
    fun card(place: Int): Color { val step = place.mod(6); return cards[if (step < 4) step else 6 - step] }
    /** Messages are cards too: one's own a clear step lighter. */
    val own = listOf(Color(0xFF766A4A), Color(0xFF6D6144), Color(0xFF62583D))
    val other = cards[0]
    /** Under the first letters of a name. */
    val face = Color(0xFF29241A)
    val dusk = Color(0xFF0E0E0D)
    val sheet = Color(0xFF1C1912)
    /** A button that lies on glass: glass on glass turns grey. */
    val onGlass = Color(0x1FFFFFFF)
    /** All round buttons are this big, and all cards but the large ones this round. */
    val key = 44.dp
    val round = 28.dp
    val names = listOf(Color(0xFFE98A9F), Color(0xFF6FC7C0), Color(0xFFE6B455), Color(0xFF8FB4F5), Color(0xFFB99AF0), Color(0xFF8CCB7E), Color(0xFFF09A6B))
    fun name(person: Int): Color = names[abs(person % names.size)]

    /** Black that ends in cream. Where messages reach far down, the cream begins only under the last of them. */
    val high = Brush.verticalGradient(0f to Color.Black, .2f to Color(0xFF0E0E0D), .52f to Color(0xFF1C1912), .76f to Color(0xFF373021), .93f to Color(0xFF7D7049), 1f to Color(0xFFD2C28F))
    val low = Brush.verticalGradient(*(listOf(0f to Color(0xFF0B0B0A)) + (0..24).map { step -> val way = step / 24f; .6f + .4f * way to lerp(Color(0xFF12110E), Color(0xFF7A6E4B), way.pow(4.6f)) }).toTypedArray())
    val sheetGround = Brush.verticalGradient(listOf(Color(0xFF14120E), Color(0xFF29241A)))
}

/** The chats' letters in any size, in the fonts of the app. */
@Composable
internal fun letters(size: Number, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyLarge.copy(fontSize = size.toFloat().sp, lineHeight = (size.toFloat() * 1.3f).sp, fontWeight = weight)

private val tintedGlass = HazeBlurStyle {
    blurRadius(18.dp)
    noiseFactor(0f)
    backgroundColor(Color(0xFF14120E))
    colorEffects(listOf(HazeColorEffect.tint(Color(0x9E2A2416))))
    // Android 11 and older cannot blur what is behind.
    fallbackColorEffect(HazeColorEffect.tint(Color(0xF52A2416)))
}
private val rim = Brush.verticalGradient(listOf(Color(0x3DFFFFFF), Color(0x14FFFFFF)))

/** Glass of the chats: what is said passes behind it and shines through. */
@Composable
internal fun Modifier.chatGlass(shape: Shape, behind: HazeState? = LocalBehind.current, hasRim: Boolean = true): Modifier =
    (if (behind == null) clip(shape).background(Color(0xF52A2416)) else clip(shape).hazeBlur(HazeInput.Sources(behind), tintedGlass)).then(if (hasRim) Modifier.border(1.dp, rim, shape) else Modifier)

/** Glass with only the page behind it: a light film is enough. */
internal fun Modifier.clearGlass(shape: Shape): Modifier = clip(shape).background(Color(0x21FFFFFF)).border(1.dp, rim, shape)

internal enum class Glassy { Tinted, Clear, OnGlass, Main }

@Composable
internal fun GlassCircle(icon: ImageVector, words: String, modifier: Modifier = Modifier, look: Glassy = Glassy.Tinted, size: Dp = ChatLook.key, enabled: Boolean = true, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        modifier.size(size).then(
            when (look) {
                Glassy.Tinted -> Modifier.chatGlass(CircleShape)
                Glassy.Clear -> Modifier.clearGlass(CircleShape)
                Glassy.OnGlass -> Modifier.clip(CircleShape).background(ChatLook.onGlass)
                Glassy.Main -> Modifier.clip(CircleShape).background(Viola.cream)
            },
        ).clickable(enabled, role = Role.Button) { view.tick(); onClick() }.semantics { contentDescription = words },
        Alignment.Center,
    ) { Icon(icon, null, Modifier.size(size * .46f), (if (look == Glassy.Main) Viola.onCream else Color.White).copy(alpha = if (enabled) 1f else .4f)) }
}

/** A word on glass. */
@Composable
internal fun GlassWord(text: String, modifier: Modifier = Modifier, look: Glassy = Glassy.Clear, color: Color = if (look == Glassy.Main) Viola.onCream else Color.White, enabled: Boolean = true, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        modifier.heightIn(min = ChatLook.key).then(
            when (look) {
                Glassy.Tinted -> Modifier.chatGlass(CircleShape)
                Glassy.Clear -> Modifier.clearGlass(CircleShape)
                Glassy.OnGlass -> Modifier.clip(CircleShape).background(ChatLook.onGlass)
                Glassy.Main -> Modifier.clip(CircleShape).background(Viola.cream)
            },
        ).clickable(enabled, role = Role.Button) { view.tick(); onClick() }.padding(horizontal = 16.dp),
        Alignment.Center,
    ) { Text(text, style = letters(16, FontWeight.SemiBold), color = color.copy(alpha = if (enabled) 1f else .4f), maxLines = 1) }
}

/** One long sweep of colour behind the whole screen. Every message of your own is a window to it. */
@Composable
internal fun Modifier.ownGround(alpha: Float = 1f): Modifier {
    var y by remember { mutableFloatStateOf(0f) }
    // The colours are made once and only moved: this is drawn for every message in every frame of a scroll.
    return onGloballyPositioned { y = it.positionInWindow().y }.drawWithCache {
        val sweep = Brush.verticalGradient(ChatLook.own, 0f, 1000.dp.toPx())
        val most = 960.dp.toPx()
        onDrawBehind { val from = y.coerceIn(0f, most); translate(top = -from) { drawRect(sweep, Offset(0f, from), size, alpha) } }
    }
}

/** What lies over [barTop] can be seen, and under it the messages fade away. */
internal fun Modifier.fadingBehind(headEnd: () -> Float = { 0f }, barTop: () -> Float): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val head = headEnd()
    if (head > 0) drawRect(Brush.verticalGradient(0f to Color.Transparent, .45f to Color(0x40000000), 1f to Color.Black, endY = head), size = size.copy(height = head), blendMode = BlendMode.DstIn)
    val top = barTop() + 10.dp.toPx()
    if (top < size.height) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), top, top + 54.dp.toPx()), Offset(0f, top), size.copy(height = size.height - top), blendMode = BlendMode.DstIn)
}

/** A sheet of the chats: a big title, a line under it, and the way out on the right. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatSheet(
    title: String, words: String? = null, onClose: () -> Unit, share: Float = .92f, icon: ImageVector = Icons.Close, onIcon: () -> Unit = onClose,
    extra: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) = ModalBottomSheet(
    onDismissRequest = onClose, containerColor = Color(0xFF14120E), shape = RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp), dragHandle = null,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), contentWindowInsets = { WindowInsets(0) },
) { ChatSheetBody(title, words, Modifier.fillMaxHeight(share), icon, onIcon, extra, content) }

@Composable
internal fun ChatSheetBody(title: String, words: String?, modifier: Modifier = Modifier, icon: ImageVector = Icons.Close, onIcon: () -> Unit = {}, extra: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().background(ChatLook.sheetGround).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
        Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(36.dp, 5.dp).clip(CircleShape).background(Color(0x4DFFFFFF)))
        Row(Modifier.padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Words(title, Modifier.semantics { heading() }, letters(if (title.length > 16) 27 else 34, FontWeight.Bold), Color.White, 1)
                if (words != null) Words(words, style = letters(15), color = ChatLook.soft, maxLines = 1)
            }
            extra()
            GlassCircle(icon, if (icon == Icons.Close) "Close" else "Back", look = Glassy.Clear, onClick = onIcon)
        }
        content()
    }

/** Titles that are the choice: the chosen one is lit. */
@Composable
internal fun <T> ChatTitles(all: List<Pair<T, String>>, chosen: T, modifier: Modifier = Modifier, onChoose: (T) -> Unit) = Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 22.dp), Arrangement.spacedBy(18.dp)) {
    val view = LocalView.current
    for ((one, name) in all) {
        val light by animateFloatAsState(if (one == chosen) 1f else .45f, tween(220), label = "title")
        Box(Modifier.heightIn(min = 44.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { view.tick(); onChoose(one) }.semantics { selected = one == chosen }, Alignment.Center) {
            Text(name, Modifier.graphicsLayer { alpha = light }, style = letters(23, FontWeight.Bold), color = Color.White, maxLines = 1)
        }
    }
}

/** A key with a picture over its name. The chosen one is cream. */
@Composable
internal fun ChatKey(title: String, icon: ImageVector, modifier: Modifier = Modifier, isChosen: Boolean = false, onClick: () -> Unit) {
    val view = LocalView.current
    val color = if (isChosen) Viola.onCream else Color.White
    Column(
        modifier.heightIn(min = 76.dp).clip(RoundedCornerShape(24.dp)).background(if (isChosen) Viola.cream else ChatLook.cards[0]).clickable(role = Role.Button) { view.tick(); onClick() }.semantics(true) { selected = isChosen }.padding(horizontal = 2.dp),
        Arrangement.spacedBy(7.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(23.dp), color)
        Text(title, style = letters(13, FontWeight.Medium), color = color, maxLines = 1)
    }
}

/** A line to write in. Kurdish begins at the right. */
@Composable
internal fun ChatField(
    value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, style: TextStyle = letters(17), lines: Int = 1, most: Int = 4000,
    action: ImeAction = ImeAction.Default, focus: FocusRequester? = null, enabled: Boolean = true, onAction: () -> Unit = {},
) {
    val isRight = remember(value) { value.readsFromRight }
    // Words that are put in from outside, such as a name or an emoji, are followed by the cursor.
    var held by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val shown = if (held.text == value) held else TextFieldValue(value, TextRange(value.length))
    SideEffect { if (held != shown) held = shown }
    BasicTextField(
        shown, { next -> held = if (next.text.length > most) TextFieldValue(next.text.take(most), TextRange(minOf(next.selection.end, most))) else next; if (held.text != value) onChange(held.text) }, modifier.then(if (focus != null) Modifier.focusRequester(focus) else Modifier).semantics { contentDescription = hint }, enabled,
        textStyle = style.copy(color = if (enabled) Color.White else ChatLook.soft, textDirection = if (isRight) TextDirection.Rtl else TextDirection.Content), maxLines = lines, singleLine = lines == 1,
        visualTransformation = brandLetters(), cursorBrush = SolidColor(Viola.cream),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = action), keyboardActions = KeyboardActions { onAction() },
        decorationBox = { field ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, style = style, color = ChatLook.soft, maxLines = 1)
                Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { field() }
            }
        },
    )
}

@Composable
internal fun ChatSearch(words: String, modifier: Modifier = Modifier, isTyping: Boolean = false, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(isTyping) { if (isTyping) { delay(120); runCatching { focus.requestFocus() } } }
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp).clip(CircleShape).background(ChatLook.cards[0]).padding(start = 14.dp, end = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(Icons.Search, null, Modifier.size(18.dp), ChatLook.soft)
        ChatField(words, "Search", onChange, Modifier.weight(1f), letters(16), most = 80, action = ImeAction.Search, focus = focus)
        if (words.isNotEmpty()) IconButton({ onChange("") }, Modifier.size(40.dp)) { Icon(Icons.Close, "Clear", Modifier.size(16.dp), ChatLook.soft) }
    }
}

/** The circle in front of something that can be chosen. */
@Composable
internal fun Choice(isChosen: Boolean, size: Dp = 24.dp) = Box(
    Modifier.size(size).clip(CircleShape).background(if (isChosen) Viola.cream else Color.Transparent).border(1.5.dp, if (isChosen) Viola.cream else ChatLook.faint, CircleShape), Alignment.Center,
) { if (isChosen) Icon(Icons.Check, null, Modifier.size(size * .6f), Viola.onCream) }
