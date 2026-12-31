package com.violakrd.workspace.ui.chats

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.annotation.ExperimentalCoilApi
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.violakrd.workspace.core.*
import com.violakrd.workspace.data.ChatOutbox
import com.violakrd.workspace.data.NotNow
import com.violakrd.workspace.data.shelfKey
import com.violakrd.workspace.session.SignedIn
import java.io.IOException
import java.time.Instant
import kotlin.random.Random
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** A file that the server did not give. The person may try again. */
class ChatTrouble(val words: String, val again: () -> Unit)

/** Messages on their way to another chat. They wait there over the field until they are sent. */
data class Parcel(val messages: List<ChatMessage>, val hidesNames: Boolean = false)

/**
 * Every chat this person is in, and what was written there. It opens with what the phone kept, shows a change before the
 * server has confirmed it, and takes the change back when the server says no. Everything here runs on the main thread.
 */
@Stable
class ChatDesk(private val person: SignedIn) {
    val me: Int get() = person.account.id
    private val server get() = person.workspace.chats
    private val pages get() = person.graph.pages
    private val scope get() = person.scope
    private val shelf get() = person.graph.shelf
    private val outbox get() = person.graph.outbox
    /** What the server takes. An older one says nothing. */
    private var rule: ChatFilesRule? = null
    val limits: ChatLimits get() = (rule ?: ChatFilesRule()).limits
    /** What could not be opened just now. */
    var trouble: ChatTrouble? by mutableStateOf(null)

    var chats: List<Chat> by mutableStateOf(emptyList())
        private set
    /** The people who can be put into a group. */
    var people: List<ChatPerson> by mutableStateOf(emptyList())
        private set
    /** The chats are here, from the phone or the server. */
    var isReady: Boolean by mutableStateOf(false)
        private set
    /** Why they are not. */
    var problem: String? by mutableStateOf(null)
        private set
    private val talks = mutableStateMapOf<String, ChatTalk>()
    val parcels = mutableStateMapOf<String, Parcel>()
    private val written = mutableStateMapOf<String, String>()

    /** The chat on the screen. New messages in it count as read. */
    var shown: String? = null
        private set
    /** Changes on their way. While there are any, the list of the server may still be the old one. */
    private var busy = 0
    private var writes = 0
    private var isAskedAfter = false
    /** How far chats were read here while the server does not know it yet, as without a connection. */
    private val lostReads = mutableMapOf<String, String?>()
    private var lastAct: Job? = null
    private val list = Fetch(scope) { ask() }
    private var isListWaiting = false
    private val syncing = mutableMapOf<String, Fetch>()
    /** Who is writing, recording or sending something right now. */
    private var doing: List<ChatDoing> by mutableStateOf(emptyList())
    private val doings = Fetch(scope, emptyList()) { askWhoIsDoing(); true }
    private var forgetting: Job? = null
    /** What this person does, as the others should see it, and what they were told last. */
    private var saying: Pair<ChatDoing.What?, String>? = null
    private var said: Triple<ChatDoing.What?, String, Long>? = null
    private val teller = Fetch(scope, emptyList()) {
        // Worth nothing a moment later, so a lost one is not sent again.
        saying?.let { (what, chat) -> try { server.say(what, chat) } catch (_: IOException) {} }
        true
    }
    private var resting: Job? = null
    /** The list of the chats is on the screen. */
    var isListed = false
        set(value) { field = value; if (value) stirred = now() }
    /** Somebody looks at the chats, so what is new there should not wait. */
    val isWatched: Boolean get() = isListed || shown != null
    /** When something last happened in the chats, here or with somebody else. */
    private var stirred = now()
    /** How long ago that was, in milliseconds. */
    val quiet: Long get() = now() - stirred
    private fun now() = System.nanoTime() / 1_000_000
    /** One for all chats: what is heard goes on when a chat is left. */
    private val sound = lazy {
        ChatPlayer(person.graph.context, shelf.source, scope, { shelf.play(it.media, it.chat, SOUND) }, { shelf.rest(SOUND) }, ::track, { after ->
            // After a voice message the next one plays by itself.
            after.chat?.takeIf { after.media.kind == ChatMedia.Kind.Voice }?.let { talks[it]?.voiceAfter(after.media.id) }?.let { one -> one.media.firstOrNull { it.kind == ChatMedia.Kind.Voice }?.let { track(it, one, after.chat) } }
        }) { lost -> if (lost == null) person.tell("This phone cannot play this file.", isProblem = true) else trouble = ChatTrouble(NotNow.WORDS) { player.play(lost) } }
    }
    internal val player: ChatPlayer by sound
    /** Something else is heard now, such as a story. */
    fun hush() { if (sound.isInitialized()) player.pause() }
    fun silence() { if (sound.isInitialized()) player.stop() }
    private val fetching = mutableSetOf<String>()
    /** One message after the other, so they arrive as they were written. */
    private val posts = mutableMapOf<String, Job>()
    /** Written without a connection. They go out with the next answer of the server. */
    private var waiting = listOf<Pair<String, String>>()

