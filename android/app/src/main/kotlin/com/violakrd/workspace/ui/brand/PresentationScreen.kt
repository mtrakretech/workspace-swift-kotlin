package com.violakrd.workspace.ui.brand

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PresentationState(val page: PresentationPage?, val problem: String?, val canChange: Boolean?, val now: Instant, val sending: String? = null)
class PresentationActions(
    val onShow: () -> Unit = {}, val onDetails: () -> Unit = {}, val onNewLink: () -> Unit = {}, val onAdd: (Boolean) -> Unit = {}, val onOrder: (List<String>) -> Unit = {}, val onRemove: (PresentationFile) -> Unit = {}, val onSound: (String?) -> Unit = {},
    val onArchive: () -> Unit = {}, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {}, val link: LinkActions = LinkActions(), val picture: (PresentationFile, Boolean) -> Any? = { _, _ -> null },
)

/** One presentation: its files in their order, its music and its links. */
@Composable
fun PresentationScreen(person: SignedIn, id: String, onBack: () -> Unit) {
    val desk = person.presentations
    val api = desk.api
    val context = LocalContext.current
    val now by rememberNow(30_000)
    val page = remember(id) { Remote(person) { api.one(id) } }
    val doing = rememberDoing(person)
    var showing by rememberSaveable(id) { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    var asks by remember { mutableStateOf<Any?>(null) }
    var sending by remember { mutableStateOf<String?>(null) }
    fun changed() { page.refresh(); desk.refresh() }
    val links = rememberLinkActions(person, api, ::changed)
    LaunchedEffect(id) { page.refresh(); desk.gate.refresh() }

    /** One after the other, in the chosen order. */
    fun send(chosen: List<android.net.Uri>, types: List<String>) {
        if (chosen.isEmpty() || sending != null) return
        sending = "Preparing…"
        person.scope.launch {
            var done = 0
            for (address in chosen) {
                val file = withContext(Dispatchers.IO) { context.asItIs(address) }
                if (file == null) { person.tell("One file could not be read. Choose it again.", isProblem = true); break }
                if (file.type !in types || file.size > Presentations.most(file.type)) { person.tell("${file.name}: a PDF can be 150 MB, a picture 25 MB and a sound 20 MB.", isProblem = true); break }
                sending = if (chosen.size == 1) "Sending ${file.name}" else "Sending ${done + 1} of ${chosen.size}: ${file.name}"
                if (!person.attempt { api.add(id, file) }) break
                done++
            }
            sending = null
            if (done > 0) { if (done == chosen.size) person.tell(if (done == 1) "The file is added." else "$done files are added."); changed() }
        }
    }
    val pickPages = rememberLauncherForActivityResult(OpenMultipleDocuments()) { send(it, Presentations.pages) }
    val pickSound = rememberLauncherForActivityResult(OpenMultipleDocuments()) { send(it.take(1), Presentations.sounds) }

    PresentationContent(PresentationState(page.value, page.error, desk.gate.value, now, sending), PresentationActions(
        { showing = true }, { editing = true }, { linking = true }, { if (it) pickSound.launch(Presentations.sounds.toTypedArray()) else pickPages.launch(Presentations.pages.toTypedArray()) },
        { order ->
            // The new order shows at once. The server's own word follows.
            page.change { old -> old.copy(assets = order.mapNotNull { one -> old.assets.firstOrNull { it.id == one } } + old.sounds) }
            person.scope.launch { person.attempt { api.order(id, order) }; page.refresh() }
        },
        { asks = it }, { sound -> doing(if (sound == null) "No music any more." else "The music is chosen.") { api.sound(id, sound); page.refresh() } }, { asks = "archive" }, { changed() }, onBack, links, { file, isSmall -> api.file(file.id, isSmall).toString() },
    ))
    val whole = page.value
    if (showing && whole != null) PresentationShow(person, whole) { showing = false }
    if (editing && whole != null) PresentationForm(person, whole.presentation, { editing = false }) { changed() }
    if (linking && whole != null) PresentationLinkForm(person, id, PresentationLinkDraft(slug = PresentationLinkDraft.slug(whole.presentation.title)), { linking = false }, ::changed)
    when (val one = asks) {
        is PresentationFile -> Question("Remove ${one.name}?", { Text("Clients no longer see it.", color = Viola.quiet) }, "Remove", isDanger = true, onNo = { asks = null }) { asks = null; doing("The file is removed.") { api.remove(id, one.id); changed() } }
        "archive" -> Question("Archive this presentation?", { Text("It leaves the list, its links close, and clients can no longer open it.", color = Viola.quiet) }, "Archive", isDanger = true, onNo = { asks = null }) { asks = null; doing("The presentation is archived.") { api.archive(id); desk.refresh(); onBack() } }
    }
}

@Composable
fun PresentationContent(state: PresentationState, actions: PresentationActions) {
    val canChange = state.canChange == true
    ListPage(state.page?.presentation?.title ?: "Presentation", actions.onBack, { if (canChange && state.page != null) RoundButton(Icons.Pencil, "Details", size = 44.dp, onClick = actions.onDetails) }) {
        val page = state.page
        if (page == null) { item { Loaded(page, state.problem, "The presentation", actions.onRetry) {} }; return@ListPage }
        if (state.problem != null) item("old") { OldNews(state.problem) }
        val one = page.presentation
        item("head") {
            Column(Wide, Arrangement.spacedBy(12.dp)) {
                if (one.client.isNotBlank()) Paragraph(one.client, style = MaterialTheme.typography.titleMedium, color = Viola.cream)
                if (one.notes.isNotBlank()) Paragraph(one.notes, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (page.pages.isNotEmpty()) MainButton("Show", Modifier.weight(1f), icon = Icons.Play, onClick = actions.onShow)
                    if (canChange && page.pages.isNotEmpty()) QuietButton("New link", Modifier.weight(1f), Icons.Link, onClick = actions.onNewLink)
                }
            }
        }
        if (state.canChange == false) item("later") { ChangesLater() }
        val pages = page.pages
        item("files") { Box(Wide.padding(top = 8.dp)) { SectionTitle("Files and their order", count = pages.size) } }
        if (pages.isEmpty()) item("empty") { Text(if (canChange) "Add a PDF or pictures. Clients see them in the order you give them here." else "No files yet.", Wide, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }
        itemsIndexed(pages, key = { _, file -> file.id }) { place, file ->
            fun move(by: Int) = actions.onOrder(pages.map { it.id }.toMutableList().apply { add(place + by, removeAt(place)) })
            Panel(Wide.animateItem(), padding = PaddingValues(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilePicture(file, actions.picture)
                    Column(Modifier.weight(1f)) {
                        Words(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text("${if (file.isPdf) "PDF" else if (file.pageOf != null) "Page of a PDF" else "Picture"} · ${size(file.size)}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    }
                    if (canChange) {
                        if (place > 0) RoundButton(Icons.Down, "Move ${file.name} up", Modifier.rotate(180f), size = 40.dp) { move(-1) }
                        if (place < pages.lastIndex) RoundButton(Icons.Down, "Move ${file.name} down", size = 40.dp) { move(1) }
                        RoundButton(Icons.Trash, "Remove ${file.name}", size = 40.dp, tint = Viola.late) { actions.onRemove(file) }
                    }
                }
            }
        }
        if (state.sending != null) item("sending") { Column(Wide, Arrangement.spacedBy(8.dp)) { Words(state.sending, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, maxLines = 1); LinearProgressIndicator(Modifier.fillMaxWidth(), Viola.cream, Viola.line) } }
        else if (canChange) item("add") { Column(Wide, Arrangement.spacedBy(6.dp)) { QuietButton("Add PDFs or pictures", Modifier.fillMaxWidth(), Icons.Plus) { actions.onAdd(false) }; Hint("A PDF can be 150 MB, a picture 25 MB.") } }
        item("music") {
            Column(Wide.padding(top = 8.dp)) {
                Group("Music") {
                    if (canChange) {
                        if (page.sounds.isNotEmpty()) PickRow("Plays in the background", listOf<Pair<String?, String>>(null to "None") + page.sounds.map { it.id to it.name }, page.sound?.id, actions.onSound)
                        if (state.sending == null) SmallRow { SmallButton("Add a sound file", Icons.Music) { actions.onAdd(true) } }
                    } else FormRow("Plays in the background") { Words(page.sound?.name ?: "None", style = MaterialTheme.typography.bodyLarge, maxLines = 1) }
                }
            }
        }
        item("links") { Box(Wide.padding(top = 8.dp)) { SectionTitle("Client links", count = page.links.size) } }
        if (page.links.isEmpty()) item("no links") { Text("No links yet.", Wide, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }
        for (link in page.links) item("link ${link.id}") { LinkCard(link, state.now, canChange, actions.link) }
        if (canChange) item("archive") { TextButton(actions.onArchive) { Text("Archive the presentation", color = Viola.late) } }
    }
}

/** Most pictures have a small size. Where one is missing, the whole picture stands in. */
@Composable
private fun FilePicture(file: PresentationFile, picture: (PresentationFile, Boolean) -> Any?) = Box(Modifier.size(56.dp, 48.dp).clip(RoundedCornerShape(12.dp)).background(Viola.inset), Alignment.Center) {
    Icon(if (file.isPdf) Icons.Pdf else Icons.Picture, null, Modifier.size(20.dp), Viola.cream)
    var isSmall by remember(file.id) { mutableStateOf(true) }
    if (!file.isPdf) AsyncImage(picture(file, isSmall), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { isSmall = false })
}

private fun size(bytes: Long): String = if (bytes >= 1L shl 20) "%.1f MB".format(java.util.Locale.ENGLISH, bytes / 1048576.0) else "${(bytes + 1023) / 1024} KB"
