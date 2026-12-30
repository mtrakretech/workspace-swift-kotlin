package com.violakrd.workspace.ui.spaces

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.clients.FileActions
import com.violakrd.workspace.ui.clients.FileViewer
import com.violakrd.workspace.ui.clients.colorOf
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.assistant.WriteForm
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.shell.underHeader
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/** What is open over the board. */
private sealed interface Over {
    data class More(val item: BoardItem) : Over
    data class Write(val card: Int?, val spot: Spot) : Over
    data class Refer(val card: Int?, val spot: Spot) : Over
    data class Plan(val task: Int?, val spot: Spot) : Over
    data class Rename(val card: Int) : Over
    data class Keep(val card: Int) : Over
    data class Paint(val card: Int) : Over
    data class Delete(val card: Int) : Over
    data class Show(val card: Int, val asset: Int) : Over
    data class Ask(val spot: Spot) : Over
    data object Library : Over
    data object Help : Over
}

@Composable
fun BoardScreen(person: SignedIn, id: Int, name: String, card: Int?, onBack: () -> Unit) {
    val model = remember(person, id) { person.spaces.board(id) }
    val scene = model.scene
    val settings = person.graph.settings
    val context = LocalContext.current
    val links = LocalUriHandler.current
    var over by remember { mutableStateOf<Over?>(null) }
    var asked by rememberSaveable { mutableStateOf(card) }
    var room by remember { mutableStateOf<BoardPoint?>(null) }
    DisposableEffect(model) {
        model.isOpen = true
        model.page.refresh()
        onDispose { model.isOpen = false; scene.pulled = null; scene.waiting = null }
    }
    val page = model.page.value
    val spots = remember(page, model.taskPlaces) { page?.spots(model.taskPlaces).orEmpty() }

    fun fit() { room?.let { scene.view = BoardView.of(spots.keys.map { item -> scene.box(spots, item) }, it.x, it.y) } }
    // The first look: the card that a link named, or everything. It waits until every card knows its height.
    LaunchedEffect(page != null, room, asked) {
        val place = room ?: return@LaunchedEffect
        if (page == null || scene.view != null && asked == null) return@LaunchedEffect
        snapshotFlow { spots.keys.all { it in scene.sizes } }.first { it }
        val wanted = asked?.let(::BoardItem)
        if (wanted in spots) scene.view = BoardView.at(scene.box(spots, wanted!!), place.x, place.y) else if (scene.view == null) fit()
        asked = null
    }
    /** The middle of what is on the screen, for something new. */
    fun middle(): Spot {
        val at = room?.let { (scene.view ?: BoardView()).toBoard(BoardPoint(it.x / 2, it.y / 2)) } ?: BoardPoint(0f, 0f)
        return Spot((at.x - BoardShape.WIDTH / 2).roundToInt(), (at.y - 80).roundToInt())
    }
    fun find(id: Int?) = page?.cards?.firstOrNull { it.id == id }
    fun open(address: String) {
        // Our own site opens inside the app, anything else in the browser.
        val ours = person.workspace.http.resolve(address)?.host == person.workspace.http.site.host
        if (ours) person.graph.links.open(address) else runCatching { links.openUri(address) }.onFailure { person.tell("The link could not be opened.", isProblem = true) }
    }
    val save = rememberSaver(person)
    fun openFile(address: String, title: String) { person.workspace.http.resolve(address)?.let { person.openFile(it, title) } }

    val tools = BoardTools(
        onTask = if (page?.canCreateTask == true) ({ over = Over.Plan(null, middle()) }) else null, onText = { over = Over.Write(null, middle()) }, onAsk = if (person.access.canOpen(Area.Assistant)) ({ over = Over.Ask(middle()) }) else null, onReference = { over = Over.Refer(null, middle()) },
        onUndo = if (model.history.done.isNotEmpty() && !model.isSaving) model::undo else null, onRedo = if (model.history.undone.isNotEmpty() && !model.isSaving) model::redo else null,
        onFit = ::fit, onZoom = { times -> room?.let { place -> BoardPoint(place.x / 2, place.y / 2).let { scene.view = scene.view?.pinched(it, it, times) } } },
        onArrange = { room?.let { model.arrange(spots, it.x, it.y, ::fit) } }, onGrid = { settings.hasGrid = !settings.hasGrid }, onLibrary = { over = Over.Library }, onHelp = { over = Over.Help },
    )
    BoardContent(
        page, page?.space?.name ?: name, model.page.error, scene, model.taskPlaces, settings.hasGrid, model.isSaving, tools,
        BoardActions(
            onOpen = { item ->
                val one = find(item.id).takeIf { !item.isTask }
                over = if (one?.isText == true && page?.canEdit == true) Over.Write(one.id, one.spot) else Over.More(item)
            },
            onHold = { over = Over.More(it) }, onDrop = model::move, onConnect = model::connect,
        ),
        onCut = model::cut, onRoom = { room = it }, onBack = onBack,
    ) { model.page.refresh() }

    if (page == null) return
    val close = { over = null }
    when (val now = over) {
        null -> Unit
        is Over.More -> {
            val one = if (now.item.isTask) page.taskCards.firstOrNull { it.first.id == now.item.id }?.second else find(now.item.id)
            if (one == null) close() else ModalBottomSheet(close, containerColor = Viola.raised, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                CardDetails(
                    one, page, person.access.canEditBoardTasks,
                    CardChoices(
                        onWrite = { over = Over.Write(one.id, one.spot) }, onAttach = { over = Over.Refer(one.id, one.spot) }, onEditTask = { over = Over.Plan(now.item.id, one.spot) },
                        onJoin = { scene.waiting = now.item to true; close() }, onRename = { over = Over.Rename(one.id) }, onPaint = { over = Over.Paint(one.id) },
                        onDuplicate = { model.duplicate(one); close() }, onKeep = { over = Over.Keep(one.id) },
                        onCopyLink = {
                            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", "${person.workspace.http.address("spaces/$id")}#node-${one.id}"))
                            person.tell("The link is copied.")
                            close()
                        },
                        onCut = { model.cut(it) }, onDelete = { over = Over.Delete(one.id) },
                        onAsset = { asset -> if (asset.media != null) over = Over.Show(one.id, asset.id) else if (asset.kind == "file") openFile(asset.url, asset.name) else open(asset.url) },
                        onFile = { openFile(person.workspace.http.address("spaces/files/${one.id}").toString(), one.fileName.orEmpty()) }, onLink = { open(one.words) },
                    ),
                )
            }
        }
        is Over.Write -> TextForm(person, model, find(now.card), now.spot, close)
        is Over.Refer -> ReferenceForm(person, model, find(now.card), now.spot, close)
        is Over.Plan -> TaskForm(person, model, page, page.taskCards.firstOrNull { it.first.id == now.task }, now.spot, close)
        is Over.Rename -> find(now.card)?.let { one -> NameDialog("Rename the card", one.title.orEmpty(), canBeEmpty = true, close) { model.rename(one, it); close() } }
        is Over.Keep -> find(now.card)?.let { one -> NameDialog("Name in the library", one.title.orEmpty(), canBeEmpty = false, close) { model.keep(one, it); close() } }
        is Over.Paint -> find(now.card)?.let { one -> ColorDialog("Line color", colorOf(one.color) ?: Color(0xFFA78BFA), { model.paint(one, it); close() }, close) }
        is Over.Delete -> find(now.card)?.let { one ->
            val isTask = one.kind == CardKind.Task
            Question(
                if (isTask) "Remove this box?" else "Delete “${one.shownTitle}”?", { Text(if (isTask) "The task stays in the calendar." else "It goes away for everyone, with its files. This cannot be undone.") },
                yes = if (isTask) "Remove" else "Delete", isDanger = true, onNo = close,
            ) { model.delete(one); close() }
        }
        is Over.Show -> {
            val files = remember(page, now.card) { find(now.card)?.assets.orEmpty().filter { it.media != null } }
            val shown = files.map { ClientAsset(it.id, name = it.name) }
            val first = shown.firstOrNull { it.id == now.asset }
            fun address(asset: ClientAsset) = person.workspace.http.address("spaces/assets/${asset.id}")
            if (first == null) close() else FileViewer(
                shown, first, FileActions(picture = { asset, _ -> address(asset).toString() }, onSave = { save(address(it), it.name) }), person.graph.downloads, ::address, { person.openFile(address(it), it.name) }, close,
            )
        }
        is Over.Ask -> WriteForm(person, { model.addText(it, now.spot) }, close)
        Over.Library -> ModalBottomSheet(close, containerColor = Viola.raised) { LibraryList(page.library) { model.insert(it, middle()); close() } }
        Over.Help -> Question("How a board works", { HelpWords(page.canEdit) }, yes = "Got it", no = "", onNo = close, onYes = close)
    }
}

