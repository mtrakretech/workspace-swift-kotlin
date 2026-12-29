package com.violakrd.workspace.ui.reports

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.violakrd.workspace.core.ReportPage
import com.violakrd.workspace.ui.parts.Paper

/** The two printed sheets of Reports: the numbers of every client, or only what each package holds. */
class ReportPaper(
    private val report: ReportPage, private val isPackages: Boolean, typeface: (isArabic: Boolean, isBold: Boolean) -> Typeface, private val logos: Map<Int, Bitmap> = emptyMap(),
    rows: List<ReportPage.Package> = report.printedPackages,
) : Paper(typeface) {
    private val ink = 0xFF191919.toInt()
    private val left = mm(14f)
    private val right = mm(196f)
    private val row = if (isPackages) mm(13f) else mm(8f)
    private val head = if (isPackages) mm(42f) else mm(70f)
    private val bottom = mm(279f)

    /** The first page also carries the title, so fewer rows fit on it. */
    private val parts: List<List<ReportPage.Package>> = buildList {
        var rest = rows
        val first = ((bottom - head) / row).toInt() - 1
        val others = ((bottom - mm(18f)) / row).toInt() - 1
        add(rest.take(first))
        rest = rest.drop(first)
        while (rest.isNotEmpty()) { add(rest.take(others)); rest = rest.drop(others) }
    }
    val pages: Int get() = parts.size

    fun draw(canvas: Canvas, page: Int, width: Float, height: Float) = canvas.onA4(isPortrait = true, width, height) {
        var y = mm(18f)
        if (page == 0) { title(this); y = head }
        val columns = if (isPackages) listOf("Designs" to 0.73f, "Reels" to 0.91f) else listOf("Designs" to 0.45f, "Reels" to 0.6f, "Stories" to 0.75f, "Coverage" to 0.9f)
        val at = if (isPackages) At.Center else At.Start
        fun x(part: Float) = left + (right - left) * part
        val line = Paint().apply { color = 0xFFCCCCCC.toInt(); strokeWidth = 0.75f }
        write(words("Client", 9f, ink, isBold = true), left + mm(2f), y + row / 2, At.Start)
        for ((name, place) in columns) write(words(name, 9f, ink, isBold = true), x(place), y + row / 2, at)
        drawLine(left, y + row, right, y + row, line)
        for (client in parts[page]) {
            y += row
            val middle = y + row / 2
            val name = words(client.name, 9f, ink, isBold = true, most = x(if (isPackages) 0.6f else 0.42f) - left - if (isPackages) mm(13f) else mm(2f))
            if (isPackages) {
                val frame = RectF(left + mm(2f), middle - mm(4.5f), left + mm(11f), middle + mm(4.5f))
                val logo = logos[client.id]
                if (logo != null) picture(logo, frame) else write(words(client.name.take(2).uppercase(), 9f, ink), frame.centerX(), middle, At.Center)
                write(name, left + mm(13f), middle, At.Start)
            } else write(name, left + mm(2f), middle, At.Start)
            val values = if (isPackages) listOf("${client.designs.quota}", "${client.reels.quota}")
            else listOf(client.designs, client.reels, client.stories).map { "${it.scheduled} / ${it.quota}" } + if (client.hasPackage) "${client.progress}%" else "—"
            values.forEachIndexed { place, value -> write(words(value, 9f, ink), x(columns[place].second), middle, at) }
            drawLine(left, y + row, right, y + row, line)
        }
        if (parts[page].isEmpty()) write(words("No active clients match these filters.", 10f, ink), left, y + row * 1.6f, At.Start)
        if (page == pages - 1 && !isPackages) write(words("Counts shown against package targets. Reel coverage includes saved production recordings.", 9f, ink), left, minOf(y + row + mm(8f), mm(285f)), At.Start)
    }

    private fun title(canvas: Canvas) = with(canvas) {
        if (isPackages) {
            write(words("Viola Client package", 20f, ink, isBold = true), left, mm(20f), At.Start)
            write(words(report.packageMonth, 11f, ink), left, mm(29f), At.Start)
            return@with
        }
        write(words("VIOLA WORKSPACE / CLIENT REPORT", 8.5f, ink), left, mm(17f), At.Start)
        write(words("Design & Video Report", 25f, ink, isBold = true), left, mm(26f), At.Start)
        write(words(report.packageMonth, 10f, ink), left, mm(36f), At.Start)
        drawRect(left, mm(42f), right, mm(42f) + 2.25f, fill(0xFF9B7D42.toInt()))
        val summary = "Designs: ${report.designs.completed} completed / ${report.designs.planned} total · Reels: ${report.reels.completed} posted / ${report.reels.planned} planned"
        write(words(summary, 10f, ink), left, mm(50f), At.Start)
        write(words("Client breakdown", 15f, ink, isBold = true), left, mm(61f), At.Start)
    }
}
