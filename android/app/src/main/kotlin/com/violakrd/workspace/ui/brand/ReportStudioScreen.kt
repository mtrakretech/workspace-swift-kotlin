package com.violakrd.workspace.ui.brand

import com.violakrd.workspace.ui.parts.isLargeText
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The builder of the Monthly Report, for super admins: clients with their posts, the report itself, and where the posts come from. */
@Composable
fun ReportStudioScreen(person: SignedIn, onBack: () -> Unit) {
    val desk = person.studio
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    val doing = rememberDoing(person)
    val keep = rememberKeeper(person)
    val now by rememberNow(30_000)
    var part by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<ReportClientDraft?>(null) }
    var deleting by remember { mutableStateOf<ReportClient?>(null) }
    var asks by remember { mutableStateOf<List<ReportClient>?>(null) }
    var settings by remember { mutableStateOf<SettingsDraft?>(null) }
    var file by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { address ->
        if (address != null) doing(null) { file = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(address)?.use { it.readBytes().decodeToString() } }.getOrNull() } ?: throw WorkspaceError.Server(422, "This file could not be read.") }
    }
    LaunchedEffect(Unit) { desk.refresh() }
    LaunchedEffect(part) { if (part == 2) desk.keys.refresh() }
    val book = desk.book.value
    val choice = desk.choice
    fun change(done: String?, work: suspend () -> ReportBook) = doing(done) { val new = work(); desk.book.change { new } }

    val state = StudioState(book, choice, desk.book.error, part, desk.step, desk.isStopping, desk.working, desk.log, desk.failed, desk.unsaved.size, desk.printing, desk.keys.value?.count, desk.keys.error, now, doing.isBusy)
    val pictures = remember(desk) { ReportPictures(person.graph.fonts::typeface, desk::picture, desk::picture) }
    CompositionLocalProvider(LocalReportLogo provides desk::logo, LocalReportPictures provides pictures) {
        StudioContent(state, StudioActions(
            onPart = { part = it }, onChoice = desk::choose, onOpen = { one -> choice?.let { desk.choose(it.copy(only = one.id)) }; part = 1 },
            onSync = { all -> if (all.size > 1) asks = all else desk.sync(all) }, onStop = desk::stop, onSaveAgain = desk::saveAgain, onGiveUp = desk::giveUp,
            onEdit = { editing = ReportClientDraft(it) }, onDelete = { deleting = it }, onLink = { client, isExcluded, link, isAdded -> change(null) { desk.reports.link(client.id, isExcluded, link, isAdded) } },
            onSettings = { book?.settings?.let { settings = SettingsDraft(it.agency, it.source, it.checked, it.zone) } }, onPrint = { desk.print(context) }, onPost = { runCatching { browser.openUri(it) } },
            onKeys = { keys, clear -> doing("The source keys are saved.") { desk.reports.saveKeys(keys); clear(); desk.keys.refresh() } },
            onCollectors = { limit, collectors -> change("The source settings are saved.") { desk.reports.saveCollectors(limit, collectors) } },
            onImport = { pick.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
            onExport = {
                val whole = book?.whole?.toString()
                if (whole != null) keep {
                    val saved = person.graph.downloads.keep("viola-report-workspace-${desk.today}.json", whole.toByteArray())
                    if (saved == null) person.tell("This file could not be saved.", isProblem = true) else person.tell("Saved to Downloads/Viola: $saved")
                }
            }, onRetry = desk::refresh, onBack = onBack,
        )) { paper, place ->
            val sheet = paper.sheets[place]
            LaunchedEffect(sheet) { desk.load(context, sheet) }
            DisposableEffect(sheet) { onDispose { desk.letGo(sheet) } }
        }
    }
    asks?.let { all -> Question("Fetch new posts for ${many(all.size, "client")}?", { Text("This can take some minutes and uses the credit of the source keys. You can stop it at any time.", color = Viola.quiet) }, "Fetch", onNo = { asks = null }) { asks = null; desk.sync(all) } }
    deleting?.let { one ->
        Question("Delete ${one.title}?", { Text("The client and its ${many(one.posts.size, "post")} leave the report for everybody. This cannot be undone.", color = Viola.quiet) }, "Delete", isDanger = true, onNo = { deleting = null }) {
            deleting = null
            change("The client is deleted.") { desk.reports.delete(one.id) }
        }
    }
    file?.let { text ->
        Question("Replace the whole report workspace?", { Text("All clients, posts and settings that are there now go away for everybody, and the file takes their place. Export a copy first if you are not sure.", color = Viola.quiet) }, "Replace", isDanger = true, onNo = { file = null }) {
            file = null
            change("The workspace is imported.") { desk.reports.replace(text) }
        }
    }
    editing?.let { start ->
        var draft by remember(start) { mutableStateOf(start) }
        FormSheet(if (start.old == null) "Add client" else "Edit client", "Save client", { ReportChanges.problem(draft.name, draft.links, draft.old?.calendarId?.isNotEmpty() == true) }, person, if (start.old == null) "The client is added." else "The client is saved.",
            { val new = desk.reports.saveClient(start.old?.id, draft.name, draft.links, draft.recovered, draft.excluded, start.old); desk.book.change { new } }, { editing = null }) { ClientFields(draft) { draft = it } }
    }
    settings?.let { start ->
        var draft by remember(start) { mutableStateOf(start) }
        FormSheet("Report settings", "Save settings", { if (runCatching { java.time.ZoneId.of(draft.zone.trim()) }.isFailure) "This time zone is not known. Example: Asia/Baghdad" else null }, person, "The report settings are saved.",
            { val new = desk.reports.saveSettings(draft.agency, draft.source, draft.checked, draft.zone); desk.book.change { new } }, { settings = null }) { SettingsFields(draft) { draft = it } }
    }
}

