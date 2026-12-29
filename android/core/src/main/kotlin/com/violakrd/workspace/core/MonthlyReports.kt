package com.violakrd.workspace.core

import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.HttpUrl

@Serializable
public data class PublishedPost(val date: String? = null, val platform: String? = null, val type: String? = null, val url: String? = null) {
    public val day: LocalDate? get() = parseWorkspaceDay(date)
    public val isReel: Boolean get() = type.equals("reel", ignoreCase = true)
    /** What the website calls it: a plain post is a design. */
    public val format: String get() = type?.ifBlank { null }?.takeIf { !it.equals("post", ignoreCase = true) } ?: "Design"
}

/** What was published for one client, for the people who may only read. */
@Serializable
public data class PublishedWork(val id: String = "", val name: String = "", val posts: List<PublishedPost> = emptyList(), val excludedPostUrls: List<String> = emptyList()) {
    public fun inMonth(month: YearMonth): List<PublishedPost> = posts.filter { post -> post.day?.let(YearMonth::from) == month && post.url.orEmpty() !in excludedPostUrls }
}

/** A table for other programs. A text that such a program would read as a formula is made harmless. */
public fun List<PublishedPost>.asTable(): String {
    fun cell(value: String) = "\"" + (if (value.firstOrNull() in setOf('=', '+', '-', '@', '\t', '\r', '\n')) "'" else "") + value.replace("\"", "\"\"") + "\""
    val rows = listOf(listOf("Date", "Platform", "Type", "URL")) + map { listOf(it.day?.toString().orEmpty(), it.platform.orEmpty(), it.type.orEmpty(), it.url.orEmpty()) }
    return rows.joinToString("\n") { row -> row.joinToString(",", transform = ::cell) }
}

@Serializable private data class PublishedWorks(val reports: List<PublishedWork> = emptyList())

public class MonthlyReports internal constructor(private val http: WorkspaceHttp, pause: suspend (Long) -> Unit = { delay(it) }) {
    public val sync: ReportSync = ReportSync(http, pause)

    /** What this account may read. The server has this answer for everybody but the ones it gives the whole document. */
    public suspend fun published(access: Access): List<PublishedWork> {
        if (!access.readsWholeReport) return WorkspaceJson.decodeFromJsonElement(PublishedWorks.serializer(), http.service("GET", "$ROOT/scoped-reports")).reports
        return book().shown.map { client -> PublishedWork(client.id, client.name, client.posts.map { PublishedPost(it.whole.word("date"), it.platform, it.type, it.url) }, client.excluded) }
    }

    /** The whole document of the agency, with the clients of the calendar. Without the calendar it still opens. */
    public suspend fun book(): ReportBook {
        val calendar = try { calendar() } catch (error: WorkspaceError) { if (error is WorkspaceError.SignedOut) throw error; null }
        return withContext(Dispatchers.Default) { book(read(), calendar) }
    }
    private fun book(whole: JsonObject, calendar: List<CalendarClient>?) = ReportBook(if (calendar == null) whole else ReportChanges.withCalendar(whole, calendar), calendar)
    private suspend fun calendar(): List<CalendarClient> = ((http.get("workspace/report-catalog", JsonObject.serializer()))["clients"] as? JsonArray ?: throw WorkspaceError.Unreadable()).filterIsInstance<JsonObject>().map(::CalendarClient)

    /** Only an answer that surely is the document counts. Anything else must never be saved over everybody's work. */
    private suspend fun read(): JsonObject {
        val answer = http.service("GET", "$ROOT/workspace", isLong = true) as? JsonObject ?: throw WorkspaceError.Unreadable()
        return when (val whole = answer["workspace"]) {
            JsonNull -> JsonObject(mapOf("settings" to EmptyObject, "mode" to JsonPrimitive("multi"), "selectedClient" to JsonPrimitive(0), "selectedClients" to JsonNull, "rosterLoaded" to JsonPrimitive(false), "clients" to JsonArray(emptyList())))
            is JsonObject if whole["clients"] is JsonArray -> whole
            else -> throw WorkspaceError.Unreadable()
        }
    }

