package com.violakrd.workspace.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ProductionTest {
    private fun <T> props(name: String, type: KSerializer<T>): T =
        WorkspaceJson.decodeFromJsonElement(type, WorkspaceJson.parseToJsonElement(Fixtures.text(name)).jsonObject.getValue("props"))

    private val month = props("production-month", ProductionMonth.serializer())

    @Test fun `the board is read`() {
        val board = props("production-board", ProductionBoard.serializer())
        assertEquals(listOf(3, 4), board.clients.map { it.postedCount })
        assertEquals(listOf(4, 0), board.clients.map { it.editedCount })
        assertEquals(listOf(false, true), board.clients.map { it.isComplete })
        assertEquals("Lana Test", board.pendingEditing[0].recordedBy?.name)
        assertEquals(LocalDate.of(2026, 12, 20), board.pendingEditing[0].day)
        assertTrue(board.pendingPosting[0].has(VideoStep.Edited) && !board.pendingPosting[0].has(VideoStep.Registered))
    }

    @Test fun `the pages of a month make one list, each row once and in its order`() {
        val row = month.rows.first()
        val first = month.copy(rows = listOf(row.copy(position = 1), row.copy(position = 2)))
        val second = month.copy(rows = listOf(row.copy(position = 4), row.copy(position = 3), row.copy(position = 2)))
        val other = month.copy(month = "2025-01", rows = listOf(row.copy(position = 9)))
        assertEquals(listOf(1, 2, 3, 4), ProductionMonth.whole(listOf(first, second, other), second).rows.map { it.position })
    }

    @Test fun `a month knows its waiting videos and who did what`() {
        assertEquals(listOf("First snow", "Winter coffee"), month.waiting.map { it.recordingName })
        assertEquals(
            listOf(ProductionRow.Contribution("Karo Test", null, listOf("Edited")), ProductionRow.Contribution("Rona Test", null, listOf("Name", "Day"))),
            month.rows[0].people,
        )
        assertTrue(month.rows[1].isBlank && month.rows[2].extra)
    }

    @Test fun `a draft is sent with its version and needs a name for a day`() {
        val draft = RowDraft(month.rows[1]).copy(day = LocalDate.of(2026, 12, 30))
        assertFalse(draft.canSave)
        val named = draft.copy(recordingName = "New year")
        assertTrue(named.canSave)
        assertEquals(
            """{"month":"2026-12","recording_name":"New year","recorded_at":"2026-12-30","editing":false,"posted":false,"cancelled":false,"notes":"","version":0}""",
            named.body("2026-12").toString(),
        )
    }

    @Test fun `what a person typed stays when somebody else saved first`() {
        val old = month.rows[0]
        val new = old.copy(version = 4, posted = true, recordingName = "Winter coffee 2")
        val merged = RowDraft(old).copy(notes = "Shorter").rebased(RowDraft(old), RowDraft(new))
        assertEquals(RowDraft(new).copy(notes = "Shorter"), merged)
        assertEquals(4, merged.version)
    }

    @Test fun `the posted step also takes back a cancelled video`() {
        val draft = RowDraft(month.rows[0])
        assertTrue(draft.toggle(VideoStep.Posted).posted)
        val cancelled = draft.copy(cancelled = true)
        assertTrue(cancelled.has(VideoStep.Posted))
        assertEquals(draft, cancelled.toggle(VideoStep.Posted))
    }
}
