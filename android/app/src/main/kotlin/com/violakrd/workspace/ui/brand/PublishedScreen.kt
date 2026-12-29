package com.violakrd.workspace.ui.brand

import com.violakrd.workspace.ui.parts.tight
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.YearMonth

class PublishedActions(val onClient: (String) -> Unit = {}, val onMonth: (YearMonth) -> Unit = {}, val onPost: (String) -> Unit = {}, val onTable: (() -> Unit)? = null, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {})

/** What was published for a client in a month, for the people who may only read. */
@Composable
fun PublishedScreen(person: SignedIn, onBack: () -> Unit) {
    val work = remember { Remote(person) { person.workspace.monthly.published(person.access) } }
    var client by rememberSaveable { mutableStateOf<String?>(null) }
    var month by rememberSaveable { mutableStateOf(YearMonth.now(WorkspaceZone).toString()) }
    val browser = LocalUriHandler.current
    val keep = rememberKeeper(person)
    LaunchedEffect(Unit) { work.refresh() }
    val shown = work.value?.let { all -> all.firstOrNull { it.id == client } ?: all.firstOrNull() }
    PublishedContent(work.value, work.error, shown?.id, YearMonth.parse(month), showsClients = !person.access.isClient, PublishedActions(
        { client = it }, { month = "$it" }, { runCatching { browser.openUri(it) } },
        if (person.access.can("workspace-reports-export")) ({
            val posts = shown?.inMonth(YearMonth.parse(month)).orEmpty()
            keep {
                val saved = person.graph.downloads.keep("monthly-report-$month.csv", posts.asTable().toByteArray())
                if (saved == null) person.tell("This file could not be saved.", isProblem = true) else person.tell("Saved to Downloads/Viola: $saved")
            }
        }) else null, { work.refresh() }, onBack,
    ))
}

@Composable
fun PublishedContent(work: List<PublishedWork>?, problem: String?, client: String?, month: YearMonth, showsClients: Boolean, actions: PublishedActions) {
    val report = work?.firstOrNull { it.id == client }
    val posts = remember(report, month) { report?.inMonth(month).orEmpty() }
    ListPage("Monthly Report", actions.onBack, { if (actions.onTable != null && posts.isNotEmpty()) RoundButton(Icons.Download, "Download CSV", size = 44.dp, tint = Viola.cream, onClick = actions.onTable) }) {
        if (work == null) { item { Loaded(work, problem, "The reports", actions.onRetry) {} }; return@ListPage }
        if (problem != null) item("old") { OldNews(problem) }
        if (report == null) { item { Quiet(Icons.Chart, "No reports yet", "No reports are linked to your clients yet. Ask your admin to link them.") }; return@ListPage }
        item("filter") {
            Panel(Wide) {
                if (showsClients) PickRow("Client", work.map { it.id to it.name }, report.id, actions.onClient)
                MonthRow(month, actions.onMonth)
                Words("Published content for ${report.name}", Modifier.padding(top = 6.dp, start = 12.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
        }
        item("numbers") {
            val reels = posts.count { it.isReel }
            Row(Wide, Arrangement.spacedBy(10.dp)) {
                for ((name, number) in listOf("Published" to posts.size, "Reels" to reels, "Other posts" to posts.size - reels)) Panel(Modifier.weight(1f), padding = PaddingValues(14.dp)) {
                    Text("$number", style = MaterialTheme.typography.headlineMedium, color = Viola.cream)
                    Text(name, style = MaterialTheme.typography.bodySmall.copy(fontSize = tight(12, 1.4f)), color = Viola.quiet)
                }
            }
        }
        if (posts.isEmpty()) item { Quiet(Icons.Calendar, "No published posts this month", "Choose another month to view your published content.") }
        itemsIndexed(posts, key = { place, _ -> place }) { _, post ->
            val link = post.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            Panel(Wide, onClick = link?.let { { actions.onPost(it) } }, padding = PaddingValues(14.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Icon(if (post.isReel) Icons.Clapper else Icons.Picture, null, Modifier.size(20.dp), Viola.cream)
                    Column(Modifier.weight(1f)) {
                        Text(post.format.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall)
                        Text(listOfNotNull(post.day?.format(Clock.day), post.platform?.ifBlank { null }?.replaceFirstChar { it.uppercase() }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    }
                    if (link != null) Icon(Icons.Outside, "View post", Modifier.size(18.dp), Viola.quiet)
                }
            }
        }
    }
}

/** A month with a step to each side. */
@Composable
internal fun MonthRow(month: YearMonth, onChange: (YearMonth) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    RoundButton(Icons.Left, "Previous month", size = 44.dp) { onChange(month.minusMonths(1)) }
    Text(month.format(Clock.month), style = MaterialTheme.typography.titleMedium)
    RoundButton(Icons.Right, "Next month", size = 44.dp) { onChange(month.plusMonths(1)) }
}
