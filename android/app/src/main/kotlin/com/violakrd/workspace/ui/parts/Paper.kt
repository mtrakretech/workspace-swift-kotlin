package com.violakrd.workspace.ui.parts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import android.text.TextPaint
import androidx.core.graphics.withSave
import com.violakrd.workspace.ui.theme.isArabic
import java.io.FileOutputStream
import java.io.IOException

/** Drawing on an A4 sheet. It is measured in points, 72 to an inch, whatever the printer makes of it. */
abstract class Paper(private val typeface: (isArabic: Boolean, isBold: Boolean) -> Typeface) {
    protected enum class At { Start, Center, End }

    protected fun Canvas.onA4(isPortrait: Boolean, width: Float, height: Float, draw: Canvas.() -> Unit) = withSave {
        val (paperWidth, paperHeight) = if (isPortrait) 210f to 297f else 297f to 210f
        val scale = minOf(width / mm(paperWidth), height / mm(paperHeight))
        translate((width - mm(paperWidth) * scale) / 2, (height - mm(paperHeight) * scale) / 2)
        scale(scale, scale)
        draw()
    }

    protected fun mm(value: Float): Float = value * 72 / 25.4f
    protected fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    protected class Line(val text: String, val paint: TextPaint) { val width = paint.measureText(text) }

    /** A line of text that gets smaller until it fits into [most]. */
    protected fun words(text: String, size: Float, color: Int, isBold: Boolean = false, most: Float = Float.MAX_VALUE, spacing: Float = 0f): Line {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
        paint.typeface = typeface(text.any(::isArabic), isBold)
        paint.textSize = size
        paint.color = color
        paint.letterSpacing = spacing
        val width = paint.measureText(text)
        if (width > most) paint.textSize = size * most / width
        return Line(text, paint)
    }

    protected fun Canvas.write(line: Line, x: Float, middle: Float, at: At) {
        val metrics = line.paint.fontMetrics
        val from = when (at) { At.Start -> x; At.Center -> x - line.width / 2; At.End -> x - line.width }
        drawText(line.text, from, middle - (metrics.ascent + metrics.descent) / 2, line.paint)
    }

    protected fun Canvas.picture(picture: Bitmap, frame: RectF) {
        val scale = minOf(frame.width() / picture.width, frame.height() / picture.height)
        val width = picture.width * scale / 2
        val height = picture.height * scale / 2
        drawBitmap(picture, null, RectF(frame.centerX() - width, frame.centerY() - height, frame.centerX() + width, frame.centerY() + height), Paint(Paint.FILTER_BITMAP_FLAG))
    }
}

/** Opens the phone's own print screen, where the pages can also be saved as a PDF. */
fun Context.printPages(name: String, isPortrait: Boolean, count: Int, draw: (canvas: Canvas, page: Int, width: Float, height: Float) -> Unit) {
    val size = if (isPortrait) PrintAttributes.MediaSize.ISO_A4 else PrintAttributes.MediaSize.ISO_A4.asLandscape()
    val wishes = PrintAttributes.Builder().setMediaSize(size).setMinMargins(PrintAttributes.Margins.NO_MARGINS).setColorMode(PrintAttributes.COLOR_MODE_COLOR).build()
    getSystemService(PrintManager::class.java)?.print(name, Printer(this, name, count, draw), wishes)
}

private class Printer(private val context: Context, private val name: String, private val count: Int, private val draw: (Canvas, Int, Float, Float) -> Unit) : PrintDocumentAdapter() {
    private var attributes: PrintAttributes? = null

    override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, answer: LayoutResultCallback, extras: Bundle?) {
        if (cancel?.isCanceled == true) return answer.onLayoutCancelled()
        attributes = new
        answer.onLayoutFinished(PrintDocumentInfo.Builder("$name.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(count).build(), old != new)
    }

    override fun onWrite(pages: Array<out PageRange>, target: ParcelFileDescriptor, cancel: CancellationSignal?, answer: WriteResultCallback) {
        val document = PrintedPdfDocument(context, attributes ?: return answer.onWriteFailed(null))
        try {
            for (place in 0 until count) {
                if (pages.none { place in it.start..it.end }) continue
                if (cancel?.isCanceled == true) return answer.onWriteCancelled()
                val page = document.startPage(place)
                draw(page.canvas, place, page.info.pageWidth.toFloat(), page.info.pageHeight.toFloat())
                document.finishPage(page)
            }
            FileOutputStream(target.fileDescriptor).use(document::writeTo)
            answer.onWriteFinished(pages)
        } catch (_: IOException) {
            answer.onWriteFailed("The pages could not be made.")
        } finally {
            document.close()
        }
    }
}
