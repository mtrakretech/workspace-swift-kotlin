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
    @After fun stop() { person.scope.cancel(); person.graph.outbox.leave(); person.graph.shelf.leave(); person.graph.pages.clear(); web.server.close() }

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

    // Big files

    /** A server that takes parts in any order, and shows a big file before it is there. */
    private inner class Parts {
        val names = java.util.concurrent.ConcurrentHashMap<String, MutableSet<Int>>()
        @Volatile var isOffline = false
        @Volatile var ready = """{"message":${big(null)}}""" to 200
        fun big(waiting: Int?) = """{"id":"new","seq":4,"from":7,"text":"Look","at":1798000004,"media":[{"id":"there","kind":"video","address":"/x/there","preview":"/x/there/p","bytes":${21L shl 20},"waiting":$waiting}]}"""
        private fun answer(body: String, code: Int = 200) = mockwebserver3.MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
        fun on() { web.first = { request ->
            val path = request.url.encodedPath.removePrefix(base)
            when {
                path == "/upload" -> if (isOffline) answer("{}", 503) else {
                    val text = request.body!!.toByteArray().toString(Charsets.ISO_8859_1)
                    fun field(name: String) = Regex("name=\"$name\".*?\r\n\r\n(.*?)\r\n", RegexOption.DOT_MATCHES_ALL).find(text)!!.groupValues[1]
                    names.getOrPut(field("upload")) { java.util.concurrent.ConcurrentHashMap.newKeySet() } += (field("offset").toLong() / ChatService.PART).toInt()
                    answer("{}")
                }
                path.startsWith("/upload/") -> answer("""{"received":0,"parts":${names[path.substringAfterLast('/')].orEmpty().sorted()}}""")
                path == "/t/messages" && request.method == "POST" -> answer("""{"message":${big(0)}}""")
                path == "/t/messages/new/ready" -> answer(ready.first, ready.second)
                path == "/t/messages/delete" -> answer("{}")
                else -> null
            }
        } }
    }
    private fun newServer() = web.answer(
        "GET $base", """{"chats":[{"id":"t","kind":"team","name":"Team","people":[{"id":7,"name":"Rona","standing":"owner"},{"id":2,"name":"Karo"}],"revision":3,"last":${message("m3", 3)}}],"people":[],"files":{"limits":{"photo":30,"video":1700,"voice":20,"music":1700,"file":1700},"phone":20}}""",
    )
    private fun film(bytes: Long = 21L shl 20): ChatMedia {
        val file = File.createTempFile("film", ".mp4").also { java.io.RandomAccessFile(it, "rw").use { film -> film.setLength(bytes) } }
        return ChatMedia("local", ChatMedia.Kind.Video, file.toURI().toString(), name = "film.mp4", bytes = bytes)
    }
    private fun films(message: ChatMessage) = web.asked.count { it.first == "POST $base/t/messages/${message.id}/ready" }
    private fun shown() = desk.messages("t").last()

    @Test fun `a big file is seen at once and then goes up`() {
        newServer(); val parts = Parts().apply { on() }; load()
        assertEquals(20, person.graph.shelf.limit)
        desk.send(ChatMessage("new", 7, "Look", media = listOf(film())), "t")
        assertEquals("a ring from the first moment", 0, desk.waiting(shown()))
        until("the message") { shown().state == ChatMessage.State.Sent }
        val sent = web.sent("POST $base/t/messages").single()["media"]!!.jsonArray[0].jsonObject
        assertEquals("true", sent["waiting"]!!.jsonPrimitive.content); assertEquals("${21L shl 20}", sent["size"]!!.jsonPrimitive.content)
        until("the whole file") { desk.waiting(shown()) == null }
        assertEquals(setOf(0, 1, 2, 3), parts.names.values.single())
        assertTrue("the sender's file is on the phone already", desk.isHere(shown().media.single()))
        assertTrue(person.graph.outbox.ids.isEmpty())
    }
    @Test fun `while the server prepares it the ring is full, and a refusal is said`() {
        newServer(); val parts = Parts().apply { on(); ready = """{"message":${big(100)},"working":true}""" to 202 }; load()
        web.answer("GET $base/t/messages", page(4, whole = false))
        desk.send(ChatMessage("new", 7, "Look", media = listOf(film())), "t")
        until("all of it") { desk.waiting(shown()) == 100 && person.graph.outbox.ids.isEmpty() }
        person.graph.shelf.leave(); desk.delete(setOf("new"), "t")
        parts.ready = """{"message":"This video could not be prepared."}""" to 422
        person.graph.shelf.enter(7)
        desk.send(ChatMessage("new", 7, "Look", media = listOf(film())), "t")
        until("the refusal") { desk.waiting(shown()) == -1 }
    }
    @Test fun `what was on its way goes on after the app was closed`() {
        newServer(); val parts = Parts().apply { on(); isOffline = true }; load()
        desk.send(ChatMessage("new", 7, "Look", media = listOf(film())), "t")
        until("the message") { shown().state == ChatMessage.State.Sent }
        until("it is written down") { runCatching { "\"isPlaced\":true" in person.graph.context.noBackupFilesDir.resolve("chat-files/7/outbox.json").readText() }.getOrDefault(false) }
        until("its copy") { person.graph.pages.read("chat-talk-t", ChatTalk.serializer())?.messages?.any { it.id == "new" } == true }
        until("the list of files") { person.graph.context.noBackupFilesDir.resolve("chat-files/7/index.json").let { it.exists() && "there" in it.readText() } }
        person.scope.cancel()
        parts.isOffline = false
        val before = web.sent("POST $base/t/messages").size
        person = web.person(person.account)
        until("the rest of it") { person.graph.outbox.ids.isEmpty() && parts.names.values.any { it.size == 4 } }
        assertEquals("the message itself is not sent twice", before, web.sent("POST $base/t/messages").size)
        assertTrue(films(ChatMessage("new")) >= 1)
    }
    @Test fun `taking it back stops it`() {
        newServer(); val parts = Parts().apply { on(); isOffline = true }; load()
        desk.send(ChatMessage("new", 7, "Look", media = listOf(film())), "t")
        until("the message") { shown().state == ChatMessage.State.Sent }
        desk.delete(setOf("new"), "t")
        assertTrue(person.graph.outbox.ids.isEmpty()); assertEquals(0L, person.graph.shelf.usage.all)
        until("the server hears it") { web.sent("POST $base/t/messages/delete").isNotEmpty() }
        assertTrue(parts.names.isEmpty())
        assertEquals(listOf("m1", "m2", "m3"), texts())
    }
    @Test fun `today's server gets a big file as before`() {
        load()
        web.answer("POST $base/upload", "{}")
        web.answer("POST $base/t/messages", """{"message":${message("new", 4, from = 7, text = "")}}""")
        desk.send(ChatMessage("new", 7, media = listOf(film())), "t")
        assertNull(desk.waiting(shown()))
        until("the message") { shown().state == ChatMessage.State.Sent }
        assertEquals(4, web.asked.count { it.first == "POST $base/upload" })
        assertNull(web.sent("POST $base/t/messages").single()["media"]!!.jsonArray[0].jsonObject["waiting"])
        assertEquals("nobody is asked for parts", 0, web.asked.count { it.first.startsWith("GET $base/upload") })
    }
    @Test fun `a file that is too large is said, and the others go`() {
        load()
        val notices = mutableListOf<String>(); person.scope.launch { person.notices.collect { notices += it.text } }; until("the ear") { person.notices.subscriptionCount.value > 0 }
        web.answer("POST $base/upload", "{}")
        web.answer("POST $base/t/messages", """{"message":${message("new", 4, from = 7, text = "")}}""")
        val small = File.createTempFile("photo", ".jpg").apply { writeBytes(ByteArray(10)) }
        desk.send(ChatMessage("new", 7, media = listOf(ChatMedia("big", ChatMedia.Kind.Video, "file:///big.mp4", bytes = (300L shl 20) + 1), ChatMedia("small", ChatMedia.Kind.Photo, small.toURI().toString(), bytes = 10))), "t")
        until("the words") { "The file is larger than 300 MB." in notices }
        assertEquals(listOf("small"), shown().media.map { it.id })
    }
}
