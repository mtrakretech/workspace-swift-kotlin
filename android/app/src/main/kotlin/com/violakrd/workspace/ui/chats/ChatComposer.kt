package com.violakrd.workspace.ui.chats

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.success
import com.violakrd.workspace.ui.spaces.MenuItem
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.clearAndSetSemantics

/** What is being written, and to what it belongs. */
@Stable
internal class ChatDraft(text: String = "") {
    var text by mutableStateOf(text)
    var reply: ChatMessage? by mutableStateOf(null)
        private set
    var editing: ChatMessage? by mutableStateOf(null)
        private set
    /** Goes up when the field should be written in. */
    var calls by mutableIntStateOf(0)
        private set

    /** Goes up when the writing rests, as after a tap beside the field. */
    var rests by mutableIntStateOf(0)
        private set
    fun rest() { rests++ }
    /** A voice message that is being heard would be recorded too. */
    var isRecording by mutableStateOf(false)

    fun answer(one: ChatMessage) { if (editing != null) text = ""; reply = one; editing = null; calls++ }
    fun edit(one: ChatMessage) { reply = null; editing = one; text = one.text; calls++ }
    fun letGo() { if (editing != null) text = ""; reply = null; editing = null }
}

/** The plus, the words and the emoji in one field, the arrow or the microphone beside it. */
@Composable
internal fun ChatComposer(person: SignedIn, chat: Chat, draft: ChatDraft) {
    val desk = person.chats
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val field = remember { FocusRequester() }
    val recorder = remember { ChatRecorder(context, scope) }
    var isEmoji by remember { mutableStateOf(false) }
    var isAttaching by remember { mutableStateOf(false) }
    val hold = remember { VoiceHold() }
    var isLocked by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    var slide by remember { mutableStateOf(Offset.Zero) }
    val words = draft.text.trim()
    val parcel = desk.parcels[chat.id]
    val canSend = words.isNotEmpty() || parcel != null
    val canMedia = chat.may(Chat.Right.SendMedia, desk.me)

    fun write(text: String) {
        val isNew = text != draft.text
        draft.text = text
        // The others see that something is being written.
        if (isNew) desk.writes(text.isNotBlank() && draft.editing == null, chat.id)
    }
    fun send(message: ChatMessage) {
        desk.send(message.copy(from = desk.me, replyTo = draft.reply?.id), chat.id)
        draft.letGo()
    }
    fun send() {
        draft.editing?.let { one -> if (words.isNotEmpty() && words != one.text) desk.rewrite(one.id, words, chat.id); return draft.letGo() }
        if (words.isNotEmpty()) send(ChatMessage(from = desk.me, text = words))
        draft.text = ""
        if (parcel != null) desk.send(parcel, chat.id) { it.forwardedFrom.orEmpty() }
    }
    fun giveUp() { hold.end(); isLocked = false; slide = Offset.Zero; draft.isRecording = false }
    fun stop(keeps: Boolean) {
        // A finger that is still on it after a slide must not begin anew.
        if (hold.isLocked) hold.end()
        isLocked = false; slide = Offset.Zero; draft.isRecording = false
        recorder.finish(keeps) { voice ->
            if (voice != null) return@finish send(ChatMessage(from = desk.me, media = listOf(voice)))
            desk.say(null, chat.id)
            if (keeps) hint = "Hold a little longer to record"
        }
    }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { if (it) hint = "Now press or hold to record" else person.tell("Allow the microphone in Settings to record.", isProblem = true) }
    fun begin() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { giveUp(); return ask.launch(Manifest.permission.RECORD_AUDIO) }
        view.success()
        draft.isRecording = true
        recorder.start { giveUp(); person.tell("The microphone cannot be used now.", isProblem = true) }
    }
    fun obey(act: VoiceHold.Act?) {
        when (act) {
            VoiceHold.Act.Start -> begin()
            VoiceHold.Act.Send -> stop(true)
            VoiceHold.Act.Cancel -> stop(false)
            VoiceHold.Act.Lock -> { slide = Offset.Zero; isLocked = true; view.success() }
            null -> {}
        }
    }

    DisposableEffect(recorder) { onDispose { recorder.finish(false) } }
    LaunchedEffect(draft.calls) { if (draft.calls > 0) { isEmoji = false; delay(60); runCatching { field.requestFocus() }; keyboard?.show() } }
    LaunchedEffect(draft.rests) { isEmoji = false }
    // The others see that a voice message is being recorded.
    LaunchedEffect(recorder.isOn) { while (recorder.isOn) { desk.say(ChatDoing.What.Recording, chat.id); delay(ChatDoing.RENEWAL) } }
    LaunchedEffect(hint) { if (hint != null) { delay(1_800); hint = null } }
    BackHandler(isEmoji) { isEmoji = false }
    BackHandler(recorder.isOn) { stop(false) }

    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).padding(top = 6.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
        // Who can be meant by the "@…" at the end of the words.
        val called = remember(draft.text, chat.people) { ChatCall.offers(draft.text, chat.people, desk.me) }
        if (called.isNotEmpty() && !recorder.isOn) LazyColumn(Modifier.padding(horizontal = 16.dp).fillMaxWidth().heightIn(max = 225.dp).chatGlass(RoundedCornerShape(22.dp))) {
            items(called, { it.id }) { one ->
                Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(role = Role.Button) { draft.text = ChatCall.filled(draft.text, one) }.padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    PersonFace(one, one.name, 34.dp, Modifier.clearAndSetSemantics {})
                    Words(one.name, Modifier.weight(1f), letters(16, FontWeight.Medium), Color.White, 1)
                    val tag = one.tag ?: if (one.isClient) "Client" else null
                    if (tag != null) Text(tag, style = letters(14), color = ChatLook.soft, maxLines = 1)
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
            if (recorder.isOn) Recording(recorder, isLocked, slide.x, Modifier.weight(1f)) { stop(false) } else {
                if (canMedia) GlassCircle(Icons.Plus, "Attach") { focus.clearFocus(); isEmoji = false; isAttaching = true }
                Column(Modifier.weight(1f).chatGlass(RoundedCornerShape(22.dp)).animateContentSize()) {
                    val one = draft.editing ?: draft.reply
                    if (one != null) DraftBar(if (draft.editing == null) Icons.Reply else Icons.Pencil, if (draft.editing == null) "Reply to ${desk.nameOf(one, chat)}" else "Edit Message", one.summary, draft::letGo)
                    else if (parcel != null) Box {
                        var menu by remember { mutableStateOf(false) }
                        DraftBar(
                            Icons.Forward, if (parcel.messages.size == 1) "Forward Message" else "Forward ${parcel.messages.size} Messages",
                            if (parcel.hidesNames) "The sender's name is hidden" else "From: " + parcel.messages.mapNotNull { it.forwardedFrom }.distinct().sorted().joinToString(", "), { desk.parcels.remove(chat.id) },
                        ) { menu = true }
                        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(22.dp), containerColor = ChatLook.cards[0]) {
                            MenuItem(if (parcel.hidesNames) "Show the sender's name" else "Hide the sender's name", Icons.People) { menu = false; desk.parcels[chat.id] = parcel.copy(hidesNames = !parcel.hidesNames) }
                            MenuItem("Do not forward", Icons.Close, Viola.late) { menu = false; desk.parcels.remove(chat.id) }
                        }
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        ChatField(draft.text, "Type something", ::write, Modifier.weight(1f).padding(start = 16.dp, top = 11.dp, bottom = 11.dp).onFocusChanged { if (it.isFocused) isEmoji = false }, lines = 8, focus = field)
                        Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) {
                            if (isEmoji) { isEmoji = false; runCatching { field.requestFocus() }; keyboard?.show() } else { focus.clearFocus(); isEmoji = true }
                        }.semantics { contentDescription = if (isEmoji) "Keyboard" else "Emoji" }, Alignment.Center) { Icon(if (isEmoji) Icons.Keyboard else Icons.Smile, null, Modifier.size(23.dp), ChatLook.soft) }
                    }
                }
            }
            if (canSend && !recorder.isOn) GlassCircle(if (draft.editing == null) Icons.Up else Icons.Check, if (draft.editing == null) "Send" else "Save", look = Glassy.Main, enabled = draft.editing == null || words.isNotEmpty(), onClick = ::send)
            else if (isLocked) GlassCircle(Icons.Send, "Send", look = Glassy.Main) { stop(true) }
            else if (canMedia) Box {
                hint?.let { Text(it, Modifier.align(Alignment.TopEnd).wrapContentSize(Alignment.BottomEnd, unbounded = true).offset(y = (-48).dp).clip(CircleShape).background(ChatLook.cards[1]).padding(horizontal = 14.dp, vertical = 8.dp), style = letters(14), color = Color.White, maxLines = 1) }
                if (recorder.isOn) Box(Modifier.align(Alignment.TopCenter).wrapContentSize(unbounded = true).offset { IntOffset(0, (-84).dp.roundToPx() + (slide.y.coerceAtMost(0f) * .2f).roundToInt()) }.size(40.dp, 58.dp).clip(CircleShape).background(ChatLook.cards[0]), Alignment.Center) { Icon(Icons.Unlock, null, Modifier.size(18.dp), Color.White) }
                // It records from the touch on. Held it ends with the finger, after a short press it goes on by itself. To the left throws it away, up keeps it going too.
                Box(
                    Modifier.offset { if (recorder.isOn) IntOffset((slide.x.coerceAtMost(0f) * .6f).roundToInt(), (slide.y.coerceAtMost(0f) * .6f).roundToInt()) else IntOffset.Zero }.size(ChatLook.key)
                        .then(if (recorder.isOn) Modifier.drawBehind { drawCircle(Viola.cream.copy(alpha = .3f), size.width * (.95f + recorder.loudness * .4f)); drawCircle(Viola.cream, size.width * .85f) } else Modifier.chatGlass(CircleShape))
                        .pointerInput(chat.id) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                obey(hold.down())
                                var last = down.uptimeMillis
                                while (true) {
                                    val one = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    one.consume()
                                    last = one.uptimeMillis
                                    if (!one.pressed) break
                                    // The button itself moves with the finger, so its own way is added.
                                    val by = one.position - down.position + if (recorder.isOn) Offset(slide.x.coerceAtMost(0f) * .6f, slide.y.coerceAtMost(0f) * .6f) else Offset.Zero
                                    slide = if (recorder.isOn) by else Offset.Zero
                                    obey(hold.moved(by.x / density, by.y / density))
                                }
                                obey(hold.up(last - down.uptimeMillis))
                                slide = Offset.Zero
                            }
                        }.semantics { contentDescription = if (recorder.isOn) "Send the voice message" else "Record a voice message"; role = Role.Button; onClick { if (recorder.isOn) stop(true) else { obey(hold.down()); obey(hold.up(0)) }; true } },
                    Alignment.Center,
                ) { Icon(Icons.Mic, null, Modifier.size(23.dp), if (recorder.isOn) Viola.onCream else Color.White) }
            }
        }
        if (isEmoji) EmojiPanel(Modifier.fillMaxWidth().height(330.dp).clip(RoundedCornerShape(topStart = ChatLook.round, topEnd = ChatLook.round)).background(ChatLook.sheet)) { write((draft.text + it).take(4000)) }
    }
    if (isAttaching) AttachSheet(person, chat, { isAttaching = false }) { view.success(); isAttaching = false; it.forEach(::send) }
}

