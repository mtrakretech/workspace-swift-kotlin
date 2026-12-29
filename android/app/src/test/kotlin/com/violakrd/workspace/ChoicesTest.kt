package com.violakrd.workspace

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.home.TaskDetails
import com.violakrd.workspace.ui.home.WeatherCards
import com.violakrd.workspace.ui.planning.ChoiceSheet
import com.violakrd.workspace.ui.planning.Option
import com.violakrd.workspace.ui.stories.SongCard
import com.violakrd.workspace.ui.theme.ViolaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Lists to choose from, and what a page no longer asks or says. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class ChoicesTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private fun file(name: String) = java.io.File(System.getProperty("fixtures"), "$name.json").readText()
    private fun <T> read(name: String, type: kotlinx.serialization.KSerializer<T>): T = WorkspaceJson.decodeFromString(type, file(name))
    private fun <T> props(name: String, type: kotlinx.serialization.KSerializer<T>): T = WorkspaceJson.decodeFromJsonElement(type, (WorkspaceJson.parseToJsonElement(file(name)) as kotlinx.serialization.json.JsonObject).getValue("props"))
    private val clients = List(12) { Option(it + 1, "Client ${'A' + it}", isClient = true) }

    @Test fun `one tap chooses and closes, without a done button`() {
        var chosen by mutableStateOf(emptySet<Int>()); var closed = 0
        rule.setContent { ViolaTheme { ChoiceSheet("Clients", clients, chosen, 1, { chosen = it }) { closed++ } } }
        rule.onNodeWithText("Done").assertDoesNotExist()
        val title = rule.onNodeWithText("Clients").getUnclippedBoundsInRoot(); val search = rule.onNode(hasSetTextAction()).getUnclippedBoundsInRoot(); val first = rule.onNodeWithText("Client A").getUnclippedBoundsInRoot()
        assertTrue(title.top < search.top && search.bottom <= first.top)
        rule.onNode(hasSetTextAction()).performTextInput("client c")
        rule.onNodeWithText("Client A").assertDoesNotExist()
        rule.onNodeWithText("Client C").performClick(); rule.waitForIdle()
        assertEquals(setOf(3) to 1, chosen to closed)
    }

    @Test fun `several people are chosen until it is done`() {
        var chosen by mutableStateOf(emptySet<Int>()); var closed = 0
        rule.setContent { ViolaTheme { ChoiceSheet("People", clients.map { it.copy(isClient = false) }, chosen, 5, { chosen = it }) { closed++ } } }
        rule.onNodeWithText("Client A").performClick(); rule.onNodeWithText("Client B").performClick(); rule.waitForIdle()
        assertEquals(setOf(1, 2) to 0, chosen to closed)
        rule.onNodeWithText("Done").performClick(); rule.waitForIdle(); assertEquals(1, closed)
    }

    @Test fun `a task is finished without a question, and its note is still read`() {
        val task = props("dashboard", DashboardPage.serializer()).todayTasks.first { it.openSteps.isNotEmpty() }.copy(notes = "Use the winter colours.")
        var done = 0
        rule.setContent { ViolaTheme { TaskDetails(task, Access(Account(1, "a@example.com", "Rona Test", roles = listOf("viola-staff"))), onFinish = { done++ }) } }
        rule.onNodeWithText("Use the winter colours.").assertExists(); rule.onNodeWithText("Tell the team it is done").assertDoesNotExist(); rule.onNode(hasSetTextAction()).assertDoesNotExist()
        rule.onAllNodes(hasText("done", substring = true, ignoreCase = true) and hasClickAction()).onFirst().performScrollTo().performClick(); rule.waitForIdle()
        assertEquals(1, done)
    }

    @Test fun `the weather names its source where the city is chosen, and nowhere else`() {
        val weather = read("weather", Weather.serializer()).let { it.copy(attribution = it.attribution.copy(legal = "https://example.com/legal")) }
        rule.setContent { ViolaTheme { WeatherCards(weather, false, City.entries.first(), java.time.Instant.parse("2026-12-28T10:00:00Z")) {} } }
        rule.onNodeWithText("chance", substring = true).assertDoesNotExist(); rule.onNodeWithText("Apple", substring = true).assertDoesNotExist()
        rule.onAllNodesWithText(City.entries.first().name).onFirst().performClick()
        rule.onNodeWithText("Weather data: Apple Weather").assertExists()
    }

    @Test fun `a song names its artist and licence and leads nowhere`() {
        rule.setContent { ViolaTheme { Column { SongCard(StoryExtras.Song(3, "Quiet Snow", "Karo Test", "CC BY", "https://example.com/song", cover = true), false, null, false) {} } } }
        rule.onNodeWithText("Karo Test", substring = true).assertExists(); rule.onNodeWithText("Licence: CC BY", substring = true).assertExists()
        rule.onAllNodes(hasClickAction()).assertCountEquals(0)
    }
}
