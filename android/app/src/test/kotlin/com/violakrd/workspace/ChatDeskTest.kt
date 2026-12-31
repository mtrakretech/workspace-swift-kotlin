package com.violakrd.workspace

import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.chats.ChatDesk
import java.io.File
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The chats against a server of invented answers: what is shown at once, what is sent, and what is taken back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ChatDeskTest {
    private val web = AiServer()
    private lateinit var person: SignedIn
    private val desk: ChatDesk get() = person.chats
    private val base = "/clients-calendar/workspace/chats"

    private fun message(id: String, seq: Int, from: Int = 2, text: String = id) = """{"id":"$id","seq":$seq,"from":$from,"text":"$text","at":${1_798_000_000 + seq}}"""
    private fun page(revision: Int, vararg messages: String, whole: Boolean = true, more: Boolean = false) = """{"messages":[${messages.joinToString(",")}],"revision":$revision,"isWhole":$whole,"more":$more}"""
    private fun list(unread: Int = 0, revision: Int = 3, last: String = message("m3", 3)) = web.answer(
        "GET $base", """{"chats":[{"id":"t","kind":"team","name":"Team","people":[{"id":7,"name":"Rona","standing":"owner"},{"id":2,"name":"Karo"}],"unread":$unread,"revision":$revision,"last":$last}],"people":[{"id":2,"name":"Karo"}]}""",
    )

    @Before fun start() {
        list()
        web.answer("GET $base/t/messages", page(3, message("m1", 1), message("m2", 2, from = 7), message("m3", 3)))
        web.answer("POST $base/read", "{}")
        web.answer("GET /clients-calendar/workspace/csrf", """{"token":"t"}""")
        person = web.person(Account(7, "rona@example.com", "Rona Test", accountType = AccountType.SuperAdmin))
        person.graph.pages.clear()
    }
    @After fun stop() { person.scope.cancel(); person.graph.pages.clear(); web.server.close() }

    private fun load() { desk.refresh(); until("the chats") { desk.isReady && desk.isKnown("t") } }
    private fun texts() = desk.messages("t").map { it.text }

    @Test fun `new messages are here before the chat is opened, and opening reads them`() {
        list(unread = 2)
        load()
        assertEquals(listOf("m1", "m2", "m3"), texts())
        var first: String? = null
        person.scope.launch { first = desk.open("t") }
        until("the first unread") { first != null }
        assertEquals("the first of the two that others wrote", "m1", first)
        assertEquals(0, desk.chat("t")!!.unread)
        until("the mark") { web.sent("POST $base/read").isNotEmpty() }
        assertEquals("m3", web.sent("POST $base/read").first()["chats"]!!.jsonArray[0].jsonObject["upTo"]!!.jsonPrimitive.content)
    }

    @Test fun `opening a chat asks how far the others have read, also without anything new`() {
        load()
        assertTrue(desk.faces("t").isEmpty())
        web.answer("GET $base/t/messages", """{"messages":[],"revision":3,"isWhole":false,"more":false,"places":[{"person":2,"message":"m3"},{"person":9,"message":"m3"}]}""")
        person.scope.launch { desk.open("t") }
        until("the faces") { desk.faces("t") == mapOf("m3" to listOf(9)) }
        assertEquals(listOf("m1", "m2", "m3"), texts())
    }

    @Test fun `a message stands there at once and is confirmed by the server`() {
        load()
        val mine = ChatMessage(id = "new", from = 7, text = "Hello")
        web.answer("POST $base/t/messages", """{"message":${message("new", 4, from = 7, text = "Hello")}}""")
        desk.send(mine, "t")
        assertEquals(ChatMessage.State.Sending, desk.messages("t").last().state)
        assertEquals("Hello", desk.chat("t")!!.last!!.text)
        until("the answer") { desk.messages("t").last().state == ChatMessage.State.Sent }
        assertEquals(4L, desk.messages("t").last().seq)
    }

    @Test fun `a refused message stays and says so`() {
        load()
        web.answer("POST $base/t/messages", """{"message":"Wait a moment."}""", 422)
        desk.send(ChatMessage(id = "new", from = 7, text = "Hello"), "t")
        until("the refusal") { desk.messages("t").last().state == ChatMessage.State.Failed }
        web.answer("POST $base/t/messages", """{"message":${message("new", 4, from = 7, text = "Hello")}}""")
        desk.sendAgain("new", "t")
        until("the second try") { desk.messages("t").last().state == ChatMessage.State.Sent }
    }

    @Test fun `a file goes up in parts before its message`() {
        load()
        val file = File.createTempFile("photo", ".jpg").apply { writeBytes(ByteArray(ChatService.PART + 10) { 1 }) }
        web.answer("POST $base/upload", "{}")
        web.answer("POST $base/t/messages", """{"message":${message("new", 4, from = 7, text = "")}}""")
        desk.send(ChatMessage(id = "new", from = 7, media = listOf(ChatMedia(kind = ChatMedia.Kind.Photo, address = file.toURI().toString()))), "t")
        until("the message") { desk.messages("t").last().state == ChatMessage.State.Sent }
        assertEquals(2, web.asked.count { it.first == "POST $base/upload" })
        assertTrue(web.sent("POST $base/t/messages").single()["media"]!!.jsonArray[0].jsonObject["upload"]!!.jsonPrimitive.content.isNotEmpty())
        file.delete()
    }

    @Test fun `a refused change goes back to how it was`() {
        load()
        web.answer("PATCH $base/t/messages/m2", """{"message":"Not yours."}""", 403)
        desk.rewrite("m2", "Better", "t")
        assertEquals(listOf("m1", "Better", "m3"), texts())
        until("the refusal") { texts() == listOf("m1", "m2", "m3") }
    }

    @Test fun `deleted messages come back when the server says no`() {
        load()
        web.answer("POST $base/t/messages/delete", """{"message":"No."}""", 403)
        desk.delete(setOf("m2", "m3"), "t")
        assertEquals(listOf("m1"), texts())
        assertEquals("m1", desk.chat("t")!!.last!!.text)
        until("the refusal") { texts() == listOf("m1", "m2", "m3") }
    }

    @Test fun `older pages come before the rest`() {
        web.answer("GET $base/t/messages", page(3, message("m2", 2), message("m3", 3), more = true))
        load()
        web.answer("GET $base/t/messages?before=2", page(3, message("m1", 1), whole = false))
        assertTrue(desk.hasMore("t"))
        var done = false
        person.scope.launch { desk.older("t"); done = true }
        until("the page") { done }
        assertEquals(listOf("m1", "m2", "m3"), texts())
        assertFalse(desk.hasMore("t"))
    }

    @Test fun `what was kept is there without the server, with its draft`() {
        load()
        desk.draft("Half a sent", "t")
        until("the copies") { person.graph.pages.read("chat-talk-t", ChatTalk.serializer()) != null && person.graph.pages.read("chat-drafts", ChatDesk.drafts) != null }
        web.answers.clear()
        val again = web.person(person.account)
        until("the copies again") { again.chats.isReady && again.chats.messages("t").size == 3 && again.chats.draft("t").isNotEmpty() }
        assertEquals("Half a sent", again.chats.draft("t"))
        again.scope.cancel()
    }

    @Test fun `a chat that ended is gone with its messages`() {
        load()
        web.answer("GET $base", """{"chats":[],"people":[]}""")
        desk.refresh()
        until("the empty list") { desk.chats.isEmpty() }
        assertNull(desk.chat("t"))
        assertTrue(desk.messages("t").isEmpty())
    }

    // Live

    @Test fun `a new message that could not be fetched comes by itself`() {
        load()
        person.scope.launch { desk.open("t") }
        until("the chat") { desk.shown == "t" }
        val asked = web.asked.count { it.first == "GET $base/t/messages" }
        web.answer("GET $base/t/messages?since=3", """{"message":"Too many connections"}""", 500)
        person.scope.launch { desk.moved(isOnlySeen = false) }
        until("the lost answer") { web.asked.count { it.first == "GET $base/t/messages" } == asked + 1 }
        web.answer("GET $base/t/messages?since=3", page(4, message("m4", 4), whole = false))
        until("the message") { texts().last() == "m4" }
    }

    @Test fun `a list that came too early is asked for again`() {
        load()
        // Reading goes out while the list is on its way: that list still has the old number, and is not used.
        list(unread = 1, revision = 4, last = message("m4", 4))
        web.answer("GET $base/t/messages?since=3", page(4, message("m4", 4), whole = false))
        desk.read(setOf("t"), asksAfter = false)
        desk.refresh()
        desk.read(setOf("t"), asksAfter = false)
        until("the new message in the list") { desk.chat("t")!!.last!!.text == "m4" && desk.chat("t")!!.revision == 4 }
    }

    @Test fun `the others are told what happens here, once and until the message goes out`() {
        load()
        web.answer("POST $base/t/doing", "{}")
        web.answer("POST $base/t/messages", """{"message":${message("new", 4, from = 7, text = "Hello")}}""")
        fun told() = web.sent("POST $base/t/doing").map { it["what"].toString().trim('"') }
        desk.writes(true, "t"); desk.writes(true, "t")
        until("the first word") { told().isNotEmpty() }
        desk.send(ChatMessage(id = "new", from = 7, text = "Hello"), "t")
        desk.writes(false, "t")
        until("the message") { desk.messages("t").last().state == ChatMessage.State.Sent }
        assertEquals("the message itself ends it", listOf("typing"), told())
        desk.writes(true, "t")
        until("a new word") { told().size == 2 }
        // Nobody writes for ever.
        until("the rest") { told().size == 3 }
        assertEquals("null", told().last())
    }

    @Test fun `it is shown who writes, until their message comes`() {
        load()
        desk.isListed = true
        web.answer("GET $base/doing", """{"doing":[{"chat":"t","person":2,"what":"typing"},{"chat":"t","person":2,"what":"dancing"}]}""")
        desk.lookWhoIsDoing()
        until("Karo") { desk.doing(desk.chat("t")!!).map { it.words } == listOf("Karo is typing") }
        web.answer("GET $base/doing", """{"doing":[]}""")
        web.answer("GET $base/t/messages?since=3", page(4, message("m4", 4), whole = false))
        person.scope.launch { desk.sync("t") }
        until("the message") { texts().last() == "m4" }
        assertEquals(emptyList<Any>(), desk.doing(desk.chat("t")!!))
    }
}
