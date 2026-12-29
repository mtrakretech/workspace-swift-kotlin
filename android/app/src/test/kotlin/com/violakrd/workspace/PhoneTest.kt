package com.violakrd.workspace

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.violakrd.workspace.core.DashboardPage
import com.violakrd.workspace.core.WorkspaceJson
import com.violakrd.workspace.core.WorkspaceZone
import com.violakrd.workspace.data.AppUpdate
import com.violakrd.workspace.data.Downloads
import com.violakrd.workspace.data.Leftovers
import com.violakrd.workspace.ui.share.Shared
import com.violakrd.workspace.widget.TodayWidget
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The phone's own places: shared things, saved files, updates and the home screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PhoneTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val server = MockWebServer()
    private val client = OkHttpClient()

    @Before fun start() = server.start()
    @After fun stop() = server.close()
    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    // Shared from another app

    private fun send(vararg files: String, text: String? = null) = Shared.of(
        Intent(if (files.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            if (files.size == 1) putExtra(Intent.EXTRA_STREAM, Uri.parse(files[0])) else if (files.isNotEmpty()) putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map(Uri::parse)))
            if (text != null) putExtra(Intent.EXTRA_TEXT, text)
        }, context,
    )

    @Test fun `only what the other app lends comes in`() {
        assertEquals(1, send("content://media/external/images/1")!!.files.size)
        assertEquals(2, send("content://media/external/images/1", "content://media/external/images/2", "content://media/external/images/1")!!.files.size)
        // This app's own private files, however they are written.
        val own = context.packageName
        assertNull(send("file:///data/data/$own/no_backup/session"))
        assertNull(send("content://$own.files/opened/1/a.pdf"))
        assertNull(send("content://0@$own.files/opened/1/a.pdf"))
        assertNull(Shared.of(Intent(Intent.ACTION_MAIN), context))
        assertNull(send(text = "  "))
        assertEquals("https://www.example.com/p/1", send(text = "Nice https://www.example.com/p/1")!!.words.link)
    }

    // The first start after the app before this one

    @Test fun `what the old app kept is gone after the first start, and only then`() = runBlocking {
        val old = context.getSharedPreferences("viola", 0).also { it.edit().putString("fcm_token", "old").commit() }
        assertTrue(old.contains("fcm_token"))
        val prefs = context.filesDir.parentFile!!.resolve("shared_prefs").apply { mkdirs() }
        prefs.resolve("viola.xml").writeText("<map />")
        val stories = context.noBackupFilesDir.resolve("stories")
        val his = stories.resolve("12").apply { mkdirs() }.resolve("media").apply { writeText("film") }
        val ours = stories.resolve("abc").apply { writeText("film") }
        val app = context.cacheDir.resolve("updates").apply { mkdirs() }.resolve("viola.apk").apply { writeText("app") }
        Leftovers(context).clear()
        assertTrue(!his.exists() && !app.exists() && ours.exists() && !prefs.resolve("viola.xml").exists())
        // The next start of the same version leaves a new download alone.
        app.parentFile!!.mkdirs(); app.writeText("next"); Leftovers(context).clear()
        assertTrue(app.exists())
    }

    // Files that stay

    @Test @Config(sdk = [28]) fun `a saved file lies in Downloads, Viola, and never covers another`() = runBlocking {
        val downloads = Downloads(context, client)
        answer("one"); answer("two"); answer("no", 404); answer("three")
        assertEquals("plan.pdf", downloads.keep(server.url("/a"), "plan.pdf"))
        assertEquals("plan (1).pdf", downloads.keep(server.url("/a"), "plan.pdf"))
        assertNull(downloads.keep(server.url("/a"), "gone.pdf"))
        @Suppress("DEPRECATION")
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).resolve("Viola")
        assertEquals(setOf("plan.pdf", "plan (1).pdf"), folder.list()!!.toSet())
        assertEquals("two", folder.resolve("plan (1).pdf").readText())
        // A name cannot lead out of the folder.
        downloads.keep(server.url("/a"), "../../evil.sh")
        assertEquals(3, folder.list()!!.size)
    }

    // The update

    @Test fun `an update is asked for once, comes from our site and must be this app`() = runBlocking {
        val update = AppUpdate(context, client, server.url("/"))
        val manager = shadowOf(context.packageManager)
        manager.setCanRequestPackageInstalls(false)
        update.start("/downloads/Viola.apk")
        assertEquals(AppUpdate.Step.Allow, update.step)
        assertEquals(0, server.requestCount)
        manager.setCanRequestPackageInstalls(true)
        assertTrue(update.isAllowedNow())
        // Something that is no app at all.
        answer("<!DOCTYPE html>")
        update.start("/downloads/Viola.apk")
        assertEquals(AppUpdate.Step.Failed, update.step)
        update.start("https://elsewhere.example.com/Viola.apk")
        assertEquals(AppUpdate.Step.Failed, update.step)
        assertEquals(1, server.requestCount)
    }

    // The home screen

    private val page = WorkspaceJson.decodeFromJsonElement(
        DashboardPage.serializer(), (WorkspaceJson.parseToJsonElement(java.io.File(System.getProperty("fixtures"), "dashboard.json").readText()) as JsonObject).getValue("props"),
    )
    private val noon = page.today!!.atTime(LocalTime.NOON).atZone(WorkspaceZone).toInstant()
    private fun words(view: View): List<String> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is ViewGroup -> (0 until view.childCount).flatMap { words(view.getChildAt(it)) }
        view is TextView -> listOf(view.text.toString()).filter { it.isNotEmpty() }
        else -> emptyList()
    }
    private fun widget(page: DashboardPage?, at: java.time.Instant = noon, rows: Int = 8) = words(TodayWidget.views(context, page, at, rows).apply(context, FrameLayout(context)))

    @Test fun `the widget says what is open, and nothing old`() {
        val open = page.todayTasks.first { !it.isDone }
        assertTrue(widget(page).toString(), open.clientName in widget(page))
        assertTrue(widget(page, rows = 2).toString(), widget(page, rows = 2).any { it.startsWith("+") })
        // One row holds the first line, not only a number.
        assertEquals(4, widget(page, rows = 1).size)
        assertEquals(listOf("Viola", "Open Viola to sign in."), widget(null))
        assertTrue("Open Viola to see today." in widget(page, noon.plusSeconds(4 * 86_400)))
        assertTrue("Nothing planned for today." in widget(DashboardPage(dashboardDate = page.dashboardDate)))
    }
}
