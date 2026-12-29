package com.violakrd.workspace.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.ClientLogo
import com.violakrd.workspace.core.Finding
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.core.logoIn
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.Logo
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.brandLetters
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val capsuleWidth = 200.dp
private val capsuleHeight = 52.dp
/** The capsule stands this far left of the middle, because the bell and the alarm follow it. */
private val capsuleAside = (-60).dp

/** What was found for the words, and whether it is still being looked for. */
class SearchState {
    var words by mutableStateOf("")
    var found by mutableStateOf<List<Finding>?>(null)
    var problem by mutableStateOf<String?>(null)
    var isAsking by mutableStateOf(false)
}

/** Search opens out of its capsule in the top bar, as one piece of glass that grows with what it finds. The page stays behind it. */
@Composable
internal fun BoxScope.SearchOver(
    person: SignedIn, isOpen: Boolean, grown: Animatable<Float, AnimationVector1D>, surface: (Shape) -> Modifier, top: Dp, onClose: () -> Unit, openLink: (String?) -> Unit,
) {
    LaunchedEffect(isOpen) { grown.animateTo(if (isOpen) 1f else 0f, if (isOpen) spring(0.82f, Spring.StiffnessMediumLow) else tween(200)) }
    val isSeen by remember { derivedStateOf { grown.value > 0f } }
    if (!isOpen && !isSeen) return
    val state = remember { SearchState() }
    LaunchedEffect(state.words) {
        val wanted = state.words.trim()
        state.isAsking = false
        if (wanted.length < 2) { state.found = null; state.problem = null; return@LaunchedEffect }
        // Waits for a pause in the typing. A new letter cancels this and starts again.
        delay(300)
        state.isAsking = true
        try {
            state.found = person.workspace.search(wanted); state.problem = null
        } catch (_: WorkspaceError.SignedOut) {
            person.expired()
        } catch (error: WorkspaceError) {
            state.found = null; state.problem = error.message
        }
        state.isAsking = false
    }
    val focus = LocalFocusManager.current
    val close = { focus.clearFocus(); onClose() }
    BackHandler(isOpen, close)
    Box(Modifier.matchParentSize().drawBehind { drawRect(Color.Black, alpha = 0.55f * grown.value.coerceIn(0f, 1f)) }.pointerInput(Unit) { detectTapGestures { close() } })
    Box(Modifier.matchParentSize().padding(top = top, bottom = 12.dp).navigationBarsPadding().imePadding(), Alignment.TopCenter) {
        SearchPanel(state, person.clientLogos, { grown.value }, surface, close) { close(); openLink(it) }
    }
}

@Composable
fun SearchPanel(state: SearchState, logos: List<ClientLogo>, grown: () -> Float, surface: (Shape) -> Modifier, onClose: () -> Unit, onOpen: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(capsuleHeight / 2)
    Column(
        Modifier.layout { measurable, room ->
            // It grows while it is laid out, so nothing is composed again for a step of the movement.
            val part = grown(); val whole = minOf(room.maxWidth - 24.dp.roundToPx(), 560.dp.roundToPx()); val small = capsuleWidth.roundToPx()
            val width = (small + (whole - small) * part).roundToInt().coerceIn(minOf(small, whole), room.maxWidth)
            val placed = measurable.measure(room.copy(minWidth = width, maxWidth = width))
            layout(placed.width, placed.height) { placed.place((capsuleAside.toPx() * (1 - part)).roundToInt(), 0) }
        }.then(surface(shape)).background(Color(0x8C101113)).pointerInput(Unit) { detectTapGestures {} }.animateContentSize(spring(0.9f, Spring.StiffnessMediumLow)),
    ) {
        Row(Modifier.fillMaxWidth().height(capsuleHeight).padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(Icons.Search, null, Modifier.size(22.dp), Viola.cream)
            val style = MaterialTheme.typography.bodyLarge.copy(color = Viola.text)
            BasicTextField(
                state.words, { state.words = it.take(100) }, Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Search" }, textStyle = style, singleLine = true,
                visualTransformation = brandLetters(), cursorBrush = SolidColor(Viola.cream), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart, propagateMinConstraints = true) { if (state.words.isEmpty()) Text("Clients, tasks, files", style = style, color = Viola.quiet, maxLines = 1); field() } },
            )
            if (state.isAsking) CircularProgressIndicator(Modifier.size(18.dp), Viola.cream, 2.dp)
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Close search" }, Alignment.Center) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)), Alignment.Center) { Icon(Icons.Close, null, Modifier.size(15.dp), Viola.text) }
            }
        }
        val found = state.found; val problem = state.problem
        if (problem != null) Line(problem) else if (found != null && found.isEmpty()) Line("Nothing found")
        else if (found != null) LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Without keys: a task and a client can have the same number, and a list may hold a key only once.
            for ((category, all) in found.groupBy { it.category }) {
                item { Text(category, Modifier.padding(start = 8.dp, top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.labelMedium, color = Viola.quiet) }
                items(all) { one -> FindingRow(one, remember(one, logos) { logos.logoIn(listOf(one.title, one.subtitle)) }) { onOpen(one.link) } }
            }
        }
    }
}

@Composable
private fun Line(words: String) = Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 18.dp, end = 18.dp, bottom = 10.dp), Alignment.Center) { Text(words, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }

@Composable
private fun FindingRow(one: Finding, logo: String?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.07f)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 10.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    if (logo != null) Logo(logo, one.title, 34.dp)
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Paragraph(one.title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
        if (one.subtitle.isNotBlank()) Paragraph(one.subtitle, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
    }
}
