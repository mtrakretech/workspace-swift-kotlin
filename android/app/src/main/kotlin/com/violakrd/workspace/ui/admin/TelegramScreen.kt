package com.violakrd.workspace.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.profile.ProfilePage
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant

enum class TelegramPart(val words: String) { Setup("Setup"), Places("Groups & destinations"), Layouts("Templates"), People("User mentions"), Logs("Delivery logs") }

@Composable
fun TelegramScreen(person: SignedIn, onBack: () -> Unit) {
    val telegram = person.workspace.admin.telegram
    var deliveries by remember { mutableIntStateOf(1) }
    val page = remember { Remote(person) { telegram.page(deliveries) } }
    var part by rememberSaveable { mutableStateOf(TelegramPart.Setup) }
    var setup by remember { mutableStateOf<TelegramSetup?>(null) }
    var wrong by remember { mutableStateOf<String?>(null) }
    var place by remember { mutableStateOf<TelegramPlace?>(null) }
    var layout by remember { mutableStateOf<TelegramLayout?>(null) }
    var removing by remember { mutableStateOf<TelegramPlace?>(null) }
    var clears by remember { mutableStateOf(false) }
    // The chats that the bot saw come once, with the answer to "Discover chats".
    var chats by remember { mutableStateOf(emptyList<TelegramChat>()) }
    val doing = rememberDoing(person)
    LaunchedEffect(deliveries) { page.refresh() }
    /** Runs a change, shows the page that came after it, and says what the server said. */
    fun change(done: String, work: suspend () -> TelegramPage) = doing(null) {
        val fresh = work()
        page.change { fresh }
        if (fresh.chats.isNotEmpty()) chats = fresh.chats
        person.tell(fresh.flash?.success ?: done)
    }
    val known = page.value
    val saved = known?.let(::TelegramSetup)
    val shown = setup ?: saved
    fun save() { wrong = shown?.problem; if (shown != null && wrong == null) change("The configuration is saved.") { telegram.save(shown).also { setup = null } } }
    ProfilePage("Telegram", null, rememberLeaving(setup != null && setup != saved, onBack)) {
        Chips(TelegramPart.entries.map { it to it.words }, part) { part = it }
        if (known == null || shown == null || saved == null) { Loaded(null, page.error, "The Telegram settings", { page.refresh() }) {}; return@ProfilePage }
        page.error?.let { com.violakrd.workspace.ui.home.OldNews(it) }
        when (part) {
            TelegramPart.Setup -> {
                SetupPart(known, shown, Instant.now(), { change("The bot is connected.") { telegram.verify() } }) { setup = it; wrong = null }
                SaveRow("Save configuration", shown != saved, doing.isBusy, wrong, { setup = null; wrong = null }, ::save)
            }
            TelegramPart.Places -> PlacesPart(known, chats, doing.isBusy, { place = it }, { change("Recent chats were looked up.") { telegram.discover() } }, { change("A test is on its way.") { telegram.test(it) } }) { removing = it }
            TelegramPart.Layouts -> {
                LayoutsPart(known) { layout = it }
                Group("Every message") {
                    SwitchRow("Silent, without a sound in Telegram", shown.silent) { setup = shown.copy(silent = it) }
                    SwitchRow("Hide link previews", shown.hidesLinks) { setup = shown.copy(hidesLinks = it) }
                }
                SaveRow("Save notification preferences", shown != saved, doing.isBusy, wrong, { setup = null; wrong = null }, ::save)
            }
            TelegramPart.People -> PeoplePart(known.users, doing.isBusy, { user, names -> change("The names are saved.") { telegram.saveNames(user, names) } }, { users, names -> change("The names are added.") { telegram.addNames(users, names) } }) { clears = true }
            TelegramPart.Logs -> LogsPart(known, doing.isBusy, { page.refresh() }, { deliveries = it }) { change("It is sent again.") { telegram.retry(it) } }
        }
    }
    place?.let { start ->
        var draft by remember(start) { mutableStateOf(start) }
        FormSheet(if (start.id == 0) "Add destination" else "Edit destination", "Save", { draft.problem }, person, "The destination is saved.", { val fresh = telegram.save(draft); page.change { fresh } }, { place = null }) { PlaceFields(draft, known?.layouts.orEmpty()) { draft = it } }
    }
    layout?.let { start -> if (known != null) LayoutEditor(start, known, person, { fresh -> page.change { fresh } }) { layout = null } }
    removing?.let { one -> Question("Remove ${one.name}?", { Text("Pending messages for this destination will be cancelled. Delivery history is preserved.", color = Viola.quiet) }, "Remove", isDanger = true, onNo = { removing = null }) { removing = null; change("The destination is removed.") { telegram.remove(one) } } }
    if (clears) Question("Clear all Telegram assignments?", { Text("This removes all assigned Telegram usernames from every user. Accounts, groups and templates are kept. Queued messages are unchanged.", color = Viola.quiet) }, "Clear all", isDanger = true, onNo = { clears = false }) { clears = false; change("All assignments are cleared.") { telegram.clearNames() } }
}

