package com.violakrd.workspace.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.text.BreakIterator
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

/** A moment as the chats write it: seconds since 1970, with a fraction. */
internal object Seconds : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Seconds", PrimitiveKind.DOUBLE)
    override fun serialize(encoder: Encoder, value: Instant): Unit = encoder.encodeDouble(value.toEpochMilli() / 1000.0)
    override fun deserialize(decoder: Decoder): Instant = Instant.ofEpochMilli(Math.round(decoder.decodeDouble() * 1000))
}

/** Somebody in a chat. */
@Serializable
public data class ChatPerson(
    val id: Int,
    val name: String = "",
    val photo: String? = null,
    /** The small word beside the name: Founder, Designer. */
    val tag: String? = null,
    val standing: Standing = Standing.Member,
    val isClient: Boolean = false,
    /** Whose account of a client it is. Such a person can only join the group of their own company. */
    val clientId: Int? = null,
    val isOnline: Boolean = false,
    @Serializable(with = Seconds::class) val lastSeen: Instant? = null,
) {
    @Serializable
    public enum class Standing(public val word: String) { @SerialName("owner") Owner("owner"), @SerialName("admin") Admin("admin"), @SerialName("member") Member("member") }
}

/** What the people without a role may do in a group. */
@Serializable
public data class ChatRules(
    val canSend: Boolean = true,
    val canSendMedia: Boolean = true,
    val canAdd: Boolean = false,
    val canPin: Boolean = false,
    val canChangeInfo: Boolean = false,
    val seesHistory: Boolean = true,
    val reactions: Reactions = Reactions.All,
    /** Seconds between two messages of one person. */
    val pause: Int = 0,
) {
    @Serializable
    public enum class Reactions { @SerialName("all") All, @SerialName("some") Some, @SerialName("none") None }

    public companion object { public val pauses: List<Int> = listOf(0, 5, 10, 30, 60, 300, 900, 3600) }
}

@Serializable
public data class Chat(
    val id: String,
    val kind: Kind,
    val name: String = "",
    val people: List<ChatPerson> = emptyList(),
    val about: String = "",
    /** The client's logo, or a picture that was chosen. */
    val photo: String? = null,
    val clientId: Int? = null,
    val rules: ChatRules = ChatRules(),
    val last: ChatMessage? = null,
    val unread: Int = 0,
    /** Counts every change in it, so the phone knows when there is something to fetch. */
    val revision: Int = 0,
    val isMarkedUnread: Boolean = false,
    val isPinned: Boolean = false,
    val isMuted: Boolean = false,
    val isArchived: Boolean = false,
    val pinned: List<ChatMessage> = emptyList(),
) {
    @Serializable
    public enum class Kind { @SerialName("team") Team, @SerialName("client") Client, @SerialName("group") Group }
    public enum class Right { Send, SendMedia, Add, Pin, ChangeInfo, Manage }

    public fun person(id: Int): ChatPerson? = people.firstOrNull { it.id == id }

    /** A picture that was chosen for this chat fills its circle. A client's logo stands whole inside it. */
    public val hasOwnPhoto: Boolean get() = photo?.let { it.startsWith("file:") || "/workspace/chats/" in it } == true

    /** The one who made the group and its administrators may do everything in it. */
    public fun may(right: Right, me: Int): Boolean {
        // Everybody of the team is in the team's chat by themselves.
        val person = person(me)?.takeUnless { right == Right.Add && kind == Kind.Team } ?: return false
        if (person.standing != ChatPerson.Standing.Member) return true
        return when (right) {
            Right.Send -> rules.canSend
            Right.SendMedia -> rules.canSend && rules.canSendMedia
            Right.Add -> rules.canAdd
            Right.Pin -> rules.canPin
            Right.ChangeInfo -> rules.canChangeInfo
            Right.Manage -> false
        }
    }

    /** The team may join every group, and a client only the one of their own company. */
    public fun canTake(one: ChatPerson): Boolean =
        person(one.id) == null && kind != Kind.Team && (!one.isClient || kind == Kind.Client && one.clientId != null && one.clientId == clientId)

    /** "14 members, 3 online" */
    public val crowd: String get() {
        val online = people.count { it.isOnline }
        return "${people.size} ${if (people.size == 1) "member" else "members"}" + if (online > 1) ", $online online" else ""
    }
}

