package com.violakrd.workspace

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.brand.*
import com.violakrd.workspace.ui.theme.ViolaTheme
import java.io.File
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Social Media Brief and Branding Presentation, against a server of invented answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h5000dp-xhdpi", application = android.app.Application::class)
class SocialBriefTest {
    @get:Rule val rule = createComposeRule()
    private val web = AiServer()
    private lateinit var person: SignedIn
    private val brief = "/clients-calendar/social-brief"
    private val lists = "GET /clients-calendar/workspace/social-briefs"
    private val branding = "/branding-presentation/api.php"
    private fun fixture(name: String) = File(System.getProperty("fixtures"), "$name.json").readText()

    @After fun stop() { person.scope.cancel(); web.server.close() }
    private fun wait(what: () -> Boolean) = rule.waitUntil(15_000) { rule.waitForIdle(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); what() }
    private fun sees(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun has(words: String) = rule.onAllNodesWithContentDescription(words).fetchSemanticsNodes().isNotEmpty()
    private fun tap(text: String, which: Int = 0) = rule.onAllNodesWithText(text)[which].performClick()
    private fun start(type: AccountType, businesses: List<Int> = emptyList()) {
        person = web.person(Account(1, "karo@example.com", "Karo Test", accountType = type, businessIds = businesses, roles = if (type == AccountType.SuperAdmin) listOf("super-admin") else emptyList()))
        web.answer("GET /clients-calendar/workspace/csrf", """{"token":"t"}""")
        web.answer("POST $brief/workspace/drafts", """{"token":"one","status":"draft"}""", 201)
        web.answer("PATCH $brief/drafts/one", """{"status":"draft"}""")
        web.answer("POST $brief/drafts/one/submit", """{"status":"submitted","id":12}""")
    }
    private fun show(onOpen: (Int) -> Unit = {}) = rule.setContent { ViolaTheme { SocialBriefScreen(person, onOpen) {} } }
    private fun write(place: Int, words: String) = rule.onAllNodes(hasSetTextAction())[place].performTextReplacement(words)
    private fun data(call: String) = web.sent(call).last()["data"]!!.jsonObject

    @Test fun `a client fills it in, and the server has it from the first answer on`() {
        start(AccountType.Client, listOf(4)); show(); wait { sees("Business Foundation") }
        assertFalse(web.asked.any { it.first.startsWith("POST") })
        tap("Next section"); wait { sees("Please fill this in.") }
        write(0, "Cedar"); write(1, "Coffee"); write(3, "0750")
        wait { web.sent("PATCH $brief/drafts/one").isNotEmpty() && sees("Saved") }
        assertEquals(1, web.asked.count { it.first == "POST $brief/workspace/drafts" })
        assertEquals("""{"business_name":"Cedar","industry":"Coffee","phone":"0750"}""", data("PATCH $brief/drafts/one").toString())
        tap("Next section"); wait { sees("We help...") || sees("what does your business do?") }
        rule.onNodeWithText("Creative Freedom & Final Review").performScrollTo().performClick(); wait { sees("Submit brief") }
        tap("Submit brief"); wait { sees("Please fill this in.") }
        rule.onNode(isToggleable()).performClick()
        tap("Submit brief"); wait { sees("Submit this brief to Viola?") }
        tap("Submit"); wait { sees("Brief submitted") }
        assertEquals("true", data("POST $brief/drafts/one/submit")["final_review_confirmed"].toString())
        assertTrue(person.social.answers.isEmpty)
    }

    @Test fun `without internet the answers stay on the phone, and the secret of the draft does not`() {
        start(AccountType.Client, listOf(4)); show(); wait { sees("Business Foundation") }
        web.answer("PATCH $brief/drafts/one", """{"message":"Busy"}""", 503)
        write(0, "Cedar"); wait { sees("Offline - local draft saved") }
        val kept = person.graph.context.noBackupFilesDir.resolve("pages/social-brief-draft").readText()
        assertTrue("Cedar" in kept); assertFalse("\"one\"" in kept)
        // A new start of the app finds them again.
        val again = SocialDesk(person)
        kotlinx.coroutines.runBlocking { again.open(person.graph.context) }
        assertEquals("Cedar", again.answers.text("business_name"))
    }

    @Test fun `a draft that the server closed is started again with every answer`() {
        start(AccountType.Client, listOf(4)); show(); wait { sees("Business Foundation") }
        write(0, "Cedar"); wait { web.sent("PATCH $brief/drafts/one").size == 1 && sees("Saved") }
        web.answer("PATCH $brief/drafts/one", """{"message":"This brief link is no longer active."}""", 410)
        web.answer("POST $brief/workspace/drafts", """{"token":"two"}""", 201); web.answer("PATCH $brief/drafts/two", "{}")
        write(1, "Coffee"); wait { web.sent("PATCH $brief/drafts/two").isNotEmpty() && sees("Saved") }
        assertEquals("""{"business_name":"Cedar","industry":"Coffee"}""", data("PATCH $brief/drafts/two").toString())
    }

    @Test fun `it speaks Kurdish`() {
        start(AccountType.Client, listOf(4)); show(); wait { sees("Business Foundation") }
        val code = person.social.form!!
        tap(code.languages.first { it.first == "ku" }.second); wait { sees(code.pages("ku")[0].title) }
        assertFalse(sees("Business Foundation"))
    }

    @Test fun `who has no single business is told so, and staff only read`() {
        start(AccountType.Client, listOf(4, 5)); show(); wait { sees("This form needs one business") }
    }
    @Test fun `staff see the list and no form`() {
        start(AccountType.Employee); web.answer(lists, fixture("social-briefs")); var opened = 0
        show { opened = it }; wait { sees("Cedar Cafe") }
        assertFalse(sees("Questionnaire") || has("Invite a client") || sees("Select") || sees("Excel"))
        tap("Cedar Cafe"); assertEquals(12, opened)
    }

    @Test fun `until the server has the list, the app says so by itself`() {
        start(AccountType.SuperAdmin); show(); wait { sees("This list is not ready yet") }
        assertTrue(sees("Excel") && has("Invite a client"))
        web.answer(lists, fixture("social-briefs")); person.social.list.refresh(); wait { sees("Untitled brief") }
    }

    @Test fun `a super admin selects briefs and deletes them after a question`() {
        start(AccountType.SuperAdmin); web.answer(lists, fixture("social-briefs")); web.answer("POST $brief/admin/submissions/bulk-delete", "{}")
        show(); wait { sees("Cedar Cafe") }
        tap("Select"); wait { sees("Select all") }; tap("Select all"); wait { sees("2 briefs selected") }
        tap("Delete"); wait { sees("Delete 2 briefs?") }; assertEquals(0, web.sent("POST $brief/admin/submissions/bulk-delete").size)
        rule.onAllNodesWithText("Delete").onLast().performClick()
        wait { sees("No briefs found") }
        assertEquals("""{"ids":[14,12]}""", web.sent("POST $brief/admin/submissions/bulk-delete").single().toString())
    }

    @Test fun `an edit sends only what changed`() {
        start(AccountType.SuperAdmin); web.answer("$lists/12", fixture("social-brief")); web.answer("PATCH $brief/admin/submissions/12", "{}")
        rule.setContent { ViolaTheme { SocialBriefPageScreen(person, 12) {} } }; wait { sees("1. More visitors") }
        rule.onNodeWithContentDescription("Edit the answers").performClick(); wait { sees("Save changes") }
        write(1, "Bakery"); tap("Save changes")
        wait { web.sent("PATCH $brief/admin/submissions/12").isNotEmpty() && sees("Links for the client") }
        val sent = web.sent("PATCH $brief/admin/submissions/12").single()
        assertEquals("""{"industry":"Bakery"}""", sent["data"].toString()); assertEquals("\"Bakery\"", sent["industry"].toString())
    }

    @Test fun `opening a tool clears its number, once`() {
        start(AccountType.SuperAdmin); val news = "/clients-calendar/workspace/section-updates"
        web.answer("GET $news", """{"counts":{"tool:social-media-brief":2,"Client Assets":3},"through":{"tool:social-media-brief":40,"Client Assets":41}}""")
        web.answer("POST $news", "{}")
        var place by androidx.compose.runtime.mutableStateOf<com.violakrd.workspace.ui.shell.Place>(com.violakrd.workspace.ui.shell.Place.Tools)
        rule.setContent { com.violakrd.workspace.ui.shell.SeenNews(place, person) }
        person.updates.refresh(); wait { person.updates.value != null }
        assertEquals(0, web.sent("POST $news").size)
        place = com.violakrd.workspace.ui.shell.Place.SocialBriefs; wait { web.sent("POST $news").isNotEmpty() }
        assertEquals("""{"section":"tool:social-media-brief","through":40}""", web.sent("POST $news").single().toString())
        place = com.violakrd.workspace.ui.shell.Place.Clients; rule.waitForIdle()
        assertEquals(1, web.sent("POST $news").size)
    }

    // Branding Presentation

    private fun presentations(token: Boolean) {
        start(AccountType.SuperAdmin)
        // One address answers every question, told apart by its action.
        web.byQuery["GET $branding"] = { url -> when (url.queryParameter("action")) { "list" -> fixture("branding-list"); "links" -> fixture("branding-links"); "detail" -> fixture("branding-detail"); "session" -> if (token) """{"csrf":"c"}""" else null; else -> null } }
        web.answer("POST $branding", """{"ok":true}""")
    }

    @Test fun `presentations can be looked at, and changing them waits for the server`() {
        presentations(token = false); var opened = ""
        rule.setContent { ViolaTheme { PresentationsScreen(person, { opened = it }) {} } }; wait { sees("Cedar Cafe identity") && sees("Changes are not ready yet") }
        assertFalse(has("New presentation"))
        tap("Shared links"); wait { sees("First round") }; assertTrue(sees("Copy")); assertFalse(sees("Edit") || sees("Open it again"))
        tap("Presentations"); wait { sees("Cedar Cafe identity") }; tap("Cedar Cafe identity"); assertEquals("a1b2c3", opened)
    }

    @Test fun `with the server's token files get a new order and leave after a question`() {
        presentations(token = true)
        rule.setContent { ViolaTheme { PresentationScreen(person, "a1b2c3") {} } }; wait { sees("shop-front.jpg") && sees("Add PDFs or pictures") }
        assertFalse(sees("Changes are not ready yet"))
        rule.onNodeWithContentDescription("Move shop-front.jpg up").performClick(); wait { web.sent("POST $branding").size == 1 }
        assertEquals("""{"id":"a1b2c3","assets":["f1","p1","i1","p2"]}""", web.sent("POST $branding").single().toString())
        rule.onNodeWithContentDescription("Remove shop-front.jpg").performClick(); wait { sees("Remove shop-front.jpg?") }
        assertEquals(1, web.sent("POST $branding").size)
        tap("Remove"); wait { web.sent("POST $branding").size == 2 }
        assertEquals("""{"id":"a1b2c3","asset_id":"i1"}""", web.sent("POST $branding").last().toString())
    }
}
