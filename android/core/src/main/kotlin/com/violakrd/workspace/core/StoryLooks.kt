package com.violakrd.workspace.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The colour looks of the website's story editor. Worked out here, as older phones do not know these ways to mix colours. */
public class StoryLook private constructor(public val name: String, public val swatch: List<String>, private val isGrey: Boolean, vararg layers: Layer) {
    private class Layer(val mix: (Double, Double) -> Double, val color: Int, val alpha: Double = 1.0)

    /** What every value of red, green and blue becomes. */
    private val tables: List<IntArray> = listOf(16, 8, 0).map { shift ->
        IntArray(256) { value ->
            layers.fold(value / 255.0) { below, layer -> below * (1 - layer.alpha) + layer.mix(below, (layer.color shr shift and 255) / 255.0) * layer.alpha }.let { (it * 255).roundToInt().coerceIn(0, 255) }
        }
    }
    public val isPlain: Boolean = layers.isEmpty() && !isGrey

    /** Colours as 0xAARRGGBB, changed where they are. */
    public fun apply(colors: IntArray) {
        if (isPlain) return
        val (reds, greens, blues) = tables
        for (at in colors.indices) {
            val color = colors[at]
            var red = color shr 16 and 255; var green = color shr 8 and 255; var blue = color and 255
            if (isGrey) { val grey = (red * .3 + green * .59 + blue * .11).roundToInt(); red = grey; green = grey; blue = grey }
            colors[at] = (color and 0xFF000000.toInt()) or (reds[red] shl 16) or (greens[green] shl 8) or blues[blue]
        }
    }

    public companion object {
        private val soft = { below: Double, above: Double ->
            if (above <= .5) below - (1 - 2 * above) * below * (1 - below)
            else below + (2 * above - 1) * ((if (below <= .25) ((16 * below - 12) * below + 4) * below else sqrt(below)) - below)
        }
        private val lighten = { below: Double, above: Double -> max(below, above) }
        private val screen = { below: Double, above: Double -> below + above - below * above }
        private val burn = { below: Double, above: Double -> if (below >= 1) 1.0 else if (above <= 0) 0.0 else 1 - min(1.0, (1 - below) / above) }
        private val dodge = { below: Double, above: Double -> if (below <= 0) 0.0 else if (above >= 1) 1.0 else min(1.0, below / (1 - above)) }

        public val all: List<StoryLook> = listOf(
            StoryLook("Normal", listOf("#ffffff", "#ffffff"), false),
            StoryLook("Warm", listOf("#ffd36e", "#f0703a"), false, Layer(soft, 0xFF9632, .6)),
            StoryLook("Mono", listOf("#eeeeee", "#333333"), true),
            StoryLook("Film", listOf("#d9b38c", "#5d5063"), false, Layer(soft, 0xFFCD96, .45), Layer(lighten, 0x2E2638)),
            StoryLook("Bold", listOf("#ff4d6d", "#5b3df5"), false, Layer(burn, 0xDEDEDE), Layer(dodge, 0x1E1E1E)),
            StoryLook("Rose", listOf("#ffd1dc", "#e0709a"), false, Layer(soft, 0xFF78AA, .55), Layer(screen, 0x180A12)),
            StoryLook("Cool", listOf("#9be7ff", "#2f6df6"), false, Layer(soft, 0x327DFF, .6)),
        )
        public val backNames: List<String> = listOf("Violet", "Ocean", "Forest", "Sunset", "Gold", "Slate", "Berry", "Night")
    }
}
