package com.violakrd.workspace.ui.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.Attendance
import com.violakrd.workspace.core.City
import com.violakrd.workspace.core.DashboardPage
import com.violakrd.workspace.core.Reminder
import com.violakrd.workspace.core.TaskPhase
import com.violakrd.workspace.core.Weather
import com.violakrd.workspace.core.WorkspaceTask
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.widget.TodayWidget

class RemindersAsked(val reminder: String?)

@Stable
class HomeModel(private val person: SignedIn) {
    private val pages = person.graph.pages
    private val workspace = person.workspace

    val page = Remote(person, Remote.Saved(pages, "home", DashboardPage.serializer())) { workspace.dashboard().also { TodayWidget.draw(person.graph.context, it) } }
    val attendance = Remote(person, Remote.Saved(pages, "attendance", Attendance.serializer())) {
        workspace.attendanceToday().also { attendanceAt = System.currentTimeMillis() }
    }
    /** When the attendance answer came, so the time at work can go on counting between two answers. */
    var attendanceAt: Long by mutableStateOf(0L)
        private set

    var city: City by mutableStateOf(person.graph.settings.city)
        private set
    val weather = Remote(person, Remote.Saved(pages, "weather", Weather.serializer())) { workspace.weather(city) }

    /** An alert, the alarm button or the reminder card asked for the reminders, perhaps for one of them. */
    var asked: RemindersAsked? by mutableStateOf(null)

    fun refresh() {
        page.refresh()
        weather.refresh()
        refreshAttendance()
    }

    suspend fun pull() {
        weather.refresh()
        refreshAttendance()
        page.refreshNow()
    }

    fun refreshAttendance() {
        if (person.access.hasAttendance) attendance.refresh()
    }

    suspend fun choose(city: City) {
        this.city = city
        person.graph.settings.city = city
        weather.refreshNow()
    }

    suspend fun finish(task: WorkspaceTask, phase: TaskPhase, notes: String?, tellTeam: Boolean): Boolean =
        change("Done. Well done!") { workspace.finish(task, phase, notes, tellTeam) }

    suspend fun delete(task: WorkspaceTask): Boolean = change("The task is deleted.") { workspace.delete(task) }

    suspend fun reopen(task: WorkspaceTask, phase: TaskPhase): Boolean =
        change("The task is open again.") { workspace.reopen(task, phase) }

    suspend fun publish(task: WorkspaceTask, published: Boolean): Boolean =
        change(if (published) "Marked as published." else "Marked as not published.") { workspace.setPublished(task, published) }

    suspend fun finish(reminder: Reminder): Boolean = change("Reminder done.") { workspace.finish(reminder) }
    suspend fun delete(reminder: Reminder): Boolean = change("Reminder deleted.") { workspace.deleteReminder(reminder) }

    private suspend fun change(words: String, work: suspend () -> Unit): Boolean {
        val worked = person.attempt(work)
        if (worked) person.tell(words)
        // Also after a failure: somebody else may have changed the same thing first.
        page.refresh()
        person.calendar.refresh()
        return worked
    }
}
