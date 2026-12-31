package com.violakrd.workspace.ui.chats

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.MainButton
import com.violakrd.workspace.ui.parts.Question
import com.violakrd.workspace.ui.parts.Quiet
import com.violakrd.workspace.ui.parts.Waiting
import com.violakrd.workspace.ui.parts.initials
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.shell.Navigator
import com.violakrd.workspace.ui.spaces.MenuItem
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.ViolaFace
import com.violakrd.workspace.ui.theme.Words
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextAlign
import java.io.IOException

internal enum class ChatTab(val title: String) { Team("Team"), Clients("Clients"), Archive("Archived") }

/** Big titles over a pile of cards, one for every chat. */
@Composable
fun ChatsScreen(person: SignedIn, navigator: Navigator) {
    val desk = person.chats
    val isClient = person.access.isClient
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val focus = remember { FocusRequester() }
    var isStorage by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(ChatTab.Team) }
    // The cards follow the lit title a moment later: they fade where they are, and the new ones come up from below.
    var shownTab by remember { mutableStateOf(tab) }
    val rise = remember { Animatable(1f) }
    val light = remember { Animatable(1f) }
    var words by rememberSaveable { mutableStateOf("") }
    var isSearch by rememberSaveable { mutableStateOf(false) }
    val isChoosing = navigator.isChoosingChats
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var isNew by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf<Set<String>?>(null) }
    var open by remember { mutableStateOf<String?>(null) }

    fun chats(tab: ChatTab, words: String = ""): List<Chat> = when {
        // A search looks through both titles, and a client has only one.
        tab == ChatTab.Archive -> desk.chats.shown(false, true, words) + desk.chats.shown(true, true, words)
        words.isNotBlank() || isClient -> desk.chats.shown(false, false, words) + desk.chats.shown(true, false, words)
        else -> desk.chats.shown(tab == ChatTab.Clients)
    }
    val tabs = listOfNotNull(ChatTab.Team, ChatTab.Clients.takeIf { !isClient }, ChatTab.Archive.takeIf { tab == ChatTab.Archive || desk.chats.any { it.isArchived } })
    fun stop() { navigator.isChoosingChats = false; chosen = emptySet() }
    BackHandler(isChoosing) { stop() }
    BackHandler(isSearch && !isChoosing) { isSearch = false; words = "" }
    DisposableEffect(Unit) { desk.isListed = true; desk.lookWhoIsDoing(); onDispose { desk.isListed = false; navigator.isChoosingChats = false } }
    LaunchedEffect(tab) {
        if (tab == shownTab) return@LaunchedEffect
        light.animateTo(0f, tween(140))
        shownTab = tab
        rise.snapTo(0f)
        launch { light.animateTo(1f, tween(380)) }
        rise.animateTo(1f, spring(.86f, 170f))
    }
    val shown = chats(shownTab, words)
    // What the search found in the messages, and the words it was for.
    val wanted = words.trim()
    var found by remember { mutableStateOf(emptyList<ChatFound>()) }
    var foundFor by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(wanted) {
        problem = null
        if (wanted.length < 2) { found = emptyList(); foundFor = ""; return@LaunchedEffect }
        delay(350)
        try { found = desk.find(wanted); foundFor = wanted } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (error: IOException) { found = emptyList(); problem = error.message.orEmpty() }
    }
    val isLooking = wanted.length > 1 && foundFor != wanted && problem == null

    Box(Modifier.fillMaxSize().background(ChatLook.high)) {
        Column {
            Column(Modifier.zIndex(1f).background(Brush.verticalGradient(listOf(Color.Black, ChatLook.dusk))).padding(top = LocalRoom.current.calculateTopPadding() + 6.dp, bottom = 16.dp)) {
                Row(Modifier.padding(horizontal = 18.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Row(Modifier.height(44.dp).clearGlass(CircleShape).clickable(role = Role.Button) { view.tick(); navigator.chat() }.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Icon(ViolaFace, null, Modifier.size(22.dp), Viola.cream)
                        Text("Viola AI", style = letters(16, FontWeight.SemiBold), color = Color.White)
                    }
                    Spacer(Modifier.weight(1f))
                    GlassCircle(if (isSearch) Icons.Close else Icons.Search, if (isSearch) "Close the search" else "Search", look = Glassy.Clear) { isSearch = !isSearch; words = "" }
                    if (isChoosing) GlassWord("Done", color = Viola.cream) { stop() } else Box {
                        var menu by remember { mutableStateOf(false) }
                        GlassCircle(if (isClient) Icons.More else Icons.Plus, "More", look = Glassy.Clear) { menu = true }
                        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(22.dp), containerColor = ChatLook.cards[0]) {
                            if (!isClient) MenuItem("New group", Icons.AddPerson) { menu = false; isNew = true }
                            MenuItem("Manage", Icons.Check) { menu = false; open = null; navigator.isChoosingChats = true }
                            MenuItem("Storage", Icons.Drive) { menu = false; isStorage = true }
                        }
                    }
                }
                AnimatedVisibility(isSearch) { ChatSearch(words, Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp), isTyping = true) { words = it } }
                Row(Modifier.padding(top = 16.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 22.dp), Arrangement.spacedBy(16.dp)) {
                    for (one in tabs) {
                        val count = chats(one).unread
                        val lit by animateFloatAsState(if (tab == one) 1f else .45f, tween(250), label = "title")
                        Row(
                            Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { view.tick(); chosen = emptySet(); open = null; tab = one }
                                .graphicsLayer { alpha = lit }.semantics(true) { selected = tab == one }, Arrangement.spacedBy(4.dp),
                        ) {
                            Text(if (isClient && one == ChatTab.Team) "Chats" else one.title, style = letters(41, FontWeight.Bold), color = Color.White, maxLines = 1)
                            if (count > 0) Text("$count", Modifier.padding(top = 7.dp).semantics { contentDescription = "$count unread" }, style = letters(15, FontWeight.SemiBold), color = Viola.cream)
                        }
                    }
                }
                SoundBar(desk.player, Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp)) { view.tick(); navigator.sound(it) }
            }
            // The card that is pulled to a side is a card of its own, and nothing looks out behind its corners.
            var pulled by remember { mutableStateOf<String?>(null) }
            val away = pulled?.let { id -> shown.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
            LazyColumn(Modifier.fillMaxSize().tapHidesKeyboard().graphicsLayer { alpha = light.value }, contentPadding = PaddingValues(bottom = LocalRoom.current.calculateBottomPadding() + 20.dp)) {
                itemsIndexed(shown, { _, one -> one.id }, { _, _ -> "card" }) { place, chat ->
                    val pins = shown.takeWhile { it.isPinned }.map { it.id }
                    SwipeCard(
                        chat, isChoosing, open == chat.id, { open = if (it) chat.id else null }, desk, { leaving = setOf(chat.id) }, { if (it) pulled = chat.id else if (pulled == chat.id) pulled = null },
                        Modifier.animateItem().graphicsLayer { translationY = (1 - rise.value) * (62 + minOf(place, 6) * 34).dp.toPx() },
                    ) {
                        ChatCard(
                            chat, desk.draft(chat.id), desk.me, place, isLast = place == shown.lastIndex, isClear = away != null && place - away in 0..1, isWhole = away != null && away - place in 0..1, isApart = rise.value < 1f, isChosen = if (isChoosing) chat.id in chosen else null, doing = desk.doing(chat).firstOrNull(),
                            onMove = if (isChoosing && chat.isPinned && pins.size > 1 && words.isBlank()) ({ by -> val to = place + by; if (to in pins.indices) { view.tick(); desk.movePinned(place, to, pins) } }) else null,
                        ) { if (isChoosing) chosen = if (chat.id in chosen) chosen - chat.id else chosen + chat.id else if (open != null) open = null else { view.tick(); navigator.chat(chat.id) } }
                    }
                }
                if (!desk.isReady) item("wait") {
                    val problem = desk.problem
                    Box(Modifier.fillMaxWidth().padding(vertical = 70.dp), Alignment.Center) { if (problem != null) Quiet(Icons.Offline, "The chats could not be loaded", problem) { desk.refresh() } else Waiting() }
                } else if (shown.isEmpty() && found.isEmpty() && !isLooking && problem == null) item("none") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 60.dp), Alignment.Center) { Text(if (words.isBlank()) "No chats here" else "Nothing found", style = letters(17), color = Color(0xB3FFFFFF)) }
                }
                if (wanted.length > 1 && desk.isReady && !isChoosing) {
                    val wrong = problem
                    if (wrong != null) item("wrong") { Text(wrong, Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 30.dp), style = letters(17), color = Color(0xB3FFFFFF), textAlign = TextAlign.Center) }
                    else if (isLooking && found.isEmpty()) item("looking") { Box(Modifier.fillMaxWidth().padding(vertical = 30.dp), Alignment.Center) { Waiting() } }
                    else if (found.isNotEmpty()) {
                        item("messages") { Text("Messages", Modifier.padding(start = 26.dp, end = 26.dp, top = 26.dp, bottom = 10.dp).semantics { heading() }, style = letters(22, FontWeight.SemiBold), color = Color.White) }
                        items(found, { "found " + it.message.id }, { "found" }) { one ->
                            val chat = desk.chat(one.chat)
                            if (chat != null) FoundRow(one, foundFor, chat, desk.me) { view.tick(); navigator.chatMessage = one.message.id; navigator.chat(one.chat) }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(isChoosing, Modifier.align(Alignment.BottomCenter).padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 14.dp), slideInVertically { it } + fadeIn(), slideOutVertically { it } + fadeOut()) {
            val picked = desk.chats.filter { it.id in chosen }
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), Arrangement.SpaceBetween) {
                ToolWord(if (chosen.isEmpty()) "Read All" else "Read") { desk.read(chosen.ifEmpty { desk.chats.mapTo(mutableSetOf()) { it.id } }); stop() }
                ToolWord(if (shownTab == ChatTab.Archive) "Unarchive" else "Archive", chosen.isNotEmpty()) { desk.archive(chosen, shownTab != ChatTab.Archive); stop() }
                // The team and the clients keep their chats.
                ToolWord("Delete", picked.isNotEmpty() && picked.all { it.kind == Chat.Kind.Group }) { leaving = chosen }
            }
        }
    }
    leaving?.let { gone ->
        Question(if (gone.size == 1) "Leave this chat?" else "Leave ${gone.size} chats?", { Text("It goes away from your list.", color = ChatLook.soft) }, "Leave and delete", isDanger = true, onNo = { leaving = null }) { leaving = null; desk.leave(gone); stop() }
    }
    if (isStorage) ChatStorageSheet(person) { isStorage = false }
    TroubleQuestion(desk)
    if (isNew) NewGroupSheet(person, { isNew = false }) { id -> scope.launch { navigator.chat(id) } }
}

