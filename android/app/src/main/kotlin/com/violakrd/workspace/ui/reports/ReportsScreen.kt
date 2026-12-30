package com.violakrd.workspace.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import com.violakrd.workspace.ui.spaces.MenuItem
import androidx.compose.ui.platform.LocalContext
import com.violakrd.workspace.core.productionTable
import com.violakrd.workspace.ui.calendar.logoOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.ReportPage
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.ChoiceSheet
import com.violakrd.workspace.ui.planning.DayRange
import com.violakrd.workspace.ui.planning.DaysSheet
import com.violakrd.workspace.ui.planning.Option
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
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
    val save = rememberSaver(person)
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
        paper = { if (model.page.value != null) PaperMenu(
            onData = { print(isPackages = false) }, onPackages = { print(isPackages = true) },
            onTable = if (person.access.canExportProduction) ({ val month = YearMonth.from(model.range.from); save(person.workspace.http.productionTable(month, model.clientId), "Production Team - $month.csv") }) else null,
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
        Header("Reports", onBack = onBack) { paper() }
        LazyVerticalStaggeredGrid(
            StaggeredGridCells.Adaptive(330.dp), Modifier.reachesUp().fillMaxSize(),
            contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalItemSpacing = 12.dp,
        ) {
            fun whole(key: String, content: @Composable () -> Unit) = item(key, span = StaggeredGridItemSpan.FullLine) { content() }
            whole("days") { Filters(range, clientId, if (showsTeam && clients.size > 1) clients else emptyList(), onRange, onDays, onClient) }
            if (page == null) {
                whole("wait") { if (problem != null) Quiet(Icons.Offline, "The report could not be loaded", problem, retry = onRetry) else Waiting() }
                return@LazyVerticalStaggeredGrid
            }
            if (problem != null) whole("old") { OldNews(problem) }
            whole("designs") { WorkCard("Designs", Icons.Palette, DesignBar, page.designs.planned, page.designs.completed, null, page.designs.pending) }
            whole("reels") { WorkCard("Reels", Icons.Clapper, ReelBar, page.reels.planned, page.reels.completed, page.reels.edited, page.reels.pending, page.reels.extra) }
            page.lateWork?.let { late -> whole("late") { LateRow(late, onLate) } }
            fun heading(name: String) = whole("heading-$name") { Text(name, Modifier.padding(start = 4.dp, top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge) }
            if (page.timeline.size > 1) {
                heading("Day by day")
                whole("timeline") {
                    ChartPanel("Timeline") {
                        TimelineChart(page.timeline)
                        Legend(listOf(Part("Design tasks", 0, DesignBar), Part("Reel tasks", 0, ReelBar)), Modifier.padding(top = 14.dp))
                    }
                }
            }
            if (page.people.isNotEmpty()) { heading("Team"); whole("people") { People(page.people) } }
            val (designs, reels, both) = page.phases
            val hasPhases = designs + reels + both > 0
            if (page.recordings.isNotEmpty() || page.byType.isNotEmpty() || hasPhases) heading("Work")
            if (page.recordings.isNotEmpty()) item("recordings") { Recordings(page.recordings) }
            if (hasPhases) item("phases") {
                val parts = listOf(Part("Design tasks", designs, DesignBar), Part("Both phases", both, BothColor), Part("Reel tasks", reels, ReelBar))
                ChartPanel("Task distribution by phase") { PartBar(parts, 0, Modifier.padding(top = 4.dp), 16.dp); Legend(parts, Modifier.padding(top = 14.dp), counts = true) }
            }
            if (page.byType.isNotEmpty()) item("types") { ChartPanel("Top work types") { ShareRows(page.byType.map { Part(it.name, it.count, colorOf(it)) }) } }
            val hasTop = showsTeam && page.topClients.isNotEmpty() && clientId == null
            val hasShares = page.byClient.isNotEmpty() && clientId == null
            if (hasTop || hasShares || page.clientPackages.isNotEmpty()) heading("Clients")
            if (hasTop) whole("top") { Podium(page.topClients) }
            if (page.clientPackages.isNotEmpty()) whole("packages") { Packages(page.clientPackages, page.packageMonth) }
            if (hasShares) whole("clients") { ChartPanel("Calendar tasks by client") { ShareRows(page.byClient.map { Part(it.name, it.count, serverColor(it.brand) ?: Viola.quiet) }) } }
        }
    }
}

/** The days and the client of the whole page, on one card. */
@Composable
private fun Filters(range: DayRange, clientId: Int?, clients: List<ReportPage.Choice>, onRange: (DayRange) -> Unit, onDays: () -> Unit, onClient: (Int?) -> Unit) {
    val shape = RoundedCornerShape(27.dp)
    val view = LocalView.current
    var opens by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(shape).background(Color(0xFF1B1C1E)).border(1.dp, Viola.line, shape)) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            MonthStep(Icons.Left, "Month before") { onRange(range.step(-1)) }
            Row(
                Modifier.weight(1f).clip(CircleShape).clickable(onClickLabel = "Choose the days", role = Role.Button) { view.tick(); onDays() }.heightIn(min = 54.dp),
                Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
            ) {
                Text(range.words, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 2)
                Icon(Icons.Down, null, Modifier.size(14.dp), Viola.cream)
            }
            MonthStep(Icons.Right, "Next month") { onRange(range.step(1)) }
        }
        if (clients.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(Color(0x14FFFFFF)))
            val chosen = clients.firstOrNull { it.id == clientId }
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Choose a client", role = Role.Button) { view.tick(); opens = true }.heightIn(min = 52.dp).padding(horizontal = 20.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                if (chosen != null) Logo(chosen.logoUrl, chosen.name, 28.dp, Modifier.clearAndSetSemantics {}) else Icon(Icons.People, null, Modifier.size(20.dp), Viola.cream)
                Words(chosen?.name ?: "All clients", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Icon(Icons.Down, null, Modifier.size(16.dp), Viola.quiet)
            }
        }
    }
    if (opens) ChoiceSheet("Client", listOf(Option(0, "All clients")) + clients.map { Option(it.id, it.name, it.logoUrl, isClient = true) }, setOf(clientId ?: 0), 1, { onClient(it.firstOrNull()?.takeIf { id -> id != 0 }) }) { opens = false }
}

