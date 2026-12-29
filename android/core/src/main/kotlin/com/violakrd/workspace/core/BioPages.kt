package com.violakrd.workspace.core

import java.net.URI
import java.net.URLEncoder
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** The short address of a page, such as cedar.violakrd.com. It is [ready] once it has really answered. */
@Serializable
public data class BioAddress(val name: String, val ready: Boolean = false) {
    public val host: String get() = "$name.$DOMAIN"

    public companion object {
        public const val DOMAIN: String = "violakrd.com"
        /** What somebody typed, as it can stand in an address. */
        public fun clean(words: String): String =
            Normalizer.normalize(words, Normalizer.Form.NFKD).lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trimEnd('-')
        /** The same while somebody still types: a dash may stand at the end. */
        public fun typed(words: String): String =
            Normalizer.normalize(words, Normalizer.Form.NFKD).lowercase().replace(Regex("[^a-z0-9]+"), "-").trimStart('-').take(40)
    }
}

/** One page in the list, with the last 30 days of visits and taps. */
@Serializable
public data class BioSummary(
    val slug: String, val clientId: String? = null, val title: String = "", val avatar: String = "", val links: Int = 0, val updatedAt: String? = null,
    val views: Int = 0, val clicks: Int = 0, val address: BioAddress? = null, val look: Look = Look(),
) {
    /** The page's own colours, for a small picture of it. */
    @Serializable
    public data class Look(val page: String = "", val panel: String = "", val button: String = "", val text: String = "", val radius: Int = 0, val photo: String = "circle", val fit: String = "cover", val links: List<String> = emptyList())

    public val isAgency: Boolean get() = slug == AGENCY
    /** The day of the last change. The database writes a blank where the standard has a T. */
    public val edited: Instant? get() = updatedAt?.let { words -> runCatching { Instant.parse(words) }.getOrNull() ?: runCatching { java.time.LocalDateTime.parse(words.replace(' ', 'T')).atZone(java.time.ZoneOffset.UTC).toInstant() }.getOrNull() }

    public companion object { public const val AGENCY: String = "default" }
}

@Serializable
internal data class BioSummaries(val profiles: List<BioSummary> = emptyList())

@Serializable
public data class BrandColors(val main: String? = null, val accent: String? = null)

/** An active client of the workspace, to start a page from. [accounts] is how many people sign in for it. */
@Serializable
public data class BioClient(val id: String, val name: String, val logo: String? = null, val colors: BrandColors? = null, val accounts: Int = 0) {
    /** Is this the page's own client? By the saved client, else by a name that fits. */
    public fun owns(title: String, clientId: String?): Boolean {
        if (!clientId.isNullOrEmpty()) return id == clientId
        val page = plain(title)
        val own = plain(name)
        return page.length > 2 && own.length > 2 && (page in own || own in page)
    }

    public companion object { public fun plain(words: String): String = words.lowercase().filter { it.isLetterOrDigit() } }
}

@Serializable
internal data class BioClients(val clients: List<BioClient> = emptyList())

@Serializable
public data class BioStats(val totals: Totals = Totals(), val contacts: Contacts = Contacts(), val links: List<OfLink> = emptyList()) {
    @Serializable public data class Totals(val views: Int = 0, val clicks: Int = 0)
    @Serializable public data class Contacts(val calls: Int = 0, val whatsapp: Int = 0)
    @Serializable public data class OfLink(val key: String = "", val clicks: Int = 0)

    /** The taps of a link. The oldest links were counted by their place. */
    public fun taps(link: BioLink): Int = links.filter { it.key == "id-${link.id}" || link.id.startsWith("legacy-") && it.key == "link-${link.id.drop(7)}" }.sumOf { it.clicks }
}

/** The message that a client gets about last month. */
@Serializable
public data class BioMessage(val title: String = "", val body: String = "", val views: Int = 0)

/** What a link is, and how its address is made from what somebody types. */
public enum class LinkKind(public val id: String, public val label: String, public val example: String, public val icon: String, public val valueLabel: String, public val hint: String) {
    Web("link", "Website or link", "https://example.com", "website", "Link or URL", "Any web address, including deep links."),
    Phone("phone", "Phone number", "0750 123 4567", "phone", "Phone number", "Tapping the card starts a phone call. Include the country code if visitors call from abroad."),
    WhatsApp("whatsapp", "WhatsApp", "0750 123 4567", "whatsapp", "WhatsApp number", "Opens a chat with this number. A number starting with 07 is taken as Iraqi; for other countries include the country code."),
    Email("email", "Email address", "hello@example.com", "mail", "Email address", "Opens the visitor's mail app."),
    Sms("sms", "Text message (SMS)", "0750 123 4567", "chat", "Mobile number", "Opens a new text message."),
    Telegram("telegram", "Telegram", "yourhandle", "telegram", "Telegram username", "With or without the leading @."),
    Maps("maps", "Map location", "Business name, street, city", "location", "Address or place", "Paste a Google Maps link, or write the place and we search for it."),
    ;