/** A message that was found: its chat, who wrote it, and the words. */
@Composable
private fun FoundRow(one: ChatFound, words: String, chat: Chat, me: Int, onClick: () -> Unit) = Row(
    Modifier.padding(start = 22.dp, end = 22.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ChatLook.cards[0]).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
    Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
) {
    ChatFace(chat, 44.dp)
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(chat.name, Modifier.weight(1f), letters(16, FontWeight.SemiBold), Color.White, 1)
            Text(ChatWords.listed(one.message.at), style = letters(13), color = ChatLook.soft, maxLines = 1)
        }
        Words(if (one.message.from == me) "You" else one.message.writer(chat), style = letters(14, FontWeight.Medium), color = Viola.cream, maxLines = 1)
        Words(one.excerpt(words), style = letters(15), color = Color(0xD9FFFFFF), maxLines = 2)
    }
}

@Composable
private fun ToolWord(text: String, enabled: Boolean = true, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 46.dp).clip(CircleShape).background(Color(0xF22A2416)).border(1.dp, Color(0x2EFFFFFF), CircleShape).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp), Alignment.Center,
) { Text(text, style = letters(16, FontWeight.Medium), color = Color.White.copy(alpha = if (enabled) 1f else .4f)) }

/** A card that can be pulled aside, with what can be done to the chat under it. */
@Composable
private fun SwipeCard(chat: Chat, isStill: Boolean, isOpen: Boolean, onOpen: (Boolean) -> Unit, desk: ChatDesk, onLeave: () -> Unit, onAway: (Boolean) -> Unit, modifier: Modifier, card: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val pull = remember { Animatable(0f) }
    val key = with(LocalDensity.current) { 84.dp.toPx() }
    val right = 2 * key
    val left = (if (chat.kind == Chat.Kind.Group) 3 else 2) * key
    LaunchedEffect(isOpen, isStill) { if (!isOpen || isStill) pull.animateTo(0f, spring(.9f, 500f)) }
    val isAway by remember { derivedStateOf { pull.value != 0f } }
    val tellAway by rememberUpdatedState(onAway)
    LaunchedEffect(isAway) { tellAway(isAway) }
    DisposableEffect(Unit) { onDispose { tellAway(false) } }
    val isUnread = chat.unread > 0 || chat.isMarkedUnread
    fun act(what: () -> Unit) { view.tick(); onOpen(false); what() }
    val read = { if (isUnread) desk.read(setOf(chat.id)) else desk.markUnread(chat.id) }
    val archive = { desk.archive(setOf(chat.id), !chat.isArchived) }
    Box(modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
        if (pull.value != 0f) Row(Modifier.matchParentSize().clip(RoundedCornerShape(38.dp)), Arrangement.SpaceBetween) {
            Row(Modifier.graphicsLayer { alpha = (pull.value / key).coerceIn(0f, 1f) }) {
                SwipeKey(if (isUnread) "Read" else "Unread", if (isUnread) Icons.CheckAll else Icons.Marked, Color(0xFF8A7B56)) { act(read) }
                SwipeKey(if (chat.isPinned) "Unpin" else "Pin", if (chat.isPinned) Icons.NeedleOff else Icons.Needle, Color(0xFF6D6144)) { act { desk.pin(chat.id) } }
            }
            Row(Modifier.graphicsLayer { alpha = (-pull.value / key).coerceIn(0f, 1f) }) {
                SwipeKey(if (chat.isMuted) "Unmute" else "Mute", if (chat.isMuted) Icons.Bell else Icons.BellOff, Color(0xFF6D6144)) { act { desk.mute(chat.id) } }
                if (chat.kind == Chat.Kind.Group) SwipeKey("Leave", Icons.Trash, Color(0xFFD8404A)) { act(onLeave) }
                SwipeKey(if (chat.isArchived) "Unarchive" else "Archive", Icons.Archive, Color(0xFF564C34)) { act(archive) }
            }
        }
        Box(
            Modifier.offset { IntOffset(pull.value.roundToInt(), 0) }
                .draggable(
                    rememberDraggableState { by -> scope.launch { pull.snapTo((pull.value + by).coerceIn(-left * 1.08f, right * 1.08f)) } }, Orientation.Horizontal, enabled = !isStill,
                    onDragStopped = { speed ->
                        val to = when { pull.value + speed * .08f > key -> right; pull.value + speed * .08f < -key -> -left; else -> 0f }
                        onOpen(to != 0f)
                        scope.launch { pull.animateTo(to, spring(.9f, 500f)) }
                    },
                )
                .semantics { customActions = listOf(
                    CustomAccessibilityAction(if (isUnread) "Mark as read" else "Mark as unread") { read(); true }, CustomAccessibilityAction(if (chat.isPinned) "Unpin" else "Pin") { desk.pin(chat.id); true },
                    CustomAccessibilityAction(if (chat.isMuted) "Unmute" else "Mute") { desk.mute(chat.id); true }, CustomAccessibilityAction(if (chat.isArchived) "Unarchive" else "Archive") { archive(); true },
                ) },
        ) { card() }
    }
}

