package com.violakrd.workspace.ui.tools

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The conversations with the Viola team. They stay in memory. */
@Stable
class SupportModel(private val person: SignedIn) {
    val home = Remote(person) { person.workspace.support() }
    var talk: Pair<String, Remote<SupportTalk>>? = null
        private set

    fun open(id: String): Remote<SupportTalk> = talk?.takeIf { it.first == id }?.second ?: Remote(person) { person.workspace.supportTalk(id) }.also { talk = id to it }

    fun refresh() {
        if (home.value != null) home.refresh()
        talk?.second?.takeIf { it.value != null }?.refresh()
    }
}

@Composable
fun SupportScreen(person: SignedIn, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val home = person.support.home
    val context = LocalContext.current
    var writes by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(home) { while (true) { home.refresh(); delay(8_000) } }
    fun start(action: String, address: String) {
        runCatching { context.startActivity(Intent(action, address.toUri())) }.onFailure { person.tell("This phone has no app for it.", isProblem = true) }
    }
    SupportContent(
        home.value, home.error, person.access.isClient, onBack, onNew = { writes = true }, onOpen = onOpen,
        onCall = { start(Intent.ACTION_DIAL, "tel:$it") }, onMail = { start(Intent.ACTION_SENDTO, "mailto:$it") }, onRetry = { home.refresh() },
    )
    if (writes) NewTalk(person, home.value?.isManager == true, { writes = false }) { writes = false; onOpen(it) }
}

@Composable
fun SupportContent(
    home: SupportHome?, problem: String?, isClient: Boolean, onBack: () -> Unit, onNew: () -> Unit, onOpen: (String) -> Unit, onCall: (String) -> Unit, onMail: (String) -> Unit, onRetry: () -> Unit,
) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Support", onBack = onBack)
        if (home == null) {
            if (problem != null) Quiet(Icons.Offline, "Support could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        LazyColumn(
            Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val wide = Modifier.widthIn(max = 640.dp).fillMaxWidth()
            if (problem != null) item { OldNews(problem) }
            item {
                Column(wide.padding(vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                    Box(Modifier.size(68.dp).clip(CircleShape).background(Viola.cream.copy(alpha = 0.1f)), Alignment.Center) { Icon(Icons.Headset, null, Modifier.size(30.dp), Viola.cream) }
                    Text("VIOLA SUPPORT", style = MaterialTheme.typography.labelMedium, color = Viola.cream)
                    Text("Let’s talk.", style = MaterialTheme.typography.headlineMedium)
                    Text("Questions, feedback, or a little guidance. Your Viola team is here to help.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, textAlign = TextAlign.Center)
                }
            }
            // The team answers here. Only a client or a manager begins a conversation.
            if (isClient || home.isManager) item { Way(Icons.Message, "Chat with Viola", if (home.isManager) "Start a conversation with a client or a colleague" else "Start a conversation with our team", wide, isMain = true, onClick = onNew) }
            item { Way(Icons.Phone, "Call Viola", if (home.callable == null) "Phone support is not available yet" else "Speak with the team", wide, onClick = home.callable?.let { { onCall(it) } }) }
            item { Way(Icons.Mail, "Email Viola", if (home.writable == null) "Email support is not available yet" else "Send us an email", wide, onClick = home.writable?.let { { onMail(it) } }) }
            item { Text("For the best support, include a few details about what you need.", wide.padding(vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet, textAlign = TextAlign.Center) }
            if (home.threads.isNotEmpty()) item { SectionTitle("Conversations", wide.padding(top = 6.dp), home.threads.size) }
            else if (!isClient && !home.isManager) item { Text("No assigned conversations.", wide.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, textAlign = TextAlign.Center) }
            items(home.threads, { it.id }) { thread ->
                Panel(wide, onClick = { onOpen(thread.id) }, padding = PaddingValues(14.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Message, null, Modifier.size(20.dp), Viola.cream)
                        Column(Modifier.weight(1f)) {
                            Text(thread.title, style = MaterialTheme.typography.titleMedium)
                            thread.moment?.let { Text(Clock.local(it).format(talkTime), style = MaterialTheme.typography.labelSmall, color = Viola.quiet) }
                        }
                        if (!thread.approved) Text("Pending", Modifier.clip(CircleShape).background(Viola.design.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium, color = Viola.design)
                        Icon(Icons.Right, null, Modifier.size(18.dp), Viola.faint)
                    }
                }
            }
        }
    }
}

private val talkTime = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH)

@Composable
private fun Way(icon: ImageVector, title: String, words: String, modifier: Modifier, isMain: Boolean = false, onClick: (() -> Unit)?) =
    Panel(modifier, onClick = onClick, padding = PaddingValues(14.dp), line = if (isMain) Viola.cream.copy(alpha = 0.5f) else null) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(if (isMain) Viola.cream else Viola.inset), Alignment.Center) { Icon(icon, null, Modifier.size(21.dp), if (isMain) Viola.onCream else if (onClick == null) Viola.faint else Viola.cream) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (onClick == null) Viola.quiet else Viola.text)
                Text(words, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            if (onClick != null) Icon(Icons.Right, null, Modifier.size(18.dp), Viola.faint)
        }
    }

