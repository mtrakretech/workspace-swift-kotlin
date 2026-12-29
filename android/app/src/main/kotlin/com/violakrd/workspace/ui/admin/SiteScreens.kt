package com.violakrd.workspace.ui.admin

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.profile.ProfilePage
import com.violakrd.workspace.ui.stories.Segments
import com.violakrd.workspace.ui.stories.hex
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words

// The words and colours of the calendar

@Composable
fun CalendarSettingsScreen(person: SignedIn, openTelegram: (() -> Unit)?, onBack: () -> Unit) {
    val admin = person.workspace.admin
    val page = remember { Remote(person) { admin.calendarLook() } }
    DraftPage(person, "Calendar settings", "The words and colours of the calendar, for everybody.", page, "Save settings", "The calendar settings are saved.", { it.problem }, onBack, send = { look ->
        page.value?.let { look.changesFrom(it) }?.takeIf { it.isNotEmpty() }?.let { admin.saveCalendarLook(it) }
        admin.calendarLook()
    }) { look, change -> CalendarFields(look, openTelegram, change) }
}

@Composable
internal fun ColumnScope.CalendarFields(look: CalendarLook, openTelegram: (() -> Unit)?, onChange: (CalendarLook) -> Unit) {
    val values = look.values
    Group("Calendar text") {
        for (field in look.schema.textFields) {
            Field(field.label, values[field.key].orEmpty(), { onChange(look.with(field.key, it.take(255))) }, Pad, hint = field.placeholder ?: look.schema.defaults[field.key].orEmpty())
            if (field.description.isNotEmpty()) Hint(field.description, Modifier.padding(bottom = 6.dp))
        }
    }
    for (group in look.schema.colorGroups) Group(group.title) {
        for (field in group.fields) {
            val value = values[field.key].orEmpty()
            if (field.key == CalendarLook.OPACITY) AmountRow(field.label, value.toIntOrNull() ?: 100, 0..100, "%") { onChange(look.with(field.key, "$it")) }
            else ColorRow(field.label, value, field.description.ifEmpty { null }) { onChange(look.with(field.key, it)) }
        }
    }
    Hint("Client logos are changed in Client Assets, on each client.")
    if (openTelegram != null) QuietButton("Telegram notifications", Modifier.fillMaxWidth(), Icons.Send, onClick = openTelegram)
}

// The browser tab and link previews

@Composable
fun SeoScreen(person: SignedIn, onBack: () -> Unit) {
    val admin = person.workspace.admin
    val page = remember { Remote(person) { admin.seo() } }
    var icon by remember { mutableStateOf<Pair<Upload, Uri>?>(null) }
    var image by remember { mutableStateOf<Pair<Upload, Uri>?>(null) }
    val pickIcon = rememberSmallPicture(person) { file, address -> icon = file to address }
    val pickImage = rememberSmallPicture(person) { file, address -> image = file to address }
    DraftPage(
        person, "SEO Viola", "How Viola looks in a browser tab and in shared links.", page, "Save SEO settings", "The SEO settings are saved.", { it.problem }, onBack,
        icon != null || image != null, { icon = null; image = null }, { admin.save(it, icon?.first, image?.first) },
    ) { seo, change -> SeoFields(seo, icon?.second, image?.second, pickIcon, pickImage, change) }
}

