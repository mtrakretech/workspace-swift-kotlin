package com.violakrd.workspace.ui.stories

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.underHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import java.io.IOException

private class Preset(val id: String, val title: String, val words: String)
private val presets = listOf(
    Preset("admin", "Only super admin", "Nobody else has stories"), Preset("team", "Team only", "Staff post and watch"),
    Preset("team-clients", "Team posts, clients watch", "Clients see only what is shared with them"), Preset("everyone", "Everyone", "Clients can post to the team too"),
)

class StorySettingsActions(
    val onPreset: (id: String, title: String) -> Unit = { _, _ -> }, val onEdit: (StoryRule) -> Unit = {}, val onRemove: (StoryRule) -> Unit = {}, val onOrder: (List<Int>) -> Unit = {},
    val onCheck: (Int) -> Unit = {}, val onSave: (StoryGeneral) -> Unit = {}, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {},
)

/** Who may do what with stories. Only super admins come here. */
@Composable
fun StorySettingsScreen(person: SignedIn, onBack: () -> Unit) = StoryPages(person, true, onBack)

@Composable
internal fun SettingsPage(person: SignedIn, chooser: @Composable () -> Unit, onBack: () -> Unit) {
    val page = remember { Remote(person) { person.workspace.storySettings() } }
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<StoryRule?>(null) }
    var checked by remember { mutableStateOf<Int?>(null) }
    var check by remember { mutableStateOf<StoryCheck?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { page.refresh() }
    LaunchedEffect(checked, page.value) {
        val id = checked ?: return@LaunchedEffect
        check = null; problem = null
        try { check = person.workspace.checkStoryPerson(id) } catch (error: IOException) { problem = error.message }
    }
    fun save(words: String, onDone: () -> Unit = {}, work: suspend () -> StorySettingsPage) {
        if (busy) return
        busy = true
        person.scope.launch {
            person.attempt { val fresh = work(); page.change { fresh }; onDone(); person.tell(words) }
            busy = false
        }
    }
    BackHandler(editing != null) { editing = null }
    val known = page.value
    val rule = editing
    if (known != null && rule != null) RuleEditor(known, rule, busy, { editing = null }) { next -> save("Rule saved.", { editing = null }) { person.workspace.saveStoryRule(next) } }
    else StorySettingsContent(
        known, page.error, busy, checked, check, problem,
        StorySettingsActions(
            onPreset = { id, title -> save("Set to: $title.") { person.workspace.storyPreset(id) } }, onEdit = { editing = it }, onRemove = { save("Rule removed.") { person.workspace.saveStoryRule(it, remove = true) } },
            onOrder = { save("Order saved.") { person.workspace.orderStoryRoles(it) } }, onCheck = { checked = it }, onSave = { save("Settings saved.") { person.workspace.saveStorySettings(it) } },
            onRetry = { page.refresh() }, onBack = onBack,
        ), chooser,
    )
}

private fun List<StoryChoice>.options() = map { Option(it.id, if (it.client) "${it.name} (client)" else it.name, it.avatar, isPlain = it.slug != null) }

@Composable
private fun Page(title: String, onBack: () -> Unit, chooser: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding()).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(title, onBack = onBack)
        Column(Modifier.weight(1f).reachesUp().verticalScroll(rememberScrollState()).padding(top = underHeader(), bottom = room.calculateBottomPadding() + 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            chooser()
            Column(Modifier.widthIn(max = 720.dp).padding(16.dp, 4.dp), Arrangement.spacedBy(20.dp), content = content)
        }
    }
}

@Composable
private fun Section(title: String, words: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    SectionTitle(title)
    if (words != null) Note(words)
    content()
}

