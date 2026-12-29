package com.violakrd.workspace.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

class AssistantTest {
    private val server = MockWebServer()
    private lateinit var ai: Assistant

    @Before fun start() {
        server.start()
        val site = server.url("/")
        val vault = object : CookieVault {
            override fun read() = emptyList<String>()
            override fun write(cookies: List<String>) {}
        }
        ai = Workspace(WorkspaceHttp(site, SessionCookies(site, vault), "ViolaTest/1")).assistant
    }

    @After fun stop() = server.close()

    private fun answer(body: String, code: Int = 200, type: String = "application/json") = server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", type).body(body).build())
    private fun signsIn(url: String = "https://workspace.example") {
        answer("""{"authenticated":true}""")
        answer("""{"csrfToken":"abc"}""")
        answer("""{"url":"$url"}""")
    }
    private inline fun <reified E : Throwable> fails(noinline block: suspend () -> Unit): E = assertThrows(E::class.java) { runBlocking { block() } }
    private fun sent() = WorkspaceJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject

    @Test fun `it signs in to Viola AI by itself and asks once more`() = runBlocking {
        answer("""{"error":"Unauthorized"}""", 401)
        signsIn()
        answer("""{"conversations":[{"id":"c1","title":"Post ideas"}]}""")
        assertEquals(listOf(AiChat("c1", "Post ideas")), ai.chats())
        assertEquals(listOf("/api/conversations", "/clients-calendar/workspace/session", "/api/auth/csrf", "/api/auth/callback/workspace", "/api/conversations"), List(5) {
            server.takeRequest().also { if ("callback" in it.target) { assertEquals("1", it.headers["X-Auth-Return-Redirect"]); assertTrue(it.body!!.utf8().startsWith("csrfToken=abc&")) } }.target
        })
    }

    @Test fun `an account that Viola AI does not know is no sign out`() {
        answer("{}", 401)
        signsIn("https://workspace.example/login?error=CredentialsSignin")
        assertTrue(fails<WorkspaceError.NotAllowed> { ai.chats() }.message!!.contains("administrator"))
        answer("{}", 401)
        signsIn()
        answer("{}", 401)
        fails<WorkspaceError.NotAllowed> { ai.chats() }
        // An ended workspace session is one.
        answer("{}", 401)
        answer("{}", 401)
        fails<WorkspaceError.SignedOut> { ai.chats() }
    }

    @Test fun `a failed change is not sent again and says why`() {
        answer("""{"error":"The memory changed. Reload it."}""", 409)
        assertEquals("The memory changed. Reload it.", fails<WorkspaceError.Server> { ai.save(AiShelf.Mine, AiMemory("/style.md", "v1", "x")) }.message)
        assertEquals(1, server.requestCount)
        assertEquals("v1", sent()["if_version"]!!.jsonPrimitive.content)
    }

