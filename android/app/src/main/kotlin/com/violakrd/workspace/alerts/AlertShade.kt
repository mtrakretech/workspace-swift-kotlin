package com.violakrd.workspace.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.content.FileProvider
import androidx.core.content.edit
import com.violakrd.workspace.MainActivity
import com.violakrd.workspace.R
import com.violakrd.workspace.core.AlertSound
import com.violakrd.workspace.core.PushMessage
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Alerts as the phone shows them. The names of the channels are those of the app before this one, so what people chose
 * for them in the phone's settings stays.
 */
class AlertShade(private val context: Context) {
    private val shade = NotificationManagerCompat.from(context)
    private val store = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private val sounds = context.filesDir.resolve("sounds")

    val isAllowed: Boolean get() = shade.areNotificationsEnabled()

    private fun channel(isSilent: Boolean, isChat: Boolean = false): String {
        if (Build.VERSION.SDK_INT < 26) return ALERTS
        // Chats always ring with the phone's own sound.
        if (isChat && !isSilent) return CHATS.also { if (shade.getNotificationChannel(it) == null) make(it, null) }
        val sound = store.getInt("sound", 0)
        val own = soundChannel(sound)
        val name = when {
            isSilent -> SILENT
            sound > 0 && shade.getNotificationChannel(own) != null -> own
            else -> ALERTS
        }
        if (shade.getNotificationChannel(name) == null) make(name, null)
        return name
    }

