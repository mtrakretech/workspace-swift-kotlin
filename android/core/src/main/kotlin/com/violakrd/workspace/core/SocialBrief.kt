package com.violakrd.workspace.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.MultipartBody

public enum class AskKind { Line, Paragraph, Url, Phone, Email, Links, Three, Many, One, Ratings, Ranking, List, Files, Confirm }

/** One question in one language. [options] stay in English, because that is what the server keeps. */
public data class Ask(val key: String, val kind: AskKind, val options: List<String> = emptyList(), val isRequired: Boolean = false, val label: String = key, val hint: String = "")
public data class AskPage(val id: String, val title: String, val words: String, val asks: List<Ask>)

/** The fourteen pages of the Social Media Brief in English, Kurdish and Arabic, from a file inside the app. */
public class SocialForm(text: String) {
    @Serializable internal data class Item(val key: String, val kind: String, val options: List<String> = emptyList(), val isRequired: Boolean = false)
    @Serializable internal data class Page(val id: String, val questions: List<Item>)
    @Serializable internal data class Language(val name: String, val fromRight: Boolean, val words: Map<String, String>, val pages: Map<String, List<String>>, val questions: Map<String, List<String>>, val options: Map<String, String> = emptyMap())
    @Serializable internal data class Whole(val pages: List<Page>, val languages: Map<String, Language>)

    private val whole = WorkspaceJson.decodeFromString(Whole.serializer(), text)
    private val english = whole.languages.getValue("en")
    private fun language(code: String) = whole.languages[code] ?: english
    private val made = whole.languages.keys.associateWith { code ->
        val language = language(code)
        whole.pages.map { page ->
            val title = language.pages[page.id] ?: english.pages[page.id].orEmpty()
            AskPage(page.id, title.getOrElse(0) { "" }, title.getOrElse(1) { "" }, page.questions.map { item ->
                val words = language.questions[item.key] ?: english.questions[item.key].orEmpty()
                val kind = AskKind.entries.firstOrNull { it.name.equals(item.kind, ignoreCase = true) } ?: AskKind.Line
                Ask(item.key, kind, item.options, item.isRequired, words.getOrElse(0) { item.key }, words.getOrElse(1) { "" })
            })
        }
    }

    public val languages: List<Pair<String, String>> = listOf("en", "ku", "ar").filter { it in whole.languages }.map { it to language(it).name }
    public fun isFromRight(code: String): Boolean = language(code).fromRight
    public fun pages(code: String): List<AskPage> = made[code] ?: made.getValue("en")
    public fun word(code: String, name: String): String = language(code).words[name] ?: english.words[name].orEmpty()
    public fun option(code: String, option: String): String = language(code).options[option] ?: option

