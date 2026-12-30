package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate

/** How far one video has come. The same four steps as on the website. */
public enum class VideoStep { Named, Registered, Edited, Posted }

/** The columns every list of videos shares. */
public interface Video {
    public val recordingName: String
    public val day: LocalDate?
    public val editing: Boolean
    public val posted: Boolean
    public val cancelled: Boolean

    public fun has(step: VideoStep): Boolean = when (step) {
        VideoStep.Named -> recordingName.isNotBlank()
        VideoStep.Registered -> day != null
        VideoStep.Edited -> editing
        VideoStep.Posted -> posted || cancelled
    }
}

@Serializable
public data class Credit(val name: String = "", val avatar: String? = null)

/** A video that waits for its editor or for its post. */
@Serializable
public data class WaitingVideo(
    @SerialName("client_id") val clientId: Int,
    @SerialName("client_name") val clientName: String = "",
    @SerialName("logo_url") val logoUrl: String? = null,
    val month: String = "",
    val position: Int,
    @SerialName("date") private val date: String? = null,
    @SerialName("recording_name") override val recordingName: String = "",
    val notes: String? = null,
    override val editing: Boolean = false,
    @SerialName("editor_name") val editorName: String? = null,
    @SerialName("recorded_by") val recordedBy: Credit? = null,
) : Video {
    val id: String get() = "$clientId-$month-$position"
    override val day: LocalDate? get() = parseWorkspaceDay(date)
    override val posted: Boolean get() = false
    override val cancelled: Boolean get() = false
}

/** `GET /production-team`: what waits, and a card for each client. */
@Serializable
public data class ProductionBoard(
    val clients: List<Client> = emptyList(),
    val pendingEditing: List<WaitingVideo> = emptyList(),
    val pendingPosting: List<WaitingVideo> = emptyList(),
) {
    @Serializable
    public data class Client(
        val id: Int,
        val name: String = "",
        @SerialName("is_active") val isActive: Boolean = true,
        @SerialName("logo_url") val logoUrl: String? = null,
        @SerialName("primary_color") val primaryColor: String? = null,
        /** The videos of the client's package. */
        @SerialName("reel_target") val packageCount: Int = 0,
        /** Planned, extra ones included. */
        @SerialName("row_count") val rowCount: Int = 0,
        @SerialName("extra_count") val extraCount: Int = 0,
        /** With a recording day. */
        @SerialName("saved_count") val savedCount: Int = 0,
        @SerialName("posted_count") val postedCount: Int = 0,
        private val recordings: List<Recording> = emptyList(),
    ) {
        val editedCount: Int get() = recordings.count { it.editing && !it.archived && !it.cancelled }
        val isComplete: Boolean get() = rowCount > 0 && postedCount == rowCount

        @Serializable
        public data class Recording(val editing: Boolean = false, val archived: Boolean = false, val cancelled: Boolean = false)
    }
}

/** One line of a client's month. */
@Serializable
public data class ProductionRow(
    val position: Int,
    @SerialName("recording_name") override val recordingName: String = "",
    @SerialName("recorded_at") private val recordedRaw: String = "",
    override val editing: Boolean = false,
    override val posted: Boolean = false,
    override val cancelled: Boolean = false,
    val notes: String = "",
    val version: Int = 0,
    /** Saved once, and now beyond the plan because the plan became smaller. */
    val archived: Boolean = false,
    val extra: Boolean = false,
    @SerialName("can_edit") val canEdit: Boolean = false,
    @SerialName("editor_name") val editorName: String? = null,
    @SerialName("saved_at") val savedAt: String? = null,
    val activity: List<Change> = emptyList(),
) : Video {
    override val day: LocalDate? get() = parseWorkspaceDay(recordedRaw)
    val isBlank: Boolean get() = recordingName.isBlank() && day == null && !editing && !posted && !cancelled

    @Serializable
    public data class Change(
        @SerialName("actor_id") val actorId: Int? = null,
        val actor: String = "",
        val avatar: String? = null,
        private val changes: JsonElement = JsonNull,
    ) {
        /** Whether a field was filled before and after. A name and a day are texts, a step is true or false. */
        internal fun value(field: String): Pair<Boolean, Boolean>? {
            val change = (changes as? JsonObject)?.get(field) as? JsonObject ?: return null
            fun filled(key: String) = (change[key] as? JsonPrimitive)?.let { it.booleanOrNull ?: !it.contentOrNull.isNullOrEmpty() } ?: false
            return filled("before") to filled("after")
        }

        internal val clearsSomething: Boolean get() = (changes as? JsonObject)?.keys.orEmpty().any { value(it) == (true to false) }
    }

    public data class Contribution(val name: String, val avatar: String?, val steps: List<String>)

    /** Who did which of its steps, the newest first. A step that was undone is nobody's. */
    val people: List<Contribution>
        get() {
            val seen = mutableSetOf<String>()
            val people = linkedMapOf<String, Contribution>()
            for (item in activity) {
                fun credit(step: String) {
                    val key = item.actorId?.toString() ?: "name:${item.actor}"
                    val known = people[key] ?: Contribution(item.actor, item.avatar, emptyList())
                    people[key] = known.copy(steps = known.steps + step)
                }
                if (isBlank && item.clearsSomething) {
                    credit("Cleared")
                    break
                }
                for ((field, name) in creditedFields) {
                    val change = item.value(field) ?: continue
                    if (seen.add(field) && change.second) credit(name)
                }
            }
            return people.values.toList()
        }
}

