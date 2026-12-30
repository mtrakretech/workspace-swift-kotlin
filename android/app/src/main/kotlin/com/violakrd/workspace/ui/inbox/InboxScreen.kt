package com.violakrd.workspace.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.Applicant
import com.violakrd.workspace.core.ClientLogo
import com.violakrd.workspace.core.InboxItem
import com.violakrd.workspace.core.logoIn
import com.violakrd.workspace.core.parseWorkspaceTime
import com.violakrd.workspace.core.readsFromRight
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.profile.News
import com.violakrd.workspace.ui.stories.Segments
import com.violakrd.workspace.ui.stories.pane
import com.violakrd.workspace.ui.theme.ViolaLogo
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch
import java.time.Instant

@Composable
fun InboxScreen(person: SignedIn, openLink: (String?) -> Unit, onReview: () -> Unit, onNews: () -> Unit, onBack: () -> Unit) {
    val model = person.inbox
    val scope = rememberCoroutineScope()
    val now by rememberNow(30_000)
    var pulling by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { person.graph.shade.clear(); model.refresh(); person.approvals.refresh() }
    val room = LocalRoom.current
    val settings = person.graph.settings
    val hasNews = settings.seenNews < News.number
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Notifications", onBack = onBack) {
            if (hasNews || model.unread > 0) RoundButton(Icons.CheckAll, "Mark all as read", size = 44.dp) { settings.seenNews = News.number; model.readAll() }
        }
        PullToRefreshBox(pulling, { scope.launch { pulling = true; model.pull(); pulling = false } }) {
            if (!model.loaded) {
                if (model.error == null) Waiting() else Quiet(Icons.Offline, "Could not load your notifications", model.error, retry = { model.refresh() })
            } else InboxContent(model.items, now, person.approvals.value.orEmpty(), onReview, person.clientLogos, if (hasNews) onNews else null) { item ->
                model.read(item)
                if (!item.actionUrl.isNullOrBlank()) openLink(item.actionUrl)
            }
        }
    }
}

private enum class Kind(val title: String) { All("All"), News("News"), Reminders("Reminders") }

@Composable
fun InboxContent(items: List<InboxItem>, now: Instant, waiting: List<Applicant> = emptyList(), onReview: () -> Unit = {}, logos: List<ClientLogo> = emptyList(), onNews: (() -> Unit)? = null, onOpen: (InboxItem) -> Unit) {
    var kind by rememberSaveable { mutableStateOf(Kind.All) }
    val shown = remember(items, kind) { items.filter { kind == Kind.All || it.isReminder == (kind == Kind.Reminders) } }
    val room = LocalRoom.current
    LazyColumn(
        Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("kinds") {
            val unread = items.count { it.isUnread && it.isReminder }
            Segments(Kind.entries.map { if (it == Kind.Reminders && unread > 0) "${it.title}  $unread" else it.title }, kind.ordinal, Modifier.padding(bottom = 4.dp)) { kind = Kind.entries[it] }
        }
        if (kind != Kind.Reminders && onNews != null) item("news") { NewsCard(Modifier.animateItem(), onNews) }
        if (kind != Kind.Reminders) items(waiting, key = { "a${it.id}" }) { one ->
            Panel(Modifier.animateItem().fillMaxWidth(), onClick = onReview, padding = PaddingValues(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Portrait(one.avatarUrl, one.name, 42.dp, ring = Viola.cream)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                        Words(one.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                        Text("Awaiting approval", style = MaterialTheme.typography.bodyMedium, color = Viola.cream)
                    }
                    Icon(Icons.Right, null, Modifier.size(18.dp), Viola.quiet)
                }
            }
        }
        if (shown.isEmpty() && (waiting.isEmpty() && onNews == null || kind == Kind.Reminders)) item("empty") { if (kind == Kind.Reminders) Quiet(Icons.Alarm, "No reminders here") else Quiet(Icons.Bell, "Nothing here yet") }
        items(shown, key = { it.id }) { item ->
            val logo = remember(item, logos) { item.logoUrl ?: logos.logoIn(listOf(item.title, item.body)) }
            InboxRow(item, logo, now, Modifier.animateItem()) { onOpen(item) }
        }
    }
}

/** The first thing in Notifications after an update, until it was opened once. */
@Composable
private fun NewsCard(modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().pane(RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClick = onClick).padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(42.dp), Alignment.Center) { Icon(ViolaLogo, null, Modifier.size(26.dp), Viola.cream) }
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Text("Viola is updated", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold))
        Text("See what’s new.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    }
    Icon(Icons.Right, null, Modifier.size(17.dp), Viola.faint)
}

private val bright = Brush.linearGradient(listOf(Color(0xFF37342A), Color(0xFF262521)))
private val calm = SolidColor(Color(0xFF101011))
private val gray = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** A new one is bright with a cream edge. One that was read is gray as a whole, its logo too. */
@Composable
private fun InboxRow(item: InboxItem, logo: String?, now: Instant, modifier: Modifier, onClick: () -> Unit) {
    // A Kurdish notification stands on the right as a whole, its time too.
    val isRight = remember(item) { item.body.ifBlank { item.title }.readsFromRight }
    val isNew = item.isUnread
    Panel(modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(14.dp), fill = if (isNew) bright else calm, line = if (isNew) Viola.cream.copy(alpha = 0.38f) else Color(0x0DFFFFFF)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // The client that the notification is about, in place of the bell.
            Box(if (isNew) Modifier else Modifier.graphicsLayer { alpha = 0.5f; colorFilter = gray }) {
                if (logo != null) Logo(logo, item.title, 42.dp)
                else Box(Modifier.size(42.dp), Alignment.Center) { Icon(if (item.isReminder) Icons.Alarm else Icons.Bell, null, Modifier.size(22.dp), if (isNew) Viola.cream else Viola.faint) }
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp), if (isRight) Alignment.End else Alignment.Start) {
                Words(item.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = if (isNew) FontWeight.Bold else FontWeight.Medium), color = if (isNew) Color.White else Color(0xFF8E8E92))
                if (item.body.isNotBlank()) Words(item.body, style = MaterialTheme.typography.bodyMedium, color = if (isNew) Color(0xFFE2E0D8) else Viola.faint, maxLines = 6)
                parseWorkspaceTime(item.createdRaw)?.let { Text(Clock.distance(now, it), style = MaterialTheme.typography.labelSmall, color = if (isNew) Viola.cream else Viola.faint) }
            }
            if (isNew) Box(Modifier.padding(top = 5.dp).size(10.dp).clip(CircleShape).background(Viola.reel).semantics { contentDescription = "Unread" })
        }
    }
}
