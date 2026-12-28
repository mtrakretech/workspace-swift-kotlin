package com.violakrd.workspace.ui.calendar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import androidx.core.graphics.PathParser
import androidx.core.graphics.toColorInt
import androidx.core.graphics.withSave
import com.violakrd.workspace.core.PrintedDay
import com.violakrd.workspace.core.PrintedMonth
import com.violakrd.workspace.ui.theme.isArabic
import java.time.YearMonth

/** One client's month on an A4 sheet, in the two layouts of the website. The sizes are its millimetres and points. */
class MonthPaper(private val typeface: (isArabic: Boolean, isBold: Boolean) -> Typeface, private val logos: Map<Int, Bitmap> = emptyMap()) {
    private enum class At { Start, Center, End }

    fun draw(canvas: Canvas, sheet: PrintedMonth, isPortrait: Boolean, width: Float, height: Float) = canvas.withSave {
        val (paperWidth, paperHeight) = if (isPortrait) 210f to 297f else 297f to 210f
        val scale = minOf(width / mm(paperWidth), height / mm(paperHeight))
        translate((width - mm(paperWidth) * scale) / 2, (height - mm(paperHeight) * scale) / 2)
        scale(scale, scale)
        if (isPortrait) portrait(this, sheet) else landscape(this, sheet)
    }