class BoardTools(
    val onTask: (() -> Unit)? = null, val onText: () -> Unit = {}, val onAsk: (() -> Unit)? = null, val onReference: () -> Unit = {}, val onUndo: (() -> Unit)? = null, val onRedo: (() -> Unit)? = null,
    val onFit: () -> Unit = {}, val onZoom: (Float) -> Unit = {}, val onArrange: () -> Unit = {}, val onGrid: () -> Unit = {}, val onLibrary: () -> Unit = {}, val onHelp: () -> Unit = {},
)

@Composable
fun BoardContent(
    page: BoardPage?, name: String, problem: String?, scene: BoardScene, taskPlaces: Map<Int, Spot>, hasGrid: Boolean, isSaving: Boolean, tools: BoardTools, actions: BoardActions,
    onCut: (BoardWire) -> Unit, onRoom: (BoardPoint) -> Unit, onBack: () -> Unit, onRetry: () -> Unit,
) {
    var isHand by rememberSaveable { mutableStateOf(false) }
    var cuts by remember { mutableStateOf<Pair<BoardWire, BoardPoint>?>(null) }
    Column(Modifier.fillMaxSize().padding(top = LocalRoom.current.calculateTopPadding())) {
        Header(name, onBack = onBack, alwaysFloats = page != null) {
            if (isSaving) CircularProgressIndicator(Modifier.size(18.dp), Viola.cream, 2.dp)
            if (page != null) RoundButton(Icons.Fit, "Show everything", size = 44.dp, onClick = tools.onFit)
        }
        if (page == null) {
            if (problem != null) Quiet(Icons.Offline, "The space could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val bar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 84.dp
            LaunchedEffect(maxWidth, maxHeight, bar) { onRoom(BoardPoint(maxWidth.value, (maxHeight - bar).value)) }
            BoardCanvas(page, scene, taskPlaces, hasGrid, isHand, BoardActions(actions.onOpen, actions.onHold, actions.onDrop, actions.onConnect) { wire, at -> cuts = wire to at }, Modifier.fillMaxSize(), above = underHeader())
            if (page.cards.isEmpty()) Box(Modifier.fillMaxSize().padding(bottom = bar), Alignment.Center) {
                Quiet(Icons.Sparkles, "Your space is ready", if (page.canEdit) "Add text, files or links, then join them to a task." else "No ideas have been added yet.")
            }
            Column(Modifier.align(Alignment.TopCenter).padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (problem != null) OldNews(problem)
                if (scene.waiting != null) Row(Modifier.padding(horizontal = 12.dp).clip(RoundedCornerShape(28.dp)).background(Viola.cream).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Touch the card to join it with", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge, color = Viola.onCream)
                    TextButton({ scene.waiting = null }) { Text("Cancel", color = Viola.onCream) }
                }
            }
            cuts?.let { (wire, at) ->
                Box(Modifier.offset(at.x.dp, at.y.dp)) {
                    DropdownMenu(true, { cuts = null }, offset = DpOffset((-24).dp, 0.dp), containerColor = Viola.raised) { MenuItem("Cut this line", Icons.Scissors, Viola.late) { cuts = null; onCut(wire) } }
                }
            }
            Toolbar(page, tools, hasGrid, isHand, { isHand = !isHand }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 14.dp))
        }
    }
}

