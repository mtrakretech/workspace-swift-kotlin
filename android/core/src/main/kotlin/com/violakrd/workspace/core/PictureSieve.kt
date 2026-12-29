package com.violakrd.workspace.core

import java.io.File
import okio.Buffer
import okio.BufferedSource
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8
import okio.buffer
import okio.sink

/**
 * Some answers carry whole pictures inside their text, many megabytes of them. This takes the pictures out while the
 * answer arrives and leaves the address of a file in their place, so that the text stays small enough for a phone.
 */
public class PictureSieve(private val folder: File) {
    public fun read(source: BufferedSource): String {
        val out = Buffer()
        while (true) {
            val start = source.indexOf(quote)
            if (start < 0) { out.writeAll(source); break }
            out.write(source, start + 1)
            if (source.request(picture.size.toLong()) && source.rangeEquals(0, picture)) {
                val comma = source.indexOf(','.code.toByte(), 0, 100)
                if (comma > 0) {
                    val about = source.readUtf8(comma + 1)
                    if (about.endsWith(";base64,")) { out.writeUtf8(keep(source, about)); out.writeByte('"'.code); continue }
                    out.writeUtf8(about)
                }
            }
            copyWords(source, out)
        }
        return out.readUtf8()
    }

    /** The rest of a text, with its closing mark. */
    private fun copyWords(source: BufferedSource, out: Buffer) {
        while (true) {
            val at = source.indexOfElement(marks)
            if (at < 0) { out.writeAll(source); return }
            val isEnd = source.buffer[at] == quote
            out.write(source, at + 1)
            if (isEnd) return
            if (!source.exhausted()) out.write(source, 1)
        }
    }

    private fun keep(source: BufferedSource, about: String): String {
        folder.mkdirs()
        val kind = about.substringAfter('/').substringBefore(';').filter { it.isLetterOrDigit() }.take(5).ifEmpty { "img" }
        val half = File.createTempFile("picture", ".part", folder)
        val hash = okio.HashingSink.sha256(half.sink())
        hash.buffer().use { file ->
            var left = ""
            var isEnd = false
            while (!isEnd) {
                val at = source.indexOf(quote, 0, CHUNK)
                isEnd = at >= 0 || !source.request(CHUNK)
                val words = left + source.readUtf8(if (at >= 0) at else minOf(CHUNK, source.buffer.size)).replace("\\", "")
                val whole = if (isEnd) words.length else words.length / 4 * 4
                left = words.substring(whole)
                words.substring(0, whole).decodeBase64()?.let(file::write)
            }
            if (!source.exhausted()) source.skip(1)
        }
        val file = File(folder, "${hash.hash.hex().take(32)}.$kind")
        if (!half.renameTo(file)) half.delete()
        return file.path
    }

    private companion object {
        val quote = '"'.code.toByte()
        val marks = "\"\\".encodeUtf8()
        val picture = "data:image/".encodeUtf8()
        const val CHUNK = 65_536L
    }
}
