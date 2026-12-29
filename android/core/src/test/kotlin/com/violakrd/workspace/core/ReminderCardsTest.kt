package com.violakrd.workspace.core

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderCardsTest {
    // Noon in Baghdad.
    private val now = Instant.parse("2026-12-28T09:00:00Z")
    private fun card(id: String, minutes: Long, more: Int = 0) = ReminderCard(id, "Test Cafe", "Send the video", now.epochSecond + minutes * 60, more)

    @Test fun `what comes next is first and what was missed last follows`() {
        val day = ReminderStack(listOf(card("r1", -90), card("r2", 60), card("t3", -10), card("r4", 5)), now)
        assertEquals(listOf("r4", "r2", "t3", "r1"), day.cards.map { it.id })
        assertEquals(now.plusSeconds(300), day.changesAt)
    }

    @Test fun `a card leaves at the end of its day, and a late one gets four hours`() {
        assertEquals(Instant.parse("2026-12-28T20:59:59Z"), card("r1", 0).leaves)
        // 23:00 in Baghdad
        assertEquals(Instant.parse("2026-12-29T00:00:00Z"), card("r1", 11 * 60).leaves)
        assertTrue(ReminderStack(listOf(card("r1", -24 * 60)), now).cards.isEmpty())
        assertNull(ReminderStack(emptyList(), now).changesAt)
    }

    @Test fun `the rows fit under what a phone cuts off`() {
        fun rows(count: Int, hidden: Int = 0, skip: Int = 0) = ReminderStack((1..count).map { card("r$it", it * 10L, if (it == 1) hidden else 0) }, now).rows(skip)
        assertEquals(listOf(3, 3), rows(2).rows.map { it.second })
        assertEquals(listOf(2, 2, 2), rows(3).rows.map { it.second })
        assertEquals(listOf(2, 1, 1, 1), rows(4).rows.map { it.second })
        assertEquals(0, rows(4).more)
        assertEquals(3, rows(5).rows.size)
        assertEquals(2, rows(5).more)
        assertEquals(3, rows(5, hidden = 2, skip = 1).rows.size)
        assertEquals(3, rows(5, hidden = 2, skip = 1).more)
    }

    @Test fun `colours come without a hash and may be missing`() {
        val green = card("r1", 5).copy(colors = "0f5c3a,0a3a25,ffffff,8fe0b8")
        assertEquals(0xFF0F5C3A.toInt(), green.from)
        assertEquals(0xFF0A3A25.toInt(), green.to)
        assertEquals(0xFF3B2F26.toInt(), card("r1", 5).copy(colors = "nothing").to)
    }

    @Test fun `the list is read from a push as it is from the server`() {
        val text = """[{"id":"r12","name":"Test Cafe","note":"ڤیدیۆ","due":1798448400,"more":0,"colors":"0f5c3a,0a3a25,ffffff,8fe0b8","logo":"0123456789ab","new":1}]"""
        assertEquals("ڤیدیۆ", ReminderStack.read(text)!!.single().note)
        assertEquals(ReminderStack.read(text), ReminderStack.read(ReminderStack.write(ReminderStack.read(text)!!)))
        assertNull(ReminderStack.read("<!DOCTYPE html>"))
        assertTrue(ReminderStack.isLogoName("0123456789ab"))
        assertFalse(ReminderStack.isLogoName("../../session"))
    }
}
