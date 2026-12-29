package com.violakrd.workspace.ui.calendar

import android.graphics.Bitmap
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
import com.violakrd.workspace.core.printed
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.printPages
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.launch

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
            val paper = MonthPaper(person.graph.fonts::typeface, logo)
            context.printPages(name, isPortrait, sheets.size) { canvas, page, width, height -> paper.draw(canvas, sheets[page], isPortrait, width, height) }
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

internal suspend fun logoOf(person: SignedIn, link: String?, size: Int = 800): Bitmap? {
    val address = person.workspace.file(link)?.toString() ?: return null
    return person.graph.pictures.execute(ImageRequest.Builder(person.graph.context).data(address).size(size).allowHardware(false).build()).image?.toBitmap()
}
