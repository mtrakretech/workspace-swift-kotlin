package com.violakrd.workspace.ui.reports

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.LateWorkPage
import com.violakrd.workspace.core.ReportPage
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.planning.DayRange

/** The numbers between two days, and the tasks that are late. */
@Stable
class ReportsModel(private val person: SignedIn) {
    var range: DayRange by mutableStateOf(DayRange.thisMonth())
        private set
    var clientId: Int? by mutableStateOf(null)
        private set
    val page = Remote(person, Remote.Saved(person.graph.pages, ReportPage.serializer()) { "reports-${range.from}-${range.to}-${clientId ?: "all"}" }) {
        person.workspace.report(range.from, range.to, clientId)
    }
    val late = Remote(person, Remote.Saved(person.graph.pages, "late-work", LateWorkPage.serializer())) { person.workspace.lateWork() }

    fun choose(range: DayRange = this.range, clientId: Int? = this.clientId) {
        if (range == this.range && clientId == this.clientId) return
        this.range = range
        this.clientId = clientId
        page.startOver()
    }

    fun refresh() {
        if (page.value != null) page.refresh()
        if (late.value != null) late.refresh()
    }

    suspend fun finish(tasks: List<Int>): Boolean = changed(tasks, "done") { person.workspace.finishLate(tasks) }

    suspend fun give(tasks: List<Int>, to: LateWorkPage.Face, from: Int?): Boolean =
        changed(tasks, "with ${to.name} now") { person.workspace.giveLate(tasks, to.id, from) }

    private suspend fun changed(tasks: List<Int>, how: String, work: suspend () -> Unit): Boolean {
        if (!person.attempt(work)) return false
        person.changed(if (tasks.size == 1) "The task is $how." else "${tasks.size} tasks are $how.")
        late.refreshNow()
        refresh()
        return true
    }
}
