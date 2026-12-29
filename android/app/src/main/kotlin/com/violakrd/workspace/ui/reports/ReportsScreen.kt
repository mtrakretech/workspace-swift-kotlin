package com.violakrd.workspace.ui.reports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalContext
import com.violakrd.workspace.core.productionTable
import com.violakrd.workspace.ui.calendar.logoOf
import com.violakrd.workspace.ui.planning.SmallButton
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import java.time.YearMonth
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.ReportPage
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.ChoiceRow
import com.violakrd.workspace.ui.planning.DayRange
import com.violakrd.workspace.ui.planning.DaysSheet
import com.violakrd.workspace.ui.planning.Option
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words

@Composable
fun ReportsScreen(person: SignedIn, onLate: () -> Unit, onBack: () -> Unit) {
    val model = person.reports
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(model) { model.page.refresh() }
    val context = LocalContext.current
    var saving by remember { mutableStateOf<HttpUrl?>(null) }
    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { chosen ->
        val address = saving
        if (chosen != null && address != null) person.scope.launch {
            val problem = person.graph.downloads.save(address, chosen)
            person.tell(problem ?: "The table is saved.", isProblem = problem != null)
        }
    }
    val scope = rememberCoroutineScope()
    fun print(isPackages: Boolean) {
        val page = model.page.value ?: return
        scope.launch {
            // Only the package sheet shows logos. One that does not come leaves its letters.
            val logos = if (!isPackages) emptyMap() else coroutineScope {
                page.printedPackages.map { one -> async { logoOf(person, one.logo, size = 120)?.let { one.id to it } } }.awaitAll().filterNotNull().toMap()
            }
            val paper = ReportPaper(page, isPackages, person.graph.fonts::typeface, logos)
            context.printPages(if (isPackages) "Viola Client package ${page.packageMonth}" else "Design and Video Report ${page.packageMonth}", isPortrait = true, paper.pages, paper::draw)
        }
    }
    ReportsContent(
        model.range, model.clientId, model.page.value, model.page.error, showsTeam = !person.access.isClient, onBack = onBack,
        onRange = { model.choose(range = it) }, onDays = { choosing = true }, onClient = { model.choose(clientId = it) }, onLate = onLate, onRetry = { model.page.refresh() },
        paper = { if (model.page.value != null) PaperRow(
            onData = { print(isPackages = false) }, onPackages = { print(isPackages = true) },
            onTable = if (person.access.canExportProduction) ({ val month = YearMonth.from(model.range.from); saving = person.workspace.http.productionTable(month, model.clientId); place.launch("Production Team - $month.csv") }) else null,
        ) },
    )
    if (choosing) DaysSheet(model.range, { model.choose(range = it) }) { choosing = false }
}

