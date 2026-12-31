package com.violakrd.workspace.ui.assistant

import android.content.ClipData
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.chats.*
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.spaces.MenuItem
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The other pages of Viola AI, behind the round button. */
enum class AiPage(val title: String, val icon: ImageVector) {
    Recent("Your talks", Icons.History), Memory("Notes it remembers", Icons.Brain), Manners("How it answers", Icons.Sparkles), Developer("Keys for programs", Icons.Key), Administration("Administration", Icons.Shield);

    fun isFor(access: Access): Boolean = when (this) { Recent, Manners -> true; Memory -> access.hasAiMemory; Developer -> access.hasAiKeys; Administration -> access.runsAi }
}

/** What a finger can do in a chat. */
class ChatActions(
    val onLeave: () -> Unit = {},
    val onTab: (Boolean) -> Unit = {}, val onPage: (AiPage) -> Unit = {}, val onNew: () -> Unit = {}, val onClient: (AiClient) -> Unit = {},
    val onWords: (String) -> Unit = {}, val onMaking: (AiMaking?) -> Unit = {}, val onFiles: (List<Chosen>) -> Unit = {}, val onDrop: (Added) -> Unit = {},
    val onSend: () -> Unit = {}, val onStop: () -> Unit = {}, val onAgain: () -> Unit = {}, val onEarlier: () -> Unit = {}, val onRetry: () -> Unit = {}, val onVersions: () -> Unit = {},
    val onCopy: (String) -> Unit = {}, val onRead: (AiMessage) -> Unit = {}, val onShare: (AiMessage) -> Unit = {}, val onEdit: (AiMessage) -> Unit = {}, val onBranch: (AiMessage) -> Unit = {}, val onRemember: (AiMessage) -> Unit = {},
    val onLink: (String) -> Unit = {}, val onOpenFile: (AiFile) -> Unit = {}, val onOpenMade: (String) -> Unit = {}, val onSaveMade: (String) -> Unit = {}, val picture: (AiFile) -> Any? = { null },
)

