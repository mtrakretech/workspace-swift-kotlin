package com.violakrd.workspace.ui.stories

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.parts.Portrait
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Everything that floats on a story: one flat see-through colour. A blur would be worked out again for every picture of a film. */
internal object StoryGlass {
    val fill = Color(0x405A5552)
    val line = Color(0x40FFFFFF)
    val tool = Color(0x99161616)
    val sheet = Color(0xFF111111)
    val shadow = Shadow(Color(0xAA000000), Offset(0f, 2f), 6f)
}

internal fun Modifier.storyGlass(shape: Shape = CircleShape, fill: Color = StoryGlass.fill): Modifier = clip(shape).background(fill).border(1.dp, StoryGlass.line, shape)

/** "now", "5m", "3h", "2d". */
internal fun ago(moment: Instant?, now: Instant = Instant.now()): String {
    val minutes = Duration.between(moment ?: return "", now).toMinutes()
    return when { minutes < 1 -> "now"; minutes < 60 -> "${minutes}m"; minutes < 1440 -> "${minutes / 60}h"; else -> "${minutes / 1440}d" }
}

private val posted = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)
internal fun whenPosted(story: Story): String = story.created?.atZone(WorkspaceZone)?.format(posted).orEmpty()

@Composable
internal fun GlassIcon(icon: ImageVector, words: String, modifier: Modifier = Modifier, size: Dp = 23.dp, tint: Color = Color.White, isOn: Boolean = true, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        modifier.size(44.dp).clip(CircleShape).clickable(enabled = isOn, role = Role.Button) { view.tick(); onClick() }.graphicsLayer { alpha = if (isOn) 1f else .45f }.semantics { contentDescription = words },
        Alignment.Center,
    ) { Icon(icon, null, Modifier.size(size), tint) }
}

/** The cream button on the glass. */
@Composable
internal fun GlassButton(text: String, modifier: Modifier = Modifier, height: Dp = 38.dp, isOn: Boolean = true, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        modifier.height(height).graphicsLayer { alpha = if (isOn) 1f else .5f }.clip(CircleShape).background(Viola.cream).clickable(enabled = isOn, role = Role.Button) { view.tick(); onClick() }.padding(horizontal = 16.dp),
        Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = Color(0xFF12100E), maxLines = 1) }
}

/** One thin line for each story, filled as far as it was watched. */
@Composable
internal fun StoryLines(count: Int, at: Int, share: () -> Float, modifier: Modifier = Modifier) = androidx.compose.foundation.Canvas(modifier.fillMaxWidth().height(2.dp)) {
    val gap = if (count > 30) 1.dp.toPx() else 4.dp.toPx()
    val width = (size.width - gap * (count - 1)) / count
    val round = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
    for (index in 0 until count) {
        val start = Offset(index * (width + gap), 0f)
        drawRoundRect(Color(0x59FFFFFF), start, size.copy(width = width), round)
        val part = if (index < at) 1f else if (index == at) share().coerceIn(0f, 1f) else 0f
        if (part > 0) drawRoundRect(Color.White, start, size.copy(width = width * part), round)
    }
}

/** Whose story it is, how old it is and where it came from. */
@Composable
internal fun WhoCard(person: StoryPerson, story: Story, isArchive: Boolean, modifier: Modifier = Modifier) = Snug { WhoRow(person, story, isArchive, modifier) }

/** Bars of a fixed height over a story: their words grow with the phone's text size only as far as they fit. */
@Composable
internal fun Snug(content: @Composable () -> Unit) {
    val now = androidx.compose.ui.platform.LocalDensity.current
    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(now.density, now.fontScale.coerceAtMost(1.15f)), content = content)
}

@Composable
private fun WhoRow(person: StoryPerson, story: Story, isArchive: Boolean, modifier: Modifier) = Row(
    modifier.height(50.dp).storyGlass().padding(start = 7.dp, end = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Portrait(person.avatar, person.name, 36.dp, ring = Color.Transparent)
    Column {
        Words(person.name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, shadow = StoryGlass.shadow), color = Color.White, maxLines = 1)
        val notes = listOfNotNull(if (isArchive && person.mine) whenPosted(story) else ago(story.created), story.extras?.from?.let { "from ${it.name}" }, "Clients".takeIf { story.clients }, "Hidden".takeIf { story.hidden })
        Words(notes.filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 15.sp, shadow = StoryGlass.shadow), color = Color.White, maxLines = 1)
    }
}

@Composable
internal fun TuneCard(song: StoryExtras.Song, modifier: Modifier = Modifier, onClick: (() -> Unit)?) = Row(
    modifier.height(38.dp).storyGlass(RoundedCornerShape(16.dp)).then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)).padding(start = 6.dp, end = 13.dp)
        .semantics(mergeDescendants = true) { contentDescription = "Song: ${song.title} by ${song.artist}" },
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    SongCover(if (song.cover) song.id else null, 26.dp, round = 8.dp)
    Words(song.title, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, shadow = StoryGlass.shadow), color = Color.White, maxLines = 1)
}

