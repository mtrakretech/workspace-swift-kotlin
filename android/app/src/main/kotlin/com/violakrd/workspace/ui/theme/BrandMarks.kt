package com.violakrd.workspace.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The dock's own shapes: an outline, and a filled one with cut-outs for the tab that is open. */
object DockIcons {
    val Home = pair("Home") { filled ->
        shape("M4 10a3 3 0 0 1 1.15-2.36l5-3.9a3 3 0 0 1 3.7 0l5 3.9A3 3 0 0 1 20 10v8a2.5 2.5 0 0 1-2.5 2.5H15v-5a3 3 0 0 0-6 0v5H6.5A2.5 2.5 0 0 1 4 18Z", fill = filled)
    }
    val Calendar = pair("Calendar") { filled ->
        shape("M7.5 5h9A4.5 4.5 0 0 1 21 9.5v7a4.5 4.5 0 0 1-4.5 4.5h-9A4.5 4.5 0 0 1 3 16.5v-7A4.5 4.5 0 0 1 7.5 5Z", fill = filled)
        shape("M8 3v4M16 3v4")
        for (x in listOf(7.5f, 12f, 16.5f)) dot(x, 13f, 1.15f, cut = filled)
    }
    val Tools = pair("Tools") { filled ->
        shape("M8 6V5a4 4 0 0 1 8 0v1")
        shape("M7 6h10a4.5 4.5 0 0 1 4.5 4.5v6A4.5 4.5 0 0 1 17 21H7a4.5 4.5 0 0 1-4.5-4.5v-6A4.5 4.5 0 0 1 7 6Z", fill = filled)
        shape("M3 11c0 3 3 4 7 4M14 15c4 0 7-1 7-4", cut = filled)
        shape("M11.3 13h1.4a1.3 1.3 0 0 1 1.3 1.3v1.4a1.3 1.3 0 0 1-1.3 1.3h-1.4a1.3 1.3 0 0 1-1.3-1.3v-1.4a1.3 1.3 0 0 1 1.3-1.3Z", cut = filled)
    }
    val Profile = pair("Profile") { filled ->
        shape("M8 6.7a4 4 0 1 0 8 0a4 4 0 1 0-8 0Z", fill = filled)
        shape("M4 19a8 6.5 0 0 1 16 0v.5a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 19.5Z", fill = filled)
    }

    class Pair(val outline: ImageVector, val filled: ImageVector)

    private class Drawing(val builder: ImageVector.Builder) {
        private val ink = SolidColor(Viola.onCream)
        // On the cream circle the cut-outs show the circle's own colour.
        private val paper = SolidColor(Viola.cream)

        fun shape(path: String, fill: Boolean = false, cut: Boolean = false) {
            builder.addPath(
                addPathNodes(path), fill = if (fill) ink else null, stroke = if (cut) paper else ink, strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }

        fun dot(x: Float, y: Float, r: Float, cut: Boolean) {
            builder.addPath(addPathNodes("M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0Z"), fill = if (cut) paper else ink)
        }
    }

    private fun pair(name: String, draw: Drawing.(Boolean) -> Unit): Pair {
        fun build(filled: Boolean) = ImageVector.Builder("$name$filled", 24.dp, 24.dp, 24f, 24f).also { Drawing(it).draw(filled) }.build()
        return Pair(build(false), build(true))
    }
}

/** The Viola AI face. */
val ViolaFace: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    ImageVector.Builder("ViolaFace", 24.dp, 24.dp, 880f, 880f).apply {
        addGroup(translationX = -100f, translationY = -100f)
        for (path in listOf(
            "M751.63 409.91c33.9-22.41 152.48-100.88 188.36-124.62v320.49L541.6 862 140.01 605.78V285.29c26.57 17.44 166.64 109.39 189.85 124.62",
            "M751.58 409.88L751.58 218.74L541.64 351.97L329.84 218.62L329.84 409.88",
        )) {
            addPath(addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 66f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
        for (x in listOf(605.76f, 408.47f)) {
            addPath(addPathNodes("M$x 494.4a32.88 32.88 0 0 1 65.76 0v43.85a32.88 32.88 0 0 1-65.76 0Z"), fill = SolidColor(Color.Black))
        }
        clearGroup()
    }.build()
}
