package com.violakrd.workspace.ui.production

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.brand.ViolaMark
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.DayDialog
import com.violakrd.workspace.ui.theme.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayMonth = DateTimeFormatter.ofPattern("dd/MM", Locale.ENGLISH)

/** A posted card is green in all its parts and a cancelled one red. */
private class Tone(val accent: Color, val text: Color, val strong: Color, val back: Color, val wash: Color)
private val PostedTone = Tone(Color(0xFF22C55E), Color(0xFF86EFAC), Color(0xFFDCFCE7), Color(0xFF102418), Color(0xFF1B5E3A))
private val CancelledTone = Tone(Color(0xFFE62C3D), Color(0xFFFCA5A5), Color(0xFFFFE4E6), Color(0xFF2A1216), Color(0xFF7A1F2B))

/** One video of a client's month: who worked on it, its day and note, and the four steps joined by a line. */
@Composable
fun RowCard(row: ProductionRow, draft: RowDraft, canEdit: Boolean, state: String, onChange: ((RowDraft) -> RowDraft) -> Unit, onRetry: (() -> Unit)? = null, clock: State<Float?>? = null, isMarked: Boolean = false) {
    var picking by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var needsName by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<Int?>(null) }
    val name = remember { FocusRequester() }
    val shake = remember { Animatable(0f) }
    var shakes by remember { mutableIntStateOf(0) }
    val moves = rememberMoves()
    LaunchedEffect(shakes) { if (shakes > 0 && moves) for (x in listOf(-6f, 6f, -4f, 0f)) shake.animateTo(x, tween(88, easing = LinearEasing)) }
    /** Every step after the first needs the video to have a name, as the server does. */
    fun named(then: () -> Unit) {
        needsName = !draft.has(VideoStep.Named)
        if (needsName) { shakes++; name.requestFocus() } else then()
    }
    val tone = if (draft.cancelled) CancelledTone else if (draft.posted) PostedTone else null
    val isBlank = VideoStep.entries.none(draft::has)
    val number = if (row.extra) "Extra video ${row.position}" else "Video ${row.position}"
    val shape = RoundedCornerShape(16.dp)
    val wash by animateColorAsState(tone?.wash?.copy(alpha = 0.3f) ?: Color.Transparent, tween(350), label = "wash")
    val edge by animateColorAsState(if (isMarked) Color(0xFF60A5FA) else tone?.accent?.copy(alpha = 0.25f) ?: Color(0x14FFFFFF), tween(350), label = "edge")
    Column(
        Modifier.fillMaxWidth().alpha(if (row.archived) 0.58f else 1f).clip(shape).background(Color(0xFF18181B))
            .background(Brush.linearGradient(0f to wash, 0.62f to wash.copy(alpha = 0f))).border(if (isMarked) 2.dp else 1.dp, edge, shape).semantics { isTraversalGroup = true; paneTitle = number }.padding(16.dp),
        Arrangement.spacedBy(20.dp),
    ) {
        val people = remember(row) { creditsOf(row) }
        val canCancel = canEdit && (draft.has(VideoStep.Named) || draft.cancelled)
        if (!isBlank && people.isNotEmpty() || canCancel || row.extra) OverSteps { edgeWidth, _ ->
            Row(Modifier.fillMaxWidth().padding(horizontal = edgeWidth), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    if (!isBlank) people.forEachIndexed { place, one -> Person(one, tone, opened == place) { opened = if (opened == place) null else place } }
                    if (row.extra) {
                        val color = tone?.accent ?: Color(0xFFF5C45A)
                        Text("Extra", Modifier.clip(CircleShape).background(color.copy(alpha = 0.16f)).border(1.dp, color.copy(alpha = 0.4f), CircleShape).padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = tone?.text ?: Color(0xFFF9D77A))
                    }
                }
                if (canCancel) Round(if (draft.cancelled) "Uncancel video" else "Cancel video", tone?.back ?: Color(0x0AFFFFFF), tone?.accent?.copy(alpha = 0.4f) ?: Color(0x30FFFFFF), true, { if (draft.cancelled) onChange { it.copy(cancelled = false) } else asking = true }) {
                    Icon(Icons.Close, null, Modifier.size(18.dp), tone?.text ?: Color(0xFFB8B8BD))
                }
            }
        }
        val back = tone?.back ?: if (isBlank) Color(0xFF303030) else Color(0xFF1C1C20)
        val line = tone?.accent?.copy(alpha = 0.4f) ?: if (isBlank) Color(0x30FFFFFF) else Color(0x26FFFFFF)
        val ink = tone?.strong ?: if (isBlank) Viola.quiet else Color(0xFFF4F4F5)
        OverSteps { edgeWidth, column ->
            Row(Modifier.fillMaxWidth().padding(horizontal = edgeWidth), verticalAlignment = Alignment.CenterVertically) {
                Round("Recording day, ${draft.day?.format(Clock.day) ?: "none"}", back, line, canEdit, { named { picking = true } }) {
                    val day = draft.day
                    if (day != null) Text(day.format(dayMonth), style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1, softWrap = false) else Icon(Icons.Calendar, null, Modifier.size(20.dp), ink)
                }
                Spacer(Modifier.width(column - side))
                Note(draft.recordingName, canEdit, needsName && !draft.has(VideoStep.Named), tone, back, line, ink, Modifier.weight(1f).graphicsLayer { translationX = shake.value.dp.toPx() }, name) { typed -> needsName = false; onChange { it.copy(recordingName = typed.take(255)) } }
            }
        }
        StepRow(draft, tone, canEdit, clock) { step ->
            when (step) {
                VideoStep.Named -> name.requestFocus()
                VideoStep.Registered -> named { picking = true }
                VideoStep.Edited, VideoStep.Posted -> named { onChange { it.toggle(step) } }
            }
        }
        if (onRetry != null || row.archived || opened != null) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (onRetry != null) QuietButton(state, icon = Icons.Refresh, color = Viola.late, onClick = onRetry)
            val words = listOfNotNull(
                "Outside the plan".takeIf { row.archived }, "$number · $state".takeIf { opened != null },
                savedWords(row).takeIf { opened != null },
            )
            for (one in words) Words(one, style = MaterialTheme.typography.bodySmall, color = tone?.text ?: Viola.quiet)
        }
    }
    if (picking) DayDialog(draft.day ?: LocalDate.now(WorkspaceZone), onChoose = { day -> onChange { it.copy(day = day) } }, onRemove = draft.day?.let { { onChange { it.copy(day = null) } } }) { picking = false }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Cancel this video?") },
        text = { Words(draft.recordingName) },
        confirmButton = { TextButton(onClick = { asking = false; onChange { it.copy(cancelled = true) } }) { Text("Cancel the video", color = Viola.reel) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep it", color = Viola.quiet) } },
        containerColor = Viola.raised,
    )
}

