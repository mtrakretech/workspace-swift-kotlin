package com.violakrd.workspace

import org.junit.Assert.assertTrue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.calendar.CalendarHeader
import com.violakrd.workspace.ui.calendar.CalendarModel
import com.violakrd.workspace.ui.calendar.DayContent
import com.violakrd.workspace.ui.calendar.MonthContent
import com.violakrd.workspace.ui.clients.ClientFilesContent
import com.violakrd.workspace.ui.clients.ClientFoldersContent
import com.violakrd.workspace.ui.clients.ClientsContent
import com.violakrd.workspace.ui.clients.FileActions
import com.violakrd.workspace.ui.home.HomeActions
import com.violakrd.workspace.ui.home.HomeContent
import com.violakrd.workspace.ui.home.HomeState
import com.violakrd.workspace.ui.home.ReminderDetails
import com.violakrd.workspace.ui.home.TaskDetails
import com.violakrd.workspace.ui.inbox.InboxContent
import com.violakrd.workspace.ui.planning.DayRange
import com.violakrd.workspace.ui.production.ClientProductionContent
import com.violakrd.workspace.ui.production.ProductionContent
import com.violakrd.workspace.ui.production.RowCard
import com.violakrd.workspace.ui.profile.ProfileContent
import com.violakrd.workspace.ui.reports.LateWorkContent
import com.violakrd.workspace.ui.reports.ReportsContent
import com.violakrd.workspace.ui.shell.Dock
import com.violakrd.workspace.ui.shell.LocalRoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.violakrd.workspace.ui.shell.Tab
import com.violakrd.workspace.ui.shell.TopBar
import com.violakrd.workspace.ui.shell.calendarSections
import com.violakrd.workspace.ui.start.ApprovalContent
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.ViolaTheme
import com.violakrd.workspace.alerts.AlertState
import com.violakrd.workspace.ui.profile.AlertsContent
import androidx.compose.foundation.layout.height
import com.violakrd.workspace.data.AppUpdate
import com.violakrd.workspace.ui.planning.Chosen
import com.violakrd.workspace.ui.share.ShareContent
import com.violakrd.workspace.ui.share.ShareToClient
import com.violakrd.workspace.ui.share.Shared
import com.violakrd.workspace.ui.start.UpdateContent
import com.violakrd.workspace.ui.spaces.*
import com.violakrd.workspace.ui.sponsor.*
import com.violakrd.workspace.ui.tools.*
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.jsonObject
import androidx.compose.ui.graphics.asImageBitmap
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.calendar.ImportContent
import com.violakrd.workspace.ui.calendar.MonthPaper
import com.violakrd.workspace.ui.home.BusinessWaiting
import com.violakrd.workspace.ui.planning.FormBody
import com.violakrd.workspace.ui.start.Intro
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** What every test that draws screens needs: invented people and answers, and the app's own ground and bars around a screen. */
abstract class Pictures {
    protected val now = Instant.parse("2026-12-28T11:20:00Z")
    protected val today = LocalDate.parse("2026-12-28")

    protected fun text(name: String) = File(System.getProperty("fixtures"), "$name.json").readText()
    protected fun <T> read(name: String, type: KSerializer<T>): T = WorkspaceJson.decodeFromString(type, text(name))
    protected fun <T> props(name: String, type: KSerializer<T>): T =
        WorkspaceJson.decodeFromJsonElement(type, WorkspaceJson.parseToJsonElement(text(name)).jsonObject.getValue("props"))

    protected fun person(type: AccountType, vararg roles: String, name: String = "Rona Test", permissions: List<String> = emptyList(), clock: String? = "7", job: String? = "Graphic designer") =
        Account(7, "rona@example.com", name, jobTitle = job, attendanceEmployeeId = clock, roles = roles.toList(), permissions = permissions, accountType = type)

    protected val admin = person(AccountType.SuperAdmin, "super-admin")
    protected val designer = person(AccountType.Employee, "designer")
    protected val client = person(AccountType.Client, "client", name = "Cedar Cafe", permissions = listOf("workspace-reports-view"), clock = null, job = null)

    @get:Rule val rule = createComposeRule()

    protected fun picture(name: String, tab: Tab? = null, topBar: Boolean = false, menu: Boolean = false, folded: Boolean = false, section: Area = Area.Calendar, wait: Long = 1_000, content: @Composable () -> Unit) {
        // Some screens never stop moving, so the clock goes only as far as this says.
        rule.mainClock.autoAdvance = false
        rule.setContent { Whole(tab, topBar, menu, folded, section, content) }
        rule.mainClock.advanceTimeBy(wait)
        rule.onRoot().captureRoboImage("build/pictures/$name.png")
        val problems = rule.touchProblems()
        assertTrue("$name: ${problems.joinToString("\n")}", problems.isEmpty())
    }

    /** The same page after a finger has moved it up: it goes on under the header, up to the edge. */
    protected fun pictureScrolled(name: String, tab: Tab? = null, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        val head = com.violakrd.workspace.ui.shell.HeaderFold()
        rule.setContent {
            Whole(tab, false, false, false, Area.Calendar) {
                CompositionLocalProvider(com.violakrd.workspace.ui.shell.LocalHeaderFold provides head) { Box(Modifier.fillMaxSize().nestedScroll(head)) { content() } }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue("$name: at rest nothing floats", !head.isOver)
        rule.onRoot().performTouchInput { swipe(Offset(centerX, height * 0.75f), Offset(centerX, height * 0.55f), 600) }
        rule.mainClock.advanceTimeBy(1_500)
        rule.onRoot().captureRoboImage("build/pictures/$name.png")
        assertTrue("$name: the page went under its header", head.isOver)
    }

    @Composable
    private fun Whole(tab: Tab?, topBar: Boolean, menu: Boolean, folded: Boolean, section: Area, content: @Composable () -> Unit) {
        ViolaTheme {
            Box(Modifier.fillMaxSize().background(Viola.night)) {
                CompositionLocalProvider(LocalRoom provides PaddingValues(top = if (topBar) 100.dp else 28.dp, bottom = if (tab == null) 0.dp else 110.dp), content = content)
                val surface = { shape: Shape -> Modifier.background(Color(0xE6202020), shape).border(1.dp, Color(0x2EFFFFFF), shape) }
                if (topBar) TopBar(3, 1, Modifier.align(Alignment.TopCenter).padding(top = 30.dp), surface, {}, {}, {})
                if (tab != null) Dock(
                    tab, Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp), surface, section, calendarSections { true }, 2, 3, folded, menu,
                ) {}
            }
        }
    }
}
