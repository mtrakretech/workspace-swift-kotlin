package com.violakrd.workspace.ui.calendar

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.violakrd.workspace.core.CalendarPage
import com.violakrd.workspace.core.ClientRef
import com.violakrd.workspace.core.PrintedMonth
import com.violakrd.workspace.core.printed
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.launch
import java.io.FileOutputStream
import java.io.IOException

/** Prints a month, or saves it as a PDF from the phone's own print screen. One client can choose between two layouts. */
@Composable
fun PrintMonth(page: CalendarPage, person: SignedIn, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember(page) { page.clientToPrint(person.access.isClient) }
    fun print(isPortrait: Boolean) {
        val sheets = page.printed(client)
        if (sheets.isEmpty()) person.tell("No client has work to print in this month.", isProblem = true)
        else scope.launch {
            val logo = client?.id?.takeIf { isPortrait }?.let { id -> logoOf(person, sheets.first().client.mainLogoUrl)?.let { mapOf(id to it) } }.orEmpty()
            val name = listOfNotNull(client?.name ?: page.employees.firstOrNull { it.id == page.selectedUserId }?.name ?: "All Clients", "${sheets.first().monthName} ${page.year}").joinToString(" - ")
            context.printMonths(name, sheets, isPortrait, MonthPaper(person.graph.fonts::typeface, logo))
            onDone()
        }
        if (sheets.isEmpty()) onDone()
    }
    if (client == null) LaunchedEffect(Unit) { print(isPortrait = false) }
    else ModalBottomSheet(onDismissRequest = onDone, containerColor = Viola.raised) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 36.dp), Arrangement.spacedBy(14.dp)) {
            Text("Print ${client.name}", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                Layout("Landscape", "The whole month as a table.", 48, 34) { print(false) }
                Layout("Portrait", "In the client's colours.", 34, 48) { print(true) }
            }
        }
    }
}

/** The one client this month is about. A client with several businesses prints each of them. */
internal fun CalendarPage.clientToPrint(isClient: Boolean): ClientRef? =
    previewClient ?: (clientPreviewClients + clients).firstOrNull { it.id != null && it.id == selectedClientId } ?: if (isClient) clients.singleOrNull() else null

@Composable
private fun RowScope.Layout(title: String, words: String, width: Int, height: Int, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.weight(1f).fillMaxHeight().clip(shape).background(Viola.inset).border(1.dp, Viola.line, shape).clickable(role = Role.Button, onClick = onClick).padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Box(Modifier.height(48.dp), Alignment.Center) { Box(Modifier.size(width.dp, height.dp).clip(RoundedCornerShape(4.dp)).border(1.5.dp, Viola.cream, RoundedCornerShape(4.dp)).background(Color(0x14F4E8BE))) }
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(words, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    }
}

private suspend fun logoOf(person: SignedIn, link: String?): Bitmap? {
    val address = person.workspace.file(link)?.toString() ?: return null
    return person.graph.pictures.execute(ImageRequest.Builder(person.graph.context).data(address).size(800).allowHardware(false).build()).image?.toBitmap()
}

private fun Context.printMonths(name: String, sheets: List<PrintedMonth>, isPortrait: Boolean, paper: MonthPaper) {
    val size = if (isPortrait) PrintAttributes.MediaSize.ISO_A4 else PrintAttributes.MediaSize.ISO_A4.asLandscape()
    val wishes = PrintAttributes.Builder().setMediaSize(size).setMinMargins(PrintAttributes.Margins.NO_MARGINS).setColorMode(PrintAttributes.COLOR_MODE_COLOR).build()
    getSystemService(PrintManager::class.java)?.print(name, MonthPrinter(this, name, sheets, isPortrait, paper), wishes)
}

private class MonthPrinter(private val context: Context, private val name: String, private val sheets: List<PrintedMonth>, private val isPortrait: Boolean, private val paper: MonthPaper) : PrintDocumentAdapter() {
    private var attributes: PrintAttributes? = null

    override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, answer: LayoutResultCallback, extras: Bundle?) {
        if (cancel?.isCanceled == true) return answer.onLayoutCancelled()
        attributes = new
        answer.onLayoutFinished(PrintDocumentInfo.Builder("$name.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(sheets.size).build(), old != new)
    }

    override fun onWrite(pages: Array<out PageRange>, target: ParcelFileDescriptor, cancel: CancellationSignal?, answer: WriteResultCallback) {
        val document = PrintedPdfDocument(context, attributes ?: return answer.onWriteFailed(null))
        try {
            sheets.forEachIndexed { place, sheet ->
                if (pages.none { place in it.start..it.end }) return@forEachIndexed
                if (cancel?.isCanceled == true) return answer.onWriteCancelled()
                val page = document.startPage(place)
                paper.draw(page.canvas, sheet, isPortrait, page.info.pageWidth.toFloat(), page.info.pageHeight.toFloat())
                document.finishPage(page)
            }
            FileOutputStream(target.fileDescriptor).use(document::writeTo)
            answer.onWriteFinished(pages)
        } catch (problem: IOException) {
            answer.onWriteFailed("The pages could not be made.")
        } finally {
            document.close()
        }
    }
}
