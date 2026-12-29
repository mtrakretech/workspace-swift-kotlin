package com.violakrd.workspace.ui.brand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Html
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.graphics.PathParser
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.parts.Paper
import com.violakrd.workspace.ui.parts.initials
import com.violakrd.workspace.ui.theme.isArabic
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The monthly report as dark A4 sheets: for every client a first page with the numbers and three posts, and then nine
 * posts on each page. The same drawing is the preview on the screen and the print. Its measures are the website's.
 */
class MonthlyPaper(
    private val book: ReportBook, private val choice: ReportChoice, private val today: LocalDate, private val face: (isArabic: Boolean, isBold: Boolean) -> Typeface,
    private val logo: (ReportClient) -> Bitmap?, private val picture: (ReportPost) -> Bitmap?,
) : Paper(face) {
    class Sheet(val client: ReportClient?, val posts: List<ReportPost>, val isFirst: Boolean)

    val sheets: List<Sheet> = choice.clients(book).flatMap { client ->
        val posts = client.posts(choice, book.zone)
        listOf(Sheet(client, posts.take(FIRST), isFirst = true)) + posts.drop(FIRST).chunked(9).map { Sheet(client, it, isFirst = false) }
    }.ifEmpty { listOf(Sheet(null, emptyList(), isFirst = true)) }

    private val settings = book.settings
    private val left = px(68f)
    private val right = px(726f)
    private val foot = px(1043f)

    /** The website's sheet is 794 of its points wide, and a printed one 595. */
    private fun px(value: Float) = value * mm(210f) / 794f

    fun draw(canvas: Canvas, page: Int, width: Float, height: Float) = canvas.withSave {
        val scale = minOf(width / mm(210f), height / mm(297f))
        drawColor(BACK)
        translate((width - mm(210f) * scale) / 2, (height - mm(297f) * scale) / 2)
        scale(scale, scale)
        val sheet = sheets[page]
        if (sheet.isFirst) first(sheet) else more(sheet)
        drawLine(left, foot, right, foot, line())
        if (sheet.isFirst) write(words("Data checked " + (settings.checked?.format(checkedForm) ?: "—"), px(10.5f), SOFT), left, px(1062f), At.Start)
        else { viola(RectF(left, px(1057f), left + px(12f), px(1067f)), SOFT); write(words("Prepared by ${settings.agency}", px(10.5f), SOFT), left + px(18f), px(1062f), At.Start) }
        write(words("Page ${page + 1}", px(10.5f), SOFT), right, px(1062f), At.End)
    }

    private fun Canvas.first(sheet: Sheet) {
        val client = sheet.client
        val range = choice.period.range
        write(words(client?.name ?: settings.agency, px(17f), INK, isBold = true, most = right - left), left, px(76f), At.Start)
        write(words(if (client == null) "Client publication report · $range" else "${client.title} · $range", px(11f), SOFT, most = right - left), left, px(99f), At.Start)
        drawLine(left, px(120f), right, px(120f), line())
        write(words(choice.period.label, px(32f), INK, isBold = true, most = right - left), left, px(156f), At.Start)
        write(words("Content publication overview", px(15f), SOFT), left, px(188f), At.Start)
        if (client == null) { empty(RectF(left, px(220f), right, px(400f)), "Select at least one client to build this overview."); return }

        val hasNote = client.note.isNotBlank()
        // The three newest posts stand under the numbers, and this is as low as they may go.
        val posts = foot - px(16f) - if (sheet.posts.isEmpty()) px(80f) else card + px(META)
        var y = px(212f)
        val logos = px(if (hasNote) 84f else 120f)
        for ((middle, caption, name) in listOf(Triple(px(232.5f), "Client", client.name), Triple(px(561.5f), "Marketing and Technology Agency", settings.agency.lowercase().replaceFirstChar { it.uppercase() }.replace(Regex(" (\\p{L})")) { it.value.uppercase() }))) {
            write(words(caption, px(11f), SOFT), middle, y, At.Center)
            val frame = RectF(middle - px(150f), y + px(16f), middle + px(150f), y + px(16f) + logos)
            if (caption != "Client") viola(frame, 0xFFFFFFFF.toInt())
            else logo(client)?.let { picture(it, frame) } ?: write(words(initials(client.name), px(44f), GOLD, isBold = true), middle, frame.centerY(), At.Center)
            write(words(name, px(14f), INK, isBold = true, most = px(300f)), middle, frame.bottom + px(20f), At.Center)
        }
        y += logos + px(52f)
        if (!hasNote) {
            val row = RectF(left, y, right, y + px(30f))
            box(row, 7f)
            write(words(client.title, px(11f), INK, isBold = true, most = row.width() - px(24f)), left + px(12f), row.centerY(), At.Start)
            y = row.bottom + px(10f)
        }
        y = numbers(client, y) + px(10f)
        y = totals(sheet, y) + px(10f)
        if (hasNote) y = note(client.note, y, posts - px(10f)) + px(10f)
        if (sheet.posts.isEmpty()) empty(RectF(left, y, right, y + px(80f)), "No published posts in this date range.") else cards(sheet.posts, minOf(y, posts))
    }

    /** What was published beside what was promised. */
    private fun Canvas.numbers(client: ReportClient, from: Float): Float {
        val progress = book.progress(client, choice, today)
        val isWeekly = choice.period.isWeekly
        val month = java.time.YearMonth.from(choice.period.to ?: choice.period.from ?: today)
        val frame = RectF(left, from, right, from + px(222f))
        drawRoundRect(frame, px(12f), px(12f), outline(0xFF364048.toInt()))
        val start = left + px(18f)
        val second = left + (right - left) * .36f
        val third = left + (right - left) * .66f
        write(words(client.name, px(22f), INK, isBold = true, most = right - left - px(36f)), start, from + px(30f), At.Start)
        write(words(if (isWeekly) "Published and scheduled in the selected period" else "Posted this month · Monthly package for $month", px(12f), SOFT), start, from + px(57f), At.Start)
        val missing = if (isWeekly) "Unavailable" else "Not configured"
        val rows = listOf(
            Triple("Content", "Published", if (isWeekly) "Scheduled in Calendar" else "Monthly package"),
            Triple("Designs", "${progress.published.designs}", progress.promised?.let { "${it.designs}" } ?: missing), Triple("Reels", "${progress.published.reels}", progress.promised?.let { "${it.reels}" } ?: missing),
        )
        rows.forEachIndexed { place, (name, published, promised) ->
            val middle = from + px(88f) + place * px(40f)
            write(words(name, px(15f), INK, isBold = true), start, middle, At.Start)
            write(words(published, px(15f), INK, isBold = true), second, middle, At.Start)
            write(words(promised, px(15f), INK, isBold = true, most = right - px(18f) - third), third, middle, At.Start)
            drawLine(start, middle + px(20f), right - px(18f), middle + px(20f), line())
        }
        write(words("One carousel counts as one published design. Calendar counts use scheduled publication dates.", px(12f), SOFT, most = right - left - px(36f)), start, from + px(205f), At.Start)
        return frame.bottom
    }

    private fun Canvas.totals(sheet: Sheet, from: Float): Float {
        val posts = sheet.client?.posts(choice, book.zone).orEmpty()
        val reels = posts.count { it.kind == PostKind.Reel }
        val wide = (right - left - px(16f)) / 3
        listOf("DESIGN" to posts.size - reels, "REELS" to reels, "TOTAL POSTED" to posts.size).forEachIndexed { place, (name, count) ->
            val x = left + place * (wide + px(8f))
            box(RectF(x, from, x + wide, from + px(62f)), 10f)
            write(words(name, px(9f), SOFT, isBold = true, spacing = .04f), x + px(14f), from + px(19f), At.Start)
            write(words("$count", px(20f), INK, isBold = true), x + px(14f), from + px(42f), At.Start)
        }
        return from + px(62f)
    }

    /** The agency's own words. They get smaller until they fit between what is above and below them. */
    private fun Canvas.note(html: String, from: Float, to: Float): Float {
        val text = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).trim()
        val room = to - from - px(20f)
        if (text.isEmpty() || room < px(12f)) return from
        var size = 12f
        var layout: StaticLayout
        do {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; textSize = px(size); typeface = face(text.any(::isArabic), false) }
            layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, (right - left - px(36f)).toInt()).setLineSpacing(0f, 1.25f).setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR).build()
            size -= .5f
        } while (layout.height > room && size >= 6f)
        val lines = (0 until layout.lineCount).lastOrNull { layout.getLineBottom(it) <= room } ?: 0
        val height = layout.getLineBottom(lines).toFloat()
        val frame = RectF(left, from, right, from + height + px(20f))
        drawRoundRect(frame, px(4f), px(4f), fill(CARD))
        drawRect(left, from, left + px(3f), frame.bottom, fill(GOLD))
        withTranslation(left + px(18f), from + px(10f)) { clipRect(0f, 0f, right - left, height); layout.draw(this) }
        return frame.bottom
    }

    private fun Canvas.more(sheet: Sheet) {
        val client = sheet.client ?: return
        val picture = logo(client)
        if (picture != null) picture(picture, RectF(left, px(66f), left + px(36f), px(102f)))
        val x = if (picture == null) left else left + px(46f)
        write(words(client.title, px(25f), INK, isBold = true, most = right - x), x, px(84f), At.Start)
        write(words(choice.period.range, px(11f), SOFT), left, px(116f), At.Start)
        drawLine(left, px(138f), right, px(138f), line())
        cards(sheet.posts, px(156f))
    }

    private val card = (right - left - px(30f)) / 3
    private fun Canvas.cards(posts: List<ReportPost>, from: Float) = posts.forEachIndexed { place, post ->
        val x = left + place % 3 * (card + px(15f))
        val y = from + place / 3 * (card + px(META) + px(15f))
        val frame = RectF(x, y, x + card, y + card + px(META))
        withSave {
            clipPath(Path().apply { addRoundRect(frame, px(12f), px(12f), Path.Direction.CW) })
            drawRect(frame, fill(CARD))
            val media = RectF(x, y, x + card, y + card)
            val shown = picture(post)
            if (shown == null) write(words("Preview unavailable", px(11f), SOFT), media.centerX(), media.centerY(), At.Center) else picture(shown, media)
            val middle = y + card + px(META) / 2
            post.time?.let { write(words(it.atZone(book.zone).format(dayForm), px(11.5f), SOFT, isBold = true), x + px(10f), middle, At.Start) }
            write(words(post.type, px(9.5f), SOFT), x + card - px(10f), middle, At.End)
        }
    }

    private fun Canvas.box(frame: RectF, round: Float) { drawRoundRect(frame, px(round), px(round), fill(CARD)); drawRoundRect(frame, px(round), px(round), outline(LINE)) }
    private fun Canvas.empty(frame: RectF, text: String) {
        drawRoundRect(frame, px(14f), px(14f), fill(CARD))
        drawRoundRect(frame, px(14f), px(14f), outline(0xFF39414B.toInt()).apply { pathEffect = DashPathEffect(floatArrayOf(px(4f), px(3f)), 0f) })
        write(words(text, px(13f), SOFT, most = frame.width() - px(40f)), frame.centerX(), frame.centerY(), At.Center)
    }
    private fun Canvas.viola(frame: RectF, color: Int) = withSave {
        val scale = minOf(frame.width() / 520.04f, frame.height() / 418.21f)
        translate(frame.centerX() - 260.02f * scale, frame.centerY() - 209.1f * scale)
        scale(scale, scale)
        for (one in mark) drawPath(one, fill(color))
    }
    private fun outline(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = px(1f) }
    private fun line() = outline(LINE)

    private companion object {
        const val FIRST = 3
        const val META = 34f
        const val BACK = 0xFF101418.toInt()
        const val CARD = 0xFF191D21.toInt()
        const val LINE = 0xFF2B3037.toInt()
        const val INK = 0xFFF3F1E9.toInt()
        const val SOFT = 0xFFA5A8B2.toInt()
        const val GOLD = 0xFFEFE7BC.toInt()
        val dayForm: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH)
        val checkedForm: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
        val mark: List<Path> by lazy {
            listOf("M520.04 43.31v208.34L261.06 418.21 0 251.65V43.31l123.41 81.01v71.3l137.65 89.8 136.54-89.8v-71.3Z", "M397.6 0v124.32l-136.54 90.36-137.65-90.36V0l137.65 86.62Z").map(PathParser::createPathFromPathData)
        }
    }
}