@Composable private fun Note(words: String) = Text(words, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
@Composable private fun Warn(words: String) = Text(words, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.cream)

@Composable
fun StorySettingsContent(page: StorySettingsPage?, error: String?, busy: Boolean, checked: Int?, check: StoryCheck?, checkProblem: String?, actions: StorySettingsActions, chooser: @Composable () -> Unit = {}) = Page("Stories", actions.onBack, chooser) {
    if (page == null) { if (error == null) Waiting() else Quiet(Icons.Offline, "The settings could not be loaded", error, retry = actions.onRetry); return@Page }
    var replacing by remember { mutableStateOf<Preset?>(null) }
    var removing by remember { mutableStateOf<Pair<StoryRule, String>?>(null) }
    Section("Quick setup", "Replaces all rules below. You can change everything afterwards.") {
        for (preset in presets) Panel(Modifier.fillMaxWidth(), onClick = { if (busy) Unit else if (page.rules.isEmpty()) actions.onPreset(preset.id, preset.title) else replacing = preset }) {
            Text(preset.title, style = MaterialTheme.typography.titleMedium); Text(preset.words, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        }
    }
    Section("Rules", "A person's own rule wins, then their role, then the default.") {
        Group("Defaults") {
            for ((scope, name, also) in listOf(Triple("team", "Team", "people and roles"), Triple("clients", "Clients", "clients"))) RuleRow(name, "${page.rule(scope).summary(page.base)} Also for new $also.") { actions.onEdit(page.rule(scope)) }
        }
        val roles = page.ruledRoles
        Group("Roles") {
            if (roles.size > 1) Note("Someone with several roles gets the highest one. Drag to change the order.")
            RoleRows(roles, page, { actions.onEdit(it) }, { rule, name -> removing = rule to name }, actions.onOrder)
            AddRow("Add a role", page.freeRoles) { actions.onEdit(page.rule("role", it)) }
        }
        val people = page.ruledPeople
        Group("People") {
            for (one in people) { val rule = page.rule("user", one.id); RuleRow(one.name, rule.summary(), one, onRemove = { removing = rule to one.name }) { actions.onEdit(rule) } }
            AddRow("Add a person", page.users.filter { user -> people.none { it.id == user.id } }) { actions.onEdit(page.rule("user", it)) }
        }
    }
    Section("Check a person", "See what someone can really do, and which rule decides it.") {
        Group {
            ChoiceRow("Person", page.users.options(), setOfNotNull(checked)) { it.firstOrNull()?.let(actions.onCheck) }
            Problem(checkProblem)
            if (checked != null && check == null && checkProblem == null) Waiting()
            if (check != null) for ((key, name) in StoryPermissions.names) Row(Modifier.fillMaxWidth().padding(12.dp, 7.dp), Arrangement.spacedBy(12.dp)) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                Column(Modifier.weight(1f)) {
                    Words(StoryPermissions.show(key, check.values[key], page), style = MaterialTheme.typography.bodyMedium)
                    (check.sources[key] as? JsonPrimitive)?.contentOrNull?.let { Words(it, style = MaterialTheme.typography.bodySmall, color = Viola.faint) }
                }
            }
        }
    }
    key(page.general) { General(page.general, busy, actions.onSave) }

    replacing?.let { preset -> Question("Quick setup", { Text("Replace all story rules with \"${preset.title}\"?") }, "Replace", isDanger = true, onNo = { replacing = null }) { replacing = null; actions.onPreset(preset.id, preset.title) } }
    removing?.let { (rule, name) -> Question("Remove rule", { Words("Remove the rule for $name? They will follow the next rule that fits.") }, "Remove", isDanger = true, onNo = { removing = null }) { removing = null; actions.onRemove(rule) } }
}

@Composable
private fun RuleRow(name: String, words: String, person: StoryChoice? = null, modifier: Modifier = Modifier, grip: (@Composable () -> Unit)? = null, onRemove: (() -> Unit)? = null, onEdit: () -> Unit) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClickLabel = "Edit", onClick = onEdit).heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    grip?.invoke()
    if (person != null) Portrait(person.avatar, person.name, 38.dp)
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Words(name, style = MaterialTheme.typography.titleSmall); Text(words, style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
    if (onRemove != null) RoundButton(Icons.Trash, "Remove rule for $name", size = 40.dp, tint = Viola.quiet, onClick = onRemove)
    Icon(Icons.Right, null, Modifier.size(16.dp), Viola.faint)
}

