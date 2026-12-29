package com.violakrd.workspace.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.DeserializationStrategy
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/** Bio Link, for super admins and managers. */
public class BioLinks(private val http: WorkspaceHttp) {
    private val api = "bio-link/api"

    public suspend fun pages(): List<BioSummary> = read(http.service("GET", "$api/admin/profiles"), BioSummaries.serializer()).profiles
    public suspend fun clients(): List<BioClient> = read(http.service("GET", "$api/admin/client-logos"), BioClients.serializer()).clients
    public suspend fun page(slug: String): BioPage = pageOf(http.service("GET", "$api/profile", query = mapOf("profile" to slug)))

    /**
     * Saves what changed since [base]. Somebody else may have saved the page in the meantime, so the newest one is
     * read first and only the own changes go into it. Gives the page that was sent.
     */
    public suspend fun save(slug: String, base: BioPage, mine: BioPage): BioPage {
        val whole = BioPage.merge(base, mine, page(slug))
        val answer = http.service("PUT", "$api/profile", whole.whole.asBody(), query = mapOf("profile" to slug))
        pageOf((answer as? JsonObject)?.get("profile") ?: throw WorkspaceError.Unreadable())
        return whole
    }

    /** Makes a page and gives its place in the address. A client brings its colours and pictures. */
    public suspend fun create(title: String, slug: String, client: BioClient? = null, colors: Map<String, String> = emptyMap(), avatar: String = "", icon: String = ""): String {
        val answer = http.service("POST", "$api/admin/profiles", buildJsonObject {
            put("title", JsonPrimitive(title.trim())); put("slug", JsonPrimitive(slug))
            if (client != null) { put("clientId", JsonPrimitive(client.id)); put("theme", JsonObject(colors.mapValues { JsonPrimitive(it.value) })); put("avatar", JsonPrimitive(avatar)); put("favicon", JsonPrimitive(icon)) }
        }.asBody())
        return (answer as? JsonObject)?.word("slug")?.ifEmpty { null } ?: throw WorkspaceError.Unreadable()
    }

    public suspend fun rename(from: String, to: String) { http.service("PATCH", "$api/admin/profiles", buildJsonObject { put("from", JsonPrimitive(from)); put("to", JsonPrimitive(to)) }.asBody()) }
    public suspend fun delete(slug: String) { http.service("DELETE", "$api/admin/profiles", buildJsonObject { put("slug", JsonPrimitive(slug)) }.asBody()) }

    /** Gives the page a short address, takes it away with an empty [name], or only asks again without one. */
    public suspend fun address(slug: String, name: String? = null): BioAddress? {
        val answer = http.service("POST", "$api/admin/address", buildJsonObject { put("slug", JsonPrimitive(slug)); if (name != null) put("name", JsonPrimitive(name)) }.asBody()) as? JsonObject ?: throw WorkspaceError.Unreadable()
        return answer["address"]?.takeIf { it != JsonNull }?.let { read(it, BioAddress.serializer()) }
    }

    public suspend fun stats(slug: String, days: Int): BioStats = read(http.service("GET", "$api/admin/stats", query = mapOf("days" to "$days", "profile" to slug)), BioStats.serializer())
    public suspend fun message(slug: String): BioMessage = read(http.service("GET", "$api/admin/summary", query = mapOf("profile" to slug)), BioMessage.serializer())

    /** Sends a picture or a font of at most 10 MB, and gives its address and its format. */
    public suspend fun upload(name: String, bytes: ByteArray, isFont: Boolean = false): Pair<String, String> {
        if (bytes.size > MOST) throw WorkspaceError.Server(413, if (isFont) "Font files must be 10 MB or smaller." else "Images must be 10 MB or smaller.")
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", name, bytes.toRequestBody("application/octet-stream".toMediaTypeOrNull())).build()
        val answer = http.service("POST", "$api/admin/${if (isFont) "fonts" else "assets"}", form, isLong = true) as? JsonObject ?: throw WorkspaceError.Unreadable()
        return answer.word("src").ifEmpty { throw WorkspaceError.Unreadable() } to answer.word("format")
    }

    /** The logo of a client in full size. */
    public fun logo(client: BioClient): HttpUrl = http.beside("$api/admin/client-logos", mapOf("id" to client.id))
    /** The address of a picture that a page names, or null for none. */
    public fun media(source: String): String? = when {
        source.startsWith("/uploads/") -> http.beside("bio-link$source").toString()
        source.startsWith("/") && !source.startsWith("//") -> http.beside("bio-link$source").toString()
        source.startsWith("https://") || source.startsWith("http://") || source.startsWith("data:image/") -> source
        else -> null
    }
    /** The picture that apps show with a shared link when the page has none of its own. */
    public fun shareCard(slug: String, moment: Long): String = http.beside("bio-link/" + (if (slug == BioSummary.AGENCY) "" else "$slug/") + "share.jpg", mapOf("t" to "$moment")).toString()
    /** Where visitors open the page: its short address when that works, else its place in the workspace. */
    public fun address(slug: String, own: BioAddress?): String =
        if (own?.ready == true) "https://${own.host}" else http.beside("bio-link" + if (slug == BioSummary.AGENCY) "" else "/$slug").toString()

    private fun <T> read(answer: JsonElement, type: DeserializationStrategy<T>): T =
        try { WorkspaceJson.decodeFromJsonElement(type, answer) } catch (_: IllegalArgumentException) { throw WorkspaceError.Unreadable() }
    /** An answer without the parts of a page is never edited: saving it would empty the real one. */
    private fun pageOf(answer: JsonElement): BioPage =
        (answer as? JsonObject)?.takeIf { it["links"] is kotlinx.serialization.json.JsonArray && it["theme"] is JsonObject && it["seo"] is JsonObject && it.word("title").isNotEmpty() }?.let(::BioPage) ?: throw WorkspaceError.Unreadable()

    private companion object { const val MOST = 10 * 1024 * 1024 }
}
