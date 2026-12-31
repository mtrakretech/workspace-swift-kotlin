package com.violakrd.workspace.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.violakrd.workspace.MainActivity
import com.violakrd.workspace.R
import com.violakrd.workspace.ViolaApp
import com.violakrd.workspace.core.*
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

/**
 * Messages with files on their way to the server. They are written down, so they go on after a lost connection or a closed
 * app: the phone's own work manager opens this again. Runs on the main thread, like the chats.
 */
@Stable
class ChatOutbox(private val context: Context, private val server: ChatService, private val shelf: ChatShelf, private val pages: SavedPages) {
    sealed interface News { val chat: String }
    /** The message stands on the server, or its file has arrived. */
    class There(override val chat: String, val message: ChatMessage) : News
    /** It was never sent. */
    class Failed(override val chat: String, val id: String, val words: String) : News
    /** The message stands there and its file will not come. */
    class Broken(override val chat: String, val id: String, val words: String) : News

    private val scope = MainScope()
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val sender = ChatSender(server)
    private var person = 0
    private val items = linkedMapOf<String, ChatOutgoing>()
    private val places = mutableMapOf<String, Pair<Job, CompletableDeferred<Result<ChatMessage?>>>>()
    private val fills = mutableMapOf<String, Job>()
    /** One message after the other in each chat, and one big file at a time. */
    private val turns = mutableMapOf<String, Mutex>()
    private val filling = Mutex()
    /** Somebody waits for these and says themselves what went wrong. */
    private val awaited = mutableSetOf<String>()
    /** Percent of the big files, as this phone knows it. */
    val percent = mutableStateMapOf<String, Int>()
    val news = MutableSharedFlow<News>(extraBufferCapacity = 256)

    val ids: Set<String> get() = items.keys.toSet()
    /** Worth a notice: a small file is gone before anybody could read it. */
    internal val isBig: Boolean get() = items.values.sumOf { out -> out.message.media.sumOf { if (it.source == null) it.bytes else 0 } } > 20L shl 20
    internal val count: Int get() = items.size
    /** Over all files together. */
    internal val progress: Int get() {
        val all = items.values.associate { out -> out.message.id to out.message.media.sumOf { it.bytes } }
        return all.values.sum().let { sum -> if (sum == 0L) 0 else (all.entries.sumOf { (id, bytes) -> bytes / 100.0 * (percent[id] ?: 0) } * 100 / sum).toInt().coerceIn(0, 100) }
    }

    fun enter(id: Int) {
        if (person == id) return
        if (person != 0) forget()
        person = id
        val kept = runCatching { WorkspaceJson.decodeFromString(all, shelf.folder.resolve(FILE).readText()) }.getOrNull().orEmpty()
        kept.associateByTo(items) { it.message.id }
        if (items.isNotEmpty()) { hold(); goOn() }
    }

