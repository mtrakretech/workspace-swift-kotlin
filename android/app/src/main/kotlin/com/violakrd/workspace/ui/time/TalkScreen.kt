package com.violakrd.workspace.ui.time

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.clients.ZoomPicture
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.DayField
import com.violakrd.workspace.ui.planning.FormSheet
import com.violakrd.workspace.ui.planning.smaller
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun TalkScreen(person: SignedIn, onBack: () -> Unit) {
    val model = person.talk
    var asking by rememberSaveable { mutableStateOf(false) }
    var photo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(model) { while (true) { model.load(); delay(15_000) } }
    TalkContent(
        model.entries, model.members, person.account.id, model.isReviewer, model.openId, model.thread, model.busy,
        isLoaded = model.chat.value != null || model.asked.value != null, problem = model.asked.error ?: model.chat.error, onBack = onBack,
        photoOf = { person.workspace.http.proofPhoto(it).toString() },
        onOlder = if (model.hasOlderMessages || model.hasOlderRequests) ({ if (model.hasOlderMessages) model.olderMessages() else model.olderRequests() }) else null,
        onOpen = model::open, onDecide = model::decide, onPhoto = { photo = it }, onNew = { asking = true }, onRetry = model::load,
    )
    photo?.let { address ->
        Dialog({ photo = null }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                ZoomPicture(address, "Proof photo", isShown = true) {}
                RoundButton(Icons.Close, "Close the photo", Modifier.statusBarsPadding().padding(12.dp), 44.dp) { photo = null }
            }
        }
    }
    if (asking) RequestForm(person) { asking = false }
}

private val chatDay = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

@Composable
fun TalkContent(
    entries: List<TalkEntry>, members: List<StaffChat.Person>, me: Int, isReviewer: Boolean, openId: String?, thread: RequestThread?, busy: Boolean, isLoaded: Boolean, problem: String?,
    onBack: () -> Unit, photoOf: (AttendanceRequest) -> String?, onOlder: (() -> Unit)?, onOpen: (AttendanceRequest) -> Unit, onDecide: (AttendanceRequest, Boolean) -> Unit,
    onPhoto: (String) -> Unit, onNew: () -> Unit, onRetry: () -> Unit,
) {
    val room = LocalRoom.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Newest at the bottom, where the list starts and stays, also when older ones come in above.
    val lines = remember(entries) { entries.asReversed() }
    val isAtEnd by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    LaunchedEffect(lines.firstOrNull()?.key) { if (isAtEnd || list.firstVisibleItemIndex == 1) list.scrollToItem(0) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
            Header("Talk with Manager", onBack = onBack, alwaysFloats = lines.isNotEmpty()) { members.firstOrNull { it.id == me }?.let { Portrait(it.avatar, it.name, 42.dp) } }
            if (!isLoaded) {
                if (problem != null) Quiet(Icons.Offline, "The conversation could not be loaded", problem, retry = onRetry) else Waiting()
                return@Column
            }
            if (problem != null) Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { OldNews(problem) }
            LazyColumn(
                Modifier.reachesUp().fillMaxSize(), list, contentPadding = roomUnderHeader(16.dp, 8.dp, room.calculateBottomPadding() + 84.dp), reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (lines.isEmpty()) item("none") { Quiet(Icons.Message, "Nothing here yet", "Ask for time off, or record a punch from outside the office.") }
                items(lines.size, { lines[it].key }) { place ->
                    val entry = lines[place]
                    val day = entry.moment.atZone(WorkspaceZone).toLocalDate()
                    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                        if (lines.getOrNull(place + 1)?.moment?.atZone(WorkspaceZone)?.toLocalDate() != day)
                            Text(day.format(chatDay), Modifier.fillMaxWidth().padding(top = 8.dp), style = MaterialTheme.typography.labelMedium, color = Viola.quiet, textAlign = TextAlign.Center)
                        when (entry) {
                            is TalkEntry.Said -> Bubble(entry.message, entry.message.userId == me)
                            is TalkEntry.Asked -> RequestCard(
                                entry.request, members.firstOrNull { it.id == entry.request.userId }?.avatar, isReviewer && entry.request.userId != me, entry.request.id == openId, thread, busy,
                                photoOf(entry.request).takeIf { entry.request.hasPhoto }, onPhoto, { onOpen(entry.request) }, { onDecide(entry.request, it) },
                            )
                        }
                    }
                }
                if (onOlder != null) item("older") { TextButton(onClick = onOlder, enabled = !busy) { Text("Show older ones", color = Viola.cream) } }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = room.calculateBottomPadding() + 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            MainButton("New request", icon = Icons.Plus, onClick = onNew)
            if (!isAtEnd) RoundButton(Icons.Down, "Newest message", tint = Viola.cream) { scope.launch { list.animateScrollToItem(0) } }
        }
    }
}

