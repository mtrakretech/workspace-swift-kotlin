package com.violakrd.workspace.core

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoriesTest {
    private val feed = WorkspaceJson.decodeFromJsonElement(
        DashboardPage.serializer(), WorkspaceJson.parseToJsonElement(Fixtures.text("dashboard")).jsonObject.getValue("props"),
    ).stories!!

    @Test fun `each circle has its colours`() {
        assertEquals(listOf(null, listOf("#f6d365", "#fb4b55"), listOf("#34d399", "#38bdf8"), null), feed.people.map(feed::ring))
        assertEquals(1, feed.mine?.unread)
        assertEquals(listOf("Karo Test", "Cedar Cafe", "Lana Test"), feed.others.map { it.name })
    }

    @Test fun `watching everything takes the colour off`() {
        val after = feed.watched(setOf(302, 303))
        assertNull(after.ring(after.others[0]))
        assertTrue(feed.others[0].hasNew)
    }

    @Test fun `a person without stories leaves the row`() {
        assertEquals(3, feed.changed(304) { null }.people.size)
        assertEquals("❤️", feed.changed(305) { it.copy(emoji = "❤️") }.others.last().stories[0].emoji)
    }

    @Test fun `answers come as a map or as an empty list`() {
        val (words, _) = feed.others[0].stories
        assertFalse(words.hasAnswered("p1"))
        assertEquals(1, words.answered("p1", 1).choice("p1"))
        val asked = feed.others.last().stories[0]
        assertTrue(asked.hasAnswered("q1"))
        assertNull(asked.choice("q1"))
    }

    @Test fun `the packed words are read and written alike`() {
        assertEquals(StoryWords(2, 1, 2, "#07f3a5", 4, 83, 60, 123, 0), StoryWords.read("T21207f3a50483601230"))
        assertEquals("T21207f3a50483601230", StoryWords(2, 1, 2, "#07f3a5", 4, 83, 60, 123, 0).pack())
        assertEquals("T000ffffff50502835900".length - 1, StoryWords(turn = -1).pack().length)
        assertNull(StoryWords.read("#7c3aed,#db2777"))
        assertEquals(listOf("#0ea5e9", "#4f46e5"), Story(1, background = "#0ea5e9,#4f46e5").back)
    }

    @Test fun `who watched is read`() {
        val activity = WorkspaceJson.decodeFromString(StoryActivity.serializer(), Fixtures.text("story-activity"))
        assertEquals(listOf("❤️", null), activity.viewers.map { it.emoji })
        assertEquals(1, activity.answers[0].choice)
    }
}