@Serializable
public data class ChatMedia(
    val id: String = ChatMessage.newId(),
    val kind: Kind = Kind.File,
    /** An address of the server, or a file on this phone while it is on its way. */
    val address: String = "",
    val preview: String? = null,
    val name: String? = null,
    val bytes: Long = 0,
    val width: Int? = null,
    val height: Int? = null,
    val seconds: Double? = null,
    /** How loud a voice message is, from 0 to 100. */
    val wave: List<Int> = emptyList(),
    /** The file of the server that this one shows or is a copy of. Sent on, it needs no upload. */
    val source: String? = null,
    /** The addresses of the server, while the file of this phone is still shown. */
    val there: There? = null,
    /** How many percent of the file have arrived, while its message stands there already. -1 when the server could not prepare it. */
    val waiting: Int? = null,
) {
    @Serializable
    public data class There(val address: String, val preview: String? = null)

    @Serializable
    public enum class Kind(public val word: String) {
        @SerialName("photo") Photo("photo"), @SerialName("video") Video("video"), @SerialName("voice") Voice("voice"), @SerialName("music") Music("music"), @SerialName("file") File("file"),
    }

    /** The same file for another message. Each one in a chat has a name of its own. */
    public val again: ChatMedia get() = copy(id = ChatMessage.newId())
    public val isSeen: Boolean get() = kind == Kind.Photo || kind == Kind.Video
    public val isHere: Boolean get() = address.startsWith("file:")
    /** Width against height, never so thin or flat that nothing can be seen. */
    public val shape: Float get() = if ((width ?: 0) > 0 && (height ?: 0) > 0) (width!!.toFloat() / height!!).coerceIn(0.62f, 1.9f) else 1f
}

/** A question with answers to choose from, or a list to tick off. */
@Serializable
public data class ChatPoll(val question: String, val options: List<Option>, val showsVoters: Boolean = true, val allowsMany: Boolean = false, val isChecklist: Boolean = false) {
    @Serializable
    public data class Option(val id: Int, val text: String, val voters: List<Int> = emptyList())

    public val isReady: Boolean get() = question.isNotBlank() && options.size >= if (isChecklist) 1 else 2
    public val voters: Set<Int> get() = options.flatMapTo(mutableSetOf()) { it.voters }
    public fun share(option: Option): Float = voters.size.let { if (it == 0) 0f else option.voters.size.toFloat() / it }

    /** The same answer again takes the vote back. With one answer each, a new one takes the place of the last. */
    public fun chosen(option: Int, person: Int): ChatPoll {
        val picked = options.firstOrNull { it.id == option } ?: return this
        val had = person in picked.voters
        return copy(options = options.map { one ->
            when {
                isChecklist -> if (one.id == option) one.copy(voters = if (picked.voters.isEmpty()) listOf(person) else emptyList()) else one
                one.id == option -> one.copy(voters = one.voters - person + if (had) emptyList() else listOf(person))
                allowsMany -> one
                else -> one.copy(voters = one.voters - person)
            }
        })
    }

    public companion object {
        public const val MOST: Int = 12
        public fun of(question: String, answers: List<String>, showsVoters: Boolean = true, allowsMany: Boolean = false, isChecklist: Boolean = false): ChatPoll =
            ChatPoll(question.trim(), answers.map { it.trim() }.filter { it.isNotEmpty() }.take(MOST).mapIndexed { place, text -> Option(place, text) }, showsVoters, allowsMany, isChecklist)
    }
}

@Serializable
public data class ChatSpot(val latitude: Double, val longitude: Double, val name: String = "")

