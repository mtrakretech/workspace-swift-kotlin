package com.violakrd.workspace.ui.brand

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val pictureEnds = setOf("svg", "png", "jpg", "jpeg", "jfif", "webp", "gif", "avif", "apng", "ico", "bmp")
private val fontEnds = setOf("woff2", "woff", "ttf", "otf")
private class Wish(val isFont: Boolean, val onDone: (String, String, String) -> Unit, val place: String)

/** Chooses a picture or a font on the phone and sends it. The answer is its address, its format and its name. */
@Composable
internal fun rememberBioFile(person: SignedIn, onBusy: (String?) -> Unit): (String, Boolean, (String, String, String) -> Unit) -> Unit {
    val context = LocalContext.current
    var wish by remember { mutableStateOf<Wish?>(null) }
    // Icons and fonts have no kind that every phone knows, so the ending of the name decides.
    val pick = rememberLauncherForActivityResult(OpenDocument()) { address: Uri? ->
        val now = wish
        wish = null
        if (address != null && now != null) person.scope.launch {
            onBusy(now.place)
            person.attempt {
                val (name, bytes) = withContext(Dispatchers.IO) { runCatching {
                    val (name, size) = context.contentResolver.query(address, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)!!.use { it.moveToFirst(); it.getString(0) to it.getLong(1) }
                    // More than the server takes is not even read into memory.
                    name to if (size > MOST) ByteArray(MOST + 1) else context.contentResolver.openInputStream(address)!!.use { it.readBytes() }
                }.getOrNull() } ?: throw WorkspaceError.Server(422, "This file could not be read. Choose it again.")
                val end = name.substringAfterLast('.', "").lowercase()
                if (end !in (if (now.isFont) fontEnds else pictureEnds)) throw WorkspaceError.Server(422, if (now.isFont) "Choose a WOFF2, WOFF, TTF or OTF font." else "Choose a picture, such as PNG, JPG, SVG or WebP.")
                val (src, format) = person.bio.door.upload(name, bytes, now.isFont)
                now.onDone(src, format.ifEmpty { end }, name.substringBeforeLast('.').replace(Regex("[-_]+"), " ").trim().ifEmpty { "Font" })
            }
            onBusy(null)
        }
    }
    return { place, isFont, onDone -> wish = Wish(isFont, onDone, place); pick.launch(if (isFont) arrayOf("*/*") else arrayOf("image/*")) }
}
private const val MOST = 10 * 1024 * 1024

// Opening hours

private val dayNames = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
private val halfHours = List(48) { "%02d:%02d".format(Locale.ENGLISH, it / 2, it % 2 * 30) }

@Composable
private fun HalfHour(title: String, value: String, onChange: (String) -> Unit) = PickRow(title, (if (value in halfHours) halfHours else (halfHours + value).sorted()).map { it to (WorkDay.clock(it) ?: it) }, value, onChange)

