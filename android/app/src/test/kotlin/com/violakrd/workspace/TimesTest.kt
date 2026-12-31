package com.violakrd.workspace

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.brand.HoursRows
import com.violakrd.workspace.ui.profile.PastRemindersContent
import com.violakrd.workspace.ui.profile.PastView
import com.violakrd.workspace.ui.stories.whenPosted
import com.violakrd.workspace.ui.theme.ViolaTheme
import com.violakrd.workspace.ui.time.CorrectionFields
import java.io.File
import java.time.LocalDate
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Every time that is read stands with AM or PM. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h5000dp-xhdpi", application = android.app.Application::class)
class TimesTest {
    @get:Rule val rule = createComposeRule()
    private fun text(name: String) = File(System.getProperty("fixtures"), "$name.json").readText()
    private fun <T> read(name: String, type: KSerializer<T>): T = WorkspaceJson.decodeFromString(type, text(name))
    private val bare = Regex("""(?<![\d:])([01]?\d|2[0-3]):[0-5]\d(:[0-5]\d)?(?![\d:]|[ \u00A0][AP]M)""")
    private val good = Regex("""\b(1[0-2]|[1-9]):[0-5]\d(:[0-5]\d)?[ \u00A0][AP]M""")

    private fun words(): List<String> = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .fetchSemanticsNodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
    private fun check(content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { ViolaTheme(content = content) }
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(emptyList<String>(), words().filter { bare.containsMatchIn(it) })
        assertTrue(words().toString(), words().any { good.containsMatchIn(it) })
    }

    @Test fun `the activity log`() {
        val log = WorkspaceJson.decodeFromJsonElement(ActivityPage.serializer(), WorkspaceJson.parseToJsonElement(text("activity-log")).jsonObject.getValue("props"))
        check { ActivityContent(ActivityState(log.logs.items, true, people = log.users, categories = log.categories), ActivityActions()) }
    }

    @Test fun `announcements that were sent`() = check {
        androidx.compose.foundation.layout.Column { SentList(read("announcements", AnnouncementList.serializer()).items, 22, read("announcement", AnnouncementDetails.serializer()), true, false, {}) {} }
    }

    @Test fun `past reminders`() = check { PastRemindersContent(read("reminder-history", ReminderHistory.serializer()), emptyList(), 7, null, null, PastView(), null, {}, {}, {}, {}) {} }.also {
        // The hour and its AM stay on one line.
        assertTrue(words().none { Regex("""\d [AP]M""").containsMatchIn(it) })
    }

    @Test fun `a story of the archive`() {
        assertEquals("28 Dec 2026, 6:05 PM", whenPosted(Story(1, createdRaw = "2026-12-28T15:05:00Z")))
        assertEquals("28 Dec 2026, 12:05 AM", whenPosted(Story(1, createdRaw = "2026-12-27T21:05:00Z")))
    }

    @Test fun `opening hours of a page, which still keeps them as before`() {
        var page = BioPage(text("bio-page").let { WorkspaceJson.parseToJsonElement(it).jsonObject }).opening(List(7) { OpenTime("09:00", "23:00") })
        check { androidx.compose.foundation.layout.Column { HoursRows(page) { page = it(page) } } }
        rule.mainClock.autoAdvance = true
        rule.onAllNodesWithText("9:00 AM")[0].performClick()
        rule.onNodeWithText("6:30 PM").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue("${page.hours}", page.hours!!.any { it == OpenTime("18:30", "23:00") })
    }

    @Test fun `a time that is written for a correction is read back beside its name`() {
        rule.setContent { ViolaTheme { androidx.compose.foundation.layout.Column { CorrectionFields(read("attendance-manage", ManagedDay.serializer()), CorrectionDraft("8", start = LocalDate.of(2026, 12, 28), checkIn = "10:00", checkOut = "18:30:05")) {} } } }
        assertTrue(words().toString(), words().containsAll(listOf("Arrival · 10:00 AM", "Departure · 6:30:05 PM")))
    }
}
