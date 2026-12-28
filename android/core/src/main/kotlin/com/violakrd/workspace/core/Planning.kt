package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.InputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

/** A file chosen on the phone. It is read only while it is sent, so a video never has to fit in the memory. */
public class Upload(public val name: String, public val type: String, public val size: Long, internal val open: () -> InputStream) {
    public val isImage: Boolean get() = type.startsWith("image/")

    internal fun body(): RequestBody = object : RequestBody() {
        override fun contentType(): MediaType? = type.toMediaTypeOrNull()
        override fun contentLength(): Long = size
        override fun writeTo(sink: BufferedSink) {
            open().source().use(sink::writeAll)
        }
    }
}

/** What a person can choose for new work. Nobody plans a CGI day any more. */
public val PlannedModes: List<TaskMode> = listOf(TaskMode.Post, TaskMode.Prepare, TaskMode.Both, TaskMode.Production)

private val TaskMode.wire: String get() = name.lowercase()

/** The days of a piece of work. Only those of its mode are sent. */
public data class WorkDays(val post: LocalDate, val prepare: LocalDate = post, val production: LocalDate = post, val mode: TaskMode = TaskMode.Post) {
    internal val fields: List<Pair<String, String>> = buildList {
        add("task_mode" to mode.wire)
        if (mode == TaskMode.Post || mode == TaskMode.Both) add("scheduled_date" to "$post")
        if (mode == TaskMode.Prepare || mode == TaskMode.Both) add("prepare_date" to "$prepare")
        if (mode == TaskMode.Production) add("production_date" to "$production")
    }

    /** The day that repeats. Work with two days has none, because nothing says how far apart they would stay. */
    internal val single: LocalDate? = when (mode) {
        TaskMode.Post -> post
        TaskMode.Prepare -> prepare
        TaskMode.Production -> production
        TaskMode.Both, TaskMode.Cgi -> null
    }

    internal fun on(day: LocalDate): WorkDays = when (mode) {
        TaskMode.Prepare -> copy(prepare = day)
        TaskMode.Production -> copy(production = day)
        else -> copy(post = day)
    }
}

/** The limits the server has for the files and links of one task. */
public object WorkLimits {
    public const val TASKS: Int = 50
    public const val FILES: Int = 10
    public const val LINKS: Int = 20
    public const val NOTES: Int = 1000
    public const val FILE_SIZE: Long = 50L shl 20
    public const val TOGETHER: Long = 200L shl 20

    internal fun links(lines: List<String>): List<String> = lines.map(String::trim).filter(String::isNotEmpty)

    internal fun problem(files: List<Upload>, filesThere: Int, links: List<String>, linksThere: Int): String? {
        val typed = links(links)
        val wrong = typed.firstOrNull { it.toHttpUrlOrNull() == null }
        return when {
            files.size + filesThere > FILES -> "A task can have up to 10 files."
            files.any { it.size > FILE_SIZE } -> "Each file must be 50 MB or smaller."
            typed.size + linksThere > LINKS -> "A task can have up to 20 links."
            wrong != null -> "$wrong is not a web address. It has to start with https://"
            else -> null
        }
    }
}

private fun form(): MultipartBody.Builder = MultipartBody.Builder().setType(MultipartBody.FORM)
private fun MultipartBody.Builder.add(name: String, file: Upload) = addFormDataPart(name, file.name, file.body())

/** New work for one client: one or several tasks for one person or for everyone with a role. */
public data class WorkPlan(val clientId: Int? = null, val assignee: Assignee? = null, val rows: List<Row>) {
    public sealed interface Assignee {
        public data class Person(val id: Int) : Assignee
        public data class Role(val id: Int) : Assignee
    }

    public data class Row(
        val days: WorkDays,
        val workTypeId: Int? = null,
        val notes: String = "",
        val files: List<Upload> = emptyList(),
        val links: List<String> = listOf(""),
        /** The task is then planned on each of these days of its month. */
        val weekdays: Set<DayOfWeek> = emptySet(),
    ) {
        val canRepeat: Boolean get() = days.single != null

        /** Every day this row stands for, in order. */
        val planned: List<WorkDays>
            get() {
                val day = days.single
                if (day == null || weekdays.isEmpty()) return listOf(days)
                val month = YearMonth.from(day)
                return (1..month.lengthOfMonth()).map(month::atDay).filter { it.dayOfWeek in weekdays }.map(days::on)
            }
    }

