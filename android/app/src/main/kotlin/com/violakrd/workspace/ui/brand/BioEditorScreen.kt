package com.violakrd.workspace.ui.brand

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import java.time.Instant

enum class BioSection(val title: String) { Overview("Overview"), Profile("Profile"), Links("My links"), Insights("Insights"), Looks("Appearance"), Search("Browser & SEO") }

/** Everything the editor shows besides the page itself. */
data class BioState(
    val slug: String, val page: BioPage?, val error: String? = null, val isSaving: Boolean = false, val isChanged: Boolean = false, val problem: String? = null, val section: BioSection = BioSection.Overview, val address: String = "",
    val clients: List<BioClient>? = null, val clientsProblem: String? = null, val stats: BioStats? = null, val statsProblem: String? = null, val days: Int = 30, val message: BioMessage? = null, val isPhotoHard: Boolean = false, val uploading: String? = null, val shareCard: String = "",
) {
    val client: BioClient? get() { val now = page ?: return null; return clients?.firstOrNull { it.owns(now.title, now.clientId) } }
    val saying: String get() = when { problem != null -> problem; isSaving -> "Saving changes…"; isChanged -> "Unsaved changes"; else -> "All changes saved" }
}

class BioActions(
    val onChange: ((BioPage) -> BioPage) -> Unit = {}, val onSection: (BioSection) -> Unit = {}, val onSave: () -> Unit = {}, val onDays: (Int) -> Unit = {}, val onStats: () -> Unit = {}, val onMessage: () -> Unit = {},
    /** Sends a picture from the phone; the name says which place is busy meanwhile. */
    val onPicture: (String, (String) -> Unit) -> Unit = { _, _ -> }, val onLogo: (LogoUse, (String) -> Unit) -> Unit = { _, _ -> }, val onFont: () -> Unit = {}, val onFixPhoto: () -> Unit = {},
    val onCopy: (String) -> Unit = {}, val onShare: (String) -> Unit = {}, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {},
)

/** The editor of one page. Changes are saved a moment after they are made. */
@Composable
fun BioEditorScreen(person: SignedIn, slug: String, onBack: () -> Unit) {
    val desk = person.bio
    val door = desk.door
    val editor = remember(desk, slug) { desk.editor(slug) }
    val context = LocalContext.current
    val copy = rememberCopier(person)
    val doing = rememberDoing(person)
    val now by rememberNow(30_000)
    var section by rememberSaveable { mutableStateOf(BioSection.Overview) }
    var days by rememberSaveable { mutableIntStateOf(30) }
    val stats = remember(desk, slug, days) { Remote(person) { door.stats(slug, days) } }
    var message by remember { mutableStateOf<BioMessage?>(null) }
    var logoFor by remember { mutableStateOf<Pair<LogoUse, (String) -> Unit>?>(null) }
    var uploading by remember { mutableStateOf<String?>(null) }
    val pick = rememberBioFile(person) { uploading = it }

    LaunchedEffect(editor) { editor.refresh(); desk.pages.refresh() }
    LaunchedEffect(section) { if (section == BioSection.Insights || section == BioSection.Looks) desk.clients.refresh() }
    LaunchedEffect(section, stats) { if (section == BioSection.Insights) stats.refresh() }
    DisposableEffect(editor) { onDispose { editor.saveNow() } }
    val page = editor.page

    // A photo that is almost as light as the page can hardly be seen on it.
    var photo by remember { mutableStateOf<Pair<String, LogoArt>?>(null) }
    LaunchedEffect(page?.avatar, section) {
        val source = page?.avatar.orEmpty()
        if (section == BioSection.Looks && source.isNotEmpty() && photo?.first != source) door.media(source)?.let { address -> try { photo = source to person.readLogo(context, address) } catch (_: WorkspaceError) {} }
    }
    val art = photo?.takeIf { it.first == page?.avatar }?.second
    val isPhotoHard = page != null && art != null && page.shows("avatar") && art.isHardToSee(page.color("panel"))

    val fonts = remember { mutableStateMapOf<String, FontFamily>() }
    val wanted = page?.fonts.orEmpty().filter { it.isReady && it.format in listOf("ttf", "otf") }
    LaunchedEffect(wanted) { for (font in wanted) if (font.family !in fonts) door.media(font.src)?.let { address -> person.graph.fonts.ofPage(address)?.let { fonts[font.family] = it } } }

    val summary = desk.pages.value?.firstOrNull { it.slug == slug }
    val state = BioState(slug, page, editor.error, editor.isSaving, editor.isChanged, editor.problem, section, door.address(slug, page?.address ?: summary?.address), desk.clients.value, desk.clients.error, stats.value, stats.error, days, message, isPhotoHard, uploading, door.shareCard(slug, now.epochSecond / 3600))
    CompositionLocalProvider(LocalBioMedia provides door::media, LocalBioLogo provides { door.logo(it).toString() }, LocalBioFonts provides fonts) {
        BioEditorContent(state, now, BioActions(
            editor::change, { section = it }, editor::saveNow, { days = it }, { stats.refresh() },
            { if (message != null) message = null else doing(null) { message = door.message(slug) } },
            { place, done -> pick(place, false) { src, _, _ -> done(src) } }, { use, done -> logoFor = use to done },
            { pick("font", true) { src, format, name -> editor.change { it.withFonts(it.fonts + BioFont(java.util.UUID.randomUUID().toString(), name, src, format)) } } },
            {
                if (page != null && art != null) doing("The photo has the colour of the text now.") {
                    val source = page.avatar
                    val address = door.upload(BioDesk.fileName(page.title, false), art.draw(LogoUse.Photo, page.color("text"), "").file(false)).first
                    editor.change { if (it.avatar == source) it.pictured(address) else it }
                }
            },
            copy, { com.violakrd.workspace.ui.assistant.shareWords(context, it) }, { editor.refresh() }, onBack,
        ))
        logoFor?.let { (use, done) -> if (page != null) {
            LaunchedEffect(use) { desk.clients.refresh() }
            BioSheet(use.title, { logoFor = null }) { ClientLogoPick(person, use, page, desk.clients.value, desk.clients.error) { logoFor = null; done(it) } }
        } }
    }
}

