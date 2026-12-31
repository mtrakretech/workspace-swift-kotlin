package com.violakrd.workspace.ui.admin

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.stories.Segments
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words

/** Which accounts are looked at. */
data class UsersView(val clients: Boolean = false, val active: Boolean? = null, val words: String = "")

class UsersActions(val onLook: (UsersView) -> Unit = {}, val onNew: () -> Unit = {}, val onOpen: (WorkspaceUser) -> Unit = {}, val onDelete: (WorkspaceUser) -> Unit = {}, val onMail: () -> Unit = {}, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {})

@Composable
fun UsersScreen(person: SignedIn, openMail: () -> Unit, onBack: () -> Unit) {
    val admin = person.workspace.admin
    val page = remember { Remote(person) { admin.users() } }
    var look by remember { mutableStateOf(UsersView()) }
    var editing by remember { mutableStateOf<UserDraft?>(null) }
    var deleting by remember { mutableStateOf<WorkspaceUser?>(null) }
    val doing = rememberDoing(person)
    // Somebody new signed up, or another administrator said yes.
    LaunchedEffect(person.approvals.value) { page.refresh() }
    UsersContent(page.value, page.error, look, UsersActions({ look = it }, { editing = UserDraft() }, { editing = UserDraft(it) }, { deleting = it }, openMail, { page.refresh() }, onBack))
    val known = page.value
    editing?.let { start -> if (known != null) UserForm(start, known, person, { page.refresh(); person.approvals.refresh() }, { user -> editing = null; deleting = user }) { editing = null } }
    deleting?.let { user ->
        Question(
            "Delete ${user.name}?", { Text("Their account, attendance, own reminders and messages are deleted. Their tasks stay in the calendar and move to a teammate on the task, its creator, or you; reports keep their name on finished work. This cannot be undone.", color = Viola.quiet) },
            "Delete", isDanger = true, onNo = { deleting = null },
        ) { deleting = null; doing("${user.name} is deleted.") { val fresh = admin.delete(user); page.change { fresh }; person.approvals.refresh(); person.home.refresh() } }
    }
}