@Composable
fun AssistantScreen(person: SignedIn, onLeave: () -> Unit, onPage: (AiPage) -> Unit) {
    val model = person.assistant
    val talk = model.talk
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val browser = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val voice = remember { Voice(context) }
    var manners by remember { mutableStateOf(false) }
    if (manners) MannersForm(person) { manners = false }
    DisposableEffect(Unit) { onDispose { voice.close() } }
    val save = rememberSaver(person)
    var edits by remember { mutableStateOf<AiMessage?>(null) }
    var remembers by remember { mutableStateOf<AiMessage?>(null) }
    var choosesVersion by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<ShownFile?>(null) }
    LaunchedEffect(Unit) {
        model.chats.refresh()
        if (person.access.canWorkWithAi) model.clients.refresh()
        if (!talk.isAnswering && talk.id != null) talk.refresh()
    }
    val ai = person.workspace.assistant
    fun open(name: String, address: okhttp3.HttpUrl, isPicture: Boolean) {
        if (isPicture || name.endsWith(".pdf", ignoreCase = true)) shown = ShownFile(name, address, isPicture) else person.openFile(address, name)
    }
    AssistantContent(
        talk, person.access, model.isWork, model.clients.value, voice.reads,
        ChatActions(
            onLeave = onLeave,
            onTab = { model.isWork = it }, onPage = { if (it == AiPage.Manners) manners = true else onPage(it) }, onNew = model::startNew, onClient = { talk.client = it; talk.problem = null },
            onWords = { talk.words = it.take(AiQuestion.MOST) }, onMaking = { talk.making = it }, onFiles = talk::add, onDrop = talk::remove,
            onSend = talk::send, onStop = talk::stop, onAgain = talk::askAgain, onEarlier = { talk.loadEarlier() }, onRetry = { talk.refresh() }, onVersions = { choosesVersion = true },
            onCopy = { text -> scope.launch { clipboard.setClipEntry(ClipData.newPlainText("Viola AI", text).toClipEntry()) }; if (android.os.Build.VERSION.SDK_INT < 33) person.tell("Copied") },
            onRead = { voice.read(it) { person.tell("This phone has no voice for this language.", isProblem = true) } },
            onShare = { shareWords(context, it.content) }, onEdit = { edits = it }, onBranch = { talk.branch(it) }, onRemember = { remembers = it },
            onLink = { link ->
                val inside = person.workspace.file(link)?.takeIf { it.host == person.graph.site.host }
                val outside = Markdown.webLink(link)
                if (inside != null) person.graph.links.open(inside.toString()) else if (outside != null) runCatching { browser.openUri(outside) }
            },
            onOpenFile = { open(it.originalName.ifBlank { "file" }, ai.address(it), it.isPicture) },
            onOpenMade = { name -> talk.id?.let { open(name, ai.address(it, name), false) } },
            onSaveMade = { name -> talk.id?.let { save(ai.address(it, name), name) } },
            picture = ai::address,
        ),
    )
    edits?.let { message ->
        var said by remember(message) { mutableStateOf(message.content) }
        AskSheet("Edit message", "Save and ask again", null, false, { edits = null }, { if (said.isNotBlank()) { talk.edit(message, said); edits = null } }) {
            Field("Message", said, { said = it.take(AiQuestion.MOST) }, lines = 4)
            Text("Viola AI answers again. What came after this message stays in the earlier versions.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        }
    }
    remembers?.let { message -> RememberSheet(person, talk, message) { remembers = null } }
    if (choosesVersion) VersionsSheet(talk.versions, { talk.goBack(it) }) { choosesVersion = false }
    shown?.let { file -> FileSheet(person, file, { save(file.address, file.name) }) { shown = null } }
}

@Composable
fun AssistantContent(talk: Talk, access: Access, isWork: Boolean, clients: List<AiClient>?, reads: String?, actions: ChatActions) {
    val room = LocalRoom.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val isTyping = WindowInsets.ime.getBottom(density) > 0
    val behind = rememberHazeState()
    // The kind of a talk is chosen before it begins. After that nothing stands over the messages.
    val hasTalk = talk.messages.isNotEmpty() || talk.id != null
    var headHigh by remember { mutableIntStateOf(0) }
    var barHigh by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(ChatLook.low)) {
        Box(Modifier.fillMaxSize().hazeSource(behind)) {
            AnswerGlow(talk.isAnswering, isCalm = talk.activity == null)
            val edges = with(density) { PaddingValues(top = headHigh.toDp(), bottom = barHigh.toDp()) }
            if (talk.messages.isEmpty()) Box(Modifier.padding(edges)) { Beginning(talk, isWork, actions, isTyping) } else Messages(talk, reads, edges, actions)
        }
        CompositionLocalProvider(LocalBehind provides behind) {
            Box(Modifier.fillMaxWidth().onSizeChanged { headHigh = it.height }.padding(top = room.calculateTopPadding()).padding(horizontal = 16.dp, vertical = 6.dp)) {
                GlassCircle(Icons.Left, "Leave Viola AI", Modifier.align(Alignment.CenterStart), onClick = actions.onLeave)
                if (access.canWorkWithAi && !hasTalk) Tabs(isWork, Modifier.align(Alignment.Center), actions.onTab)
                Row(Modifier.align(Alignment.CenterEnd), Arrangement.spacedBy(8.dp)) {
                    if (hasTalk) GlassCircle(Icons.Compose, "New talk", enabled = !talk.isAnswering, onClick = actions.onNew)
                    AiMenu(talk, access, actions)
                }
            }
            Composer(
                talk, if (isWork) clients.orEmpty() else null, actions,
                Modifier.align(Alignment.BottomCenter).onSizeChanged { barHigh = it.height }.imePadding().padding(bottom = if (isTyping) 8.dp else room.calculateBottomPadding() + 8.dp).widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun Tabs(isWork: Boolean, modifier: Modifier, onTab: (Boolean) -> Unit) = Row(modifier.width(148.dp).chatGlass(CircleShape).padding(3.dp)) {
    val view = LocalView.current
    for ((name, value) in listOf("Chat" to false, "Client" to true)) Box(
        Modifier.weight(1f).clip(CircleShape).background(if (isWork == value) Viola.cream else Color.Transparent).clickable(role = Role.Tab) { view.tick(); onTab(value) }
            .semantics { selected = isWork == value }.heightIn(min = 38.dp), Alignment.Center,
    ) { Text(name, style = MaterialTheme.typography.titleSmall.copy(fontSize = tight(14, 1.2f)), color = if (isWork == value) Viola.onCream else Viola.quiet, maxLines = 1) }
}

@Composable
private fun AiMenu(talk: Talk, access: Access, actions: ChatActions) = Box {
    var opens by remember { mutableStateOf(false) }
    GlassCircle(Icons.More, "Viola AI menu") { opens = true }
    DropdownMenu(opens, { opens = false }, shape = RoundedCornerShape(22.dp), containerColor = ChatLook.cards[0]) {
        MenuItem("New talk", Icons.Compose) { opens = false; actions.onNew() }
        for (page in AiPage.entries.filter { it.isFor(access) }) MenuItem(page.title, page.icon) { opens = false; actions.onPage(page) }
        if (talk.versions.isNotEmpty() && !talk.isAnswering) MenuItem("Earlier versions", Icons.Branch) { opens = false; actions.onVersions() }
    }
}

/** The client whose notes answer, inside the writing box. Once a talk has begun it stays the same. */
@Composable
private fun ClientChip(talk: Talk, clients: List<AiClient>, onClient: (AiClient) -> Unit) {
    var opens by remember { mutableStateOf(false) }
    val view = LocalView.current
    val client = talk.client
    val color = if (client == null) Viola.onCream else Viola.text
    Box(
        Modifier.clip(CircleShape).clickable(!talk.isClientFixed, role = Role.Button) { view.tick(); opens = true }
            .clearAndSetSemantics { contentDescription = "Client, ${client?.name ?: "none"}"; role = Role.Button; if (talk.isClientFixed) disabled() else onClick { opens = true; true } }.heightIn(min = 44.dp).padding(horizontal = 4.dp),
        Alignment.Center,
    ) {
        Row(Modifier.widthIn(max = 260.dp).clip(CircleShape).background(if (client == null) Viola.cream else Color(0x1AFFFFFF)).heightIn(min = 36.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            if (client != null) Logo(client.logo, client.name, 22.dp) else Icon(Icons.Building, null, Modifier.size(15.dp), color)
            Words(client?.name ?: "Choose a client", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, color = color, maxLines = 1)
            if (!talk.isClientFixed) Icon(Icons.Down, null, Modifier.size(12.dp), color.copy(alpha = 0.7f))
        }
    }
    if (opens) ChoiceSheet("Client", clients.mapIndexed { place, one -> Option(place, one.name, one.logo, isClient = true) }, setOf(clients.indexOfFirst { it.id == talk.client?.id }), 1, { chosen -> clients.getOrNull(chosen.first())?.let(onClient) }) { opens = false }
}

@Composable
private fun Beginning(talk: Talk, isWork: Boolean, actions: ChatActions, isTyping: Boolean) {
    val problem = talk.error
    if (talk.id != null && problem != null) return Quiet(Icons.Offline, "The chat could not be loaded", problem, retry = actions.onRetry)
    if (talk.id != null && talk.loading) return Waiting()
    BoxWithConstraints(Modifier.fillMaxSize().tapHidesKeyboard(), Alignment.Center) {
        val size = min(min(maxWidth * 0.78f, maxHeight - 96.dp), 250.dp)
        val isTall = maxHeight > 160.dp
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            if (size > 90.dp) WelcomeFigure(size)
            if (!isTyping || isTall) TypedLines(Modifier.padding(horizontal = 16.dp))
            if (isWork && talk.client == null) Text("Choose a client. Viola AI then answers with what the team knows about them.", Modifier.padding(horizontal = 32.dp), style = MaterialTheme.typography.bodyMedium, color = ChatLook.soft, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Messages(talk: Talk, reads: String?, edges: PaddingValues, actions: ChatActions) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var follows by remember(talk) { mutableStateOf(true) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(list, talk) {
        snapshotFlow { dragged to list.canScrollForward }.collect { (finger, more) -> if (!more) follows = true else if (finger) follows = false }
    }
    val last = talk.messages.lastOrNull()
    // A new question always comes into view. An answer is followed until the person scrolls away from it.
    LaunchedEffect(talk, talk.messages.lastOrNull { it.isMine }?.key) { follows = true }
    LaunchedEffect(talk, talk.messages.size, last?.content?.length, last?.attachments?.size, talk.activity, talk.problem, talk.documents.size, follows) {
        if (follows) {
            val items = list.layoutInfo.totalItemsCount
            if (items > 0) { list.scrollToItem(items - 1); list.scrollBy(100_000f) }
        }
    }
    var high by remember { mutableIntStateOf(0) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val (above, below) = with(density) { edges.calculateTopPadding().toPx() to edges.calculateBottomPadding().toPx() }
    Box(Modifier.fillMaxSize().onSizeChanged { high = it.height }) {
        LazyColumn(Modifier.fillMaxSize().tapHidesKeyboard().fadingBehind({ above }) { high - below }, list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = edges.calculateTopPadding() + 12.dp, bottom = edges.calculateBottomPadding() + 12.dp), verticalArrangement = Arrangement.spacedBy(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (talk.error != null) item("old") { OldNews(talk.error!!) }
            if (talk.before != null) item("earlier") { SmallButton(if (talk.loading) "Loading…" else "Load earlier messages", Icons.Up, onClick = actions.onEarlier) }
            items(talk.messages, { it.key }) { message ->
                val isNow = talk.isAnswering && message.key == last?.key && !message.isMine
                if (message.isMine) Mine(message, !talk.isAnswering, actions) else Answer(message, talk, isNow, reads == message.key, actions)
            }
            val loose = talk.documents.filter { one -> talk.messages.none { message -> "name=" + java.net.URLEncoder.encode(one.name, "UTF-8").replace("+", "%20") in message.content || "name=${one.name}" in message.content } }
            if (loose.isNotEmpty() && !talk.isAnswering) item("files") { Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (one in loose) MadeFile(one.name, actions) } }
            if (!talk.isAnswering && (talk.problem != null || talk.canAskAgain)) item("problem") {
                Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Words(talk.problem ?: "This question has no answer yet.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (talk.problem == null) Viola.quiet else Viola.late)
                    if (talk.canAskAgain) SmallButton("Try again", Icons.Refresh, onClick = actions.onAgain)
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(!follows && list.canScrollForward, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = edges.calculateBottomPadding() + 8.dp)) {
            GlassCircle(Icons.Down, "To the last message") { scope.launch { list.animateScrollToItem(list.layoutInfo.totalItemsCount - 1); follows = true } }
        }
    }
}

@Composable
private fun Mine(message: AiMessage, isStill: Boolean, actions: ChatActions) = Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.End) {
    for (file in message.attachments) GivenFile(file, actions)
    // The colours of an answer shine through it.
    val ground by animateFloatAsState(if (isStill) 1f else .45f, tween(1_200), label = "own")
    SelectionContainer(Modifier.fillMaxWidth(0.86f).wrapContentWidth(Alignment.End)) {
        Words(message.content, Modifier.clip(RoundedCornerShape(22.dp)).ownGround(ground).padding(horizontal = 16.dp, vertical = 11.dp), style = MaterialTheme.typography.bodyLarge, color = Color.White)
    }
    if (isStill) Row {
        Small(Icons.Copy, "Copy") { actions.onCopy(message.content) }
        if (message.id != null) Small(Icons.Pencil, "Edit message") { actions.onEdit(message) }
    }
}

@Composable
private fun Answer(message: AiMessage, talk: Talk, isNow: Boolean, isRead: Boolean, actions: ChatActions) = Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    val seconds = message.durationMs?.let { (it + 500) / 1000 }
    if (seconds != null && seconds > 0) Text("Worked for ${if (seconds < 60) "${seconds}s" else "${seconds / 60}m ${seconds % 60}s"}", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    for (file in message.attachments) GivenFile(file, actions)
    if (message.content.isNotEmpty()) SelectionContainer { MarkText(message.content, onCopy = actions.onCopy, onLink = actions.onLink) { MadeFile(it, actions) } }
    val activity = talk.activity
    if (isNow && activity == AiActivity.Picture) Box(Modifier.widthIn(max = 560.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(22.dp)).background(Color(0x0FFFFFFF)), Alignment.Center) {
        LoadingIndicator(Modifier.size(72.dp), color = Viola.cream)
        Text(activity.words, Modifier.align(Alignment.BottomEnd).padding(16.dp).clip(CircleShape).background(ChatLook.cards[0]).padding(horizontal = 12.dp, vertical = 7.dp), style = MaterialTheme.typography.bodySmall)
    } else if (isNow && activity != null) Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        LoadingIndicator(Modifier.size(26.dp), color = Viola.cream)
        Text(activity.words, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    }
    if (!isNow && message.content.isNotBlank()) Row {
        Small(Icons.Copy, "Copy") { actions.onCopy(message.content) }
        Small(if (isRead) Icons.Close else Icons.Speaker, if (isRead) "Stop reading" else "Read aloud", if (isRead) Viola.cream else Viola.quiet) { actions.onRead(message) }
        Small(Icons.Share, "Share") { actions.onShare(message) }
        if (message.id != null && !talk.isAnswering) {
            Small(Icons.Branch, "New chat from here") { actions.onBranch(message) }
            if (talk.isWork) Small(Icons.Brain, "Save to client memory") { actions.onRemember(message) }
        }
    }
}

@Composable
private fun Small(icon: ImageVector, words: String, tint: Color = ChatLook.soft, onClick: () -> Unit) = IconButton(onClick, Modifier.size(44.dp)) { Icon(icon, words, Modifier.size(18.dp), tint) }

/** A picture, or the card of any other file, that belongs to a message. */
@Composable
private fun GivenFile(file: AiFile, actions: ChatActions) {
    if (!file.isPicture) return FileCard(file.originalName.ifBlank { "File" }, { actions.onOpenFile(file) }, null)
    val shape = if (file.width != null && file.height != null && file.height!! > 0) (file.width!!.toFloat() / file.height!!).coerceIn(0.4f, 2.6f) else 1f
    Box(
        Modifier.widthIn(max = 440.dp).fillMaxWidth(if (shape < 0.8f) 0.72f else 1f).aspectRatio(shape).clip(RoundedCornerShape(17.dp)).background(ChatLook.cards[0])
            .clickable(role = Role.Image, onClickLabel = "Open") { actions.onOpenFile(file) }, Alignment.Center,
    ) {
        Icon(Icons.Picture, null, Modifier.size(28.dp), Viola.faint)
        AsyncImage(actions.picture(file), file.originalName.ifBlank { "Picture" }, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun MadeFile(name: String, actions: ChatActions) = FileCard(name, { actions.onOpenMade(name) }) { actions.onSaveMade(name) }

@Composable
private fun FileCard(name: String, onOpen: () -> Unit, onSave: (() -> Unit)?) = Row(
    Modifier.widthIn(max = 440.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ChatLook.other).clickable(role = Role.Button, onClick = onOpen).padding(start = 14.dp, end = 6.dp).heightIn(min = 58.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val end = name.substringAfterLast('.', "").uppercase().take(5)
    Icon(if (end == "PDF") Icons.Pdf else Icons.File, null, Modifier.size(22.dp), Viola.cream)
    Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
        Words(name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
        Text(if (end == "PDF") "PDF, tap to read" else if (end.isEmpty()) "File" else "$end file", style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
    }
    if (onSave != null) IconButton(onSave) { Icon(Icons.Download, "Save $name", Modifier.size(19.dp), Viola.text) }
}

/** What Viola AI can read. */
private val readable = arrayOf(
    "image/*", "application/pdf", "text/*", "application/json", "application/xml", "application/javascript",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
)

@Composable
private fun Composer(talk: Talk, clients: List<AiClient>?, actions: ChatActions, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var opens by remember { mutableStateOf(false) }
    val add = { addresses: List<android.net.Uri> ->
        scope.launch { actions.onFiles(withContext(Dispatchers.IO) { addresses.mapNotNull { one -> context.readable(one)?.let { Chosen(one, it) } } }) }
        Unit
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(AiQuestion.MOST_FILES), add)
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), add)
    Row(modifier, Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        Box {
            GlassCircle(Icons.Plus, "Add a file, or make something", enabled = !talk.isAnswering) { opens = true }
            DropdownMenu(opens, { opens = false }, shape = RoundedCornerShape(22.dp), containerColor = ChatLook.cards[0]) {
                MenuItem("Photos", Icons.Pictures) { opens = false; photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                MenuItem("Files", Icons.Clip) { opens = false; documents.launch(readable) }
                MenuItem("Create PDF", Icons.Pdf) { opens = false; actions.onMaking(AiMaking.Pdf) }
                MenuItem("Create image", Icons.Picture) { opens = false; actions.onMaking(AiMaking.Picture) }
            }
        }
        // The client, the files and what is to be made lie over the words, in the same field.
        Column(Modifier.weight(1f).chatGlass(RoundedCornerShape(22.dp)), Arrangement.spacedBy(6.dp)) {
        // Below messages the reason stands under the answer. Without any, it has no other place.
        val problem = talk.problem.takeIf { talk.messages.isEmpty() }
        AnimatedVisibility(problem != null) { Text(problem.orEmpty(), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.late) }
        if (talk.files.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 10.dp), Arrangement.spacedBy(8.dp)) {
            for (file in talk.files) Row(Modifier.widthIn(max = 250.dp).clip(RoundedCornerShape(16.dp)).background(ChatLook.onGlass).padding(start = 8.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(ChatLook.face), Alignment.Center) {
                    Icon(if (file.isPicture) Icons.Picture else Icons.File, null, Modifier.size(18.dp), Viola.cream)
                    if (file.isPicture) AsyncImage(file.address ?: file.file?.let(actions.picture), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f, fill = false)) {
                    Words(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    file.words?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = if (file.problem != null || file.file?.processingError == true) Viola.late else Viola.quiet) }
                }
                IconButton({ actions.onDrop(file) }, Modifier.size(40.dp)) { Icon(Icons.Close, "Remove ${file.name}", Modifier.size(16.dp), Viola.quiet) }
            }
        }
        talk.making?.let { making ->
            Row(Modifier.padding(start = 8.dp, top = 8.dp).clip(CircleShape).background(Viola.cream.copy(alpha = 0.14f)).clickable(role = Role.Button, onClickLabel = "Clear") { actions.onMaking(null) }.padding(horizontal = 14.dp, vertical = 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(if (making == AiMaking.Pdf) Icons.Pdf else Icons.Picture, null, Modifier.size(16.dp), Viola.cream)
                Text(if (making == AiMaking.Pdf) "Create PDF" else "Create image", style = MaterialTheme.typography.titleSmall, color = Viola.cream)
                Icon(Icons.Close, null, Modifier.size(14.dp), Viola.cream)
            }
        }
        if (clients != null) Box(Modifier.padding(start = 4.dp, top = 4.dp)) { ClientChip(talk, clients, actions.onClient) }
        ChatField(talk.words, "Ask Viola AI…", actions.onWords, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), lines = 7, most = AiQuestion.MOST)
        }
        if (talk.isAnswering) Box(Modifier.size(ChatLook.key).clip(CircleShape).background(Viola.cream).clickable(role = Role.Button, onClick = actions.onStop).semantics { contentDescription = "Stop" }, Alignment.Center) { Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(Viola.onCream)) }
        else GlassCircle(Icons.Up, "Send", look = if (talk.canSend) Glassy.Main else Glassy.Tinted, enabled = talk.canSend, onClick = actions.onSend)
    }
}

/** A question on a sheet from below, with one button. */
@Composable
internal fun AskSheet(title: String, action: String, problem: String?, busy: Boolean, onClose: () -> Unit, onDone: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = { if (!busy) onClose() }, containerColor = ChatLook.sheet, shape = RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp), Arrangement.spacedBy(14.dp)) {
            Words(title, style = MaterialTheme.typography.headlineSmall)
            content()
            if (problem != null) Words(problem, style = MaterialTheme.typography.bodyMedium, color = Viola.late)
            MainButton(action, Modifier.fillMaxWidth(), busy = busy, onClick = onDone)
        }
    }
}

@Composable
private fun RememberSheet(person: SignedIn, talk: Talk, message: AiMessage, onClose: () -> Unit) {
    var found by remember { mutableStateOf<AiSummary?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val client = talk.client ?: return onClose()
    LaunchedEffect(message) { try { found = person.workspace.assistant.summary(client.id, message.id!!) } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (error: WorkspaceError) { problem = error.message } }
    AskSheet("Save to client memory", if (problem != null) "Close" else "Save for the team", problem, busy || found == null && problem == null, onClose, {
        val summary = found
        if (problem != null || summary == null) onClose() else person.scope.launch {
            busy = true
            if (person.attempt { person.workspace.assistant.save(client.id, message.id!!, summary) }) { person.tell("Saved to the memory of ${client.name}."); onClose() }
            busy = false
        }
    }) {
        Words("Everyone who may work with ${client.name} sees this. Read it before you save.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        found?.let { summary -> Inset(Modifier.fillMaxWidth()) { MarkText(summary.summary, onCopy = {}, onLink = {}) { } } }
    }
}

@Composable
private fun VersionsSheet(versions: List<AiVersion>, onChoose: (AiVersion) -> Unit, onClose: () -> Unit) = ModalBottomSheet(onDismissRequest = onClose, containerColor = ChatLook.sheet, shape = RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp)) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 40.dp), Arrangement.spacedBy(8.dp)) {
        Text("Earlier versions", Modifier.padding(4.dp), style = MaterialTheme.typography.headlineSmall)
        Text("How the chat was before a message was changed. The chat as it is now stays here too.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        for (one in versions) FormRow(one.label.ifBlank { "Earlier version" }, onClick = { onChoose(one); onClose() }) {
            parseWorkspaceTime(one.createdAt)?.let { Text(Clock.local(it).format(Clock.day), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }
            Icon(Icons.Undo, null, Modifier.size(17.dp), Viola.cream)
        }
    }
}
