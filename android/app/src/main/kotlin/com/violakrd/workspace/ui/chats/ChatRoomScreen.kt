package com.violakrd.workspace.ui.chats

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.Navigator
import com.violakrd.workspace.ui.shell.Place
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A message that is held: where it stood, and how it looked. */
internal class PressedMessage(val message: ChatMessage, val frame: Rect, val isFirst: Boolean, val isOnlyReactions: Boolean = false, val isSeenList: Boolean = false)

/** Where a bubble stands. Nothing is drawn from it, so no state. */
internal class BubbleSpot { var frame: Rect = Rect.Zero }

/** To the message that is heard, in its chat. */
internal fun Navigator.sound(track: ChatPlayer.Track) { val to = track.chat ?: return; chatMessage = track.message; chat(to) }

/** One conversation. */
@Composable
fun ChatRoomScreen(person: SignedIn, id: String, navigator: Navigator) {
    val desk = person.chats
    val chat = desk.chat(id)
    var isReady by remember { mutableStateOf(false) }
    var firstUnread by remember { mutableStateOf<String?>(null) }
    var startsAtNew by remember { mutableStateOf(false) }
    // A message that was found by a search is shown in its place.
    val wanted = remember(id) { navigator.chatMessage.also { navigator.chatMessage = null } }
    var isOpened by remember(id) { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    // An alert may open the app with this chat before the list is here.
    LaunchedEffect(chat == null, tries) {
        if (desk.chat(id) == null) return@LaunchedEffect
        val unread = desk.chat(id)?.unread ?: 0
        val first = desk.open(id)
        if (isReady) return@LaunchedEffect
        // With many new messages the reading begins at the first of them.
        startsAtNew = wanted == null && unread > 6 && first != null
        if (wanted != null && !isOpened) { isOpened = true; desk.reach(wanted, id); if (desk.messages(id).none { it.id == wanted }) person.tell("This message could not be opened.", isProblem = true) }
        firstUnread = first; isReady = true
    }
    DisposableEffect(id) { onDispose { desk.close(id) } }
    LifecycleResumeEffect(id) { desk.readShown(); onPauseOrDispose { } }
    Box(Modifier.fillMaxSize().background(ChatLook.low)) {
        when {
            chat != null && isReady && desk.isKnown(id) -> Room(person, chat, navigator, firstUnread, startsAtNew, wanted)
            chat != null && !isReady || chat == null && !desk.isReady -> Later { Box(Modifier.fillMaxSize(), Alignment.Center) { Waiting() } }
            chat != null -> Box(Modifier.fillMaxSize(), Alignment.Center) { Quiet(Icons.Offline, "This chat could not be loaded", desk.problem ?: "Check your connection.") { isReady = false; tries++ } }
            else -> Box(Modifier.fillMaxSize(), Alignment.Center) { Quiet(Icons.Message, "This chat is gone") }
        }
        if (chat == null || !isReady || !desk.isKnown(id)) GlassCircle(Icons.Left, "Back", Modifier.statusBarsPadding().padding(16.dp, 6.dp), Glassy.Clear, onClick = navigator::back)
    }
}

/** Mostly the talk is on the phone already, and the waiting is never seen. */
@Composable
private fun Later(content: @Composable () -> Unit) {
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(400); isShown = true }
    if (isShown) content()
}

