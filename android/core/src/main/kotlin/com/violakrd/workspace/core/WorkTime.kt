package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl
import okhttp3.MultipartBody
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** A day at work is eight hours, and overtime begins half an hour later. */
public object WorkDay {
    public const val full: Int = 8 * 3600
    public const val overtime: Int = 8 * 3600 + 1800

    /** The time so far. While someone is still there it goes on between two answers. */
    public fun seconds(known: Int, isThere: Boolean, answeredAt: Long, now: Long): Int =
        maxOf(0, known) + if (isThere && answeredAt > 0) ((now - answeredAt) / 1000).coerceAtLeast(0).toInt() else 0

    /** `10:07 AM`, and with its seconds when the clock recorded some. Null without a time. */
    public fun punch(timestamp: String?): String? {
        val time = parseWorkspaceTime(timestamp)?.atZone(WorkspaceZone)?.toLocalTime() ?: return null
        return words(time)
    }

    /** `18:00` as `6:00 PM`. Null when it is no whole time. */
    public fun clock(text: String?): String? = runCatching { LocalTime.parse(text.orEmpty()) }.getOrNull()?.let(::words)
    internal fun words(time: LocalTime): String = time.format(if (time.second == 0) short else exact)

    private val short = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val exact = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.ENGLISH)
}

/** `GET /workspace/attendance/team-today`: everyone who is linked to the fingerprint clock. */
@Serializable
public data class TeamDay(val date: String = "", val items: List<Member> = emptyList()) {
    @Serializable
    public data class Member(
        val id: Int, val name: String = "", val avatar: String? = null, val onLeave: Boolean = false,
        /** Null when nothing was recorded, which is not the same as no time. */
        val seconds: Int? = null, val estimated: Boolean = false, val arrival: String? = null, val departure: String? = null,
    ) {
        val hasRecord: Boolean get() = seconds != null || arrival != null || departure != null
    }

    public companion object {
        public const val leave: String = "پشوو"
        public const val nothing: String = "هیچ کاتی کار تۆمار نەکراوە"
    }
}

/** `GET /workspace/attendance/manage?date=`: a day at the clock with everything that was changed by hand. */
@Serializable
public data class ManagedDay(
    val employees: List<Employee> = emptyList(), val records: List<Record> = emptyList(), val corrections: List<Correction> = emptyList(),
    val statuses: List<Status> = emptyList(), val sync: Sync? = null,
) {
    @Serializable public data class Employee(@SerialName("employee_id") val id: String, val name: String = "")

    @Serializable
    public data class Record(@SerialName("employee_id") val employee: String, val arrival: String? = null, val departure: String? = null, val seconds: Int = 0, val status: String = "") {
        val total: String get() = "${seconds / 3600}h ${seconds / 60 % 60}m"
    }

    @Serializable
    public data class Correction(
        val id: Int, @SerialName("employee_id") val employee: String, val kind: String = "", val start: String = "", val end: String = "", val reason: String? = null,
        @SerialName("check_in") val checkIn: String? = null, @SerialName("check_out") val checkOut: String? = null, @SerialName("cancelled_at") val cancelledAt: String? = null,
    ) {
        val type: CorrectionKind? get() = CorrectionKind.entries.firstOrNull { it.code == kind }
        val title: String get() = type?.title ?: kind
        val canEdit: Boolean get() = type == CorrectionKind.Times || type == CorrectionKind.Arrival || type == CorrectionKind.Departure
    }

    @Serializable public data class Status(val id: Int, @SerialName("employee_id") val employee: String, val type: String = "", val minutes: Int = 0)
    @Serializable public data class Sync(val state: String? = null, @SerialName("last_success") val lastSuccess: String? = null, val queued: Boolean = false)

    public fun name(employee: String): String = employees.firstOrNull { it.id == employee }?.name ?: "Former employee"
}

public enum class CorrectionKind(public val code: String, public val title: String) {
    Times("times", "Correct arrival and departure"), Arrival("arrival", "Correct arrival only"), Departure("departure", "Correct departure only"),
    Full("full", "Complete day"), Hours("hours", "Set daily hours"), Intervals("intervals", "Manual work intervals"),
    Ignore("ignore", "Ignore scan"), Schedule("schedule", "Employee start-time rule");

    public val isOneDay: Boolean get() = this == Arrival || this == Departure || this == Intervals
    public val asksArrival: Boolean get() = this == Times || this == Arrival || this == Schedule
    public val asksDeparture: Boolean get() = this == Times || this == Departure || this == Schedule
    public val asksFriday: Boolean get() = this != Ignore && this != Schedule
}

