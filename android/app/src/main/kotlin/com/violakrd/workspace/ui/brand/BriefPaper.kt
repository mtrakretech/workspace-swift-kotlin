package com.violakrd.workspace.ui.brand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.graphics.withTranslation
import com.violakrd.workspace.core.LogoBrief
import com.violakrd.workspace.core.sections
import com.violakrd.workspace.ui.parts.Clock
import com.violakrd.workspace.ui.parts.Paper
import com.violakrd.workspace.ui.theme.isArabic
import java.time.Instant

/** A brief on as many A4 sheets as its answers need. */
class BriefPaper(heading: String, name: String, sent: Instant?, parts: List<Pair<String, List<Pair<String, String?>>>>, pictures: List<Bitmap>, private val face: (isArabic: Boolean, isBold: Boolean) -> Typeface) : Paper(face) {
    constructor(brief: LogoBrief, pictures: List<Bitmap>, face: (isArabic: Boolean, isBold: Boolean) -> Typeface) :
        this("VIOLA AGENCY / LOGO DESIGN BRIEF", brief.data.brandNameEnglish.ifBlank { "Untitled brand" }, brief.sentAt, brief.data.sections(), pictures, face)

    private class Piece(val height: Float, val draw: Canvas.(y: Float) -> Unit)

    private val ink = 0xFF191919.toInt()
    private val soft = 0xFF6B665C.toInt()
    private val left = mm(16f)
    private val right = mm(194f)
    private val answers = mm(68f)
    private val top = mm(18f)
    private val bottom = mm(280f)
    private val sheets: List<List<Pair<Float, Piece>>>
    val pages: Int get() = sheets.size

    init {
        val pieces = buildList<Piece> {
            add(Piece(mm(34f)) { y ->
                write(words(heading, 8.5f, soft), left, y, At.Start)
                write(words(name, 26f, ink, isBold = true, most = right - left), left, y + mm(11f), At.Start)
                sent?.let { write(words("Submitted on ${Clock.local(it).format(Clock.day)}, ${Clock.local(it).format(Clock.time)} (Baghdad)", 9.5f, soft), left, y + mm(20f), At.Start) }
                drawRect(left, y + mm(26f), right, y + mm(26f) + 2f, this@BriefPaper.fill(0xFF9B7D42.toInt()))
            })
            for ((title, rows) in parts) {
                val first = rows.flatMap { (name, value) -> row(name, value) }
                // A title never stands alone at the end of a sheet.
                add(Piece(mm(13f) + first.first().height) { y -> write(words(title, 13f, ink, isBold = true), left, y + mm(6f), At.Start); first.first().draw(this, y + mm(13f)) })
                addAll(first.drop(1))
            }
            for (pair in pictures.chunked(2)) add(Piece(mm(72f)) { y ->
                pair.forEachIndexed { place, one -> val x = left + place * (right - left + mm(4f)) / 2; picture(one, RectF(x, y + mm(4f), x + (right - left - mm(4f)) / 2, y + mm(70f))) }
            })
        }
        sheets = buildList {
            var sheet = mutableListOf<Pair<Float, Piece>>()
            var y = top
            for (piece in pieces) {
                if (y + piece.height > bottom && sheet.isNotEmpty()) { add(sheet); sheet = mutableListOf(); y = top }
                sheet += y to piece
                y += piece.height
            }
            add(sheet)
        }
    }

    /** An answer, in parts of [MOST_LINES] lines so that a long one can go on on the next sheet. */
    private fun row(name: String, value: String?): List<Piece> {
        val text = value ?: "Not provided"
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face(text.any(::isArabic), false); textSize = 10.5f; color = if (value == null) soft else ink }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, (right - answers).toInt()).setLineSpacing(2f, 1f).setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        return (0 until layout.lineCount step MOST_LINES).map { line ->
            val from = layout.getLineTop(line)
            val height = layout.getLineBottom(minOf(line + MOST_LINES, layout.lineCount) - 1) - from
            val isEnd = line + MOST_LINES >= layout.lineCount
            Piece(height + if (isEnd) mm(4.5f) else 0f) { y ->
                if (line == 0) write(words(name, 9.5f, soft, most = answers - left - mm(4f)), left, y + mm(3f), At.Start)
                withTranslation(answers, y) { clipRect(0f, 0f, right - answers, height.toFloat()); translate(0f, -from.toFloat()); layout.draw(this) }
                if (isEnd) drawLine(left, y + height + mm(2.2f), right, y + height + mm(2.2f), Paint().apply { color = 0xFFE3DFD6.toInt(); strokeWidth = .6f })
            }
        }
    }

    fun draw(canvas: Canvas, page: Int, width: Float, height: Float) = canvas.onA4(isPortrait = true, width, height) {
        for ((y, piece) in sheets[page]) piece.draw(this, y)
        write(words("${page + 1} / $pages", 8.5f, soft), right, mm(289f), At.End)
    }

    private companion object { const val MOST_LINES = 12 }
}
