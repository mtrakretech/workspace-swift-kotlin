package com.violakrd.workspace.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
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

class SocialBriefTest {
    private val server = MockWebServer()
    private lateinit var briefs: SocialBriefs
    private lateinit var presentations: Presentations
    private val now = Instant.parse("2026-12-29T09:00:00Z")
    private val form = SocialForm(java.io.File("../app/src/main/assets/social-brief.json").readText())
    private fun fixture(name: String) = java.io.File(System.getProperty("fixtures"), "$name.json").readText()
    private fun parse(words: String) = WorkspaceJson.parseToJsonElement(words).jsonObject

    @Before fun start() { server.start(); val http = WorkspaceHttp(server.url("/"), okhttp3.CookieJar.NO_COOKIES, "Test"); briefs = SocialBriefs(http); presentations = Presentations(http) }
    @After fun stop() = server.close()
    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build())
    /** Every write asks for a token first, once. */
    private fun token() = answer("""{"token":"t"}""")
    private fun asked() = server.takeRequest().let { "${it.method} ${it.url.encodedPath.removePrefix("/clients-calendar/")}" to it.body?.utf8().orEmpty() }

    @Test fun `the form speaks three languages, and each has every question`() {
        assertEquals(listOf("en", "ku", "ar"), form.languages.map { it.first })
        for ((code, _) in form.languages) {
            val pages = form.pages(code)
            assertEquals(14, pages.size); assertEquals(65, pages.sumOf { it.asks.size })
            assertTrue(pages.all { page -> page.title.isNotEmpty() && page.asks.all { it.label.isNotEmpty() && it.label != it.key } })
        }
        assertTrue(form.isFromRight("ku")); assertFalse(form.isFromRight("en"))
        assertEquals(AskKind.entries.toSet(), form.pages("en").flatMap { it.asks }.map { it.kind }.toSet())
    }

    @Test fun `a page says what the server would miss`() {
        assertEquals(setOf("business_name", "industry", "phone"), form.problems(SocialAnswers(), 0, "en").keys)
        val filled = SocialAnswers().saying("business_name", "Cedar").saying("industry", "Coffee")
        assertEquals(setOf("phone"), form.problems(filled, 0, "ku").keys)
        assertEquals(setOf("email"), form.problems(filled.saying("email", "dara@"), 0, "en").keys)
        assertTrue(form.problems(filled.linking("social_media_accounts", listOf(SocialAccount("TikTok", "tiktok.com/@cedar"))), 0, "en").isEmpty())
        assertEquals(setOf("final_review_confirmed"), form.problems(filled, 13, "en").keys)
        assertTrue(form.problems(filled.agreeing("final_review_confirmed", true), 13, "en").isEmpty())
    }

    @Test fun `answers keep the server's shapes, and an edit says what was emptied`() {
        val answers = SocialAnswers(parse("""{"business_name":"Cedar","new_question":{"a":1},"website":"example.com"}"""))
            .listing("top_priorities", listOf(" One ", "", "Two")).linking("social_media_accounts", listOf(SocialAccount("Instagram", "https://instagram.com/cedar "), SocialAccount("TikTok")))
        assertEquals(parse("""{"business_name":"Cedar","new_question":{"a":1},"website":"example.com","top_priorities":["One","Two"],"social_media_accounts":[{"platform":"Instagram","url":"https://instagram.com/cedar"}]}"""), answers.tidy().whole)
        val change = answers.saying("website", " ").saying("industry", "Coffee").since(answers)
        assertEquals(setOf("website", "industry"), change.keys); assertEquals(JsonNull, change["website"])
        assertTrue(SocialAnswers().linking("social_media_accounts", listOf(SocialAccount("TikTok"))).isEmpty)
    }

    @Test fun `platforms get their place in the order they are tapped`() {
        var answers = SocialAnswers()
        for (one in listOf("TikTok", "Instagram", "Facebook")) answers = answers.ranking("platform_rankings", one)
        assertEquals(mapOf("TikTok" to 1, "Instagram" to 2, "Facebook" to 3), answers.numbers("platform_rankings"))
        assertEquals(mapOf("Instagram" to 1, "Facebook" to 2), answers.ranking("platform_rankings", "TikTok").numbers("platform_rankings"))
    }

    @Test fun `a brief is read with its answers, files and links`() {
        val page = WorkspaceJson.decodeFromString(SocialBriefPage.serializer(), fixture("social-brief"))
        val asks = form.pages("en").flatMap { it.asks }.associateBy { it.key }
        fun words(key: String) = page.brief.answers.words(asks.getValue(key))
        assertEquals("1. More visitors\n2. A new menu", words("top_priorities"))
        assertEquals("Educational: 3 of 5\nLifestyle Content: 5 of 5", words("content_priorities"))
        assertEquals("1. Instagram\n2. TikTok", words("platform_rankings"))
        assertEquals("Instagram: https://instagram.com/example", words("social_media_accounts"))
        assertEquals("Yes", words("final_review_confirmed")); assertNull(words("website"))
        assertEquals("brand_files" to "logo.pdf", page.brief.files.single().let { it.ask to it.name })
        assertEquals(SocialInvitation.Lock.Pin to "PIN", page.links.single().let { it.lock to it.state(now) })
        assertEquals("Expired", page.links.single().state(Instant.parse("2027-02-01T00:00:00Z")))
        // PHP writes an empty object as a list.
        assertTrue(WorkspaceJson.decodeFromString(SocialBrief.serializer(), """{"id":1,"status":"draft","data":[]}""").answers.isEmpty)
    }

    @Test fun `the list is searched, narrowed and sorted, and says when the server has none`() = runBlocking<Unit> {
        answer(fixture("social-briefs"))
        val all = briefs.all()!!
        assertEquals("workspace/social-briefs", asked().first.removePrefix("GET "))
        assertEquals(listOf(14, 12), SocialFilter().of(all).map { it.id })
        assertEquals(listOf(12), SocialFilter("CEDAR").of(all).map { it.id }); assertEquals(listOf(14), SocialFilter("14").of(all).map { it.id })
        assertEquals(listOf(12), SocialFilter(to = LocalDate.of(2026, 12, 23)).of(all).map { it.id })
        assertEquals(listOf(12, 14), SocialFilter(order = SocialFilter.Order.Files).of(all).map { it.id })
        assertEquals("Untitled brief", all.first { it.id == 14 }.name)
        val table = briefs.table(SocialFilter("cedar", isSubmitted = true), setOf(12, 14), isCsv = true)
        assertTrue(table.encodedPath.endsWith("social-brief/admin/submissions/export.csv"))
        assertEquals(listOf("cedar", "submitted", "date", "desc", "12", "14"), listOf("search", "status", "sort", "direction", "ids[0]", "ids[1]").map { table.queryParameter(it) })
        answer("""{"message":"Not Found"}""", 404); assertNull(briefs.all())
        answer("""{"message":"Busy"}""", 503); assertThrows(WorkspaceError.Server::class.java) { runBlocking { briefs.all() } }
    }

    @Test fun `filling one in, from the first word to sending`() = runBlocking<Unit> {
        token(); answer("""{"token":"secret","status":"draft"}""", 201)
        assertEquals("secret", briefs.start(isClient = true)); asked(); assertEquals("POST social-brief/workspace/drafts", asked().first)
        val answers = SocialAnswers().saying("business_name", "Cedar ").saying("industry", "")
        answer("""{"status":"draft"}"""); briefs.keep("secret", answers, 0)
        assertEquals("PATCH social-brief/drafts/secret" to """{"current_section":1,"data":{"business_name":"Cedar"}}""", asked())
        answer("""{"id":5,"field_key":"brand_files","original_name":"logo.pdf","mime_type":"application/pdf","size":3}""", 201)
        assertEquals("logo.pdf", briefs.add("secret", "brand_files", Upload("logo.pdf", "application/pdf", 3) { "abc".byteInputStream() }).name)
        asked().let { (call, body) -> assertEquals("POST social-brief/drafts/secret/attachments", call); assertTrue("brand_files" in body && "abc" in body) }
        answer("""{"status":"submitted","id":12}"""); briefs.submit("secret", answers)
        assertEquals("POST social-brief/drafts/secret/submit" to """{"data":{"business_name":"Cedar"}}""", asked())
    }

    @Test fun `what a super admin changes goes where the website sends it`() = runBlocking<Unit> {
        token(); answer("", 302); briefs.link(12, null); asked(); assertEquals("PUT social-brief/admin/submissions/12/business" to """{"client_id":null}""", asked())
        answer("{}"); briefs.delete(setOf(12)); assertEquals("DELETE social-brief/admin/submissions/12", asked().first)
        answer("{}"); briefs.delete(setOf(12, 14)); assertEquals("POST social-brief/admin/submissions/bulk-delete" to """{"ids":[12,14]}""", asked())
        val before = SocialAnswers(parse("""{"business_name":"Cedar","industry":"Coffee","phone":"0750"}"""))
        answer("{}"); briefs.change(12, before, before.saying("industry", "Food").saying("phone", ""))
        assertEquals("PATCH social-brief/admin/submissions/12" to """{"business_name":"Cedar","industry":"Food","website":null,"phone":null,"email":null,"data":{"industry":"Food","phone":null}}""", asked())
        val draft = InvitationDraft(label = "Cedar", slug = "cedar", code = "123456", expires = LocalDateTime.of(2027, 1, 20, 12, 0), showsCountdown = true)
        answer("", 302); briefs.save(null, draft)
        assertEquals("POST social-brief/admin/brief-links" to """{"label":"Cedar","custom_slug":"cedar","access_mode":"pin","access_code":"123456","expires_at":"2027-01-20T12:00","allow_edit_after_submit":true,"show_expiry_countdown":true}""", asked())
        answer("", 302); briefs.save(12, draft.copy(id = 9, isRevoked = true)); asked().let { (call, body) -> assertEquals("PATCH social-brief/admin/submissions/12/links/9", call); assertTrue(""""link_state":"revoked"""" in body) }
        answer("", 302); briefs.renew(12, 9); assertEquals("POST social-brief/admin/submissions/12/links/9/rotate", asked().first)
    }

    @Test fun `a link needs a name, a code and a time to come`() {
        val draft = InvitationDraft(label = "Cedar", code = "123456")
        assertNull(draft.problem(now)); assertTrue(draft.problem(now, needsSlug = true) != null)
        for (wrong in listOf(draft.copy(label = " "), draft.copy(code = ""), draft.copy(code = "12345"), draft.copy(slug = "ab"), draft.copy(lock = SocialInvitation.Lock.Password, code = "1234567"), draft.copy(expires = LocalDateTime.of(2026, 12, 29, 11, 0)))) assertTrue("$wrong", wrong.problem(now) != null)
        val old = WorkspaceJson.decodeFromString(SocialBriefPage.serializer(), fixture("social-brief")).links.single()
        // The old code stays until somebody writes a new one or changes how the link opens.
        assertNull(InvitationDraft(old).problem(now)); assertTrue(InvitationDraft(old).copy(lock = SocialInvitation.Lock.Password).problem(now) != null)
        assertEquals(LocalDateTime.of(2027, 1, 20, 12, 0), InvitationDraft(old).expires)
        assertEquals("cedar-cafe-2", InvitationDraft.slug("Cedar Cafe 2"))
    }

    @Test fun `a presentation shows the pictures of a PDF in its place`() = runBlocking<Unit> {
        answer(fixture("branding-detail"))
        val page = presentations.one("a1b2c3")
        assertEquals("/branding-presentation/api.php?action=detail&id=a1b2c3", server.takeRequest().target)
        assertEquals(listOf("p1", "p2", "i1"), page.shown.map { it.id }); assertEquals(listOf("f1", "p1", "p2", "i1"), page.pages.map { it.id })
        assertEquals("piano.mp3", page.sound?.name)
        assertEquals(listOf("Open", "Ended", "Closed"), page.links.map { it.state(now).title })
        assertEquals("cedar-cafe-2026", PresentationLinkDraft.slug("Cedar Cafe — 2026!")); assertEquals("presentation", PresentationLinkDraft.slug("کافێ"))
        assertNull(PresentationLinkDraft(page.links[0]).problem(now)); assertTrue(PresentationLinkDraft(page.links[1]).problem(now) != null)
        assertTrue(PresentationLinkDraft(label = "A", slug = "a--b").problem(now) != null)
    }

    @Test fun `presentations change only when the server hands out its token`() = runBlocking<Unit> {
        answer("""{"error":"Unknown action."}""", 404); assertFalse(presentations.canChange()); server.takeRequest()
        answer("""{"csrf":"one"}"""); assertTrue(presentations.canChange()); server.takeRequest()
        answer("""{"id":"new"}""", 201); assertEquals("new", presentations.create(" Cedar ", "", "Notes"))
        server.takeRequest().let { assertEquals("one", it.headers["X-CSRF-Token"]); assertEquals("/branding-presentation/api.php?action=create", it.target); assertEquals("""{"title":"Cedar","client":"","description":"Notes"}""", it.body?.utf8()) }
        // An old token is refused before anything happens, so the change goes once more with a new one.
        answer("""{"error":"Session check failed."}""", 403); answer("""{"csrf":"two"}"""); answer("""{"ok":true}""")
        presentations.order("new", listOf("b", "a")); server.takeRequest(); server.takeRequest()
        server.takeRequest().let { assertEquals("two", it.headers["X-CSRF-Token"]); assertEquals("""{"id":"new","assets":["b","a"]}""", it.body?.utf8()) }
        // Anything else is never sent twice.
        answer("""{"error":"Busy"}""", 503); assertThrows(WorkspaceError.Server::class.java) { runBlocking { presentations.archive("new") } }; server.takeRequest()
        answer("""{"url":"https://example.com/x"}""", 201)
        assertEquals("https://example.com/x", presentations.save("new", PresentationLinkDraft(label = "Cedar", slug = "cedar", ends = LocalDateTime.of(2027, 1, 20, 12, 0))))
        assertTrue(""""expires_at":"2027-01-20T09:00:00Z"""" in server.takeRequest().body?.utf8().orEmpty())
        assertEquals(8, server.requestCount)
    }
}