    /** The address that the server makes from [value], or nothing when it cannot be opened. */
    public fun address(value: String): String {
        val words = value.trim()
        if (words.isEmpty()) return ""
        val numbers = latinDigits(words)
        val digits = numbers.filter { it in '0'..'9' }
        val call = (if (numbers.filter { it in '0'..'9' || it == '+' }.startsWith("+")) "+" else "") + digits
        return when (this) {
            Phone -> if (digits.length >= 4) "tel:$call" else ""
            Sms -> if (digits.length >= 4) "sms:$call" else ""
            WhatsApp -> digits.removePrefix("00").replace(Regex("^(?:964)?0?(7[3-9]\\d{8})$"), "964$1").let { if (it.length >= 8) "https://wa.me/$it" else "" }
            Email -> words.replace(Regex("^mailto:", RegexOption.IGNORE_CASE), "").let { if (Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}").matches(it)) "mailto:$it" else "" }
            Telegram -> words.replace(Regex("^(https?://)?(t\\.me|telegram\\.me)/", RegexOption.IGNORE_CASE), "").removePrefix("@").trimEnd('/').let { if (Regex("[A-Za-z0-9_]{4,32}").matches(it)) "https://t.me/$it" else "" }
            Maps -> if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(words)) safe(words) else if (words.length >= 2) "https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(words, "UTF-8").replace("+", "%20") else ""
            Web -> safe(if (Regex("^[a-z0-9-]+(\\.[a-z0-9-]+)+([/?#]|$)", RegexOption.IGNORE_CASE).containsMatchIn(words)) "https://$words" else words)
        }
    }

    /** What a tap does, in words. */
    public fun says(value: String): String {
        val address = address(value)
        if (address.isEmpty()) return hint
        return when (this) {
            Phone -> "Taps open the dialler with ${address.removePrefix("tel:")}"
            WhatsApp -> "Taps open a WhatsApp chat with +${address.substringAfterLast('/')}"
            Sms -> "Taps open a new text message to ${address.removePrefix("sms:")}"
            Email -> "Taps open a mail draft to ${address.removePrefix("mailto:")}"
            Telegram -> "Taps open a Telegram chat with @${address.substringAfterLast('/')}"
            Maps -> if (Regex("^https?:", RegexOption.IGNORE_CASE).containsMatchIn(value.trim())) "Taps open this map: $address" else "Taps open Google Maps searching “${value.trim()}”"
            Web -> address
        }
    }

    public companion object {
        public fun of(id: String?): LinkKind = entries.firstOrNull { it.id == id } ?: Web
        /** Arabic and Kurdish digits as 0-9. */
        public fun latinDigits(words: String): String = words.map { if (it in '٠'..'٩') '0' + (it - '٠') else if (it in '۰'..'۹') '0' + (it - '۰') else it }.joinToString("")

        private fun safe(words: String): String {
            if (words.startsWith("/") && !words.startsWith("//")) return words
            val scheme = words.substringBefore(':', "").lowercase()
            if (scheme !in setOf("http", "https", "mailto", "tel")) return ""
            return if (scheme.startsWith("http") && Regex("^https?://[^\\s/]+", RegexOption.IGNORE_CASE).find(words) == null) "" else words.replace(" ", "%20")
        }

        private val hosts = listOf(
            "(^|\\.)instagram\\.com$" to ("instagram" to "Instagram"), "(^|\\.)tiktok\\.com$" to ("tiktok" to "TikTok"), "(^|\\.)(facebook\\.com|fb\\.com|fb\\.me)$" to ("facebook" to "Facebook"),
            "(^|\\.)(wa\\.me|whatsapp\\.com)$" to ("whatsapp" to "WhatsApp"), "(^|\\.)(t\\.me|telegram\\.me)$" to ("telegram" to "Telegram"), "(^|\\.)(x\\.com|twitter\\.com)$" to ("x" to "X"),
            "(^|\\.)(youtube\\.com|youtu\\.be)$" to ("youtube" to "YouTube"), "(^|\\.)spotify\\.com$" to ("spotify" to "Spotify"), "(^|\\.)linkedin\\.com$" to ("linkedin" to "LinkedIn"),
            "(^|\\.)snapchat\\.com$" to ("snapchat" to "Snapchat"), "(^|\\.)threads\\.(net|com)$" to ("threads" to "Threads"), "(^|\\.)pinterest\\.com$" to ("pinterest" to "Pinterest"),
            "(^|\\.)(m\\.me|messenger\\.com)$" to ("messenger" to "Messenger"), "^(maps\\.app\\.goo\\.gl|maps\\.google\\.[a-z.]+)$" to ("location" to "Location"), "^drive\\.google\\.com$" to ("folder" to "Google Drive"),
        ).map { (pattern, known) -> Regex(pattern) to known }

        /** The icon and the name that fit a web address. */
        public fun guess(address: String): Pair<String, String>? {
            val host = runCatching { URI(address).host }.getOrNull()?.lowercase() ?: return null
            return hosts.firstOrNull { it.first.containsMatchIn(host) }?.second
        }
    }
}

