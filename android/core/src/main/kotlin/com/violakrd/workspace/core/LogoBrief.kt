package com.violakrd.workspace.core

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okio.BufferedSink
import okio.buffer
import okio.ByteString.Companion.toByteString
import okhttp3.MediaType.Companion.toMediaType

/** A logo that the client likes. [dataUrl] is the file on this phone; it travels inside the brief. */
@Serializable
public data class BriefPicture(val id: String = "", val name: String = "", val dataUrl: String = "", val size: Long = 0)

/** What a client says about the logo they want. The names are the server's. */
@Serializable
public data class LogoAnswers(
    val brandNameEnglish: String = "", val brandNameKurdish: String = "", val brandNameArabic: String = "",
    val languages: List<String> = emptyList(), val industry: String = "", val aboutBusiness: String = "", val uniqueProposition: String = "",
    val personalityTraits: List<String> = emptyList(), val otherPersonality: String = "", val keywords: String = "",
    val audienceAge: String = "", val audienceGender: String = "", val audienceLocation: String = "", val audienceProfession: String = "",
    val audienceIncome: String = "", val audienceOther: String = "", val businessType: String = "",
    val logoType: String = "", val logoStyle: List<String> = emptyList(), val logoInclusion: String = "",
    val logoIdea: String = "", val symbolsIncluded: List<String> = emptyList(), val customSymbols: String = "", val symbolsAvoided: String = "",
    val preferredColors: String = "", val avoidedColors: String = "", val colorFeelings: List<String> = emptyList(),
    val uploadedLogos: List<BriefPicture> = emptyList(), val logoLikes: List<String> = emptyList(), val customLogoLikes: String = "", val inspiringBrands: String = "",
    val competitorNames: String = "", val competitorLinks: String = "", val competitorLikesDislikes: String = "",
    val usagePlacements: List<String> = emptyList(), val otherUsage: String = "", val slogan: String = "", val additionalInfo: String = "",
    val fullName: String = "", val companyName: String = "", val phoneWhatsApp: String = "", val email: String = "", val preferredContact: String = "",
) {
    /** What is missing on one of the five steps, by the field's name. */
    public fun problems(step: Int): Map<String, String> = buildMap {
        when (step) {
            1 -> {
                if (brandNameEnglish.isBlank()) put("brandNameEnglish", "Write the brand name exactly as it should appear in the logo.")
                if (languages.isEmpty()) put("languages", "Select at least one language to appear in the logo.")
                if (industry.isBlank()) put("industry", "Write your industry, such as restaurant, medical or technology.")
                if (aboutBusiness.isBlank()) put("aboutBusiness", "A short description of your business helps our designers.")
            }
            3 -> if (logoType.isBlank()) put("logoType", "Select a type of logo, or “I'm not sure”.")
            5 -> {
                if (fullName.isBlank()) put("fullName", "Write your full name.")
                if (phoneWhatsApp.isBlank()) put("phoneWhatsApp", "We need a phone or WhatsApp number to present the design.")
                if (!Regex("\\S+@\\S+\\.\\S+").matches(email.trim())) put("email", "Write a full email address.")
            }
        }
    }

    public val isEmpty: Boolean get() = this == LogoAnswers()
}

public object LogoChoices {
    public val steps: List<String> = listOf("Business Info", "Brand Persona", "Art Direction", "Colors & Inspo", "Finalize & Contact")
    public val languages: List<String> = listOf("English", "Kurdish", "Arabic")
    public val traits: List<String> = listOf("Modern", "Luxury", "Premium", "Minimal", "Professional", "Friendly", "Creative", "Bold", "Elegant", "Innovative", "Corporate", "Traditional", "Powerful", "Fun", "Youthful")
    public val types: List<String> = listOf("Wordmark", "Lettermark", "Monogram", "Icon", "Symbol", "Abstract", "Emblem", "Combination Mark", "Mascot", "I'm not sure (Designer Recommendation)")
    public val styles: List<String> = listOf("Minimal", "Luxury", "Geometric", "Modern", "Vintage", "Corporate", "Futuristic", "Elegant", "Handcrafted", "Simple", "Bold")
    public val likes: List<String> = listOf("Typography", "Simplicity", "Colors", "Layout", "Icon", "Luxury feel", "Minimalism")
    public val genders: List<String> = listOf("Male", "Female", "Both")
    public val contacts: List<String> = listOf("WhatsApp", "Email", "Phone Call")

    public const val MOST_PICTURES: Int = 10
    public const val MOST_EACH: Long = 10L * 1024 * 1024
    public const val MOST_TOGETHER: Long = 18L * 1024 * 1024
}

