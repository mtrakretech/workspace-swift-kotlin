package com.violakrd.workspace.ui.production

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.ProductionBoard
import com.violakrd.workspace.core.ProductionMonth
import com.violakrd.workspace.core.ProductionRow
import com.violakrd.workspace.core.RowDraft
import com.violakrd.workspace.core.WorkspaceZone
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

/** What waits for an editor or a post, and how far each client is between two days. */
@Stable
class ProductionModel(private val person: SignedIn) {
    data class Range(val from: LocalDate, val to: LocalDate) {
        /** The month these days are, when they are exactly one. */
        val month: YearMonth? get() = YearMonth.from(from).takeIf { of(it) == this }

        companion object {
            fun of(month: YearMonth) = Range(month.atDay(1), month.atEndOfMonth())
        }
    }

    var range: Range by mutableStateOf(Range.of(YearMonth.now(WorkspaceZone)))
        private set
    val board = Remote(person, Remote.Saved(person.graph.pages, "production", ProductionBoard.serializer())) { person.workspace.production(range.from, range.to) }
    private var client: ClientProduction? = null

    fun open() {
        board.refresh()
        val updates = person.updates.value ?: return
        val through = updates.through["production"] ?: return
        if (updates.production == 0) return
        person.scope.launch {
            person.attempt { person.workspace.markSeen("production", through) }
            person.updates.refresh()
        }
    }

    fun choose(range: Range) {
        if (range == this.range) return
        this.range = range
        // The answer for the days before would come back into the new ones.
        person.scope.launch {
            if (board.loading) board.refresh().join()
            board.refresh()
        }
    }

    fun client(id: Int, month: String?): ClientProduction =
        client?.takeIf { it.id == id && (month == null || it.month?.month == month) } ?: ClientProduction(person, id, month ?: YearMonth.now(WorkspaceZone).toString()).also { client = it }

    /** Somebody changed a row somewhere. */
    fun refresh() {
        if (board.value != null) board.refresh()
        client?.refresh()
    }
}

/** One client's month. Every row saves itself a moment after the last change to it. */
@Stable
class ClientProduction(private val person: SignedIn, val id: Int, firstMonth: String) {
    private var asked = firstMonth to 1
    private val answer = Remote(person) { person.workspace.production(id, asked.first, asked.second) }
    val month: ProductionMonth? get() = answer.value
    val error: String? get() = answer.error
    val loading: Boolean get() = answer.loading
    var adding: Boolean by mutableStateOf(false)
        private set
    private val editors = mutableMapOf<String, RowEditor>()

    init {
        refresh()
    }

    fun refresh(): Job = person.scope.launch {
        // A save under way brings the month with it.
        if (editors.values.any { it.isSaving }) return@launch
        answer.refresh().join()
        month?.let(::take)
    }

    /** The server answers with another month when this one has no videos and older ones still wait. */
    fun open(wanted: String, page: Int = 1): Job {
        asked = wanted to page
        return person.scope.launch {
            answer.refresh().join()
            // Someone may have pressed again while the first answer was on its way.
            if (asked == wanted to page && month?.let { it.month to it.page } != asked) answer.refresh().join()
            month?.let(::take)
        }
    }

    fun step(months: Long) {
        val from = YearMonth.parse(month?.month ?: asked.first)
        open(from.plusMonths(months).toString())
    }

    fun editor(month: ProductionMonth, row: ProductionRow): RowEditor = editors.getOrPut("${month.month}-${row.position}") { RowEditor(row) }

    private fun take(fresh: ProductionMonth) {
        asked = fresh.month to fresh.page
        for (row in fresh.rows) editors["${fresh.month}-${row.position}"]?.take(row)
    }

    suspend fun addExtra(): Boolean {
        val month = month ?: return false
        adding = true
        val worked = person.attempt { person.workspace.addExtraVideo(id, month.month) }
        if (worked) {
            person.tell("An extra video is added.")
            // The new one is the last row, which can be on a page of its own.
            open(month.month, (month.rowCount + 20) / 20).join()
            person.production.board.refresh()
        }
        adding = false
        return worked
    }

    @Stable
    inner class RowEditor(row: ProductionRow) {
        var row: ProductionRow by mutableStateOf(row)
            private set
        var draft: RowDraft by mutableStateOf(RowDraft(row))
            private set
        var isSaving: Boolean by mutableStateOf(false)
            private set
        var problem: String? by mutableStateOf(null)
            private set
        val isChanged: Boolean get() = draft != RowDraft(row)
        private var waiting: Job? = null

        fun change(how: (RowDraft) -> RowDraft) {
            draft = how(draft)
            problem = null
            save(after = 650)
        }

        fun save(after: Long = 0) {
            waiting?.cancel()
            // The change made while a save runs goes out when that one is back.
            if (isSaving || !isChanged || !draft.canSave) return
            // The person's own scope, so that leaving the screen does not lose what was typed.
            waiting = person.scope.launch {
                delay(after)
                send()
            }
        }

        private fun send() = person.scope.launch {
            val month = month ?: return@launch
            val start = RowDraft(row)
            val sent = draft
            isSaving = true
            var fresh: ProductionMonth? = null
            val worked = person.attempt { fresh = person.workspace.save(sent, start, row.position, month) }
            isSaving = false
            if (!worked) {
                problem = "Not saved yet."
                return@launch
            }
            fresh?.let { saved ->
                saved.rows.firstOrNull { it.position == row.position }?.let { take(it, sent) }
                answer.change { if (it.month == saved.month && it.page == saved.page) saved else it }
            }
            person.production.board.refresh()
            save(after = 650)
        }

        fun take(fresh: ProductionRow, start: RowDraft = RowDraft(row)) {
            draft = draft.rebased(start, RowDraft(fresh))
            row = fresh
        }
    }
}
