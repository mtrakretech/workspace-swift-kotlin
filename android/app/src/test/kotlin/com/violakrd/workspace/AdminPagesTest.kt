package com.violakrd.workspace

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.theme.ViolaTheme
import java.io.File
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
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

/** The pages for administrators, against a server of invented answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h3200dp-xhdpi", application = android.app.Application::class)
class AdminPagesTest {
    @get:Rule val rule = createComposeRule()
    private val web = AiServer()
    private lateinit var person: SignedIn
    private var left = 0
    private val site = "/clients-calendar"
    private val at = "$site/workspace"

    @Before fun start() {
        person = web.person(Account(1, "karo@example.com", "Karo Test", accountType = AccountType.SuperAdmin))
        web.answer("GET $at/csrf", """{"token":"t"}""")
    }
    @After fun stop() { person.scope.cancel(); web.server.close() }

    private fun fixture(name: String) = File(System.getProperty("fixtures"), "$name.json").readText()
    /** A page of the website: its data stands in the HTML. Without a version the app reads it like this every time. */
    private fun page(path: String, data: String) { web.answers["GET $site/$path"] = mockwebserver3.MockResponse.Builder().addHeader("Content-Type", "text/html").body("""<div id="app" data-page="${data.replace("\"version\": \"v1\",", "").replace("&", "&amp;").replace("\"", "&quot;")}"></div>""").build() }
    private fun show(content: @Composable () -> Unit) = rule.setContent { ViolaTheme(content = content) }
    private fun wait(what: () -> Boolean) = rule.waitUntil(10_000) { rule.waitForIdle(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); what() }
    private fun sees(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun tap(text: String) = rule.onAllNodesWithText(text).onLast().performClick()

    @Test fun `somebody who waits is approved with a role`() {
        page("users", fixture("users"))
        web.answer("GET $at/attendance/employees", """{"employees":[{"employee_id":"101","name":"Karo"},{"employee_id":"103","name":"New"}]}""")
        web.answer("GET $at/meta-ads/users/12", """{"pages":[],"selected":[]}""")
        web.answer("PUT $site/users/12", "{}")
        show { UsersScreen(person, {}) { left++ } }
        wait { sees("New Person") }
        tap("Review")
        wait { sees("Verify the employee before linking. Unlink their previous account first if needed.") }
        tap("Designer")
        tap("Account access")
        tap("Update")
        wait { web.sent("PUT $site/users/12").isNotEmpty() }
        val sent = web.sent("PUT $site/users/12").single()
        assertEquals("[3]" to "true", sent["roles"].toString() to sent["is_active"].toString())
        assertFalse("telegram_usernames" in sent)
    }

    @Test fun `an account that the server kept is not shown as deleted`() {
        page("users", fixture("users"))
        web.answer("GET $at/attendance/employees", """{"employees":[]}""")
        web.answer("GET $at/meta-ads/users/8", """{"pages":[],"selected":[]}""")
        web.answer("DELETE $site/users/8", "{}")
        show { UsersScreen(person, {}) {} }
        wait { sees("شیلان نموونە") }
        tap("شیلان نموونە")
        wait { sees("Delete account") }
        tap("Delete account")
        wait { sees("Delete شیلان نموونە?") }
        assertTrue(web.sent("DELETE $site/users/8").isEmpty())
        tap("Delete")
        wait { web.sent("DELETE $site/users/8").isNotEmpty() }
        wait { !sees("Delete شیلان نموونە?") }
        assertTrue(sees("شیلان نموونە"))
    }

    @Test fun `a role is written with its permissions`() {
        page("roles", fixture("roles"))
        web.answer("POST $site/roles", "{}")
        show { RolesScreen(person) {} }
        wait { sees("Photographer") }
        assertFalse(sees("Employee"))
        rule.onNodeWithContentDescription("New role").performClick()
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("Video Editor")
        tap("Create tasks")
        tap("Create")
        wait { web.sent("POST $site/roles").isNotEmpty() }
        assertEquals("""{"name":"Video Editor","slug":"video-editor","description":null,"permissions":[2]}""", web.sent("POST $site/roles").single().toString())
    }

    @Test fun `the log opens an event and loads what is older`() {
        page("activity-logs", fixture("activity-log"))
        val logs = WorkspaceJson.parseToJsonElement(fixture("activity-log")).jsonObject.getValue("props").jsonObject.getValue("logs")
        web.answer("GET $site/activity-logs/feed", """{"logs":$logs}""")
        web.answer("GET $site/activity-logs/feed?before_id=86", """{"logs":{"items":[{"id":85,"user_name":"Karo Test","description":"An older event","created_at":"2026-12-28T09:00:00Z"}],"hasMore":false}}""")
        rule.mainClock.autoAdvance = false
        show { ActivityScreen(person) {} }
        fun until(what: () -> Boolean) = rule.waitUntil(10_000) { rule.mainClock.advanceTimeBy(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); what() }
        until { sees("Added User · New Person") }
        tap("Rona Test updated Winter menu for Cafe Sample")
        until { sees("Event details #90") }
        assertTrue(sees("Posting status") && sees("pending") && sees("posted") && sees("menu.png"))
        tap("Load older activity")
        until { sees("An older event") }
        until { !sees("Load older activity") }
        assertTrue(sees("Added User · New Person"))
    }

    @Test fun `only what was changed in the calendar settings is sent, and leaving asks`() {
        page("settings", fixture("calendar-settings"))
        web.answer("PUT $site/settings", "{}")
        show { CalendarSettingsScreen(person, null) { left++ } }
        wait { sees("Our plan") }
        rule.onNodeWithText("Our plan").performTextReplacement("Our work")
        rule.onNodeWithContentDescription("Back").performClick()
        wait { sees("Leave without saving?") }
        tap("Stay")
        assertEquals(0, left)
        tap("Save settings")
        wait { web.sent("PUT $site/settings").isNotEmpty() }
        assertEquals("""{"calendar_title":"Our work"}""", web.sent("PUT $site/settings").single().toString())
    }

    @Test fun `an announcement that got no answer is sent again with the same number`() {
        web.answer("POST $at/notifications/send", """{"message":"Try again"}""", 500)
        show { AnnouncementsScreen(person) {} }
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("Hello")
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("To all")
        fun send() { tap("Send announcement"); wait { sees("Send to all workspace users?") }; tap("Send") }
        send()
        wait { web.sent("POST $at/notifications/send").size == 1 }
        wait { rule.onAllNodesWithText("Send announcement").fetchSemanticsNodes().isNotEmpty() }
        web.answer("POST $at/notifications/send", """{"id":5,"recipientCount":24,"queuedDevices":10}""")
        send()
        wait { sees("Posted to 24 workspace inboxes. Device alerts queued: 10.") }
        val sent = web.sent("POST $at/notifications/send")
        assertEquals(2, sent.size)
        assertEquals(sent[0]["requestId"], sent[1]["requestId"])
    }

    @Test fun `telegram shows the server's refusal and finds chats`() {
        page("settings/telegram", fixture("telegram"))
        web.answer("POST $site/settings/telegram/discover", "{}")
        show { TelegramScreen(person) {} }
        wait { sees("Connected bot: @sample_bot") }
        tap("Groups & destinations")
        wait { sees("Discover chats") }
        val found = fixture("telegram").replace("\"discoveredChats\": []", """"discoveredChats": [{"chat_id":-100555,"name":"New group","type":"group"}]""")
        page("settings/telegram", found)
        tap("Discover chats")
        wait { sees("Use chat") }
        tap("Use chat")
        wait { sees("-100555") }
        web.answer("POST $site/settings/telegram/destinations", """{"message":"x","errors":{"chat_id":["This chat is already saved."]}}""", 422)
        tap("Save")
        wait { sees("This chat is already saved.") }
        assertEquals("New group", web.sent("POST $site/settings/telegram/destinations").single().getValue("name").jsonPrimitive.content)
    }

    @Test fun `marks go around the chosen words`() {
        val text = TextFieldValue("Hello team", TextRange(6, 10))
        assertEquals("Hello *team*" to TextRange(7, 11), text.wrapped("*", "*", "bold").let { it.text to it.selection })
        assertEquals("Hello team{{client}}", TextFieldValue("Hello team", TextRange(10)).wrapped("{{client}}").text)
        val full = TextFieldValue("a".repeat(3000), TextRange(0))
        assertEquals(full, full.wrapped("*", "*", "bold"))
        assertEquals("Edited\nA | B", telegramWords("<b>Edited</b>\n<pre>A | B</pre>").text.trim())
    }

    @Test fun `mail keeps its password when none is written`() {
        web.answer("GET $at/mail-settings", fixture("mail-settings"))
        web.answer("POST $at/mail-settings", """{"ok":true}""")
        show { MailScreen(person) {} }
        wait { sees("smtp.example.com") }
        rule.onNodeWithText("smtp.example.com").performTextReplacement("mail.example.com")
        tap("Save email settings")
        wait { web.sent("POST $at/mail-settings").isNotEmpty() }
        val sent = web.sent("POST $at/mail-settings").single()
        assertEquals("" to "mail.example.com", sent.getValue("password").jsonPrimitive.content to sent.getValue("host").jsonPrimitive.content)
        assertEquals(2, sent.getValue("templates").jsonArray.size)
    }

    @Test fun `a section of the site is saved with everything that was in it`() {
        web.answer("GET $at/appearance", fixture("appearance"))
        web.answer("POST $at/appearance", fixture("appearance"))
        show { AppearanceScreen(person) {} }
        wait { sees("Workspace · Workspace & account") }
        tap("Location")
        wait { sees("Calendar · Planning & operations") }
        tap("Calendar · Planning & operations")
        wait { sees("New task") }
        rule.onAllNodesWithText("Our plan").filterToOne(hasSetTextAction()).performTextReplacement("The plan")
        tap("Save section")
        wait { web.sent("POST $at/appearance").isNotEmpty() }
        val sent = web.sent("POST $at/appearance").single()
        assertEquals("calendar", sent.getValue("section").jsonPrimitive.content)
        val values = sent.getValue("values").jsonObject
        assertEquals("The plan" to """{"copy-0123456789ab":"New task"}""", values.getValue("title").jsonPrimitive.content to values["copy"].toString())
    }
}