@Composable
fun ReportsContent(
    range: DayRange, clientId: Int?, page: ReportPage?, problem: String?, showsTeam: Boolean, onBack: () -> Unit,
    onRange: (DayRange) -> Unit, onDays: () -> Unit, onClient: (Int?) -> Unit, onLate: () -> Unit, onRetry: () -> Unit, paper: @Composable () -> Unit = {},
) {
    val room = LocalRoom.current
    // The list of clients stays while the numbers of the next choice are on their way.
    var clients by remember { mutableStateOf(emptyList<ReportPage.Choice>()) }
    LaunchedEffect(page) { if (page != null) clients = page.clients }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Reports", onBack = onBack) {
            RoundButton(Icons.Left, "Month before", size = 42.dp) { onRange(range.step(-1)) }
            RoundButton(Icons.Right, "Next month", size = 42.dp) { onRange(range.step(1)) }
            RoundButton(Icons.Calendar, "Choose the days", size = 42.dp, onClick = onDays)
        }
        LazyVerticalStaggeredGrid(
            StaggeredGridCells.Adaptive(330.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = room.calculateBottomPadding() + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalItemSpacing = 12.dp,
        ) {
            fun whole(key: String, content: @Composable () -> Unit) = item(key, span = StaggeredGridItemSpan.FullLine) { content() }
            whole("days") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(range.words, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleMedium, color = Viola.cream)
                    if (showsTeam && clients.size > 1) Panel(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), padding = PaddingValues(4.dp)) {
                        ChoiceRow("Client", listOf(Option(0, "All clients")) + clients.map { Option(it.id, it.name, it.logoUrl) }, setOf(clientId ?: 0)) { onClient(it.firstOrNull()?.takeIf { id -> id != 0 }) }
                    }
                    paper()
                }
            }
            if (page == null) {
                whole("wait") { if (problem != null) Quiet(Icons.Offline, "The report could not be loaded", problem, retry = onRetry) else Waiting() }
                return@LazyVerticalStaggeredGrid
            }
            if (problem != null) whole("old") { OldNews(problem) }
            page.lateWork?.let { late -> whole("late") { LateRow(late, onLate) } }
            item("designs") { DesignCard(page.designs) }
            item("reels") { ReelCard(page.reels) }
            if (showsTeam && page.topClients.isNotEmpty() && clientId == null) item("top") { Podium(page.topClients) }
            if (page.timeline.size > 1) item("timeline") {
                ChartPanel("Day by day") {
                    TimelineChart(page.timeline)
                    Legend(listOf(Part("Designs", 0, Viola.design), Part("Reels", 0, Viola.reel)), Modifier.padding(top = 12.dp))
                }
            }
            if (page.people.isNotEmpty()) item("people") { People(page.people) }
            if (page.recordings.isNotEmpty()) item("recordings") { Recordings(page.recordings) }
            if (page.byType.isNotEmpty()) item("types") { Kinds(page) }
            if (page.byClient.isNotEmpty() && clientId == null) item("clients") { ByClient(page.byClient) }
            if (page.clientPackages.isNotEmpty()) {
                whole("packages") {
                    Column(Modifier.padding(top = 6.dp)) {
                        SectionTitle("Packages", count = page.clientPackages.size)
                        Text("Planned work and filmed reels, against each package", Modifier.padding(start = 4.dp, top = 2.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    }
                }
                for (one in page.clientPackages) item("package-${one.id}") { PackageCard(one) }
            }
        }
    }
}

/** The same two sheets as on the website, and the filmed videos as a table for a computer. */
@Composable
fun PaperRow(onData: () -> Unit, onPackages: () -> Unit, onTable: (() -> Unit)?) = Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
    SmallButton("Print Data", Icons.Printer, onClick = onData)
    SmallButton("Print Packages", Icons.Printer, onClick = onPackages)
    if (onTable != null) SmallButton("Production CSV", Icons.Download, onClick = onTable)
}

@Composable
private fun LateRow(count: Int, onClick: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Clock, null, Modifier.size(22.dp), if (count > 0) Viola.late else Viola.done)
            Column(Modifier.weight(1f)) {
                Text("Late work", style = MaterialTheme.typography.titleMedium)
                Text(if (count == 0) "Nothing is late" else if (count == 1) "1 task is not marked done" else "$count tasks are not marked done", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            Icon(Icons.Right, null, Modifier.size(18.dp), Viola.faint)
        }
    }
}

@Composable
private fun DesignCard(designs: ReportPage.Designs) = SummaryCard(
    "Designs", Icons.Palette, Viola.design, designs.completed, designs.planned,
    listOf(Part("Done", designs.completed, Viola.design)), listOf("Done" to designs.completed, "Pending" to designs.pending),
)

@Composable
private fun ReelCard(reels: ReportPage.Reels) = SummaryCard(
    "Reels", Icons.Clapper, Viola.reel, reels.completed, reels.planned,
    listOf(Part("Posted", reels.completed, Viola.reel), Part("Edited, not posted", reels.edited, Viola.reel.copy(alpha = 0.45f))),
    listOf("Posted" to reels.completed, "Edited, not posted" to reels.edited, "Pending" to reels.pending) + if (reels.extra > 0) listOf("Extra" to reels.extra) else emptyList(),
)

