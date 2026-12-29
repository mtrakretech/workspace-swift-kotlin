package com.violakrd.workspace.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.buffer
import okio.source
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

internal const val STORY_PART: Long = 6L * 1024 * 1024

/** A piece of a file, read from the disk while it is sent. */
internal class FilePart(private val file: File, private val offset: Long, private val length: Long) : RequestBody() {
    override fun contentType(): MediaType = "application/octet-stream".toMediaType()
    override fun contentLength(): Long = length
    override fun writeTo(sink: BufferedSink) {
        java.io.FileInputStream(file).use { input ->
            input.channel.position(offset)
            input.source().buffer().use { sink.write(it, length) }
        }
    }
}

/** A story as it leaves the phone. */
public data class NewStory(
    val kind: StoryKind,
    val caption: String = "",
    val words: StoryWords = StoryWords(),
    val extras: StoryExtras = StoryExtras(),
    val sound: Sound? = null,
    val crop: StoryCrop? = null,
    val hours: Int = 24,
    val audience: Audience = Audience(),
) {
    public data class Audience(val team: Boolean = false, val clients: Boolean = false) {
        val isNobody: Boolean get() = !team && !clients
    }

    /** [seconds] is only sent when a shorter part than the film was chosen. */
    public data class Sound(val track: Int, val seconds: Double? = null, val start: Double = 0.0, val volume: Int = 100, val original: Int = 0)

    internal fun body(upload: String?): JsonObject = buildJsonObject {
        val text = caption.trim()
        put("kind", kind.name.lowercase())
        if (upload != null) put("upload", upload)
        if (crop != null && kind == StoryKind.Video) putJsonObject("crop") { put("x", crop.x); put("y", crop.y); put("w", crop.w); put("h", crop.h) }
        put("caption", text)
        if (kind == StoryKind.Text || text.isNotEmpty()) put("background", words.pack())
        extras.body()?.let { put("extras", it) }
        if (sound != null) putJsonObject("sound") {
            put("track", sound.track); if (sound.seconds != null) put("seconds", sound.seconds)
            put("start", sound.start); put("volume", sound.volume); put("original", sound.original)
        }
        put("hours", hours)
        putJsonObject("audience") {
            put("team", audience.team); put("clients", audience.clients); put("roles", JsonArray(emptyList())); put("users", JsonArray(emptyList()))
        }
    }

    public companion object {
        /** Who sees a story and for how long comes from the Stories settings, as on the website. */
        public fun audience(can: StoryFeed.Can): Audience = Audience("team" in can.share && "team" in can.shareDefault, "clients" in can.share && "clients" in can.shareDefault)
        public fun hours(can: StoryFeed.Can): Int = if (24 in can.hours) 24 else can.hours.firstOrNull() ?: 24
    }
}

private fun StoryExtras.body(): JsonObject? {
    if (stickers.isEmpty() && lines.isEmpty() && tags.isEmpty()) return null
    fun short(value: Float) = JsonPrimitive((value * 10).roundToInt() / 10.0)
    return buildJsonObject {
        if (stickers.isNotEmpty()) put("stickers", JsonArray(stickers.map { one ->
            buildJsonObject {
                put("type", one.type); put("text", one.text)
                put("x", short(one.x)); put("y", short(one.y)); put("size", short(one.size)); put("turn", short(((one.turn % 360) + 360) % 360))
                if (one.type == "badge") put("look", one.look)
                one.move?.let { put("move", it) }
                if (one.type == "poll") put("options", JsonArray(one.options.map(::JsonPrimitive)))
                one.temp?.let { put("temp", it) }; one.icon?.let { put("icon", it) }; one.until?.let { put("until", it) }; one.url?.let { put("url", it) }
                one.lat?.let { put("lat", it) }; one.lng?.let { put("lng", it) }; one.user?.let { put("user", it) }
            }
        }))
        // The server takes whole numbers only.
        if (lines.isNotEmpty()) put("lines", JsonArray(lines.map { line -> buildJsonObject { put("color", line.color); put("width", short(line.width)); put("points", JsonArray(line.points.map { JsonPrimitive(it.roundToInt()) })) } }))
        if (tags.isNotEmpty()) put("tags", JsonArray(tags.map { tag -> buildJsonObject { put("user", tag.user); put("text", tag.text) } }))
    }
}

