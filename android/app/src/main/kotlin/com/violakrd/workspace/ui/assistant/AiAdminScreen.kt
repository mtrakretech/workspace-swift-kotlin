package com.violakrd.workspace.ui.assistant

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.util.Locale
import kotlinx.coroutines.launch

enum class AiAdminPart(val title: String) { Users("Users & access"), Models("Models"), Memory("Memory"), Clients("Clients"), Usage("Usage"), Plugins("Plugins"), Settings("Settings") }

/** Everything the pages of the administration share, loaded once. */
@Stable
class AiAdminModel(private val person: SignedIn) {
    private val ai = person.workspace.assistant
    val people = Remote(person) { ai.people().sortedBy { it.displayName.lowercase() } }
    val directory = Remote(person) { ai.directory() }
    val settings = Remote(person) { ai.settings() }
    val models = Remote(person) { ai.teamModels() }
    val plugin = Remote(person) { ai.plugin() }
    var days by mutableIntStateOf(30)
    val usage = Remote(person) { ai.usage(days) }
    var busy by mutableStateOf(false)
        private set

    fun load(part: AiAdminPart) {
        when (part) {
            AiAdminPart.Users -> { people.refresh(); directory.refresh() }
            AiAdminPart.Models -> { settings.refresh(); models.refresh(); people.refresh(); directory.refresh() }
            AiAdminPart.Memory -> { people.refresh(); directory.refresh() }
            AiAdminPart.Clients -> person.assistant.folders.refresh()
            AiAdminPart.Usage -> usage.refresh()
            AiAdminPart.Plugins -> { plugin.refresh(); directory.refresh() }
            AiAdminPart.Settings -> { settings.refresh(); models.refresh() }
        }
    }

    /** Runs one change at a time and says how it went. */
    fun run(after: () -> Unit = {}, work: suspend () -> String) {
        if (busy) return
        person.scope.launch {
            busy = true
            var words = ""
            if (person.attempt { words = work() }) { person.tell(words); after() }
            busy = false
        }
    }

    fun photo(one: AiPerson): String? = directory.value?.users?.firstOrNull { it.email.equals(one.email, ignoreCase = true) }?.photo
}

@Composable
fun AiAdminScreen(person: SignedIn, onBack: () -> Unit) {
    val model = remember { AiAdminModel(person) }
    var part by rememberSaveable { mutableStateOf(AiAdminPart.Users) }
    LaunchedEffect(part) { model.load(part) }
    AiAdminContent(person, model, part, { part = it }, onBack)
}

@Composable
fun AiAdminContent(person: SignedIn, model: AiAdminModel, part: AiAdminPart, onPart: (AiAdminPart) -> Unit, onBack: () -> Unit) {
    val users = remember { UserChoice() }
    val models = remember { ModelChoice() }
    var folderAdds by remember { mutableStateOf(false) }
    AiList("Administration", onBack) {
        item("parts") { Chips(AiAdminPart.entries.map { it to it.title }, part, onPart) }
        when (part) {
            AiAdminPart.Users -> users(person, model, users)
            AiAdminPart.Models -> models(person, model, models)
            AiAdminPart.Memory -> item("memory") { AdminMemory(person, model) }
            AiAdminPart.Clients -> folders(person, model) { folderAdds = true }
            AiAdminPart.Usage -> usage(person, model)
            AiAdminPart.Plugins -> item("plugin") { PluginForm(person, model) }
            AiAdminPart.Settings -> item("settings") { ProviderSettings(person, model) }
        }
    }
    if (folderAdds) {
        var name by remember { mutableStateOf("") }
        AskSheet("New client folder", "Create", null, false, { folderAdds = false }, { if (name.isNotBlank()) { folderAdds = false; model.run({ person.assistant.folders.refresh() }) { person.workspace.assistant.addFolder(name); "The folder is ready." } } }) { Field("Client name", name, { name = it.take(120) }) }
    }
}

// Users

@Stable
private class UserChoice {
    var search by mutableStateOf("")
    var status by mutableStateOf<String?>(null)
    var chosen by mutableStateOf(emptySet<String>())
    var edits by mutableStateOf<AiPerson?>(null)
    var asks by mutableStateOf<Triple<String, String?, String?>?>(null)
}

