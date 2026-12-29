package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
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

    @Test fun `only four figures choose what the month shows`() {
        val choosing = page.figures(false).filter { it.slugs.isNotEmpty() }
        assertEquals(listOf("Designs", "Reels", "Extra Design", "Extra Reel"), choosing.map { it.title })
        assertTrue("over-post" in choosing.first { it.title == "Designs" }.slugs)
        assertEquals(setOf("over-reel"), choosing.last().slugs)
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
