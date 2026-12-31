package com.violakrd.workspace.core

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink

/** How many megabytes the server takes of one file. An older server does not say it, and takes these. */
@Serializable
public data class ChatLimits(val photo: Int = 30, val video: Int = 300, val voice: Int = 20, val music: Int = 50, val file: Int = 100) {
    public fun most(kind: ChatMedia.Kind): Int = when (kind) {
        ChatMedia.Kind.Photo -> photo; ChatMedia.Kind.Video -> video; ChatMedia.Kind.Voice -> voice; ChatMedia.Kind.Music -> music; ChatMedia.Kind.File -> file
    }
    /** Why a file cannot be sent, or nothing when it can. */
    public fun refusal(kind: ChatMedia.Kind, bytes: Long): String? = if (bytes > most(kind).toLong() shl 20) "The file is larger than ${most(kind)} MB." else null
}

/** What the server says about files. */
@Serializable
public data class ChatFilesRule(
    val limits: ChatLimits = ChatLimits(),
    /** How many GB of the chats this person's phone may keep. */
    val phone: Int = 50,
)

/** A file cut into the parts in which it goes up. */
public class ChatParts(public val size: Long) {
    public val count: Int = ((size + ChatService.PART - 1) / ChatService.PART).toInt()
    public fun offset(part: Int): Long = part.toLong() * ChatService.PART
    public fun length(part: Int): Long = minOf(size - offset(part), ChatService.PART.toLong())
    public fun missing(have: Set<Int>): List<Int> = (0 until count).filter { it !in have }
    public fun received(have: Set<Int>): Long = have.sumOf { if (it in 0 until count) length(it) else 0L }
}

/** What the server has of a file that is on its way. */
@Serializable
public data class ChatUploaded(val received: Long = 0, val parts: List<Int> = emptyList())

/** A message with files on its way. It is written down, so that it goes on after the app was closed. */
@Serializable
public data class ChatOutgoing(
    val chat: String,
    val message: ChatMessage,
    /** The name under which each new file goes up. */
    val uploads: Map<String, String>,
    /** The same for the small picture of a big file. */
    val poster: String? = null,
    /** The server takes parts in any order and can say which it has. */
    val knowsParts: Boolean = false,
    /** The message stands on the server, and its file is still on its way. */
    val isPlaced: Boolean = false,
    /** Every part arrived. */
    val isWhole: Boolean = false,
) {
    /** The others see it before its file is there. */
    val waits: Boolean get() = knowsParts && message.media.singleOrNull()?.isBig == true

    public companion object {
        public fun of(chat: String, message: ChatMessage, knowsParts: Boolean): ChatOutgoing {
            val out = ChatOutgoing(chat, message, message.media.filter { it.source == null }.associate { it.id to ChatMessage.newId() }, knowsParts = knowsParts)
            return if (out.waits && message.media.single().preview?.startsWith("file:") == true) out.copy(poster = ChatMessage.newId()) else out
        }
    }
}

/** Only a file over 20 MB is worth being seen before it is there. */
public val ChatMedia.isBig: Boolean get() = source == null && bytes > 20L shl 20
/** Its file is not on the server yet. */
public val ChatMessage.isWaiting: Boolean get() = media.any { it.waiting != null }

/** Big files go one by one, and the rest stays together. The words and the answer go with the first message. */
public fun ChatMessage.apart(knowsParts: Boolean): List<ChatMessage> {
    if (!knowsParts || media.size < 2 || media.none { it.isBig }) return listOf(this)
    val (big, small) = media.partition { it.isBig }
    return (listOfNotNull(small.ifEmpty { null }) + big.map(::listOf)).mapIndexed { place, some ->
        if (place == 0) copy(media = some) else copy(id = ChatMessage.newId(), text = "", replyTo = null, media = some)
    }
}

/** Brings a message with its files to the server. Asked again it goes on where it stopped. */
public class ChatSender(private val server: ChatService, private val rest: suspend (Long) -> Unit = { delay(it) }) {
    private fun ChatMedia.file(): File? = runCatching { File(URI(address)) }.getOrNull()?.takeIf { it.length() > 0 }