    init {
        shelf.onGone = ::left
        scope.launch(start = CoroutineStart.UNDISPATCHED) { outbox.news.collect(::heard) }
        shelf.enter(me); outbox.enter(me)
        scope.launch { warm() }; scope.launch(Dispatchers.IO) { ChatFiles.clear(person.graph.context) }
    }

    /** What the phone kept, so the chats open full at once. */
    private suspend fun warm() {
        val (words, list) = withContext(Dispatchers.IO) { pages.read(DRAFTS, drafts).orEmpty() to pages.read(LIST, ChatList.serializer()) }
        for ((id, text) in words) if (id !in written) written[id] = text
        list ?: return
        if (!isReady) take(list)
        val ids = chats.map { it.id }
        val kept = withContext(Dispatchers.IO) { ids.mapNotNull { id -> pages.read(TALK + id, ChatTalk.serializer())?.let { id to it } } }
        for ((id, talk) in kept) if (id !in talks && chat(id) != null) { talks[id] = talk.keeping(outbox.ids); settle(id) }
    }

    fun chat(id: String): Chat? = chats.firstOrNull { it.id == id }
    fun messages(id: String): List<ChatMessage> = talks[id]?.messages.orEmpty()
    fun message(id: String, chat: String): ChatMessage? = talks[chat]?.message(id)
    /** The others, each under the last message they have seen. */
    fun faces(id: String): Map<String, List<Int>> = talks[id]?.faces(me).orEmpty()
    fun nameOf(message: ChatMessage, chat: Chat): String = if (message.from == me) "You" else message.writer(chat)
    fun hasMore(id: String): Boolean = talks[id]?.hasMore == true
    fun isKnown(id: String): Boolean = talks[id]?.let { it.revision > 0 || chat(id)?.revision == 0 } == true
    private fun isFresh(id: String) = isKnown(id) && (talks[id]?.revision ?: 0) >= (chat(id)?.revision ?: 0)

    // What is heard, seen and written when

    private fun track(media: ChatMedia): ChatPlayer.Track = place(media)?.let { (chat, one) -> track(media, one, chat) } ?: ChatPlayer.Track(media, media.name.orEmpty())
    private fun track(media: ChatMedia, one: ChatMessage, id: String): ChatPlayer.Track {
        val name = chat(id)?.let { nameOf(one, it) }.orEmpty()
        return ChatPlayer.Track(media, if (media.kind == ChatMedia.Kind.Voice) name.ifEmpty { "Voice message" } else media.name.orEmpty().ifEmpty { "Music" }, id, one.id)
    }
    private fun place(media: ChatMedia): Pair<String, ChatMessage>? {
        val first = listOfNotNull(shown?.let { id -> talks[id]?.let { id to it } })
        for ((id, talk) in first + talks.toList()) talk.messages.lastOrNull { one -> one.media.any { it.id == media.id } }?.let { return id to it }
        return null
    }
    /** Who sent a file, and when. */
    fun sender(media: ChatMedia): Pair<String, Instant>? = place(media)?.let { (id, one) -> chat(id)?.let { nameOf(one, it) to one.at } }

