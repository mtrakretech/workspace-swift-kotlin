package com.violakrd.workspace.alerts

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import com.violakrd.workspace.MainActivity
import com.violakrd.workspace.R
import com.violakrd.workspace.core.ReminderCard
import com.violakrd.workspace.core.ReminderCardList
import com.violakrd.workspace.core.ReminderStack
import com.violakrd.workspace.ui.parts.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.io.encoding.Base64

/**
 * The day's reminders in the notifications and on the lock screen, each with a running countdown in its client's
 * colours. The list is kept on the phone, so the card comes back after a restart and turns to "Overdue" without
 * internet.
 *
 * Android 12 and later draw a frame of their own around an app's layout, and Xiaomi ignores painted notifications. So
 * the notification itself is the card, light or dark as the phone has it, and only the countdown has the colours.
 *
 * Android 16 and later also show the next reminder in the status bar. Such a live update must be a plain notification,
 * so there the next one stands alone and the others stay in the card.
 */
class ReminderShade(private val context: Context, private val now: () -> Instant = Instant::now) {
    private val shade = NotificationManagerCompat.from(context)
    private val store = context.getSharedPreferences("reminder-card", Context.MODE_PRIVATE)
    private val logos = context.noBackupFilesDir.resolve("logos")

    /** Always the whole list. One that a newer list overtook is ignored. */
    @Synchronized
    fun take(at: Long, cards: List<ReminderCard>) {
        if (at < store.getLong("at", 0)) return
        store.edit(commit = true) { putLong("at", at).putString("cards", ReminderStack.write(cards)) }
        draw()
    }

    fun take(list: ReminderCardList) {
        list.logos.forEach(::keepLogo)
        take(list.at, list.cards)
    }

    fun keepLogo(name: String, picture: String) {
        if (!ReminderStack.isLogoName(name)) return
        val file = logos.resolve(name)
        if (file.exists()) return
        runCatching {
            logos.mkdirs()
            val fresh = logos.resolve("$name.new")
            fresh.writeBytes(Base64.Mime.decode(picture))
            fresh.renameTo(file)
        }
    }