/** Counts of the website's story editor. A story made here must look the same there. */
public object StoryLimits {
    public const val STICKERS: Int = 20
    public const val LINES: Int = 300
    public const val DRAWING: Int = 45_000
    public const val CAPTION: Int = 700
    /** A picture of one's own. The server does not know it, so it is drawn into the photo or the film before that is sent. */
    public const val OWN: String = "own"
    public val moves: List<String> = listOf("beat", "bounce", "spin", "shake", "float", "swing")
    private val sizes = mapOf(
        "emoji" to 16f..200f, "time" to 14f..120f, "mention" to 12f..80f, "poll" to 12f..32f, "question" to 12f..32f, "badge" to 14f..90f,
        "date" to 12f..60f, "weather" to 12f..60f, "countdown" to 12f..32f, "place" to 12f..60f, "link" to 12f..60f, OWN to 40f..400f,
    )
    private val first = mapOf("emoji" to 72f, "time" to 48f, "mention" to 26f, "poll" to 20f, "question" to 20f, "badge" to 36f, "date" to 28f, "weather" to 30f, "countdown" to 20f, "place" to 26f, "link" to 26f, OWN to 140f)
    public fun size(type: String): ClosedFloatingPointRange<Float> = sizes[type] ?: 12f..60f
    public fun firstSize(type: String): Float = first[type] ?: 26f

    /** Whether one more line fits into what the server takes. */
    public fun isFull(lines: List<StoryExtras.Line>): Boolean = lines.size >= LINES || lines.sumOf { 45 + it.points.sumOf { value -> value.roundToInt().toString().length + 1 } } > DRAWING

    /** "violakrd.com" is enough. Only real web addresses pass, the same rule as on the server. */
    public fun webAddress(value: String): String? {
        val text = value.trim().let { if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "https://$it" }
        val url = try { java.net.URI(text) } catch (_: java.net.URISyntaxException) { return null }
        return text.takeIf { url.host?.contains('.') == true && url.userInfo == null && it.length <= 500 }
    }
}

/** Lines drawn with a finger, on a field of 1000 by 1778. */
public object StoryPen {
    /** Leaves out the points that change nothing one can see (Ramer, Douglas and Peucker). */
    public fun thin(points: List<Float>, tolerance: Float = 2f): List<Float> {
        val last = points.size / 2 - 1
        if (last < 2) return points
        val keep = java.util.TreeSet(listOf(0, last))
        val open = ArrayDeque(listOf(0 to last))
        while (open.isNotEmpty()) {
            val (a, b) = open.removeLast()
            val ax = points[a * 2]; val ay = points[a * 2 + 1]
            val dx = points[b * 2] - ax; val dy = points[b * 2 + 1] - ay
            val length = hypot(dx, dy)
            var far = tolerance
            var index = 0
            for (at in a + 1 until b) {
                val px = points[at * 2] - ax; val py = points[at * 2 + 1] - ay
                val distance = if (length > 0) abs(px * dy - py * dx) / length else hypot(px, py)
                if (distance > far) { far = distance; index = at }
            }
            if (index > 0) { keep += index; open += a to index; open += index to b }
        }
        return keep.flatMap { listOf(points[it * 2], points[it * 2 + 1]) }
    }
}

@Serializable public data class StoryMember(val id: Int, val name: String = "", val avatar: String? = null)
@Serializable internal data class StoryMembers(val users: List<StoryMember> = emptyList())
@Serializable public data class StoryPlace(val name: String = "", val about: String = "", val lat: Double = 0.0, val lng: Double = 0.0)
@Serializable internal data class StoryPlaces(val places: List<StoryPlace> = emptyList())
@Serializable internal data class StoryWave(val wave: List<Double> = emptyList())

/** A song for a story: a free one, or one of our own without a page. Its artist is always named. */
@Serializable
public data class StorySong(
    val id: Int, val title: String = "", val artist: String = "", val seconds: Double = 0.0, val image: String? = null, val saved: Boolean = false,
    val cover: Boolean = false, val page: String? = null, val license: String? = null,
)

