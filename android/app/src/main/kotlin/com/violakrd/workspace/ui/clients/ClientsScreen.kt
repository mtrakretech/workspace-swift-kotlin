package com.violakrd.workspace.ui.clients

import com.violakrd.workspace.ui.theme.rememberMoves
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.Access
import com.violakrd.workspace.core.Client
import com.violakrd.workspace.core.ClientDraft
import com.violakrd.workspace.core.ClientSection
import com.violakrd.workspace.core.ClientsPage
import com.violakrd.workspace.core.canUploadAssets
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.underHeader
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ClientsScreen(person: SignedIn, onOpen: (Client) -> Unit, onSection: (Client, ClientSection) -> Unit, onBack: () -> Unit) {
    val model = person.clients
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<ClientDraft?>(null) }
    var deleting by remember { mutableStateOf<Client?>(null) }
    LaunchedEffect(model) { model.page.refresh() }
    var opened by remember { mutableStateOf<Int?>(null) }
    val access = LocalContext.current.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
    /** Beside the client, as on a tablet, the list stays on the screen and its folder closes again. */
    fun go(where: () -> Unit) { where(); scope.launch { delay(600); opened = null } }
    /** The names fly out and stay until one is chosen. Pressing again, or beside it, closes the folder. TalkBack gets the page, which has them all in order. */
    fun press(client: Client) {
        if (access?.isTouchExplorationEnabled == true) return onOpen(client)
        opened = if (opened == client.id) null else client.id
    }
    ClientsContent(
        model.page.value, model.page.error, person.access, person.updates.value?.clients.orEmpty(), onBack, ::press, onManage = { go { onOpen(it) } }, opened = opened, onClose = { opened = null },
        onSection = { client, section -> go { onSection(client, section) } },
        onNew = { editing = ClientDraft() }, onEdit = { editing = ClientDraft(it) }, onDelete = { deleting = it }, onRetry = { model.page.refresh() },
    )
    editing?.let { ClientForm(it, person) { editing = null } }
    deleting?.let { client ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${client.name}?") },
            text = { Text("Its tasks are deleted too, and nobody can bring them back.") },
            confirmButton = { TextButton(onClick = { deleting = null; scope.launch { model.delete(client) } }) { Text("Delete the client", color = Viola.reel) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep it", color = Viola.quiet) } },
            containerColor = Viola.raised,
        )
    }
}

@Composable
fun ClientsContent(
    page: ClientsPage?, problem: String?, access: Access, unread: Map<String, Int>, onBack: () -> Unit, onOpen: (Client) -> Unit,
    onNew: () -> Unit, onEdit: (Client) -> Unit, onDelete: (Client) -> Unit, onRetry: () -> Unit, onManage: (Client) -> Unit = onOpen, opened: Int? = null, onClose: () -> Unit = {}, onSection: (Client, ClientSection) -> Unit = { _, _ -> },
) {
    val room = LocalRoom.current
    var search by remember { mutableStateOf("") }
    // While a folder is open, everything around it steps back so its names can be read.
    val aside = animateFloatAsState(if (opened == null) 1f else 0.3f, tween(300), label = "aside")
    fun Modifier.steppingBack(isIt: Boolean = false) = graphicsLayer { alpha = if (isIt) 1f else aside.value; compositingStrategy = CompositingStrategy.ModulateAlpha }
    val list = remember { mutableStateOf(Rect.Zero) }
    // The names of an open folder must not fly under the header, where they could not be read or pressed.
    val head = with(LocalDensity.current) { underHeader().toPx() }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Client Assets", onBack = onBack)
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.reachesUp().fillMaxSize().onGloballyPositioned { list.value = it.boundsInRoot().let { all -> all.copy(top = all.top + head) } }.then(if (opened == null) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { onClose() } }),
            contentPadding = roomUnderHeader(16.dp, 0.dp, room.calculateBottomPadding() + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            fun whole(key: String, content: @Composable () -> Unit) = item(key, span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.steppingBack()) { content() } }
            if (page == null) {
                whole("empty") { if (problem != null) Quiet(Icons.Offline, "The clients could not be loaded", problem, retry = onRetry) else Waiting() }
                return@LazyVerticalGrid
            }
            if (problem != null) whole("old") { OldNews(problem) }
            if (!access.isClient) whole("bar") { ClientsBar(page.clients.size, if (access.isAdmin) onNew else null) }
            if (page.clients.size > 8) whole("search") { SearchField(search, "Client") { search = it } }
            if (page.clients.isEmpty()) whole("none") { Quiet(Icons.Folder, "No clients yet") }
            val fitting = page.clients.filter { it.name.contains(search.trim(), ignoreCase = true) }
            if (page.clients.isNotEmpty() && fitting.isEmpty()) whole("nothing") { Quiet(Icons.Search, "Nothing fits that") }
            for ((active, title) in listOf(true to "Active clients", false to "Inactive clients")) {
                val group = fitting.filter { it.isActive == active }
                if (group.isEmpty()) continue
                if (!access.isClient) whole(title) { GroupTitle(title, group.size) }
                itemsIndexed(group, key = { _, one -> one.id }) { place, client ->
                    // Its labels fly over the folders around it.
                    Box(Modifier.zIndex(if (opened == client.id) 2f else 0f).padding(horizontal = 6.dp).steppingBack(opened == client.id).arriving(place)) {
                        var menu by remember { mutableStateOf(false) }
                        ClientFolder(client, page.filled(client), unread["${client.id}"] ?: 0, opened == client.id, list::value, onLongPress = { menu = true }, onSection = { onSection(client, it) }) { onOpen(client) }
                        if (menu) FolderMenu(access.isAdmin, { menu = false }, { onManage(client) }, { onEdit(client) }, { onDelete(client) })
                    }
                }
            }
        }
    }
}