@Composable
private fun Toolbar(page: BoardPage, tools: BoardTools, hasGrid: Boolean, isHand: Boolean, onHand: () -> Unit, modifier: Modifier) {
    var opens by remember { mutableStateOf(false) }
    Row(modifier.widthIn(max = 440.dp).clip(CircleShape).background(Color(0xF21C1C1E)).border(1.dp, Viola.line, CircleShape).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (page.canEdit) {
            tools.onTask?.let { Tool(Icons.Calendar, "New task", onClick = it) }
            Tool(Icons.Letters, "Add text", onClick = tools.onText)
            Tool(Icons.Picture, "Add files or links", onClick = tools.onReference)
            Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 24.dp).background(Viola.line))
            Tool(Icons.Undo, "Undo", isOn = tools.onUndo != null) { tools.onUndo?.invoke() }
            Tool(Icons.Redo, "Redo", isOn = tools.onRedo != null) { tools.onRedo?.invoke() }
            Tool(Icons.Hand, if (isHand) "Move cards again" else "Only move the board", isChosen = isHand, onClick = onHand)
        }
        Box(Modifier.then(if (page.canEdit) Modifier.weight(1f) else Modifier), Alignment.Center) {
            Row { Tool(Icons.More, "More", onClick = { opens = true }) }
            DropdownMenu(opens, { opens = false }, containerColor = Viola.raised) {
                if (page.canEdit) {
                    tools.onAsk?.let { MenuItem("Write with Viola AI", Icons.Sparkles) { opens = false; it() } }
                    MenuItem("Arrange everything", Icons.Arrange) { opens = false; tools.onArrange() }
                    MenuItem("Library", Icons.Library) { opens = false; tools.onLibrary() }
                }
                MenuItem("Zoom in", Icons.Plus) { tools.onZoom(1.4f) }
                MenuItem("Zoom out", Icons.Minus) { tools.onZoom(1 / 1.4f) }
                MenuItem(if (hasGrid) "Hide the points" else "Show the points", Icons.Grid) { opens = false; tools.onGrid() }
                MenuItem("How it works", Icons.Bulb) { opens = false; tools.onHelp() }
            }
        }
    }
}