/** [limited] means the song service has reached its limit, and these come from our own library. */
@Serializable public data class StorySongs(val tracks: List<StorySong> = emptyList(), val limited: Boolean = false)

/** The files of all stories a person may watch, for loading them before the app is opened. */
@Serializable
public data class StoryAhead(val person: Int = 0, val files: List<One> = emptyList()) {
    @Serializable public data class One(val path: String, val type: String = "")
}

/** Names of the team inside the words on a story. */
public object StoryNames {
    private fun pattern(names: List<String>): Regex? = names.filter { it.isNotBlank() }.ifEmpty { null }
        // Longest names first, so "@Ali Hassan" is never read as "@Ali".
        ?.sortedByDescending { it.length }?.joinToString("|") { Regex.escape(it) }?.let { Regex("@(?:$it)(?![\\p{L}\\p{N}])") }

    public fun tags(text: String, people: List<StoryMember>): List<StoryExtras.Tag> {
        val found = pattern(people.map { it.name })?.findAll(text)?.map { it.value.drop(1) }?.toSet().orEmpty()
        return people.filter { it.name in found }.map { StoryExtras.Tag(it.id, it.name) }
    }

    /** Where the names stand in [text]. */
    public fun places(text: String, tags: List<StoryExtras.Tag>): List<IntRange> = pattern(tags.map { it.text })?.findAll(text)?.map { it.range }?.toList().orEmpty()

    /** What is being typed after "@" right before the cursor. */
    public fun query(before: String): String? = Regex("(?:^|\\s)@([^\\s@]*(?: [^\\s@]*)?)$").find(before)?.groupValues?.get(1)

    public fun match(people: List<StoryMember>, words: String): List<StoryMember> {
        val wanted = words.trim().lowercase()
        return people.filter { wanted in it.name.lowercase() }.sortedByDescending { it.name.lowercase().startsWith(wanted) }
    }
}

/** The part of a picture that stays in sight, in shares of the whole. */
public data class StoryCrop(val x: Double, val y: Double, val w: Double, val h: Double)

/** Where a picture lies: how large, and how far from the middle in shares of the screen's width and height. */
public data class StoryView(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    /** [ratio] is the picture's width by its height, [screen] the same of the screen. Nothing may come away from an edge it covers. */
    public fun bound(ratio: Float, screen: Float): StoryView {
        val (w, h) = box(ratio, screen)
        val zoom = zoom.coerceIn(1f, maxOf(5f, 2 / h))
        val sideways = maxOf(0f, w * zoom - 1) / 2; val down = maxOf(0f, h * zoom - 1) / 2
        return StoryView(zoom, x.coerceIn(-sideways, sideways), y.coerceIn(-down, down))
    }

    /** A wide picture that nearly fills the height would be shown filling it elsewhere, so it rests on one side of that range. */
    public fun rest(ratio: Float, screen: Float): StoryView {
        val (_, h) = box(ratio, screen)
        val low = maxOf(1f, screen / .8f / h * .999f); val high = 1 / h
        if (ratio < .8f || zoom <= low || zoom >= high) return bound(ratio, screen)
        val zoom = if (this.zoom - low > high - this.zoom) high else low
        return StoryView(zoom, x * zoom / this.zoom, y * zoom / this.zoom).bound(ratio, screen)
    }

    /** The spot under the fingers stays under them. Both are measured from the middle of the screen, in shares of it. */
    public fun follow(zoom: Float, atX: Float, atY: Float, toX: Float, toY: Float): StoryView =
        StoryView(zoom, toX - (atX - x) * zoom / this.zoom, toY - (atY - y) * zoom / this.zoom)

    public fun crop(ratio: Float, screen: Float): StoryCrop? {
        if (zoom < 1.005f) return null
        val (w, h) = box(ratio, screen)
        fun side(size: Float, move: Float): Pair<Double, Double> {
            val long = size.toDouble() * zoom; val from = .5 - long / 2 + move; val start = maxOf(0.0, from)
            return (start - from) / long to (minOf(1.0, from + long) - start) / long
        }
        val (left, wide) = side(w, x); val (top, high) = side(h, y)
        // What a tall picture already lost at its edges to fill the screen.
        val isFull = fills(ratio, screen)
        val across = if (isFull) minOf(1.0, screen.toDouble() / ratio) else 1.0; val down = if (isFull) minOf(1.0, ratio.toDouble() / screen) else 1.0
        return StoryCrop((1 - across) / 2 + left * across, (1 - down) / 2 + top * down, wide * across, high * down)
    }

    public companion object {
        /** Tall pictures fill the screen, unless the screen is wide itself, as on a tablet. */
        public fun fills(ratio: Float, screen: Float): Boolean = ratio < .8f && screen <= .6f

        /** The picture before zooming. */
        private fun box(ratio: Float, screen: Float): Pair<Float, Float> = if (fills(ratio, screen)) 1f to 1f else if (ratio > screen) 1f to screen / ratio else ratio / screen to 1f
    }
}

