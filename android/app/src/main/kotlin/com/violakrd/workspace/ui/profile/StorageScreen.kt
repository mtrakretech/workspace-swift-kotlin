package com.violakrd.workspace.ui.profile

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.Area
import com.violakrd.workspace.core.StorageReport
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.data.ChatShelf
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the app keeps on this phone. Nothing here is the only copy of anything. */
internal suspend fun Context.usedHere(): List<StorageReport.Row> = withContext(Dispatchers.IO) {
    fun size(folder: File): Long = runCatching { folder.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0)
    val kept = noBackupFilesDir
    listOf(
        StorageReport.Row("Pictures and opened files", size(cacheDir), "Come back by themselves. Your phone removes them when space is short."),
        StorageReport.Row("Stories", size(kept.resolve("stories")), "Loaded ahead, so they start at once. They go when you log out."),
        StorageReport.Row("Chats", size(kept.resolve(ChatShelf.FOLDER)), "Photos, videos and files of your chats. Clear them in Chats, + menu, Storage. They go when you log out."),
        StorageReport.Row("Saved pages", size(kept.resolve("pages")), "The last look of your screens, for a moment without internet. They go when you log out."),
        StorageReport.Row("Fonts", size(kept.resolve("fonts")), "Keep: Viola's own letters."),
    )
}

@Composable
fun StorageScreen(person: SignedIn, onBack: () -> Unit) {
    val hasServer = person.access.canOpen(Area.Storage)
    val server = remember(person) { Remote(person) { person.workspace.storage() } }
    val phone = remember(person) { Remote(person) { StorageReport(rows = person.graph.context.usedHere()) } }
    LaunchedEffect(Unit) { phone.refresh(); if (hasServer) server.refresh() }
    StorageContent(phone.value, hasServer, server.value, server.error, server.loading, onBack) { phone.refresh(); if (hasServer) server.refresh() }
}

private val icons: Map<String, ImageVector> = mapOf(
    "Private Calendar files" to Icons.Lock, "Public Calendar files" to Icons.Folder, "Application cache" to Icons.Library, "Compiled templates" to Icons.Code,
    "Sessions" to Icons.Shield, "Logs" to Icons.History, "Pictures and opened files" to Icons.Pictures, "Stories" to Icons.Sparkles, "Chats" to Icons.Message, "Saved pages" to Icons.Page, "Fonts" to Icons.Letters,
)
private val measured = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)

@Composable
fun StorageContent(phone: StorageReport?, hasServer: Boolean, server: StorageReport?, problem: String?, isLoading: Boolean, onBack: () -> Unit, onCheck: () -> Unit) = ProfilePage("Storage", null, onBack) {
    if (hasServer) Report("Calendar storage", "Calendar files only. Without databases, hosting backups and other tools.", server, problem, server?.moment?.let { "Measured ${Clock.local(it).format(measured)}. Refreshes every five minutes." })
    Report("On this phone", "Only what this app keeps here. Your work is on the server.", phone, null, null)
    QuietButton(if (isLoading) "Checking…" else "Check usage", Modifier.fillMaxWidth(), Icons.Refresh, Viola.cream) { if (!isLoading) onCheck() }
}

@Composable
private fun Report(title: String, words: String, report: StorageReport?, problem: String?, foot: String?) = Panel(Modifier.fillMaxWidth()) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Mark(Icons.Database)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(words, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
    }
    if (problem != null) Text("Storage usage could not be loaded. $problem", Modifier.padding(top = 14.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.late)
    else if (report == null) Waiting(Modifier.padding(top = 14.dp))
    for (row in report?.rows.orEmpty()) {
        HorizontalDivider(Modifier.padding(top = 13.dp), color = Viola.lineSoft)
        Column(Modifier.padding(top = 13.dp).semantics(mergeDescendants = true) {}) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Mark(icons[row.label] ?: Icons.Database)
                Text(row.label.replace(" Calendar", ""), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(StorageReport.size(row.bytes), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
            }
            Text(row.guidance, Modifier.padding(start = 44.dp, top = 2.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
    }
    if (foot != null) Text(foot, Modifier.padding(top = 14.dp), style = MaterialTheme.typography.bodySmall, color = Viola.faint)
}

@Composable
private fun Mark(icon: ImageVector) = Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(Viola.cream.copy(alpha = 0.06f)), Alignment.Center) { Icon(icon, null, Modifier.size(18.dp), Viola.cream) }