/** One link of a page. [whole] is what the server sent, so nothing that a newer server knows gets lost. */
public class BioLink(public val whole: JsonObject) {
    public val id: String get() = whole.word("id")
    public val title: String get() = whole.word("title")
    public val subtitle: String get() = whole.word("subtitle")
    public val kind: LinkKind get() = LinkKind.of(whole.word("kind"))
    public val value: String get() = whole.word("value")
    public val icon: String get() = whole.word("icon")
    public val isShown: Boolean get() = (whole["enabled"] as? JsonPrimitive)?.booleanOrNull != false
    /** A small round icon under the name instead of a button in the list. */
    public val isSmall: Boolean get() = whole.word("place") == "icon"
    public val address: String get() = kind.address(value)
    /** Do visitors see it? */
    public val isLive: Boolean get() = isShown && address.isNotEmpty()

    private fun with(vararg changes: Pair<String, JsonElement>) = BioLink(JsonObject(whole + changes))
    public fun titled(words: String): BioLink = with("title" to JsonPrimitive(words.take(120)))
    public fun described(words: String): BioLink = with("subtitle" to JsonPrimitive(words.take(200)))
    public fun drawn(icon: String): BioLink = with("icon" to JsonPrimitive(icon))
    public fun shown(isShown: Boolean): BioLink = with("enabled" to JsonPrimitive(isShown))
    public fun small(isSmall: Boolean): BioLink = with("place" to JsonPrimitive(if (isSmall) "icon" else "button"))

    /** Another kind. What was typed no longer fits; an icon that somebody chose stays. */
    public fun of(new: LinkKind): BioLink = with("kind" to JsonPrimitive(new.id), "value" to JsonPrimitive(""), "url" to JsonPrimitive(""), "icon" to JsonPrimitive(if (icon == kind.icon) new.icon else icon))

    /** A pasted address picks its own icon and name, unless somebody already chose them. */
    public fun leading(to: String): BioLink {
        val new = kind.address(to)
        val before = if (kind == LinkKind.Web) LinkKind.guess(address) else null
        val after = if (kind == LinkKind.Web) LinkKind.guess(new) else null
        val changes = mutableListOf<Pair<String, JsonElement>>("value" to JsonPrimitive(to.take(2048)), "url" to JsonPrimitive(new))
        if (after != null && (icon == LinkKind.Web.icon || icon == before?.first)) changes += "icon" to JsonPrimitive(after.first)
        if (after != null && (title.isEmpty() || title == NEW || title == before?.second)) changes += "title" to JsonPrimitive(after.second)
        return with(*changes.toTypedArray())
    }

    override fun equals(other: Any?): Boolean = other is BioLink && other.whole == whole
    override fun hashCode(): Int = whole.hashCode()

    public companion object {
        public const val NEW: String = "New link"
        public const val MOST: Int = 60
        public val icons: List<String> = ("location instagram tiktok facebook whatsapp telegram x youtube spotify github linkedin discord snapchat threads pinterest reddit apple google website mail phone link star heart " +
            "cart calendar music video download chat menu coffee food sticker gift camera image clock ticket delivery store book briefcase messenger folder home").split(' ')
        public fun new(title: String = NEW, kind: LinkKind = LinkKind.Web): BioLink = BioLink(buildJsonObject {
            put("id", JsonPrimitive(UUID.randomUUID().toString())); put("title", JsonPrimitive(title)); put("kind", JsonPrimitive(kind.id)); put("value", JsonPrimitive("")); put("url", JsonPrimitive(""))
            put("icon", JsonPrimitive(kind.icon)); put("enabled", JsonPrimitive(true)); put("place", JsonPrimitive("button"))
        })
    }
}

/** When a place is open. It closes on the next day when [close] is not after [open]; the same time twice is the whole day. */
@Serializable
public data class OpenTime(val open: String, val close: String) {
    internal val start: Int get() = LocalTime.parse(open).let { it.hour * 60 + it.minute }
    internal val length: Int get() = (LocalTime.parse(close).let { it.hour * 60 + it.minute } - start).let { if (it > 0) it else it + DAY }
    public fun words(allDay: String): String = if (open == close) allDay else "$open – $close"

    public companion object { internal const val DAY = 1440; public val usual: OpenTime = OpenTime("09:00", "23:00") }
}

/** Days with other hours, such as Eid. Without hours the place is closed. */
@Serializable
public data class SpecialDay(val from: String, val to: String, val name: String = "", val hours: OpenTime? = null)

