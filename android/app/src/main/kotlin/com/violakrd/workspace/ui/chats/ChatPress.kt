package com.violakrd.workspace.ui.chats

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.clients.ZoomPicture
import com.violakrd.workspace.ui.parts.Player
import com.violakrd.workspace.ui.parts.rememberSaver
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal enum class PressAct { Again, Reply, Copy, Edit, Pin, Forward, Delete, Select, Save }

/** The message lifted off the page, with reactions over it and what can be done under it. */
@Composable
internal fun PressMenu(held: PressedMessage, chat: Chat, me: Int, quoted: ChatMessage?, player: ChatPlayer, person: SignedIn, behind: HazeState, onReact: (String) -> Unit, onClose: () -> Unit, onAct: (PressAct) -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val open = remember { Animatable(0f) }
    val book = remember { Animatable(0f) }
    var isBook by remember { mutableStateOf(false) }
    var isSeenList by remember { mutableStateOf(false) }
    var origin by remember { mutableFloatStateOf(0f) }
    var high by remember { mutableIntStateOf(0) }
    var menuHigh by remember { mutableIntStateOf(0) }
    val one = held.message
    val isMine = one.from == me
    LaunchedEffect(Unit) { open.animateTo(1f, spring(.8f, 420f)) }
    LaunchedEffect(isBook) { book.animateTo(if (isBook) 1f else 0f, spring(.9f, 420f)) }
    fun finish(what: () -> Unit = {}) { scope.launch { open.animateTo(0f, tween(170)); onClose(); what() } }
    BackHandler { finish() }

    val bars = WindowInsets.safeDrawing.asPaddingValues()
    // Everything fits between the edges; a very tall message goes under its menu.
    fun top(): Int = with(density) {
        val over = (50 + 262 * book.value).dp.roundToPx() + 10.dp.roundToPx()
        val upper = bars.calculateTopPadding().roundToPx() + 8.dp.roundToPx() + over
        val lowest = high - bars.calculateBottomPadding().roundToPx() - 8.dp.roundToPx() - held.frame.height.roundToInt() - if (isBook) 0 else menuHigh + 10.dp.roundToPx()
        val start = (held.frame.top - origin).roundToInt()
        val end = start.coerceAtLeast(upper).coerceAtMost(maxOf(upper, lowest))
        (start + (end - start) * open.value).roundToInt()
    }
    val pivot = if (isMine) 1f else 0f
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow().y; high = it.size.height }.semantics { isTraversalGroup = true }) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = open.value.coerceIn(0f, 1f) }.chatGlass(RectangleShape, behind, hasRim = false).background(Color(0x8C000000)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close") { finish() }.semantics { contentDescription = "Close" })
        with(density) {
            Box(Modifier.offset { IntOffset(held.frame.left.roundToInt(), top()) }.size(held.frame.width.toDp() + 1.dp, held.frame.height.toDp() + 1.dp).graphicsLayer { val size = .97f + .03f * open.value; scaleX = size; scaleY = size }) {
                ChatBubble(one, chat, me, held.isFirst, quoted, player, person.graph.tiles, BubbleActions())
                Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
            }
        }
        if (!isSeenList && chat.rules.reactions != ChatRules.Reactions.None && one.state == ChatMessage.State.Sent) Box(
            Modifier.fillMaxWidth().offset { IntOffset(0, top() - (60 + 262 * book.value).dp.roundToPx()) }.padding(horizontal = 12.dp).graphicsLayer { alpha = open.value.coerceIn(0f, 1f); scaleX = .4f + .6f * open.value; scaleY = scaleX; transformOrigin = TransformOrigin(pivot, 1f) },
            if (isMine) Alignment.TopEnd else Alignment.TopStart,
        ) {
            val glass = Modifier.clip(RoundedCornerShape(25.dp)).background(Color(0xF23A3324))
            if (isBook) EmojiPanel(glass.size(330.dp, 312.dp)) { finish { onReact(it) } } else Row(glass.height(50.dp).padding(start = 6.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                for (emoji in EmojiBook.quick) {
                    val isChosen = one.reactions.any { it.emoji == emoji && me in it.people }
                    Box(Modifier.size(40.dp, 44.dp).clip(CircleShape).background(if (isChosen) Color(0x33FFFFFF) else Color.Transparent).clickable(role = Role.Button) { finish { onReact(emoji) } }.semantics { selected = isChosen }, Alignment.Center) { Text(emoji, fontSize = 26.sp, color = Color.White) }
                }
                if (chat.rules.reactions == ChatRules.Reactions.All) Box(Modifier.padding(start = 4.dp).size(40.dp).clip(CircleShape).clickable(role = Role.Button) { isBook = true }.semantics { contentDescription = "More" }, Alignment.Center) {
                    Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0x29FFFFFF)), Alignment.Center) { Icon(Icons.Down, null, Modifier.size(16.dp), Color.White) }
                }
            }
        }
        if (!isBook && !held.isOnlyReactions) Box(
            Modifier.fillMaxWidth().offset { IntOffset(0, minOf(top() + held.frame.height.roundToInt() + 10.dp.roundToPx(), high - bars.calculateBottomPadding().roundToPx() - menuHigh - 8.dp.roundToPx())) }.padding(horizontal = 12.dp)
                .graphicsLayer { alpha = open.value.coerceIn(0f, 1f); scaleX = .3f + .7f * open.value; scaleY = scaleX; transformOrigin = TransformOrigin(pivot, 0f) },
            if (isMine) Alignment.TopEnd else Alignment.TopStart,
        ) {
            Column(Modifier.onSizeChanged { menuHigh = it.height }.width(250.dp).clip(RoundedCornerShape(26.dp)).background(Color(0xF23A3324)).padding(vertical = 8.dp)) {
                if (isSeenList) SeenList(one, chat) { isSeenList = false } else Actions(one, chat, me, { isSeenList = true }) { act -> finish { onAct(act) } }
            }
        }
    }
}

