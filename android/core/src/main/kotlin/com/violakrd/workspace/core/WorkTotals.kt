package com.violakrd.workspace.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Everybody's hours over a week, a month or any days, added up the way the attendance website and the iPhone do it: eight hours
 * from Saturday to Thursday, paid leave fills the target, unpaid leave lowers it, and a day that has not come is not missing.
 */
public class WorkTotals(from: LocalDate, to: LocalDate, public val today: LocalDate, books: Map<LocalDate, ManagedDay>) {
    public data class Line(
        val day: LocalDate, val worked: Int = 0, val required: Int = 0,
        /** The part of the target that paid leave fills. */
        val credit: Int = 0,
        /** Approved by hand. The clock did not record it, so it stands beside the recorded hours. */
        val overtime: Int = 0,
        val leave: String? = null, val arrival: String? = null, val departure: String? = null, val status: String = "",
    ) {
        val missing: Int get() = maxOf(0, required - worked - credit)
        val isFriday: Boolean get() = day.dayOfWeek == DayOfWeek.FRIDAY
    }

    public class Person(public val id: String, public val name: String, public val lines: List<Line>, today: LocalDate) {
        public val worked: Int = lines.sumOf { it.worked }
        public val required: Int = lines.sumOf { it.required }
        public val credit: Int = lines.sumOf { it.credit }
        public val overtime: Int = lines.sumOf { it.overtime }
        /** What is missing until today. */
        public val short: Int = lines.sumOf { if (it.day <= today) it.missing else 0 }
        public val daysWorked: Int = lines.count { it.worked > 0 }
        public val part: Float = part(worked + credit, required)
    }

    public val people: List<Person>
    /** The whole team, one line for each day. */
    public val lines: List<Line>

    init {
        val days = days(from, to)
        val names = linkedMapOf<String, String>()
        // The newest day comes first, because it has the name a person has now.
        for (day in days.asReversed()) for (one in books[day]?.employees.orEmpty()) if (one.id !in names) names[one.id] = one.name
        people = names.map { (id, name) -> Person(id, name, days.map { line(it, id, books[it]) }, today) }.sortedWith(compareByDescending(Person::worked).thenBy(Person::name))
        lines = if (people.isEmpty()) emptyList() else days.mapIndexed { place, day ->
            Line(day, people.sumOf { it.lines[place].worked }, people.sumOf { it.lines[place].required }, people.sumOf { it.lines[place].credit })
        }
    }

    public val worked: Int = people.sumOf { it.worked }
    public val required: Int = people.sumOf { it.required }
    public val credit: Int = people.sumOf { it.credit }
    public val overtime: Int = people.sumOf { it.overtime }
    public val short: Int = people.sumOf { it.short }
    public val part: Float = part(worked + credit, required)

    /**
     * The clock knows "Karo" and the workspace "Karo Test", without a number that joins them. A photo is only given when the
     * name can mean one person on both sides.
     */
    public fun photo(person: Person, team: List<TeamDay.Member>): String? {
        fun first(name: String) = name.trim().substringBefore(' ').lowercase()
        team.filter { it.name.equals(person.name, ignoreCase = true) }.singleOrNull()?.let { return it.avatar }
        val name = first(person.name)
        val near = team.filter { first(it.name) == name }
        return near.singleOrNull()?.takeIf { people.count { first(it.name) == name } == 1 }?.avatar
    }

    public companion object {
        public const val dayTarget: Int = 8 * 3600

        public fun days(from: LocalDate, to: LocalDate): List<LocalDate> = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.toList()

        /** "231h 30m" */
        public fun words(seconds: Int): String = "${seconds / 3600}h ${seconds / 60 % 60}m"

        private fun part(done: Int, whole: Int): Float = if (whole > 0) minOf(1f, done / whole.toFloat()) else if (done > 0) 1f else 0f

        private fun line(day: LocalDate, id: String, book: ManagedDay?): Line {
            val record = book?.records?.firstOrNull { it.employee == id }
            val all = book?.statuses.orEmpty().filter { it.employee == id }
            val leave = all.firstOrNull { it.type != "Overtime" && it.type != "Scan overtime approval" }
            val worked = record?.seconds ?: 0
            var required = if (day.dayOfWeek == DayOfWeek.FRIDAY) 0 else dayTarget
            if (leave?.type == "Unpaid leave") required -= minOf(required, leave.minutes * 60)
            val credit = if (leave?.type == "Paid leave") minOf(required, leave.minutes * 60, maxOf(0, required - worked)) else 0
            return Line(day, worked, required, credit, all.sumOf { if (it.type == "Overtime") it.minutes * 60 else 0 }, leave?.type, record?.arrival, record?.departure, record?.status.orEmpty())
        }
    }
}

/**
 * The clock's books of many days. The server gives one day at a time, so the days that are over are kept in memory, and only
 * a few are asked for at once.
 */
public class ClockShelf(private val ask: suspend (LocalDate) -> ManagedDay) {
    private val books = ConcurrentHashMap<LocalDate, ManagedDay>()

    public fun clear(): Unit = books.clear()

    /**
     * Days that have not come are not asked for. Yesterday is asked for again, because a shift can end at night. One missing
     * day would make a wrong total, so a problem with one is a problem with all.
     */
    public suspend fun read(from: LocalDate, to: LocalDate, today: LocalDate, atOnce: Int = 4): Map<LocalDate, ManagedDay> {
        val days = WorkTotals.days(from, minOf(to, today)); val yesterday = today.minusDays(1)
        val turns = Semaphore(atOnce)
        coroutineScope { days.filter { !books.containsKey(it) || it >= yesterday }.asReversed().map { day -> async { turns.withPermit { books[day] = ask(day) } } }.awaitAll() }
        return days.mapNotNull { day -> books[day]?.let { day to it } }.toMap()
    }

    /** This month's days, so the page opens full. */
    public suspend fun month(today: LocalDate): Map<LocalDate, ManagedDay> = YearMonth.from(today).let { read(it.atDay(1), it.atEndOfMonth(), today) }
}