@Composable
private fun SwipeKey(words: String, icon: ImageVector, color: Color, onClick: () -> Unit) = Column(
    Modifier.width(84.dp).fillMaxHeight().background(color).clickable(role = Role.Button, onClick = onClick), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) { Icon(icon, null, Modifier.size(22.dp), Color.White); Text(words, style = letters(13, FontWeight.Medium), color = Color.White, maxLines = 1) }

/** A chat on its card. The card under it looks out behind the round corners of the next one. */
@Composable
internal fun ChatCard(chat: Chat, draft: String, me: Int, place: Int, isLast: Boolean, isClear: Boolean = false, isWhole: Boolean = false, isApart: Boolean = false, isChosen: Boolean? = null, doing: ChatDoing.Group? = null, onMove: ((Int) -> Unit)? = null, onClick: () -> Unit) {
    val isAlone = isLast || isChosen != null || isApart
    val behind by animateFloatAsState(if (isClear) 0f else 1f, tween(180), label = "behind")
    val below by animateFloatAsState(if (isWhole) 1f else 0f, tween(180), label = "below")
    Column(
        Modifier.fillMaxWidth().heightIn(min = 172.dp).drawBehind {
            val round = 38.dp.toPx()
            val own = ChatLook.card(place)
            if (place > 0 && isChosen == null && !isApart) drawRect(lerp(ChatLook.card(place - 1), ChatLook.cards[0], .12f), size = Size(size.width, round * 1.6f), alpha = behind)
            val end = CornerRadius(if (isAlone) round else round * below)
            drawPath(Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), CornerRadius(round), CornerRadius(round), end, end)) }, Brush.verticalGradient(listOf(own, lerp(own, ChatLook.cards[0], .12f))))
        }.clip(RoundedCornerShape(38.dp)).clickable(onClick = onClick).semantics(true) { if (isChosen != null) selected = isChosen }.padding(start = 22.dp, end = 22.dp, top = 21.dp, bottom = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            ChatFace(chat, 64.dp)
            Spacer(Modifier.weight(1f))
            if (onMove != null) MoveHandle(chat.name, onMove)
            if (isChosen != null) Choice(isChosen, 36.dp) else Box(Modifier.size(36.dp).clip(CircleShape).background(Viola.cream), Alignment.Center) { Icon(Icons.Right, null, Modifier.size(19.dp), Viola.onCream) }
        }
        Spacer(Modifier.heightIn(min = 14.dp))
        Row(Modifier.heightIn(min = 22.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            ChatPreview(chat, draft, me, Modifier.weight(1f), doing)
            chat.last?.let { last ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (last.from == me) Ticks(last, ChatLook.soft)
                    Text(ChatWords.listed(last.at), style = letters(15), color = ChatLook.soft, maxLines = 1)
                }
            }
        }
        Row(Modifier.heightIn(min = 32.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Words(chat.name, Modifier.weight(1f, fill = false), letters(22, FontWeight.SemiBold), Color.White, 1)
                if (chat.isPinned) Icon(Icons.Needle, "Pinned", Modifier.size(14.dp), ChatLook.soft)
                if (chat.isMuted) Icon(Icons.BellOff, "Muted", Modifier.size(14.dp), ChatLook.soft)
            }
            val isNew = chat.unread > 0 || chat.isMarkedUnread
            Text(if (chat.unread > 0) "${chat.unread} new" else if (isNew) "New" else "Read", style = letters(22, FontWeight.SemiBold), color = if (isNew && !chat.isMuted) Viola.cream else Color.White.copy(alpha = if (isNew) .8f else .55f), maxLines = 1)
        }
    }
}

