package com.violakrd.workspace.ui.notes

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import com.violakrd.workspace.ui.theme.Icons
import java.io.ByteArrayOutputStream
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

enum class SketchTool(val icon: ImageVector) {
    Pen(Icons.Pencil), Marker(Icons.Marker), Eraser(Icons.Eraser), Line(Icons.Minus), Arrow(Icons.Arrow), Rectangle(Icons.Square), Ellipse(Icons.Circle);
    val isFree: Boolean get() = this == Pen || this == Marker || this == Eraser
}

/** A drawing over a note, as wide as the page. It is kept as one PNG, as on the website. */
@Stable
class Sketch {
    var tool by mutableStateOf(SketchTool.Pen)
    var color by mutableStateOf(Color(0xFFF4E8BE))
    var width by mutableIntStateOf(4)
    /** Goes up with every new stroke, so the page is drawn again. */
    var version by mutableIntStateOf(0)
        private set
    private var picture: Bitmap? by mutableStateOf(null)
    private var live: Path? = null
    private var livePaint: Paint? = null
    /** The address the picture was read from or written to last. */
    var written: String? = null
        private set
    /** Height of the drawing for each point of its width. */
    val ratio: Float get() = picture?.let { it.height / it.width.toFloat() } ?: 0f

    fun show(address: String?, decoded: Bitmap?) {
        written = address
        picture = decoded
        live = null
        version++
    }

    private fun page(pageWidth: Float, density: Float, bottom: Float): Bitmap {
        val old = picture
        val width = old?.width ?: (pageWidth / density * 2).toInt().coerceIn(1, 1600)
        val needed = ceil(bottom * width / pageWidth).toInt().coerceIn(1, HIGHEST)
        if (old != null && old.height >= needed) return old
        // Grows downwards in steps, and what is drawn already never changes its place.
        val new = Bitmap.createBitmap(width, maxOf(needed, ((needed + 599) / 600 * 600).coerceAtMost(HIGHEST)), Bitmap.Config.ARGB_8888)
        old?.let { android.graphics.Canvas(new).drawBitmap(it, 0f, 0f, null) }
        picture = new
        return new
    }

    inner class Stroke(private val pageWidth: Float, private val density: Float, private val from: Offset, chosen: SketchTool = tool, ink: Color = color) {
        private val path = Path()
        private var last = from
        private val tool = chosen
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = ink.toArgb()
            strokeWidth = width * density * when (tool) { SketchTool.Marker -> 3f; SketchTool.Eraser -> 4f; else -> 1f }
            if (tool == SketchTool.Marker) alpha = 89
            if (tool == SketchTool.Eraser) xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }

        init {
            path.moveTo(from.x, from.y)
            // A single touch leaves a dot.
            path.lineTo(from.x + 0.1f, from.y)
            if (tool != SketchTool.Eraser) { live = path; livePaint = paint } else erase(from)
            version++
        }

        private fun erase(to: Offset) {
            val old = picture ?: return
            val scale = old.width / pageWidth
            android.graphics.Canvas(old).run { scale(scale, scale); drawLine(last.x, last.y, to.x + 0.1f, to.y, paint) }
        }

        fun move(to: Offset) {
            when (tool) {
                SketchTool.Eraser -> erase(to)
                SketchTool.Pen, SketchTool.Marker -> path.quadTo(last.x, last.y, (last.x + to.x) / 2, (last.y + to.y) / 2)
                else -> shape(to)
            }
            last = to
            version++
        }

        private fun shape(to: Offset) {
            path.reset()
            val box = RectF(minOf(from.x, to.x), minOf(from.y, to.y), maxOf(from.x, to.x), maxOf(from.y, to.y))
            when (tool) {
                SketchTool.Rectangle -> path.addRect(box, Path.Direction.CW)
                SketchTool.Ellipse -> path.addOval(box, Path.Direction.CW)
                else -> {
                    path.moveTo(from.x, from.y); path.lineTo(to.x, to.y)
                    if (tool == SketchTool.Arrow) {
                        val angle = atan2(to.y - from.y, to.x - from.x)
                        for (turn in listOf(-0.55f, 0.55f)) { path.moveTo(to.x, to.y); path.lineTo(to.x - 20 * density * cos(angle + turn), to.y - 20 * density * sin(angle + turn)) }
                    }
                }
            }
        }