val LocalReportLogo = staticCompositionLocalOf<(ReportClient) -> String?> { { null } }

data class ReportClientDraft(val old: ReportClient?, val name: String = old?.name.orEmpty(), val links: Map<ReportNetwork, String> = old?.links.orEmpty(), val recovered: List<String> = old?.recovered.orEmpty(), val excluded: List<String> = old?.excluded.orEmpty())
data class SettingsDraft(val agency: String, val source: String, val checked: java.time.LocalDate?, val zone: String)

class StudioState(
    val book: ReportBook?, val choice: ReportChoice?, val problem: String? = null, val part: Int = 0, val step: String? = null, val isStopping: Boolean = false, val working: String? = null, val log: String? = null,
    val failed: Map<String, String> = emptyMap(), val unsaved: Int = 0, val printing: String? = null, val keys: Int? = null, val keysProblem: String? = null, val now: Instant = Instant.now(), val isBusy: Boolean = false,
)

class StudioActions(
    val onPart: (Int) -> Unit = {}, val onChoice: (ReportChoice) -> Unit = {}, val onOpen: (ReportClient) -> Unit = {}, val onSync: (List<ReportClient>) -> Unit = {}, val onStop: () -> Unit = {}, val onSaveAgain: () -> Unit = {}, val onGiveUp: () -> Unit = {},
    val onEdit: (ReportClient?) -> Unit = {}, val onDelete: (ReportClient) -> Unit = {}, val onLink: (ReportClient, Boolean, String, Boolean) -> Unit = { _, _, _, _ -> }, val onSettings: () -> Unit = {}, val onPrint: () -> Unit = {}, val onPost: (String) -> Unit = {},
    val onKeys: (List<String>, () -> Unit) -> Unit = { _, _ -> }, val onCollectors: (Int, Map<ReportNetwork, String>) -> Unit = { _, _ -> }, val onImport: () -> Unit = {}, val onExport: () -> Unit = {}, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {},
)

