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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The builder of the Monthly Report, against a server of invented answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h4000dp-xhdpi", application = android.app.Application::class)
class ReportStudioScreenTest {
    @get:Rule val rule = createComposeRule()
    private val web = AiServer()
    private lateinit var person: SignedIn
    private val api = "/monthly-report/api"
    private fun fixture(name: String) = File(System.getProperty("fixtures"), "$name.json").readText()

    @Before fun start() {
        person = web.person(Account(1, "karo@example.com", "Karo Test", accountType = AccountType.SuperAdmin))
        web.answer("GET $api/workspace", fixture("report-store"))
        web.answer("GET /clients-calendar/workspace/report-catalog", fixture("report-store-clients"))
        web.answer("GET /clients-calendar/workspace/clients", """{"clients":[]}""")
        web.answer("GET $api/keys", """{"count":2,"keys":["…"]}""")
        web.answer("POST $api/workspace", """{"ok":true}""")
        rule.setContent { ViolaTheme { ReportStudioScreen(person) {} } }
        wait { sees("Cafe Sample") }
    }
    @After fun stop() { person.scope.cancel(); web.server.close() }

    private fun wait(what: () -> Boolean) = rule.waitUntil(15_000) { rule.waitForIdle(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); what() }
    private fun sees(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun tap(text: String, which: Int = 0) = rule.onAllNodesWithText(text)[which].performClick()
    private fun saves() = web.asked.filter { it.first == "POST $api/workspace" }.map { it.second }

    @Test fun `looking at other dates and clients saves nothing`() {
        tap("All dates"); wait { sees("Every post that was ever fetched.") }
        tap("Weekly"); tap("TikTok")
        tap("Cafe Sample"); wait { sees("Live preview") }
        assertTrue(sees("Excluded posts") && sees("Recovery links"))
        tap("Multi-client"); wait { !sees("Recovery links") }
        tap("Clear"); wait { rule.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(emptyList<String>(), saves())
    }

    @Test fun `only a client that is not from the calendar can be deleted, after a question`() {
        assertFalse(sees("Delete"))
        tap("Add client"); wait { sees("Business name") }
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("New Shop")
        tap("Save client"); wait { sees("Write a business name and at least one profile link.") }
        rule.onAllNodes(hasSetTextAction())[1].performTextReplacement("https://www.instagram.com/newshop/")
        tap("Save client"); wait { saves().size == 1 }
        val sent = saves().single()
        assertTrue("\"handle\":\"@newshop\"" in sent && "\"somethingNew\":{\"kept\":true}" in sent && "\"Old Shop\"" in sent)
    }

    @Test fun `posts that could not be saved are saved again without a second fetch`() {
        web.answer("POST $api/source/start", """{"runId":"run1","datasetId":"d"}""")
        web.answer("GET $api/source/status", """{"status":"SUCCEEDED","items":[]}""")
        web.answer("POST $api/workspace", """{"error":"busy"}""", 503)
        tap("Instagram"); wait { !person.studio.choice!!.networks.contains(ReportNetwork.Instagram) }; tap("Instagram"); tap("Facebook")
        wait { person.studio.choice!!.networks == setOf(ReportNetwork.Instagram) }
        tap("Sync"); wait { sees("New posts are not saved yet") }
        val starts = web.asked.count { it.first == "POST $api/source/start" }
        web.answer("POST $api/workspace", """{"ok":true}""")
        tap("Save again"); wait { !sees("New posts are not saved yet") }
        assertEquals("One for the profile and one for the recovery link.", 2 to 2, starts to web.asked.count { it.first == "POST $api/source/start" })
    }

    @Test fun `fetching for several clients asks first`() {
        tap("Fetch all selected"); wait { sees("Fetch new posts for 3 clients?") }
        tap("Cancel"); wait { !sees("Fetch new posts for 3 clients?") }
        assertTrue(web.asked.none { "/source/" in it.first })
    }

    @Test fun `new keys go to the server and leave the screen`() {
        web.answer("POST $api/keys", """{"count":1}""")
        tap("Sources"); wait { sees("2 keys configured. The server takes the next one when one is used up.") }
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("invented-key-invented-key\n\n")
        tap("Replace the keys"); wait { web.asked.any { it.first == "POST $api/keys" } }
        assertEquals("""{"keys":["invented-key-invented-key"]}""", web.asked.single { it.first == "POST $api/keys" }.second)
        wait { !sees("invented-key-invented-key\n\n") }
    }
}