@Composable
fun BioEditorContent(state: BioState, now: Instant, actions: BioActions) {
    var preview by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // A tablet has room for the page beside its form.
        val isWide = maxWidth >= 840.dp && state.page != null
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                ListPage(state.page?.title ?: "Bio Link", actions.onBack, { if (state.page != null && !isWide) RoundButton(Icons.Eye, "Preview", size = 44.dp) { preview = true } }) {
                    val page = state.page
                    if (page == null) { item { Loaded(page, state.error, "The page", actions.onRetry) {} }; return@ListPage }
                    if (state.error != null) item { OldNews(state.error) }
                    item(key = "saving") {
                        Row(Wide.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background(if (state.problem != null) Viola.late else if (state.isChanged || state.isSaving) Viola.cream else Viola.quiet, CircleShape))
                            Text(state.saying, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (state.problem != null) Viola.late else Viola.quiet)
                            if (state.isChanged && !state.isSaving && page.problem() == null) SmallButton("Save changes", Icons.Check, onClick = actions.onSave)
                        }
                    }
                    item(key = "sections") { Box(Wide) { Chips(BioSection.entries.map { it to it.title }, state.section, actions.onSection) } }
                    when (state.section) {
                        BioSection.Overview -> overview(state, page, actions)
                        BioSection.Profile -> profile(state, page, actions)
                        BioSection.Links -> links(state, page, actions)
                        BioSection.Insights -> insights(state, page, actions)
                        BioSection.Looks -> looks(state, page, actions)
                        BioSection.Search -> searching(state, page, actions)
                    }
                }
            }
            if (isWide) Column(Modifier.width(400.dp).fillMaxHeight().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(16.dp)) { BioPreview(state.page!!, now, Modifier.clip(RoundedCornerShape(28.dp))) }
        }
    }
    val page = state.page
    if (preview && page != null) BioSheet("Preview", { preview = false }) {
        BioPreview(page, now, Modifier.clip(RoundedCornerShape(28.dp)))
        QuietButton("Copy the page's address", Modifier.fillMaxWidth(), Icons.Copy) { actions.onCopy(state.address) }
        Hint("Drawn by the app from your changes. Visitors see them as soon as they are saved.")
    }
}