@Composable
internal fun HoursRows(page: BioPage, change: ((BioPage) -> BioPage) -> Unit) {
    val hours = page.hours
    Group("Opening hours") {
        ToggleRow("Show “Open now” or “Closed”", "Changes by itself from the opening hours below, in Iraq time.", hours != null) { on -> change { it.opening(if (on) List(7) { OpenTime.usual } else null) } }
        if (hours == null) return@Group
        fun set(day: Int, time: OpenTime?) = change { now -> now.opening((now.hours ?: hours).mapIndexed { place, old -> if (place == day) time else old }) }
        // The week starts on Saturday here.
        for (day in listOf(6, 0, 1, 2, 3, 4, 5)) {
            val time = hours[day]
            SwitchRow(if (time == null) "${dayNames[day]} · closed" else dayNames[day], time != null) { on -> set(day, if (on) hours.firstNotNullOfOrNull { it } ?: OpenTime.usual else null) }
            if (time != null) Column(Modifier.padding(start = 16.dp)) {
                HalfHour("Opens", time.open) { set(day, OpenTime(it, time.close)) }
                HalfHour("Closes", time.close) { set(day, OpenTime(time.open, it)) }
                if (time.open == time.close) Hint("The same time twice means open all day and night.")
            }
        }
        val first = listOf(6, 0, 1, 2, 3, 4, 5).firstOrNull { hours[it] != null }
        if (first != null) SmallRow { SmallButton("Copy ${dayNames[first]} to all open days", Icons.Copy) { change { now -> now.opening((now.hours ?: hours).let { days -> days.map { if (it == null) null else days[first] } }) } } }
        ToggleRow("Tap to see the whole week", "Visitors tap “Open now” to open the list of days.", page.shows("hoursWeek")) { on -> change { it.showing("hoursWeek", on) } }
    }
    if (hours != null) Group("Special days") {
        Hint("Holidays such as Eid, closed or with other hours. They go before the week above.", Modifier.padding(top = 6.dp))
        val days = page.specialDays
        fun set(place: Int, day: SpecialDay?) = change { now -> now.special(now.specialDays.mapIndexedNotNull { at, old -> if (at == place) day else old }) }
        days.forEachIndexed { place, day ->
            val from = runCatching { LocalDate.parse(day.from) }.getOrNull() ?: return@forEachIndexed
            val to = runCatching { LocalDate.parse(day.to) }.getOrNull() ?: from
            Field("Name of the day", day.name, { set(place, day.copy(name = it.take(40))) }, Pad, hint = "Eid")
            DayRow("From", from) { set(place, day.copy(from = "$it", to = "${if (to < it) it else to}")) }
            DayRow("To", to) { set(place, day.copy(to = "${if (it < from) from else it}")) }
            SwitchRow(if (day.hours == null) "Closed" else "Open with other hours", day.hours != null) { on -> set(place, day.copy(hours = if (on) OpenTime.usual else null)) }
            day.hours?.let { time -> HalfHour("Opens", time.open) { set(place, day.copy(hours = OpenTime(it, time.close))) }; HalfHour("Closes", time.close) { set(place, day.copy(hours = OpenTime(time.open, it))) } }
            SmallRow { SmallButton("Remove ${day.name.ifEmpty { "this day" }}", Icons.Trash, Viola.late) { set(place, null) } }
        }
        if (days.size < 30) SmallRow { SmallButton("Add a special day", Icons.Plus) { val today = "${LocalDate.now(WorkspaceZone)}"; change { it.special(it.specialDays + SpecialDay(today, today)) } } }
    }
}

// Styles, colours and fonts

@Composable
internal fun StyleRow(style: BioStyle, page: BioPage, isChosen: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).selectable(isChosen, role = Role.RadioButton, onClick = onClick).padding(10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    val panel = bioColor(page.color("panel")); val text = bioColor(page.color("text")); val button = bioColor(page.color("button")); val back = bioColor(page.color("page")); val line = bioColor(page.color("line"))
    Canvas(Modifier.size(100.dp, 70.dp).clip(RoundedCornerShape(12.dp))) {
        val unit = size.width / 140
        fun box(x: Float, y: Float, wide: Float, high: Float, round: Float, color: androidx.compose.ui.graphics.Color) = drawRoundRect(color, Offset(x * unit, y * unit), Size(wide * unit, high * unit), CornerRadius(round * unit))
        drawRect(back)
        val isSheet = style.id != "classic"
        box(if (isSheet) 36f else 42f, if (isSheet) 8f else 7f, if (isSheet) 68f else 56f, if (isSheet) 100f else 84f, 6f, panel)
        drawCircle(text, 7 * unit, Offset(70 * unit, (if (isSheet) 23 else 20) * unit))
        box(58f, if (isSheet) 34f else 31f, 24f, 3.5f, 1.7f, text)
        if (style.id == "tiles") for ((x, y) in listOf(42f to 44f, 71.5f to 44f, 42f to 69f, 71.5f to 69f)) { box(x, y, 26.5f, 22f, 5f, button); drawCircle(text, 3.5f * unit, Offset((x + 13.25f) * unit, (y + 8) * unit)); box(x + 7, y + 15, 12.5f, 2.5f, 1.2f, text) }
        else for (y in listOf(46f, 60f, 74f)) if (isSheet) { box(41f, y - 1, 58f, 10.5f, 5.2f, button); drawCircle(text, 2.5f * unit, Offset(47 * unit, (y + 4.2f) * unit)); box(58f, y + 3, 24f, 2.5f, 1.2f, text) } else { box(46.5f, y - 5.5f, 47f, 11.5f, 3.4f, line); box(47f, y - 5, 46f, 10.5f, 3f, button); box(49f, y - 3, 6.5f, 6.5f, 2f, text); box(58f, y - 1, 18f, 2.5f, 1.2f, text) }
    }
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Text(style.label, style = MaterialTheme.typography.titleSmall); Text(style.words, style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
    if (isChosen) Icon(Icons.Check, null, Modifier.size(20.dp), Viola.cream)
}

@Composable
internal fun ThemeCards(themes: List<BioTheme>, page: BioPage, change: ((BioPage) -> BioPage) -> Unit) = FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp), maxItemsInEachRow = 3) {
    for (theme in themes) {
        val isChosen = theme.colors.all { (key, color) -> page.color(key).equals(color, ignoreCase = true) }
        fun color(key: String) = bioColor(theme.colors.getValue(key))
        Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Viola.raised).border(if (isChosen) 2.dp else 1.dp, if (isChosen) Viola.cream else Viola.line, RoundedCornerShape(16.dp)).selectable(isChosen, role = Role.RadioButton) { change { it.looking(theme.colors) } }.padding(8.dp), Arrangement.spacedBy(8.dp)) {
            Column(Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(10.dp)).background(color("page")).padding(start = 9.dp, end = 9.dp, top = 8.dp).background(color("panel"), RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).padding(7.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(24.dp, 4.dp).background(color("text"), CircleShape))
                repeat(2) { Box(Modifier.fillMaxWidth().height(9.dp).background(color("button"), CircleShape)) }
            }
            Text(theme.label, style = MaterialTheme.typography.labelMedium, maxLines = 2)
        }
    }
    repeat((3 - themes.size % 3) % 3) { Spacer(Modifier.weight(1f)) }
}

