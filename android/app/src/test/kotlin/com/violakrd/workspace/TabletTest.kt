package com.violakrd.workspace

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.activity.ComponentActivity
import com.github.takahirom.roborazzi.captureRoboImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.shell.Place
import com.violakrd.workspace.ui.shell.Shell
import com.violakrd.workspace.ui.shell.standsBeside
import com.violakrd.workspace.ui.theme.ViolaTheme
import java.io.File
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The whole app on a wide screen: a list stays while something from it is open. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1000dp-h1400dp-xhdpi", application = android.app.Application::class)
class TabletTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val web = AiServer()
    private lateinit var person: SignedIn
    private fun fixture(name: String) = File(System.getProperty("fixtures"), "$name.json").readText()

    @After fun stop() { person.scope.cancel(); web.server.close() }
    private fun wait(what: () -> Boolean) = rule.waitUntil(15_000) { rule.mainClock.advanceTimeBy(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); what() }
    private fun sees(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    /** A press in Compose is sent to the row that holds the words. A list that is longer than the screen is moved first. */
    private fun tap(text: String) { rule.mainClock.autoAdvance = false; rule.onAllNodesWithText(text).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) }
    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
    private fun shot(name: String) { rule.mainClock.advanceTimeBy(1_000); rule.onRoot().captureRoboImage("build/pictures/$name.png") }

    private fun open() {
        // The shell never stands still: clocks, stories and live news go on.
        rule.mainClock.autoAdvance = false
        person = web.person(Account(1, "karo@example.com", "Karo Test", accountType = AccountType.SuperAdmin, roles = listOf("super-admin")))
        web.answer("GET /clients-calendar/workspace/support", fixture("support"))
        web.answer("GET /clients-calendar/workspace/support/33333333-3333-4333-8333-333333333333", fixture("support-thread"))
        rule.setContent { ViolaTheme { Shell(person) } }
        wait { rule.onAllNodesWithContentDescription("Profile").fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithContentDescription("Profile").onFirst().performClick(); wait { sees("Device alerts & permissions") }
    }

    @Test fun `the list stays beside what it opened, and the next thing takes its place`() {
        open()
        tap("Security"); wait { sees("Manage your password and email security") }
        assertTrue(sees("Device alerts & permissions")); shot("h19-tablet-profile")
        tap("Personal Information"); wait { sees("Profile Photo") }
        wait { !sees("Manage your password and email security") }
        back(); wait { !sees("Profile Photo") }
        // One step back leads to the list, not to the thing before.
        assertTrue(sees("Device alerts & permissions")); assertFalse(sees("Manage your password and email security"))
    }

    @Test fun `a conversation stands beside the others`() {
        open()
        rule.onAllNodesWithContentDescription("Tools").onFirst().performClick(); wait { sees("Notes") && sees("Support") }; shot("h19-tablet-tools")
        tap("Support"); wait { sees("Chat with Viola") && !sees("Client Assets") }
        tap("Video or reel"); wait { sees("Accept request") }
        assertTrue(sees("Chat with Viola")); shot("h19-tablet-support")
    }

    @Test fun `words that are not saved are asked about first`() {
        open()
        tap("Personal Information"); wait { sees("Profile Photo") }
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("Karo New"); wait { sees("Karo New") }
        tap("Security"); wait { sees("Leave without saving?") }
        tap("Stay"); wait { !sees("Leave without saving?") }; assertTrue(sees("Karo New"))
        tap("Security"); wait { sees("Leave without saving?") }
        tap("Leave"); wait { sees("Manage your password and email security") && !sees("Karo New") }
    }

    @Test @Config(qualifiers = "w700dp-h900dp-xhdpi") fun `a phone folded open has two columns too`() {
        open(); tap("Security"); wait { sees("Manage your password and email security") }; assertTrue(sees("Device alerts & permissions")); shot("h19-fold-profile")
    }

    @Test @Config(qualifiers = "w412dp-h915dp-xhdpi") fun `a phone has one`() {
        open(); tap("Security"); wait { sees("Manage your password and email security") }; wait { !sees("Device alerts & permissions") }
    }

    @Test fun `what belongs beside what`() {
        assertTrue(standsBeside(Place.Notes, Place.OneNote("1")) && standsBeside(Place.ClientFolders(1), Place.ClientFiles(1, ClientSection.entries.first())))
        assertFalse(standsBeside(Place.Spaces, Place.Board(1)) || standsBeside(Place.Tools, Place.Notes) || standsBeside(Place.Profile, Place.Inbox))
        person = web.person(Account(1, "karo@example.com", "Karo Test"))
        assertEquals(false, standsBeside(Place.BioPages, Place.OneBioPage("a")))
    }
}