@Composable
private fun Room(person: SignedIn, chat: Chat, navigator: Navigator, firstUnread: String?, startsAtNew: Boolean, wanted: String?) {
    val id = chat.id
    val desk = person.chats
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val behind = rememberHazeState()
    val view = LocalView.current
    val player = desk.player
    val draft = remember(id) { ChatDraft(desk.draft(id)) }
    val messages = desk.messages(id)
    // From the newest on: the list stands on its end, so the keyboard or an older page never moves what is being read.
    val faces by remember(id) { derivedStateOf { desk.faces(id) } }
    val trail = remember(id) { FaceTrail() }
    val lines = remember(messages, firstUnread) { ChatLine.lines(messages, firstUnread).asReversed() }
    val now by rememberUpdatedState(lines)
    var headHigh by remember { mutableIntStateOf(0) }
    var barHigh by remember { mutableIntStateOf(0) }
    var roomHigh by remember { mutableIntStateOf(0) }
    var isPlaced by remember { mutableStateOf(!startsAtNew) }
    var pressed by remember { mutableStateOf<PressedMessage?>(null) }
    var flashed by remember { mutableStateOf<String?>(null) }
    var chosen by remember { mutableStateOf<Set<String>?>(null) }
    var deleting by remember { mutableStateOf<Set<String>?>(null) }
    var forwarded by remember { mutableStateOf<List<ChatMessage>?>(null) }
    var search by remember { mutableStateOf<String?>(null) }
    var calendar by remember { mutableStateOf<LocalDate?>(null) }
    var viewed by remember { mutableStateOf<Pair<List<ChatMedia>, ChatMedia>?>(null) }
    val save = rememberSaver(person)

    DisposableEffect(id) { onDispose { desk.draft(if (draft.editing == null) draft.text else "", id) } }
    BackHandler(chosen != null) { chosen = null }
    BackHandler(search != null) { search = null }

    val isAtEnd by remember { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 60 * density.density } }
    // The room between the head and the writing bar.
    fun free() = (roomHigh - headHigh - barHigh).coerceAtLeast(0)
    LaunchedEffect(Unit) {
        if (!startsAtNew) return@LaunchedEffect
        snapshotFlow { roomHigh > 0 && headHigh > 0 && barHigh > 0 }.collect { if (it && !isPlaced) {
            val place = now.indexOfFirst { it == ChatLine.Unread }
            if (place >= 0) list.scrollToItem(place, -(free() - (40 * density.density).toInt()).coerceAtLeast(0))
            isPlaced = true
        } }
    }
    val last = messages.lastOrNull()
    var known by remember { mutableStateOf(last?.id) }
    LaunchedEffect(last?.id) {
        if (last?.id == known) return@LaunchedEffect
        known = last?.id
        // The new one is already in the list, so the end is one line further than it was.
        if (last?.from == desk.me || list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0)
    }
    LaunchedEffect(list) {
        snapshotFlow { val info = list.layoutInfo; (info.visibleItemsInfo.lastOrNull()?.index ?: 0) to info.totalItemsCount }.distinctUntilChanged().collect { (top, all) ->
            if (all > 0 && top > all - 10 && isPlaced && desk.hasMore(id)) launch { desk.older(id) }
        }
    }

    LaunchedEffect(draft.isRecording) { if (draft.isRecording) player.stop() }

    fun go(message: String) { scope.launch {
        // A pinned message or an answered one may be older than what is here.
        desk.reach(message, id)
        withFrameNanos { }
        val place = now.indexOfFirst { it.id == message }
        if (place < 0) return@launch
        val middle = -(free() / 2 - (30 * density.density).toInt()).coerceAtLeast(0)
        if (abs(place - list.firstVisibleItemIndex) > 40) list.scrollToItem(place, middle) else list.animateScrollToItem(place, middle)
        flashed = message
        delay(1_300)
        if (flashed == message) flashed = null
    } }
    /** The first message of a day goes under the head, also when it is older than what is here. */
    fun goDay(day: ChatDay) { scope.launch {
        desk.reach(day.message, id)
        withFrameNanos { }
        val line = now.indexOfFirst { it is ChatLine.Day && it.day == day.day }.takeIf { it >= 0 } ?: now.indexOfFirst { it.id == day.message }
        if (line < 0) return@launch person.tell("This day could not be opened. Check your connection.", isProblem = true)
        val top = -(free() - (44 * density.density).toInt()).coerceAtLeast(0)
        if (abs(line - list.firstVisibleItemIndex) > 25) list.scrollToItem(line, top) else list.animateScrollToItem(line, top)
    } }
    /** The day that stands under the head now. */
    fun dayHere(): LocalDate = list.layoutInfo.visibleItemsInfo.lastOrNull()?.let { now.getOrNull(it.index) }?.day ?: LocalDate.now(WorkspaceZone)
    fun react(emoji: String, message: String) { if (desk.chat(id)?.rules?.reactions != ChatRules.Reactions.None) desk.react(emoji, message, id) }
    // A photo waits a moment before it opens: a second tap makes it a heart.
    val taps = remember(id) { object { var opening: kotlinx.coroutines.Job? = null; var pill = -1_000L } }
    fun react(emoji: String, message: String, isPill: Boolean) { if (isPill) taps.pill = android.os.SystemClock.uptimeMillis(); react(emoji, message) }
    /** True when it has a heart now that it had not before. */
    fun heart(message: ChatMessage): Boolean {
        if (android.os.SystemClock.uptimeMillis() - taps.pill < 500) return false
        val had = message.reactions.any { it.emoji == HEART && desk.me in it.people }
        react(HEART, message.id)
        return !had
    }
    fun openMedia(media: ChatMedia, all: List<ChatMedia>) = openMedia(person, player, media) { viewed = all.filter { it.isSeen } to it }

    var isShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (wanted == null || isShown) return@LaunchedEffect
        isShown = true
        snapshotFlow { roomHigh > 0 && headHigh > 0 && barHigh > 0 }.first { it }
        go(wanted)
    }
    // An alert about a message, while this chat is open already.
    LaunchedEffect(navigator.chatMessage) {
        val next = navigator.chatMessage ?: return@LaunchedEffect
        if (navigator.top != Place.ChatRoom(id)) return@LaunchedEffect
        navigator.chatMessage = null
        scope.launch {
            snapshotFlow { roomHigh > 0 && headHigh > 0 && barHigh > 0 }.first { it }
            desk.reach(next, id)
            if (desk.messages(id).none { it.id == next }) person.tell("This message could not be opened.", isProblem = true) else go(next)
        }
    }
    LaunchedEffect(navigator.chatSearch) {
        if (navigator.chatSearch != id) return@LaunchedEffect
        navigator.chatSearch = null; search = ""
        // The search looks through the whole conversation.
        scope.launch { desk.reach(null, id) }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { roomHigh = it.height }) {
        LazyColumn(
            Modifier.fillMaxSize().tapHidesKeyboard(draft::rest).hazeSource(behind).graphicsLayer { alpha = if (isPlaced) 1f else 0f }.fadingBehind { if (search != null) Float.MAX_VALUE else (roomHigh - barHigh).toFloat() }, list,
            contentPadding = with(density) { PaddingValues(start = 16.dp, end = 16.dp, top = headHigh.toDp() + 8.dp, bottom = barHigh.toDp() + 8.dp) },
            reverseLayout = true, verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.Bottom),
        ) {
            items(lines, { it.id }, { it::class }) { line ->
                // A gliding face passes over the messages above it.
                val spot = remember { BubbleSpot() }
                Column(Modifier.zIndex(if (line is ChatLine.Said && line.message.id in faces) 1f else 0f).animateItem(fadeInSpec = tween(180), placementSpec = spring(.95f, 420f)).fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth()) { when (line) {
                        is ChatLine.Day -> DayCapsule(ChatWords.day(line.day), Modifier.align(Alignment.Center).padding(vertical = 6.dp)) { focus.clearFocus(); calendar = line.day }
                        ChatLine.Unread -> Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            Box(Modifier.weight(1f).height(1.dp).background(Viola.cream.copy(alpha = .25f)))
                            Text("Unread Messages", style = letters(13, FontWeight.SemiBold), color = Viola.cream)
                            Box(Modifier.weight(1f).height(1.dp).background(Viola.cream.copy(alpha = .25f)))
                        }
                        // An English sentence, also with Kurdish words inside.
                        is ChatLine.Note -> Words("\u200E" + line.message.text, Modifier.align(Alignment.Center).padding(horizontal = 40.dp, vertical = 5.dp).clip(RoundedCornerShape(14.dp)).background(ChatLook.other).padding(horizontal = 11.dp, vertical = 4.dp), letters(13, FontWeight.Medium), Color.White, align = TextAlign.Center)
                        is ChatLine.Said -> {
                            val one = line.message
                            val actions = remember(one, chat) { BubbleActions({ react(it, one.id, isPill = true) }, { desk.vote(it, one.id, id) }, ::go, { media ->
                                taps.opening?.cancel()
                                if (!media.isSeen || !one.takesReactions(chat)) openMedia(media, one.media) else taps.opening = scope.launch { delay(SECOND_TAP); openMedia(media, one.media) }
                            }) { openPlace(context, it, person) } }
                            MessageLine(
                                one, chat, desk.me, line.isFirst, one.replyTo?.let { desk.message(it, id) }, player, person.graph.tiles, flashed == one.id, chosen?.contains(one.id), pressed?.message?.id == one.id,
                                actions, spot,
                                canReply = chat.may(Chat.Right.Send, desk.me) && one.state == ChatMessage.State.Sent, onAgain = { desk.sendAgain(one.id, id) }, onReply = { draft.answer(one) },
                                onSecondTap = { taps.opening?.cancel() }, onHeart = { heart(one) }, onReactions = { focus.clearFocus(); pressed = PressedMessage(one, it, line.isFirst, isOnlyReactions = true) },
                                onHold = { focus.clearFocus(); pressed = PressedMessage(one, it, line.isFirst) }, onChoose = { chosen = chosen?.let { if (one.id in it) it - one.id else it + one.id } },
                            )
                        }
                    } }
                    if (line is ChatLine.Said) SeenFaces(faces[line.message.id].orEmpty(), chat, line.message.id, trail) { if (chosen == null) { view.tick(); focus.clearFocus(); pressed = PressedMessage(line.message, spot.frame, line.isFirst, isSeenList = true) } }
                    // No lines of their own: the places of the messages stay as they are.
                    if (line == lines.first()) DoingBubbles(desk.doing(chat))
                }
            }
            if (desk.hasMore(id)) item("older") { Box(Modifier.fillMaxWidth().height(34.dp), Alignment.Center) { Waiting() } }
        }

        CompositionLocalProvider(LocalBehind provides behind) {
            val unread = desk.chats.unread
            Column(
                Modifier.fillMaxWidth().onSizeChanged { headHigh = it.height }.chatGlass(RoundedCornerShape(bottomStart = ChatLook.round, bottomEnd = ChatLook.round)).statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
                Arrangement.spacedBy(10.dp),
            ) {
                val words = search
                if (words != null) SearchBar(words, messages, { search = it }, ::go, { focus.clearFocus(); calendar = dayHere() }) { focus.clearFocus(); search = null }
                else TitleBar(chat, desk.doing(chat).firstOrNull(), chosen?.size, unread, navigator::back, { chosen = null }, { navigator.open(Place.ChatInfo(id)) }) { navigator.chatSearch = id }
                if (words == null) PinBar(chat.pinned, ::go)
                if (words == null) SoundBar(player) { track -> view.tick(); if (track.chat == id) track.message?.let(::go) else navigator.sound(track) }
            }
            FloatingDay(list, now, headHigh, Modifier.align(Alignment.TopCenter)) { calendar = it }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                AnimatedVisibility(!isAtEnd && isPlaced, Modifier.align(Alignment.End).padding(end = 16.dp, bottom = 8.dp), scaleIn(initialScale = .5f) + fadeIn(), scaleOut(targetScale = .5f) + fadeOut()) {
                    GlassCircle(Icons.Down, "To the last message") { scope.launch { if (list.firstVisibleItemIndex > 30) list.scrollToItem(12); list.animateScrollToItem(0) } }
                }
                Box(Modifier.fillMaxWidth().onSizeChanged { barHigh = it.height }) {
                    val picked = chosen?.let { ids -> messages.filter { it.id in ids } }
                    when {
                        picked != null -> Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 8.dp), Arrangement.SpaceBetween) {
                            GlassCircle(Icons.Trash, "Delete", enabled = picked.isNotEmpty() && (chat.may(Chat.Right.Manage, desk.me) || picked.all { it.from == desk.me })) { deleting = chosen }
                            GlassCircle(Icons.Forward, "Forward", enabled = picked.isNotEmpty()) { forwarded = picked }
                        }
                        search != null -> Spacer(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).height(1.dp))
                        chat.may(Chat.Right.Send, desk.me) -> ChatComposer(person, chat, draft)
                        else -> Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp).heightIn(min = 48.dp).chatGlass(CircleShape), Alignment.Center) { Text("Only administrators can write here", style = letters(14), color = ChatLook.soft) }
                    }
                }
            }
        }
        pressed?.let { held ->
            PressMenu(held, chat, desk.me, held.message.replyTo?.let { desk.message(it, id) }, player, person, behind, onReact = { react(it, held.message.id) }, onClose = { pressed = null }) { act ->
                val one = held.message
                when (act) {
                    PressAct.Again -> desk.sendAgain(one.id, id)
                    PressAct.Reply -> draft.answer(one)
                    PressAct.Copy -> scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Message", one.text))) }
                    PressAct.Edit -> draft.edit(one)
                    PressAct.Pin -> desk.pin(one, id)
                    PressAct.Forward -> forwarded = listOf(one)
                    PressAct.Delete -> deleting = setOf(one.id)
                    PressAct.Select -> chosen = setOf(one.id)
                    PressAct.Save -> one.media.filter { it.isSeen && !it.isHere }.forEach { file -> person.workspace.file(file.address)?.let { save(it, file.name?.takeIf { '.' in it } ?: if (file.kind == ChatMedia.Kind.Video) "video.mp4" else "photo.jpg") } }
                }
            }
        }
    }
    calendar?.let { day -> ChatCalendar(desk, id, day, { calendar = null }) { calendar = null; search = null; goDay(it) } }
    viewed?.let { (all, first) -> ChatViewer(person, all, first) { viewed = null } }
    deleting?.let { gone ->
        Question(if (gone.size == 1) "Delete this message?" else "Delete ${gone.size} messages?", { Text("Nobody in this chat can see it any more.", color = ChatLook.soft) }, "Delete for everyone", isDanger = true, onNo = { deleting = null }) { deleting = null; chosen = null; desk.delete(gone, id) }
    }
    forwarded?.let { some ->
        ForwardSheet(person, some.size, { forwarded = null }) { to ->
            // The names are written down here, as the people of this chat may be unknown in the other one.
            val parcel = Parcel(some.map { it.copy(forwardedFrom = it.forwardedFrom ?: it.writer(chat)) })
            view.success()
            forwarded = null; chosen = null
            if (to.size == 1) { desk.parcels[to[0]] = parcel; if (to[0] != id) navigator.chat(to[0]) } else {
                for (one in to) desk.send(parcel, one) { it.forwardedFrom.orEmpty() }
                person.tell("Forwarded to ${to.size} chats.")
            }
        }
    }
}

