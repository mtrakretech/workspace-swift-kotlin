package com.violakrd.workspace.core

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class PrintAndImportTest {
    private val cafe = ClientRef(1, "Cedar Cafe", primaryColor = "#112233")
    private val door = ClientRef(2, "Blue Door Studio")
    private val post = WorkType(1, "Design", "post")
    private val reel = WorkType(2, "Reel", "reel")
    private var last = 0
    private fun entry(day: String, client: ClientRef, type: WorkType, phase: TaskPhase = TaskPhase.Post) = CalendarEntry("e${++last}", last, client, type, day, phase)
    private fun page(vararg entries: CalendarEntry) = CalendarPage(2026, 12, entries.groupBy { it.dayRaw }, clients = listOf(cafe, door, ClientRef(3, "Quiet Shop")))

    @Test fun `each client with work gets a sheet, in the list's order`() {
        val sheets = page(entry("2026-12-03", door, reel), entry("2026-12-01", cafe, post), entry("2027-01-02", cafe, post)).printed()
        assertEquals(listOf("Cedar Cafe", "Blue Door Studio"), sheets.map { it.client.name })
        assertEquals("the day of January is not December's work", 1, sheets.first().designs)
        assertEquals("#112233", sheets.first().client.primaryColor)
        assertEquals("December 2026", sheets.first().heading)
        // Dec 1 is a Tuesday, so the first week starts on Sunday, November 29.
        assertEquals(LocalDate.of(2026, 11, 29), sheets.first().weeks.first().first())
        assertEquals(5, sheets.first().weeks.size)
    }

    @Test fun `a day says design and reel once, and marks the reel first`() {
        val sheet = page(entry("2026-12-03", cafe, post), entry("2026-12-03", cafe, post), entry("2026-12-03", cafe, reel), entry("2026-12-05", cafe, reel, TaskPhase.Production)).printed(cafe).single()
        val day = sheet.days.getValue(LocalDate.of(2026, 12, 3))
        assertEquals(listOf("POST", "REEL"), day.labels)
        assertEquals(PrintedDay.Mark.Reel, day.mark)
        assertEquals(2 to 1, sheet.designs to sheet.reels)
        val production = sheet.days.getValue(LocalDate.of(2026, 12, 5))
        assertEquals(PrintedDay.Mark.Production, production.mark)
        assertTrue(production.labels.isEmpty())
    }

    @Test fun `a chosen client is printed without any work too`() = assertEquals(0, page().printed(cafe).single().designs)

    // ---- the team's schedule

    private fun line(y: Float, vararg words: Pair<Float, String>) = words.flatMap { (x, text) ->
        var at = x
        text.split(' ').map { word -> PlacedWord(word, at, y, 10f, word.length * 5f).also { at += word.length * 5f + 3 } }
    }

    private val head = line(40f, 61f to "DATE", 120f to "DAY", 194f to "RONA TASKS", 373f to "KARO TASKS")

    @Test fun `the two columns become days with clients, also when a cell takes two lines`() {
        val schedule = readSchedule(listOf(
            head + line(60f, 61f to "Dec 2", 120f to "Wed", 194f to "Cedar, blue door", 373f to "-") +
                line(74f, 194f to "Sample bakery,") + line(82f, 61f to "Dec 1", 120f to "Tue", 194f to "Cedar", 373f to "Quiet shop"),
        ))
        assertEquals("RONA" to "KARO", schedule.firstName to schedule.secondName)
        assertEquals(listOf(1, 2), schedule.days.map { it.day })
        assertEquals(listOf("Sample bakery", "Cedar"), schedule.days[0].first)
        assertEquals(listOf("Quiet shop"), schedule.days[0].second)
        assertEquals(listOf("Cedar", "blue door"), schedule.days[1].first)
        assertTrue(schedule.days[1].second.isEmpty())
    }

    @Test fun `a long cell that reaches under the next column stays with its own person`() {
        val long = "Cedar, Blue door, Quiet shop, Sample bakery"
        val day = readSchedule(listOf(head + line(60f, 61f to "Dec 4", 120f to "Fri", 194f to long, 430f to "Corner"))).days.single()
        assertEquals(long.split(", "), day.first)
        assertEquals(listOf("Corner"), day.second)
    }

    @Test fun `a file without days, or with a day twice, is refused in plain words`() {
        assertThrows(UnreadableSchedule::class.java) { readSchedule(listOf(head)) }
        assertThrows(UnreadableSchedule::class.java) { readSchedule(listOf(head + line(60f, 61f to "Dec 1", 194f to "Cedar") + line(80f, 61f to "Dec 1", 194f to "Cedar"))) }
    }

    @Test fun `short names find their client, and a name that fits two finds none`() {
        val clients = listOf(ClientRef(1, "Cedar Cafe"), ClientRef(2, "Blue Door Studio"), ClientRef(3, "Sun Sun 1"), ClientRef(4, "Sun Sun 2"), ClientRef(5, "Heather Cafe"))
        fun found(name: String) = matchClient(name, clients)?.id
        assertEquals(listOf(1, 2, 2, 3, 4), listOf("CEDAR", "blue-door", "Studio", "sun1", "Sun 2").map(::found))
        assertNull(found("cafe"))
        assertNull(found("sun"))
        assertNull(found("nobody"))
        assertNull(found(" "))
        val people = listOf(Member(7, "Rona Test"), Member(8, "Karo Test"))
        assertEquals(7, matchPerson("RONA", people)?.id)
        assertEquals("letters can be left out", 8, matchPerson("KRO", people)?.id)
        assertNull(matchPerson("", people))
    }

    private fun plan() = ScheduleImport(
        id = "11111111-2222-4333-8444-555555555555", fileName = "team.pdf", month = YearMonth.of(2026, 12), workTypeId = 1, firstPerson = 7, secondPerson = 8,
        rows = Schedule("A", "B", listOf(ScheduleDay(1, listOf("cedar"), listOf("blue door")), ScheduleDay(31, listOf("mystery"), emptyList()))).rows(YearMonth.of(2026, 12)),
        clients = listOf(cafe, door),
    )

    @Test fun `nothing is sent until every name has a client and every day a date`() {
        val plan = plan()
        assertEquals(3, plan.count)
        assertEquals(1, plan.unmatched)
        assertNotNull(plan.problem)
        val whole = plan.copy(chosen = mapOf(scheduleKey("mystery") to 2))
        assertNull(whole.problem)
        assertNotNull("one person for both columns", whole.copy(secondPerson = 7).problem)
        assertNotNull(whole.copy(firstPerson = null).problem)
        // November has no 31st day, so that row waits for a date.
        val november = whole.moved(YearMonth.of(2026, 11))
        assertNull(november.rows.last().date)
        assertNotNull(november.problem)
        assertNotNull(whole.copy(rows = whole.rows.map { it.copy(date = LocalDate.of(2027, 1, 1)) }).problem)
    }

    @Test fun `the import carries the fields the server checks`() {
        val body = plan().copy(chosen = mapOf(scheduleKey("mystery") to 2)).body()
        assertEquals("2026-12", body["target_month"]!!.jsonPrimitive.content)
        assertEquals("team.pdf", body["source_filename"]!!.jsonPrimitive.content)
        val tasks = body["tasks"]!!.jsonArray.map { it.jsonObject.mapValues { (_, value) -> value.jsonPrimitive.content } }
        assertEquals(mapOf("user_id" to "7", "client_id" to "1", "work_type_id" to "1", "scheduled_date" to "2026-12-01"), tasks[0])
        assertEquals(listOf("7", "8", "7"), tasks.map { it["user_id"] })
        assertEquals("2026-12-31", tasks[2]["scheduled_date"])
    }
}
