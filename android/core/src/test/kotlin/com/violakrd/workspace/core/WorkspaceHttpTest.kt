package com.violakrd.workspace.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
}