    @Test fun `an answer arrives piece by piece`() = runBlocking {
        answer(
            """
            data: {"type":"init","conversationId":"c1","userMessageId":"m1"}

            data: {"type":"tool_start","name":"memory_read"}

            data: {"type":"tool_end"}

            data: broken

            data: {"type":"content","delta":"Hel"}

            data: {"type":"content","delta":"lo"}

            data: {"type":"image","attachment":{"id":"f1","mimeType":"image/png"}}

            data: {"type":"done","durationMs":4200,"messageId":"m2"}

            """.trimIndent(), type = "text/event-stream",
        )
        val found = ai.ask(AiQuestion("Hi", files = listOf("f0"), making = AiMaking.Pdf, client = AiClient("4", "Cedar Test"), isWork = true)).toList()
        assertEquals(
            listOf(AiEvent.Began("c1", "m1"), AiEvent.Doing(AiActivity.Memory), AiEvent.Doing(null), AiEvent.Words("Hel"), AiEvent.Words("lo"), AiEvent.Picture(AiFile("f1", mimeType = "image/png")), AiEvent.Finished("m2", 4200)),
            found,
        )
        val body = sent()
        assertEquals("pdf", body["generateFile"]!!.jsonPrimitive.content)
        assertEquals("4", body["workspaceContext"]!!.jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals(1, body["attachmentIds"]!!.jsonArray.size)
        assertFalse("conversationId" in body)
    }

    @Test fun `a chat also signs in first, stops when nobody listens, and tells a refusal`() = runBlocking<Unit> {
        answer("{}", 401)
        signsIn()
        answer("data: {\"type\":\"content\",\"delta\":\"A\"}\n\ndata: {\"type\":\"content\",\"delta\":\"B\"}\n\n", type = "text/event-stream")
        assertEquals(AiEvent.Words("A"), ai.ask(AiQuestion("Hi")).first())
        assertEquals(5, server.requestCount)
        answer("""{"error":"Choose a client."}""", 400)
        assertEquals("Choose a client.", fails<WorkspaceError.Server> { ai.ask(AiQuestion("Hi")).toList() }.message)
        answer("", 429)
        fails<WorkspaceError.TooMany> { ai.ask(AiQuestion("Hi")).toList() }
    }

    @Test fun `an old chat opens from its newest messages`() = runBlocking {
        answer("""{"conversation":{"id":"c1","title":"Ideas","workspaceClientId":"4","messages":[{"id":"m1","role":"user","content":"Hi","attachments":[{"id":"f1","originalName":"a.pdf","mimeType":"application/pdf","processing":true}]},{"id":"m2","role":"assistant","content":"Hello","attachments":[]}]},"before":"m1"}""")
        val chat = ai.open("c1")
        assertEquals("/api/conversations/c1?history=recent", server.takeRequest().target)
        assertEquals("m1", chat.before)
        assertEquals(listOf(true, false), chat.messages.map { it.isMine })
        assertEquals("m1", chat.messages[0].key)
        assertTrue(chat.messages[0].attachments[0].holdsBack)
        assertFalse(AiFile("x", mimeType = "image/png", processingError = true).holdsBack)
    }

    @Test fun `a refreshed chat keeps what only the phone has`() {
        fun message(id: String?, mine: Boolean, text: String, key: String = id ?: "new") = AiMessage(id, if (mine) "user" else "assistant", text, key = key)
        val chat = AiChat("c1")
        val had = AiHistory(chat, listOf(message("m1", true, "old"), message("m2", false, "older answer"), message("m3", true, "question", key = "k3"), message(null, false, "Half an ans")), before = null)
        val fresh = AiHistory(chat, listOf(message("m2", false, "older answer"), message("m3", true, "question")), before = "m2")
        val both = fresh.onto(had)
        assertEquals(listOf("old", "older answer", "question", "Half an ans"), both.messages.map { it.content })
        assertEquals("k3", both.messages[2].key)
        assertNull(both.before)
        // Once the server has the answer, the piece goes.
        assertEquals(3, fresh.copy(messages = fresh.messages.drop(1) + message("m4", false, "Whole answer")).onto(had).messages.filter { it.content != "old" }.size)
        assertEquals(fresh, fresh.onto(null))
    }

    @Test fun `asking for a PDF in words is understood`() {
        listOf("Create a content plan as a PDF", "pdf", "A4 PDF file.", "make me the report in pdf", "بە PDF", "Please export it to PDF").forEach { assertTrue(it, AiQuestion.wantsPdf(it)) }
        listOf("What does this pdf say?", "Make a plan. The pdf is old", "Hello").forEach { assertFalse(it, AiQuestion.wantsPdf(it)) }
    }

    @Test fun `the default models are saved whole`() = runBlocking {
        val read = WorkspaceJson.decodeFromString(AiSettings.serializer(), """{"modelDefaults":{"global":"a/one","roles":[],"users":{"u1":"b/two"},"work":{"roles":[],"users":[]}},"maskedKey":"••••1"}""").modelDefaults
        val changed = read.withRole("designer", isWork = true, "c/three").withPerson("u1", isWork = false, null)
        assertEquals(setOf("a/one", "c/three"), changed.inUse)
        answer("{}")
        ai.save(changed)
        assertEquals("""{"modelDefaults":{"global":"a/one","roles":{},"users":{},"work":{"roles":{"designer":"c/three"},"users":{}}}}""", sent().toString())
    }

    @Test fun `a saved key stays when its field is empty`() = runBlocking {
        answer("{}")
        ai.save(AiPlugin(true, listOf("manager"), listOf(AiPlugin.Key("main"), AiPlugin.Key("second", " "))))
        assertEquals("""{"enabled":true,"roles":["manager"],"keys":[{"id":"main"},{"id":"second"}]}""", sent().toString())
        assertEquals("Each key needs its own label.", AiPlugin(keys = listOf(AiPlugin.Key("a"), AiPlugin.Key("a"))).problem)
        assertTrue(AiPlugin(keys = listOf(AiPlugin.Key("a b"))).problem!!.contains("letters"))
    }

    @Test fun `memory names stay on their shelf`() {
        assertEquals("/clients/4/voice.md", AiShelf.Client("4").path("voice"))
        assertNull(AiShelf.Client("4").path("../5/voice"))
        assertNull(AiShelf.Client("4").path("deep/voice"))
        assertEquals("/work/style.md", AiShelf.Mine.path("/work/style.md"))
        assertNull(AiShelf.Mine.path(" "))
    }

    @Test fun `the usage table is safe to open in a sheet`() {
        val table = AiUsage(byModel = listOf(AiUsage.Share("=x\"y", promptTokens = 2, requestCount = 1, costEstimate = 0.5))).table()
        assertEquals("\"Model\",\"'=x\"\"y\",1,2,0,0,0.5000", table.lines()[1])
    }

    @Test fun `only the right people get the parts of Viola AI`() {
        fun access(type: AccountType, vararg roles: String, permissions: List<String> = emptyList()) = Access(account(type, *roles, permissions = permissions))
        val admin = access(AccountType.SuperAdmin)
        assertTrue(admin.canWorkWithAi && admin.hasAiMemory && admin.hasAiKeys && admin.runsAi)
        val staff = access(AccountType.Employee, "viola-staff", permissions = listOf("workspace-memory"))
        assertTrue(staff.canWorkWithAi)
        assertFalse(staff.hasAiMemory || staff.hasAiKeys || staff.runsAi)
        assertFalse(access(AccountType.Employee, "viola-staff", "ai-no-client-info").canWorkWithAi)
        assertFalse(access(AccountType.Client, "client").canWorkWithAi)
    }
}

class MarkdownTest {
    private fun one(text: String) = Markdown.read(text).single()
    private fun run(text: String, bold: Boolean = false, italic: Boolean = false, code: Boolean = false, link: String? = null) = MarkWords.Run(text, bold, italic, false, code, link)