private val creditedFields = listOf("recording_name" to "Name", "recorded_at" to "Day", "editing" to "Edited", "posted" to "Posted", "cancelled" to "Cancelled")

/** `GET /production-team/{client}`: one client's month, twenty rows on a page. */
@Serializable
public data class ProductionMonth(
    val client: Client,
    /** `2026-12`. It can be another month than the one asked for, when that one has no rows. */
    val month: String,
    val rowCount: Int = 0,
    val overrideCount: Int? = null,
    val extraCount: Int = 0,
    val sourceCount: Int = 0,
    val rows: List<ProductionRow> = emptyList(),
    val allXams: List<Place> = emptyList(),
    val page: Int = 1,
    val pageCount: Int = 1,
    val canFill: Boolean = false,
) {
    @Serializable
    public data class Client(
        val id: Int,
        val name: String = "",
        @SerialName("logo_url") val logoUrl: String? = null,
        @SerialName("monthly_reels") val monthlyReels: Int = 0,
    )

    /** Every named video of this client, whatever its month, with the page it stands on. */
    @Serializable
    public data class Place(
        val month: String = "",
        val position: Int,
        val page: Int = 1,
        @SerialName("recording_name") override val recordingName: String = "",
        @SerialName("recorded_at") private val recordedRaw: String? = null,
        override val editing: Boolean = false,
        override val posted: Boolean = false,
        override val cancelled: Boolean = false,
        val archived: Boolean = false,
    ) : Video {
        val id: String get() = "$month-$position"
        override val day: LocalDate? get() = parseWorkspaceDay(recordedRaw)
    }

    val waiting: List<Place> get() = allXams.filter { !it.archived && !it.cancelled && !it.posted && it.has(VideoStep.Named) }

    public companion object {
        /** The rows of every page under each other, each once. What stands above them comes from [newest]. */
        public fun whole(pages: Collection<ProductionMonth>, newest: ProductionMonth): ProductionMonth = newest.copy(
            rows = (newest.rows + pages.filter { it.month == newest.month }.flatMap { it.rows }).distinctBy { it.position }.sortedBy { it.position },
        )
    }
}

/** What a person typed into a row. It is saved a moment after they stop. */
public data class RowDraft(
    override val recordingName: String,
    override val day: LocalDate?,
    override val editing: Boolean,
    override val posted: Boolean,
    override val cancelled: Boolean,
    val notes: String,
    /** The row's version this draft started from. The server refuses it when somebody else has saved since. */
    val version: Int,
) : Video {
    public constructor(row: ProductionRow) : this(row.recordingName, row.day, row.editing, row.posted, row.cancelled, row.notes, row.version)

    /** The server takes no day without a name. */
    val canSave: Boolean get() = day == null || has(VideoStep.Named)

    /** Taps on a step. A later step does not set the ones before it, as on the website. */
    public fun toggle(step: VideoStep): RowDraft = when (step) {
        VideoStep.Named, VideoStep.Registered -> this
        VideoStep.Edited -> copy(editing = !editing)
        VideoStep.Posted -> if (cancelled) copy(cancelled = false) else copy(posted = !posted)
    }

    internal fun body(month: String): JsonObject = buildJsonObject {
        put("month", JsonPrimitive(month))
        put("recording_name", JsonPrimitive(recordingName))
        put("recorded_at", day?.let { JsonPrimitive("$it") } ?: JsonNull)
        put("editing", JsonPrimitive(editing))
        put("posted", JsonPrimitive(posted))
        put("cancelled", JsonPrimitive(cancelled))
        put("notes", JsonPrimitive(notes))
        put("version", JsonPrimitive(version))
    }

    /** The row became [new] since this person began at [old]: the new row, with what they changed put on top of it. */
    public fun rebased(old: RowDraft, new: RowDraft): RowDraft = RowDraft(
        if (recordingName != old.recordingName) recordingName else new.recordingName,
        if (day != old.day) day else new.day,
        if (editing != old.editing) editing else new.editing,
        if (posted != old.posted) posted else new.posted,
        if (cancelled != old.cancelled) cancelled else new.cancelled,
        if (notes != old.notes) notes else new.notes,
        new.version,
    )
}
