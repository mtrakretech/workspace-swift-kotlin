package com.violakrd.workspace.ui.brand

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant
import java.time.LocalDate

private const val TITLE = "Social Media Brief"

/** Clients and super admins fill the brief in, everybody else reads what came. */
@Composable
fun SocialBriefScreen(person: SignedIn, onOpen: (Int) -> Unit, onBack: () -> Unit) {
    val desk = person.social
    val access = person.access
    val canFill = access.isAdmin || access.isClient
    var part by rememberSaveable { mutableIntStateOf(if (access.isClient) 0 else 1) }
    if (part == 0) FormPage(person, desk, { part = 1 }, onBack)
    else {
        val doing = rememberDoing(person)
        val save = rememberSaver(person)
        val copy = rememberCopier(person)
        val now by rememberNow(30_000)
        var filter by remember { mutableStateOf(SocialFilter()) }
        var picked by remember { mutableStateOf<Set<Int>?>(null) }
        var deleting by remember { mutableStateOf<Set<Int>?>(null) }
        var inviting by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { desk.list.refresh() }
        SocialListContent(SocialListState(desk.list.value, desk.list.error, access.isAdmin, canFill, filter, picked, now), SocialListActions(
            onForm = { part = 0 }, onFilter = { filter = it }, onPick = { picked = it }, onOpen = onOpen, onDelete = { deleting = it }, onInvite = { inviting = true },
            onTable = { ids, isCsv -> save(desk.api.table(filter, ids, isCsv), "viola-client-briefs-${LocalDate.now(WorkspaceZone)}.${if (isCsv) "csv" else "xlsx"}") }, onRetry = { desk.list.refresh() }, onBack = onBack,
        ))
        deleting?.let { ids ->
            Question("Delete ${many(ids.size, "brief")}?", { Text("The answers and their files go away for everybody. This cannot be undone.", color = Viola.quiet) }, "Delete", isDanger = true, onNo = { deleting = null }) {
                deleting = null
                doing(if (ids.size == 1) "The brief is deleted." else "The briefs are deleted.") { desk.api.delete(ids); picked = null; desk.list.change { all -> SocialList(all.briefs?.filter { it.id !in ids }) } }
            }
        }
        if (inviting) InvitationSheet(person, null, InvitationDraft(expires = LocalDate.now(WorkspaceZone).plusDays(30).atTime(18, 0)), { inviting = false }) { draft ->
            copy(desk.api.address(draft.slug))
            desk.list.refresh()
        }
    }
}

@Composable
private fun FormPage(person: SignedIn, desk: SocialDesk, onList: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    // The server takes a brief only from a client with exactly one business, so nobody writes one for nothing.
    if (person.access.isClient && person.account.businessIds.size != 1) {
        ListPage(TITLE, onBack) {
            item("parts") { Parts(0) { onList() } }
            item { Quiet(Icons.Briefcase, "This form needs one business", if (person.account.businessIds.isEmpty()) "Your account is not linked to a business yet. Ask Viola to link it." else "Your account has more than one business. Ask Viola for a link of its own for each brief.") }
        }
        return
    }
    LaunchedEffect(desk) { desk.open(context) }
    LifecycleStartEffect(desk) { onStopOrDispose { desk.saveNow() } }
    var ask by rememberSaveable { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) desk.add(context, ask, it) }
    var asks by remember { mutableStateOf<String?>(null) }
    val form = desk.form
    val state = form?.let {
        val word = when (desk.saving) { SocialDesk.Saving.None -> ""; SocialDesk.Saving.Under -> "saving"; SocialDesk.Saving.Done -> "saved"; SocialDesk.Saving.OnPhone -> "offlineSaved" }
        SocialState(it, desk.answers, desk.step, desk.language, desk.problems, if (word.isEmpty()) "" else it.word(desk.language, word), desk.files, desk.lost, desk.uploading, desk.isSending)
    }
    SocialFormContent(state, desk.isSent, SocialActions(
        desk::change, { step, isNext -> desk.go(step, isNext) }, desk::speak, { ask = it; pick.launch(SocialForm.files.toTypedArray()) }, desk::remove, { if (desk.isReady()) asks = "submit" }, { asks = "reset" },
    ), onList, desk::again, onBack)
    if (asks == "submit") Question("Submit this brief to Viola?", { Text("Our team reads it next.", color = Viola.quiet) }, "Submit", onNo = { asks = null }) { asks = null; desk.submit() }
    if (asks == "reset") Question("Discard these answers and start over?", { Text("Everything you wrote here goes away.", color = Viola.quiet) }, "Discard", isDanger = true, onNo = { asks = null }) { asks = null; desk.startOver() }
}

