package com.violakrd.workspace.core

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import java.net.URLEncoder
import java.security.SecureRandom
import kotlin.io.encoding.Base64

/** What a push message asks the phone to do. The server sends plain fields and leaves the drawing to the app. */
public sealed interface PushMessage {
    /** [id] is the announcement's, so the same one never lies there twice. [sound] is null for a server that names none. */
    public data class Alert(val id: String?, val title: String, val body: String, val url: String?, val isSilent: Boolean, val sound: AlertSound?, val face: Face? = null) : PushMessage {
        /** The chat it comes from. The server wraps the link of every alert once more, so it is read and not searched for words. */
        public val chat: String? get() = (Destination.parse(url) as? Destination.ChatRoom)?.id
    }
    /** The picture of a chat on its alert. Without an [address] the phone draws the sign or the letters itself. [look] is team, client, group or photo. */
    public data class Face(val chat: String, val look: String, val address: String? = null) {
        /** The picture under a name that changes only with it. */
        public val file: String? get() = address?.let(name::find)?.let { "${it.groupValues[1]}-${it.groupValues[2]}" }
        private companion object { val name = Regex("/chats/face/([0-9a-f-]{36})/([0-9a-f]{12})/") }
    }
    /** The whole list of today's reminder cards, as JSON text. An older one than the last is out of date. */
    public data class Reminders(val at: Long, val cards: String) : PushMessage
    public data class ReminderLogo(val name: String, val logo: String) : PushMessage
    /** New stories can be loaded before anyone opens the app. The ticket is the permission. */
    public data class Stories(val ticket: String) : PushMessage
    /** A kind that only a newer app knows. Nothing may appear for it. */
    public data object Unknown : PushMessage

    public companion object {
        public fun of(fields: Map<String, String>): PushMessage {
            // Stories travel under the name of a kind that older apps swallow, so they are looked for first.
            fields["stories"]?.ifBlank { null }?.let { return Stories(it) }
            when (fields["kind"]) {
                null, "" -> Unit
                "reminders" -> return Reminders(fields["at"]?.toLongOrNull() ?: 0, fields["cards"] ?: "[]")
                "reminder-logo" -> return ReminderLogo(fields["name"] ?: return Unknown, fields["logo"] ?: return Unknown)
                else -> return Unknown
            }
            val title = fields["title"].orEmpty()
            val body = fields["body"].orEmpty()
            if (title.isBlank() && body.isBlank()) return Unknown
            return Alert(
                fields["id"]?.ifBlank { null }, title.ifBlank { "Viola Workspace" }, body, fields["url"]?.ifBlank { null }, fields["silent"] == "1",
                fields["sound_id"]?.toIntOrNull()?.let { AlertSound(it, fields["sound_url"]) },
                fields["chat"]?.ifBlank { null }?.let { Face(it, fields["look"] ?: "group", fields["face"]?.ifBlank { null }) },
            )
        }
    }
}

/** The sound an administrator chose for everyone. Without an id it is the phone's own. */
@Serializable
public data class AlertSound(val id: Int? = null, val url: String? = null) {
    public val isCustom: Boolean get() = (id ?: 0) > 0 && !url.isNullOrBlank()

    public companion object {
        /** The server takes at most 3 MB. */
        public const val LARGEST: Long = 4L * 1024 * 1024

        /** A sound file and not a page that says "not found". */
        public fun isWave(start: ByteArray): Boolean =
            start.size >= 12 && start.decodeToString(0, 4) == "RIFF" && start.decodeToString(8, 12) == "WAVE"
    }
}

/**
 * This phone as the server knows it. It speaks web push, so a phone has an invented address that ends in its token,
 * and two keys that encrypt nothing but prove that it is the same phone when another person signs in on it.
 */
public data class PhoneAddress(val endpoint: String, val key: String, val secret: String) {
    public companion object {
        public fun endpoint(token: String): String = "https://fcm.violakrd.app/" + URLEncoder.encode(token, "UTF-8")

        /** Two new keys, of the lengths the server checks: 87 and 22 letters. */
        public fun newKeys(random: SecureRandom = SecureRandom()): Pair<String, String> {
            val plain = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
            return plain.encode(ByteArray(65).also(random::nextBytes)) to plain.encode(ByteArray(16).also(random::nextBytes))
        }
    }
}

/** A sound comes from our own site or not at all. */
public fun Workspace.soundAddress(sound: AlertSound): HttpUrl? = http.resolve(sound.url)?.takeIf { it.host == http.site.host }
