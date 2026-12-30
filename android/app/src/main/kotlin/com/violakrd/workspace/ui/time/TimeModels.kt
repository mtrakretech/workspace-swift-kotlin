package com.violakrd.workspace.ui.time

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.planning.DayRange
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The team's day at the clock and its management. The answers stay in memory only. */
@Stable
class WorkTimeModel(private val person: SignedIn) {
    /** When the team's answer came, for the times that go on counting. */
    var answeredAt by mutableLongStateOf(0L)
        private set
    val team = Remote(person) { person.workspace.teamDay().also { answeredAt = System.currentTimeMillis() } }
    var day: LocalDate by mutableStateOf(LocalDate.now(WorkspaceZone))
        private set
    val managed = Remote(person) { person.workspace.managedDay(day) }

    fun show(day: LocalDate) {
        if (day == this.day) return
        this.day = day
        managed.startOver()
    }

    // Work totals: the clock's days stay in memory, so another month and back costs nothing.
    private val shelf = ClockShelf { person.workspace.managedDay(it) }
    var span by mutableStateOf(TotalsSpan.Month)
        private set
    var range by mutableStateOf(DayRange.thisMonth())
        private set
    var pulling by mutableStateOf(false)
        private set
    val totals = Remote(person) { LocalDate.now(WorkspaceZone).let { today -> WorkTotals(range.from, range.to, today, shelf.read(range.from, range.to, today)) } }

    private fun look(span: TotalsSpan, range: DayRange) {
        this.span = span
        if (range == this.range) return
        this.range = range
        // Other days begin empty, so nobody reads one month's hours under another month's name.
        totals.startOver()
    }

    fun show(span: TotalsSpan) {
        // The week of the clock begins on Saturday.
        val first = LocalDate.now(WorkspaceZone).with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.SATURDAY))
        look(span, if (span == TotalsSpan.Week) DayRange(first, first.plusDays(6)) else DayRange.thisMonth())
    }

    fun step(steps: Long) {
        val days = range.from.until(range.to, java.time.temporal.ChronoUnit.DAYS) + 1
        look(span, if (range.month != null) range.step(steps) else DayRange(range.from.plusDays(steps * days), range.to.plusDays(steps * days)))
    }

    fun choose(new: DayRange) {
        val fits = maxOf(new.from, new.to.minusDays(MOST_DAYS - 1))
        if (fits != new.from) person.tell("Three months at most. Showing the last $MOST_DAYS of these days.")
        DayRange(fits, new.to).let { look(if (it.month == null) TotalsSpan.Dates else TotalsSpan.Month, it) }
    }

    /** A pull asks for all days again, also those that are over. */
    fun pull() {
        if (pulling) return
        pulling = true
        shelf.clear()
        person.scope.launch { totals.refresh().join(); pulling = false }
    }

    private companion object {
        /** The server gives one day at a time, so a year would be hundreds of questions. */
        const val MOST_DAYS = 93L
    }

    fun refresh() {
        if (team.value != null) team.refresh()
        if (managed.value != null) managed.refresh()
        if (totals.value != null) totals.refresh()
    }

    /** After a correction. The person's own timer can change with it too. */
    fun changed() {
        managed.refresh()
        team.refresh()
        // It can be about any day.
        shelf.clear()
        if (totals.value != null) totals.refresh()
        person.home.refreshAttendance()
    }
}

/** Talk with Manager: the staff's messages and everyone's requests, older ones on demand. */
@Stable
class TalkModel(private val person: SignedIn) {
    private var messages by mutableStateOf(emptyMap<Int, StaffChat.Message>())
    private var requests by mutableStateOf(emptyMap<String, AttendanceRequest>())
    var members by mutableStateOf(emptyList<StaffChat.Person>())
        private set
    var isReviewer by mutableStateOf(false)
        private set
    var hasOlderMessages by mutableStateOf(false)
        private set
    private var shownPages by mutableStateOf(1)
    private var lastPage by mutableStateOf(1)
    val hasOlderRequests: Boolean get() = shownPages < lastPage
    val entries: List<TalkEntry> get() = talk(messages.values, requests.values)

    /** The request that is open, with what was written about it. */
    var openId by mutableStateOf<String?>(null)
        private set
    var thread by mutableStateOf<RequestThread?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    private var knowsOlder = false
    val chat = Remote(person) { person.workspace.staffChat().also { fresh ->
        messages = messages + fresh.messages.associateBy { it.id }
        fresh.members?.let { members = it }
        if (!knowsOlder) { hasOlderMessages = fresh.hasOlder; knowsOlder = true }
    } }
    val asked = Remote(person) { person.workspace.requests().also(::take) }

    private fun take(page: RequestPage) {
        requests = requests + page.items.data.associateBy { it.id }
        lastPage = page.items.lastPage
        isReviewer = page.reviewer
    }

    fun refresh() { if (asked.value != null) load() }

    fun load() {
        chat.refresh()
        asked.refresh()
        openId?.let(::readThread)
    }

    private fun readThread(id: String) {
        person.scope.launch {
            val fresh = try { person.workspace.thread(id) } catch (_: WorkspaceError) { null }
            if (fresh != null && openId == id) {
                thread = fresh
                requests[id]?.let { requests = requests + (id to it.copy(status = fresh.status)) }
            }
        }
    }

    fun open(request: AttendanceRequest) {
        openId = request.id.takeIf { it != openId }
        thread = null
        openId?.let(::readThread)
    }

    fun olderMessages() = work {
        val before = messages.keys.minOrNull() ?: return@work
        val past = person.workspace.staffChat(before)
        messages = messages + past.messages.associateBy { it.id }
        hasOlderMessages = past.hasOlder
    }

    fun olderRequests() = work {
        take(person.workspace.requests(shownPages + 1))
        shownPages += 1
    }

    fun decide(request: AttendanceRequest, isYes: Boolean) = work {
        try {
            val status = person.workspace.decide(request, isYes)
            requests = requests + (request.id to request.copy(status = status))
        } finally {
            // Also after a failure: the server may have gone half the way, or someone else was faster.
            asked.refresh()
            openId?.let(::readThread)
        }
    }

    private fun work(what: suspend () -> Unit) {
        if (busy) return
        busy = true
        person.scope.launch {
            person.attempt(what)
            busy = false
        }
    }
}