@Composable
fun StudioContent(state: StudioState, actions: StudioActions, onSheet: @Composable (MonthlyPaper, Int) -> Unit = { _, _ -> }) {
    val book = state.book
    val choice = state.choice
    val paper = rememberPaper(book, choice)
    key(state.part) {
        ListPage("Monthly Report", actions.onBack, { if (state.part == 1 && book != null) RoundButton(Icons.Settings, "Report settings", size = 44.dp, onClick = actions.onSettings) }) {
            item("parts") { Box(Wide) { Chips(listOf(0 to "Clients", 1 to "Report builder", 2 to "Sources"), state.part, actions.onPart) } }
            if (book == null || choice == null) { item { Loaded(book, state.problem, "The report workspace", actions.onRetry) {} }; return@ListPage }
            if (state.problem != null) item("old") { OldNews(state.problem) }
            if (book.calendar == null) item("calendar") { Column(Wide) { Hint("The calendar's clients could not be loaded. The clients of the last report are shown."); TextButton(actions.onRetry) { Text("Try again", color = Viola.cream) } } }
            if (state.step != null || state.unsaved > 0) item("sync") { SyncPanel(state, actions) }
            when (state.part) {
                0 -> clients(state, book, choice, actions)
                1 -> builder(state, book, choice, paper, actions, onSheet)
                else -> sources(state, book, choice, actions)
            }
        }
    }
}

@Composable
private fun rememberPaper(book: ReportBook?, choice: ReportChoice?): MonthlyPaper? {
    val desk = LocalReportPictures.current
    return remember(book, choice, desk) { if (book == null || choice == null) null else MonthlyPaper(book, choice, java.time.LocalDate.now(WorkspaceZone), desk.face, desk.logo, desk.post) }
}

