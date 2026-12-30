package com.violakrd.workspace.ui.reports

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
        paper = { if (model.page.value != null) PaperRow(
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
                        ChoiceRow("Client", listOf(Option(0, "All clients")) + clients.map { Option(it.id, it.name, it.logoUrl, isClient = true) }, setOf(clientId ?: 0)) { onClient(it.firstOrNull()?.takeIf { id -> id != 0 }) }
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
            whole("designs") { ToneTiles("Designs", Icons.Palette, Viola.design, listOf(Tile("Total designs", page.designs.planned, Tone.Design), Tile("Completed designs", page.designs.completed, Tone.Done), Tile("Pending designs", page.designs.pending, Tone.Pending))) }
            whole("reels") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToneTiles("Reels", Icons.Clapper, ReelColor, listOf(
                        Tile("Total reels", page.reels.planned, Tone.Reel), Tile("Completed reels", page.reels.completed, Tone.Done),
                        Tile("Edited, not posted", page.reels.edited, Tone.Edited), Tile("Pending reels", page.reels.pending, Tone.Pending),
                    ))
                    if (page.reels.extra > 0) Text("${page.reels.extra} more ${if (page.reels.extra == 1) "reel" else "reels"} than planned", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                }
            }
            if (showsTeam && page.topClients.isNotEmpty() && clientId == null) item("top") { Podium(page.topClients) }
            if (page.recordings.isNotEmpty()) item("recordings") { Recordings(page.recordings) }
            if (page.people.isNotEmpty()) item("people") { People(page.people) }
            if (page.timeline.size > 1) item("timeline") {
                ChartPanel("Daily timeline") {
                    TimelineChart(page.timeline)
                    Legend(listOf(Part("Design tasks", 0, Viola.design), Part("Reel tasks", 0, ReelColor)), Modifier.padding(top = 14.dp))
                }
            }
            val (designs, reels, both) = page.phases
            if (designs + reels + both > 0) item("phases") { Sliced("Task distribution by phase", Slices.Ring, listOf(Part("Design tasks", designs, Viola.design), Part("Both phases", both, BothColor), Part("Reel tasks", reels, ReelColor))) }
            if (page.byType.isNotEmpty()) item("types") { Sliced("Top work types", Slices.Polar, page.byType.map { Part(it.name, it.count, colorOf(it)) }) }
            if (page.byClient.isNotEmpty() && clientId == null) item("clients") { Sliced("Calendar tasks by client", Slices.Pie, page.byClient.map { Part(it.name, it.count, serverColor(it.brand) ?: Color(0xFF737373)) }) }
            if (page.people.isNotEmpty()) item("ratio") { Ratio(page.people) }
            if (page.clientPackages.isNotEmpty()) whole("packages") { Packages(page.clientPackages, page.packageMonth) }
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

/** The website's colours for a number: from, to, the line, and the number itself. */
private enum class Tone(val from: Color, val to: Color, val line: Color, val number: Color) {
    Design(Color(0xFF574400), Color(0xFF292000), Color(0xFFFACC15), Color.White),
    Reel(Color(0xFF5C1428), Color(0xFF2C0A15), Color(0xFFFB7185), Color.White),
    Done(Color(0xFF064D38), Color(0xFF03271E), Color(0xFF34D399), Color(0xFF9AF0CA)),
    Edited(Color(0xFF17407A), Color(0xFF10233F), Color(0xFF3B82F6), Color(0xFFA9CEFF)),
    Pending(Color(0xFF43206B), Color(0xFF211035), Color(0xFFA78BFA), Color(0xFFDEC7FF)),
}
private class Tile(val name: String, val count: Int, val tone: Tone)

/** The numbers of designs or of reels, each on a colour of its own. */
@Composable
private fun ToneTiles(title: String, icon: ImageVector, color: Color, tiles: List<Tile>) = BoxWithConstraints(Modifier.padding(top = 8.dp)) {
    val across = if (isLargeText || tiles.size == 4 && maxWidth < 600.dp) 2 else tiles.size
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(horizontal = 2.dp).semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), color)
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        tiles.chunked(across).forEachIndexed { line, row ->
            Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                row.forEachIndexed { place, one -> ToneTile(one, line * across + place, Modifier.weight(1f).fillMaxHeight()) }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ToneTile(one: Tile, place: Int, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.arriving(place).heightIn(min = 100.dp).clip(shape).background(Brush.linearGradient(listOf(one.tone.from, one.tone.to))).border(1.dp, one.tone.line.copy(alpha = 0.6f), shape)
            .clearAndSetSemantics { contentDescription = "${one.name}: ${one.count}" }.padding(12.dp), Arrangement.SpaceBetween,
    ) {
        Text(one.name, style = MaterialTheme.typography.bodySmall, color = Color(0xFFE4E4E7))
        Text("${counting(one.count, wait = 400 + place * 60)}", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold), color = one.tone.number)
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

@Composable
private fun Sliced(title: String, kind: Slices, parts: List<Part>) = ChartPanel(title) {
    SliceChart(kind, parts)
    Legend(parts, Modifier.padding(top = 16.dp), counts = true)
}

@Composable
private fun People(people: List<ReportPage.Person>) = ChartPanel("Design & video tasks by employee") {
    BarGroups(
        people.map { one -> BarRow(one.name, listOf(one.designs, one.reels), "${one.name}: ${one.designs} designs, ${one.reels} reels" + (if (one.other > 0) ", ${one.other} other" else "") + ", ${one.done} of ${one.total} done") },
        listOf(Viola.design, ReelColor),
    )
    Legend(listOf(Part("Design tasks", 0, Viola.design), Part("Reel tasks", 0, ReelColor)), Modifier.padding(top = 14.dp))
    FlowRow(Modifier.fillMaxWidth().padding(top = 14.dp).clearAndSetSemantics {}, Arrangement.spacedBy(12.dp), Arrangement.spacedBy(8.dp)) {
        for (one in people) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Portrait(one.avatar, one.name, 22.dp)
            Words(one.name, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}

@Composable
private fun Recordings(rows: List<ReportPage.Recordings>) = ChartPanel("XAM", "Saved, named recordings within the selected dates") {
    BarGroups(rows.map { BarRow(it.name, listOf(it.filmed, it.edited, it.posted), "${it.name}: ${it.filmed} recorded, ${it.edited} edited, ${it.posted} posted") }, listOf(ReelColor, EditedColor, Viola.done))
    Legend(listOf(Part("Recorded", 0, ReelColor), Part("Edited", 0, EditedColor), Part("Posted", 0, Viola.done)), Modifier.padding(top = 14.dp))
}

@Composable
private fun Ratio(people: List<ReportPage.Person>) = ChartPanel("Completion vs pending ratio") {
    val done = people.map { it.done }
    val open = people.map { maxOf(0, it.total - it.done) }
    RadarChart(people.map { it.name }, listOf(Web(done, Viola.done, Viola.done.copy(alpha = 0.2f)), Web(open, Viola.cream, Color(0x33D4A017))))
    Legend(listOf(Part("Completed", done.sum(), Viola.done), Part("Pending", open.sum(), Viola.cream)), Modifier.padding(top = 14.dp), counts = true)
}

private fun colorOf(type: ReportPage.Amount): Color = when {
    type.name.contains("design", ignoreCase = true) -> Viola.design
    type.name.contains("reel", ignoreCase = true) || type.name.contains("video", ignoreCase = true) -> ReelColor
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
    val red = Color(0xFFEF4444)
    val words = "${one.name}, " + if (one.hasPackage) "${one.progress} percent of the package, ${one.designs.scheduled} of ${one.designs.quota} designs, ${one.reels.scheduled} of ${one.reels.quota} reels, ${one.stories.scheduled} of ${one.stories.quota} stories" else "no package set"
    Column(
        modifier.clip(shape).background(if (one.isCovered) Color(0xFF14201B) else if (isOnWay) red.copy(alpha = 0.025f + (1 - part) * 0.13f) else Color(0xFF151618))
            .border(1.dp, if (one.isCovered) Color(0xFF2B4A3B) else if (isOnWay) red.copy(alpha = 0.12f + (1 - part) * 0.23f) else Color(0xFF292C30), shape)
            .clearAndSetSemantics { contentDescription = words }.padding(horizontal = 10.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(seen.size(80.dp), Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.size(70.dp)) {
                val line = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(Color(0xFF30363D), style = line)
                // A round end would leave a dot where nothing is planned.
                val shown = part * Glide.transform(((time.value - delay / 1000f) / 1.6f).coerceIn(0f, 1f))
                if (shown > 0) drawArc(if (part < 1) Color(0xFFFF5268) else Color(0xFF20D997), -90f, 360 * shown, false, style = line)
            }
            Logo(one.logo, one.name, 46.dp)
        }
        Words(one.name, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, align = TextAlign.Center)
        Text(
            if (!one.hasPackage) "No package set" else if (one.isCovered) "Package covered" else "${counting(one.progress, wait = delay)}% of the way",
            Modifier.padding(top = 5.dp, bottom = 10.dp), style = MaterialTheme.typography.labelSmall, color = soft,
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