@Composable
private fun RowScope.Tool(icon: ImageVector, words: String, isOn: Boolean = true, isChosen: Boolean = false, onClick: () -> Unit) = Box(
    Modifier.weight(1f, fill = false).size(48.dp).clip(CircleShape).background(if (isChosen) Viola.cream else Color.Transparent).clickable(isOn, words, Role.Button, onClick = onClick),
    Alignment.Center,
) { Icon(icon, words, Modifier.size(21.dp).alpha(if (isOn) 1f else 0.35f), if (isChosen) Viola.onCream else Viola.text) }

@Composable
private fun HelpWords(canEdit: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val lines = listOf("One finger moves the board, two fingers bring it closer.") + if (!canEdit) listOf("Touch a card to open it.") else listOf(
        "Hold a card by its title to move it.", "Pull a round handle to another card to join them. You can also touch the handle, and then the card.",
        "Touch a card to open it. Keep your finger on it for more.", "Touch a line to cut it.", "The place of a task's card is only remembered on this phone.",
    )
    for (line in lines) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(top = 8.dp).size(5.dp).background(Viola.cream, CircleShape))
        Text(line, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun LibraryList(pieces: List<BoardPage.Saved>, onChoose: (BoardPage.Saved) -> Unit) = Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 40.dp), Arrangement.spacedBy(4.dp)) {
    Text("Library", Modifier.padding(4.dp), style = MaterialTheme.typography.headlineSmall)
    if (pieces.isEmpty()) Quiet(Icons.Library, "Nothing saved yet", "Keep your finger on a card with words and choose “Save to the library”.")
    for (piece in pieces) Choice(BoardCard(piece.id, piece.kind).kind.icon, piece.title) { onChoose(piece) }
}

class CardChoices(
    val onWrite: () -> Unit = {}, val onAttach: () -> Unit = {}, val onEditTask: () -> Unit = {}, val onJoin: () -> Unit = {}, val onRename: () -> Unit = {}, val onPaint: () -> Unit = {}, val onDuplicate: () -> Unit = {},
    val onKeep: () -> Unit = {}, val onCopyLink: () -> Unit = {}, val onCut: (BoardWire) -> Unit = {}, val onDelete: () -> Unit = {}, val onAsset: (SpaceNode.Asset) -> Unit = {}, val onFile: () -> Unit = {}, val onLink: () -> Unit = {},
)