/** The same two sheets as on the website, and the filmed videos as a table for a computer, behind one button. */
@Composable
fun PaperMenu(onData: () -> Unit, onPackages: () -> Unit, onTable: (() -> Unit)?) = Box {
    var opens by remember { mutableStateOf(false) }
    RoundButton(Icons.Printer, "Print or save", size = 42.dp, tint = Viola.cream) { opens = true }
    DropdownMenu(opens, { opens = false }, shape = MaterialTheme.shapes.medium, containerColor = Color(0xFF26282B)) {
        MenuItem("Print Data", Icons.Printer) { opens = false; onData() }
        MenuItem("Print Packages", Icons.Printer) { opens = false; onPackages() }
        if (onTable != null) MenuItem("Production CSV", Icons.Table) { opens = false; onTable() }
    }
}

@Composable
private fun LateRow(count: Int, onClick: () -> Unit) {
    val color = if (count > 0) ReelBar else DoneBar
    Panel(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(14.dp), fill = SolidColor(color.copy(alpha = 0.11f)), line = color.copy(alpha = 0.3f)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (count > 0) Icons.Clock else Icons.Done, null, Modifier.size(22.dp), color)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text("Late work", style = MaterialTheme.typography.titleSmall)
                Text(if (count == 0) "Nothing is late" else if (count == 1) "1 task is not marked done" else "$count tasks are not marked done", style = MaterialTheme.typography.bodySmall, color = Color(0xFFC9C9CE))
            }
            Icon(Icons.Right, null, Modifier.size(18.dp), color)
        }
    }
}