private fun statusName(status: String) = when (status) { "APPROVED" -> "Approved"; "PENDING" -> "Pending"; else -> "Suspended" }
private fun statusColor(status: String) = when (status) { "APPROVED" -> Viola.done; "PENDING" -> Viola.design; else -> Viola.late }

@Composable
private fun Badge(words: String, color: Color) = Text(words, Modifier.clip(CircleShape).background(color.copy(alpha = 0.13f)).padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = color)

private fun LazyListScope.users(person: SignedIn, model: AiAdminModel, choice: UserChoice) {
    if (!state(model.people, "The users")) return
    val ai = person.workspace.assistant
    val all = model.people.value!!
    item("find") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${all.size} users, ${all.count { it.status == "PENDING" }} awaiting approval", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            Field("Search users", choice.search, { choice.search = it })
            Chips(listOf(null to "All", "PENDING" to "Pending", "APPROVED" to "Approved", "SUSPENDED" to "Suspended", "SUPER_ADMIN" to "Super admins"), choice.status) { choice.status = it }
        }
    }
    val found = all.filter { "${it.displayName} ${it.email}".contains(choice.search.trim(), ignoreCase = true) && (choice.status == null || it.status == choice.status || it.role == choice.status) }
    if (found.isEmpty()) item { Quiet(Icons.People, "No users match these filters") }
    if (choice.chosen.isNotEmpty()) item("bulk") {
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
            Text("${choice.chosen.size} selected", Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Approve", Icons.Check) { choice.asks = Triple("Approve", null, "APPROVED") }
                SmallButton("Suspend", Icons.Lock, Viola.late) { choice.asks = Triple("Suspend", null, "SUSPENDED") }
                SmallButton("Make staff", Icons.Person) { choice.asks = Triple("Make staff", "STAFF", null) }
                SmallButton("Make admin", Icons.Shield) { choice.asks = Triple("Make admin", "SUPER_ADMIN", null) }
                SmallButton("Select all ${found.size}", Icons.CheckAll) { choice.chosen = found.map { it.id }.toSet() }
                SmallButton("Clear", Icons.Close) { choice.chosen = emptySet() }
            }
        }
    }
    items(found, { it.id }) { one ->
        val isChosen = one.id in choice.chosen
        Panel(
            Modifier.fillMaxWidth(), onClick = { if (choice.chosen.isEmpty()) choice.edits = one else choice.chosen = if (isChosen) choice.chosen - one.id else choice.chosen + one.id }, onLongClick = { choice.chosen += one.id },
            padding = PaddingValues(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), line = if (isChosen) Viola.cream else null,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Portrait(model.photo(one), one.displayName, 42.dp)
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    Words(one.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text(one.email, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
                    Row(Modifier.padding(top = 3.dp), Arrangement.spacedBy(6.dp)) { Badge(statusName(one.status), statusColor(one.status)); if (one.isAdmin) Badge("Super admin", Viola.cream) }
                    Text("${one.counts.conversations} chats, ${one.counts.memoryFiles} memory files", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                }
                Checkbox(isChosen, { choice.chosen = if (it) choice.chosen + one.id else choice.chosen - one.id }, Modifier.semantics { contentDescription = "Select ${one.displayName}" }, colors = CheckboxDefaults.colors(checkedColor = Viola.cream, checkmarkColor = Viola.onCream))
            }
        }
    }
    item("dialogs") {
        choice.edits?.let { one ->
            var role by remember(one) { mutableStateOf(one.role) }
            // Someone who waits is usually opened to be let in.
            var status by remember(one) { mutableStateOf(if (one.status == "PENDING") "APPROVED" else one.status) }
            AskSheet(one.displayName, "Save", null, model.busy, { choice.edits = null }, { choice.edits = null; model.run({ model.people.refresh() }) { ai.change(one, role, status); "The access is saved." } }) {
                Text(one.email, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                Text("Role", style = MaterialTheme.typography.titleSmall)
                Chips(listOf("STAFF" to "Staff", "SUPER_ADMIN" to "Super admin"), role) { role = it }
                Text("Access", style = MaterialTheme.typography.titleSmall)
                Chips(listOf("APPROVED" to "Approved", "PENDING" to "Pending", "SUSPENDED" to "Suspended"), status) { status = it }
                Text("Which AI model this person gets is set in Models.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            }
        }
        choice.asks?.let { (words, role, status) ->
            Question("$words: ${choice.chosen.size} users?", { Text("Your own account is left out.") }, yes = words, isDanger = status == "SUSPENDED", onNo = { choice.asks = null }) {
                val chosen = choice.chosen
                choice.asks = null
                model.run({ choice.chosen = emptySet(); model.people.refresh() }) { "Changed ${ai.change(chosen, role, status)} users." }
            }
        }
    }
}

// Models

@Stable
private class ModelChoice {
    var draft by mutableStateOf<AiDefaults?>(null)
    var added by mutableStateOf(emptyList<String>())
    var search by mutableStateOf("")
    var status by mutableStateOf("all")
    var provider by mutableStateOf<String?>(null)
    var edits by mutableStateOf<AiTeamModel?>(null)
    var bulk by mutableStateOf<Boolean?>(null)
}

private fun LazyListScope.models(person: SignedIn, model: AiAdminModel, choice: ModelChoice) {
    if (!state(model.models, "The models") || !state2(model.settings)) return
    val ai = person.workspace.assistant
    val all = model.models.value!!
    val saved = model.settings.value!!.modelDefaults
    val draft = choice.draft ?: saved
    val usable = all.filter { it.isActive }.sortedWith(compareByDescending<AiTeamModel> { it.used }.thenBy { it.title.lowercase() })
    val name = { id: String? -> all.firstOrNull { it.id == id }?.title ?: id.orEmpty().ifEmpty { "not set" } }
    fun set(change: AiDefaults) { choice.draft = change }

    item("about") { Column(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(4.dp)) { Text("Models for the team", style = MaterialTheme.typography.titleMedium); Text("You decide which model answers. A person's own model counts first, then their role, then everyone.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) } }
    item("everyone") {
        Group("Everyone") {
            ModelRow("Chat", draft.global, usable, null, name) { set(draft.copy(global = it.orEmpty())) }
            ModelRow("Client", draft.work.global, usable, "Same as Chat (${name(draft.global)})", name) { set(draft.copy(work = draft.work.copy(global = it))) }
            ModelRow("Backup, when it fails", draft.backup, usable, "No backup", name) { set(draft.copy(backup = it)) }
        }
    }
    val roles = model.directory.value?.roles.orEmpty().filter { it.slug != "ai-no-client-info" }.sortedBy { AiDefaults.roleOrder.indexOf(it.slug).let { place -> if (place < 0) 99 else place } }
    items(roles, { "role-${it.slug}" }) { role ->
        Group(role.name) {
            ModelRow("Chat", draft.roles[role.slug], usable, "Same as everyone", name) { set(draft.withRole(role.slug, false, it)) }
            if (role.slug != "client") ModelRow("Client", draft.work.roles[role.slug], usable, if (draft.roles[role.slug] != null) "Same as Chat" else "Same as everyone", name) { set(draft.withRole(role.slug, true, it)) }
        }
    }
    val people = model.people.value.orEmpty()
    val special = people.filter { it.id in choice.added || it.id in draft.users || it.id in draft.work.users }
    items(special, { "person-${it.id}" }) { one ->
        Group(one.displayName) {
            ModelRow("Chat", draft.users[one.id], usable, "Same as their role", name) { set(draft.withPerson(one.id, false, it)) }
            ModelRow("Client", draft.work.users[one.id], usable, if (draft.users[one.id] != null) "Same as Chat" else "Same as their role", name) { set(draft.withPerson(one.id, true, it)) }
            Box(Modifier.padding(8.dp)) { SmallButton("Remove", Icons.Trash, Viola.late) { set(draft.withPerson(one.id, false, null).withPerson(one.id, true, null)); choice.added -= one.id } }
        }
    }
    item("add") {
        val rest = people.filter { it !in special }
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(4.dp)) { ChoiceRow("Another model for one person", rest.mapIndexed { place, one -> Option(place, one.displayName, model.photo(one)) }, emptySet()) { choice.added += rest[it.first()].id } }
    }
    if (draft != saved) item("save") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuietButton("Cancel", Modifier.weight(1f)) { choice.draft = null; choice.added = emptyList() }
            MainButton("Save", Modifier.weight(1f), busy = model.busy) { model.run({ choice.draft = null; choice.added = emptyList() }) { ai.save(draft); model.settings.refreshNow(); "Saved. New messages use these models now." } }
        }
    }

    item("list") {
        Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
            Text("All models", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleMedium)
            Text("${all.count { it.isActive }} of ${all.size} are on. Only these can be chosen above.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Add model", Icons.Plus) { choice.edits = AiTeamModel("") }
                SmallButton(if (model.busy) "One moment…" else "Get new models", Icons.Refresh) { model.run({ model.models.refresh() }) { ai.fetchModels() } }
            }
            Field("Search models", choice.search, { choice.search = it })
            Chips(listOf("all" to "On and off", "on" to "On", "off" to "Off", "used" to "In use"), choice.status) { choice.status = it }
            val providers = all.groupingBy { it.provider }.eachCount().toList().sortedByDescending { it.second }
            if (providers.size > 1) Chips(listOf<Pair<String?, String>>(null to "All providers") + providers.map { (id, count) -> id to "$id ($count)" }, choice.provider) { choice.provider = it }
        }
    }
    val inUse = saved.inUse
    val found = all.filter { one ->
        "${one.name} ${one.id}".contains(choice.search.trim(), ignoreCase = true) && (choice.provider == null || one.provider == choice.provider) &&
            when (choice.status) { "on" -> one.isActive; "off" -> !one.isActive; "used" -> one.id in inUse || one.used > 0; else -> true }
    }.sortedWith(compareByDescending<AiTeamModel> { it.id in inUse }.thenByDescending { it.used }.thenBy { it.id })
    item("bulk") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (found.size == 1) "1 model" else "${found.size} models", Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            TextButton({ choice.bulk = true }) { Text("All on", color = Viola.cream) }
            TextButton({ choice.bulk = false }) { Text("All off", color = Viola.cream) }
        }
    }
    items(found, { "model-${it.id}" }) { one ->
        val isNeeded = one.id in inUse
        Panel(Modifier.fillMaxWidth(), onClick = { choice.edits = one }, padding = PaddingValues(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    Words(one.title, style = MaterialTheme.typography.titleSmall, color = if (one.isActive) Viola.text else Viola.quiet, maxLines = 2)
                    Text(listOfNotNull(one.id, one.contextSize?.let { "${(it + 500) / 1000}K" }, "${one.used} answers in 30 days".takeIf { one.used > 0 }).joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    if (isNeeded) Badge("In use", Viola.cream)
                }
                // One that somebody works with cannot be switched off before they have another.
                Switch(one.isActive, { on -> model.run { ai.change(one, isActive = on); model.models.change { list -> list.map { if (it.id == one.id) it.copy(isActive = on) else it } }; "${one.title} is ${if (on) "on" else "off"}." } }, Modifier.semantics { contentDescription = one.title }, enabled = !model.busy && !(one.isActive && isNeeded), colors = SwitchDefaults.colors(checkedTrackColor = Viola.cream, checkedThumbColor = Viola.onCream, disabledCheckedTrackColor = Viola.cream.copy(alpha = 0.45f), disabledCheckedThumbColor = Viola.onCream))
            }
        }
    }
    if (found.isEmpty()) item { Quiet(Icons.Chip, "No models match") }
    item("dialogs") {
        choice.edits?.let { one ->
            val isNew = one.id.isEmpty()
            var id by remember(one) { mutableStateOf(one.id) }
            var title by remember(one) { mutableStateOf(one.name.orEmpty()) }
            AskSheet(if (isNew) "Add model" else "Rename model", "Save", null, model.busy, { choice.edits = null }, {
                if (id.isNotBlank() && (isNew || title.isNotBlank())) { choice.edits = null; model.run({ model.models.refresh() }) { if (isNew) { ai.addModel(id, title); "Model added." } else { ai.change(one, name = title); "Name saved." } } }
            }) {
                if (isNew) Field("Model ID", id, { id = it.take(200) }, hint = "provider/model", keyboard = KeyboardType.Uri) else Text(one.id, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                Field("Name", title, { title = it.take(100) })
            }
        }
        choice.bulk?.let { on ->
            val ids = found.filter { it.isActive != on && (on || it.id !in inUse) }.map { it.id }
            Question(
                if (ids.isEmpty()) "Nothing to change" else "Switch ${if (on) "on" else "off"} ${ids.size} models?", { Text(if (on) "People can then choose them." else "Models in use stay on.") },
                yes = if (ids.isEmpty()) "OK" else if (on) "Switch on" else "Switch off", onNo = { choice.bulk = null },
            ) { choice.bulk = null; if (ids.isNotEmpty()) model.run({ model.models.refresh() }) { ai.switchModels(ids, on) } }
        }
    }
}