/** Sound plays where it is, pictures and films go to [onSeen], and a file opens in the app made for it. */
internal fun openMedia(person: SignedIn, player: ChatPlayer, media: ChatMedia, onSeen: (ChatMedia) -> Unit) = when (media.kind) {
    ChatMedia.Kind.Photo, ChatMedia.Kind.Video -> onSeen(media)
    ChatMedia.Kind.Voice, ChatMedia.Kind.Music -> player.press(media)
    ChatMedia.Kind.File -> {
        val address = if (media.isHere) null else person.workspace.file(media.address)
        if (address != null) person.openFile(address, media.name ?: "file") else person.tell("This file is still on its way.")
    }
}

private fun openPlace(context: android.content.Context, spot: ChatSpot, person: SignedIn) {
    val address = Uri.parse("https://www.google.com/maps/search/?api=1&query=${spot.latitude},${spot.longitude}")
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, address).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { person.tell("The map could not be opened.", isProblem = true) }
}

@Composable
internal fun DayCapsule(text: String, modifier: Modifier = Modifier, isFloating: Boolean = false, onClick: () -> Unit = {}) {
    val view = LocalView.current
    Text(text, modifier.then(if (isFloating) Modifier.chatGlass(CircleShape) else Modifier.clip(CircleShape).background(ChatLook.other)).clickable(onClickLabel = "Go to a day", role = Role.Button) { view.tick(); onClick() }.semantics { contentDescription = "Go to a day"; stateDescription = text }.padding(horizontal = 14.dp, vertical = 6.dp), style = letters(13, FontWeight.SemiBold), color = Color.White, maxLines = 1)
}

