package com.violakrd.workspace.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ChatTalkTest {
    /** A message as the server writes it. [more] replaces some of its fields. */
    private fun line(id: String, seq: Int, from: Int? = 2, more: String = ""): String {
        val base = """{"id":"$id","seq":$seq,"from":$from,"text":"$id","at":${1_798_000_000 + seq},"author":"Sara","media":[],"poll":null,"spot":null,"replyTo":null,"forwardedFrom":null,"reactions":[],"isEdited":false,"isPinned":false}"""
        return JsonObject(WorkspaceJson.parseToJsonElement(base).jsonObject + WorkspaceJson.parseToJsonElement("{$more}").jsonObject).toString()
    }
    private fun page(vararg lines: String, revision: Int = 1, more: Boolean = false, isWhole: Boolean = true, gone: String = "", seen: String = "{}", quotes: String = "", places: String = ""): ChatTalk.Page = WorkspaceJson.decodeFromString(
        ChatTalk.Page.serializer(), """{"messages":[${lines.joinToString(",")}],"quotes":[$quotes],"gone":[$gone],"more":$more,"isWhole":$isWhole,"revision":$revision,"seen":$seen,"places":[$places]}""")
    private fun file(id: String, kind: String = "photo") = """"media":[{"id":"$id","kind":"$kind","address":"/x/$id","preview":"/x/$id/preview","name":"a.jpg","bytes":5,"width":10,"height":20,"seconds":null,"wave":[]}]"""
    private val ChatTalk.ids get() = messages.map { it.id }

    @Test fun `a message of the server`() {
        val one = ChatTalk().taking(page(line("a", 7, more = """"reactions":[{"emoji":"👍","people":[1]}],"poll":{"question":"Q","options":[{"id":0,"text":"A","voters":[-5]}],"showsVoters":false,"allowsMany":false,"isChecklist":true},"spot":{"latitude":36.2,"longitude":44,"name":""},${file("f1")}"""))).messages.single()
        assertEquals(7L, one.seq); assertEquals("Sara", one.author); assertEquals(Instant.ofEpochSecond(1_798_000_007), one.at); assertEquals(ChatMessage.State.Sent, one.state)
        assertEquals("f1", one.media[0].source); assertEquals("/x/f1/preview", one.media[0].preview)
        assertEquals(listOf(-5), one.poll?.options?.first()?.voters); assertEquals(44.0, one.spot?.longitude); assertEquals(listOf(1), one.reactions[0].people)
    }

    @Test fun `who has read a message is known before the server says when`() {
        val talk = ChatTalk().taking(page(line("a", 1, 1), line("b", 2, 2), line("c", 3, 1), seen = """{"a":{"3":1798000100}}""", places = """{"person":3,"message":"c"},{"person":4,"message":"a"},{"person":2,"message":"b"}"""))
        // Newest first where the time is known, then the others. Neither the reader nor the writer is in it.
        assertEquals(listOf(ChatSeen(3, Instant.ofEpochSecond(1_798_000_100)), ChatSeen(2), ChatSeen(4)), talk.seen("a", 1))
        assertEquals(listOf(ChatSeen(3)), talk.seen("b", 1))
        assertTrue(talk.seen("c", 3).isEmpty() && talk.seen("gone", 1).isEmpty())
        // The answer about one message is put in the same order, and who asks is left out.
        val told = WorkspaceJson.decodeFromString(ChatSeen.Answer.serializer(), """{"seen":[{"person":3,"at":1798000100},{"person":1,"at":1798000200},{"person":4,"at":1798000300}]}""")
        assertEquals(listOf(ChatSeen(4, Instant.ofEpochSecond(1_798_000_300)), ChatSeen(3, Instant.ofEpochSecond(1_798_000_100))), told.all(1))
    }

    @Test fun `the calendar knows its days`() {
        val days = WorkspaceJson.decodeFromString(ChatDay.Answer.serializer(), """{"days":[{"day":"2026-12-02","message":"b","at":1764676800},{"day":"2026-12-01","message":"a","at":1764590400}]}""").all
        assertEquals(listOf("a", "b"), days.map { it.message })
        assertEquals(Instant.ofEpochSecond(1_764_590_400).atZone(WorkspaceZone).toLocalDate(), days[0].day)
        // Without the server, the days that are on the phone.
        assertEquals(listOf("x", "z"), ChatTalk().taking(page(line("n", 1, null), line("x", 2), line("y", 3), line("z", 90_000))).days.map { it.message })
    }

    @Test fun `voice messages play one after the other`() {
        fun voice(id: String, kind: ChatMedia.Kind = ChatMedia.Kind.Voice) = ChatMessage("m$id", 2, "", media = listOf(ChatMedia(id, kind, "/x")))
        val talk = ChatTalk(listOf(voice("a"), ChatMessage("words", 2, "Hello"), voice("b"), voice("song", ChatMedia.Kind.Music), voice("c")))
        assertEquals(listOf("mb", "mc", null, null, null), listOf("a", "b", "c", "song", "gone").map { talk.voiceAfter(it)?.id })
    }

    @Test fun `changes come into the conversation`() {
        var talk = ChatTalk().taking(page(line("b", 2), line("c", 3), revision = 5, more = true)).taking(page(line("a", 1), revision = 5, isWhole = false), isOlder = true)
        assertEquals(listOf("a", "b", "c"), talk.ids); assertFalse(talk.hasMore); assertEquals(5, talk.revision)
        talk = talk.taking(page(line("b", 2, more = """"isEdited":true"""), line("d", 4), revision = 8, isWhole = false, gone = """"a""""))
        assertEquals(listOf("b", "c", "d"), talk.ids); assertTrue(talk.messages[0].isEdited); assertEquals(8, talk.revision)
        // An older page must not set the revision back or forward: changes between the two would be missed.
        assertEquals(8, talk.taking(page(revision = 99, isWhole = false), isOlder = true).revision)
    }

    @Test fun `what is not sent yet stays at the end`() {
        val mine = ChatMessage("mine", 1, "Hi", state = ChatMessage.State.Sending, media = listOf(ChatMedia("local", ChatMedia.Kind.Photo, "file:///here.jpg")))
        var talk = ChatTalk(listOf(mine)).taking(page(line("a", 1)))
        assertEquals(listOf("a", "mine"), talk.ids)
        // Back from the server it keeps the picture of the phone, so nothing blinks, and knows its file there.
        talk = talk.taking(page(line("b", 2), line("mine", 3, 1, file("f9")), revision = 2, isWhole = false))
        assertEquals(listOf("a", "b", "mine"), talk.ids)
        val sent = talk.messages.last().media[0]
        assertEquals("file:///here.jpg", sent.address); assertEquals("f9", sent.source); assertEquals("f9", sent.again.source); assertNotEquals("f9", sent.again.id)
        assertEquals("/x/f9", talk.kept.messages.last().media[0].address)
    }

    @Test fun `a confirmed message takes its place`() {
        val talk = ChatTalk().taking(page(line("a", 1), revision = 4)).adding(ChatMessage("one", 1, "1", state = ChatMessage.State.Failed)).adding(ChatMessage("two", 1, "2", state = ChatMessage.State.Sending))
            .confirming(page(line("two", 2, 1)).messages[0])
        // The one that failed goes on waiting at the end, and other changes are still asked for.
        assertEquals(listOf("a", "two", "one"), talk.ids); assertEquals(4, talk.revision)
        assertEquals(listOf(ChatMessage.State.Sent, ChatMessage.State.Sent, ChatMessage.State.Failed), talk.messages.map { it.state })
    }

    @Test fun `what the phone keeps can be read again`() {
        val waiting = ChatTalk(listOf(ChatMessage("mine", 1, media = listOf(ChatMedia("local", ChatMedia.Kind.Video, "file:///here.mp4")), state = ChatMessage.State.Sending)))
        assertEquals(ChatMessage.State.Failed, waiting.kept.messages[0].state); assertEquals("file:///here.mp4", waiting.kept.messages[0].media[0].address)
        val talk = waiting.taking(page(line("mine", 3, 1, file("f9", "video")), seen = """{"mine":{"2":1798000100}}"""))
        val back = WorkspaceJson.decodeFromString(ChatTalk.serializer(), WorkspaceJson.encodeToString(ChatTalk.serializer(), talk.kept))
        assertEquals(talk.kept, back); assertNull(back.messages[0].media[0].there)
    }

    @Test fun `a long talk is kept short`() {
        val talk = ChatTalk().taking(page(*(1..120).map { line("m$it", it) }.toTypedArray()))
        assertTrue(talk.kept.hasMore); assertEquals(80, talk.kept.messages.size); assertEquals(41L, talk.kept.oldest)
    }

    @Test fun `each person stands under the last message they have seen`() {
        val talk = ChatTalk().taking(page(line("a", 1, 1), line("b", 2, 2), line("c", 3, 1), places = """{"person":3,"message":"c"},{"person":2,"message":"c"},{"person":4,"message":"a"}"""))
        assertEquals(mapOf("c" to listOf(2, 3), "a" to listOf(4)), talk.faces(1))
        assertEquals(mapOf("c" to listOf(3), "a" to listOf(4)), talk.faces(2))
        // Whoever writes has seen everything before it: no face under their own words, nor under older ones.
        val next = talk.taking(page(line("d", 4, 2), isWhole = false, places = """{"person":2,"message":"c"},{"person":3,"message":"d"},{"person":4,"message":"a"}"""))
        assertEquals(mapOf("d" to listOf(3), "a" to listOf(4)), next.faces(1))
    }

    @Test fun `who has seen it, also when nobody has`() {
        val talk = ChatTalk().taking(page(line("a", 1, 1), line("b", 2, 1), seen = """{"a":{"2":1798000100}}"""))
        assertEquals(mapOf(2 to Instant.ofEpochSecond(1_798_000_100)), talk.messages[0].seen); assertTrue(talk.messages[1].seen.isEmpty())
        // PHP writes an empty map as a list.
        assertEquals(talk.messages, talk.taking(page(isWhole = false, seen = "[]")).messages)
    }

    @Test fun `an older message that is answered is known`() {
        val talk = ChatTalk().taking(page(line("z", 90, more = """"replyTo":"a""""), quotes = line("a", 1)))
        assertEquals("a", talk.message("a")?.text); assertEquals(1, talk.messages.size)
    }

    @Test fun `the list of chats`() {
        val list = WorkspaceJson.decodeFromString(ChatList.serializer(), """{"chats":[{"id":"t","kind":"team","name":"Viola Team","about":"","photo":null,"clientId":null,"people":[{"standing":"admin","id":1,"name":"Sara","photo":"/p.jpg","tag":"Designer","isClient":false,"clientId":null,"isOnline":true,"lastSeen":1798000000}],"rules":{"canSend":true,"canSendMedia":true,"canAdd":false,"canPin":false,"canChangeInfo":false,"seesHistory":true,"reactions":"some","pause":30},"last":${line("a", 1, more = file("f1"))},"unread":3,"revision":9,"isMarkedUnread":false,"isPinned":true,"isMuted":true,"isArchived":false,"pinned":[]},{"id":"x","kind":"future"}],"people":[{"id":4,"name":"Karo","photo":null,"tag":null,"isClient":true,"clientId":8,"isOnline":false,"lastSeen":null}]}""").known()
        val team = list.chats.single()
        assertEquals(ChatPerson.Standing.Admin, team.people[0].standing); assertEquals(30, team.rules.pause); assertEquals(ChatRules.Reactions.Some, team.rules.reactions)
        assertEquals("f1", team.last?.media?.single()?.source); assertTrue(team.isPinned && team.isMuted); assertEquals(8, list.people[0].clientId)
    }

    @Test fun `what is sent`() {
        val one = ChatMessage("m", 1, "Look", replyTo = "a", forwardedFrom = "Sara", poll = ChatPoll.of("Q", listOf("A", "B")), media = listOf(
            ChatMedia("new", ChatMedia.Kind.Voice, "file:///v.m4a", name = "voice.m4a", seconds = 2.5, wave = listOf(1, 2)), ChatMedia("old", ChatMedia.Kind.Photo, "/f", source = "f1")))
        val body = one.body(mapOf("new" to "u1"))
        assertEquals("""[{"upload":"u1","kind":"voice","name":"voice.m4a","seconds":2.5,"wave":[1,2]},{"file":"f1"}]""", body["media"].toString())
        assertEquals(JsonPrimitive("a"), body["replyTo"]); assertFalse("spot" in body)
        assertEquals(JsonArray(listOf(JsonPrimitive("A"), JsonPrimitive("B"))), body.getValue("poll").jsonObject["options"])
        assertEquals("some", (ChatRules(reactions = ChatRules.Reactions.Some).body["reactions"] as JsonPrimitive).content)
    }

    @Test fun `an alert leads to its chat`() {
        assertEquals(Destination.ChatRoom("9f1c"), Destination.parse("/?chat=9f1c"))
        assertEquals(Destination.ChatRoom("9f1c", "77"), Destination.parse("/?chat=9f1c&message=77"))
        assertEquals(Destination.Unknown, Destination.parse("/?chat=")); assertEquals(Destination.Unknown, Destination.parse("https://evil.example/?chat=1"))
    }
}