private class Credited(val name: String, val avatar: String?, val steps: String)

/** The website says "XAM" for the name and the day alike. A row from before there was a history has only its last editor. */
private fun creditsOf(row: ProductionRow): List<Credited> =
    row.people.map { one -> Credited(one.name, one.avatar, one.steps.map { if (it == "Name" || it == "Day") "XAM" else it }.distinct().joinToString(" · ")) }
        .ifEmpty { listOfNotNull(row.editorName?.let { Credited(it, null, "Last saved") }) }

private fun savedWords(row: ProductionRow): String? = row.savedAt?.let(::parseWorkspaceTime)?.let { at ->
    val here = Clock.local(at)
    "Last saved by ${row.editorName ?: "somebody who left"}, ${here.format(Clock.shortDay)} ${here.format(Clock.time)}"
}

private val side = 50.dp
private val gap = 8.dp

/** What stands over the steps begins at the first circle and ends at the last one: the room before the first, and from one circle to the next. */
@Composable
private fun OverSteps(content: @Composable (edge: androidx.compose.ui.unit.Dp, column: androidx.compose.ui.unit.Dp) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val column = (maxWidth + gap) / 4
    content(((column - gap - side) / 2).coerceAtLeast(0.dp), column)
}

@Composable
private fun Round(name: String, fill: Color, line: Color, isOn: Boolean, onPress: () -> Unit, content: @Composable () -> Unit) {
    val view = LocalView.current
    Box(Modifier.size(side).clip(CircleShape).background(fill).border(1.dp, line, CircleShape).clickable(isOn, role = Role.Button) { view.tick(); onPress() }.semantics { contentDescription = name }, Alignment.Center) { content() }
}