private fun LazyListScope.state2(settings: Remote<AiSettings>): Boolean {
    if (settings.value == null) item("settings-state") { val problem = settings.error; if (problem == null) Waiting() else Quiet(Icons.Offline, "The settings could not be loaded", problem, retry = { settings.refresh() }) }
    return settings.value != null
}

@Composable
private fun ModelRow(title: String, chosen: String?, models: List<AiTeamModel>, inherits: String?, name: (String?) -> String, onChoose: (String?) -> Unit) {
    var opens by remember { mutableStateOf(false) }
    val isOwn = !chosen.isNullOrEmpty()
    FormRow(title, onClick = { opens = true }) {
        Words(if (isOwn) name(chosen) else inherits ?: "Choose", Modifier.widthIn(max = 200.dp), style = MaterialTheme.typography.bodyMedium, color = if (isOwn) Viola.cream else Viola.quiet, maxLines = 2)
        Icon(Icons.Right, null, Modifier.size(16.dp), Viola.faint)
    }
    if (!opens) return
    val twice = models.groupingBy { it.title }.eachCount()
    val options = listOfNotNull(inherits?.let { Option(-1, it, isPlain = true) }) + models.mapIndexed { place, one -> Option(place, if (twice[one.title]!! > 1) "${one.title} (${one.id})" else one.title, isPlain = true) }
    ChoiceSheet(title, options, setOf(if (isOwn) models.indexOfFirst { it.id == chosen } else -1), 1, { onChoose(models.getOrNull(it.first())?.id) }) { opens = false }
}

