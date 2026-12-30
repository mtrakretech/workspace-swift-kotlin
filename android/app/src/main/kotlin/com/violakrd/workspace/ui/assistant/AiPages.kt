package com.violakrd.workspace.ui.assistant

import android.content.ClipData
import android.content.ClipDescription
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.spaces.MenuItem
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch

/** A page with its title and a list under it, as wide as is good to read. */
@Composable
internal fun AiList(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: LazyListScope.() -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding()).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(title, onBack = onBack, actions = actions)
        LazyColumn(
            Modifier.weight(1f).reachesUp().widthIn(max = 760.dp).fillMaxWidth(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
        )
    }
}

/** What a list shows as long as its data is not there, or old. False when there is nothing more to draw. */
internal fun <T : Any> LazyListScope.state(remote: Remote<T>, name: String): Boolean {
    val problem = remote.error
    if (remote.value == null) item("state") { if (problem == null) Waiting() else Quiet(if (remote.refused) Icons.Lock else Icons.Offline, if (remote.refused) "Your account cannot open this" else "$name could not be loaded", problem, retry = { remote.refresh() }) }
    else if (problem != null) item("state") { OldNews(problem) }
    return remote.value != null
}

private fun day(time: String?): String = parseWorkspaceTime(time)?.let { Clock.local(it).format(Clock.shortDay) }.orEmpty()

// Recent conversations

@Composable
fun RecentChatsScreen(person: SignedIn, onOpen: () -> Unit, onBack: () -> Unit) {
    val model = person.assistant
    LaunchedEffect(Unit) { model.chats.refresh(); if (person.access.canWorkWithAi) model.clients.refresh() }
    var renames by remember { mutableStateOf<AiChat?>(null) }
    var deletes by remember { mutableStateOf<AiChat?>(null) }
    RecentChatsContent(model.chats, model.clients.value.orEmpty(), { model.open(it.id); onOpen() }, { renames = it }, { deletes = it }, { model.startNew(); onOpen() }, onBack)
    renames?.let { one ->
        var title by remember(one) { mutableStateOf(one.title) }
        AskSheet("Rename conversation", "Save", null, false, { renames = null }, { if (title.isNotBlank()) { model.rename(one, title); renames = null } }) { Field("Name", title, { title = it.take(200) }) }
    }
    deletes?.let { one -> Question("Delete conversation?", { Words("“${one.title}” is deleted for good.") }, yes = "Delete", isDanger = true, onNo = { deletes = null }) { model.delete(one); deletes = null } }
}