    fun leave() { forget(); runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK) } }
    private fun forget() { ids.forEach(::drop); person = 0 }

    private suspend fun save() {
        val now = items.values.toList(); val into = shelf.folder
        withContext(disk) { runCatching { into.mkdirs(); val fresh = into.resolve("$FILE.new"); fresh.writeText(WorkspaceJson.encodeToString(all, now)); fresh.renameTo(into.resolve(FILE)) } }
    }

    /** Waits until the message stands on the server. Null when it was taken back. Without a connection it stays here and goes on later. */
    suspend fun place(message: ChatMessage, chat: String, knowsParts: Boolean): ChatMessage? {
        val id = message.id
        if (id !in items) { items[id] = ChatOutgoing.of(chat, message, knowsParts); save(); hold() }
        awaited += id
        try { return start(id).await().getOrThrow() } finally { awaited -= id }
    }

    /** Everything that waits is tried again. */
    fun goOn() { for ((id, out) in items.toMap()) if (out.isPlaced) fill(id) else start(id) }

    /** For the work manager. False when something is left for later. */
    internal suspend fun run(): Boolean = withContext(Dispatchers.Main.immediate) {
        if (person == 0) { val account = pages.read("account", Account.serializer()) ?: return@withContext true; shelf.enter(account.id); enter(account.id) }
        while (items.isNotEmpty()) {
            val before = items.toMap()
            goOn()
            (places.values.map { it.first } + fills.values).joinAll()
            if (items == before) return@withContext false
        }
        true
    }

    /** Taken back by the one who wrote it, or deleted by somebody else. */
    fun cancel(ids: Set<String>) {
        val known = ids.filter { it in items }
        known.forEach(::drop)
        if (known.isNotEmpty()) scope.launch { save() }
    }
    private fun drop(id: String) {
        items.remove(id); percent.remove(id)
        places.remove(id)?.let { (job, answer) -> answer.complete(Result.success(null)); job.cancel() }
        fills.remove(id)?.cancel()
    }

    private fun start(id: String): CompletableDeferred<Result<ChatMessage?>> {
        places[id]?.let { return it.second }
        val answer = CompletableDeferred<Result<ChatMessage?>>()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val chat = items[id]?.chat ?: return@launch
            val result = turns.getOrPut(chat) { Mutex() }.withLock { runCatching { placed(id) } }
            result.exceptionOrNull()?.let { if (it !is IOException) throw it }
            places.remove(id)
            answer.complete(result)
        }
        places[id] = job to answer
        job.start()
        return answer
    }

    private suspend fun placed(id: String): ChatMessage? {
        val out = items[id] ?: return null
        try {
            val message = sender.place(out) { }
            if (id !in items) return null
            val isGoing = out.waits && message.isWaiting
            if (isGoing) items[id] = out.copy(isPlaced = true) else items.remove(id)
            shelf.sent(out.message.media, message.media, isGoing)
            save()
            news.tryEmit(There(out.chat, message))
            if (isGoing) fill(id)
            return message
        } catch (error: WorkspaceError.Offline) { throw error } catch (error: IOException) {
            items.remove(id); save()
            if (id !in awaited) news.tryEmit(Failed(out.chat, id, error.message.orEmpty()))
            throw error
        }
    }

    private fun fill(id: String) {
        if (id in fills) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            filling.withLock {
                val out = items[id] ?: return@withLock
                try {
                    val message = sender.fill(out, { percent[id] = it }) { items[id]?.let { items[id] = it.copy(isWhole = true); save() } }
                    end(id)
                    shelf.sent(message.media, message.media, isStillGoing = false)
                    news.tryEmit(There(out.chat, message))
                } catch (_: WorkspaceError.Offline) {} catch (_: WorkspaceError.SignedOut) {} catch (error: IOException) {
                    if (error is WorkspaceError.Server && error.status >= 500) return@withLock
                    end(id)
                    news.tryEmit(Broken(out.chat, id, error.message.orEmpty()))
                }
            }
            fills.remove(id)
        }
        fills[id] = job
        job.start()
    }
    private suspend fun end(id: String) { items.remove(id); percent.remove(id); save() }

    /** From here on it goes on also when the app is closed. */
    private fun hold() {
        runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK, ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<ChatSendWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS).build(),
            )
        }
    }

    private companion object { const val WORK = "chat-sending"; const val FILE = "outbox.json"; val all = ListSerializer(ChatOutgoing.serializer()) }
}

/** Keeps the app alive while files are sent. For big ones a quiet notice says how far they are. */
class ChatSendWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = coroutineScope {
        val outbox = (applicationContext as ViolaApp).graph.outbox
        val telling = launch(Dispatchers.Main) {
            var said = -1
            while (true) {
                // The phone may forbid it when the app is not on the screen. The files then go on for as long as it lets them.
                if (outbox.isBig && outbox.progress != said) { said = outbox.progress; runCatching { setForeground(notice(outbox.count, said)) } }
                delay(1_000)
            }
        }
        try { if (outbox.run()) Result.success() else Result.retry() } finally { telling.cancel() }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = notice(1, 0)

    private fun notice(count: Int, percent: Int): ForegroundInfo {
        if (Build.VERSION.SDK_INT >= 26) NotificationManagerCompat.from(applicationContext).createNotificationChannel(NotificationChannel(CHANNEL, "Sending files", NotificationManager.IMPORTANCE_LOW))
        val open = Intent(applicationContext, MainActivity::class.java).setAction("sending").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val note = NotificationCompat.Builder(applicationContext, CHANNEL).setSmallIcon(R.drawable.ic_notification).setColor(0xFFF4E8BE.toInt())
            .setContentTitle(if (count > 1) "Sending $count files" else "Sending a file").setContentText("$percent%").setProgress(100, percent, percent == 0)
            .setOngoing(true).setOnlyAlertOnce(true).setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(PendingIntent.getActivity(applicationContext, ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(ID, note)
    }

    private companion object { const val ID = 74; const val CHANNEL = "chat-sending" }
}
