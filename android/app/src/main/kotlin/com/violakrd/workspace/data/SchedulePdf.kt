package com.violakrd.workspace.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.violakrd.workspace.core.PlacedWord
import com.violakrd.workspace.core.Schedule
import com.violakrd.workspace.core.UnreadableSchedule
import com.violakrd.workspace.core.readSchedule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val mostBytes = 10 * 1024 * 1024
private const val mostPages = 10

/** The words of a PDF, page by page, with their places. */
internal fun wordsOf(file: ByteArray): List<List<PlacedWord>> = PDDocument.load(file).use { document ->
    if (document.numberOfPages > mostPages) throw UnreadableSchedule("This PDF has ${document.numberOfPages} pages. A schedule can have up to $mostPages.")
    List(document.numberOfPages) { page ->
        val words = mutableListOf<PlacedWord>()
        object : PDFTextStripper() {
            override fun writeString(text: String, places: List<TextPosition>) {
                val first = places.firstOrNull() ?: return
                val last = places.last()
                words += PlacedWord(text, first.xDirAdj, first.yDirAdj, first.fontSizeInPt, last.xDirAdj + last.widthDirAdj - first.xDirAdj)
            }
        }.apply { sortByPosition = true; startPage = page + 1; endPage = page + 1 }.getText(document)
        words
    }
}

/** The name of the file and what it says. The file is read on the phone and never leaves it. */
suspend fun readSchedule(context: Context, address: Uri): Pair<String, Schedule> = withContext(Dispatchers.IO) {
    try {
        PDFBoxResourceLoader.init(context.applicationContext)
        var name = "schedule.pdf"
        context.contentResolver.query(address, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { row -> if (row.moveToFirst()) row.getString(0)?.let { name = it } }
        val file = context.contentResolver.openInputStream(address)?.use { stream ->
            val bytes = java.io.ByteArrayOutputStream()
            val piece = ByteArray(64 * 1024)
            while (bytes.size() <= mostBytes) { val count = stream.read(piece); if (count < 0) break; bytes.write(piece, 0, count) }
            bytes.toByteArray()
        }
        if (file == null || file.isEmpty() || file.size > mostBytes) throw UnreadableSchedule("Choose a PDF file smaller than 10 MB.")
        name to readSchedule(wordsOf(file))
    } catch (known: UnreadableSchedule) {
        throw known
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (_: Exception) {
        // A broken or locked file fails in many ways, and to the person they are all the same.
        throw UnreadableSchedule("This file could not be read as a PDF.")
    } catch (_: LinkageError) {
        throw UnreadableSchedule("This PDF is locked. Save it without a password first.")
    }
}
