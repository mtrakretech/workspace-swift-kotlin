package com.violakrd.workspace.ui.tools

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.clients.ZoomPicture
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/** The team's board. Every change goes into the board the server has at that moment. */
@Stable
class InspirationModel(private val person: SignedIn) {
    val board = Remote(person, Remote.Saved(person.graph.pages, "inspiration", InspirationBoard.serializer())) { person.workspace.inspiration() }

    suspend fun save(what: (InspirationBoard) -> InspirationBoard) {
        val saved = person.workspace.change(what)
        board.change { saved }
    }

    fun remove(words: String, what: (InspirationBoard) -> InspirationBoard) = person.scope.launch { if (person.attempt { save(what) }) person.tell(words) }
}

private val CategorySign.icon: ImageVector
    get() = when (this) {
        CategorySign.Laundry -> Icons.Washer; CategorySign.Boxes -> Icons.Boxes; CategorySign.Gift -> Icons.Gift; CategorySign.Food -> Icons.Fork; CategorySign.Gym -> Icons.Dumbbell
        CategorySign.Coffee -> Icons.Coffee; CategorySign.Drinks -> Icons.Glass; CategorySign.Laser -> Icons.Scan; CategorySign.Flower -> Icons.Flower; CategorySign.Clean -> Icons.Sparkles
        CategorySign.Interior -> Icons.Armchair; CategorySign.Building -> Icons.Building; CategorySign.Car -> Icons.Car; CategorySign.Jewel -> Icons.Gem; CategorySign.Tech -> Icons.Chip
        CategorySign.Health -> Icons.Pulse; CategorySign.Clothes -> Icons.Shirt; CategorySign.School -> Icons.School; CategorySign.Travel -> Icons.Plane; CategorySign.Hotel -> Icons.Bed
        CategorySign.Bank -> Icons.Bank; CategorySign.Camera -> Icons.Camera; CategorySign.Pets -> Icons.Paw; CategorySign.Games -> Icons.Game; CategorySign.Art -> Icons.Palette
        CategorySign.Agency -> Icons.Megaphone; CategorySign.Package -> Icons.Package; CategorySign.Service -> Icons.Wrench; CategorySign.Shop -> Icons.Bag; CategorySign.Other -> Icons.Bulb
    }

@Composable
fun InspirationScreen(person: SignedIn, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val model = person.inspiration
    var adds by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(model) { model.board.refresh() }
    InspirationContent(model.board.value, model.board.error, onBack, { onOpen(it.id) }, { adds = true }) { model.board.refresh() }
    if (adds) CategoryForm(person, null) { adds = false }
}