/** What the sheets are drawn with. */
class ReportPictures(val face: (Boolean, Boolean) -> android.graphics.Typeface, val logo: (ReportClient) -> android.graphics.Bitmap?, val post: (ReportPost) -> android.graphics.Bitmap?)
val LocalReportPictures = staticCompositionLocalOf { ReportPictures({ _, isBold -> if (isBold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT }, { null }, { null }) }

@Composable
private fun SyncPanel(state: StudioState, actions: StudioActions) = Panel(Wide, padding = PaddingValues(14.dp)) {
    if (state.step != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(22.dp), Viola.cream, strokeWidth = 2.5.dp)
        Words(if (state.isStopping) "Stopping…" else state.step, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        if (!state.isStopping) SmallButton("Stop", Icons.Close, Viola.late, actions.onStop)
    } else {
        Text("New posts are not saved yet", style = MaterialTheme.typography.titleSmall)
        Text("They were fetched, and saving them failed. Saving again does not fetch them a second time.", Modifier.padding(top = 4.dp, bottom = 10.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SmallButton("Save again", Icons.Refresh, onClick = actions.onSaveAgain); SmallButton("Discard", Icons.Trash, Viola.late, actions.onGiveUp) }
    }
}

/** Which days and which networks. The same on both pages. */
@Composable
private fun PeriodPanel(choice: ReportChoice, today: java.time.LocalDate, onChoice: (ReportChoice) -> Unit) = Panel(Wide) {
    val period = choice.period
    val month = period.month?.takeIf { period == ReportPeriod.of(it) }
    var isFree by rememberSaveable { mutableStateOf(false) }
    val kind = if (period.isWeekly) 0 else if (isFree) 2 else if (month != null) 1 else if (period == ReportPeriod()) 3 else 2
    fun show(new: ReportPeriod) = onChoice(choice.copy(period = new))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Chips(listOf(0 to "Weekly", 1 to "Monthly", 2 to "Dates", 3 to "All dates"), kind) { picked ->
            isFree = picked == 2
            when (picked) { 0 -> show(ReportPeriod.weekOf(today)); 1 -> show(ReportPeriod.of(period.month ?: YearMonth.from(today))); 2 -> if (period == ReportPeriod()) show(ReportPeriod.of(YearMonth.from(today))) else show(period.copy(isWeekly = false)); else -> show(ReportPeriod()) }
        }
        when (kind) {
            0 -> {
                val from = period.from ?: today
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    RoundButton(Icons.Left, "Previous week", size = 44.dp) { show(ReportPeriod.weekOf(from.minusDays(7))) }
                    Text(period.range, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    RoundButton(Icons.Right, "Next week", size = 44.dp) { show(ReportPeriod.weekOf(from.plusDays(7))) }
                }
                Hint("Saturday to Friday, compared with the tasks planned in the calendar.")
            }
            1 -> {
                MonthRow(month ?: YearMonth.from(today)) { show(ReportPeriod.of(it)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SmallButton("This month", Icons.Calendar) { show(ReportPeriod.of(YearMonth.from(today))) }; SmallButton("Last month", Icons.Undo) { show(ReportPeriod.of(YearMonth.from(today).minusMonths(1))) } }
            }
            2 -> {
                DayRow("From", period.from ?: today) { day -> show(ReportPeriod(day, period.to?.let { maxOf(it, day) })) }
                DayRow("To", period.to ?: today) { day -> show(ReportPeriod(period.from?.let { minOf(it, day) }, day)) }
            }
            else -> Hint("Every post that was ever fetched.")
        }
        Many("Channels", ReportNetwork.entries.map { it.label }, choice.networks.map { it.label }) { picked -> if (picked.isNotEmpty()) onChoice(choice.copy(networks = ReportNetwork.entries.filter { it.label in picked }.toSet())) }
    }
}

// Clients

private fun LazyListScope.clients(state: StudioState, book: ReportBook, choice: ReportChoice, actions: StudioActions) {
    item("period") { PeriodPanel(choice, state.now.atZone(WorkspaceZone).toLocalDate(), actions.onChoice) }
    item("actions") {
        FlowRow(Wide, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            if (state.step == null) SmallButton("Fetch all selected", Icons.Refresh) { actions.onSync(choice.copy(only = null).clients(book)) }
            SmallButton("Add client", Icons.Plus) { actions.onEdit(null) }
        }
    }
    if (state.log != null && state.step == null) item("log") { Hint(state.log, Wide) }
    if (book.shown.isEmpty()) item { Quiet(Icons.Briefcase, "No clients yet", "Add a public Instagram, TikTok or Facebook link to begin.") }
    items(book.shown, key = { it.id }) { ClientCard(it, state, book, choice, actions) }
}

@Composable
private fun Counts(images: Int, reels: Int) {
    for ((name, count) in listOf("Images" to images, "Reels" to reels, "Total" to images + reels)) Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$count", style = MaterialTheme.typography.titleMedium, color = if (count == 0) Viola.faint else Viola.cream)
        Text(name, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
    }
}

@Composable
private fun ClientCard(client: ReportClient, state: StudioState, book: ReportBook, choice: ReportChoice, actions: StudioActions) = Panel(Wide, onClick = { actions.onOpen(client) }, padding = PaddingValues(14.dp)) {
    val posts = remember(book, client, choice) { client.posts(choice, book.zone) }
    val reels = posts.count { it.kind == PostKind.Reel }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Logo(LocalReportLogo.current(client), client.name, 44.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Words(client.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            Words(client.links.keys.joinToString(" · ") { it.label }.ifEmpty { "No profile links" }, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        if (!isLargeText) Counts(posts.size - reels, reels)
    }
    if (isLargeText) Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(24.dp)) { Counts(posts.size - reels, reels) }
    val problem = state.failed[client.id] ?: client.syncError
    val synced = client.lastSynced
    Text(
        if (state.working == client.id) "Syncing…" else if (problem.isNotEmpty()) "Sync error: $problem" else if (synced != null) "Updated ${Clock.distance(state.now, synced)}" else "Not synced",
        Modifier.padding(top = 10.dp, bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = if (problem.isNotEmpty() && state.working != client.id) Viola.late else Viola.quiet,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.step == null) SmallButton("Sync", Icons.Refresh) { actions.onSync(listOf(client)) }
        SmallButton("Edit", Icons.Pencil) { actions.onEdit(client) }
        // A client of the calendar would come back by itself.
        if (client.calendarId.isEmpty() && state.step == null) SmallButton("Delete", Icons.Trash, Viola.late) { actions.onDelete(client) }
    }
}

// The report

private fun LazyListScope.builder(state: StudioState, book: ReportBook, choice: ReportChoice, paper: MonthlyPaper?, actions: StudioActions, onSheet: @Composable (MonthlyPaper, Int) -> Unit) {
    val single = book.shown.firstOrNull { it.id == choice.only }
    item("period") { PeriodPanel(choice, state.now.atZone(WorkspaceZone).toLocalDate(), actions.onChoice) }
    item("who") {
        Panel(Wide) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chips(listOf(0 to "Multi-client", 1 to "Single client"), if (choice.only == null) 0 else 1) { actions.onChoice(choice.copy(only = if (it == 0) null else single?.id ?: book.shown.firstOrNull()?.id)) }
                val logos = LocalReportLogo.current
                val options = book.shown.mapIndexed { place, one -> Option(place, one.title, logos(one), isClient = true) }
                if (choice.only != null) ChoiceRow("Client", options, setOf(book.shown.indexOf(single))) { picked -> picked.firstOrNull()?.let { actions.onChoice(choice.copy(only = book.shown[it].id)) } }
                else {
                    val several = choice.several
                    val picked = book.shown.indices.filter { several == null || book.shown[it].id in several }.toSet()
                    ChoiceRow("Clients", options, picked, most = maxOf(2, options.size)) { new -> actions.onChoice(choice.copy(several = if (new.size == book.shown.size) null else new.map { book.shown[it].id }.toSet())) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SmallButton("All", Icons.CheckAll) { actions.onChoice(choice.copy(several = null)) }; SmallButton("Clear", Icons.Close) { actions.onChoice(choice.copy(several = emptySet())) } }
                }
            }
        }
    }
    item("make") {
        Column(Wide, Arrangement.spacedBy(8.dp)) {
            MainButton("Print or save as PDF", Modifier.fillMaxWidth(), enabled = choice.clients(book).isNotEmpty(), busy = state.printing != null, icon = Icons.Printer, onClick = actions.onPrint)
            if (state.printing != null) Hint(state.printing)
            if (state.step == null) QuietButton("Sync selected dates", Modifier.fillMaxWidth(), Icons.Refresh) { actions.onSync(choice.clients(book)) }
            if (state.log != null && state.step == null) Hint(state.log)
        }
    }
    if (single != null) {
        item("excluded") { LinksPanel("Excluded posts", "Leave posts out of this report and future totals.", single.excluded, state.isBusy, { if (PostLinks.key(it) == null) "Enter a valid post or reel link." else null }, { actions.onLink(single, true, it, true) }, { actions.onLink(single, true, it, false) }, actions.onPost) }
        item("recovered") { LinksPanel("Recovery links", "Fetch missing Instagram posts on the next sync.", single.recovered, state.isBusy, { if (!PostLinks.isInstagramPost(it)) "Enter a valid Instagram post, reel or TV link." else null }, { actions.onLink(single, false, it, true) }, { actions.onLink(single, false, it, false) }, actions.onPost) }
        item("posts") { PostsPanel(single.posts(choice, book.zone), book, actions.onPost) }
    }
    if (paper != null) {
        item("preview") { SectionTitle("Live preview", Wide, count = paper.sheets.size) }
        itemsIndexed(paper.sheets, key = { place, sheet -> "sheet-$place-${sheet.client?.id}" }) { place, sheet ->
            onSheet(paper, place)
            Canvas(Wide.aspectRatio(210f / 297f).clip(RoundedCornerShape(10.dp)).semantics { contentDescription = "Page ${place + 1}" + (sheet.client?.let { ", ${it.name}, ${many(sheet.posts.size, "post")}" }.orEmpty()) }) {
                drawIntoCanvas { paper.draw(it.nativeCanvas, place, size.width, size.height) }
            }
        }
    }
}

@Composable
private fun LinksPanel(title: String, words: String, links: List<String>, busy: Boolean, problem: (String) -> String?, onAdd: (String) -> Unit, onRemove: (String) -> Unit, onOpen: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<String?>(null) }
    Panel(Wide) { LinkList(title, words, links, text, wrong, { text = it; wrong = null }, { wrong = problem(text.trim()); if (wrong == null && !busy) { onAdd(text.trim()); text = "" } }, { if (!busy) onRemove(it) }, onOpen) }
}

