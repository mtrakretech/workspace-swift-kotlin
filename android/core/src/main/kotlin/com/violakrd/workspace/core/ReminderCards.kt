package com.violakrd.workspace.core

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One of today's reminders, as the server prepares it for the phone's notifications. */
@Serializable
public data class ReminderCard(
    /** `r12` is a calendar reminder and `t5` a task's. */
    val id: String,
    val name: String = "",
    val note: String = "",
    @SerialName("due") val dueSeconds: Long = 0,
    /** On the first card only: how many the server left out. */
    val more: Int = 0,
    /** The client's two colours, the ink on them and an accent, without #. */
    val colors: String = "",
    /** The name of a logo that was sent before. */
    val logo: String = "",
) {
    val due: Instant get() = Instant.ofEpochSecond(dueSeconds)
    public fun isLate(now: Instant): Boolean = due <= now

    /** Without a word from the server it leaves when its day in Baghdad is over, at the earliest four hours after its time. */
    val leaves: Instant get() = maxOf(due + Duration.ofHours(4), due.atZone(ZoneId.of("Asia/Baghdad")).with(LocalTime.of(23, 59, 59)).toInstant())

    private fun color(place: Int): Int? = colors.split(',').getOrNull(place)?.trim()?.takeIf { it.length == 6 }?.toIntOrNull(16)?.let { it or (0xFF shl 24) }
    val from: Int get() = color(0) ?: 0xFF3B2F26.toInt()
    val to: Int get() = color(1) ?: from
    val ink: Int get() = color(2) ?: 0xFFFFFFFF.toInt()
}

/** `POST /workspace/live-activities/android`: the whole list, and the logos in it. */
@Serializable
public data class ReminderCardList(val at: Long = 0, val cards: List<ReminderCard> = emptyList(), val logos: Map<String, String> = emptyMap())

/** What the notification shows of a list at one moment. */
public class ReminderStack(all: List<ReminderCard>, now: Instant) {
    /** What comes next first, and after that what was missed last. */
    public val cards: List<ReminderCard> = all.filter { it.leaves > now }.let { left ->
        left.filterNot { it.isLate(now) }.sortedBy { it.due } + left.filter { it.isLate(now) }.sortedByDescending { it.due }
    }
    private val hidden = all.filter { it.leaves > now }.sumOf { it.more }

    /** When something on it changes next without the server: a reminder is overdue, or its day is over. */
    public val changesAt: Instant? = cards.flatMap { listOf(it.due, it.leaves) }.filter { it > now }.minOrNull()

    /** The rows of the open notification with the most lines for each note, and how many reminders found no place. */
    public class Rows(public val rows: List<Pair<ReminderCard, Int>>, public val more: Int)

    /** A phone cuts a notification at about 200 dp. The more reminders, the fewer lines each gets. [skip] stands elsewhere. */
    public fun rows(skip: Int = 0): Rows {
        val here = cards.drop(skip)
        val count = here.size + hidden
        // "+2 more today" takes the place of the last row.
        val shown = here.take(if (count > MOST) MOST - 1 else MOST)
        val first = if (count <= 2) 3 else 2
        val others = when { count <= 2 -> 3; count == 3 -> 2; else -> 1 }
        return Rows(shown.mapIndexed { place, card -> card to if (place == 0) first else others }, hidden + here.size - shown.size)
    }

    public companion object {
        private const val MOST = 4
        private val logoName = Regex("[0-9a-f]{12}")

        public fun isLogoName(name: String): Boolean = logoName.matches(name)
        /** Null when the text is no list. */
        public fun read(cards: String): List<ReminderCard>? = runCatching { WorkspaceJson.decodeFromString(ListSerializer(ReminderCard.serializer()), cards) }.getOrNull()
        public fun write(cards: List<ReminderCard>): String = WorkspaceJson.encodeToString(ListSerializer(ReminderCard.serializer()), cards)
    }
}
