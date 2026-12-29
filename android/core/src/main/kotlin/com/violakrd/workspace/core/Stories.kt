package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant

/** Null on Home for people who have no stories. */
@Serializable
public data class StoryFeed(
    val me: Owner = Owner(0),
    val people: List<StoryPerson> = emptyList(),
    val can: Can = Can(),
    val settings: Settings = Settings(),
) {
    @Serializable
    public data class Owner(val id: Int, val name: String = "", val avatar: String? = null)

    @Serializable
    public data class Can(
        val post: Boolean = false, val photo: Boolean = false, val video: Boolean = false, val text: Boolean = false, val react: Boolean = false, val reply: Boolean = false,
        @SerialName("video_seconds") val videoSeconds: Int = 60, @SerialName("video_mb") val videoMegabytes: Int = 100,
        val share: List<String> = emptyList(), @SerialName("share_default") val shareDefault: List<String> = emptyList(),
        val hours: List<Int> = listOf(24), @SerialName("custom_hours") val customHours: Boolean = false,
    )

    @Serializable
    public data class Settings(
        @SerialName("photo_seconds") val photoSeconds: Int = 6, @SerialName("max_hours") val maxHours: Int = 168, val emojis: List<String> = emptyList(),
        @SerialName("ring_new") val ringNew: List<String> = listOf("#f6d365", "#fb4b55"), @SerialName("ring_clients") val ringClients: List<String> = listOf("#34d399", "#38bdf8"),
    )

    public val mine: StoryPerson? get() = people.firstOrNull { it.mine }
    public val others: List<StoryPerson> get() = people.filter { !it.mine }
    public val isEmpty: Boolean get() = !can.post && people.isEmpty()
    public val hasPreparing: Boolean get() = people.any { person -> person.stories.any { it.status == StoryStatus.Preparing } }

    /** The two colours around a person's circle, or null for the quiet line of someone whose stories are all watched. */
    public fun ring(person: StoryPerson): List<String>? {
        if (!person.hasNew) return null
        return person.ring?.takeIf { it.size == 2 } ?: if (person.stories.all { it.clients }) settings.ringClients else settings.ringNew
    }

    public fun watched(ids: Set<Int>): StoryFeed =
        copy(people = people.map { person -> person.copy(stories = person.stories.map { if (it.id in ids) it.copy(seen = true) else it }) })

    public fun changed(id: Int, change: (Story) -> Story?): StoryFeed =
        copy(people = people.mapNotNull { person -> person.copy(stories = person.stories.mapNotNull { if (it.id == id) change(it) else it }).takeIf { it.stories.isNotEmpty() } })
}

@Serializable
public data class StoryPerson(
    val id: Int, val name: String = "", val avatar: String? = null, val mine: Boolean = false, val ring: List<String>? = null, val stories: List<Story> = emptyList(),
) {
    public val hasNew: Boolean get() = stories.any { it.status == StoryStatus.Ready && !it.seen }
    public val hasFailed: Boolean get() = stories.any { it.status == StoryStatus.Failed }
    public val hasReady: Boolean get() = stories.any { it.status == StoryStatus.Ready }
    public val unread: Int get() = stories.sumOf { it.unread }
    public val firstNew: Int get() = stories.indexOfFirst { !it.seen }.coerceAtLeast(0)
}

@Serializable
public enum class StoryStatus { @SerialName("ready") Ready, @SerialName("preparing") Preparing, @SerialName("failed") Failed }

@Serializable
public enum class StoryKind { @SerialName("photo") Photo, @SerialName("video") Video, @SerialName("text") Text }

@Serializable
public data class Story(
    val id: Int,
    val kind: StoryKind = StoryKind.Photo,
    val status: StoryStatus = StoryStatus.Ready,
    val caption: String? = null,
    val background: String? = null,
    val media: String? = null,
    val poster: String? = null,
    val audio: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("created_at") val createdRaw: String = "",
    @SerialName("expires_at") val expiresRaw: String = "",
    val seen: Boolean = false,
    val emoji: String? = null,
    val clients: Boolean = false,
    val hidden: Boolean = false,
    @SerialName("can_manage") val canManage: Boolean = false,
    @SerialName("can_see_viewers") val canSeeViewers: Boolean = false,
    @SerialName("mentions_me") val mentionsMe: Boolean = false,
    /** A vote is the number of the choice; a written answer is only `true`. PHP writes an empty map as a list. */
    @Serializable(with = AnswersMap::class) val answers: Map<String, JsonElement> = emptyMap(),
    @Serializable(with = StoryExtrasOrNothing::class) val extras: StoryExtras? = null,
    val views: Int = 0,
    val replies: Int = 0,
    val unread: Int = 0,
) {
    val created: Instant? get() = parseWorkspaceTime(createdRaw)
    val words: StoryWords? get() = StoryWords.read(background)

    public fun choice(sticker: String?): Int? = (answers[sticker ?: return null] as? JsonPrimitive)?.intOrNull
    public fun hasAnswered(sticker: String?): Boolean = sticker != null && sticker in answers
    public fun answered(sticker: String, choice: Int?): Story = copy(answers = answers + (sticker to (choice?.let(::JsonPrimitive) ?: JsonPrimitive(true))))

    /** The two colours behind a story of words. */
    val back: List<String> get() = (words?.let { StoryWords.backs[it.back] } ?: background?.takeIf { it.startsWith("#") && ',' in it } ?: StoryWords.backs[0]).split(',').map { it.trim() }
}

