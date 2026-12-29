package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

// Password Manager. Nothing of it is ever written to the phone or to a log.

@Serializable
public data class SavedLogin(
    val id: Int? = null, val name: String = "", val url: String? = null, val email: String? = null, val password: String? = null, val codes: String? = null, val twoFactor: String? = null,
    val createdBy: String? = null, val createdByAvatar: String? = null,
) {
    /** So that it can never end up in a log by accident. */
    override fun toString(): String = "SavedLogin($id)"

    /** Only a page of the web gets a button. */
    val site: String? get() = url?.trim()?.takeIf { Regex("(?i)^https?://\\S+$").matches(it) }

    val problem: String?
        get() = when {
            name.isBlank() -> "Write the name of the service."
            name.trim().length > 200 -> "The name can have 200 letters."
            !url.isNullOrBlank() && (site == null || url.length > 2048) -> "The website needs to start with https:// or http://."
            (email?.length ?: 0) > 320 -> "The email or username is too long."
            (password?.length ?: 0) > 4096 -> "The password is too long."
            (codes?.length ?: 0) > 10_000 || (twoFactor?.length ?: 0) > 10_000 -> "The recovery details can have 10,000 letters."
            else -> null
        }

    /** Every field goes along: the server writes the whole entry again. */
    internal fun body(): JsonObject {
        fun text(value: String?) = if (value.isNullOrEmpty()) JsonNull else JsonPrimitive(value)
        return JsonObject(listOfNotNull(id?.let { "id" to JsonPrimitive(it) }, "name" to JsonPrimitive(name.trim()), "url" to text(url?.trim()), "email" to text(email?.trim()), "password" to text(password), "codes" to text(codes), "twoFactor" to text(twoFactor)).toMap())
    }
}

/** Whether something private may still be open when the person comes back to the app. */
public class AwayLock(private val grace: Long) {
    private var since: Long? = null

    public fun left(now: Long) { since = now }
    /** Still away since that moment, and not back in between. */
    public fun isSince(moment: Long): Boolean = since == moment
    /** Returns whether it was too long. */
    public fun back(now: Long): Boolean = (since?.let { now - it >= grace } == true).also { since = null }
}

@Serializable internal data class SavedLogins(val items: List<SavedLogin> = emptyList())

// Support

public enum class SupportLanguage(public val code: String, public val title: String, public val ask: String, public val message: String, public val send: String, public val topics: List<String>) {
    Kurdish("ckb", "کوردی", "پرسیارەکەت دەربارەی چییە؟", "پەیامەکەت", "ناردن", listOf("پۆست و دیزاین", "ڤیدیۆ و ڕیل", "سپۆنسەر", "ناوەڕۆک", "بابەتێکی تر")),
    Arabic("ar", "العربية", "ما موضوع سؤالك؟", "رسالتك", "إرسال", listOf("منشور وتصميم", "فيديو أو ريل", "إعلان ممول", "المحتوى", "موضوع آخر")),
    English("en", "English", "What is your question about?", "Your message", "Send", listOf("Post or design", "Video or reel", "Sponsorship", "Content", "Something else"));

    public companion object {
        public val codes: List<String> = listOf("post", "video", "sponsor", "content", "other")
        public fun topic(code: String): String = English.topics.getOrNull(codes.indexOf(code)) ?: "Direct conversation"
    }
}

@Serializable
public data class SupportHome(val threads: List<Thread> = emptyList(), @SerialName("manager") val isManager: Boolean = false, val phone: String? = null, val email: String? = null) {
    @Serializable
    public data class Thread(val id: String, val topic: String = "", @Serializable(LooseBoolean::class) val approved: Boolean = false, @SerialName("updated_at") private val updated: String? = null) {
        val title: String get() = SupportLanguage.topic(topic)
        val moment: Instant? get() = parseWorkspaceTime(updated)
    }

    /** Only something that is a number or an address gets its button. */
    val callable: String? get() = phone?.replace(Regex("[\\s()-]"), "")?.takeIf { Regex("\\+?\\d{6,15}").matches(it) }
    val writable: String? get() = email?.takeIf { Regex("[^\\s@?:]+@[^\\s@?:]+\\.[^\\s@?:]+").matches(it) }
}

@Serializable
public data class SupportTalk(val thread: SupportHome.Thread, val messages: List<Message> = emptyList()) {
    @Serializable public data class Message(val id: Int, val name: String = "", val body: String = "", @SerialName("created_at") private val created: String? = null) { val moment: Instant? get() = parseWorkspaceTime(created) }
}

@Serializable
public data class SupportDirectory(val roles: List<Role> = emptyList(), val users: List<Person> = emptyList()) {
    @Serializable public data class Role(val slug: String, val name: String = "")
    @Serializable public data class Person(val id: Int, val name: String = "")
}

public data class Recipients(val roles: Set<String> = emptySet(), val people: Set<Int> = emptySet()) {
    val isEmpty: Boolean get() = roles.isEmpty() && people.isEmpty()
    val problem: String? get() = if (roles.size > 20) "Choose 20 roles at most." else if (people.size > 100) "Choose 100 people at most." else null
    internal fun parts(): Map<String, JsonArray> = mapOf("roles" to JsonArray(roles.map(::JsonPrimitive)), "users" to JsonArray(people.map(::JsonPrimitive)))
}

// Feedback

@Serializable
public data class FeedbackPage(val items: List<Voice> = emptyList(), @SerialName("own_rating") val own: Own? = null, @SerialName("has_submitted") val hasOwn: Boolean = false) {
    @Serializable public data class Own(val rating: Int = 5, val message: String? = null)

    @Serializable
    public data class Voice(
        val rating: Int = 5, val message: String = "", @SerialName("created_at") private val created: String? = null,
        @SerialName("author_name") val name: String = "", @SerialName("author_type") private val type: String = "", @SerialName("author_image") val picture: String? = null,
    ) {
        val moment: Instant? get() = parseWorkspaceTime(created)
        val isClient: Boolean get() = type == "client"
    }

    val newestFirst: List<Voice> get() = items.sortedByDescending { it.moment ?: Instant.EPOCH }

    public companion object { public val words: List<String> = listOf("Poor", "Fair", "Good", "Great", "Excellent") }
}
