package com.violakrd.workspace.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.LocalDate

/** What was written in one chat, as far as this phone knows it. */
@Serializable
public data class ChatTalk(
    /** Oldest first. Those that were not sent yet stand at the end. */
    val messages: List<ChatMessage> = emptyList(),
    /** Older messages that somebody here answers to. */
    val quotes: Map<String, ChatMessage> = emptyMap(),
    /** Everything up to this change of the chat is in here. */
    val revision: Int = 0,
    val hasMore: Boolean = false,
    /** The last message each of the others has seen. */
    val places: List<Place> = emptyList(),
) {
    @Serializable
    public data class Place(val person: Int, val message: String)

    /** Who has read up to which message: each person stands once, under the last one they have seen. Whoever wrote that one or something later needs no face there. */
    public fun faces(me: Int): Map<String, List<Int>> {
        if (places.isEmpty()) return emptyMap()
        val people = places.filter { it.person != me }.groupBy({ it.message }, { it.person }); val wrote = mutableSetOf<Int>()
        return buildMap {
            for (one in messages.asReversed()) {
                one.from?.let(wrote::add)
                people[one.id]?.filter { it !in wrote }?.takeIf { it.isNotEmpty() }?.let { put(one.id, it.sorted()) }
            }
        }
    }

    /** Who has seen this message, as far as the phone knows: the last one first, then those whose time is not known here. */
    public fun seen(id: String, me: Int): List<ChatSeen> {
        val place = messages.indexOfLast { it.id == id }
        if (place < 0) return emptyList()
        val one = messages[place]; val later = messages.subList(place, messages.size).mapTo(mutableSetOf()) { it.id }
        val there = places.filter { it.message in later }.map { it.person }.toSet() + one.seen.keys - setOfNotNull(me, one.from)
        return there.map { ChatSeen(it, one.seen[it]) }.sorted()
    }

    /** The first message of every day that is on this phone. */
    public val days: List<ChatDay> get() = buildList {
        for (one in messages) if (!one.isNote && one.seq != null) {
            val day = one.at.atZone(WorkspaceZone).toLocalDate()
            if (lastOrNull()?.day != day) add(ChatDay(day, one.id))
        }
    }

    /** The voice message that comes after this one. */
    public fun voiceAfter(media: String): ChatMessage? {
        val place = messages.indexOfFirst { one -> one.media.any { it.id == media && it.kind == ChatMedia.Kind.Voice } }
        return if (place < 0) null else messages.drop(place + 1).firstOrNull { one -> one.media.any { it.kind == ChatMedia.Kind.Voice } }
    }

    public fun message(id: String): ChatMessage? = messages.lastOrNull { it.id == id } ?: quotes[id]
    /** Where the page before this one ends. */
    public val oldest: Long? get() = messages.firstOrNull { it.seq != null }?.seq

    @Serializable
    public data class Page(
        val messages: List<ChatMessage>, val quotes: List<ChatMessage> = emptyList(), val gone: List<String> = emptyList(), val more: Boolean = false, val isWhole: Boolean = false, val revision: Int,
        @Serializable(with = Looks::class) val seen: Map<String, @Serializable(with = Times::class) Map<String, Double>> = emptyMap(),
        val places: List<Place>? = null,
    )

    /** Puts an answer of the server into the conversation. An older page comes before the rest and says nothing about later changes. */
    public fun taking(page: Page, isOlder: Boolean = false): ChatTalk {
        val known = messages.associateBy { it.id }
        val new = page.messages.mapTo(page.gone.toMutableSet()) { it.id }
        val all = (if (page.isWhole && !isOlder) messages.filter { it.seq == null } else messages).filter { it.id !in new } + page.messages.map { it.sent().over(known[it.id]) }
        val (there, waiting) = all.partition { it.seq != null }
        return copy(
            messages = (there.sortedBy { it.seq } + waiting).map { one -> page.seen[one.id]?.let { seen -> one.copy(seen = seen.mapNotNull { (id, at) -> id.toIntOrNull()?.let { it to Instant.ofEpochMilli((at * 1000).toLong()) } }.toMap()) } ?: one },
            quotes = quotes + page.quotes.associate { it.id to it.sent() } - page.gone.toSet(),
            hasMore = if (isOlder || page.isWhole) page.more else hasMore,
            revision = if (isOlder) revision else page.revision, places = if (isOlder) places else page.places ?: places,
        )
    }

    /** The server has this one now. Changes by others are asked for separately, so the revision stays. */
    public fun confirming(message: ChatMessage): ChatTalk {
        val others = messages.filter { it.id != message.id }
        val place = others.indexOfFirst { it.seq == null || it.seq > (message.seq ?: Long.MAX_VALUE) }.let { if (it < 0) others.size else it }
        return copy(messages = others.take(place) + message.over(messages.firstOrNull { it.id == message.id }) + others.drop(place))
    }

    public fun changing(id: String, change: (ChatMessage) -> ChatMessage): ChatTalk = copy(messages = messages.map { if (it.id == id) change(it) else it })
    public fun adding(message: ChatMessage): ChatTalk = copy(messages = messages + message)
    public fun without(ids: Set<String>): ChatTalk = copy(messages = messages.filter { it.id !in ids })

    public val kept: ChatTalk get() = keeping(emptySet())
    /** What the phone keeps for the next start: the newest ones. Those in [outgoing] go on by themselves, anything else that was on its way has to be sent again by hand. */
    public fun keeping(outgoing: Set<String>): ChatTalk = copy(
        hasMore = hasMore || messages.size > KEPT,
        messages = messages.takeLast(KEPT).map { one ->
            one.copy(
                state = if (one.state == ChatMessage.State.Sending && one.id !in outgoing) ChatMessage.State.Failed else one.state,
                media = one.media.map { file -> file.there?.let { file.copy(address = it.address, preview = it.preview, there = null) } ?: file },
            )
        },
    )

    public companion object { private const val KEPT = 80 }
}