@Composable
private fun AddRow(title: String, choices: List<StoryChoice>, onPick: (Int) -> Unit) {
    if (choices.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 8.dp)) { SmallButton(title, Icons.Plus) { open = true } }
    if (open) ChoiceSheet(title, choices.options(), emptySet(), 1, { it.firstOrNull()?.let(onPick) }) { open = false }
}

/** The strongest role stands first. The grip moves a row; the same can be done without dragging. */
@Composable
private fun RoleRows(roles: List<StoryChoice>, page: StorySettingsPage, onEdit: (StoryRule) -> Unit, onRemove: (StoryRule, String) -> Unit, onOrder: (List<Int>) -> Unit) {
    val view = LocalView.current
    val saved = roles.map { it.id }
    var order by remember(page) { mutableStateOf(saved) }
    var held by remember { mutableStateOf<Int?>(null) }
    var away by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<Int, Int>() }
    fun drop() { held = null; away = 0f; if (order != saved) onOrder(order) }
    for (id in order) key(id) {
        val role = roles.first { it.id == id }; val rule = page.rule("role", id)
        val at = order.indexOf(id)
        fun step(to: Int) { onOrder(order.toMutableList().apply { add(to, removeAt(at)) }) }
        RuleRow(
            role.name, rule.summary(),
            modifier = Modifier.zIndex(if (held == id) 1f else 0f).onSizeChanged { heights[id] = it.height }.graphicsLayer { if (held == id) translationY = away }.then(if (held == id) Modifier.background(Viola.raised, RoundedCornerShape(16.dp)) else Modifier)
                .semantics { customActions = listOfNotNull(CustomAccessibilityAction("Move up") { step(at - 1); true }.takeIf { at > 0 }, CustomAccessibilityAction("Move down") { step(at + 1); true }.takeIf { at < order.lastIndex }) },
            grip = if (roles.size < 2) null else ({
                Icon(Icons.Grip, "Move ${role.name}", Modifier.size(22.dp).pointerInput(page) {
                    detectDragGestures({ view.tick(); held = id; away = 0f }, ::drop, { held = null; away = 0f; order = saved }) { finger, by ->
                        finger.consume(); away += by.y
                        val here = order.indexOf(id); val to = if (away > 0) here + 1 else here - 1
                        val other = order.getOrNull(to) ?: return@detectDragGestures
                        val size = heights[other] ?: return@detectDragGestures
                        // Past the middle of its neighbour they change places.
                        if (kotlin.math.abs(away) > size / 2f) { order = order.toMutableList().apply { add(to, removeAt(here)) }; away += if (away > 0) -size else size; view.tick() }
                    }
                }, Viola.quiet)
            }), onRemove = { onRemove(rule, role.name) },
        ) { onEdit(rule) }
    }
}

