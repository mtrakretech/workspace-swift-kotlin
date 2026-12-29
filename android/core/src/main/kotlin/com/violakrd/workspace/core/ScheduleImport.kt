package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/** A word on a page of a PDF: its left edge and its height above the baseline, with [y] growing downwards. */
public class PlacedWord(public val text: String, public val x: Float, public val y: Float, public val height: Float, public val width: Float)

public class UnreadableSchedule(message: String) : Exception(message)

/** One day of the team's schedule with the names as they are written there. */
public data class ScheduleDay(val day: Int, val first: List<String>, val second: List<String>)

/** The team's schedule: a date, a weekday and a column of clients for each of two people. */
public data class Schedule(val firstName: String, val secondName: String, val days: List<ScheduleDay>) {
    public fun rows(month: YearMonth): List<ScheduleRow> = days.mapIndexed { place, one -> ScheduleRow(place, one.day, month.day(one.day), one.first, one.second) }
}

private fun YearMonth.day(day: Int): LocalDate? = if (isValidDay(day)) atDay(day) else null

private val date = Regex("^(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+(\\d{1,2})$", RegexOption.IGNORE_CASE)

/** Words that stand close together: one cell of the table. */
private class Cell(val x: Float, var text: String, var end: Float)

private class Line(val y: Float, val words: MutableList<PlacedWord>) {
    val cells: List<Cell> by lazy {
        val cells = mutableListOf<Cell>()
        for (word in words.sortedBy { it.x }) {
            val last = cells.lastOrNull()
            if (last != null && word.x - last.end < word.height * 0.8f) { last.text += " " + word.text.trim(); last.end = word.x + word.width } else cells += Cell(word.x, word.text.trim(), word.x + word.width)
        }
        cells
    }
    val height: Float get() = words.maxOf(PlacedWord::height)
    /** A cell belongs to the column it begins in, however long it is. */
    fun text(from: Float, to: Float) = cells.filter { it.x >= from && it.x < to }.joinToString(" ") { it.text }.trim()
}

private class Dated(val line: Line, val day: Int, val first: MutableList<String> = mutableListOf(), val second: MutableList<String> = mutableListOf())

