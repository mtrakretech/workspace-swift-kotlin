package com.violakrd.workspace.ui.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.FullStar
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private val feedbackDay = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private const val MAPS_REVIEW = "https://g.page/r/CcstW-vvSOsYEBM/review"

@Composable
fun FeedbackScreen(person: SignedIn, onBack: () -> Unit) {
    val feedback = person.feedback
    var writes by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { feedback.refresh() }
    FeedbackContent(feedback.value, feedback.error, onBack, { writes = true }) { feedback.refresh() }
    if (writes) FeedbackForm(person, feedback.value?.own.takeIf { feedback.value?.hasOwn == true }) { writes = false }
}

@Composable
fun FeedbackContent(page: FeedbackPage?, problem: String?, onBack: () -> Unit, onWrite: () -> Unit, onRetry: () -> Unit) {
    val room = LocalRoom.current
    val links = LocalUriHandler.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Feedback", onBack = onBack) { RoundButton(Icons.Pin, "Review Viola on Google Maps", size = 44.dp) { runCatching { links.openUri(MAPS_REVIEW) } } }
        if (page == null) {
            if (problem != null) Quiet(Icons.Offline, "The feedback could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        LazyColumn(
            Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (problem != null) item { OldNews(problem) }
            item { MainButton(if (page.hasOwn) "Edit your rating" else "Share your rating", Modifier.widthIn(max = 640.dp).fillMaxWidth(), icon = if (page.hasOwn) Icons.Pencil else Icons.Star, onClick = onWrite) }
            item { SectionTitle("Community feedback", Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(top = 8.dp), page.items.size.takeIf { it > 0 }) }
            if (page.items.isEmpty()) item { Quiet(Icons.Star, "No shared feedback yet", "Be the first to share your experience.") }
            items(page.newestFirst) { voice ->
                Panel(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Portrait(voice.picture, voice.name, 42.dp)
                        Column(Modifier.weight(1f)) {
                            Words(voice.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            Text(if (voice.isClient) "Client" else "Workspace member", style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
                        }
                        voice.moment?.let { Text(Clock.local(it).format(feedbackDay), style = MaterialTheme.typography.labelSmall, color = Viola.quiet) }
                    }
                    Row(Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) { contentDescription = "${voice.rating} out of 5 stars" }, Arrangement.spacedBy(4.dp)) {
                        repeat(5) { Icon(FullStar, null, Modifier.size(17.dp), if (it < voice.rating) Viola.cream else Viola.line) }
                    }
                    if (voice.message.isNotBlank()) Words(voice.message, Modifier.padding(top = 10.dp).fillMaxWidth(), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun FeedbackForm(person: SignedIn, own: FeedbackPage.Own?, onClose: () -> Unit) {
    var rating by rememberSaveable { mutableIntStateOf(own?.rating ?: 5) }
    var words by rememberSaveable { mutableStateOf(own?.message.orEmpty()) }
    var asks by remember { mutableStateOf(false) }
    FormSheet(
        if (own == null) "Share your rating" else "Edit your rating", if (own == null) "Share feedback" else "Save rating", { if (words.isBlank()) "Write a few words with it." else null },
        person, "Thank you. Your feedback is shared.", { person.workspace.sendFeedback(rating, words); person.feedback.refresh() }, onClose,
    ) { FeedbackFields(rating, { rating = it }, words, { words = it.take(2000) }, if (own == null) null else ({ asks = true })) }
    if (asks) Question("Delete your feedback?", { Text("This cannot be undone.") }, yes = "Delete", isDanger = true, onNo = { asks = false }) {
        asks = false
        person.scope.launch { if (person.attempt { person.workspace.deleteFeedback() }) { person.feedback.refresh(); person.tell("Your feedback is deleted.") } }
        onClose()
    }
}

@Composable
fun FeedbackFields(rating: Int, onRating: (Int) -> Unit, words: String, onWords: (String) -> Unit, onDelete: (() -> Unit)?) {
    Text("How would you rate your workspace today?", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge, color = Viola.quiet, textAlign = TextAlign.Center)
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.Center) {
            for (star in 1..5) Box(
                Modifier.size(54.dp).clip(CircleShape).clickable(role = Role.RadioButton) { onRating(star) }.semantics { contentDescription = "$star, ${FeedbackPage.words[star - 1]}" },
                Alignment.Center,
            ) { Icon(FullStar, null, Modifier.size(34.dp), if (star <= rating) Viola.cream else Viola.line) }
        }
        Text(FeedbackPage.words[(rating - 1).coerceIn(0, 4)], Modifier.fillMaxWidth().padding(top = 6.dp), style = MaterialTheme.typography.titleLarge, color = Viola.cream, textAlign = TextAlign.Center)
    }
    Panel(Modifier.fillMaxWidth()) { Field("Your words", words, onWords, hint = "Tell us what you liked, or what we can polish further.", lines = 4) }
    Text("Everyone in the workspace can read it, with your name.", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    if (onDelete != null) QuietButton("Delete your feedback", Modifier.fillMaxWidth(), Icons.Trash, Viola.late, onDelete)
}
