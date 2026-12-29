package com.violakrd.workspace.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.net.toUri
import com.violakrd.workspace.MainActivity
import com.violakrd.workspace.R

/**
 * Viola AI's server drops an answer when nobody listens any more. So when the person leaves the app in the middle of one,
 * this keeps the app awake until it has arrived. Android allows about three minutes.
 */
class AnswerService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val note = note(this, "Viola AI is answering", null, null).setOngoing(true).setProgress(0, 0, true).build()
        runCatching { ServiceCompat.startForeground(this, ID, note, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0) }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) = stopSelf()

    companion object {
        private const val ID = 71
        private const val CHANNEL = "viola-ai"
        private var isOn = false

        fun begin(context: Context) {
            // The phone can say no, for example when it saves power. The answer then goes on for as long as it is let.
            isOn = runCatching { context.startForegroundService26(Intent(context, AnswerService::class.java)) }.isSuccess
        }

        /** The person came back. */
        fun seen(context: Context) {
            isOn = false
            context.stopService(Intent(context, AnswerService::class.java))
            NotificationManagerCompat.from(context).cancel(ID + 1)
        }

        /** The last answer has ended. When the person is away, they hear of a whole one. */
        fun end(context: Context, chat: String?, title: String) {
            if (!isOn) return
            seen(context)
            if (chat == null || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
            try {
                NotificationManagerCompat.from(context).notify(ID + 1, note(context, "Viola AI has answered", title.ifBlank { null }, chat).setAutoCancel(true).build())
            } catch (_: SecurityException) {
            }
        }

        private fun Context.startForegroundService26(intent: Intent) = if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)

        private fun note(context: Context, title: String, words: String?, chat: String?): NotificationCompat.Builder {
            if (Build.VERSION.SDK_INT >= 26) NotificationManagerCompat.from(context).createNotificationChannel(NotificationChannel(CHANNEL, "Viola AI answers", NotificationManager.IMPORTANCE_LOW))
            val open = Intent(context, MainActivity::class.java).setAction("ai").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (chat != null) open.putExtra("url", "/".toUri().buildUpon().appendQueryParameter("conversation", chat).build().toString())
            return NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification).setColor(0xFFF4E8BE.toInt()).setContentTitle(title).setContentText(words)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(PendingIntent.getActivity(context, ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
    }
}
