package com.violakrd.workspace.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What a person writes about themselves. */
public data class ProfileDraft(val name: String = "", val username: String = "", val jobTitle: String = "", val phone: String = "") {
    public constructor(account: Account) : this(account.name, account.username.orEmpty(), account.jobTitle.orEmpty(), account.phone.orEmpty())

    /** The way the server keeps it: small letters, without the @. */
    val plainUsername: String get() = username.trim().removePrefix("@").lowercase()

    public fun problem(state: UsernameState): String? = when {
        name.isBlank() -> "Write your name."
        name.trim().length > 255 -> "Your name is too long."
        state == UsernameState.Taken -> "That username is already in use."
        state == UsernameState.Checking -> "The username is still being checked."
        plainUsername.isNotEmpty() && !isUsername(plainUsername) -> "Choose a username with at least 4 valid characters."
        jobTitle.trim().length > 120 -> "The job title can have 120 characters."
        phone.trim().length > 40 -> "The phone number can have 40 characters."
        else -> null
    }

    internal fun body(email: String, code: String? = null): JsonObject {
        fun words(value: String) = value.trim().ifEmpty { null }.let { if (it == null) JsonNull else JsonPrimitive(it) }
        return JsonObject(buildMap {
            put("name", JsonPrimitive(name.trim()))
            put("email", JsonPrimitive(email.trim().lowercase()))
            put("username", words(plainUsername))
            put("job_title", words(jobTitle))
            put("phone", words(phone))
            if (code != null) put("email_code", JsonPrimitive(code))
        })
    }

    public companion object {
        private val allowed = Regex("[a-z0-9_.-]{4,40}")
        public fun isUsername(text: String): Boolean = allowed.matches(text)
    }
}

/** What is known about a username while it is written. */
public enum class UsernameState(public val words: String) {
    Same("At least 4 characters; usernames must be unique."),
    Invalid("Use at least 4 characters: letters, numbers, . _ or -."),
    Checking("Checking username…"),
    Free("Username is available."),
    Taken("That username is already in use. Choose another."),
    Unknown("Could not check now; it is checked when you save."),
}

/** A new password. The server takes any length, so the measure only advises. */
public data class PasswordDraft(val current: String = "", val fresh: String = "", val again: String = "") {
    val problem: String? get() = when {
        current.isEmpty() -> "Please enter your current password."
        fresh.isEmpty() -> "Enter a new password."
        fresh != again -> "New password and confirmation do not match."
        else -> null
    }
    /** 0 to 3 of the three bars. */
    val strength: Int get() = when { fresh.isEmpty() -> 0; fresh.length >= 14 -> 3; fresh.length >= 12 -> 2; else -> 1 }
    val strengthWords: String get() = when { fresh.length >= 12 -> "Strong"; fresh.length >= 8 -> "Good"; else -> "Weak" }
}

@Serializable
public enum class ReminderStatus(public val words: String) {
    @SerialName("upcoming") Upcoming("Upcoming"),
    @SerialName("waiting") Waiting("Not done yet"),
    @SerialName("done") Done("Done"),
    @SerialName("removed") Removed("Removed"),
    @SerialName("sent") Sent("Sent"),
}

public enum class ReminderFilter(public val words: String, private val states: Set<ReminderStatus>) {
    All("All", ReminderStatus.entries.toSet()),
    Open("Open", setOf(ReminderStatus.Upcoming, ReminderStatus.Waiting)),
    Done("Done", setOf(ReminderStatus.Done, ReminderStatus.Sent)),
    Removed("Removed", setOf(ReminderStatus.Removed));

    public fun takes(status: ReminderStatus): Boolean = status in states
}

/** `GET /workspace/reminders`: every reminder for a person and every one they set for others. Open ones come first. */
@Serializable
public data class ReminderHistory(val user: Int = 0, val reminders: List<Past> = emptyList(), val team: List<Person> = emptyList()) {
    @Serializable
    public data class Person(val id: Int, val name: String = "", val avatar: String? = null)

    @Serializable
    public data class Past(
        val key: String,
        /** The number that marks it done, only when this person may do that now. */
        val finish: Int? = null,
        val status: ReminderStatus = ReminderStatus.Upcoming,
        val title: String = "",
        val logo: String? = null,
        val note: String = "",
        @SerialName("remind_at") private val remindAt: String? = null,
        @SerialName("set_at") private val setAt: String? = null,
        @SerialName("closed_at") private val closedAt: String? = null,
        @SerialName("for") val forWhom: Person? = null,
        @SerialName("set_by") val setBy: Person? = null,
        @SerialName("closed_by") val closedBy: Person? = null,
    ) {
        val at: Instant? get() = parseWorkspaceTime(remindAt)
        val set: Instant? get() = parseWorkspaceTime(setAt)
        val closed: Instant? get() = parseWorkspaceTime(closedAt)

        /** How long after its time it was finished. */
        val lateness: String? get() {
            val minutes = Duration.between(at ?: return null, closed ?: return null).let { (it.toMillis() + 30_000).floorDiv(60_000L) }
            if (minutes < 5) return "on time"
            if (minutes < 60) return "$minutes min late"
            val hours = (minutes + 30) / 60
            return if (hours < 48) "$hours ${if (hours == 1L) "hour" else "hours"} late" else "${(hours + 12) / 24} days late"
        }
    }

