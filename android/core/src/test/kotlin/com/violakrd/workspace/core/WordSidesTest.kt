package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same examples as in the iPhone app's tests. */
class WordSidesTest {
    private fun apart(name: String) = "\u2068$name\u2069"

    @Test fun `Kurdish is read from the right, also behind a Latin name`() {
        for (text in listOf("سڵاو Karo، کارەکەت ئامادەیە", "Karo و 1 کەسی تر ستۆرییەکەتیان بەدڵ بوو.", "${apart("Cedar Cafe Restaurant and Bakery")} پۆست کرا", "12 ڕیل", apart("سیدار"))) assertTrue(text, text.readsFromRight)
        for (text in listOf("Meeting with ئارام about the new menu", "Cedar Cafe", "", "14:20", apart("Cedar"))) assertFalse(text, text.readsFromRight)
    }

    @Test fun `a sentence that begins with a Latin name keeps its side`() {
        assertEquals('\u200F', "Karo ستۆرییەکەتی بەدڵ بوو".sided.first())
        for (text in listOf("ستۆری نوێ", "New story")) assertEquals(text, text.sided)
    }

    @Test fun `a notification shows the client it is about`() {
        val known = listOf("Cedar" to "cedar", "Cedar Cafe" to "cafe", "Sample Bakery" to "bakery", "سیدار" to "kurdish", "AB" to "short", "Karo Test" to "").mapNotNull { ClientLogo.of(it.first, it.second) }
        assertEquals(5, known.size)
        fun logo(vararg texts: String) = known.logoIn(texts.toList())
        assertEquals("bakery", logo("پۆستی نوێ", "سڵاو Karo، ڕیلی ${apart("Sample Bakery")} پۆست کرا."))
        // The employee's name is set apart too and is nobody's logo.
        assertEquals("cafe", logo("بۆ ${apart("cedar cafe")} لەلایەن ${apart("Lana Test")}"))
        assertEquals("cafe", logo("Calendar reminder", "Cedar Cafe"))
        assertEquals("cedar", logo("Cedarی نوێ"))
        assertNull(logo("Cedarwood is ready"))
        assertEquals("cedar", logo("About Cedarwood and Cedar"))
        assertEquals("kurdish", logo("کاری سیدار تەواو بوو"))
        assertNull(logo("Karo shared a story", "AB"))
    }
}