/** Designs or reels at one look: how far they are, and what is done and what is open. [edited] is a part of what is pending. */
@Composable
private fun WorkCard(title: String, icon: ImageVector, color: Color, planned: Int, completed: Int, edited: Int?, pending: Int, extra: Int = 0) = Panel(Modifier.fillMaxWidth()) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Row(Modifier.semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(20.dp), color)
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Row(Modifier.clearAndSetSemantics { contentDescription = "$planned planned" }, Arrangement.spacedBy(7.dp)) {
                Text("${counting(planned)}", Modifier.alignByBaseline(), style = MaterialTheme.typography.displaySmall.copy(fontSize = 38.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold))
                Text("planned", Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            }
            if (extra > 0) Text("$extra more ${if (extra == 1) "reel" else "reels"} than planned", style = MaterialTheme.typography.bodySmall, color = color)
        }
        DoneRing(completed, planned, color, 86.dp)
    }
    PartBar(listOf(Part("Completed", completed, DoneBar), Part("Edited", minOf(edited ?: 0, pending), EditedColor)), planned, Modifier.padding(top = 16.dp))
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
        for ((name, count, dot) in listOfNotNull(Triple("Completed", completed, DoneBar), edited?.let { Triple("Edited, not posted", it, EditedColor) }, Triple("Pending", pending, Color(0xFF77777F)))) {
            Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = "$name: $count" }, Arrangement.spacedBy(3.dp)) {
                Text("${counting(count)}", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { Box(Modifier.padding(top = 5.dp).size(7.dp).clip(CircleShape).background(dot)); Text(name, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 2) }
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

/** Everybody on a line: their designs and reels, and how much of all their work is done. */
@Composable
private fun People(people: List<ReportPage.Person>) = ChartPanel("Work by employee", "${people.sumOf { it.done }} completed, ${people.sumOf { maxOf(0, it.total - it.done) }} pending") {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        for (one in people) Row(
            Modifier.clearAndSetSemantics { contentDescription = "${one.name}: ${one.designs} designs, ${one.reels} reels" + (if (one.other > 0) ", ${one.other} other" else "") + ", ${one.done} of ${one.total} done" },
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Portrait(one.avatar, one.name, 40.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(7.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words(one.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text("${one.done} of ${one.total} done", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                }
                PartBar(listOf(Part("Done", one.done, DoneBar)), one.total, height = 7.dp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Dotted("${one.designs} ${if (one.designs == 1) "design" else "designs"}", DesignBar)
                    Dotted("${one.reels} ${if (one.reels == 1) "reel" else "reels"}", ReelBar)
                    if (one.other > 0) Dotted("${one.other} other", Viola.quiet)
                }
            }
        }
    }
}

@Composable
private fun Dotted(words: String, color: Color) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(7.dp).clip(CircleShape).background(color))
    Text(words, style = MaterialTheme.typography.bodySmall, color = Color(0xFFD0D0D4))
}

@Composable
private fun Recordings(rows: List<ReportPage.Recordings>) = ChartPanel("XAM", "Saved, named recordings within the selected dates") {
    BarGroups(rows.map { BarRow(it.name, listOf(it.filmed, it.edited, it.posted), "${it.name}: ${it.filmed} recorded, ${it.edited} edited, ${it.posted} posted") }, listOf(ReelBar, EditedColor, DoneBar))
    Legend(listOf(Part("Recorded", 0, ReelBar), Part("Edited", 0, EditedColor), Part("Posted", 0, DoneBar)), Modifier.padding(top = 14.dp))
}

private fun colorOf(type: ReportPage.Amount): Color = when {
    type.name.contains("design", ignoreCase = true) -> DesignBar
    type.name.contains("reel", ignoreCase = true) || type.name.contains("video", ignoreCase = true) -> ReelBar
    else -> serverColor(type.color) ?: Viola.cream
}

private fun serverColor(words: String?): Color? = words?.takeIf { Regex("#[0-9a-fA-F]{6}").matches(it) }?.let { Color(android.graphics.Color.parseColor(it)) }

private val soft = Color(0xFFA5A8B2)

/** The five clients with the most planned work. The first three stand on steps that rise one after the other. */
@Composable
private fun Podium(top: List<ReportPage.TopClient>) = ChartPanel("Top clients", "Ranked by total designs, reels and stories") {
    val (time, seen) = rememberArrival(top)
    Row(seen.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        for ((place, height, delay) in listOf(Triple(1, 96, 0.08f), Triple(0, 120, 0.2f), Triple(2, 80, 0.32f))) if (place < top.size) Step(top[place], place + 1, height.dp, delay, time, Modifier.weight(1f))
    }
    if (top.size > 3) Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(12.dp)) {
        for ((place, one) in top.withIndex().drop(3)) Row(Modifier.clearAndSetSemantics { contentDescription = one.words(place + 1) }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text("${place + 1}", Modifier.width(16.dp), style = MaterialTheme.typography.titleSmall, color = Viola.quiet)
            Logo(one.logo, one.name, 34.dp)
            Words(one.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Amounts(one, Modifier.width(124.dp))
        }
    }
}

private fun ReportPage.TopClient.words(place: Int) = "Place $place, $name, $designs designs, $reels reels, $stories stories"

@Composable
private fun Amounts(one: ReportPage.TopClient, modifier: Modifier) = Row(modifier) {
    for ((name, count) in listOf("Designs" to one.designs, "Reels" to one.reels, "Stories" to one.stories)) Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
        Text(name, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.sp), color = soft, maxLines = 1, softWrap = false)
        Text("${counting(count)}", style = MaterialTheme.typography.titleSmall, color = Color(0xFFF3F1E9))
    }
}

