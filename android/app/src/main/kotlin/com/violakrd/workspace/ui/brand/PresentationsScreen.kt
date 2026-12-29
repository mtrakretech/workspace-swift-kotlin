package com.violakrd.workspace.ui.brand

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.assistant.shareWords
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant
import java.time.LocalDate

/** Branding Presentation: the library, and whether the server lets the app change it. */
@Stable
class PresentationDesk(person: SignedIn) {
    val api = person.workspace.presentations
    val all = Remote(person) { api.all() }
    val links = Remote(person) { api.links() }
    /** False while the server does not hand out its token for changes. */
    val gate = Remote(person) { api.canChange() }
    fun refresh() { all.refresh(); links.refresh(); gate.refresh() }
}

@Composable
fun PresentationsScreen(person: SignedIn, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val desk = person.presentations
    val now by rememberNow(30_000)
    var part by rememberSaveable { mutableIntStateOf(0) }
    var making by remember { mutableStateOf(false) }
    val row = rememberLinkActions(person, desk.api) { desk.refresh() }
    LaunchedEffect(Unit) { desk.refresh() }
    PresentationsContent(PresentationsState(desk.all.value, desk.all.error, desk.links.value, desk.links.error, desk.gate.value, part, now), PresentationsActions({ part = it }, { making = true }, { onOpen(it.id) }, { desk.refresh() }, onBack, row))
    if (making) PresentationForm(person, null, { making = false }) { desk.refresh(); onOpen(it) }
}

data class PresentationsState(val all: List<Presentation>?, val problem: String?, val links: List<PresentationLink>?, val linksProblem: String?, val canChange: Boolean?, val part: Int, val now: Instant)
class PresentationsActions(val onPart: (Int) -> Unit = {}, val onNew: () -> Unit = {}, val onOpen: (Presentation) -> Unit = {}, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {}, val link: LinkActions = LinkActions())
class LinkActions(val onCopy: (PresentationLink) -> Unit = {}, val onShare: (PresentationLink) -> Unit = {}, val onEdit: (PresentationLink) -> Unit = {}, val onClose: (PresentationLink) -> Unit = {})

/** The same for the list of all links and for those of one presentation. */
@Composable
internal fun rememberLinkActions(person: SignedIn, api: Presentations, onChanged: () -> Unit): LinkActions {
    val context = LocalContext.current
    val copy = rememberCopier(person)
    val doing = rememberDoing(person)
    var editing by remember { mutableStateOf<PresentationLink?>(null) }
    var closing by remember { mutableStateOf<PresentationLink?>(null) }
    editing?.let { link -> PresentationLinkForm(person, link.presentationId, PresentationLinkDraft(link), { editing = null }) { onChanged() } }
    closing?.let { link ->
        Question("Close this link?", { Text("Whoever has it can no longer open the presentation.", color = Viola.quiet) }, "Close the link", isDanger = true, onNo = { closing = null }) { closing = null; doing("The link is closed.") { api.close(link.presentationId, link.id); onChanged() } }
    }
    return LinkActions({ copy(it.url) }, { shareWords(context, it.url) }, { editing = it }, { closing = it })
}

