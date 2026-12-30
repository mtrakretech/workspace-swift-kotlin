package com.violakrd.workspace.alerts

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.violakrd.workspace.ViolaApp
import com.violakrd.workspace.core.PushMessage
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Wakes up for a push message, also when the app is closed. Android gives it about twenty seconds for each. */
class PushService : FirebaseMessagingService() {
    private val alerts get() = (application as ViolaApp).graph.alerts

    override fun onMessageReceived(message: RemoteMessage): Unit = runBlocking { alerts.received(PushMessage.of(message.data), message.sentTime) }.also { (application as ViolaApp).graph.ahead.soon() }

    override fun onNewToken(token: String) {
        // Told to the server at once. The app before this one kept it to itself, and alerts stopped without a word.
        runBlocking { withTimeoutOrNull(18_000) { alerts.renewed() } }
    }
}

class FirebaseTokens private constructor() : PushTokens {
    override suspend fun current(): String = FirebaseMessaging.getInstance().token.result()
    override suspend fun forget() { FirebaseMessaging.getInstance().deleteToken().result() }

    private suspend fun <T> Task<T>.result(): T = suspendCancellableCoroutine { line ->
        addOnCompleteListener { done ->
            if (done.isSuccessful) line.resume(done.result) else line.resumeWithException(IOException("Google's push service did not answer. Try again.", done.exception))
        }
    }

    companion object {
        /** Null in a build without the Firebase file. Everything but push works there. */
        fun of(context: Context): PushTokens? = if (FirebaseApp.getApps(context).isEmpty()) null else FirebaseTokens()
    }
}