/** The words of the public page in its own language. */
private class OpenWords(val open: String, val until: (String) -> String, val closed: String, val opens: (String) -> String, val tomorrow: String, val allDay: String, val days: List<String>)
private val openWords = mapOf(
    "en" to OpenWords("Open now", { "until $it" }, "Closed", { "opens $it" }, "tomorrow", "24 hours", listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")),
    "ckb" to OpenWords("ئێستا کراوەیە", { "تا $it" }, "داخراوە", { "$it دەکرێتەوە" }, "سبەی", "24 کاتژمێر", listOf("یەکشەممە", "دووشەممە", "سێشەممە", "چوارشەممە", "پێنجشەممە", "هەینی", "شەممە")),
    "ar" to OpenWords("مفتوح الآن", { "حتى $it" }, "مغلق", { "يفتح $it" }, "غداً", "24 ساعة", listOf("الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت")),
)

/** The hours of seven days, Sunday first, and the special days. All in Iraq time. */
public class OpenHours(public val week: List<OpenTime?>, public val special: List<SpecialDay>, private val language: String = "en") {
    private val say = openWords[language] ?: openWords.getValue("en")
    private class Day(val date: LocalDate, val name: String, val hours: OpenTime?)
    private fun day(date: LocalDate): Day {
        val own = special.firstOrNull { it.from <= date.toString() && date.toString() <= it.to }
        return Day(date, own?.name?.trim().orEmpty(), if (own != null) own.hours else week[date.dayOfWeek.value % 7])
    }

    /** "Open now · until 23:00", or null when no day has hours. */
    public fun now(at: Instant): Pair<Boolean, String>? {
        if (week.all { it == null }) return null
        val here = at.atZone(WorkspaceZone)
        val today = here.toLocalDate()
        val minute = here.hour * 60 + here.minute
        // Yesterday counts too: its evening may go past midnight. Far enough ahead for a long holiday.
        class Span(val offset: Long, val day: Day, val start: Int, val end: Int)
        val spans = (-1L..60L).mapNotNull { offset -> day(today.plusDays(offset)).let { day -> day.hours?.let { Span(offset, day, (offset * OpenTime.DAY).toInt() + it.start, (offset * OpenTime.DAY).toInt() + it.start + it.length) } } }
        val current = spans.filter { minute in it.start until it.end }
        if (current.isNotEmpty()) {
            var end = current.maxOf { it.end }
            for (span in spans) if (span.start <= end && span.end > end) end = span.end
            if (end - minute >= OpenTime.DAY) return true to say.open
            return true to "${say.open} · ${say.until("%02d:%02d".format(java.util.Locale.ENGLISH, end % OpenTime.DAY / 60, end % 60))}"
        }
        val first = day(today)
        val closed = listOf(say.closed, if (first.hours == null) first.name else "").filter { it.isNotEmpty() }.joinToString(" · ")
        val next = spans.firstOrNull { it.start > minute } ?: return false to closed
        val name = when {
            next.offset == 0L -> ""
            next.offset == 1L -> say.tomorrow
            next.offset <= 7 -> say.days[next.day.date.dayOfWeek.value % 7]
            else -> "${next.day.date.dayOfMonth}/${next.day.date.monthValue}"
        }
        return false to "$closed · ${say.opens(listOf(name, next.day.hours!!.open).filter { it.isNotEmpty() }.joinToString(" "))}"
    }

    public class Line(public val day: String, public val name: String, public val time: String)
    /** The next seven days, today first. */
    public fun nextWeek(at: Instant): List<Line> = List(7) { offset ->
        val day = day(at.atZone(WorkspaceZone).toLocalDate().plusDays(offset.toLong()))
        Line(say.days[day.date.dayOfWeek.value % 7], day.name, day.hours?.words(say.allDay) ?: say.closed)
    }
}

/** The style of one text of a page. A zero keeps the page's own size. */
public data class BioText(val font: String = "", val size: Double = 0.0, val weight: Double = 0.0, val spacing: Double = 0.0, val height: Double = 0.0, val isUpper: Boolean = false)

/** A font that was added to a page. */
@Serializable
public data class BioFont(val id: String, val family: String, val src: String = "", val format: String = "woff2", val weight: String = "400", val style: String = "normal") {
    public val isReady: Boolean get() = Regex("^/uploads/fonts/[a-zA-Z0-9._-]+$").matches(src) || src.startsWith("https://")
}

/**
 * A whole bio page. It is saved in one piece, so it stays as the server sent it and every change replaces only its
 * own field. [merge] puts the changes of this phone into what somebody else saved in the meantime.
 */
public class BioPage(public val whole: JsonObject) {
    private fun part(name: String) = whole[name] as? JsonObject ?: EmptyObject
    public val title: String get() = whole.word("title")
    public val description: String get() = whole.word("description")
    public val avatar: String get() = whole.word("avatar")
    public val language: String get() = whole.word("language").ifEmpty { "en" }
    public val isRightToLeft: Boolean get() = language != "en"
    public val clientId: String? get() = whole.word("clientId").ifEmpty { null }
    public val address: BioAddress? get() = (whole["address"] as? JsonObject)?.let { runCatching { WorkspaceJson.decodeFromJsonElement(BioAddress.serializer(), it) }.getOrNull() }
    public val links: List<BioLink> get() = (whole["links"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map(::BioLink)
    public val hours: List<OpenTime?>? get() = (whole["hours"] as? JsonArray)?.takeIf { it.size == 7 }?.map(::time)
    public val specialDays: List<SpecialDay> get() = (whole["specialDays"] as? JsonArray).orEmpty().mapNotNull { runCatching { WorkspaceJson.decodeFromJsonElement(SpecialDay.serializer(), it) }.getOrNull() }
    public val open: OpenHours? get() = hours?.let { OpenHours(it, specialDays, language) }

    public fun copy(field: String): String = part("copy").word(field)
    public fun shows(field: String): Boolean = (part("visibility")[field] as? JsonPrimitive)?.booleanOrNull ?: (field != "monthlySummary")
    public fun seo(field: String): String = part("seo").word(field)
    public fun color(name: String): String = part("theme").word(name)
    public fun look(name: String): String = part("theme").word(name)
    public fun size(name: String): Int = (part("theme")[name] as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: 0
    public fun has(name: String): Boolean = (part("theme")[name] as? JsonPrimitive)?.booleanOrNull != false
    public val fonts: List<BioFont> get() = (part("theme")["customFonts"] as? JsonArray).orEmpty().mapNotNull { runCatching { WorkspaceJson.decodeFromJsonElement(BioFont.serializer(), it) }.getOrNull() }
    public fun text(element: String): BioText {
        val raw = (part("theme")["typography"] as? JsonObject)?.get(element) as? JsonObject ?: return BioText()
        fun number(name: String) = (raw[name] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        return BioText(raw.word("font"), number("size"), number("weight"), number("letterSpacing"), number("lineHeight"), (raw["uppercase"] as? JsonPrimitive)?.booleanOrNull == true)
    }

    public fun with(field: String, value: JsonElement?): BioPage = BioPage(JsonObject(if (value == null) whole - field else whole + (field to value)))
    public fun with(field: String, words: String): BioPage = with(field, JsonPrimitive(words))
    private fun inside(part: String, changes: Map<String, JsonElement>) = with(part, JsonObject(part(part) + changes))
    public fun saying(field: String, words: String): BioPage = inside("copy", mapOf(field to JsonPrimitive(words)))
    public fun showing(field: String, isShown: Boolean): BioPage = inside("visibility", mapOf(field to JsonPrimitive(isShown)))
    public fun searched(field: String, words: String): BioPage = inside("seo", mapOf(field to JsonPrimitive(words)))
    public fun looking(vararg changes: Pair<String, Any>): BioPage = looking(changes.toMap())
    public fun looking(changes: Map<String, Any>): BioPage = inside("theme", changes.mapValues { (_, value) -> element(value) })
    /** A new photo fills its circle; a logo without background keeps some room. */
    public fun pictured(address: String): BioPage = with("avatar", address).looking("avatarFit" to if (Regex("\\.(png|svg)(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(address)) "contain" else "cover")
    public fun linked(links: List<BioLink>): BioPage = with("links", JsonArray(links.map { it.whole }))
    public fun opening(hours: List<OpenTime?>?): BioPage = with("hours", hours?.let { days -> JsonArray(days.map { if (it == null) JsonNull else encoded(OpenTime.serializer(), it) }) })
    public fun special(days: List<SpecialDay>): BioPage = with("specialDays", if (days.isEmpty()) null else JsonArray(days.map { encoded(SpecialDay.serializer(), it) }))
    public fun texted(element: String, text: BioText): BioPage {
        val all = part("theme")["typography"] as? JsonObject ?: EmptyObject
        val old = all[element] as? JsonObject ?: EmptyObject
        return looking("typography" to JsonObject(all + (element to JsonObject(old + mapOf("font" to JsonPrimitive(text.font), "size" to JsonPrimitive(text.size), "weight" to JsonPrimitive(text.weight), "letterSpacing" to JsonPrimitive(text.spacing), "lineHeight" to JsonPrimitive(text.height), "uppercase" to JsonPrimitive(text.isUpper))))))
    }
    /** Every text in one font, as a page style asks. */
    public fun inFont(font: String): BioPage = BioLooks.texts.fold(this) { page, (key, _) -> page.texted(key, page.text(key).copy(font = font)) }
    public fun withFonts(fonts: List<BioFont>): BioPage {
        val gone = this.fonts.map { it.family }.toSet() - fonts.map { it.family }.toSet()
        // A text whose font is gone gets the page's ordinary one.
        val page = BioLooks.texts.fold(this) { page, (key, _) -> page.text(key).let { if (it.font in gone) page.texted(key, it.copy(font = "sans")) else page } }
        return page.looking("customFonts" to JsonArray(fonts.map { encoded(BioFont.serializer(), it) }))
    }

    /** What stands in the way of saving, in words. The server cuts what is too long and puts "Your Name" for no name. */
    public fun problem(): String? = if (title.isBlank()) "Write a name for the page." else null

    override fun equals(other: Any?): Boolean = other is BioPage && other.whole == whole
    override fun hashCode(): Int = whole.hashCode()

    public companion object {
        private fun time(raw: JsonElement): OpenTime? = (raw as? JsonObject)?.let { runCatching { WorkspaceJson.decodeFromJsonElement(OpenTime.serializer(), it).also { time -> time.start; time.length } }.getOrNull() }
        private fun element(value: Any): JsonElement = when (value) { is JsonElement -> value; is Boolean -> JsonPrimitive(value); is Number -> JsonPrimitive(value); else -> JsonPrimitive(value.toString()) }

        /** The [newest] page with everything that changed between [base] and [mine]. */
        public fun merge(base: BioPage, mine: BioPage, newest: BioPage): BioPage = BioPage(merge(base.whole, mine.whole, newest.whole) as JsonObject)

        private fun merge(base: JsonElement?, mine: JsonElement?, newest: JsonElement?): JsonElement? {
            if (mine == base || mine == newest) return newest
            if (newest == base) return mine
            if (base is JsonObject && mine is JsonObject && newest is JsonObject) return JsonObject(buildMap {
                for (name in newest.keys + mine.keys) merge(base[name], mine[name], newest[name])?.let { put(name, it) }
            })
            if (base is JsonArray && mine is JsonArray && newest is JsonArray) {
                val (old, own, other) = listOf(base, mine, newest).map { list -> byId(list) }
                if (old != null && own != null && other != null) return mergeLists(old, own, other)
            }
            return mine
        }

        private fun byId(list: JsonArray): Map<String, JsonElement>? =
            list.associateBy { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull ?: return null }.takeIf { it.size == list.size }

        private fun mergeLists(base: Map<String, JsonElement>, mine: Map<String, JsonElement>, newest: Map<String, JsonElement>): JsonArray {
            val kept = base.keys.filter { it in mine }
            val isMoved = mine.keys.filter { it in base } != kept
            val order = if (isMoved) mine.keys + newest.keys else newest.keys + mine.keys
            return JsonArray(order.mapNotNull { id ->
                when {
                    id in base && id !in mine -> null
                    // Somebody else deleted it. It comes back only if this phone changed it.
                    id in base && id !in newest -> mine[id].takeIf { it != base[id] }
                    else -> merge(base[id], mine[id], newest[id])
                }
            })
        }
    }
}

/** Colours of a page made from two brand colours. Text goes darker or lighter until it can be read. */
public object BioColors {
    private fun parts(hex: String) = listOf(1, 3, 5).map { hex.substring(it, it + 2).toInt(16) }
    public fun isHex(words: String): Boolean = Regex("#[0-9a-fA-F]{6}").matches(words)
    /** [amount] of [b] in [a]. */
    public fun mix(a: String, b: String, amount: Double): String { val to = parts(b); return "#" + parts(a).mapIndexed { place, part -> "%02x".format(java.util.Locale.ENGLISH, (part + (to[place] - part) * amount).roundToInt()) }.joinToString("") }
    private fun luminance(hex: String): Double { val (r, g, b) = parts(hex).map { val v = it / 255.0; if (v <= .04045) v / 12.92 else ((v + .055) / 1.055).pow(2.4) }; return .2126 * r + .7152 * g + .0722 * b }
    public fun contrast(a: String, b: String): Double { val x = luminance(a); val y = luminance(b); return (max(x, y) + .05) / (min(x, y) + .05) }
    public fun readable(color: String, on: String, wanted: Double): String {
        val toward = if (luminance(on) > .35) "#000000" else "#ffffff"
        return (0..20).firstNotNullOfOrNull { step -> mix(color, toward, step / 20.0).takeIf { contrast(it, on) >= wanted } } ?: toward
    }

    private fun build(page: String, panel: String, button: String, text: String, accent: String): Map<String, String> {
        val soft = mix(panel, accent, .12)
        return mapOf("page" to page, "panel" to panel, "button" to button, "text" to text, "accent" to accent, "muted" to readable(mix(text, panel, .32), panel, 4.5), "line" to mix(panel, text, .14),
            "iconText" to readable(accent, soft, 3.0), "iconBg" to soft, "accentSoft" to soft, "avatarBg" to soft, "cardBorder" to panel, "glow1" to panel, "glow2" to soft, "browserTheme" to panel, "topButton" to button, "topButtonText" to text)
    }

    /** A light and a dark theme. Colours that nobody chose for this client give none. */
    public fun themes(colors: BrandColors?): List<BioTheme> {
        val main = colors?.main?.lowercase()?.takeIf(::isHex) ?: return emptyList()
        val second = colors.accent?.lowercase()?.takeIf { isHex(it) && it != "#ffd22e" }
        if (main == "#0f3f35" && second == null) return emptyList()
        val other = second.takeIf { it != main }
        val pale = other?.takeIf { luminance(it) > .6 }
        val deep = if (luminance(main) < .75) main else other?.takeIf { luminance(it) < .75 } ?: "#1b1b1b"
        val panel = if (pale != null) mix(pale, "#ffffff", .35) else mix(deep, "#ffffff", .93)
        val light = build(mix(deep, "#ffffff", .62), panel, mix(panel, "#ffffff", .75), readable(deep, panel, 7.0), readable(deep, panel, 3.0))
        val card = if (luminance(deep) < .12) deep else mix(deep, "#000000", .55)
        val text = readable(pale ?: "#ffffff", card, 7.0)
        val dark = build(mix(card, "#000000", .45), card, mix(card, "#ffffff", .12), text, readable(other?.takeIf { luminance(it) > .15 } ?: text, card, 4.5))
        return listOf(BioTheme("Brand light", light), BioTheme("Brand dark", dark))
    }
}

public class BioTheme(public val label: String, public val colors: Map<String, String>)
public class BioStyle(public val id: String, public val label: String, public val words: String, public val font: String, public val theme: Map<String, Any>, public val shows: Map<String, Boolean>)

/** The choices of the page editor, the same as on the website. */
public object BioLooks {
    public val texts: List<Pair<String, String>> = listOf("title" to "Profile title", "bio" to "Bio paragraph", "linkTitle" to "Link title", "linkSubtitle" to "Link description", "brand" to "Brand name", "brandTag" to "Brand tagline",
        "kicker" to "Welcome label", "sectionTitle" to "Section heading", "linkCount" to "Link counter", "footer" to "Footer text", "footerBrand" to "Footer brand", "emptyLinks" to "Empty links message")
    public val builtInFonts: List<Pair<String, String>> = listOf("sans" to "DM Sans", "albert" to "Albert Sans", "serif" to "Playfair Display")

    private fun palette(page: String, panel: String, button: String, text: String, muted: String, accent: String, soft: String, line: String, top: String = button) = mapOf(
        "page" to page, "panel" to panel, "button" to button, "text" to text, "muted" to muted, "accent" to accent, "line" to line, "iconText" to text, "iconBg" to soft, "accentSoft" to soft, "avatarBg" to soft,
        "cardBorder" to panel, "glow1" to panel, "glow2" to soft, "browserTheme" to panel, "topButton" to top, "topButtonText" to text)
    public val themes: List<BioTheme> = listOf(
        BioTheme("Soft cream", palette("#b4aaa4", "#fff1e9", "#fffaf8", "#4f3321", "#7a5f4e", "#4f3321", "#fbe3d6", "#f0dccf", "#ffffff") + ("topButtonText" to "#000000")),
        BioTheme("Viola olive", palette("#ecebe7", "#fafaf7", "#ffffff", "#22231f", "#62645c", "#526044", "#eff0e8", "#dedfd5") + mapOf("iconText" to "#3f4c33", "accentSoft" to "#e5e9dc", "glow1" to "#e0e4d4", "glow2" to "#d3d5ca", "browserTheme" to "#526044")),
        BioTheme("Clean white", palette("#e4e4e2", "#ffffff", "#f4f4f2", "#161616", "#666666", "#161616", "#ececea", "#e4e4e2")),
        BioTheme("Night", palette("#050505", "#141414", "#232323", "#f6f1e4", "#a8a49a", "#f4e8be", "#2f2e2a", "#333333")),
        BioTheme("Coffee", palette("#1f1510", "#3b271c", "#4d3527", "#fbeee0", "#cdb39e", "#e9b887", "#5d4231", "#64483a")),
        BioTheme("Rose", palette("#d9b8bb", "#fff0f1", "#ffffff", "#6b2737", "#96606b", "#a83f57", "#fbdde1", "#f3d3d8")),
        BioTheme("Sky", palette("#a9bccb", "#eef6fc", "#ffffff", "#17364f", "#577389", "#1f6aa5", "#d9eaf7", "#d3e3ef")),
        BioTheme("Forest", palette("#12211a", "#1d3529", "#294838", "#f0f5e9", "#aec2b2", "#c8dc9c", "#355a47", "#3b5f4d")),
        BioTheme("Festive red", palette("#8e0b10", "#fdeeee", "#ffffff", "#8a070b", "#a94a4d", "#b00b10", "#fde8e8", "#f3cccc")),
    )
    public val cleanWhite: BioTheme = themes[2]

    private val plain = mapOf("brand" to true, "brandTag" to false, "shareButton" to true, "avatar" to true, "title" to true, "kicker" to false, "linksHeading" to false, "linkCount" to false, "footer" to false)
    public val styles: List<BioStyle> = listOf(
        BioStyle("modern", "Modern", "Photo, name and big round buttons with centred text.", "albert", mapOf("cardStyle" to "sheet", "glow" to false, "deco" to false, "brandStyle" to "viola", "radius" to 24, "width" to 580, "shadow" to 42, "linkLayout" to "center", "linkAction" to "menu", "linkHeight" to 64, "linkGap" to 14, "linkRadius" to 32, "linkBorder" to false, "iconSize" to 48, "iconTile" to false, "avatarSize" to 96, "avatarRing" to false, "avatarShape" to "circle"), plain),
        BioStyle("classic", "Classic card", "A floating card with icon tiles, headings and arrows.", "sans", mapOf("cardStyle" to "floating", "glow" to true, "deco" to true, "brandStyle" to "name", "radius" to 28, "width" to 480, "shadow" to 12, "linkLayout" to "classic", "linkAction" to "arrow", "linkHeight" to 70, "linkGap" to 10, "linkRadius" to 18, "linkBorder" to true, "iconSize" to 44, "iconTile" to true, "avatarSize" to 112, "avatarRing" to true, "avatarShape" to "circle"), plain.mapValues { true }),
        BioStyle("tiles", "Tiles", "Two links side by side, icon on top.", "albert", mapOf("cardStyle" to "sheet", "glow" to false, "deco" to false, "brandStyle" to "logo", "radius" to 24, "width" to 580, "shadow" to 42, "linkLayout" to "grid", "linkAction" to "none", "linkHeight" to 96, "linkGap" to 14, "linkRadius" to 24, "linkBorder" to false, "iconSize" to 52, "iconTile" to false, "avatarSize" to 96, "avatarRing" to false, "avatarShape" to "circle"), plain + ("brand" to false)),
    )

    public class Tint(public val key: String, public val label: String, public val words: String, public val first: String)
    /** Every colour of a page in groups, with what a new page starts with. */
    public val colors: List<Pair<String, List<Tint>>> = listOf(
        "Surfaces" to listOf(Tint("page", "Page background", "Everything around your profile card.", "#e6dbce"), Tint("panel", "Profile surface", "The card that holds your details.", "#faf6f0"), Tint("button", "Link card", "The surface behind each link row.", "#fffdf9")),
        "Text & icons" to listOf(Tint("text", "Main text", "Your name and link titles.", "#302820"), Tint("muted", "Secondary text", "Descriptions, counters, and footer.", "#83796f"), Tint("accent", "Accent", "Highlights and the status dot.", "#8d5b3d"), Tint("iconText", "Icon colour", "The glyph inside each link icon tile.", "#8d5b3d")),
        "Details" to listOf(Tint("line", "Border colour", "Dividers, link outlines, and the avatar ring.", "#e9dfd4"), Tint("iconBg", "Icon tile", "The rounded square behind each link icon.", "#f2e9df"), Tint("accentSoft", "Soft accent", "Chip fills, such as the arrow button.", "#f4ece3"), Tint("avatarBg", "Avatar backdrop", "The circle behind your photo.", "#f1e5d8"), Tint("topButton", "Top buttons", "The logo and share buttons in the corners.", "#fffdf9"), Tint("topButtonText", "Top button icons", "The share icon inside its button.", "#302820"), Tint("cardBorder", "Card outline", "The hairline around the profile card.", "#ffffff")),
        "Background glow" to listOf(Tint("glow1", "Glow, top left", "First light spot behind the card.", "#f5ede3"), Tint("glow2", "Glow, bottom right", "Second light spot behind the card.", "#d5c2af")),
    )
    public const val TAB_COLOR: String = "#8d5b3d"
}

/** Phone numbers inside the bottom line of a page can be tapped. This gives the parts, each with its number or null. */
public fun phoneParts(text: String): List<Pair<String, String?>> {
    val found = Regex("\\+?[\\d٠-٩۰-۹][\\d٠-٩۰-۹ ()-]{8,}[\\d٠-٩۰-۹]").findAll(text).filter { match -> LinkKind.latinDigits(match.value).count { it in '0'..'9' } in 10..15 }
    var end = 0
    return buildList {
        for (match in found) {
            if (match.range.first > end) add(text.substring(end, match.range.first) to null)
            add(match.value to (if (match.value.startsWith("+")) "+" else "") + LinkKind.latinDigits(match.value).filter { it in '0'..'9' })
            end = match.range.last + 1
        }
        if (end < text.length) add(text.substring(end) to null)
    }
}
