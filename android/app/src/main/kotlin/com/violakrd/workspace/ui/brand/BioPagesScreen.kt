package com.violakrd.workspace.ui.brand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.assistant.shareWords
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.launch

/** Which small window is open over the pages. */
private sealed interface BioWindow {
    data object New : BioWindow
    data class Address(val slug: String) : BioWindow
    data class Code(val slug: String) : BioWindow
    data class Delete(val page: BioSummary) : BioWindow
}

class BioPagesActions(
    val onOpen: (String) -> Unit = {}, val onNew: () -> Unit = {}, val onCopy: (String) -> Unit = {}, val onShare: (String) -> Unit = {}, val onAddress: (BioSummary) -> Unit = {}, val onCode: (BioSummary) -> Unit = {},
    val onDelete: (BioSummary) -> Unit = {}, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {},
)

/** All Bio Link pages, for super admins and managers. */
@Composable
fun BioPagesScreen(person: SignedIn, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val desk = person.bio
    val door = desk.door
    val context = LocalContext.current
    val copy = rememberCopier(person)
    val doing = rememberDoing(person)
    val now by rememberNow(30_000)
    var window by remember { mutableStateOf<BioWindow?>(null) }
    LaunchedEffect(Unit) { desk.pages.refresh() }
    val pages = desk.pages.value
    CompositionLocalProvider(LocalBioMedia provides door::media, LocalBioLogo provides { door.logo(it).toString() }) {
        BioPagesContent(pages, desk.pages.error, now, { door.address(it.slug, it.address) }, BioPagesActions(
            onOpen, { window = BioWindow.New }, copy, { shareWords(context, it) }, { window = BioWindow.Address(it.slug) }, { window = BioWindow.Code(it.slug) }, { window = BioWindow.Delete(it) }, { desk.pages.refresh() }, onBack,
        ))
        when (val open = window) {
            null -> {}
            BioWindow.New -> {
                LaunchedEffect(Unit) { desk.clients.refresh() }
                NewBioPage(person, pages.orEmpty(), desk.clients.value, desk.clients.error, onDone = { window = null; desk.pages.refresh(); onOpen(it) }) { window = null }
            }
            is BioWindow.Address -> pages?.firstOrNull { it.slug == open.slug }?.let { page -> BioSheet("Address · ${page.title}", { window = null }) { BioAddressForm(person, page, { desk.pages.refresh() }) { window = null } } }
            is BioWindow.Code -> pages?.firstOrNull { it.slug == open.slug }?.let { page -> BioSheet("QR code · ${page.title}", { window = null }) { BioCode(person, page) } }
            is BioWindow.Delete -> Question(
                "Delete “${open.page.title}”?", { Text("The page stops working, and its links and statistics are removed. Printed QR codes lead nowhere then.", color = Viola.quiet) }, "Delete", isDanger = true, onNo = { window = null },
            ) { window = null; doing("The page is deleted.") { desk.close(open.page.slug); door.delete(open.page.slug); desk.pages.refresh() } }
        }
    }
}

@Composable
fun BioPagesContent(pages: List<BioSummary>?, problem: String?, now: Instant, address: (BioSummary) -> String, actions: BioPagesActions) {
    var search by rememberSaveable { mutableStateOf("") }
    ListPage("Bio Link", actions.onBack, { if (pages != null) RoundButton(Icons.Plus, "New page", size = 44.dp, onClick = actions.onNew) }) {
        if (pages == null) { item { Loaded(pages, problem, "The pages", actions.onRetry) {} }; return@ListPage }
        if (problem != null) item { com.violakrd.workspace.ui.home.OldNews(problem) }
        item {
            Panel(Wide) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Total("Pages", pages.size, Modifier.weight(1f)); Total("Visits", pages.sumOf { it.views }, Modifier.weight(1f)); Total("Link taps", pages.sumOf { it.clicks }, Modifier.weight(1f))
                }
                Text("Visits and taps of the last 30 days", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
        }
        if (pages.size > 6) item { SearchField(search, "Search pages") { search = it } }
        val shown = pages.filter { page -> search.isBlank() || listOf(page.title, page.slug, page.address?.name.orEmpty()).any { it.contains(search.trim(), ignoreCase = true) } }
        if (shown.isEmpty()) item { if (search.isBlank()) Quiet(Icons.Link, "No pages yet", "Make the first page with the plus above.") else Quiet(Icons.Search, "Nothing found", "No page has this name or address.") }
        items(shown, key = { it.slug }) { page -> PageCard(page, now, address(page), actions) }
    }
}

