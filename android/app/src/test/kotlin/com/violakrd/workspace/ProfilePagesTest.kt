package com.violakrd.workspace

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.profile.*
import com.violakrd.workspace.ui.theme.ViolaTheme
import java.io.File
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive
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

/** The pages under the profile, against a server of invented answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-xhdpi", application = android.app.Application::class)
class ProfilePagesTest {
    @get:Rule val rule = createComposeRule()
    private val web = AiServer()
    private lateinit var person: SignedIn
    private var left = 0
    private val at = "/clients-calendar/workspace"
    private val me = """{"id":7,"name":"Rona Test","email":"rona@example.com","username":"rona","accountType":"employee"}"""

    @Before fun start() {
        person = web.person(Account(7, "rona@example.com", "Rona Test", username = "rona"))
        web.answer("GET $at/csrf", """{"token":"t"}""")
        web.answer("GET $at/boot", """{"session":{"status":200,"body":{"user":$me}}}""")
    }
    @After fun stop() { person.scope.cancel(); web.server.close() }

    private fun show(content: @Composable () -> Unit) = rule.setContent { ViolaTheme(content = content) }
    private fun wait(what: () -> Boolean) = rule.waitUntil(10_000) { rule.waitForIdle(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); what() }
    private fun sees(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test fun `personal information is checked, saved and left`() {
        web.answer("GET $at/profile/username-availability", """{"available":false}""")
        web.answer("GET $at/profile/username-availability?username=rona.new", """{"available":true}""")
        web.answer("POST $at/profile", """{"ok":true}""")
        show { PersonalScreen(person) { left++ } }
        rule.onNodeWithText("rona").performTextReplacement("karo")
        wait { sees(UsernameState.Taken.words) }
        rule.onNodeWithText("Update Information").performClick()
        rule.waitForIdle()
        assertTrue(web.sent("POST $at/profile").isEmpty())
        rule.onNodeWithText("karo").performTextReplacement("Rona.New")
        wait { sees(UsernameState.Free.words) }
        rule.onNodeWithText("Update Information").performClick()
        wait { left == 1 }
        val sent = web.sent("POST $at/profile").single()
        assertEquals("rona.new", sent.getValue("username").jsonPrimitive.content)
        assertEquals("rona@example.com", sent.getValue("email").jsonPrimitive.content)
        assertFalse("email_code" in sent)
    }

    @Test fun `a new email needs the code from the old one`() {
        web.answer("POST $at/profile/email-code", """{"ok":true}""")
        web.answer("POST $at/profile", """{"message":"Invalid","errors":{"email_code":["Invalid or expired verification code."]}}""", 422)
        show { SecurityScreen(person) {} }
        rule.onNodeWithText("Account Email").performClick()
        val fields = { rule.onAllNodes(hasSetTextAction()) }
        fields()[0].performTextInput("other@example.com")
        fields()[1].performTextInput("New@example.com")
        rule.onNodeWithText("Send Verification Code").performClick()
        wait { sees("Current email does not match your account.") }
        assertTrue(web.sent("POST $at/profile/email-code").isEmpty())
        fields()[0].performTextReplacement("rona@example.com")
        rule.onNodeWithText("Send Verification Code").performClick()
        wait { sees("Confirm Email Change") }
        fields()[2].performTextInput("12ab3456")
        rule.onNodeWithText("Confirm Email Change").performClick()
        wait { sees("Invalid or expired verification code.") }
        val sent = web.sent("POST $at/profile").single()
        assertEquals("new@example.com" to "123456", sent.getValue("email").jsonPrimitive.content to sent.getValue("email_code").jsonPrimitive.content)
        // Another address makes the code worthless.
        fields()[1].performTextReplacement("third@example.com")
        wait { sees("Send Verification Code") }
    }

    @Test fun `a wrong password stays on the page, a right one closes it`() {
        web.answer("POST $at/password", """{"message":"x","errors":{"current_password":["Your current password is not correct."]}}""", 422)
        show { SecurityScreen(person) {} }
        rule.onNodeWithText("Account Password").performClick()
        listOf("old-one", "fresh-password", "fresh-password").forEachIndexed { place, text -> rule.onAllNodes(hasSetTextAction())[place].performTextInput(text) }
        rule.onNodeWithText("Strong").assertExists()
        rule.onNodeWithText("Change Password").performClick()
        wait { sees("Your current password is not correct.") }
        web.answer("POST $at/password", """{"ok":true}""")
        rule.onNodeWithText("Change Password").performClick()
        wait { !sees("Change Password") }
        assertEquals("fresh-password", web.sent("POST $at/password").last().getValue("password_confirmation").jsonPrimitive.content)
    }

    @Test fun `a reminder is marked done after a second yes`() {
        web.answer("GET $at/reminders", File(System.getProperty("fixtures"), "reminder-history.json").readText())
        web.answer("POST $at/reminders/41/done", """{"ok":true}""")
        show { PastRemindersScreen(person) {} }
        wait { sees("وێنەی مینیوی نوێ بنێرە") }
        // The filter comes first, then the button of the one reminder that waits.
        rule.onAllNodesWithText("Done").filter(hasClickAction())[1].performClick()
        rule.onNodeWithText("Is it finished?").assertExists()
        assertTrue(web.sent("POST $at/reminders/41/done").isEmpty())
        rule.onNodeWithText("Yes, done").performClick()
        wait { web.sent("POST $at/reminders/41/done").size == 1 }
    }

    @Test fun `the app tells the server that somebody is there, and that they left`() {
        web.answer("POST $at/activity/heartbeat", """{"ok":true}""")
        val using = person.scope.launch { person.follow() }
        fun beats() = web.sent("POST $at/activity/heartbeat").map { it.getValue("active").jsonPrimitive.content }
        until("the first beat") { beats() == listOf("true") }
        using.cancel()
        until("the last beat") { beats() == listOf("true", "false") }
        assertEquals(1, web.sent("POST $at/activity/heartbeat").map { it["source"] }.distinct().size)
    }
}
