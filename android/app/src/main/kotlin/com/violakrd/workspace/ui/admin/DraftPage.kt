package com.violakrd.workspace.ui.admin

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.profile.ProfilePage
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola

/**
 * One page of settings that is saved as a whole. What the person changes stays theirs until it is saved, also when the
 * server's page is read again meanwhile.
 */
@Composable
internal fun <T : Any> DraftPage(
    person: SignedIn, title: String, words: String?, page: Remote<T>, action: String, done: String, problem: (T) -> String?, onBack: () -> Unit,
    isAlsoChanged: Boolean = false, onDiscard: () -> Unit = {}, send: suspend (T) -> T, content: @Composable ColumnScope.(T, (T) -> Unit) -> Unit,
) {
    var draft by remember { mutableStateOf<T?>(null) }
    var wrong by remember { mutableStateOf<String?>(null) }
    val doing = rememberDoing(person)
    LaunchedEffect(page) { page.refresh() }
    val shown = draft ?: page.value
    val isChanged = shown != null && (draft != null && draft != page.value || isAlsoChanged)
    val leave = rememberLeaving(isChanged, onBack)
    ProfilePage(title, words.takeIf { shown != null }, leave) {
        if (shown == null) { Loaded(null, page.error, "The settings", { page.refresh() }) {}; return@ProfilePage }
        page.error?.let { OldNews(it) }
        content(shown) { draft = it; wrong = null }
        SaveRow(action, isChanged, doing.isBusy, wrong, { draft = null; wrong = null; onDiscard() }) {
            wrong = problem(shown)
            if (wrong == null) doing(done) { val fresh = send(shown); page.change { fresh }; draft = null; onDiscard() }
        }
    }
}

@Composable
internal fun ColumnScope.SaveRow(action: String, isChanged: Boolean, busy: Boolean, wrong: String?, onDiscard: () -> Unit, onSave: () -> Unit) {
    Wrong(wrong)
    MainButton(action, Modifier.fillMaxWidth(), enabled = isChanged, busy = busy, onClick = onSave)
    if (isChanged && !busy) QuietButton("Discard changes", Modifier.fillMaxWidth(), Icons.Undo, onClick = onDiscard)
}

/** A picture of the site, or the one from this phone that will take its place. */
@Composable
internal fun Shown(address: String?, chosen: Uri?, name: String, size: Dp, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit) =
    AsyncImage(chosen ?: LocalFileAddress.current(address), name, modifier.size(size).clip(RoundedCornerShape(12.dp)).background(Viola.inset).border(1.dp, Viola.line, RoundedCornerShape(12.dp)), contentScale = scale)

@Composable
internal fun AmountRow(title: String, value: Int, range: IntRange, unit: String, onChange: (Int) -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Viola.quiet)
        Text("$value$unit", style = MaterialTheme.typography.titleSmall, color = Viola.cream)
    }
    Slider(
        value.coerceIn(range).toFloat(), { onChange(Math.round(it)) }, Modifier.semantics { contentDescription = title }, valueRange = range.first.toFloat()..range.last.toFloat(),
        colors = SliderDefaults.colors(thumbColor = Viola.cream, activeTrackColor = Viola.cream, inactiveTrackColor = Viola.line),
    )
}