    /** What the phone knows of who has seen a message, before the server is asked. */
    fun seenHere(message: String, id: String): List<ChatSeen> = talks[id]?.seen(message, me).orEmpty()
    /** Everybody who has seen it. Null when the server did not say. */
    suspend fun seen(message: String, id: String): List<ChatSeen>? = try { server.seen(message, id, me) } catch (_: IOException) { null }
    /** The days with messages that are on this phone, and those of the whole chat. */
    fun daysHere(id: String): List<ChatDay> = talks[id]?.days.orEmpty()
    suspend fun days(id: String): List<ChatDay>? = try { server.days(id) } catch (_: IOException) { null }

    // Staying up to date

    /** Asked while an answer is on its way, it asks once more: that answer may be older than the reason to ask. */
    fun refresh(): Job = list.run()

    /** True when there is nothing left to ask for. */
    private suspend fun ask(): Boolean {
        val before = writes
        try {
            val turn = pages.turn
            val list = server.all()
            // It may be older than what was changed here meanwhile. After the last change on its way it is asked for again.
            if (busy != 0) { isAskedAfter = true; return true }
            if (writes != before) return ask()
            if (lostReads.isNotEmpty()) { tell(lostReads.toMap(), asksAfter = true); return true }
            take(list)
            problem = null
            scope.launch { pages.write(LIST, ChatList.serializer(), list, turn) }
            sendWaiting()
            fetchAhead()
            return true
        } catch (_: WorkspaceError.SignedOut) { person.expired(); return true } catch (error: IOException) { problem = error.message; return false }
    }

    private fun take(list: ChatList) {
        rule = list.files
        list.files?.let { shelf.allow(it.phone) }
        people = list.people
        chats = list.chats.map { if (it.id == shown) it.copy(unread = 0, isMarkedUnread = false) else it }
        isReady = true
        val here = chats.mapTo(mutableSetOf()) { it.id }
        for (id in talks.keys.toList()) if (id in here) settle(id) else forget(id)
    }

    private fun forget(id: String) {
        outbox.cancel(messages(id).mapTo(mutableSetOf()) { it.id }); shelf.clear(id)
        talks.remove(id); parcels.remove(id)
        scope.launch { pages.remove(TALK + id) }
    }

    /** Somebody wrote, or has read something. */
    fun moved(isOnlySeen: Boolean) {
        stirred = now()
        shown?.let { scope.launch { sync(it) } }
        if (isOnlySeen || isListWaiting) return
        // The host takes few connections at once. The chat on the screen comes first, and each phone asks for the list at a moment of its own.
        isListWaiting = true
        scope.launch {
            delay(if (shown == null) Random.nextLong(120) else Random.nextLong(400, 1_500))
            isListWaiting = false
            refresh()
        }
    }

    /** Brings what changed in a chat since the last time. */
    suspend fun sync(id: String) {
        syncing.getOrPut(id) { Fetch(scope) { load(id) } }.run().join()
    }

    /** False when it should be tried again. Only the chat on the screen is worth that, the others come with the list. */
    private suspend fun load(id: String): Boolean {
        try {
            val page = server.talk(id, since = talks[id]?.revision?.takeIf { it > 0 })
            val before = talks[id] ?: ChatTalk()
            val now = before.taking(page)
            if (id !in talks || now != before) { talks[id] = now; settle(id); save(id) }
            if (page.gone.isNotEmpty()) outbox.cancel(page.gone.toSet())
            // Of a chat that nobody opened only what is new comes to the phone.
            if (id == shown || before.revision > 0) shelf.bring(page.messages.takeLast(PAGE), id)
            if (id == shown && page.messages.any { it.from != me && !it.isNote }) readShown()
            // Who has just sent something is not writing any more.
            val done = page.messages.mapNotNullTo(mutableSetOf()) { it.from }
            if (doing.any { it.chat == id && it.person in done }) doing = doing.filterNot { it.chat == id && it.person in done }
            fetchPictures(page.messages.takeLast(12).flatMap { it.media }.mapNotNull { it.preview ?: it.address.takeIf { _ -> it.kind == ChatMedia.Kind.Photo } })
            return true
        } catch (_: WorkspaceError.SignedOut) { person.expired(); return true } catch (error: IOException) { if (id !in talks) problem = error.message; return id != shown }
    }