    val count: Int get() = rows.sumOf { it.planned.size }

    /** What still keeps it from being sent, in words for the person. Null when it can go. */
    val problem: String?
        get() {
            // A repeated task sends its files again for each of its days.
            val all = rows.flatMap { row -> row.planned.flatMap { row.files } }
            return when {
                clientId == null -> "Choose a client."
                assignee == null -> "Choose a person or a role."
                rows.any { it.workTypeId == null } -> "Choose what kind of work it is."
                rows.any { it.planned.isEmpty() } -> "This month has none of the chosen weekdays."
                count > WorkLimits.TASKS -> "At most 50 tasks at once. Choose fewer weekdays."
                rows.any { it.notes.length > WorkLimits.NOTES } -> "A note can have up to 1000 letters."
                else -> rows.firstNotNullOfOrNull { WorkLimits.problem(it.files, 0, it.links, 0) }
                    ?: "At most 50 files and 200 MB together.".takeIf { all.size > 50 || all.sumOf(Upload::size) > WorkLimits.TOGETHER }
            }
        }

    internal fun body(): MultipartBody = form().apply {
        clientId?.let { addFormDataPart("client_id", "$it") }
        when (assignee) {
            is Assignee.Person -> addFormDataPart("user_id", "${assignee.id}")
            is Assignee.Role -> addFormDataPart("role_id", "${assignee.id}")
            null -> Unit
        }
        rows.flatMap { row -> row.planned.map { row to it } }.forEachIndexed { place, (row, days) ->
            fun name(field: String) = "tasks[$place][$field]"
            row.workTypeId?.let { addFormDataPart(name("work_type_id"), "$it") }
            for ((field, value) in days.fields) addFormDataPart(name(field), value)
            addFormDataPart(name("notes"), row.notes.trim())
            row.files.forEachIndexed { index, file -> add("${name("files")}[$index]", file) }
            WorkLimits.links(row.links).forEachIndexed { index, link -> addFormDataPart("${name("links")}[$index]", link) }
        }
    }.build()
}

/** A change to one task. It starts as the task is. */
public data class WorkEdit(
    val task: WorkspaceTask,
    val personId: Int?,
    val clientId: Int?,
    val workTypeId: Int?,
    val days: WorkDays,
    val notes: String,
    /** The notes of the task's cards on a Space, by the card's id. */
    val spaceNotes: Map<Int, String>,
    val files: List<Upload> = emptyList(),
    val links: List<String> = listOf(""),
    val removed: Set<Int> = emptySet(),
) {
    val remaining: List<TaskReference> get() = task.references.filter { it.id !in removed }

    val problem: String?
        get() = when {
            clientId == null -> "Choose a client."
            personId == null -> "Choose a person."
            notes.length > WorkLimits.NOTES -> "A note can have up to 1000 letters."
            else -> WorkLimits.problem(files, remaining.count { it.kind == "file" }, links, remaining.count { it.kind == "link" })
        }

    internal fun body(): MultipartBody = form().apply {
        // PHP reads the files of a form only in a POST, so the real method travels inside.
        addFormDataPart("_method", "put")
        for ((name, id) in listOf("user_id" to personId, "client_id" to clientId, "work_type_id" to workTypeId)) if (id != null) addFormDataPart(name, "$id")
        for ((field, value) in days.fields) addFormDataPart(field, value)
        addFormDataPart("notes", notes.trim())
        files.forEachIndexed { index, file -> add("files[$index]", file) }
        WorkLimits.links(links).forEachIndexed { index, link -> addFormDataPart("links[$index]", link) }
        removed.sorted().forEachIndexed { index, id -> addFormDataPart("removed_references[$index]", "$id") }
        // Only notes that changed: the server refuses the whole edit when someone else's note comes back different.
        task.spaceNodes.filter { node -> spaceNotes[node.id]?.let { it != node.content.orEmpty() } == true }.forEachIndexed { index, node ->
            addFormDataPart("space_notes[$index][id]", "${node.id}")
            addFormDataPart("space_notes[$index][content]", spaceNotes.getValue(node.id))
        }
    }.build()

    public companion object {
        public fun of(task: WorkspaceTask, today: LocalDate): WorkEdit {
            val any = task.scheduledDay ?: task.prepareDay ?: task.productionDay ?: today
            return WorkEdit(
                task, task.userId, task.clientId, task.workTypeId ?: task.workType?.id,
                WorkDays(any, task.prepareDay ?: any, task.productionDay ?: any, if (task.mode == TaskMode.Cgi) TaskMode.Post else task.mode),
                task.notes.orEmpty(), task.spaceNodes.filter { it.isText }.associate { it.id to it.content.orEmpty() },
            )
        }
    }
}