    /** What the server asks for before it takes the brief, by the question's key. */
    public fun problems(answers: SocialAnswers, page: Int, code: String): Map<String, String> = buildMap {
        val asks = pages(code)[page].asks
        for (ask in asks) if (ask.isRequired && answers.text(ask.key).isBlank()) put(ask.key, own(code, NEEDED))
        if (asks.any { it.key == "email" }) {
            val email = answers.text("email").trim()
            if (email.isNotEmpty() && !Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+").matches(email)) put("email", own(code, WHOLE_EMAIL))
            else if (email.isEmpty() && answers.text("phone").isBlank() && answers.accounts("social_media_accounts").all { it.url.isBlank() }) put("phone", word(code, "contactNote"))
        }
        for (ask in asks) if (ask.kind == AskKind.Confirm && !answers.isYes(ask.key)) put(ask.key, own(code, NEEDED))
    }

    public companion object {
        public val platforms: List<String> = listOf("Instagram", "TikTok", "LinkedIn", "Facebook", "YouTube", "Snapchat", "X/Twitter", "Website", "Other")
        public val files: List<String> = listOf("image/jpeg", "image/png", "image/webp", "application/pdf", "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/zip", "application/x-zip-compressed")
        public const val MOST_EACH: Long = 10L * 1024 * 1024
        // The website lets the browser say these two, so its texts do not have them.
        private val NEEDED = mapOf("en" to "Please fill this in.", "ku" to "تکایە ئەمە پڕ بکەرەوە.", "ar" to "يرجى ملء هذا الحقل.")
        private val WHOLE_EMAIL = mapOf("en" to "Write a full email address.", "ku" to "ئیمەیڵێکی تەواو بنووسە.", "ar" to "اكتب بريدًا إلكترونيًا كاملًا.")
        private fun own(code: String, words: Map<String, String>) = words[code] ?: words.getValue("en")
    }
}

public data class SocialAccount(val platform: String, val url: String = "")

/** The answers as the server keeps them. What this app does not know stays in them. */
public data class SocialAnswers(val whole: JsonObject = JsonObject(emptyMap())) {
    public val isEmpty: Boolean get() = tidy().whole.isEmpty()
    public fun text(key: String): String = (whole[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    public fun isYes(key: String): Boolean = text(key) in setOf("true", "1")
    public fun list(key: String): List<String> = when (val value = whole[key]) {
        is JsonArray -> value.map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
        is JsonPrimitive -> listOfNotNull(value.contentOrNull?.ifEmpty { null })
        else -> emptyList()
    }
    public fun accounts(key: String): List<SocialAccount> = (whole[key] as? JsonArray).orEmpty().map { one ->
        if (one is JsonObject) SocialAccount(one.word("platform").ifEmpty { "Other" }, one.word("url").ifEmpty { one.word("value") }) else SocialAccount("Other", (one as? JsonPrimitive)?.contentOrNull.orEmpty())
    }
    public fun numbers(key: String): Map<String, Int> = (whole[key] as? JsonObject).orEmpty().mapNotNull { (name, value) -> (value as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.let { name to it } }.toMap()

    private fun with(key: String, value: JsonElement) = SocialAnswers(JsonObject(whole + (key to value)))
    public fun saying(key: String, value: String): SocialAnswers = with(key, JsonPrimitive(value))
    public fun agreeing(key: String, value: Boolean): SocialAnswers = with(key, JsonPrimitive(value))
    public fun listing(key: String, value: List<String>): SocialAnswers = with(key, JsonArray(value.map(::JsonPrimitive)))
    public fun linking(key: String, value: List<SocialAccount>): SocialAnswers = with(key, JsonArray(value.map { JsonObject(mapOf("platform" to JsonPrimitive(it.platform), "url" to JsonPrimitive(it.url))) }))
    public fun counting(key: String, value: Map<String, Int>): SocialAnswers = with(key, JsonObject(value.mapValues { JsonPrimitive(it.value) }))

    /** Puts an option at the end of the order, or takes it out so that the others move up. */
    public fun ranking(key: String, option: String): SocialAnswers {
        val order = numbers(key).entries.sortedBy { it.value }.map { it.key }
        return counting(key, (if (option in order) order - option else order + option).withIndex().associate { it.value to it.index + 1 })
    }

    /** Without empty lines, and without questions that nobody answered. */
    public fun tidy(): SocialAnswers = SocialAnswers(JsonObject(whole.mapNotNull { (key, value) -> clean(value)?.let { key to it } }.toMap()))

    /** What an edit sends. The server puts it onto the old answers, so one that was emptied has to say so. */
    internal fun since(before: SocialAnswers): JsonObject {
        val old = before.tidy().whole
        val new = tidy().whole
        return JsonObject(new.filter { (key, value) -> old[key] != value } + (old.keys - new.keys).associateWith { JsonNull })
    }

    /** An answer as people read it, or null without one. */
    public fun words(ask: Ask): String? = when (ask.kind) {
        AskKind.Links -> accounts(ask.key).filter { it.url.isNotBlank() }.joinToString("\n") { "${it.platform}: ${it.url}" }
        AskKind.Three -> list(ask.key).filter { it.isNotBlank() }.withIndex().joinToString("\n") { "${it.index + 1}. ${it.value}" }
        AskKind.List -> list(ask.key).filter { it.isNotBlank() }.joinToString("\n")
        AskKind.Many -> list(ask.key).filter { it.isNotBlank() }.joinToString(", ")
        AskKind.Ratings -> numbers(ask.key).entries.sortedBy { ask.options.indexOf(it.key) }.joinToString("\n") { "${it.key}: ${it.value} of 5" }
        AskKind.Ranking -> numbers(ask.key).entries.sortedBy { it.value }.joinToString("\n") { "${it.value}. ${it.key}" }
        AskKind.Confirm -> if (isYes(ask.key)) "Yes" else ""
        AskKind.Files -> ""
        else -> text(ask.key)
    }.trim().ifEmpty { null }

    private fun clean(value: JsonElement): JsonElement? = when (value) {
        JsonNull -> null
        is JsonPrimitive -> if (value.isString) value.content.trim().ifEmpty { null }?.let(::JsonPrimitive) else value
        is JsonArray -> value.mapNotNull(::clean).ifEmpty { null }?.let(::JsonArray)
        // An account without an address says nothing.
        is JsonObject -> if ("platform" in value && value.word("url").isBlank() && value.word("value").isBlank()) null else value.mapNotNull { (name, one) -> clean(one)?.let { name to it } }.toMap().ifEmpty { null }?.let(::JsonObject)
    }
}

@Serializable
public data class SocialFile(val id: Int = 0, @SerialName("field_key") val ask: String = "", @SerialName("original_name") val name: String = "", @SerialName("mime_type") val type: String? = null, val size: Long = 0)

@Serializable
public data class SocialBrief(
    val id: Int = 0, val status: String = "", @SerialName("business_name") val businessName: String? = null, val industry: String? = null, val email: String? = null, val phone: String? = null, val website: String? = null,
    @SerialName("client_id") val clientId: Int? = null, @SerialName("created_at") internal val createdAt: String? = null, @SerialName("submitted_at") internal val submittedAt: String? = null,
    @SerialName("attachments_count") val fileCount: Int = 0, internal val data: JsonElement = JsonNull, @SerialName("attachments") val files: List<SocialFile> = emptyList(),
) {
    public val isSubmitted: Boolean get() = status == "submitted"
    public val name: String get() = businessName?.ifBlank { null } ?: "Untitled brief"
    public val date: Instant? get() = parseWorkspaceTime(submittedAt ?: createdAt)
    /** An empty brief comes as a list instead of an object. */
    public val answers: SocialAnswers get() = SocialAnswers(data as? JsonObject ?: JsonObject(emptyMap()))
}

@Serializable
public data class SocialInvitation(
    val id: Int = 0, val label: String = "", val url: String = "", @SerialName("custom_slug") val slug: String? = null, @SerialName("access_mode") internal val mode: String = "none",
    @SerialName("expires_at") internal val expiresAt: String? = null, @SerialName("show_expiry_countdown") val showsCountdown: Boolean = false,
    @SerialName("allow_edit_after_submit") val staysOpen: Boolean = false, @SerialName("is_revoked") val isRevoked: Boolean = false,
) {
    public enum class Lock(public val title: String) { None("Nothing"), Pin("A PIN"), Password("A password") }
    public val lock: Lock get() = Lock.entries.firstOrNull { it.name.equals(mode, ignoreCase = true) } ?: Lock.None
    public val expires: Instant? get() = parseWorkspaceTime(expiresAt)
    public fun isOver(now: Instant): Boolean = isRevoked || expires?.let { it <= now } == true
    public fun state(now: Instant): String = if (isRevoked) "Revoked" else if (isOver(now)) "Expired" else when (lock) { Lock.None -> "Open"; Lock.Pin -> "PIN"; Lock.Password -> "Password" }
}

public data class InvitationDraft(
    val id: Int? = null, val label: String = "", val slug: String = "", val lock: SocialInvitation.Lock = SocialInvitation.Lock.Pin, val code: String = "", val expires: LocalDateTime? = null,
    val showsCountdown: Boolean = false, val staysOpen: Boolean = true, val isRevoked: Boolean = false, private val before: SocialInvitation.Lock? = null,
) {
    public constructor(link: SocialInvitation) : this(link.id, link.label, link.slug.orEmpty(), link.lock, "", link.expires?.atZone(WorkspaceZone)?.toLocalDateTime(), link.showsCountdown, link.staysOpen, link.isRevoked, link.lock)

    /** [needsSlug] when the app could not find out the address of the new link in another way. */
    public fun problem(now: Instant, needsSlug: Boolean = false): String? {
        val wantsCode = lock != before || code.isNotEmpty()
        return when {
            label.isBlank() || label.length > 100 -> "Give the link a name of up to 100 letters."
            needsSlug && slug.isEmpty() -> "Write the end of the address."
            slug.isNotEmpty() && !Regex("[a-z0-9][a-z0-9-]{2,79}").matches(slug) -> "The address takes 3 to 80 small letters, numbers and dashes, and starts with a letter or number."
            lock == SocialInvitation.Lock.Pin && wantsCode && !Regex("[0-9]{6}").matches(code) -> "The PIN has exactly 6 digits."
            lock == SocialInvitation.Lock.Password && wantsCode && code.length !in 8..128 -> "The password has 8 to 128 letters."
            expires != null && !expires.atZone(WorkspaceZone).toInstant().isAfter(now) -> "Choose a time in the future."
            else -> null
        }
    }

    internal fun body(): JsonObject = buildJsonObject {
        put("label", JsonPrimitive(label.trim())); put("custom_slug", slug.ifEmpty { null }.let(::JsonPrimitive)); put("access_mode", JsonPrimitive(lock.name.lowercase()))
        put("access_code", code.ifEmpty { null }.takeIf { lock != SocialInvitation.Lock.None }.let(::JsonPrimitive)); put("expires_at", expires?.format(minute).let(::JsonPrimitive))
        put("allow_edit_after_submit", JsonPrimitive(staysOpen)); put("show_expiry_countdown", JsonPrimitive(showsCountdown && expires != null))
        if (id != null) put("link_state", JsonPrimitive(if (isRevoked) "revoked" else "active"))
    }

    public companion object {
        private val minute = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
        public fun slug(words: String): String = words.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("").trimStart('-').take(80)
    }
}

public data class SocialFilter(val words: String = "", val isSubmitted: Boolean? = null, val industry: String? = null, val from: LocalDate? = null, val to: LocalDate? = null, val order: Order = Order.Date, val isUpward: Boolean = false) {
    public enum class Order(public val title: String) { Date("Date"), Status("Status"), Business("Business"), Industry("Industry"), Email("Email"), Files("Files") }
    /** How many of the choices behind the filter button are in use. */
    public val count: Int get() = listOf(industry != null, from != null || to != null, order != Order.Date || isUpward).count { it }

    public fun of(all: List<SocialBrief>): List<SocialBrief> {
        val text = words.trim()
        val found = all.filter { one ->
            val day = one.date?.atZone(WorkspaceZone)?.toLocalDate()
            (isSubmitted == null || one.isSubmitted == isSubmitted) && (industry == null || one.industry == industry) && (from == null || day != null && day >= from) && (to == null || day != null && day <= to) &&
                (text.isEmpty() || "${one.id}" == text || listOf(one.businessName, one.industry, one.email, one.phone, one.website).any { it.orEmpty().contains(text, ignoreCase = true) })
        }
        val by: Comparator<SocialBrief> = when (order) {
            Order.Date -> compareBy { it.date }
            Order.Status -> compareBy { it.status }
            Order.Business -> compareBy { it.businessName.orEmpty().lowercase() }
            Order.Industry -> compareBy { it.industry.orEmpty().lowercase() }
            Order.Email -> compareBy { it.email.orEmpty().lowercase() }
            Order.Files -> compareBy { it.fileCount }
        }
        return found.sortedWith((if (isUpward) by else by.reversed()).thenByDescending { it.id })
    }

    internal fun query(ids: Set<Int>): Map<String, String?> = mapOf(
        "search" to words.trim().ifEmpty { null }, "status" to isSubmitted?.let { if (it) "submitted" else "draft" }, "industry" to industry, "from" to from?.toString(), "to" to to?.toString(),
        "sort" to order.name.lowercase(), "direction" to if (isUpward) "asc" else "desc",
    ) + ids.sorted().withIndex().associate { "ids[${it.index}]" to "${it.value}" }
}

@Serializable public data class SocialBriefPage(val brief: SocialBrief, val links: List<SocialInvitation> = emptyList())
@Serializable private data class SocialBriefList(val briefs: List<SocialBrief> = emptyList())

/** Social Media Brief. The list and one brief wait for the server; filling one in works as it is. */
public class SocialBriefs(private val http: WorkspaceHttp) {
    private val admin = "social-brief/admin"

    /** Null while the server has no list for the app yet. */
    public suspend fun all(): List<SocialBrief>? = try { http.get("workspace/social-briefs", SocialBriefList.serializer()).briefs } catch (missing: WorkspaceError.Server) { if (missing.status == 404) null else throw missing }
    public suspend fun one(id: Int): SocialBriefPage = http.get("workspace/social-briefs/$id", SocialBriefPage.serializer())
    public fun file(brief: Int, file: Int): HttpUrl = http.address("workspace/social-briefs/$brief/files/$file")

    public suspend fun link(id: Int, client: Int?) { http.put("$admin/submissions/$id/business", JsonObject(mapOf("client_id" to JsonPrimitive(client)))) }
    public suspend fun delete(ids: Set<Int>) {
        if (ids.size == 1) http.delete("$admin/submissions/${ids.single()}") else for (some in ids.chunked(MOST)) http.post("$admin/submissions/bulk-delete", JsonObject(mapOf("ids" to JsonArray(some.map(::JsonPrimitive)))))
    }
    public suspend fun change(id: Int, before: SocialAnswers, after: SocialAnswers) {
        fun field(name: String) = JsonPrimitive(after.text(name).trim().ifEmpty { null })
        http.write("PATCH", "$admin/submissions/$id", JsonObject(listOf("business_name", "industry", "website", "phone", "email").associateWith(::field) + ("data" to after.since(before))).asBody())
    }
    public fun table(filter: SocialFilter, ids: Set<Int>, isCsv: Boolean): HttpUrl = http.address("$admin/submissions/export.${if (isCsv) "csv" else "xlsx"}", filter.query(ids.take(MOST).toSet()))

    /** Makes a link or changes one. Without a [brief] it starts an empty one for somebody. */
    public suspend fun save(brief: Int?, draft: InvitationDraft) {
        when {
            brief == null -> http.post("$admin/brief-links", draft.body())
            draft.id == null -> http.post("$admin/submissions/$brief/links", draft.body())
            else -> http.write("PATCH", "$admin/submissions/$brief/links/${draft.id}", draft.body().asBody())
        }
    }
    /** The old address stops working and a new one takes its place. */
    public suspend fun renew(brief: Int, link: Int) { http.post("$admin/submissions/$brief/links/$link/rotate") }
    public fun address(slug: String): String = http.address("social-brief/b/$slug").toString()

    // Filling one in

    /** Starts a draft and gives the secret that every further step names. */
    public suspend fun start(isClient: Boolean): String = (http.post(if (isClient) "social-brief/workspace/drafts" else "social-brief/drafts") as? JsonObject)?.word("token")?.ifEmpty { null } ?: throw WorkspaceError.Unreadable()
    public suspend fun keep(token: String, answers: SocialAnswers, page: Int) {
        http.write("PATCH", "social-brief/drafts/$token", JsonObject(mapOf("current_section" to JsonPrimitive(page + 1), "data" to answers.tidy().whole)).asBody())
    }
    public suspend fun submit(token: String, answers: SocialAnswers) { http.post("social-brief/drafts/$token/submit", JsonObject(mapOf("data" to answers.tidy().whole))) }
    public suspend fun add(token: String, ask: String, file: Upload): SocialFile {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("field_key", ask).addFormDataPart("file", file.name, file.body()).build()
        return try { WorkspaceJson.decodeFromJsonElement(SocialFile.serializer(), http.write("POST", "social-brief/drafts/$token/attachments", form)) } catch (_: IllegalArgumentException) { throw WorkspaceError.Unreadable() }
    }
    public suspend fun remove(token: String, file: Int) { http.delete("social-brief/drafts/$token/attachments/$file") }

    public companion object { public const val MOST: Int = 100 }
}