/** Somebody who has seen a message, and when. The last one comes first. Whoever has no time stands at the end. */
public data class ChatSeen(val person: Int, val at: Instant? = null) : Comparable<ChatSeen> {
    override fun compareTo(other: ChatSeen): Int = compareBy<ChatSeen> { it.at == null }.thenByDescending { it.at }.thenBy { it.person }.compare(this, other)

    @Serializable
    public class Answer internal constructor(private val seen: List<Row>) {
        @Serializable
        internal class Row(val person: Int, val at: Double)
        public fun all(me: Int): List<ChatSeen> = seen.filter { it.person != me }.map { ChatSeen(it.person, Instant.ofEpochMilli((it.at * 1000).toLong())) }.sorted()
    }
}

/** A day on which something was written, and the first message of it. */
public data class ChatDay(val day: LocalDate, val message: String) {
    @Serializable
    public class Answer internal constructor(private val days: List<Row>) {
        @Serializable
        internal class Row(val message: String, val at: Double)
        public val all: List<ChatDay> get() = days.map { ChatDay(Instant.ofEpochMilli((it.at * 1000).toLong()).atZone(WorkspaceZone).toLocalDate(), it.message) }.sortedBy { it.day }
    }
}

internal object Times : PhpMapSerializer<Double>(kotlinx.serialization.serializer<Double>())
internal object Looks : PhpMapSerializer<Map<String, Double>>(Times)

/** One whose kind this app does not know yet is left out, and the others stay. */
internal object KnownChats : JsonTransformingSerializer<List<Chat>>(kotlinx.serialization.builtins.ListSerializer(Chat.serializer())) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonArray) JsonArray(element.filter { one -> runCatching { WorkspaceJson.decodeFromJsonElement(Chat.serializer(), one) }.isSuccess }) else element
}

@Serializable
public data class ChatList(@Serializable(with = KnownChats::class) val chats: List<Chat> = emptyList(), val people: List<ChatPerson> = emptyList(), /** Nothing from an older server. */ val files: ChatFilesRule? = null) {
    /** The files of the server keep their names, so they can be sent on. */
    internal fun known(): ChatList = copy(chats = chats.map { it.copy(last = it.last?.sent(), pinned = it.pinned.map(ChatMessage::sent)) })
}

@Serializable
private data class SentMessage(val message: ChatMessage)

/** A message that a search found, and the chat it stands in. */
@Serializable
public data class ChatFound(val chat: String, val message: ChatMessage) {
    /** The words of the message from a little before the place that was found, when that is far inside. */
    public fun excerpt(words: String): String {
        val whole = message.summary
        val place = whole.indexOf(words, ignoreCase = true)
        if (words.isEmpty() || place <= 40) return whole
        val space = whole.indexOf(' ', place - 20)
        return "…" + whole.substring(if (space in 0 until place) space + 1 else place - 20)
    }

    @Serializable
    internal data class Answer(val found: List<ChatFound>)
}

private fun ChatMessage.sent() = copy(media = media.map { it.copy(source = it.id) })