@Composable
private fun Person(one: Credited, tone: Tone?, isOpen: Boolean, onPress: () -> Unit) {
    val view = LocalView.current
    Row(
        Modifier.height(side).clip(CircleShape).background(tone?.back ?: Color(0x08FFFFFF)).border(1.dp, tone?.accent?.copy(alpha = 0.4f) ?: Color(0x14FFFFFF), CircleShape)
            .clickable(role = Role.Button) { view.tick(); onPress() }.clearAndSetSemantics { contentDescription = "${one.name}: ${one.steps}"; role = Role.Button; onClick(if (isOpen) "Hide" else "Show when it was saved") { onPress(); true } }
            .animateContentSize().padding(6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Portrait(one.avatar, one.name, 38.dp, ring = Color.Transparent)
        if (isOpen) Column(Modifier.padding(end = 8.dp)) {
            Words(one.name, style = MaterialTheme.typography.labelMedium, color = tone?.text ?: Color(0xFFE4E4E7), maxLines = 1)
            Text(one.steps, style = MaterialTheme.typography.labelSmall, color = tone?.text ?: Color(0xFFAAA5B0), maxLines = 1)
        }
    }
}

@Composable
private fun Note(words: String, canEdit: Boolean, isWrong: Boolean, tone: Tone?, back: Color, line: Color, ink: Color, modifier: Modifier, name: FocusRequester, onChange: (String) -> Unit) {
    val shape = RoundedCornerShape(25.dp)
    var isWriting by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val box = modifier.heightIn(min = side).clip(shape).background(if (isWrong) Color(0xFF3F151E) else back)
        .border(if (isWrong) 1.5.dp else 1.dp, if (isWrong) VideoStep.Named.color else if (isWriting) Viola.cream else line, shape)
    if (!canEdit) return Box(box.padding(horizontal = 20.dp, vertical = 8.dp), Alignment.CenterStart) { Paragraph(words.ifBlank { "No name yet" }, style = MaterialTheme.typography.bodyLarge, color = ink, maxLines = 3) }
    BasicTextField(
        words, onChange,
        box.focusRequester(name).onFocusChanged { isWriting = it.isFocused }.semantics { text = AnnotatedString("Note"); if (isWrong) error("Give the video a name first.") },
        singleLine = true, visualTransformation = brandLetters(), cursorBrush = SolidColor(Viola.cream),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink, textDirection = TextDirection.Content),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
    ) { field ->
        Box(Modifier.heightIn(min = side).padding(horizontal = 20.dp, vertical = 8.dp), Alignment.CenterStart) {
            if (words.isEmpty()) Text(if (isWrong) "Give it a name first" else "Add Note", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge, color = tone?.text?.copy(alpha = 0.8f) ?: if (isWrong) Color(0xFFFFD4D8) else Color(0xFF8E8E8E), maxLines = 1)
            // As wide as the pill, so that Kurdish begins on the right.
            Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { field() }
        }
    }
}