    @RequiresApi(26)
    private fun make(name: String, sound: Uri?) {
        val isSilent = name == SILENT
        shade.createNotificationChannel(
            NotificationChannel(name, if (isSilent) "Workspace alerts (silent)" else if (name == CHATS) "Chats" else "Workspace alerts", if (isSilent) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(!isSilent)
                val use = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
                if (isSilent) setSound(null, null) else setSound(sound ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), use)
            },
        )
    }

    /** [face] is the picture of the chat the alert comes from, when it has one. */
    fun show(alert: PushMessage.Alert, sentAt: Long, face: Bitmap? = null) {
        if (!isAllowed) return
        val chat = alert.chat
        // Each chat has one place, with the last things said in it.
        val tag = ALERT + (alert.id ?: chat?.let { "chat-$it" } ?: UUID.randomUUID().toString())
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("url", alert.url ?: "/?notifications=1")
        val channel = channel(alert.isSilent, isChat = chat != null)
        // The right to read the sound file ends when the phone restarts, and then the alert would be silent.
        lendSound()
        val note = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFF4E8BE.toInt())
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setPriority(if (alert.isSilent) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
            .setSilent(alert.isSilent)
            .setDefaults(if (alert.isSilent) 0 else NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            // The same alert sent again changes its words and does not ring twice.
            .setOnlyAlertOnce(alert.id != null)
            .setContentIntent(PendingIntent.getActivity(context, tag.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        if (sentAt > 0) note.setWhen(sentAt).setShowWhen(true)
        if (chat != null) talk(note, chat, tag, alert, if (sentAt > 0) sentAt else System.currentTimeMillis(), face, open)
        try {
            shade.notify(tag, 1, note.build())
        } catch (_: SecurityException) {
            // The person took the permission back at this very moment.
        }
    }

    /** The way of a messenger: the picture of the chat large and round, the sign of the app small at its edge. */
    private fun talk(note: NotificationCompat.Builder, chat: String, tag: String, alert: PushMessage.Alert, at: Long, face: Bitmap?, open: Intent) {
        val picture = face?.let(IconCompat::createWithAdaptiveBitmap)
        val room = Person.Builder().setKey(chat).setName(alert.title).setIcon(picture).build()
        val before = shade.activeNotifications.firstOrNull { it.tag == tag }?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it.notification) }
        val talk = NotificationCompat.MessagingStyle(Person.Builder().setName("You").build())
        before?.messages?.takeLast(6)?.forEach { talk.addMessage(it.text, it.timestamp, room) }
        note.setStyle(talk.addMessage(alert.body, at, room)).setCategory(NotificationCompat.CATEGORY_MESSAGE)
        // Android takes the large picture of a conversation from a shortcut of the same name.
        val name = "chat-$chat"
        val made = ShortcutInfoCompat.Builder(context, name).setShortLabel(alert.title).setLongLived(true).setPerson(room)
            .setIntent(Intent(open).setAction(Intent.ACTION_VIEW)).apply { if (picture != null) setIcon(picture) }.build()
        if (runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, made) }.getOrDefault(false)) note.setShortcutId(name)
    }

    /** After a sign-out nothing on the phone names the chats any more. */
    fun forgetChats() {
        runCatching {
            ShortcutManagerCompat.removeLongLivedShortcuts(context, ShortcutManagerCompat.getDynamicShortcuts(context).map { it.id })
            ShortcutManagerCompat.removeAllDynamicShortcuts(context)
        }
    }

    /** A new version of the app is out. False when this phone shows no alerts. */
    fun showUpdate(): Boolean {
        if (!isAllowed) return false
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val note = NotificationCompat.Builder(context, channel(false)).setSmallIcon(R.drawable.ic_notification).setColor(0xFFF4E8BE.toInt())
            .setContentTitle("Update Viola").setContentText("A new version is ready. Tap to update.")
            .setPriority(NotificationCompat.PRIORITY_HIGH).setDefaults(NotificationCompat.DEFAULT_ALL).setAutoCancel(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(context, UPDATE.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        lendSound()
        return try { shade.notify(UPDATE, 1, note.build()); true } catch (_: SecurityException) { false }
    }

    fun clearUpdate() = shade.cancel(UPDATE, 1)

    /** The person sees them in the app now. The reminder card stays. */
    fun clear() {
        shade.activeNotifications.filter { it.tag?.startsWith(ALERT) == true }.forEach { shade.cancel(it.tag, it.id) }
    }

    /** The phone's own page for this app's alerts, with the permission, the sound and the vibration. */
    fun settings(): Intent = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    // The sound an administrator chose. Android ties a sound to its channel, so each one has a channel of its own.

    private fun soundChannel(id: Int) = "$SOUND$id"
    private fun soundFile(id: Int) = sounds.resolve("viola-sound-$id.wav")
    private fun address(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    private fun lendSound() {
        val file = soundFile(store.getInt("sound", 0)).takeIf { it.exists() } ?: return
        for (reader in listOf("com.android.systemui", "android")) runCatching { context.grantUriPermission(reader, address(file), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** Makes [sound] the sound of all alerts. When its file cannot be loaded the last one stays. */
    suspend fun use(sound: AlertSound, from: HttpUrl?, client: OkHttpClient) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 26) return@withContext
        val id = sound.id?.takeIf { sound.isCustom } ?: 0
        val isReady = id == 0 || shade.getNotificationChannel(soundChannel(id)) != null && soundFile(id).exists()
        if (id == store.getInt("sound", 0) && isReady) return@withContext
        if (!isReady) {
            if (from == null || !load(from, soundFile(id), client)) return@withContext
            make(soundChannel(id), address(soundFile(id)))
        }
        store.edit(commit = true) { putInt("sound", id) }
        lendSound()
        shade.notificationChannels.filter { it.id.startsWith(SOUND) && it.id != soundChannel(id) }.forEach { shade.deleteNotificationChannel(it.id) }
        sounds.listFiles()?.filter { it != soundFile(id) }?.forEach { it.delete() }
    }

    private fun load(from: HttpUrl, file: File, client: OkHttpClient): Boolean {
        val fresh = sounds.resolve("new")
        return try {
            sounds.mkdirs()
            client.newCall(Request.Builder().url(from).build()).execute().use { answer ->
                if (!answer.isSuccessful) return false
                val source = answer.body.source()
                if (source.request(AlertSound.LARGEST + 1)) return false
                val bytes = source.readByteArray()
                if (!AlertSound.isWave(bytes)) return false
                fresh.writeBytes(bytes)
            }
            fresh.renameTo(file)
        } catch (_: IOException) {
            false
        }
    }

    companion object {
        const val ALERTS = "workspace_alerts"
        const val SILENT = "workspace_alerts_silent"
        const val CHATS = "workspace_chats"
        const val SOUND = "alerts_snd_"
        private const val ALERT = "alert-"
        private const val UPDATE = "update"
    }
}
