package com.violakrd.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.assistant.AssistantContent
import com.violakrd.workspace.ui.assistant.ChatActions
import com.violakrd.workspace.ui.assistant.Talk
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.parts.Field
import com.violakrd.workspace.ui.stories.LineInput
import com.violakrd.workspace.ui.stories.StoryOpening
import com.violakrd.workspace.ui.stories.StoryViewer
import com.violakrd.workspace.ui.theme.ViolaTheme
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Writing with the keyboard: Kurdish begins on the right of its field, and the keyboard's own button sends a reply. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", application = android.app.Application::class)
class WritingTest {
    @get:Rule val rule = createComposeRule()
    private val web = AiServer()
    private var person: SignedIn? = null
    private fun signedIn() = web.person(Account(7, "rona@example.com", "Rona Test", roles = listOf("designer"), accountType = AccountType.Employee)).also { person = it }
    @After fun stop() { person?.scope?.cancel(); web.server.close() }

    /** How far the first letter stands from the right edge of what can be written in. [beside] is what lies in the field next to the words. */
    private fun begins(field: SemanticsNodeInteraction, beside: Int): Boolean {
        val node = field.fetchSemanticsNode()
        val found = mutableListOf<TextLayoutResult>()
        field.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) }
        val lines = found.single(); val room = node.size.width - with(rule.density) { beside.dp.toPx() }
        return lines.size.width >= room - 1 && lines.getHorizontalPosition(0, true) >= lines.size.width - 1
    }

    private fun check(name: String, beside: Int, words: String = "سڵاو", field: @Composable (String) -> Unit) {
        rule.setContent { ViolaTheme { Box(Modifier.width(360.dp)) { field(words) } } }
        assertTrue("$name begins on the right", begins(rule.onNode(hasSetTextAction()), beside))
    }

    @Test fun `a field of a form`() = check("form", 32) { Field("Title", it, {}) }
    @Test fun `a field of many lines`() = check("lines", 32) { Field("Note", it, {}, lines = 4) }
    @Test fun `a search field`() = check("search", 104) { SearchField(it, "Search") {} }
    @Test fun `a line under a story`() = check("line", 30) { LineInput(it, {}, "Comment on story…", "Comment", Modifier.fillMaxWidth().height(50.dp)) }

    private fun ask(words: String) {
        val signed = signedIn()
        val talk = Talk(signed, signed.assistant, false).apply { this.words = words }
        rule.setContent { ViolaTheme { AssistantContent(talk, signed.access, false, emptyList(), null, ChatActions()) } }
    }
    @Test fun `a question to Viola AI`() { ask("سڵاو"); assertTrue(begins(rule.onNodeWithContentDescription("Ask Viola AI…"), 12)) }
    @Test fun `an English question stays on the left`() {
        ask("Hello"); val found = mutableListOf<TextLayoutResult>()
        rule.onNodeWithContentDescription("Ask Viola AI…").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) }
        assertEquals(0f, found.single().getHorizontalPosition(0, true), 1f)
    }

    @Test fun `the keyboard sends a reply once, and the words are gone`() {
        val page = WorkspaceJson.parseToJsonElement(File(System.getProperty("fixtures"), "dashboard.json").readText()).jsonObject.getValue("props")
        val feed = WorkspaceJson.decodeFromJsonElement(DashboardPage.serializer(), page).stories!!
        web.answer("GET /clients-calendar/workspace/csrf", """{"token":"t"}""")
        val call = "POST /clients-calendar/workspace/stories/302/reply"
        web.answer(call, """{"ok":true}""")
        val signed = signedIn()
        rule.mainClock.autoAdvance = false
        rule.setContent { ViolaTheme { StoryViewer(StoryOpening(feed.copy(can = feed.can.copy(reply = true)), 9), signed, {}, {}) } }
        fun step() { rule.mainClock.advanceTimeBy(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5) }
        repeat(5) { step() }
        rule.onNodeWithText("Reply").performClick(); repeat(5) { step() }
        val field = rule.onNode(hasSetTextAction())
        field.performTextInput("زۆر جوانە"); repeat(3) { step() }
        field.performImeAction(); field.performImeAction()
        val end = System.nanoTime() + 10_000_000_000
        while (web.sent(call).isEmpty() && System.nanoTime() < end) step()
        repeat(20) { step() }
        assertEquals(listOf("زۆر جوانە"), web.sent(call).map { it["body"]?.jsonPrimitive?.content })
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
    }
}