/** The words of a finished brief, part by part, for the page and for paper. An answer that nobody gave is null. */
public fun LogoAnswers.sections(): List<Pair<String, List<Pair<String, String?>>>> {
    fun List<String>.words(other: String = "") = (this + listOfNotNull(other.ifBlank { null }?.let { "Other: $it" })).joinToString(", ").ifBlank { null }
    infix fun String.says(value: String) = this to value.trim().ifBlank { null }
    return listOf(
        "Business information" to listOf("Brand name (EN)" says brandNameEnglish, "Brand name (KU)" says brandNameKurdish, "Brand name (AR)" says brandNameArabic, "Languages" to languages.words(), "Industry" says industry, "About the business" says aboutBusiness, "Unique selling point" says uniqueProposition),
        "Brand personality" to listOf("Personality traits" to personalityTraits.words(otherPersonality), "Core keywords" says keywords),
        "Target audience" to listOf("Age group" says audienceAge, "Gender" says audienceGender, "Location" says audienceLocation, "Profession" says audienceProfession, "Income level" says audienceIncome, "Other audience info" says audienceOther, "Business focus" says businessType),
        "Logo preferences and concept" to listOf("Preferred logo type" says logoType, "Visual style" to logoStyle.words(), "Logo elements" says logoInclusion, "Logo idea" says logoIdea, "Symbols to include" to symbolsIncluded.words(customSymbols), "Symbols to avoid" says symbolsAvoided),
        "Colors and emotional vibe" to listOf("Preferred colors" says preferredColors, "Colors to avoid" says avoidedColors, "Brand feeling" to colorFeelings.words()),
        "Inspiration and references" to listOf("What is liked" to logoLikes.words(customLogoLikes), "Inspiring brands" says inspiringBrands),
        "Market and use" to listOf("Main competitors" says competitorNames, "Competitor links" says competitorLinks, "Competitors' pros and cons" says competitorLikesDislikes, "Logo placement" to usagePlacements.words(otherUsage)),
        "Slogan and notes" to listOf("Slogan or tagline" says slogan, "Special requests" says additionalInfo),
        "Contact" to listOf("Contact person" says fullName, "Company name" says companyName, "Phone or WhatsApp" says phoneWhatsApp, "Email" says email, "Preferred contact" says preferredContact),
    )
}

@Serializable
public data class LogoBrief(val id: String = "", val status: String? = "new", val submittedAt: String = "", val workspaceClientId: Int? = null, val data: LogoAnswers = LogoAnswers()) {
    public val sentAt: Instant? get() = parseWorkspaceTime(submittedAt)
    public val statusName: String get() = statusName(status ?: "new")

    public companion object {
        public val statuses: List<String> = listOf("new", "reviewing", "contacted", "in_progress", "awaiting_client", "approved", "completed", "archived", "rejected")
        public fun statusName(status: String): String = status.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}

/** The briefs that hold these words and belong to this industry. */
public fun List<LogoBrief>.shown(words: String, industry: String?): List<LogoBrief> = filter { one ->
    (industry == null || one.data.industry == industry) && listOf(one.data.brandNameEnglish, one.data.fullName, one.data.companyName).any { it.contains(words.trim(), ignoreCase = true) }
}

@Serializable
public data class BriefNote(val id: Int = 0, val note: String = "", val email: String = "", @SerialName("created_at") val createdAt: String = "")

@Serializable
public data class LogoBriefDetails(val submission: LogoBrief = LogoBrief(), val notes: List<BriefNote> = emptyList())

@Serializable
public data class BriefBusiness(@Serializable(with = LooseText::class) val id: String = "", val name: String = "")

/** A private address where somebody without an account fills in a brief, behind a 6-digit PIN. */
@Serializable
public data class BriefLink(
    val token: String = "", val slug: String? = null, val label: String = "",
    @SerialName("revoked_at") val revokedAt: String? = null, @SerialName("pin_expires_at") val pinExpiresAt: String? = null, @SerialName("link_expires_at") val linkExpiresAt: String? = null,
) {
    public fun state(now: Instant): String = when {
        revokedAt != null -> "Revoked"
        parseWorkspaceTime(linkExpiresAt)?.let { it <= now } == true -> "Deactivated"
        parseWorkspaceTime(pinExpiresAt)?.let { it <= now } == true -> "PIN expired"
        else -> "Active"
    }

    public companion object {
        public fun remaining(until: String?, now: Instant): String? {
            val minutes = ChronoUnit.SECONDS.between(now, parseWorkspaceTime(until) ?: return null).let { Math.floorDiv(it + 59, 60L) }
            return when {
                minutes <= 0 -> "expired"
                minutes < 60 -> "in $minutes min"
                minutes < 1_440 -> "in ${(minutes + 59) / 60} hr"
                else -> "in ${(minutes + 1_439) / 1_440} days"
            }
        }
    }
}

public data class BriefLinkDraft(val token: String? = null, val label: String = "", val slug: String = "", val pin: String = "", val pinExpires: LocalDateTime? = null, val linkExpires: LocalDateTime? = null) {
    public constructor(link: BriefLink) : this(link.token, link.label, link.slug.orEmpty(), "", local(link.pinExpiresAt), local(link.linkExpiresAt))