private val rules = listOf("off" to "Disabled", "both" to "Checked & unchecked", "checked" to "Checked only", "unchecked" to "Unchecked only")
private val delays = listOf(0 to "Immediately", 15 to "15 seconds", 30 to "30 seconds", 60 to "1 minute", 300 to "5 minutes", -1 to "Own time")

@Composable
internal fun ColumnScope.SetupPart(page: TelegramPage, setup: TelegramSetup, now: Instant, onVerify: () -> Unit, onChange: (TelegramSetup) -> Unit) {
    val config = setup.config
    fun change(new: TelegramConfig) = onChange(setup.copy(config = new))
    val beat = page.config.lastBeat?.let(::parseWorkspaceTime)
    val isAlive = beat != null && beat.isAfter(now.minusSeconds(180))
    Panel(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tag(if (page.config.enabled) "Production alerts on" else "Production alerts paused", if (page.config.enabled) Viola.done else Viola.late)
            Tag(if (isAlive) "Scheduler healthy" else "Scheduler not seen", if (isAlive) Viola.done else Viola.late)
        }
        Text(page.config.bot?.let { "Connected bot: @$it" } ?: "Save your bot token, then verify the connection.", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium)
        Text(if (beat == null) "No heartbeat yet." else "Last heartbeat ${moment(page.config.lastBeat)}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.SpaceBetween) {
            for (status in listOf("pending", "sent", "failed", "cancelled")) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${page.counts[status] ?: 0}", style = MaterialTheme.typography.titleLarge, color = if (status == "failed" && (page.counts[status] ?: 0) > 0) Viola.late else Viola.text)
                Text(status.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
            }
        }
    }
    Group("Bot") {
        SwitchRow("Notifications and delivery", config.enabled) { change(config.copy(enabled = it)) }
        Field("Bot token", setup.token, { onChange(setup.copy(token = it.trim(), removesToken = false)) }, Pad, hint = if (config.hasToken) "Stored. Leave blank to keep it" else "From BotFather", secret = true)
        if (config.hasToken) SwitchRow("Remove stored token and pause", setup.removesToken) { onChange(setup.copy(removesToken = it, token = "", config = if (it) config.copy(enabled = false) else config)) }
        if (page.config.hasToken) Box(Modifier.padding(8.dp)) { SmallButton("Verify bot", Icons.Check, onClick = onVerify) }
        Hint("The token is kept encrypted on the server and is never shown again.", Modifier.padding(bottom = 6.dp))
    }
    Group("Who gets them") {
        Chips(listOf("existing" to "Existing method", "production_team" to "Production Team mentions"), config.method) { change(config.copy(method = it)) }
        Hint("Only the chosen method sends new production alerts.")
        if (config.method == "production_team") {
            val places = page.places.filter { it.enabled }
            if (places.isEmpty()) Hint("Add a destination first.")
            for (one in places) CheckRow(one.name, one.id in config.teamPlaces) { change(config.copy(teamPlaces = if (one.id in config.teamPlaces) config.teamPlaces - one.id else config.teamPlaces + one.id)) }
        }
    }
    Group("What starts a message") {
        PickRow("Edited", rules, config.rules.editing) { change(config.copy(rules = config.rules.copy(editing = it))) }
        PickRow("Posted", rules, config.rules.posted) { change(config.copy(rules = config.rules.copy(posted = it))) }
        PickRow("Canceled", rules, config.rules.cancelled) { change(config.copy(rules = config.rules.copy(cancelled = it))) }
        PickRow("Recording date", listOf("any" to "With or without a date", "set" to "Only with a date", "blank" to "Only without a date"), config.dates) { change(config.copy(dates = it)) }
        SwitchRow("A date is selected or changed", setup.changes.dates) { onChange(setup.copy(changes = setup.changes.copy(dates = it))) }
        SwitchRow("XAM text changes", setup.changes.xam) { onChange(setup.copy(changes = setup.changes.copy(xam = it))) }
    }
    Group("When it goes") {
        var own by remember { mutableStateOf(delays.none { it.first == config.delay }) }
        PickRow("Send after", delays, if (own) -1 else config.delay) { own = it == -1; if (it >= 0) change(config.copy(delay = it)) }
        if (own) Row(Modifier.fillMaxWidth()) {
            Field("Minutes", "${config.delay / 60}", { change(config.copy(delay = (it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0) * 60 + config.delay % 60)) }, Pad.weight(1f), keyboard = KeyboardType.Number)
            Field("Seconds", "${config.delay % 60}", { change(config.copy(delay = config.delay / 60 * 60 + (it.filter(Char::isDigit).takeLast(2).toIntOrNull() ?: 0).coerceAtMost(59))) }, Pad.weight(1f), keyboard = KeyboardType.Number)
        }
        SwitchRow("Combine changes and restart the countdown", setup.changes.combine) { onChange(setup.copy(changes = setup.changes.copy(combine = it))) }
        Hint("Then changes to the same row wait for each other, and one message about the newest state is sent.")
        AmountRow("Most delivery attempts", config.attempts, 1..10, "") { change(config.copy(attempts = it)) }
    }
}