/** Stands where changes would be, until the server lets the app make them. */
@Composable
internal fun ChangesLater() = Panel(Wide, padding = PaddingValues(14.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Sparkles, null, Modifier.size(20.dp), Viola.cream)
        Column { Text("Changes are not ready yet", style = MaterialTheme.typography.titleSmall); Text("You can look, show and share. Making and changing comes by itself after the workspace server's next update.", style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
    }
}

@Composable
fun PresentationsContent(state: PresentationsState, actions: PresentationsActions) {
    var words by rememberSaveable { mutableStateOf("") }
    fun String.fits() = contains(words.trim(), ignoreCase = true)
    ListPage("Branding", actions.onBack, { if (state.canChange == true) RoundButton(Icons.Plus, "New presentation", size = 44.dp, onClick = actions.onNew) }) {
        item("parts") { Box(Wide) { Chips(listOf(0 to "Presentations", 1 to "Shared links"), state.part, actions.onPart) } }
        val isLibrary = state.part == 0
        val problem = if (isLibrary) state.problem else state.linksProblem
        if ((if (isLibrary) state.all else state.links) == null) { item { Loaded(null as Unit?, problem, if (isLibrary) "The presentations" else "The links", actions.onRetry) {} }; return@ListPage }
        if (problem != null) item("old") { OldNews(problem) }
        if (state.canChange == false) item("later") { ChangesLater() }
        if (isLibrary) {
            val all = state.all.orEmpty()
            item("numbers") {
                // Three beside each other, or one under the other when the text is large.
                val isLarge = LocalDensity.current.fontScale > 1.3f
                FlowRow(Wide, Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp), maxItemsInEachRow = if (isLarge) 1 else 3) {
                    for ((name, number) in listOf("Presentations" to all.size, "Open links" to all.sumOf { it.openLinks }, "Times opened" to all.sumOf { it.views })) Panel(Modifier.weight(1f), padding = PaddingValues(12.dp)) {
                        Text("%,d".format(java.util.Locale.ENGLISH, number), style = MaterialTheme.typography.headlineSmall, color = Viola.cream)
                        Text(name, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    }
                }
            }
            if (all.isNotEmpty()) item("search") { Box(Wide) { SearchField(words, "Presentation or client") { words = it } } }
            val shown = all.withIndex().filter { it.value.title.fits() || it.value.client.fits() }
            if (shown.isEmpty()) item { Quiet(Icons.Presentation, if (all.isEmpty()) "No presentations yet" else "Nothing found", if (all.isEmpty() && state.canChange == true) "Start one, then add your PDFs and pictures." else null) }
            items(shown, key = { it.value.id }) { (place, one) -> PresentationCard(one, place + 1) { actions.onOpen(one) } }
        } else {
            val all = state.links.orEmpty()
            if (all.isNotEmpty()) item("search") { Box(Wide) { SearchField(words, "Link or presentation") { words = it } } }
            val shown = all.filter { it.label.fits() || it.presentation.fits() }
            if (shown.isEmpty()) item { Quiet(Icons.Link, if (all.isEmpty()) "No links yet" else "Nothing found", if (all.isEmpty()) "Open a presentation to make a link for its client." else null) }
            items(shown, key = { "link ${it.id}" }) { LinkCard(it, state.now, state.canChange == true, actions.link, showsPresentation = true) }
        }
    }
}

private val covers = listOf(Color(0xFFE6EADF), Color(0xFFE9E6DD), Color(0xFFE0E6E9), Color(0xFFE5E0E9))
private val onCover = Color(0xFF23261F)

@Composable
private fun PresentationCard(one: Presentation, number: Int, onClick: () -> Unit) = Panel(Wide, onClick = onClick, padding = PaddingValues(0.dp)) {
    Column(Modifier.fillMaxWidth().heightIn(min = 140.dp).background(covers[(number - 1) % covers.size]).padding(18.dp), Arrangement.SpaceBetween) {
        Text("VIOLA / PRESENTATION ${"$number".padStart(2, '0')}", style = MaterialTheme.typography.labelSmall, color = onCover.copy(alpha = .7f))
        Paragraph(one.title, Modifier.padding(top = 30.dp), style = MaterialTheme.typography.headlineSmall, color = onCover, maxLines = 3)
    }
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Words(one.client.ifBlank { "Studio project" }, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Number(Icons.File, one.files, "files"); Number(Icons.Link, one.openLinks, "open links"); Number(Icons.Eye, one.views, "times opened") }
    }
}

@Composable
private fun Number(icon: ImageVector, number: Int, words: String) = Row(Modifier.clearAndSetSemantics { contentDescription = "$number $words" }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(16.dp), Viola.quiet); Text("$number", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
}