/** Pulls a pinned chat over or under its neighbour. */
@Composable
private fun MoveHandle(name: String, onMove: (Int) -> Unit) {
    val latest by rememberUpdatedState(onMove)
    Box(
        Modifier.size(48.dp).pointerInput(Unit) {
            var way = 0f
            detectVerticalDragGestures(onDragStart = { way = 0f }) { change, by ->
                change.consume(); way += by
                if (way > 110.dp.toPx()) { latest(1); way = 0f } else if (way < -110.dp.toPx()) { latest(-1); way = 0f }
            }
        }.semantics { contentDescription = "Move $name"; customActions = listOf(CustomAccessibilityAction("Move up") { latest(-1); true }, CustomAccessibilityAction("Move down") { latest(1); true }) },
        Alignment.TopCenter,
    ) { Icon(Icons.Grip, null, Modifier.padding(top = 8.dp).size(22.dp), ChatLook.soft) }
}

/** A chat on one line, where messages are sent on to it. */
@Composable
internal fun ChatRow(chat: Chat, draft: String, me: Int, isChosen: Boolean?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 82.dp).clickable(onClick = onClick).semantics(true) { if (isChosen != null) selected = isChosen }.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    if (isChosen != null) Choice(isChosen)
    ChatFace(chat, 58.dp)
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(chat.name, Modifier.weight(1f, fill = false), letters(17, FontWeight.SemiBold), Color.White, 1)
            if (chat.isPinned) Icon(Icons.Needle, "Pinned", Modifier.size(13.dp), ChatLook.faint)
            if (chat.isMuted) Icon(Icons.BellOff, "Muted", Modifier.size(13.dp), ChatLook.faint)
        }
        ChatPreview(chat, draft, me)
    }
    chat.last?.let { Text(ChatWords.listed(it.at), style = letters(13), color = ChatLook.soft, maxLines = 1) }
}