@Composable
private fun Total(title: String, count: Int, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(2.dp)) {
    Text(String.format(Locale.ENGLISH, "%,d", count), style = MaterialTheme.typography.headlineSmall)
    Text(title, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
}

@Composable
private fun PageCard(page: BioSummary, now: Instant, address: String, actions: BioPagesActions) = Panel(Wide, onClick = { actions.onOpen(page.slug) }) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
        PageSketch(page)
        Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Words(page.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                if (page.isAgency) Tag("Agency", Viola.cream)
            }
            Text(address.removePrefix("https://"), style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
            page.address?.takeIf { !it.ready }?.let { Text("${it.host} is not switched on yet", style = MaterialTheme.typography.bodySmall, color = Viola.cream) }
            Text(listOfNotNull(many(page.views, "visit"), many(page.clicks, "tap"), many(page.links, "link")).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Viola.text)
            page.edited?.let { Text("Edited ${Clock.distance(now, it)}", style = MaterialTheme.typography.bodySmall, color = Viola.faint) }
        }
    }
    FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        SmallButton("Copy", Icons.Copy) { actions.onCopy(address) }
        SmallButton("Share", Icons.Share) { actions.onShare(address) }
        SmallButton("Address", Icons.Globe) { actions.onAddress(page) }
        SmallButton("QR code", Icons.Grid) { actions.onCode(page) }
        if (!page.isAgency) SmallButton("Delete", Icons.Trash, Viola.late) { actions.onDelete(page) }
    }
}

/** A small drawing of the page in its own colours. */
@Composable
private fun PageSketch(page: BioSummary) {
    val look = page.look
    val text = bioColor(look.text)
    Box(Modifier.size(86.dp, 118.dp).clip(RoundedCornerShape(16.dp)).background(bioColor(look.page)).padding(start = 9.dp, end = 9.dp, top = 9.dp).clearAndSetSemantics {}, Alignment.TopCenter) {
        val card = RoundedCornerShape(topStart = (look.radius / 3).coerceIn(0, 16).dp, topEnd = (look.radius / 3).coerceIn(0, 16).dp)
        Column(Modifier.fillMaxSize().clip(card).background(bioColor(look.panel)).padding(7.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(26.dp).clip(photoShape(look.photo)).background(if (page.avatar.isEmpty()) text.copy(alpha = .16f) else androidx.compose.ui.graphics.Color.Transparent), Alignment.Center) {
                val media = LocalBioMedia.current(page.avatar)
                if (page.avatar.isEmpty()) Text(page.title.trim().take(1).uppercase(), color = text, style = MaterialTheme.typography.labelMedium)
                else coil3.compose.AsyncImage(media, null, Modifier.fillMaxSize(), contentScale = if (look.fit == "contain") androidx.compose.ui.layout.ContentScale.Fit else androidx.compose.ui.layout.ContentScale.Crop)
            }
            Box(Modifier.size(34.dp, 4.dp).background(text.copy(alpha = .8f), CircleShape))
            for (link in look.links.take(3)) Box(Modifier.fillMaxWidth().height(13.dp).background(bioColor(look.button), CircleShape), Alignment.Center) { Box(Modifier.size((10 + link.length * 2).coerceAtMost(34).dp, 3.dp).background(text.copy(alpha = .6f), CircleShape)) }
        }
    }
}

/** A window over the whole screen with a name, a way out and its fields. */
@Composable
internal fun BioSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { BioSheetBody(title, onClose, content) }