@Composable
private fun Parts(chosen: Int, onChoose: (Int) -> Unit) = Box(Wide) { Chips(listOf(0 to "Questionnaire", 1 to "Briefs"), chosen) { if (it != chosen) onChoose(it) } }

@Composable
fun SocialFormContent(state: SocialState?, isSent: Boolean, actions: SocialActions, onList: () -> Unit, onAgain: () -> Unit, onBack: () -> Unit) {
    // Each part starts at its top.
    key(state?.step, isSent) {
        ListPage(TITLE, onBack) {
            item("parts") { Parts(0) { onList() } }
            if (state == null) { item { Waiting() }; return@ListPage }
            if (isSent) item { Thanks(state, onAgain, onBack) } else questions(state, actions)
        }
    }
}

@Composable
private fun Thanks(state: SocialState, onAgain: () -> Unit, onDone: () -> Unit) = Panel(Wide) {
    fun word(name: String) = state.form.word(state.language, name)
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Icon(Icons.Done, null, Modifier.padding(top = 8.dp).size(44.dp), Viola.done)
        Words(word("submittedTitle"), style = MaterialTheme.typography.headlineMedium)
        Words(word("submittedText"), style = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center), color = Viola.quiet)
    }
    MainButton("Done", Modifier.fillMaxWidth()) { onAgain(); onDone() }
    QuietButton(word("newBriefButton"), Modifier.fillMaxWidth().padding(top = 10.dp), onClick = onAgain)
}

// What came

/** [picked] is null while nobody chooses several briefs. */
data class SocialListState(val list: SocialList?, val problem: String?, val isAdmin: Boolean, val canFill: Boolean, val filter: SocialFilter, val picked: Set<Int>?, val now: Instant)

class SocialListActions(
    val onForm: () -> Unit = {}, val onFilter: (SocialFilter) -> Unit = {}, val onPick: (Set<Int>?) -> Unit = {}, val onOpen: (Int) -> Unit = {}, val onDelete: (Set<Int>) -> Unit = {}, val onInvite: () -> Unit = {},
    val onTable: (Set<Int>, Boolean) -> Unit = { _, _ -> }, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {},
)