/** A new correction. The clock service checks it again and says what does not fit. */
public data class CorrectionDraft(
    val employee: String? = null, val kind: CorrectionKind = CorrectionKind.Times, val start: LocalDate, val end: LocalDate = start, val friday: Boolean = false,
    val hours: String = "", val timestamp: String = "", val intervals: List<Pair<String, String>> = listOf("" to ""),
    val checkIn: String = "", val checkOut: String = "", val reason: String = "",
) {
    val problem: String?
        get() = when {
            employee == null -> "Choose an employee."
            !kind.isOneDay && end < start -> "The last day is before the first one."
            kind == CorrectionKind.Hours && (hours.toDoubleOrNull() ?: 0.0) !in 0.017..16.0 -> "Write the hours, up to 16."
            kind == CorrectionKind.Ignore && !isMoment(timestamp.trim()) -> "Write the scan's exact time, like ${start}T10:07:12."
            kind == CorrectionKind.Intervals && intervals.any { !isClock(it.first, false) || !isClock(it.second, false) } -> "Write every start and end like 10:00."
            kind.asksArrival && !isClock(checkIn, kind != CorrectionKind.Schedule) -> "Write the arrival like 10:00."
            kind.asksDeparture && !isClock(checkOut, kind != CorrectionKind.Schedule) -> "Write the departure like 18:00."
            else -> reasonProblem(reason)
        }

    public fun body(): JsonObject = buildJsonObject {
        put("employee_id", JsonPrimitive(employee))
        put("kind", JsonPrimitive(kind.code))
        put("start", JsonPrimitive("$start"))
        put("end", JsonPrimitive("${if (kind.isOneDay) start else end}"))
        put("friday", JsonPrimitive(friday && kind.asksFriday))
        put("minutes", if (kind == CorrectionKind.Hours) JsonPrimitive((hours.toDouble() * 60).roundToInt()) else JsonNull)
        if (kind == CorrectionKind.Ignore) put("timestamp", JsonPrimitive(timestamp.trim()))
        if (kind == CorrectionKind.Intervals) put("intervals", JsonArray(intervals.map { (from, to) -> JsonObject(mapOf("start" to JsonPrimitive(from.trim()), "end" to JsonPrimitive(to.trim()))) }))
        if (kind.asksArrival) put("check_in", JsonPrimitive(checkIn.trim()))
        if (kind.asksDeparture) put("check_out", JsonPrimitive(checkOut.trim()))
        put("reason", JsonPrimitive(reason.trim()))
    }

    public companion object {
        private val clock = Regex("([01]\\d|2[0-3]):[0-5]\\d")
        private val exact = Regex("([01]\\d|2[0-3]):[0-5]\\d(:[0-5]\\d)?")

        public fun isClock(text: String, withSeconds: Boolean): Boolean = (if (withSeconds) exact else clock).matches(text.trim())
        private fun isMoment(text: String) = Regex("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d").matches(text) && parseWorkspaceTime(text) != null
        public fun reasonProblem(reason: String): String? = when { reason.isBlank() -> "Write the reason."; reason.trim().length > 500 -> "The reason can have 500 letters."; else -> null }
    }
}

/** New times for a correction. An empty one keeps what is there. */
public data class CorrectionEdit(val of: ManagedDay.Correction, val checkIn: String = "", val checkOut: String = "", val reason: String = "") {
    val problem: String?
        get() = when {
            checkIn.isNotBlank() && !CorrectionDraft.isClock(checkIn, true) -> "Write the arrival like 10:00."
            checkOut.isNotBlank() && !CorrectionDraft.isClock(checkOut, true) -> "Write the departure like 18:00."
            else -> CorrectionDraft.reasonProblem(reason)
        }

    public fun body(): JsonObject = buildJsonObject {
        put("action", JsonPrimitive("edit-times"))
        put("id", JsonPrimitive(of.id))
        put("reason", JsonPrimitive(reason.trim()))
        if (checkIn.isNotBlank()) put("check_in", JsonPrimitive(checkIn.trim()))
        if (checkOut.isNotBlank()) put("check_out", JsonPrimitive(checkOut.trim()))
    }
}

public data class LeaveDraft(val employee: String? = null, val type: String = types.first(), val start: LocalDate, val end: LocalDate = start, val minutes: String = "480", val note: String = "") {
    val problem: String?
        get() = when {
            employee == null -> "Choose an employee."
            end < start -> "The last day is before the first one."
            (minutes.toIntOrNull() ?: 0) !in 1..1440 -> "Write the minutes for each day, up to 1440."
            note.length > 500 -> "The note can have 500 letters."
            else -> null
        }

    public fun body(): JsonObject = buildJsonObject {
        put("employee_id", JsonPrimitive(employee))
        put("type", JsonPrimitive(type))
        put("start", JsonPrimitive("$start"))
        put("end", JsonPrimitive("$end"))
        put("minutes", JsonPrimitive(minutes.toInt()))
        put("note", JsonPrimitive(note.trim()))
    }

    public companion object {
        public val types: List<String> = listOf("Paid leave", "Unpaid leave", "Sick leave", "Public holiday", "Business trip", "Remote work", "Absence", "Overtime", "Scan overtime approval")
    }
}

// Talk with Manager

