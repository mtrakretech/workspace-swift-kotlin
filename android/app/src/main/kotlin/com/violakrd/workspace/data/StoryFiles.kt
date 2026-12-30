package com.violakrd.workspace.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.work.*
import com.violakrd.workspace.ViolaApp
import com.violakrd.workspace.core.StoryAhead
import com.violakrd.workspace.core.WorkspaceHttp
import com.violakrd.workspace.core.WorkspaceJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Pictures and films of stories that are already on the phone, so a story opens without waiting. The server's silent
 * message brings a ticket for the new ones, and the player fetches the next films while one is watched.
 */
class StoryFiles(private val context: Context, private val http: WorkspaceHttp, patient: OkHttpClient) {
    private val folder = context.noBackupFilesDir.resolve("stories")
    // The ticket belongs to our own address and must not travel on to another one.
    private val direct = patient.newBuilder().followRedirects(false).followSslRedirects(false).build()

    private fun file(path: String) = folder.resolve(MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).joinToString("") { "%02x".format(it) })
    private fun network(path: String) = http.site.resolve("clients-calendar/workspace/$path")!!

    /** Where a file of a story is read from: the phone when it is here, else the server. */
    fun address(path: String, again: Boolean = false): String {
        val here = file(path)
        // What could not be read is asked for once more, and then not from the copy on the phone.
        return if (!again && here.exists()) Uri.fromFile(here).toString() else network(path).let { if (again) it.newBuilder().addQueryParameter("again", "1").build() else it }.toString()
    }

    /** A push message says that there is something new. The work waits for a connection and outlives the app. */
    fun arrived(ticket: String) {
        val work = OneTimeWorkRequestBuilder<StoryWorker>().setInputData(workDataOf("ticket" to ticket))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, work)
    }

    /** Throws when the connection was lost: what is complete stays, and the rest is tried again. */
    suspend fun loadAhead(ticket: String): Unit = withContext(Dispatchers.IO) {
        val text = ask("stories/ahead/phone", ticket)?.use { it.body.string() } ?: return@withContext
        // The host's check page is not a list; the next message brings another chance.
        val list = try { WorkspaceJson.decodeFromString(StoryAhead.serializer(), text) } catch (_: SerializationException) { return@withContext }
        folder.mkdirs()
        val data = context.getSystemService(ConnectivityManager::class.java)
        // Films wait for Wi-Fi or for the person. Pictures and short films come over mobile data too, unless the phone saves it.
        val most = when { context.savesData -> 0L; data?.isActiveNetworkMetered == true -> SMALL; else -> ONE }
        val names = list.files.map { file(it.path).name }.toSet()
        // Deleted, over, or not shared with this person any more.
        folder.listFiles()?.filter { it.name !in names }?.forEach { it.delete() }
        for (one in list.files) {
            coroutineContext.ensureActive()
            if (most == 0L) return@withContext
            if (file(one.path).exists()) continue
            save(one.path, ask(one.path.replaceFirst("stories/", "stories/ahead/"), ticket) ?: continue, size(), most)
        }
    }

    /** The next film, while the one on the screen has enough. */
    suspend fun keep(path: String): Unit = withContext(Dispatchers.IO) {
        if (file(path).exists()) return@withContext
        folder.mkdirs()
        // The oldest make room.
        val old = folder.listFiles().orEmpty().sortedBy { it.lastModified() }.toMutableList()
        while (old.sumOf { it.length() } > ALL - ONE) old.removeAt(0).delete()
        try { ask(path, null)?.let { save(path, it, size()) } } catch (_: IOException) { /* It comes while it is watched. */ }
    }

    private fun size() = folder.listFiles()?.sumOf { it.length() } ?: 0

    private suspend fun save(path: String, answer: Response, taken: Long, most: Long = ONE) = answer.use {
        val length = answer.body.contentLength()
        if (length > most || length > ALL - taken) return@use
        val part = File(file(path).path + ".part")
        try {
            var done = 0L
            part.outputStream().use { out ->
                val stream = answer.body.byteStream()
                val bytes = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = stream.read(bytes)
                    if (count < 0) break
                    out.write(bytes, 0, count)
                    done += count
                    if (done > most) return@use
                }
            }
            if (length >= 0 && done != length) throw IOException("Incomplete")
            part.renameTo(file(path))
        } finally {
            part.delete()
        }
    }

    /** Null when it is refused or gone, and asking again would not help. */
    private fun ask(path: String, ticket: String?): Response? {
        val request = Request.Builder().url(network(path)).header("Accept-Encoding", "identity").apply { if (ticket != null) header("X-Story-Ticket", ticket) }.build()
        val answer = direct.newCall(request).execute()
        if (answer.code == 200 && answer.header("Content-Type")?.startsWith("text/html") != true) return answer
        answer.close()
        if (answer.code == 429 || answer.code >= 500) throw IOException("${answer.code}")
        return null
    }

    /** Signed out. */
    fun clear() {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK) }
        folder.deleteRecursively()
    }

    internal companion object {
        const val WORK = "stories"
        const val SMALL = 8L * 1024 * 1024
        const val ONE = 40L * 1024 * 1024
        const val ALL = 200L * 1024 * 1024
    }
}

class StoryWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        (applicationContext as ViolaApp).graph.stories.loadAhead(inputData.getString("ticket").orEmpty())
        Result.success()
    } catch (_: IOException) {
        if (runAttemptCount < 5) Result.retry() else Result.failure()
    }
}
