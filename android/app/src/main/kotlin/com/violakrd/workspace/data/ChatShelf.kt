package com.violakrd.workspace.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.violakrd.workspace.core.*
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** The server has the file and cannot give it now, or did not answer. */
class NotNow(words: String = WORDS) : IOException(words) { companion object { const val WORDS = "Not available right now. Try again." } }

/** Under which name the phone keeps a file: the server's once it has one. */
val ChatMedia.shelfKey: String get() = source ?: id

/**
 * The files of the chats on this phone: what was sent, opened or brought ahead. They lie in one lasting folder for each
 * person, outside the phone's own backup, up to the limit that an administrator gave them. Used on the main thread; only
 * the bytes are moved beside it.
 */
@Stable
class ChatShelf(private val context: Context, private val client: OkHttpClient, private val resolve: (String) -> HttpUrl?, private val settings: Settings) {
    @Serializable
    private class Index(val files: List<KeptFile> = emptyList(), val gone: List<String> = emptyList())

    private val root = context.noBackupFilesDir.resolve(FOLDER)
    private val scope = MainScope()
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private var person = 0
    internal var folder: File = root.resolve("0")
        private set
    private val files = mutableStateMapOf<String, KeptFile>()
    /** Percent of what is on its way to this phone. */
    private val coming = mutableStateMapOf<String, Int>()
    private val jobs = mutableMapOf<String, Job>()
    private val calls = ConcurrentHashMap<String, Call>()
    /** What left this phone does not come back by itself. */
    private val gone = LinkedHashSet<String>()
    private val parts = ConcurrentHashMap<String, PartFile>()
    /** What a player reads now, by its address on the server. */
    private val streams = ConcurrentHashMap<String, () -> PartFile?>()
    private val playing = mutableMapOf<String, String>()
    private val turns = Semaphore(2)
    private var saving: Job? = null
    /** Told when files left, as messages that were just sent still point to them. */
    var onGone: (Set<String>) -> Unit = {}
    /** How much is free on the phone, and what its connection allows. Tests say it themselves. */
    internal var free: () -> Long = { root.apply { mkdirs() }.usableSpace }
    internal var isWifi: () -> Boolean = { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false }
    internal var saves: () -> Boolean = { context.savesData || context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }

    /** In GB, as the server said last. */
    var limit: Int by mutableIntStateOf(ChatFilesRule().phone)
        private set
    private val most: Long get() = limit.toLong() shl 30
    val usage: ChatUsage get() = ChatUsage(files.values.toList())

    // Whose files these are

    fun enter(id: Int) {
        if (person == id) return
        if (person != 0) forget()
        person = id; folder = root.resolve("$id")
        val index = runCatching { WorkspaceJson.decodeFromString(Index.serializer(), folder.resolve(INDEX).readText()) }.getOrNull() ?: Index()
        index.files.associateByTo(files) { it.id }; gone += index.gone
        limit = settings.chatLimit
        val known = files.values.mapTo(mutableSetOf()) { it.place }
        scope.launch(disk) {
            // Sounds were kept in the cache before.
            context.cacheDir.resolve("chat-sound").deleteRecursively()
            val old = System.currentTimeMillis() - 2 * 24 * 3_600_000L
            folder.listFiles { one -> one.isDirectory && one.name !in known && one.lastModified() < old }?.forEach { it.deleteRecursively() }
        }
        tidy()
    }

    /** Somebody signed out: nothing of the chats stays. */
    fun leave() { forget(); root.deleteRecursively() }
    private fun forget() {
        saving?.cancel(); saving = null
        jobs.keys.toList().forEach(::halt); streams.clear(); playing.clear()
        parts.values.forEach { it.close() }; parts.clear(); files.clear(); gone.clear()
        person = 0
    }

    fun allow(gb: Int) { if (gb == limit || gb < 1) return; limit = gb; settings.chatLimit = gb; tidy() }

    var keep: KeepMedia
        get() = settings.keepMedia
        set(value) { settings.keepMedia = value; tidy() }

    private fun save() {
        if (saving?.isActive == true || person == 0) return
        val into = folder
        saving = scope.launch {
            delay(200)
            val index = Index(files.values.toList(), gone.toList())
            saving = null
            withContext(disk) { runCatching { into.mkdirs(); val fresh = into.resolve("$INDEX.new"); fresh.writeText(WorkspaceJson.encodeToString(Index.serializer(), index)); fresh.renameTo(into.resolve(INDEX)) } }
        }
    }

    // What is here