@Composable
private fun General(value: StoryGeneral, busy: Boolean, onSave: (StoryGeneral) -> Unit) {
    var draft by remember { mutableStateOf(value) }
    var seconds by remember { mutableStateOf("${value.photoSeconds}") }
    var most by remember { mutableStateOf("${value.maxHours}") }
    var hours by remember { mutableStateOf(value.hours.joinToString(", ")) }
    var emojis by remember { mutableStateOf(value.emojis.joinToString(" ")) }
    val list = emojis.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct()
    val times = StoryPermissions.hours(hours)
    val photo = seconds.toIntOrNull()?.takeIf { it in 2..30 }; val longest = most.toIntOrNull()?.takeIf { it in 1..720 }
    Section("General") {
        Group {
            SwitchRow("Stories are on", draft.enabled) { draft = draft.copy(enabled = it) }
            Text("Off hides stories from everyone. Nothing is deleted.", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            SwitchRow("Clients see other clients' stories", draft.clientsSeeClients) { draft = draft.copy(clientsSeeClients = it) }
            if (draft.clientsSeeClients) Warn("Your clients will see each other's names, photos and stories.")
            val pad = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            Field("Seconds for a photo or text", seconds, { seconds = it.filter(Char::isDigit).take(2) }, pad, problem = "From 2 to 30".takeIf { photo == null }, keyboard = KeyboardType.Number)
            Field("Longest custom time (hours)", most, { most = it.filter(Char::isDigit).take(3) }, pad, problem = "From 1 to 720".takeIf { longest == null }, keyboard = KeyboardType.Number)
            Field("Suggested times for new rules (hours)", hours, { hours = it }, pad, problem = "Write at least one number".takeIf { times.isEmpty() })
            Field("Emoji, separated by spaces", emojis, { emojis = it }, pad, problem = "Write at least one emoji".takeIf { list.isEmpty() })
            Colors("Ring: new story", draft.ringNew) { draft = draft.copy(ringNew = it) }
            Colors("Ring: shared with clients", draft.ringClients) { draft = draft.copy(ringClients = it) }
        }
        MainButton("Save settings", Modifier.fillMaxWidth(), enabled = photo != null && longest != null && times.isNotEmpty() && list.isNotEmpty(), busy = busy) { onSave(draft.copy(photoSeconds = photo!!, maxHours = longest!!, hours = times, emojis = list)) }
    }
}

/** Two colours of a ring, each a tap away from its colour chooser. */
@Composable
private fun Colors(title: String, value: List<String>, onChange: (List<String>) -> Unit) {
    var open by remember { mutableStateOf<Int?>(null) }
    FormRow(title) {
        if (value.size > 1) Box(Modifier.size(34.dp).border(3.dp, Brush.linearGradient(value.map(::hex)), CircleShape))
        value.forEachIndexed { index, color ->
            Box(Modifier.size(44.dp).clickable(role = Role.Button) { open = index }.semantics { contentDescription = "$title, colour ${index + 1}" }, Alignment.Center) { Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(hex(color)).border(1.dp, Viola.line, RoundedCornerShape(10.dp))) }
        }
    }
    open?.let { at -> ColorDialog(title, hex(value[at]), { chosen -> open = null; onChange(value.mapIndexed { index, old -> if (index == at) chosen.lowercase() else old }) }) { open = null } }
}

@Composable
private fun Marks(options: List<Pair<String, String>>, chosen: Set<String>, onTap: (String) -> Unit) = FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
    for ((key, name) in options) FilterChip(key in chosen, { onTap(key) }, { Text(name) }, shape = CircleShape, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Viola.cream, selectedLabelColor = Viola.onCream))
}