/** A switch with a line about what it does. */
@Composable
internal fun ToggleRow(title: String, words: String?, on: Boolean, onChange: (Boolean) -> Unit) = Column {
    SwitchRow(title, on, onChange)
    if (words != null) Hint(words, Modifier.padding(bottom = 6.dp))
}

private fun LazyListScope.part(key: String, content: @Composable ColumnScope.() -> Unit) = item(key = key) { Column(Wide, Arrangement.spacedBy(12.dp), content = content) }

private fun LazyListScope.overview(state: BioState, page: BioPage, actions: BioActions) = part("overview") {
    Panel(Modifier.fillMaxWidth()) {
        Text(state.address.removePrefix("https://"), style = MaterialTheme.typography.titleMedium)
        FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { SmallButton("Copy", Icons.Copy) { actions.onCopy(state.address) }; SmallButton("Share", Icons.Share) { actions.onShare(state.address) } }
    }
    Panel(Modifier.fillMaxWidth()) {
        val live = page.links.count { it.isLive }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for ((title, count) in listOf("Active links" to live, "Hidden links" to page.links.size - live)) Column(Modifier.weight(1f)) { Text("$count", style = MaterialTheme.typography.headlineSmall); Text(title, style = MaterialTheme.typography.bodySmall, color = Viola.quiet) } }
    }
    Group("Go on with") {
        for ((section, words) in listOf(BioSection.Profile to "Photo, name, hours", BioSection.Links to "Add and arrange", BioSection.Looks to "Colours and style", BioSection.Insights to "Visits and taps", BioSection.Search to "Tab, Google, sharing")) ButtonRow(section.title, words) { actions.onSection(section) }
    }
}

// Pictures