@Composable
fun UsersContent(page: UsersPage?, problem: String?, look: UsersView, actions: UsersActions) = ListPage("Users", actions.onBack, { if (page != null) RoundButton(Icons.AddPerson, "Add user", size = 44.dp, tint = Viola.cream, onClick = actions.onNew) }) {
    if (page == null) { item { Loaded(page, problem, "The accounts", actions.onRetry) {} }; return@ListPage }
    if (problem != null) item("old") { OldNews(problem) }
    item("requests") { Column(Wide, Arrangement.spacedBy(4.dp)) {
        SectionTitle("Approval requests", count = page.waiting.size)
        Text(if (page.waiting.isEmpty()) "Nobody is waiting for access." else "Verified accounts waiting for workspace access.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    } }
    items(page.waiting, key = { "wait-${it.id}" }) { user ->
        Panel(Wide, line = Viola.cream.copy(alpha = 0.35f)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Portrait(user.avatarUrl, user.name, 44.dp)
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Words(user.name, style = MaterialTheme.typography.titleMedium)
                    Words(user.email, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    Text("Email verified · Pending approval", style = MaterialTheme.typography.labelSmall, color = Viola.cream)
                }
            }
            Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                MainButton("Review", Modifier.weight(1f)) { actions.onOpen(user) }
                RoundButton(Icons.Trash, "Delete ${user.name}", tint = Viola.late) { actions.onDelete(user) }
            }
        }
    }
    item("mail") { Panel(Wide, onClick = actions.onMail, padding = PaddingValues(16.dp, 12.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Mail, null, Modifier.size(20.dp), Viola.cream)
        Column(Modifier.weight(1f)) { Text("Email & access", style = MaterialTheme.typography.titleMedium); Text("Delivery, signup rules and templates", style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
        Icon(Icons.Right, null, Modifier.size(18.dp), Viola.faint)
    } } }
    val clients = page.members.count { it.isClient }
    item("side") { Segments(listOf("Members  ${page.members.size - clients}", "Clients  $clients"), if (look.clients) 1 else 0, Wide) { actions.onLook(look.copy(clients = it == 1)) } }
    item("search") { Box(Wide) { SearchField(look.words, "Search name or email") { actions.onLook(look.copy(words = it)) } } }
    item("status") { Box(Wide) { Chips(listOf(null to "All statuses", true to "Active", false to "Disabled"), look.active) { actions.onLook(look.copy(active = it)) } } }
    val shown = page.shown(look.clients, look.active, look.words)
    if (shown.isEmpty()) item("none") { Quiet(Icons.People, "No accounts here") }
    items(shown, key = { it.id }) { user -> UserCard(user) { actions.onOpen(user) } }
    item("total") { Text("${page.users.size} total users", style = MaterialTheme.typography.labelMedium, color = Viola.faint) }
}

@Composable
private fun UserCard(user: WorkspaceUser, onOpen: () -> Unit) = Panel(Wide, onClick = onOpen, padding = PaddingValues(14.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Portrait(user.avatarUrl, user.name, 44.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Words(user.name, style = MaterialTheme.typography.titleMedium)
            Words(user.email, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        Tag(if (user.isActive) "Active" else "Inactive", if (user.isActive) Viola.done else Viola.late)
    }
    val roles = user.roles.filter { !it.isHidden }
    if (roles.isNotEmpty() || user.client != null) FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
        for (role in roles) Tag(role.name, if (role.slug == "super-admin") Viola.cream else Viola.quiet)
        user.client?.let { Tag(it.name, Viola.design) }
    }
}

@Composable
private fun UserForm(start: UserDraft, page: UsersPage, person: SignedIn, onSaved: () -> Unit, onDelete: (WorkspaceUser) -> Unit, onClose: () -> Unit) {
    val admin = person.workspace.admin
    var draft by remember { mutableStateOf(start) }
    var photo by remember { mutableStateOf<Uri?>(null) }
    val user = page.users.firstOrNull { it.id == start.id }
    val clientRole = page.roles.firstOrNull { it.slug == "client" }?.id
    val people = remember { Remote(person) { admin.fingerprintPeople() } }
    val ads = remember { Remote(person) { start.id?.let { admin.adPages(it) } ?: AdPages() } }
    // Missing on an older server, and for people who are in no chat.
    var before by remember { mutableStateOf<Int?>(null) }
    var phone by remember { mutableStateOf<PhoneLimit?>(null) }
    LaunchedEffect(Unit) { if (start.id != null && person.access.isAdmin) try { before = person.workspace.chats.phones()[start.id]; phone = before?.let(::PhoneLimit) } catch (_: java.io.IOException) {} }
    val doing = rememberDoing(person)
    LaunchedEffect(Unit) { people.refresh(); if (start.id != null) ads.refresh() }
    val pick = rememberSmallPicture(person) { file, address -> draft = draft.copy(photo = file); photo = address }
    FormSheet(if (user == null) "New account" else "Edit account", if (user == null) "Create" else "Update", { draft.problem(clientRole) ?: phone?.problem }, person, if (user == null) "The account is made." else "The account is saved.", {
        admin.save(draft)
        val gb = phone?.gb
        val id = start.id
        if (id != null && gb != null && gb != before) { person.workspace.chats.setPhone(id, gb); before = gb }
        onSaved()
    }, onClose) {
        UserFields(draft, page, user, people.value, people.error, photo, pick) { draft = it }
        phone?.let { PhonePart(it) { new -> phone = new } }
        if (user != null) ads.value?.let { known -> AdPagesPart(known, doing.isBusy) { doing("Meta Ads Pages saved.") { admin.saveAdPages(user.id, it) } } }
        if (user != null && ads.value == null && ads.error != null) Group("Meta Ads Pages") { Wrong(ads.error); ButtonRow("Meta Ads Pages", "Try again") { ads.refresh() } }
        if (user != null && !user.isSuperAdmin) QuietButton("Delete account", Modifier.fillMaxWidth(), Icons.Trash, Viola.late) { onDelete(user) }
    }
}

@Composable
internal fun ColumnScope.UserFields(draft: UserDraft, page: UsersPage, user: WorkspaceUser?, people: List<FingerprintPerson>?, peopleProblem: String?, photo: Uri?, onPhoto: () -> Unit, onChange: (UserDraft) -> Unit) {
    val clientRole = page.roles.firstOrNull { it.slug == "client" }?.id
    if (user?.needsApproval == true) Panel(Modifier.fillMaxWidth(), line = Viola.cream.copy(alpha = 0.35f)) { Text("For staff, choose a staff role, verify the employee link and enable account access.", style = MaterialTheme.typography.bodyMedium) }
    Group {
        Row(Modifier.fillMaxWidth().padding(12.dp, 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            if (photo == null) Portrait(user?.avatarUrl, draft.name.ifBlank { "?" }, 58.dp) else Shown(null, photo, "New picture", 58.dp, scale = androidx.compose.ui.layout.ContentScale.Crop)
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                SmallButton("Profile picture", Icons.Camera, onClick = onPhoto)
                Text("JPG, PNG, or WebP · max 2 MB", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
        }
        Field("Name", draft.name, { onChange(draft.copy(name = it.take(255))) }, Pad)
        Field("Email", draft.email, { onChange(draft.copy(email = it.trim().take(255))) }, Pad, keyboard = KeyboardType.Email)
        if (draft.id == null) Field("Password", draft.password, { onChange(draft.copy(password = it)) }, Pad, hint = "At least 6 characters", secret = true)
        SwitchRow("Account access", draft.isActive) { onChange(draft.copy(isActive = it)) }
        Hint(if (draft.isActive) "Active · can sign in" else "Disabled · access blocked", Modifier.padding(bottom = 6.dp))
    }
    Group("Roles") {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
            for (role in page.roles.filter { !it.isHidden }) FilterChip(role.id in draft.roles, { onChange(draft.toggled(role.id, clientRole)) }, { Text(role.name) }, shape = androidx.compose.foundation.shape.CircleShape, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Viola.cream, selectedLabelColor = Viola.onCream))
        }
        if (clientRole != null && clientRole in draft.roles) ChoiceRow("Linked client", page.clients.asOptions(), setOfNotNull(draft.clientId)) { onChange(draft.copy(clientId = it.firstOrNull())) }
    }
    Group("Attendance") {
        // The fingerprint clock counts its people with words, so the list goes by their places.
        val known = people.orEmpty().toMutableList().also { list -> draft.fingerprintId?.let { id -> if (list.none { it.id == id }) list.add(0, FingerprintPerson(id, "Current link")) } }
        val options = listOf(Option(-1, "Not linked", isPlain = true)) + known.mapIndexed { place, one ->
            val taken = page.users.firstOrNull { it.id != draft.id && it.fingerprintId == one.id }
            Option(place, "${one.name} · ${one.id}" + if (taken == null) "" else " (linked to ${taken.name})", isPlain = true)
        }
        ChoiceRow("Attendance employee", options, setOf(known.indexOfFirst { it.id == draft.fingerprintId })) { picked -> onChange(draft.copy(fingerprintId = known.getOrNull(picked.first())?.id)) }
        Hint(
            when { people != null -> "Verify the employee before linking. Unlink their previous account first if needed."; peopleProblem != null -> "Attendance service unavailable. Current link is preserved."; else -> "Loading attendance employees…" },
            Modifier.padding(bottom = 6.dp),
        )
    }
}

/** Which Facebook pages this person sees in Live Sponsor. It is saved by its own button, as on the website. */
@Composable
internal fun AdPagesPart(known: AdPages, busy: Boolean, onSave: (Set<String>) -> Unit) {
    var chosen by remember(known) { mutableStateOf(known.selected.toSet()) }
    Group("Meta Ads Pages") {
        val pages = known.pages.filter { it.id.isNotEmpty() }
        if (pages.isEmpty()) Hint("No pages are connected yet.", Modifier.padding(vertical = 8.dp))
        for (page in pages) Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { chosen = if (page.id in chosen) chosen - page.id else chosen + page.id }.heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(page.id in chosen, null, Modifier.padding(8.dp), colors = CheckboxDefaults.colors(checkedColor = Viola.cream, checkmarkColor = Viola.onCream))
            Column(Modifier.weight(1f)) {
                Words(page.page ?: page.instagram ?: "Page", style = MaterialTheme.typography.bodyLarge)
                page.instagram?.let { Words(it, style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
            }
        }
        if (pages.isNotEmpty()) Box(Modifier.padding(8.dp)) { SmallButton(if (busy) "Saving…" else "Save ${many(chosen.size, "page")}", Icons.Check) { if (!busy) onSave(chosen) } }
    }
}

/** How many GB of the chats a phone may keep: one of a few, or a number of one's own. */
internal data class PhoneLimit(val choice: Int, val own: String = "") {
    constructor(gb: Int) : this(if (gb in choices) gb else OWN, if (gb in choices) "" else "$gb")
    val gb: Int? get() = if (choice != OWN) choice else own.toIntOrNull()?.takeIf { it in 1..1000 }
    val problem: String? get() = if (gb == null) "Write a number from 1 to 1000." else null

    companion object { const val OWN = -1; val choices = listOf(5, 20, 50, 100) }
}

@Composable
internal fun PhonePart(limit: PhoneLimit, onChange: (PhoneLimit) -> Unit) = Group("Chat storage on phone") {
    ChoiceRow("Phone may keep", PhoneLimit.choices.map { Option(it, "$it GB", isPlain = true) } + Option(PhoneLimit.OWN, "Own number", isPlain = true), setOf(limit.choice)) { picked -> picked.firstOrNull()?.let { onChange(limit.copy(choice = it)) } }
    if (limit.choice == PhoneLimit.OWN) Field("GB", limit.own, { onChange(limit.copy(own = it.filter(Char::isDigit).take(4))) }, Pad, problem = if (limit.own.isEmpty()) null else limit.problem, keyboard = KeyboardType.Number)
    Hint("How much of the chats’ photos, videos and files this person’s phone keeps. The oldest go first.", Modifier.padding(bottom = 6.dp))
}