private val ChatLine.day: LocalDate? get() = when (this) { is ChatLine.Day -> day; is ChatLine.Said -> message.at.atZone(WorkspaceZone).toLocalDate(); is ChatLine.Note -> message.at.atZone(WorkspaceZone).toLocalDate(); else -> null }

/** The day of what is read, while a finger moves the messages. */
@Composable
private fun FloatingDay(list: LazyListState, lines: List<ChatLine>, headHigh: Int, modifier: Modifier, onPress: (LocalDate) -> Unit) {
    val now by rememberUpdatedState(lines)
    val high by rememberUpdatedState(headHigh)
    val day by remember(list) { derivedStateOf {
        val info = list.layoutInfo
        // Counted from below: the last one that begins under the head.
        val top = info.visibleItemsInfo.lastOrNull { info.viewportSize.height - it.offset - info.beforeContentPadding > high } ?: return@derivedStateOf null
        // The day's own line is enough while it can be seen.
        now.getOrNull(top.index)?.takeIf { it !is ChatLine.Day }?.day
    } }
    var shown by remember { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(list.isScrollInProgress, day) { if (list.isScrollInProgress && list.firstVisibleItemIndex > 0) shown = day else { delay(1_600); shown = null } }
    val light by animateFloatAsState(if (shown != null) 1f else 0f, tween(if (shown != null) 150 else 500), label = "day")
    var kept by remember { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(shown) { shown?.let { kept = it } }
    val said = kept
    if (light > 0f && said != null) DayCapsule(ChatWords.day(said), modifier.offset { IntOffset(0, headHigh + 8.dp.roundToPx()) }.graphicsLayer { alpha = light }, isFloating = true) { onPress(said) }
}

/** The picture and the name with who is here in the middle, the way back on the left, the search on the right. */
@Composable
private fun TitleBar(chat: Chat, doing: ChatDoing.Group?, chosen: Int?, unread: Int, onBack: () -> Unit, onCancel: () -> Unit, onInfo: () -> Unit, onSearch: () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    if (chosen != null) GlassWord("Cancel", look = Glassy.OnGlass, color = Viola.cream, onClick = onCancel) else Box {
        GlassCircle(Icons.Left, "Back", look = Glassy.OnGlass, onClick = onBack)
        if (unread > 0) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-3).dp).defaultMinSize(20.dp, 20.dp).clip(CircleShape).background(Viola.cream).padding(horizontal = 5.dp).clearAndSetSemantics {}, Alignment.Center) { Text("$unread", style = letters(12, FontWeight.SemiBold), color = Viola.onCream, maxLines = 1) }
    }
    Row(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onInfo).semantics(true) {}, Arrangement.spacedBy(11.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        ChatFace(chat, 48.dp)
        Column(Modifier.weight(1f, fill = false), Arrangement.spacedBy(1.dp)) {
            Words(chat.name, style = letters(22, FontWeight.SemiBold), color = Color.White, maxLines = 1)
            if (chosen == null && doing != null) DoingLine(doing, 14f) else Text(if (chosen != null) "$chosen selected" else chat.crowd, style = letters(14), color = ChatLook.soft, maxLines = 1)
        }
    }
    if (chosen == null) GlassCircle(Icons.Search, "Search", look = Glassy.OnGlass, onClick = onSearch)
}

