package com.violakrd.workspace.ui.admin

import com.violakrd.workspace.ui.parts.LocalUnsaved
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.Upload
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.FormRow
import com.violakrd.workspace.ui.planning.asItIs
import com.violakrd.workspace.ui.profile.ProfilePage
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.stories.hex
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val Pad = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
internal val Wide = Modifier.widthIn(max = 640.dp).fillMaxWidth()

/** What a page shows while it has nothing yet, and the word about an older answer. */
@Composable
internal fun <T : Any> Loaded(value: T?, problem: String?, what: String, onRetry: () -> Unit, content: @Composable (T) -> Unit) {
    if (value == null) { if (problem == null) Waiting() else Quiet(Icons.Offline, "$what could not be loaded", problem, retry = onRetry); return }
    if (problem != null) OldNews(problem)
    content(value)
}

/** A long list under the page's name. */
@Composable
internal fun ListPage(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: LazyListScope.() -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(title, onBack = onBack, actions = actions)
        LazyColumn(
            Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally, content = content,
        )
    }
}

/** A page with a form that is loaded first. */
@Composable
internal fun <T : Any> LoadedPage(title: String, words: String?, page: Remote<T>, onBack: () -> Unit, content: @Composable ColumnScope.(T) -> Unit) {
    LaunchedEffect(page) { page.refresh() }
    val value = page.value
    if (value == null) ProfilePage(title, null, onBack) { Loaded(value, page.error, "The settings", { page.refresh() }) {} } else ProfilePage(title, words, onBack) { content(value) }
}

@Composable internal fun Hint(words: String, modifier: Modifier = Modifier) = Words(words, modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
@Composable internal fun Wrong(words: String?) { if (words != null) Words(words, Modifier.padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = Viola.late) }

internal fun many(count: Int, one: String): String = if (count == 1) "1 $one" else "$count ${one}s"

/** A small word in a coloured frame, such as "Active". */
@Composable
internal fun Tag(words: String, color: Color = Viola.quiet) = Words(
    words, Modifier.clip(CircleShape).background(color.copy(alpha = 0.12f)).border(1.dp, color.copy(alpha = 0.35f), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1,
)

/** A colour by its name and its number, a tap away from the chooser. */
@Composable
internal fun ColorRow(title: String, value: String, words: String? = null, enabled: Boolean = true, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled, role = Role.Button, onClick = { open = true }).heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) Viola.text else Viola.faint)
            if (words != null) Text(words, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        Text(value.uppercase(), style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(hex(value)).border(1.dp, Viola.line, RoundedCornerShape(10.dp)))
    }
    if (open) ColorDialog(title, hex(value), { open = false; onChange(it.lowercase()) }) { open = false }
}

/** One of a few words with a key, chosen in a sheet. */
@Composable
internal fun <T> PickRow(title: String, choices: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) {
    com.violakrd.workspace.ui.planning.ChoiceRow(title, choices.mapIndexed { place, one -> com.violakrd.workspace.ui.planning.Option(place, one.second, isPlain = true) }, setOf(choices.indexOfFirst { it.first == chosen })) { picked -> picked.firstOrNull()?.let { onChoose(choices[it].first) } }
}

/** Asks before words that are not saved are lost. The answer is what "Back" does. */
@Composable
internal fun rememberLeaving(isChanged: Boolean, onBack: () -> Unit): () -> Unit {
    var way by remember { mutableStateOf<(() -> Unit)?>(null) }
    val unsaved = LocalUnsaved.current
    BackHandler(isChanged) { way = onBack }
    DisposableEffect(unsaved, isChanged) {
        val ask = { go: () -> Unit -> way = go }
        if (isChanged) unsaved.ask = ask
        onDispose { if (unsaved.ask === ask) unsaved.ask = null }
    }
    way?.let { go -> Question("Leave without saving?", { Text("Your changes on this page are not saved.", color = Viola.quiet) }, "Leave", no = "Stay", isDanger = true, onNo = { way = null }) { way = null; go() } }
    return { if (isChanged) way = onBack else onBack() }
}

/** Runs one change at a time. */
internal class Doing(private val person: SignedIn, private val busy: MutableState<Boolean>) {
    val isBusy: Boolean get() = busy.value
    operator fun invoke(done: String?, work: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        person.scope.launch {
            val worked = person.attempt(work)
            busy.value = false
            if (worked && done != null) person.tell(done)
        }
    }
}
@Composable internal fun rememberDoing(person: SignedIn): Doing { val busy = remember { mutableStateOf(false) }; return remember(person) { Doing(person, busy) } }

private val pictureTypes = setOf("image/png", "image/jpeg", "image/webp")

/** Lets the person choose a picture that the server takes as it is, up to 2 MB. */
@Composable
internal fun rememberSmallPicture(person: SignedIn, onPicture: (Upload, Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { address ->
        if (address != null) person.scope.launch {
            val file = withContext(Dispatchers.IO) { context.asItIs(address) }
            if (file == null || file.type !in pictureTypes || file.size > 2 * 1024 * 1024) person.tell("Choose a PNG, JPEG or WebP image up to 2 MB.", isProblem = true) else onPicture(file, address)
        }
    }
    return { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
}

@Composable
internal fun ButtonRow(title: String, words: String, onClick: () -> Unit) = FormRow(title, onClick = onClick) { Words(words, style = MaterialTheme.typography.labelLarge, color = Viola.cream) }
