package com.violakrd.workspace.core

import java.time.Instant
import java.time.LocalDateTime
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl
import okhttp3.MultipartBody

/** Work that is shown to a client, page by page. [notes] are for the studio only. */
@Serializable
public data class Presentation(
    val id: String = "", val title: String = "", val client: String = "", @SerialName("description") val notes: String = "", @SerialName("soundtrack_id") val soundId: String? = null,
    @SerialName("asset_count") val files: Int = 0, @SerialName("active_links") val openLinks: Int = 0, val views: Int = 0,
)

@Serializable
public data class PresentationFile(val id: String = "", val name: String = "", @SerialName("mime") val type: String = "", internal val kind: String = "image", val size: Long = 0, @SerialName("preview_for") val pageOf: String? = null) {
    public val isPdf: Boolean get() = kind == "pdf"
    public val isSound: Boolean get() = kind == "audio"
}

@Serializable
public data class PresentationLink(
    val id: String = "", @SerialName("presentation_id") val presentationId: String = "", @SerialName("presentation_title") val presentation: String = "", val label: String = "", val slug: String = "", val url: String = "", val views: Int = 0,
    @SerialName("expires_at") internal val expiresAt: Long? = null, @SerialName("is_public") internal val public: Int = 0, @SerialName("allow_download") internal val download: Int = 0, internal val revoked: Int = 0,
) {
    public enum class State(public val title: String) { Open("Open"), Ended("Ended"), Closed("Closed") }
    public val ends: Instant? get() = expiresAt?.let(Instant::ofEpochSecond)
    public val isPublic: Boolean get() = public == 1
    public val canDownload: Boolean get() = download == 1
    public fun state(now: Instant): State = if (revoked == 1) State.Closed else if (ends?.let { it <= now } == true) State.Ended else State.Open
}

@Serializable
public data class PresentationPage(val presentation: Presentation = Presentation(), val assets: List<PresentationFile> = emptyList(), val links: List<PresentationLink> = emptyList()) {
    /** Everything that a client looks at, in its order. */
    public val pages: List<PresentationFile> get() = assets.filter { !it.isSound }
    public val sounds: List<PresentationFile> get() = assets.filter { it.isSound }
    public val sound: PresentationFile? get() = sounds.firstOrNull { it.id == presentation.soundId }
    /** What the client's screen shows: a PDF with pictures of its pages shows those. */
    public val shown: List<PresentationFile> get() {
        val pdfs = assets.filter { it.isPdf }.map { it.id }.toSet()
        val pictures = pages.filter { it.pageOf in pdfs }.groupBy { it.pageOf }
        return pages.filter { it.pageOf !in pdfs }.flatMap { pictures[it.id] ?: listOf(it) }
    }
}

public data class PresentationLinkDraft(val id: String? = null, val label: String = "", val slug: String = "", val isPublic: Boolean = false, val canDownload: Boolean = false, val ends: LocalDateTime? = null) {
    public constructor(link: PresentationLink) : this(link.id, link.label, link.slug, link.isPublic, link.canDownload, link.ends?.atZone(WorkspaceZone)?.toLocalDateTime())

    public fun problem(now: Instant): String? = when {
        label.isBlank() || label.length > 160 -> "Give the link a name of up to 160 letters."
        slug.length > 80 || !Regex("[a-z0-9]+(?:-[a-z0-9]+)*").matches(slug) -> "The address takes small letters and numbers, with single dashes between them."
        ends != null && !ends.atZone(WorkspaceZone).toInstant().isAfter(now) -> "Choose a time in the future."
        else -> null
    }

    public companion object {
        /** The end of an address, made from a title. */
        public fun slug(title: String): String = title.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.joinToString("-").take(70).trimEnd('-').ifEmpty { "presentation" }
    }
}

@Serializable private data class PresentationList(val presentations: List<Presentation> = emptyList())
@Serializable private data class PresentationLinks(val links: List<PresentationLink> = emptyList())

/** Branding Presentation, for super admins. Changes wait until the server gives the app its token for them. */
public class Presentations(private val http: WorkspaceHttp) {
    private val api = "branding-presentation/api.php"
    private var token: String? = null

    private suspend fun <T> read(action: String, type: DeserializationStrategy<T>, id: String? = null): T = decode(http.service("GET", api, query = mapOf("action" to action, "id" to id)), type)
    private fun <T> decode(answer: JsonElement, type: DeserializationStrategy<T>): T = try { WorkspaceJson.decodeFromJsonElement(type, answer) } catch (_: IllegalArgumentException) { throw WorkspaceError.Unreadable() }