/** Work outside a client's package, or for someone who is not a client yet. Everyone may add it, a client for their own business. */
public data class ExtraWork(
    val day: LocalDate,
    val clientId: Int? = null,
    /** Instead of a client: any name. */
    val name: String = "",
    val isReel: Boolean = false,
    val notes: String = "",
    /** Pictures only: JPEG, PNG or WebP of at most 10 MB each. */
    val pictures: List<Upload> = emptyList(),
) {
    val problem: String?
        get() = when {
            clientId == null && name.isBlank() -> "Choose a client or type a name."
            notes.length > WorkLimits.NOTES -> "A note can have up to 1000 letters."
            pictures.size > WorkLimits.FILES -> "Up to 10 pictures."
            pictures.any { it.size > 10L shl 20 } -> "Each picture must be 10 MB or smaller."
            else -> null
        }

    internal fun body(): MultipartBody = form().apply {
        if (clientId != null) addFormDataPart("client_id", "$clientId") else addFormDataPart("external_name", name.trim())
        addFormDataPart("kind", if (isReel) "reel" else "post")
        addFormDataPart("date", "$day")
        addFormDataPart("notes", notes.trim())
        pictures.forEachIndexed { index, picture -> add("images[$index]", picture) }
    }.build()
}

/** A new reminder, or a change to one. */
public data class ReminderPlan(
    val day: LocalDate,
    val time: LocalTime,
    /** Null makes a new one. */
    val id: Int? = null,
    val clientId: Int? = null,
    /** Instead of a client: a person or a place. */
    val subject: String = "",
    val note: String = "",
    /** Only for those who may remind others. Everyone else reminds themselves. */
    val people: Set<Int> = emptySet(),
    internal val before: Instant? = null,
) {
    val at: Instant get() = LocalDateTime.of(day, time).atZone(WorkspaceZone).toInstant()

    public fun problem(now: Instant, canAssign: Boolean): String? = when {
        clientId == null && subject.isBlank() -> "Choose a client or type a name or place."
        canAssign && people.isEmpty() -> "Choose who to remind."
        people.size > 50 -> "At most 50 people."
        note.isBlank() -> "Write what it is about."
        note.length > WorkLimits.NOTES -> "A note can have up to 1000 letters."
        // An old reminder can be corrected without moving it.
        at <= now && at != before -> "Choose a time that is still to come."
        else -> null
    }

    internal fun body(canAssign: Boolean): JsonObject = buildJsonObject {
        put("client_id", clientId?.let(::JsonPrimitive) ?: JsonNull)
        put("subject_name", if (clientId == null) JsonPrimitive(subject.trim()) else JsonNull)
        put("note", JsonPrimitive(note.trim()))
        put("date", JsonPrimitive("$day"))
        put("time", JsonPrimitive("%02d:%02d".format(java.util.Locale.ROOT, time.hour, time.minute)))
        if (canAssign) put("user_ids", JsonArray(people.sorted().map(::JsonPrimitive)))
    }
}

/** `GET /calendar/reminders/{id}`: a reminder ready to be changed, with the lists its form needs. */
@Serializable
public class ReminderDraft internal constructor(
    internal val reminder: Saved,
    public val clients: List<ClientRef> = emptyList(),
    public val employees: List<Member> = emptyList(),
    @SerialName("can_assign") public val canAssign: Boolean = false,
) {
    @Serializable
    internal data class Saved(
        val id: Int,
        @SerialName("client_id") val clientId: Int? = null,
        @SerialName("subject_name") val subject: String? = null,
        val note: String = "",
        val date: String,
        val time: String,
        @SerialName("user_ids") val people: List<Int> = emptyList(),
    )

    public val plan: ReminderPlan
        get() = ReminderPlan(LocalDate.parse(reminder.date), LocalTime.parse(reminder.time), reminder.id, reminder.clientId, reminder.subject.orEmpty(), reminder.note, reminder.people.toSet())
            .let { it.copy(before = it.at) }
}
