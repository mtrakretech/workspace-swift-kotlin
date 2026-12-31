package com.violakrd.workspace.core

import java.time.Instant
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceTest {
    private val page = Fixtures.props("dashboard", DashboardPage.serializer())
    private val noon: Instant = page.today!!.atTime(LocalTime.NOON).atZone(WorkspaceZone).toInstant()

    @Test fun `today shows what is still open and leads to it`() {
        val glance = Glance(page, noon)
        assertEquals(page.todayTasks.count { !it.isDone }, glance.left)
        assertEquals(page.todayTasks.size, glance.left + glance.done)
        assertFalse(glance.isOld)
        val task = page.todayTasks.first { !it.isDone }
        val line = glance.lines.first { it.kind != null }
        assertEquals(task.clientName, line.title)
        assertEquals(Destination.CalendarDay("${page.today}", task.id), Destination.parse(line.link))
        glance.lines.filter { it.kind == null }.forEach { assertTrue(Destination.parse(it.link) is Destination.Reminders) }
        assertTrue(glance.lines.none { one -> page.calendarReminders.any { it.day > page.today && one.link.endsWith("/r${it.id}") } })
    }

    @Test fun `a reminder on the home screen has its hour with AM or PM`() {
        val times = Glance(page, noon).lines.filter { it.kind == null }.map { it.words }
        assertTrue(times.isNotEmpty())
        times.forEach { assertTrue(it, Regex("^(1[0-2]|[1-9]):[0-5][0-9] [AP]M( · .*)?$").matches(it)) }
    }

    @Test fun `after midnight yesterday's page still knows today, and an older one says nothing`() {
        assertEquals(page.tomorrowTasks.count { !it.isDone }, Glance(page, noon.plusSeconds(86_400)).left)
        val old = Glance(page, noon.plusSeconds(3 * 86_400))
        assertTrue(old.isOld && old.lines.isEmpty())
    }

    @Test fun `a shared link is found between words`() {
        val shared = SharedWords("", "Look at this https://www.example.com/reel/1, nice")
        assertEquals("https://www.example.com/reel/1", shared.link)
        assertEquals("Look at this , nice", shared.rest)
        assertNull(SharedWords("", "http://example.com only words").link)
    }
}