/** How many clients there are, and the way to a new one, as on the website. */
@Composable
private fun ClientsBar(count: Int, onNew: (() -> Unit)?) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF161616)).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(20.dp)).padding(14.dp), Arrangement.spacedBy(12.dp),
) {
    Text(if (count == 1) "1 client" else "$count clients", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    if (onNew != null) Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(Viola.cream).clickable(role = Role.Button, onClick = onNew).semantics(mergeDescendants = true) { contentDescription = "New client" },
        Alignment.Center,
    ) { Text("+ New Client", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleSmall, color = Color(0xFF211B0F)) }
}

@Composable
private fun GroupTitle(title: String, count: Int) = Row(
    Modifier.fillMaxWidth().padding(top = 10.dp).semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
) {
    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold))
    Text("$count", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium), color = Color(0xFFAAAAB3))
    Box(Modifier.weight(1f).height(1.dp).background(Color(0x1BFFFFFF)))
}

@Composable
private fun FolderMenu(isAdmin: Boolean, onClose: () -> Unit, onManage: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) = DropdownMenu(true, onClose, shape = MaterialTheme.shapes.medium, containerColor = Color(0xFF26282B)) {
    DropdownMenuItem({ Text("Manage files") }, { onClose(); onManage() }, leadingIcon = { Icon(Icons.Folder, null, Modifier.size(20.dp)) })
    if (isAdmin) DropdownMenuItem({ Text("Edit client") }, { onClose(); onEdit() }, leadingIcon = { Icon(Icons.Pencil, null, Modifier.size(20.dp)) })
    if (isAdmin) DropdownMenuItem({ Text("Delete client", color = Viola.reel) }, { onClose(); onDelete() }, leadingIcon = { Icon(Icons.Trash, null, Modifier.size(20.dp), Viola.reel) })
}

internal fun colorOf(text: String?): Color? = text?.takeIf { Regex("#[0-9A-Fa-f]{6}").matches(it) }?.let { Color(android.graphics.Color.parseColor(it)) }

@Composable
fun SearchField(search: String, hint: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        search, onChange, Modifier.fillMaxWidth().semantics { text = AnnotatedString(hint) }, placeholder = { Text(hint, color = Viola.faint) }, visualTransformation = com.violakrd.workspace.ui.theme.brandLetters(), singleLine = true, shape = RoundedCornerShape(50),
        leadingIcon = { Icon(Icons.Search, null, Modifier.size(20.dp), Viola.quiet) },
        trailingIcon = if (search.isEmpty()) null else ({ IconButton(onClick = { onChange("") }) { Icon(Icons.Close, "Clear", Modifier.size(18.dp), Viola.quiet) } }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color(0xFF141517), unfocusedContainerColor = Color(0xFF141517), focusedBorderColor = Viola.cream, unfocusedBorderColor = Viola.line, cursorColor = Viola.cream,
        ),
    )
}