@Serializable
public enum class RequestKind(public val words: String) {
    @SerialName("time_off") TimeOff("داوای پشوو"),
    @SerialName("check_in") CheckIn("تۆمارکردنی هاتن لە دەرەوەی ئۆفیس"),
    @SerialName("check_out") CheckOut("تۆمارکردنی ڕۆیشتن لە دەرەوەی ئۆفیس"),
    /** Only old ones. The website does not offer it any more. */
    @SerialName("hours") Hours("کاتژمێرە تۆمارکراوەکانی کار");

    public val needsPhoto: Boolean get() = this != TimeOff

    public companion object { public val offered: List<RequestKind> = listOf(TimeOff, CheckIn, CheckOut) }
}

@Serializable
public enum class RequestStatus {
    @SerialName("pending") Pending, @SerialName("recording") Recording, @SerialName("conflict") Conflict, @SerialName("approved") Approved, @SerialName("declined") Declined,
}

@Serializable
public data class AttendanceRequest(
    val id: String, @SerialName("user_id") val userId: Int, val name: String = "", val kind: RequestKind, val status: RequestStatus,
    @SerialName("start_date") val start: String = "", @SerialName("end_date") val end: String? = null, @SerialName("punch_at") val punchAt: String? = null,
    @SerialName("created_at") private val created: String = "", @SerialName("has_photo") val hasPhoto: Boolean = false, val approval: Approval? = null,
) {
    @Serializable public data class Approval(val name: String = "", val avatar: String? = null, private val at: String = "") { val moment: Instant? get() = parseWorkspaceTime(at) }

    val moment: Instant? get() = parseWorkspaceTime(created)
    /** `2026-12-28 to 2026-12-29`, or a day with its time. */
    val days: String get() = start + (end?.let { " to $it" } ?: "") + (WorkDay.punch(punchAt)?.let { " · $it" } ?: "")
}

@Serializable
public data class RequestPage(val reviewer: Boolean = false, val items: Items = Items()) {
    @Serializable public data class Items(val data: List<AttendanceRequest> = emptyList(), @SerialName("last_page") val lastPage: Int = 1)
}

@Serializable
public data class RequestThread(val status: RequestStatus, val messages: List<Message> = emptyList()) {
    @Serializable public data class Message(val id: Int, val name: String = "", val body: String = "")
}

@Serializable
public data class StaffChat(val members: List<Person>? = null, val messages: List<Message> = emptyList(), @SerialName("has_older") val hasOlder: Boolean = false) {
    @Serializable public data class Person(val id: Int, val name: String = "", val avatar: String? = null)

    @Serializable
    public data class Message(val id: Int, @SerialName("user_id") val userId: Int, val name: String = "", val avatar: String? = null, val body: String = "", @SerialName("created_at") private val created: String = "") {
        val moment: Instant? get() = parseWorkspaceTime(created)
    }
}

/** One line of the conversation. */
public sealed interface TalkEntry {
    public val moment: Instant
    public val key: String

    public data class Said(val message: StaffChat.Message) : TalkEntry {
        override val moment: Instant get() = message.moment ?: Instant.EPOCH
        override val key: String get() = "m${message.id}"
    }

    public data class Asked(val request: AttendanceRequest) : TalkEntry {
        override val moment: Instant get() = request.moment ?: Instant.EPOCH
        override val key: String get() = "r${request.id}"
    }
}

/** Messages and requests together, the oldest first. */
public fun talk(messages: Collection<StaffChat.Message>, requests: Collection<AttendanceRequest>): List<TalkEntry> =
    (messages.map(TalkEntry::Said) + requests.map(TalkEntry::Asked)).sortedBy { it.moment }

public data class RequestDraft(val kind: RequestKind = RequestKind.TimeOff, val firstDay: LocalDate, val lastDay: LocalDate = firstDay, val words: String = "", val photo: Upload? = null) {
    public fun problem(today: LocalDate): String? = when {
        kind == RequestKind.TimeOff && firstDay < today -> "The first day is over already."
        kind == RequestKind.TimeOff && lastDay < firstDay -> "The last day is before the first day."
        words.isBlank() -> "Write a note."
        words.trim().length > 2000 -> "The note can have 2000 letters."
        kind.needsPhoto && photo == null -> "Take a photo as proof."
        else -> null
    }

    internal fun body(): MultipartBody = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
        addFormDataPart("kind", when (kind) { RequestKind.TimeOff -> "time_off"; RequestKind.CheckIn -> "check_in"; RequestKind.CheckOut -> "check_out"; RequestKind.Hours -> "hours" })
        // A punch belongs to the moment the server gets it, so it takes no day from the phone.
        if (kind == RequestKind.TimeOff) { addFormDataPart("start_date", "$firstDay"); addFormDataPart("end_date", "$lastDay") }
        addFormDataPart("body", words.trim())
        if (kind.needsPhoto) photo?.let { addFormDataPart("proof", "attendance-proof.jpg", it.body()) }
    }.build()
}

public fun WorkspaceHttp.proofPhoto(request: AttendanceRequest): HttpUrl = address("workspace/attendance/requests/${request.id}/proof", mapOf("preview" to "1"))
