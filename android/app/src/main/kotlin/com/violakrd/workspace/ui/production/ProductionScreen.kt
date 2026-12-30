package com.violakrd.workspace.ui.production

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.ProductionBoard
import com.violakrd.workspace.core.WaitingVideo
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.DayDialog
import com.violakrd.workspace.ui.planning.DayRange
import com.violakrd.workspace.ui.planning.DaysSheet
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Viola
import java.time.format.DateTimeFormatter
import java.util.Locale

private val inNumbers = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ENGLISH)
private val inWords = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

@Composable
fun ProductionScreen(person: SignedIn, onClient: (Int, String?) -> Unit, onBack: () -> Unit) {
    val model = person.production
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(model) { model.open() }
    ProductionContent(
        model.range, model.board.value, model.board.error, onBack = onBack, onClient = onClient,
        onRange = model::choose, onDays = { choosing = true }, onRetry = { model.board.refresh() }, onVideo = { model.aim = it; onClient(it.clientId, it.month) },
    )
    if (choosing) DaysSheet(model.range, model::choose) { choosing = false }
}

@Composable
fun ProductionContent(
    range: DayRange, board: ProductionBoard?, problem: String?,
    onBack: () -> Unit, onClient: (Int, String?) -> Unit, onRange: (DayRange) -> Unit, onDays: () -> Unit, onRetry: () -> Unit,
    onVideo: (WaitingVideo) -> Unit = { onClient(it.clientId, it.month) },
) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        // The card below has the name of the page, as on the website.
        Header("", onBack = onBack) {
            RoundButton(Icons.Left, "Month before", size = 42.dp) { onRange(range.step(-1)) }
            RoundButton(Icons.Right, "Next month", size = 42.dp) { onRange(range.step(1)) }
            RoundButton(Icons.Calendar, "Choose the days", size = 42.dp, onClick = onDays)
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val across = if (maxWidth >= 700.dp) 3 else if (isLargeText) 1 else 2
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = room.calculateBottomPadding() + 16.dp)) {
                item("days") { Heading(range, onRange) }
                if (problem != null && board != null) item("old") { Box(Modifier.padding(top = 12.dp)) { OldNews(problem) } }
                when {
                    board == null && problem != null -> item("problem") { Quiet(Icons.Offline, "Production could not be loaded", problem, retry = onRetry) }
                    board == null -> item("wait") { Waiting() }
                    else -> {
                        if (board.pendingEditing.isNotEmpty()) queue("XAM Waiting for Editing", board.pendingEditing, RedQueue, across, onVideo)
                        if (board.pendingPosting.isNotEmpty()) queue("Edited Waiting for Posting", board.pendingPosting, BlueQueue, across, onVideo)
                        val clients = board.clients.filter { it.isActive }
                        item("space") { Spacer(Modifier.height(10.dp)) }
                        if (clients.isEmpty()) item("none") { Quiet(Icons.Clapper, "No production in these days") }
                        itemsIndexed(clients.chunked(across), key = { _, row -> "client-${row.first().id}" }) { _, row ->
                            Line(row, across, Modifier.padding(top = 10.dp)) { one, modifier -> ClientCard(one, modifier) { onClient(one.id, range.month?.toString()) } }
                        }
                    }
                }
            }
        }
    }
}

/** Cards beside each other, all as high as the highest of their line. */
@Composable
private fun <T> Line(row: List<T>, across: Int, modifier: Modifier, card: @Composable (T, Modifier) -> Unit) = Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
    for (one in row) card(one, Modifier.weight(1f).fillMaxHeight())
    repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
}