@Composable
private fun Bubble(message: StaffChat.Message, isMine: Boolean) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, if (isMine) Alignment.End else Alignment.Start), Alignment.Bottom) {
    if (!isMine) Portrait(message.avatar, message.name, 34.dp)
    Column(
        Modifier.widthIn(max = 290.dp).clip(RoundedCornerShape(20.dp, 20.dp, if (isMine) 6.dp else 20.dp, if (isMine) 20.dp else 6.dp)).background(if (isMine) Viola.cream.copy(alpha = 0.16f) else Viola.raised).padding(horizontal = 14.dp, vertical = 10.dp),
        Arrangement.spacedBy(3.dp),
    ) {
        if (!isMine) Words(message.name, style = MaterialTheme.typography.labelMedium, color = Viola.cream)
        Words(message.body, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun RequestCard(
    request: AttendanceRequest, avatar: String?, canReview: Boolean, isOpen: Boolean, thread: RequestThread?, busy: Boolean, photo: String?,
    onPhoto: (String) -> Unit, onOpen: () -> Unit, onDecide: (Boolean) -> Unit,
) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Portrait(avatar, request.name, 34.dp)
    Panel(Modifier.weight(1f), padding = PaddingValues(14.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = if (isOpen) "Close" else "Show more", role = Role.Button, onClick = onOpen), Arrangement.spacedBy(4.dp)) {
            Words(request.name, style = MaterialTheme.typography.titleSmall)
            Words(request.kind.words, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge, color = Viola.cream)
            Text(request.days, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        if (photo != null) AsyncImage(
            photo, "Proof photo, tap to enlarge",
            Modifier.padding(top = 10.dp).fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp)).background(Viola.inset).clickable(role = Role.Button) { onPhoto(photo) }, contentScale = ContentScale.Crop,
        )
        if (isOpen) Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            if (thread == null) Text("Loading…", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            for (message in thread?.messages.orEmpty()) Inset(Modifier.fillMaxWidth()) {
                Words(message.name, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
                Paragraph(message.body, style = MaterialTheme.typography.bodyMedium)
            }
        }
        val gap = Modifier.padding(top = 12.dp)
        when (request.status) {
            RequestStatus.Pending -> if (canReview) Row(gap, Arrangement.spacedBy(8.dp)) {
                MainButton("Accept", Modifier.weight(1f), enabled = !busy, icon = Icons.Check) { onDecide(true) }
                QuietButton("Decline", Modifier.weight(1f), Icons.Close, Viola.late) { if (!busy) onDecide(false) }
            } else State("Awaiting manager approval", Viola.quiet, gap)
            RequestStatus.Recording -> if (canReview) MainButton("Record the punch again", gap.fillMaxWidth(), enabled = !busy, icon = Icons.Refresh) { onDecide(true) } else State("Recording punch", Viola.quiet, gap)
            RequestStatus.Conflict -> {
                State("Attendance rejected this punch. Check the existing punches before submitting a correction.", Viola.late, gap)
                if (canReview) QuietButton("Decline request", gap.fillMaxWidth(), Icons.Close, Viola.late) { if (!busy) onDecide(false) }
            }
            RequestStatus.Declined -> State("Declined", Viola.late, gap)
            RequestStatus.Approved -> Row(gap, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                val by = request.approval
                if (by != null) Portrait(by.avatar, by.name, 30.dp, ring = Viola.done)
                Column {
                    Words(if (by == null) "Approved" else "Accepted by ${by.name}", style = MaterialTheme.typography.labelLarge, color = Viola.done)
                    by?.moment?.let { at -> Text(Clock.local(at).run { "${format(chatDay)}, ${format(Clock.time)}" }, style = MaterialTheme.typography.labelSmall, color = Viola.quiet) }
                }
            }
        }
    }
}

@Composable
private fun State(words: String, color: Color, modifier: Modifier) = Text(words, modifier, style = MaterialTheme.typography.bodySmall, color = color)

@Composable
private fun RequestForm(person: SignedIn, onClose: () -> Unit) {
    val context = LocalContext.current
    val today = remember { LocalDate.now(WorkspaceZone) }
    // The phone may put the app away while its camera is open, so what was written is kept outside of it.
    var kind by rememberSaveable { mutableStateOf(RequestKind.TimeOff) }
    var firstDay by rememberSaveable { mutableStateOf("$today") }
    var lastDay by rememberSaveable { mutableStateOf("$today") }
    var words by rememberSaveable { mutableStateOf("") }
    var file by rememberSaveable { mutableStateOf<String?>(null) }
    fun forget() { file?.let { File(it).delete() }; file = null }
    val takePhoto = rememberPhotoTaker(person, "proof") { shot -> forget(); file = shot.file.path }
    val photo = file?.let { FileProvider.getUriForFile(context, "${context.packageName}.files", File(it)) }
    fun draft(upload: Upload? = null) = RequestDraft(kind, LocalDate.parse(firstDay), LocalDate.parse(lastDay), words, upload)
    FormSheet(
        "New attendance request", "Send request",
        { draft(photo?.let { Upload("attendance-proof.jpg", "image/jpeg", 1) { error("only checked") } }).problem(today) }, person, "The request is sent.",
        {
            val small = photo?.takeIf { kind.needsPhoto }?.let { withContext(Dispatchers.IO) { context.smaller(it, "attendance-proof.jpg", most = 1600, quality = 85) } ?: throw java.io.IOException() }
            person.workspace.send(draft(small))
            person.talk.load()
        }, { forget(); onClose() },
    ) { RequestFields(kind, { kind = it; forget() }, today, LocalDate.parse(firstDay), LocalDate.parse(lastDay), { first, last -> firstDay = "$first"; lastDay = "$last" }, words, { words = it.take(2000) }, photo, takePhoto) }
}

@Composable
fun RequestFields(kind: RequestKind, onKind: (RequestKind) -> Unit, today: LocalDate, first: LocalDate, last: LocalDate, onDays: (LocalDate, LocalDate) -> Unit, words: String, onWords: (String) -> Unit, photo: Uri?, onPhoto: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), padding = PaddingValues(6.dp)) {
        for (one in RequestKind.offered) Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (one == kind) Viola.cream.copy(alpha = 0.12f) else Color.Transparent).clickable(role = Role.RadioButton) { if (one != kind) onKind(one) }.heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            RadioButton(one == kind, null, colors = RadioButtonDefaults.colors(selectedColor = Viola.cream))
            Words(one.words, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (kind == RequestKind.TimeOff) {
                // The last day follows the first one, so it is never before it.
                val firstField = @Composable { place: Modifier -> DayField("First day", first, place, from = today) { onDays(it, maxOf(it, last)) } }
                val lastField = @Composable { place: Modifier -> DayField("Last day", last, place, from = first) { onDays(first, it) } }
                if (isLargeText) { firstField(Modifier); lastField(Modifier) }
                else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { firstField(Modifier.weight(1f)); lastField(Modifier.weight(1f)) }
            }
            Field("Note", words, onWords, hint = "Say why", lines = 3)
        }
    }
    if (kind.needsPhoto) Panel(Modifier.fillMaxWidth()) {
        Text("Photo as proof", style = MaterialTheme.typography.titleMedium)
        if (photo != null) AsyncImage(photo, "Your photo", Modifier.padding(top = 12.dp).fillMaxWidth().height(260.dp).clip(RoundedCornerShape(18.dp)).background(Viola.inset), contentScale = ContentScale.Fit)
        QuietButton(if (photo == null) "Take a photo" else "Take it again", Modifier.fillMaxWidth().padding(top = 12.dp), Icons.Camera, onClick = onPhoto)
    }
}
