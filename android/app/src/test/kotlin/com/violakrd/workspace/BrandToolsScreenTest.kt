package com.violakrd.workspace

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.brand.*
import com.violakrd.workspace.ui.theme.ViolaTheme
import java.io.File
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Logo Brief, Font and the published report, against a server of invented answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h3200dp-xhdpi", application = android.app.Application::class)
class BrandToolsScreenTest {
    @get:Rule val rule = createComposeRule()
    private val web = AiServer()
    private lateinit var person: SignedIn
    private val briefs = "/logo-brief/api/admin"
    @After fun stop() { if (::person.isInitialized) person.scope.cancel(); web.server.close() }

    private fun fixture(name: String) = File(System.getProperty("fixtures"), "$name.json").readText()
    private fun sign(type: AccountType, businesses: List<Int> = emptyList(), permissions: List<String> = emptyList()) { person = web.person(Account(1, "karo@example.com", "Karo Test", accountType = type, businessIds = businesses, permissions = permissions)) }
    private fun show(content: @Composable () -> Unit) = rule.setContent { ViolaTheme(content = content) }
    private fun wait(what: () -> Boolean) = rule.waitUntil(10_000) { rule.waitForIdle(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); what() }
    private fun sees(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun tap(text: String) = rule.onAllNodesWithText(text).onLast().performClick()
    private fun write(label: Int, text: String) = rule.onAllNodes(hasSetTextAction())[label].performTextReplacement(text)

    @Test fun `a client writes a brief step by step and sends it once`() {
        sign(AccountType.Client, listOf(11))
        web.answer("POST $briefs/submissions", """{"submission":${WorkspaceJson.parseToJsonElement(fixture("logo-brief-whole")).jsonObject.getValue("submission")}}""", 201)
        show { LogoBriefScreen(person, {}) {} }
        wait { sees("Step 1 of 5") }
        assertFalse(sees("Designer dashboard"))
        tap("Next step")
        wait { sees("4 answers are missing above.") }
        write(0, "Lana Bakery"); tap("Kurdish"); write(3, "Restaurant"); write(4, "We bake bread.")
        wait { !sees("4 answers are missing above.") && !sees("One answer is missing above.") }
        tap("Next step"); wait { sees("Step 2 of 5") }
        // A later step does not open over one that misses something.
        rule.onNodeWithContentDescription("Step 5, Finalize & Contact").performClick()
        wait { sees("Step 3 of 5") }
        tap("Wordmark"); tap("Next step"); wait { sees("Step 4 of 5") }
        tap("Next step"); wait { sees("Step 5 of 5") }
        write(5, "Lana Sample"); write(7, "0750"); write(8, "lana@example.com")
        tap("Submit brief"); wait { sees("Submit this brief to Viola?") }
        assertTrue(web.sent("POST $briefs/submissions").isEmpty())
        tap("Submit"); wait { sees("Thank you.") }
        val data = web.sent("POST $briefs/submissions").single().getValue("data").jsonObject
        assertEquals("Lana Bakery" to """["Kurdish"]""", data.getValue("brandNameEnglish").jsonPrimitive.content to data.getValue("languages").toString())
        tap("Done"); wait { sees("Step 1 of 5") }
    }

    @Test fun `a client without one business is told so`() {
        sign(AccountType.Client, listOf(11, 12))
        show { LogoBriefScreen(person, {}) {} }
        wait { sees("This form needs one business") }
    }

    @Test fun `the team reads briefs and changes nothing`() {
        sign(AccountType.Employee)
        web.answer("GET $briefs/submissions", fixture("logo-brief-list")); web.answer("GET $briefs/submissions/b1", fixture("logo-brief-whole"))
        var opened = ""
        show { if (opened.isEmpty()) LogoBriefScreen(person, { opened = it }) {} }
        wait { sees("Lana Bakery") }
        assertTrue(rule.onAllNodesWithContentDescription("Delete Lana Bakery").fetchSemanticsNodes().isEmpty())
        assertFalse(sees("Questionnaire") || sees("Create a client link"))
        assertTrue(web.asked.none { "form-links" in it.first })
        tap("Lana Bakery"); assertEquals("b1", opened)
    }

    @Test fun `the team sees a brief without the admin's part`() {
        sign(AccountType.Employee)
        web.answer("GET $briefs/submissions/b1", fixture("logo-brief-whole"))
        show { LogoBriefDetailsScreen(person, "b1") {} }
        wait { sees("A loaf that looks like a sun.") }
        assertFalse(sees("Internal note") || sees("Called, wants two ideas."))
    }

    @Test fun `an admin sets a status and makes a customer link`() {
        sign(AccountType.SuperAdmin)
        web.answer("GET $briefs/submissions/b1", fixture("logo-brief-whole")); web.answer("GET $briefs/businesses", """{"clients":[{"id":"11","name":"Cafe Sample"}]}""")
        web.answer("PATCH $briefs/submissions/b1/status", """{"submission":{"id":"b1"}}"""); web.answer("POST $briefs/submissions/b1/share-link", """{"url":"/share/abc"}""", 201)
        show { LogoBriefDetailsScreen(person, "b1") {} }
        wait { sees("Called, wants two ideas.") && sees("Cafe Sample") }
        tap("Status"); wait { sees("Approved") }; tap("Approved")
        wait { web.sent("PATCH $briefs/submissions/b1/status").isNotEmpty() }
        write(1, "short"); tap("Create customer link")
        assertTrue(web.sent("POST $briefs/submissions/b1/share-link").isEmpty())
        write(1, "long enough"); wait { !person.briefs.isSending }
        tap("Create customer link")
        val address = person.workspace.http.site.toString().trimEnd('/') + "/logo-brief/share/abc"
        wait { sees(address) }
    }

    @Test fun `an admin ends a private link`() {
        sign(AccountType.SuperAdmin)
        web.answer("GET $briefs/submissions", fixture("logo-brief-list")); web.answer("GET $briefs/form-links", fixture("logo-brief-links")); web.answer("DELETE $briefs/form-links/aaa111", """{"ok":true}""")
        show { LogoBriefScreen(person, {}) {} }
        tap("Designer dashboard"); wait { sees("Private questionnaire links") }
        rule.onAllNodesWithText("Revoke").onFirst().performClick()
        wait { sees("Revoke access to this link?") }; tap("Revoke link")
        wait { web.asked.any { it.first == "DELETE $briefs/form-links/aaa111" } }
    }

    @Test fun `a brief says how long ago it came`() {
        val brief = LogoBrief("b1", data = LogoAnswers(brandNameEnglish = "Lana Bakery", fullName = "Lana Sample"), submittedAt = "2026-12-27T09:00:00Z")
        show { BriefListContent(listOf(brief), null, null, java.time.Instant.parse("2026-12-29T09:30:00Z"), BriefListActions()) }
        rule.waitForIdle()
        rule.onNodeWithText("Lana Sample · 2 days ago").assertExists()
    }

    @Test fun `published work is read by month`() {
        sign(AccountType.Client, listOf(11), listOf("workspace-reports-view"))
        web.answer("GET /monthly-report/api/scoped-reports", """{"reports":[]}""")
        show { PublishedScreen(person) {} }
        wait { sees("No reports yet") }
    }

    @Test fun `fonts on the desk are saved with both files`() {
        sign(AccountType.SuperAdmin)
        web.answer("GET /clients-calendar/workspace/csrf", """{"token":"t"}"""); web.answer("GET /clients-calendar/workspace/fonts", fixture("shared-fonts")); web.answer("POST /clients-calendar/workspace/fonts", """{"id":"x"}""", 201)
        val file = File.createTempFile("font", ".ttf").apply { writeText("first") }
        person.fonts.state = person.fonts.state.copy(fonts = listOf(DeskFont("1", "New Sans.ttf", file)))
        show { FontScreen(person) {} }
        wait { sees("Sample Sans.ttf") }
        tap("Apply to 1 font"); wait { sees("Enter at least one property.") }
        write(2, "Viola Sample"); tap("Apply to 1 font")
        wait { sees("Only TTF and OTF fonts can be changed. The original stays as it is.") }
        tap("Save to library"); wait { sees("The selected fonts are in the shared library.") }
        val sent = web.asked.single { it.first == "POST /clients-calendar/workspace/fonts" }.second
        assertEquals(2, Regex("filename=\"New Sans.ttf\"").findAll(sent).count())
    }
}