/** A picture of the page: what it is now, and the ways to another one. */
@Composable
internal fun PictureRows(title: String, words: String, value: String, place: String, state: BioState, use: LogoUse?, actions: BioActions, more: List<Pair<String, String>> = emptyList(), onChange: (String) -> Unit) {
    var isTyping by rememberSaveable(place) { mutableStateOf(false) }
    Group(title) {
        Row(Pad.padding(horizontal = 4.dp, vertical = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Viola.inset), Alignment.Center) {
                if (state.uploading == place) CircularProgressIndicator(Modifier.size(24.dp), Viola.cream, strokeWidth = 2.dp)
                else if (value.isEmpty()) Icon(Icons.Picture, null, Modifier.size(22.dp), Viola.faint)
                else coil3.compose.AsyncImage(LocalBioMedia.current(value), title, Modifier.fillMaxSize().padding(4.dp))
            }
            Text(if (state.uploading == place) "Uploading…" else words, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        FlowRow(Pad, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            SmallButton(if (value.isEmpty()) "Upload" else "Change", Icons.Upload) { if (state.uploading == null) actions.onPicture(place, onChange) }
            if (use != null) SmallButton("From clients", Icons.Briefcase) { actions.onLogo(use, onChange) }
            for ((label, source) in more) if (source.isNotEmpty() && source != value) SmallButton(label, Icons.Picture) { onChange(source) }
            SmallButton("Address", Icons.Link) { isTyping = !isTyping }
            if (value.isNotEmpty()) SmallButton("Remove", Icons.Trash, Viola.late) { onChange("") }
        }
        if (isTyping) Field("Address of the picture", value, { onChange(it.trim()) }, Pad, hint = "https://…", keyboard = androidx.compose.ui.text.input.KeyboardType.Uri)
    }
}

private const val CAT_MARK = "/brand-mark.svg"

// Profile

private class Part(val show: String, val label: String, val text: String? = null, val most: Int = 0, val isNamed: Boolean = false)
private val parts = listOf(
    Part("avatar", "Photo"), Part("title", "Name"), Part("bio", "Bio"), Part("shareButton", "Share button"), Part("links", "Links"), Part("brand", "Top-left corner", "brandName", 120, true), Part("brandTag", "Top tagline", "brandTag", 100),
    Part("kicker", "Welcome label", "kicker", 100), Part("linksHeading", "Heading over the links", "sectionTitle", 100), Part("linkCount", "Link counter", "linkCountSuffix", 32), Part("emptyLinks", "Message without links", "emptyLinks", 160),
    Part("footer", "Footer"), Part("footerRule", "Footer line"), Part("footerBrand", "Footer name", "footerBrand", 120, true), Part("madeBy", "Developed by Viola Agency"),
)

private fun LazyListScope.profile(state: BioState, page: BioPage, actions: BioActions) {
    val change = actions.onChange
    part("photo") { PictureRows("Profile photo", "Shown at the top of the page. Up to 10 MB.", page.avatar, "avatar", state, LogoUse.Photo, actions, listOf("Cat mark" to CAT_MARK)) { new -> change { it.pictured(new) } } }
    part("words") {
        Group("Name and words") {
            Field("Profile name", page.title, { new -> change { it.with("title", new.take(64)) } }, Pad, hint = "Your name or brand", problem = page.problem())
            Field("Short bio", page.description, { new -> change { it.with("description", new.take(180)) } }, Pad, hint = "What you do. Leave it empty to hide it.", lines = 3)
            Field("Bottom line", page.copy("bottomLine"), { new -> change { it.saying("bottomLine", new.take(160)) } }, Pad, hint = "Open daily 9:00 – 23:00", lines = 2)
            Hint("The bottom line stands at the end of the card. Phone numbers in it can be tapped to call.", Modifier.padding(bottom = 6.dp))
            PickRow("Page language", listOf("en" to "English", "ckb" to "Kurdish (Sorani)", "ar" to "Arabic"), page.language) { new -> change { it.with("language", new) } }
        }
    }
    part("tab") { TabIcon(state, page, actions); TabWords(page, actions, "Browser tab") }
    part("hours") { HoursRows(page, change) }
    part("parts") {
        Group("What shows on the page") {
            for (one in parts) {
                val isShown = page.shows(one.show)
                SwitchRow(one.label, isShown) { on -> change { it.showing(one.show, on) } }
                if (one.text != null && isShown) Field("${one.label}: words", page.copy(one.text), { new -> change { it.saying(one.text, new.take(one.most)) } }, Pad, hint = if (one.isNamed) page.title else "")
            }
            if (page.shows("footer")) Field("Footer message", page.copy("footerText"), { new -> change { it.saying("footerText", new.take(160)) } }, Pad)
        }
    }
}

@Composable
private fun TabIcon(state: BioState, page: BioPage, actions: BioActions) =
    PictureRows("Tab icon", "The small picture in the browser tab. Square pictures look best.", page.seo("favicon"), "favicon", state, LogoUse.Tab, actions, listOf("Use the photo" to page.avatar)) { new -> actions.onChange { it.searched("favicon", new) } }

@Composable
private fun TabWords(page: BioPage, actions: BioActions, title: String) {
    val change = actions.onChange
    Group(title) {
        val color = page.color("browserTheme").ifEmpty { BioLooks.TAB_COLOR }
        ColorRow("Tab colour", color, "The bar around the page on phones.") { new -> change { it.looking("browserTheme" to new) } }
        if (color != page.color("panel")) SmallRow { SmallButton("Match the page colour", Icons.Palette) { change { it.looking("browserTheme" to it.color("panel")) } } }
        Field("Tab and search title", page.seo("title"), { new -> change { it.searched("title", new.take(70)) } }, Pad, hint = page.title)
        Hint(if (page.seo("title").isEmpty()) "Empty now, so “${page.title}” is used." else "Shown in the tab, in Google and in shared links. Best under 60 characters.")
        Field("Search description", page.seo("description"), { new -> change { it.searched("description", new.take(160)) } }, Pad, hint = page.description, lines = 3)
        Hint("The text under the title in Google and in shared links.", Modifier.padding(bottom = 6.dp))
    }
}

// Links

private fun LazyListScope.links(state: BioState, page: BioPage, actions: BioActions) {
    val change = actions.onChange
    part("add") {
        var problem by remember { mutableStateOf<String?>(null) }
        fun add(title: String, kind: LinkKind) = if (page.links.size >= BioLink.MOST) problem = "A page can have up to ${BioLink.MOST} links." else change { it.linked(it.links + BioLink.new(title, kind)) }
        FlowRow(Modifier, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            SmallButton("Add link", Icons.Plus) { add(BioLink.NEW, LinkKind.Web) }
            SmallButton("Call", Icons.Phone) { add("Call us", LinkKind.Phone) }
            SmallButton("WhatsApp", Icons.Plus) { add("WhatsApp", LinkKind.WhatsApp) }
        }
        Wrong(problem)
        if (page.links.isNotEmpty()) Group { ToggleRow("Show the 3 dots on each link", "They open a window to copy or share that one link.", page.look("linkAction") == "menu") { on -> change { it.looking("linkAction" to if (on) "menu" else "none") } } }
        else Quiet(Icons.Link, "No links yet", "Add the first link above.")
    }
    page.links.forEachIndexed { place, link -> item(key = "link-${link.id}") { Box(Wide.animateItem()) { LinkCard(state, page, link, place, actions) } } }
}

@Composable
private fun LinkCard(state: BioState, page: BioPage, link: BioLink, place: Int, actions: BioActions) {
    // A new link is there to be filled in.
    var isOpen by rememberSaveable { mutableStateOf(link.title == BioLink.NEW || link.value.isEmpty()) }
    var asks by rememberSaveable { mutableStateOf(false) }
    val key = "icon-${link.id}"
    fun edit(what: (BioLink) -> BioLink) = actions.onChange { now -> now.linked(now.links.map { if (it.id == link.id) what(it) else it }) }
    fun move(by: Int) = actions.onChange { now ->
        val from = now.links.indexOfFirst { it.id == link.id }
        val to = from + by
        if (from < 0 || to !in now.links.indices) now else now.linked(now.links.toMutableList().apply { add(to, removeAt(from)) })
    }
    Panel(Modifier.fillMaxWidth(), onClick = { isOpen = !isOpen }) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Viola.inset), Alignment.Center) { LinkIcon(link.icon, Viola.cream, Modifier.size(24.dp)) }
            Column(Modifier.weight(1f)) {
                com.violakrd.workspace.ui.theme.Words(link.title.ifEmpty { "No title" }, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                Text(if (link.address.isEmpty()) "Needs ${if (link.kind == LinkKind.Web) "a link" else "a value"} before it shows" else if (!link.isShown) "Hidden" else link.value, style = MaterialTheme.typography.bodySmall, color = if (link.address.isEmpty()) Viola.cream else Viola.quiet, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Icon(Icons.Down, if (isOpen) "Close" else "Edit", Modifier.size(20.dp).rotate(if (isOpen) 180f else 0f), Viola.quiet)
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (place > 0) RoundButton(Icons.Down, "Move ${link.title} up", Modifier.rotate(180f), size = 44.dp) { move(-1) }
            if (place < page.links.lastIndex) RoundButton(Icons.Down, "Move ${link.title} down", size = 44.dp) { move(1) }
            RoundButton(Icons.Trash, "Delete ${link.title}", size = 44.dp, tint = Viola.late) { asks = true }
            Spacer(Modifier.weight(1f))
            Switch(link.isShown, { on -> edit { it.shown(on) } }, Modifier.semantics { contentDescription = "Show ${link.title} on the page" }, colors = SwitchDefaults.colors(checkedTrackColor = Viola.cream, checkedThumbColor = Viola.onCream))
        }
        if (isOpen) Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            Field("Link title", link.title, { new -> edit { it.titled(new) } })
            PickRow("Kind", LinkKind.entries.map { it to it.label }, link.kind) { new -> if (new != link.kind) edit { it.of(new) } }
            Field(link.kind.valueLabel, link.value, { new -> edit { it.leading(new) } }, hint = link.kind.example, keyboard = when (link.kind) { LinkKind.Phone, LinkKind.WhatsApp, LinkKind.Sms -> androidx.compose.ui.text.input.KeyboardType.Phone; LinkKind.Email -> androidx.compose.ui.text.input.KeyboardType.Email; LinkKind.Web -> androidx.compose.ui.text.input.KeyboardType.Uri; else -> androidx.compose.ui.text.input.KeyboardType.Text })
            Hint(if (link.address.isEmpty()) link.kind.hint else link.kind.says(link.value))
            Field("Short description", link.subtitle, { new -> edit { it.described(new) } }, hint = "A second line, or nothing")
            PickRow("Show as", listOf(false to "Button in the list", true to "Small icon under the name"), link.isSmall) { new -> edit { it.small(new) } }
            Text("Icon", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyLarge, color = Viola.quiet)
            FlowRow(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(4.dp), Arrangement.spacedBy(4.dp)) {
                for (name in BioLink.icons) Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(if (link.icon == name) Viola.cream else Viola.inset).selectable(link.icon == name, role = Role.RadioButton) { edit { it.drawn(name) } }.semantics { contentDescription = name }, Alignment.Center) { LinkIcon(name, if (link.icon == name) Viola.onCream else Viola.text, Modifier.size(24.dp)) }
            }
            FlowRow(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                SmallButton(if (state.uploading == key) "Uploading…" else "Upload icon", Icons.Upload) { if (state.uploading == null) actions.onPicture(key) { new -> edit { it.drawn(new) } } }
                SmallButton("From clients", Icons.Briefcase) { actions.onLogo(LogoUse.Icon) { new -> edit { it.drawn(new) } } }
            }
            Field("Address of an own icon", if (link.icon in BioLink.icons) "" else link.icon, { new -> edit { it.drawn(new.trim()) } }, hint = "https://…", keyboard = androidx.compose.ui.text.input.KeyboardType.Uri)
        }
    }
    if (asks) Question("Delete “${link.title}”?", { Text("The link goes away from the page. Its counted taps no longer show.", color = Viola.quiet) }, "Delete", isDanger = true, onNo = { asks = false }) { asks = false; actions.onChange { now -> now.linked(now.links.filter { it.id != link.id }) } }
}

