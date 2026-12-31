package com.violakrd.workspace.alerts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.violakrd.workspace.core.PhoneAddress
import com.violakrd.workspace.core.PushMessage
import com.violakrd.workspace.core.ReminderStack
import com.violakrd.workspace.core.Workspace
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.core.soundAddress
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import okhttp3.Request

/** Where the phone's push address comes from. */
interface PushTokens {
    /** Throws an [IOException] when the push service cannot be reached. */
    suspend fun current(): String
    /** Forgets the address, so the next one is new. */
    suspend fun forget()
}

enum class AlertState {
    Checking,
    /** This build has no push service. */
    Unavailable,
    /** The phone does not allow this app to show anything. */
    Blocked,
    /** The person turned them off here. */
    Off,
    On,
}

/** Whether alerts reach this phone, and for whom. */
class PhoneAlerts(private val context: Context, private val workspace: Workspace, private val shade: AlertShade, private val reminders: ReminderShade, private val tokens: PushTokens?, private val onStories: (String) -> Unit = {}) {
    private val store = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private val line = Mutex()

    var state by mutableStateOf(if (tokens == null) AlertState.Unavailable else AlertState.Checking)
        private set
    var isBusy by mutableStateOf(false)
        private set
    /** Why the last step did not work. */
    var problem: String? by mutableStateOf(null)
        private set

    /** True for the address of something that is on the screen now, where its news arrives by itself. */
    var isRead: (String?) -> Boolean = { false }

    /** Who is signed in here. After a sign-out nobody, and nothing is shown, also when the server could not be told. */
    private var owner: Int
        get() = store.getInt("owner", 0)
        set(value) = store.edit(commit = true) { putInt("owner", value) }

    /** Who the server sends this phone's alerts to, as far as the phone knows. */
    private var receiver: Int
        get() = store.getInt("receiver", 0)
        set(value) = store.edit(commit = true) { putInt("receiver", value) }

    private fun isOff(person: Int) = store.getBoolean("off-$person", false)

    /** Once a day at most the app offers to turn alerts on, while the phone does not allow them. */
    fun offers(now: Long = System.currentTimeMillis()): Boolean = state == AlertState.Blocked && now - store.getLong("offered-at", 0) >= 24 * 60 * 60_000L
    fun offered(now: Long = System.currentTimeMillis()) = store.edit { putLong("offered-at", now) }

    /** At every start, return to the app and new address: the server must know this phone as it is now. */
    suspend fun look(person: Int) = line.withLock {
        if (tokens == null) return@withLock
        owner = person
        state = when {
            !shade.isAllowed -> AlertState.Blocked
            isOff(person) -> AlertState.Off
            else -> try {
                if (receiver != person || !workspace.getsAlerts(address())) register(person)
                problem = null
                AlertState.On
            } catch (error: IOException) {
                if (error !is WorkspaceError.Offline) problem = error.message
                // What was on before stays on: the server still knows this phone.
                if (receiver == person) AlertState.On else AlertState.Checking
            }
        }
    }

    suspend fun turnOn(person: Int) = step {
        if (!shade.isAllowed) { state = AlertState.Blocked; return@step }
        register(person)
        store.edit { remove("off-$person") }
        state = AlertState.On
    }

    suspend fun turnOff(person: Int) = step {
        workspace.stopAlerts(address())
        store.edit { putBoolean("off-$person", true) }
        receiver = 0
        state = AlertState.Off
    }

    /** True when the server took it. The alert itself comes a moment later. */
    suspend fun test(): Boolean = step { workspace.testAlert(address()) }

    private suspend fun step(work: suspend () -> Unit): Boolean = line.withLock {
        if (tokens == null) return@withLock false
        isBusy = true
        problem = null
        try {
            work()
            true
        } catch (error: IOException) {
            problem = error.message
            false
        } finally {
            isBusy = false
        }
    }

    private suspend fun register(person: Int) {
        try {
            workspace.startAlerts(phone())
        } catch (error: WorkspaceError.Server) {
            if (error.status != 409) throw error
            // The address belongs to somebody else and the keys do not fit. A new address belongs to nobody.
            tokens?.forget()
            workspace.startAlerts(phone())
        }
        receiver = person
    }