@Composable
fun SocialListContent(state: SocialListState, actions: SocialListActions) {
    var filtering by remember { mutableStateOf(false) }
    val all = state.list?.briefs
    val filter = state.filter
    val picked = state.picked
    ListPage(TITLE, actions.onBack, { if (state.isAdmin) RoundButton(Icons.AddPerson, "Invite a client", size = 44.dp, onClick = actions.onInvite) }) {
        if (state.canFill) item("parts") { Parts(1) { actions.onForm() } }
        if (state.list == null) { item { Loaded(all, state.problem, "The briefs", actions.onRetry) {} }; return@ListPage }
        if (state.problem != null) item("old") { OldNews(state.problem) }
        if (all == null) {
            item("later") { Quiet(Icons.Sparkles, "This list is not ready yet", "The finished briefs show here by themselves after the workspace server's next update." + if (state.canFill) " Filling one in works already." else "") }
            if (state.isAdmin) item("tables") { Tables(emptySet(), "Save all briefs as a table", actions) }
            return@ListPage
        }
        val shown = filter.of(all)
        if (all.isNotEmpty()) item("search") {
            Column(Wide, Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SearchField(filter.words, "Business, email or phone") { actions.onFilter(filter.copy(words = it)) } }
                    if (!state.isAdmin && filter.count == 0 && all.size < 8) Unit else RoundButton(Icons.Filter, "Filter and sort", badge = filter.count) { filtering = true }
                }
                if (state.canFill || all.any { !it.isSubmitted }) Chips(listOf<Pair<Boolean?, String>>(null to "All ${all.size}", true to "Submitted ${all.count { it.isSubmitted }}", false to "Drafts ${all.count { !it.isSubmitted }}"), filter.isSubmitted) { actions.onFilter(filter.copy(isSubmitted = it)) }
            }
        }
        if (state.isAdmin && all.isNotEmpty()) item("pick") {
            if (picked == null) Row(Wide, Arrangement.spacedBy(8.dp)) { SmallButton("Select", Icons.Checks) { actions.onPick(emptySet()) } }
            else Panel(Wide, padding = PaddingValues(14.dp)) {
                Text(if (picked.isEmpty()) "Tap the briefs you want." else "${many(picked.size, "brief")} selected", style = MaterialTheme.typography.titleSmall)
                FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    val some = shown.take(SocialBriefs.MOST).map { it.id }.toSet()
                    if (picked != some) SmallButton("Select all", Icons.CheckAll) { actions.onPick(some) }
                    if (picked.isNotEmpty()) SmallButton("Delete", Icons.Trash, Viola.late) { actions.onDelete(picked) }
                    SmallButton("Cancel", Icons.Close) { actions.onPick(null) }
                }
            }
        }
        if (shown.isEmpty()) item { Quiet(Icons.Page, "No briefs found", if (all.isEmpty()) "Briefs that were filled in will appear here." else "Try a different search or filter.") }
        items(shown, key = { it.id }) { one -> SocialCard(one, state.now, picked) { if (picked == null) actions.onOpen(one.id) else actions.onPick(if (one.id in picked) picked - one.id else picked + one.id) } }
        if (state.isAdmin && shown.isNotEmpty()) item("tables") { Tables(picked.orEmpty(), if (picked.isNullOrEmpty()) "Save these ${shown.size} as a table" else "Save the ${picked.size} selected as a table", actions) }
    }
    if (filtering) BioSheet("Filter and sort", { filtering = false }) { SocialFilterRows(filter, all.orEmpty().mapNotNull { it.industry?.ifBlank { null } }.distinct().sorted(), actions.onFilter); MainButton("Show", Modifier.fillMaxWidth()) { filtering = false } }
}

@Composable
private fun Tables(ids: Set<Int>, title: String, actions: SocialListActions) = Panel(Wide, padding = PaddingValues(14.dp)) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) { SmallButton("Excel", Icons.Table) { actions.onTable(ids, false) }; SmallButton("CSV", Icons.Download) { actions.onTable(ids, true) } }
}

@Composable
private fun SocialCard(one: SocialBrief, now: Instant, picked: Set<Int>?, onClick: () -> Unit) = Panel(Wide, onClick = onClick, padding = PaddingValues(14.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (picked != null) Checkbox(one.id in picked, null, colors = CheckboxDefaults.colors(checkedColor = Viola.cream, checkmarkColor = Viola.onCream))
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Tag(if (one.isSubmitted) "Submitted" else "Draft", if (one.isSubmitted) Viola.done else Viola.quiet)
                one.industry?.ifBlank { null }?.let { Words(it, style = MaterialTheme.typography.labelMedium, color = Viola.quiet, maxLines = 1) }
            }
            Words(one.name, style = MaterialTheme.typography.titleLarge)
            Words(listOfNotNull(one.date?.let { Clock.distance(now, it) }, one.email?.ifBlank { null } ?: one.phone?.ifBlank { null }, if (one.fileCount > 0) many(one.fileCount, "file") else null).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
    }
}

