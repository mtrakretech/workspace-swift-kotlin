package com.violakrd.workspace.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The website's own ring with a stone. */
val WeddingRing: ImageVector by drawn("WeddingRing", 1.75f, "M9 3h6l2 3-5 5-5-5 2-3Z", "M8 10a7 7 0 1 0 8 0")
val ArrowOut: ImageVector by drawn("ArrowOut", 1.75f, "M7 7h10v10", "M7 17 17 7")

/** The website's line icons for the parts of a client. */
object FolderIcons {
    val Clipboard by drawn("Clipboard", 1.8f, "M9 4H5v17h14V4h-4", "M9 2h6v4H9Z", "M8 11h8", "M8 15h6")
    val Image by drawn("Image", 1.8f, "M3 4h18v16H3Z", "m7 14 3-3 3 3 2-2 4 4", "M8 8h.01")
    val Text by drawn("Text", 1.8f, "M4 4h16v16H4Z", "M8 8h8", "M12 8v8", "M10 16h4")
    val Layers by drawn("Layers", 1.8f, "M12 3 2 8l10 5 10-5Z", "m2 12 10 5 10-5", "m2 16 10 5 10-5")
    val Film by drawn("Film", 1.8f, "M3 3h18v18H3Z", "M7 3v18", "M17 3v18", "M3 8h4", "M3 16h4", "M17 8h4", "M17 16h4", "M7 12h10")
    val Note by drawn("Note", 1.8f, "M4 3h16v13l-5 5H4Z", "M15 21v-5h5")
}

private fun drawn(name: String, line: Float, vararg shapes: String): Lazy<ImageVector> = lazy(LazyThreadSafetyMode.NONE) {
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (one in shapes) addPath(addPathNodes(one), stroke = SolidColor(Color.Black), strokeLineWidth = line, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()
}

/** The dock's own shapes: an outline, and a filled one with cut-outs for what is open. */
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

    val Chats = pair("Chats") { filled ->
        shape("M12 3.6C17.2 3.6 21 7 21 11.4C21 15.8 17.2 19.2 12 19.2C10.9 19.2 9.9 19.05 9 18.8C7.7 19.7 6.1 20.4 4.4 20.4C3.9 20.4 3.7 19.85 4 19.5C4.7 18.7 5.2 17.8 5.4 16.8C3.9 15.4 3 13.5 3 11.4C3 7 6.8 3.6 12 3.6Z", fill = filled)
        for (x in listOf(8.1f, 12f, 15.9f)) dot(x, 11.4f, 1.15f, cut = filled)
    }

    val Spaces = pair("Spaces") { filled ->
        shape("M5 3h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Z", fill = filled)
        shape("M16 14h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-3a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2Z", fill = filled)
        shape("M6.5 10v5a2.5 2.5 0 0 0 2.5 2.5h5M10 6.5h5a2.5 2.5 0 0 1 2.5 2.5v5")
    }
    val Production = pair("Production") { filled ->
        shape("m5 5 12-2.6a2.5 2.5 0 0 1 3 1.9l.6 2.7L3 11l-.5-2.5A3 3 0 0 1 5 5Z", fill = filled)
        shape("M3 11.5h18V19a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z", fill = filled)
        shape("m7 5 2 4m5-5 2 3.5", cut = filled)
    }
    val Reports = pair("Reports") { filled ->
        shape("M3 3v18h18")
        shape("M8 12a1 1 0 0 1 1 1v3a1 1 0 0 1-2 0v-3a1 1 0 0 1 1-1Z", fill = filled)
        shape("M13 6a1 1 0 0 1 1 1v9a1 1 0 0 1-2 0V7a1 1 0 0 1 1-1Z", fill = filled)
        shape("M18 9a1 1 0 0 1 1 1v6a1 1 0 0 1-2 0v-6a1 1 0 0 1 1-1Z", fill = filled)
    }

    class Pair(private val build: (Boolean, Color, Color) -> ImageVector) {
        val outline: ImageVector by lazy(LazyThreadSafetyMode.NONE) { build(false, Viola.onCream, Viola.cream) }
        private val made = mutableMapOf<kotlin.Pair<Color, Color>, ImageVector>()

        /** The cut-outs show the [paper] the icon lies on. */
        fun filled(ink: Color = Viola.onCream, paper: Color = Viola.cream): ImageVector = made.getOrPut(ink to paper) { build(true, ink, paper) }
    }

    private class Drawing(val builder: ImageVector.Builder, ink: Color, paper: Color) {
        private val ink = SolidColor(ink)
        private val paper = SolidColor(paper)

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

    private fun pair(name: String, draw: Drawing.(Boolean) -> Unit) = Pair { filled, ink, paper ->
        ImageVector.Builder("$name$filled", 24.dp, 24.dp, 24f, 24f).also { Drawing(it, ink, paper).draw(filled) }.build()
    }
}

/** The Viola logo, in the same shape as on the iPhone. */
val ViolaLogo: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    ImageVector.Builder("ViolaLogo", 24.dp, 24.dp, 520.04f, 520.04f)
        .addGroup(translationY = 50.9f)
        .addPath(addPathNodes("M520.04 43.31L520.04 251.65L261.06 418.21L0 251.65L0 43.31L123.41 124.32L123.41 195.62L261.06 285.42L397.6 195.62L397.6 124.32ZM397.6 0.02L397.6 124.32L261.06 214.68L123.41 124.32L123.41 0L261.06 86.62Z"), fill = SolidColor(Color.Black))
        .clearGroup().build()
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

/** A star of a rating. The one among the icons is only a line. */
val FullStar: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    ImageVector.Builder("FullStar", 24.dp, 24.dp, 24f, 24f)
        .addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString("M11.525 2.295a.53.53 0 0 1 .95 0l2.31 4.679a2.12 2.12 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 3.638a2.12 2.12 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.12 2.12 0 0 0-1.973 0L6.396 21.01a.53.53 0 0 1-.77-.56l.881-5.139a2.12 2.12 0 0 0-.611-1.879L2.16 9.795a.53.53 0 0 1 .294-.906l5.165-.755a2.12 2.12 0 0 0 1.597-1.16z").toNodes(), fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.White)).build()
}
