package com.violakrd.workspace.ui.clients

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.shape.CircleShape
import com.violakrd.workspace.data.VideoFrame
import com.violakrd.workspace.ui.planning.SmallButton
import com.violakrd.workspace.ui.planning.filesInside
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.UploadRows
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

class FileActions(
    val picture: (ClientAsset, Boolean) -> String? = { _, _ -> null },
    val onOpen: (ClientAsset) -> Unit = {},
    val onSave: (ClientAsset) -> Unit = {},
    val onDelete: ((ClientAsset) -> Unit)? = null,
)

@Composable
fun ClientFilesScreen(person: SignedIn, clientId: Int, section: ClientSection, onBack: () -> Unit) {
    val model = remember(person, clientId) { person.clients.client(clientId) }
    val scope = rememberCoroutineScope()
    val http = person.workspace.http
    var watching by remember { mutableStateOf<ClientAsset?>(null) }
    var deleting by remember { mutableStateOf<ClientAsset?>(null) }
    var saving by remember { mutableStateOf<HttpUrl?>(null) }
    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { chosen ->
        val address = saving
        if (chosen != null && address != null) person.scope.launch {
            person.tell("Saving the file.")
            val problem = person.graph.downloads.save(address, chosen)
            person.tell(problem ?: "The file is saved.", isProblem = problem != null)
        }
    }
    val context = LocalContext.current
    var isReading by remember { mutableStateOf(false) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { chosen ->
        if (chosen != null) scope.launch {
            isReading = true
            val files = runCatching { context.filesInside(chosen) }.getOrDefault(emptyList())
            isReading = false
            if (files.isEmpty()) person.tell("There are no files in this folder.", isProblem = true) else model.sendFolder(files, section)
        }
    }
    fun save(address: HttpUrl, name: String) {
        saving = address
        place.launch(name)
    }
    LaunchedEffect(model) { if (model.page.value == null) model.open() }
    val page = model.page.value
    val actions = FileActions(
        picture = { asset, small -> http.assetMedia(clientId, asset, small).toString() },
        onOpen = { asset -> if (asset.kind != null) watching = asset else person.openFile(http.assetFile(clientId, asset), asset.name) },
        onSave = { save(http.assetFile(clientId, it), it.name) },
        onDelete = if (person.access.isAdmin) ({ deleting = it }) else null,
    )
    ClientFilesContent(page, model.page.error, section, person.access.canUploadAssets, actions, onBack, { model.page.refresh() },
        onLogo = page?.client?.logoPath?.let { path -> { save(http.originalLogo(clientId), path.substringAfterLast('/')) } },
    ) {
        for (item in model.sending.filter { it.section == section }) SendingRow(item, { model.retry(item) }, { model.sending.remove(item) })
        if (section.holdsEntries) EntryForm(person, clientId, section) { model.page.refresh() }
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 14.dp, horizontal = 6.dp)) {
            UploadRows(emptyList(), most = 30, asTheyAre = true) { files -> model.send(files, section) }
            Row(Modifier.padding(start = 8.dp, top = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                SmallButton("A whole folder", Icons.Folder) { folder.launch(null) }
                if (isReading) Text("Reading the folder…", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
        }
    }
    watching?.let { asset ->
        page?.let {
            FileViewer(
                it.inside(section).filter { one -> one.kind != null }, asset, actions, person.graph.downloads,
                address = { one -> http.assetMedia(clientId, one) }, onOutside = { one -> person.openFile(http.assetFile(clientId, one), one.name) },
            ) { watching = null }
        }
    }
    deleting?.let { asset ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this?") },
            text = { Words("${asset.name} is deleted for everyone, and cannot be brought back.") },
            confirmButton = { TextButton(onClick = { deleting = null; watching = null; scope.launch { model.delete(asset) } }) { Text("Delete", color = Viola.reel) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep it", color = Viola.quiet) } },
            containerColor = Viola.raised,
        )
    }
}

@Composable
fun ClientFilesContent(
    page: ClientPage?, problem: String?, section: ClientSection, canUpload: Boolean, actions: FileActions, onBack: () -> Unit, onRetry: () -> Unit,
    onLogo: (() -> Unit)? = null, adding: @Composable ColumnScope.() -> Unit = {},
) {
    val room = LocalRoom.current
    var search by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().imePadding().padding(top = room.calculateTopPadding())) {
        Header(section.title, onBack = onBack) { if (page != null) Portrait(page.client.logoUrl, page.client.name, 42.dp) }
        if (page == null) {
            if (problem != null) Quiet(Icons.Offline, "These files could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        val all = page.inside(section)
        val shown = all.filter { it.fits(search) }
        LazyVerticalGrid(
            GridCells.Adaptive(156.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = room.calculateBottomPadding() + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            fun whole(key: Any, content: @Composable () -> Unit) = item(key, span = { GridItemSpan(maxLineSpan) }) { content() }
            if (problem != null) whole("old") { OldNews(problem) }
            val kind = if (section.holdsEntries) "item" else "file"
            whole("count") { Text("${section.words} · ${all.size} $kind${if (all.size == 1) "" else "s"}", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
            if (all.size > 6) whole("search") { SearchField(search, "Search files · png, pdf…") { search = it } }
            val description = page.client.description
            if (section == ClientSection.Brief && !description.isNullOrBlank()) whole("brief") { Panel(Modifier.fillMaxWidth()) { Words(description, style = MaterialTheme.typography.bodyLarge) } }
            if (section == ClientSection.Logos && page.client.logoUrl != null) whole("logo") {
                Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Portrait(page.client.logoUrl, page.client.name, 64.dp)
                        Text("Main logo", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (page.canDownload && onLogo != null) RoundButton(Icons.Download, "Save the main logo", size = 42.dp, onClick = onLogo)
                    }
                }
            }
            if (canUpload) whole("adding") { Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = adding) }
            if (all.isEmpty() && !(section == ClientSection.Brief && !description.isNullOrBlank()) && !(section == ClientSection.Logos && page.client.logoUrl != null))
                whole("none") { Quiet(section.icon, if (section.holdsEntries) "No ${section.title.lowercase()} yet" else "No files yet") }
            else if (shown.isEmpty() && search.isNotEmpty()) whole("nothing") { Quiet(Icons.Search, "Nothing fits that") }
            for (asset in shown) {
                if (asset.isEntry) whole(asset.id) { EntryCard(asset, actions.onDelete) }
                else item(asset.id) { FileCard(asset, page.canDownload, actions) }
            }
        }
    }
}

@Composable
private fun FileCard(asset: ClientAsset, canDownload: Boolean, actions: FileActions) {
    Panel(Modifier.fillMaxWidth(), onClick = if (canDownload) ({ actions.onOpen(asset) }) else null, shape = RoundedCornerShape(22.dp), padding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.25f).background(Viola.inset), Alignment.Center) {
            when (asset.kind) {
                MediaKind.Image -> AsyncImage(if (canDownload) actions.picture(asset, true) else null, null, Modifier.fillMaxSize().padding(10.dp), contentScale = ContentScale.Fit)
                MediaKind.Video -> {
                    Icon(Icons.Clapper, null, Modifier.size(34.dp), Viola.cream)
                    if (canDownload) AsyncImage(actions.picture(asset, false)?.let(::VideoFrame), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x99000000)), Alignment.Center) { Icon(Icons.Play, null, Modifier.size(20.dp), Color.White) }
                }
                MediaKind.Audio -> Icon(Icons.Activity, null, Modifier.size(34.dp), Viola.cream)
                else -> Text(asset.ending, style = MaterialTheme.typography.titleLarge, color = Viola.cream)
            }
        }
        Words(asset.shownName, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp).heightIn(min = 34.dp), style = MaterialTheme.typography.bodySmall, maxLines = 2)
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.End) {
            actions.onDelete?.let { delete -> IconButton(onClick = { delete(asset) }) { Icon(Icons.Trash, "Delete ${asset.name}", Modifier.size(19.dp), Viola.quiet) } }
            if (canDownload) IconButton(onClick = { actions.onSave(asset) }) { Icon(Icons.Download, "Save ${asset.name}", Modifier.size(19.dp), Viola.cream) }
        }
    }
}