/** Several photos as one: how many stand in each row, from top to bottom. */
public fun storyCollage(count: Int): List<Int> = when (count) { 2 -> listOf(1, 1); 3 -> listOf(1, 2); 4 -> listOf(2, 2); 5 -> listOf(2, 1, 2); else -> listOf(2, 2, 2) }

// Settings

/** `GET /workspace/stories/settings`, for super admins. */
@Serializable
public data class StorySettingsPage(
    val general: StoryGeneral = StoryGeneral(), val base: JsonObject = JsonObject(emptyMap()), val rules: List<StoryRule> = emptyList(),
    val roles: List<StoryChoice> = emptyList(), val users: List<StoryChoice> = emptyList(),
) {
    public fun rule(scope: String, id: Int = 0): StoryRule = rules.firstOrNull { it.scope == scope && it.subject == id } ?: StoryRule(scope, id)
    /** Roles that have a rule, the strongest first. */
    val ruledRoles: List<StoryChoice> get() = rules.filter { it.scope == "role" }.mapNotNull { rule -> roles.firstOrNull { it.id == rule.subject } }
    val freeRoles: List<StoryChoice> get() = ruledRoles.map { it.id }.toSet().let { ruled -> roles.filter { it.id !in ruled && it.slug != "super-admin" } }
    val ruledPeople: List<StoryChoice> get() = rules.filter { it.scope == "user" }.mapNotNull { rule -> users.firstOrNull { it.id == rule.subject } }
}

@Serializable public data class StoryChoice(val id: Int, val name: String = "", val slug: String? = null, val avatar: String? = null, val client: Boolean = false)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class StoryGeneral(
    @EncodeDefault val enabled: Boolean = true,
    @EncodeDefault @SerialName("photo_seconds") val photoSeconds: Int = 6,
    @EncodeDefault val hours: List<Int> = listOf(24),
    @EncodeDefault @SerialName("max_hours") val maxHours: Int = 168,
    @EncodeDefault @SerialName("ring_new") val ringNew: List<String> = emptyList(),
    @EncodeDefault @SerialName("ring_clients") val ringClients: List<String> = emptyList(),
    @EncodeDefault val emojis: List<String> = emptyList(),
    @EncodeDefault @SerialName("clients_see_clients") val clientsSeeClients: Boolean = false,
)

/** What one group or person may do. A thing that is not named here follows the next rule that fits. */
@Serializable
public data class StoryRule(val scope: String, @SerialName("subject_id") val subject: Int = 0, @Serializable(with = RulesMap::class) val permissions: Map<String, JsonElement> = emptyMap()) {
    internal fun body(remove: Boolean) = buildJsonObject {
        put("scope", scope); put("subject_id", subject); if (remove) put("remove", true)
        put("permissions", JsonObject(if (remove) emptyMap() else permissions))
    }

    public fun with(key: String, value: JsonElement?): StoryRule = copy(permissions = if (value == null) permissions - key else permissions + (key to value))