    private val oneAtATime = Mutex()
    /** Reads the newest document, changes only its own part, and sends it back at once. */
    internal suspend fun change(how: ReportChange): ReportBook = oneAtATime.withLock {
        val before = book()
        withContext(Dispatchers.Default) { book(send(how(before.whole)), before.calendar) }
    }
    private suspend fun send(whole: JsonObject): JsonObject {
        val body = whole.asBody()
        if (body.contentLength() > MOST) throw WorkspaceError.Server(413, "The report store is full (8 MB). Remove clients that are no longer needed.")
        http.service("POST", "$ROOT/workspace", body, isLong = true)
        return whole
    }

    public suspend fun saveClient(id: String?, name: String, links: Map<ReportNetwork, String>, recovered: List<String>, excluded: List<String>, old: ReportClient? = null): ReportBook = change(ReportChanges.save(id, name, links, recovered, excluded, old))
    public suspend fun keep(posts: FetchedPosts): ReportBook = change(ReportChanges.synced(posts.id, posts.posts, posts.time))
    public suspend fun link(client: String, isExcluded: Boolean, link: String, isAdded: Boolean): ReportBook = change(ReportChanges.link(client, isExcluded, link, isAdded))
    public suspend fun delete(client: String): ReportBook = change(ReportChanges.delete(client))
    public suspend fun saveSettings(agency: String, source: String, checked: LocalDate?, zone: String): ReportBook = change(ReportChanges.settings(buildJsonObject {
        put("agency", agency.trim().ifEmpty { "VIOLA AGENCY" }); put("source", source.trim().ifEmpty { "Public profile data" }); put("checked", checked?.toString().orEmpty()); put("timezone", zone.trim().ifEmpty { "Asia/Baghdad" })
    }))
    public suspend fun saveCollectors(limit: Int, collectors: Map<ReportNetwork, String>): ReportBook = change(ReportChanges.settings(buildJsonObject {
        put("resultsLimit", limit.coerceIn(1, 1000)); putJsonObject("apifyActors") { for (one in ReportNetwork.entries) put(one.key, collectors[one]?.trim().orEmpty().ifEmpty { one.source }) }
    }))

    /** Replaces everything with a file that was saved before. */
    public suspend fun replace(file: String): ReportBook = oneAtATime.withLock {
        val whole = withContext(Dispatchers.Default) { runCatching { WorkspaceJson.parseToJsonElement(file) }.getOrNull() as? JsonObject }
        val clients = whole?.get("clients") as? JsonArray
        val isSound = whole?.get("settings") is JsonObject && clients != null && clients.all { it is JsonObject && it.word("id").isNotEmpty() && it.word("name").isNotEmpty() && it["posts"] is JsonArray }
        if (!isSound || clients.distinctBy { (it as JsonObject).word("id") }.size != clients.size) throw WorkspaceError.Server(422, "This file is no saved report workspace.")
        send(whole)
        book()
    }

    /** How many keys the server has. The keys themselves never come to the phone. */
    public suspend fun keys(): SourceKeys = SourceKeys(((http.service("GET", "$ROOT/keys") as? JsonObject)?.get("count") as? JsonPrimitive)?.intOrNull ?: throw WorkspaceError.Unreadable())
    /** The new [keys] take the place of all that are there. */
    public suspend fun saveKeys(keys: List<String>): SourceKeys = SourceKeys((((http.service("POST", "$ROOT/keys", buildJsonObject { putJsonArray("keys") { keys.forEach { add(it) } } }.asBody()) as? JsonObject)?.get("count")) as? JsonPrimitive)?.intOrNull ?: keys.size)

    /** The picture of a post, fetched by the server. The networks give it to nobody else. */
    public fun picture(link: String): HttpUrl = http.beside("$ROOT/media", mapOf("url" to link))
    public fun logo(client: ReportClient): HttpUrl? = client.links[ReportNetwork.Instagram]?.takeIf(ReportNetwork.Instagram::owns)?.let { http.beside("$ROOT/profile-logo", mapOf("profile" to it)) }

    private companion object { const val ROOT = "monthly-report/api"; const val MOST = 8_388_608L }
}
