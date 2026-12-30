package com.violakrd.workspace

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.production.RowCard
import com.violakrd.workspace.ui.theme.ViolaTheme
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** One video of a client's month: a video without a name takes no step, and one press changes one thing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", application = android.app.Application::class)
class RowCardTest {
    @get:Rule val rule = createComposeRule()
    private val row = WorkspaceJson.decodeFromJsonElement(ProductionMonth.serializer(), WorkspaceJson.parseToJsonElement(File(System.getProperty("fixtures"), "production-month.json").readText()).jsonObject.getValue("props"))
        .rows.first { it.recordingName.isNotBlank() }
    private var draft by mutableStateOf(RowDraft(row).copy(editing = false, posted = false, cancelled = false))
    private var changes by mutableIntStateOf(0)

    private fun show(first: RowDraft, canEdit: Boolean = true) {
        draft = first
        rule.setContent { ViolaTheme { Box(Modifier.width(380.dp)) { RowCard(row, draft, canEdit, "Saved", { change -> draft = change(draft); changes++ }) } } }
    }
    private fun press(name: String) { rule.onNodeWithContentDescription(name).performClick(); rule.waitForIdle() }

    @Test fun `one press on a step changes it once`() {
        show(draft)
        press("Edited")
        assertTrue(draft.has(VideoStep.Edited)); assertEquals(1, changes)
        rule.onNodeWithContentDescription("Edited").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Done"))
    }

    @Test fun `a video without a name takes no step and asks for the name`() {
        show(draft.copy(recordingName = ""))
        press("Edited"); press("Posted"); press("Registered")
        assertEquals(0, changes)
        rule.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Error, "Give the video a name first.")).assertIsFocused()
        rule.onNode(hasSetTextAction()).performTextInput("New video"); rule.waitForIdle()
        press("Edited")
        assertTrue(draft.has(VideoStep.Edited))
    }

    @Test fun `cancelling asks first, and taking it back does not`() {
        show(draft)
        press("Cancel video")
        assertEquals(0, changes)
        rule.onNodeWithText("Keep it").performClick(); rule.waitForIdle(); assertFalse(draft.cancelled)
        press("Cancel video"); rule.onNodeWithText("Cancel the video").performClick(); rule.waitForIdle()
        assertTrue(draft.cancelled); assertEquals(1, changes)
        press("Uncancel video"); assertFalse(draft.cancelled)
    }

    @Test fun `who may only look can change nothing`() {
        show(draft, canEdit = false)
        for (name in listOf("Xam", "Registered", "Edited", "Posted")) rule.onNodeWithContentDescription(name).assertIsNotEnabled()
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        rule.onAllNodesWithContentDescription("Cancel video").assertCountEquals(0)
    }

    @Test fun `a Kurdish note begins on the right`() {
        show(draft.copy(recordingName = "سڵاو"))
        val found = mutableListOf<TextLayoutResult>()
        val note = rule.onNode(hasSetTextAction())
        note.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) }
        val lines = found.single(); val room = note.fetchSemanticsNode().size.width - with(rule.density) { 40.dp.toPx() }
        assertTrue(lines.size.width >= room - 2 && lines.getHorizontalPosition(0, true) >= lines.size.width - 1)
    }
}