    // Who is writing

    /** Asked for only while somebody looks at the chats. */
    fun lookWhoIsDoing() { if (isWatched) { stirred = now(); doings.run() } }

    private suspend fun askWhoIsDoing() {
        // A lost answer leaves nobody writing for ever.
        val now = try { server.doings() } catch (_: IOException) { emptyList() }
        if (now != doing) doing = now
        forgetting?.cancel()
        forgetting = if (now.isEmpty()) null else scope.launch { delay(9_000); if (isWatched) lookWhoIsDoing() else doing = emptyList() }
    }
    fun doing(chat: Chat): List<ChatDoing.Group> = if (doing.isEmpty()) emptyList() else ChatDoing.groups(doing, chat)

    /** Somebody changed the words. After a few quiet seconds they are not writing any more. */
    fun writes(isWriting: Boolean, id: String) {
        resting?.cancel()
        if (!isWriting) return say(null, id)
        say(ChatDoing.What.Typing, id)
        resting = scope.launch { delay(5_000); say(null, id) }
    }
    /** What this person does in a chat, for the others to see. Nothing ends it. */
    fun say(what: ChatDoing.What?, id: String) {
        val now = now()
        said?.let { (last, chat, at) -> if (chat == id && last == what && (what == null || now - at < ChatDoing.RENEWAL - 200)) return }
        if (said == null && what == null) return
        said = Triple(what, id, now); stirred = now
        saying = what to id
        teller.run()
    }
    /** Runs while files are on their way. */
    private suspend fun <T> saying(what: ChatDoing.What?, id: String, work: suspend () -> T): T {
        what ?: return work()
        resting?.cancel()
        val telling = scope.launch { while (true) { say(what, id); delay(ChatDoing.RENEWAL) } }
        try { return work() } finally { telling.cancel() }
    }

    /** Onto the disk, so a chat opens with its pictures. */
    @OptIn(ExperimentalCoilApi::class)
    private fun fetchPictures(links: List<String>) {
        val loader = person.graph.pictures
        if (links.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            for (link in links) {
                val address = person.workspace.http.resolve(link)?.toString() ?: continue
                if (loader.diskCache?.openSnapshot(address)?.use { true } == true) continue
                loader.execute(ImageRequest.Builder(person.graph.context).data(address).size(96).memoryCachePolicy(CachePolicy.DISABLED).build())
            }
        }
    }

    /** The page before the first message here. False when there is none, or no connection. */
    suspend fun older(id: String, to: String? = null): Boolean {
        val before = talks[id]?.takeIf { it.hasMore }?.oldest ?: return false
        if (!fetching.add(id)) return false
        return try {
            val page = server.talk(id, before = before, to = to)
            talks[id]?.let { talks[id] = it.taking(page, isOlder = true) }
            if (id == shown) shelf.bring(page.messages, id)
            page.messages.isNotEmpty()
        } catch (_: WorkspaceError.SignedOut) { person.expired(); false } catch (_: IOException) { false } finally { fetching.remove(id) }
    }

    /** Goes back page by page until this message is here. For a search and the lists of files: everything there is, up to a limit. */
    suspend fun reach(message: String?, id: String) {
        // An alert may be faster than its message.
        if (message != null && messages(id).none { it.id == message }) sync(id)
        repeat(30) {
            if (message != null && messages(id).any { it.id == message }) return
            if (!older(id, message)) return
        }
    }

    /** Messages with these words in all chats, the newest first. */
    suspend fun find(words: String): List<ChatFound> = server.find(words)

    /** Chats with something new are read into the phone before they are opened, two at a time. */
    private fun fetchAhead() {
        val stale = ArrayDeque(chats.filter { !isFresh(it.id) && (it.last != null || it.revision > 0) }.sortedByDescending { it.last?.at ?: Instant.EPOCH }.take(40).map { it.id })
        if (stale.isEmpty()) return
        scope.launch {
            delay(Random.nextLong(1_500))
            List(2) { launch { while (true) { val id = stale.removeFirstOrNull() ?: break; if (!isFresh(id)) sync(id) } } }.joinAll()
        }
    }

