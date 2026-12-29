package com.violakrd.workspace

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.shell.Shell
import com.violakrd.workspace.ui.theme.ViolaTheme
import java.io.File
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One person of each kind walks through the whole real app: what they see, what opens, and what the phone then asks the server. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h2600dp-hdpi", application = android.app.Application::class)
class RolesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val web = AiServer()
    private lateinit var person: SignedIn
    private fun fixture(name: String) = File(System.getProperty("fixtures"), "$name.json").readText()

    @After fun stop() { person.scope.cancel(); web.server.close() }
    private fun pass() { rule.mainClock.advanceTimeBy(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
    private fun wait(what: String, isTrue: () -> Boolean) = try { rule.waitUntil(10_000) { pass(); isTrue() } } catch (_: ComposeTimeoutException) { throw AssertionError("Waited too long: $what") }
    private fun sees(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun isOpen() = rule.onAllNodes(hasContentDescription("Back") or hasContentDescription("Close")).fetchSemanticsNodes().isNotEmpty()

    /** Opens each card of one tab and goes back. Returns the tools or rows that were there, in no order. */
    private fun walk(tab: String, home: String, cards: List<String>): Set<String> {
        rule.onAllNodesWithContentDescription(tab, substring = true).onFirst().performClick()
        wait(tab) { sees(home) }
        rule.mainClock.advanceTimeBy(1_500)
        rule.onRoot().captureRoboImage("build/pictures/h20-$role-${tab.lowercase()}.png")
        val there = cards.filter(::sees)
        for (card in there) {
            rule.onAllNodesWithText(card).onFirst().performSemanticsAction(SemanticsActions.OnClick)
            wait("$role opens $card") { isOpen() }
            repeat(8) { pass(); Thread.sleep(10) }
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            wait("$role comes back from $card") { sees(home) && !isOpen() }
        }
        return there.toSet()
    }

    private lateinit var role: String
    private fun open(name: String, type: AccountType, roles: List<String>, permissions: List<String> = emptyList()) {
        role = name
        rule.mainClock.autoAdvance = false
        person = web.person(Account(7, "rona@example.com", "Rona Test", roles = roles, permissions = permissions, accountType = type))
        rule.setContent { ViolaTheme { Shell(person) } }
        wait("the dock") { rule.onAllNodesWithContentDescription("Tools").fetchSemanticsNodes().isNotEmpty() }
    }
    private val tools = Tool.entries.filter { it.area != null }.map { it.title }
    private val rows = listOf("Personal Information", "Reminders", "Stories archive", "Security", "Notifications", "Activity log", "Screen Time", "Announcements", "Users", "Roles", "Stories", "Telegram", "Storage", "Email & access", "SEO Viola", "Workspace branding", "Appearance & content", "Calendar settings")

    // Written from the website's rules and not from the app's own, so that a mistake in one shows.
    private val toolsOfAll = setOf("Notes", "Logo Branding Brief", "Social Media Brief", "Viola Services", "Viola Packages", "Support", "Feedback")
    private val rowsOfAll = setOf("Personal Information", "Reminders", "Security", "Notifications", "Activity log", "Screen Time", "Storage")

    /** Addresses that only an administrator's phone may call. The server refuses them too. */
    private val adminOnly = listOf(
        "users", "roles", "settings/telegram", "workspace/approval-requests", "workspace/mail-settings", "workspace/seo", "workspace/fonts",
        "workspace/stories/settings", "workspace/storage", "workspace/appearance", "workspace/meta-ads/settings",
    ).map { "/clients-calendar/$it" } + "/branding-presentation/api.php"
    private val team = listOf("spaces", "production-team", "workspace/inspiration", "workspace/passwords", "workspace/attendance").map { "/clients-calendar/$it" } + "/bio-link/api/admin"

    private fun check(tools: Set<String>, rows: Set<String>, never: List<String> = adminOnly) {
        assertEquals("$role: tools", tools, walk("Tools", "Viola Services", this.tools))
        assertEquals("$role: profile", rows, walk("Profile", "Account preferences", this.rows))
        // Links to everything, as an alert or a message could bring them.
        for (link in listOf("users", "roles", "settings", "settings/telegram", "reports/late-work", "spaces", "production-team", "clients", "reports", "activity-logs", "social-brief/admin")) {
            person.graph.links.open("/clients-calendar/$link"); wait("$role follows $link") { person.graph.links.waiting.value == null }; repeat(5) { pass(); Thread.sleep(10) }
        }
        for (tool in listOf("password-manager", "inspiration", "attendance-requests", "feedback")) {
            person.graph.links.open("/?tool=$tool"); wait("$role follows $tool") { person.graph.links.waiting.value == null }; repeat(5) { pass(); Thread.sleep(10) }
        }
        val asked = web.asked.map { it.first.substringAfter(' ') }.toSet()
        assertEquals("$role: asked for what is not theirs", emptyList<String>(), asked.filter { path -> never.any { path == it || path.startsWith("$it/") } })
        // Walking around changes nothing on the server. The visit itself is counted, as on the website.
        assertEquals("$role: writes", emptySet<String>(), web.asked.map { it.first }.filterNot { it.startsWith("GET ") }.toSet())
    }

    @Test fun administrator() {
        open("admin", AccountType.SuperAdmin, listOf("super-admin"))
        check(tools.toSet(), rows.toSet(), never = emptyList())
    }

    @Test fun client() {
        open("client", AccountType.Client, listOf("client"), listOf("workspace-reports-view", "workspace-assets-download"))
        check(toolsOfAll + setOf("Client Assets", "Monthly Report", "Live Sponsor"), rowsOfAll, adminOnly + team)
    }

    @Test fun `viola staff`() {
        open("staff", AccountType.Employee, listOf("viola-staff"))
        check(toolsOfAll + setOf("Work Timer", "Inspiration", "Password Manager", "Client Assets", "Monthly Report", "Live Sponsor"), rowsOfAll + "Stories archive", adminOnly + "/clients-calendar/workspace/attendance/team-today")
    }

    @Test fun manager() {
        open("manager", AccountType.Employee, listOf("manager"), listOf("view-production-team", "workspace-spaces", "workspace-reports-view", "workspace-assets-download", "workspace-inspiration"))
        check(toolsOfAll + setOf("Work Timer", "Client Assets", "Monthly Report", "Live Sponsor", "Create Bio Link"), rowsOfAll + "Stories archive", adminOnly + "/clients-calendar/workspace/passwords")
    }

    @Test fun `content writer`() {
        open("writer", AccountType.Employee, listOf("content-writer"), listOf("view-production-team", "workspace-spaces", "edit-settings"))
        check(toolsOfAll, rowsOfAll + setOf("Stories archive", "Calendar settings"), adminOnly + team.filterNot { it.endsWith("spaces") || it.endsWith("production-team") })
    }

    @Test fun designer() {
        open("designer", AccountType.Employee, listOf("designer"), listOf("view-production-team", "workspace-spaces"))
        check(toolsOfAll, rowsOfAll + "Stories archive", adminOnly + team.filterNot { it.endsWith("production-team") })
    }

    @Test fun production() {
        open("production", AccountType.Production, listOf("production-team"))
        check(toolsOfAll, rowsOfAll + "Stories archive", adminOnly + team.filterNot { it.endsWith("production-team") })
    }
}