@Composable
internal fun ColumnScope.SeoFields(seo: SeoSettings, icon: Uri?, image: Uri?, onIcon: () -> Unit, onImage: () -> Unit, onChange: (SeoSettings) -> Unit) {
    Group("Preview") {
        Row(Modifier.fillMaxWidth().padding(12.dp, 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Shown(seo.favicon?.ifBlank { null } ?: "/viola-logo.png", icon, "Icon", 26.dp)
            Words(seo.title.ifBlank { "Viola Workspace" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
        Column(Modifier.fillMaxWidth().padding(12.dp, 6.dp).clip(RoundedCornerShape(16.dp)).background(Viola.inset)) {
            if (image != null || !seo.image.isNullOrBlank()) coil3.compose.AsyncImage(image ?: LocalFileAddress.current(seo.image), seo.imageAlt, Modifier.fillMaxWidth().aspectRatio(1.91f), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Column(Modifier.padding(14.dp), Arrangement.spacedBy(3.dp)) {
                Words(seo.title, style = MaterialTheme.typography.titleSmall)
                Words(seo.description.orEmpty().ifBlank { "No description" }, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
        }
    }
    Group("Words") {
        Field("Page title", seo.title, { onChange(seo.copy(title = it.take(120))) }, Pad)
        Field("Description", seo.description.orEmpty(), { onChange(seo.copy(description = it.take(500))) }, Pad, lines = 3)
    }
    Group("Pictures") {
        FlowRow(Modifier.fillMaxWidth().padding(12.dp, 4.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) {
            SmallButton(if (icon == null) "Choose icon" else "Icon chosen", Icons.Picture, onClick = onIcon)
            SmallButton(if (image == null) "Choose image" else "Image chosen", Icons.Picture, onClick = onImage)
        }
        Hint("PNG, JPEG or WebP, up to 2 MB each.")
        Field("Icon address", seo.favicon.orEmpty(), { onChange(seo.copy(favicon = it.trim())) }, Pad, keyboard = KeyboardType.Uri)
        Field("Image address", seo.image.orEmpty(), { onChange(seo.copy(image = it.trim())) }, Pad, keyboard = KeyboardType.Uri)
        Field("Image description", seo.imageAlt.orEmpty(), { onChange(seo.copy(imageAlt = it.take(300))) }, Pad)
    }
    Group("Search engines") {
        Field("Canonical URL", seo.canonical.orEmpty(), { onChange(seo.copy(canonical = it.trim())) }, Pad, hint = "https://", keyboard = KeyboardType.Uri)
        ColorRow("Theme colour", seo.themeColor) { onChange(seo.copy(themeColor = it)) }
        SwitchRow("Search engines may list it", seo.robots == "index") { onChange(seo.copy(robots = if (it) "index" else "noindex")) }
    }
}

// Mail

@Composable
fun MailScreen(person: SignedIn, onBack: () -> Unit) {
    val admin = person.workspace.admin
    val page = remember { Remote(person) { admin.mail().settings } }
    // Only in this screen's memory, and gone with it.
    var password by remember { mutableStateOf("") }
    var part by remember { mutableIntStateOf(0) }
    val doing = rememberDoing(person)
    DraftPage(person, "Email & access", null, page, "Save email settings", "The email settings are saved.", { it.problem }, onBack, password.isNotEmpty(), { password = "" }, { admin.save(it, password).settings }) { mail, change ->
        MailFields(mail, password, part, person.account.email, doing.isBusy, { part = it }, { password = it }, { doing("The test email is sent.") { admin.testMail(it) } }, change)
    }
}

@Composable
internal fun ColumnScope.MailFields(mail: MailSettings, password: String, part: Int, me: String, busy: Boolean, onPart: (Int) -> Unit, onPassword: (String) -> Unit, onTest: (String) -> Unit, onChange: (MailSettings) -> Unit) {
    Segments(listOf("Delivery", "Signup rules", "Templates"), part, Modifier.fillMaxWidth(), onPart)
    when (part) {
        0 -> {
            Group("Sending") {
                Field("SMTP host", mail.host, { onChange(mail.copy(host = it.trim())) }, Pad, keyboard = KeyboardType.Uri)
                Chips(listOf(587 to "587 · STARTTLS", 465 to "465 · SSL"), mail.port) { onChange(mail.copy(port = it)) }
                Field("Username", mail.username, { onChange(mail.copy(username = it.trim())) }, Pad, keyboard = KeyboardType.Email)
                Field("Password", password, onPassword, Pad, hint = if (mail.hasPassword) "Saved. Leave blank to keep it" else "", secret = true)
                Field("Sender email", mail.from, { onChange(mail.copy(from = it.trim())) }, Pad, keyboard = KeyboardType.Email)
            }
            var to by remember { mutableStateOf(me) }
            Group("Test") {
                Field("Send a test to", to, { to = it.trim() }, Pad, keyboard = KeyboardType.Email)
                Box(Modifier.padding(8.dp)) { SmallButton(if (busy) "Sending…" else "Send test email", Icons.Send) { if (!busy && looksLikeEmail(to)) onTest(to) } }
                Hint("The test uses the settings that are saved.", Modifier.padding(bottom = 6.dp))
            }
        }
        1 -> Group("New accounts") {
            Field("Administrators to tell", mail.notify.orEmpty(), { onChange(mail.copy(notify = it)) }, Pad, hint = "Emails, with commas between them", keyboard = KeyboardType.Email)
            Hint("They get an email when somebody proves their address and waits for access. An administrator then chooses the role in Users.", Modifier.padding(bottom = 6.dp))
        }
        else -> {
            mail.templates.forEachIndexed { place, one ->
                fun change(new: MailTemplate) = onChange(mail.copy(templates = mail.templates.mapIndexed { index, old -> if (index == place) new else old }))
                Group(one.name.ifBlank { "Template ${place + 1}" }) {
                    SwitchRow("Used for the code", mail.selected == place) { if (it) onChange(mail.copy(selected = place)) }
                    Field("Name", one.name, { change(one.copy(name = it.take(100))) }, Pad)
                    Field("Subject", one.subject, { change(one.copy(subject = it.take(200))) }, Pad)
                    Field("Message", one.body, { change(one.copy(body = it)) }, Pad, problem = if ("{{code}}" in one.body) null else "It has to contain {{code}}.", lines = 5)
                    if (mail.templates.size > 1) Box(Modifier.padding(8.dp)) {
                        SmallButton("Remove", Icons.Trash, Viola.late) {
                            onChange(mail.copy(templates = mail.templates.filterIndexed { index, _ -> index != place }, selected = if (mail.selected > place) mail.selected - 1 else if (mail.selected == place) 0 else mail.selected))
                        }
                    }
                }
            }
            if (mail.templates.size < 20) QuietButton("Add template", Modifier.fillMaxWidth(), Icons.Plus) { onChange(mail.copy(templates = mail.templates + MailTemplate("New template", "Your Viola code", "Your code is {{code}}"))) }
        }
    }
}

// Branding

@Composable
fun BrandingScreen(person: SignedIn, onBack: () -> Unit) {
    val admin = person.workspace.admin
    val page = remember { Remote(person) { admin.branding() } }
    val doing = rememberDoing(person)
    val pick = rememberSmallPicture(person) { file, _ -> doing("The logo is saved for everyone.") { val fresh = admin.saveLogo(file); page.change { it.copy(logo = fresh.logo) } } }
    DraftPage(person, "Workspace branding", "Logo, name and shared theme of the website.", page, "Save for everyone", "The branding is saved for all users.", { it.problem }, onBack, send = { admin.save(it) }) { brand, change ->
        // The logo saves itself, so the draft always carries the newest one.
        BrandFields(brand.copy(logo = page.value?.logo), doing.isBusy, pick, change)
    }
}

@Composable
internal fun ColumnScope.BrandFields(brand: WorkspaceBrand, busy: Boolean, onLogo: () -> Unit, onChange: (WorkspaceBrand) -> Unit) {
    Group("Logo and name") {
        Row(Modifier.fillMaxWidth().padding(12.dp, 6.dp).clip(RoundedCornerShape(16.dp)).background(hex(brand.background)).padding(14.dp), Arrangement.spacedBy((brand.gap.toIntOrNull() ?: 0).coerceIn(0, 24).dp), Alignment.CenterVertically) {
            Logo(brand.logo ?: "/viola-logo.png", brand.name, (brand.logoSize.toIntOrNull() ?: 40).coerceIn(20, 52).dp)
            if (brand.showsName == "1") Words(brand.name, style = MaterialTheme.typography.titleSmall.copy(fontSize = (brand.nameSize.toIntOrNull() ?: 13).coerceIn(10, 22).sp), color = hex(brand.primary))
        }
        Box(Modifier.padding(8.dp)) { SmallButton(if (busy) "Saving…" else "Change logo", Icons.Picture) { if (!busy) onLogo() } }
        Hint("A new logo is saved at once. PNG, JPEG or WebP, up to 2 MB.")
        AmountRow("Logo size", brand.logoSize.toIntOrNull() ?: 40, 20..52, " px") { onChange(brand.copy(logoSize = "$it")) }
        AmountRow("Name size", brand.nameSize.toIntOrNull() ?: 13, 10..22, " px") { onChange(brand.copy(nameSize = "$it")) }
        AmountRow("Space between them", brand.gap.toIntOrNull() ?: 12, 0..24, " px") { onChange(brand.copy(gap = "$it")) }
        SwitchRow("Show workspace name", brand.showsName == "1") { onChange(brand.copy(showsName = if (it) "1" else "0")) }
        Field("Workspace name", brand.name, { onChange(brand.copy(name = it.take(255))) }, Pad)
        Field("Tagline", brand.tagline.orEmpty(), { onChange(brand.copy(tagline = it.take(255))) }, Pad)
        Field("Footer text", brand.footer.orEmpty(), { onChange(brand.copy(footer = it.take(500))) }, Pad)
    }
    Group("Dashboard welcome") {
        Column(Modifier.fillMaxWidth().padding(12.dp, 6.dp).clip(RoundedCornerShape(16.dp)).background(hex(brand.background)).padding(14.dp), Arrangement.spacedBy(3.dp)) {
            Paragraph(brand.welcome("Good Morning", "Alex"), style = MaterialTheme.typography.titleLarge, color = hex(if (brand.welcomeUsesPrimary == "1") brand.primary else brand.welcomeColor))
            Paragraph(brand.welcomeUnder.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = hex(brand.welcomeUnderColor))
        }
        Field("Heading", brand.welcome.orEmpty(), { onChange(brand.copy(welcome = it.take(255))) }, Pad)
        Field("Subtitle", brand.welcomeUnder.orEmpty(), { onChange(brand.copy(welcomeUnder = it.take(255))) }, Pad)
        Hint("Use {greeting} and {name} to personalise the welcome.")
        SwitchRow("Use primary colour for heading", brand.welcomeUsesPrimary == "1") { onChange(brand.copy(welcomeUsesPrimary = if (it) "1" else "0")) }
        ColorRow("Heading colour", brand.welcomeColor, enabled = brand.welcomeUsesPrimary != "1") { onChange(brand.copy(welcomeColor = it)) }
        ColorRow("Subtitle colour", brand.welcomeUnderColor) { onChange(brand.copy(welcomeUnderColor = it)) }
    }
    Group("Theme") {
        Column(Modifier.fillMaxWidth().padding(12.dp, 6.dp).clip(RoundedCornerShape(16.dp)).background(hex(brand.surface)).border(1.dp, hex(brand.border), RoundedCornerShape(16.dp)).padding(14.dp), Arrangement.spacedBy(8.dp)) {
            Words(brand.name, style = MaterialTheme.typography.titleMedium, color = hex(brand.primary))
            Words(brand.tagline.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = hex(brand.text))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Primary", brand.primary, "#191919"); Pill("Secondary", brand.secondary, "#191919") }
            if (!brand.footer.isNullOrBlank()) Words(brand.footer.orEmpty(), style = MaterialTheme.typography.bodySmall, color = hex(brand.text))
        }
        ColorRow("Primary", brand.primary) { onChange(brand.copy(primary = it)) }
        ColorRow("Secondary", brand.secondary) { onChange(brand.copy(secondary = it)) }
        ColorRow("Background", brand.background) { onChange(brand.copy(background = it)) }
        ColorRow("Surface", brand.surface) { onChange(brand.copy(surface = it)) }
        ColorRow("Text", brand.text) { onChange(brand.copy(text = it)) }
        ColorRow("Border", brand.border) { onChange(brand.copy(border = it)) }
    }
    QuietButton("Reset defaults", Modifier.fillMaxWidth(), Icons.Undo) { onChange(WorkspaceBrand(logo = brand.logo)) }
}

@Composable
private fun Pill(words: String, fill: String, text: String) = Text(words, Modifier.clip(CircleShape).background(hex(fill)).padding(horizontal = 14.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium, color = hex(text))

// The look of each section

@Composable
fun AppearanceScreen(person: SignedIn, onBack: () -> Unit) {
    val admin = person.workspace.admin
    val page = remember { Remote(person) { admin.looks() } }
    var section by remember { mutableStateOf("workspace") }
    var draft by remember { mutableStateOf<SectionLook?>(null) }
    var next by remember { mutableStateOf<String?>(null) }
    var resets by remember { mutableStateOf(false) }
    val doing = rememberDoing(person)
    LaunchedEffect(Unit) { page.refresh() }
    val saved = page.value?.let { it[section] ?: SectionLook() }
    val isChanged = draft != null && draft != saved
    val leave = rememberLeaving(isChanged, onBack)
    ProfilePage("Appearance & content", "The colours and texts of each part of the website.".takeIf { saved != null }, leave) {
        if (saved == null) { Loaded(null, page.error, "The appearance", { page.refresh() }) {}; return@ProfilePage }
        val look = draft ?: saved
        LookFields(section, look, { if (isChanged) next = it else { section = it; draft = null } }) { draft = it }
        SaveRow("Save section", isChanged, doing.isBusy, null, { draft = null }) { doing("The section is saved for everyone.") { val fresh = admin.save(section, look); page.change { fresh }; draft = null } }
        QuietButton("Reset section", Modifier.fillMaxWidth(), Icons.Undo, Viola.late) { resets = true }
    }
    next?.let { to -> Question("Discard unsaved section changes?", {}, "Discard", isDanger = true, onNo = { next = null }) { section = to; draft = null; next = null } }
    if (resets) Question("Reset this section?", { Text("Its saved colours and texts go back to the original for everyone.", color = Viola.quiet) }, "Reset", isDanger = true, onNo = { resets = false }) {
        resets = false
        doing("The section is reset.") { val fresh = admin.resetLook(section); page.change { fresh }; draft = null }
    }
}

@Composable
internal fun ColumnScope.LookFields(section: String, look: SectionLook, onSection: (String) -> Unit, onChange: (SectionLook) -> Unit) {
    val names = SectionLook.sections.flatMap { it.second }
    val name = names.first { it.first == section }.second
    Group { PickRow("Location", SectionLook.sections.flatMap { (group, list) -> list.map { it.first to "${it.second} · $group" } }, section, onSection) }
    Column(Modifier.fillMaxWidth().clip(PanelShape).background(hex(look.background)).border(1.dp, Viola.line, PanelShape).padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Words(look.title.orEmpty().ifBlank { name }, style = MaterialTheme.typography.titleLarge, color = hex(look.text))
        Words(look.description.orEmpty().ifBlank { "Section preview" }, style = MaterialTheme.typography.bodyMedium, color = hex(look.muted))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(hex(look.surface).copy(alpha = look.opacity / 100f)).border(1.dp, hex(look.border), RoundedCornerShape(14.dp)).padding(12.dp)) { Pill("Action", look.accent, look.accentText) }
    }
    if (look.isHardToRead) Wrong("Low contrast: these words are hard to read on this colour (less than 4.5 to 1).")
    Group("Words") {
        Field("Title", look.title.orEmpty(), { onChange(look.copy(title = it.take(120))) }, Pad, hint = name)
        Field("Description", look.description.orEmpty(), { onChange(look.copy(description = it.take(500))) }, Pad, lines = 2)
    }
    Group("Colours") {
        SwitchRow("Use custom colours", look.usesPalette) { onChange(look.copy(usesPalette = it)) }
        for ((part, color) in look.colors) ColorRow(part.replaceFirstChar(Char::uppercase), color) { onChange(look.with(part, it)) }
        AmountRow("Surface opacity", look.opacity, 0..100, "%") { onChange(look.copy(opacity = it)) }
    }
    if (look.tokens.isNotEmpty()) Group("Changed colours") {
        for ((token, value) in look.tokens) FormRow("${token.removePrefix("--")}\n$value") { RoundButton(Icons.Undo, "Use the original colour of $token", size = 40.dp) { onChange(look.copy(tokens = look.tokens - token)) } }
    }
    if (look.copy.isNotEmpty()) Group("Changed texts") {
        for ((key, value) in look.copy) Field("Text ${key.removePrefix("copy-").take(6)}", value, { onChange(look.copy(copy = if (it.isEmpty()) look.copy - key else look.copy + (key to it))) }, Pad, hint = "Empty means the original")
    }
    Hint("Every other text and colour of the website can be searched on the website, in the same place. What is changed there stays as it is.")
}
