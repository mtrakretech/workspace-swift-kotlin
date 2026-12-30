package com.violakrd.workspace.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue

/** The same numbers as the iPhone's tests. */
class WorkTotalsTest {
    private val hour = 3600
    private val first = LocalDate.of(2026, 12, 1); private val last = LocalDate.of(2026, 12, 31); private val today = LocalDate.of(2026, 12, 29)
    private fun book(vararg records: Pair<String, Int>, leave: List<ManagedDay.Status> = emptyList()) = ManagedDay(
        listOf(ManagedDay.Employee("7", "Karo"), ManagedDay.Employee("9", "Lana")), records.map { ManagedDay.Record(it.first, seconds = it.second, status = "Checked out") }, statuses = leave,
    )

    @Test fun `a month has eight hours a day without Fridays`() {
        val totals = WorkTotals(first, last, today, WorkTotals.days(first, today).associateWith { book("7" to if (it.dayOfWeek == DayOfWeek.FRIDAY) 0 else 8 * hour) })
        assertEquals(listOf("Karo", "Lana"), totals.people.map { it.name })
        assertEquals(listOf(216 * hour, 200 * hour, 25), totals.people[0].run { listOf(required, worked, daysWorked) })
        // The two days that have not come are in the target and are not missing.
        assertEquals(listOf(0, 200 * hour), totals.people.map { it.short })
        assertEquals(432 * hour, totals.required)
        assertEquals(31, totals.lines.size)
        assertEquals(8 * hour, totals.lines[0].worked)
    }

    @Test fun `long days do not hide short ones`() {
        val one = WorkTotals(first, first.plusDays(1), today, mapOf(first to book("7" to 10 * hour), first.plusDays(1) to book("7" to 7 * hour))).people[0]
        assertEquals(listOf(17 * hour, hour), listOf(one.worked, one.short))
        assertEquals(1f, one.part)
    }

    @Test fun `leave counts as on the website`() {
        fun one(type: String, minutes: Int, worked: Int = 0) = WorkTotals(first, first, first, mapOf(first to book("7" to worked, leave = listOf(ManagedDay.Status(1, "7", type, minutes))))).people.first { it.id == "7" }.lines[0]
        assertEquals(listOf(5 * hour, 0, 8 * hour), one("Paid leave", 480, 3 * hour).run { listOf(credit, missing, required) })
        assertEquals(listOf(4 * hour, 4 * hour), one("Unpaid leave", 240).run { listOf(required, missing) })
        assertEquals("Sick leave" to 8 * hour, one("Sick leave", 480).run { leave to missing })
        assertEquals(Triple(5400, 8 * hour, null), one("Overtime", 90, 8 * hour).run { Triple(overtime, worked, leave) })
    }

    @Test fun `a photo is only given to one possible person`() {
        val totals = WorkTotals(first, first, first, mapOf(first to book()))
        val karo = totals.people.first { it.name == "Karo" }
        fun photo(vararg names: String) = totals.photo(karo, names.mapIndexed { place, name -> TeamDay.Member(place, name, "/$place.jpg") })
        assertEquals("/1.jpg", photo("Lana Test", "Karo Test"))
        assertNull(photo("Karo One", "Karo Two"))
        assertEquals("/0.jpg", photo("Karo", "Karo Two"))
    }

    @Test fun `hours are written as on the website`() = assertEquals("231h 30m", WorkTotals.words(231 * hour + 30 * 60 + 59))

    @Test fun `the shelf asks once for days that are over`() = runBlocking {
        val asked = ConcurrentLinkedQueue<LocalDate>()
        val shelf = ClockShelf { asked += it; book() }
        assertEquals(29, shelf.month(today).size)
        assertEquals(29, asked.toSet().size)
        asked.clear()
        shelf.read(first, last, today)
        assertEquals(setOf(today, today.minusDays(1)), asked.toSet())
        shelf.clear(); asked.clear()
        shelf.read(first, last, today)
        assertEquals(29, asked.size)
        assertTrue(shelf.read(last.plusDays(1), last.plusDays(31), today).isEmpty())
    }

    @Test fun `a problem is not a wrong total`() = runBlocking {
        val shelf = ClockShelf { if (it.dayOfMonth == 5) throw WorkspaceError.Offline() else book() }
        assertTrue(runCatching { shelf.read(first, first.plusDays(8), today) }.exceptionOrNull() is WorkspaceError.Offline)
    }
}