@Composable
private fun LinkList(title: String, words: String, links: List<String>, text: String, wrong: String?, onText: (String) -> Unit, onAdd: () -> Unit, onRemove: (String) -> Unit, onOpen: ((String) -> Unit)?) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(words, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    for (link in links) Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ onOpen?.invoke(link) }, Modifier.weight(1f), enabled = onOpen != null, contentPadding = PaddingValues(4.dp)) { Text(link.substringAfter("://").removePrefix("www."), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = Viola.text, maxLines = 2) }
        RoundButton(Icons.Close, "Remove this link", size = 40.dp, tint = Viola.quiet) { onRemove(link) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        Field("Post link", text, onText, Modifier.weight(1f), hint = "https://www.instagram.com/p/…", problem = wrong, keyboard = KeyboardType.Uri, onDone = onAdd)
        RoundButton(Icons.Plus, "Add to ${title.lowercase()}", Modifier.padding(bottom = if (wrong == null) 4.dp else 28.dp), tint = if (text.isBlank()) Viola.faint else Viola.cream) { if (text.isNotBlank()) onAdd() }
    }
}

@Composable
private fun PostsPanel(posts: List<ReportPost>, book: ReportBook, onPost: (String) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Panel(Wide) {
        FormRow("Fetched posts", onClick = { isOpen = !isOpen }) { Counter(posts.size); Icon(if (isOpen) Icons.Up else Icons.Down, if (isOpen) "Close" else "Open", Modifier.size(18.dp), Viola.quiet) }
        if (isOpen && posts.isEmpty()) Hint("No fetched posts in this date range. Sync the selected dates.")
        if (isOpen) for (post in posts) FormRow(listOfNotNull(post.time?.atZone(book.zone)?.format(Clock.shortDay), post.type).joinToString(" · "), onClick = if (post.url.startsWith("http")) ({ onPost(post.url) }) else null) {
            Text(post.platform.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
            if (post.url.startsWith("http")) Icon(Icons.Outside, "Open post", Modifier.size(16.dp), Viola.quiet)
        }
    }
}

// Where the posts come from

private fun LazyListScope.sources(state: StudioState, book: ReportBook, choice: ReportChoice, actions: StudioActions) {
    item("keys") {
        var keys by remember { mutableStateOf("") }
        val list = keys.lines().map { it.trim() }.filter { it.isNotEmpty() }
        Panel(Wide) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Source keys", style = MaterialTheme.typography.titleMedium)
                Text(state.keys?.let { if (it == 0) "No keys configured." else "${many(it, "key")} configured. The server takes the next one when one is used up." } ?: state.keysProblem ?: "Checking…", style = MaterialTheme.typography.bodyMedium, color = if (state.keys == 0 || state.keys == null && state.keysProblem != null) Viola.late else Viola.quiet)
                Field("New source keys", keys, { keys = it }, hint = "One private key per line", lines = 3)
                Hint("New keys replace all keys that are there now. They are kept encrypted on the server and never on this phone.")
                QuietButton("Replace the keys", Modifier.fillMaxWidth(), Icons.Key) { if (list.isNotEmpty() && !state.isBusy) actions.onKeys(list) { keys = "" } }
            }
        }
    }
    item("collectors") {
        val saved = book.settings
        var limit by remember(saved) { mutableStateOf("${saved.limit}") }
        var collectors by remember(saved) { mutableStateOf(saved.collectors) }
        Panel(Wide) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Live source", style = MaterialTheme.typography.titleMedium)
                for (one in ReportNetwork.entries) Field("${one.label} source", collectors[one].orEmpty(), { collectors = collectors + (one to it) })
                Field("Posts per source", limit, { words -> limit = words.filter { it in '0'..'9' }.take(4) }, keyboard = KeyboardType.Number)
                MainButton("Save source settings", Modifier.fillMaxWidth(), enabled = limit.toIntOrNull() != null && (limit != "${saved.limit}" || collectors != saved.collectors), busy = state.isBusy) { actions.onCollectors(limit.toInt(), collectors) }
                if (state.step == null) QuietButton("Fetch latest data", Modifier.fillMaxWidth(), Icons.Refresh) { actions.onSync(choice.clients(book)) }
                if (state.log != null) Hint(state.log)
            }
        }
    }
    item("file") {
        Panel(Wide) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Import and export", style = MaterialTheme.typography.titleMedium)
                Text("The whole report workspace as one JSON file: clients, posts and settings.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { QuietButton("Export", Modifier.weight(1f), Icons.Download, onClick = actions.onExport); QuietButton("Import", Modifier.weight(1f), Icons.Upload, onClick = actions.onImport) }
            }
        }
    }
}