// Insights

private fun LazyListScope.insights(state: BioState, page: BioPage, actions: BioActions) {
    part("numbers") {
        Chips(listOf(7 to "7 days", 30 to "30 days", 90 to "90 days"), state.days, actions.onDays)
        val stats = state.stats
        Loaded(stats, state.statsProblem, "The numbers", actions.onStats) { now ->
            Panel(Modifier.fillMaxWidth()) {
                val counts = listOf("Page views" to now.totals.views, "Link taps" to now.totals.clicks) + if (page.shows("contactStats")) listOf("Call taps" to now.contacts.calls, "WhatsApp taps" to now.contacts.whatsapp) else emptyList()
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { for (pair in counts.chunked(2)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for ((title, count) in pair) Column(Modifier.weight(1f)) { Text(number(count), style = MaterialTheme.typography.headlineSmall); Text(title, style = MaterialTheme.typography.bodySmall, color = Viola.quiet) } } }
                Text("Last ${state.days} days", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = Viola.faint)
            }
        }
        Group { ToggleRow("Show calls and WhatsApp separately", "How many visitors tapped to call or to open a chat.", page.shows("contactStats")) { on -> actions.onChange { it.showing("contactStats", on) } } }
    }
    val stats = state.stats
    if (stats != null) part("taps") {
        SectionTitle("Taps per link")
        if (page.links.isEmpty()) Quiet(Icons.Link, "No links yet", "Add a link in My links, and its taps are counted here.")
        else Panel(Modifier.fillMaxWidth()) {
            val rows = page.links.map { it to stats.taps(it) }.sortedByDescending { it.second }
            val most = rows.maxOf { it.second }.coerceAtLeast(1)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { for ((link, taps) in rows) Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    com.violakrd.workspace.ui.theme.Words(link.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                    if (!link.isLive) Tag("Hidden")
                    Text(number(taps), style = MaterialTheme.typography.titleSmall)
                }
                Box(Modifier.fillMaxWidth().height(6.dp).background(Viola.inset, CircleShape)) { Box(Modifier.fillMaxWidth(taps / most.toFloat()).fillMaxHeight().background(Viola.cream, CircleShape)) }
            } }
        }
        Hint("Counting began when the page went live. Earlier visits are not in it.")
    }
    if (state.slug != BioSummary.AGENCY) part("monthly") { MonthlyRows(state, page, actions) }
}
private fun number(count: Int) = String.format(java.util.Locale.ENGLISH, "%,d", count)

