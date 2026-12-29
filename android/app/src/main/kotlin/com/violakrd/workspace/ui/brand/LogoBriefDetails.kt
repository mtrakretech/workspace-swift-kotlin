package com.violakrd.workspace.ui.brand

import android.content.ClipData
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.buffer
import okio.sink

/** Finds the file of a picture that came inside a brief. */
val LocalBriefFile = staticCompositionLocalOf<(BriefPicture) -> Any?> { { picture -> File(picture.dataUrl).takeIf { it.isFile && it.parentFile?.name == "briefs" } } }

/** Puts words on the phone's clipboard. Android 13 and later say so themselves. */
@Composable
internal fun rememberCopier(person: SignedIn): (String) -> Unit {
    val clipboard = LocalClipboard.current
    return { words -> person.scope.launch { clipboard.setClipEntry(ClipData.newPlainText("Viola", words).toClipEntry()); if (android.os.Build.VERSION.SDK_INT < 33) person.tell("Copied") } }
}

class BriefActions(
    val onBusiness: (Int?) -> Unit = {}, val onStatus: (String) -> Unit = {}, val onNote: (String, () -> Unit) -> Unit = { _, _ -> }, val onShare: (String, () -> Unit) -> Unit = { _, _ -> }, val onCopy: (String) -> Unit = {},
    val onPrint: () -> Unit = {}, val onExport: () -> Unit = {}, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {},
)

@Composable
fun LogoBriefDetailsScreen(person: SignedIn, id: String, onBack: () -> Unit) {
    val desk = person.briefs
    val context = LocalContext.current
    val page = remember(id) { Remote(person) { desk.api.one(id) } }
    var link by remember(id) { mutableStateOf<String?>(null) }
    val doing = rememberDoing(person)
    val keep = rememberKeeper(person)
    LaunchedEffect(id) { page.refresh(); if (person.access.isAdmin) desk.businesses.refresh() }
    // The list already knows the brief, so it stands here while its notes are on their way.
    val shown = page.value ?: desk.list.value?.firstOrNull { it.id == id }?.let { LogoBriefDetails(it) }
    fun change(how: (LogoBrief) -> LogoBrief) { page.change { it.copy(submission = how(it.submission)) }; desk.list.change { all -> all.map { if (it.id == id) how(it) else it } } }
    BriefContent(shown, page.error, person.access.isAdmin, desk.businesses.value, link, doing.isBusy, BriefActions(
        { client -> doing("The business is saved.") { desk.api.setBusiness(id, client); change { it.copy(workspaceClientId = client) } } },
        { status -> doing("The status is saved.") { desk.api.setStatus(id, status); change { it.copy(status = status) } } },
        { note, clear -> doing("The note is saved.") { desk.api.addNote(id, note); clear(); page.refresh() } },
        { password, clear -> doing(null) { link = desk.api.share(id, password); clear() } }, rememberCopier(person),
        { shown?.submission?.let { brief -> person.scope.launch { printBrief(context, person, brief) } } },
        {
            shown?.submission?.let { brief ->
                keep {
                    val name = "viola-logo-brief-${brief.data.brandNameEnglish.lowercase().replace(Regex("\\s+"), "-")}.json"
                    val saved = withContext(Dispatchers.IO) {
                        val file = File(context.cacheDir, "opened/export.json").apply { parentFile?.mkdirs() }
                        try { file.sink().buffer().use { desk.api.write(brief, it) }; person.graph.downloads.keep(name, file) } catch (_: IOException) { null } finally { file.delete() }
                    }
                    if (saved == null) person.tell("This file could not be saved.", isProblem = true) else person.tell("Saved to Downloads/Viola: $saved")
                }
            }
        }, { page.refresh() }, onBack,
    ))
}