    private fun save(id: String) {
        val talk = talks[id] ?: return
        val turn = pages.turn
        scope.launch { pages.write(TALK + id, ChatTalk.serializer(), talk.keeping(outbox.ids), turn) }
    }

    // Changes

    /** Sends a change that is shown already. One goes after the other, so that two quick taps do not pass each other. */
    private fun act(chat: String? = null, asksAfter: Boolean = true, isQuiet: Boolean = false, undo: () -> Unit = {}, work: suspend (ChatService) -> Unit): Job {
        busy++; writes++
        val before = lastAct
        return scope.launch {
            before?.join()
            try { work(server) } catch (_: WorkspaceError.SignedOut) { undo(); person.expired() } catch (error: IOException) {
                undo()
                if (!isQuiet) person.tell(error.message.orEmpty(), isProblem = true)
            }
            busy--; writes++
            if (chat != null) launch { sync(chat) }
            if (busy == 0 && (asksAfter || isAskedAfter)) { isAskedAfter = false; refresh() } else if (asksAfter) isAskedAfter = true
        }.also { lastAct = it }
    }

    private fun change(id: String, how: (Chat) -> Chat) { chats = chats.map { if (it.id == id) how(it) else it } }

    /** The first message that was not read yet. The chat counts as read from here on. */
    suspend fun open(id: String): String? {
        shown = id
        if (!isFresh(id)) {
            val work = scope.launch { sync(id) }
            // What is here already is shown at once. Only for new messages it is worth a short wait, as the reading begins at them.
            if (!isKnown(id)) work.join() else if ((chat(id)?.unread ?: 0) > 0) { var tries = 0; while (!isFresh(id) && tries++ < 12) delay(100) }
        } else scope.launch { sync(id) } // The list does not tell how far the others have read.
        shelf.bring(messages(id).takeLast(PAGE), id)
        val chat = chat(id) ?: return null
        val unread = if (chat.unread > 0) messages(id).filter { it.from != me && !it.isNote }.takeLast(chat.unread).firstOrNull()?.id else null
        if (chat.unread > 0 || chat.isMarkedUnread) read(setOf(id), asksAfter = false)
        return unread
    }
    fun close(id: String) { writes(false, id); if (shown == id) shown = null }

    /** New messages in the chat on the screen, or the app came back to it. */
    fun readShown() { shown?.let { if (person.graph.ahead.isWatched) read(setOf(it), asksAfter = false) } }

    fun read(ids: Set<String>, asksAfter: Boolean = true) {
        if (ids.isEmpty()) return
        for (id in ids) change(id) { it.copy(unread = 0, isMarkedUnread = false) }
        tell(ids.associateWith { id -> talks[id]?.messages?.lastOrNull { it.seq != null }?.id }, asksAfter)
    }
    private fun tell(marks: Map<String, String?>, asksAfter: Boolean) {
        lostReads += marks
        act(asksAfter = asksAfter, isQuiet = true) { server ->
            // Only a missing connection is worth another try. Anything else would come back for ever.
            try { server.read(marks) } catch (error: IOException) { if (error is WorkspaceError.Offline || error is WorkspaceError.SignedOut) throw error }
            for ((id, upTo) in marks) if (id in lostReads && lostReads[id] == upTo) lostReads.remove(id)
        }
    }
    fun markUnread(id: String) { change(id) { it.copy(isMarkedUnread = true) }; act { it.change(id, mapOf("markedUnread" to JsonPrimitive(true))) } }
    fun mute(id: String) {
        val isMuted = !(chat(id) ?: return).isMuted
        change(id) { it.copy(isMuted = isMuted) }
        act { it.change(id, mapOf("muted" to JsonPrimitive(isMuted))) }
    }

    /** What is written and not sent stays on this phone. */
    fun draft(id: String): String = written[id].orEmpty()
    fun draft(text: String, id: String) {
        if (draft(id) == text) return
        if (text.isEmpty()) written.remove(id) else written[id] = text
        val all = written.toMap(); val turn = pages.turn
        scope.launch { pages.write(DRAFTS, drafts, all, turn) }
    }

