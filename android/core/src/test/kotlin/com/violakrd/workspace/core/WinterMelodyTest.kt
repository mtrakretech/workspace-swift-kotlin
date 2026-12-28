package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WinterMelodyTest {
    private val sound = winterMelody()

    @Test fun `it lasts 24 seconds and is quiet but heard`() {
        assertEquals(24 * WINTER_MELODY_RATE, sound.size)
        val loudest = sound.maxOf { abs(it.toInt()) }
        assertTrue("$loudest", loudest in 1_500..12_000)
    }

    @Test fun `it goes round without a click`() {
        // The end already holds what still rings, so the step to the start is no larger than any other.
        val steps = (1 until sound.size).maxOf { abs(sound[it] - sound[it - 1]) }
        assertTrue(abs(sound.first() - sound.last()) <= steps)
        assertTrue("the first note starts over the echo of the last", sound.take(2_000).any { it != 0.toShort() })
    }
}
