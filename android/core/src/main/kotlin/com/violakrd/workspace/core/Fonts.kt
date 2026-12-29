package com.violakrd.workspace.core

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import okhttp3.MultipartBody

/** What is wrong with a font, in words for the person. */
public class FontProblem(message: String) : Exception(message)

/** The names inside a font file. Everything else in the file stays exactly as it was. */
public object FontNames {
    /** The numbers that a font keeps its names under, in the order of the form. */
    public val fields: List<Pair<Int, String>> = listOf(
        1 to "Family", 2 to "Style", 4 to "Full name", 6 to "PostScript name", 5 to "Version", 0 to "Copyright", 7 to "Trademark", 8 to "Manufacturer", 9 to "Designer",
        10 to "Description", 11 to "Manufacturer URL", 12 to "Designer URL", 13 to "License", 14 to "License URL", 16 to "Typographic family", 17 to "Typographic style",
    )

    /** Only the filled ones change anything. */
    public fun filled(values: Map<Int, String>): Map<Int, String> = values.filterValues { it.isNotBlank() }

    public fun problem(values: Map<Int, String>): String? {
        val changes = filled(values)
        val postScript = changes[6]
        return when {
            changes.isEmpty() -> "Enter at least one property."
            postScript != null && !Regex("[\\x21-\\x7e]{1,63}").matches(postScript) -> "The PostScript name takes 1 to 63 plain letters and signs, without spaces."
            else -> null
        }
    }

    private class Table(val tag: String, var bytes: ByteArray)

    /** The same font with other [names]. A name that the font does not have is not invented. */
    public fun renamed(font: ByteArray, names: Map<Int, String>): ByteArray {
        val source = ByteBuffer.wrap(font)
        if (font.size < 12 || source.getInt(0) !in containers) throw FontProblem("Only TTF and OTF fonts can be changed. The original stays as it is.")
        val count = source.getShort(4).toInt() and 0xffff
        if (count == 0 || count > 200 || 12 + count * 16 > font.size) throw FontProblem("This font's list of tables is damaged.")
        val tables = List(count) { place ->
            val at = 12 + place * 16
            val offset = source.getInt(at + 8).toLong() and 0xffffffffL
            val length = source.getInt(at + 12).toLong() and 0xffffffffL
            if (offset + length > font.size) throw FontProblem("This font's tables are damaged.")
            Table(String(font, at, 4, Charsets.ISO_8859_1), font.copyOfRange(offset.toInt(), (offset + length).toInt()))
        }
        tables.find { it.tag == "DSIG" }?.bytes?.let { if (it.size != 8 || ByteBuffer.wrap(it).getShort(4).toInt() != 0) throw FontProblem("This font is digitally signed. A change would break its signature.") }
        val table = tables.find { it.tag == "name" }?.takeIf { it.bytes.size >= 6 } ?: throw FontProblem("This font has no names inside.")
        table.bytes = withNames(table.bytes, names)
        val head = tables.find { it.tag == "head" }?.takeIf { it.bytes.size >= 12 } ?: throw FontProblem("This font's head table is missing.")
        ByteBuffer.wrap(head.bytes).putInt(8, 0)
        return joined(font, tables, head)
    }

    private fun withNames(old: ByteArray, names: Map<Int, String>): ByteArray {
        val table = ByteBuffer.wrap(old)
        fun number(at: Int) = table.getShort(at).toInt() and 0xffff
        val records = number(2)
        val storage = number(4)
        if (number(0) != 0 || 6 + records * 12 > old.size || storage > old.size) throw FontProblem("This font keeps its names in a form that cannot be changed.")
        val head = old.copyOf(6 + records * 12)
        val fresh = ByteBuffer.wrap(head)
        fresh.putShort(4, head.size.toShort())
        val parts = java.io.ByteArrayOutputStream()
        for (record in 0 until records) {
            val at = 6 + record * 12
            val from = storage + number(at + 10)
            val length = number(at + 8)
            if (from + length > old.size) throw FontProblem("A name in this font is damaged.")
            val new = names[number(at + 6)]
            val platform = number(at)
            val words = when {
                new == null -> old.copyOfRange(from, from + length)
                platform == 0 || platform == 3 -> new.toByteArray(Charsets.UTF_16BE)
                platform == 1 && new.all { it in ' '..'~' } -> new.toByteArray(Charsets.US_ASCII)
                else -> throw FontProblem("This font has an old Mac name that takes only plain Latin letters.")
            }
            if (parts.size() + words.size > 65_535) throw FontProblem("These names are too long together.")
            fresh.putShort(at + 8, words.size.toShort()).putShort(at + 10, parts.size().toShort())
            parts.write(words)
        }
        val known = (0 until records).map { number(6 + it * 12 + 6) }.toSet()
        names.keys.firstOrNull { it !in known }?.let { missing -> throw FontProblem("This font has no “${fields.toMap()[missing] ?: missing}”, so it was not changed.") }
        return head + parts.toByteArray()
    }