/** Two themes from the brand colours that are saved with a client. It starts on the page's own client. */
@Composable
internal fun BrandColorRows(state: BioState, page: BioPage, change: ((BioPage) -> BioPage) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val branded = state.clients.orEmpty().filter { it.colors?.main != null || it.colors?.accent != null }
    if (state.clients == null && state.clientsProblem != null) Wrong(state.clientsProblem)
    if (branded.isEmpty()) return
    val client = branded.firstOrNull { if (chosen == null) it.owns(page.title, page.clientId) else it.id == chosen }
    Group("Brand colours of a client") { PickRow("Client", branded.map { it.id to it.name }, client?.id.orEmpty()) { chosen = it } }
    if (client != null) ThemeCards(BioColors.themes(client.colors), page, change)
}

@Composable
internal fun FontRows(state: BioState, page: BioPage, actions: BioActions) = Group("Own fonts") {
    val change = actions.onChange
    val fonts = page.fonts
    if (fonts.isEmpty()) Hint("Upload a font to use it on this page.", Modifier.padding(top = 6.dp))
    for (font in fonts) {
        var isOpen by rememberSaveable(font.id) { mutableStateOf(!font.isReady) }
        fun edit(what: (BioFont) -> BioFont) = change { now ->
            val old = now.fonts.firstOrNull { it.id == font.id } ?: return@change now
            val new = what(old)
            val users = BioLooks.texts.filter { (key, _) -> now.text(key).font == old.family }
            // The texts name the font by its family, so they follow a new name.
            val named = now.withFonts(now.fonts.map { if (it.id == font.id) new else it })
            if (new.family == old.family) named else users.fold(named) { made, (key, _) -> made.texted(key, now.text(key).copy(font = new.family)) }
        }
        FormRow(font.family.ifEmpty { "Font without a name" }, onClick = { isOpen = !isOpen }) { Text(if (font.isReady) font.format.uppercase() else "Needs a file", style = MaterialTheme.typography.labelMedium, color = Viola.quiet); Icon(Icons.Down, null, Modifier.size(18.dp).rotate(if (isOpen) 180f else 0f), Viola.quiet) }
        if (isOpen) {
            Field("Font name", font.family, { new -> edit { it.copy(family = new.take(80)) } }, Pad, hint = "Editorial Sans")
            PickRow("Format", listOf("woff2" to "WOFF2", "woff" to "WOFF", "ttf" to "TTF", "otf" to "OTF"), font.format) { new -> edit { it.copy(format = new) } }
            PickRow("Weight", (listOf("100 900") + (1..9).map { "${it}00" }).map { it to if (it == "100 900") "Variable (100–900)" else it }, font.weight) { new -> edit { it.copy(weight = new) } }
            PickRow("Style", listOf("normal" to "Regular", "italic" to "Italic"), font.style) { new -> edit { it.copy(style = new) } }
            Field("Address of the file", font.src, { new -> edit { it.copy(src = new.trim()) } }, Pad, hint = "https://…", keyboard = androidx.compose.ui.text.input.KeyboardType.Uri)
            SmallRow { SmallButton("Remove", Icons.Trash, Viola.late) { change { now -> now.withFonts(now.fonts.filter { it.id != font.id }) } } }
        }
    }
    FlowRow(Pad, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        SmallButton(if (state.uploading == "font") "Uploading…" else "Upload font", Icons.Upload) { if (state.uploading == null) actions.onFont() }
        SmallButton("Add by address", Icons.Link) { change { it.withFonts(it.fonts + BioFont(java.util.UUID.randomUUID().toString(), "My font ${it.fonts.size + 1}")) } }
    }
    Hint("The preview on the phone can show TTF and OTF. Visitors see every kind.", Modifier.padding(bottom = 6.dp))
}

