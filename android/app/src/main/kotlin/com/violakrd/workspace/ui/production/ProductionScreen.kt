package com.violakrd.workspace.ui.production

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.ProductionBoard
import com.violakrd.workspace.core.VideoStep
import com.violakrd.workspace.core.Video
import com.violakrd.workspace.core.WaitingVideo
import com.violakrd.workspace.core.WorkspaceZone
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.DayRow
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.YearMonth

@Composable
fun ProductionScreen(person: SignedIn, onClient: (Int, String?) -> Unit, onBack: () -> Unit) {
    val model = person.production
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(model) { model.open() }
    ProductionContent(
        model.range, model.board.value, model.board.error, onBack = onBack, onClient = onClient,
        onRange = model::choose, onDays = { choosing = true }, onRetry = { model.board.refresh() },
    )
    if (choosing) DaysSheet(model.range, model::choose) { choosing = false }
}

@Composable
fun ProductionContent(
    range: ProductionModel.Range, board: ProductionBoard?, problem: String?,
    onBack: () -> Unit, onClient: (Int, String?) -> Unit, onRange: (ProductionModel.Range) -> Unit, onDays: () -> Unit, onRetry: () -> Unit,
) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Production", onBack = onBack) {
            val base = range.month ?: YearMonth.from(range.from)
            RoundButton(Icons.Left, "Month before", size = 42.dp) { onRange(ProductionModel.Range.of(base.minusMonths(1))) }
            RoundButton(Icons.Right, "Next month", size = 42.dp) { onRange(ProductionModel.Range.of(base.plusMonths(1))) }
            RoundButton(Icons.Calendar, "Choose the days", size = 42.dp, onClick = onDays)
        }
        LazyVerticalGrid(
            GridCells.Adaptive(168.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = room.calculateBottomPadding() + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { Text(range.words(), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleMedium, color = Viola.cream) }
            if (problem != null && board != null) item(span = { GridItemSpan(maxLineSpan) }) { OldNews(problem) }
            when {
                board == null && problem != null -> item(span = { GridItemSpan(maxLineSpan) }) { Quiet(Icons.Offline, "Production could not be loaded", problem, retry = onRetry) }
                board == null -> item(span = { GridItemSpan(maxLineSpan) }) { Waiting() }
                else -> {
                    if (board.pendingEditing.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Queue("Waiting for editing", board.pendingEditing) { onClient(it.clientId, it.month) }
                    }
                    if (board.pendingPosting.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Queue("Edited, waiting for posting", board.pendingPosting) { onClient(it.clientId, it.month) }
                    }
                    val clients = board.clients.filter { it.isActive }
                    if (clients.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Quiet(Icons.Clapper, "No production in these days") }
                    else item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Clients", Modifier.padding(top = 6.dp), clients.size) }
                    items(clients, key = { it.id }) { ClientCard(it) { onClient(it.id, range.month?.toString()) } }
                }
            }
        }
    }
}

private fun ProductionModel.Range.words(): String = month?.format(Clock.month) ?: "${from.format(Clock.shortDay)} to ${to.format(Clock.shortDay)} ${to.year}"

/** The oldest video stands first, and leads. */
@Composable
private fun Queue(title: String, videos: List<WaitingVideo>, onOpen: (WaitingVideo) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(title, Modifier.padding(top = 6.dp), videos.size)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(videos, key = { it.id }) { video -> WaitingCard(video, isFirst = video === videos.first() && video.day != null) { onOpen(video) } }
        }
    }
}