/** Reads the two-column schedule from the words of its pages. */
public fun readSchedule(pages: List<List<PlacedWord>>): Schedule {
    var names = "" to ""
    val days = pages.flatMap { words ->
        val lines = mutableListOf<Line>()
        for (word in words.filter { it.text.isNotBlank() }.sortedWith(compareBy({ it.y }, { it.x }))) {
            (lines.firstOrNull { abs(it.y - word.y) < 1.25f } ?: Line(word.y, mutableListOf()).also(lines::add)).words += word
        }

        // The heads of the columns: DATE, DAY, "<name> TASKS" and "<name> TASKS". Without them, where they usually stand.
        fun Cell.name() = Regex("^(.+?)\\s+tasks\\b.*", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
        val head = lines.firstOrNull { line -> line.cells.count { it.name() != null } >= 2 }
        val columns = head?.cells.orEmpty().filter { it.name() != null }
        fun headX(word: String, usual: Float) = head?.cells?.firstOrNull { it.text.equals(word, true) }?.x ?: usual
        val dateX = headX("date", 61f)
        val dayX = headX("day", 120f)
        val firstX = columns.getOrNull(0)?.x ?: 194f
        val secondX = columns.getOrNull(1)?.x ?: 373f
        if (columns.size >= 2) names = columns[0].name()!! to columns[1].name()!!
        val a = (dateX + dayX) / 2
        val b = (dayX + firstX) / 2
        val c = (firstX + secondX) / 2

        val rest = lines.filter { it !== head }
        val dated = rest.mapNotNull { line -> date.find(line.text(Float.NEGATIVE_INFINITY, a))?.groupValues?.get(2)?.toInt()?.takeIf { it in 1..31 }?.let { Dated(line, it) } }
        for (line in rest) {
            // A cell of two lines can begin above the date of its row.
            val owner = dated.firstOrNull { it.line === line }
                ?: dated.takeIf { line.text(Float.NEGATIVE_INFINITY, b).isEmpty() }?.minByOrNull { abs(it.line.y - line.y) }?.takeIf { abs(it.line.y - line.y) < line.height * 1.5f }
                ?: continue
            line.text(b, c).let { if (it.isNotEmpty()) owner.first += it }
            line.text(c, Float.POSITIVE_INFINITY).let { if (it.isNotEmpty()) owner.second += it }
        }
        dated.map { ScheduleDay(it.day, it.first.names(), it.second.names()) }.filter { it.first.isNotEmpty() || it.second.isNotEmpty() }
    }
    if (days.isEmpty()) throw UnreadableSchedule("No days were found. Use the team schedule with a date, a day and two columns of tasks.")
    if (days.distinctBy { it.day }.size != days.size) throw UnreadableSchedule("A day stands in this file twice. Check it before you import it.")
    return Schedule(names.first, names.second, days.sortedBy { it.day })
}

private fun List<String>.names(): List<String> = joinToString(" ").split(',').map(String::trim).filter { name -> name.any(Char::isLetterOrDigit) }

/** Names are compared by their letters and digits only. */
public fun scheduleKey(name: String): String = name.lowercase().filter(Char::isLetterOrDigit)

/** The client a short name means. None when it could be two. */
public fun matchClient(name: String, clients: List<ClientRef>): ClientRef? {
    val key = scheduleKey(name)
    if (key.isEmpty()) return null
    clients.firstOrNull { scheduleKey(it.name) == key }?.let { return it }
    clients.filter { key in scheduleKey(it.name) }.let { if (it.isNotEmpty()) return it.singleOrNull() }
    // "Sun toys" for "Sun Sun Toys": every word of the short name is there.
    val words = name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter(String::isNotEmpty)
    return clients.filter { client -> words.all { it in scheduleKey(client.name) } }.singleOrNull()
}

/** The person a column's head means. Letters can be left out of it. */
public fun matchPerson(name: String, people: List<Member>): Member? {
    val key = scheduleKey(name)
    if (key.isEmpty()) return null
    fun fits(whole: String): Boolean {
        var at = 0
        for (letter in whole) if (at < key.length && key[at] == letter) at++
        return at == key.length && whole.first() == key.first()
    }
    val firsts = people.filter { it.name.isNotBlank() }.associateWith { scheduleKey(it.name.trim().substringBefore(' ')) }.filterValues { it.isNotEmpty() }
    return firsts.entries.firstOrNull { it.value == key }?.key ?: firsts.entries.filter { fits(it.value) }.singleOrNull()?.key
}

public data class ScheduleRow(val id: Int, val day: Int, val date: LocalDate?, val first: List<String>, val second: List<String>)

/** A schedule on its way into the calendar: every row can still be changed before it is sent. */
public data class ScheduleImport(
    val id: String, val fileName: String, val month: YearMonth, val workTypeId: Int?, val firstPerson: Int?, val secondPerson: Int?, val rows: List<ScheduleRow>, val clients: List<ClientRef>,
    /** Clients picked by hand, by [scheduleKey]. */
    val chosen: Map<String, Int> = emptyMap(),
) {
    public fun client(name: String): ClientRef? = chosen[scheduleKey(name)]?.let { id -> clients.firstOrNull { it.id == id } } ?: matchClient(name, clients)

    private val names get() = rows.flatMap { it.first + it.second }
    public val count: Int get() = names.size
    public val unmatched: Int get() = names.count { client(it) == null }

    public fun moved(to: YearMonth): ScheduleImport = copy(month = to, rows = rows.map { it.copy(date = to.day(it.day)) })

    public val problem: String? get() {
        val usesFirst = rows.any { it.first.isNotEmpty() }
        val usesSecond = rows.any { it.second.isNotEmpty() }
        return when {
            count == 0 -> "There is no work in this schedule."
            count > 500 -> "At most 500 tasks can be added at once."
            workTypeId == null -> "The Design kind of work is missing in the calendar."
            usesFirst && firstPerson == null || usesSecond && secondPerson == null -> "Choose who each column belongs to."
            usesFirst && usesSecond && firstPerson == secondPerson -> "The two columns belong to two different people."
            unmatched > 0 -> if (unmatched == 1) "One name still needs its client." else "$unmatched names still need their client."
            rows.any { it.date == null } -> "One of the days does not exist in this month. Give it a date."
            rows.any { YearMonth.from(it.date) != month } -> "One of the dates is outside of the chosen month."
            else -> null
        }
    }

    internal fun body(): JsonObject {
        val tasks = rows.flatMap { row -> row.first.map { Triple(firstPerson, it, row.date) } + row.second.map { Triple(secondPerson, it, row.date) } }
        return JsonObject(mapOf(
            "import_id" to JsonPrimitive(id), "source_filename" to JsonPrimitive(fileName.take(255)), "target_month" to JsonPrimitive(month.toString()),
            "tasks" to JsonArray(tasks.map { (person, name, date) ->
                JsonObject(mapOf("user_id" to JsonPrimitive(person), "client_id" to JsonPrimitive(client(name)?.id), "work_type_id" to JsonPrimitive(workTypeId), "scheduled_date" to JsonPrimitive(date.toString())))
            }),
        ))
    }
}

/** An import of before. It can be taken back as a whole. */
@Serializable
public data class PastImport(
    val id: String,
    @SerialName("source_filename") val fileName: String = "",
    @SerialName("target_month") val month: String = "",
    @SerialName("created_count") val created: Int = 0,
    @SerialName("skipped_count") val skipped: Int = 0,
    @SerialName("removed_count") val removed: Int? = null,
    @SerialName("removed_at") val removedRaw: String? = null,
) {
    val isRemoved: Boolean get() = removedRaw != null
}
