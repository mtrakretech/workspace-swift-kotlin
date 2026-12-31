package com.violakrd.workspace.ui.chats

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.shell.Navigator
import com.violakrd.workspace.ui.spaces.MenuItem
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private enum class InfoPart(val title: String) { Members("Members"), Media("Media"), Files("Files"), Voice("Voice"), Links("Links") }

/** About one chat: its picture, who is in it, and everything that was sent. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatInfoScreen(person: SignedIn, id: String, navigator: Navigator) {
    val desk = person.chats
    val chat = desk.chat(id)
    val links = LocalUriHandler.current
    val player = desk.player
    val list = rememberLazyListState()
    var part by remember { mutableStateOf(InfoPart.Members) }
    var isWide by remember { mutableStateOf(false) }
    var isEditing by remember { mutableStateOf(false) }
    var isAdding by remember { mutableStateOf(false) }
    var isLeaving by remember { mutableStateOf(false) }
    var viewed by remember { mutableStateOf<Pair<List<ChatMedia>, ChatMedia>?>(null) }
    // The pictures, files and links of the whole conversation, not only of its last page.
    LaunchedEffect(part) { if (part != InfoPart.Members) desk.reach(null, id) }
    val isTight by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    val room = LocalRoom.current
    Box(Modifier.fillMaxSize().background(ChatLook.low)) {
        if (chat != null) {
            val messages = remember(desk.messages(id)) { desk.messages(id).asReversed().filter { !it.isNote } }
            val media = remember(messages) { messages.flatMap { it.media }.filter { it.waiting == null } }
            val files = remember(id) { BubbleFiles(desk, id) }
            val seen = media.filter { it.isSeen }
            val sent = remember(messages) { messages.flatMap { one -> one.media.map { it.id to "\u2068${desk.nameOf(one, chat)}\u2069, ${ChatWords.exact(one.at)}" } }.toMap() }
            val side by animateDpAsState(if (isWide) 260.dp else 108.dp, label = "face")
            LazyColumn(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    var way = 0f
                    detectHorizontalDragGestures({ way = 0f }, onDragEnd = { if (kotlin.math.abs(way) > 60.dp.toPx()) InfoPart.entries.getOrNull(part.ordinal + if (way < 0) 1 else -1)?.let { part = it } }) { change, by -> change.consume(); way += by }
                }, list, contentPadding = PaddingValues(top = room.calculateTopPadding() + 58.dp, bottom = room.calculateBottomPadding() + if (player.track != null) 100.dp else 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item("head") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                        Box(Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Larger") { isWide = !isWide }.semantics { contentDescription = "Picture of ${chat.name}" }) { if (isWide) ChatFace(chat, side) else FaceCloud(chat, side) }
                        Words(chat.name, Modifier.semantics { heading() }, letters(34, FontWeight.Bold), Color.White, align = TextAlign.Center)
                        if (chat.about.isNotEmpty()) Words(chat.about, style = letters(17), color = ChatLook.soft, align = TextAlign.Center)
                        Text(chat.crowd, style = letters(15), color = ChatLook.soft)
                    }
                }
                item("keys") {
                    Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                        ChatKey(if (chat.isMuted) "Unmute" else "Mute", if (chat.isMuted) Icons.BellOff else Icons.Bell, Modifier.weight(1f), chat.isMuted) { desk.mute(id) }
                        ChatKey("Search", Icons.Search, Modifier.weight(1f)) { navigator.back(); navigator.chatSearch = id }
                        if (chat.may(Chat.Right.Add, desk.me)) ChatKey("Add", Icons.AddPerson, Modifier.weight(1f)) { isAdding = true }
                        if (chat.kind == Chat.Kind.Group) ChatKey("Leave", Icons.SignOut, Modifier.weight(1f)) { isLeaving = true }
                    }
                }
                item("titles") { ChatTitles(InfoPart.entries.map { it to it.title }, part) { part = it } }
                when (part) {
                    InfoPart.Members -> item("members") { Members(person, chat) { isAdding = true } }
                    InfoPart.Media -> if (seen.isEmpty()) item { Nothing("No photos or videos yet", Icons.Pictures) } else items(seen.chunked(3), { it.first().id }) { row ->
                        Row(Modifier.padding(horizontal = 16.dp).offset(y = 0.dp), Arrangement.spacedBy(8.dp)) {
                            for (one in row) Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(18.dp)).clickable { viewed = seen to one }.semantics(true) { contentDescription = if (one.kind == ChatMedia.Kind.Video) "Video" else "Photo" }) {
                                ChatPicture(one.preview ?: one.address, Modifier.fillMaxSize())
                                one.seconds?.let { Text(ChatWords.length(it), Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(CircleShape).background(Color(0x80000000)).padding(horizontal = 6.dp, vertical = 2.dp), style = letters(12, FontWeight.Medium), color = Color.White) }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    InfoPart.Files, InfoPart.Voice -> item("files") {
                        val some = media.filter { if (part == InfoPart.Voice) it.kind == ChatMedia.Kind.Voice else it.kind == ChatMedia.Kind.File || it.kind == ChatMedia.Kind.Music }
                        if (some.isEmpty()) Nothing(if (part == InfoPart.Voice) "No voice messages yet" else "No files yet", if (part == InfoPart.Voice) Icons.Mic else Icons.Page) else ChatPanel {
                            for (one in some) if (one.kind == ChatMedia.Kind.Voice) VoiceRow(one, player, sent[one.id]) else FileRow(one, player, sent[one.id], files) { openMedia(person, player, one, id) { } }
                        }
                    }
                    InfoPart.Links -> item("links") {
                        val all = remember(messages) { messages.flatMap { it.links }.map { it.second } }
                        if (all.isEmpty()) Nothing("No links yet", Icons.Link) else ChatPanel {
                            for (address in all) {
                                val site = runCatching { java.net.URI(address).host }.getOrNull()?.removePrefix("www.") ?: address
                                Row(Modifier.fillMaxWidth().clickable { runCatching { links.openUri(address) }.onFailure { person.tell("The link could not be opened.", isProblem = true) } }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                    Box(Modifier.size(44.dp).clip(CircleShape).background(Viola.cream), Alignment.Center) { Text(site.take(1).uppercase(), style = letters(18, FontWeight.SemiBold), color = Viola.onCream) }
                                    Column(Modifier.weight(1f)) { Text(site, style = letters(16, FontWeight.SemiBold), color = Color.White, maxLines = 1); Text(address, style = letters(14), color = Viola.cream, maxLines = 1) }
                                }
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) { SoundBar(player, look = Glassy.Tinted) { navigator.sound(it) } }
        Row(Modifier.fillMaxWidth().background(if (isTight) ChatLook.dusk.copy(alpha = .96f) else Color.Transparent).padding(top = room.calculateTopPadding()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            GlassCircle(Icons.Left, "Back", look = Glassy.Clear, onClick = navigator::back)
            Box(Modifier.weight(1f), Alignment.Center) { if (isTight && chat != null) Column(horizontalAlignment = Alignment.CenterHorizontally) { Words(chat.name, style = letters(17, FontWeight.SemiBold), color = Color.White, maxLines = 1); Text(chat.crowd, style = letters(13), color = ChatLook.soft, maxLines = 1) } }
            if (chat?.may(Chat.Right.ChangeInfo, desk.me) == true) GlassWord("Edit", color = Viola.cream) { isEditing = true } else Spacer(Modifier.size(44.dp))
        }
    }
    if (chat == null) return
    viewed?.let { (all, first) -> ChatViewer(person, id, all, first) { viewed = null } }
    TroubleQuestion(desk)
    if (isEditing) ChatSheet("Edit", null, { isEditing = false }) { EditBody(person, chat) { isEditing = false } }
    if (isAdding) AddPeopleSheet(person, chat) { isAdding = false }
    if (isLeaving) Question("Leave “${chat.name}”?", { Text("It goes away from your list.", color = ChatLook.soft) }, "Leave and delete", isDanger = true, onNo = { isLeaving = false }) { isLeaving = false; navigator.chats(); desk.leave(setOf(id)) }
}

@Composable
private fun ChatPanel(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(ChatLook.round)).background(ChatLook.cards[0]).padding(16.dp), Arrangement.spacedBy(14.dp), content = content)

@Composable
private fun Nothing(title: String, icon: ImageVector) = Column(Modifier.fillMaxWidth().padding(top = 60.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) { Icon(icon, null, Modifier.size(36.dp), ChatLook.faint); Text(title, style = letters(14), color = ChatLook.faint) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Members(person: SignedIn, chat: Chat, onAdd: () -> Unit) = Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(ChatLook.round)).background(ChatLook.cards[0])) {
    val desk = person.chats
    if (chat.may(Chat.Right.Add, desk.me)) Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(role = Role.Button, onClick = onAdd).padding(horizontal = 16.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Box(Modifier.width(44.dp), Alignment.Center) { Icon(Icons.AddPerson, null, Modifier.size(22.dp), Viola.cream) }; Text("Add Members", style = letters(17), color = Viola.cream)
    }
    for (one in remember(chat.people) { chat.people.sortedWith(compareBy({ !it.isOnline }, { it.name })) }) Box {
        var menu by remember { mutableStateOf(false) }
        val canChange = chat.may(Chat.Right.Manage, desk.me) && one.id != desk.me && one.standing != ChatPerson.Standing.Owner && (!one.isClient || chat.kind != Chat.Kind.Team)
        PersonRow(one, if (canChange) Modifier.combinedClickable(onLongClick = { menu = true }, onClickLabel = "Change") { menu = true } else Modifier)
        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(22.dp), containerColor = ChatLook.cards[1]) {
            val isAdmin = one.standing == ChatPerson.Standing.Admin
            if (!one.isClient) MenuItem(if (isAdmin) "Remove as administrator" else "Make administrator", Icons.Star) { menu = false; desk.set(one.id, if (isAdmin) ChatPerson.Standing.Member else ChatPerson.Standing.Admin, chat.id) }
            if (chat.kind != Chat.Kind.Team) MenuItem("Remove from the group", Icons.RemovePerson, Viola.late) { menu = false; desk.remove(one, chat.id) }
        }
    }
}

@Composable
private fun AddPeopleSheet(person: SignedIn, chat: Chat, onClose: () -> Unit) = ChatSheet("Add Members", "To ${chat.name}", onClose) {
    var chosen by remember { mutableStateOf(emptySet<Int>()) }
    val left = person.chats.people.filter(chat::canTake)
    if (left.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Quiet(Icons.People, "Everybody is here already") } else {
        PeopleGrid(left, chosen, Modifier.weight(1f)) { chosen = if (it in chosen) chosen - it else chosen + it }
        MainButton(if (chosen.isEmpty()) "Add" else "Add ${chosen.size} ${if (chosen.size == 1) "person" else "people"}", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), enabled = chosen.isNotEmpty()) { person.chats.add(chosen, chat.id); onClose() }
    }
}

/** The name, the picture and the rules of a group. */
@Composable
internal fun ColumnScope.EditBody(person: SignedIn, chat: Chat, onDone: () -> Unit) {
    val desk = person.chats
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(chat.name) }
    var about by remember { mutableStateOf(chat.about) }
    var photo by remember { mutableStateOf(chat.photo) }
    var rules by remember { mutableStateOf(chat.rules) }
    var admins by remember { mutableStateOf(chat.people.filter { it.standing == ChatPerson.Standing.Admin }.mapTo(mutableSetOf()) { it.id } as Set<Int>) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { from -> if (from != null) scope.launch { ChatFiles.photo(from, context, 800)?.let { photo = it.address } ?: person.tell("This photo could not be read.", isProblem = true) } }
    val canManage = chat.may(Chat.Right.Manage, desk.me)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            ChatFace(chat.copy(name = name, photo = photo), 104.dp)
            TextButton({ pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) { Text(if (photo == null) "Set Photo" else "Change Photo", style = letters(17), color = Viola.cream) }
        }
        Card {
            Box(Modifier.heightIn(min = 54.dp).padding(horizontal = 18.dp), Alignment.CenterStart) { ChatField(name, "Name", { name = it }, Modifier.fillMaxWidth(), most = 60, enabled = chat.kind != Chat.Kind.Client) }
            Box(Modifier.heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 10.dp), Alignment.CenterStart) { ChatField(about, "Description", { about = it }, Modifier.fillMaxWidth(), lines = 6, most = 250) }
        }
        if (chat.kind == Chat.Kind.Client) Hint("The name comes from Client Assets.")
        if (canManage) {
            Title("What can members do?")
            Card {
                Switching("Send Messages", rules.canSend) { rules = rules.copy(canSend = it) }
                Switching("Send Media", rules.canSendMedia, rules.canSend) { rules = rules.copy(canSendMedia = it) }
                Switching("Add Members", rules.canAdd) { rules = rules.copy(canAdd = it) }
                Switching("Pin Messages", rules.canPin) { rules = rules.copy(canPin = it) }
                Switching("Change Group Info", rules.canChangeInfo) { rules = rules.copy(canChangeInfo = it) }
                Switching("New people see old messages", rules.seesHistory) { rules = rules.copy(seesHistory = it) }
            }
            Title("Slow Mode")
            Card {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row { for (one in ChatRules.pauses) Text(ChatWords.pause(one), Modifier.weight(1f), style = letters(12), color = if (one == rules.pause) Viola.cream else ChatLook.soft, textAlign = TextAlign.Center) }
                    Slider(ChatRules.pauses.indexOf(rules.pause).coerceAtLeast(0).toFloat(), { rules = rules.copy(pause = ChatRules.pauses[it.roundToInt()]) }, Modifier.padding(horizontal = 8.dp), valueRange = 0f..ChatRules.pauses.lastIndex.toFloat(), steps = ChatRules.pauses.size - 2, colors = SliderDefaults.colors(Viola.cream, Viola.cream, inactiveTrackColor = ChatLook.cards[2]))
                }
            }
            Hint("How long a member waits between two messages.")
            Title("Reactions")
            Card {
                for ((one, words) in listOf(ChatRules.Reactions.All to "All emoji", ChatRules.Reactions.Some to "The seven quick ones", ChatRules.Reactions.None to "No reactions"))
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.RadioButton) { rules = rules.copy(reactions = one) }.semantics { selected = rules.reactions == one }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) { Text(words, Modifier.weight(1f), style = letters(17), color = Color.White); if (rules.reactions == one) Icon(Icons.Check, null, Modifier.size(20.dp), Viola.cream) }
            }
            Title("Administrators")
            Card {
                for (one in chat.people) {
                    val isOwner = one.standing == ChatPerson.Standing.Owner
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        PersonFace(one, one.name, 38.dp, Modifier.clearAndSetSemantics {})
                        Column(Modifier.weight(1f)) { Words(one.name, style = letters(17), color = Color.White, maxLines = 1); if (isOwner) Text("Owner", style = letters(14), color = Viola.cream) }
                        Switch(isOwner || one.id in admins, { admins = if (it) admins + one.id else admins - one.id }, Modifier.semantics { contentDescription = one.name }, enabled = !isOwner && !one.isClient, colors = switches())
                    }
                }
            }
            Hint("Administrators may do everything in this chat.")
        }
    }
    MainButton("Save", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), enabled = name.isNotBlank()) {
        desk.change(chat.id, name.trim(), about.trim(), photo, rules)
        if (canManage) for (one in chat.people) if (one.standing != ChatPerson.Standing.Owner && !one.isClient) desk.set(one.id, if (one.id in admins) ChatPerson.Standing.Admin else ChatPerson.Standing.Member, chat.id)
        onDone()
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(ChatLook.round)).background(ChatLook.cards[0]), content = content)
@Composable
private fun Title(words: String) = Text(words, Modifier.padding(start = 6.dp, top = 6.dp).semantics { heading() }, style = letters(19, FontWeight.Bold), color = Color.White)
@Composable
private fun Hint(words: String) = Text(words, Modifier.padding(horizontal = 6.dp), style = letters(13), color = ChatLook.soft)
@Composable
private fun switches() = SwitchDefaults.colors(checkedThumbColor = Viola.onCream, checkedTrackColor = Viola.cream, uncheckedThumbColor = Color(0xCCFFFFFF), uncheckedTrackColor = ChatLook.cards[1], uncheckedBorderColor = Color.Transparent)
@Composable
private fun Switching(words: String, isOn: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(words, Modifier.weight(1f), style = letters(17), color = if (enabled) Color.White else ChatLook.soft)
    Switch(isOn, onChange, Modifier.semantics { contentDescription = words }, enabled = enabled, colors = switches())
}