// Memory of everyone

@Composable
private fun AdminMemory(person: SignedIn, model: AiAdminModel) {
    val ai = person.workspace.assistant
    var ofOthers by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Chips(listOf(false to "Mine and clients", true to "Users' files and changes"), ofOthers) { ofOthers = it }
        if (!ofOthers) return@Column MemoryShelves(person)
        val people = model.people.value
        if (people == null) { if (model.people.error == null) Waiting() else Quiet(Icons.Offline, "The users could not be loaded", model.people.error, retry = { model.people.refresh() }); return@Column }
        var who by remember { mutableStateOf(people.firstOrNull()?.id) }
        val one = people.firstOrNull { it.id == who } ?: return@Column Quiet(Icons.People, "No users")
        var showsChanges by remember { mutableStateOf(false) }
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(4.dp)) { ChoiceRow("User", people.mapIndexed { place, it -> Option(place, it.displayName, model.photo(it)) }, setOf(people.indexOf(one))) { who = people[it.first()].id } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(if (showsChanges) "Show files" else "Show changes", if (showsChanges) Icons.Page else Icons.History) { showsChanges = !showsChanges }
            SmallButton(if (model.busy) "One moment…" else "Tidy up", Icons.Sparkles) { model.run { ai.tidyFor(one.id); "The memory of ${one.displayName} is tidied." } }
        }
        key(one.id, showsChanges) {
            if (showsChanges) {
                val changes = remember { Remote(person) { ai.auditsOf(one.id) } }
                LaunchedEffect(Unit) { changes.refresh() }
                val all = changes.value
                if (all == null) { if (changes.error == null) Waiting() else Quiet(Icons.Offline, "The changes could not be loaded", changes.error, retry = { changes.refresh() }) }
                else if (all.isEmpty()) Quiet(Icons.History, "No changes yet")
                else for (change in all) Inset(Modifier.fillMaxWidth()) {
                    Row { Text(change.action, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); Text(parseWorkspaceTime(change.createdAt)?.let { Clock.local(it).format(Clock.shortDay) + ", " + Clock.local(it).format(Clock.time) }.orEmpty(), style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
                    Words(change.path, style = MaterialTheme.typography.bodySmall)
                    Text("By ${change.actor}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                }
            } else MemoryFiles(person, remember { MemorySource({ ai.memoriesOf(one.id) }, { ai.memoryOf(one.id, it) }, { ai.saveFor(one.id, it) }, { memory, revision -> ai.restoreFor(one.id, memory, revision) }, null, AiShelf.Mine::path) }) { file, onChanged ->
                if (file.path.isNotEmpty()) Group("For others") {
                    SwitchRow("Shared with staff", file.isShared) { on -> model.run(onChanged) { ai.shareFor(one.id, file, on); if (on) "Staff can use it now." else "It is no longer shared." } }
                    var copies by remember { mutableStateOf(false) }
                    FormRow("Copy to other users", onClick = { copies = true }) { Icon(Icons.Copy, null, Modifier.size(17.dp), Viola.cream) }
                    if (copies) CopySheet(people.filter { it != one }, { copies = false }) { to -> copies = false; model.run { "Copied to ${ai.copyFor(one.id, file, to)} users." } }
                }
            }
        }
    }
}

@Composable
private fun CopySheet(people: List<AiPerson>, onClose: () -> Unit, onDone: (Set<String>) -> Unit) {
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    AskSheet("Copy to other users", "Copy", null, false, onClose, { if (chosen.isNotEmpty()) onDone(chosen) }) {
        Text("A file with the same name is replaced.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        for (one in people) SwitchRow(one.displayName, one.id in chosen) { chosen = if (it) chosen + one.id else chosen - one.id }
    }
}

// Client folders

private fun LazyListScope.folders(person: SignedIn, model: AiAdminModel, onAdd: () -> Unit) {
    val folders = person.assistant.folders
    item("about") {
        Column(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(10.dp)) {
            Text("Folders that belong to Viola AI. The files in them are under Memory.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            SmallButton("New client folder", Icons.Plus, onClick = onAdd)
        }
    }
    if (!state(folders, "The folders")) return
    if (folders.value!!.isEmpty()) item { Quiet(Icons.Folder, "No folders yet") }
    items(folders.value!!, { it.id }) { one ->
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(4.dp)) {
            SwitchRow(one.name, one.isShared) { on -> model.run({ folders.refresh() }) { person.workspace.assistant.share(one, on); if (on) "${one.name} is shared with staff." else "${one.name} is no longer shared." } }
            Text(if (one.isShared) "@${one.slug}, shared with staff" else "@${one.slug}, only for administrators", Modifier.padding(start = 12.dp, bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
    }
}

// Usage

private fun count(number: Long) = "%,d".format(Locale.ENGLISH, number)
private fun money(dollars: Double) = "$" + "%,.4f".format(Locale.ENGLISH, dollars)

private fun LazyListScope.usage(person: SignedIn, model: AiAdminModel) {
    item("days") { Chips(listOf(7 to "Last 7 days", 30 to "Last 30 days", 90 to "Last 90 days"), model.days) { model.days = it; model.usage.startOver() } }
    if (!state(model.usage, "The usage")) return
    val usage = model.usage.value!!
    item("numbers") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (row in listOf(listOf("Requests" to count(usage.summary.totalRequests), "Estimated spend" to money(usage.summary.totalCost)), listOf("Prompt tokens" to count(usage.summary.totalPromptTokens), "Output tokens" to count(usage.summary.totalCompletionTokens)))) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((name, value) in row) Panel(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.bodySmall, color = Viola.quiet); Text(value, style = MaterialTheme.typography.titleLarge) }
            }
            SmallButton("Export as a table", Icons.Table) { person.scope.launch { person.graph.downloads.share("Viola AI usage, ${model.days} days.csv", usage.table()) } }
        }
    }
    fun shares(title: String, all: List<AiUsage.Share>, name: (AiUsage.Share) -> String) {
        if (all.isEmpty()) return
        val most = all.maxOf { it.totalTokens }.coerceAtLeast(1)
        item(title) {
            Group(title) {
                for (one in all) Column(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), Arrangement.spacedBy(5.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Words(name(one), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1); Text(money(one.costEstimate), style = MaterialTheme.typography.titleSmall, color = Viola.cream) }
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Viola.inset)) { Box(Modifier.fillMaxWidth(one.totalTokens.toFloat() / most).fillMaxHeight().clip(CircleShape).background(Viola.cream)) }
                    Text("${count(one.requestCount)} requests, ${count(one.promptTokens)} in, ${count(one.completionTokens)} out", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                }
            }
        }
    }
    shares("By model", usage.byModel) { it.modelId.orEmpty() }
    shares("By user", usage.byUser) { it.user?.displayName.orEmpty() }
    if (usage.summary.totalRequests == 0L) item { Quiet(Icons.Chart, "Nothing used in these days") }
}

