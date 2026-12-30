package com.violakrd.workspace.ui.production

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.ProductionBoard
import com.violakrd.workspace.core.ProductionMonth
import com.violakrd.workspace.core.ProductionRow
import com.violakrd.workspace.core.RowDraft
import com.violakrd.workspace.core.WaitingVideo
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.core.WorkspaceZone
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.planning.DayRange
import java.time.YearMonth
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What waits for an editor or a post, and how far each client is between two days. */
@Stable
class ProductionModel(private val person: SignedIn) {
    var range: DayRange by mutableStateOf(DayRange.of(YearMonth.now(WorkspaceZone)))
        private set
    val board = Remote(person, Remote.Saved(person.graph.pages, ProductionBoard.serializer()) { "production-${range.from}-${range.to}" }) { person.workspace.production(range.from, range.to) }
    private var client: ClientProduction? = null
    /** The waiting video somebody pressed. Its client's page goes to its row once. */
    var aim: WaitingVideo? = null

    fun open() {
        board.refresh()
        person.seen("production")
    }

    fun choose(range: DayRange) {
        if (range == this.range) return
        this.range = range
        board.startOver()
    }

    fun client(id: Int, month: String?): ClientProduction =
        client?.takeIf { it.id == id && (month == null || it.month?.month == month) } ?: ClientProduction(person, id, month ?: YearMonth.now(WorkspaceZone).toString()).also { client = it }

    /** Somebody changed a row somewhere. */
    fun refresh() {
        if (board.value != null) board.refresh()
        client?.refresh()
    }
}

/** One client's month with all its rows, which the server gives in pages. Every row saves itself a moment after the last change to it. */
@Stable
class ClientProduction(private val person: SignedIn, val id: Int, firstMonth: String) {
    private var asked = firstMonth
    var month: ProductionMonth? by mutableStateOf(null)
        private set
    var error: String? by mutableStateOf(null)
        private set
    /** The first rows are there, and more are on their way. */
    var isLoadingMore: Boolean by mutableStateOf(false)
        private set
    var adding: Boolean by mutableStateOf(false)
        private set
    /** What the server gave, by the number of the page. A row is saved into the page it came from. */
    private val pages = mutableMapOf<Int, ProductionMonth>()
    /** Goes up with every answer to a save, so a slower reading does not bring an old row back. */
    private val saves = mutableMapOf<Int, Int>()
    private var job: Job? = null
    private val editors = mutableMapOf<String, RowEditor>()

    fun refresh(): Job {
        job?.takeIf { it.isActive }?.let { return it }
        // A save under way brings its page with it.
        if (editors.values.any { it.isSaving }) return person.scope.launch { }
        return open(asked)
    }

    /** The server answers with another month when this one has no videos and older ones still wait. Only the last thing that was asked for is shown. */
    fun open(wanted: String): Job {
        job?.cancel()
        asked = wanted
        return person.scope.launch { load(wanted) }.also { job = it }
    }

    private suspend fun load(wanted: String) {
        val before = saves.toMap()
        try {
            val first = person.workspace.production(id, wanted)
            asked = first.month
            if (first.month != month?.month) { pages.clear(); saves.clear() }
            pages.keys.retainAll { it <= maxOf(1, first.pageCount) }
            take(first, before)
            if (first.pageCount <= 1) return
            isLoadingMore = pages.size < first.pageCount
            coroutineScope { (2..first.pageCount).map { page -> async { person.workspace.production(id, first.month, page) } }.awaitAll() }
                .forEach { if (it.month == first.month) take(it, before) }
        } catch (_: WorkspaceError.SignedOut) {
            person.expired()
        } catch (problem: WorkspaceError) {
            error = problem.message
        } finally {
            // A newer question has its own sign.
            if (job == null || job === currentCoroutineContext()[Job]) isLoadingMore = false
        }
    }

    private fun take(fresh: ProductionMonth, before: Map<Int, Int>) {
        if (saves[fresh.page] == before[fresh.page] || fresh.page !in pages) show(fresh)
    }

    private fun showSaved(fresh: ProductionMonth) {
        if (month?.month != fresh.month) return
        saves[fresh.page] = (saves[fresh.page] ?: 0) + 1
        show(fresh)
    }

    private fun show(fresh: ProductionMonth) {
        for (row in fresh.rows) editors["${fresh.month}-${row.position}"]?.take(row)
        pages[fresh.page] = fresh
        month = ProductionMonth.whole(pages.values, fresh)
        error = null
    }

    /** The page of the server that holds this row. */
    private fun pageOf(position: Int): ProductionMonth? = pages.values.firstOrNull { page -> page.rows.any { it.position == position } }

    fun step(months: Long) {
        val from = YearMonth.parse(month?.month ?: asked)
        open(from.plusMonths(months).toString())
    }

    fun editor(month: ProductionMonth, row: ProductionRow): RowEditor = editors.getOrPut("${month.month}-${row.position}") { RowEditor(row) }

    suspend fun addExtra(): Boolean {
        val month = month ?: return false
        adding = true
        val worked = person.attempt { person.workspace.addExtraVideo(id, month.month) }
        if (worked) {
            person.tell("An extra video is added.")
            // The new one is the last row.
            open(month.month).join()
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
            val month = pageOf(row.position) ?: return@launch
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
                showSaved(saved)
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
