package com.violakrd.workspace

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.isDialog
import com.github.takahirom.roborazzi.captureRoboImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.data.AppGraph
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.planning.EditForm
import com.violakrd.workspace.ui.planning.ExtraForm
import com.violakrd.workspace.ui.planning.PlanForm
import com.violakrd.workspace.ui.planning.ReminderForm
import com.violakrd.workspace.ui.planning.freshReminder
import com.violakrd.workspace.ui.start.SignInModel
import com.violakrd.workspace.ui.start.StartForm
import com.violakrd.workspace.ui.start.StartStep
import com.violakrd.workspace.ui.theme.ViolaTheme
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Signing in, and the forms that put work and reminders into the calendar. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi", application = android.app.Application::class)
class FormPictures : Pictures() {
    // Nothing listens there, and none of these pictures asks.
    private val graph by lazy { AppGraph(RuntimeEnvironment.getApplication(), "http://localhost:1/".toHttpUrl()) }
    private val lists get() = props("calendar", CalendarPage.serializer())

    private fun start(name: String, step: StartStep, prepare: SignInModel.() -> Unit = {}) {
        val model = SignInModel(graph).apply { go(step); prepare() }
        picture(name) { StartForm(step, model, null) }
    }

    @Test fun signIn() = start("1-sign-in", StartStep.SignIn) { email = "rona@example.com" }
    @Test fun signUp() = start("1-sign-up", StartStep.SignUp)
    @Test fun signUpCode() = start("1-code", StartStep.SignUpCode) { email = "rona@example.com"; code = "47" }
    @Test fun forgot() = start("1-forgot", StartStep.Forgot)
    @Test fun newPassword() = start("1-new-password", StartStep.ForgotCode)
    @Test @Config(fontScale = 1.6f) fun signInLargeText() = start("1-sign-in-large-text", StartStep.SignIn)

    /** The forms lie in a window of their own above the page. */
    private fun form(name: String, account: Account = admin, content: @Composable (SignedIn) -> Unit) {
        val person = SignedIn(graph, account)
        rule.mainClock.autoAdvance = false
        rule.setContent { ViolaTheme { content(person) } }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNode(isDialog()).captureRoboImage("build/pictures/$name.png")
        val problems = rule.touchProblems()
        assertTrue("$name: ${problems.joinToString("\n")}", problems.isEmpty())
    }

    @Test fun newTask() = form("4-new-task") { PlanForm(today, lists, it) {} }
    @Test @Config(fontScale = 1.6f) fun newTaskLargeText() = form("4-new-task-large-text") { PlanForm(today, lists, it) {} }
    @Test fun editTask() = form("4-edit-task") { EditForm(lists.days.values.flatMap { day -> day.post + day.prepare }.first(), lists, it) {} }
    @Test fun extraWork() = form("4-extra-work") { ExtraForm(today, lists.clients, it) {} }
    @Test fun extraWorkOfClient() = form("4-extra-work-client", client) { ExtraForm(today, lists.clients.take(1), it) {} }
    @Test fun newReminder() = form("4-new-reminder") { ReminderForm(freshReminder(today, now), lists.clients, lists.employees, true, it) {} }
}
