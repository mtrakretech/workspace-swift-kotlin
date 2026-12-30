package com.violakrd.workspace.data

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.*
import coil3.annotation.ExperimentalCoilApi
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.violakrd.workspace.BuildConfig
import com.violakrd.workspace.ViolaApp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.widget.TodayWidget
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.TimeUnit
import kotlinx.serialization.KSerializer

/**
 * Brings the main pages and their logos to the phone while the app is closed, so it opens with what is new.
 *
 * It only reads. Pages that change something by being read, such as a client's page with its red number, are left out, and
 * so is what never stays on the phone: notes, passwords, talks, money and times at the clock.
 */
class Ahead(private val context: Context, private val graph: AppGraph) {
    /** While the app is on the screen it fetches for itself. */
    @Volatile var isWatched = false

    /** From now on every few hours. */
    fun start() = later { manager ->
        manager.enqueueUniquePeriodicWork(OFTEN, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<AheadWorker>(4, TimeUnit.HOURS).setConstraints(limits).setInitialDelay(1, TimeUnit.HOURS).build())
    }

    /** An alert came, so something is new. Many alerts in a row are one question. */
    fun soon() {
        if (isWatched) return
        later { it.enqueueUniqueWork(SOON, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<AheadWorker>().setConstraints(limits).setInitialDelay(1, TimeUnit.MINUTES).build()) }
    }

    /** Signed out. */
    fun stop() = later { it.cancelUniqueWork(OFTEN); it.cancelUniqueWork(SOON) }

    private fun later(what: (WorkManager) -> Unit) { runCatching { what(WorkManager.getInstance(context)) } }

    /** False when the connection was lost and it is worth trying again. */
    suspend fun load(): Boolean {
        if (isWatched || graph.cookies.isEmpty) return true
        lookForUpdate()
        val access = Access(graph.pages.read("account", Account.serializer()) ?: return true)
        val turn = graph.pages.turn
        val server = graph.workspace
        val month = YearMonth.now(WorkspaceZone)
        val first = month.atDay(1); val last = month.atEndOfMonth()
        val logos = mutableSetOf<String?>()

        suspend fun <T> keep(name: String, type: KSerializer<T>, isFor: Boolean = true, ask: suspend () -> T): T? {
            // The person opened the app or left it in the meantime.
            if (!isFor || isWatched || turn != graph.pages.turn) return null
            return try { ask().also { graph.pages.write(name, type, it, turn) } } catch (_: WorkspaceError.NotAllowed) { if (turn == graph.pages.turn) graph.pages.remove(name); null }
        }
        try {
            keep("home", DashboardPage.serializer()) { server.dashboard() }?.let { TodayWidget.draw(context, it) }
            keep("inbox", Inbox.serializer()) { server.inbox() }
            keep("updates", SectionUpdates.serializer()) { server.sectionUpdates() }
            keep("calendar-$month", CalendarPage.serializer(), access.canOpen(Area.Calendar)) { server.calendar(month) }?.let { page -> logos += page.clients.map { it.mainLogoUrl } }
            keep("clients", ClientsPage.serializer(), access.canOpen(Area.ClientAssets)) { server.clients() }?.let { page -> logos += page.clients.map { it.logoUrl } }
            keep("production-$first-$last", ProductionBoard.serializer(), access.canOpen(Area.Production)) { server.production(first, last) }
            keep("spaces", SpacesPage.serializer(), access.canOpen(Area.Spaces)) { server.spaces() }
            keep("inspiration", InspirationBoard.serializer(), access.canOpen(Area.Inspiration)) { server.inspiration() }
            keep("reports-$first-$last-all", ReportPage.serializer(), access.canOpen(Area.Reports)) { server.report(first, last, null) }
        } catch (_: WorkspaceError.SignedOut) {
            // The next start of the app asks for the sign-in. Nothing is taken away behind the person's back.
            return true
        } catch (_: WorkspaceError) {
            return false
        }
        if (!context.savesData) pictures(logos.filterNotNull()) { turn == graph.pages.turn }
        return true
    }

    /** One short alert for every version that is out, while the app is closed. The app itself opens with the popup then, also without internet. */
    internal suspend fun lookForUpdate(build: Int = BuildConfig.VERSION_CODE, app: String = BuildConfig.APPLICATION_ID) {
        // The preview has its own numbers.
        if (app != "com.violakrd.workspace") return
        val known = try { graph.workspace.versions().android } catch (_: WorkspaceError) { return }
        graph.settings.version = known
        if (known.updateFor(build) == null || graph.settings.toldUpdate >= known.oldest) return
        if (graph.shade.showUpdate()) graph.settings.toldUpdate = known.oldest
    }

    /** Only onto the disk, and only those that are not there. A phone in a pocket needs none of them in its memory. */
    @OptIn(ExperimentalCoilApi::class)
    private suspend fun pictures(logos: List<String>, isStill: () -> Boolean) {
        val disk = graph.pictures.diskCache ?: return
        for (logo in logos.distinct().take(MOST_LOGOS)) {
            if (isWatched || !isStill()) return
            val address = graph.workspace.file(logo)?.toString() ?: continue
            if (disk.openSnapshot(address)?.use { true } == true) continue
            graph.pictures.execute(ImageRequest.Builder(context).data(address).size(96).memoryCachePolicy(CachePolicy.DISABLED).build())
        }
    }

    private companion object {
        const val OFTEN = "ahead"
        const val SOON = "ahead-soon"
        const val MOST_LOGOS = 150
        val limits = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()
    }
}

/** Data Saver is on for this app. */
val Context.savesData: Boolean
    get() = getSystemService(ConnectivityManager::class.java)?.let { it.isActiveNetworkMetered && android.os.Build.VERSION.SDK_INT >= 24 && it.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED } == true

class AheadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        if ((applicationContext as ViolaApp).graph.ahead.load()) Result.success() else if (runAttemptCount < 3) Result.retry() else Result.failure()
}