@Composable
private fun EntryCard(asset: ClientAsset, onDelete: ((ClientAsset) -> Unit)?) {
    val links = LocalUriHandler.current
    // Only a web address is opened, whatever else stands in the text.
    val address = asset.content?.takeIf { asset.section == ClientSection.Links && (it.startsWith("https://") || it.startsWith("http://")) }
    Panel(Modifier.fillMaxWidth(), onClick = address?.let { { runCatching { links.openUri(it) }; Unit } }, padding = PaddingValues(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Words(asset.name, style = MaterialTheme.typography.titleMedium)
                if (address != null) Text(address, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
                else asset.content?.let { Words(it, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }
            }
            if (address != null) Icon(Icons.Outside, null, Modifier.size(18.dp), Viola.cream)
            if (onDelete != null) IconButton(onClick = { onDelete(asset) }) { Icon(Icons.Trash, "Delete ${asset.name}", Modifier.size(19.dp), Viola.quiet) }
        }
    }
}

@Composable
private fun SendingRow(item: ClientModel.Sending, onRetry: () -> Unit, onRemove: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item.file.upload.isImage) AsyncImage(item.file.address, null, Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
            Words(item.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
            if (item.problem == null) Text("${(item.part * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
            else {
                RoundButton(Icons.Refresh, "Send again", size = 36.dp, tint = Viola.cream, onClick = onRetry)
                RoundButton(Icons.Close, "Remove", size = 36.dp, tint = Viola.quiet, onClick = onRemove)
            }
        }
        val problem = item.problem
        if (problem != null) Text(problem, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = Viola.late)
        else LinearWavyProgressIndicator(progress = { item.part }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), color = Viola.cream, trackColor = Viola.line)
    }
}