val ClientSection.icon get() = when (this) {
    ClientSection.Brief -> Icons.Page
    ClientSection.Logos -> Icons.Picture
    ClientSection.Fonts -> Icons.Letters
    ClientSection.BrandAssets -> Icons.Palette
    ClientSection.VideoOutro -> Icons.Clapper
    ClientSection.Notes -> Icons.Note
    ClientSection.Links -> Icons.Link
}

val ClientSection.color get() = Color(
    when (this) {
        ClientSection.Brief -> 0xFFE4CE92
        ClientSection.Logos -> 0xFFF2A6BE
        ClientSection.Fonts -> 0xFFA8C4FB
        ClientSection.BrandAssets -> 0xFF90DABB
        ClientSection.VideoOutro -> 0xFFC8B4FD
        ClientSection.Notes -> 0xFFF1CE97
        ClientSection.Links -> 0xFFA4DBEB
    },
)

@Composable
fun ClientFoldersScreen(person: SignedIn, clientId: Int, name: String, onOpen: (ClientSection) -> Unit, onBack: () -> Unit) {
    val model = remember(person, clientId) { person.clients.client(clientId) }
    var editing by remember { mutableStateOf(false) }
    var printing by remember { mutableStateOf(false) }
    LaunchedEffect(model) { model.open() }
    val room = LocalRoom.current
    val page = model.page.value
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(page?.client?.name ?: name, onBack = onBack) {
            if (page != null && person.access.isAdmin) {
                RoundButton(Icons.Pencil, "Edit client", size = 42.dp) { editing = true }
            }
        }
        val problem = model.page.error
        if (page == null) {
            if (problem != null) Quiet(Icons.Offline, "This client could not be loaded", problem, retry = { model.page.refresh() }) else Waiting()
        } else {
            ClientFoldersContent(page, problem, if (person.access.isAdmin) ({ printing = true }) else null, onOpen)
        }
    }
    if (printing && page != null) ClientForm(ClientDraft(page.client), person, onlyPrint = true) { printing = false; model.page.refresh() }
    if (editing && page != null) ClientForm(ClientDraft(page.client), person) { editing = false; model.page.refresh() }
}

@Composable
fun ClientFoldersContent(page: com.violakrd.workspace.core.ClientPage, problem: String?, onPrint: (() -> Unit)? = null, onOpen: (ClientSection) -> Unit) {
    val client = page.client
    LazyVerticalGrid(
        GridCells.Adaptive(140.dp), Modifier.reachesUp().fillMaxSize(),
        contentPadding = roomUnderHeader(16.dp, 0.dp, LocalRoom.current.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (problem != null) item(span = { GridItemSpan(maxLineSpan) }) { OldNews(problem) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            val shape = RoundedCornerShape(24.dp)
            Row(Modifier.fillMaxWidth().arriving(0).clip(shape).background(Color(0xFF161616)).border(1.dp, Color(0x1AFFFFFF), shape).padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Logo(client.logoUrl, client.name, 56.dp)
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Words(client.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold), maxLines = 2)
                    Text(if (client.isActive) "Active client" else "Inactive client", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFA1A1AA))
                }
                val square = RoundedCornerShape(12.dp)
                if (onPrint != null) Box(
                    Modifier.size(48.dp).clip(square).background(Viola.cream.copy(alpha = 0.08f)).border(1.dp, Viola.cream.copy(alpha = 0.2f), square)
                        .clickable(role = Role.Button, onClick = onPrint).semantics { contentDescription = "Print settings" },
                    Alignment.Center,
                ) { Icon(Icons.Printer, null, Modifier.size(21.dp), Viola.cream) }
            }
        }
        itemsIndexed(ClientSection.entries) { place, section -> Subfolder(section, page.inside(section).size, Modifier.arriving(place + 1)) { onOpen(section) } }
    }
}