@Composable
private fun PinBar(pins: List<ChatMessage>, onGo: (String) -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    var hidden by remember { mutableStateOf(emptyList<String>()) }
    if (pins.isEmpty() || hidden == pins.map { it.id }) return
    val place = pins.lastIndex - step % pins.size
    val one = pins[place]
    Row(Modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(ChatLook.onGlass).clickable(role = Role.Button) { onGo(one.id); step++ }.padding(start = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.width(2.5.dp).fillMaxHeight().padding(vertical = 8.dp), Arrangement.spacedBy(2.dp)) { for (pin in pins.takeLast(4)) Box(Modifier.weight(1f).fillMaxWidth().clip(CircleShape).background(Viola.cream.copy(alpha = if (pin.id == one.id) 1f else .35f))) }
        one.media.firstOrNull { it.isSeen }?.let { ChatPicture(it.preview ?: it.address, Modifier.size(34.dp).clip(RoundedCornerShape(6.dp))) }
        Column(Modifier.weight(1f)) {
            Text("Pinned Message" + if (pins.size > 1) " #${place + 1}" else "", style = letters(14.5f, FontWeight.Medium), color = Color.White, maxLines = 1)
            Words(one.summary, style = letters(14), color = ChatLook.soft, maxLines = 1)
        }
        Box(Modifier.size(48.dp).clickable(role = Role.Button) { hidden = pins.map { it.id } }.semantics { contentDescription = "Hide" }, Alignment.Center) { Icon(Icons.Close, null, Modifier.size(17.dp), Color.White) }
    }
}