@Serializable
public data class ChatReaction(val emoji: String, val people: List<Int>)

@Serializable
public data class ChatMessage(
    /** Made on the phone, so a message that is sent twice by a bad connection still stands there once. */
    val id: String = newId(),
    /** Whose message it is. Nobody's for a line such as "Sara pinned a message". */
    val from: Int? = null,
    val text: String = "",
    @Serializable(with = Seconds::class) val at: Instant = Instant.now(),
    /** The name it was written under, for somebody who is not in the group any more. */
    val author: String? = null,
    /** Its place in the conversation, given by the server. */
    val seq: Long? = null,
    val media: List<ChatMedia> = emptyList(),
    val poll: ChatPoll? = null,
    val spot: ChatSpot? = null,
    val replyTo: String? = null,
    /** The name of the one who wrote it first. */
    val forwardedFrom: String? = null,
    val reactions: List<ChatReaction> = emptyList(),
    val isEdited: Boolean = false,
    val isPinned: Boolean = false,
    val state: State = State.Sent,
    /** Who has seen it, and when. */
    val seen: Map<Int, @Serializable(with = Seconds::class) Instant> = emptyMap(),
) {
    @Serializable
    public enum class State { Sending, Sent, Failed }

    public val isNote: Boolean get() = from == null
    /** Also for somebody who has left the group since. */
    public fun writer(chat: Chat): String = from?.let(chat::person)?.name ?: author ?: "Somebody"

    /** The same heart again takes it away; another one takes its place, as one person has one reaction. */
    public fun reacted(emoji: String, person: Int): ChatMessage {
        val had = reactions.any { it.emoji == emoji && person in it.people }
        val others = reactions.map { it.copy(people = it.people - person) }
        val all = when {
            had -> others
            others.any { it.emoji == emoji } -> others.map { if (it.emoji == emoji) it.copy(people = it.people + person) else it }
            else -> others + ChatReaction(emoji, listOf(person))
        }
        return copy(reactions = all.filter { it.people.isNotEmpty() })
    }

    /** What this person answered with. */
    public fun reactionsOf(person: Int): List<String> = reactions.filter { person in it.people }.map { it.emoji }

    /** One to three emoji alone stand large and without a bubble. */
    public val isLargeEmoji: Boolean get() {
        val words = text.trim()
        if (words.isEmpty() || words.length > 60 || media.isNotEmpty() || poll != null || spot != null || replyTo != null || forwardedFrom != null) return false
        return emoji(words)?.let { it in 1..3 } == true
    }

    /** What the list of chats and a reply say about it. */
    public val summary: String get() {
        if (text.isNotEmpty()) return text.split('\n', '\r').filter { it.isNotEmpty() }.joinToString(" ")
        poll?.let { return (if (it.isChecklist) "Checklist: " else "Poll: ") + it.question }
        if (spot != null) return "Location"
        val first = media.firstOrNull() ?: return ""
        if (media.mapTo(mutableSetOf()) { it.kind } == setOf(ChatMedia.Kind.Photo, ChatMedia.Kind.Video)) return "${media.size} photos and videos"
        return when (first.kind) {
            ChatMedia.Kind.Photo -> if (media.size > 1) "${media.size} photos" else "Photo"
            ChatMedia.Kind.Video -> if (media.size > 1) "${media.size} videos" else "Video"
            ChatMedia.Kind.Voice -> "Voice message"
            ChatMedia.Kind.Music, ChatMedia.Kind.File -> first.name?.ifEmpty { null } ?: "File"
        }
    }

    /** Where in the text its addresses stand, and where each leads. */
    public val links: List<Pair<IntRange, String>> get() = if ('.' !in text) emptyList() else address.findAll(text).mapNotNull { found ->
        val words = found.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'', '،', '؟')
        val isWhole = words.startsWith("http://", true) || words.startsWith("https://", true)
        if (!isWhole && words.substringBefore('/').substringAfterLast('.').lowercase() !in endings) return@mapNotNull null
        (found.range.first until found.range.first + words.length) to if (isWhole) words else "https://$words"
    }.toList()

    public companion object {
        /** Written as the server writes it, since it compares the letters. */
        public fun newId(): String = UUID.randomUUID().toString()

        private val address = Regex("""(?<![\w@.])(?:https?://[^\s<>]+|(?:[a-z0-9-]+\.)+[a-z]{2,}(?::\d+)?(?:/[^\s<>]*)?)(?!@)""", RegexOption.IGNORE_CASE)
        private val endings = setOf("com", "net", "org", "io", "co", "app", "iq", "krd", "me", "tv", "dev", "info", "ai", "edu", "gov", "biz", "shop", "store", "online", "site", "link", "uk", "us", "de", "tr", "ae", "se", "ly", "gl", "be", "eu", "design", "studio", "agency")

        /** How many emoji the text has, or nothing when anything else is in it. */
        private fun emoji(words: String): Int? {
            val cuts = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(words) }
            var count = 0; var from = cuts.first(); var to = cuts.next()
            while (to != BreakIterator.DONE) {
                val letter = words.substring(from, to)
                if (!letter.isPicture()) return null
                count++; from = to; to = cuts.next()
            }
            return count
        }

        private fun String.isPicture(): Boolean {
            val first = codePointAt(0)
            if (first in 0x1F000..0x1FAFF) return true
            // The older signs are pictures only when the text says so.
            return (first in 0x2190..0x2BFF || first in setOf(0x203C, 0x2049, 0x3030, 0x303D, 0x3297, 0x3299)) && ('\uFE0F' in this || first in standing)
        }
        private val standing = (listOf(0x231A, 0x231B, 0x23F0, 0x23F3, 0x25FD, 0x25FE, 0x2614, 0x2615, 0x267F, 0x2693, 0x26A1, 0x26AA, 0x26AB, 0x26BD, 0x26BE, 0x26C4, 0x26C5, 0x26CE, 0x26D4, 0x26EA, 0x26F2, 0x26F3, 0x26F5, 0x26FA, 0x26FD,
            0x2705, 0x270A, 0x270B, 0x2728, 0x274C, 0x274E, 0x2753, 0x2754, 0x2755, 0x2757, 0x2795, 0x2796, 0x2797, 0x27B0, 0x27BF, 0x2B1B, 0x2B1C, 0x2B50, 0x2B55) + (0x23E9..0x23EC) + (0x2648..0x2653)).toSet()
    }
}