/** The font, size and spacing of one text. Nothing chosen means the ordinary look of the page style. */
@Composable
internal fun TextRows(key: String, label: String, page: BioPage, change: ((BioPage) -> BioPage) -> Unit) {
    var isOpen by rememberSaveable(key) { mutableStateOf(false) }
    val text = page.text(key)
    fun edit(what: (BioText) -> BioText) = change { it.texted(key, what(it.text(key))) }
    val fonts = BioLooks.builtInFonts + page.fonts.filter { it.family.isNotBlank() }.map { it.family to it.family }.distinct()
    Group {
        FormRow(label, onClick = { isOpen = !isOpen }) { Text(listOfNotNull(fonts.firstOrNull { it.first == text.font.ifEmpty { "sans" } }?.second, text.size.takeIf { it > 0 }?.let { "${it.roundToInt()} px" }).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = Viola.quiet); Icon(Icons.Down, null, Modifier.size(18.dp).rotate(if (isOpen) 180f else 0f), Viola.quiet) }
        if (isOpen) {
            PickRow("Font", fonts, text.font.ifEmpty { "sans" }) { new -> edit { it.copy(font = new) } }
            NumberRow("Size", text.size, 6.0, 90.0, 1.0, " px") { new -> edit { it.copy(size = new) } }
            NumberRow("Weight", text.weight, 100.0, 900.0, 100.0, "") { new -> edit { it.copy(weight = new) } }
            NumberRow("Letter spacing", text.spacing, -0.2, 1.0, 0.01, " em") { new -> edit { it.copy(spacing = new) } }
            NumberRow("Line height", text.height, 0.5, 3.0, 0.05, "") { new -> edit { it.copy(height = new) } }
            SwitchRow("Capital letters", text.isUpper) { on -> edit { it.copy(isUpper = on) } }
            SmallRow { SmallButton("Reset", Icons.Undo) { edit { BioText() } } }
        }
    }
}

/** A number that is "Ordinary" while it is zero. */
@Composable
private fun NumberRow(title: String, value: Double, from: Double, to: Double, step: Double, unit: String, onChange: (Double) -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
    val words = if (value == 0.0) "Ordinary" else (if (step >= 1) "${value.roundToInt()}" else "%.2f".format(Locale.ENGLISH, value)) + unit
    Row(verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Viola.quiet); Text(words, style = MaterialTheme.typography.titleSmall, color = Viola.cream) }
    Slider(
        value.coerceIn(from, to).toFloat(), { onChange((((it / step).roundToInt()) * step * 1000).roundToInt() / 1000.0) }, Modifier.semantics { contentDescription = title }, valueRange = from.toFloat()..to.toFloat(),
        colors = SliderDefaults.colors(thumbColor = Viola.cream, activeTrackColor = Viola.cream, inactiveTrackColor = Viola.line),
    )
}

// A picture from a client's logo