@Composable
fun SocialFilterRows(filter: SocialFilter, industries: List<String>, onChange: (SocialFilter) -> Unit) {
    Group("Which briefs") {
        if (industries.isNotEmpty()) PickRow("Industry", listOf<Pair<String?, String>>(null to "All") + industries.map { it to it }, filter.industry) { onChange(filter.copy(industry = it)) }
        val today = LocalDate.now(WorkspaceZone)
        SwitchRow("From a day on", filter.from != null) { onChange(filter.copy(from = if (it) today.withDayOfMonth(1) else null)) }
        filter.from?.let { day -> DayRow("From", day) { onChange(filter.copy(from = it, to = filter.to?.let { to -> maxOf(to, it) })) } }
        SwitchRow("Up to a day", filter.to != null) { onChange(filter.copy(to = if (it) maxOf(today, filter.from ?: today) else null)) }
        filter.to?.let { day -> DayRow("Until", day) { onChange(filter.copy(to = it, from = filter.from?.let { from -> minOf(from, it) })) } }
    }
    Group("Order") {
        PickRow("Sort by", SocialFilter.Order.entries.map { it to it.title }, filter.order) { onChange(filter.copy(order = it)) }
        SwitchRow(if (filter.order == SocialFilter.Order.Date) "Oldest first" else "From A to Z", filter.isUpward) { onChange(filter.copy(isUpward = it)) }
    }
}

// A link for a client without an account

/** Makes or changes a link. A new brief has no list to look its address up in, so its address is chosen here. */
@Composable
internal fun InvitationSheet(person: SignedIn, brief: Int?, start: InvitationDraft, onClose: () -> Unit, onSaved: (InvitationDraft) -> Unit) {
    var draft by remember(start) { mutableStateOf(start) }
    val isNew = start.id == null
    FormSheet(
        if (brief == null) "Invite a client" else if (isNew) "New link" else "Edit link", if (isNew) "Create link" else "Save changes", { draft.problem(Instant.now(), needsSlug = brief == null) }, person,
        if (brief == null) "The link is ready and copied. Send the code in another message." else "The link is saved.", { person.workspace.socialBriefs.save(brief, draft); onSaved(draft) }, onClose,
    ) { InvitationFields(draft, needsSlug = brief == null) { draft = it } }
}

@Composable
fun ColumnScope.InvitationFields(draft: InvitationDraft, needsSlug: Boolean, onChange: (InvitationDraft) -> Unit) {
    // The address follows the name until somebody writes an own one.
    Field("Name, like the client's", draft.label, { new -> onChange(draft.copy(label = new, slug = if (needsSlug && draft.slug == InvitationDraft.slug(draft.label)) InvitationDraft.slug(new) else draft.slug)) }, hint = "Cedar Cafe")
    Field(if (needsSlug) "End of the address" else "End of the address (optional)", draft.slug, { onChange(draft.copy(slug = InvitationDraft.slug(it))) }, hint = "cedar-cafe", keyboard = androidx.compose.ui.text.input.KeyboardType.Uri)
    Group {
        PickRow("Opens with", SocialInvitation.Lock.entries.map { it to it.title }, draft.lock) { onChange(draft.copy(lock = it, code = "")) }
        EndRows("Expires", draft.expires) { onChange(draft.copy(expires = it)) }
        if (draft.expires != null) SwitchRow("Show the time left", draft.showsCountdown) { onChange(draft.copy(showsCountdown = it)) }
        SwitchRow("Can be changed after sending", draft.staysOpen) { onChange(draft.copy(staysOpen = it)) }
        if (draft.id != null) SwitchRow("Revoked", draft.isRevoked) { onChange(draft.copy(isRevoked = it)) }
    }
    if (draft.lock == SocialInvitation.Lock.Pin) Field(if (draft.id == null) "6-digit PIN" else "New PIN, if it should change", draft.code, { words -> onChange(draft.copy(code = words.filter { it in '0'..'9' }.take(6))) }, keyboard = androidx.compose.ui.text.input.KeyboardType.Number)
    if (draft.lock == SocialInvitation.Lock.Password) Field(if (draft.id == null) "Password" else "New password, if it should change", draft.code, { onChange(draft.copy(code = it.take(128))) }, secret = true, keyboard = androidx.compose.ui.text.input.KeyboardType.Password)
    Hint("Times are in Baghdad. Send the address and the code in two messages.")
}