/** One line of a conversation, with what its place says about its look. */
public sealed interface ChatLine {
    public val id: String
    public data class Day(val day: LocalDate) : ChatLine { override val id: String get() = "day-$day" }
    public data object Unread : ChatLine { override val id: String get() = "unread" }
    public data class Note(val message: ChatMessage) : ChatLine { override val id: String get() = message.id }
    /** [isFirst] shows the name, and with [isLast] a group of messages ends. */
    public data class Said(val message: ChatMessage, val isFirst: Boolean, val isLast: Boolean) : ChatLine { override val id: String get() = message.id }

    public companion object {
        private fun day(at: Instant) = at.atZone(WorkspaceZone).toLocalDate()

        /** Oldest first. Messages of one person stand together while no more than five minutes pass between them. */
        public fun lines(messages: List<ChatMessage>, firstUnread: String? = null): List<ChatLine> {
            val days = messages.map { day(it.at) }
            fun together(one: Int, next: Int): Boolean {
                if (one < 0 || next > messages.lastIndex) return false
                val (a, b) = messages[one] to messages[next]
                return a.from != null && a.from == b.from && b.id != firstUnread && days[one] == days[next] && Duration.between(a.at, b.at).seconds <= 300
            }
            return buildList(messages.size + 8) {
                messages.forEachIndexed { place, one ->
                    if (place == 0 || days[place - 1] != days[place]) add(Day(days[place]))
                    if (one.id == firstUnread) add(Unread)
                    add(if (one.isNote) Note(one) else Said(one, !together(place - 1, place), !together(place, place + 1)))
                }
            }
        }
    }
}