@Composable
fun BioSheetBody(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().background(Viola.night).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        RoundButton(Icons.Close, "Close", size = 44.dp, onClick = onClose)
        Words(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 2)
    }
    Column(Wide.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(16.dp), content = content)
}

/** A new page, empty or for a client with the client's colours and logo. */
@Composable
private fun NewBioPage(person: SignedIn, pages: List<BioSummary>, clients: List<BioClient>?, problem: String?, onDone: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf("") }
    var slug by rememberSaveable { mutableStateOf<String?>(null) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var withLogo by rememberSaveable { mutableStateOf(true) }
    var step by remember { mutableStateOf<String?>(null) }
    var wrong by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val client = clients?.firstOrNull { it.id == chosen }
    val place = slug ?: BioAddress.clean(title)
    BioSheet("New page", { if (step == null) onClose() }) {
        NewBioForm(NewBioState(clients, problem, pages, title, place, client, step, wrong), { title = it }, { slug = BioAddress.typed(it) }, { one -> chosen = one?.id; title = one?.name.orEmpty(); slug = null; withLogo = true; wrong = null }) {
            wrong = null
            step = "Creating…"
            scope.launch {
                try {
                    val made = person.bio.create(context, title.trim(), BioAddress.clean(place), client, withLogo) { step = it }
                    step = null
                    onDone(made)
                } catch (error: WorkspaceError) {
                    // A logo that cannot be read must not stop the page: the next try goes without it.
                    val wasLogo = step == "Preparing the logo…"
                    if (wasLogo) withLogo = false
                    wrong = error.message.orEmpty() + if (wasLogo) " Press Create again to make the page without the logo." else ""
                    step = null
                    if (error is WorkspaceError.SignedOut) person.attempt { throw error }
                }
            }
        }
    }
}

data class NewBioState(val clients: List<BioClient>?, val clientsProblem: String?, val pages: List<BioSummary>, val title: String, val slug: String, val client: BioClient?, val step: String? = null, val problem: String? = null)

@Composable
fun ColumnScope.NewBioForm(state: NewBioState, onTitle: (String) -> Unit, onSlug: (String) -> Unit, onClient: (BioClient?) -> Unit, onCreate: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    Wrong(state.problem)
    Group("Page") {
        Field("Name", state.title, { onTitle(it.take(120)) }, Pad, hint = "The name of the client or the page")
        Field("Page address", state.slug, { onSlug(it.take(40)) }, Pad, hint = "cedar-cafe", keyboard = KeyboardType.Uri, next = androidx.compose.ui.text.input.ImeAction.Done)
        Hint("Letters, numbers and dashes. The page gets this place in the workspace, and a short address can be added later.")
    }
    MainButton(state.step ?: "Create page", Modifier.fillMaxWidth(), enabled = state.title.isNotBlank() && BioAddress.clean(state.slug).isNotEmpty(), busy = state.step != null, icon = Icons.Plus, onClick = onCreate)
    Group("Start from a client") {
        Hint("The page gets the client's name, colours and logo. Everything can be changed afterwards.", Modifier.padding(top = 6.dp))
        val clients = state.clients
        if (clients == null) { if (state.clientsProblem == null) Waiting() else Wrong(state.clientsProblem) }
        else {
            if (clients.size > 6) Box(Pad) { SearchField(search, "Search clients") { search = it } }
            FormRow("No client", onClick = { onClient(null) }) { if (state.client == null) Icon(Icons.Check, "Chosen", Modifier.size(20.dp), Viola.cream) }
            for (one in clients.filter { BioClient.plain(it.name).contains(BioClient.plain(search)) }) ClientRow(one, one.id == state.client?.id, if (state.pages.any { page -> !page.isAgency && one.owns(page.title, page.clientId) }) "Has a page" else null) { onClient(one) }
        }
    }
}