@Composable
private fun Step(client: ReportPage.TopClient, place: Int, height: Dp, delay: Float, time: State<Float>, modifier: Modifier) {
    val isFirst = place == 1
    val cream = Color(0xFFEFE7BC)
    val shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    Column(modifier.clearAndSetSemantics { contentDescription = client.words(place) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Logo(client.logo, client.name, 46.dp)
        Words(client.name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, align = TextAlign.Center)
        Amounts(client, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp))
        Box(Modifier.fillMaxWidth().height(height), Alignment.Center) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val part = Glide.transform(((time.value - delay) / 0.7f).coerceIn(0f, 1f))
                    alpha = part; scaleY = 0.12f + 0.88f * part; transformOrigin = TransformOrigin(0.5f, 1f)
                }.clip(shape).background(Brush.verticalGradient(if (isFirst) listOf(Color(0xFFF3ECC3), Color(0xFFBDB17C)) else listOf(cream.copy(alpha = 0.125f), cream.copy(alpha = 0.03f))))
                    .border(0.75.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (isFirst) 0.5f else 0.14f), Color.Transparent)), shape),
            )
            Text(
                "$place", Modifier.graphicsLayer { val part = ((time.value - 0.65f) / 0.3f).coerceIn(0f, 1f); alpha = part; translationY = (1 - part) * 5.dp.toPx() },
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = if (isFirst) Color(0xFF202217) else cream,
            )
        }
    }
}

/** How far every client's package is, as a ring around the logo. */
@Composable
private fun Packages(all: List<ReportPage.Package>, days: String) = ChartPanel("Clients data", "$days · Scheduled work and saved reels") {
    BoxWithConstraints {
        val across = if (all.size == 1 || isLargeText) 1 else if (maxWidth > 600.dp) 4 else 2
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            all.chunked(across).forEachIndexed { line, row ->
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                    row.forEachIndexed { place, one -> key(one.id) { PackageCard(one, (line * across + place) % 5 * 70, Modifier.weight(1f).fillMaxHeight()) } }
                    repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun PackageCard(one: ReportPage.Package, delay: Int, modifier: Modifier) {
    val part = one.progress.coerceIn(0, 100) / 100f
    val isOnWay = one.hasPackage && part > 0 && part < 1
    val (time, seen) = rememberArrival(one.id, 1.6f + delay / 1000f, once = true)
    val shape = RoundedCornerShape(18.dp)
    val words = "${one.name}, " + if (one.hasPackage) "${one.progress} percent of the package, ${one.designs.scheduled} of ${one.designs.quota} designs, ${one.reels.scheduled} of ${one.reels.quota} reels, ${one.stories.scheduled} of ${one.stories.quota} stories" else "no package set"
    Column(
        modifier.clip(shape).background(Viola.inset).border(1.dp, if (one.isCovered) DoneBar.copy(alpha = 0.35f) else Color(0x12FFFFFF), shape)
            .clearAndSetSemantics { contentDescription = words }.padding(horizontal = 10.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(seen.size(80.dp), Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.size(70.dp)) {
                val line = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(RestColor, style = line)
                // A round end would leave a dot where nothing is planned.
                val shown = part * Glide.transform(((time.value - delay / 1000f) / 1.6f).coerceIn(0f, 1f))
                if (shown > 0) drawArc(if (part < 1) DesignBar else DoneBar, -90f, 360 * shown, false, style = line)
            }
            Logo(one.logo, one.name, 46.dp)
        }
        Words(one.name, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, align = TextAlign.Center)
        Text(
            if (!one.hasPackage) "No package set" else if (one.isCovered) "Package covered" else "${counting(one.progress, wait = delay)}% of the way",
            Modifier.padding(top = 5.dp, bottom = 10.dp), style = MaterialTheme.typography.labelSmall, color = if (one.isCovered) DoneBar else if (isOnWay) DesignBar else soft,
        )
        Spacer(Modifier.weight(1f))
        Row {
            for ((name, count) in listOf("Designs" to one.designs, "Reels" to one.reels, "Stories" to one.stories)) Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                val small = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.sp)
                Text(name, style = small, color = soft, maxLines = 1, softWrap = false)
                Text("${counting(count.scheduled, wait = delay)} / ${count.quota}", style = small, color = Color(0xFFF3F1E9), maxLines = 1, softWrap = false)
            }
        }
    }
}
