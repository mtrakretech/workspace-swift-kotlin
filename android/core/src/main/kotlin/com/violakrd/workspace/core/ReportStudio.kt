package com.violakrd.workspace.core

import java.net.URI
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

// The Monthly Report builder. Everything it knows is one document for the whole agency, which is saved in one piece.
// It stays the JSON that came: what this app does not know goes back unchanged.

/** The networks of a report, by the names the document uses. */
public enum class ReportNetwork(public val key: String, public val label: String, internal val source: String, private val hosts: List<String>) {
    Instagram("instagram", "Instagram", "apify/instagram-scraper", listOf("instagram.com")),
    TikTok("tiktok", "TikTok", "clockworks/tiktok-scraper", listOf("tiktok.com")),
    Facebook("facebook", "Facebook", "apify/facebook-posts-scraper", listOf("facebook.com", "fb.com"));

    public fun owns(link: String): Boolean = host(link)?.let { host -> hosts.any { host == it || host.endsWith(".$it") } } == true
}

private fun address(link: String): URI? = runCatching { URI(link.trim()) }.getOrNull()?.takeIf { it.scheme?.lowercase() in setOf("http", "https") && it.host != null }
private fun host(link: String): String? = address(link)?.host?.lowercase()?.removePrefix("www.")

public object PostLinks {
    private val instagram = Regex("^/(?:p|reel|tv)/([A-Za-z0-9_-]+)/?$", RegexOption.IGNORE_CASE)
    private val tikTok = Regex("/@[^/]+/video/(\\d+)", RegexOption.IGNORE_CASE)
    private val shortTikTok = Regex("^/t/[A-Za-z0-9_-]+", RegexOption.IGNORE_CASE)
    private val facebook = Regex("/(?:reel|videos|posts|share/v|share/p)/([A-Za-z0-9._-]+)", RegexOption.IGNORE_CASE)
    private val facebookPage = Regex("(?:^|/)(?:photo(?:\\.php)?|reel|posts|permalink\\.php|story\\.php)(?:/|$)", RegexOption.IGNORE_CASE)

    public fun isInstagramPost(link: String): Boolean = host(link) == "instagram.com" && instagram.matches(address(link)?.path.orEmpty())
    internal fun isFacebookPost(link: String): Boolean = ReportNetwork.Facebook.owns(link) && facebookPage.containsMatchIn(address(link)?.path.orEmpty())

    /** The same post has many addresses. This is what they have in common, or null when the link is no post. */
    public fun key(link: String): String? {
        val path = address(link)?.path.orEmpty().trimEnd('/').ifEmpty { "/" }
        return when {
            ReportNetwork.Instagram.owns(link) -> instagram.find(path)?.let { "instagram:${it.groupValues[1].lowercase()}" }
            ReportNetwork.TikTok.owns(link) -> (tikTok.find(path)?.groupValues?.get(1) ?: shortTikTok.find(path)?.value)?.let { "tiktok:${it.lowercase()}" }
            ReportNetwork.Facebook.owns(link) -> {
                val query = address(link)?.rawQuery.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
                val id = listOf("fbid", "story_fbid", "v", "video_id").firstNotNullOfOrNull { query[it]?.ifEmpty { null } } ?: facebook.find(path)?.groupValues?.get(1)
                id?.let { "facebook:${it.lowercase()}" }
            }
            else -> null
        }
    }

    /** A picture that can be fetched, and not the page of a post. */
    internal fun isPicture(link: String): Boolean = address(link) != null && ReportNetwork.entries.none { it.owns(link) }

    public fun handle(link: String, name: String): String {
        val parts = address(link)?.path?.split('/')?.filter { it.isNotEmpty() } ?: return if (name.isEmpty()) "" else "@" + name.lowercase().replace(Regex("[^a-z0-9]+"), "_")
        val found = (parts.firstOrNull { it.startsWith("@") } ?: parts.firstOrNull() ?: name.replace(Regex("\\s+"), "_")).removePrefix("@").replace(Regex("[^\\w.]+$"), "")
        return if (found.isEmpty()) "" else "@$found"
    }
}

public enum class PostKind { Image, Carousel, Reel }

