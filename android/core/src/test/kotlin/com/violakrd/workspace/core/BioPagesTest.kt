package com.violakrd.workspace.core

import java.security.MessageDigest
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BioPagesTest {
    private val server = MockWebServer()
    private lateinit var bio: BioLinks
    private val cedar get() = BioPage(parse(fixture("bio-page")) as JsonObject)
    private fun fixture(name: String) = java.io.File(System.getProperty("fixtures"), "$name.json").readText()
    private fun parse(words: String) = WorkspaceJson.parseToJsonElement(words)

    @Before fun start() { server.start(); bio = BioLinks(WorkspaceHttp(server.url("/"), okhttp3.CookieJar.NO_COOKIES, "Test")) }
    @After fun stop() = server.close()
    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build())

    @Test fun `a code is the same, square by square, as the website's own`() {
        // Made with the program that the website uses, each with the pattern that it chose.
        for ((text, mask, known) in REFERENCE) {
            val code = QrCode(text, mask)
            val squares = (0 until code.count).joinToString("") { y -> (0 until code.count).joinToString("") { x -> if (code.isDark(x, y)) "1" else "0" } }
            assertEquals(text, known, MessageDigest.getInstance("SHA-256").digest(squares.encodeToByteArray()).joinToString("") { "%02x".format(it) }.take(16))
        }
        assertThrows(IllegalArgumentException::class.java) { QrCode("x".repeat(221)) }
    }

    @Test fun `every kind of link gets the address that the server makes`() {
        assertEquals("https://wa.me/9647501234567", LinkKind.WhatsApp.address("0750 123 4567"))
        assertEquals("https://wa.me/9647501234567", LinkKind.WhatsApp.address("+964 0750 123 4567"))
        assertEquals("https://wa.me/4915112345678", LinkKind.WhatsApp.address("0049 151 12345678"))
        assertEquals("tel:07501234567", LinkKind.Phone.address("٠٧٥٠ ١٢٣ ٤٥٦٧"))
        assertEquals("mailto:hello@example.com", LinkKind.Email.address("mailto:hello@example.com"))
        assertEquals("", LinkKind.Email.address("hello@example"))
        assertEquals("https://t.me/viola_test", LinkKind.Telegram.address("https://t.me/viola_test/"))
        assertEquals("https://www.google.com/maps/search/?api=1&query=Cedar%20Cafe", LinkKind.Maps.address("Cedar Cafe"))
        assertEquals("https://instagram.com/cedar", LinkKind.Web.address("instagram.com/cedar"))
        assertEquals("", LinkKind.Web.address("javascript:alert(1)"))
        assertEquals("", LinkKind.Web.address("just words"))
    }

    @Test fun `a pasted address brings its icon and name, but never over somebody's own`() {
        val new = BioLink.new().leading("https://www.instagram.com/cedar")
        assertEquals("instagram" to "Instagram", new.icon to new.title)
        assertEquals("tiktok" to "TikTok", new.leading("tiktok.com/@cedar").let { it.icon to it.title })
        val own = new.titled("Our photos").drawn("heart").leading("https://facebook.com/cedar")
        assertEquals("heart" to "Our photos", own.icon to own.title)
        assertEquals("phone", BioLink.new().of(LinkKind.Phone).icon)
        assertFalse(own.of(LinkKind.Phone).isLive)
    }

    @Test fun `open now knows the night, the day off and Eid`() {
        val hours = cedar.open!!
        fun at(words: String) = hours.now(Instant.parse(words))
        // Thursday the 24th closes at one in the night, and Friday is closed.
        assertEquals(true to "Open now · until 01:00", at("2026-12-24T21:30:00Z"))
        assertEquals(false to "Closed · opens tomorrow 10:00", at("2026-12-25T10:00:00Z"))
        // New Year closes both days, and the day after is a Saturday.
        assertEquals(false to "Closed · New Year · opens Saturday 10:00", at("2026-12-31T09:00:00Z"))
        assertEquals("New Year" to "Closed", hours.nextWeek(Instant.parse("2026-12-31T09:00:00Z")).first().let { it.name to it.time })
        assertEquals(true to "ئێستا کراوەیە", OpenHours(List(7) { OpenTime("00:00", "00:00") }, emptyList(), "ckb").now(Instant.parse("2026-12-24T10:00:00Z")))
        assertNull(OpenHours(List(7) { null }, emptyList()).now(Instant.now()))
    }

    @Test fun `two people who change one page both keep their work`() {
        val base = cedar
        val mine = base.with("title", "Cedar House").looking("radius" to 30).linked(base.links.map { if (it.id == "a1") it.titled("Winter menu") else it }.filter { it.id != "a5" } + BioLink.new("Mine").let { BioLink(JsonObject(it.whole + ("id" to JsonPrimitive("m1")))) })
        val theirs = base.with("description", "New words").looking("width" to 500).linked(base.links.reversed().map { if (it.id == "a1") it.described("Fresh") else it }.filter { it.id != "a4" } + BioLink(JsonObject(BioLink.new("Theirs").whole + ("id" to JsonPrimitive("t1")))))
        val both = BioPage.merge(base, mine, theirs)
        assertEquals("Cedar House" to "New words", both.title to both.description)
        assertEquals(30 to 500, both.size("radius") to both.size("width"))
        assertEquals(listOf("a3", "a2", "a1", "t1", "m1"), both.links.map { it.id })
        assertEquals("Winter menu" to "Fresh", both.links.first { it.id == "a1" }.let { it.title to it.subtitle })
        assertEquals(cedar.whole["somethingNew"], both.whole["somethingNew"])
        assertEquals(theirs, BioPage.merge(base, base, theirs))
        assertEquals(mine, BioPage.merge(base, mine, base))
    }

    @Test fun `switching the hours off is not undone by the other side`() {
        assertNull(BioPage.merge(cedar, cedar.opening(null), cedar.with("title", "Other")).hours)
        assertEquals(emptyList<SpecialDay>(), BioPage.merge(cedar, cedar.special(emptyList()), cedar.with("title", "Other")).specialDays)
    }

    @Test fun `saving reads the newest page first, and a strange answer is never saved over`() = runBlocking<Unit> {
        answer(cedar.with("description", "From somebody else").whole.toString())
        answer("""{"profile":${cedar.with("title", "Cedar House").whole}}""")
        bio.save("cedar-cafe", cedar, cedar.with("title", "Cedar House"))
        assertEquals("/bio-link/api/profile?profile=cedar-cafe", server.takeRequest().target)
        val sent = server.takeRequest()
        assertEquals("PUT", sent.method)
        assertEquals(server.url("/").toString().trimEnd('/'), sent.headers["Origin"])
        val body = BioPage(parse(sent.body!!.utf8()) as JsonObject)
        assertEquals("Cedar House" to "From somebody else", body.title to body.description)

        answer("""{"title":"Cedar"}""")
        assertTrue(runCatching { bio.save("cedar-cafe", cedar, cedar.with("title", "X")) }.exceptionOrNull() is WorkspaceError.Unreadable)
        assertEquals(3, server.requestCount)
    }

    @Test fun `the list, the clients and the numbers are read`() = runBlocking<Unit> {
        answer(fixture("bio-pages")); answer(fixture("bio-clients")); answer(fixture("bio-stats"))
        val pages = bio.pages()
        assertEquals(listOf(true, false, false), pages.map { it.isAgency })
        assertEquals("https://cedar.violakrd.com", bio.address(pages[1].slug, pages[1].address))
        assertEquals(server.url("/bio-link/blue-hill").toString(), bio.address(pages[2].slug, pages[2].address))
        val clients = bio.clients()
        assertTrue(clients[0].owns("Cedar Cafe & Cake", null))
        assertFalse(clients[0].owns("Cedar Cafe", "14"))
        val stats = bio.stats("cedar-cafe", 30)
        assertEquals(281, stats.taps(cedar.links.first()))
        assertEquals(74, stats.contacts.calls)
    }

    @Test fun `brand colours can always be read`() {
        for (colors in listOf(BrandColors("#6b3f22", "#f1d9b8"), BrandColors("#111111"), BrandColors("#ffffff", "#ffee00"), BrandColors("#ffffff"))) for (theme in BioColors.themes(colors)) {
            assertTrue(BioColors.contrast(theme.colors.getValue("text"), theme.colors.getValue("panel")) >= 7)
            assertTrue(BioColors.contrast(theme.colors.getValue("muted"), theme.colors.getValue("panel")) >= 4.5)
        }
        assertEquals("Nobody chose these.", emptyList<String>(), BioColors.themes(BrandColors("#0F3F35", "#FFD22E")).map { it.label })
        assertEquals(2, BioColors.themes(BrandColors("#6b3f22")).size)
    }

    @Test fun `an address is tidied, and a phone number is found in a line`() {
        assertEquals("cafe-n-1", BioAddress.clean("  Café N° 1! "))
        assertEquals("cedar-", BioAddress.typed("Cedar "))
        assertEquals(listOf("Open 9:00 – 23:00\n" to null, "0750 000 0000" to "07500000000"), phoneParts("Open 9:00 – 23:00\n0750 000 0000"))
    }

    @Test fun `a font that is taken away leaves no text behind`() {
        val page = cedar.withFonts(emptyList())
        assertEquals("sans", page.text("title").font)
        assertEquals("albert", page.text("bio").font)
        assertEquals("serif", cedar.inFont("serif").text("linkTitle").font)
    }
}

private val REFERENCE = listOf(
    Triple("https://cedar.example", 3, "6574eb7694c88cc2"),
    Triple("https://workspace.example.com/bio-link/a-rather-long-name-of-a-page-40", 2, "4c219f4c67c02222"),
    Triple("x".repeat(60), 2, "d58a47b48f3e5eae"),
    Triple("x".repeat(150), 3, "73a35a0b36169f20"),
    Triple("x".repeat(220), 3, "b9b99c2b6bed0afa"),
)