@Composable
private fun DraftBar(icon: ImageVector, title: String, text: String, onClose: () -> Unit, onPress: (() -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().then(if (onPress != null) Modifier.clickable(onClick = onPress) else Modifier).padding(start = 14.dp, end = 2.dp, top = 6.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(19.dp), Viola.cream)
    Box(Modifier.width(2.5.dp).fillMaxHeight().padding(vertical = 4.dp).clip(CircleShape).background(Viola.cream))
    Column(Modifier.weight(1f)) {
        Words(title, style = letters(14, FontWeight.SemiBold), color = Viola.cream, maxLines = 1)
        Words(text, style = letters(14), color = Color(0xCCFFFFFF), maxLines = 1)
    }
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Close" }, Alignment.Center) { Icon(Icons.Close, null, Modifier.size(16.dp), ChatLook.soft) }
}

@Composable
private fun Recording(recorder: ChatRecorder, isLocked: Boolean, slide: Float, modifier: Modifier, onCancel: () -> Unit) = Row(modifier.height(ChatLook.key).chatGlass(CircleShape).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    val light by rememberInfiniteTransition(label = "dot").animateFloat(1f, .2f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "dot")
    Box(Modifier.size(10.dp).graphicsLayer { alpha = light }.clip(CircleShape).background(Color(0xFFE5484D)))
    Text(ChatWords.length(recorder.seconds), style = letters(17), color = Color.White)
    if (isLocked) Box(Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button, onClick = onCancel), Alignment.Center) { Text("Cancel", style = letters(16, FontWeight.SemiBold), color = Viola.cream) }
    else Row(Modifier.weight(1f).graphicsLayer { translationX = slide.coerceAtMost(0f) * .5f; alpha = (1 + slide / 130.dp.toPx()).coerceIn(0f, 1f) }, Arrangement.Center, Alignment.CenterVertically) {
        Icon(Icons.Left, null, Modifier.size(15.dp), ChatLook.soft); Text("Slide to cancel", style = letters(14), color = ChatLook.soft, maxLines = 1)
    }
}