@Composable
private fun EntryForm(person: SignedIn, clientId: Int, section: ClientSection, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val isLink = section == ClientSection.Links
    Panel(Modifier.fillMaxWidth()) {
        if (isLink) Field("Address", content, { content = it.trim() }, hint = "https://", keyboard = KeyboardType.Uri)
        Field(if (isLink) "Title, if you want one" else "Title", name, { name = it.take(255) }, if (isLink) Modifier.padding(top = 12.dp) else Modifier)
        if (!isLink) Field("Note", content, { content = it.take(10_000) }, Modifier.padding(top = 12.dp), lines = 3)
        problem?.let { Text(it, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = Viola.late) }
        MainButton(if (isLink) "Add the link" else "Add the note", Modifier.fillMaxWidth().padding(top = 14.dp), enabled = content.isNotBlank() && (isLink || name.isNotBlank()), busy = busy) {
            scope.launch {
                busy = true
                problem = null
                try {
                    person.workspace.addEntry(clientId, section, name, content)
                    name = ""
                    content = ""
                    onSaved()
                } catch (_: WorkspaceError.SignedOut) {
                    person.expired()
                } catch (error: WorkspaceError) {
                    problem = error.message
                }
                busy = false
            }
        }
    }
}

@Composable
internal fun ZoomPicture(address: String?, words: String, isShown: Boolean, onZoom: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    fun set(newScale: Float, newMove: Offset, width: Int, height: Int) {
        scale = newScale.coerceIn(1f, 6f)
        val x = width * (scale - 1) / 2
        val y = height * (scale - 1) / 2
        move = if (scale == 1f) Offset.Zero else Offset(newMove.x.coerceIn(-x, x), newMove.y.coerceIn(-y, y))
        onZoom(scale > 1f)
    }
    LaunchedEffect(isShown) { if (!isShown) { scale = 1f; move = Offset.Zero } }
    AsyncImage(
        address, words,
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { spot -> if (scale > 1f) set(1f, Offset.Zero, size.width, size.height) else set(2.6f, Offset(size.width / 2f - spot.x, size.height / 2f - spot.y) * 1.6f, size.width, size.height) }) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        // One finger on a picture in its normal size belongs to the pager.
                        if (event.changes.size > 1 || scale > 1f) {
                            val zoom = event.calculateZoom()
                            val centre = event.calculateCentroid() - Offset(size.width / 2f, size.height / 2f)
                            val next = (scale * zoom).coerceIn(1f, 6f)
                            set(next, (move - centre) * (next / scale) + centre + event.calculatePan(), size.width, size.height)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = move.x; translationY = move.y },
        contentScale = ContentScale.Fit,
    )
}
