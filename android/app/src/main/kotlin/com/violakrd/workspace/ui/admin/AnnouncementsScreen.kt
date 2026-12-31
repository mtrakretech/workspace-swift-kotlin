package com.violakrd.workspace.ui.admin

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.profile.ProfilePage
import com.violakrd.workspace.ui.stories.StoryPlayer
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch

enum class NoticePart(val words: String) { Write("Write"), Sent("Sent"), Daily("Automatic"), Reminders("Reminders"), Sounds("Sounds"), Delivery("Delivery") }

/** Messages to the whole team, and everything that the workspace sends by itself. */
@Composable
fun AnnouncementsScreen(person: SignedIn, onBack: () -> Unit) {
    val admin = person.workspace.admin
    var part by rememberSaveable { mutableStateOf(NoticePart.Write) }
    var draft by remember { mutableStateOf(AnnouncementDraft()) }
    val reminders = remember { Remote(person) { admin.reminderWords() } }
    val daily = remember { Remote(person) { admin.dailyMessages() } }
    var newWords by remember { mutableStateOf<ReminderWords?>(null) }
    var newDaily by remember { mutableStateOf<List<DailyMessage>?>(null) }
    val doing = rememberDoing(person)
    LaunchedEffect(part) { when (part) { NoticePart.Reminders -> reminders.refresh(); NoticePart.Daily -> daily.refresh(); else -> Unit } }
    val hasWords = draft != AnnouncementDraft(draft.audience) || newWords.let { it != null && it != reminders.value } || newDaily.let { it != null && it != daily.value?.templates }
    ProfilePage("Announcements", null, rememberLeaving(hasWords, onBack)) {
        Chips(NoticePart.entries.map { it to it.words }, part) { part = it }
        when (part) {
            NoticePart.Write -> WritePart(person, draft) { draft = it }
            NoticePart.Sent -> SentPart(person)
            NoticePart.Reminders -> Loaded(reminders.value, reminders.error, "The reminder words", { reminders.refresh() }) { saved ->
                val shown = newWords ?: saved
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReminderWordFields(shown) { newWords = it }
                    SaveRow("Save reminder settings", shown != saved, doing.isBusy, null, { newWords = null }) { doing("The reminder settings are saved.") { val fresh = admin.save(shown); reminders.change { fresh }; newWords = null } }
                }
            }
            NoticePart.Daily -> Loaded(daily.value, daily.error, "The automatic messages", { daily.refresh() }) { saved ->
                val shown = newDaily ?: saved.templates
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DailyFields(shown, saved.automationEnabled) { newDaily = it }
                    val wrong = if (shown.all { it.isRight }) null else "Every message needs a title and words."
                    SaveRow("Save changes", shown != saved.templates && wrong == null, doing.isBusy, wrong, { newDaily = null }) { doing("The automatic messages are saved.") { val fresh = admin.save(shown); daily.change { fresh }; newDaily = null } }
                }
            }
            NoticePart.Sounds -> SoundsPart(person)
            NoticePart.Delivery -> {
                val health = remember { Remote(person) { admin.deliveryHealth() } }
                LaunchedEffect(Unit) { health.refresh() }
                Loaded(health.value, health.error, "The delivery report", { health.refresh() }) { HealthPart(it) }
            }
        }
    }
}

@Composable
private fun WritePart(person: SignedIn, draft: AnnouncementDraft, onChange: (AnnouncementDraft) -> Unit) {
    val view = LocalView.current
    var asks by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    // The same words keep the same number until the server has answered, so a second try cannot send them twice.
    val attempt = rememberSaveable(draft.audience, draft.title.trim(), draft.message.trim()) { "${UUID.randomUUID()}" }
    WriteFields(draft, busy, result, { result = null; onChange(it) }) { asks = true }
    if (asks) Question("Send to ${draft.audience.words.lowercase()}?", { Words("“${draft.title.trim()}” goes to their inbox and their phones now.", color = Viola.quiet) }, "Send", onNo = { asks = false }) {
        asks = false
        if (!busy) {
            busy = true
            person.scope.launch {
                var sent: Announced? = null
                if (person.attempt { sent = person.workspace.admin.announce(draft, attempt) }) {
                    view.success()
                    onChange(AnnouncementDraft(draft.audience))
                    result = "Posted to ${sent?.recipientCount} workspace inboxes." + (sent?.queuedDevices?.let { " Device alerts queued: $it." } ?: "")
                    person.inbox.refresh()
                }
                busy = false
            }
        }
    }
}

@Composable
internal fun WriteFields(draft: AnnouncementDraft, busy: Boolean, result: String?, onChange: (AnnouncementDraft) -> Unit, onSend: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Group("Create announcement") {
        Chips(Audience.entries.map { it to it.words }, draft.audience) { onChange(draft.copy(audience = it)) }
        Field("Title", draft.title, { onChange(draft.copy(title = it.take(120))) }, Pad)
        Field("Message", draft.message, { onChange(draft.copy(message = it.take(2000))) }, Pad, lines = 4)
    }
    MainButton("Send announcement", Modifier.fillMaxWidth(), draft.isReady, busy, Icons.Send, onSend)
    if (result != null) Text(result, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.done)
    Hint("Automatic messages pause on Fridays (Baghdad time). Your own announcements can go out on any day.")
}

