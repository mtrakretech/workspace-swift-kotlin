package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class HomeRulesTest {
    private val now = Instant.parse("2026-12-28T11:20:00Z") // 14:20 in Erbil, a Monday

    private fun reminder(id: Int, at: String, by: Int = 7, people: List<Int> = listOf(7)) =
        Reminder(id, "Call", at, userId = by, employee = "Rona Test", employees = people.map { ReminderPerson(it, "Person $it") })

    @Test fun `the weather week runs from Saturday to Friday`() {
        val week = weatherWeek(LocalDate.parse("2026-12-28"))
        assertEquals(LocalDate.parse("2026-12-26"), week.first())
        assertEquals(LocalDate.parse("2027-01-01"), week.last())
        assertEquals(LocalDate.parse("2026-12-26"), weatherWeek(LocalDate.parse("2026-12-26")).first())
        assertEquals(LocalDate.parse("2026-12-26"), weatherWeek(LocalDate.parse("2027-01-01")).first())
    }

    @Test fun `weather words are the website's`() {
        assertEquals("Clear sky", weatherWords("Clear"))
        assertEquals("Partly cloudy", weatherWords("MostlyClear"))
        assertEquals("Heavy rain", weatherWords("HeavyRain"))
        assertEquals("Rain showers", weatherWords("SunShowers"))
        assertEquals("Thunderstorm with hail", weatherWords("Hail"))
        assertEquals("Hazy", weatherWords("Haze"))
        assertEquals("Weather condition unavailable", weatherWords("SomethingNew"))
    }

    @Test fun `reminders are grouped by their day in Erbil`() {
        val groups = listOf(
            reminder(3, "2027-01-02 09:00:00"), reminder(1, "2026-12-28 15:00:00"), reminder(2, "2026-12-29 00:30:00"), reminder(4, "2026-12-27 10:00:00"),
        ).byDay(now)
        assertEquals(listOf("Yesterday", "Today", "Tomorrow", "Sat 2 Jan"), groups.map { it.title })
        assertEquals(listOf(4, 1, 2, 3), groups.flatMap { it.reminders }.map { it.id })
    }

    @Test fun `the Kurdish part of the day`() {
        assertEquals("بەیانی", dayPart(5))
        assertEquals("نیوەڕۆ", dayPart(12))
        assertEquals("ئێوارە", dayPart(19))
        assertEquals("شەو", dayPart(20))
        assertEquals("شەو", dayPart(4))
    }

    @Test fun `the question before Done says whose reminder it is`() {
        assertEquals("It leaves the list and can't be undone.", reminder(1, "2026-12-28 15:00:00").doneWords(7))
        assertEquals("Only your part is marked done; it stays for the others. It can't be undone.", reminder(1, "2026-12-28 15:00:00", people = listOf(7, 8)).doneWords(7))
        assertEquals("You are finishing this for Person 7, Person 8. It can't be undone.", reminder(1, "2026-12-28 15:00:00", people = listOf(7, 8)).doneWords(1))
    }

    @Test fun `the question before Delete counts the people`() {
        assertEquals("It can't be undone.", reminder(1, "2026-12-28 15:00:00").deleteWords())
        assertEquals("It is deleted for all 2 people. It can't be undone.", reminder(1, "2026-12-28 15:00:00", people = listOf(7, 8)).deleteWords())
    }

    @Test fun `an alert's reminder is found by its number`() {
        val list = listOf(reminder(12, "2026-12-28 15:00:00"))
        assertEquals(12, list.named("r12")?.id)
        assertNull(list.named("r13"))
        assertNull(list.named("t12"))
        assertNull(list.named(null))
    }
}