@Composable
fun RecentChatsContent(chats: Remote<List<AiChat>>, clients: List<AiClient>, onOpen: (AiChat) -> Unit, onRename: (AiChat) -> Unit, onDelete: (AiChat) -> Unit, onNew: () -> Unit, onBack: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    AiList("Your talks", onBack, { RoundButton(Icons.Compose, "New talk", size = 44.dp, onClick = onNew) }) {
        if (!state(chats, "Your conversations")) return@AiList
        val all = chats.value.orEmpty()
        if (all.isEmpty()) { item { Quiet(Icons.Message, "No conversations yet", "New chats will appear here.") }; return@AiList }
        if (all.size > 5) item("search") { Field("Search", search, { search = it }, hint = "A word from the title") }
        val found = all.filter { it.title.contains(search.trim(), ignoreCase = true) }
        if (found.isEmpty()) item { Quiet(Icons.Search, "Nothing found", "No title has these words.") }
        items(found, { it.id }) { one ->
            val client = clients.firstOrNull { it.id == one.workspaceClientId }
            Panel(Modifier.fillMaxWidth().animateItem(), onClick = { onOpen(one) }, padding = PaddingValues(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (client != null) Logo(client.logo, client.name, 34.dp) else Icon(if (one.workspaceClientId != null) Icons.Briefcase else Icons.Message, null, Modifier.size(20.dp), Viola.cream)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                        Words(one.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                        Words(listOfNotNull(client?.name ?: "Client".takeIf { one.workspaceClientId != null }, day(one.updatedAt).ifEmpty { null }).joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
                    }
                    Box {
                        var opens by remember { mutableStateOf(false) }
                        IconButton({ opens = true }) { Icon(Icons.More, "Change this conversation", Modifier.size(20.dp), Viola.quiet) }
                        DropdownMenu(opens, { opens = false }, containerColor = Viola.raised) {
                            MenuItem("Rename", Icons.Pencil) { opens = false; onRename(one) }
                            MenuItem("Delete", Icons.Trash, Viola.late) { opens = false; onDelete(one) }
                        }
                    }
                }
            }
        }
    }
}

// Memory

/** Where a list of memory files comes from, and what may be done with it. */
class MemorySource(
    val list: suspend () -> List<AiMemory>, val read: suspend (String) -> AiMemory, val save: suspend (AiMemory) -> Unit, val restore: suspend (AiMemory, AiRevision) -> Unit,
    val delete: (suspend (AiMemory) -> Unit)?, val path: (String) -> String?,
) {
    companion object {
        fun of(ai: Assistant, shelf: AiShelf) = MemorySource(
            { ai.memories(shelf) }, { ai.memory(shelf, it) }, { ai.save(shelf, it) }, { memory, revision -> ai.restore(shelf, memory, revision) }, if (shelf is AiShelf.Folder) null else ({ ai.delete(it) }), shelf::path,
        )
    }
}

@Composable
fun MemoryScreen(person: SignedIn, onBack: () -> Unit) {
    AiList("Notes it remembers", onBack) { item { MemoryShelves(person) } }
}

/** The memory of the person, of a client, or for administrators of a client folder of Viola AI. */
@Composable
internal fun MemoryShelves(person: SignedIn) {
    val model = person.assistant
    val ai = person.workspace.assistant
    LaunchedEffect(Unit) { if (person.access.canWorkWithAi) model.clients.refresh(); if (person.access.runsAi) model.folders.refresh() }
    val choices = remember(model.clients.value, model.folders.value) {
        listOf(Triple("My memory", null, AiShelf.Mine as AiShelf)) + model.clients.value.orEmpty().map { Triple(it.name, it.logo, AiShelf.Client(it.id)) } + model.folders.value.orEmpty().map { Triple("${it.name} (folder)", null, AiShelf.Folder(it.id)) }
    }
    var shelf by remember { mutableStateOf<AiShelf>(AiShelf.Mine) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("What Viola AI remembers between chats. A client's memory is used in Client.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        if (choices.size > 1) Panel(Modifier.fillMaxWidth(), padding = PaddingValues(4.dp)) {
            ChoiceRow("Memory of", choices.mapIndexed { place, one -> Option(place, one.first, one.second, isClient = one.third is AiShelf.Client) }, setOf(choices.indexOfFirst { it.third == shelf })) { chosen -> choices.getOrNull(chosen.first())?.let { shelf = it.third } }
        }
        key(shelf) { MemoryFiles(person, remember { MemorySource.of(ai, shelf) }) }
    }
}

@Composable
internal fun MemoryFiles(person: SignedIn, source: MemorySource, more: @Composable (AiMemory, () -> Unit) -> Unit = { _, _ -> }) {
    val files = remember(source) { Remote(person) { source.list() } }
    LaunchedEffect(files) { files.refresh() }
    var opens by remember(source) { mutableStateOf<AiMemory?>(null) }
    MemoryList(files.value, files.error, { files.refresh() }, { opens = it }) { opens = AiMemory("") }
    opens?.let { one -> MemoryEditor(person, source, one, { files.refresh() }, { more(one) { files.refresh() } }) { opens = null } }
}

@Composable
fun MemoryList(files: List<AiMemory>?, problem: String?, onRetry: () -> Unit, onOpen: (AiMemory) -> Unit, onNew: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (files == null) { if (problem == null) Waiting() else Quiet(Icons.Offline, "The memory could not be loaded", problem, retry = onRetry); return@Column }
    if (problem != null) OldNews(problem)
    SmallButton("New memory", Icons.Plus, onClick = onNew)
    if (files.isEmpty()) Quiet(Icons.Brain, "Nothing remembered yet", "Viola AI adds notes on its own while you chat, or you can write one.")
    for (one in files) Panel(Modifier.fillMaxWidth(), onClick = { onOpen(one) }, padding = PaddingValues(horizontal = 16.dp, vertical = 13.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Page, null, Modifier.size(19.dp), Viola.cream)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Words(one.path.substringAfterLast('/'), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Words(listOfNotNull(one.path.substringBeforeLast('/').ifEmpty { null }, "Shared with staff".takeIf { one.isShared }).joinToString("  ·  ").ifEmpty { "Version ${one.version}" }, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
            }
            Icon(Icons.Right, null, Modifier.size(16.dp), Viola.faint)
        }
    }
}

@Composable
private fun MemoryEditor(person: SignedIn, source: MemorySource, first: AiMemory, onChanged: () -> Unit, more: @Composable () -> Unit, onClose: () -> Unit) {
    val isNew = first.path.isEmpty()
    val read = remember { Remote(person) { source.read(first.path) } }
    LaunchedEffect(Unit) { if (!isNew) read.refresh() }
    val memory = if (isNew) first else read.value
    var name by remember { mutableStateOf("") }
    var words by remember(memory?.version) { mutableStateOf(memory?.content.orEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var deletes by remember { mutableStateOf(false) }
    var leaves by remember { mutableStateOf(false) }
    val close = { if (words != memory?.content.orEmpty()) leaves = true else onClose() }
    fun run(done: String, work: suspend () -> Unit) {
        if (busy) return
        person.scope.launch {
            busy = true
            problem = null
            try { work(); person.tell(done); onChanged(); onClose() } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (error: WorkspaceError) { problem = error.message }
            busy = false
        }
    }
    Dialog({ if (!busy) close() }, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FormBody(if (isNew) "New memory" else first.path.substringAfterLast('/'), "Save", problem ?: read.error, busy, close, {
            val path = if (isNew) source.path(name) else first.path
            if (path == null) problem = "Use a simple name, such as style.md."
            else if (words.isBlank()) problem = "Write something first."
            else if (memory != null) run("The memory is saved.") { source.save(memory.copy(path = path, content = words)) }
        }) {
            if (memory == null) { if (read.error == null) Waiting(); return@FormBody }
            if (isNew) Field("Name", name, { name = it.take(120) }, hint = "style.md")
            Field("What to remember", words, { words = it }, lines = 10)
            more()
            if (memory.revisions.isNotEmpty()) Group("Earlier versions") {
                for (one in memory.revisions.take(30)) FormRow("Version ${one.version}", onClick = { run("The earlier version is back.") { source.restore(memory, one) } }) {
                    Text(day(one.createdAt), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                    Icon(Icons.Undo, "Bring back", Modifier.size(17.dp), Viola.cream)
                }
            }
            if (!isNew && source.delete != null) SmallButton("Delete this memory", Icons.Trash, Viola.late) { deletes = true }
        }
        if (deletes) Question("Delete this memory?", { Words("Viola AI forgets “${first.path.substringAfterLast('/')}”.") }, yes = "Delete", isDanger = true, onNo = { deletes = false }) { deletes = false; run("The memory is deleted.") { source.delete!!(memory!!) } }
        if (leaves) Question("Leave without saving?", { Text("What you wrote here is lost.") }, yes = "Leave", no = "Stay", isDanger = true, onNo = { leaves = false }, onYes = onClose)
    }
}

// Developer access

@Composable
fun DeveloperScreen(person: SignedIn, onBack: () -> Unit) {
    val ai = person.workspace.assistant
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val keys = remember { Remote(person) { ai.keys() } }
    LaunchedEffect(Unit) { keys.refresh() }
    var adds by remember { mutableStateOf(false) }
    var made by remember { mutableStateOf<String?>(null) }
    var revokes by remember { mutableStateOf<AiKey?>(null) }
    fun copy(words: String, isSecret: Boolean = false) {
        val clip = ClipData.newPlainText("Viola AI", words)
        if (isSecret) clip.description.extras = PersistableBundle().apply { putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) }
        scope.launch { clipboard.setClipEntry(clip.toClipEntry()) }
        if (Build.VERSION.SDK_INT < 33) person.tell("Copied")
    }
    val site = person.graph.site.toString().trimEnd('/')
    DeveloperContent(keys, person.access, listOf("MCP address" to "$site/mcp", "API description" to "$site/api/openapi"), { adds = true }, { revokes = it }, { copy(it) }, { ProviderSettings(person); Manners(person) }, onBack)
    if (adds) KeyForm(person, { made = it; keys.refresh() }) { adds = false }
    made?.let { key ->
        AlertDialog(
            onDismissRequest = {}, containerColor = Viola.raised, title = { Text("Your new key") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("Copy this key now. It will not be shown again.", color = Viola.design); Text(key, style = MaterialTheme.typography.bodyMedium) } },
            confirmButton = { TextButton({ copy(key, isSecret = true) }) { Text("Copy", color = Viola.cream) } }, dismissButton = { TextButton({ made = null }) { Text("Done", color = Viola.quiet) } },
        )
    }
    revokes?.let { key ->
        Question("Revoke this key?", { Words("Programs that use “${key.name}” lose their access.") }, yes = "Revoke", isDanger = true, onNo = { revokes = null }) {
            revokes = null
            person.scope.launch { if (person.attempt { ai.revoke(key) }) keys.refresh() }
        }
    }
}

@Composable
fun DeveloperContent(keys: Remote<List<AiKey>>, access: Access, addresses: List<Pair<String, String>>, onAdd: () -> Unit, onRevoke: (AiKey) -> Unit, onCopy: (String) -> Unit, forAdmins: @Composable () -> Unit, onBack: () -> Unit) =
    AiList("Keys for programs", onBack, { RoundButton(Icons.Plus, "Create key", size = 44.dp, onClick = onAdd) }) {
        item("about") { Text("Keys let other programs use Viola AI in your name. Give one only to a program you trust.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }
        item("addresses") {
            Group("Addresses") {
                for ((name, address) in addresses) FormRow(name, onClick = { onCopy(address) }) {
                    Text(address, Modifier.widthIn(max = 220.dp), style = MaterialTheme.typography.bodySmall, color = Viola.cream, maxLines = 4)
                    Icon(Icons.Copy, "Copy", Modifier.size(16.dp), Viola.faint)
                }
            }
        }
        if (access.runsAi) item("admin") { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { forAdmins() } }
        item("title") { SectionTitle("Your keys") }
        if (!state(keys, "Your keys")) return@AiList
        if (keys.value!!.isEmpty()) item { Quiet(Icons.Key, "No keys yet", "Create one for a program that should use Viola AI.") }
        items(keys.value!!, { it.id }) { key ->
            Panel(Modifier.fillMaxWidth(), padding = PaddingValues(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Key, null, Modifier.size(19.dp), if (key.revokedAt == null) Viola.cream else Viola.faint)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        Words(key.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text("${key.prefix}…  ·  " + if (key.revokedAt != null) "revoked" else if (key.expiresAt == null) "never expires" else "until ${day(key.expiresAt)}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                        Text(key.scopes.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    }
                    if (key.revokedAt == null) IconButton({ onRevoke(key) }) { Icon(Icons.Trash, "Revoke ${key.name}", Modifier.size(18.dp), Viola.late) }
                }
            }
        }
    }

@Composable
private fun KeyForm(person: SignedIn, onMade: (String) -> Unit, onClose: () -> Unit) {
    var name by remember { mutableStateOf("My agent") }
    var scopes by remember { mutableStateOf(AiKey.scopes.take(5).toSet()) }
    var neverEnds by remember { mutableStateOf(false) }
    FormSheet("New key", "Create key", { if (name.isBlank()) "Give the key a name." else if (scopes.isEmpty()) "Choose at least one permission." else null }, person, "The key is ready.", { onMade(person.workspace.assistant.addKey(name, scopes, neverEnds)) }, onClose) {
        Field("Key name", name, { name = it.take(100) })
        Group("Permissions") { for (one in AiKey.scopes.filter { person.access.runsAi || !it.startsWith("admin:") }) SwitchRow(one, one in scopes) { scopes = if (it) scopes + one else scopes - one } }
        Group { SwitchRow("Never expires", neverEnds) { neverEnds = it } }
        if (!neverEnds) Text("The key ends after 90 days.", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    }
}

/** How Viola AI should behave, for each person. */
@Composable
internal fun Manners(person: SignedIn) {
    var opens by remember { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth(), onClick = { opens = true }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Sparkles, null, Modifier.size(20.dp), Viola.cream)
            Column(Modifier.weight(1f)) { Text("AI instructions", style = MaterialTheme.typography.titleSmall); Text("How Viola AI answers each person", style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
            Icon(Icons.Right, null, Modifier.size(16.dp), Viola.faint)
        }
    }
    if (opens) MannersForm(person) { opens = false }
}

@Composable
internal fun MannersForm(person: SignedIn, onClose: () -> Unit) {
    val ai = person.workspace.assistant
    var who by remember { mutableStateOf<String?>(null) }
    val read = remember(who) { Remote(person) { ai.manners(who) } }
    var people by remember { mutableStateOf(emptyList<AiManners.Who>()) }
    LaunchedEffect(read) { read.refresh() }
    LaunchedEffect(read.value) { read.value?.users?.let { people = it } }
    var manner by remember(read.value) { mutableStateOf(read.value?.instructions ?: AiManner()) }
    FormSheet("AI instructions", "Save", { if (read.value == null) "Wait until the instructions are loaded." else null }, person, "The instructions are saved.", { ai.save(manner, who) }, onClose) {
        if (people.isNotEmpty()) Group { ChoiceRow("For", people.mapIndexed { place, one -> Option(place, one.displayName) }, setOf(people.indexOfFirst { it.id == (who ?: "${person.account.id}") })) { who = people[it.first()].id } }
        if (read.value == null) { if (read.error == null) Waiting() else Quiet(Icons.Offline, "The instructions could not be loaded", read.error, retry = { read.refresh() }) }
        else {
            Field("Behavior", manner.behavior, { manner = manner.copy(behavior = it.take(6000)) }, lines = 5)
            Field("Custom instructions", manner.custom, { manner = manner.copy(custom = it.take(6000)) }, lines = 5)
        }
    }
}
