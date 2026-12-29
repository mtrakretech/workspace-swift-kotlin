package com.violakrd.workspace.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.Applicant
import com.violakrd.workspace.core.Finding
import com.violakrd.workspace.core.InboxItem
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.core.parseWorkspaceTime
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

@Composable
fun InboxScreen(person: SignedIn, openLink: (String?) -> Unit, onReview: () -> Unit, onBack: () -> Unit) {
    val model = person.inbox
    val scope = rememberCoroutineScope()
    val now by rememberNow(30_000)
    var pulling by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { person.graph.shade.clear(); model.refresh(); person.approvals.refresh() }
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Notifications", onBack = onBack) {
            if (model.unread > 0) RoundButton(Icons.CheckAll, "Mark all as read", size = 42.dp, onClick = model::readAll)
        }
        PullToRefreshBox(pulling, { scope.launch { pulling = true; model.pull(); pulling = false } }) {
            if (!model.loaded) {
                if (model.error == null) Waiting() else Quiet(Icons.Offline, "Could not load your notifications", model.error, retry = { model.refresh() })
            } else InboxContent(model.items, now, person.approvals.value.orEmpty(), onReview) { item ->
                model.read(item)
                if (!item.actionUrl.isNullOrBlank()) openLink(item.actionUrl)
            }
        }
    }
}

private enum class Kind(val title: String) { News("Notifications"), Reminders("Reminders") }

@Composable
fun InboxContent(items: List<InboxItem>, now: Instant, waiting: List<Applicant> = emptyList(), onReview: () -> Unit = {}, onOpen: (InboxItem) -> Unit) {
    var kind by remember { mutableStateOf(Kind.News) }
    val shown = items.filter { it.isReminder == (kind == Kind.Reminders) }
    val room = LocalRoom.current
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, room.calculateBottomPadding() + 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("kinds") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (one in Kind.entries) FilterChip(
                    one == kind, { kind = one }, { Text(one.title + (items.count { it.isUnread && it.isReminder == (one == Kind.Reminders) }.takeIf { it > 0 }?.let { "  $it" } ?: "")) }, shape = CircleShape,
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Viola.cream, selectedLabelColor = Viola.onCream),
                )
            }
        }
        if (kind == Kind.News) items(waiting, key = { "a${it.id}" }) { one ->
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
        if (shown.isEmpty() && (waiting.isEmpty() || kind == Kind.Reminders)) item("empty") { if (kind == Kind.Reminders) Quiet(Icons.Alarm, "No reminders here") else Quiet(Icons.Bell, "Nothing here yet") }
        items(shown, key = { it.id }) { item -> InboxRow(item, now, Modifier.animateItem()) { onOpen(item) } }
    }
}

@Composable
private fun InboxRow(item: InboxItem, now: Instant, modifier: Modifier, onClick: () -> Unit) {
    Panel(modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (item.logoUrl != null) Portrait(item.logoUrl, item.title, 42.dp)
            else Box(Modifier.size(42.dp).clip(CircleShape).background(Viola.cream.copy(alpha = 0.1f)), Alignment.Center) {
                Icon(if (item.isReminder) Icons.Alarm else Icons.Bell, null, Modifier.size(20.dp), Viola.cream)
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Words(item.title, style = MaterialTheme.typography.titleSmall, color = if (item.isUnread) Viola.text else Viola.quiet)
                if (item.body.isNotBlank()) Words(item.body, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, maxLines = 6)
                parseWorkspaceTime(item.createdRaw)?.let { Text(Clock.distance(now, it), style = MaterialTheme.typography.labelSmall, color = Viola.faint) }
            }
            if (item.isUnread) Box(Modifier.padding(top = 6.dp).size(9.dp).clip(CircleShape).background(Viola.reel))
        }
    }
}

@Composable
fun SearchScreen(person: SignedIn, openLink: (String?) -> Unit, onBack: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Finding>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(text) {
        problem = null
        if (text.trim().length < 2) {
            found = null
            return@LaunchedEffect
        }
        // Waits for a pause in the typing.
        delay(300)
        try {
            found = person.workspace.search(text)
        } catch (_: WorkspaceError.SignedOut) {
            person.expired()
        } catch (error: WorkspaceError) {
            problem = error.message
        }
    }
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding()).imePadding()) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            RoundButton(Icons.Back, "Back", size = 46.dp, onClick = onBack)
            OutlinedTextField(
                text, { text = it.take(100) }, Modifier.weight(1f).focusRequester(focus), placeholder = { Text("Clients, tasks, files", color = Viola.faint) },
                leadingIcon = { Icon(Icons.Search, null, Modifier.size(20.dp), Viola.quiet) }, singleLine = true, shape = CircleShape,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Viola.cream, unfocusedBorderColor = Viola.line, cursorColor = Viola.cream),
            )
        }
        SearchContent(found, problem, openLink)
    }
}

@Composable
fun SearchContent(found: List<Finding>?, problem: String?, openLink: (String?) -> Unit) {
    val room = LocalRoom.current
    LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, room.calculateBottomPadding() + 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            problem != null -> item { Quiet(Icons.Offline, "Search did not work", problem) }
            found == null -> item { Quiet(Icons.Search, "Find anything", "Type at least two letters.") }
            found.isEmpty() -> item { Quiet(Icons.Search, "Nothing found") }
            else -> for ((category, items) in found.groupBy { it.category }) {
                item("c$category") { SectionTitle(category, Modifier.padding(top = 8.dp), items.size) }
                items(items, key = { it.id }) { one ->
                    Panel(Modifier.fillMaxWidth(), onClick = { openLink(one.link) }, padding = PaddingValues(14.dp)) {
                        Words(one.title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                        if (one.subtitle.isNotBlank()) Words(one.subtitle, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 2)
                    }
                }
            }
        }
    }
}