/** Where messages go to. */
@Composable
internal fun ForwardSheet(person: SignedIn, count: Int, onClose: () -> Unit, onSend: (List<String>) -> Unit) {
    var words by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf<ChatTab?>(null) }
    var chosen by remember { mutableStateOf<List<String>?>(null) }
    val desk = person.chats
    val picked = chosen
    ChatSheet("Forward", if (count == 1) "1 message" else "$count messages", onClose, extra = {
        GlassWord(if (picked == null) "Select" else if (picked.isNotEmpty()) "Send" else "Cancel", look = if (picked.isNullOrEmpty()) Glassy.Clear else Glassy.Main) { if (!picked.isNullOrEmpty()) onSend(picked) else chosen = if (picked == null) emptyList() else null }
    }) {
        ChatSearch(words, Modifier.padding(horizontal = 16.dp)) { words = it }
        if (!person.access.isClient) ChatTitles(listOf(null to "All", ChatTab.Team to "Team", ChatTab.Clients to "Clients"), folder, Modifier.padding(vertical = 4.dp)) { folder = it }
        val chats = listOfNotNull(false.takeIf { folder != ChatTab.Clients }, true.takeIf { folder != ChatTab.Team }).flatMap { desk.chats.shown(it, words = words) }.filter { it.may(Chat.Right.Send, desk.me) }
        LazyColumn(Modifier.padding(horizontal = 16.dp).padding(top = 6.dp).clip(RoundedCornerShape(ChatLook.round)).background(ChatLook.cards[0])) {
            items(chats, { it.id }) { chat -> ChatRow(chat, desk.draft(chat.id), desk.me, picked?.contains(chat.id)) { if (picked == null) onSend(listOf(chat.id)) else chosen = if (chat.id in picked) picked - chat.id else picked + chat.id } }
        }
        if (chats.isEmpty()) Text("Nothing found", Modifier.align(Alignment.CenterHorizontally).padding(top = 40.dp), style = letters(17), color = ChatLook.soft)
    }
}

