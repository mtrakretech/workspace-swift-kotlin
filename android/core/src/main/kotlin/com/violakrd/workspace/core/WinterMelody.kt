package com.violakrd.workspace.core

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

public const val WINTER_MELODY_RATE: Int = 22_050

private val notes = intArrayOf(
    76, 79, 83, 79, 74, 78, 81, 78, 72, 76, 79, 83, 74, 78, 81, 86,
    76, 79, 84, 83, 74, 78, 83, 81, 72, 76, 81, 79, 74, 78, 79, 71,
)

/** Viola's own music-box phrase, worked out note by note as the website does. It loops: what rings past the end begins it. */
public fun winterMelody(): ShortArray {
    val rate = WINTER_MELODY_RATE
    val dry = FloatArray(rate * 24)
    notes.forEachIndexed { index, note ->
        val start = (index * 0.75 * rate).toInt()
        val pitch = 440 * 2.0.pow((note - 69) / 12.0)
        for ((ratio, volume, decay) in listOf(Triple(1, 0.055, 2.8), Triple(2, 0.012, 1.2))) {
            val rise = (0.018 * rate).toInt()
            val length = (decay * rate).toInt()
            val turn = 2 * PI * pitch * ratio / rate
            val fall = (0.00001 / volume).pow(1.0 / (length - rise))
            var level = volume
            for (step in 0 until length) {
                val loud = if (step < rise) volume * step / rise else level.also { level *= fall }
                dry[(start + step) % dry.size] += (sin(turn * step) * loud).toFloat()
            }
        }
    }
    val echo = (0.375 * rate).toInt()
    return ShortArray(dry.size) { place ->
        val sound = dry[place] + 0.18f * dry[(place - echo).mod(dry.size)]
        (sound.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }
}