// Plugins and settings

@Composable
private fun PluginForm(person: SignedIn, model: AiAdminModel) {
    val saved = model.plugin.value ?: return if (model.plugin.error == null) Waiting() else Quiet(Icons.Offline, "The plugin could not be loaded", model.plugin.error, retry = { model.plugin.refresh() })
    var plugin by remember(saved) { mutableStateOf(saved) }
    var problem by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Group("Apify social lookup") {
            SwitchRow("Plugin is on", plugin.enabled) { plugin = plugin.copy(enabled = it) }
            Text("Viola AI can look up public social media pages with it.", Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        }
        Group("Keys") {
            plugin.keys.forEachIndexed { place, key ->
                fun set(change: AiPlugin.Key) { plugin = plugin.copy(keys = plugin.keys.mapIndexed { at, one -> if (at == place) change else one }) }
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
                    Field(if (place == 0) "Label, used now" else "Label", key.id, { set(key.copy(id = it.take(64))) })
                    Field("API token", key.token.orEmpty(), { set(key.copy(token = it)) }, hint = "Leave empty to keep the saved one", secret = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (place > 0) SmallButton("Use this one", Icons.Up) { plugin = plugin.copy(keys = listOf(key) + (plugin.keys - key)) }
                        SmallButton("Remove", Icons.Trash, Viola.late) { plugin = plugin.copy(keys = plugin.keys.filterIndexed { at, _ -> at != place }) }
                    }
                }
            }
            if (plugin.keys.isEmpty()) Text("Add a key to enable social lookup.", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            if (plugin.keys.size < 5) Box(Modifier.padding(8.dp)) { SmallButton("Add a key", Icons.Plus) { plugin = plugin.copy(keys = plugin.keys + AiPlugin.Key("key-${plugin.keys.size + 1}")) } }
        }
        Group("Who can use it") {
            for (role in model.directory.value?.roles.orEmpty().filter { it.slug !in setOf("client", "ai-no-client-info", "super-admin") }) SwitchRow(role.name, role.slug in plugin.roles) { on -> plugin = plugin.copy(roles = if (on) plugin.roles + role.slug else plugin.roles - role.slug) }
            Text("Super admins always can while it is on. Clients never can.", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        }
        problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Viola.late) }
        MainButton("Save changes", Modifier.fillMaxWidth(), busy = model.busy) {
            problem = plugin.problem
            if (problem == null) model.run({ model.plugin.refresh() }) { person.workspace.assistant.save(plugin); "The plugin is saved." }
        }
    }
}