public class ReportPost internal constructor(public val whole: JsonObject) {
    public val platform: String get() = whole.word("platform").lowercase()
    public val type: String get() = whole.word("type").ifEmpty { "Post" }
    public val url: String get() = whole.word("url")
    public val code: String get() = whole.word("code")
    public val time: Instant? get() = moment(whole["date"])
    public val kind: PostKind get() = type.lowercase().let { type ->
        if ("carousel" in type || "sidecar" in type) PostKind.Carousel else if ("reel" in type || "video" in type) PostKind.Reel else PostKind.Image
    }
    /** Where its picture may be, the best place first. */
    public val pictures: List<String> get() = (listOf(whole.word("image")) + whole.words("imageAlternatives")).filter(PostLinks::isPicture).distinct()
}

public data class PostCount(val designs: Int = 0, val reels: Int = 0)

public class ReportClient internal constructor(public val whole: JsonObject) {
    public val id: String get() = whole.word("id")
    public val name: String get() = whole.word("name").ifEmpty { "Unnamed client" }
    public val handle: String get() = whole.word("handle")
    public val title: String get() = handle.ifEmpty { name }
    /** Set when the client comes from the calendar. Such a client cannot be deleted here. */
    public val calendarId: String get() = whole.word("calendarId")
    public val links: Map<ReportNetwork, String> get() = ReportNetwork.entries.associateWith { ((whole["platforms"] as? JsonObject)?.word(it.key).orEmpty()).ifEmpty { whole.word(it.key) }.trim() }.filterValues { it.isNotEmpty() }
    public val posts: List<ReportPost> by lazy { (whole["posts"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::ReportPost) } }
    public val recovered: List<String> get() = whole.words("extraPostUrls")
    public val excluded: List<String> get() = whole.words("excludedPostUrls")
    public val note: String get() = whole.word("reportNote").takeIf { (whole["showReportNote"] as? JsonPrimitive)?.booleanOrNull == true }.orEmpty()
    public val lastSynced: Instant? get() = moment(whole["lastSynced"])
    public val syncError: String get() = if (whole.word("syncStatus") == "error") whole.word("syncError").ifEmpty { "The last sync failed." } else ""
    private val excludedKeys by lazy { excluded.mapNotNull(PostLinks::key).toSet() }

    public fun posts(choice: ReportChoice, zone: ZoneId = WorkspaceZone): List<ReportPost> = posts.filter { post ->
        val day = post.time?.atZone(zone)?.toLocalDate()
        day != null && choice.period.holds(day) && choice.networks.any { it.key == post.platform } && (excludedKeys.isEmpty() || PostLinks.key(post.url) !in excludedKeys)
    }

    /** What the agency promised: a month's own numbers before the usual ones. */
    public fun promised(month: YearMonth): PostCount? = count((whole["packageMonths"] as? JsonObject)?.get(month.toString())) ?: count(whole["package"])

    /** The profiles that a sync asks. The website starts none without the Instagram profile. */
    public fun sources(networks: Set<ReportNetwork>): Map<ReportNetwork, String> =
        if (links[ReportNetwork.Instagram]?.let(ReportNetwork.Instagram::owns) != true) emptyMap() else links.filter { (network, link) -> network in networks && network.owns(link) }
}

/** The days of a report. Both ends may be open. */
public data class ReportPeriod(val from: LocalDate? = null, val to: LocalDate? = null, val isWeekly: Boolean = false) {
    public fun holds(day: LocalDate): Boolean = (from == null || day >= from) && (to == null || day <= to)
    public val month: YearMonth? get() = (from ?: to)?.let(YearMonth::from)

    public val range: String get() = when {
        from != null && to != null -> "${day(from)} – ${day(to)}"
        from != null -> "From ${day(from)}"
        to != null -> "Through ${day(to)}"
        else -> "All fetched dates"
    }
    public val label: String get() = if (isWeekly) "Weekly · $range" else if (from != null && to != null && YearMonth.from(from) == YearMonth.from(to)) month(YearMonth.from(from)) else range

