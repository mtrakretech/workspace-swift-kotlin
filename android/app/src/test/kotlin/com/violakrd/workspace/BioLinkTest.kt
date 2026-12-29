package com.violakrd.workspace

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.brand.*
import com.violakrd.workspace.ui.theme.ViolaTheme
import java.io.File
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Bio Link, against a server of invented answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h5000dp-xhdpi", application = android.app.Application::class)
class BioLinkTest {
    @get:Rule val rule = createComposeRule()
    private val web = AiServer()
    private val person: SignedIn = web.person(Account(1, "karo@example.com", "Karo Test", accountType = AccountType.SuperAdmin))
    private val api = "/bio-link/api"
    private val cedar = fixture("bio-page")
    private fun fixture(name: String) = File(System.getProperty("fixtures"), "$name.json").readText()
    private fun with(vararg changes: Pair<String, String>) = JsonObject(WorkspaceJson.parseToJsonElement(cedar) as JsonObject + changes.map { it.first to JsonPrimitive(it.second) }).toString()

    @After fun stop() { person.scope.cancel(); web.server.close() }
    private fun start() {
        web.answer("GET $api/admin/profiles", fixture("bio-pages"))
        web.answer("GET $api/admin/client-logos", fixture("bio-clients"))
        web.answer("GET $api/admin/stats", fixture("bio-stats"))
        web.answer("GET $api/profile", cedar)
        web.answer("PUT $api/profile", """{"profile":$cedar}""")
    }
    private fun wait(what: () -> Boolean) = rule.waitUntil(15_000) { rule.waitForIdle(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); what() }
    private fun sees(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun tap(text: String, which: Int = 0) = rule.onAllNodesWithText(text)[which].performClick()
    private fun saves() = web.sent("PUT $api/profile").map(::BioPage)
    private fun edit() { start(); rule.setContent { ViolaTheme { BioEditorScreen(person, "cedar-cafe") {} } }; wait { sees("All changes saved") } }
    private fun list() { start(); rule.setContent { ViolaTheme { BioPagesScreen(person, {}) {} } }; wait { sees("Cedar Cafe") } }

    @Test fun `looking at every section saves nothing`() {
        edit()
        for (section in BioSection.entries) { tap(section.title); rule.waitForIdle() }
        rule.onNodeWithContentDescription("Preview").performClick(); wait { sees("Copy the page's address") }
        assertEquals(0, saves().size)
    }

    @Test fun `words are saved by themselves, onto what somebody else saved meanwhile`() {
        edit(); tap("Profile"); wait { sees("Name and words") }
        web.answer("GET $api/profile", with("description" to "From somebody else"))
        val name = rule.onAllNodes(hasSetTextAction())[0]
        name.performTextReplacement("Cedar"); name.performTextReplacement("Cedar House")
        wait { saves().isNotEmpty() && sees("All changes saved") }
        val sent = saves().single()
        assertEquals("Cedar House" to "From somebody else", sent.title to sent.description)
        assertTrue("somethingNew" in sent.whole)
        assertEquals("From somebody else", person.bio.editor("cedar-cafe").page!!.description)
    }

    @Test fun `a change that did not arrive stays and can be sent again`() {
        edit(); tap("Profile"); wait { sees("Name and words") }
        web.answer("PUT $api/profile", """{"error":"The page is busy."}""", 503)
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("Cedar House")
        wait { sees("Save changes") && saves().size == 1 && !person.bio.editor("cedar-cafe").isSaving }
        assertFalse(sees("All changes saved"))
        // News from the server does not take the words away.
        person.bio.changedElsewhere(); wait { web.asked.count { it.first == "GET $api/profile" } >= 3 }
        assertEquals("Cedar House", person.bio.editor("cedar-cafe").page!!.title)
        web.answer("PUT $api/profile", """{"profile":$cedar}""")
        tap("Save changes"); wait { sees("All changes saved") }
        assertEquals(listOf("Cedar House", "Cedar House"), saves().map { it.title })
    }

    @Test fun `a page without a name is not saved`() {
        edit(); tap("Profile"); wait { sees("Name and words") }
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement(" ")
        wait { sees("Write a name for the page.") }
        person.bio.editor("cedar-cafe").saveNow()
        rule.mainClock.advanceTimeBy(3_000); rule.waitForIdle()
        assertEquals(0, saves().size)
    }

    @Test fun `links move, hide, come and go`() {
        edit(); tap("My links"); wait { sees("Our menu") }
        rule.onNodeWithContentDescription("Move Our menu down").performClick()
        rule.onNodeWithContentDescription("Show Find us on the page").performClick()
        tap("Call"); wait { sees("Call us") }
        rule.onNodeWithContentDescription("Delete Old offer").performClick(); wait { sees("Delete “Old offer”?") }
        tap("Delete"); wait { saves().isNotEmpty() && sees("All changes saved") }
        val links = saves().last().links
        assertEquals(listOf("WhatsApp", "Our menu", "Find us", "Instagram", "Call us"), links.map { it.title })
        assertFalse(links[2].isShown)
        assertEquals(LinkKind.Phone, links.last().kind)
    }

    @Test fun `the client's monthly message goes on together with the client`() {
        edit(); tap("Insights"); wait { sees("Send it every month") && sees("281") }
        tap("Send it every month"); wait { saves().isNotEmpty() && sees("2 people get it.") }
        assertTrue(saves().last().shows("monthlySummary"))
        assertEquals("12", saves().last().clientId)
    }

    @Test fun `a page style and a colour theme change only the look`() {
        edit(); tap("Appearance"); wait { sees("Tiles") && sees("Night") }
        tap("Tiles"); tap("Night"); wait { saves().isNotEmpty() && sees("All changes saved") }
        val sent = saves().last()
        assertEquals("grid" to "#050505", sent.look("linkLayout") to sent.color("page"))
        assertEquals(5, sent.links.size)
    }

    @Test fun `a page starts with the client's colours`() {
        list()
        web.answer("POST $api/admin/profiles", """{"slug":"blue-hill-homes"}""")
        rule.onNodeWithContentDescription("New page").performClick(); wait { sees("Start from a client") && sees("Nova Gym") }
        tap("Blue Hill Homes", rule.onAllNodesWithText("Blue Hill Homes").fetchSemanticsNodes().lastIndex)
        tap("Create page"); wait { web.sent("POST $api/admin/profiles").isNotEmpty() }
        val sent = web.sent("POST $api/admin/profiles").single()
        assertEquals("blue-hill-homes" to "14", sent["slug"].let { (it as JsonPrimitive).content } to (sent["clientId"] as JsonPrimitive).content)
        assertEquals(BioLooks.cleanWhite.colors.keys, (sent["theme"] as JsonObject).keys)
    }

    @Test fun `the agency's page cannot be deleted, another one only after a question`() {
        list()
        web.answer("DELETE $api/admin/profiles", """{"ok":true}""")
        assertEquals(2, rule.onAllNodesWithText("Delete").fetchSemanticsNodes().size)
        tap("Delete"); wait { sees("Delete “Cedar Cafe”?") }
        tap("Cancel"); rule.waitForIdle()
        assertTrue(web.sent("DELETE $api/admin/profiles").isEmpty())
        tap("Delete"); wait { sees("Delete “Cedar Cafe”?") }
        tap("Delete", 2); wait { web.sent("DELETE $api/admin/profiles").isNotEmpty() }
        assertEquals("""{"slug":"cedar-cafe"}""", web.sent("DELETE $api/admin/profiles").single().toString())
    }

    @Test fun `only super admins and managers get Bio Link`() {
        fun access(type: AccountType, vararg roles: String) = Access(Account(7, "rona@example.com", "Rona Test", roles = roles.toList(), accountType = type)).canOpen(Area.BioLink)
        assertTrue(access(AccountType.SuperAdmin))
        assertTrue(access(AccountType.Production, "manager"))
        assertFalse(access(AccountType.Production, "viola-staff"))
        assertFalse(access(AccountType.Client))
    }
}