@Composable
internal fun ProviderSettings(person: SignedIn) {
    val model = remember { AiAdminModel(person) }
    var opens by remember { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth(), onClick = { opens = !opens; if (opens) model.load(AiAdminPart.Settings) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Chip, null, Modifier.size(20.dp), Viola.cream)
            Column(Modifier.weight(1f)) { Text("AI provider", style = MaterialTheme.typography.titleSmall); Text("The address and key of the models", style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
            Icon(if (opens) Icons.Up else Icons.Down, null, Modifier.size(16.dp), Viola.faint)
        }
    }
    if (opens) ProviderSettings(person, model)
}

@Composable
private fun ProviderSettings(person: SignedIn, model: AiAdminModel) {
    val saved = model.settings.value ?: return if (model.settings.error == null) Waiting() else Quiet(Icons.Offline, "The settings could not be loaded", model.settings.error, retry = { model.settings.refresh() })
    val ai = person.workspace.assistant
    var address by remember(saved.address) { mutableStateOf(saved.address) }
    var key by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("The connection to the AI provider. The key stays encrypted on the server. Which model the team uses is set in Models.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        Field("API base URL", address, { address = it }, keyboard = KeyboardType.Uri)
        Field("API key", key, { key = it }, hint = if (saved.keyHint.isEmpty()) "Enter the key" else "Leave empty to keep ${saved.keyHint}", secret = true)
        MainButton("Save settings", Modifier.fillMaxWidth(), busy = model.busy) { if (address.isNotBlank()) model.run({ key = ""; model.settings.refresh() }) { ai.saveProvider(address, key); "The settings are saved." } }
        QuietButton("Save and get new models", Modifier.fillMaxWidth(), Icons.Refresh) { if (address.isNotBlank()) model.run({ key = ""; model.load(AiAdminPart.Settings) }) { ai.saveProvider(address, key); ai.fetchModels() } }
        model.models.value?.let { Text("${it.size} models. Getting new ones keeps the names and choices you made.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }
    }
}