@Composable
private fun Actions(one: ChatMessage, chat: Chat, me: Int, onSeen: () -> Unit, onAct: (PressAct) -> Unit) {
    val isMine = one.from == me
    val isSent = one.state == ChatMessage.State.Sent
    if (isMine && one.seen.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onSeen).padding(horizontal = 18.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Box(Modifier.width(24.dp), Alignment.Center) { Ticks(one, Color.White) }
            Text("${one.seen.size} Seen", Modifier.weight(1f), style = letters(17), color = Color.White)
            Faces(one.seen.keys.sorted().take(3), chat, 24.dp, 8.dp)
        }
        Line()
    }
    @Composable fun Row(title: String, icon: ImageVector, act: PressAct, color: Color = Color.White) = MenuRow(title, icon, color) { onAct(act) }
    if (one.state == ChatMessage.State.Failed) Row("Send again", Icons.Refresh, PressAct.Again)
    if (isSent && chat.may(Chat.Right.Send, me)) Row("Reply", Icons.Reply, PressAct.Reply)
    if (one.text.isNotEmpty()) Row("Copy", Icons.Copy, PressAct.Copy)
    if (isSent && isMine && one.text.isNotEmpty() && one.forwardedFrom == null) Row("Edit", Icons.Compose, PressAct.Edit)
    if (isSent && chat.may(Chat.Right.Pin, me)) Row(if (one.isPinned) "Unpin" else "Pin", if (one.isPinned) Icons.NeedleOff else Icons.Needle, PressAct.Pin)
    val kinds = one.media.filter { it.isSeen && !it.isHere }.map { it.kind }.toSet()
    if (kinds.isNotEmpty()) Row(if (kinds.size > 1) "Save All" else if (ChatMedia.Kind.Video in kinds) "Save Video" else "Save Image", Icons.Download, PressAct.Save)
    if (isSent) Row("Forward", Icons.Forward, PressAct.Forward)
    if (isMine || chat.may(Chat.Right.Manage, me)) Row("Delete", Icons.Trash, PressAct.Delete, Viola.late)
    Line()
    Row("Select", Icons.Done, PressAct.Select)
}

@Composable
private fun MenuRow(title: String, icon: ImageVector, color: Color, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Box(Modifier.width(24.dp), Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), color) }
    Text(title, style = letters(17), color = color, maxLines = 1)
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp).height(1.dp).background(Color(0x1FFFFFFF)))

@Composable
private fun SeenList(one: ChatMessage, chat: Chat, onBack: () -> Unit) {
    MenuRow("Back", Icons.Back, Color.White, onBack)
    Line()
    LazyColumn(Modifier.heightIn(max = 300.dp)) {
        items(one.seen.entries.sortedByDescending { it.value }.map { it.key to it.value }, { it.first }) { (id, at) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 18.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
                val name = chat.person(id)?.name ?: "Somebody"
                PersonFace(chat.person(id), name, 32.dp, Modifier.clearAndSetSemantics {})
                Column(Modifier.weight(1f)) {
                    Words(name, style = letters(16), color = Color.White, maxLines = 1)
                    Text("${ChatWords.day(at.atZone(WorkspaceZone).toLocalDate()).lowercase()} at ${ChatWords.time(at)}", style = letters(13), color = ChatLook.soft)
                }
                for (emoji in one.reactionsOf(id)) Text(emoji, fontSize = 21.sp, color = Color.White)
            }
        }
    }
}

/** Pictures and films of a chat on the whole screen. A swipe leads to the next one. */
@Composable
internal fun ChatViewer(person: SignedIn, all: List<ChatMedia>, first: ChatMedia, onClose: () -> Unit) {
    val pager = rememberPagerState(all.indexOfFirst { it.id == first.id }.coerceAtLeast(0)) { all.size }
    val save = rememberSaver(person)
    var closeUp by remember { mutableStateOf(false) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !closeUp, key = { all[it].id }) { place ->
                val one = all[place]
                val isShown = pager.settledPage == place
                val address = if (one.isHere) one.address else person.workspace.file(one.address)?.toString()
                if (one.kind == ChatMedia.Kind.Photo) ZoomPicture(address, "Photo", isShown) { closeUp = it }
                else if (isShown && address != null) Player(address, person.graph.downloads.streams, isFilm = true, name = "Video") { person.workspace.file(one.address)?.let { person.openFile(it, one.name ?: "video.mp4") } }
            }
            val one = all[pager.currentPage]
            Row(Modifier.fillMaxWidth().background(Color(0x66000000)).statusBarsPadding().padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                GlassCircle(Icons.Close, "Close", look = Glassy.OnGlass, onClick = onClose)
                Text(if (all.size > 1) "${pager.currentPage + 1} of ${all.size}" else "", Modifier.weight(1f), style = letters(15, FontWeight.Medium), color = Color.White)
                if (!one.isHere) GlassCircle(Icons.Download, "Save", look = Glassy.OnGlass) { person.workspace.file(one.address)?.let { save(it, one.name?.takeIf { name -> '.' in name } ?: if (one.kind == ChatMedia.Kind.Photo) "photo.jpg" else "video.mp4") } }
            }
        }
    }
}