@Composable
private fun SearchBar(words: String, messages: List<ChatMessage>, onChange: (String) -> Unit, onGo: (String) -> Unit, onDays: () -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    var hit by remember { mutableIntStateOf(0) }
    val found = remember(words, messages) { if (words.isBlank()) emptyList() else messages.filter { !it.isNote && (it.text.contains(words.trim(), true) || it.poll?.question?.contains(words.trim(), true) == true) } }
    fun move(by: Int) { if (found.isNotEmpty()) { hit = (hit + by).mod(found.size); onGo(found[found.lastIndex - hit].id) } }
    LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }
    LaunchedEffect(words) { hit = 0; delay(200); move(0) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape).background(ChatLook.onGlass).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(Icons.Search, null, Modifier.size(18.dp), ChatLook.soft)
            ChatField(words, "Search here", onChange, Modifier.weight(1f), letters(16), most = 80, action = ImeAction.Search, focus = focus) { move(0) }
            if (words.isNotBlank()) Text(if (found.isEmpty()) "None" else "${hit + 1} of ${found.size}", style = letters(14), color = ChatLook.soft, maxLines = 1)
        }
        // Before anything is typed, a day can be chosen in place of words.
        if (words.isBlank()) GlassCircle(Icons.Calendar, "Go to a day", look = Glassy.OnGlass, onClick = onDays) else {
        GlassCircle(Icons.Expand, "Earlier one", look = Glassy.OnGlass, enabled = found.size > 1) { move(1) }
        GlassCircle(Icons.Down, "Later one", look = Glassy.OnGlass, enabled = found.size > 1) { move(-1) }
        }
        GlassCircle(Icons.Close, "Close the search", look = Glassy.OnGlass, onClick = onClose)
    }
}