@Composable
internal fun ColumnScope.ClientLogoPick(person: SignedIn, use: LogoUse, page: BioPage, clients: List<BioClient>?, problem: String?, onDone: (String) -> Unit) {
    val context = LocalContext.current
    var client by remember { mutableStateOf<BioClient?>(null) }
    var logo by remember { mutableStateOf<LogoArt?>(null) }
    val doing = rememberDoing(person)
    LaunchedEffect(client) {
        logo = null
        val now = client ?: return@LaunchedEffect
        if (!person.attempt { logo = person.readLogo(context, person.bio.door.logo(now).toString()) }) client = null
    }
    ClientLogoContent(use, page, clients, problem, client, logo, doing.isBusy, { client = it }) { color, background ->
        val now = client; val art = logo
        if (now != null && art != null) doing(null) { onDone(person.bio.door.upload(BioDesk.fileName(now.name, false), art.draw(use, color, background).file(false)).first) }
    }
}

@Composable
fun ColumnScope.ClientLogoContent(use: LogoUse, page: BioPage, clients: List<BioClient>?, problem: String?, client: BioClient?, logo: LogoArt?, isBusy: Boolean, onClient: (BioClient) -> Unit, onUse: (String, String) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    if (client != null) {
        if (logo == null) Waiting()
        else {
            val surface = page.color(if (use == LogoUse.Icon) "button" else "panel")
            val start = remember(logo) { logo.start(use, surface, page.color("text")) }
            var color by remember(logo) { mutableStateOf(start.first) }
            var background by remember(logo) { mutableStateOf(start.second) }
            val picture = remember(logo, color, background) { logo.draw(use, color, background).asImageBitmap() }
            Box(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(24.dp)).background(if (use == LogoUse.Tab) Viola.inset else bioColor(surface)), Alignment.Center) { Image(picture, "The new picture", Modifier.size(120.dp).clip(if (use == LogoUse.Photo) photoShape(page.look("avatarShape")) else RoundedCornerShape(0.dp))) }
            val brand = listOfNotNull(client.colors?.main?.let { it to "Brand colour" }, client.colors?.accent?.let { it to "Second brand colour" })
            val common = (listOf(page.color("text") to "Text of the page", page.color("panel") to "Page colour") + brand + listOf("#ffffff" to "White", INK to "Black")).filter { BioColors.isHex(it.first) }.distinctBy { it.first.lowercase() }
            Group {
                if (!logo.isSolid) Swatches("Logo colour", listOf("" to "Its own colours") + common, color) { color = it }
                Swatches("Background", listOf("" to "None") + common, background) { background = it }
            }
            MainButton("Use this picture", Modifier.fillMaxWidth(), busy = isBusy, icon = Icons.Check) { onUse(color, background) }
        }
    }
    val withLogo = clients?.filter { !it.logo.isNullOrEmpty() }
    if (withLogo == null) { if (problem == null) Waiting() else Quiet(Icons.Offline, "The clients could not be loaded", problem); return }
    SearchField(search, "Search clients") { search = it }
    val shown = withLogo.filter { BioClient.plain(it.name).contains(BioClient.plain(search)) }.sortedByDescending { it.owns(page.title, page.clientId) }
    if (shown.isEmpty()) Quiet(Icons.Search, "Nothing found", "No client with a logo has this name.") else Group("Clients with a logo") { for (one in shown) ClientRow(one, one.id == client?.id, null) { onClient(one) } }
}

@Composable
private fun Swatches(title: String, colors: List<Pair<String, String>>, chosen: String, onChoose: (String) -> Unit) = Column(Pad.padding(4.dp), Arrangement.spacedBy(8.dp)) {
    Text(title, style = MaterialTheme.typography.bodyLarge, color = Viola.quiet)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((color, name) in colors) Row(Modifier.clip(CircleShape).background(Viola.inset).border(if (color == chosen) 2.dp else 1.dp, if (color == chosen) Viola.cream else Viola.line, CircleShape).selectable(color == chosen, role = Role.RadioButton) { onChoose(color) }.padding(start = 8.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Box(Modifier.size(24.dp).background(if (color.isEmpty()) Viola.night else bioColor(color), CircleShape).border(1.dp, Viola.line, CircleShape))
            Text(name, style = MaterialTheme.typography.labelLarge)
        }
    }
}