    /** In a few words, for its row. */
    public fun summary(base: Map<String, JsonElement> = emptyMap()): String {
        fun yes(key: String) = ((permissions[key] ?: base[key]) as? JsonPrimitive)?.booleanOrNull
        val parts = listOfNotNull(
            yes("watch")?.let { if (it) "Watches" else "Cannot watch" }, yes("post")?.let { if (it) "posts" else "cannot post" },
            "manages others".takeIf { (permissions["manage"] as? JsonPrimitive)?.booleanOrNull == true },
        ).toMutableList()
        val more = permissions.keys.count { it !in setOf("watch", "post", "manage") }
        if (more > 0) parts += "$more ${if (parts.isEmpty()) "" else "more "}${if (more == 1) "setting" else "settings"}"
        return if (parts.isEmpty()) "Nothing set yet." else parts.joinToString(", ") + "."
    }
}

internal object RulesMap : PhpMapSerializer<JsonElement>(JsonElement.serializer())

@Serializable
public data class StoryCheck(
    @Serializable(with = RulesMap::class) val values: Map<String, JsonElement> = emptyMap(),
    @Serializable(with = SourcesMap::class) val sources: Map<String, JsonElement> = emptyMap(),
)
internal object SourcesMap : PhpMapSerializer<JsonElement>(JsonElement.serializer())

/** The names of the permissions, in the order of the settings page. */
public object StoryPermissions {
    public val switches: List<Pair<String, String>> = listOf(
        "watch" to "Can watch", "post" to "Can post", "photo" to "Photos", "video" to "Videos", "text" to "Text stories", "custom_hours" to "Can choose a custom time",
        "react" to "Can react with emoji", "reply" to "Can reply", "seen" to "Sees who watched their stories", "manage" to "Can edit, hide and delete others' stories",
    )
    public val numbers: List<Triple<String, String, IntRange>> = listOf(
        Triple("per_day", "Stories a day", 1..200), Triple("video_seconds", "Longest video (seconds)", 3..300), Triple("video_mb", "Largest video (MB)", 1..500),
    )
    public val shares: List<Pair<String, String>> = listOf("team" to "Team", "clients" to "Clients", "roles" to "Chosen roles", "users" to "Chosen people")
    public val names: Map<String, String> = switches.toMap() + numbers.associate { it.first to it.second } + mapOf(
        "watch_from" to "Whose stories they see", "share" to "Can share with", "share_default" to "Chosen at first", "hours" to "Times they can choose", "ring" to "Ring colour",
    )

    public fun hours(text: String): List<Int> = text.split(Regex("[\\s,]+")).mapNotNull { it.toIntOrNull()?.takeIf { value -> value > 0 } }.distinct()
    public fun hoursLabel(hours: Int): String = if (hours % 24 == 0 && hours > 24) "${hours / 24} days" else "$hours ${if (hours == 1) "hour" else "hours"}"

    /** A value as a person reads it. */
    public fun show(key: String, value: JsonElement?, page: StorySettingsPage): String {
        fun list(from: JsonElement?) = (from as? JsonArray).orEmpty().filterIsInstance<JsonPrimitive>()
        val one = value as? JsonPrimitive
        return when {
            value == null || value is JsonNull -> "general colours"
            one?.booleanOrNull != null && !one.isString -> if (one.booleanOrNull == true) "yes" else "no"
            key == "hours" -> list(value).mapNotNull { it.intOrNull }.joinToString(", ", transform = ::hoursLabel)
            key == "share" || key == "share_default" -> list(value).mapNotNull { item -> shares.firstOrNull { it.first == item.content }?.second?.lowercase() }.joinToString(", ").ifEmpty { "nobody" }
            key == "watch_from" -> (value as? JsonObject).orEmpty().let { from ->
                fun named(what: String, all: List<StoryChoice>) = list(from[what]).mapNotNull { id -> all.firstOrNull { it.id == id.intOrNull }?.name }
                listOf("team", "clients").filter { (from[it] as? JsonPrimitive)?.booleanOrNull == true } + named("roles", page.roles) + named("users", page.users)
            }.joinToString(", ").ifEmpty { "nobody" }
            key == "ring" -> list(value).joinToString(" → ") { it.content }
            else -> one?.contentOrNull.orEmpty()
        }
    }
}