@Composable
internal fun LinkCard(link: PresentationLink, now: Instant, canChange: Boolean, actions: LinkActions, showsPresentation: Boolean = false) = Panel(Wide, padding = PaddingValues(14.dp)) {
    val state = link.state(now)
    val isOpen = state == PresentationLink.State.Open
    Row(verticalAlignment = Alignment.CenterVertically) { Words(link.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Tag(state.title, if (isOpen) Viola.done else Viola.quiet) }
    if (showsPresentation && link.presentation.isNotBlank()) Words(link.presentation, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    val ends = link.ends?.let { "${if (state == PresentationLink.State.Ended) "Ended" else "Until"} ${Clock.local(it).format(Clock.day)}, ${Clock.local(it).format(Clock.time)}" }
    Text(listOfNotNull(if (link.isPublic) "Anyone with the address" else "Needs its private key", if (link.canDownload) "Downloads" else null, "Opened ${many(link.views, "time")}", ends).joinToString(" · "), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    if (isOpen || canChange && state == PresentationLink.State.Ended) FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        if (isOpen) { SmallButton("Copy", Icons.Copy) { actions.onCopy(link) }; SmallButton("Share", Icons.Share) { actions.onShare(link) } }
        if (canChange) { SmallButton(if (isOpen) "Edit" else "Open it again", if (isOpen) Icons.Pencil else Icons.Calendar) { actions.onEdit(link) }; SmallButton("Close", Icons.Lock, Viola.late) { actions.onClose(link) } }
    }
}

/** The title, client and notes of a presentation, new or not. */
@Composable
internal fun PresentationForm(person: SignedIn, start: Presentation?, onClose: () -> Unit, onSaved: (String) -> Unit) {
    var draft by remember { mutableStateOf(start ?: Presentation()) }
    val api = person.workspace.presentations
    FormSheet(if (start == null) "New presentation" else "Details", if (start == null) "Create" else "Save changes", { if (draft.title.isBlank()) "Give the presentation a title." else null }, person, if (start == null) "The presentation is ready." else "The presentation is saved.", {
        if (start == null) onSaved(api.create(draft.title, draft.client, draft.notes)) else { api.update(start.id, draft.title, draft.client, draft.notes); onSaved(start.id) }
    }, onClose) { PresentationFields(draft) { draft = it } }
}

@Composable
fun ColumnScope.PresentationFields(draft: Presentation, onChange: (Presentation) -> Unit) {
    Field("Title", draft.title, { onChange(draft.copy(title = it.take(160))) }, hint = "Cedar Cafe identity")
    Field("Client or project", draft.client, { onChange(draft.copy(client = it.take(160))) })
    Field("Notes", draft.notes, { onChange(draft.copy(notes = it.take(2000))) }, lines = 4)
    Hint("Only the studio sees the notes.")
}

@Composable
internal fun PresentationLinkForm(person: SignedIn, presentation: String, start: PresentationLinkDraft, onClose: () -> Unit, onSaved: () -> Unit) {
    var draft by remember { mutableStateOf(start) }
    val copy = rememberCopier(person)
    val isNew = start.id == null
    FormSheet(if (isNew) "New link" else "Edit link", if (isNew) "Create link" else "Save changes", { draft.problem(Instant.now()) }, person, if (isNew) "The link is ready and copied." else "The link is saved.", {
        val address = person.workspace.presentations.save(presentation, draft)
        if (isNew && address.isNotEmpty()) copy(address)
        onSaved()
    }, onClose) { PresentationLinkFields(draft) { draft = it } }
}

@Composable
fun ColumnScope.PresentationLinkFields(draft: PresentationLinkDraft, onChange: (PresentationLinkDraft) -> Unit) {
    Field("Name, only for the studio", draft.label, { onChange(draft.copy(label = it.take(160))) }, hint = "Cedar team, first review")
    Field("End of the address", draft.slug, { onChange(draft.copy(slug = it.lowercase().replace(' ', '-').take(80))) }, hint = "cedar-cafe", keyboard = KeyboardType.Uri)
    Group {
        SwitchRow("Anyone with the address can open it", draft.isPublic) { onChange(draft.copy(isPublic = it)) }
        SwitchRow("Clients can download the files", draft.canDownload) { onChange(draft.copy(canDownload = it)) }
        SwitchRow("Closes by itself", draft.ends != null) { on -> onChange(draft.copy(ends = if (on) LocalDate.now(WorkspaceZone).plusDays(14).atTime(18, 0) else null)) }
        draft.ends?.let { ends -> DayRow("Day", ends.toLocalDate()) { onChange(draft.copy(ends = it.atTime(ends.toLocalTime()))) }; TimeRow("Time", ends.toLocalTime()) { onChange(draft.copy(ends = ends.toLocalDate().atTime(it))) } }
    }
    Hint(if (draft.isPublic) "Without a key, whoever guesses or gets the address sees the presentation." else "The address holds a private key, so only people you send it to can open it.")
}