private fun ChatMessage.takesReactions(chat: Chat) = state == ChatMessage.State.Sent && chat.rules.reactions != ChatRules.Reactions.None

/** A held finger, also over a button or a link inside. What is under it is then not pressed any more. */
private fun Modifier.held(isOn: Boolean, onHold: () -> Unit): Modifier = if (!isOn) this else pointerInput(onHold) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val isHeld = try {
            withTimeout(320) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val one = event.changes.firstOrNull { it.id == down.id }
                    if (one == null || !one.pressed || (one.position - down.position).getDistance() > viewConfiguration.touchSlop || event.changes.size > 1) break
                }
                false
            }
        } catch (_: PointerEventTimeoutCancellationException) { true }
        if (!isHeld) return@awaitEachGesture
        onHold()
        while (true) { val event = awaitPointerEvent(PointerEventPass.Initial); event.changes.forEach { it.consume() }; if (event.changes.none { it.pressed }) break }
    }
}

/** Small round pictures at the right edge: how far each of the others has read. */
@Composable
private fun SeenFaces(people: List<Int>, chat: Chat, message: String, trail: FaceTrail, onPress: () -> Unit) {
    AnimatedVisibility(people.isNotEmpty(), Modifier.fillMaxWidth(), enter = expandVertically(clip = false), exit = shrinkVertically(clip = false)) {
        // While the row closes its faces are on their way to the next message, or already there.
        var shown by remember { mutableStateOf(people) }
        if (people.isNotEmpty()) shown = people
        val names = shown.mapNotNull { chat.person(it)?.name }.joinToString(", ")
        Row(Modifier.fillMaxWidth().padding(top = 5.dp).wrapContentWidth(Alignment.End).clickable(remember { MutableInteractionSource() }, null, onClick = onPress).clearAndSetSemantics { contentDescription = "Seen by $names"; role = Role.Button; onClick("Who has seen it") { onPress(); true } }, Arrangement.spacedBy(3.dp, Alignment.End), Alignment.CenterVertically) {
            if (shown.size > MOST_FACES) Text("+${shown.size - MOST_FACES}", Modifier.padding(end = 2.dp), style = letters(11, FontWeight.Medium), color = ChatLook.soft)
            for (id in shown.takeLast(MOST_FACES)) key(id) { com.violakrd.workspace.ui.parts.Portrait(chat.person(id)?.photo, chat.person(id)?.name.orEmpty(), 17.dp, Modifier.alpha(if (id in people) 1f else 0f).glides(id, message, trail), ring = Color.Transparent, fill = androidx.compose.ui.graphics.lerp(ChatLook.name(id), Color.Black, .4f)) }
        }
    }
}
private const val MOST_FACES = 8