    fun archive(ids: Set<String>, isAway: Boolean) { for (id in ids) change(id) { it.copy(isArchived = isAway, isPinned = false) }; act { it.archive(ids, isAway) } }
    fun leave(ids: Set<String>) {
        chats = chats.filter { it.id !in ids }
        ids.forEach(::forget)
        act { it.leave(ids) }
    }
    fun pin(id: String) {
        val chat = chat(id) ?: return
        // The one that was pinned last stands under the others.
        chats = if (chat.isPinned) chats.map { if (it.id == id) it.copy(isPinned = false) else it } else chats - chat + chat.copy(isPinned = true)
        sendPins()
    }
    fun movePinned(from: Int, to: Int, ids: List<String>) {
        val order = ids.toMutableList().apply { add(to.coerceIn(0, lastIndex), removeAt(from)) }
        val moved = order.mapNotNull(::chat).filter { it.isPinned }
        chats = moved + chats.filter { one -> moved.none { it.id == one.id } }
        sendPins()
    }
    private fun sendPins() { val ids = chats.filter { it.isPinned }.map { it.id }; act { it.pins(ids) } }

    fun make(name: String, chosen: Set<Int>): String {
        val mine = ChatPerson(me, person.account.name, person.account.avatarUrl, standing = ChatPerson.Standing.Owner, isOnline = true)
        val chat = Chat(ChatMessage.newId(), Chat.Kind.Group, name, listOf(mine) + people.filter { it.id in chosen })
        chats = chats + chat
        talks[chat.id] = ChatTalk()
        // The first message waits until the group is there.
        posts[chat.id] = act(chat.id, undo = { chats = chats.filter { it.id != chat.id } }) { it.make(chat.id, name, chosen) }
        return chat.id
    }
    fun add(chosen: Set<Int>, id: String) {
        change(id) { chat -> chat.copy(people = chat.people + people.filter { it.id in chosen && chat.person(it.id) == null }) }
        act(id) { it.add(chosen, id) }
    }
    fun remove(one: ChatPerson, id: String) { change(id) { chat -> chat.copy(people = chat.people.filter { it.id != one.id }) }; act(id) { it.remove(one.id, id) } }
    fun set(one: Int, standing: ChatPerson.Standing, id: String) {
        val now = chat(id)?.person(one)?.standing ?: return
        if (now == ChatPerson.Standing.Owner || now == standing) return
        change(id) { chat -> chat.copy(people = chat.people.map { if (it.id == one) it.copy(standing = standing) else it }) }
        act(id) { it.set(one, standing, id) }
    }

    /** The name, the picture and the rules. Only what is different is sent. */
    fun change(id: String, name: String, about: String, photo: String?, rules: ChatRules) {
        val before = chat(id) ?: return
        change(id) { it.copy(name = name, about = about, photo = photo, rules = rules) }
        val new = mutableMapOf<String, JsonElement>()
        if (name != before.name) new["name"] = JsonPrimitive(name)
        if (about != before.about) new["about"] = JsonPrimitive(about)
        if (rules != before.rules) new["rules"] = rules.body
        val picture = photo?.takeIf { it != before.photo && it.startsWith("file:") }
        if (new.isEmpty() && picture == null) return
        act(id) { server ->
            if (picture != null) new["photo"] = JsonPrimitive(ChatSender(server).sendAlone(ChatMedia(kind = ChatMedia.Kind.Photo, address = picture), rule != null))
            server.change(id, new)
        }
    }

    // Messages

    private fun edit(id: String, chat: String, how: (ChatMessage) -> ChatMessage) {
        talks[chat] = talks[chat]?.changing(id, how) ?: return
        settle(chat)
    }
    /** Changes a message that the server has, and puts it back as it was when that did not work. */
    private fun edit(id: String, chat: String, how: (ChatMessage) -> ChatMessage, work: suspend (ChatService) -> Unit) {
        val before = messages(chat).lastOrNull { it.id == id && it.seq != null } ?: return
        edit(id, chat, how)
        act(chat, undo = { edit(id, chat) { before } }, work = work)
    }