    /** At sign-out. */
    @Synchronized
    fun clear() {
        store.edit(commit = true) { clear() }
        logos.deleteRecursively()
        draw()
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun draw() {
        val day = ReminderStack(store.getString("cards", null)?.let(ReminderStack::read).orEmpty(), now())
        val stands = Build.VERSION.SDK_INT >= 36 && day.cards.isNotEmpty()
        val rows = day.rows(skip = if (stands) 1 else 0)
        try {
            if (stands) shade.notify(NEXT, next(day.cards.first())) else shade.cancel(NEXT)
            if (rows.rows.isNotEmpty()) shade.notify(LIST, list(rows)) else shade.cancel(LIST)
        } catch (_: SecurityException) {
            // Alerts are not allowed. The next look at the app draws it once they are.
        }
        wake(day)
    }

    private fun base(card: ReminderCard): NotificationCompat.Builder {
        if (Build.VERSION.SDK_INT >= 26) shade.createNotificationChannel(
            // Without a sound, which the reminder's own alert has. Not "low" either: many phones hide that on the lock screen.
            NotificationChannel(CHANNEL, "Today's reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(card.from)
            .setContentTitle(card.name)
            .setContentText(listOf(time(card), card.note).filter { it.isNotBlank() }.joinToString(" · "))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setContentIntent(open(card))
            // Reminders stay until they are done, so a card that was swiped away comes back at once.
            .setDeleteIntent(redraw(2))
    }

    private fun list(rows: ReminderStack.Rows): Notification {
        val open = RemoteViews(context.packageName, R.layout.reminder_list)
        rows.rows.forEachIndexed { place, (card, lines) ->
            open.addView(R.id.rows, row(card, if (place == 0) R.layout.reminder_first else R.layout.reminder_row).apply { setInt(R.id.note, "setMaxLines", lines) })
        }
        if (rows.more > 0) {
            open.setViewVisibility(R.id.more, View.VISIBLE)
            open.setTextViewText(R.id.more, "+${rows.more} more today")
        }
        val first = rows.rows.first().first
        return base(first).setShowWhen(false)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(row(first, R.layout.reminder_closed))
            .setCustomBigContentView(open)
            .build()
    }

    private fun next(card: ReminderCard): Notification = base(card)
        .setLargeIcon(logo(card))
        .setStyle(NotificationCompat.BigTextStyle())
        .setWhen(card.due.toEpochMilli()).setShowWhen(true)
        .setUsesChronometer(true).setChronometerCountDown(!card.isLate(now()))
        .setSubText(if (card.isLate(now())) "Overdue" else null)
        .setRequestPromotedOngoing(true)
        .build()

    private fun row(card: ReminderCard, layout: Int) = RemoteViews(context.packageName, layout).apply {
        setImageViewBitmap(R.id.logo, logo(card))
        setTextViewText(R.id.name, card.name)
        setTextViewText(R.id.note, card.note)
        setViewVisibility(R.id.note, if (card.note.isBlank()) View.GONE else View.VISIBLE)
        val left = card.due.toEpochMilli() - now().toEpochMilli()
        setChronometerCountDown(R.id.left, left > 0)
        setChronometer(R.id.left, SystemClock.elapsedRealtime() + left, null, true)
        setTextViewText(R.id.time, if (card.isLate(now())) "Overdue" else time(card))
        setInt(R.id.fill, "setColorFilter", card.from)
        setInt(R.id.fade, "setColorFilter", card.to)
        setTextColor(R.id.left, card.ink)
        setOnClickPendingIntent(R.id.row, open(card))
    }

    private fun time(card: ReminderCard): String = card.due.atZone(ZoneId.systemDefault()).format(Clock.time)

    private fun open(card: ReminderCard): PendingIntent = PendingIntent.getActivity(
        context, card.id.hashCode(),
        Intent(context, MainActivity::class.java).setAction("reminder.${card.id}").putExtra("url", "viola://reminder/${card.id}")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** The logo on a black square with round corners, or the name's first letter on the client's colour. */
    private fun logo(card: ReminderCard): Bitmap {
        val side = 144
        val picture = if (ReminderStack.isLogoName(card.logo)) BitmapFactory.decodeFile(logos.resolve(card.logo).path) else null
        val square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(square).run {
            if (picture == null) {
                drawColor(card.from)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = card.ink; textSize = 76f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
                val name = card.name.trim()
                // A letter can be longer than one sign, as in an emoji.
                val letter = if (name.isEmpty()) "" else name.substring(0, name.offsetByCodePoints(0, 1)).uppercase()
                drawText(letter, side / 2f, side / 2f - (paint.ascent() + paint.descent()) / 2, paint)
            } else {
                drawColor(Color.BLACK)
                val scale = (side - 16f) / maxOf(picture.width, picture.height)
                translate((side - picture.width * scale) / 2, (side - picture.height * scale) / 2)
                scale(scale, scale)
                drawBitmap(picture, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            }
        }
        val round = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        Canvas(round).drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), 38f, 38f, paint)
        return round
    }

    private fun redraw(number: Int): PendingIntent = PendingIntent.getBroadcast(
        context, number, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun wake(day: ReminderStack) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val at = day.changesAt
        if (at == null) alarms.cancel(redraw(0)) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli() + 300, redraw(0))
        // Some phones clean notifications away by themselves. This look never wakes a sleeping phone.
        if (day.cards.isEmpty()) alarms.cancel(redraw(1)) else alarms.set(AlarmManager.RTC, now().toEpochMilli() + 30 * 60_000L, redraw(1))
    }

    companion object {
        const val CHANNEL = "reminders_today"
        const val LIST = 7001
        const val NEXT = 7002
    }
}

/** A reminder's time has come, the phone or the app was started anew, or the card was swiped away. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = ReminderShade(context.applicationContext).draw()
}