    private fun KeptFile.file() = folder.resolve(place).resolve(name)
    /** The whole file, when it is on this phone. */
    fun here(media: ChatMedia): File? = files[media.shelfKey]?.takeIf { it.isWhole }?.file() ?: if (media.isHere) runCatching { File(URI(media.address)) }.getOrNull() else null
    fun isHere(media: ChatMedia): Boolean = media.isHere || files[media.shelfKey]?.isWhole == true
    /** How far it is on its way to this phone, or nothing when it is not. */
    fun coming(media: ChatMedia): Int? = coming[media.shelfKey]
    /** Whoever opens a file keeps it longer. */
    fun opened(media: ChatMedia) { files[media.shelfKey]?.let { files[it.id] = it.copy(opened = System.currentTimeMillis()); save() } }

    /** A file that is about to be sent moves in here, so it stays after it was sent and nobody loads it a second time. */
    fun adopt(media: ChatMedia, chat: String): ChatMedia {
        if (media.source != null || !media.isHere || media.id in files) return media
        val from = here(media)?.takeIf { it.exists() } ?: return media
        val place = ChatMessage.newId(); val into = folder.resolve(place).apply { mkdirs() }
        fun move(file: File, name: String): File? { val to = into.resolve(name); return if (file.renameTo(to)) to else runCatching { file.copyTo(to, true).also { file.delete() } }.getOrNull() }
        val name = from.name
        val file = move(from, name) ?: return media
        val still = media.preview?.takeIf { it.startsWith("file:") }?.let { runCatching { File(URI(it)) }.getOrNull() }?.takeIf { it.exists() }?.let { move(it, "preview-of-this.jpg") }
        files[media.id] = KeptFile(media.id, chat, media.kind, file.length(), place, name, System.currentTimeMillis(), isUnsent = true)
        save()
        return media.copy(address = Uri.fromFile(file).toString(), preview = still?.let { Uri.fromFile(it).toString() } ?: media.preview)
    }

    /** The server gave each file its own name. While the file is [isStillGoing] up it may not leave. */
    fun sent(before: List<ChatMedia>, now: List<ChatMedia>, isStillGoing: Boolean) {
        if (before.size != now.size) return
        for ((old, new) in before zip now) { val one = files.remove(old.id) ?: files.remove(new.id) ?: continue; files[new.id] = one.copy(id = new.id, isUnsent = isStillGoing) }
        save()
        if (!isStillGoing) tidy()
    }

    // Room

    private val held: Set<String> get() = jobs.keys + playing.values
    /** The files opened longest ago make room. */
    fun tidy(needed: Long = 0) = remove(ChatKeeping.leaving(files.values.toList(), most, free(), needed, settings.keepMedia, System.currentTimeMillis(), held))
    private fun hasRoom(needed: Long) = ChatKeeping.hasRoom(files.values.toList(), most, free(), needed, held)
    fun hasRoom(media: ChatMedia): Boolean = hasRoom((media.bytes - (files[media.shelfKey]?.bytes ?: 0)).coerceAtLeast(0))

    /** Of one chat, or of all. What is sent or played now stays. */
    fun clear(chat: String? = null) = remove(files.values.filter { (chat == null || it.chat == chat) && !it.isUnsent && it.id !in playing.values }.map { it.id })

    fun remove(ids: List<String>) {
        if (ids.isEmpty()) return
        val left = ids.mapNotNull { id ->
            halt(id)
            parts.remove(id)?.close()
            files.remove(id)
        }
        if (left.isEmpty()) return
        gone += left.map { it.id }
        while (gone.size > 4_000) gone.remove(gone.first())
        onGone(left.mapTo(mutableSetOf()) { it.id })
        val from = folder
        scope.launch(disk) { left.forEach { from.resolve(it.place).deleteRecursively() } }
        save()
    }

    // To this phone

    /** What a new message or a new page holds comes by itself, as far as the connection and the room allow it. */
    fun bring(messages: List<ChatMessage>, chat: String) {
        val isWifi = isWifi(); val saves = saves()
        for (one in messages.asReversed()) for (media in one.media) {
            val key = media.shelfKey
            if (media.waiting != null || media.isHere || media.source == null || key in gone || key in jobs || files[key]?.isWhole == true) continue
            if (ChatKeeping.comesByItself(media.kind, media.bytes, isWifi, saves) && hasRoom(media)) load(media, chat, isTap = false)
        }
    }