    public fun problem(now: Instant, before: BriefLink? = null): String? = when {
        token != null && label.isBlank() || label.length > 100 -> "Write a client label of up to 100 letters."
        slug.isNotEmpty() && !Regex("[a-z0-9](?:[a-z0-9-]{0,48}[a-z0-9])?").matches(slug) -> "The custom URL takes up to 50 small letters, numbers and dashes, and no dash at an end."
        pin.isEmpty() && token == null || pin.isNotEmpty() && !Regex("\\d{6}").matches(pin) -> "The PIN has exactly 6 digits."
        listOf(pinExpires to before?.pinExpiresAt, linkExpires to before?.linkExpiresAt).any { (new, old) -> new != null && new != local(old) && !new.atZone(WorkspaceZone).toInstant().isAfter(now) } -> "Choose a time in the future."
        else -> null
    }

    /** A time that nobody touched goes back exactly as it came, because the server refuses one in the past otherwise. */
    internal fun body(before: BriefLink?): JsonObject = buildJsonObject {
        put("label", JsonPrimitive(label.trim())); put("slug", JsonPrimitive(slug)); put("pin", JsonPrimitive(pin))
        put("pinExpiresAt", time(pinExpires, before?.pinExpiresAt)); put("linkExpiresAt", time(linkExpires, before?.linkExpiresAt))
    }

    public companion object {
        /** Letters that an address can hold, while the person writes. */
        public fun slug(words: String): String = words.lowercase().replace(Regex("[^a-z0-9-]"), "-")
        private fun local(value: String?) = parseWorkspaceTime(value)?.atZone(WorkspaceZone)?.toLocalDateTime()?.truncatedTo(ChronoUnit.MINUTES)
        private fun time(value: LocalDateTime?, before: String?) = when {
            value == null -> JsonNull
            value == local(before) -> JsonPrimitive(before)
            else -> JsonPrimitive(marks.format(value.atZone(WorkspaceZone).toInstant().atOffset(java.time.ZoneOffset.UTC)))
        }
    }
}
private val marks = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")

@Serializable private data class LogoBriefList(val submissions: List<LogoBrief> = emptyList())
@Serializable private data class OneLogoBrief(val submission: LogoBrief = LogoBrief())
@Serializable private data class BriefLinks(val links: List<BriefLink> = emptyList())
@Serializable private data class BriefBusinesses(val clients: List<BriefBusiness> = emptyList())

/** The Logo Brief, a service of its own. [folder] takes the pictures that lie inside the briefs. */
public class LogoBriefs(private val http: WorkspaceHttp, private val folder: File) {
    private val sieve = PictureSieve(folder)
    private suspend fun <T> call(method: String, path: String, type: kotlinx.serialization.KSerializer<T>, body: JsonObject? = null): T =
        WorkspaceJson.decodeFromJsonElement(type, http.service(method, "$ROOT/admin/$path", body?.let { BriefBody(it, folder) }, sieve))
    private suspend fun send(method: String, path: String, body: JsonObject? = null) { call(method, path, JsonObject.serializer(), body ?: JsonObject(emptyMap())) }