        fun end() {
            if (tool != SketchTool.Eraser) {
                if (tool.isFree) path.lineTo(last.x, last.y)
                val box = RectF().also { @Suppress("DEPRECATION") path.computeBounds(it, true) }
                val page = page(pageWidth, density, box.bottom + paint.strokeWidth)
                val scale = page.width / pageWidth
                android.graphics.Canvas(page).run { scale(scale, scale); drawPath(path, paint) }
            }
            cancel()
        }

        fun cancel() { live = null; livePaint = null; version++ }
    }

    fun draw(canvas: android.graphics.Canvas, pageWidth: Float) {
        picture?.let { canvas.drawBitmap(it, null, RectF(0f, 0f, pageWidth, pageWidth * it.height / it.width), smooth) }
        live?.let { path -> livePaint?.let { canvas.drawPath(path, it) } }
    }

    /** A copy, because the page can be drawn on while this one is being written. */
    fun copy(): Bitmap? = picture?.copy(Bitmap.Config.ARGB_8888, false)
    fun wrote(address: String?) { written = address }

    companion object {
        private const val HIGHEST = 8000
        private const val MOST = 1_500_000
        private const val START = "data:image/png;base64,"
        private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

        fun read(address: String?): Bitmap? = runCatching {
            if (address == null || !address.startsWith(START)) return null
            val bytes = Base64.decode(address.substring(START.length), Base64.DEFAULT)
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }
            var less = 1
            while (size.outWidth / less > 1600 || size.outHeight / less > 2 * HIGHEST) less *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inMutable = true; inSampleSize = less })
        }.getOrNull()

        /** Null for an empty page. The empty part at the bottom is left out, and a very full page gets a little smaller. */
        fun write(page: Bitmap): String? {
            val row = IntArray(page.width)
            var bottom = page.height
            while (bottom > 0) { page.getPixels(row, 0, page.width, 0, bottom - 1, page.width, 1); if (row.any { it ushr 24 != 0 }) break; bottom-- }
            if (bottom == 0) return null
            var now = Bitmap.createBitmap(page, 0, 0, page.width, bottom)
            while (true) {
                val address = START + Base64.encodeToString(ByteArrayOutputStream().also { now.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), Base64.NO_WRAP)
                if (address.length <= MOST || now.width < 200) return address
                now = Bitmap.createScaledBitmap(now, now.width * 4 / 5, maxOf(1, now.height * 4 / 5), true)
            }
        }
    }
}

/** One finger draws and two fingers move the page. */
@Composable
fun SketchLayer(sketch: Sketch, isActive: Boolean, scroll: ScrollState, modifier: Modifier = Modifier, onStroke: () -> Unit) {
    val done by rememberUpdatedState(onStroke)
    Canvas(
        if (!isActive) modifier else modifier.pointerInput(sketch) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                var stroke: Sketch.Stroke? = sketch.Stroke(size.width.toFloat(), density, down.position)
                while (true) {
                    val event = awaitPointerEvent()
                    val fingers = event.changes.filter { it.pressed }
                    if (fingers.size > 1) {
                        stroke?.cancel()
                        stroke = null
                        // The page itself moves under the fingers, so its places already hold what was scrolled.
                        scroll.dispatchRawDelta(-fingers.map { it.position.y - it.previousPosition.y }.average().toFloat())
                    } else fingers.firstOrNull { it.id == down.id }?.let { finger ->
                        finger.historical.forEach { stroke?.move(it.position) }
                        stroke?.move(finger.position)
                    }
                    event.changes.forEach { it.consume() }
                    if (fingers.isEmpty()) break
                }
                stroke?.end()
                done()
            }
        },
    ) { sketch.version; drawIntoCanvas { sketch.draw(it.nativeCanvas, size.width) } }
}