    /** Until the message stands on the server: with its files, or with the small picture of a big one. [onPart] goes from 0 to 1. */
    public suspend fun place(out: ChatOutgoing, onPart: (Float) -> Unit): ChatMessage {
        val message = out.message
        if (out.waits) {
            message.media.single().file() ?: throw gone()
            val still = message.media.single().preview?.let { runCatching { File(URI(it)) }.getOrNull() }?.takeIf { it.length() > 0 }
            if (out.poster != null && still != null) upload(still, out.poster, true) { }
            return patiently { server.place(message, out.uploads.values.single(), out.poster.takeIf { still != null }, out.chat) }
        }
        val files = message.media.filter { it.source == null }.associate { it.id to (it.file() ?: throw gone()) }
        val all = files.values.sumOf { it.length() }.coerceAtLeast(1)
        var before = 0L
        val uploads = files.mapValues { (id, file) ->
            // An older server wants the parts one after the other, so a second try is a new file for it.
            val name = if (out.knowsParts) out.uploads.getValue(id) else ChatMessage.newId()
            upload(file, name, out.knowsParts) { onPart((before + it).toFloat() / all) }
            before += file.length()
            name
        }
        return patiently { server.send(message, uploads, out.chat) }
    }

    /** The parts of a big file whose message is there already. [onWhole] is told when the last one arrived. */
    public suspend fun fill(out: ChatOutgoing, onPercent: (Int) -> Unit, onWhole: suspend () -> Unit): ChatMessage {
        if (!out.isWhole) {
            val file = out.message.media.single().file() ?: throw gone()
            val size = file.length()
            var last = -1
            upload(file, out.uploads.values.single(), true) { sent -> (sent * 100 / size).toInt().let { if (it > last) { last = it; onPercent(it) } } }
            onWhole()
        }
        return patiently { server.ready(out.message.id, out.chat) }
    }

    /** One file for something else than a message, such as the picture of a group. The name under which the server has it. */
    public suspend fun sendAlone(media: ChatMedia, knowsParts: Boolean): String =
        ChatMessage.newId().also { upload(media.file() ?: throw gone(), it, knowsParts) { } }

    private suspend fun upload(file: File, name: String, knowsParts: Boolean, onBytes: (Long) -> Unit) {
        val size = file.length()
        val parts = ChatParts(size)
        // Twice, should the server have lost one meanwhile.
        repeat(if (knowsParts) 2 else 1) { turn ->
            val have = if (knowsParts) patiently { server.uploaded(name) }.parts.toMutableSet() else mutableSetOf()
            val missing = parts.missing(have)
            onBytes(parts.received(have))
            if (missing.isEmpty()) return
            for (part in missing) {
                val before = parts.received(have)
                patiently { server.sendPart(name, parts.offset(part), size, ChatFilePart(file, parts.offset(part), parts.length(part)) { onBytes(before + it) }) }
                have += part
                onBytes(parts.received(have))
            }
            if (turn == 0 && missing.size == parts.count) return
        }
    }

    /** The same message or part may be sent again, so one lost connection loses nothing. */
    private suspend fun <T> patiently(work: suspend () -> T): T {
        for (attempt in 1..3) {
            try { return work() } catch (_: WorkspaceError.Offline) {} catch (error: WorkspaceError.Server) { if (error.status < 500) throw error }
            rest(attempt * 1_000L)
        }
        return work()
    }

    private fun gone() = IOException("This file is not on this phone any more.")
}

/** A piece of a file, read while it is sent. */
internal class ChatFilePart(private val file: File, private val from: Long, private val length: Long, private val onBytes: (Long) -> Unit) : RequestBody() {
    override fun contentType(): MediaType = "application/octet-stream".toMediaType()
    override fun contentLength(): Long = length
    override fun writeTo(sink: BufferedSink) {
        val bytes = ByteArray(64 * 1024)
        RandomAccessFile(file, "r").use { open ->
            open.seek(from)
            var done = 0L
            while (done < length) {
                val count = open.read(bytes, 0, minOf(bytes.size.toLong(), length - done).toInt())
                if (count < 0) throw IOException("This file could not be read.")
                sink.write(bytes, 0, count)
                done += count
                onBytes(done)
            }
        }
    }
}

/** How much the phone of each person may keep, in GB. */
@Serializable
internal class ChatPhones(val people: List<Row> = emptyList()) { @Serializable internal class Row(val id: Int, val gb: Int) }

/** What a big file says about itself before it is there. */
internal fun ChatMessage.waitingBody(upload: String, poster: String?): JsonObject {
    val one = media.single()
    val more = listOfNotNull("waiting" to JsonPrimitive(true), "size" to JsonPrimitive(one.bytes), poster?.let { "poster" to JsonPrimitive(it) }, one.width?.let { "width" to JsonPrimitive(it) }, one.height?.let { "height" to JsonPrimitive(it) })
    val body = body(mapOf(one.id to upload))
    val media = (body.getValue("media") as kotlinx.serialization.json.JsonArray).single() as JsonObject
    return JsonObject(body + ("media" to kotlinx.serialization.json.JsonArray(listOf(JsonObject(media + more)))))
}
