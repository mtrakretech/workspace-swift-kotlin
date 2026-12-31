package com.violakrd.workspace

import android.net.Uri
import androidx.core.content.FileProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import com.violakrd.workspace.core.*
import com.violakrd.workspace.data.ChatShelf
import com.violakrd.workspace.data.NotNow
import com.violakrd.workspace.data.Settings
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the phone keeps of the chats: how it comes, how it is played meanwhile, and how it leaves. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@androidx.annotation.OptIn(UnstableApi::class)
class ChatShelfTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val film = ByteArray(3 * PartFile.BLOCK + 500) { (it * 31 + it / 977).toByte() }
    private val ranges = ConcurrentLinkedQueue<String>()
    private var knowsRanges = true
    private var refusal: MockResponse? = null
    private var isSlow = false
    private val web = MockWebServer().also { it.dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            refusal?.let { return it }
            val range = request.headers["Range"]; ranges += range.orEmpty()
            val answer = MockResponse.Builder().addHeader("Content-Type", "video/mp4").apply { if (isSlow) throttleBody(64L * 1024, 20, java.util.concurrent.TimeUnit.MILLISECONDS) }
            if (range == null || !knowsRanges) return answer.body(Buffer().write(film)).build()
            val (from, to) = range.removePrefix("bytes=").split("-").let { it[0].toInt() to (it[1].toIntOrNull() ?: film.lastIndex).coerceAtMost(film.lastIndex) }
            return answer.code(206).addHeader("Content-Range", "bytes $from-$to/${film.size}").body(Buffer().write(film, from, to - from + 1)).build()
        }
    }; it.start() }
    private fun shelf(person: Int = 7) = ChatShelf(context, OkHttpClient(), { web.url("/").resolve(it) }, Settings(context)).also { it.free = { 100L shl 30 }; it.isWifi = { true }; it.saves = { false }; it.enter(person) }
    private lateinit var shelf: ChatShelf
    private fun media(id: String = "f", bytes: Long = film.size.toLong(), kind: ChatMedia.Kind = ChatMedia.Kind.Video) = ChatMedia(id, kind, "/files/$id", name = "film.mp4", bytes = bytes, source = id)

    @Before fun start() { shelf = shelf() }
    @After fun stop() { shelf.leave(); Settings(context).keepMedia = KeepMedia.Always; Settings(context).chatLimit = 50; web.close() }

    private fun load(one: ChatMedia = media()): IOException? { var end: Result<IOException?>? = null; shelf.load(one, "t") { end = Result.success(it) }; until("the file") { end != null }; return end!!.getOrNull() }

    @Test fun `a file comes to this phone, stays there, and goes at sign-out`() {
        assertNull(load())
        assertArrayEquals(film, shelf.here(media())!!.readBytes())
        assertNull("nothing is on its way any more", shelf.coming(media()))
        assertEquals(film.size.toLong(), shelf.usage.all)
        val index = context.noBackupFilesDir.resolve("chat-files/7/index.json")
        until("the list") { index.exists() && "\"isWhole\":true" in index.readText().replace(" ", "") || index.exists() && "\"f\"" in index.readText() }
        assertTrue(shelf().isHere(media()))
        shelf.leave()
        assertFalse(context.noBackupFilesDir.resolve("chat-files").exists())
    }

    /** Android remembers the folder of the app, which never changes on a phone. Here every test has a new one. */
    private fun forgetFolder() { (FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>).clear() }

    @Test fun `another app may open it under its own name`() {
        forgetFolder()
        load()
        val address = FileProvider.getUriForFile(context, "${context.packageName}.files", shelf.here(media())!!)
        assertEquals("film.mp4", address.lastPathSegment)
        forgetFolder()
    }

    @Test fun `after a stop it goes on from there`() {
        isSlow = true
        shelf.load(media(), "t")
        until("the first block") { (shelf.coming(media()) ?: 0) >= 30 }
        shelf.stop(media())
        assertNull(shelf.coming(media()))
        isSlow = false
        until("what is here is written down") { shelf.usage.all >= PartFile.BLOCK }
        assertNull(load())
        assertTrue("$ranges", ranges.last().removePrefix("bytes=").substringBefore('-').toLong() >= PartFile.BLOCK)
        assertArrayEquals(film, shelf.here(media())!!.readBytes())
    }

    @Test fun `a server without pieces gives the whole file`() { knowsRanges = false; assertNull(load()); assertArrayEquals(film, shelf.here(media())!!.readBytes()) }
    @Test fun `a file that is bigger than its message said`() { assertNull(load(media(bytes = 900))); assertArrayEquals(film, shelf.here(media())!!.readBytes()) }

    @Test fun `the server's words are said when it cannot give it now`() {
        refusal = MockResponse.Builder().code(503).body("""{"message":"Not available right now. Try again."}""").build()
        val error = load()
        assertTrue(error is NotNow); assertEquals("Not available right now. Try again.", error!!.message)
        assertEquals(0L, shelf.usage.all)
        refusal = MockResponse.Builder().code(409).body("""{"message":"This file is still on its way."}""").build()
        assertEquals("This file is still on its way.", load()!!.message)
    }

    private fun played(from: Int, address: String, most: Int = Int.MAX_VALUE): ByteArray {
        val into = Buffer(); val source = shelf.source.createDataSource(); val bytes = ByteArray(50_000)
        source.open(DataSpec.Builder().setUri(address).setPosition(from.toLong()).build())
        while (into.size < most) { val count = source.read(bytes, 0, minOf(bytes.size.toLong(), most - into.size).toInt()); if (count < 0) break; into.write(bytes, 0, count) }
        source.close()
        return into.readByteArray()
    }

    @Test fun `a film plays while it loads, jumps, and what it brought stays`() {
        val address = shelf.play(media(), "t", "film")!!
        // First its end, as a player does, then from the start.
        assertArrayEquals(film.copyOfRange(2 * PartFile.BLOCK + 9, film.size), played(2 * PartFile.BLOCK + 9, address))
        assertArrayEquals(film.copyOfRange(0, 2 * PartFile.BLOCK), played(0, address, 2 * PartFile.BLOCK))
        val before = ranges.size
        assertArrayEquals(film.copyOfRange(100, 5_000), played(100, address, 4_900))
        assertEquals("the second time from the phone", before, ranges.size)
        assertArrayEquals(film, played(0, address))
        shelf.rest("film")
        assertTrue(shelf.isHere(media()))
        assertArrayEquals(film, shelf.here(media())!!.readBytes())
        assertTrue(shelf.play(media(), "t", "film")!!.startsWith("file:"))
    }
    @Test fun `a refusal is told to the player as one of the server`() {
        refusal = MockResponse.Builder().code(503).build()
        val told = mutableListOf<String>()
        val source = shelf.source.createDataSource()
        source.addTransferListener(object : androidx.media3.datasource.TransferListener {
            override fun onTransferInitializing(source: androidx.media3.datasource.DataSource, spec: DataSpec, isNetwork: Boolean) = Unit
            override fun onTransferStart(source: androidx.media3.datasource.DataSource, spec: DataSpec, isNetwork: Boolean) { told += "start" }
            override fun onBytesTransferred(source: androidx.media3.datasource.DataSource, spec: DataSpec, isNetwork: Boolean, count: Int) = Unit
            override fun onTransferEnd(source: androidx.media3.datasource.DataSource, spec: DataSpec, isNetwork: Boolean) { told += "end" }
        })
        assertThrows(androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException::class.java) { source.open(DataSpec(Uri.parse(shelf.play(media(), "t", "film")))) }
        source.close()
        assertEquals(emptyList<String>(), told)
    }
    @Test fun `a film goes on while the same file is loaded`() {
        val address = shelf.play(media(), "t", "film")!!
        assertNull(load())
        assertArrayEquals(film, played(0, address))
        assertArrayEquals("the copy on the phone is still whole", film, shelf.here(media())!!.readBytes())
    }
    @Test fun `without room it is only played`() {
        shelf.free = { 1L shl 30 }
        assertEquals("There is not enough space on this phone.", load()!!.message)
        assertArrayEquals(film, played(0, shelf.play(media(), "t", "film")!!))
        shelf.rest("film")
        assertEquals(0L, shelf.usage.all)
    }

    @Test fun `what was removed comes back only on a tap`() {
        val message = ChatMessage("m", 2, media = listOf(media()), seq = 1)
        shelf.bring(listOf(message), "t")
        until("the file") { shelf.isHere(media()) }
        shelf.clear("another"); assertTrue(shelf.isHere(media()))
        shelf.clear("t"); assertFalse(shelf.isHere(media()))
        shelf.bring(listOf(message), "t")
        assertNull(shelf.coming(media()))
        assertNull(load()); assertTrue(shelf.isHere(media()))
    }
    @Test fun `big ones and those on mobile data wait for a tap`() {
        fun brings(one: ChatMedia): Boolean { shelf.bring(listOf(ChatMessage("m", 2, media = listOf(one))), "t"); return (shelf.coming(one) != null).also { shelf.stop(one) } }
        assertFalse(brings(media("big", 201L shl 20)))
        assertFalse("still on its way to the server", brings(media("new").copy(waiting = 40)))
        shelf.isWifi = { false }
        assertFalse(brings(media("film")))
        assertTrue(brings(media("photo", kind = ChatMedia.Kind.Photo)))
        shelf.saves = { true }
        assertFalse(brings(media("photo2", kind = ChatMedia.Kind.Photo))); assertTrue(brings(media("voice", kind = ChatMedia.Kind.Voice)))
    }

    @Test fun `a file that is sent moves in and is never cleared before it arrived`() {
        val from = File(context.cacheDir, "chat/x/film.mp4").apply { parentFile!!.mkdirs(); writeBytes(film) }
        val mine = shelf.adopt(ChatMedia("local", ChatMedia.Kind.Video, Uri.fromFile(from).toString(), name = "film.mp4", bytes = film.size.toLong()), "t")
        assertFalse(from.exists()); assertTrue(mine.address, "chat-files/7/" in mine.address)
        shelf.clear(); assertTrue(shelf.isHere(media("local")))
        var left = emptySet<String>(); shelf.onGone = { left = it }
        shelf.sent(listOf(mine), listOf(media("there")), isStillGoing = true)
        shelf.clear(); assertArrayEquals(film, shelf.here(media("there"))!!.readBytes())
        shelf.sent(listOf(media("there")), listOf(media("there")), isStillGoing = false)
        shelf.clear(); assertFalse(shelf.isHere(media("there"))); assertEquals(setOf("there"), left)
    }
}