    public companion object {
        private val dayForm = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
        private val monthForm = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
        private fun day(day: LocalDate) = day.format(dayForm)
        private fun month(month: YearMonth) = month.format(monthForm)
        public fun of(month: YearMonth): ReportPeriod = ReportPeriod(month.atDay(1), month.atEndOfMonth())
        /** The agency's week, from Saturday to Friday. */
        public fun weekOf(day: LocalDate): ReportPeriod = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY)).let { ReportPeriod(it, it.plusDays(6), isWeekly = true) }
    }
}

/** What one person looks at. It belongs to them and is never written into the document that everybody shares. */
public data class ReportChoice(
    val period: ReportPeriod, val networks: Set<ReportNetwork> = setOf(ReportNetwork.Instagram),
    /** One client, or null for several. */
    val only: String? = null,
    /** The clients of a report about several, or null for all of them. */
    val several: Set<String>? = null,
) {
    public fun clients(book: ReportBook): List<ReportClient> = if (only != null) book.shown.filter { it.id == only } else book.shown.filter { several == null || it.id in several }
}

/** The numbers that stand beside each other on a client's first page. */
public class PackageProgress(public val published: PostCount, public val promised: PostCount?)

public data class ReportSettings(val agency: String, val source: String, val checked: LocalDate?, val zone: String, val limit: Int, val collectors: Map<ReportNetwork, String>)

/** One client as the calendar knows it. */
public class CalendarClient internal constructor(internal val whole: JsonObject) {
    public val id: String get() = whole.word("id")
    internal val name get() = whole.word("name")
    internal val reportId get() = whole.word("reportId")
    internal val linksItself get() = (whole["autoLink"] as? JsonPrimitive)?.booleanOrNull != false
    internal fun planned(period: ReportPeriod): PostCount = (whole["schedule"] as? JsonObject).orEmpty().entries
        .filter { (day, _) -> parseWorkspaceDay(day)?.let(period::holds) == true }.mapNotNull { count(it.value) }
        .fold(PostCount()) { sum, one -> PostCount(sum.designs + one.designs, sum.reels + one.reels) }
}

/** The whole document, together with the calendar's clients when they could be read. */
public class ReportBook internal constructor(public val whole: JsonObject, public val calendar: List<CalendarClient>?) {
    public val clients: List<ReportClient> = (whole["clients"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::ReportClient) }
    private val planned = calendar.orEmpty().associateBy { it.id }
    /** A client who left the calendar stays in the document and out of sight. */
    public val shown: List<ReportClient> = if (calendar == null) clients else clients.filter { it.calendarId in planned }

    private val saved = whole["settings"] as? JsonObject ?: EmptyObject
    public val settings: ReportSettings get() = ReportSettings(
        saved.word("agency").ifEmpty { "VIOLA AGENCY" }, saved.word("source").takeIf { it.isNotEmpty() && !it.contains("apify", ignoreCase = true) } ?: "Public profile data",
        parseWorkspaceDay(saved.word("checked")), saved.word("timezone").ifEmpty { "Asia/Baghdad" }, (saved["resultsLimit"] as? JsonPrimitive)?.intOrNull?.coerceIn(1, 1000) ?: 1000,
        ReportNetwork.entries.associateWith { (saved["apifyActors"] as? JsonObject)?.word(it.key).orEmpty().ifEmpty { it.source } },
    )
    public val zone: ZoneId get() = runCatching { ZoneId.of(settings.zone) }.getOrDefault(WorkspaceZone)

    /** Where a person starts who has not chosen anything on this phone yet: with what was saved last. */
    public fun firstChoice(today: LocalDate): ReportChoice {
        val from = parseWorkspaceDay(saved.word("dateFrom"))
        val to = parseWorkspaceDay(saved.word("dateTo"))
        val period = if (from != null || to != null || "dateFrom" in saved || "dateTo" in saved) ReportPeriod(from, to, saved.word("reportFrequency") == "weekly")
            else ReportPeriod.of(runCatching { YearMonth.parse(saved.word("month")) }.getOrDefault(YearMonth.from(today)))
        val networks = saved.words("reportPlatforms").let { chosen -> ReportNetwork.entries.filter { it.key in chosen } }.ifEmpty { if ("reportPlatforms" in saved) ReportNetwork.entries else listOf(ReportNetwork.Instagram) }
        return ReportChoice(period, networks.toSet())
    }