public object ChatWords {
    private fun style(pattern: String) = DateTimeFormatter.ofPattern(pattern, Locale.US)
    private val hour = style("h:mm a")
    private val short = style("EEE"); private val long = style("EEEE")
    private val day = style("dd/MM"); private val dayAndYear = style("dd/MM/yy")
    private val month = style("MMMM d"); private val monthAndYear = style("MMMM d, yyyy")
    private fun Instant.day() = atZone(WorkspaceZone).toLocalDate()

    /** "0:07", "12:40" */
    public fun length(seconds: Double): String = seconds.coerceAtLeast(0.0).toInt().let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }

    public fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
        else -> "${maxOf(1, bytes shr 10)} KB"
    }

    /** "1:39 PM" */
    public fun time(at: Instant): String = hour.format(at.atZone(WorkspaceZone))

    /** A time today, a weekday this week, then a date. */
    public fun moment(at: Instant, now: Instant = Instant.now()): String {
        val then = at.day(); val today = now.day()
        return when (ChronoUnit.DAYS.between(then, today)) {
            0L -> time(at)
            in 1L..6L -> short.format(then)
            else -> (if (then.year == today.year) day else dayAndYear).format(then)
        }
    }

    /** In the list of chats: "Today, 1:39 PM", "Yesterday, 1:39 PM", "Tuesday", then "December 20". */
    public fun listed(at: Instant, now: Instant = Instant.now()): String = when (ChronoUnit.DAYS.between(at.day(), now.day())) {
        0L -> "Today, ${time(at)}"
        1L -> "Yesterday, ${time(at)}"
        in 2L..6L -> long.format(at.day())
        else -> day(at.day(), now)
    }

    /** A day and its hour: "Today at 1:39 PM", "Yesterday at 1:39 PM", "December 30 at 1:39 PM". */
    public fun exact(at: Instant, now: Instant = Instant.now()): String = "${if (ChronoUnit.DAYS.between(at.day(), now.day()) == 1L) "Yesterday" else day(at.day(), now)} at ${time(at)}"

    /** Between the messages: "Today", "December 30". */
    public fun day(day: LocalDate, now: Instant = Instant.now()): String = now.day().let { today -> if (day == today) "Today" else (if (day.year == today.year) month else monthAndYear).format(day) }

    public fun presence(person: ChatPerson, now: Instant = Instant.now()): String {
        if (person.isOnline) return "online"
        val seen = person.lastSeen ?: return "last seen recently"
        val minutes = Duration.between(seen, now).toMinutes()
        return when {
            minutes < 1 -> "last seen just now"
            minutes < 60 -> "last seen $minutes min ago"
            seen.day() == now.day() -> "last seen at ${time(seen)}"
            else -> "last seen ${moment(seen, now)}"
        }
    }

    public fun pause(seconds: Int): String = when { seconds == 0 -> "Off"; seconds < 60 -> "${seconds}s"; seconds < 3600 -> "${seconds / 60}m"; else -> "${seconds / 3600}h" }
}

/** Pinned ones first, in the order that was chosen, then the newest. */
public fun List<Chat>.shown(clients: Boolean, isArchive: Boolean = false, words: String = ""): List<Chat> {
    val wanted = words.trim()
    val (pinned, others) = filter { it.isArchived == isArchive && (isArchive || wanted.isNotEmpty() || clients == (it.kind == Chat.Kind.Client)) && (wanted.isEmpty() || it.name.contains(wanted, ignoreCase = true)) }.partition { it.isPinned }
    return pinned + others.sortedByDescending { it.last?.at ?: Instant.EPOCH }
}

/** The number on the button in the bar: silent chats do not count. */
public val List<Chat>.unread: Int get() = sumOf { if (it.isMuted || it.isArchived) 0 else maxOf(it.unread, if (it.isMarkedUnread) 1 else 0) }