private fun JsonElement?.words(): List<String> = (this as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
private fun JsonElement?.numbers(): Set<Int> = (this as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty().toSet()
private fun list(words: List<String>) = JsonArray(words.map(::JsonPrimitive))
private fun list(numbers: Collection<Int>) = JsonArray(numbers.map(::JsonPrimitive))

/** Everything that one rule can say. What it leaves open is decided by the next rule that fits. */
@Composable
fun RuleEditor(page: StorySettingsPage, rule: StoryRule, busy: Boolean, onBack: () -> Unit, onSave: (StoryRule) -> Unit) {
    var draft by remember(rule) { mutableStateOf(rule) }
    var hours by remember(rule) { mutableStateOf(rule.permissions["hours"].numbers().joinToString(", ")) }
    val isDefault = rule.scope == "team" || rule.scope == "clients"
    val person = page.users.firstOrNull { rule.scope == "user" && it.id == rule.subject }
    val role = page.roles.firstOrNull { rule.scope == "role" && it.id == rule.subject }
    val isClient = rule.scope == "clients" || person?.client == true || role?.slug == "client"
    fun set(key: String, value: JsonElement?) { draft = draft.with(key, value) }
    fun inherit(key: String) = if (isDefault) "Standard (${StoryPermissions.show(key, page.base[key], page)})" else "Same as the next rule"
    val names = StoryPermissions.names

    @Composable
    fun Own(key: String, start: JsonElement, content: @Composable ColumnScope.() -> Unit) = Group(names.getValue(key)) {
        Chips(listOf(false to inherit(key), true to "Choose here"), key in draft.permissions) { own ->
            if (own != key in draft.permissions) { set(key, start.takeIf { own }); if (key == "hours") hours = if (own) start.numbers().joinToString(", ") else "" }
        }
        if (key in draft.permissions) content()
    }

    Page(person?.name ?: role?.name ?: if (rule.scope == "team") "Team default" else "Clients default", onBack) {
        if (role?.slug == "super-admin" || person != null) Note("Super admins can always watch, post and manage. Only limits and colours change for them.")
        Group {
            for ((key, name) in StoryPermissions.switches) {
                val now = (draft.permissions[key] as? JsonPrimitive)?.booleanOrNull
                Text(name, Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp), style = MaterialTheme.typography.bodyLarge)
                Chips(listOf(null to inherit(key), true to "Yes", false to "No"), now) { set(key, it?.let(::JsonPrimitive)) }
            }
        }
        Group {
            for ((key, name, range) in StoryPermissions.numbers) {
                val now = (draft.permissions[key] as? JsonPrimitive)?.intOrNull
                Field(name, now?.toString().orEmpty(), { text -> set(key, text.filter(Char::isDigit).take(3).toIntOrNull()?.let(::JsonPrimitive)) }, Modifier.padding(8.dp, 4.dp), hint = inherit(key), problem = "From ${range.first} to ${range.last}".takeIf { now != null && now !in range }, keyboard = KeyboardType.Number)
            }
        }
        Own("watch_from", page.base["watch_from"] ?: buildJsonObject { put("team", true); put("clients", false); put("roles", JsonArray(emptyList())); put("users", JsonArray(emptyList())) }) {
            val from = draft.permissions["watch_from"] as? JsonObject ?: JsonObject(emptyMap())
            fun change(key: String, value: JsonElement) = set("watch_from", JsonObject(from + (key to value)))
            fun yes(key: String) = (from[key] as? JsonPrimitive)?.booleanOrNull == true
            Marks(listOfNotNull("team" to "All team", ("clients" to "All clients").takeIf { !isClient }), setOf("team", "clients").filter(::yes).toSet()) { change(it, JsonPrimitive(!yes(it))) }
            ChoiceRow("Chosen roles", page.roles.filter { it.slug != "client" }.options(), from["roles"].numbers(), Int.MAX_VALUE) { change("roles", list(it)) }
            ChoiceRow("Chosen people", page.users.options(), from["users"].numbers(), Int.MAX_VALUE) { change("users", list(it)) }
        }
        if (isClient) Note("A client still sees only stories that were shared with clients or with them by name.")
        val share = draft.permissions["share"].words()
        fun toggle(key: String, item: String) { val now = draft.permissions[key].words(); set(key, list(if (item in now) now - item else now + item)) }
        Own("share", page.base["share"] ?: list(listOf("team"))) {
            Marks(StoryPermissions.shares, share.toSet()) { toggle("share", it) }
            if ("clients" in share) Warn("They can make stories visible to clients.")
        }
        Own("share_default", page.base["share_default"] ?: list(listOf("team"))) { Marks(StoryPermissions.shares.take(2), draft.permissions["share_default"].words().toSet()) { toggle("share_default", it) } }
        Own("hours", list(page.general.hours)) { Field("Hours, separated by commas", hours, { hours = it }, Modifier.padding(8.dp, 4.dp)) }
        Own("ring", list(page.general.ringNew)) { Colors("Colours", draft.permissions["ring"].words()) { set("ring", list(it)) } }
        val times = StoryPermissions.hours(hours)
        val isRight = !("share" in draft.permissions && share.isEmpty()) && !("hours" in draft.permissions && times.isEmpty()) &&
            StoryPermissions.numbers.all { (key, _, range) -> (draft.permissions[key] as? JsonPrimitive)?.intOrNull?.let { it in range } != false }
        MainButton("Save rule", Modifier.fillMaxWidth(), enabled = isRight, busy = busy) { onSave(if ("hours" in draft.permissions) draft.with("hours", list(times)) else draft) }
    }
}
