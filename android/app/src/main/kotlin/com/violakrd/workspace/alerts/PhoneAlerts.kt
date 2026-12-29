package com.violakrd.workspace.alerts

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.violakrd.workspace.core.PhoneAddress
import com.violakrd.workspace.core.PushMessage
import com.violakrd.workspace.core.Workspace
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.core.soundAddress
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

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
class PhoneAlerts(context: Context, private val workspace: Workspace, private val shade: AlertShade, private val tokens: PushTokens?) {
    private val store = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private val line = Mutex()

    var state by mutableStateOf(if (tokens == null) AlertState.Unavailable else AlertState.Checking)
        private set
    var isBusy by mutableStateOf(false)
        private set
    /** Why the last step did not work. */
    var problem: String? by mutableStateOf(null)
        private set

    /** Whose alerts this phone gets. Nobody's after a sign-out, also when the server could not be told. */
    private var owner: Int
        get() = store.getInt("owner", 0)
        set(value) = store.edit(commit = true) { putInt("owner", value) }

    private fun isOff(person: Int) = store.getBoolean("off-$person", false)

    /** Once a day at most the app offers to turn alerts on, while the phone does not allow them. */
    fun offers(now: Long = System.currentTimeMillis()): Boolean = state == AlertState.Blocked && now - store.getLong("offered-at", 0) >= 24 * 60 * 60_000L
    fun offered(now: Long = System.currentTimeMillis()) = store.edit { putLong("offered-at", now) }

    /** At every start, return to the app and new address: the server must know this phone as it is now. */
    suspend fun look(person: Int) = line.withLock {
        if (tokens == null) return@withLock
        state = when {
            !shade.isAllowed -> AlertState.Blocked
            isOff(person) -> AlertState.Off
            else -> try {
                if (owner != person || !workspace.getsAlerts(address())) register(person)
                problem = null
                AlertState.On
            } catch (error: IOException) {
                if (error !is WorkspaceError.Offline) problem = error.message
                // What was on before stays on: the server still knows this phone.
                if (owner == person) AlertState.On else AlertState.Checking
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
        owner = 0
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
        owner = person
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
        shade.clear()
        if (tokens != null) state = AlertState.Checking
        return if (had) withTimeoutOrNull(4_000) { try { address() } catch (_: IOException) { null } } else null
    }

    /** The push service gave the phone a new address, perhaps while the app was closed. */
    suspend fun renewed() {
        val person = owner
        if (person != 0) look(person)
    }

    suspend fun received(message: PushMessage, sentAt: Long) {
        if (owner == 0) return
        when (message) {
            is PushMessage.Alert -> {
                // A new sound may come with its first alert. The alert does not wait long for it.
                message.sound?.let { sound -> withTimeoutOrNull(8_000) { shade.use(sound, workspace.soundAddress(sound), workspace.http.client) } }
                shade.show(message, sentAt)
            }
            is PushMessage.Reminders, is PushMessage.ReminderLogo, is PushMessage.Stories, PushMessage.Unknown -> Unit
        }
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
}
