package com.violakrd.workspace.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class StoryLookTest {
    private fun look(name: String, color: Long): String = intArrayOf(color.toInt()).also { StoryLook.all.first { it.name == name }.apply(it) }[0].toUInt().toString(16)

    @Test fun normalChangesNothing() {
        val colors = intArrayOf(0x12345678, -1)
        StoryLook.all[0].apply(colors)
        assertArrayEquals(intArrayOf(0x12345678, -1), colors)
    }

    @Test fun greyHasNoColour() { assertEquals("ff4d4d4d", look("Mono", 0xFFFF0000)); assertEquals("ffffffff", look("Mono", 0xFFFFFFFF)) }

    @Test fun looksMixLikeTheBrowser() {
        // Black stays black under soft light, and Film lifts it to its own dark violet.
        assertEquals("ff000000", look("Warm", 0xFF000000))
        assertEquals("ff2e2638", look("Film", 0xFF000000))
        // Burn: 1 - (1 - .502) / .871 = .428; dodge: .428 / (1 - .118) = .485.
        assertEquals("ff7c7c7c", look("Bold", 0xFF808080))
        assertEquals("ffffffff", look("Bold", 0xFFFFFFFF))
    }
}
