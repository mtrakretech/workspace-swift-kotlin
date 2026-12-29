package com.violakrd.workspace.ui.brand

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.parts.printPages
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** The Monthly Report builder. A sync goes on while the person looks at other screens of the app. */
@Stable
class ReportDesk(private val person: SignedIn) {
    val reports = person.workspace.monthly
    val book = Remote(person) { reports.book() }
    val keys = Remote(person) { reports.keys() }
    /** What this person looks at. Until they choose something it is what was saved last. */
    private var chosen by mutableStateOf<ReportChoice?>(null)
    val choice: ReportChoice? get() = chosen ?: book.value?.firstChoice(today)
    val today: LocalDate get() = LocalDate.now(WorkspaceZone)
    fun choose(new: ReportChoice) { chosen = new }

    /** What the sync does right now, or null. */
    var step by mutableStateOf<String?>(null)
        private set
    var isStopping by mutableStateOf(false)
        private set
    var working by mutableStateOf<String?>(null)
        private set
    var log by mutableStateOf<String?>(null)
        private set
    val failed = mutableStateMapOf<String, String>()
    /** Posts that were fetched, and paid for, but did not reach the document. */
    val unsaved = mutableStateListOf<FetchedPosts>()
    private var job: Job? = null
    val isBusy: Boolean get() = step != null

    fun refresh() { book.refresh(); if (person.assistant.clients.value == null) person.assistant.clients.refresh() }

    /** Logos come from the calendar, and for a client without one from Instagram. */
    fun logo(client: ReportClient): String? = person.assistant.clients.value?.firstOrNull { it.id == client.calendarId }?.logo ?: reports.logo(client)?.toString()

    fun sync(clients: List<ReportClient>) {
        val looked = choice ?: return
        if (isBusy || unsaved.isNotEmpty()) return
        val able = clients.filter { it.sources(looked.networks).isNotEmpty() }
        if (able.isEmpty()) return person.tell(if (clients.isEmpty()) "Select at least one client." else "Add an Instagram profile link before syncing.", isProblem = true)
        isStopping = false
        step = "Preparing…"
        reports.sync.begin()
        job = person.scope.launch {
            var done = 0
            try {
                for (client in able) {
                    working = client.id
                    val now = book.value ?: break
                    try {
                        val posts = reports.sync.fetch(now, client, looked) { step = it }
                        step = "Saving ${client.name}"
                        if (!keep(posts)) break
                        failed -= client.id
                        done++
                    } catch (error: WorkspaceError) {
                        if (error is WorkspaceError.SignedOut) throw error
                        failed[client.id] = error.message.orEmpty()
                    }
                }
                val skipped = clients.size - able.size
                log = if (unsaved.isNotEmpty()) "New posts are here but not saved yet." else "Synced $done of ${able.size} clients." + if (skipped > 0) " Skipped $skipped without matching profiles." else ""
            } catch (_: ReportSync.Stopped) { log = "Fetching stopped." + if (done > 0) " $done of ${able.size} clients were synced." else ""
            } catch (_: WorkspaceError.SignedOut) { person.attempt { throw WorkspaceError.SignedOut() }
            } finally { step = null; working = null; isStopping = false }
            log?.let { person.tell(it, isProblem = unsaved.isNotEmpty() || done == 0 && failed.isNotEmpty()) }
        }
    }

    private suspend fun keep(posts: FetchedPosts): Boolean = try {
        val new = reports.keep(posts)
        book.change { new }
        true
    } catch (error: WorkspaceError) {
        if (error is WorkspaceError.SignedOut) throw error
        unsaved += posts
        false
    }

    fun saveAgain() {
        if (isBusy) return
        step = "Saving…"
        person.scope.launch {
            person.attempt { while (unsaved.isNotEmpty()) { val new = reports.keep(unsaved.first()); book.change { new }; unsaved.removeAt(0) }; person.tell("The new posts are saved.") }
            step = null
        }
    }
    fun giveUp() { unsaved.clear() }