    public suspend fun all(): List<LogoBrief> = call("GET", "submissions", LogoBriefList.serializer()).submissions
    public suspend fun one(id: String): LogoBriefDetails = call("GET", "submissions/$id", LogoBriefDetails.serializer())
    public suspend fun submit(answers: LogoAnswers): LogoBrief {
        val clean = answers.copy(email = answers.email.trim())
        return call("POST", "submissions", OneLogoBrief.serializer(), JsonObject(mapOf("data" to encoded(LogoAnswers.serializer(), clean)))).submission
    }
    public suspend fun delete(id: String): Unit = send("DELETE", "submissions/$id")
    public suspend fun setStatus(id: String, status: String): Unit = send("PATCH", "submissions/$id/status", texts("status" to status))
    public suspend fun setBusiness(id: String, client: Int?): Unit = send("PUT", "submissions/$id/business", JsonObject(mapOf("client_id" to (client?.let(::JsonPrimitive) ?: JsonNull))))
    public suspend fun addNote(id: String, note: String): Unit = send("POST", "submissions/$id/notes", texts("note" to note.trim()))
    /** The address where the client reads their brief, behind [password]. */
    public suspend fun share(id: String, password: String): String =
        full((call("POST", "submissions/$id/share-link", JsonObject.serializer(), texts("password" to password))["url"] as? JsonPrimitive)?.content ?: throw WorkspaceError.Unreadable())
    public suspend fun businesses(): List<BriefBusiness> = call("GET", "businesses", BriefBusinesses.serializer()).clients

    public suspend fun links(): List<BriefLink> = call("GET", "form-links", BriefLinks.serializer()).links
    public suspend fun save(draft: BriefLinkDraft, before: BriefLink?): Unit =
        send(if (draft.token == null) "POST" else "PATCH", if (draft.token == null) "form-links" else "form-links/${draft.token}", draft.body(before))
    public suspend fun revoke(link: BriefLink): Unit = send("DELETE", "form-links/${link.token}")
    public suspend fun delete(link: BriefLink): Unit = send("DELETE", "form-links/${link.token}/permanent")
    public fun address(link: BriefLink): String = full("/form/${link.slug ?: link.token}")
    private fun full(path: String) = if (path.startsWith("http")) path else "${http.site.toString().trimEnd('/')}/logo-brief$path"

    /** The whole brief as a file of data, with its pictures inside, as the website exports it. */
    public fun write(brief: LogoBrief, into: BufferedSink): Unit = BriefBody.write(encoded(LogoBrief.serializer(), brief), folder, into)

    /** The file of a picture, when it really is one that came with a brief or was chosen for one. */
    public fun file(picture: BriefPicture): File? = File(picture.dataUrl).takeIf { isOurs(it, folder) }

    private companion object { const val ROOT = "logo-brief/api" }
}

private fun isOurs(file: File, folder: File): Boolean = file.isFile && file.canonicalFile.parentFile == folder.canonicalFile

/** Data with pictures in it. They are read from their files only while they are sent, so that ten of them never lie in the memory together. */
internal class BriefBody(private val data: JsonObject, private val folder: File) : okhttp3.RequestBody() {
    override fun contentType(): okhttp3.MediaType = JSON
    /** Counted by writing it once to nowhere: some servers refuse an upload that does not say how long it is. */
    private val length: Long by lazy {
        var size = 0L
        val counter = object : okio.ForwardingSink(okio.blackholeSink()) { override fun write(source: okio.Buffer, byteCount: Long) { size += byteCount; super.write(source, byteCount) } }
        counter.buffer().use { write(data, folder, it) }
        size
    }
    override fun contentLength(): Long = length
    override fun writeTo(sink: BufferedSink): Unit = write(data, folder, sink)

    companion object {
        private val JSON = "application/json".toMediaType()
        private val place = Regex("\"dataUrl\":(\"(?:[^\"\\\\]|\\\\.)*\")")

        fun write(data: JsonObject, folder: File, sink: BufferedSink) {
            val text = data.toString()
            var from = 0
            for (found in place.findAll(text)) {
                val file = File((WorkspaceJson.parseToJsonElement(found.groupValues[1]) as JsonPrimitive).content)
                // The words come from a client. Only a picture that this app put there itself is read, never another file of the phone.
                if (!isOurs(file, folder)) continue
                sink.writeUtf8(text.substring(from, found.groups[1]!!.range.first)).writeUtf8("\"data:${type(file)};base64,")
                file.inputStream().use { stream ->
                    // Three bytes make four letters, so a part of this size never needs filling up.
                    val part = ByteArray(3 * 16_384)
                    while (true) {
                        var size = 0
                        while (size < part.size) { val read = stream.read(part, size, part.size - size); if (read < 0) break; size += read }
                        if (size == 0) break
                        sink.writeUtf8(part.toByteString(0, size).base64())
                        if (size < part.size) break
                    }
                }
                sink.writeUtf8("\"")
                from = found.range.last + 1
            }
            sink.writeUtf8(text.substring(from))
        }

        private fun type(file: File) = when (file.extension.lowercase()) { "png" -> "image/png"; "webp" -> "image/webp"; "gif" -> "image/gif"; "svgx", "svg" -> "image/svg+xml"; else -> "image/jpeg" }
    }
}
