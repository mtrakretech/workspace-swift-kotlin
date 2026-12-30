package com.violakrd.workspace.core

import java.time.LocalDate
import java.time.YearMonth

/** How far a piece of work is. The website gives each its own colour: open is dark, finished is yellow, published is green. */
public enum class WorkState { Open, Done, Published }

/** On the calendar a task has a state for each of its days; without a day it is the state of the whole task. */
public fun WorkspaceTask.state(phase: TaskPhase? = null): WorkState = when {
    isPublished && (phase == null || phase == TaskPhase.Post) -> WorkState.Published
    if (phase == null) isDone else status(phase) == TaskStatus.Completed -> WorkState.Done
    else -> WorkState.Open
}

/** Only a plain design is marked as published. The server refuses it for everything else. */
public val WorkspaceTask.canPublish: Boolean
    get() = (workType?.slug in setOf("design", "post") || workType?.name?.trim().equals("design", ignoreCase = true)) && (canEdit || TaskPhase.Post in canComplete)

/** What a figure under the month counts. A press on it narrows the month to that work. */
public enum class CalendarFocus {
    Clients, Total, Designs, Reels, Stories, ExtraDesigns, ExtraReels, Completed, Pending;

    internal fun counts(entry: CalendarEntry): Boolean = when (this) {
        Clients, Total -> true
        Designs -> entry.workType?.slug in setOf("post", "over-post", "design")
        Reels -> entry.workType?.slug in setOf("reel", "over-reel")
        Stories -> entry.workType?.slug in setOf("story", "over-story")
        ExtraDesigns -> entry.workType?.slug == "over-post"
        ExtraReels -> entry.workType?.slug == "over-reel"
        Completed -> entry.status == TaskStatus.Completed
        Pending -> entry.status == TaskStatus.Pending
    }
}

/**
 * The work of this month on the day it is posted, all of it or only what one of the figures counts.
 * "Clients" keeps the first work of each client, so there are as many logos as clients.
 */
public fun CalendarPage.posts(focus: CalendarFocus? = null): Map<LocalDate, List<CalendarEntry>> {
    val shown = YearMonth.of(year, month)
    val clients = mutableSetOf<Int>()
    return (1..shown.lengthOfMonth()).map(shown::atDay).associateWith { day ->
        entriesOn(day).filter { entry -> entry.phase == TaskPhase.Post && focus?.counts(entry) != false && (focus != CalendarFocus.Clients || entry.client?.id?.let(clients::add) == true) }
    }.filterValues { it.isNotEmpty() }
}
