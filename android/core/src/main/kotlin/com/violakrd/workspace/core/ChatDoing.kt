package com.violakrd.workspace.core

import kotlinx.serialization.Serializable

/** Somebody is writing, recording or sending something in a chat, right now. */
public data class ChatDoing(val chat: String, val person: Int, val what: What) {
    public enum class What(public val word: String, internal val words: String) {
        Typing("typing", "typing"), Recording("recording", "recording"), Photo("photo", "sending a photo"), Video("video", "sending a video"),
        File("file", "sending a file"), Voice("voice", "sending a voice message"),
    }

    @Serializable
    internal data class Answer(val doing: List<One> = emptyList()) {
        @Serializable
        internal data class One(val chat: String, val person: Int, val what: String)

        /** A later server may know more than this app. */
        fun known(): List<ChatDoing> = doing.mapNotNull { one -> What.entries.firstOrNull { it.word == one.what }?.let { ChatDoing(one.chat, one.person, it) } }
    }

    public companion object {
        /** The server forgets it after twelve seconds, so it is said again before that. */
        public const val RENEWAL: Long = 6_000

        /** Everybody who does something in this chat, each kind once, in the order in which the server names them. */
        public fun groups(all: List<ChatDoing>, chat: Chat): List<Group> = all.filter { it.chat == chat.id }.mapNotNull { one -> chat.person(one.person)?.let { one.what to it } }
            .groupBy({ it.first }, { it.second }).map { (what, people) -> Group(what, people) }
    }

    /** Those who do the same thing in one chat, as "Sara and Karo are typing". */
    public data class Group(val what: What, val people: List<ChatPerson>) {
        public val words: String get() {
            fun first(one: ChatPerson) = one.name.trim().substringBefore(' ')
            val who = when (people.size) { 1 -> "${first(people[0])} is"; 2 -> "${first(people[0])} and ${first(people[1])} are"; else -> "${people.size} people are" }
            return "$who ${what.words}"
        }
    }
}

/** What the others see while one of these is on its way. */
public val ChatMedia.Kind.doing: ChatDoing.What get() = when (this) {
    ChatMedia.Kind.Photo -> ChatDoing.What.Photo
    ChatMedia.Kind.Video -> ChatDoing.What.Video
    ChatMedia.Kind.Voice -> ChatDoing.What.Voice
    else -> ChatDoing.What.File
}
