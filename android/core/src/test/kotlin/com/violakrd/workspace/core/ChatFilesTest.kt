package com.violakrd.workspace.core

import java.io.File
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val MB = 1L shl 20
private const val GB = 1L shl 30

/** The files of the chats: how big they may be, how they go up in parts, and what a phone keeps of them. */
class ChatFilesTest {
    @get:Rule val folder = TemporaryFolder()

    /** A pretend server that keeps the parts it was given. [lost] parts are refused once, as by a bad connection. */
    private class Server : Dispatcher() {
        val web = MockWebServer().also { it.dispatcher = this; it.start() }
        val asked = ConcurrentLinkedQueue<String>()
        val headers = ConcurrentLinkedQueue<String>()
        val parts = ConcurrentHashMap<String, MutableSet<Int>>()
        val messages = ConcurrentLinkedQueue<String>()
        val lost = mutableSetOf<Int>()
        var knowsParts = true
        var ready: () -> MockResponse = { answer("""{"message":{"id":"m","seq":4,"from":7,"at":1798000004,"media":[{"id":"f","kind":"video","address":"/f","waiting":null}]}}""") }

        fun answer(body: String, code: Int = 200) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
        private fun field(body: String, name: String) = Regex("name=\"$name\".*?\r\n\r\n(.*?)\r\n", RegexOption.DOT_MATCHES_ALL).find(body)!!.groupValues[1]

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.url.encodedPath.removePrefix("/clients-calendar/workspace/")
            headers += "$path ${request.headers["X-Viola-Files"]}"
            if (path == "csrf") return answer("""{"token":"t"}""")
            asked += "${request.method} $path"
            return when {
                path == "chats/upload" -> {
                    val text = request.body!!.toByteArray().toString(Charsets.ISO_8859_1)
                    val part = (field(text, "offset").toLong() / ChatService.PART).toInt()
                    if (lost.remove(part)) return answer("""{"message":"Busy"}""", 503)
                    parts.getOrPut(field(text, "upload")) { mutableSetOf() } += part
                    answer("{}")
                }
                path.startsWith("chats/upload/") -> if (!knowsParts) answer("{}", 405) else parts[path.substringAfterLast('/')].orEmpty().sorted().let { answer("""{"received":0,"parts":$it}""") }
                path == "chats/storage" -> answer("""{"people":[{"id":5,"gb":50},{"id":6,"gb":100}]}""")
                path.startsWith("chats/storage/") -> { messages += request.body!!.utf8(); answer("""{"ok":true}""") }
                path.endsWith("/ready") -> ready()
                path.endsWith("/messages") -> { messages += request.body!!.utf8(); answer("""{"message":{"id":"m","seq":4,"from":7,"at":1798000004,"media":[{"id":"f","kind":"video","address":"/f","preview":"/f/p","waiting":0}]}}""") }
                else -> answer("""{"message":"Nothing here"}""", 404)
            }
        }
    }
    private val server = Server()
    private lateinit var chats: ChatService
    @Before fun start() {
        val vault = object : CookieVault { override fun read() = emptyList<String>(); override fun write(cookies: List<String>) = Unit }
        chats = Workspace(WorkspaceHttp(server.web.url("/"), SessionCookies(server.web.url("/"), vault), "ViolaTest/1")).chats
    }
    @After fun stop() = server.web.close()

    private fun file(name: String, bytes: Long): File = folder.newFile(name).also { java.io.RandomAccessFile(it, "rw").use { file -> file.setLength(bytes) } }
    private fun outgoing(bytes: Long, knowsParts: Boolean = true, kind: ChatMedia.Kind = ChatMedia.Kind.Video): ChatOutgoing {
        val film = file("film.mp4", bytes); val still = file("still.jpg", 900)
        val media = ChatMedia("f1", kind, film.toURI().toString(), still.toURI().toString(), "film.mp4", bytes, 720, 405, 12.0)
        return ChatOutgoing.of("t", ChatMessage("m", 7, "Look", Instant.ofEpochSecond(1_798_000_000), media = listOf(media)), knowsParts)
    }
    private val sender get() = ChatSender(chats) { }

    // How big a file may be

    @Test fun `the server says how big a file may be, and an older one says nothing`() {
        val new = WorkspaceJson.decodeFromString(ChatList.serializer(), """{"chats":[],"people":[],"files":{"limits":{"photo":30,"video":1700,"voice":20,"music":1700,"file":1700},"phone":20}}""").files!!
        assertEquals(20, new.phone)
        assertNull(new.limits.refusal(ChatMedia.Kind.Video, 1700 * MB))
        assertEquals("The file is larger than 1700 MB.", new.limits.refusal(ChatMedia.Kind.Video, 1700 * MB + 1))
        assertNull(WorkspaceJson.decodeFromString(ChatList.serializer(), """{"chats":[]}""").files)
        val today = ChatFilesRule()
        assertEquals(50, today.phone)
        assertEquals(listOf(30, 300, 20, 50, 100), ChatMedia.Kind.entries.map(today.limits::most))
    }

    @Test fun `each big file of an album goes as a message of its own`() {
        fun media(id: String, bytes: Long) = ChatMedia(id, ChatMedia.Kind.Video, "file:///$id", bytes = bytes)
        val message = ChatMessage("m", 7, "Look", media = listOf(media("a", 30 * MB), media("b", 2 * MB), media("c", 20 * MB), media("d", 21 * MB)), replyTo = "q")
        assertEquals(listOf(message), message.apart(false))
        val all = message.apart(true)
        assertEquals(listOf(listOf("b", "c"), listOf("a"), listOf("d")), all.map { one -> one.media.map { it.id } })
        // The words go with the first one.
        assertEquals(listOf("Look", "", ""), all.map { it.text }); assertEquals(listOf("q", null, null), all.map { it.replyTo })
        assertEquals(3, all.map { it.id }.toSet().size)
        assertEquals("m", all[0].id)
        val alone = message.copy(media = listOf(media("a", 30 * MB)))
        assertEquals(listOf(alone), alone.apart(true))
        // What the server has already needs no upload, however big it is.
        val known = message.copy(media = listOf(media("a", 30 * MB).copy(source = "x"), media("b", 1)))
        assertEquals(listOf(known), known.apart(true))
    }

    // Sending in parts

    @Test fun `the parts of a file`() {
        val parts = ChatParts(2L * ChatService.PART + 10)
        assertEquals(3, parts.count)
        assertEquals(10L, parts.length(2)); assertEquals(ChatService.PART.toLong(), parts.length(0)); assertEquals(2L * ChatService.PART, parts.offset(2))
        assertEquals(listOf(1), parts.missing(setOf(0, 2)))
        assertEquals(ChatService.PART + 10L, parts.received(setOf(0, 2, 9)))
        assertEquals(1, ChatParts(ChatService.PART.toLong()).count)
    }

    @Test fun `every request of the chats says that this app is a new one`() {
        runBlocking { chats.uploaded("x") }
        assertEquals(listOf("chats/upload/x 2"), server.headers.toList())
    }

    @Test fun `a small file goes up before its message`() = runBlocking {
        val out = outgoing(9 * MB)
        assertFalse(out.waits)
        val sent = sender.place(out) { }
        assertEquals(4L, sent.seq)
        assertEquals(setOf(0, 1), server.parts.values.single())
        val media = WorkspaceJson.parseToJsonElement(server.messages.single()).jsonObject["media"]!!.jsonArray.single().jsonObject
        assertFalse("waiting" in media)
        assertEquals(server.parts.keys.single(), media["upload"]!!.jsonPrimitive.content)
    }

    @Test fun `a big file is seen before it is there`() = runBlocking {
        val out = outgoing(21 * MB)
        assertTrue(out.waits)
        assertEquals(0, sender.place(out) { }.media.single().waiting)
        // Only the picture went up until now.
        assertEquals(setOf(out.poster), server.parts.keys.toSet())
        val media = WorkspaceJson.parseToJsonElement(server.messages.single()).jsonObject["media"]!!.jsonArray.single().jsonObject
        assertEquals(mapOf("upload" to out.uploads["f1"], "kind" to "video", "name" to "film.mp4", "seconds" to "12.0", "waiting" to "true", "size" to "${21 * MB}", "poster" to out.poster, "width" to "720", "height" to "405"), media.mapValues { it.value.jsonPrimitive.content })
        val seen = mutableListOf<Int>(); var isWhole = false
        val done = sender.fill(out, { seen += it }) { isWhole = true }
        assertNull(done.media.single().waiting)
        assertTrue(isWhole)
        assertEquals(setOf(0, 1, 2, 3), server.parts[out.uploads["f1"]!!])
        assertEquals(seen.sorted(), seen); assertEquals(100, seen.last())
        assertEquals("POST chats/t/messages/m/ready", server.asked.last())
    }

    @Test fun `after a closed app only the missing parts go up`() = runBlocking {
        val out = outgoing(21 * MB)
        server.parts[out.uploads["f1"]!!] = mutableSetOf(0, 2)
        val seen = mutableListOf<Int>()
        sender.fill(out, { seen += it }) { }
        assertEquals(2, server.asked.count { it == "POST chats/upload" })
        assertTrue("$seen", seen.first() >= 57)
    }

    @Test fun `a file that is whole on the server is not sent a second time`() = runBlocking {
        // The server has taken it already, so it knows the upload no more.
        sender.fill(outgoing(21 * MB).copy(isWhole = true), { }) { }
        assertEquals(listOf("POST chats/t/messages/m/ready"), server.asked.toList())
    }

    @Test fun `a part that got lost is sent again`() = runBlocking {
        server.lost += 1
        sender.place(outgoing(9 * MB)) { }
        assertEquals(setOf(0, 1), server.parts.values.single())
        assertEquals(3, server.asked.count { it == "POST chats/upload" })
    }

    @Test fun `while the server prepares it, the message still waits`() = runBlocking {
        server.ready = { server.answer("""{"message":{"id":"m","seq":4,"from":7,"at":1,"media":[{"id":"f","kind":"video","waiting":100}]},"working":true}""", 202) }
        assertEquals(100, sender.fill(outgoing(21 * MB), { }) { }.media.single().waiting)
    }

    @Test fun `an older server gets a file as before, however big it is`() = runBlocking {
        server.knowsParts = false
        val out = outgoing(25 * MB, knowsParts = false)
        assertFalse(out.waits)
        sender.place(out) { }
        assertEquals(0, server.asked.count { it.startsWith("GET") })
        assertEquals(setOf(0, 1, 2, 3, 4), server.parts.values.single())
        // Its parts must come without a gap, so a second try begins again under a new name.
        sender.place(out) { }
        assertEquals(2, server.parts.size)
    }

    @Test fun `a file that is gone from the phone is said in plain words`() {
        val out = outgoing(9 * MB)
        folder.root.resolve("film.mp4").delete()
        val problem = runCatching { runBlocking { sender.place(out) { } } }.exceptionOrNull()
        assertEquals("This file is not on this phone any more.", problem?.message)
    }

    // What a phone keeps

    private fun kept(id: String, bytes: Long, opened: Long, chat: String = "t", kind: ChatMedia.Kind = ChatMedia.Kind.Video) = KeptFile(id, chat, kind, bytes, opened = opened)

    @Test fun `over the limit the file opened longest ago goes first`() {
        val files = listOf(kept("new", 2 * GB, 30), kept("old", 2 * GB, 10), kept("middle", 2 * GB, 20))
        fun leaving(most: Long, free: Long = 100 * GB, needed: Long = 0, held: Set<String> = emptySet()) = ChatKeeping.leaving(files, most, free, needed, held = held)
        assertEquals(emptyList<String>(), leaving(6 * GB))
        assertEquals(listOf("old"), leaving(5 * GB))
        assertEquals(listOf("old", "middle"), leaving(5 * GB, needed = 1 * GB + 1))
        // What is being sent or played stays.
        assertEquals(listOf("middle"), leaving(5 * GB, held = setOf("old")))
        // 5 GB of the phone stay free, whatever the limit says.
        assertEquals(listOf("old"), leaving(50 * GB, free = 4 * GB))
        assertEquals(listOf("old", "middle"), leaving(50 * GB, free = 4 * GB, needed = 2 * GB))
    }

    @Test fun `a file for which there is no room is not loaded`() {
        val files = listOf(kept("a", 1 * GB, 1))
        assertTrue(ChatKeeping.hasRoom(files, 5 * GB, 6 * GB, 1 * GB))
        assertTrue("the old one makes room", ChatKeeping.hasRoom(files, 5 * GB, 6 * GB, 2 * GB))
        assertFalse(ChatKeeping.hasRoom(files, 5 * GB, 6 * GB, 2 * GB, held = setOf("a")))
        assertFalse(ChatKeeping.hasRoom(files, 5 * GB, 6 * GB, 3 * GB))
        assertFalse("more than the limit", ChatKeeping.hasRoom(files, 5 * GB, 100 * GB, 6 * GB))
    }

    @Test fun `keep media counts from the last opening`() {
        val day = 86_400_000L; val now = 100 * day
        val files = listOf(kept("today", 1, now), kept("8 days", 1, now - 8 * day), kept("31 days", 1, now - 31 * day))
        fun leaving(keep: KeepMedia) = ChatKeeping.leaving(files, 5 * GB, 100 * GB, keep = keep, now = now, held = emptySet())
        assertEquals(emptyList<String>(), leaving(KeepMedia.Always))
        assertEquals(listOf("31 days"), leaving(KeepMedia.Month))
        assertEquals(listOf("31 days", "8 days"), leaving(KeepMedia.Week))
        assertEquals(listOf("1 week", "1 month", "Always"), KeepMedia.entries.map { it.title })
    }

    @Test fun `what comes by itself`() {
        fun comes(kind: ChatMedia.Kind, bytes: Long, isWifi: Boolean = true, saves: Boolean = false) = ChatKeeping.comesByItself(kind, bytes, isWifi, saves)
        for (kind in listOf(ChatMedia.Kind.Photo, ChatMedia.Kind.Voice)) assertTrue(comes(kind, MB, isWifi = false))
        for (kind in listOf(ChatMedia.Kind.Video, ChatMedia.Kind.Music, ChatMedia.Kind.File)) {
            assertTrue(comes(kind, 200 * MB)); assertFalse(comes(kind, 200 * MB + 1)); assertFalse(comes(kind, MB, isWifi = false))
        }
        // Whoever saves gets the voices only. The small pictures come with the chat anyway.
        assertEquals(listOf(ChatMedia.Kind.Voice), ChatMedia.Kind.entries.filter { comes(it, MB, saves = true) })
    }

    @Test fun `what the storage page adds up`() {
        val use = ChatUsage(listOf(kept("a", 60, 1, "t", ChatMedia.Kind.Photo), kept("b", 30, 1, "g", ChatMedia.Kind.Music), kept("c", 10, 1, "g", ChatMedia.Kind.File), kept("d", 100, 1, "g")))
        assertEquals(200L, use.all)
        assertEquals(listOf(ChatUsage.Part.Photos to 60L, ChatUsage.Part.Videos to 100L, ChatUsage.Part.Voices to 0L, ChatUsage.Part.Files to 40L), use.parts)
        assertEquals(listOf("g" to 140L, "t" to 60L), use.chats)
        assertEquals(listOf("30%", "50%", "0%", "20%"), use.parts.map { use.share(it.second) })
        assertEquals("0%", ChatUsage(emptyList()).share(0))
    }

    // A file that is still loading

    @Test fun `a film plays from what is here, and what is missing is known`() {
        val size = 3 * PartFile.BLOCK + 5L
        val whole = ByteArray(size.toInt()) { (it * 31 % 251).toByte() }
        fun part() = PartFile(folder.root.resolve("p"), folder.root.resolve("p.marks"), size)
        var file = part()
        assertEquals(0 until size, file.gap()); assertEquals(0, file.percent)
        // Somebody jumped into the middle of the second block: that one is not whole, the third is.
        val from = PartFile.BLOCK + 100
        file.writer(from.toLong()).use { it.write(whole, from, 2 * PartFile.BLOCK - 100) }
        assertEquals(0L, file.readable(from.toLong())); assertEquals(PartFile.BLOCK.toLong(), file.readable(2L * PartFile.BLOCK))
        assertEquals(0L until 2L * PartFile.BLOCK, file.gap())
        // It is still known after the app was closed.
        file = part()
        assertEquals(PartFile.BLOCK - 7L, file.readable(2L * PartFile.BLOCK + 7))
        assertEquals(0L until 2L * PartFile.BLOCK, file.gap())
        assertEquals(3L * PartFile.BLOCK until size, file.gap(2L * PartFile.BLOCK))
        file.writer(0).use { writer -> for (at in 0 until 2 * PartFile.BLOCK step 1000) writer.write(whole, at, minOf(1000, 2 * PartFile.BLOCK - at)) }
        assertFalse(file.isWhole)
        file.writer(3L * PartFile.BLOCK).use { it.write(whole, 3 * PartFile.BLOCK, 5) }
        assertTrue(file.isWhole); assertNull(file.gap()); assertEquals(100, file.percent); assertEquals(size, file.loaded)
        val read = ByteArray(size.toInt()); var at = 0
        while (at < size) { val count = file.read(at.toLong(), read, at, 70_000); assertTrue(count > 0); at += count }
        assertArrayEquals(whole, read)
        file.close()
    }

    @Test fun `marks of another file count for nothing`() {
        PartFile(folder.root.resolve("p"), folder.root.resolve("p.marks"), 10).use { file -> file.writer(0).use { it.write(ByteArray(10), 0, 10) }; assertTrue(file.isWhole) }
        PartFile(folder.root.resolve("p"), folder.root.resolve("p.marks"), 11).use { assertFalse(it.isWhole) }
        folder.root.resolve("p").delete()
        PartFile(folder.root.resolve("p"), folder.root.resolve("p.marks"), 11).use { assertEquals(0L, it.loaded) }
    }

    // The limit of each person

    @Test fun `how much each phone may keep is read and changed`() = runBlocking {
        assertEquals(mapOf(5 to 50, 6 to 100), chats.phones())
        chats.setPhone(5, 20)
        assertEquals("PUT chats/storage/5", server.asked.last())
        assertEquals("""{"gb":20}""", server.messages.last())
    }

    @Test fun `what is on its way survives a closed app`() {
        val out = outgoing(21 * MB)
        assertEquals(out, WorkspaceJson.decodeFromString(ChatOutgoing.serializer(), WorkspaceJson.encodeToString(ChatOutgoing.serializer(), out)))
        val talk = ChatTalk(listOf(ChatMessage("a", 7, "x", state = ChatMessage.State.Sending), ChatMessage("b", 7, "x", state = ChatMessage.State.Sending)))
        assertEquals(listOf(ChatMessage.State.Failed, ChatMessage.State.Sending), talk.keeping(setOf("b")).messages.map { it.state })
    }

    @Test fun `a waiting message says how far it is`() {
        val talk = ChatTalk().taking(WorkspaceJson.decodeFromString(ChatTalk.Page.serializer(), """{"messages":[{"id":"m","seq":1,"from":2,"at":${Instant.now().epochSecond},"media":[{"id":"f","kind":"video","address":"/f","preview":"/p","waiting":40}]}],"revision":2,"isWhole":true}"""))
        assertEquals(40, talk.messages.single().media.single().waiting)
        assertTrue(talk.messages.single().isWaiting)
        assertFalse(ChatMessage("x", 2, media = listOf(ChatMedia("f"))).isWaiting)
    }
}
