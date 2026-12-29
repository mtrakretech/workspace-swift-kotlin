package com.violakrd.workspace

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.violakrd.workspace.core.readSchedule
import com.violakrd.workspace.data.wordsOf
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/** A real PDF, made here with invented names, goes all the way to days and clients. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SchedulePdfTest {
    private fun pdf(vararg cells: Triple<Float, Float, String>): ByteArray {
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication())
        return PDDocument().use { document ->
            val page = PDPage().also(document::addPage)
            PDPageContentStream(document, page).use { stream ->
                for ((x, y, text) in cells) stream.run { beginText(); setFont(PDType1Font.HELVETICA, 10f); newLineAtOffset(x, y); showText(text); endText() }
            }
            ByteArrayOutputStream().also(document::save).toByteArray()
        }
    }

    @Test fun `the cells of a PDF become the days of the schedule`() {
        val file = pdf(
            Triple(61f, 720f, "DATE"), Triple(120f, 720f, "DAY"), Triple(194f, 720f, "RONA TASKS"), Triple(373f, 720f, "KARO TASKS"),
            Triple(61f, 700f, "Dec 1"), Triple(120f, 700f, "Tue"), Triple(194f, 700f, "Cedar, Blue Door, Quiet Shop"), Triple(373f, 700f, "Corner Bakery"),
            Triple(61f, 680f, "Dec 2"), Triple(120f, 680f, "Wed"), Triple(194f, 680f, "-"), Triple(373f, 680f, "Cedar"),
        )
        val schedule = readSchedule(wordsOf(file))
        assertEquals("RONA" to "KARO", schedule.firstName to schedule.secondName)
        assertEquals(listOf(listOf("Cedar", "Blue Door", "Quiet Shop"), emptyList()), schedule.days.map { it.first })
        assertEquals(listOf(listOf("Corner Bakery"), listOf("Cedar")), schedule.days.map { it.second })
    }
}