    public suspend fun all(): List<Presentation> = read("list", PresentationList.serializer()).presentations
    public suspend fun links(): List<PresentationLink> = read("links", PresentationLinks.serializer()).links
    public suspend fun one(id: String): PresentationPage = read("detail", PresentationPage.serializer(), id)

    /** Asks for the token that every change needs. False while the server does not hand it out. */
    public suspend fun canChange(): Boolean = token != null || try {
        token = (http.service("GET", api, query = mapOf("action" to "session")) as? JsonObject)?.word("csrf")?.ifEmpty { null }
        token != null
    } catch (missing: WorkspaceError.Server) { if (missing.status == 404) false else throw missing }

    private suspend fun send(action: String, body: okhttp3.RequestBody, isLong: Boolean = false): JsonElement {
        suspend fun once(): JsonElement {
            if (!canChange()) throw WorkspaceError.NotAllowed("Changing presentations is not ready in the app yet.")
            return http.service("POST", api, body, query = mapOf("action" to action), isLong = isLong, headers = mapOf("X-CSRF-Token" to token.orEmpty()))
        }
        // It refuses an old token before it does anything, so this one may be asked again with a new one.
        return try { once() } catch (_: WorkspaceError.NotAllowed) { token = null; once() }
    }
    private suspend fun change(action: String, vararg fields: Pair<String, JsonElement>) = send(action, JsonObject(fields.toMap()).asBody())
    private fun details(title: String, client: String, notes: String) = arrayOf<Pair<String, JsonElement>>("title" to JsonPrimitive(title.trim()), "client" to JsonPrimitive(client.trim()), "description" to JsonPrimitive(notes.trim()))

    public suspend fun create(title: String, client: String, notes: String): String = (change("create", *details(title, client, notes)) as? JsonObject)?.word("id")?.ifEmpty { null } ?: throw WorkspaceError.Unreadable()
    public suspend fun update(id: String, title: String, client: String, notes: String) { change("update", "id" to JsonPrimitive(id), *details(title, client, notes)) }
    /** Puts it away and closes all of its links. */
    public suspend fun archive(id: String) { change("archive", "id" to JsonPrimitive(id)) }
    public suspend fun order(id: String, files: List<String>) { change("reorder", "id" to JsonPrimitive(id), "assets" to JsonArray(files.map(::JsonPrimitive))) }
    public suspend fun remove(id: String, file: String) { change("remove_asset", "id" to JsonPrimitive(id), "asset_id" to JsonPrimitive(file)) }
    public suspend fun sound(id: String, file: String?) { change("soundtrack", "id" to JsonPrimitive(id), "asset_id" to JsonPrimitive(file.orEmpty())) }
    public suspend fun add(id: String, file: Upload) {
        send("upload", MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("id", id).addFormDataPart("file", file.name, file.body()).build(), isLong = true)
    }

    /** Makes a link or changes one, and gives its address. */
    public suspend fun save(id: String, link: PresentationLinkDraft): String {
        val body = buildJsonObject {
            put("id", JsonPrimitive(id)); if (link.id != null) put("link_id", JsonPrimitive(link.id))
            put("label", JsonPrimitive(link.label.trim())); put("slug", JsonPrimitive(link.slug)); put("is_public", JsonPrimitive(link.isPublic)); put("allow_download", JsonPrimitive(link.canDownload))
            put("expires_at", JsonPrimitive(link.ends?.atZone(WorkspaceZone)?.toInstant()?.toString().orEmpty()))
        }
        return (send(if (link.id == null) "create_link" else "update_link", body.asBody()) as? JsonObject)?.word("url").orEmpty()
    }
    public suspend fun close(id: String, link: String) { change("revoke_link", "id" to JsonPrimitive(id), "link_id" to JsonPrimitive(link)) }

    /** A file. Only pictures have a smaller size, and not every one of them. */
    public fun file(id: String, isSmall: Boolean = false): HttpUrl = http.beside("branding-presentation/media.php", mapOf("id" to id, "w" to if (isSmall) "640" else null))

    public companion object {
        public val pages: List<String> = listOf("application/pdf", "image/jpeg", "image/png", "image/webp", "image/gif")
        public val sounds: List<String> = listOf("audio/mpeg", "audio/mp4", "audio/ogg")
        public fun most(type: String): Long = (if (type == "application/pdf") 150L else if (type.startsWith("audio/")) 20L else 25L) * 1024 * 1024
    }
}