    fun react(emoji: String, id: String, chat: String) {
        val had = messages(chat).lastOrNull { it.id == id }?.reactions?.any { it.emoji == emoji && me in it.people } == true
        edit(id, chat, { it.reacted(emoji, me) }) { it.react(emoji.takeIf { !had }, id, chat) }
    }
    fun vote(option: Int, id: String, chat: String) = edit(id, chat, { it.copy(poll = it.poll?.chosen(option, me)) }) { it.vote(option, id, chat) }
    fun rewrite(id: String, words: String, chat: String) = edit(id, chat, { it.copy(text = words, isEdited = true) }) { it.edit(id, words, chat) }
    fun pin(message: ChatMessage, chat: String) = edit(message.id, chat, { it.copy(isPinned = !message.isPinned) }) { it.pin(message.id, !message.isPinned, chat) }

    fun delete(ids: Set<String>, chat: String) {
        val going = messages(chat).filter { it.id in ids }
        val there = going.filter { it.seq != null }
        outbox.cancel(ids)
        shelf.remove(going.filter { it.seq == null || it.isWaiting }.flatMap { one -> one.media.filter { it.isHere }.map { it.shelfKey } })
        talks[chat] = talks[chat]?.without(ids) ?: return
        settle(chat); save(chat)
        if (there.isEmpty()) return
        act(chat, undo = { for (one in there) talks[chat]?.let { talks[chat] = it.confirming(one) }; settle(chat) }) { it.delete(there.map { one -> one.id }, chat) }
    }

    fun send(message: ChatMessage, chat: String) {
        val refused = message.media.firstNotNullOfOrNull { if (it.source == null) limits.refusal(it.kind, it.bytes) else null }
        if (refused != null) person.tell(refused, isProblem = true)
        val fits = if (refused == null) message else message.copy(media = message.media.filter { it.source != null || limits.refusal(it.kind, it.bytes) == null })
        if (refused != null && fits.media.isEmpty() && fits.text.isEmpty()) return
        for (one in fits.apart(rule != null)) put(one.copy(media = one.media.map { shelf.adopt(it, chat) }), chat)
    }
    private fun put(message: ChatMessage, chat: String) {
        // The message itself ends the writing for the others.
        resting?.cancel(); said = null
        talks[chat] = (talks[chat] ?: ChatTalk()).adding(message.copy(state = ChatMessage.State.Sending))
        settle(chat)
        post(message.id, chat)
    }
    fun send(parcel: Parcel, chat: String, name: (ChatMessage) -> String) {
        for (one in parcel.messages) send(
            ChatMessage(
                from = me, text = one.text, media = one.media.map { it.again }, spot = one.spot, poll = one.poll?.let { poll -> poll.copy(options = poll.options.map { it.copy(voters = emptyList()) }) },
                forwardedFrom = if (parcel.hidesNames) null else one.forwardedFrom ?: name(one),
            ), chat,
        )
        parcels.remove(chat)
    }
    fun sendAgain(id: String, chat: String) { edit(id, chat) { it.copy(state = ChatMessage.State.Sending) }; post(id, chat) }

    private fun post(id: String, chat: String) {
        val before = posts[chat]
        posts[chat] = scope.launch { before?.join(); deliver(id, chat) }
    }

    private suspend fun deliver(id: String, chat: String) {
        fun wanted() = messages(chat).lastOrNull { it.id == id && it.state == ChatMessage.State.Sending }
        val message = wanted() ?: return
        try {
            val new = message.media.firstOrNull { it.source == null }
            // With files it is written down first and goes on by itself, also when the app is closed.
            val sent = (if (new == null) patiently { server.send(message, emptyMap(), chat) } else saying(new.kind.doing, chat) { outbox.place(message, chat, rule != null) }) ?: return
            // It may have been deleted while its files were on their way.
            if (wanted() == null) return
            // The server ended it with the message.
            if (said?.second == chat && said?.first != null) said = null
            talks[chat] = (talks[chat] ?: return).confirming(sent)
            settle(chat); save(chat)
        } catch (_: WorkspaceError.Offline) { waiting = waiting + (id to chat) } catch (error: IOException) {
            edit(id, chat) { it.copy(state = ChatMessage.State.Failed) }
            say(null, chat)
            save(chat)
            if (error is WorkspaceError.SignedOut) person.expired() else person.tell(error.message.orEmpty(), isProblem = true)
        }
    }