@Composable
private fun WaitingCard(video: WaitingVideo, isFirst: Boolean, onClick: () -> Unit) {
    Panel(
        Modifier.width(236.dp).then(if (isFirst) Modifier.border(1.5.dp, Viola.reel, PanelShape) else Modifier),
        onClick = onClick, padding = PaddingValues(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Portrait(video.logoUrl, video.clientName, 40.dp)
            Column(Modifier.weight(1f)) {
                Words(video.clientName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(video.day?.format(Clock.shortDay) ?: "No recording day", style = MaterialTheme.typography.bodySmall, color = if (isFirst) Viola.reel else Viola.quiet)
            }
            video.recordedBy?.let { Portrait(it.avatar, it.name, 26.dp) }
        }
        val note = video.notes?.takeIf { it.isNotBlank() } ?: video.recordingName
        Words(note, Modifier.padding(top = 10.dp).heightIn(min = 40.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
        Steps(video, Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun ClientCard(client: ProductionBoard.Client, onClick: () -> Unit) {
    val own = client.primaryColor?.takeIf { Regex("#[0-9a-fA-F]{6}").matches(it) }?.let { Color(android.graphics.Color.parseColor(it)) }
    Panel(onClick = onClick, padding = PaddingValues(14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).semantics { contentDescription = "${client.postedCount} of ${client.rowCount} posted" }, Alignment.Center) {
                CircularProgressIndicator(
                    progress = { if (client.rowCount == 0) 0f else client.postedCount.toFloat() / client.rowCount }, modifier = Modifier.fillMaxSize().clearAndSetSemantics {},
                    color = if (client.isComplete) Viola.done else own?.readable() ?: Viola.cream, trackColor = Viola.line, strokeWidth = 3.dp,
                )
                Portrait(client.logoUrl, client.name, 44.dp)
            }
            if (client.isComplete) Icon(Icons.Done, "Everything is posted", Modifier.size(22.dp), Viola.done)
            else Text("${client.postedCount}/${client.rowCount}", style = MaterialTheme.typography.titleLarge)
        }
        Words(client.name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Text(
            "Package ${client.packageCount}" + if (client.extraCount > 0) " +${client.extraCount} extra" else "",
            style = MaterialTheme.typography.bodySmall, color = Viola.quiet,
        )
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceBetween) {
            for ((name, count) in listOf("Filmed" to client.savedCount, "Edited" to client.editedCount, "Posted" to client.postedCount)) Column {
                Text("$count", style = MaterialTheme.typography.titleMedium)
                Text(name, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
            }
        }
    }
}

/** A client's own color can be nearly black. */
private fun Color.readable(): Color = if (red * 0.3f + green * 0.59f + blue * 0.11f > 0.25f) this else Viola.cream

/** Four small bars: named, day known, edited, posted. */
@Composable
fun Steps(video: Video, modifier: Modifier = Modifier) {
    val done = VideoStep.entries.count(video::has)
    Row(modifier.fillMaxWidth().semantics { contentDescription = "$done of 4 steps done" }, Arrangement.spacedBy(4.dp)) {
        for (step in VideoStep.entries) Box(
            Modifier.weight(1f).height(4.dp).clip(CircleShape)
                .background(if (!video.has(step)) Viola.line else if (step == VideoStep.Posted && video.cancelled) Viola.reel else Viola.done),
        )
    }
}

@Composable
private fun DaysSheet(range: ProductionModel.Range, onChoose: (ProductionModel.Range) -> Unit, onClose: () -> Unit) {
    var chosen by remember { mutableStateOf(range) }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Viola.raised) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 40.dp), Arrangement.spacedBy(8.dp)) {
            Text("Which days", Modifier.padding(4.dp), style = MaterialTheme.typography.headlineSmall)
            DayRow("From", chosen.from) { chosen = ProductionModel.Range(it, maxOf(it, chosen.to)) }
            DayRow("Through", chosen.to) { chosen = ProductionModel.Range(minOf(it, chosen.from), it) }
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) {
                QuietButton("This month", Modifier.weight(1f)) { onChoose(ProductionModel.Range.of(YearMonth.now(WorkspaceZone))); onClose() }
                MainButton("Show", Modifier.weight(1f)) { onChoose(chosen); onClose() }
            }
        }
    }
}