internal object AnswersMap : PhpMapSerializer<JsonElement>(JsonElement.serializer())

/** What lies on top of a story. An empty one can come as a list. */
@Serializable
public data class StoryExtras(
    val stickers: List<Sticker> = emptyList(),
    val lines: List<Line> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val from: From? = null,
    val song: Song? = null,
) {
    /** Places are in percent of the frame, the size in quarters of one percent of its width, the turn in degrees. */
    @Serializable
    public data class Sticker(
        val type: String = "emoji", val text: String = "", val id: String? = null, val x: Float = 50f, val y: Float = 50f, val size: Float = 48f, val turn: Float = 0f,
        val options: List<String> = emptyList(), val move: String? = null, val look: Int = 0, val temp: Int? = null, val icon: String? = null, val until: String? = null,
        val url: String? = null, val lat: Double? = null, val lng: Double? = null, val user: Int? = null,
    )

    /** Points on a field of 1000 by 1778: x, y, x, y and so on. */
    @Serializable public data class Line(val color: String = "#ffffff", val width: Float = 12f, val points: List<Float> = emptyList())
    @Serializable public data class Tag(val user: Int = 0, val text: String = "")
    @Serializable public data class From(val id: Int = 0, val name: String = "")
    @Serializable public data class Song(val id: Int = 0, val title: String = "", val artist: String = "", val license: String? = null, val page: String? = null, val cover: Boolean = false)
}

internal object StoryExtrasOrNothing : kotlinx.serialization.json.JsonTransformingSerializer<StoryExtras>(StoryExtras.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is kotlinx.serialization.json.JsonArray) kotlinx.serialization.json.JsonObject(emptyMap()) else element
}

/** How the words on a story look and where they stand, kept as 20 characters: T, font, fill, align, colour, x, y, size, turn, back. */
public data class StoryWords(
    val font: Int = 0, val fill: Int = 0, val align: Int = 0, val color: String = "#ffffff", val x: Int = 50, val y: Int = 50, val size: Int = 28, val turn: Int = 0, val back: Int = 0,
) {
    public fun pack(): String = "T%d%d%d%s%02d%02d%02d%03d%d".format(
        java.util.Locale.ROOT, font, fill, align, color.removePrefix("#"), x.coerceIn(0, 99), y.coerceIn(0, 99), size.coerceIn(10, 99), Math.floorMod(turn, 360), back,
    )

    public companion object {
        public val fonts: List<String> = listOf("Classic", "Strong", "Modern", "Typewriter", "Elegant", "Neon")
        public val inks: List<String> = listOf("#ffffff", "#000000", "#3897f0", "#70c050", "#fdcb5c", "#fd8d32", "#ed4956", "#d10869", "#a307ba", "#ffc6d0", "#8a5a3c", "#7d7d7d")
        public val backs: List<String> = listOf("#7c3aed,#db2777", "#0ea5e9,#4f46e5", "#059669,#0f766e", "#ea580c,#e11d48", "#ca8a04,#9a3412", "#334155,#0f172a", "#be185d,#4c1d95", "#111827,#111827")
        private val form = Regex("^T(\\d)(\\d)(\\d)([0-9a-fA-F]{6})(\\d\\d)(\\d\\d)(\\d\\d)(\\d{3})(\\d)$")

        public fun read(value: String?): StoryWords? {
            val (font, fill, align, color, x, y, size, turn, back) = form.find(value ?: return null)?.destructured ?: return null
            return StoryWords(font.toInt().coerceAtMost(fonts.lastIndex), fill.toInt(), align.toInt().coerceAtMost(2), "#$color", x.toInt(), y.toInt(), size.toInt(), turn.toInt(), back.toInt().coerceAtMost(backs.lastIndex))
        }
    }
}

/** Who watched one of your stories, and what they wrote. */
@Serializable
public data class StoryActivity(val viewers: List<Viewer> = emptyList(), val replies: List<Reply> = emptyList(), val answers: List<Answer> = emptyList()) {
    @Serializable public data class Viewer(val id: Int, val name: String = "", val avatar: String? = null, val at: String = "", val emoji: String? = null)
    @Serializable public data class Reply(val key: Int, val id: Int, val name: String = "", val avatar: String? = null, val body: String = "", val at: String = "")
    @Serializable public data class Answer(val key: Int, val id: Int, val name: String = "", val avatar: String? = null, val sticker: String = "", val choice: Int? = null, val body: String? = null, val at: String = "")
}

@Serializable internal data class StoryFeedAnswer(val stories: StoryFeed? = null)

/** `GET /workspace/stories/archive`: your own stories of the last week. */
@Serializable
public data class StoryArchivePage(val feed: StoryFeed = StoryFeed(), val stories: List<Story> = emptyList(), val more: Boolean = false)
