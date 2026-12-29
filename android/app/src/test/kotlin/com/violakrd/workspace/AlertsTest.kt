package com.violakrd.workspace

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import com.violakrd.workspace.alerts.AlertShade
import com.violakrd.workspace.alerts.AlertState
import com.violakrd.workspace.alerts.PhoneAlerts
import com.violakrd.workspace.alerts.PushTokens
import com.violakrd.workspace.core.CookieVault
import com.violakrd.workspace.core.PushMessage
import com.violakrd.workspace.core.SessionCookies
import com.violakrd.workspace.core.Workspace
import com.violakrd.workspace.core.WorkspaceHttp
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Alerts from the server's side: who gets them on this phone, and what appears. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class AlertsTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    /** The addresses the server knows. */
    private val known = CopyOnWriteArrayList<String>()
    private var belongsToAnother: String? = null
    private var sound = ByteArray(0)

    private val tokens = object : PushTokens {
        var number = 1
        override suspend fun current() = "token$number"
        override suspend fun forget() { number++ }
    }

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.target.substringAfterLast('/')
                val address = request.body?.utf8()?.substringAfter("violakrd.app/", "")?.substringBefore('"').orEmpty()
                asked += "$path $address".trim()
                val (code, body) = when (path) {
                    "csrf", "session", "csrf-token" -> 200 to """{"token":"t"}"""
                    "status" -> 200 to """{"subscribed":${address in known}}"""
                    "subscribe" -> if (address == belongsToAnother) 409 to """{"message":"Subscription keys do not match this device."}""" else { known += address; 200 to """{"ok":true}""" }
                    "unsubscribe" -> { known -= address; 200 to """{"ok":true}""" }
                    "test" -> 202 to """{"ok":true}"""
                    "4.wav" -> return MockResponse.Builder().code(200).body(Buffer().write(sound)).build()
                    else -> 200 to """{"token":"t"}"""
                }
                return MockResponse.Builder().code(code).body(body).addHeader("Content-Type", "application/json").build()
            }
        }
        server.start()
    }
    @After fun stop() = server.close()

    private val shade = AlertShade(context)
    private fun alerts(): PhoneAlerts {
        val vault = object : CookieVault { override fun read() = emptyList<String>(); override fun write(cookies: List<String>) = Unit }
        val site = server.url("/")
        return PhoneAlerts(context, Workspace(WorkspaceHttp(site, SessionCookies(site, vault), "ViolaTest/1")), shade, tokens)
    }
    private val shown: List<Notification> get() = manager.activeNotifications.map { it.notification }
    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun alert(vararg fields: Pair<String, String>) = PushMessage.of(mapOf("title" to "New task", "body" to "Test Cafe") + fields)

    @Test fun `a phone registers a new address once and is left alone after that`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        assertEquals(AlertState.On, alerts.state)
        assertEquals(listOf("token2"), known)
        asked.clear()
        alerts().look(7)
        assertEquals(listOf("status token2"), asked.filter { "token2" in it })
    }

    @Test fun `a new address reaches the server while nobody looks`() = runBlocking {
        alerts().look(7)
        tokens.number = 9
        // The app was closed: the service starts with nothing in memory.
        alerts().renewed()
        assertTrue("token9" in known)
    }

    @Test fun `after a sign-out nothing is shown and the address goes to the server`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        alerts.received(alert(), 0)
        assertEquals(1, shown.size)
        assertEquals("https://fcm.violakrd.app/token2", alerts.leave())
        assertTrue(shown.isEmpty())
        alerts().received(alert(), 0)
        alerts().renewed()
        assertTrue(shown.isEmpty())
        assertNull(alerts().leave())
        // The next person gets their own.
        alerts.look(8)
        assertEquals(2, asked.count { it == "subscribe token2" })
    }

    @Test fun `turned off stays off, for this person only`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        assertTrue(alerts.turnOff(7))
        assertTrue(known.isEmpty())
        alerts().run { look(7); assertEquals(AlertState.Off, state); renewed() }
        assertTrue(known.isEmpty())
        alerts().run { look(8); assertEquals(AlertState.On, state) }
        alerts().run { turnOn(7); look(7); assertEquals(AlertState.On, state); assertTrue(test()) }
    }

    @Test fun `an address of somebody else is given up for a new one`() = runBlocking {
        belongsToAnother = "token2"
        alerts().run { look(7); assertEquals(AlertState.On, state) }
        assertEquals(listOf("token3"), known)
    }

    @Test fun `without the phone's permission nothing is asked of the server`() = runBlocking {
        shadowOf(manager).setNotificationsEnabled(false)
        val alerts = alerts()
        alerts.look(7)
        assertEquals(AlertState.Blocked, alerts.state)
        assertTrue(asked.isEmpty())
        val now = 5L * 24 * 60 * 60_000
        assertTrue(alerts.offers(now))
        alerts.offered(now)
        assertFalse(alerts.offers(now + 60_000))
        assertTrue(alerts.offers(now + 25L * 60 * 60_000))
    }

    @Test fun `an alert opens its place, and the same one is not there twice`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        alerts.received(alert("id" to "41", "url" to "/clients-calendar/reports"), 0)
        alerts.received(alert("id" to "41", "url" to "/clients-calendar/reports", "body" to "Changed"), 0)
        alerts.received(alert("id" to "42", "silent" to "1"), 0)
        alerts.received(PushMessage.of(mapOf("kind" to "calls", "title" to "Ringing")), 0)
        assertEquals(2, shown.size)
        assertEquals(setOf(AlertShade.ALERTS, AlertShade.SILENT), shown.map { it.channelId }.toSet())
        val first = shown.first { it.channelId == AlertShade.ALERTS }
        assertEquals("New task", first.title)
        assertEquals("/clients-calendar/reports", shadowOf(first.contentIntent).savedIntent.getStringExtra("url"))
        assertEquals("com.violakrd.workspace.MainActivity", shadowOf(first.contentIntent).savedIntent.component?.className)
        shade.clear()
        assertTrue(shown.isEmpty())
    }

    @Test fun `a chosen sound gets its own channel, and a broken one changes nothing`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        val chosen = arrayOf("sound_id" to "4", "sound_url" to server.url("/workspace/notification-sounds/file/4.wav").toString())
        sound = "<!DOCTYPE html> not a sound".encodeToByteArray()
        alerts.received(alert("id" to "1", *chosen), 0)
        assertEquals(AlertShade.ALERTS, shown.single().channelId)
        sound = "RIFF\u0001\u0001\u0001\u0001WAVEfmt ".encodeToByteArray()
        shade.clear()
        alerts.received(alert("id" to "2", *chosen), 0)
        assertEquals("alerts_snd_4", shown.single().channelId)
        assertTrue(manager.getNotificationChannel("alerts_snd_4").sound.toString().endsWith("/sounds/viola-sound-4.wav"))
        // Back to the phone's own.
        shade.clear()
        alerts.received(alert("id" to "3", "sound_id" to "0"), 0)
        assertEquals(AlertShade.ALERTS, shown.single().channelId)
        assertNull(manager.getNotificationChannel("alerts_snd_4"))
        assertNotNull(manager.getNotificationChannel(AlertShade.ALERTS))
    }
}
