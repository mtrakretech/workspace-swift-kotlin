package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarFiguresTest {
    private val page = CalendarPage(year = 2026, month = 12)

    @Test fun `the team sees nine figures and a client seven`() {
        assertEquals(
            listOf("Clients scheduled", "Total scheduled", "Designs", "Reels", "Stories", "Extra Design", "Extra Reel", "Completed", "Pending"),
            page.figures(isClient = false).map { it.title },
        )
        assertEquals(listOf("Total scheduled", "Designs", "Reels", "Extra Design", "Extra Reel", "Completed", "Pending"), page.figures(isClient = true).map { it.title })
    }

    private fun entry(id: Int, slug: String, client: Int, isDone: Boolean = false, phase: TaskPhase = TaskPhase.Post) =
        CalendarEntry("$id", id, ClientRef(client, "Client $client"), WorkType(1, slug, slug), "2026-12-01", phase, if (isDone) TaskStatus.Completed else TaskStatus.Pending)

    @Test fun `every figure leaves exactly the work it counts`() {
        val month = page.copy(entries = mapOf(
            "2026-12-01" to listOf(entry(1, "post", 1, isDone = true), entry(2, "reel", 1), entry(3, "over-post", 2), entry(9, "post", 3, phase = TaskPhase.Prepare)),
            "2026-12-31" to listOf(entry(4, "over-reel", 2, isDone = true), entry(5, "story", 1)), "2027-01-01" to listOf(entry(6, "post", 7)),
        ))
        val figures = month.figures(false)
        assertEquals(listOf(2, 5, 2, 2, 1, 1, 1, 2, 3), figures.map { it.count })
        for (one in figures) assertEquals(one.title, one.count, month.posts(one.focus).values.sumOf { it.size })
        assertEquals(5, month.posts().values.sumOf { it.size })
    }

    @Test fun `work is open, then done, then published`() {
        val task = WorkspaceTask(1, workType = WorkType(1, "Design", "post"), canEdit = true)
        val done = task.copy(phases = PhaseStatuses(post = TaskStatus.Completed))
        assertEquals(listOf(WorkState.Open, WorkState.Done, WorkState.Published), listOf(task, done, done.copy(publishedRaw = "2026-12-01T09:00:00Z")).map { it.state(TaskPhase.Post) })
        assertEquals(WorkState.Open, done.state(TaskPhase.Prepare))
        assertTrue(task.canPublish)
        assertFalse(task.copy(canEdit = false).canPublish)
        assertTrue(task.copy(canEdit = false, canComplete = listOf(TaskPhase.Post)).canPublish)
        // The server takes it for no other kind of work.
        for (slug in listOf("reel", "over-post", "story")) assertFalse(slug, task.copy(workType = WorkType(1, slug, slug)).canPublish)
    }

    @Test fun `one client's month shows the plan the server counted`() {
        val text = """{"year":2026,"month":12,"previewClient":{"id":4,"name":"Cedar Cafe"},
            "calendarClientSummary":{"posts":12,"reels":null,"stories":3,"xams":5,"posted":2,"editing":1,"posts_done":7}}"""
        val chosen = WorkspaceJson.decodeFromString(CalendarPage.serializer(), text)
        assertEquals("Cedar Cafe", chosen.previewClient?.name)
        assertEquals(
            listOf("Designs" to 12, "Reels" to 0, "Stories" to 3, "Posts done" to 7, "XAM" to 5, "Reels editing" to 1, "Reels posted" to 2),
            chosen.figures(false).map { it.title to it.count },
        )
        assertNull(page.previewClient)
    }

    @Test fun `logos stand in the smallest square they fit in`() {
        assertEquals(listOf(1, 1, 2, 2, 2, 3, 3, 4), listOf(0, 1, 2, 3, 4, 5, 9, 10).map(::logoColumns))
    }
}