@Composable
private fun NewTalk(person: SignedIn, isManager: Boolean, onClose: () -> Unit, onStarted: (String) -> Unit) {
    var language by rememberSaveable { mutableStateOf(SupportLanguage.Kurdish) }
    var topic by rememberSaveable { mutableStateOf(SupportLanguage.codes.first()) }
    var words by rememberSaveable { mutableStateOf("") }
    var to by remember { mutableStateOf(Recipients()) }
    val directory = remember { Remote(person) { person.workspace.supportDirectory() } }
    LaunchedEffect(isManager) { if (isManager) directory.refresh() }
    FormSheet(
        "New conversation", if (isManager) "Send" else language.send,
        { if (words.isBlank()) "Write your message." else if (isManager && to.isEmpty) "Choose who gets it." else to.problem }, person, "Your message is sent.",
        {
            val id = person.workspace.startSupport(if (isManager) "direct" else topic, language, words, to)
            person.support.home.refresh()
            onStarted(id)
        }, onClose,
    ) {
        if (isManager) RecipientRows(directory.value, directory.error, to, true) { to = it } else SupportQuestion(language, { language = it }, topic) { topic = it }
        Written(if (isManager) null else language) { Panel(Modifier.fillMaxWidth()) { Field(if (isManager) "Message" else language.message, words, { words = it.take(4000) }, lines = 5) } }
    }
}

/** A form in Kurdish or Arabic runs from right to left. */
@Composable
private fun Written(language: SupportLanguage?, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides if (language == null || language == SupportLanguage.English) LayoutDirection.Ltr else LayoutDirection.Rtl, content = content)