/** The message that a client gets at the start of each month. Off until somebody turns it on. */
@Composable
private fun MonthlyRows(state: BioState, page: BioPage, actions: BioActions) = Group("Monthly summary for the client") {
    val isOn = page.shows("monthlySummary")
    val client = state.client
    fun send(on: Boolean, id: String?) = actions.onChange { now -> now.showing("monthlySummary", on).let { if (id == null) it else it.with("clientId", id) } }
    Hint("At the start of each month, the client gets a notification with last month's visits, link taps, calls and WhatsApp taps.", Modifier.padding(top = 6.dp))
    ToggleRow("Send it every month", if (isOn) "On. Each month is sent once." else "Off. Nothing is sent.", isOn) { send(it, page.clientId ?: client?.id) }
    if (isOn) {
        val clients = state.clients
        if (clients == null) { if (state.clientsProblem == null) Waiting() else Wrong(state.clientsProblem) }
        else {
            PickRow("Client", clients.map { it.id to it.name }, client?.id.orEmpty()) { send(true, it) }
            if (client == null) Wrong("Choose the client first. Nothing is sent until then.")
            else if (client.accounts == 0) Wrong("${client.name} has no Workspace account yet, so nobody would get it.")
            else Hint(if (client.accounts == 1) "1 person gets it." else "${client.accounts} people get it.")
        }
    }
    val message = state.message
    ButtonRow(if (message == null) "See last month's message" else "Last month's message", if (message == null) "Show" else "Hide", actions.onMessage)
    if (message != null) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
            Inset(Pad.fillMaxWidth()) { com.violakrd.workspace.ui.theme.Words(message.title, style = MaterialTheme.typography.titleSmall); com.violakrd.workspace.ui.theme.Words(message.body.replace("{name}", client?.name ?: page.title), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium) }
        }
        if (message.views == 0) Hint("No visits last month, so this message would not be sent.", Modifier.padding(bottom = 6.dp))
    }
}