// Forms

@Composable
fun ColumnScope.ClientFields(draft: ReportClientDraft, onChange: (ReportClientDraft) -> Unit) {
    Field("Business name", draft.name, { onChange(draft.copy(name = it)) })
    val hints = mapOf(ReportNetwork.Instagram to "https://www.instagram.com/account/", ReportNetwork.TikTok to "https://www.tiktok.com/@account", ReportNetwork.Facebook to "https://www.facebook.com/page")
    for (one in ReportNetwork.entries) Field("${one.label} ${if (one == ReportNetwork.Facebook) "page" else "profile"} link", draft.links[one].orEmpty(), { onChange(draft.copy(links = draft.links + (one to it))) }, hint = hints.getValue(one), keyboard = KeyboardType.Uri)
    DraftLinks("Recovery links", "Only when Instagram leaves a public post out of the profile. They are fetched directly on every sync.", draft.recovered, { if (!PostLinks.isInstagramPost(it)) "Enter a valid Instagram post, reel or TV link." else null }) { onChange(draft.copy(recovered = it)) }
    DraftLinks("Excluded posts", "These posts stay out of the client's reports and totals.", draft.excluded, { if (PostLinks.key(it) == null) "Enter a valid post or reel link." else null }) { onChange(draft.copy(excluded = it)) }
}

@Composable
private fun DraftLinks(title: String, words: String, links: List<String>, problem: (String) -> String?, onChange: (List<String>) -> Unit) {
    var text by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<String?>(null) }
    Panel(Modifier.fillMaxWidth()) {
        LinkList(title, words, links, text, wrong, { text = it; wrong = null }, {
            val link = text.trim()
            wrong = problem(link)
            if (wrong == null) { if (links.none { PostLinks.key(it) == PostLinks.key(link) }) onChange(links + link); text = "" }
        }, { onChange(links - it) }, null)
    }
}

@Composable
fun ColumnScope.SettingsFields(draft: SettingsDraft, onChange: (SettingsDraft) -> Unit) {
    Hint("These values stand on the exported pages.")
    Field("Agency name", draft.agency, { onChange(draft.copy(agency = it)) })
    Field("Data source", draft.source, { onChange(draft.copy(source = it)) })
    Group { DayRow("Data checked", draft.checked ?: java.time.LocalDate.now(WorkspaceZone)) { onChange(draft.copy(checked = it)) } }
    Field("Time zone", draft.zone, { onChange(draft.copy(zone = it)) }, hint = "Asia/Baghdad")
}
