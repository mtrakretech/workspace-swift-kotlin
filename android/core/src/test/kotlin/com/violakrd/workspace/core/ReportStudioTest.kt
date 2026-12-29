package com.violakrd.workspace.core

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.CookieJar
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** The Monthly Report builder, against a server that keeps the document like the real one. */
class ReportStudioTest {
    private val server = MockWebServer()
    private val asked = mutableListOf<Pair<String, String>>()
    @Volatile private var store = Fixtures.text("report-store")
    @Volatile private var catalog: String? = Fixtures.text("report-store-clients")
    private val answers = mutableMapOf<String, ArrayDeque<Pair<Int, String>>>()
    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val call = "${request.method} ${request.url.encodedPath}"
                val body = request.body?.utf8().orEmpty()
                synchronized(asked) { asked += call to body }
                val (code, text) = answers[call]?.removeFirstOrNull() ?: when (call) {
                    "GET /monthly-report/api/workspace" -> 200 to store
                    "POST /monthly-report/api/workspace" -> { store = """{"workspace":$body}"""; 200 to """{"ok":true}""" }
                    "GET /clients-calendar/workspace/report-catalog" -> catalog?.let { 200 to it } ?: (500 to """{"error":"x"}""")
                    else -> 404 to "{}"
                }
                return MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(text).build()
            }
        }
        server.start()
    }
    private val reports = MonthlyReports(WorkspaceHttp(server.url("/"), CookieJar.NO_COOKIES, "Test")) {}
    @After fun stop() = server.close()
    private fun answer(call: String, vararg all: String, code: Int = 200) { answers.getOrPut(call) { ArrayDeque() } += all.map { code to it } }
    private fun saved() = WorkspaceJson.parseToJsonElement(store).jsonObject.getValue("workspace").jsonObject
    private fun saved(id: String) = saved().getValue("clients").jsonArray.map { it.jsonObject }.first { it.word("id") == id }
    private fun writes() = asked.count { it.first == "POST /monthly-report/api/workspace" }

    private val december = ReportPeriod.of(YearMonth.of(2026, 12))

    @Test fun `clients of the calendar find their place in the document`() = runTest {
        val book = reports.book()
        assertEquals(listOf("s1", "s3", "calendar-13"), book.shown.map { it.id })
        // By its name although it is written differently, and one that left the calendar is kept out of sight.
        assertEquals("12", book.clients.first { it.id == "s3" }.calendarId)
        assertTrue(book.clients.any { it.id == "s2" })
        catalog = null
        assertEquals(listOf("s1", "s2", "s3"), reports.book().shown.map { it.id })
    }

    @Test fun `posts are counted by day in Erbil, network and exclusion`() = runTest {
        val book = reports.book()
        val choice = book.firstChoice(LocalDate.of(2027, 1, 5))
        assertEquals(ReportChoice(december, setOf(ReportNetwork.Instagram, ReportNetwork.Facebook)), choice)
        val cafe = book.shown.first()
        assertEquals(listOf("C1", "C3", "C4"), cafe.posts(choice, book.zone).map { it.code })
        val month = book.progress(cafe, choice, LocalDate.of(2027, 1, 5))
        assertEquals(PostCount(2, 1) to PostCount(10, 5), month.published to month.promised)
        val week = book.progress(cafe, choice.copy(period = ReportPeriod.weekOf(LocalDate.of(2026, 12, 29))), LocalDate.of(2027, 1, 5))
        assertEquals(PostCount(1, 1) to PostCount(3, 1), week.published to week.promised)
        assertEquals(PostCount(8, 4), cafe.promised(YearMonth.of(2026, 11)))
    }

    @Test fun `periods are called what the website calls them`() {
        assertEquals("December 2026" to "Dec 1, 2026 – Dec 31, 2026", december.label to december.range)
        assertEquals("Weekly · Dec 26, 2026 – Jan 1, 2027", ReportPeriod.weekOf(LocalDate.of(2026, 12, 26)).label)
        assertEquals(LocalDate.of(2026, 12, 19), ReportPeriod.weekOf(LocalDate.of(2026, 12, 25)).from)
        assertEquals(listOf("All fetched dates", "From Dec 3, 2026", "Through Dec 3, 2026"), LocalDate.of(2026, 12, 3).let { listOf(ReportPeriod(), ReportPeriod(from = it), ReportPeriod(to = it)) }.map { it.label })
    }

    @Test fun `the same post is known by any of its links`() {
        assertEquals("instagram:abc-1", PostLinks.key("https://instagram.com/reel/ABC-1/?utm=2"))
        assertEquals("tiktok:123", PostLinks.key("https://m.tiktok.com/@a.b/video/123?x=1"))
        assertEquals("facebook:55", PostLinks.key("https://www.facebook.com/photo.php?fbid=55&set=a"))
        assertEquals("facebook:abc", PostLinks.key("https://m.facebook.com/share/v/ABC/"))
        assertNull(PostLinks.key("https://instagram.com/cafe.sample/"))
        assertNull(PostLinks.key("https://instagram.com.evil.example/p/ABC/"))
        assertNull(PostLinks.key("javascript:alert(1)"))
        assertEquals("@cafe.sample", PostLinks.handle("https://www.instagram.com/cafe.sample/", "Cafe"))
    }

    @Test fun `a change keeps what somebody else did in the meantime and what this app does not know`() = runTest {
        val old = reports.book()
        store = store.replace("\"Old Shop\"", "\"New Name\"")
        val book = reports.saveClient("s1", " Cafe Two ", old.clients.first().links, listOf("https://www.instagram.com/p/X1/"), emptyList())
        assertEquals("Cafe Two" to 1, book.clients.first().name to writes())
        assertEquals("New Name", saved("s2").word("name"))
        assertEquals("kept", saved("s1").word("colour"))
        assertEquals("@cafe.sample", saved("s1").word("handle"))
        assertEquals("<p>Thank you for a <strong>great month</strong>.</p>", saved("s1").word("reportNote"))
        assertEquals(6, saved("s1").getValue("posts").jsonArray.size)
        assertEquals("""{"kept":true}""", saved().getValue("settings").jsonObject.getValue("somethingNew").toString())
        assertEquals("[0,2]", saved().getValue("selectedClients").toString())
    }

    @Test fun `nothing is saved over a document that could not be read`() = runTest {
        for ((code, wrong) in listOf(200 to "{}", 200 to """{"workspace":"later"}""", 200 to """{"workspace":{"settings":{}}}""", 500 to "{}", 200 to "[]")) {
            answers["GET /monthly-report/api/workspace"] = ArrayDeque(listOf(code to wrong))
            assertThrows(WorkspaceError::class.java) { runBlocking { reports.delete("s1") } }
        }
        assertEquals(0, writes())
        // An agency without a document yet is no mistake.
        store = """{"workspace":null}"""; catalog = """{"clients":[]}"""
        assertEquals(1, reports.saveClient(null, "First", mapOf(ReportNetwork.Instagram to "https://instagram.com/first"), emptyList(), emptyList()).clients.size)
    }

    @Test fun `a removed client is not brought back by an edit`() = runTest {
        assertThrows(WorkspaceError.Server::class.java) { runBlocking { reports.link("gone", isExcluded = true, "https://www.instagram.com/p/Z/", isAdded = true) } }
        assertEquals(0, writes())
    }

    @Test fun `deleting moves the places that the document remembers`() = runTest {
        reports.delete("s2")
        assertEquals(listOf("s1", "s3", "calendar-13"), saved().getValue("clients").jsonArray.map { it.jsonObject.word("id") })
        assertEquals("[0,1]" to "2", saved().getValue("selectedClients").toString() to saved().getValue("selectedClient").toString())
    }

    @Test fun `one link is added or taken away beside the others`() = runTest {
        reports.link("s1", isExcluded = true, "https://www.instagram.com/p/EEE555/", isAdded = true)
        assertEquals(1, saved("s1").words("excludedPostUrls").size)
        reports.link("s1", isExcluded = true, "https://www.tiktok.com/@a/video/9", isAdded = true)
        reports.link("s1", isExcluded = true, "https://www.instagram.com/reel/eee555/?x=1", isAdded = false)
        assertEquals(listOf("https://www.tiktok.com/@a/video/9"), saved("s1").words("excludedPostUrls"))
    }

    @Test fun `a sync adds new posts, freshens known ones and forgets none`() = runTest {
        val start = "POST /monthly-report/api/source/start"
        val status = "GET /monthly-report/api/source/status"
        answer(start, """{"runId":"run1","datasetId":"d1"}""", """{"runId":"run2","datasetId":""}""", """{"runId":"run3"}""")
        answer(status, """{"status":"RUNNING","datasetId":"d1"}""")
        answer(status, "{}", code = 503)
        answer(status, """{"status":"SUCCEEDED","items":${Fixtures.text("report-source-instagram")}}""", """{"status":"SUCCEEDED","items":[]}""", """{"status":"SUCCEEDED","items":${Fixtures.text("report-source-facebook")}}""")
        val book = reports.book()
        val choice = book.firstChoice(LocalDate.of(2026, 12, 29))
        // Somebody edits while the collector is at work.
        store = store.replace("\"Old Shop\"", "\"New Name\"")
        val steps = mutableListOf<String>()
        val fetched = reports.sync.fetch(book, book.clients.first(), choice, { Instant.parse("2026-12-29T09:00:00Z") }) { steps += it }
        assertEquals(0, writes())
        val new = reports.keep(fetched)
        assertEquals(listOf("Fetching Instagram for Cafe Sample", "Fetching Facebook for Cafe Sample"), steps)
        val questions = asked.filter { it.first == start }.map { WorkspaceJson.parseToJsonElement(it.second).jsonObject }
        assertEquals("""{"directUrls":["https://www.instagram.com/cafe.sample/"],"resultsType":"posts","resultsLimit":200,"onlyPostsNewerThan":"2026-12-01"}""", questions[0].getValue("input").toString())
        assertEquals("""{"directUrls":["https://www.instagram.com/p/OLD1/"],"resultsType":"posts","resultsLimit":1}""", questions[1].getValue("input").toString())
        val posts = saved("s1").getValue("posts").jsonArray.map { it.jsonObject }
        assertEquals(8, posts.size)
        assertEquals("NEW9", posts[1].word("code"))
        assertEquals(listOf("Carousel", "2", "7", "0", "2026-12-28T08:00:00.000Z"), listOf("type", "carouselSlideCount", "likes", "comments", "date").map { posts[1].word(it) })
        assertEquals(listOf("https://pictures.example/new9.jpg", "https://pictures.example/new9b.jpg", "https://pictures.example/new9c.jpg"), posts[1].words("imageAlternatives"))
        assertEquals("99", posts.first { it.word("url").endsWith("AAA111/") }.word("likes"))
        val facebook = posts.first { it.word("id") == "77" }
        assertEquals("https://pictures.example/fb.jpg" to "2026-12-09T00:00:00.000Z", facebook.word("image") to facebook.word("date"))
        assertFalse(posts.any { it.word("url").endsWith("/NOV/") })
        assertEquals("New Name", saved("s2").word("name"))
        assertEquals("2026-12-29T09:00:00.000Z" to "ready", saved("s1").word("lastSynced") to saved("s1").word("syncStatus"))
        assertEquals(LocalDate.of(2026, 12, 29), new.settings.checked)
    }

    @Test fun `a collector that fails saves nothing and is started once`() = runTest {
        answer("POST /monthly-report/api/source/start", """{"runId":"run1"}""")
        answer("GET /monthly-report/api/source/status", """{"status":"FAILED"}""")
        val book = reports.book()
        assertThrows(WorkspaceError.Server::class.java) { runBlocking { reports.sync.fetch(book, book.clients.first(), book.firstChoice(LocalDate.of(2026, 12, 29))) {} } }
        assertEquals(1 to 0, asked.count { it.first.endsWith("/start") } to writes())
    }

    @Test fun `stopping ends the run outside too`() = runTest {
        answer("POST /monthly-report/api/source/start", """{"runId":"run1"}""")
        answer("POST /monthly-report/api/source/stop", """{"ok":true}""")
        val book = reports.book()
        reports.sync.begin()
        assertThrows(ReportSync.Stopped::class.java) { runBlocking { reports.sync.fetch(book, book.clients.first(), book.firstChoice(LocalDate.of(2026, 12, 29))) { runBlocking { reports.sync.stop() } } } }
        assertEquals("Nothing starts after a stop.", 0, asked.count { it.first.endsWith("/start") })
        reports.sync.begin()
        lateinit var sync: ReportSync
        val stopsWhileWaiting = MonthlyReports(WorkspaceHttp(server.url("/"), CookieJar.NO_COOKIES, "Test")) { sync.stop() }.also { sync = it.sync }
        assertThrows(ReportSync.Stopped::class.java) { runBlocking { stopsWhileWaiting.sync.fetch(book, book.clients.first(), book.firstChoice(LocalDate.of(2026, 12, 29))) {} } }
        assertEquals("""{"runId":"run1"}""", asked.single { it.first.endsWith("/stop") }.second)
        assertEquals(0, writes())
    }

    @Test fun `an edit of the link lists keeps a link that came meanwhile`() = runTest {
        val old = reports.book().clients.first()
        reports.link("s1", isExcluded = true, "https://www.instagram.com/p/MEANWHILE/", isAdded = true)
        reports.saveClient("s1", old.name, old.links, emptyList(), listOf("https://www.instagram.com/p/MINE/"), old)
        assertEquals(listOf("https://www.instagram.com/p/MEANWHILE/", "https://www.instagram.com/p/MINE/"), saved("s1").words("excludedPostUrls"))
        assertEquals(emptyList<String>(), saved("s1").words("extraPostUrls"))
    }

    @Test fun `TikTok gives seconds and covers`() {
        val post = SourcePosts.read(WorkspaceJson.parseToJsonElement(Fixtures.text("report-source-tiktok")), ReportNetwork.TikTok).single()
        assertEquals(listOf("2026-12-11T12:00:00.000Z", "Reel", "3", "2", "https://pictures.example/tt.jpg", "https://www.tiktok.com/@lana/video/5"), listOf("date", "type", "likes", "comments", "image", "url").map { post.word(it) })
    }

    @Test fun `a client needs a name and a link of the right network`() {
        fun links(instagram: String) = mapOf(ReportNetwork.Instagram to instagram)
        assertNotNull(ReportChanges.problem("Cafe", links(""), isFromCalendar = false))
        assertNull(ReportChanges.problem("Cafe", links(""), isFromCalendar = true))
        assertEquals("This is no Instagram link.", ReportChanges.problem("Cafe", links("https://example.com/cafe"), isFromCalendar = false))
        assertNull(ReportChanges.problem("Cafe", links("https://instagram.com/cafe"), isFromCalendar = false))
    }

    @Test fun `only a sound file replaces the document`() = runTest {
        for (wrong in listOf("no json", "[]", """{"clients":[]}""", """{"settings":{},"clients":[{"name":"A"}]}""", """{"settings":{},"clients":[{"id":"1","name":"A","posts":[]},{"id":"1","name":"B","posts":[]}]}"""))
            assertThrows(WorkspaceError.Server::class.java) { runBlocking { reports.replace(wrong) } }
        assertEquals(0, writes())
        assertEquals("A", reports.replace("""{"settings":{},"clients":[{"id":"1","name":"A","posts":[]}]}""").clients.first().name)
    }

    @Test fun `staff of Viola read the whole document as a report`() = runTest {
        val staff = Access(Account(2, "b@example.com", "B", roles = listOf("viola-staff"), accountType = AccountType.Employee))
        assertFalse(staff.buildsReports)
        val work = reports.published(staff)
        assertEquals(listOf("Cafe Sample", "Lana  Bakery", "کافێی چنار"), work.map { it.name })
        assertEquals("Reel", work[0].inMonth(YearMonth.of(2026, 12)).first().format)
    }
}
