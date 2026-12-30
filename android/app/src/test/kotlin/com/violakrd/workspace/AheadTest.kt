package com.violakrd.workspace

import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What comes to the phone while the app is closed, and what never does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class AheadTest {
    private val web = AiServer()
    private lateinit var person: SignedIn
    private val graph get() = person.graph
    private val rona = Account(7, "rona@example.com", "Rona Test", accountType = AccountType.SuperAdmin)

    @Before fun start() {
        person = web.person(rona)
        graph.cookies.adopt("session=invented", System.currentTimeMillis() + 60_000)
        runBlocking { graph.pages.write("account", Account.serializer(), rona) }
    }
    @After fun stop() { person.scope.cancel(); graph.pages.clear(); graph.cookies.clear(); web.server.close() }

    @Test fun `only reads, and leaves out what changes by being read and what is private`() {
        assertFalse("nothing answers, so it is tried again", runBlocking { graph.ahead.load() })
        val calls = web.asked.map { it.first }
        assertTrue(calls.toString(), calls.isNotEmpty() && calls.all { it.startsWith("GET ") })
        assertTrue(calls.toString(), calls.none { Regex("clients/\\d|notes|passwords|chat|sponsor|attendance|support").containsMatchIn(it) })
    }

    @Test fun `a new version is told once while the app is closed`() {
        val manager = org.robolectric.RuntimeEnvironment.getApplication().getSystemService(android.app.NotificationManager::class.java)
        org.robolectric.Shadows.shadowOf(manager).setNotificationsEnabled(true)
        fun words() = manager.activeNotifications.map { it.notification.extras.getCharSequence("android.title").toString() }
        web.answer("GET /app-versions.json", """{"android":{"oldest":123,"file":"/downloads/a.apk"}}""")
        runBlocking { graph.ahead.lookForUpdate(123, "com.violakrd.workspace") }
        assertTrue("this one is new enough", words().isEmpty())
        runBlocking { graph.ahead.lookForUpdate(122, "com.violakrd.workspace") }
        assertEquals(listOf("Update Viola"), words())
        assertEquals("/downloads/a.apk", graph.settings.version.updateFor(122))
        manager.cancelAll()
        runBlocking { graph.ahead.lookForUpdate(122, "com.violakrd.workspace") }
        assertTrue("told once", words().isEmpty())
        web.answer("GET /app-versions.json", """{"android":{"oldest":124,"file":"/downloads/b.apk"}}""")
        runBlocking { graph.ahead.lookForUpdate(122, "com.violakrd.workspace") }
        assertEquals("and again for the next one", listOf("Update Viola"), words())
    }

    @Test fun `asks nothing while the app is on the screen or nobody is signed in`() {
        graph.ahead.isWatched = true
        assertTrue(runBlocking { graph.ahead.load() })
        graph.ahead.isWatched = false
        graph.cookies.clear()
        assertTrue(runBlocking { graph.ahead.load() })
        assertTrue(web.asked.isEmpty())
    }

    @Test fun `an answer from before the sign-out is not written`() {
        val before = graph.pages.turn
        graph.pages.clear()
        runBlocking { graph.pages.write("inbox", Inbox.serializer(), Inbox(), before) }
        assertNull(graph.pages.read("inbox", Inbox.serializer()))
        runBlocking { graph.pages.write("inbox", Inbox.serializer(), Inbox()) }
        assertNotNull(graph.pages.read("inbox", Inbox.serializer()))
    }

    @Test fun `months do not fill the phone, and a draft is never thrown away for them`() = runBlocking {
        graph.pages.write("social-draft", Inbox.serializer(), Inbox())
        for (one in 1..70) graph.pages.write("space-$one", Inbox.serializer(), Inbox())
        assertEquals(60, (1..70).count { graph.pages.read("space-$it", Inbox.serializer()) != null })
        assertNotNull(graph.pages.read("social-draft", Inbox.serializer()))
    }

    @Test fun `the copy is shown until the server answers, and still when it does not`() {
        runBlocking { graph.pages.write("test", Inbox.serializer(), Inbox(unreadCount = 3)) }
        var answer: Inbox? = null
        val remote = Remote(person, Remote.Saved(graph.pages, "test", Inbox.serializer())) { answer ?: throw WorkspaceError.Offline() }
        assertEquals(3, remote.value?.unreadCount)
        runBlocking { remote.refreshNow() }
        assertEquals(3, remote.value?.unreadCount)
        assertFalse(remote.isFresh)
        answer = Inbox(unreadCount = 5)
        runBlocking { remote.refreshNow() }
        assertEquals(5, remote.value?.unreadCount)
        assertTrue(remote.isFresh)
    }

    @Test fun `a page the server refuses is deleted from the phone, in the app and in the background`() {
        runBlocking { graph.pages.write("test", Inbox.serializer(), Inbox(unreadCount = 3)) }
        val remote = Remote(person, Remote.Saved(graph.pages, "test", Inbox.serializer())) { throw WorkspaceError.NotAllowed("No") }
        runBlocking { remote.refreshNow() }
        assertNull(remote.value)
        assertNull(graph.pages.read("test", Inbox.serializer()))

        runBlocking { graph.pages.write("home", DashboardPage.serializer(), DashboardPage()) }
        web.answer("GET /clients-calendar/dashboard", """{"message":"No"}""", 403)
        runBlocking { graph.ahead.load() }
        assertNull(graph.pages.read("home", DashboardPage.serializer()))
    }

    @Test fun `what the server said about old apps is remembered, and taken back`() {
        graph.settings.version = PlatformVersion(130, "app.apk")
        assertEquals("app.apk", graph.settings.version.updateFor(121))
        graph.settings.version = PlatformVersion(0, null)
        assertNull(graph.settings.version.updateFor(121))
    }
}
