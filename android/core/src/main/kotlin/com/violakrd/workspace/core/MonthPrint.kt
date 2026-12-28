package com.violakrd.workspace.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** What one day of a printed month shows. */
public data class PrintedDay(val designs: Int = 0, val reels: Int = 0, val production: Int = 0, val cgi: Int = 0) {
    public enum class Mark { Reel, Design, Cgi, Production }

    /** The words on the landscape sheet. */
    public val labels: List<String> get() = listOfNotNull("POST".takeIf { designs > 0 }, "REEL".takeIf { reels > 0 })
    /** The one circle on the portrait sheet. */
    public val mark: Mark? get() = when {
        reels > 0 -> Mark.Reel
        designs > 0 -> Mark.Design
        cgi > 0 -> Mark.Cgi
        production > 0 -> Mark.Production
        else -> null
    }
}

/** One client's month on paper. */
public data class PrintedMonth(val client: ClientRef, val month: YearMonth, val person: String?, val days: Map<LocalDate, PrintedDay>) {
    public val designs: Int = days.values.sumOf { it.designs }
    public val reels: Int = days.values.sumOf { it.reels }
    public val monthName: String get() = month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    public val heading: String get() = "$monthName ${month.year}" + (person?.let { " - $it" } ?: "")

    /** Whole weeks from Sunday, with the days before and after the month. */
    public val weeks: List<List<LocalDate>> get() {
        val first = month.atDay(1)
        val start = first.minusDays((first.dayOfWeek.value % 7).toLong())
        return generateSequence(start) { it.plusDays(7) }.takeWhile { !it.isAfter(month.atEndOfMonth()) }.map { week -> List(7) { week.plusDays(it.toLong()) } }.toList()
    }
}

/** A sheet for every client with posts in this month, or for [only] one client whether there is work or not. */
public fun CalendarPage.printed(only: ClientRef? = null): List<PrintedMonth> {
    val month = YearMonth.of(year, this.month)
    val mine = entries.values.flatten().filter { it.client?.id != null }.mapNotNull { entry -> parseWorkspaceDay(entry.dayRaw)?.takeIf { YearMonth.from(it) == month }?.let { it to entry } }
    val person = employees.firstOrNull { it.id == selectedUserId }?.name?.takeIf { canFilterOverview }
    fun sheet(client: ClientRef): PrintedMonth {
        val work = mine.filter { (_, entry) -> entry.client?.id == client.id }
        // The colours for printing come with the chosen client or with the work, not with the plain list.
        val known = listOfNotNull(previewClient?.takeIf { it.id == client.id }, client) + work.mapNotNull { (_, entry) -> entry.client }
        val whole = client.copy(
            mainLogoUrl = known.firstNotNullOfOrNull { it.mainLogoUrl }, primaryColor = known.firstNotNullOfOrNull { it.primaryColor },
            accentColor = known.firstNotNullOfOrNull { it.accentColor }, reelColor = known.firstNotNullOfOrNull { it.reelColor }, textColor = known.firstNotNullOfOrNull { it.textColor },
        )
        return PrintedMonth(whole, month, person, work.groupBy({ it.first }, { it.second }).mapValues { (_, all) ->
            val posts = all.filter { it.phase == TaskPhase.Post }
            val reels = posts.count { it.isReel }
            PrintedDay(posts.size - reels, reels, all.count { it.phase == TaskPhase.Production }, all.count { it.phase == TaskPhase.Cgi })
        })
    }
    if (only != null) return listOf(sheet(only))
    val listed = clients.ifEmpty { mine.mapNotNull { (_, entry) -> entry.client }.distinctBy { it.id } }
    return listed.map(::sheet).filter { it.designs + it.reels > 0 }
}

private val CalendarEntry.isReel: Boolean get() {
    val slug = workType?.slug.orEmpty().lowercase()
    return "reel" in slug || "post" !in slug && "reel" in workType?.name.orEmpty().lowercase()
}