/** Everything about one card: what is in it, what it is joined to, and what can be done with it. */
@Composable
fun CardDetails(card: BoardCard, page: BoardPage, canEditTasks: Boolean, choices: CardChoices) = Column(
    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 40.dp), Arrangement.spacedBy(14.dp),
) {
    val isTask = card.kind == CardKind.Task
    val task = page.tasks.firstOrNull { it.id == card.taskId }
    Row(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (isTask) Logo(task?.client?.mainLogoUrl, task?.clientName.orEmpty(), 44.dp) else Icon(card.kind.icon, null, Modifier.size(22.dp), colorOf(card.color) ?: Viola.cream)
        Column(Modifier.weight(1f)) {
            Words(if (isTask) task?.clientName ?: "Task" else card.shownTitle, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
            if (isTask) Words(listOfNotNull(task?.workType?.name, task?.user?.name, (task?.scheduledDay ?: task?.prepareDay ?: task?.productionDay)?.format(Clock.day)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
    }
    val shown = card.assets.filter { it.isPicture || it.isFilm }
    if (card.isText && card.words.isNotBlank()) Inset(Modifier.fillMaxWidth()) { BoardWords(card.words) }
    for (row in shown.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (asset in row) AssetPicture(asset, Modifier.weight(1f).aspectRatio(1f).clickable(onClickLabel = "Open") { choices.onAsset(asset) }.semantics { contentDescription = asset.name.ifBlank { if (asset.isFilm) "Film" else "Picture" } })
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
    }
    val others = card.assets - shown.toSet()
    if (others.isNotEmpty() || card.fileName != null || !card.isText && card.words.isNotBlank()) Column {
        card.fileName?.let { Choice(Icons.File, it, onClick = choices.onFile) }
        for (asset in others) Choice(if (asset.kind == "file") Icons.File else Icons.Outside, asset.name) { choices.onAsset(asset) }
        if (!card.isText && card.words.isNotBlank()) Choice(Icons.Outside, card.words, onClick = choices.onLink)
    }
    if (!page.canEdit) return@Column
    Column {
        if (card.isText) Choice(Icons.Pencil, "Write", onClick = choices.onWrite)
        if (card.kind == CardKind.Reference) Choice(Icons.Plus, "Add files or a link", onClick = choices.onAttach)
        if (isTask && canEditTasks && task != null) Choice(Icons.Pencil, "Edit the task", onClick = choices.onEditTask)
        Choice(Icons.Link, "Join with another card", onClick = choices.onJoin)
        if (!isTask) {
            Choice(Icons.Letters, "Rename", onClick = choices.onRename)
            Choice(Icons.Palette, "Line color", onClick = choices.onPaint)
        }
        if (card.isText) {
            Choice(Icons.Copy, "Duplicate", onClick = choices.onDuplicate)
            Choice(Icons.Library, "Save to the library", onClick = choices.onKeep)
        }
        if (!isTask) Choice(Icons.Share, "Copy the card's link", onClick = choices.onCopyLink)
        val item = if (isTask) BoardItem(card.taskId ?: 0, isTask = true) else BoardItem(card.id)
        for (wire in page.wires().filter { it.from == item || it.to == item }) {
            val other = if (wire.from == item) wire.to else wire.from
            val name = if (other.isTask) "the task for ${page.tasks.firstOrNull { it.id == other.id }?.clientName}" else "“${page.cards.firstOrNull { it.id == other.id }?.shownTitle}”"
            Choice(Icons.Scissors, "Cut the line to $name") { choices.onCut(wire) }
        }
        // The task's own card was taken off the board, so there is no line to touch.
        if (!isTask && card.taskId != null && page.taskCards.none { it.first.id == card.taskId }) Choice(Icons.Scissors, "Cut from its task") { choices.onCut(BoardWire(item, BoardItem(card.taskId!!, isTask = true), card.color, null)) }
        Choice(Icons.Trash, if (isTask) "Remove from the board" else "Delete", Viola.late, choices.onDelete)
    }
}

@Composable
private fun Choice(icon: ImageVector, words: String, color: Color = Viola.text, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 10.dp, vertical = 8.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(20.dp), if (color == Viola.text) Viola.cream else color)
    Words(words, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = color, maxLines = 2)
}

@Composable
private fun NameDialog(title: String, start: String, canBeEmpty: Boolean, onClose: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(start) }
    Question(title, { Field("Name", name, { name = it.take(255) }) }, yes = "Save", onNo = onClose) { if (canBeEmpty || name.isNotBlank()) onSave(name) }
}