    /** Weekly work is measured by the calendar, monthly work by the client's package. */
    public fun progress(client: ReportClient, choice: ReportChoice, today: LocalDate): PackageProgress {
        val posts = client.posts(choice, zone)
        val reels = posts.count { it.kind == PostKind.Reel }
        val promised = if (choice.period.isWeekly) planned[client.calendarId]?.planned(choice.period) else client.promised(YearMonth.from(choice.period.to ?: choice.period.from ?: today))
        return PackageProgress(PostCount(posts.size - reels, reels), promised)
    }
}

/** The document with the answer of the calendar, for pictures and tests. */
public fun reportBook(whole: JsonObject, catalog: JsonObject): ReportBook {
    val calendar = (catalog["clients"] as JsonArray).filterIsInstance<JsonObject>().map(::CalendarClient)
    return ReportBook(ReportChanges.withCalendar(whole, calendar), calendar)
}

/** One change of the document. It is given the newest one, so that nobody's work is lost. */
internal typealias ReportChange = (JsonObject) -> JsonObject

public object ReportChanges {
    internal fun JsonObject.with(vararg values: Pair<String, JsonElement>): JsonObject = JsonObject(this + values)
    private fun list(links: List<String>) = JsonArray(links.map(::JsonPrimitive))

    private fun client(id: String, how: (JsonObject) -> JsonObject): ReportChange = { whole ->
        val all = (whole["clients"] as? JsonArray).orEmpty()
        if (all.none { (it as? JsonObject)?.word("id") == id }) throw WorkspaceError.Server(409, "Somebody removed this client in the meantime.")
        whole.with("clients" to JsonArray(all.map { if (it is JsonObject && it.word("id") == id) how(it) else it }))
    }

    /** What is wrong with the fields of a client, or null. */
    public fun problem(name: String, links: Map<ReportNetwork, String>, isFromCalendar: Boolean): String? = when {
        name.isBlank() || !isFromCalendar && links.values.all { it.isBlank() } -> "Write a business name and at least one profile link."
        else -> links.entries.firstOrNull { (network, link) -> link.isNotBlank() && !network.owns(link) }?.let { "This is no ${it.key.label} link." }
    }

    /** Adds a client, or changes the one with this [id]. */
    internal fun save(id: String?, name: String, links: Map<ReportNetwork, String>, recovered: List<String>, excluded: List<String>, old: ReportClient? = null): ReportChange {
        val filled = links.mapValues { it.value.trim() }.filterValues { it.isNotEmpty() }
        fun fields(old: String) = arrayOf(
            "name" to JsonPrimitive(name.trim()), "platforms" to JsonObject(ReportNetwork.entries.associate { it.key to JsonPrimitive(filled[it].orEmpty()) }),
            "handle" to JsonPrimitive(filled[ReportNetwork.Instagram]?.let { PostLinks.handle(it, name.trim()) } ?: old.ifEmpty { PostLinks.handle(filled.values.firstOrNull().orEmpty(), name.trim()) }),
        )
        // Of the two lists only the difference counts, so that a link somebody else added meanwhile stays.
        fun merged(now: List<String>, before: List<String>, after: List<String>) = list((now.filter { it !in before || it in after } + after.filter { it !in before }).distinct())
        if (id != null) return client(id) { it.with(*fields(it.word("handle")), "extraPostUrls" to merged(it.words("extraPostUrls"), old?.recovered.orEmpty(), recovered), "excludedPostUrls" to merged(it.words("excludedPostUrls"), old?.excluded.orEmpty(), excluded)) }
        val new = JsonObject(empty(UUID.randomUUID().toString(), name.trim(), "") + fields("") + mapOf("extraPostUrls" to list(recovered), "excludedPostUrls" to list(excluded)))
        return { whole -> whole.with("clients" to JsonArray((whole["clients"] as? JsonArray).orEmpty() + new)) }
    }