/** What the server says about a message that stands here already. The picture of this phone stays: loading the same one again would make it blink. */
private fun ChatMessage.over(before: ChatMessage?): ChatMessage {
    before ?: return this
    if (media.size != before.media.size) return copy(seen = before.seen)
    return copy(seen = before.seen, media = media.zip(before.media) { new, old -> if (old.isHere) new.copy(address = old.address, preview = old.preview, there = ChatMedia.There(new.address, new.preview)) else new })
}

/** The message as it is sent. [uploads] names what was uploaded for each new file; what the server has already goes by its own name. */
public fun ChatMessage.body(uploads: Map<String, String>): JsonObject = buildJsonObject {
    put("id", JsonPrimitive(id)); put("text", JsonPrimitive(text))
    replyTo?.let { put("replyTo", JsonPrimitive(it)) }
    forwardedFrom?.let { put("forwardedFrom", JsonPrimitive(it)) }
    if (media.isNotEmpty()) put("media", JsonArray(media.mapNotNull { one ->
        if (one.source != null) return@mapNotNull texts("file" to one.source)
        val upload = uploads[one.id] ?: return@mapNotNull null
        buildJsonObject {
            put("upload", JsonPrimitive(upload)); put("kind", JsonPrimitive(one.kind.word)); put("name", JsonPrimitive(one.name.orEmpty()))
            one.seconds?.let { put("seconds", JsonPrimitive(it)) }
            if (one.wave.isNotEmpty()) put("wave", JsonArray(one.wave.map(::JsonPrimitive)))
        }
    }))
    poll?.let { poll ->
        put("poll", buildJsonObject {
            put("question", JsonPrimitive(poll.question)); put("options", JsonArray(poll.options.map { JsonPrimitive(it.text) }))
            put("showsVoters", JsonPrimitive(poll.showsVoters)); put("allowsMany", JsonPrimitive(poll.allowsMany)); put("isChecklist", JsonPrimitive(poll.isChecklist))
        })
    }
    spot?.let { put("spot", buildJsonObject { put("latitude", JsonPrimitive(it.latitude)); put("longitude", JsonPrimitive(it.longitude)); put("name", JsonPrimitive(it.name)) }) }
}

public val ChatRules.body: JsonObject get() = buildJsonObject {
    for ((name, value) in listOf("canSend" to canSend, "canSendMedia" to canSendMedia, "canAdd" to canAdd, "canPin" to canPin, "canChangeInfo" to canChangeInfo, "seesHistory" to seesHistory)) put(name, JsonPrimitive(value))
    put("reactions", JsonPrimitive(reactions.name.lowercase())); put("pause", JsonPrimitive(pause))
}

/** Everything the chats ask of the server. */
public class ChatService(private val http: WorkspaceHttp) {
    private suspend fun post(path: String, vararg fields: Pair<String, JsonElement>) = http.post("workspace/chats$path", JsonObject(mapOf(*fields)))
    private fun list(ids: Collection<String>) = JsonArray(ids.map(::JsonPrimitive))

    public suspend fun all(): ChatList = http.get("workspace/chats", ChatList.serializer()).known()
    /** With [to], the page before a message reaches as far back as that one, in as few answers as possible. */
    public suspend fun talk(chat: String, since: Int? = null, before: Long? = null, to: String? = null): ChatTalk.Page =
        http.get("workspace/chats/$chat/messages", ChatTalk.Page.serializer(), mapOf("since" to since?.toString(), "before" to before?.toString(), "to" to to))
    /** Everybody who has seen one message, also a message of somebody else. */
    public suspend fun seen(message: String, chat: String, me: Int): List<ChatSeen> = http.get("workspace/chats/$chat/messages/$message/seen", ChatSeen.Answer.serializer()).all(me)
    /** The days with messages, the first one first. */
    public suspend fun days(chat: String): List<ChatDay> = http.get("workspace/chats/$chat/days", ChatDay.Answer.serializer()).all

    public suspend fun doings(): List<ChatDoing> = http.get("workspace/chats/doing", ChatDoing.Answer.serializer()).known()
    /** What this person does in a chat, for the others to see. Nothing ends it. */
    public suspend fun say(what: ChatDoing.What?, chat: String) { post("/$chat/doing", "what" to (what?.let { JsonPrimitive(it.word) } ?: JsonNull)) }

    /** Messages with these words in every chat, the newest first. */
    public suspend fun find(words: String): List<ChatFound> {
        val answer = http.post("workspace/chats/search", texts("words" to words))
        return (runCatching { WorkspaceJson.decodeFromJsonElement(ChatFound.Answer.serializer(), answer) }.getOrNull() ?: throw WorkspaceError.Unreadable()).found.map { it.copy(message = it.message.sent()) }
    }