// Appearance

private fun LazyListScope.looks(state: BioState, page: BioPage, actions: BioActions) {
    val change = actions.onChange
    part("style") {
        if (state.isPhotoHard) Panel(Modifier.fillMaxWidth()) {
            Text("The photo is hard to see on these colours.", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(10.dp))
            SmallButton("Use the text colour for it", Icons.Palette, onClick = actions.onFixPhoto)
        }
        Group("Page style") { for (style in BioLooks.styles) StyleRow(style, page, page.look("linkLayout") == style.theme["linkLayout"]) { change { now -> style.shows.entries.fold(now.looking(style.theme).inFont(style.font)) { made, (key, on) -> made.showing(key, on) } } } }
    }
    part("themes") {
        SectionTitle("Colour theme")
        ThemeCards(BioLooks.themes, page, change)
        BrandColorRows(state, page, change)
    }
    part("links-look") {
        Group("Links") {
            PickRow("Layout", listOf("center" to "Centred", "classic" to "Left", "grid" to "Tiles", "text" to "Text only"), page.look("linkLayout")) { new -> change { it.looking("linkLayout" to new) } }
            PickRow("Right side of each link", listOf("menu" to "3 dots", "arrow" to "Arrow", "none" to "Hidden"), page.look("linkAction")) { new -> change { it.looking("linkAction" to new) } }
            for ((key, label, range) in listOf(Triple("linkHeight", "Button height", 44..160), Triple("linkGap", "Space between", 0..40), Triple("linkRadius", "Corner roundness", 0..48), Triple("iconSize", "Icon size", 24..96))) AmountRow(label, page.size(key), range, " px") { new -> change { it.looking(key to new) } }
            for ((key, label) in listOf("iconTile" to "Tile behind icons", "linkBorder" to "Outline around buttons")) SwitchRow(label, page.has(key)) { on -> change { it.looking(key to on) } }
        }
        Group("Photo") {
            PickRow("Shape", listOf("circle" to "Circle", "rounded" to "Rounded", "square" to "Square"), page.look("avatarShape")) { new -> change { it.looking("avatarShape" to new) } }
            PickRow("Fit", listOf("cover" to "Fill the shape", "contain" to "Show it whole"), page.look("avatarFit")) { new -> change { it.looking("avatarFit" to new) } }
            AmountRow("Size", page.size("avatarSize"), 48..220, " px") { new -> change { it.looking("avatarSize" to new) } }
            SwitchRow("Ring around the photo", page.has("avatarRing")) { on -> change { it.looking("avatarRing" to on) } }
        }
        Group("Card") {
            PickRow("Card", listOf("sheet" to "Full height", "floating" to "Floating"), page.look("cardStyle")) { new -> change { it.looking("cardStyle" to new) } }
            PickRow("Top-left corner", listOf("logo" to "Page photo", "viola" to "Viola mark", "name" to "Brand name"), page.look("brandStyle")) { new -> change { it.looking("brandStyle" to new) } }
            for ((key, label, range) in listOf(Triple("width", "Card width", 300..900), Triple("radius", "Card corners", 0..64), Triple("shadow", "Shadow", 0..100))) AmountRow(label, page.size(key), range, if (key == "shadow") " %" else " px") { new -> change { it.looking(key to new) } }
            for ((key, label) in listOf("glow" to "Soft light in the background", "deco" to "Rings in the background")) SwitchRow(label, page.has(key)) { on -> change { it.looking(key to on) } }
        }
    }
    for ((title, tints) in BioLooks.colors) part("colors-$title") {
        Group(title) {
            for (tint in tints) ColorRow(tint.label, page.color(tint.key).ifEmpty { tint.first }, tint.words) { new -> change { it.looking(tint.key to new) } }
            SmallRow { SmallButton("Reset", Icons.Undo) { change { it.looking(tints.associate { tint -> tint.key to tint.first }) } } }
        }
    }
    part("fonts") { FontRows(state, page, actions) }
    part("texts") {
        SectionTitle("Text styles")
        for ((key, label) in BioLooks.texts) TextRows(key, label, page, change)
        QuietButton("Reset all text styles", Modifier.fillMaxWidth(), Icons.Undo) { change { now -> BioLooks.texts.fold(now) { made, (key, _) -> made.texted(key, BioText()) } } }
    }
}

