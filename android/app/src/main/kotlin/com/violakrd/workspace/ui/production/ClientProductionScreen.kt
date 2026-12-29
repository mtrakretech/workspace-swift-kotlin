package com.violakrd.workspace.ui.production

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.DayDialog
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun ClientProductionScreen(person: SignedIn, clientId: Int, month: String?, onBack: () -> Unit) {
    val model = remember(person, clientId, month) { person.production.client(clientId, month) }
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var goTo by remember { mutableStateOf<Int?>(null) }
    val page = model.month
    Column(Modifier.fillMaxSize().imePadding()) {
        ClientProductionContent(
            page, model.error, goTo, onArrived = { goTo = null }, onBack = onBack, onStep = model::step, onRetry = { model.refresh() },
            onPlace = { place -> scope.launch { model.open(place.month, place.page).join(); goTo = place.position } },
            onPage = { number -> page?.let { model.open(it.month, number) } },
            onExtra = { asking = true },
        ) { row ->
            if (page != null) {
                val editor = model.editor(page, row)
                RowCard(
                    editor.row, editor.draft, page.canFill && editor.row.canEdit && !editor.row.archived,
                    if (editor.isSaving) "Saving" else editor.problem ?: if (editor.isChanged) "Not saved yet" else if (editor.row.version > 0) "Saved" else "Empty",
                    onChange = editor::change, onRetry = editor.problem?.let { { editor.save() } },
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
    onPlace: (ProductionMonth.Place) -> Unit, onPage: (Int) -> Unit, onExtra: () -> Unit, row: @Composable (ProductionRow) -> Unit,
) {
    val room = LocalRoom.current
    val list = rememberLazyListState()
    val waiting = page?.waiting.orEmpty()
    // The rows stand under the month they were filmed in. Those without a day come last.
    val groups = page?.rows.orEmpty().groupBy { it.day?.let(YearMonth::from) }.toList().sortedWith(compareBy({ it.first == null }, { it.first?.let { month -> -month.year * 12 - month.monthValue } }))
    LaunchedEffect(goTo, page) {
        if (goTo == null || page == null) return@LaunchedEffect
        var place = if (waiting.isEmpty()) 1 else 2
        for ((_, rows) in groups) {
            val inside = rows.indexOfFirst { it.position == goTo }
            if (inside >= 0) { list.animateScrollToItem(place + 1 + inside); break }
            place += 1 + rows.size
        }
        onArrived()
    }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(page?.client?.name.orEmpty(), onBack = onBack) {
            if (page != null) Portrait(page.client.logoUrl, page.client.name, 42.dp)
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
                item("title-$month") { Text(month?.format(Clock.month) ?: "Without a recording day", Modifier.padding(start = 4.dp, top = 8.dp), style = MaterialTheme.typography.titleMedium, color = Viola.quiet) }
                items(rows, key = { "${page.month}-${it.position}" }) { row(it) }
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
                progress = { if (page.rowCount == 0) 0f else done.toFloat() / page.rowCount }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), color = Viola.done, trackColor = Viola.line,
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
                    Text(place.day?.format(Clock.shortDay) ?: "No recording day", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    Steps(place, Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

@Composable
fun RowCard(row: ProductionRow, draft: RowDraft, canEdit: Boolean, state: String, onChange: ((RowDraft) -> RowDraft) -> Unit, onRetry: (() -> Unit)? = null) {
    var picking by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var needsName by remember { mutableStateOf(false) }
    val name = remember { FocusRequester() }
    /** Every step after the first needs the video to have a name, as the server does. */
    fun named(then: () -> Unit) {
        needsName = !draft.has(VideoStep.Named)
        if (needsName) name.requestFocus() else then()
    }
    val edge by animateColorAsState(if (draft.cancelled) Viola.reel.copy(alpha = 0.5f) else if (draft.posted) Viola.done.copy(alpha = 0.5f) else Color.Transparent, label = "edge")
    Panel(Modifier.fillMaxWidth().border(1.dp, edge, PanelShape), padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (row.extra) "Extra video ${row.position}" else "Video ${row.position}", style = MaterialTheme.typography.titleMedium)
            Text(
                if (row.archived) "Outside the plan" else state,
                Modifier.weight(1f).then(if (onRetry == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onRetry)),
                style = MaterialTheme.typography.labelMedium, color = if (onRetry != null) Viola.late else Viola.quiet,
            )
            if (canEdit && (draft.has(VideoStep.Named) || draft.cancelled)) TextButton(onClick = { if (draft.cancelled) onChange { it.copy(cancelled = false) } else asking = true }) {
                Text(if (draft.cancelled) "Not cancelled" else "Cancel video", color = if (draft.cancelled) Viola.cream else Viola.quiet)
            }
        }
        if (canEdit) Field(
            "Video", draft.recordingName, { typed -> needsName = false; onChange { it.copy(recordingName = typed.take(255)) } },
            Modifier.padding(top = 6.dp).focusRequester(name), hint = "What it is about", problem = if (needsName) "Give the video a name first." else null,
            next = androidx.compose.ui.text.input.ImeAction.Done,
        ) else Words(draft.recordingName.ifBlank { "No name yet" }, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge, color = if (draft.recordingName.isBlank()) Viola.faint else Viola.text)

        Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
            Step(Icons.Clapper, "Named", draft.has(VideoStep.Named), Modifier.weight(1f), if (canEdit) ({ name.requestFocus() }) else null)
            Step(Icons.Calendar, draft.day?.format(Clock.shortDay) ?: "Filmed", draft.has(VideoStep.Registered), Modifier.weight(1f), if (canEdit) ({ named { picking = true } }) else null)
            Step(Icons.Pencil, "Edited", draft.editing, Modifier.weight(1f), if (canEdit) ({ named { onChange { it.toggle(VideoStep.Edited) } } }) else null)
            Step(if (draft.cancelled) Icons.Close else Icons.Check, if (draft.cancelled) "Cancelled" else "Posted", draft.has(VideoStep.Posted), Modifier.weight(1f), if (canEdit) ({ named { onChange { it.toggle(VideoStep.Posted) } } }) else null, if (draft.cancelled) Viola.reel else Viola.done)
        }

        val people = remember(row) { row.people }
        if (people.isNotEmpty()) FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(8.dp)) {
            for (one in people) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Portrait(one.avatar, one.name, 24.dp)
                Words("${one.name}: ${one.steps.joinToString(", ").lowercase()}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
            }
        }
    }
    if (picking) DayDialog(draft.day ?: LocalDate.now(WorkspaceZone), onChoose = { day -> onChange { it.copy(day = day) } }, onRemove = draft.day?.let { { onChange { it.copy(day = null) } } }) { picking = false }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Cancel this video?") },
        text = { Words(draft.recordingName) },
        confirmButton = { TextButton(onClick = { asking = false; onChange { it.copy(cancelled = true) } }) { Text("Cancel the video", color = Viola.reel) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep it", color = Viola.quiet) } },
        containerColor = Viola.raised,
    )
}

@Composable
private fun Step(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, on: Boolean, modifier: Modifier, onClick: (() -> Unit)?, color: Color = Viola.done) {
    val view = LocalView.current
    val fill by animateColorAsState(if (on) color else Viola.inset, label = "step")
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button) { view.tick(); onClick() })
            .semantics(mergeDescendants = true) { stateDescription = if (on) "Done" else "Not done" }.padding(vertical = 6.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(fill).border(1.dp, if (on) Color.Transparent else Viola.line, CircleShape), Alignment.Center) {
            Icon(icon, null, Modifier.size(19.dp), if (on) Viola.night else Viola.quiet)
        }
        Text(title, style = MaterialTheme.typography.labelSmall, color = if (on) Viola.text else Viola.quiet, textAlign = TextAlign.Center, maxLines = 1)
    }
}