@Composable
fun BriefContent(page: LogoBriefDetails?, problem: String?, isAdmin: Boolean, businesses: List<BriefBusiness>?, link: String?, busy: Boolean, actions: BriefActions) {
    var opened by remember { mutableStateOf<BriefPicture?>(null) }
    ListPage("Logo brief", actions.onBack, { if (page != null) { RoundButton(Icons.Printer, "Print or save as PDF", size = 44.dp, onClick = actions.onPrint); RoundButton(Icons.Download, "Export brief", size = 44.dp, onClick = actions.onExport) } }) {
        if (page == null) { item { Loaded(page, problem, "The brief", actions.onRetry) {} }; return@ListPage }
        if (problem != null) item("old") { OldNews(problem) }
        val brief = page.submission
        item("head") {
            Column(Wide.padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp)) {
                Paragraph(brief.data.brandNameEnglish.ifBlank { "Untitled brand" }, style = MaterialTheme.typography.headlineLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tag(brief.statusName, statusColor(brief.status))
                    brief.sentAt?.let { Text("Submitted ${Clock.local(it).format(Clock.day)}, ${Clock.local(it).format(Clock.time)}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
                }
            }
        }
        if (isAdmin) item("manage") { Manage(brief, page.notes, businesses, link, busy, actions) }
        for ((title, rows) in brief.data.sections()) item(title) {
            Panel(Wide) {
                Text(title, Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.titleMedium, color = Viola.cream)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for ((name, value) in rows) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
                        Paragraph(value ?: "Not provided", style = MaterialTheme.typography.bodyLarge, color = if (value == null) Viola.faint else Viola.text)
                    }
                    if (title.startsWith("Inspiration")) if (brief.data.uploadedLogos.isEmpty()) Text("No pictures uploaded.", style = MaterialTheme.typography.bodyMedium, color = Viola.faint) else Pictures(brief.data.uploadedLogos, onOpen = { opened = it })
                }
            }
        }
    }
    opened?.let { one ->
        Dialog({ opened = null }, DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .92f)).safeDrawingPadding()) {
                AsyncImage(LocalBriefFile.current(one), one.name, Modifier.fillMaxSize().padding(top = 64.dp, bottom = 16.dp), contentScale = ContentScale.Fit)
                Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { RoundButton(Icons.Close, "Close") { opened = null }; Words(one.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1) }
            }
        }
    }
}

/** What only a super admin does with a brief. */
@Composable
private fun Manage(brief: LogoBrief, notes: List<BriefNote>, businesses: List<BriefBusiness>?, link: String?, busy: Boolean, actions: BriefActions) {
    var note by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Panel(Wide) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PickRow("Status", LogoBrief.statuses.map { it to LogoBrief.statusName(it) }, brief.status ?: "new") { actions.onStatus(it) }
            if (businesses != null) PickRow("Client business", listOf<Pair<Int?, String>>(null to "Not linked") + businesses.mapNotNull { one -> one.id.toIntOrNull()?.let { it to one.name } }, brief.workspaceClientId, actions.onBusiness)
            if (brief.workspaceClientId == null) Hint("Clients do not see a brief that is not linked.")
            for (one in notes) Inset(Modifier.fillMaxWidth()) {
                Paragraph(one.note, style = MaterialTheme.typography.bodyMedium)
                Text(listOfNotNull(one.email, parseWorkspaceTime(one.createdAt)?.let { Clock.local(it).format(Clock.day) }).joinToString(" · "), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                Field("Internal note", note, { note = it }, Modifier.weight(1f))
                RoundButton(Icons.Plus, "Add note", Modifier.padding(bottom = 4.dp), tint = if (note.isBlank() || busy) Viola.faint else Viola.cream) { if (note.isNotBlank() && !busy) actions.onNote(note) { note = "" } }
            }
            Field("Password for a customer link", password, { password = it }, secret = true, keyboard = KeyboardType.Password)
            QuietButton("Create customer link", Modifier.fillMaxWidth(), Icons.Link) { if (password.length >= 8 && !busy) actions.onShare(password) { password = "" } }
            if (password.length in 1..7) Hint("The password needs at least 8 characters.")
            if (link != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Words(link, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 2); SmallButton("Copy", Icons.Copy) { actions.onCopy(link) } }
        }
    }
}

private suspend fun printBrief(context: android.content.Context, person: SignedIn, brief: LogoBrief) {
    val pictures = withContext(Dispatchers.IO) { brief.data.uploadedLogos.mapNotNull { one -> person.briefs.api.file(one)?.let { file -> runCatching { context.picture(android.net.Uri.fromFile(file), 900) }.getOrNull() } } }
    val paper = BriefPaper(brief, pictures.filterIsInstance<Bitmap>(), person.graph.fonts::typeface)
    context.printPages("Viola logo brief ${brief.data.brandNameEnglish}".trim(), isPortrait = true, paper.pages, paper::draw)
}
