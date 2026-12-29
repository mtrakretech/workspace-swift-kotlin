package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToLong

/** `GET /workspace/meta-ads/campaigns`: every campaign of a period. The filters work on the phone. */
@Serializable
public data class Campaigns(@SerialName("fetched_at") private val fetched: String = "", val stale: Boolean = false, val campaigns: List<Campaign> = emptyList()) {
    val moment: Instant? get() = metaTime(fetched)
    val clients: List<Campaign.Client> get() = campaigns.mapNotNull { it.client }.sortedByDescending { it.logo != null }.distinctBy { it.name }.sortedBy { it.name.lowercase() }
}

@Serializable
public data class Campaign(
    val id: String, val name: String = "", val status: String = "", val spend: Double = 0.0, val impressions: Long = 0, val clicks: Long = 0,
    val results: Double? = null, @SerialName("result_type") val resultType: String? = null, @SerialName("cost_per_result") val cost: Double? = null,
    private val start: String? = null, private val end: String? = null, val client: Client? = null, val budget: Budget? = null, val issues: List<Issue> = emptyList(),
    // Only in a report.
    val reach: Long? = null, @SerialName("link_clicks") val linkClicks: Long? = null, val messages: Long? = null, @SerialName("post_engagement") val engagement: Long? = null,
    val objective: String? = null, val business: String? = null, val page: String? = null, val instagram: String? = null, @SerialName("ad_account_id") val account: String? = null,
) {
    @Serializable public data class Client(val name: String = "", val logo: String? = null)
    @Serializable public data class Issue(val summary: String? = null, val message: String? = null) { val words: String get() = listOfNotNull(summary, message).filter { it.isNotBlank() }.joinToString(" ") }

    @Serializable
    public data class Budget(val type: String = "", val amount: Double = 0.0, @SerialName("planned_total") val planned: Double? = null, val source: String? = null, @SerialName("fetched_at") private val fetched: String? = null) {
        /** The last known value. Nobody asked Meta for it now. */
        val isSaved: Boolean get() = source == "saved_snapshot"
        val moment: Instant? get() = metaTime(fetched)
    }

    val starts: Instant? get() = metaTime(start)
    val ends: Instant? get() = metaTime(end)
    val statusWords: String get() = CampaignStatus.entries.firstOrNull { it.code == status }?.title ?: status.replace('_', ' ')

    public data class Timing(val words: String, val isSoon: Boolean = false, val part: Float? = null)

    public fun timing(now: Instant): Timing {
        val end = ends ?: return Timing("No end date")
        val left = Duration.between(now, end)
        if (left <= Duration.ZERO) return Timing("Ended ${sponsorDay(end, now)}")
        if (status != CampaignStatus.Running.code) return Timing("Until ${sponsorDay(end, now)}")
        val hours = left.toMinutes() / 60.0
        val words = when { hours < 1 -> "${max(1, left.toMinutes())} min left"; hours < 48 -> "${hours.roundToLong()} h left"; else -> "${(hours / 24).roundToLong()} days left" }
        val start = starts?.takeIf { it < end }
        return Timing(words, hours < 24, start?.let { (Duration.between(it, now).seconds.toFloat() / Duration.between(it, end).seconds).coerceIn(0f, 1f) })
    }
}

public enum class CampaignStatus(public val code: String, public val title: String) {
    Running("running", "Running"), Review("in_review", "In review"), Quiet("not_delivering", "Not delivering"), Error("error", "Error"), Paused("paused", "Paused"), Finished("finished", "Finished"),
}

@Serializable
public data class CampaignReport(val campaign: Campaign, val daily: List<Day> = emptyList(), val stale: Boolean = false, @SerialName("fetched_at") private val fetched: String = "") {
    @Serializable public data class Day(private val date: String = "", val spend: Double = 0.0, val impressions: Long = 0, val clicks: Long = 0, @SerialName("link_clicks") val linkClicks: Long = 0) { val day: LocalDate? get() = parseWorkspaceDay(date.take(10)) }
    val moment: Instant? get() = metaTime(fetched)
}

public enum class SponsorPeriod(public val title: String) {
    Today("Today"), Yesterday("Yesterday"), Week("This week"), Seven("Last 7 days"), Month("This month"), Thirty("Last 30 days"), Maximum("Maximum"), Custom("Custom range");

    /** From and until, on Baghdad's calendar. A week begins on Monday, as on the website. */
    public fun days(today: LocalDate): Pair<LocalDate, LocalDate> = when (this) {
        Yesterday -> today.minusDays(1).let { it to it }
        Week -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) to today
        Seven -> today.minusDays(6) to today
        Month -> today.withDayOfMonth(1) to today
        Thirty -> today.minusDays(29) to today
        Maximum -> LocalDate.of(2000, 1, 1) to today
        Today, Custom -> today to today
    }
}

