package com.violakrd.workspace

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.inbox.InboxContent
import com.violakrd.workspace.ui.shell.Shell
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.ViolaTheme
import java.io.File
import java.time.Instant
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Search over the page, and what stands beside and inside a notification. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi", application = android.app.Application::class)
class SearchTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val web = AiServer()
    private var person: SignedIn? = null

    @After fun stop() { person?.scope?.cancel(); web.server.close() }
    private fun wait(what: () -> Boolean) = rule.waitUntil(15_000) { rule.mainClock.advanceTimeBy(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); what() }
    private fun sees(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun field() = rule.onAllNodes(hasSetTextAction() and hasContentDescription("Search")).fetchSemanticsNodes().isNotEmpty()

    @Test fun `search opens over the page, finds, and goes away again`() {
        rule.mainClock.autoAdvance = false
        web.answer("GET /clients-calendar/workspace/clients", File(System.getProperty("fixtures"), "clients.json").readText())
        // A client and a task with one number: as keys of a list they would close the app.
        web.answer("GET /clients-calendar/workspace/search", """{"items":[{"id":"5","title":"Cedar Cafe","subtitle":"","url":"/clients-calendar/clients/5","category":"Clients"},{"id":"5","title":"ڕیلی نوێ","subtitle":"2026-12-28 · Cedar Cafe","url":"/clients-calendar/calendar?task=5","category":"Tasks"}]}""")
        val person = web.person(Account(1, "karo@example.com", "Karo Test", accountType = AccountType.SuperAdmin, roles = listOf("super-admin"))).also { person = it }
        rule.setContent { ViolaTheme { Shell(person) } }
        wait { sees("Search") }
        rule.onNodeWithText("Search").performClick(); wait { field() }
        rule.onNode(hasSetTextAction() and hasContentDescription("Search")).performTextInput("ce")
        wait { sees("ڕیلی نوێ") }
        assertTrue(sees("Clients") && sees("Tasks"))
        assertTrue("the dock makes room", rule.onAllNodesWithContentDescription("Profile").fetchSemanticsNodes().isEmpty())
        rule.mainClock.advanceTimeBy(1_000); rule.onRoot().captureRoboImage("build/pictures/7-search-open.png")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        wait { !field() }
        wait { rule.onAllNodesWithContentDescription("Profile").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `the client that a notification names stands in place of the bell`() {
        val items = WorkspaceJson.decodeFromString(Inbox.serializer(), File(System.getProperty("fixtures"), "ios-inbox.json").readText()).items
        val logos = listOfNotNull(ClientLogo.of("Cedar Cafe", "/clients-calendar/storage/clients/cedar.png"))
        rule.setContent { ViolaTheme { InboxContent(items, Instant.parse("2026-12-28T11:20:00Z"), logos = logos) {} } }
        rule.onNodeWithContentDescription("پۆستی نوێ").assertExists()
        rule.onNodeWithContentDescription("XAM نوێ").assertExists()
        rule.onNodeWithContentDescription("New story").assertDoesNotExist()
        // The logo is at the left, and the Kurdish words end at the right edge of their column.
        val logo = rule.onNodeWithContentDescription("پۆستی نوێ", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot; val title = rule.onNodeWithText("پۆستی نوێ", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val english = rule.onNodeWithText("New story", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(logo.right < title.left); assertTrue("$title $english", title.left > english.left + 100)
        rule.onRoot().captureRoboImage("build/pictures/7-inbox-kurdish.png")
    }

    @Test fun `Kurdish stands at the right even when a Latin name begins it`() {
        rule.setContent { ViolaTheme { Box(Modifier.width(300.dp)) { Paragraph("Lana Test ستۆرییەکەتی بەدڵ بوو") } } }
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText("Lana Test", substring = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        assertEquals(ResolvedTextDirection.Rtl, layout.getParagraphDirection(0))
        assertEquals(layout.size.width.toFloat(), layout.getLineRight(0), 2f); assertTrue(layout.size.width >= 599)
    }
}