/** A bubble in its place: pulled to the left for an answer, held for the menu. */
@Composable
private fun MessageLine(
    message: ChatMessage, chat: Chat, me: Int, isFirst: Boolean, quoted: ChatMessage?, player: ChatPlayer, tiles: okhttp3.OkHttpClient, isFlashed: Boolean, isChosen: Boolean?, isLifted: Boolean,
    actions: BubbleActions, spot: BubbleSpot, canReply: Boolean, onAgain: () -> Unit, onReply: () -> Unit,
    onSecondTap: () -> Unit, onHeart: () -> Boolean, onReactions: (Rect) -> Unit, onHold: (Rect) -> Unit, onChoose: () -> Unit,
) {
    val isMine = message.from == me
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    val far = with(LocalDensity.current) { 56.dp.toPx() }
    var hearts by remember { mutableIntStateOf(0) }
    val canReact = message.takesReactions(chat) && isChosen == null
    val hold by rememberUpdatedState(onHold)
    val press = remember { { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); hold(spot.frame) } }
    val light by animateFloatAsState(if (isFlashed) .16f else 0f, tween(if (isFlashed) 250 else 600), label = "flash")
    Box(
        Modifier.fillMaxWidth().padding(top = if (isFirst) 5.dp else 0.dp).background(Viola.cream.copy(alpha = light), RoundedCornerShape(24.dp)).draggable(
            rememberDraggableState { by ->
                val to = (pull.value + if (pull.value < -far) by * .2f else by).coerceAtMost(0f)
                if (pull.value > -far && to <= -far) view.tick()
                scope.launch { pull.snapTo(to) }
            }, Orientation.Horizontal, enabled = canReply && isChosen == null, onDragStopped = { if (pull.value <= -far) onReply(); pull.animateTo(0f, spring(.7f, 500f)) },
        ).semantics { if (isChosen == null) customActions = listOfNotNull(CustomAccessibilityAction("More") { hold(spot.frame); true }, if (canReply) CustomAccessibilityAction("Reply") { onReply(); true } else null, if (canReact) CustomAccessibilityAction("Heart") { onHeart(); true } else null) },
    ) {
        Row(Modifier.fillMaxWidth().offset { IntOffset(pull.value.roundToInt(), 0) }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (isChosen != null) Choice(isChosen)
            Column(Modifier.weight(1f).padding(start = if (isMine) 48.dp else 0.dp, end = if (isMine) 0.dp else 48.dp), Arrangement.spacedBy(4.dp), if (isMine) Alignment.End else Alignment.Start) {
                // Once I reacted, my reaction under the picture is enough.
                val hasKey = canReact && message.media.any { it.isSeen } && message.reactions.none { me in it.people }
                Box(Modifier.padding(bottom = if (hasKey) 20.dp else 0.dp)) {
                ChatBubble(
                    message, chat, me, isFirst, quoted, player, tiles, actions,
                    Modifier.onGloballyPositioned { val at = it.positionInWindow(); spot.frame = Rect(at, Offset(at.x + it.size.width, at.y + it.size.height)) }.graphicsLayer { alpha = if (isLifted) 0f else 1f }.held(isChosen == null, press)
                        .twice(canReact, onSecondTap) { view.tick(); if (onHeart()) hearts++ },
                )
                HeartBurst(hearts, Modifier.align(Alignment.Center))
                // It hangs at the corner, away from the time that stands on the picture.
                if (hasKey && !isLifted) ReactKey(Modifier.align(if (isMine) Alignment.BottomStart else Alignment.BottomEnd).offset(x = if (isMine) 6.dp else (-6).dp, y = 21.dp)) { onReactions(spot.frame) }
                }
                if (message.state == ChatMessage.State.Failed) Row(Modifier.heightIn(min = 40.dp).clickable(role = Role.Button, onClick = onAgain).padding(horizontal = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Icon(Icons.Refresh, null, Modifier.size(14.dp), Viola.late); Text("Not sent. Send again", style = letters(13, FontWeight.Medium), color = Viola.late)
                }
            }
        }
        if (pull.value < 0f) Box(Modifier.align(Alignment.CenterEnd).graphicsLayer { val part = (-pull.value / far).coerceIn(0f, 1f); alpha = part; scaleX = part; scaleY = part }.size(32.dp).clip(CircleShape).background(Color(0x2EFFFFFF)), Alignment.Center) { Icon(Icons.Reply, null, Modifier.size(17.dp), Color.White) }
        if (isChosen != null) Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, null, role = Role.Checkbox, onClick = onChoose).semantics { selected = isChosen; contentDescription = "Select" })
    }
}