@Composable
private fun SummaryCard(title: String, icon: ImageVector, color: Color, done: Int, planned: Int, parts: List<Part>, numbers: List<Pair<String, Int>>) {
    Panel(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), color)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        }
        Row(Modifier.padding(top = 8.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
            Text("$done", Modifier.alignByBaseline(), style = MaterialTheme.typography.displayMedium)
            Text("of $planned", Modifier.alignByBaseline(), style = MaterialTheme.typography.titleMedium, color = Viola.quiet)
        }
        SplitBar(parts, planned)
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(20.dp)) {
            for ((name, count) in numbers) Column {
                Text("$count", style = MaterialTheme.typography.titleMedium)
                Text(name, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
            }
        }
    }
}

@Composable
private fun ChartPanel(title: String, words: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (words != null) Text(words, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        Spacer(Modifier.height(14.dp))
        content()
    }
}

/** The first eight, and the others on request. */
@Composable
private fun <T> ColumnScope.Longest(all: List<T>, row: @Composable (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { for (one in if (open) all else all.take(8)) row(one) }
    if (all.size > 8) TextButton(onClick = { open = !open }, Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)) { Text(if (open) "Show fewer" else "Show all ${all.size}", color = Viola.cream) }
}

@Composable
private fun NamedBar(name: String, end: String, parts: List<Part>, total: Int, portrait: (@Composable () -> Unit)? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        portrait?.invoke()
        Column(Modifier.weight(1f), Arrangement.spacedBy(7.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Words(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Text(end, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
            }
            SplitBar(parts, total, height = 8.dp)
        }
    }
}

@Composable
private fun People(people: List<ReportPage.Person>) {
    val most = people.maxOf { it.total }
    ChartPanel("Work by person") {
        Longest(people) { one ->
            NamedBar(
                one.name, "${one.done} of ${one.total} done",
                listOf(Part("Designs", one.designs, Viola.design), Part("Reels", one.reels, Viola.reel), Part("Other", one.other, Viola.faint)), most,
            ) { Portrait(one.avatar, one.name, 34.dp) }
        }
        Legend(
            listOf(Part("Designs", 0, Viola.design), Part("Reels", 0, Viola.reel)) + if (people.any { it.other > 0 }) listOf(Part("Other", 0, Viola.faint)) else emptyList(),
            Modifier.padding(top = 16.dp),
        )
    }
}

@Composable
private fun Recordings(rows: List<ReportPage.Recordings>) {
    val most = rows.maxOf { it.filmed }
    ChartPanel("Filmed videos", "Named recordings inside these days") {
        Longest(rows) { one ->
            val edited = maxOf(0, one.edited - one.posted)
            NamedBar(
                one.name, "${one.filmed} filmed",
                listOf(Part("Posted", one.posted, Viola.done), Part("Edited", edited, EditedColor), Part("Filmed", maxOf(0, one.filmed - one.posted - edited), Viola.reel)), most,
            )
        }
        Legend(listOf(Part("Posted", 0, Viola.done), Part("Edited, not posted", 0, EditedColor), Part("Only filmed", 0, Viola.reel)), Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun Kinds(page: ReportPage) {
    val types = page.byType
    val (designs, reels, both) = page.phases
    ChartPanel("Kinds of work") {
        Longest(types) { NamedBar(it.name, "${it.count}", listOf(Part(it.name, it.count, colorOf(it))), types.maxOf { one -> one.count }) }
        if (designs + reels + both > 0) {
            val parts = listOf(Part("Posting", designs, Viola.design), Part("Production", reels, Viola.reel), Part("Preparing and posting", both, BothColor))
            HorizontalDivider(Modifier.padding(vertical = 16.dp), color = Viola.lineSoft)
            SplitBar(parts, designs + reels + both)
            Legend(parts.filter { it.count > 0 }, Modifier.padding(top = 12.dp), counts = true)
        }
    }
}

private fun colorOf(type: ReportPage.Amount): Color = when {
    type.name.contains("design", ignoreCase = true) -> Viola.design
    type.name.contains("reel", ignoreCase = true) || type.name.contains("video", ignoreCase = true) -> Viola.reel
    else -> type.color?.takeIf { Regex("#[0-9a-fA-F]{6}").matches(it) }?.let { Color(android.graphics.Color.parseColor(it)) } ?: Viola.cream
}

@Composable
private fun ByClient(clients: List<ReportPage.Amount>) = ChartPanel("Calendar tasks by client") {
    Longest(clients) { NamedBar(it.name, "${it.count}", listOf(Part("tasks", it.count, Viola.cream)), clients.maxOf { one -> one.count }) }
}

/** The five clients with the most planned work. The first three stand on steps. */
@Composable
private fun Podium(top: List<ReportPage.TopClient>) = ChartPanel("Top clients", "By planned designs, reels and stories") {
    val steps = listOf(1 to 74.dp, 0 to 104.dp, 2 to 54.dp).filter { it.first < top.size }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        for ((place, height) in steps) Step(top[place], place + 1, height, Modifier.weight(1f))
    }
    if (top.size > 3) Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
        for ((place, one) in top.withIndex().drop(3)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${place + 1}", Modifier.width(16.dp), style = MaterialTheme.typography.titleSmall, color = Viola.quiet)
            Portrait(one.logo, one.name, 34.dp)
            Words(one.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Text("${one.designs} · ${one.reels} · ${one.stories}", Modifier.semantics { contentDescription = one.words }, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
        }
    }
}

private val ReportPage.TopClient.words get() = "$designs designs, $reels reels, $stories stories"

@Composable
private fun Step(client: ReportPage.TopClient, place: Int, height: Dp, modifier: Modifier) {
    val color = listOf(Viola.cream, Color(0xFFC9CDD2), Color(0xFFCB9A6B))[place - 1]
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = "Place $place, ${client.name}, ${client.words}" }, horizontalAlignment = Alignment.CenterHorizontally) {
        Portrait(client.logo, client.name, if (place == 1) 62.dp else 50.dp, Modifier.clearAndSetSemantics {}, ring = color)
        Words(client.name, Modifier.padding(top = 6.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Column(
            Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 8.dp, bottomEnd = 8.dp))
                .background(Brush.verticalGradient(listOf(color.copy(alpha = 0.32f), color.copy(alpha = 0.06f)))).padding(top = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("$place", style = MaterialTheme.typography.titleLarge, color = color)
            Text("${client.designs} · ${client.reels} · ${client.stories}", style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
        }
    }
}

@Composable
private fun PackageCard(one: ReportPage.Package) {
    Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(58.dp), Alignment.Center) {
                CircularProgressIndicator(
                    progress = { one.progress / 100f }, modifier = Modifier.fillMaxSize().clearAndSetSemantics {},
                    color = if (one.isCovered) Viola.done else Viola.cream, trackColor = Viola.line, strokeWidth = 3.dp,
                )
                Portrait(one.logo, one.name, 46.dp)
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words(one.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    if (one.isCovered) Icon(Icons.Done, "The package is covered", Modifier.size(20.dp), Viola.done)
                    else if (one.hasPackage) Text("${one.progress}%", style = MaterialTheme.typography.titleSmall)
                }
                if (!one.hasPackage) Text("No package set", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                else Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for ((name, count) in listOf("Designs" to one.designs, "Reels" to one.reels, "Stories" to one.stories)) if (count.quota > 0 || count.scheduled > 0)
                        Text("$name ${count.scheduled}/${count.quota}", style = MaterialTheme.typography.bodySmall, color = if (count.scheduled >= count.quota) Viola.done else Viola.quiet)
                }
            }
        }
    }
}
