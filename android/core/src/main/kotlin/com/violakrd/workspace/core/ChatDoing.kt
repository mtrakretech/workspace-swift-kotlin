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

        /** One short line for all of them, as "Sara is typing…". Nothing when nobody here does anything. */
        public fun words(all: List<ChatDoing>, chat: Chat): String? {
            val here = all.filter { it.chat == chat.id }.mapNotNull { one -> chat.person(one.person)?.let { it.name.trim().substringBefore(' ') to one.what } }
            val (name, what) = here.firstOrNull() ?: return null
            val same = here.filter { it.second == what }
            val who = when (same.size) { 1 -> "$name is"; 2 -> "$name and ${same[1].first} are"; else -> "${same.size} people are" }
            return "$who ${what.words}…"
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