/** A page from below, with the story still in sight above it. It goes away with a pull, a tap beside it, or back. */
@Composable
internal fun BoxScope.StorySheet(shown: Boolean, title: String, onClose: () -> Unit, full: Boolean = false, back: Brush = SolidColor(StoryGlass.sheet), actions: @Composable RowScope.() -> Unit = {}, scrolls: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(shown, Modifier.matchParentSize(), fadeIn(tween(180)), fadeOut(tween(180))) {
        Box(Modifier.fillMaxSize().background(Color(0x88000000)).pointerInput(Unit) { detectTapGestures { onClose() } }.semantics { contentDescription = "Close $title" })
    }
    AnimatedVisibility(shown, Modifier.align(Alignment.BottomCenter), slideInVertically(tween(260)) { it }, slideOutVertically(tween(200)) { it }) {
        val pull = rememberPull(onClose)
        val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        BoxWithConstraints {
            Column(
                Modifier.offset { IntOffset(0, pull.offset.toInt()) }.fillMaxWidth().then(if (full) Modifier.height(maxHeight * .92f) else Modifier.heightIn(max = maxHeight * .86f))
                    .clip(shape).background(back).border(1.dp, Color(0x1FFFFFFF), shape).pointerInput(Unit) { detectTapGestures {} }.nestedScroll(pull).imePadding(),
            ) {
                Column(Modifier.pulls(pull)) {
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp), Alignment.Center) { Box(Modifier.size(42.dp, 5.dp).clip(CircleShape).background(Color(0x40FFFFFF))) }
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Words(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp), maxLines = 1)
                        actions()
                        GlassIcon(Icons.Close, "Close panel", size = 20.dp, onClick = onClose)
                    }
                }
                Column(
                    Modifier.fillMaxWidth().then(if (full) Modifier.weight(1f) else Modifier.weight(1f, fill = false)).then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .padding(horizontal = 18.dp).padding(bottom = 18.dp).navigationBarsPadding(),
                    Arrangement.spacedBy(16.dp), content = content,
                )
            }
        }
    }
}

/** Follows the finger down from the top of a page. Everything else in it scrolls as usual. */
internal class Pull(private val scope: CoroutineScope, private val far: Float, private val onClose: () -> Unit) : NestedScrollConnection {
    private val moved = Animatable(0f)
    val offset get() = moved.value
    fun by(down: Float) { scope.launch { moved.snapTo((moved.value + down).coerceAtLeast(0f)) } }
    fun end(speed: Float) { if (offset > far || offset > far / 4 && speed > far * 8) onClose() else scope.launch { moved.animateTo(0f, tween(200)) } }
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (offset <= 0 || available.y >= 0) return Offset.Zero
        val back = maxOf(-offset, available.y)
        by(back)
        return Offset(0f, back)
    }
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
        by(available.y)
        return Offset(0f, available.y)
    }
    override suspend fun onPreFling(available: Velocity): Velocity { if (offset <= 0) return Velocity.Zero; end(available.y); return available }
}

@Composable
internal fun rememberPull(onClose: () -> Unit): Pull {
    val scope = rememberCoroutineScope()
    val close by rememberUpdatedState(onClose)
    val far = with(LocalDensity.current) { 120.dp.toPx() }
    return remember { Pull(scope, far) { close() } }
}

/** A part that does not scroll and still takes the page along. */
@Composable
internal fun Modifier.pulls(pull: Pull): Modifier = draggable(rememberDraggableState(pull::by), Orientation.Vertical, onDragStopped = { pull.end(it) })

/** A single line to write in, with a button that appears with the first letter. */
@Composable
internal fun LineInput(value: String, onChange: (String) -> Unit, hint: String, words: String, modifier: Modifier = Modifier, most: Int = 1000, action: androidx.compose.ui.text.input.ImeAction = androidx.compose.ui.text.input.ImeAction.Done, onDone: () -> Unit = {}, after: @Composable () -> Unit = {}) {
    val brand = LocalBrand.current
    val style = MaterialTheme.typography.bodyLarge.copy(color = Color.White, fontSize = 16.sp, textDirection = androidx.compose.ui.text.style.TextDirection.Content, fontFamily = if (value.any(::isArabic)) brand.arabic else brand.latin)
    androidx.compose.foundation.text.BasicTextField(
        value, { onChange(it.take(most)) }, modifier.semantics { contentDescription = words }, textStyle = style, singleLine = true, cursorBrush = SolidColor(Viola.cream),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = action), keyboardActions = androidx.compose.foundation.text.KeyboardActions { onDone() },
        decorationBox = { field ->
            Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).padding(end = 10.dp), Alignment.CenterStart, propagateMinConstraints = true) { if (value.isEmpty()) Text(hint, style = style, color = Color(0xB3FFFFFF), maxLines = 1); field() }
                after()
            }
        },
    )
}
