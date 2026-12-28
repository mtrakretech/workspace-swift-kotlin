package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class ReadingTest {
    private val today = LocalDate.of(2026, 12, 28)

    @Test fun `a day is the same day whichever way the server writes it`() {
        assertEquals(today, parseWorkspaceDay("2026-12-28"))
        assertEquals(today, parseWorkspaceDay("2026-12-27T21:00:00.000000Z"))
        assertEquals(today, parseWorkspaceDay("2026-12-28T00:00:00+03:00"))
        assertEquals(today, parseWorkspaceDay("2026-12-28 15:00:00"))
        assertNull(parseWorkspaceDay(null))
        assertNull(parseWorkspaceDay("soon"))
    }

    @Test fun `times without a zone are Erbil times`() {
        assertEquals(Instant.parse("2026-12-28T12:00:00Z"), parseWorkspaceTime("2026-12-28 15:00:00"))
        assertEquals(Instant.parse("2026-12-28T12:00:00Z"), parseWorkspaceTime("2026-12-28T15:00:00"))
        assertEquals(Instant.parse("2026-12-28T12:00:00Z"), parseWorkspaceTime("2026-12-28T12:00:00.000000Z"))
    }

    @Test fun `home reads its tasks, people and reminders`() {
        val page = Fixtures.props("dashboard", DashboardPage.serializer())
        assertEquals(today, page.today)
        assertEquals(2, page.stats.reelsToday)
        val (first, second, third) = page.todayTasks
        assertEquals(today, first.scheduledDay)
        assertEquals(listOf("Karo Test", "Lana Test"), first.people.map { it.name })
        assertEquals(WorkKind.Reel, first.workType?.kind)
        assertEquals(listOf("Rona Test"), second.people.map { it.name })
        assertEquals(listOf(TaskPhase.Post), second.openSteps)
        assertEquals("Sample Bakery", third.clientName)
        assertTrue(third.workType!!.isExtra)
        val reminder = page.calendarReminders.single()
        assertFalse(reminder.canFinish(Instant.parse("2026-12-28T11:59:59Z")))
        assertTrue(reminder.canFinish(Instant.parse("2026-12-28T12:00:00Z")))
    }

    @Test fun `own work comes first, then the kind of work of the role`() {
        val tasks = Fixtures.props("dashboard", DashboardPage.serializer()).todayTasks
        assertEquals(listOf(102, 101, 103), tasks.inOrderFor(account(AccountType.Employee, "designer")).map { it.id })
        val stranger = account(AccountType.Production, "production-team").copy(id = 99)
        assertEquals(listOf(101, 103, 102), tasks.inOrderFor(stranger).map { it.id })
    }

    @Test fun `the month's figures count posted work of this month once`() {
        val page = Fixtures.props("calendar", CalendarPage.serializer())
        assertEquals(CalendarSummary(clients = 2, total = 3, designs = 2, reels = 1, stories = 0, extraDesigns = 1, extraReels = 0, completed = 1, pending = 2), page.summary())
        assertEquals(2, page.entriesOn(LocalDate.of(2026, 12, 1)).size)
        val task = page.tasksOn(LocalDate.of(2026, 12, 1)).post.single()
        assertTrue(task.isPublished && task.canEdit)
        assertEquals("Moodboard", task.references.single().name)
    }

    @Test fun `a month without work arrives as empty lists`() {
        val page = Fixtures.props("calendar-empty", CalendarPage.serializer())
        assertTrue(page.entries.isEmpty() && page.tasksOn(today).isEmpty)
        assertEquals(0, page.summary().total)
    }

    @Test fun `attendance speaks Sorani and keeps the clock's own time`() {
        val day = Fixtures.read("attendance", Attendance.serializer())
        assertEquals("کەمێک دواکەوتیت، بەهێز دەست پێ بکە!", AttendanceWords.headline(day))
        assertEquals("10:07 بەیانی", AttendanceWords.time(day.arrival))
        assertEquals("تۆمار نەکراوە", AttendanceWords.time(day.departure))
        assertEquals("دووشەممە 28/12", AttendanceWords.day(today))
        assertEquals("1:43 ئێوارە", AttendanceWords.time("2026-12-28T13:43:09"))
        assertEquals("12:05 بەیانی", AttendanceWords.time("2026-12-28T00:05:00"))
        assertEquals("لە کاتی خۆیدا هاتیت، دەست خۆش!", AttendanceWords.headline(day.copy(arrival = "2026-12-28T10:00:59")))
        assertEquals("دواکەوتیت، سبەی زووتر وەرە!", AttendanceWords.headline(day.copy(arrival = "2026-12-28T10:11:00")))
    }

    @Test fun `weather reads days in Erbil time`() {
        val weather = Fixtures.read("weather", Weather.serializer())
        assertEquals(LocalDate.of(2026, 12, 26), weather.days.first().day)
        assertEquals(today, weather.days.last().day)
        assertEquals(Sky.Rain, skyFor(weather.days.last().conditionCode))
        assertEquals("Heavy rain", skyWords("HeavyRain"))
        assertEquals(Sky.PartlyCloudy, skyFor("PartlyCloudy"))
        assertEquals(Sky.Thunder, skyFor("IsolatedThunderstorms"))
        assertEquals(Sky.Snow, skyFor("BlowingSnow"))
        assertEquals(Sky.Clear, skyFor("Clear"))
    }

    @Test fun `badges and the inbox`() {
        val updates = Fixtures.read("section-updates", SectionUpdates.serializer())
        assertEquals(7, updates.production)
        assertEquals(38, updates.unread(Tool.ClientAssets))
        assertEquals(0, updates.unread(Tool.Notes))
        assertTrue(updates.clients.isEmpty())
        val inbox = Fixtures.read("inbox", Inbox.serializer())
        assertEquals(listOf(true, false), inbox.items.map { it.isUnread })
        assertTrue(WorkspaceJson.decodeFromString(Inbox.serializer(), """{"unchanged":true}""").unchanged)
    }
}