    @Test fun `the look of words`() {
        assertEquals(listOf(run("A "), run("bold ", bold = true), run("both", bold = true, italic = true), run(" and "), run("*code*", code = true)), Markdown.words("A **bold *both*** and `*code*`").runs)
        assertEquals("2 * 3 * 4 my_file_name.png", Markdown.words("2 * 3 * 4 my_file_name.png").runs.single().text)
        assertEquals("*plain*", Markdown.words("\\*plain\\*").runs.single().text)
        assertEquals("**not closed", Markdown.words("**not closed").plain)
        assertEquals(listOf(run("See "), run("this", link = "https://example.com/a_(b)"), run(", "), run("https://example.com/x", link = "https://example.com/x"), run(".")), Markdown.words("See [this](https://example.com/a_(b)), https://example.com/x.").runs)
        assertEquals("ڕۆژباش", Markdown.words("**ڕۆژباش**").runs.single { it.bold }.text)
    }

    @Test fun `the parts of a text`() {
        val text = "# Plan\nFirst line\nsecond line\n\n- one\n  - deep\n    more\n- [x] done\n\n1. first\n2. second\n\n> said\n> **so**\n\n---\n\n```kotlin\nval a = \"# no\"\n```\n| A | B |\n|---|:-:|\n| 1 | `x|y` |\n| 2 |"
        val parts = Markdown.read(text)
        assertEquals(MarkBlock.Heading(1, Markdown.words("Plan")), parts[0])
        assertEquals("First line\nsecond line", (parts[1] as MarkBlock.Paragraph).words.plain)
        assertEquals(listOf("0 • one", "1 • deep\nmore", "0 • done", "0 1. first", "0 2. second"), parts.filterIsInstance<MarkBlock.Item>().map { "${it.depth} ${it.sign} ${it.words.plain}" })
        assertEquals(true, (parts[4] as MarkBlock.Item).done)
        assertEquals("said\nso", ((parts[7] as MarkBlock.Quote).blocks.single() as MarkBlock.Paragraph).words.plain)
        assertEquals(MarkBlock.Rule, parts[8])
        assertEquals(MarkBlock.Code("kotlin", "val a = \"# no\""), parts[9])
        assertEquals(listOf(listOf("A", "B"), listOf("1", "x|y"), listOf("2", "")), (parts[10] as MarkBlock.Table).rows.map { row -> row.map { it.plain } })
        assertEquals(11, parts.size)
    }

    @Test fun `a text that is still being written`() {
        assertEquals(MarkBlock.Code("", "a\nb"), one("```\na\nb"))
        assertTrue(one("| A | B |") is MarkBlock.Paragraph)
        assertTrue(Markdown.read("").isEmpty())
        // Nothing in a long, odd text may hang or crash.
        Markdown.read("*_`[(".repeat(400) + "\n" + ">".repeat(200) + "\n" + "|-".repeat(300))
    }

    @Test fun `links lead only where they may`() {
        assertEquals("Plan one.pdf", Markdown.madeFile("/api/conversations/c1/artifacts?download=1&name=Plan%20one.pdf"))
        assertNull(Markdown.madeFile("https://example.com/api/conversations/c1/artifacts?download=1&name=a"))
        assertEquals("https://example.com/a", Markdown.webLink("https://example.com/a"))
        listOf("javascript:alert(1)", "file:///etc", "https://a:b@example.com", "/api/x", "intent://x").forEach { assertNull(it, Markdown.webLink(it)) }
    }
}
