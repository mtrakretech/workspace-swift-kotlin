package com.violakrd.workspace.ui.clients

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch

@Composable
fun ClientsScreen(person: SignedIn, onOpen: (Client) -> Unit, onBack: () -> Unit) {
    val model = person.clients
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<ClientDraft?>(null) }
    var deleting by remember { mutableStateOf<Client?>(null) }
    LaunchedEffect(model) { model.page.refresh() }
    ClientsContent(
        model.page.value, model.page.error, person.access, person.updates.value?.clients.orEmpty(), onBack, onOpen,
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
    onNew: () -> Unit, onEdit: (Client) -> Unit, onDelete: (Client) -> Unit, onRetry: () -> Unit,
) {
    val room = LocalRoom.current
    var search by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Client Assets", onBack = onBack) { if (access.isAdmin) RoundButton(Icons.Plus, "New client", size = 42.dp, tint = Viola.cream, onClick = onNew) }
        LazyVerticalGrid(
            GridCells.Adaptive(156.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = room.calculateBottomPadding() + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            fun whole(key: String, content: @Composable () -> Unit) = item(key, span = { GridItemSpan(maxLineSpan) }) { content() }
            if (page == null) {
                whole("empty") { if (problem != null) Quiet(Icons.Offline, "The clients could not be loaded", problem, retry = onRetry) else Waiting() }
                return@LazyVerticalGrid
            }
            if (problem != null) whole("old") { OldNews(problem) }
            if (page.clients.size > 8) whole("search") { SearchField(search, "Client") { search = it } }
            if (page.clients.isEmpty()) whole("none") { Quiet(Icons.Folder, "No clients yet") }
            val fitting = page.clients.filter { it.name.contains(search.trim(), ignoreCase = true) }
            for ((active, title) in listOf(true to "Active clients", false to "Inactive clients")) {
                val group = fitting.filter { it.isActive == active }
                if (group.isEmpty()) continue
                if (!access.isClient) whole(title) { SectionTitle(title, Modifier.padding(top = 6.dp), group.size) }
                items(group, key = { it.id }) { client ->
                    ClientFolder(client, page.filled(client).size, unread["${client.id}"] ?: 0, if (access.isAdmin) ({ onEdit(client) }) else null, { onDelete(client) }) { onOpen(client) }
                }
            }
        }
    }
}

@Composable
private fun ClientFolder(client: Client, filled: Int, unread: Int, onEdit: (() -> Unit)?, onDelete: () -> Unit, onOpen: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Folder(if (client.isActive) colorOf(client.primaryColor) ?: Color(0xFF303036) else Color(0xFF303036), Modifier.fillMaxWidth(), onLongClick = onEdit?.let { { menu = true } }, onClick = onOpen) {
            Portrait(client.logoUrl, client.name, 58.dp, fill = Color.White.copy(alpha = 0.10f), ring = Color.White.copy(alpha = 0.18f))
            Spacer(Modifier.height(10.dp))
            Words(client.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(if (filled == 0) "Empty" else if (filled == 1) "1 folder in use" else "$filled folders in use", style = MaterialTheme.typography.labelSmall, color = Viola.text.copy(alpha = 0.7f))
        }
        Unread(unread, Modifier.align(Alignment.TopEnd).padding(8.dp))
        DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.medium, containerColor = Color(0xFF26282B)) {
            DropdownMenuItem({ Text("Edit client") }, { menu = false; onEdit?.invoke() }, leadingIcon = { Icon(Icons.Pencil, null, Modifier.size(20.dp)) })
            DropdownMenuItem({ Text("Delete client", color = Viola.reel) }, { menu = false; onDelete() }, leadingIcon = { Icon(Icons.Trash, null, Modifier.size(20.dp), Viola.reel) })
        }
    }
}

/** A paper folder: a darker back with its tab, and the front leaning over it. */
@Composable
fun Folder(color: Color, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val back = lerp(color, Color.Black, 0.35f)
    val front = Brush.verticalGradient(listOf(lerp(color, Color(0xFF202127), 0.25f), lerp(color, Color(0xFF202127), 0.6f)))
    Panel(modifier.height(178.dp), onClick = onClick, onLongClick = onLongClick, shape = RoundedCornerShape(24.dp), padding = PaddingValues(0.dp)) {
        Column(
            Modifier.fillMaxSize().drawBehind {
                val top = 18.dp.toPx()
                val edge = 22.dp.toPx()
                drawPath(Path().apply {
                    moveTo(0f, 0f); lineTo(size.width * 0.38f, 0f); cubicTo(size.width * 0.46f, 0f, size.width * 0.46f, top, size.width * 0.54f, top)
                    lineTo(size.width, top); lineTo(size.width, size.height); lineTo(0f, size.height); close()
                }, back)
                drawRoundRect(front, topLeft = androidx.compose.ui.geometry.Offset(0f, top + 10.dp.toPx()), size = Size(size.width, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(edge))
            }.padding(start = 14.dp, end = 14.dp, top = 40.dp, bottom = 12.dp),
            content = content,
        )
    }
}

internal fun colorOf(text: String?): Color? = text?.takeIf { Regex("#[0-9A-Fa-f]{6}").matches(it) }?.let { Color(android.graphics.Color.parseColor(it)) }

@Composable
fun SearchField(search: String, hint: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        search, onChange, Modifier.fillMaxWidth(), placeholder = { Text(hint, color = Viola.faint) }, singleLine = true, shape = RoundedCornerShape(50),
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
    LaunchedEffect(model) { model.open() }
    val room = LocalRoom.current
    val page = model.page.value
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(page?.client?.name ?: name, onBack = onBack) { if (page != null && person.access.isAdmin) RoundButton(Icons.Pencil, "Edit client", size = 42.dp) { editing = true } }
        val problem = model.page.error
        if (page == null) {
            if (problem != null) Quiet(Icons.Offline, "This client could not be loaded", problem, retry = { model.page.refresh() }) else Waiting()
        } else {
            ClientFoldersContent(page, problem, person.access.canUploadAssets, onOpen)
        }
    }
    if (editing && page != null) ClientForm(ClientDraft(page.client), person) { editing = false; model.page.refresh() }
}

@Composable
fun ClientFoldersContent(page: com.violakrd.workspace.core.ClientPage, problem: String?, canUpload: Boolean, onOpen: (ClientSection) -> Unit) {
    val client = page.client
    LazyVerticalGrid(
        GridCells.Adaptive(156.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalRoom.current.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                if (problem != null) OldNews(problem)
                Portrait(client.logoUrl, client.name, 108.dp, ring = colorOf(client.primaryColor) ?: Viola.line)
                Text(if (client.isActive) "Active client" else "Inactive client", style = MaterialTheme.typography.bodySmall, color = if (client.isActive) Viola.done else Viola.quiet)
                if (!client.description.isNullOrBlank()) Words(client.description!!, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, maxLines = 3, align = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        items(ClientSection.entries) { section ->
            val count = page.inside(section).size
            Panel(Modifier.fillMaxWidth().height(126.dp).semantics { contentDescription = "${section.title}, $count" }, onClick = { onOpen(section) }, padding = PaddingValues(16.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(16.dp)).background(section.color.copy(alpha = 0.14f)), Alignment.Center) { Icon(section.icon, null, Modifier.size(23.dp), section.color) }
                    if (count > 0) Counter(count)
                }
                Spacer(Modifier.weight(1f))
                Text(section.title, style = MaterialTheme.typography.titleMedium)
                if (count == 0 && canUpload) Text("Nothing yet", style = MaterialTheme.typography.labelSmall, color = Viola.faint)
            }
        }
    }
}