    /** [then] hears that it is here, or why not. What came before a stop stays, and the next time it goes on from there. */
    fun load(media: ChatMedia, chat: String, isTap: Boolean = true, then: (IOException?) -> Unit = {}) {
        val key = media.shelfKey
        if (isHere(media)) return then(null)
        if (key in jobs) return
        if (!hasRoom(media)) return then(IOException("There is not enough space on this phone."))
        val address = resolve(media.address) ?: return then(NotNow())
        gone.remove(key)
        val entry = entry(media, chat)
        coming[key] = parts[key]?.percent ?: percent(entry.bytes, entry.size)
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                if (isTap) fetch(key, address) else turns.withPermit { fetch(key, address) }
                settle(key)
                then(null)
            } catch (stopped: CancellationException) { settle(key); throw stopped } catch (error: IOException) { settle(key); then(error) } finally {
                if (jobs[key] === coroutineContext.job) { jobs.remove(key); coming.remove(key) }
            }
        }
        jobs[key] = job
        tidy((media.bytes - entry.bytes).coerceAtLeast(0))
        job.start()
    }
    fun stop(media: ChatMedia) = halt(media.shelfKey)
    private fun halt(key: String) { jobs.remove(key)?.cancel(); calls.remove(key)?.cancel(); coming.remove(key) }

    private fun percent(done: Long, size: Long) = if (size <= 0) 0 else (done * 100 / size).toInt().coerceIn(0, 100)
    private fun entry(media: ChatMedia, chat: String): KeptFile = files.getOrPut(media.shelfKey) {
        val end = when (media.kind) { ChatMedia.Kind.Photo -> "photo.jpg"; ChatMedia.Kind.Video -> "video.mp4"; ChatMedia.Kind.Voice -> "voice.m4a"; else -> "file" }
        val name = (media.name?.takeIf { '.' in it || media.kind == ChatMedia.Kind.File } ?: end).replace(Regex("[/\\\\\\p{Cntrl}]"), "_").trim('.', ' ').ifEmpty { end }.takeLast(120)
        KeptFile(media.shelfKey, chat, media.kind, 0, ChatMessage.newId(), name, System.currentTimeMillis(), media.bytes, isWhole = false).also { save() }
    }
    /** Writes down how much of it is here now. */
    private fun settle(key: String) {
        val one = files[key]?.takeIf { !it.isWhole } ?: return
        val part = parts[key]
        if (part == null || part.loaded == 0L) { if (one.bytes == 0L && key !in playing.values) files.remove(key); return save() }
        files[key] = one.copy(bytes = part.loaded, size = part.size, isWhole = part.isWhole)
        // Its marks stay: a player may still have it open in pieces.
        if (part.isWhole) part.close()
        save()
    }
    private fun marks(one: KeptFile) = folder.resolve(one.place).resolve(".marks")
    /** The file with its gaps. Of another [size] than was thought it begins anew. */
    private fun part(one: KeptFile, size: Long): PartFile? = if (size <= 0) null else parts.compute(one.id) { _, had -> if (had?.size == size) had else { had?.close(); one.file().parentFile?.mkdirs(); PartFile(one.file(), marks(one), size) } }

    private suspend fun fetch(key: String, address: HttpUrl) {
        val one = files[key] ?: return
        withContext(Dispatchers.IO) {
            var part = part(one, one.size)
            var isSecond = false
            while (true) {
                ensureActive()
                val gap = if (part == null) null else part.gap() ?: return@withContext
                val from = gap?.first ?: 0
                val call = client.newCall(Request.Builder().url(address).header("Accept-Encoding", "identity").header("Range", "bytes=$from-${gap?.last ?: ""}").build())
                calls[key] = call
                try {
                    val answer = try { call.execute() } catch (_: IOException) { ensureActive(); throw NotNow() }
                    answer.use {
                        if (!answer.isSuccessful) throw answer.refusal()
                        val size = answer.size()
                        if (size <= 0 || answer.header("Content-Type")?.startsWith("text/html") == true && size != one.size) throw NotNow()
                        val isOther = part != null && part!!.size != size
                        val now = if (part?.size == size) part!! else part(one, size)!!.also { part = it }
                        // A server that knows no pieces begins at the start.
                        val at = if (answer.code == 206) from else 0
                        // It is another size than was thought: once more, for all of it.
                        if (isOther && answer.code == 206 && !isSecond) { isSecond = true; return@use }
                        var done = 0L
                        now.writer(at).use { into ->
                            val bytes = ByteArray(64 * 1024); val stream = answer.body.byteStream()
                            while (true) {
                                val count = try { stream.read(bytes) } catch (_: IOException) { ensureActive(); if (done == 0L) throw NotNow(); break }
                                if (count < 0) break
                                ensureActive()
                                into.write(bytes, 0, count); done += count
                                if (coming[key].let { it != null && it != now.percent }) coming[key] = now.percent
                            }
                        }
                        if (now.gap(at)?.first == at) throw NotNow()
                    }
                } finally { calls.remove(key, call) }
            }
        }
    }

    // While it loads

    /** Where a player reads it from. It begins at once; what it brings stays here. [who] plays one at a time. */
    fun play(media: ChatMedia, chat: String?, who: String): String? {
        rest(who)
        here(media)?.takeIf { it.exists() }?.let { file ->
            files[media.shelfKey]?.let { playing[who] = it.id }
            opened(media)
            return Uri.fromFile(file).toString()
        }
        val key = media.shelfKey
        val address = resolve(media.address)?.toString() ?: return null
        gone.remove(key)
        if (chat != null && media.source != null && media.bytes > 0 && hasRoom(media)) {
            val one = entry(media, chat)
            playing[who] = key
            tidy((media.bytes - one.bytes).coerceAtLeast(0))
            streams[address] = { part(one, parts[key]?.size ?: one.size) }
            opened(media)
        } else streams.remove(address)
        return address
    }
    fun rest(who: String) { playing.remove(who)?.let(::settle) }

    @get:OptIn(UnstableApi::class)
    val source: DataSource.Factory get() = DataSource.Factory { DefaultDataSource(context, ShelfSource(streams, client)) }

    internal companion object { const val FOLDER = "chat-files"; private const val INDEX = "index.json" }
}