    private fun sendWaiting() { outbox.goOn(); val all = waiting; waiting = emptyList(); for ((id, chat) in all) post(id, chat) }

    /** The same message or part may be sent again, so one lost connection loses nothing. */
    private suspend fun <T> patiently(work: suspend () -> T): T {
        for (attempt in 1..3) {
            try { return work() } catch (_: WorkspaceError.Offline) {} catch (error: WorkspaceError.Server) { if (error.status < 500) throw error }
            delay(attempt * 1_000L)
        }
        return work()
    }

    // Files

    /** What happened to a message whose files go on by themselves. */
    private fun heard(news: ChatOutbox.News) {
        val chat = news.chat
        when (news) {
            is ChatOutbox.There -> if (messages(chat).any { it.id == news.message.id }) { talks[chat] = talks.getValue(chat).confirming(news.message) }
            is ChatOutbox.Failed -> { edit(news.id, chat) { it.copy(state = ChatMessage.State.Failed) }; person.tell(news.words, isProblem = true) }
            is ChatOutbox.Broken -> { edit(news.id, chat) { one -> one.copy(media = one.media.map { it.copy(waiting = -1) }) }; person.tell(news.words, isProblem = true) }
        }
        settle(chat); save(chat)
    }
    /** Files left this phone. Messages that were sent from it show the server's from now on. */
    private fun left(keys: Set<String>) {
        for ((id, talk) in talks.toMap()) if (talk.messages.any { one -> one.media.any { it.there != null && it.shelfKey in keys } }) talks[id] = talk.copy(messages = talk.messages.map { one ->
            one.copy(media = one.media.map { file -> file.there?.takeIf { file.shelfKey in keys }?.let { file.copy(address = it.address, preview = it.preview, there = null) } ?: file })
        })
    }

    /** Percent of a file that others cannot open yet, -1 when it will not come, nothing when it is there. */
    fun waiting(message: ChatMessage): Int? {
        val one = message.media.singleOrNull() ?: return null
        if (message.state == ChatMessage.State.Sending && rule != null && one.isBig) return 0
        return one.waiting?.let { if (it < 0) it else maxOf(it, outbox.percent[message.id] ?: 0) }
    }
    fun isHere(media: ChatMedia): Boolean = shelf.isHere(media)
    fun coming(media: ChatMedia): Int? = shelf.coming(media)
    /** To this phone, or not after all. */
    fun fetch(media: ChatMedia, chat: String, then: () -> Unit = {}) {
        if (shelf.coming(media) != null) return shelf.stop(media)
        shelf.load(media, chat) { error -> when (error) {
            null -> then()
            is NotNow -> trouble = ChatTrouble(error.message.orEmpty()) { fetch(media, chat, then) }
            else -> person.tell(error.message.orEmpty(), isProblem = true)
        } }
    }

    /** The row in the list and the bar with the pinned messages follow the conversation. */
    private fun settle(id: String) {
        val talk = talks[id] ?: return
        val chat = chat(id) ?: return
        if (!isKnown(id) && talk.messages.isEmpty()) return
        val here = talk.messages.mapTo(mutableSetOf()) { it.id }
        val isFresh = isFresh(id)
        val last = talk.messages.lastOrNull()
        // An older conversation knows less than the list, except for what was just written here.
        val shown = if (last != null) last.takeIf { isFresh || it.seq == null || it.seq!! > (chat.last?.seq ?: 0) } ?: chat.last else if (isFresh) null else chat.last
        val pinned = (chat.pinned.filter { it.id !in here } + talk.messages.filter { it.isPinned }).sortedWith(compareBy({ it.seq ?: Long.MAX_VALUE }, { it.at }))
        if (chat.last != shown || chat.pinned != pinned) change(id) { it.copy(last = shown, pinned = pinned) }
    }

    companion object {
        val drafts = MapSerializer(String.serializer(), String.serializer())
        private const val DRAFTS = "chat-drafts"
        private const val LIST = "chat-list"
        private const val TALK = "chat-talk-"
        private const val SOUND = "sound"
        /** So many messages of a chat that is opened bring their files. */
        private const val PAGE = 50
    }
}