@Composable
private fun StepRow(draft: RowDraft, tone: Tone?, canEdit: Boolean, clock: State<Float?>?, onPress: (VideoStep) -> Unit) = Box(Modifier.fillMaxWidth()) {
    // When the video is finished the lines fill one after the other.
    val finished by animateFloatAsState(if (tone == null) 0f else 1f, tween(if (tone == null) 200 else 460, easing = LinearEasing), label = "finished")
    Canvas(Modifier.fillMaxWidth().height(side)) {
        val column = (size.width + gap.toPx()) / 4
        val first = (column - gap.toPx()) / 2
        val high = 5.dp.toPx()
        for (step in VideoStep.entries.dropLast(1)) {
            // From the edge of this circle to the edge of the next one, and a little under both.
            val start = first + column * step.ordinal + side.toPx() / 2 - 2.dp.toPx()
            val wide = column - side.toPx() + 4.dp.toPx()
            val top = Offset(start, (size.height - high) / 2)
            val round = CornerRadius(high / 2)
            drawRoundRect(Color(0x24FFFFFF), top, Size(wide, high), round)
            if (draft.has(step) && tone == null) {
                val time = clock?.value
                // While a video is on its way, a light in the colour of the done step runs along the line.
                if (time == null) drawRoundRect(step.color, top, Size(wide, high), round)
                else clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(androidx.compose.ui.geometry.Rect(top, Size(wide, high)), round)) }) {
                    val left = start + wide * (-2 + 4 * (time / 1.8f % 1f))
                    drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.48f to step.color, 0.65f to step.color.copy(alpha = 0f), startX = left, endX = left + 2 * wide), top, Size(wide, high))
                }
            }
            if (tone != null) drawRoundRect(tone.accent.copy(alpha = 0.4f), top, Size(wide * ((finished * 460 - step.ordinal * 90) / 280).coerceIn(0f, 1f), high), round)
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap)) { for (step in VideoStep.entries) StepCircle(step, draft, tone, canEdit, Modifier.weight(1f)) { onPress(step) } }
}

@Composable
private fun StepCircle(step: VideoStep, draft: RowDraft, tone: Tone?, canEdit: Boolean, modifier: Modifier, onPress: () -> Unit) {
    val isOn = draft.has(step)
    val isStopped = step == VideoStep.Posted && draft.cancelled
    val title = if (isStopped) "Canceled" else step.title
    val view = LocalView.current
    val moves = rememberMoves()
    val pop = remember { Animatable(1f) }
    var last by remember { mutableStateOf(isOn to (tone != null)) }
    LaunchedEffect(isOn, tone != null) {
        val now = isOn to (tone != null)
        if (last == now || !moves) { last = now; return@LaunchedEffect }
        last = now
        // A finished video lets its circles jump one after the other.
        if (tone != null) kotlinx.coroutines.delay(step.ordinal * 90L)
        pop.animateTo(0.88f, tween(80)); pop.animateTo(1f, spring(0.4f, Spring.StiffnessMedium))
    }
    val fill by animateColorAsState(if (isOn) tone?.accent ?: step.color else tone?.back ?: Color(0xFF303030), tween(250), label = "fill")
    val ink = tone?.strong ?: if (isOn) Color.White else Viola.quiet
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).clickable(canEdit, role = Role.Button) { view.tick(); onPress() }.clearAndSetSemantics {
            contentDescription = title; stateDescription = if (isOn) "Done" else "Not done"
            if (canEdit) { role = Role.Button; onClick { onPress(); true } }
        }, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(side).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape).background(fill)
                .border(1.dp, if (isOn) Brush.linearGradient(listOf(Color(0x73FFFFFF), Color.Transparent, Color(0x2EFFFFFF))) else SolidColor(tone?.accent ?: Color(0x30FFFFFF)), CircleShape), Alignment.Center,
        ) {
            when (step) {
                VideoStep.Named -> ViolaMark(Modifier.size(21.dp, 17.dp), ink)
                VideoStep.Registered -> Icon(Icons.Calendar, null, Modifier.size(20.dp), ink)
                VideoStep.Edited -> Icon(Icons.Pencil, null, Modifier.size(20.dp), ink)
                VideoStep.Posted -> Icon(if (draft.cancelled) Icons.Close else Icons.Check, null, Modifier.size(20.dp), ink)
            }
        }
        Text(title, style = MaterialTheme.typography.bodySmall, color = tone?.text ?: if (isOn) step.wordColor else Viola.quiet, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
    }
}
