package com.violakrd.workspace.ui.calendar

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.CalendarPage
import com.violakrd.workspace.core.WorkspaceZone
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import java.time.LocalDate
import java.time.YearMonth

@Stable
class CalendarModel(private val person: SignedIn) {
    data class Filter(val clientId: Int? = null, val personId: Int? = null) {
        val isEmpty: Boolean get() = clientId == null && personId == null
    }

    private val months = mutableStateMapOf<YearMonth, Remote<CalendarPage>>()

    var shown: YearMonth by mutableStateOf(YearMonth.now(WorkspaceZone))
        private set
    var filter: Filter by mutableStateOf(Filter())
        private set
    /** A day that a link or an alert asked for. The screen opens it once the month is there. */
    var dayToOpen: LocalDate? by mutableStateOf(null)
    var taskToOpen: Int? by mutableStateOf(null)

    fun month(month: YearMonth): Remote<CalendarPage> = months.getOrPut(month) {
        val filter = filter
        // Only the plain current month is worth keeping for a start without internet.
        val saved = Remote.Saved(person.graph.pages, "calendar", CalendarPage.serializer())
            .takeIf { filter.isEmpty && month == YearMonth.now(WorkspaceZone) }
        Remote(person, saved) { person.workspace.calendar(month, filter.clientId, filter.personId) }
    }

    /** Any loaded month: the clients, people and kinds of work are the same in all of them. */
    val lists: CalendarPage? get() = months[shown]?.value ?: months.values.firstNotNullOfOrNull { it.value }

    fun show(month: YearMonth) {
        shown = month
        val remote = month(month)
        if (remote.value == null || !remote.loading) remote.refresh()
    }

    fun choose(filter: Filter) {
        this.filter = filter
        months.clear()
        show(shown)
    }

    fun open(day: LocalDate, task: Int? = null) {
        dayToOpen = day
        taskToOpen = task
        show(YearMonth.from(day))
    }

    /** The month on screen is asked for again now, the others when they are looked at. */
    fun refresh() {
        months.keys.filter { it != shown }.forEach(months::remove)
        month(shown).refresh()
    }
}