public enum class CampaignOrder(public val title: String, private val down: Boolean, private val value: (Campaign, Instant) -> Number?) {
    Newest("Newest", true, { one, _ -> one.starts?.epochSecond }), Ending("Ending soon", false, { one, now -> one.ends?.takeIf { it > now }?.epochSecond }), Spend("Most spend", true, { one, _ -> one.spend }),
    Results("Most results", true, { one, _ -> one.results }), Cheap("Lowest cost", false, { one, _ -> one.cost }), Costly("Highest cost", true, { one, _ -> one.cost }),
    Seen("Most seen", true, { one, _ -> one.impressions }), Name("Name A–Z", false, { _, _ -> null });

    /** Campaigns without a value always go last. */
    public fun sort(all: List<Campaign>, now: Instant): List<Campaign> {
        if (this == Name) return all.sortedBy { it.name.lowercase() }
        val (with, without) = all.partition { value(it, now) != null }
        return with.sortedBy { value(it, now)!!.toDouble() * if (down) -1 else 1 } + without
    }
}

/** The sum over the campaigns that are shown. Results of different kinds are never added up. */
public data class SponsorSum(val spend: Double, val impressions: Long, val clicks: Long, val results: List<Kind>) {
    public data class Kind(val type: String, val count: Double, val spend: Double)

    public companion object {
        public fun of(all: List<Campaign>): SponsorSum = SponsorSum(
            all.sumOf { it.spend }, all.sumOf { it.impressions }, all.sumOf { it.clicks },
            all.filter { it.resultType != null && it.results != null }.groupBy { it.resultType!! }.map { (type, some) -> Kind(type, some.sumOf { it.results!! }, some.sumOf { it.spend }) }.filter { it.count > 0 }.sortedByDescending { it.spend },
        )
    }
}

public object SponsorWords {
    /** Cents for normal amounts, three decimals for the tiny price of one click. */
    public fun money(value: Double?): String = if (value == null) "—" else "$" + String.format(Locale.US, if (value > 0 && value < 1) "%,.3f" else "%,.2f", value).let { if (value > 0 && value < 1) it.removeSuffix("0") else it }
    public fun number(value: Number?): String = if (value == null) "—" else String.format(Locale.US, "%,d", value.toDouble().roundToLong())
    public fun type(value: String?): String = (value?.ifBlank { null } ?: "results").replace('_', ' ')
    public fun one(value: String?): String = type(value).removeSuffix("s")
    public fun rate(clicks: Long, seen: Long): String = if (seen == 0L) "—" else String.format(Locale.US, "%.2f%%", clicks * 100.0 / seen)
}

/** The connection to the ads service. The key itself never comes back from the server. */
@Serializable public data class SponsorSettings(@SerialName("base_url") val address: String = "", @SerialName("key_set") val hasKey: Boolean = false)

@Serializable
public data class SponsorTest(val connected: Boolean = false, val results: List<Step> = emptyList()) {
    @Serializable public data class Step(val step: String = "", val passed: Boolean = false, val error: String? = null, val version: String? = null, @SerialName("last_run") val lastRun: String? = null, val count: Int? = null)
}

@Serializable
public data class SponsorClient(val id: Int, val name: String = "", val email: String = "", @SerialName("is_active") val isActive: Boolean = true, @SerialName("client_name") val business: String? = null, @SerialName("logo_url") val logo: String? = null, @SerialName("avatar_url") val avatar: String? = null)

@Serializable internal data class SponsorClients(val users: List<SponsorClient> = emptyList())

@Serializable
public data class SponsorPages(val pages: List<Page> = emptyList(), val selected: List<String> = emptyList()) {
    @Serializable public data class Page(@SerialName("page_id") val id: String = "", val page: String? = null, val instagram: String? = null) { val title: String get() = page?.ifBlank { null } ?: instagram ?: id }
}

/** Meta writes `+0300` without a colon. */
internal fun metaTime(value: String?): Instant? = value?.ifBlank { null }?.let { text ->
    runCatching { OffsetDateTime.parse(text.replace(Regex("([+-]\\d\\d)(\\d\\d)$"), "$1:$2")).toInstant() }.getOrNull() ?: parseWorkspaceTime(text)
}

public fun sponsorDay(moment: Instant?, now: Instant): String {
    val day = moment?.atZone(WorkspaceZone) ?: return "—"
    return day.format(if (day.year == now.atZone(WorkspaceZone).year) near else far)
}
private val near = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val far = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