private fun Response.size(): Long = header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: if (code == 200) body.contentLength() else -1
private fun Response.refusal(): IOException {
    val words = runCatching { WorkspaceJson.parseToJsonElement(peekBody(4_096).string()).jsonObject["message"]!!.jsonPrimitive.content }.getOrNull()
    return if (code >= 500) NotNow(words ?: NotNow.WORDS) else IOException(words ?: "This file could not be opened.")
}

/** Reads what is on the phone, and fills each gap from the server. */
@OptIn(UnstableApi::class)
private class ShelfSource(private val streams: Map<String, () -> PartFile?>, client: OkHttpClient) : BaseDataSource(true) {
    private val net = OkHttpDataSource.Factory(client).createDataSource()
    private var spec: DataSpec? = null
    private var part: PartFile? = null
    private var into: PartFile.Writer? = null
    private var isOnNet = false
    /** An end is told only after a beginning, or the player takes a refusal for a fault of its own and does not try again. */
    private var isTold = false
    private var at = 0L
    private var left = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        spec = dataSpec; at = dataSpec.position
        val here = streams[dataSpec.uri.toString()]?.invoke()?.takeIf { at < it.size }
        part = here
        if (here == null) { left = net.open(dataSpec); isOnNet = true } else {
            left = if (dataSpec.length != C.LENGTH_UNSET.toLong()) minOf(dataSpec.length, here.size - at) else here.size - at
            if (here.readable(at) == 0L) reach(here)
        }
        isTold = true; transferStarted(dataSpec)
        return left
    }

    private fun reach(here: PartFile) {
        rest()
        val gap = here.gap(at) ?: return
        net.open(spec!!.buildUpon().setPosition(at).setLength(gap.last + 1 - at).build())
        isOnNet = true
        val heads = net.responseHeaders
        val size = (heads["Content-Range"] ?: heads["content-range"])?.firstOrNull()?.substringAfterLast('/')?.toLongOrNull()
        // Something else than was thought lies there. It is played, and not kept.
        if (size == null || size == here.size) into = here.writer(at)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left == 0L) return C.RESULT_END_OF_INPUT
        val here = part
        val most = if (left == C.LENGTH_UNSET.toLong()) length else minOf(length.toLong(), left).toInt()
        var count = 0
        if (here != null && !isOnNet) { count = here.read(at, buffer, offset, most); if (count == 0) reach(here) }
        if (count == 0) {
            count = net.read(buffer, offset, most)
            if (count > 0) into?.write(buffer, offset, count)
            if (count < 0 && here != null) {
                rest()
                // The piece is over; the next one is on the phone or comes now.
                count = here.read(at, buffer, offset, most)
                if (count == 0) { reach(here); count = net.read(buffer, offset, most); if (count > 0) into?.write(buffer, offset, count) }
            }
        }
        if (count < 0) return C.RESULT_END_OF_INPUT
        at += count; if (left != C.LENGTH_UNSET.toLong()) left -= count
        bytesTransferred(count)
        return count
    }

    private fun rest() { into?.close(); into = null; if (isOnNet) { isOnNet = false; net.close() } }
    override fun getUri(): Uri? = spec?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = net.responseHeaders
    override fun close() { try { rest() } finally { spec = null; part = null; if (isTold) { isTold = false; transferEnded() } } }
}