    /** One part of a file. The same part may be sent again. */
    public suspend fun sendPart(upload: String, offset: Long, size: Long, part: ByteArray): Unit = sendPart(upload, offset, size, part.toRequestBody("application/octet-stream".toMediaType()))
    internal suspend fun sendPart(upload: String, offset: Long, size: Long, part: RequestBody) {
        http.write("POST", "workspace/chats/upload", MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("upload", upload).addFormDataPart("offset", "$offset").addFormDataPart("size", "$size")
            .addFormDataPart("file", "part", part).build())
    }
    /** What the server has of a file that is on its way. */
    public suspend fun uploaded(upload: String): ChatUploaded = http.get("workspace/chats/upload/$upload", ChatUploaded.serializer())
    /** The message as the server has it now. */
    public suspend fun send(message: ChatMessage, uploads: Map<String, String>, chat: String): ChatMessage = message(http.post("workspace/chats/$chat/messages", message.body(uploads)))
    /** The message with a big file, before the file itself. */
    internal suspend fun place(message: ChatMessage, upload: String, poster: String?, chat: String): ChatMessage = message(http.post("workspace/chats/$chat/messages", message.waitingBody(upload, poster)))
    /** All of a big file is there. The server may need a while to prepare it: then it still waits in the answer. */
    public suspend fun ready(message: String, chat: String): ChatMessage = message(http.post("workspace/chats/$chat/messages/$message/ready"))
    private fun message(answer: JsonElement): ChatMessage {
        return runCatching { WorkspaceJson.decodeFromJsonElement(SentMessage.serializer(), answer) }.getOrNull()?.message?.sent() ?: throw WorkspaceError.Unreadable()
    }
    public suspend fun edit(message: String, text: String, chat: String) { patch("/$chat/messages/$message", texts("text" to text)) }
    public suspend fun delete(messages: Collection<String>, chat: String) { post("/$chat/messages/delete", "ids" to list(messages)) }
    public suspend fun pin(message: String, isPinned: Boolean, chat: String) { post("/$chat/messages/$message/pin", "pinned" to JsonPrimitive(isPinned)) }
    /** Without an emoji the reaction is taken back. */
    public suspend fun react(emoji: String?, message: String, chat: String) { post("/$chat/messages/$message/react", "emoji" to (emoji?.let(::JsonPrimitive) ?: JsonNull)) }
    public suspend fun vote(option: Int, message: String, chat: String) { post("/$chat/messages/$message/vote", "option" to JsonPrimitive(option)) }

    /** Each chat with the last message that was read in it. */
    public suspend fun read(chats: Map<String, String?>) {
        post("/read", "chats" to JsonArray(chats.map { (id, upTo) -> texts(*listOfNotNull("id" to id, upTo?.let { "upTo" to it }).toTypedArray()) }))
    }
    public suspend fun make(id: String, name: String, people: Collection<Int>) { post("", "id" to JsonPrimitive(id), "name" to JsonPrimitive(name), "people" to JsonArray(people.map(::JsonPrimitive))) }
    public suspend fun change(chat: String, what: Map<String, JsonElement>) { patch("/$chat", JsonObject(what)) }
    public suspend fun archive(ids: Collection<String>, isAway: Boolean) { post("/archive", "ids" to list(ids), "away" to JsonPrimitive(isAway)) }
    public suspend fun leave(ids: Collection<String>) { post("/leave", "ids" to list(ids)) }
    public suspend fun pins(ids: List<String>) { http.put("workspace/chats/pins", JsonObject(mapOf("ids" to list(ids)))) }
    public suspend fun add(people: Collection<Int>, chat: String) { post("/$chat/people", "people" to JsonArray(people.map(::JsonPrimitive))) }
    public suspend fun remove(person: Int, chat: String) { http.delete("workspace/chats/$chat/people/$person") }
    public suspend fun set(person: Int, standing: ChatPerson.Standing, chat: String) { patch("/$chat/people/$person", texts("standing" to standing.word)) }

    /** How many GB the phone of each person may keep. Only for a super admin. */
    public suspend fun phones(): Map<Int, Int> = http.get("workspace/chats/storage", ChatPhones.serializer()).people.associate { it.id to it.gb }
    public suspend fun setPhone(person: Int, gb: Int) { http.put("workspace/chats/storage/$person", JsonObject(mapOf("gb" to JsonPrimitive(gb)))) }

    private suspend fun patch(path: String, body: JsonObject) { http.write("PATCH", "workspace/chats$path", body.asBody()) }

    public companion object { public const val PART: Int = 6 * 1024 * 1024 }
}
