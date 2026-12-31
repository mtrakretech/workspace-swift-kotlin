package com.violakrd.workspace.core

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTest {
    @Test fun `an answer is never older than the question`() = runTest {
        var count = 0
        val open = CompletableDeferred<Unit>()
        val fetch = Fetch(this) { count++; open.await(); true }
        fetch.run(); advanceUntilIdle()
        // A message arrives while the first answer is on its way: that answer may not have it.
        fetch.run(); fetch.run()
        open.complete(Unit); advanceUntilIdle()
        assertEquals(2, count)
    }

    @Test fun `what failed is tried again by itself`() = runTest {
        var count = 0
        Fetch(this, listOf(100, 200, 400)) { ++count == 3 }.run().join()
        assertEquals(1, count)
        advanceUntilIdle()
        assertEquals(3, count)
        assertEquals(300L, currentTime)
    }

    @Test fun `it gives up after the last pause and starts anew when asked`() = runTest {
        var count = 0
        val fetch = Fetch(this, listOf(100)) { count++; false }
        fetch.run(); advanceUntilIdle()
        assertEquals(2, count)
        fetch.run(); advanceUntilIdle()
        assertEquals(4, count)
    }

    @Test fun `a lost answer loses no change and costs no time`() = runTest {
        val answers = ArrayDeque(listOf("""{"areas":{"chats":1}}""", null, """{"areas":{"chats":2}}""", """{"areas":{"chats":2,"tasks":1}}"""))
        var began = 0
        val live = Live({ 1_000 }, { 0 }, { began++ }) { WorkspaceJson.decodeFromString(LiveMarks.serializer(), answers.removeFirst() ?: throw WorkspaceError.Offline()) }
        assertEquals(listOf(setOf("chats"), setOf("tasks")), live.changes().take(2).toList())
        assertEquals(1, began)
        assertEquals(3_000L, currentTime)
    }

    @Test fun `says who is doing what`() {
        val chat = Chat("a", Chat.Kind.Group, "Shoot", people = listOf(ChatPerson(1, "Sara Ali"), ChatPerson(2, "Karo"), ChatPerson(3, "Rona")))
        fun words(vararg all: Pair<Int, ChatDoing.What>) = ChatDoing.words(all.map { ChatDoing("a", it.first, it.second) }, chat)
        assertNull(words()); assertNull(words(9 to ChatDoing.What.Typing)); assertNull(ChatDoing.words(listOf(ChatDoing("b", 1, ChatDoing.What.Typing)), chat))
        assertEquals("Sara is typing…", words(1 to ChatDoing.What.Typing))
        assertEquals("Sara and Karo are typing…", words(1 to ChatDoing.What.Typing, 2 to ChatDoing.What.Typing))
        assertEquals("3 people are typing…", words(1 to ChatDoing.What.Typing, 2 to ChatDoing.What.Typing, 3 to ChatDoing.What.Typing))
        assertEquals("Karo is recording…", words(2 to ChatDoing.What.Recording, 1 to ChatDoing.What.Typing))
        assertEquals("Rona is sending a photo…", words(3 to ChatDoing.What.Photo))
        assertEquals(ChatDoing.What.Video, ChatMedia.Kind.Video.doing)
    }
}