    val forThem: List<Past> get() = reminders.filter { it.forWhom?.id == user }
    val forOthers: List<Past> get() = reminders.filter { it.setBy?.id == user && it.forWhom?.id != user }

    /** [me] looks at the list, which can be somebody else's. */
    public fun name(person: Person?, me: Int): String = when (person?.id) { null -> "Someone who left"; me -> "You"; else -> person.name }
}

/** `GET /workspace/activity/tracker`. The server gives the whole team to those who lead it and one person to everybody else. */
@Serializable
public data class ScreenTime(
    val today: String = "",
    val weekStart: String = "",
    val monthStart: String = "",
    private val refreshedAt: String? = null,
    val items: List<Person> = emptyList(),
) {
    @Serializable
    public data class Person(
        val id: Int,
        val name: String = "",
        val avatar: String? = null,
        val role: String = "",
        val daySeconds: Long = 0,
        val weekSeconds: Long = 0,
        val monthSeconds: Long = 0,
        val online: Boolean = false,
    )

    public enum class Period(public val words: String) { Day("Today"), Week("This week"), Month("This month") }

    val moment: Instant? get() = parseWorkspaceTime(refreshedAt)
    public fun seconds(person: Person, period: Period): Long = when (period) { Period.Day -> person.daySeconds; Period.Week -> person.weekSeconds; Period.Month -> person.monthSeconds }.coerceAtLeast(0)
    /** The first day that is counted. */
    public fun since(period: Period): LocalDate? = parseWorkspaceDay(when (period) { Period.Day -> today; Period.Week -> weekStart; Period.Month -> monthStart })
    /** How full a person's line is: next to the longest, and never next to less than one day of work. */
    public fun share(person: Person, period: Period): Float = seconds(person, period).toFloat() / maxOf(8 * 3600L, items.maxOfOrNull { seconds(it, period) } ?: 0)

    public companion object {
        public fun words(seconds: Long): String = "%d:%02d:%02d".format(java.util.Locale.ROOT, seconds / 3600, seconds % 3600 / 60, seconds % 60)
    }
}

/** `GET /workspace/storage`, for an administrator. */
@Serializable
public data class StorageReport(private val measuredAt: String? = null, val rows: List<Row> = emptyList()) {
    @Serializable
    public data class Row(val label: String = "", val bytes: Long? = null, val guidance: String = "")

    val moment: Instant? get() = parseWorkspaceTime(measuredAt)

    public companion object {
        public fun size(bytes: Long?): String {
            if (bytes == null) return "Unavailable"
            val unit = when { bytes >= 1L shl 30 -> 3; bytes >= 1L shl 20 -> 2; bytes >= 1L shl 10 -> 1; else -> 0 }
            val tenths = (bytes * 10 + (1L shl (10 * unit)) / 2) shr (10 * unit)
            return "${tenths / 10}${if (tenths % 10 == 0L) "" else ".${tenths % 10}"} ${listOf("B", "KB", "MB", "GB")[unit]}"
        }
    }
}

/**
 * Tells the server that somebody is using the app, once a minute, which is what Screen Time counts. Five minutes
 * without a touch is not use. Run it while the app is on screen: its end tells the server too.
 */
public class Pulse(private val now: () -> Long, private val send: suspend (active: Boolean, flush: Boolean) -> Unit) {
    @Volatile private var touched = now()
    private val touches = Channel<Unit>(Channel.CONFLATED)

    public fun touch() {
        touched = now()
        touches.trySend(Unit)
    }

    private suspend fun tell(active: Boolean, flush: Boolean = false) {
        try { send(active, flush) } catch (stopped: CancellationException) { throw stopped } catch (_: WorkspaceError) { /* The next one says it again. */ }
    }

    /** Never ends by itself. */
    public suspend fun run() {
        touch()
        while (true) {
            tell(active = true)
            val next = now() + EVERY
            while (true) {
                val idleAt = touched + IDLE
                val wait = minOf(next, idleAt) - now()
                if (wait <= 0) break
                kotlinx.coroutines.delay(wait)
            }
            if (now() - touched < IDLE) continue
            tell(active = false, flush = true)
            // Quiet until the next touch, apart from the minute that keeps "not active" true.
            touches.tryReceive()
            while (now() - touched >= IDLE) if (withTimeoutOrNull(EVERY) { touches.receive() } == null) tell(active = false)
        }
    }

    private companion object {
        const val EVERY = 60_000L
        const val IDLE = 5 * 60_000L
    }
}