    fun stop() {
        if (!isBusy || isStopping) return
        isStopping = true
        person.scope.launch { person.attempt { reports.sync.stop() } }
    }

    // Pictures of the posts

    private val shown = mutableStateMapOf<String, Bitmap>()
    private val line = Semaphore(4)
    fun picture(post: ReportPost): Bitmap? = shown[post.key]
    fun picture(client: ReportClient): Bitmap? = shown["logo-${client.id}"]
    private val ReportPost.key get() = pictures.firstOrNull().orEmpty()

    /** Loads what one sheet needs, and lets it go again when the sheet is out of sight. */
    suspend fun load(context: Context, sheet: MonthlyPaper.Sheet) = coroutineScope {
        val client = sheet.client ?: return@coroutineScope
        launch { read(context, listOfNotNull(logo(client)))?.let { shown["logo-${client.id}"] = it } }
        for (post in sheet.posts) if (post.pictures.isNotEmpty() && post.key !in shown) launch { read(context, post.addresses())?.let { shown[post.key] = it } }
    }
    fun letGo(sheet: MonthlyPaper.Sheet) { for (post in sheet.posts) shown -= post.key }

    private fun ReportPost.addresses() = pictures.map { reports.picture(it).toString() }
    private suspend fun read(context: Context, addresses: List<String>): Bitmap? = line.withPermit {
        for (one in addresses) {
            // Printing and measuring need a bitmap that lies in the ordinary memory.
            val answer = person.graph.pictures.execute(ImageRequest.Builder(context).data(one).size(SIDE).allowHardware(false).build())
            if (answer is SuccessResult) return@withPermit answer.image.toBitmap()
        }
        null
    }

    var printing by mutableStateOf<String?>(null)
        private set

    /** Hundreds of pictures do not fit into the memory, so they wait in files until their sheet is drawn. */
    fun print(context: Context) {
        val now = book.value ?: return
        val looked = choice ?: return
        if (printing != null) return
        printing = "Preparing pictures…"
        person.scope.launch {
            try {
                val folder = File(context.cacheDir, "opened/report")
                withContext(Dispatchers.IO) { folder.deleteRecursively(); folder.mkdirs() }
                val clients = looked.clients(now)
                val wanted = clients.flatMap { client -> client.posts(looked, now.zone).filter { it.pictures.isNotEmpty() } }.distinctBy { it.key }
                val files = wanted.withIndex().associate { (place, post) -> post.key to File(folder, "$place.jpg") }
                val done = AtomicInteger()
                val logos = coroutineScope {
                    val all = clients.map { client -> async { logo(client)?.let { read(context, listOf(it)) }?.let { client.id to it } } }
                    wanted.map { post -> async {
                        read(context, post.addresses())?.let { bitmap -> withContext(Dispatchers.IO) { files.getValue(post.key).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) } } }
                        printing = "Preparing picture ${done.incrementAndGet()} of ${wanted.size}…"
                    } }.awaitAll()
                    all.awaitAll().filterNotNull().toMap()
                }
                val paper = MonthlyPaper(now, looked, today, person.graph.fonts::typeface, { logos[it.id] }) { post -> files[post.key]?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) } }
                context.printPages(looked.fileName(clients), isPortrait = true, paper.sheets.size, paper::draw)
            } catch (_: IOException) { person.tell("There is not enough room on this phone to prepare the report.", isProblem = true)
            } finally { printing = null }
        }
    }

    private companion object { const val SIDE = 420 }
}

/** The name of the PDF, as the website writes it. */
internal fun ReportChoice.fileName(clients: List<ReportClient>): String {
    val time = if (period.isWeekly) period.label else period.month?.month?.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) ?: "All dates"
    return "${if (only == null) "Multi Client" else clients.firstOrNull()?.name ?: "Client"} and Viola Agency - $time".replace(Regex("[\\\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim()
}