/** First the people, then the name. */
@Composable
internal fun NewGroupSheet(person: SignedIn, onClose: () -> Unit, onMade: (String) -> Unit) {
    var chosen by remember { mutableStateOf(emptySet<Int>()) }
    var name by remember { mutableStateOf("") }
    var isNaming by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    ChatSheet(
        "New Group", if (isNaming) "Give the group a name" else if (chosen.isEmpty()) "Choose members for the group" else "${chosen.size + 1} members", onClose,
        icon = if (isNaming) Icons.Left else Icons.Close, onIcon = { if (isNaming) isNaming = false else onClose() },
    ) {
        if (isNaming) Column(Modifier.weight(1f).padding(16.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(96.dp).clip(CircleShape).background(Viola.cream), Alignment.Center) {
                if (name.isBlank()) Icon(Icons.People, null, Modifier.size(38.dp), Viola.onCream) else Words(initials(name), style = letters(34, FontWeight.SemiBold), color = Viola.onCream, maxLines = 1)
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(CircleShape).background(ChatLook.cards[0]).padding(horizontal = 18.dp), Alignment.CenterStart) { ChatField(name, "Name of the group", { name = it }, Modifier.fillMaxWidth(), most = 60, focus = focus) }
            LaunchedEffect(Unit) { delay(80); runCatching { focus.requestFocus() } }
        } else PeopleGrid(person.chats.people.filter { it.id != person.chats.me }, chosen, Modifier.weight(1f)) { chosen = if (it in chosen) chosen - it else chosen + it }
        MainButton(if (isNaming) "Make the group" else "Next", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), enabled = if (isNaming) name.isNotBlank() else chosen.isNotEmpty()) {
            if (isNaming) { val id = person.chats.make(name.trim(), chosen); onClose(); onMade(id) } else isNaming = true
        }
    }
}

/** People as faces, four beside each other. */
@Composable
internal fun PeopleGrid(people: List<ChatPerson>, chosen: Set<Int>, modifier: Modifier = Modifier, onPress: (Int) -> Unit) = Column(modifier, Arrangement.spacedBy(8.dp)) {
    var words by remember { mutableStateOf("") }
    val view = LocalView.current
    ChatSearch(words, Modifier.padding(horizontal = 16.dp)) { words = it }
    LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(18.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(people.filter { it.name.contains(words.trim(), ignoreCase = true) }, { it.id }) { one ->
            val isChosen = one.id in chosen
            Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Checkbox) { view.tick(); onPress(one.id) }.semantics(true) { selected = isChosen }, Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(64.dp)) {
                    PersonFace(one, one.name, 64.dp)
                    if (isChosen) Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xCC000000)).border(2.dp, Viola.cream, CircleShape), Alignment.Center) { Icon(Icons.Check, null, Modifier.size(28.dp), Viola.cream) }
                    else if (one.isOnline) Box(Modifier.align(Alignment.BottomEnd).size(17.dp).clip(CircleShape).background(ChatLook.sheet).padding(2.5.dp).clip(CircleShape).background(Viola.cream).semantics { contentDescription = "online" })
                }
                Words(one.name, Modifier.padding(top = 4.dp), letters(13.5f, FontWeight.Medium), Color.White, 1)
                Text(one.tag ?: if (one.isClient) "Client" else ChatWords.presence(one), style = letters(11.5f), color = ChatLook.soft, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}
