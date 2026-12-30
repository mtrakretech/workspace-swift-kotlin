package com.violakrd.workspace.ui.production

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import com.violakrd.workspace.ui.theme.Icons
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.YearMonth

@Composable
fun ClientProductionScreen(person: SignedIn, clientId: Int, month: String?, onBack: () -> Unit) {
    val model = remember(person, clientId, month) { person.production.client(clientId, month) }
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var goTo by remember { mutableStateOf<Int?>(null) }
    val page = model.month
    // A press on a waiting video leads to its row, twenty of which stand on a page.
    LaunchedEffect(model) {
        val aim = person.production.aim?.takeIf { it.clientId == clientId } ?: return@LaunchedEffect
        person.production.aim = null
        model.open(aim.month, (aim.position + 19) / 20).join()
        goTo = aim.position
    }
    val (clock, seen) = rememberClock()
    Column(seen.fillMaxSize().imePadding()) {
        ClientProductionContent(
            page, model.error, goTo, onArrived = { goTo = null }, onBack = onBack, onStep = model::step, onRetry = { model.refresh() },
            onPlace = { place -> scope.launch { model.open(place.month, place.page).join(); goTo = place.position } },
            onPage = { number -> page?.let { model.open(it.month, number) } },
            onExtra = { asking = true },
        ) { row, isMarked ->
            if (page != null) {
                val editor = model.editor(page, row)
                RowCard(
                    editor.row, editor.draft, page.canFill && editor.row.canEdit && !editor.row.archived,
                    if (editor.isSaving) "Saving" else editor.problem ?: if (editor.isChanged) "Not saved yet" else if (editor.row.version > 0) "Saved" else "Empty",
                    onChange = editor::change, onRetry = editor.problem?.let { { editor.save() } }, clock = clock, isMarked = isMarked,
                )
            }
        }
    }
    if (asking && page != null) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Add an extra video?") },
        text = { Text("It is counted beyond the ${page.client.monthlyReels} videos of the package, in ${YearMonth.parse(page.month).format(Clock.month)}. The package stays the same.") },
        confirmButton = {
            TextButton(enabled = !model.adding, onClick = { scope.launch { if (model.addExtra()) goTo = model.month?.rows?.lastOrNull()?.position; asking = false } }) {
                Text(if (model.adding) "Adding" else "Add extra video", color = Viola.cream)
            }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel", color = Viola.quiet) } },
        containerColor = Viola.raised,
    )
}

@Composable
fun ClientProductionContent(
    page: ProductionMonth?, problem: String?, goTo: Int?, onArrived: () -> Unit, onBack: () -> Unit, onStep: (Long) -> Unit, onRetry: () -> Unit,
    onPlace: (ProductionMonth.Place) -> Unit, onPage: (Int) -> Unit, onExtra: () -> Unit, row: @Composable (ProductionRow, isMarked: Boolean) -> Unit,
) {
    val room = LocalRoom.current
    val list = rememberLazyListState()
    val waiting = page?.waiting.orEmpty()
    // The rows stand under the month they were filmed in. Those without a day come last.
    val groups = page?.rows.orEmpty().groupBy { it.day?.let(YearMonth::from) }.toList().sortedWith(compareBy({ it.first == null }, { it.first?.let { month -> -month.year * 12 - month.monthValue } }))
    // The page is one month, so only a video that was filmed in another one needs a word above it.
    fun titleOf(month: YearMonth?) = month?.takeIf { "$it" != page?.month }?.format(Clock.month)
    var marked by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(marked) { if (marked != null) { delay(1800); marked = null } }
    LaunchedEffect(goTo, page) {
        if (goTo == null || page == null) return@LaunchedEffect
        var place = if (waiting.isEmpty()) 1 else 2
        for ((month, rows) in groups) {
            if (titleOf(month) != null) place++
            val inside = rows.indexOfFirst { it.position == goTo }
            if (inside >= 0) { list.animateScrollToItem(place + inside); marked = goTo; break }
            place += rows.size
        }
        onArrived()
    }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(page?.client?.name.orEmpty(), onBack = onBack) {
            if (page != null) Logo(page.client.logoUrl, page.client.name, 42.dp)
            if (page?.canFill == true) RoundButton(Icons.Plus, "Add an extra video", size = 42.dp, tint = Viola.cream, onClick = onExtra)
        }
        if (page == null) {
            if (problem != null) Quiet(Icons.Offline, "This client could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        LazyColumn(
            Modifier.fillMaxSize(), list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = room.calculateBottomPadding() + 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("month") { MonthBar(page, onStep) { if (problem != null) OldNews(problem) } }
            if (waiting.isNotEmpty()) item("waiting") { WaitingPlaces(waiting, onPlace) }
            if (page.rows.isEmpty()) item("empty") { Quiet(Icons.Clapper, "No videos are planned", "A client's package, or an extra video, brings rows here.") }
            for ((month, rows) in groups) {
                titleOf(month)?.let { title -> item("title-$month") { Text(title, Modifier.padding(start = 4.dp, top = 8.dp), style = MaterialTheme.typography.titleMedium, color = Viola.quiet) } }
                items(rows, key = { "${page.month}-${it.position}" }) { row(it, it.position == marked) }
            }
            if (page.pageCount > 1) item("pages") {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    if (page.page > 1) RoundButton(Icons.Left, "Rows before") { onPage(page.page - 1) }
                    Text("Page ${page.page} of ${page.pageCount}", style = MaterialTheme.typography.titleSmall)
                    if (page.page < page.pageCount) RoundButton(Icons.Right, "Next rows") { onPage(page.page + 1) }
                }
            }
        }
    }
}

@Composable
private fun MonthBar(page: ProductionMonth, onStep: (Long) -> Unit, notice: @Composable () -> Unit) {
    val done = page.allXams.count { it.month == page.month && !it.archived && it.has(VideoStep.Posted) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        notice()
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Left, "Month before", size = 40.dp) { onStep(-1) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(YearMonth.parse(page.month).format(Clock.month), style = MaterialTheme.typography.titleMedium)
                    Text("$done of ${page.rowCount} finished" + if (page.extraCount > 0) ", ${page.extraCount} extra" else "", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                }
                RoundButton(Icons.Right, "Next month", size = 40.dp) { onStep(1) }
            }
            // Not a wavy one: it would never stand still, and the bars would be blurred again for each picture.
            LinearProgressIndicator(
                progress = { if (page.rowCount == 0) 0f else done.toFloat() / page.rowCount }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), color = VideoStep.Posted.color, trackColor = Viola.line,
            )
        }
        if (!page.canFill) Text("You can look here. An administrator can let you fill the rows.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    }
}

/** Every video of this client that is not posted yet, from all months. A press goes to its row. */
@Composable
private fun WaitingPlaces(places: List<ProductionMonth.Place>, onOpen: (ProductionMonth.Place) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Not posted yet", count = places.size)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(places, key = { it.id }) { place ->
                Panel(Modifier.width(170.dp), onClick = { onOpen(place) }, shape = RoundedCornerShape(20.dp), padding = PaddingValues(12.dp)) {
                    Words(place.recordingName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text(place.day?.format(Clock.shortDay) ?: "No recording date", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    Steps(place, Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}
