package com.violakrd.workspace.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.time.Instant
import java.time.LocalDateTime
import java.time.YearMonth
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.CookieJar
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Font, Logo Brief and the published report. */
class BrandToolsTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer().also { it.start() }
    private val http = WorkspaceHttp(server.url("/"), CookieJar.NO_COOKIES, "Test")
    @After fun stop() = server.close()
    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build())

    // A font with nothing in it but names, one for Windows and one for an old Mac.
    private fun font(vararg names: Triple<Int, Int, String>): ByteArray {
        val words = names.map { (platform, _, text) -> text.toByteArray(if (platform == 1) Charsets.US_ASCII else Charsets.UTF_16BE) }
        val table = ByteBuffer.allocate(6 + names.size * 12 + words.sumOf { it.size }).putShort(0).putShort(names.size.toShort()).putShort((6 + names.size * 12).toShort())
        var at = 0
        names.forEachIndexed { place, (platform, id, _) ->
            table.putShort(platform.toShort()).putShort(1).putShort(0).putShort(id.toShort()).putShort(words[place].size.toShort()).putShort(at.toShort()); at += words[place].size
        }
        words.forEach(table::put)
        val head = ByteArray(54) { it.toByte() }
        val parts = listOf("head" to head, "name" to table.array())
        val out = ByteBuffer.allocate(12 + 32 + 56 + (table.capacity() + 3 and 3.inv())).putInt(0x00010000).putShort(2).putShort(0).putShort(0).putShort(0)
        var offset = 44
        for ((tag, bytes) in parts) { out.put(tag.toByteArray()).putInt(0).putInt(offset).putInt(bytes.size); offset += bytes.size + 3 and 3.inv() }
        out.put(head).putShort(0).put(table.array())
        return out.array()
    }
    private fun names(font: ByteArray): List<String> {
        val all = ByteBuffer.wrap(font)
        val at = (0 until all.getShort(4)).first { String(font, 12 + it * 16, 4) == "name" }.let { all.getInt(12 + it * 16 + 8) }
        val storage = at + all.getShort(at + 4)
        return List(all.getShort(at + 2).toInt()) { place ->
            val record = at + 6 + place * 12
            String(font, storage + all.getShort(record + 10), all.getShort(record + 8).toInt(), if (all.getShort(record).toInt() == 1) Charsets.US_ASCII else Charsets.UTF_16BE)
        }
    }

    @Test fun `a font gets new names and keeps everything else`() {
        val old = font(Triple(3, 1, "Old Family"), Triple(1, 1, "Old Family"), Triple(3, 2, "Bold"))
        val new = FontNames.renamed(old, mapOf(1 to "Viola Sample"))
        assertEquals(listOf("Viola Sample", "Viola Sample", "Bold"), names(new))
        // The whole file adds up to the number that the format asks for.
        assertEquals(0xb1b0afba.toInt(), FontNames.checksum(new))
        assertArrayEquals(old.copyOfRange(44 + 12, 44 + 54), new.copyOfRange(44 + 12, 44 + 54))
        assertEquals(listOf("کوردی"), names(FontNames.renamed(font(Triple(3, 1, "A")), mapOf(1 to "کوردی"))))
    }

    @Test fun `a font that cannot be changed says why`() {
        fun why(work: () -> Unit) = assertThrows(FontProblem::class.java) { work() }.message
        assertEquals("This font has no “Designer”, so it was not changed.", why { FontNames.renamed(font(Triple(3, 1, "A")), mapOf(9 to "Rona")) })
        assertEquals("This font has an old Mac name that takes only plain Latin letters.", why { FontNames.renamed(font(Triple(1, 1, "A")), mapOf(1 to "ڤیۆلا")) })
        assertEquals("Only TTF and OTF fonts can be changed. The original stays as it is.", why { FontNames.renamed("wOF2 and the rest of it".toByteArray(), mapOf(1 to "A")) })
        assertEquals("This font's tables are damaged.", why { FontNames.renamed(font(Triple(3, 1, "A")).copyOf(80), mapOf(1 to "A")) })
        assertEquals("Enter at least one property.", FontNames.problem(mapOf(1 to " ")))
        assertEquals("The PostScript name takes 1 to 63 plain letters and signs, without spaces.", FontNames.problem(mapOf(6 to "Viola Sans")))
        assertNull(FontNames.problem(mapOf(6 to "ViolaSans-Bold")))
    }

    @Test fun `fonts come out of a ZIP and go back into one`() {
        val zip = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { for ((name, words) in listOf("a/One.ttf" to "1", "b/one.TTF" to "2", "__MACOSX/._One.ttf" to "x", "read.txt" to "x")) { it.putNextEntry(ZipEntry(name)); it.write(words.toByteArray()); it.closeEntry() } } }.toByteArray()
        val fonts = FontFiles.unpack(ByteArrayInputStream(zip), folder.newFolder(), FontFiles.MOST_TOGETHER)
        assertEquals(listOf("One.ttf", "one.TTF"), fonts.map { it.name })
        val packed = ByteArrayOutputStream().also { FontFiles.pack(fonts, it) }.toByteArray()
        val back = ZipInputStream(ByteArrayInputStream(packed)).use { all -> generateSequence { all.nextEntry }.map { it.name to String(all.readBytes()) }.toList() }
        assertEquals(listOf("One.ttf" to "1", "one-2.TTF" to "2"), back)
        val place = folder.newFolder()
        assertThrows(FontProblem::class.java) { FontFiles.unpack(ByteArrayInputStream(zip), place, 1) }
        assertEquals(0, place.list()!!.size)
        assertThrows(FontProblem::class.java) { FontFiles.unpack(ByteArrayInputStream("no zip".toByteArray()), place, 100) }
    }

    @Test fun `pictures are taken out of an answer and put back when it is sent`() {
        val text = Fixtures.text("logo-brief-whole")
        val sieve = folder.newFolder()
        val small = PictureSieve(sieve).read(Buffer().writeUtf8(text))
        assertFalse("base64" in small)
        val brief = WorkspaceJson.decodeFromString(LogoBriefDetails.serializer(), small).submission
        // Marks inside the words stay what they are.
        assertEquals("We bake \"fresh\" bread \\ cakes every morning.", brief.data.aboutBusiness)
        val picture = File(brief.data.uploadedLogos.single().dataUrl)
        assertEquals("png" to 70L, picture.extension to picture.length())
        val briefs = LogoBriefs(http, sieve)
        val out = Buffer().also { briefs.write(brief, it) }.readUtf8()
        val first = WorkspaceJson.parseToJsonElement(text).jsonObject.getValue("submission").jsonObject.getValue("data").jsonObject.getValue("uploadedLogos")
        assertEquals(first, WorkspaceJson.parseToJsonElement(out).jsonObject.getValue("data").jsonObject.getValue("uploadedLogos"))
    }

    @Test fun `a large picture comes through whole`() {
        val bytes = ByteArray(300_001) { (it * 31).toByte() }
        val body = Buffer().writeUtf8("""{"a":"data:image/jpeg;base64,""").writeUtf8(okio.ByteString.of(*bytes).base64()).writeUtf8("""","b":"data:image/svg+xml,<svg>"}""")
        val read = WorkspaceJson.parseToJsonElement(PictureSieve(folder.root).read(body)).jsonObject
        assertArrayEquals(bytes, File(read.getValue("a").jsonPrimitive.content).readBytes())
        assertEquals("data:image/svg+xml,<svg>", read.getValue("b").jsonPrimitive.content)
    }

    @Test fun `a brief that names another file of the phone never gets it`() {
        val secret = folder.newFile("secret").apply { writeText("cookie") }
        val briefs = LogoBriefs(http, folder.newFolder())
        val brief = LogoBrief(data = LogoAnswers(uploadedLogos = listOf(BriefPicture("1", "a", secret.path))))
        assertNull(briefs.file(brief.data.uploadedLogos.single()))
        val out = Buffer().also { briefs.write(brief, it) }.readUtf8()
        assertFalse("base64" in out)
    }

    @Test fun `a change goes to the brief's service with the site's own address`() = runTest {
        answer("""{"submission":{"id":"b1"}}""")
        LogoBriefs(http, folder.root).setStatus("b1", "approved")
        val sent = server.takeRequest()
        assertEquals("PATCH /logo-brief/api/admin/submissions/b1/status", "${sent.method} ${sent.url.encodedPath}")
        assertEquals(server.url("/").toString().trimEnd('/'), sent.headers["Origin"])
        assertEquals("""{"status":"approved"}""", sent.body!!.utf8())
    }

    @Test fun `a service that could not ask the workspace signs nobody out`() = runTest {
        answer("""{"error":"Authentication required"}""", 401)
        answer("""{"user":{"id":1}}""")
        val problem = runCatching { LogoBriefs(http, folder.root).all() }.exceptionOrNull()
        assertTrue(problem is WorkspaceError.Server)
        answer("""{"error":"Authentication required"}""", 401)
        answer("""{"message":"Unauthenticated."}""", 401)
        assertTrue(runCatching { LogoBriefs(http, folder.root).all() }.exceptionOrNull() is WorkspaceError.SignedOut)
    }

    @Test fun `a brief is complete step by step`() {
        assertEquals(setOf("brandNameEnglish", "languages", "industry", "aboutBusiness"), LogoAnswers().problems(1).keys)
        assertTrue(LogoAnswers().problems(2).isEmpty() && LogoAnswers().problems(4).isEmpty())
        assertEquals(setOf("logoType"), LogoAnswers().problems(3).keys)
        assertEquals(setOf("email"), LogoAnswers(fullName = "A", phoneWhatsApp = "1", email = "a@b").problems(5).keys)
        val briefs = Fixtures.json("logo-brief-list").getValue("submissions").jsonArray.map { WorkspaceJson.decodeFromJsonElement(LogoBrief.serializer(), it) }
        assertEquals(listOf("b2"), briefs.shown(" north g", null).map { it.id })
        assertEquals(listOf("b1"), briefs.shown("", "Restaurant").map { it.id })
        assertEquals("In progress", briefs[0].statusName)
        val sections = briefs[0].data.sections().toMap()
        assertEquals("English, Kurdish", sections.getValue("Business information").toMap()["Languages"])
        assertNull(sections.getValue("Business information").toMap()["Brand name (AR)"])
    }

    @Test fun `links say how they stand and keep a time that nobody changed`() {
        val now = Instant.parse("2026-12-29T09:00:00Z")
        val links = Fixtures.read("logo-brief-links", kotlinx.serialization.json.JsonObject.serializer()).getValue("links").jsonArray.map { WorkspaceJson.decodeFromJsonElement(BriefLink.serializer(), it) }
        assertEquals(listOf("Active", "Revoked", "Deactivated"), links.map { it.state(now) })
        assertEquals("in 2 days", BriefLink.remaining(links[0].pinExpiresAt, now))
        assertEquals("in 1 min" to "expired", BriefLink.remaining("2026-12-29T09:00:20Z", now) to BriefLink.remaining("2026-12-29T09:00:00Z", now))
        val draft = BriefLinkDraft(links[2])
        assertEquals(LocalDateTime.of(2026, 12, 12, 12, 0), draft.linkExpires)
        assertNull(draft.problem(now, links[2]))
        assertEquals("2026-12-12T09:00:00.000Z", draft.body(links[2]).getValue("linkExpiresAt").jsonPrimitive.content)
        assertEquals("2026-12-30T07:05:00.000Z", draft.copy(linkExpires = LocalDateTime.of(2026, 12, 30, 10, 5)).body(links[2]).getValue("linkExpiresAt").jsonPrimitive.content)
        assertEquals("Choose a time in the future.", BriefLinkDraft(pin = "123456", pinExpires = LocalDateTime.of(2026, 12, 1, 0, 0)).problem(now))
        assertEquals("The PIN has exactly 6 digits.", BriefLinkDraft(pin = "12").problem(now))
        assertEquals("lana-s-bakery", BriefLinkDraft.slug("Lana's Bakery"))
    }

    @Test fun `published work belongs to its month in Erbil`() = runTest {
        answer(Fixtures.text("published-work"))
        val work = MonthlyReports(http).published(Access(Account(1, "a@example.com", "A", accountType = AccountType.Client))).first()
        assertEquals("/monthly-report/api/scoped-reports", server.takeRequest().url.encodedPath)
        val december = work.inMonth(YearMonth.of(2026, 12))
        assertEquals(listOf("Reel", "Carousel"), december.map { it.format })
        assertEquals(listOf("Design"), work.inMonth(YearMonth.of(2027, 1)).map { it.format })
        assertEquals("\"Date\",\"Platform\",\"Type\",\"URL\"\n\"2026-12-04\",\"'=1+1\",\"a\"\"b\",\"\"", listOf(PublishedPost("2026-12-04", "=1+1", "a\"b")).asTable())
    }
}