@Composable
fun SupportQuestion(language: SupportLanguage, onLanguage: (SupportLanguage) -> Unit, topic: String, onTopic: (String) -> Unit) {
    Chips(SupportLanguage.entries.map { it to it.title }, language, onLanguage)
    Written(language) {
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(6.dp)) {
            Paragraph(language.ask, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.titleMedium)
            SupportLanguage.codes.forEachIndexed { place, code ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (code == topic) Viola.cream.copy(alpha = 0.12f) else Color.Transparent).clickable(role = Role.RadioButton) { onTopic(code) }.heightIn(min = 50.dp).padding(horizontal = 12.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    RadioButton(code == topic, null, colors = RadioButtonDefaults.colors(selectedColor = Viola.cream))
                    Words(language.topics[place], Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun RecipientRows(directory: SupportDirectory?, problem: String?, to: Recipients, withClients: Boolean, onChange: (Recipients) -> Unit) = Group("Who gets it") {
    if (directory == null) { Text(problem ?: "Loading…", Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium, color = if (problem == null) Viola.quiet else Viola.late); return@Group }
    val roles = directory.roles.filter { withClients || it.slug != "client" }
    ChoiceRow("Roles", roles.mapIndexed { place, role -> Option(place, role.name) }, roles.indices.filter { roles[it].slug in to.roles }.toSet(), 20) { chosen -> onChange(to.copy(roles = chosen.map { roles[it].slug }.toSet())) }
    ChoiceRow("People", directory.users.map { Option(it.id, it.name) }, to.people, 100) { onChange(to.copy(people = it)) }
}

@Composable
fun SupportTalkScreen(person: SignedIn, id: String, onBack: () -> Unit) {
    val talk = remember(id) { person.support.open(id) }
    val home = person.support.home
    var busy by remember { mutableStateOf(false) }
    var chooses by remember { mutableStateOf(false) }
    var words by rememberSaveable(id) { mutableStateOf("") }
    LaunchedEffect(talk) { if (home.value == null) home.refresh(); while (true) { talk.refresh(); delay(8_000) } }
    fun run(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        person.scope.launch {
            person.attempt { work(); talk.refreshNow(); home.refresh() }
            busy = false
        }
    }
    SupportTalkContent(
        talk.value, talk.error, person.account.name, home.value?.isManager == true, words, { words = it.take(4000) }, busy, onBack,
        onSend = { val said = words; run { person.workspace.replySupport(id, said); if (words == said) words = "" } },
        onAccept = { run { person.workspace.acceptSupport(id, null) } }, onChoose = { chooses = true }, onRetry = { talk.refresh() },
    )
    if (chooses) {
        var to by remember { mutableStateOf(Recipients()) }
        val directory = remember { Remote(person) { person.workspace.supportDirectory() } }
        LaunchedEffect(Unit) { directory.refresh() }
        FormSheet("Accept request", "Accept", { if (to.isEmpty) "Choose who gets it." else to.problem }, person, "The request is accepted.", { person.workspace.acceptSupport(id, to); talk.refresh(); home.refresh() }, { chooses = false }) {
            RecipientRows(directory.value, directory.error, to, false) { to = it }
        }
    }
}

@Composable
fun SupportTalkContent(
    talk: SupportTalk?, problem: String?, me: String, isManager: Boolean, words: String, onWords: (String) -> Unit, busy: Boolean, onBack: () -> Unit,
    onSend: () -> Unit, onAccept: () -> Unit, onChoose: () -> Unit, onRetry: () -> Unit,
) {
    val room = LocalRoom.current
    val list = rememberLazyListState()
    val isTyping = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding()).imePadding().padding(bottom = if (isTyping) 8.dp else room.calculateBottomPadding())) {
        // The iPhone names the conversation in its bar too.
        Header(talk?.thread?.title?.ifBlank { null } ?: "Conversation", onBack = onBack, alwaysFloats = talk?.messages?.isNotEmpty() == true)
        if (talk == null) {
            if (problem != null) Quiet(Icons.Offline, "The conversation could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        if (problem != null) Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { OldNews(problem) }
        val lines = remember(talk) { talk.messages.asReversed() }
        LaunchedEffect(lines.firstOrNull()?.id) { if (list.firstVisibleItemIndex <= 1) list.scrollToItem(0) }
        LazyColumn(Modifier.weight(1f).reachesUp().fillMaxWidth(), list, contentPadding = roomUnderHeader(16.dp, 8.dp, 16.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            items(lines, { it.id }) { message ->
                val isMine = message.name == me
                Row(Modifier.widthIn(max = 720.dp).fillMaxWidth(), if (isMine) Arrangement.End else Arrangement.Start) {
                    Column(
                        Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(20.dp, 20.dp, if (isMine) 6.dp else 20.dp, if (isMine) 20.dp else 6.dp)).background(if (isMine) Viola.cream.copy(alpha = 0.16f) else Viola.raised).padding(horizontal = 14.dp, vertical = 10.dp),
                        Arrangement.spacedBy(3.dp),
                    ) {
                        if (!isMine) Words(message.name, style = MaterialTheme.typography.labelMedium, color = Viola.cream)
                        Words(message.body, style = MaterialTheme.typography.bodyLarge)
                        message.moment?.let { Text(Clock.local(it).format(talkTime), style = MaterialTheme.typography.labelSmall, color = Viola.quiet) }
                    }
                }
            }
        }
        if (!talk.thread.approved) Text("Waiting for manager approval", Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 10.dp), style = MaterialTheme.typography.labelLarge, color = Viola.design, textAlign = TextAlign.Center)
        val foot = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp)
        if (talk.thread.approved) Row(foot, Arrangement.spacedBy(10.dp), Alignment.Bottom) {
            OutlinedTextField(
                words, onWords, Modifier.weight(1f), placeholder = { Text("Your reply", color = Viola.faint) }, visualTransformation = com.violakrd.workspace.ui.theme.brandLetters(), maxLines = 5, shape = RoundedCornerShape(24.dp), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Viola.cream, unfocusedBorderColor = Viola.line, cursorColor = Viola.cream),
            )
            RoundButton(Icons.Send, "Send reply", size = 54.dp, tint = if (words.isBlank() || busy) Viola.faint else Viola.cream) { if (words.isNotBlank() && !busy) onSend() }
        } else if (isManager) Column(foot, Arrangement.spacedBy(8.dp)) {
            MainButton("Accept request", Modifier.fillMaxWidth(), busy = busy, icon = Icons.Check, onClick = onAccept)
            QuietButton("Choose who gets it", Modifier.fillMaxWidth(), Icons.People, onClick = onChoose)
            Text("Accepting sends it to the people of its topic.", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = Viola.quiet, textAlign = TextAlign.Center)
        }
    }
}