    private suspend fun address(): String {
        val tokens = tokens ?: throw IOException("Alerts are not set up in this app.")
        // The app before this one registered the old address with keys that are gone, so this one begins with a new one.
        if (!store.getBoolean("has-own-address", false)) {
            tokens.forget()
            store.edit(commit = true) { putBoolean("has-own-address", true) }
        }
        return PhoneAddress.endpoint(tokens.current())
    }

    private suspend fun phone(): PhoneAddress {
        val saved = store.getString("key", null)?.let { key -> store.getString("secret", null)?.let { key to it } }
        val (key, secret) = saved ?: PhoneAddress.newKeys().also { (key, secret) -> store.edit(commit = true) { putString("key", key).putString("secret", secret) } }
        return PhoneAddress(address(), key, secret)
    }

    /** The person signs out: nothing more is shown here. The answer goes to the server with the sign-out. */
    suspend fun leave(): String? {
        val had = owner != 0
        owner = 0
        receiver = 0
        shade.clear()
        shade.forgetChats()
        withContext(Dispatchers.IO) { faces.deleteRecursively() }
        reminders.clear()
        if (tokens != null) state = AlertState.Checking
        return if (had) withTimeoutOrNull(4_000) { try { address() } catch (_: IOException) { null } } else null
    }

    /** The push service gave the phone a new address, perhaps while the app was closed. */
    suspend fun renewed() {
        val person = owner
        if (person == 0) return
        look(person)
        showReminders()
    }

    /** At every start, return to the app and change of a task: the day's reminders in the notifications. */
    suspend fun showReminders() {
        if (tokens == null || owner == 0) return
        try {
            address()
            val list = workspace.reminderCards(tokens.current())
            if (owner != 0) reminders.take(list)
        } catch (_: IOException) {
            // The card on the phone goes on by itself. The next change or start asks again.
        } catch (_: SerializationException) {
        }
    }

    suspend fun received(message: PushMessage, sentAt: Long) {
        if (owner == 0) return
        when (message) {
            is PushMessage.Alert -> {
                // A new sound may come with its first alert. The alert does not wait long for it.
                if (isOff(owner) || isRead(message.url)) return
                message.sound?.let { sound -> withTimeoutOrNull(8_000) { shade.use(sound, workspace.soundAddress(sound), workspace.http.client) } }
                shade.show(message, sentAt, message.face?.let { picture(it, message.title) })
            }
            is PushMessage.Reminders -> ReminderStack.read(message.cards)?.let { reminders.take(message.at, it) }
            is PushMessage.ReminderLogo -> reminders.keepLogo(message.name, message.logo)
            is PushMessage.Stories -> onStories(message.ticket)
            PushMessage.Unknown -> Unit
        }
    }

    private val faces = context.cacheDir.resolve("chat-faces")

    /** Each picture is loaded once. An alert waits for it a few seconds and rings without it then. */
    private suspend fun picture(face: PushMessage.Face, name: String): Bitmap = withContext(Dispatchers.IO) {
        val from = workspace.http.resolve(face.address)?.takeIf { it.host == workspace.http.site.host }
        val file = face.file?.let(faces::resolve)
        if (from != null && file != null && !file.exists()) withTimeoutOrNull(6_000) {
            runInterruptible {
                try {
                    workspace.http.client.newCall(Request.Builder().url(from).build()).execute().use { answer ->
                        val source = answer.body.source()
                        if (!answer.isSuccessful || source.request(LARGEST_FACE + 1)) return@use
                        faces.mkdirs()
                        // An older picture of the same chat goes.
                        faces.listFiles()?.filter { it.name.startsWith(face.chat) }?.forEach { it.delete() }
                        faces.resolve("new-${file.name}").run { writeBytes(source.readByteArray()); renameTo(file) }
                    }
                } catch (_: IOException) {
                }
            }
        }
        ChatAlertFace.draw(context, face, name, file?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) })
    }

    suspend fun learnSound() {
        if (tokens == null) return
        try {
            val sound = workspace.alertSound()
            shade.use(sound, workspace.soundAddress(sound), workspace.http.client)
        } catch (_: WorkspaceError) {
            // Asked again at the next start, and every alert names its sound as well.
        }
    }

    private companion object { const val LARGEST_FACE = 4L * 1024 * 1024 }
}
