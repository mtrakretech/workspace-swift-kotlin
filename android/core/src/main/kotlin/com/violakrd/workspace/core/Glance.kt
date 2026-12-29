package com.violakrd.workspace.core

import java.time.Instant

/** The day in a few lines, for the home screen. It is made from the last Home the app has seen, which may be old. */
public class Glance(page: DashboardPage, now: Instant) {
    public data class Line(val title: String, val words: String, val kind: WorkKind?, val isLate: Boolean, val link: String)

    private val today = now.atZone(WorkspaceZone).toLocalDate()
    private val tasks = when (today) {
        page.today -> page.todayTasks
        page.today?.plusDays(1) -> page.tomorrowTasks
        else -> emptyList()
    }
    /** Older than a day: it says nothing about today. */
    public val isOld: Boolean = page.today == null || page.today != today && page.today != today.minusDays(1)
    public val left: Int = tasks.count { !it.isDone }
    public val done: Int = tasks.size - left

    /** Reminders of today and those that were missed come first, by their time. What is done is not here. */
    public val lines: List<Line> = if (isOld) emptyList() else {
        page.calendarReminders.filter { it.day <= today }.sortedBy { it.at }.map { one ->
            val time = one.at.atZone(WorkspaceZone).toLocalTime()
            Line(one.client?.ifBlank { null } ?: one.note, "%02d:%02d".format(java.util.Locale.ENGLISH, time.hour, time.minute) + if (one.client.isNullOrBlank() || one.note.isBlank()) "" else " · ${one.note}", null, one.isOverdue(now), "viola://reminder/r${one.id}")
        } + tasks.filter { !it.isDone }.map { task ->
            Line(
                task.clientName, listOfNotNull(task.workType?.name?.ifBlank { null }, task.people.joinToString { it.name }.ifBlank { null }).joinToString(" · "),
                task.workType?.kind ?: WorkKind.Other, false, "/clients-calendar/calendar?date=$today&task=${task.id}",
            )
        }
    }
}

/** What another app gives to Viola. */
public data class SharedWords(val title: String, val text: String) {
    /** The first web address in it. Apps like Instagram send words around their link. */
    val link: String? = Regex("""https://[^\s<>"]+""").find(text)?.value?.trimEnd('.', ',', ')')
    /** The words without that link. */
    val rest: String = (link?.let { text.replace(it, "") } ?: text).trim()
}
