package com.violakrd.workspace.core

import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The reminders of one day, under the day's name. */
public data class ReminderDay(val title: String, val reminders: List<Reminder>)

private val otherDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

public fun List<Reminder>.byDay(now: Instant): List<ReminderDay> {
    val today = now.atZone(WorkspaceZone).toLocalDate()
    return sortedBy { it.at }.groupBy { it.day }.map { (day, reminders) ->
        val title = when (day) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            today.minusDays(1) -> "Yesterday"
            else -> day.format(otherDay)
        }
        ReminderDay(title, reminders)
    }
}

/** The part of the day that stands under a reminder's time, in Sorani for everyone. */
public fun dayPart(hour: Int): String = when (hour) {
    in 5..11 -> "بەیانی"
    in 12..16 -> "نیوەڕۆ"
    in 17..19 -> "ئێوارە"
    else -> "شەو"
}

/** Says exactly whose reminder is closed: one's own part, or (for an administrator) everyone's. */
public fun Reminder.doneWords(me: Int): String {
    val names = employees.map { it.name }.ifEmpty { listOf(employee) }
    return when {
        userId != me -> "You are finishing this for ${names.joinToString(", ")}. It can't be undone."
        names.size > 1 -> "Only your part is marked done; it stays for the others. It can't be undone."
        else -> "It leaves the list and can't be undone."
    }
}

public fun Reminder.deleteWords(): String =
    if (employees.size > 1) "It is deleted for all ${employees.size} people. It can't be undone." else "It can't be undone."

/** The reminder an alert or the reminder card names: `r12` is number 12. */
public fun List<Reminder>.named(name: String?): Reminder? {
    val id = name?.takeIf { it.startsWith("r") }?.drop(1)?.toIntOrNull() ?: return null
    return firstOrNull { it.id == id }
}