    private fun landscape(canvas: Canvas, sheet: PrintedMonth) = with(canvas) {
        val ink = 0xFF111111.toInt()
        val left = mm(8 + 4.2f)
        val right = mm(297 - 8 - 4.2f)
        val top = mm(8 + 3.8f)
        val bottom = mm(210 - 8 - 3.2f)
        val heading = words(sheet.heading, 30f, ink)
        val title = words(sheet.client.name, 32f, ink, most = right - left - heading.width - mm(8f))
        write(title, left, top + 16, At.Start)
        write(heading, right, top + 16, At.End)
        val footer = bottom - 6
        write(words("${sheet.designs} Design", 11f, ink), left, footer, At.Start)
        write(words("${sheet.reels} Reel", 11f, ink), left + words("${sheet.designs} Design", 11f, ink).width + mm(7f), footer, At.Start)
        write(words("@violakrd", 11f, ink), (left + right) / 2, footer, At.Center)
        write(words("Viola Agency", 11f, ink), right, footer, At.End)

        val from = top + 32 + mm(3.4f)
        val to = bottom - 12 - mm(3.4f)
        val head = mm(7.2f)
        val cell = (right - left) / 7
        val weeks = sheet.weeks
        val row = (to - from - head) / weeks.size
        listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday").forEachIndexed { place, day -> write(words(day, 10.5f, ink), left + cell * (place + 0.5f), from + head / 2, At.Center) }
        weeks.forEachIndexed { week, days ->
            days.forEachIndexed { place, day ->
                val x = left + cell * place
                val y = from + head + row * week
                val isInside = YearMonth.from(day) == sheet.month
                write(words("${day.dayOfMonth}", 11f, if (isInside) ink else 0xFFB7B7B7.toInt()), x + mm(2.2f), y + mm(2.1f) + 5.5f, At.Start)
                val labels = if (isInside) sheet.days[day]?.labels.orEmpty() else emptyList()
                val step = 21f + mm(4f)
                val middle = y + (mm(2.1f) + 11 + row - mm(2.1f)) / 2
                labels.forEachIndexed { index, label -> write(words(label, 21f, ink, isBold = true, spacing = -0.03f), x + cell / 2, middle + (index - (labels.size - 1) / 2f) * step, At.Center) }
            }
        }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeWidth = 0.75f }
        for (place in 0..7) drawLine(left + cell * place, from, left + cell * place, to, line)
        for (y in listOf(from) + (0..weeks.size).map { from + head + row * it }) drawLine(left, y, right, y, line)
    }

    private fun portrait(canvas: Canvas, sheet: PrintedMonth) = with(canvas) {
        val primary = color(sheet.client.primaryColor, "#0F3F35")
        val accent = color(sheet.client.accentColor, "#FFD22E")
        val reel = color(sheet.client.reelColor, "#FF3366")
        val text = color(sheet.client.textColor, "#FFFFFF")
        val left = mm(13f)
        val width = mm(184f)

        // The client, with the logo and the name in the middle of the pill.
        val pill = RectF(left, mm(18f), left + width, mm(53f))
        drawRoundRect(pill, mm(17.5f), mm(17.5f), fill(primary))
        val name = sheet.client.name.trim()
        val size = when (name.length) { in 0..10 -> 52f; in 11..16 -> 38f; in 17..22 -> 31f; in 23..30 -> 25f; in 31..40 -> 20f; else -> 16f }
        val title = words(name, size, text, most = mm(121f))
        val logo = sheet.client.id?.let(logos::get)
        val start = pill.centerX() - (mm(27f + 10f) + title.width) / 2
        val frame = RectF(start, pill.centerY() - mm(11f), start + mm(27f), pill.centerY() + mm(11f))
        if (logo != null) picture(logo, frame) else write(words(name.take(1).uppercase().ifEmpty { "C" }, 16f, text), frame.centerX(), frame.centerY(), At.Center)
        write(title, start + mm(37f), pill.centerY(), At.Start)

        // The month's shape: a sheet with a step, and the month's name in the step.
        val top = mm(60f)
        val bottom = mm(252f)
        withSave {
            translate(left, top)
            scale(width / 184, (bottom - top) / 187)
            drawPath(path("M0 16 C0 7 7 0 16 0 H72 C79.7 0 86 6.3 86 14 V22 C86 29.7 92.3 36 100 36 H166 C176 36 184 44 184 54 V169 C184 179 176 187 166 187 H18 C8 187 0 179 0 169 Z"), fill(primary))
        }
        write(words("%02d".format(java.util.Locale.ROOT, sheet.month.monthValue), 49f, text), left + mm(13f), top + mm(18f) + 24, At.Start)
        val named = RectF(left + width - mm(88f), top, left + width, top + mm(26f))
        drawRoundRect(named, mm(13f), mm(13f), fill(accent))
        write(words(sheet.monthName, 43f, primary, most = mm(68f)), named.centerX(), named.centerY(), At.Center)

        val inner = left + mm(11f)
        val step = (width - mm(22f) + mm(3f)) / 7
        val cell = step - mm(3f)
        fun column(place: Int) = inner + step * place + cell / 2
        val weekdays = top + mm(63f)
        listOf("SU", "MO", "TU", "WE", "TH", "FR", "SA").forEachIndexed { place, day -> write(words(day, 15f, faded(text, if (place == 5) 0.2f else 1f)), column(place), weekdays + 7.5f, At.Center) }
        val days = weekdays + 15 + mm(10f)
        val row = (bottom - mm(12f) - days + mm(1.6f)) / sheet.weeks.size
        sheet.weeks.forEachIndexed { week, dates ->
            dates.forEachIndexed { place, date ->
                if (YearMonth.from(date) != sheet.month) return@forEachIndexed
                val x = column(place)
                val y = days + row * week + (row - mm(1.6f)) / 2
                val number = "${date.dayOfMonth}"
                val calm = if (place == 5) 0.18f else 1f
                val mark = sheet.days[date]?.mark
                val circle = when (mark) { PrintedDay.Mark.Reel -> reel; PrintedDay.Mark.Design -> accent; PrintedDay.Mark.Cgi -> "#F97316".toColorInt(); else -> null }
                if (circle == null) write(words(number, 32f, faded(if (mark == PrintedDay.Mark.Production) production else text, calm)), x, y, At.Center)
                else {
                    drawCircle(x, y, mm(5.9f), fill(faded(circle, calm)))
                    write(words(number, 16.5f, faded(if (mark == PrintedDay.Mark.Design) primary else text, calm)), x, y, At.Center)
                }
            }
        }

        val foot = mm(280f)
        val legend = listOf(production to "Production Day", accent to "${sheet.designs} Design", reel to "${sheet.reels} Reel")
        legend.forEachIndexed { place, (dot, label) ->
            val y = foot - mm(2.5f) - mm(7.2f) * (legend.lastIndex - place)
            drawCircle(left + mm(2.5f), y, mm(2.5f), fill(dot))
            write(words(label, 8f, 0xFF282828.toInt(), isBold = true), left + mm(8f), y, At.Start)
        }
        val center = left + width / 2
        val brand = words("VIOLA", 21f, primary)
        val lockup = center - (mm(13.8f + 3.2f) + brand.width) / 2
        val middle = foot - mm(12f)
        withSave {
            val scale = minOf(mm(13.8f) / 520.04f, mm(10f) / 418.21f)
            translate(lockup + (mm(13.8f) - 520.04f * scale) / 2, middle - 418.21f * scale / 2)
            scale(scale, scale)
            drawPath(path("M520.04,43.31v208.34l-258.98,166.56L0,251.65V43.31c17.27,11.34,108.33,71.11,123.41,81.01v71.3l137.65,89.8,136.54-89.8v-71.3c22.04-14.57,99.12-65.58,122.45-81.01Z"), fill(primary))
            drawPath(path("M397.6 .02 L397.6 124.32 261.06 214.68 123.41 124.32 123.41 0 261.06 86.62 Z"), fill(primary))
        }
        write(brand, lockup + mm(17f), middle, At.Start)
        write(words("Marketing and Technology Agency", 9.2f, primary), center, middle + mm(8.6f), At.Center)
    }

    private class Line(val text: String, val paint: TextPaint) { val width = paint.measureText(text) }

    /** A line of text that gets smaller until it fits into [most]. */
    private fun words(text: String, size: Float, color: Int, isBold: Boolean = false, most: Float = Float.MAX_VALUE, spacing: Float = 0f): Line {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
        paint.typeface = typeface(text.any(::isArabic), isBold)
        paint.textSize = size
        paint.color = color
        paint.letterSpacing = spacing
        val width = paint.measureText(text)
        if (width > most) paint.textSize = size * most / width
        return Line(text, paint)
    }

    private fun Canvas.write(line: Line, x: Float, middle: Float, at: At) {
        val metrics = line.paint.fontMetrics
        val from = when (at) { At.Start -> x; At.Center -> x - line.width / 2; At.End -> x - line.width }
        drawText(line.text, from, middle - (metrics.ascent + metrics.descent) / 2, line.paint)
    }

    private fun Canvas.picture(picture: Bitmap, frame: RectF) {
        val scale = minOf(frame.width() / picture.width, frame.height() / picture.height)
        val width = picture.width * scale / 2
        val height = picture.height * scale / 2
        drawBitmap(picture, null, RectF(frame.centerX() - width, frame.centerY() - height, frame.centerX() + width, frame.centerY() + height), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun path(data: String): Path = PathParser.createPathFromPathData(data)
    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun faded(color: Int, part: Float) = Color.argb((255 * part).toInt(), Color.red(color), Color.green(color), Color.blue(color))
    private fun color(value: String?, usual: String) = (value?.takeIf { Regex("#[0-9A-Fa-f]{6}").matches(it) } ?: usual).toColorInt()
    private val production = "#8E8E8E".toColorInt()

    companion object {
        /** Paper is measured in points here, 72 to an inch. */
        fun mm(value: Float): Float = value * 72 / 25.4f
    }
}
