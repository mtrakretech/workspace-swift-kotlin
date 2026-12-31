package com.violakrd.workspace.core

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.util.BitSet
import kotlinx.serialization.Serializable

/** A file of the chats that lies on this phone, whole or in part. */
@Serializable
public data class KeptFile(
    /** The server's name of it, or the phone's own while it was not sent yet. */
    val id: String,
    val chat: String,
    val kind: ChatMedia.Kind,
    /** What it takes on this phone. */
    val bytes: Long,
    /** The folder it lies in, and its name there. */
    val place: String = id,
    val name: String = "file",
    /** When it was last opened, in milliseconds. */
    val opened: Long = 0,
    /** How big it is when it is whole. */
    val size: Long = bytes,
    val isWhole: Boolean = true,
    /** This is the only copy: it was not sent yet. */
    val isUnsent: Boolean = false,
)

/** How long a file stays on the phone after it was last opened. */
public enum class KeepMedia(public val title: String, internal val days: Int?) { Week("1 week", 7), Month("1 month", 30), Always("Always", null) }

/** Which files of the chats come to the phone by themselves, and which leave it. */
public object ChatKeeping {
    /** This much of the phone stays free, whatever a person may keep. */
    public const val FREE: Long = 5L shl 30
    /** The biggest file that comes without a tap. */
    private const val SMALL = 200L shl 20

    /**
     * What has to go, the one opened longest ago first. [most] is what may be kept, [free] what is left on the phone and
     * [needed] what comes next. What is [held], as it is sent or played, stays.
     */
    public fun leaving(files: List<KeptFile>, most: Long, free: Long, needed: Long = 0, keep: KeepMedia = KeepMedia.Always, now: Long = 0, held: Set<String>): List<String> {
        var all = files.sumOf { it.bytes }; var left = free
        val end = keep.days?.let { now - it * 86_400_000L } ?: Long.MIN_VALUE
        return files.filter { it.id !in held && !it.isUnsent }.sortedBy { it.opened }.filter { one ->
            (one.opened < end || all + needed > most || left - needed < FREE).also { if (it) { all -= one.bytes; left += one.bytes } }
        }.map { it.id }
    }

    /** Whether there is room for one more, once the oldest have left. */
    public fun hasRoom(files: List<KeptFile>, most: Long, free: Long, needed: Long, held: Set<String> = emptySet()): Boolean {
        val gone = leaving(files, most, free, needed, held = held).toSet()
        val freed = files.sumOf { if (it.id in gone) it.bytes else 0 }
        return files.sumOf { it.bytes } - freed + needed <= most && free + freed - needed >= FREE
    }

    /** [saves] is set while the phone saves data or battery. */
    public fun comesByItself(kind: ChatMedia.Kind, bytes: Long, isWifi: Boolean, saves: Boolean): Boolean = when {
        saves -> kind == ChatMedia.Kind.Voice
        kind == ChatMedia.Kind.Photo || kind == ChatMedia.Kind.Voice -> true
        else -> isWifi && bytes <= SMALL
    }
}

/** What the files of the chats take on this phone, by kind and by chat. */
public class ChatUsage(files: List<KeptFile>) {
    public enum class Part { Photos, Videos, Voices, Files }

    private val ChatMedia.Kind.part get() = when (this) { ChatMedia.Kind.Photo -> Part.Photos; ChatMedia.Kind.Video -> Part.Videos; ChatMedia.Kind.Voice -> Part.Voices; else -> Part.Files }
    public val all: Long = files.sumOf { it.bytes }
    public val parts: List<Pair<Part, Long>> = Part.entries.map { part -> part to files.sumOf { if (it.kind.part == part) it.bytes else 0 } }
    /** Each chat with files, the largest first. */
    public val chats: List<Pair<String, Long>> = files.groupBy { it.chat }.map { (chat, some) -> chat to some.sumOf { it.bytes } }.filter { it.second > 0 }.sortedByDescending { it.second }
    public fun share(bytes: Long): String = if (all == 0L) "0%" else "${Math.round(bytes * 100.0 / all)}%"
}

/**
 * A file that comes in pieces, in any order: a film is played from what is here while the rest is loading. [marks] says
 * which blocks are here, also after the app was closed.
 */
public class PartFile(public val file: File, private val marks: File, public val size: Long) : Closeable {
    private val count = ((size + BLOCK - 1) / BLOCK).toInt()
    private val here = BitSet(count)
    private var reader: RandomAccessFile? = null

    init {
        val known = runCatching { marks.readBytes() }.getOrNull()
        // The first eight bytes are the size, so marks of another file count for nothing.
        if (known != null && known.size >= 8 && file.exists() && java.nio.ByteBuffer.wrap(known).long == size) here.or(BitSet.valueOf(known.copyOfRange(8, known.size)))
        else { marks.delete(); file.delete() }
    }

    private fun end(block: Int) = minOf(size, (block + 1L) * BLOCK)
    public val isWhole: Boolean get() = synchronized(here) { here.cardinality() == count }
    public val loaded: Long get() = synchronized(here) { here.stream().mapToLong { end(it) - it.toLong() * BLOCK }.sum() }
    public val percent: Int get() = if (size == 0L) 100 else (loaded * 100 / size).toInt()

    /** How many bytes can be read from here on without a gap. */
    public fun readable(from: Long): Long = synchronized(here) {
        if (from >= size) return 0
        val block = (from / BLOCK).toInt()
        if (!here[block]) 0 else end(here.nextClearBit(block) - 1) - from
    }

    /** The first piece from [from] on that is missing, or nothing when all the rest is here. */
    public fun gap(from: Long = 0): LongRange? = synchronized(here) {
        val first = here.nextClearBit((from / BLOCK).toInt())
        if (first >= count) return null
        val next = here.nextSetBit(first).let { if (it < 0) count else it }
        first.toLong() * BLOCK until end(next - 1)
    }

    /** Reads what is here. 0 when there is a gap at this place. */
    public fun read(at: Long, into: ByteArray, offset: Int, most: Int): Int {
        val some = minOf(readable(at), most.toLong()).toInt()
        if (some <= 0) return 0
        return synchronized(this) { (reader ?: RandomAccessFile(file, "r").also { reader = it }).run { seek(at); read(into, offset, some) } }.coerceAtLeast(0)
    }

    /** Writes what the connection brings, from one place on. A block counts only when all of it came. */
    public fun writer(at: Long): Writer = Writer(at)

    public inner class Writer internal constructor(private val from: Long) : Closeable {
        private val open = run { file.parentFile?.mkdirs(); RandomAccessFile(file, "rw").apply { seek(from) } }
        private var at = from

        public fun write(bytes: ByteArray, offset: Int, length: Int) {
            open.write(bytes, offset, length)
            val before = at
            at += length
            // The first block that begins inside this run, and the last one that ends in it.
            val first = maxOf((from + BLOCK - 1) / BLOCK, before / BLOCK).toInt()
            var isNew = false
            synchronized(here) { for (block in first until count) { if (end(block) > at) break; if (!here[block]) { here.set(block); isNew = true } }; if (isNew) save() }
        }
        override fun close(): Unit = open.close()
    }

    private fun save() {
        val bits = here.toByteArray()
        marks.writeBytes(java.nio.ByteBuffer.allocate(8 + bits.size).putLong(size).put(bits).array())
    }

    override fun close(): Unit = synchronized(this) { reader?.close(); reader = null }

    public companion object { public const val BLOCK: Int = 1 shl 20 }
}