@Composable
fun InspirationContent(board: InspirationBoard?, problem: String?, onBack: () -> Unit, onOpen: (InspirationBoard.Category) -> Unit, onAdd: () -> Unit, onRetry: () -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Inspirations", onBack = onBack) { if (board != null) RoundButton(Icons.Plus, "Add category", size = 44.dp, tint = Viola.cream, onClick = onAdd) }
        if (board == null) {
            if (problem != null) Quiet(Icons.Offline, "The board could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        LazyVerticalGrid(
            GridCells.Adaptive(156.dp), Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (problem != null) item(span = { GridItemSpan(maxLineSpan) }) { Row { OldNews(problem) } }
            if (board.categories.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Quiet(Icons.Bulb, "No categories yet", "Add one, such as Coffee shops or Fashion, and collect ideas in it.") }
            items(board.categories, { it.id }) { category ->
                val ideas = remember(board, category) { board.ideas(category.id).size }
                val sign = remember(category.name) { CategorySign.of(category.name).icon }
                Panel(Modifier.fillMaxWidth(), onClick = { onOpen(category) }, padding = PaddingValues(8.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1.1f).clip(RoundedCornerShape(16.dp)).background(Viola.inset), Alignment.Center) {
                        Icon(sign, null, Modifier.size(34.dp), Viola.faint)
                        Thumb(board.cover(category.id), null, Modifier.fillMaxSize())
                        Text("$ideas ${if (ideas == 1) "idea" else "ideas"}", Modifier.align(Alignment.TopEnd).padding(8.dp).clip(CircleShape).background(Color(0xB3000000)).padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                    Row(Modifier.padding(horizontal = 4.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Icon(sign, null, Modifier.size(18.dp), Viola.cream)
                        Words(category.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** The small version first. An old picture without one comes in full. */
@Composable
private fun Thumb(address: String?, words: String?, modifier: Modifier) {
    if (address == null) return
    var isFull by remember(address) { mutableStateOf(false) }
    val small = Idea.small(address)
    val shown = LocalFileAddress.current(if (isFull) address else small) ?: return
    AsyncImage(shown, words, modifier, contentScale = ContentScale.Crop, onError = { if (small != address) isFull = true })
}

@Composable
fun IdeasScreen(person: SignedIn, categoryId: String, onBack: () -> Unit) {
    val model = person.inspiration
    val links = LocalUriHandler.current
    val board = model.board.value
    val category = board?.categories?.firstOrNull { it.id == categoryId }
    var adds by rememberSaveable { mutableStateOf(false) }
    var renames by rememberSaveable { mutableStateOf(false) }
    var asks by remember { mutableStateOf(false) }
    var shownId by rememberSaveable { mutableStateOf<String?>(null) }
    var large by remember { mutableStateOf<Idea?>(null) }
    var edited by remember { mutableStateOf<Idea?>(null) }
    var gone by remember { mutableStateOf<Idea?>(null) }
    LaunchedEffect(model) { model.board.refresh() }
    fun follow(idea: Idea) { idea.link?.let { runCatching { links.openUri(Idea.fullLink(it)) }.onFailure { person.tell("The link could not be opened.", isProblem = true) } } }
    val ideas = remember(board, categoryId) { board?.ideas(categoryId) }
    IdeasContent(
        category?.name ?: "Inspirations", ideas.takeIf { board == null || category != null }, if (board != null && category == null) "This category is gone." else model.board.error, onBack,
        onAdd = { adds = true }, onRename = if (person.access.isAdmin && category != null) ({ renames = true }) else null, onDelete = if (person.access.isAdmin && category != null) ({ asks = true }) else null,
        onOpen = { if (it.opensLink) follow(it) else if (it.picture != null) large = it else shownId = it.id }, onMore = { shownId = it.id }, onRetry = { model.board.refresh() },
    )
    if (category != null) {
        if (adds) IdeaForm(person, category) { adds = false }
        if (renames) CategoryForm(person, category) { renames = false }
        if (asks) Question("Delete “${category.name}”?", { Text("This permanently deletes the category and its ${ideas?.size ?: 0} ideas for everyone. It cannot be undone.") }, yes = "Delete", isDanger = true, onNo = { asks = false }) {
            asks = false
            person.scope.launch { if (person.attempt { model.save { it.without(category.id) } }) { person.tell("The category is deleted."); onBack() } }
        }
    }
    ideas?.firstOrNull { it.id == shownId }?.let { idea ->
        ModalBottomSheet({ shownId = null }, containerColor = Viola.raised, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            IdeaDetails(idea, { shownId = null; large = idea }, { follow(idea) }, { shownId = null; edited = idea }) { shownId = null; gone = idea }
        }
    }
    large?.let { idea ->
        Dialog({ large = null }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                ZoomPicture(LocalFileAddress.current(idea.picture), "Idea", isShown = true) {}
                RoundButton(Icons.Close, "Close the picture", Modifier.statusBarsPadding().padding(12.dp), 44.dp) { large = null }
                if (idea.words.isNotEmpty()) Words(
                    idea.words, Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))).navigationBarsPadding().padding(20.dp),
                    style = MaterialTheme.typography.bodyLarge, color = Color.White, maxLines = 6,
                )
            }
        }
    }
    edited?.let { idea -> IdeaEdit(person, idea) { edited = null } }
    gone?.let { idea ->
        Question("Delete this idea?", { Text("It goes away for everyone. This cannot be undone.") }, yes = "Delete", isDanger = true, onNo = { gone = null }) { gone = null; model.remove("The idea is deleted.") { it.withoutIdea(idea.id) } }
    }
}

@Composable
fun IdeasContent(
    name: String, ideas: List<Idea>?, problem: String?, onBack: () -> Unit, onAdd: () -> Unit, onRename: (() -> Unit)?, onDelete: (() -> Unit)?, onOpen: (Idea) -> Unit, onMore: (Idea) -> Unit, onRetry: () -> Unit,
) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(name, onBack = onBack) {
            if (onRename != null && onDelete != null) Box {
                var opens by remember { mutableStateOf(false) }
                RoundButton(Icons.More, "Change this category", size = 44.dp) { opens = true }
                DropdownMenu(opens, { opens = false }, containerColor = Viola.raised) {
                    DropdownMenuItem({ Text("Rename category") }, { opens = false; onRename() }, leadingIcon = { Icon(Icons.Pencil, null, Modifier.size(18.dp)) })
                    DropdownMenuItem({ Text("Delete category", color = Viola.late) }, { opens = false; onDelete() }, leadingIcon = { Icon(Icons.Trash, null, Modifier.size(18.dp), Viola.late) })
                }
            }
            if (ideas != null) RoundButton(Icons.Plus, "Add idea", size = 44.dp, tint = Viola.cream, onClick = onAdd)
        }
        if (ideas == null) {
            if (problem != null) Quiet(Icons.Offline, "The ideas could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        LazyVerticalGrid(
            GridCells.Adaptive(156.dp), Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (problem != null) item(span = { GridItemSpan(maxLineSpan) }) { Row { OldNews(problem) } }
            if (ideas.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Quiet(Icons.Bulb, "No ideas yet", "Add photos, a link or a note.") }
            items(ideas, { it.id }) { idea -> IdeaCard(idea, { onOpen(idea) }) { onMore(idea) } }
        }
    }
}

@Composable
private fun IdeaCard(idea: Idea, onOpen: () -> Unit, onMore: () -> Unit) = Panel(Modifier.fillMaxWidth(), onClick = onOpen, onLongClick = onMore, padding = PaddingValues(8.dp)) {
    Box(Modifier.fillMaxWidth().aspectRatio(0.86f).clip(RoundedCornerShape(16.dp)).background(Viola.inset), Alignment.Center) {
        if (idea.picture != null) Thumb(idea.picture, idea.words.ifBlank { "Idea" }, Modifier.fillMaxSize())
        else if (idea.words.isNotEmpty()) Paragraph(idea.words, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 7)
        else Icon(Icons.Link, null, Modifier.size(32.dp), Viola.faint)
        RoundButton(Icons.More, "More about this idea", Modifier.align(Alignment.TopEnd).padding(6.dp).clip(CircleShape).background(Color(0x99000000)), 36.dp, Color.White, onClick = onMore)
        idea.linkWords?.let { words ->
            Row(Modifier.align(Alignment.BottomStart).padding(8.dp).clip(CircleShape).background(Color(0xB3000000)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Icon(Icons.Outside, null, Modifier.size(13.dp), Viola.cream)
                Text(words, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
            }
        }
    }
    if (idea.picture != null && idea.words.isNotEmpty()) Paragraph(idea.words, Modifier.padding(horizontal = 4.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
}

private val ideaDay = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

@Composable
fun IdeaDetails(idea: Idea, onPicture: () -> Unit, onLink: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) = Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 40.dp), Arrangement.spacedBy(12.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val name = idea.author?.name ?: "Viola team"
        Portrait(idea.author?.avatar, name, 38.dp)
        Column(Modifier.weight(1f)) {
            Words(name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            if (idea.moment.epochSecond > 0) Text(Clock.local(idea.moment).format(ideaDay), style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
        }
    }
    if (idea.words.isNotEmpty()) Inset(Modifier.fillMaxWidth()) { Paragraph(idea.words, style = MaterialTheme.typography.bodyLarge) }
    if (idea.picture != null) QuietButton("Show the picture", Modifier.fillMaxWidth(), Icons.Picture, onClick = onPicture)
    idea.linkWords?.let { QuietButton("Open $it", Modifier.fillMaxWidth(), Icons.Outside, onClick = onLink) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        QuietButton("Edit", Modifier.weight(1f), Icons.Pencil, onClick = onEdit)
        QuietButton("Delete", Modifier.weight(1f), Icons.Trash, Viola.late, onDelete)
    }
}

@Composable
private fun CategoryForm(person: SignedIn, category: InspirationBoard.Category?, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(category?.name.orEmpty()) }
    // The same one when it is sent again, so that a second try never makes a second category.
    val fresh = remember { InspirationBoard.Category.new("") }
    FormSheet(
        if (category == null) "Add category" else "Rename category", "Save", { person.inspiration.board.value?.problem(name, category?.id) }, person, if (category == null) "The category is added." else "The category is renamed.",
        { person.inspiration.save { if (category != null) it.renamed(category.id, name) else if (it.categories.any { one -> one.id == fresh.id }) it else it.with(fresh.copy(name = name.trim())) } }, onClose,
    ) { Panel(Modifier.fillMaxWidth()) { Field("Name", name, { name = it.take(60) }, hint = "Coffee shops") } }
}

@Composable
internal fun IdeaForm(person: SignedIn, category: InspirationBoard.Category, startPhotos: List<Chosen> = emptyList(), startLink: String = "", startNote: String = "", onClose: () -> Unit) {
    var photos by remember { mutableStateOf(startPhotos.take(20)) }
    var link by rememberSaveable { mutableStateOf(startLink.take(2048)) }
    var note by rememberSaveable { mutableStateOf(startNote.take(2000)) }
    var step by remember { mutableStateOf<String?>(null) }
    // Photos that are already on the server when the last step failed.
    val sent = remember { mutableMapOf<Uri, String>() }
    FormSheet(
        "Add ideas", "Save", { if (photos.isEmpty() && link.isBlank() && note.isBlank()) "Add a photo, a link or a note." else if (link.isNotBlank() && !Idea.isLink(link)) "The link needs to start with https://." else null },
        person, if (photos.size > 1) "${photos.size} ideas are added." else "The idea is added.",
        {
            try {
                val ideas = if (photos.isNotEmpty()) photos.mapIndexed { place, photo ->
                    step = "Adding photo ${place + 1} of ${photos.size}…"
                    Idea.new(category, sent.getOrPut(photo.address) { person.workspace.addPicture(photo.upload) }, link, note)
                } else {
                    val address = Idea.fullLink(link)
                    val cover = when {
                        address.isBlank() -> null
                        Idea.isPicture(address) -> address
                        Idea.platformOf(address) == null -> null
                        // A post without a cover is still a good idea.
                        else -> { step = "Fetching link cover…"; try { person.workspace.linkCover(address) } catch (problem: WorkspaceError.SignedOut) { throw problem } catch (_: WorkspaceError) { null } }
                    }
                    listOf(Idea.new(category, cover, link, note, isPreview = cover != null && Idea.platformOf(address) != null))
                }
                step = "Saving…"
                person.inspiration.save { board -> ideas.asReversed().fold(board) { all, idea -> all.with(idea) } }
            } finally { step = null }
        }, onClose,
    ) { IdeaFields(photos, { photos = it }, link, { link = it.take(2048) }, note, { note = it.take(2000) }, step) }
}

@Composable
fun IdeaFields(photos: List<Chosen>, onPhotos: (List<Chosen>) -> Unit, link: String, onLink: (String) -> Unit, note: String, onNote: (String) -> Unit, step: String?) {
    if (step != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), Viola.cream, 2.dp)
        Text(step, style = MaterialTheme.typography.bodyMedium, color = Viola.cream)
    }
    Group("Photos") {
        UploadRows(photos, 20, picturesOnly = true, onChange = onPhotos)
        if (photos.size > 1) Text("Each photo becomes its own idea.", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    }
    Panel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Field("Link", link, onLink, hint = "https://www.instagram.com/…", keyboard = KeyboardType.Uri)
            Field("Note", note, onNote, lines = 3)
        }
    }
}

@Composable
private fun IdeaEdit(person: SignedIn, idea: Idea, onClose: () -> Unit) {
    var link by rememberSaveable(idea.id) { mutableStateOf(idea.link.orEmpty()) }
    var note by rememberSaveable(idea.id) { mutableStateOf(idea.words) }
    FormSheet(
        "Edit idea", "Save", { if (link.isNotBlank() && !Idea.isLink(link)) "The link needs to start with https://." else null }, person, "The idea is saved.",
        // Only the words and the link change, in whatever the idea has become since.
        { person.inspiration.save { board -> board.items.firstOrNull { it.id == idea.id }?.let { board.with(it.linked(link).written(note)) } ?: throw WorkspaceError.Invalid("This idea is gone.", emptyMap()) } }, onClose,
    ) {
        Panel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Field("Note", note, { note = it.take(4000) }, lines = 4)
                Field("Link", link, { link = it.take(2048) }, hint = "https://", keyboard = KeyboardType.Uri)
            }
        }
    }
}
