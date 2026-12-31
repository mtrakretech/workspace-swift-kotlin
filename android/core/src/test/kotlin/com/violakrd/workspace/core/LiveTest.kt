package com.violakrd.workspace.core

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun `whoever looks at a moving chat waits least`() {
        assertEquals(350L, Live.pace(isWatched = true, quiet = 2_000))
        assertEquals(600L, Live.pace(isWatched = true, quiet = 60_000))
        assertEquals(3_000L, Live.pace(isWatched = false, quiet = 0))
    }

    @Test fun `says who is doing what`() {
        val chat = Chat("a", Chat.Kind.Group, "Shoot", people = listOf(ChatPerson(1, "Sara Ali"), ChatPerson(2, "Karo"), ChatPerson(3, "Rona")))
        fun groups(vararg all: Pair<Int, ChatDoing.What>) = ChatDoing.groups(all.map { ChatDoing("a", it.first, it.second) }, chat)
        fun words(vararg all: Pair<Int, ChatDoing.What>) = groups(*all).map { it.words }
        assertEquals(emptyList<String>(), words() + words(9 to ChatDoing.What.Typing)); assertTrue(ChatDoing.groups(listOf(ChatDoing("b", 1, ChatDoing.What.Typing)), chat).isEmpty())
        assertEquals(listOf("Sara is typing"), words(1 to ChatDoing.What.Typing))
        assertEquals(listOf("Sara and Karo are typing"), words(1 to ChatDoing.What.Typing, 2 to ChatDoing.What.Typing))
        assertEquals(listOf("3 people are typing"), words(1 to ChatDoing.What.Typing, 2 to ChatDoing.What.Typing, 3 to ChatDoing.What.Typing))
        assertEquals(listOf("Rona is sending a photo", "Rona is sending a file"), words(3 to ChatDoing.What.Photo, 3 to ChatDoing.What.File))
        // Everybody has a place in the chat, each kind once.
        val both = groups(2 to ChatDoing.What.Recording, 1 to ChatDoing.What.Typing, 3 to ChatDoing.What.Recording)
        assertEquals(listOf(ChatDoing.What.Recording to listOf(2, 3), ChatDoing.What.Typing to listOf(1)), both.map { it.what to it.people.map { one -> one.id } })
        assertEquals(ChatDoing.What.Video, ChatMedia.Kind.Video.doing)
    }

    @Test fun `a press and a hold both record`() {
        val hold = VoiceHold()
        assertEquals(VoiceHold.Act.Start, hold.down()); assertNull(hold.down())
        // A short press goes on without the finger, until it is sent or thrown away.
        assertEquals(VoiceHold.Act.Lock, hold.up(100)); assertTrue(hold.isLocked); assertNull(hold.up(3_000))
        hold.end()
        // Held, it ends with the finger.
        assertEquals(VoiceHold.Act.Start, hold.down()); assertEquals(VoiceHold.Act.Send, hold.up(2_000)); assertFalse(hold.isLocked)
    }

    @Test fun `a held voice message is thrown away or locked by sliding`() {
        val hold = VoiceHold()
        hold.down()
        assertNull(hold.moved(-60f, -20f)); assertEquals(VoiceHold.Act.Cancel, hold.moved(-121f, 0f))
        // The finger is still there: nothing more comes from it.
        assertNull(hold.moved(0f, -90f)); assertNull(hold.up(2_000))
        assertEquals(VoiceHold.Act.Start, hold.down()); assertEquals(VoiceHold.Act.Lock, hold.moved(0f, -81f)); assertNull(hold.moved(-130f, 0f)); assertNull(hold.up(2_000)); assertTrue(hold.isLocked)
    }

    @Test fun `a reaction stands beside its person`() {
        val one = ChatMessage(from = 1, text = "Hi", reactions = listOf(ChatReaction("❤️", listOf(2)), ChatReaction("🙏", listOf(3))))
        assertEquals(listOf("❤️"), one.reactionsOf(2)); assertEquals(listOf("🙏"), one.reactionsOf(3)); assertTrue(one.reactionsOf(4).isEmpty())
    }
}