private val moment = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm\u00A0a", Locale.ENGLISH)
internal fun moment(text: String?): String = text?.let(::parseWorkspaceTime)?.let { Clock.local(it).format(moment) }.orEmpty()

@Composable
private fun SentPart(person: SignedIn) {
    val admin = person.workspace.admin
    val first = remember { Remote(person) { admin.announcements() } }
    var older by remember { mutableStateOf(emptyList<SentAnnouncement>()) }
    var next by remember { mutableStateOf<Int?>(null) }
    var opened by remember { mutableStateOf<Int?>(null) }
    var details by remember { mutableStateOf<AnnouncementDetails?>(null) }
    val doing = rememberDoing(person)
    LaunchedEffect(Unit) { first.refreshNow(); next = first.value?.nextBefore }
    LaunchedEffect(opened) { val id = opened; details = null; if (id != null && !person.attempt { details = admin.announcement(id) }) opened = null }
    Loaded(first.value, first.error, "The announcements", { person.scope.launch { first.refreshNow(); next = first.value?.nextBefore } }) { page ->
        SentList((page.items + older).distinctBy { it.id }, opened, details, next != null, doing.isBusy, { opened = it.takeIf { id -> id != opened } }) {
            doing(null) { val more = admin.announcements(next); older = older + more.items; next = more.nextBefore }
        }
    }
}

@Composable
internal fun SentList(items: List<SentAnnouncement>, opened: Int?, details: AnnouncementDetails?, hasMore: Boolean, busy: Boolean, onOpen: (Int) -> Unit, onMore: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    if (items.isEmpty()) Quiet(Icons.Megaphone, "No announcements yet")
    for (one in items) Panel(Modifier.fillMaxWidth(), onClick = { onOpen(one.id) }, padding = PaddingValues(14.dp)) {
        Words(one.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium)
        Words(one.body, Modifier.fillMaxWidth().padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, maxLines = if (opened == one.id) Int.MAX_VALUE else 3)
        Text(listOfNotNull(Audience.words(one.audience), moment(one.sentAt), one.people?.let { "$it people" }).joinToString(" · "), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelSmall, color = Viola.faint)
        if (opened == one.id) Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
            if (details == null) { Waiting(); return@Column }
            for (row in details.deliveries) Text("${row.platform} · ${row.status} · ${many(row.total, "attempt")}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            if (details.deliveries.isEmpty()) Text("No recorded push attempts.", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            for (reader in details.recipients) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Words(reader.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Tag(if (reader.readAt == null) "Unread" else "Read", if (reader.readAt == null) Viola.quiet else Viola.done)
            }
            Text("That Apple or Google took an alert does not mean that it appeared on the phone.", style = MaterialTheme.typography.bodySmall, color = Viola.faint)
        }
    }
    if (hasMore) QuietButton(if (busy) "Loading…" else "Load older notifications", Modifier.fillMaxWidth(), onClick = onMore)
}

@Composable
internal fun ReminderWordFields(words: ReminderWords, onChange: (ReminderWords) -> Unit) = Group("Reminder settings") {
    Field("Notification title", words.title, { onChange(words.copy(title = it.take(120))) }, Pad)
    Field("Message template", words.message, { onChange(words.copy(message = it.take(1000))) }, Pad, lines = 2)
    Hint("Fields for the message: {client}, {note}, {employee}, {name}, {date}, {time}")
    SwitchRow("Send device alerts to the assigned user", words.push) { onChange(words.copy(push = it)) }
}

@Composable
internal fun DailyFields(messages: List<DailyMessage>, isRunning: Boolean, onChange: (List<DailyMessage>) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    if (!isRunning) Wrong("Automatic sending is switched off in the server's settings.")
    Hint("Every day except Friday, in Erbil time. The person's name is added by itself. Write {name} where it should stand.")
    messages.forEachIndexed { place, one ->
        fun change(new: DailyMessage) = onChange(messages.mapIndexed { index, old -> if (index == place) new else old })
        Group {
            SwitchRow(if (one.enabled) "On" else "Off", one.enabled) { change(one.copy(enabled = it)) }
            TimeRow("Time", runCatching { LocalTime.parse(one.time) }.getOrDefault(LocalTime.NOON)) { change(one.copy(time = "%02d:%02d".format(Locale.ROOT, it.hour, it.minute))) }
            PickRow("For", DailyMessage.roles, one.role) { change(one.copy(role = it)) }
            Field("Title", one.title, { change(one.copy(title = it.take(120))) }, Pad)
            Field("Message", one.description, { change(one.copy(description = it.take(1000))) }, Pad, lines = 2)
        }
    }
}