@Composable
internal fun ClientRow(client: BioClient, isChosen: Boolean, words: String?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).selectable(isChosen, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val person = LocalBioLogo.current
    val logo = remember(client) { client.logo?.takeIf { it.isNotEmpty() }?.let { person(client) } }
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(client.colors?.main?.let { bioColor(it, Viola.inset) } ?: Viola.inset).border(1.dp, Viola.line, RoundedCornerShape(12.dp)), Alignment.Center) {
        if (logo == null) Text(initials(client.name), style = MaterialTheme.typography.labelLarge) else coil3.compose.AsyncImage(logo, null, Modifier.fillMaxSize().padding(6.dp))
    }
    Words(client.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2)
    if (words != null) Tag(words)
    if (isChosen) Icon(Icons.Check, null, Modifier.size(20.dp), Viola.cream)
}

/** The address of a client's logo. */
val LocalBioLogo = staticCompositionLocalOf<(BioClient) -> String?> { { null } }

/** Both addresses of a page. */
@Composable
private fun ColumnScope.BioAddressForm(person: SignedIn, page: BioSummary, onChanged: () -> Unit, onClose: () -> Unit) {
    val doing = rememberDoing(person)
    val copy = rememberCopier(person)
    val door = person.bio.door
    var own by remember { mutableStateOf(page.address) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun send(work: suspend () -> Unit) = doing(null) {
        problem = null
        try { work() } catch (error: WorkspaceError) { if (error is WorkspaceError.SignedOut) throw error; problem = error.message }
    }
    BioAddressContent(page, own, door.address(BioSummary.AGENCY, own = null), problem, doing.isBusy, copy, { name -> send { own = door.address(page.slug, name); onChanged() } }) { to ->
        send { person.bio.close(page.slug); door.rename(page.slug, to); onChanged(); onClose() }
    }
}

@Composable
fun ColumnScope.BioAddressContent(page: BioSummary, own: BioAddress?, root: String, problem: String?, isBusy: Boolean, onCopy: (String) -> Unit, onOwn: (String?) -> Unit, onRename: (String) -> Unit) {
    var name by rememberSaveable(own?.name) { mutableStateOf(own?.name.orEmpty()) }
    var slug by rememberSaveable(page.slug) { mutableStateOf(page.slug) }
    Wrong(problem)
    Group("Short address") {
        Hint("Easy to remember, and best for QR codes and Instagram.", Modifier.padding(top = 6.dp))
        Field("Name before .${BioAddress.DOMAIN}", name, { name = BioAddress.typed(it).take(40) }, Pad, hint = if (page.isAgency) "links" else page.slug.substringBefore('-'), keyboard = KeyboardType.Uri)
        if (own != null) Row(Pad.padding(horizontal = 8.dp), Arrangement.spacedBy(10.dp)) {
            Box(Modifier.padding(top = 6.dp).size(8.dp).background(if (own.ready) Viola.done else Viola.cream, CircleShape))
            Text(if (own.ready) "Works: ${own.host}" else "${own.host} is saved but not switched on yet. Add it in Hostinger: Subdomains of ${BioAddress.DOMAIN}, folder bio-sites. Up to an hour later, press Check again. Until then the page keeps its other address.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        }
        val wanted = BioAddress.clean(name)
        MainButton("Save", Pad.fillMaxWidth(), enabled = wanted.isNotEmpty() && wanted != own?.name, busy = isBusy) { onOwn(wanted) }
        if (own != null) FlowRow(Pad, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            SmallButton("Copy", Icons.Copy) { onCopy("https://${own.host}") }
            SmallButton("Check again", Icons.Refresh) { if (!isBusy) onOwn(null) }
            SmallButton("Remove", Icons.Trash, Viola.late) { if (!isBusy) onOwn("") }
        }
    }
    Group("Workspace address") {
        Hint(if (page.isAgency) "The agency page always has this address." else "Always works. If you change it, links and QR codes with the old one stop working.", Modifier.padding(top = 6.dp))
        Hint(root.removePrefix("https://") + if (page.isAgency) "" else "/${BioAddress.clean(slug)}")
        if (!page.isAgency) {
            Field("Place in the workspace", slug, { slug = BioAddress.typed(it).take(40) }, Pad, keyboard = KeyboardType.Uri)
            val wanted = BioAddress.clean(slug)
            MainButton("Change the address", Pad.fillMaxWidth(), enabled = wanted.isNotEmpty() && wanted != page.slug, busy = isBusy) { onRename(wanted) }
        }
        SmallRow { SmallButton("Copy", Icons.Copy) { onCopy(root + if (page.isAgency) "" else "/${page.slug}") } }
    }
}

@Composable internal fun SmallRow(content: @Composable RowScope.() -> Unit) = Row(Pad, Arrangement.spacedBy(8.dp), content = content)

/** The code of a page, ready to print. */
@Composable
private fun ColumnScope.BioCode(person: SignedIn, page: BioSummary) {
    val context = LocalContext.current
    val keep = rememberKeeper(person)
    val door = person.bio.door
    var logo by remember { mutableStateOf<LogoArt?>(null) }
    LaunchedEffect(page.avatar) { logo = door.media(page.avatar)?.let { address -> try { person.readLogo(context, address) } catch (_: WorkspaceError) { null } } }
    suspend fun save(name: String, bytes: suspend () -> ByteArray) {
        val saved = person.graph.downloads.keep(name, kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { bytes() })
        if (saved == null) person.tell("The code could not be saved.", isProblem = true) else person.tell("Saved to Downloads/Viola: $saved")
    }
    val name = "${BioAddress.clean(page.title).ifEmpty { "page" }}-qr"
    BioCodeContent(page, door.address(page.slug, page.address), logo, person.graph.fonts::typeface, { art -> keep { save("$name.png") { art.bitmap().file(false) } } }, { art -> keep { save("$name.svg") { art.svg().encodeToByteArray() } } })
}

@Composable
fun ColumnScope.BioCodeContent(page: BioSummary, address: String, logo: LogoArt?, face: (Boolean, Boolean) -> android.graphics.Typeface, onPicture: (QrArt) -> Unit, onSvg: (QrArt) -> Unit) {
    var isCard by rememberSaveable { mutableStateOf(true) }
    var shape by rememberSaveable { mutableStateOf(QrShape.Soft) }
    var withLogo by rememberSaveable { mutableStateOf(true) }
    // Another colour than black is only offered when a phone can still scan it.
    val own = page.look.text.takeIf { BioColors.isHex(it) && BioColors.contrast(it, "#ffffff") >= 5 }
    var isOwn by rememberSaveable { mutableStateOf(false) }
    val art = remember(page, address, logo, isCard, shape, withLogo, isOwn) {
        val card = page.look.panel.takeIf(BioColors::isHex) ?: "#ffffff"
        runCatching { QrArt(address, if (isOwn && own != null) own else INK, shape, logo.takeIf { withLogo }, if (isCard) QrCard(card, QrArt.textOn(card, page.look.text), page.title, address.removePrefix("https://")) else null, face) }.getOrNull()
    }
    if (art == null) { Quiet(Icons.Warning, "This address is too long for a code", "Give the page a short address first."); return }
    androidx.compose.foundation.Canvas(Modifier.widthIn(max = 340.dp).fillMaxWidth().align(Alignment.CenterHorizontally).aspectRatio(art.ratio).clip(RoundedCornerShape(20.dp)).semantics { contentDescription = "QR code to $address" }) {
        drawIntoCanvas { art.draw(it.nativeCanvas, size.width) }
    }
    Group("Look") {
        PickRow("Print as", listOf(true to "Card with name", false to "Code only"), isCard) { isCard = it }
        PickRow("Shape", QrShape.entries.map { it to it.label }, shape) { shape = it }
        if (own != null) PickRow("Colour", listOf(false to "Black", true to "Page colour"), isOwn) { isOwn = it }
        if (logo != null) SwitchRow("Logo in the middle", withLogo) { withLogo = it }
    }
    MainButton("Save as picture", Modifier.fillMaxWidth(), icon = Icons.Download) { onPicture(art) }
    QuietButton("Save as SVG for printing", Modifier.fillMaxWidth(), Icons.Download) { onSvg(art) }
    Hint("Leads to ${address.removePrefix("https://")}. If that address changes, printed codes stop working.")
}