// Browser and search

private fun LazyListScope.searching(state: BioState, page: BioPage, actions: BioActions) {
    part("tab") { TabIcon(state, page, actions); TabWords(page, actions, "Browser and search") }
    part("share") {
        val image = page.seo("image")
        PictureRows("Share image", "The picture that apps show with a shared link. Without one, a card is made from the page.", image, "share", state, null, actions, listOf("Cat mark" to CAT_MARK)) { new -> actions.onChange { it.searched("image", new) } }
        if (image.isNotEmpty() && !Regex("\\.(png|jpe?g)(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(image)) Wrong("Many apps only show PNG or JPG pictures with a link. Use one of these to be safe.")
        Group("Keywords") { Field("Search keywords", page.seo("keywords"), { new -> actions.onChange { it.searched("keywords", new) } }, Pad, hint = "your name, brand, topic"); Hint("Put commas between them.", Modifier.padding(bottom = 6.dp)) }
    }
    part("result") {
        SectionTitle("How it looks when shared")
        Panel(Modifier.fillMaxWidth()) {
            coil3.compose.AsyncImage(LocalBioMedia.current(image(page)) ?: state.shareCard, "Share picture", Modifier.fillMaxWidth().aspectRatio(1200 / 630f).clip(RoundedCornerShape(14.dp)).background(Viola.inset), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Text(state.address.removePrefix("https://"), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            com.violakrd.workspace.ui.theme.Words(page.seo("title").ifEmpty { page.title }, style = MaterialTheme.typography.titleMedium, color = Viola.cream)
            com.violakrd.workspace.ui.theme.Words(page.seo("description").ifEmpty { page.description }, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        }
    }
}
private fun image(page: BioPage) = page.seo("image")
