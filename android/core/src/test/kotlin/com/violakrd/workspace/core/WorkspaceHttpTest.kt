package com.violakrd.workspace.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WorkspaceHttpTest {
    private val server = MockWebServer()
    private val vault = object : CookieVault {
        var saved = emptyList<String>()
        override fun read() = saved
        override fun write(cookies: List<String>) { saved = cookies }
    }
    private var checks = 0
    private lateinit var http: WorkspaceHttp

    @Before fun start() {
        server.start()
        val site = server.url("/")
        http = WorkspaceHttp(site, SessionCookies(site, vault), "ViolaTest/1", { checks++; true })
    }

    @After fun stop() = server.close()

    private fun answer(body: String, code: Int = 200, vararg headers: Pair<String, String>) = server.enqueue(
        MockResponse.Builder().code(code).body(body).apply { headers.forEach { (name, value) -> addHeader(name, value) } }.build(),
    )

    private fun html(name: String) = "<!DOCTYPE html><div id=\"app\" data-page=\"" +
        Fixtures.text(name).replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace("'", "&#039;") + "\"></div>"

    private inline fun <reified E : Throwable> fails(noinline block: suspend () -> Unit): E = assertThrows(E::class.java) { runBlocking { block() } }

    @Test fun `a month without videos leads to the one that has them and is no sign out`() = runBlocking {
        val onward = "Location" to server.url("/clients-calendar/production-team/1?month=2026-12&page=1#production-row-1").toString()
        answer("", 302, onward)
        answer(html("production-month"))
        assertEquals("2026-12", Workspace(http).production(1, "2027-01").month)
        server.takeRequest()
        assertEquals("/clients-calendar/production-team/1?month=2026-12&page=1&workspace_embed=1", server.takeRequest().target)
        // Two pages that point at each other end, and do not go round.
        answer("", 302, onward)
        answer("", 302, onward)
        fails<WorkspaceError.Unreadable> { Workspace(http).production(1, "2027-02") }
        assertEquals(4, server.requestCount)
    }

    @Test fun `the thread that asks is free while a slow answer comes in`() {
        // As on a phone, where the thread that asks also draws the screen.
        val drawing = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        server.enqueue(MockResponse.Builder().body("""{"messages":[],"revision":1,"isWhole":true}""").throttleBody(10, 100, java.util.concurrent.TimeUnit.MILLISECONDS).build())
        var longest = 0L
        drawing.use { runBlocking(it) {
            val frames = launch { var last = System.nanoTime(); while (true) { delay(5); val now = System.nanoTime(); longest = maxOf(longest, (now - last) / 1_000_000); last = now } }
            assertEquals(1, Workspace(http).chats.talk("a").revision)
            delay(20); frames.cancel()
        } }
        assertTrue("It stood still for $longest ms", longest < 100)
    }

    @Test fun `a note goes into the list the server has at that moment`() = runBlocking {
        http.useToken("t1")
        val base = Note("11111111-1111-4111-8111-111111111111", "Trip", "x", "2026-12-28T10:00:00.000Z")
        answer("""{"notes":[{"id":"22222222-2222-4222-8222-222222222222","title":"From the website","body":"y","updatedAt":"2026-12-28T10:05:00.000Z"},{"id":"11111111-1111-4111-8111-111111111111","title":"Trip","body":"x","updatedAt":"2026-12-28T10:00:00.000Z"}]}""")
        answer("""{"ok":true}""")
        Workspace(http).save(base.copy(body = "mine"), base)
        assertEquals("GET", server.takeRequest().method)
        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        assertEquals(listOf("y", "mine"), WorkspaceJson.decodeFromString(Notes.serializer(), sent.body!!.utf8()).notes.map { it.body })
        // Without the newest list nothing is written, or another note would be lost.
        answer("", 500)
        fails<WorkspaceError> { Workspace(http).save(base, null) }
        assertEquals(3, server.requestCount)
        // Too long for the server: it would refuse every note with it.
        fails<WorkspaceError.Invalid> { Workspace(http).save(base.copy(body = "x".repeat(100_001)), base) }
        assertEquals(3, server.requestCount)
    }

    @Test fun `a change of the team's board goes into the newest board`() = runBlocking {
        http.useToken("t1")
        fun board(revision: Int, vararg names: String) = """{"board":{"revision":$revision,"items":[],"categories":[${names.joinToString { "{\"id\":\"custom-$it\",\"name\":\"$it\"}" }}]}}"""
        answer(board(4, "a"))
        answer("""{"message":"The team board changed. Reload Inspiration before saving again."}""", 409)
        answer(board(5, "a", "b"))
        answer(board(6, "a", "b", "c"))
        val saved = Workspace(http).change { it.with(InspirationBoard.Category("custom-c", "c")) }
        assertEquals(listOf("a", "b", "c"), saved.categories.map { it.name })
        repeat(3) { assertEquals("/clients-calendar/workspace/inspiration?team=1", server.takeRequest().target) }
        val sent = WorkspaceJson.decodeFromString(InspirationBoard.serializer(), server.takeRequest().body!!.utf8())
        assertEquals(5, sent.revision)
        assertEquals(listOf("a", "b", "c"), sent.categories.map { it.name })
        // Without the newest board nothing is written.
        answer("", 500)
        fails<WorkspaceError> { Workspace(http).change { it.withoutIdea("x") } }
        assertEquals(5, server.requestCount)
    }

    @Test fun `writing on a board's card never covers somebody else's words`() = runBlocking {
        http.useToken("t1")
        val workspace = Workspace(http)
        val step = BoardStep.Write(31, "old", "new")
        // The server sends the reader back in the same way whether it saved or refused.
        answer("", 302, "Location" to "http://localhost/clients-calendar/spaces/5")
        answer(html("space"))
        val refused = fails<WorkspaceError.Invalid> { workspace.replay(5, step) }
        assertEquals("Someone changed this in the meantime.", refused.message)
        val sent = server.takeRequest()
        assertEquals("PUT /clients-calendar/spaces/5/nodes/31/history-content", "${sent.method} ${sent.target}")
        assertEquals("""{"expected":"old","content":"new"}""", sent.body!!.utf8())
        server.takeRequest()
        answer("", 302, "Location" to "http://localhost/clients-calendar/spaces/5")
        answer(Fixtures.text("space"))
        assertEquals(6, workspace.replay(5, BoardStep.Line(31, 33, true)).cards.size)
        server.takeRequest()
        // The long lists of tasks and people are not asked for again.
        assertEquals("nodes,connections", server.takeRequest().headers["X-Inertia-Partial-Data"])
    }

    @Test fun `a link's card moves together with its address`() = runBlocking {
        http.useToken("t1")
        repeat(3) { answer("""{"ok":true}""") }
        val link = BoardCard(34, "link", content = "https://example.com/music")
        Workspace(http).move(5, link, Spot(7, 8))
        Workspace(http).move(5, BoardCard(31, "text", content = "words"), Spot(7, 8))
        Workspace(http).name(5, BoardCard(31), "  ")
        assertEquals(
            listOf("""{"x":7,"y":8,"content":"https://example.com/music"}""", """{"x":7,"y":8}""", """{"title":null}"""), List(3) { server.takeRequest().body!!.utf8() },
        )
    }

    @Test fun `a row that somebody else saved first keeps both changes`() = runBlocking {
        answer(html("production-month"))
        http.useToken("t1")
        val workspace = Workspace(http)
        val month = workspace.production(1, "2026-12")
        val start = RowDraft(month.rows[0].copy(version = 2, posted = true))
        answer("""{"message":"x","errors":{"version":["Someone else updated this row. Refresh the page before saving."]}}""", 422)
        repeat(3) { answer(Fixtures.text("production-month")) }
        assertEquals(3, workspace.save(start.copy(notes = "Shorter"), start, 1, month).rows[0].version)
        repeat(3) { server.takeRequest() }
        val second = server.takeRequest()
        assertEquals("PUT", second.method)
        val sent = WorkspaceJson.parseToJsonElement(second.body!!.utf8()).jsonObject
        assertEquals(listOf("Shorter", "3", "false"), listOf("notes", "version", "posted").map { sent.getValue(it).jsonPrimitive.content })
    }

    @Test fun `a file goes in parts and a lost part is sent again`() = runBlocking {
        http.useToken("t1")
        val file = ByteArray((1 shl 20) + 10) { (it % 251).toByte() }
        answer("""{"received":${1 shl 20},"asset":null}""")
        answer("busy", 503)
        answer("""{"received":${file.size},"asset":{"id":77}}""")
        val progress = mutableListOf<Float>()
        val id = Workspace(http).upload(Upload("outro.mp4", "video/mp4", file.size.toLong()) { file.inputStream() }, 1, ClientSection.VideoOutro, onProgress = progress::add)
        assertEquals(77, id)
        assertEquals(1f, progress.last())
        val parts = List(3) { server.takeRequest().body!!.toByteArray().toString(Charsets.ISO_8859_1) }
        fun field(part: String, name: String) = Regex("name=\"$name\"\r\n(?:Content-Length: \\d+\r\n)?\r\n([^\r]*)").find(part)!!.groupValues[1]
        assertEquals(listOf("0", "${1 shl 20}", "${1 shl 20}"), parts.map { field(it, "offset") })
        assertEquals(1, parts.map { field(it, "transfer") }.toSet().size)
        assertEquals("Video Outro", field(parts[0], "category"))
    }

    @Test fun `a file that the server refuses is not sent again`() = runBlocking {
        http.useToken("t1")
        answer("""{"message":"The folder path is invalid.","errors":{"relative_path":["The folder path is invalid."]}}""", 422)
        val refused = fails<WorkspaceError.Invalid> { Workspace(http).upload(Upload("a.pdf", "application/pdf", 3) { byteArrayOf(1, 2, 3).inputStream() }, 1, ClientSection.Brief, "x") }
        assertEquals("The folder path is invalid.", refused.message)
        assertEquals(1, server.requestCount)
    }

    @Test fun `a page is read in full once, then as data`() = runBlocking {
        answer(html("dashboard"))
        answer(Fixtures.text("dashboard"))
        assertEquals("2026-12-28", http.page("dashboard", DashboardPage.serializer()).dashboardDate)
        assertEquals(3, http.page("dashboard", DashboardPage.serializer(), component = "Dashboard", only = listOf("stats", "todayTasks")).todayTasks.size)
        val first = server.takeRequest()
        assertEquals("/clients-calendar/dashboard?workspace_embed=1", first.target)
        assertNull(first.headers["X-Inertia"])
        val second = server.takeRequest()
        assertEquals("v1", second.headers["X-Inertia-Version"])
        assertEquals("stats,todayTasks", second.headers["X-Inertia-Partial-Data"])
        assertEquals("ViolaTest/1", second.headers["User-Agent"])
    }

    @Test fun `a newly published website is read in full again`() = runBlocking {
        answer(html("dashboard"))
        answer("", 409, "X-Inertia-Location" to "/clients-calendar/dashboard")
        answer(html("dashboard"))
        http.page("dashboard", DashboardPage.serializer())
        assertEquals(3, http.page("dashboard", DashboardPage.serializer()).todayTasks.size)
        assertEquals(3, server.requestCount)
    }

    @Test fun `a refused token is replaced once and the change is sent again`() = runBlocking {
        answer("""{"token":"old"}""")
        answer("""{"message":"CSRF token mismatch."}""", 419)
        answer("""{"token":"new"}""")
        answer("", 302, "Location" to server.url("/clients-calendar/calendar").toString())
        http.put("tasks/5/complete", buildJsonObject { put("notes", JsonPrimitive("done")) })
        assertEquals(listOf("GET", "PUT", "GET", "PUT"), List(4) { server.takeRequest() }.map { it.method })
    }

    @Test fun `a failed change is never repeated`() {
        answer("""{"token":"t"}""")
        answer("""{"message":"Server Error"}""", 500)
        val error = fails<WorkspaceError.Server> { http.post("tasks") }
        assertEquals(500, error.status)
        assertEquals(2, server.requestCount)
    }

    @Test fun `the server's own words reach the person`() {
        answer("""{"token":"t"}""")
        answer("""{"message":"Choose a future date and time.","errors":{"time":["Choose a future date and time."]}}""", 422)
        val error = fails<WorkspaceError.Invalid> { http.post("calendar/reminders") }
        assertEquals("Choose a future date and time.", error.fields["time"])
    }

    @Test fun `the host's browser check is solved once and is not a sign out`() = runBlocking {
        answer("<html>Checking your browser</html>")
        answer(Fixtures.text("attendance"))
        assertEquals(AttendanceState.Ready, http.get("workspace/attendance/today", Attendance.serializer()).state)
        assertEquals(1, checks)
        answer("<html>Checking your browser</html>")
        answer("<html>Checking your browser</html>")
        fails<WorkspaceError.BrowserCheck> { http.get("workspace/attendance/today", Attendance.serializer()) }
        Unit
    }

    @Test fun `a change that meets the browser check is not sent twice`() {
        answer("""{"token":"t"}""")
        answer("<html>Checking your browser</html>")
        fails<WorkspaceError.BrowserCheck> { http.post("workspace/feedback") }
        assertEquals(2, server.requestCount)
        assertEquals(0, checks)
    }

    @Test fun `signed out is told apart from everything else`() {
        answer("""{"message":"Unauthenticated."}""", 401)
        fails<WorkspaceError.SignedOut> { http.get("workspace/clients", JsonObject.serializer()) }
        answer("", 302, "Location" to server.url("/clients-calendar/login").toString())
        fails<WorkspaceError.SignedOut> { http.page("dashboard", DashboardPage.serializer()) }
        server.close()
        fails<WorkspaceError.Offline> { http.get("workspace/clients", JsonObject.serializer()) }
    }

    @Test fun `the session is saved at once and survives a restart`() = runBlocking {
        answer("""{"token":"t"}""", 200, "Set-Cookie" to "session=abc; path=/; max-age=3600; httponly")
        answer("""{"ok":true}""", 200, "Set-Cookie" to "session=def; path=/; max-age=3600; httponly")
        answer("{}")
        http.signIn(" rona@example.com ", "made-up")
        assertTrue(vault.saved.single().startsWith("session=def"))
        val again = WorkspaceHttp(http.site, SessionCookies(http.site, vault), "ViolaTest/1")
        again.get("workspace/session", Session.serializer())
        server.takeRequest(); server.takeRequest()
        assertEquals("session=def", server.takeRequest().headers["Cookie"])
    }

    @Test fun `the boot answer opens the workspace`() {
        val boot = Fixtures.read("boot", Boot.serializer())
        assertEquals("Rona Test", boot.session?.body?.user?.name)
        assertEquals("made-up-token", boot.csrf?.body?.token)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `live marks wake only what changed`() = runTest {
        val answers = ArrayDeque(listOf("""{"areas":{"tasks":1,"inbox":5}}""", """{"areas":{"tasks":1,"inbox":5}}""", """{"areas":{"tasks":2.5,"inbox":5,"stories":1}}"""))
        val live = Live(spread = { 0 }) { WorkspaceJson.decodeFromString(LiveMarks.serializer(), answers.removeFirst()) }
        assertEquals(setOf("tasks", "stories"), live.changes().first())
        assertEquals(6_000L, testScheduler.currentTime)
    }

    @Test fun `signing up sends the photo with the code`() = runBlocking {
        answer("""{"token":"t1"}"""); answer("""{"message":"sent"}"""); answer("""{"ok":true}""")
        val workspace = Workspace(http)
        workspace.signUp(" Rona Test ", " Rona@Example.com ", "a long password")
        workspace.confirmSignUp("1234", byteArrayOf(1, 2, 3))
        server.takeRequest()
        val first = server.takeRequest()
        assertEquals("/clients-calendar/workspace/signup", first.target)
        assertEquals("""{"name":"Rona Test","email":"rona@example.com","password":"a long password","password_confirmation":"a long password"}""", first.body?.utf8())
        val second = server.takeRequest()
        assertTrue(second.headers["Content-Type"].orEmpty().startsWith("multipart/form-data"))
        assertTrue("name=\"code\"" in second.body!!.utf8() && "filename=\"profile-photo.jpg\"" in second.body!!.utf8())
    }

    @Test fun `search reads the items`() = runBlocking {
        answer("""{"items":[{"id":"client-1","title":"Cedar Cafe","subtitle":"Client","category":"Client Assets","url":"/clients-calendar/clients/1"}]}""")
        assertEquals(listOf("Cedar Cafe"), Workspace(http).search(" cedar ").map { it.title })
        assertEquals("/clients-calendar/workspace/search?q=cedar", server.takeRequest().target)
    }

    @Test fun `the check's web view does not replace a person's session`() {
        val site = "https://workspace.example.com/".toHttpUrl()
        val cookies = SessionCookies(site, vault)
        cookies.adopt("session=mine", Long.MAX_VALUE / 2)
        cookies.adopt("session=guest; passed=yes", Long.MAX_VALUE / 2)
        assertEquals(listOf("session=mine", "passed=yes"), cookies.loadForRequest(site).map { "${it.name}=${it.value}" })
        assertEquals(2, cookies.forWebView().size)
        cookies.adopt("session=new", Long.MAX_VALUE / 2, replace = true)
        assertEquals("new", cookies.loadForRequest(site).first { it.name == "session" }.value)
    }

    @Test fun `a phone is registered with its keys and asked about by its address`() = runBlocking {
        answer("""{"token":"t1"}"""); answer("""{"subscribed":false}"""); answer("""{"ok":true}"""); answer("""{"subscribed":true}"""); answer("""{"id":null,"file":"m4.wav","version":0}""")
        val workspace = Workspace(http)
        val phone = PhoneAddress(PhoneAddress.endpoint("made:up"), "a", "b")
        assertEquals(false, workspace.getsAlerts(phone.endpoint))
        workspace.startAlerts(phone)
        assertTrue(workspace.getsAlerts(phone.endpoint))
        assertEquals(false, workspace.alertSound().isCustom)
        server.takeRequest(); server.takeRequest()
        val sent = server.takeRequest()
        assertEquals("/clients-calendar/workspace/notifications/push/subscribe", sent.target)
        assertEquals("""{"endpoint":"https://fcm.violakrd.app/made%3Aup","keys":{"p256dh":"a","auth":"b"},"replace_device":true}""", sent.body?.utf8())
    }

    @Test fun `a sound comes from our own site only`() {
        val workspace = Workspace(http)
        assertEquals("/workspace/notification-sounds/file/4.wav", workspace.soundAddress(AlertSound(4, server.url("/workspace/notification-sounds/file/4.wav").toString()))?.encodedPath)
        assertNull(workspace.soundAddress(AlertSound(4, "https://elsewhere.example.com/4.wav")))
        assertNull(workspace.soundAddress(AlertSound(4, null)))
    }
}
