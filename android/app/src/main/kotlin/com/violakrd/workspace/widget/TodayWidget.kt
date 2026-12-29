package com.violakrd.workspace.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.violakrd.workspace.MainActivity
import com.violakrd.workspace.R
import com.violakrd.workspace.ViolaApp
import com.violakrd.workspace.core.DashboardPage
import com.violakrd.workspace.core.Glance
import com.violakrd.workspace.core.WorkspaceZone
import com.violakrd.workspace.ui.home.color
import com.violakrd.workspace.ui.theme.Viola
import java.io.IOException
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Today on the home screen: the reminders and the tasks that are still open. It shows the last Home the app has seen
 * and asks for a new one every half hour.
 */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val graph = (context.applicationContext as? ViolaApp)?.graph ?: return
        val busy = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                draw(context, graph.pages.read("home", DashboardPage.serializer()))
                if (graph.cookies.isEmpty) return@launch
                // Android gives such a wake-up ten seconds.
                val fresh = withTimeoutOrNull(8_000) { try { graph.workspace.dashboard() } catch (_: IOException) { null } } ?: return@launch
                // Signed out in the meantime: then nothing of that person is written again.
                if (graph.cookies.isEmpty) return@launch
                graph.pages.write("home", DashboardPage.serializer(), fresh)
                draw(context, fresh)
            } finally {
                busy.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        val graph = (context.applicationContext as? ViolaApp)?.graph ?: return
        manager.updateAppWidget(id, views(context, graph.pages.read("home", DashboardPage.serializer()), Instant.now(), rows(options)))
    }

    companion object {
        private val day = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)

        /** On every widget of this app. Without a page nobody is signed in. */
        fun draw(context: Context, page: DashboardPage?) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            for (id in manager.getAppWidgetIds(ComponentName(context, TodayWidget::class.java))) {
                manager.updateAppWidget(id, views(context, page, Instant.now(), rows(manager.getAppWidgetOptions(id))))
            }
        }

        /** How many rows of 42 dp fit under the first line. */
        private fun rows(options: Bundle): Int = ((options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 200) - 58).div(42).coerceIn(0, 8)

        fun views(context: Context, page: DashboardPage?, now: Instant, rows: Int): RemoteViews = RemoteViews(context.packageName, R.layout.today_widget).apply {
            val glance = page?.let { Glance(it, now) }
            setOnClickPendingIntent(android.R.id.background, open(context, "/"))
            setTextViewText(R.id.widget_day, if (glance == null) "Viola" else now.atZone(WorkspaceZone).format(day))
            setTextViewText(R.id.widget_count, if (glance == null || glance.isOld) "" else if (glance.left == 1) "1 task left" else "${glance.left} tasks left")
            removeAllViews(R.id.widget_rows)
            val lines = glance?.lines.orEmpty()
            // The last row says how many more there are. A widget with one row keeps it for what comes first.
            val shown = lines.take(if (lines.size > rows && rows > 1) rows - 1 else rows)
            for (line in shown) addView(R.id.widget_rows, RemoteViews(context.packageName, R.layout.today_widget_row).apply {
                setTextViewText(R.id.widget_title, line.title)
                setTextViewText(R.id.widget_note, if (line.isLate) "Overdue · ${line.words}" else line.words)
                if (line.isLate) setTextColor(R.id.widget_note, Viola.late.toArgb())
                setInt(R.id.widget_dot, "setColorFilter", (line.kind?.color ?: Viola.cream).toArgb())
                setOnClickPendingIntent(R.id.widget_row, open(context, line.link))
            })
            val more = lines.size - shown.size
            val words = when {
                glance == null -> "Open Viola to sign in."
                glance.isOld -> "Open Viola to see today."
                lines.isEmpty() -> if (glance.done > 0) "Everything is done today." else "Nothing planned for today."
                more > 0 && rows != 1 -> "+$more more"
                else -> null
            }
            setViewVisibility(R.id.widget_words, if (words == null) View.GONE else View.VISIBLE)
            if (words != null) setTextViewText(R.id.widget_words, words)
        }

        private fun open(context: Context, link: String): PendingIntent = PendingIntent.getActivity(
            context, link.hashCode(),
            Intent(context, MainActivity::class.java).setAction("widget.$link").putExtra("url", link).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