    /** Changes one of the two lists of links by one link, so that a link somebody else added meanwhile stays. */
    internal fun link(id: String, isExcluded: Boolean, link: String, isAdded: Boolean): ReportChange = client(id) { client ->
        val name = if (isExcluded) "excludedPostUrls" else "extraPostUrls"
        val before = client.words(name)
        val same = { other: String -> other == link || PostLinks.key(other) != null && PostLinks.key(other) == PostLinks.key(link) }
        client.with(name to list(if (!isAdded) before - link else if (before.any(same)) before else before + link))
    }

    internal fun delete(id: String): ReportChange = { whole ->
        val all = (whole["clients"] as? JsonArray).orEmpty()
        val place = all.indexOfFirst { (it as? JsonObject)?.word("id") == id }
        if (place < 0) whole else {
            // The document remembers clients by their place, so everything after this one moves up.
            val one = (whole["selectedClient"] as? JsonPrimitive)?.intOrNull ?: 0
            val several = (whole["selectedClients"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.filter { it != place }?.map { JsonPrimitive(if (it > place) it - 1 else it) }
            whole.with("clients" to JsonArray(all.filterIndexed { index, _ -> index != place }), "selectedClient" to JsonPrimitive(one.coerceIn(0, maxOf(0, all.size - 2))), "selectedClients" to (several?.let(::JsonArray) ?: JsonNull))
        }
    }

    internal fun settings(values: JsonObject): ReportChange = { whole -> whole.with("settings" to JsonObject((whole["settings"] as? JsonObject).orEmpty() + values)) }

    /** Puts new posts in front of the old ones. An old post that a network no longer shows stays. */
    internal fun synced(id: String, posts: List<JsonObject>, now: Instant): ReportChange = { whole ->
        val time = stamp(now)
        settings(JsonObject(mapOf("checked" to JsonPrimitive(time.take(10)))))(client(id) { client ->
            client.with("posts" to JsonArray(SourcePosts.joined(posts + (client["posts"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>())), "lastSynced" to JsonPrimitive(time), "syncStatus" to JsonPrimitive("ready"), "syncError" to JsonPrimitive(""))
        }(whole))
    }

    private fun empty(id: String, name: String, calendarId: String) = JsonObject(mapOf(
        "id" to JsonPrimitive(id), "name" to JsonPrimitive(name), "calendarId" to JsonPrimitive(calendarId), "package" to JsonNull, "packageMonths" to EmptyObject, "handle" to JsonPrimitive(""),
        "platforms" to JsonObject(ReportNetwork.entries.associate { it.key to JsonPrimitive("") }), "posts" to JsonArray(emptyList()), "extraPostUrls" to JsonArray(emptyList()), "excludedPostUrls" to JsonArray(emptyList()),
        "reportNote" to JsonPrimitive(""), "showReportNote" to JsonPrimitive(false), "lastSynced" to JsonPrimitive(""), "syncStatus" to JsonPrimitive("never"), "syncError" to JsonPrimitive(""),
    ))

    /** Gives every client of the calendar its place in the document, by its link, its number, or a name that only one has. */
    internal fun withCalendar(whole: JsonObject, calendar: List<CalendarClient>): JsonObject {
        fun key(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase()
        val all = (whole["clients"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().toMutableList()
        val names = calendar.groupingBy { key(it.name) }.eachCount()
        val reserved = calendar.map { it.reportId }.filter { it.isNotEmpty() }.toSet()
        val claimed = mutableSetOf<String>()
        for (one in calendar) {
            if (one.id.isEmpty() || one.id.any { it !in '0'..'9' } || one.name.isEmpty()) continue
            fun find(what: (JsonObject) -> Boolean) = all.indexOfFirst(what).takeIf { it >= 0 }
            var place = one.reportId.ifEmpty { null }?.let { id -> find { it.word("id") == id } } ?: find { it.word("calendarId") == one.id } ?: find { it.word("id") == "calendar-${one.id}" }
            if (place == null && one.linksItself && one.reportId.isEmpty() && names[key(one.name)] == 1)
                place = all.indices.filter { all[it].word("calendarId").isEmpty() && all[it].word("id") !in reserved && all[it].word("id") !in claimed && key(all[it].word("name")) == key(one.name) }.singleOrNull()
            if (place == null) { all += empty("calendar-${one.id}", one.name, one.id); place = all.lastIndex }
            all[place] = all[place].with("calendarId" to JsonPrimitive(one.id), "package" to (one.whole["package"] ?: JsonNull), "packageMonths" to (one.whole["packageMonths"] as? JsonObject ?: EmptyObject))
            claimed += all[place].word("id")
        }
        return whole.with("clients" to JsonArray(all))
    }
}

/** Posts as the outside collectors give them, each network in its own words, put into the document's words. */
internal object SourcePosts {
    private val pictureName = Regex("(image|photo|picture|thumbnail|cover|media|attachment|display)", RegexOption.IGNORE_CASE)

    fun read(items: JsonElement, network: ReportNetwork): List<JsonObject> = (items as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        .flatMap { item -> ((item["latestPosts"] ?: item["posts"]) as? JsonArray)?.filterIsInstance<JsonObject>() ?: listOf(item) }.mapNotNull { post(it, network) }

    private fun post(p: JsonObject, network: ReportNetwork): JsonObject? {
        val date = moment(p.first("timestamp", "createTimeISO", "createTime", "created_time", "publishedAt", "date", "time")) ?: return null
        val candidates = pictures(p, network).map(::link).filter { it.isNotEmpty() }
        val pictures = candidates.filter(PostLinks::isPicture).distinct()
        val page = candidates.firstOrNull(PostLinks::isFacebookPost).orEmpty()
        val raw = p.first("type", "contentType", "mediaType").text().lowercase()
        val product = p.word("productType")
        val type = if ("sidecar" in raw || "carousel" in raw || product == "carousel_container") "Carousel" else if ("video" in raw || product == "clips") "Reel" else "Image"
        return JsonObject(mapOf(
            "id" to (p.first("id", "postId", "post_id", "awemeId") ?: JsonPrimitive("")), "platform" to JsonPrimitive(network.key), "date" to JsonPrimitive(stamp(date)), "type" to JsonPrimitive(type),
            "carouselSlideCount" to (if (type == "Carousel") slides(p)?.let(::JsonPrimitive) else null).let { it ?: JsonNull },
            "likes" to number(p, "likesCount", "likes_count", "diggCount", "likes"), "comments" to number(p, "commentsCount", "comments_count", "commentCount", "comments"),
            "code" to (p.first("shortCode", "shortcode", "code", "id", "postId", "post_id") ?: JsonPrimitive("")),
            "image" to JsonPrimitive(pictures.firstOrNull().orEmpty()), "imageAlternatives" to JsonArray(pictures.take(8).map(::JsonPrimitive)),
            "mediaStatus" to JsonPrimitive(if (pictures.isNotEmpty()) "direct" else if (page.isNotEmpty()) "facebook-post" else "unavailable"),
            "url" to JsonPrimitive(link(p.first("url", "postUrl", "permalink", "permalinkUrl", "permalink_url", "link", "webVideoUrl")).ifEmpty { page }),
        ))
    }

    private fun pictures(p: JsonObject, network: ReportNetwork): List<JsonElement?> {
        if (network == ReportNetwork.TikTok) return listOf(
            p["coverUrl"], p["cover"], p["originCover"], p["dynamicCover"], p.at("videoMeta", "coverUrl"), p.at("videoMeta", "cover"), p.at("video", "coverUrl"), p.at("video", "originCover"),
            p["thumbnailUrl"], p["videoThumbnail"], p["imageUrl"], p["displayUrl"],
        )
        val known = listOf("displayUrl", "permalink_url", "full_picture", "fullPicture", "image", "imageUrl", "thumbnail", "thumbnailUrl", "coverUrl", "cover").map { p[it] } +
            listOf(p.at("videoMeta", "coverUrl"), p["picture"]) + (p["images"] as? JsonArray).orEmpty() + (p["carouselImages"] as? JsonArray).orEmpty() +
            (p["childPosts"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().flatMap { child -> listOf(child["displayUrl"], child["image"], child["imageUrl"]) + (child["images"] as? JsonArray).orEmpty() }
        return known + nested(p, "", 0)
    }

    /** Every text whose name sounds like a picture, wherever it lies. */
    private fun nested(value: JsonElement, name: String, depth: Int): List<JsonElement> = when {
        depth > 5 -> emptyList()
        value is JsonObject -> value.filterKeys { it != "profile" }.flatMap { (key, one) -> nested(one, if (name.isEmpty()) key else "$name.$key", depth + 1) }
        value is JsonArray -> value.flatMap { nested(it, name, depth + 1) }
        else -> if ((value as JsonPrimitive).isString && pictureName.containsMatchIn(name)) listOf(value) else emptyList()
    }

    private fun link(value: JsonElement?): String = when (value) {
        is JsonPrimitive -> if (value.isString) value.content.trim() else ""
        is JsonObject -> value.first("url", "src", "source", "uri").text().trim()
        else -> ""
    }

    private fun number(p: JsonObject, vararg names: String): JsonPrimitive = JsonPrimitive(names.firstNotNullOfOrNull { (p[it] as? JsonPrimitive)?.takeIf { one -> one !is JsonNull } }?.doubleOrNull?.toLong() ?: 0L)

    private fun slides(p: JsonObject): Int? = listOf("carouselSlideCount", "childPostsCount", "carouselMediaCount", "media_count").firstNotNullOfOrNull { (p[it] as? JsonPrimitive)?.intOrNull?.takeIf { count -> count > 0 } }
        ?: listOf(p["childPosts"], p["carouselMedia"], p["carouselImages"], (p["children"] as? JsonObject)?.get("data"), p["children"], p.at("edge_sidecar_to_children", "edges")).firstNotNullOfOrNull { (it as? JsonArray)?.size?.takeIf { size -> size > 0 } }

    /** Each post once, the newest first. The first of two that are the same wins. */
    fun joined(posts: List<JsonObject>): List<JsonObject> = posts.distinctBy { post ->
        post.word("url").ifEmpty { "${post.word("platform")}:${post.word("code").ifEmpty { "${post.word("date")}-${post.word("image")}" }}" }
    }.sortedByDescending { moment(it["date"]) ?: Instant.MIN }
}

public class SourceKeys(public val count: Int)

/** New posts of one client, on their way into the document. */
public class FetchedPosts internal constructor(internal val id: String, public val name: String, internal val posts: List<JsonObject>, internal val time: Instant)

/** Asks the outside collectors for new posts. One run costs the agency money, so nothing here starts one twice. */
public class ReportSync internal constructor(private val http: WorkspaceHttp, private val pause: suspend (Long) -> Unit) {
    /** The person asked for the end. */
    public class Stopped : Exception()

    @Volatile private var run: String? = null
    @Volatile private var isStopping = false

    public fun begin() { isStopping = false }
    /** The run outside is asked to end too, so that it costs no more. One that is only just starting ends as soon as it has a name. */
    public suspend fun stop() { isStopping = true; run?.let { end(it) } }
    private suspend fun end(id: String) { http.service("POST", "monthly-report/api/source/stop", EmptyObject.with("runId", id).asBody()) }
    private fun check() { if (isStopping) throw Stopped() }

    /** Brings the new posts of a client. They are not saved yet: that is [MonthlyReports.keep], which can be tried again without paying twice. */
    public suspend fun fetch(book: ReportBook, client: ReportClient, choice: ReportChoice, now: () -> Instant = Instant::now, onProgress: (String) -> Unit): FetchedPosts {
        val found = mutableListOf<JsonObject>()
        val limit = book.settings.limit
        for ((network, link) in client.sources(choice.networks)) {
            val collector = book.settings.collectors.getValue(network)
            onProgress("Fetching ${network.label} for ${client.name}")
            found += SourcePosts.read(collect(collector, question(network, link, limit, choice.period.from)), network)
            if (network == ReportNetwork.Instagram) for (post in client.recovered) found += SourcePosts.read(collect(collector, question(network, post, 1, null)), network)
        }
        val inRange = found.filter { post -> moment(post["date"])?.atZone(book.zone)?.toLocalDate()?.let(choice.period::holds) == true }
        check()
        return FetchedPosts(client.id, client.name, inRange, now())
    }

    private fun question(network: ReportNetwork, link: String, limit: Int, from: LocalDate?): JsonObject = buildJsonObject {
        when (network) {
            ReportNetwork.Instagram -> { putJsonArray("directUrls") { add(link) }; put("resultsType", "posts"); put("resultsLimit", limit); if (from != null) put("onlyPostsNewerThan", from.toString()) }
            ReportNetwork.TikTok -> {
                putJsonArray("profiles") { add(address(link)?.path.orEmpty().split('/').firstOrNull { it.startsWith("@") }.orEmpty().removePrefix("@")) }
                putJsonArray("startUrls") { addJsonObject { put("url", link) } }; put("resultsPerPage", limit); put("shouldDownloadVideos", false); put("shouldDownloadCovers", true)
            }
            ReportNetwork.Facebook -> { putJsonArray("startUrls") { addJsonObject { put("url", link) } }; put("resultsLimit", limit) }
        }
    }

    private suspend fun collect(collector: String, question: JsonObject): JsonElement {
        check()
        val started = http.service("POST", "monthly-report/api/source/start", buildJsonObject { put("actor", collector); put("input", question) }.asBody()) as? JsonObject
        val id = started?.word("runId")?.ifEmpty { null } ?: throw WorkspaceError.Unreadable()
        run = id
        try {
            if (isStopping) { end(id); throw Stopped() }
            var data = started.word("datasetId")
            repeat(150) {
                pause(2_000)
                check()
                val state = state(id, data)
                check()
                data = state.word("datasetId").ifEmpty { data }
                when (val status = state.word("status")) {
                    "SUCCEEDED" -> return state["items"] ?: JsonArray(emptyList())
                    "FAILED", "ABORTED", "TIMED-OUT" -> throw WorkspaceError.Server(502, "The collector ended without posts (${status.lowercase()}).")
                }
            }
            throw WorkspaceError.Server(504, "The collector needed longer than 5 minutes.")
        } finally { run = null }
    }

    /** Only looking may be repeated. */
    private suspend fun state(id: String, data: String): JsonObject {
        for (attempt in 1..3) {
            try { return http.service("GET", "monthly-report/api/source/status", query = mapOf("run_id" to id, "dataset_id" to data)) as? JsonObject ?: throw WorkspaceError.Unreadable() }
            catch (error: WorkspaceError) { if (attempt == 3 || error !is WorkspaceError.Offline && (error as? WorkspaceError.Server)?.status !in setOf(502, 503, 504)) throw error }
            pause(750L * attempt)
        }
        throw WorkspaceError.Unreadable()
    }
    private fun JsonObject.with(name: String, value: String) = JsonObject(this + (name to JsonPrimitive(value)))
}



private fun count(value: JsonElement?): PostCount? = (value as? JsonObject)?.let { PostCount((it["designs"] as? JsonPrimitive)?.intOrNull ?: 0, (it["reels"] as? JsonPrimitive)?.intOrNull ?: 0) }
private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
internal fun JsonObject.word(name: String): String = this[name].text()
internal fun JsonObject.words(name: String): List<String> = (this[name] as? JsonArray).orEmpty().map { it.text() }.filter { it.isNotEmpty() }
private fun JsonObject.at(outer: String, inner: String): JsonElement? = (this[outer] as? JsonObject)?.get(inner)
/** The first that says something: not missing, empty, zero or false. */
private fun JsonObject.first(vararg names: String): JsonElement? = names.firstNotNullOfOrNull { name -> this[name]?.takeIf { it !is JsonPrimitive || it !is JsonNull && it.content !in setOf("", "0", "false") } }

private val webTime = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneOffset.UTC)
private fun stamp(time: Instant): String = webTime.format(time.truncatedTo(ChronoUnit.MILLIS))
private val offsetForm = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss[.SSS]xx")

/** A time as any of the networks writes it: seconds, thousandths of a second, or a text. */
private fun moment(value: JsonElement?): Instant? {
    val one = value as? JsonPrimitive ?: return null
    if (one is JsonNull) return null
    if (!one.isString) return one.doubleOrNull?.toLong()?.takeIf { it > 0 }?.let { if (it < 100_000_000_000) Instant.ofEpochSecond(it) else Instant.ofEpochMilli(it) }
    return parseWorkspaceTime(one.content) ?: runCatching { OffsetDateTime.parse(one.content, offsetForm).toInstant() }.getOrNull()
}