    private fun joined(font: ByteArray, tables: List<Table>, head: Table): ByteArray {
        val start = 12 + tables.size * 16
        val out = ByteBuffer.allocate(start + tables.sumOf { padded(it.bytes.size) })
        out.put(font, 0, 12)
        var offset = start
        var headAt = 0
        tables.forEachIndexed { place, table ->
            out.position(12 + place * 16)
            out.put(table.tag.toByteArray(Charsets.ISO_8859_1)).putInt(checksum(table.bytes)).putInt(offset).putInt(table.bytes.size)
            out.position(offset)
            out.put(table.bytes)
            if (table === head) headAt = offset
            offset += padded(table.bytes.size)
        }
        out.putInt(headAt + 8, 0xb1b0afba.toInt() - checksum(out.array()))
        return out.array()
    }

    private fun padded(size: Int) = (size + 3) and 3.inv()

    /** The sum of a table's numbers, as the font format wants it. It runs over on purpose. */
    internal fun checksum(bytes: ByteArray): Int {
        var sum = 0
        for (place in bytes.indices) sum += (bytes[place].toInt() and 0xff) shl (24 - 8 * (place and 3))
        return sum
    }

    // TrueType, OpenType and Apple's own mark.
    private val containers = setOf(0x00010000, 0x4f54544f, 0x74727565)
}

/** One font on the desk. The first file is never touched: a change makes a new one. */
public data class DeskFont(
    val id: String, val name: String, val original: File, val edited: File = original,
    val previous: File? = null, val problem: String? = null, val isChosen: Boolean = true,
) {
    public val isChanged: Boolean get() = edited != original
}

/** Fonts and the archives they come in. */
public object FontFiles {
    public const val MOST_EACH: Long = 20L * 1024 * 1024
    public const val MOST_TOGETHER: Long = 100L * 1024 * 1024
    private const val MOST_IN_ZIP = 100
    private val kinds = setOf("ttf", "otf", "woff", "woff2", "ttc", "otc", "eot")

    public fun safe(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").take(160).ifEmpty { "font" }
    public fun isZip(name: String): Boolean = name.endsWith(".zip", ignoreCase = true)
    public fun isFont(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in kinds

    /** Copies one font into [folder]. */
    public fun take(name: String, stream: InputStream, folder: File, left: Long): DeskFont {
        val id = java.util.UUID.randomUUID().toString()
        val file = File(folder.apply { mkdirs() }, id)
        try {
            val size = file.outputStream().use { stream.copyAtMost(it, minOf(MOST_EACH, left) + 1) }
            if (size > MOST_EACH) throw FontProblem("$name is larger than 20 MB.")
            if (size > left) throw FontProblem("These fonts are larger than 100 MB together.")
            return DeskFont(id, safe(name), file)
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    /** All fonts of an archive. What an archive says about its sizes is not believed, only what comes out of it. */
    public fun unpack(stream: InputStream, folder: File, left: Long): List<DeskFont> {
        val found = mutableListOf<DeskFont>()
        try {
            ZipInputStream(stream).use { zip ->
                var room = left
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.substringAfterLast('/')
                    // A Mac adds a hidden twin to every file.
                    if (entry.isDirectory || !isFont(name) || name.startsWith("._")) continue
                    if (found.size == MOST_IN_ZIP) throw FontProblem("The ZIP holds more than 100 fonts.")
                    found += take(name, zip, folder, room).also { room -= it.original.length() }
                }
            }
        } catch (error: Exception) {
            found.forEach { it.original.delete() }
            throw if (error is ZipException) FontProblem("This ZIP could not be opened.") else error
        }
        if (found.isEmpty()) throw FontProblem("There are no fonts in this ZIP.")
        return found
    }

    /** Puts the edited fonts into one archive. Two of the same name get a number. */
    public fun pack(fonts: List<DeskFont>, into: OutputStream) {
        val used = mutableSetOf<String>()
        ZipOutputStream(into).use { zip ->
            for (font in fonts) {
                val end = font.name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
                val name = generateSequence(1) { it + 1 }.map { safe(if (it == 1) font.name else "${font.name.removeSuffix(end)}-$it$end") }.first { used.add(it.lowercase()) }
                zip.putNextEntry(ZipEntry(name))
                font.edited.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun InputStream.copyAtMost(out: OutputStream, most: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (size < most) {
            val read = read(buffer, 0, minOf(buffer.size.toLong(), most - size).toInt())
            if (read < 0) break
            out.write(buffer, 0, read)
            size += read
        }
        return size
    }
}

@Serializable
public data class SharedFont(val id: String = "", val name: String = "")

@Serializable
private data class SharedFonts(val files: List<SharedFont> = emptyList())

/** The fonts that the administrators share, each with its first and its edited file. */
public class FontLibrary internal constructor(private val http: WorkspaceHttp) {
    public suspend fun all(): List<SharedFont> = http.get("workspace/fonts", SharedFonts.serializer()).files

    public suspend fun save(font: DeskFont) {
        fun file(from: File) = Upload(font.name, "application/octet-stream", from.length()) { from.inputStream() }.body()
        http.write("POST", "workspace/fonts", MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("name", font.name).addFormDataPart("original", font.name, file(font.original)).addFormDataPart("edited", font.name, file(font.edited)).build())
    }

    public fun address(font: SharedFont, isEdited: Boolean): okhttp3.HttpUrl = http.address("workspace/fonts/${font.id}/${if (isEdited) "edited" else "original"}")
}
