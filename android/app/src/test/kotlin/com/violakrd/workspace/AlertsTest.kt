package com.violakrd.workspace

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import androidx.core.content.pm.ShortcutManagerCompat
import com.violakrd.workspace.alerts.AlertShade
import com.violakrd.workspace.alerts.AlertState
import com.violakrd.workspace.alerts.PhoneAlerts
import com.violakrd.workspace.alerts.PushTokens
import com.violakrd.workspace.alerts.ReminderReceiver
import com.violakrd.workspace.alerts.ReminderShade
import com.violakrd.workspace.core.ReminderCard
import com.violakrd.workspace.core.ReminderStack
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
    private var face = ByteArray(0)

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
                    "android" -> 200 to """{"at":50,"cards":${ReminderStack.write(listOf(card("r12", 60), card("t5", 90)))},"logos":{"0123456789ab":"UklG"}}"""
                    "test" -> 202 to """{"ok":true}"""
                    "proof" -> return MockResponse.Builder().code(200).body(Buffer().write(face)).build()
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
        return PhoneAlerts(context, Workspace(WorkspaceHttp(site, SessionCookies(site, vault), "ViolaTest/1")), shade, ReminderShade(context), tokens)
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

    @Test fun `a message of the chat that is open covers nothing`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        val asked = mutableListOf<String?>()
        alerts.isRead = { asked += it; it == "/?chat=a1" }
        alerts.received(alert("url" to "/?chat=a1"), 0)
        assertTrue(shown.isEmpty())
        alerts.received(alert("url" to "/?chat=b2"), 0)
        assertEquals(1, shown.size)
        assertEquals(listOf<String?>("/?chat=a1", "/?chat=b2"), asked)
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

    @Test fun `a chat rings with the phone's own sound and wears its picture`() = runBlocking {
        face = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(90, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3366CC.toInt()) }.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val id = "7ec5c68e-0775-4b03-b486-d6920a91f3a9"
        fun said(words: String) = alert("title" to "Rose", "body" to words, "url" to "/?destination=%2F%3Fchat%3D$id", "chat" to id, "look" to "client", "face" to "/clients-calendar/workspace/chats/face/$id/0123456789ab/1800000000/proof")
        val alerts = alerts()
        alerts.look(7)
        alerts.received(said("Sara: Come"), 1_000)
        alerts.received(said("Karo: Yes"), 2_000)
        // One place for each chat, with what was said in it.
        val note = shown.single()
        assertEquals(AlertShade.CHATS, note.channelId)
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(note)!!
        assertEquals(listOf("Sara: Come", "Karo: Yes"), style.messages.map { it.text.toString() })
        assertEquals(listOf("Rose", "Rose"), style.messages.map { it.person?.name.toString() })
        assertNotNull(style.messages.last().person?.icon)
        // The phone draws the picture of the shortcut large and the sign of the app small on it.
        assertEquals("chat-$id", note.shortcutId)
        assertEquals(listOf("chat-$id"), ShortcutManagerCompat.getDynamicShortcuts(context).map { it.id })
        assertEquals(1, asked.count { it.startsWith("proof") })
        alerts.leave()
        assertTrue(shown.isEmpty())
        assertTrue(ShortcutManagerCompat.getDynamicShortcuts(context).isEmpty())
        assertFalse(context.cacheDir.resolve("chat-faces").exists())
    }
    @Test fun `a chat without its picture still rings`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        val id = "7ec5c68e-0775-4b03-b486-d6920a91f3a9"
        alerts.received(alert("url" to "/?destination=%2F%3Fchat%3D$id"), 0)
        alerts.received(alert("url" to "/?chat=$id", "chat" to id, "look" to "photo", "face" to "https://example.com/face/$id/0123456789ab/1/proof"), 0)
        assertEquals(setOf(AlertShade.CHATS), shown.map { it.channelId }.toSet())
        assertEquals(0, asked.count { it.startsWith("proof") })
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
        // A chat rings with the phone's own sound, whatever sound the other alerts have.
        shade.clear()
        alerts.received(alert("url" to "/?chat=0b7c0f6e-1111-4222-8333-444455556666", *chosen), 0)
        assertEquals(AlertShade.CHATS, shown.single().channelId)
        assertEquals(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION), manager.getNotificationChannel(AlertShade.CHATS).sound)
        // Back to the phone's own.
        shade.clear()
        alerts.received(alert("id" to "3", "sound_id" to "0"), 0)
        assertEquals(AlertShade.ALERTS, shown.single().channelId)
        assertNull(manager.getNotificationChannel("alerts_snd_4"))
        assertNotNull(manager.getNotificationChannel(AlertShade.ALERTS))
    }

    // The reminder card

    private fun card(id: String, minutes: Long) = ReminderCard(id, "Test Cafe", "Send the video", System.currentTimeMillis() / 1000 + minutes * 60, colors = "0f5c3a,0a3a25,ffffff,8fe0b8")
    private fun push(at: Long, vararg cards: ReminderCard) = PushMessage.of(mapOf("kind" to "reminders", "at" to "$at", "cards" to ReminderStack.write(cards.toList())))
    private val cards get() = manager.activeNotifications.filter { it.id in setOf(ReminderShade.LIST, ReminderShade.NEXT) }
    private fun words(row: android.view.View): List<String> = when (row) {
        is android.view.ViewGroup -> (0 until row.childCount).flatMap { words(row.getChildAt(it)) }
        is android.widget.TextView -> if (row.visibility == android.view.View.VISIBLE) listOf(row.text.toString()) else emptyList()
        else -> emptyList()
    }
    @Suppress("DEPRECATION")
    private fun opened() = words(cards.first { it.id == ReminderShade.LIST }.notification.bigContentView.apply(context, android.widget.FrameLayout(context)))

    @Test fun `the day's reminders come from the server and by push, and only the newest list counts`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        alerts.showReminders()
        assertEquals(2, opened().count { it == "Test Cafe" })
        alerts.received(push(60, card("r12", -5)), 0)
        assertTrue(opened().toString(), "Overdue" in opened())
        alerts.received(push(55, card("r1", 5), card("r2", 5)), 0)
        assertEquals(1, opened().count { it == "Test Cafe" })
        // It leads to its own reminder.
        val sent = shadowOf(cards.single().notification.contentIntent).savedIntent
        assertEquals("viola://reminder/r12", sent.getStringExtra("url"))
        alerts.received(push(70), 0)
        assertTrue(cards.isEmpty())
    }

    @Test fun `the card has AM or PM on a phone that counts to 24 too`() = runBlocking {
        android.provider.Settings.System.putString(context.contentResolver, android.provider.Settings.System.TIME_12_24, "24")
        val alerts = alerts()
        alerts.look(7)
        alerts.received(push(60, card("r12", 30)), 0)
        @Suppress("DEPRECATION")
        val row = cards.first { it.id == ReminderShade.LIST }.notification.bigContentView.apply(context, android.widget.FrameLayout(context))
        val time = row.findViewById<android.widget.TextView>(R.id.time).text.toString()
        assertTrue(time, Regex("(1[0-2]|[1-9]):[0-5][0-9] [AP]M").matches(time))
    }

    @Test fun `a card swiped away or lost in a restart comes back, and a sign-out ends it`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        alerts.received(push(60, card("r12", 30)), 0)
        val note = cards.single().notification
        assertEquals(ReminderShade.CHANNEL, note.channelId)
        assertTrue(note.flags and Notification.FLAG_ONGOING_EVENT != 0)
        manager.cancelAll()
        ReminderReceiver().onReceive(context, android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED))
        assertEquals(1, cards.size)
        assertEquals(2, shadowOf(context.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.size)
        alerts.leave()
        assertTrue(cards.isEmpty())
        alerts.received(push(80, card("r12", 30)), 0)
        assertTrue(cards.isEmpty())
        assertTrue(shadowOf(context.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.isEmpty())
    }

    @Test fun `alerts turned off leave the reminder card`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        alerts.turnOff(7)
        alerts.received(alert(), 0)
        assertTrue(shown.isEmpty())
        alerts.received(push(60, card("r12", 30)), 0)
        assertEquals(1, cards.size)
    }

    @Test @Config(sdk = [36]) fun `on Android 16 the next one stands alone`() = runBlocking {
        val alerts = alerts()
        alerts.look(7)
        alerts.received(push(60, card("r12", 30), card("r13", 60)), 0)
        val next = cards.first { it.id == ReminderShade.NEXT }.notification
        assertTrue(next.extras.getBoolean("android.requestPromotedOngoing"))
        // What Android asks of a live update since it shows them: it stays, has a title and a plain style, and is not painted.
        assertTrue(next.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals("Test Cafe", next.title)
        assertEquals("android.app.Notification\$BigTextStyle", next.extras.getString(Notification.EXTRA_TEMPLATE))
        assertFalse(next.extras.getBoolean(Notification.EXTRA_COLORIZED))
        assertEquals(1, opened().count { it == "Test Cafe" })
        alerts.received(push(70, card("r12", 30)), 0)
        assertEquals(listOf(ReminderShade.NEXT), cards.map { it.id })
    }
}