@Composable
internal fun HealthPart(health: DeliveryHealth) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Group("Registered devices") { for ((key, name) in listOf("apple" to "Apple", "android" to "Android", "web" to "Web")) Number(name, health.devices[key] ?: 0) }
    Group("Deliveries") {
        Number("In the queue", health.queued)
        Number("Failed", health.failed, if (health.failed > 0) Viola.late else Viola.text)
        for (row in health.recent) Number("${row.platform} · ${if (row.status == "accepted") "taken by the service" else "failed attempt"}", row.total)
    }
    Hint("That Apple or Google took a message does not mean that it appeared on the screen. When it arrives depends on the network and the device's settings.")
}

@Composable
private fun Number(name: String, count: Int, color: androidx.compose.ui.graphics.Color = Viola.text) = FormRow(name) { Text("$count", style = MaterialTheme.typography.titleMedium, color = color) }

@Composable
private fun SoundsPart(person: SignedIn) {
    val admin = person.workspace.admin
    val context = LocalContext.current
    val sounds = remember { Remote(person) { admin.sounds() } }
    val player = remember { StoryPlayer(context, person.graph.downloads.streams) }
    var playing by remember { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf<TeamSound?>(null) }
    val doing = rememberDoing(person)
    DisposableEffect(player) { onDispose(player::release) }
    LaunchedEffect(player.hasEnded, player.hasFailed) { if (player.hasFailed) person.tell("This sound cannot be played.", isProblem = true); if (player.hasEnded || player.hasFailed) playing = null }
    LaunchedEffect(Unit) { sounds.refresh() }
    val pick = rememberLauncherForActivityResult(GetContent()) { address ->
        if (address != null) doing(null) {
            val name = context.contentResolver.query(address, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty().substringBeforeLast('.')
            val wave = context.alertSound(address)
            if (wave == null) person.tell("This file cannot be read. Choose another sound.", isProblem = true) else {
                admin.addSound(name, wave)
                sounds.refreshNow()
                person.tell("The sound is added.")
            }
        }
    }
    Loaded(sounds.value, sounds.error, "The sounds", { sounds.refresh() }) { list ->
        SoundList(list, playing, doing.isBusy, { pick.launch("audio/*") }, { sound ->
            if (playing == sound.id) { player.play(false); playing = null } else person.workspace.http.resolve(sound.url)?.let { player.show(null); player.show("$it"); player.play(true); playing = sound.id }
        }, { sound -> doing("Everyone's alerts now sound like “${sound.name}”.") { admin.useSound(sound.id); sounds.refreshNow() } }, { sound ->
            doing(null) { val test = admin.testSound(sound.id); person.tell(if (test.devices == 0) "Your account has no device that takes alerts yet." else "A test went to ${test.devices} of your devices.") }
        }) { deleting = it }
    }
    deleting?.let { sound -> Question("Delete “${sound.name}”?", { Text(if (sound.active) "Alerts go back to the default sound." else "It is removed for everyone.", color = Viola.quiet) }, "Delete", isDanger = true, onNo = { deleting = null }) {
        deleting = null
        doing("The sound is deleted.") { admin.deleteSound(sound.id); sounds.refreshNow() }
    } }
}

@Composable
internal fun SoundList(sounds: List<TeamSound>, playing: Int?, busy: Boolean, onAdd: () -> Unit, onPlay: (TeamSound) -> Unit, onUse: (TeamSound) -> Unit, onTest: (TeamSound) -> Unit, onDelete: (TeamSound) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    MainButton("Add a sound", Modifier.fillMaxWidth(), busy = busy, icon = Icons.Upload, onClick = onAdd)
    Hint("Any sound file of this phone. The first 29 seconds are used.")
    for (sound in sounds) Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp), line = if (sound.active) Viola.cream.copy(alpha = 0.5f) else null) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (sound.url != null) RoundButton(if (playing == sound.id) Icons.Pause else Icons.Play, if (playing == sound.id) "Stop ${sound.name}" else "Play ${sound.name}", size = 44.dp, tint = Viola.cream) { onPlay(sound) }
            Column(Modifier.weight(1f)) {
                Words(sound.name, style = MaterialTheme.typography.titleMedium)
                Text(listOfNotNull(if (sound.durationMs > 0) "%.1f s".format(Locale.ENGLISH, sound.durationMs / 1000f) else null, if (sound.size > 0) StorageReport.size(sound.size) else null).joinToString(" · ").ifEmpty { "Comes with the app" }, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            if (sound.active) Tag("In use", Viola.cream)
        }
        FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            if (!sound.active) SmallButton("Use for everyone", Icons.Check) { onUse(sound) }
            SmallButton("Test on my devices", Icons.Bell) { onTest(sound) }
            if (sound.id != 0) SmallButton("Delete", Icons.Trash, Viola.late) { onDelete(sound) }
        }
    }
}