@Composable
internal fun CheckRow(words: String, on: Boolean, under: String? = null, enabled: Boolean = true, onTap: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(enabled, role = Role.Checkbox, onClick = onTap).heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Checkbox(on, null, Modifier.padding(8.dp), enabled, CheckboxDefaults.colors(checkedColor = Viola.cream, checkmarkColor = Viola.onCream))
    Column(Modifier.weight(1f)) { Words(words, style = MaterialTheme.typography.bodyLarge); if (under != null) Words(under, style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
}

@Composable
internal fun ColumnScope.PlacesPart(page: TelegramPage, chats: List<TelegramChat>, busy: Boolean, onEdit: (TelegramPlace) -> Unit, onDiscover: () -> Unit, onTest: (TelegramPlace) -> Unit, onRemove: (TelegramPlace) -> Unit) {
    MainButton("Add destination", Modifier.fillMaxWidth(), icon = Icons.Plus) { onEdit(TelegramPlace()) }
    Panel(Modifier.fillMaxWidth()) {
        val bot = page.config.bot ?: "your_bot"
        Text("Find a group", style = MaterialTheme.typography.titleMedium)
        Text("1. Add @$bot to the group and let it send messages.\n2. Send /start@$bot in the group.\n3. Tap Discover chats and choose the group.", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        SmallButton(if (busy) "Looking…" else "Discover chats", Icons.Search) { if (!busy) onDiscover() }
        for (chat in chats) FormRow("${chat.name}\n${chat.type} · ${chat.id}") { SmallButton("Use chat", Icons.Plus) { onEdit(TelegramPlace(name = chat.name, type = chat.type, chat = chat.id)) } }
    }
    if (page.places.isEmpty()) Quiet(Icons.Send, "No destinations yet", "Add your group, channel, or private recipient.")
    for (one in page.places) Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Words(one.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Tag(if (one.enabled) "Enabled" else "Disabled", if (one.enabled) Viola.done else Viola.quiet) }
        Text(listOfNotNull(one.type, one.chat, one.topic.takeIf { it > 0 }?.let { "Topic $it" }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        Words("Template: ${page.layouts.firstOrNull { it.id == one.layout }?.name ?: "method default"}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            if (page.config.hasToken && one.enabled) SmallButton("Send test", Icons.Send) { if (!busy) onTest(one) }
            SmallButton("Edit", Icons.Pencil) { onEdit(one) }
            SmallButton("Remove", Icons.Trash, Viola.late) { onRemove(one) }
        }
    }
}

@Composable
internal fun ColumnScope.PlaceFields(place: TelegramPlace, layouts: List<TelegramLayout>, onChange: (TelegramPlace) -> Unit) = Group {
    Field("Name", place.name, { onChange(place.copy(name = it.take(100))) }, Pad)
    Chips(listOf("private" to "Private user", "group" to "Group", "channel" to "Channel"), place.type) { onChange(place.copy(type = it)) }
    Field("Chat ID or channel @name", place.chat, { onChange(place.copy(chat = it.trim().take(80))) }, Pad, keyboard = KeyboardType.Uri)
    Field("Topic ID (optional)", if (place.topic > 0) "${place.topic}" else "", { onChange(place.copy(topic = it.filter(Char::isDigit).take(9).toIntOrNull() ?: 0)) }, Pad, keyboard = KeyboardType.Number)
    PickRow("Message template", listOf<Pair<Int?, String>>(null to "Method default") + layouts.map { it.id to it.name }, place.layout) { onChange(place.copy(layout = it)) }
    SwitchRow("Destination enabled", place.enabled) { onChange(place.copy(enabled = it)) }
    Hint("A private recipient must start the bot first. Group numbers usually begin with a minus.", Modifier.padding(bottom = 6.dp))
}

private val languages = listOf("en" to "English", "ku" to "Kurdish", "ar" to "Arabic")

@Composable
internal fun ColumnScope.LayoutsPart(page: TelegramPage, onOpen: (TelegramLayout) -> Unit) {
    MainButton("New layout", Modifier.fillMaxWidth(), icon = Icons.Plus) { onOpen(TelegramLayout()) }
    if (page.layouts.isEmpty()) Quiet(Icons.Page, "No saved layouts yet")
    for (one in page.layouts) Panel(Modifier.fillMaxWidth(), onClick = { onOpen(one) }, padding = PaddingValues(14.dp)) {
        Words(one.name, style = MaterialTheme.typography.titleMedium)
        Text("${types.first { it.first == one.type }.second} · ${many(page.places.count { it.layout == one.id }, "group")} assigned", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    }
    val firsts = languages.filter { it.first in page.messageConfig.templates }
    if (firsts.isNotEmpty()) Group("Start from a default of the existing method") {
        for ((key, name) in firsts) page.messageConfig.templates.getValue(key).let { ButtonRow(name, "Use as a new layout") { onOpen(TelegramLayout(name = "$name default", template = it.text, direction = it.direction)) } }
    }
}

internal val types = listOf("text" to "Text message", "graphic" to "Image card with the client's logo", "text_logo" to "Text, then a logo banner")

@Composable
internal fun ColumnScope.PeoplePart(users: List<TelegramPerson>, busy: Boolean, onSave: (Int, List<String>) -> Unit, onAdd: (Set<Int>, List<String>) -> Unit, onClear: () -> Unit) {
    var search by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(emptySet<Int>()) }
    var bulk by remember { mutableStateOf("") }
    val drafts = remember { mutableStateMapOf<Int, String>() }
    Hint("The names that a message mentions for each person. Write several with commas between them.")
    SearchField(search, "Name or email") { search = it }
    if (chosen.isNotEmpty()) Group("Add to ${chosen.size} people") {
        val names = Telegram.names(bulk)
        Field("Telegram names", bulk, { bulk = it }, Pad, hint = "@name_one, @name_two", problem = Telegram.problem(names))
        Box(Modifier.padding(8.dp)) { SmallButton("Add", Icons.Plus) { if (!busy && names.isNotEmpty() && Telegram.problem(names) == null) { onAdd(chosen, names); chosen = emptySet(); bulk = "" } } }
    }
    for (user in users.filter { "${it.name} ${it.email}".contains(search.trim(), ignoreCase = true) }) Group {
        val saved = user.names.orEmpty().joinToString(", ")
        val text = drafts[user.id] ?: saved
        val names = Telegram.names(text)
        CheckRow(user.name + if (user.isActive) "" else " (inactive)", user.id in chosen, user.email) { chosen = if (user.id in chosen) chosen - user.id else chosen + user.id }
        Field("Telegram names", text, { drafts[user.id] = it }, Pad, problem = Telegram.problem(names))
        if (names != user.names.orEmpty()) Box(Modifier.padding(8.dp)) { SmallButton(if (busy) "Saving…" else "Save", Icons.Check) { if (!busy && Telegram.problem(names) == null) { onSave(user.id, names); drafts.remove(user.id) } } }
    }
    QuietButton("Clear all assignments", Modifier.fillMaxWidth(), Icons.Trash, Viola.late, onClear)
}

@Composable
internal fun ColumnScope.LogsPart(page: TelegramPage, busy: Boolean, onRefresh: () -> Unit, onPage: (Int) -> Unit, onRetry: (Int) -> Unit) {
    QuietButton("Refresh logs", Modifier.fillMaxWidth(), Icons.Refresh, onClick = onRefresh)
    if (page.deliveries.data.isEmpty()) Quiet(Icons.Send, "No deliveries yet", "Configure your bot and recipients, then turn the notifications on.")
    for (one in page.deliveries.data) Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Words("${if (one.event?.kind == "test") "Connection test" else one.event?.payload?.client ?: "Production"} → ${one.place}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Tag(one.status, when (one.status) { "sent" -> Viola.done; "failed" -> Viola.late; else -> Viola.quiet })
        }
        Text(listOfNotNull("Attempts: ${one.attempts}", "made ${moment(one.madeAt)}", one.sentAt?.let { "sent ${moment(it)}" }).joinToString(" · "), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        one.event?.payload?.actor?.let { Words("Changed by $it", style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
        one.error?.let { Words(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.late) }
        if (one.status == "failed") Box(Modifier.padding(top = 10.dp)) { SmallButton("Retry", Icons.Refresh) { if (!busy) onRetry(one.id) } }
    }
    val at = page.deliveries.page
    if (at > 1 || page.deliveries.next != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        if (at > 1) QuietButton("Newer", Modifier.weight(1f)) { onPage(at - 1) }
        if (page.deliveries.next != null) QuietButton("Older", Modifier.weight(1f)) { onPage(at + 1) }
    }
    Hint("In a rare case a message comes twice: when the network fails just after Telegram took it.")
}