/** The name of the page with its two days, which move each other so that the first is never after the last. */
@Composable
private fun Heading(range: DayRange, onRange: (DayRange) -> Unit) {
    var chosen by remember { mutableStateOf<String?>(null) }
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Color(0xFF161616)).border(1.dp, Color(0x14FFFFFF), shape).padding(20.dp)) {
        Row(Modifier.semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(Icons.Video, null, Modifier.size(25.dp), Viola.text)
            Text("Production Team", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
        }
        Text("Track recordings and editing.", Modifier.padding(top = 6.dp, bottom = 20.dp), style = MaterialTheme.typography.bodyMedium, color = Color(0xFFA7A7A7))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((name, day) in listOf("From" to range.from, "Through" to range.to)) Column(Modifier.weight(1f), Arrangement.spacedBy(7.dp)) {
                val view = LocalView.current
                val box = RoundedCornerShape(13.dp)
                Text(name, Modifier.padding(start = 2.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = Color(0xFFAEAEAE))
                Row(
                    Modifier.fillMaxWidth().clip(box).background(Color(0xFF212121)).border(1.dp, Color(0xFF3A3A3A), box).clickable(role = Role.Button) { view.tick(); chosen = name }
                        .semantics(mergeDescendants = true) { contentDescription = "$name ${day.format(Clock.day)}" }.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
                ) {
                    Text(day.format(inNumbers), Modifier.weight(1f).clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge)
                    Icon(Icons.Calendar, null, Modifier.size(18.dp), Viola.text)
                }
            }
        }
    }
    chosen?.let { end ->
        DayDialog(if (end == "From") range.from else range.to, onChoose = { day -> onRange(if (end == "From") DayRange(day, maxOf(day, range.to)) else DayRange(minOf(day, range.from), day)) }) { chosen = null }
    }
}

/** What waits, two beside each other, the oldest first, on one panel in the colour of what it waits for. */
private fun LazyListScope.queue(title: String, videos: List<WaitingVideo>, tone: QueueTone, across: Int, onOpen: (WaitingVideo) -> Unit) {
    val rows = videos.chunked(across)
    item("title-$title") {
        Row(Modifier.padding(top = 20.dp).fillMaxWidth().panelPiece(tone, 0, rows.size + 1).semantics(mergeDescendants = true) { heading() }.padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
            Box(Modifier.defaultMinSize(28.dp, 28.dp).clip(CircleShape).background(tone.badge).padding(horizontal = 6.dp), Alignment.Center) {
                Text("${videos.size}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
            }
        }
    }
    itemsIndexed(rows, key = { _, row -> "$title-${row.first().id}" }) { place, row ->
        Line(row, across, Modifier.panelPiece(tone, place + 1, rows.size + 1).padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = if (place == rows.lastIndex) 18.dp else 0.dp)) { one, modifier -> WaitingCard(one, tone, modifier) { onOpen(one) } }
    }
}

@Composable
private fun WaitingCard(video: WaitingVideo, tone: QueueTone, modifier: Modifier, onClick: () -> Unit) {
    val name = video.recordingName.trim()
    val about = listOf(name, video.notes.orEmpty().trim()).filter { it.isNotEmpty() }.distinct()
    Panel(modifier, onClick = onClick, shape = RoundedCornerShape(18.dp), padding = PaddingValues(12.dp), fill = Brush.linearGradient(listOf(tone.from, tone.to)), line = tone.cardLine) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) {
            WideLogo(video.logoUrl, video.clientName, 60.dp, 42.dp)
            video.recordedBy?.let { Portrait(it.avatar, it.name, 28.dp, ring = Color.Transparent) }
        }
        Paragraph(video.clientName, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 3)
        Text(video.day?.format(inWords) ?: "No recording date", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        for (words in about) Paragraph(words, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 4)
    }
}

@Composable
private fun ClientCard(client: ProductionBoard.Client, modifier: Modifier, onClick: () -> Unit) {
    Panel(modifier, onClick = onClick, shape = RoundedCornerShape(18.dp), padding = PaddingValues(15.dp), fill = SolidColor(Color(0xFF151515)), line = if (client.isComplete) Color(0xFF319B64) else Color(0x14FFFFFF)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) {
            WideLogo(client.logoUrl, client.name, 64.dp, 54.dp)
            if (client.isComplete) Icon(Icons.Done, "Everything is posted", Modifier.size(22.dp), Color(0xFF22C55E))
        }
        Paragraph(client.name, Modifier.padding(top = 10.dp, bottom = 10.dp), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = if (client.isComplete) Color(0xFFB7F4CF) else Viola.text, maxLines = 2)
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            for ((name, count) in listOfNotNull("Package" to "${client.packageCount}", ("Extra" to "+${client.extraCount}").takeIf { client.extraCount > 0 }, "XAM" to "${client.savedCount}", "Edited" to "${client.editedCount}", "Posted" to "${client.postedCount}")) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(name, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    Text(count, style = MaterialTheme.typography.labelLarge, color = if (name == "Extra") Viola.cream else Color(0xFFF4F4F5))
                }
            }
        }
    }
}
