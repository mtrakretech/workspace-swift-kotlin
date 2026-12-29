package com.violakrd.workspace.ui.notes

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.clients.ZoomPicture
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.asItIs
import com.violakrd.workspace.ui.planning.smaller
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.LocalBrand
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val noteDay = DateTimeFormatter.ofPattern("d MMMM yyyy, h:mm a", Locale.ENGLISH)

@Composable
fun NoteScreen(person: SignedIn, id: String, onBack: () -> Unit) {
    val model = person.notes
    // A copy gets a new number while it is open, so the draft is taken once.
    var draft by remember(id) { mutableStateOf(model.draft(id)) }
    if (draft == null) {
        LaunchedEffect(id) { model.list.refresh().join(); draft = model.draft(id); if (draft == null && model.list.error == null) onBack() }
        Box(Modifier.fillMaxSize().padding(LocalRoom.current)) { model.list.error?.let { Quiet(Icons.Offline, "This note could not be loaded", it, retry = onBack) } ?: Waiting() }
        return
    }
    val open = draft!!
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picture by remember { mutableStateOf<NoteFile?>(null) }
    DisposableEffect(open) { open.watchers++; onDispose { model.close(open) } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.saveNow(open) }
    LaunchedEffect(open.title, open.body, open.files, open.sketch) { if (open.isChanged) model.saveSoon(open) }

    fun attach(address: Uri, read: () -> Upload?) {
        scope.launch {
            val file = withContext(Dispatchers.IO) { runCatching(read).getOrNull() }
            when {
                file == null -> person.tell("This file could not be opened.", isProblem = true)
                file.size !in 1..(10L shl 20) -> person.tell("Choose a file of 10 MB at most.", isProblem = true)
                else -> model.attach(open, file)
            }
        }
    }
    val today = LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let { one -> attach(one) { context.asItIs(one)?.let { file -> if (file.size > 10L shl 20) context.smaller(one, file.name) else file } } } }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { one -> attach(one) { context.asItIs(one) } } }
    var shot by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { done ->
        val path = shot
        if (done && path != null) FileProvider.getUriForFile(context, "${context.packageName}.files", File(path)).let { one -> attach(one) { context.smaller(one, "Photo $today.jpg").also { File(path).delete() } } }
    }
    fun takePhoto() {
        val fresh = File(File(context.cacheDir, "opened").apply { mkdirs() }, "note-${System.currentTimeMillis()}.jpg")
        shot = fresh.path
        try { camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", fresh)) } catch (_: ActivityNotFoundException) { person.tell("This phone has no camera app.", isProblem = true) }
    }
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { answer ->
        if (answer.resultCode == Activity.RESULT_OK) GmsDocumentScanningResult.fromActivityResultIntent(answer.data)?.pdf?.uri?.let { one ->
            attach(one) { context.contentResolver.openInputStream(one)?.use { it.readBytes() }?.let { bytes -> Upload("Scan $today.pdf", "application/pdf", bytes.size.toLong()) { bytes.inputStream() } } }
        }
    }
    fun scan() {
        val options = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setPageLimit(20).setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF).setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull() ?: return
        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
            .addOnSuccessListener { scanner.launch(IntentSenderRequest.Builder(it).build()) }
            // A phone without Google's services takes a photo instead.
            .addOnFailureListener { takePhoto() }
    }
    NoteContent(
        open, person.scope, onBack, onDone = { model.saveNow(open) },
        onShare = {
            val words = listOf(open.title, open.body.plain).filter { it.isNotBlank() }.joinToString("\n")
            if (words.isBlank()) person.tell("There are no words to share yet.")
            else context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, open.title).putExtra(Intent.EXTRA_TEXT, words), null))
        },
        onAttach = { way ->
            when (way) {
                Attach.Photo -> photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                Attach.Camera -> takePhoto()
                Attach.Scan -> scan()
                Attach.File -> files.launch(arrayOf("*/*"))
            }
        },
        addressOf = { person.workspace.http.noteFile(it).toString() },
        onFile = { if (it.isPicture) picture = it else person.openFile(person.workspace.http.noteFile(it), it.name) },
    )
    picture?.let { file ->
        Dialog({ picture = null }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                ZoomPicture(privatePicture(person.workspace.http.noteFile(file).toString()), file.name, isShown = true) {}
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), Arrangement.SpaceBetween) {
                    RoundButton(Icons.Close, "Close the picture", size = 44.dp) { picture = null }
                    RoundButton(Icons.Outside, "Open in another app", size = 44.dp) { person.openFile(person.workspace.http.noteFile(file), file.name) }
                }
            }
        }
    }
}

/** A picture out of a private note is never written to the phone's cache. */
@Composable
private fun privatePicture(address: String): ImageRequest {
    val context = LocalContext.current
    return remember(address) { ImageRequest.Builder(context).data(address).diskCachePolicy(CachePolicy.DISABLED).build() }
}

enum class Attach(val words: String, val icon: ImageVector) { Photo("Choose a picture", Icons.Picture), Camera("Take a photo", Icons.Camera), Scan("Scan a document", Icons.Scan), File("Choose a file", Icons.File) }

@Composable
fun NoteContent(
    draft: NoteDraft, scope: kotlinx.coroutines.CoroutineScope, onBack: () -> Unit, onDone: () -> Unit, onShare: () -> Unit, onAttach: (Attach) -> Unit, addressOf: (NoteFile) -> String?, onFile: (NoteFile) -> Unit,
    startsDrawing: Boolean = false,
) {
    val room = LocalRoom.current
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    var cursor by remember(draft, draft.body.parts.size) { mutableStateOf<Pair<RichCursor, (NoteText) -> Unit>?>(null) }
    /** Which part of the note the cursor is in, for a new table and for taking one out. */
    var part by remember(draft) { mutableIntStateOf(draft.body.parts.lastIndex) }
    var isDrawing by rememberSaveable { mutableStateOf(startsDrawing) }
    var asksTable by remember { mutableStateOf(false) }
    var asksFile by remember { mutableStateOf(false) }
    val sketch = remember(draft) { Sketch() }
    LaunchedEffect(draft.sketch) {
        val address = draft.sketch
        if (address != sketch.written) withContext(Dispatchers.Default) { Sketch.read(address) }.let { sketch.show(address, it) }
    }
    fun drawn() {
        val before = draft.drawing
        draft.drawing = scope.launch {
            before?.join()
            val page = sketch.copy() ?: return@launch
            val address = withContext(Dispatchers.Default) { Sketch.write(page) }
            sketch.wrote(address)
            draft.change { this.sketch = address }
        }
    }
    val isTyping = WindowInsets.ime.getBottom(density) > 0
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding()).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            RoundButton(Icons.Back, "Back to notes", size = 44.dp, onClick = onBack)
            Spacer(Modifier.weight(1f))
            RoundButton(Icons.Undo, "Undo", size = 44.dp, tint = if (draft.canUndo) Viola.text else Viola.faint) { if (draft.canUndo) draft.undo() }
            RoundButton(Icons.Share, "Share", size = 44.dp, onClick = onShare)
            RoundButton(Icons.Check, "Done and save note", size = 44.dp, tint = Viola.cream) { focus.clearFocus(); isDrawing = false; onDone() }
        }
        StateLine(draft, onDone)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) {
            val least = maxHeight
            Box(Modifier.fillMaxSize().verticalScroll(scroll, enabled = !isDrawing), Alignment.TopCenter) {
                BoxWithConstraints(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                    val pageWidth = maxWidth
                    // Below the last stroke there is always room for the next one.
                    val drawnHeight = pageWidth * sketch.ratio + if (isDrawing) 400.dp else 0.dp
                    Column(Modifier.fillMaxWidth().heightIn(min = maxOf(least, drawnHeight)).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                        val title = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold, color = Viola.text, textDirection = TextDirection.Content)
                        val arabic = LocalBrand.current.arabic
                        BasicTextField(
                            draft.title, { typed -> draft.change(isTyping = true) { this.title = typed.replace('\n', ' ').take(500) } }, Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics { contentDescription = "Note title" },
                            readOnly = isDrawing, textStyle = title, cursorBrush = SolidColor(Viola.cream), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            visualTransformation = { text -> androidx.compose.ui.text.input.TransformedText(com.violakrd.workspace.ui.theme.brandText(text.text, arabic), androidx.compose.ui.text.input.OffsetMapping.Identity) },
                            decorationBox = { field -> if (draft.title.isEmpty()) Text("Title", style = title, color = Viola.faint); field() },
                        )
                        Files(draft, addressOf, onFile)
                        draft.body.parts.forEachIndexed { place, one ->
                            key(place, draft.body.parts.size) {
                                when (one) {
                                    is NotePart.Writing -> {
                                        val change = { new: NoteText -> draft.change(isTyping = true) { body = body.with(place, NotePart.Writing(new)) } }
                                        val field = rememberRichCursor(one.note)
                                        val isLast = place == draft.body.parts.lastIndex
                                        RichField(
                                            field, "Note body", MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 27.sp), Modifier.fillMaxWidth().heightIn(min = if (isLast) 220.dp else 27.dp),
                                            hint = if (draft.body.parts.size == 1) "Start writing…" else "", isLocked = isDrawing, onFocus = { cursor = field to change; part = place }, onChange = change,
                                        )
                                    }
                                    is NotePart.Table -> TableGrid(one, isDrawing, onFocus = { field, change -> cursor = field to change; part = place }, onRemove = { draft.change { body = body.withoutTable(place) }; cursor = null; part = 0 }) { rows ->
                                        draft.change(isTyping = true) { body = body.with(place, NotePart.Table(rows)) }
                                    }
                                }
                            }
                        }
                    }
                    if (isDrawing || draft.sketch != null) SketchLayer(sketch, isDrawing, scroll, Modifier.matchParentSize()) { drawn() }
                }
            }
        }
        AnimatedVisibility(isDrawing) { SketchBar(sketch) { sketch.show(null, null); draft.change { this.sketch = null } } }
        Row(
            Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = if (isTyping) 6.dp else room.calculateBottomPadding() + 8.dp).fillMaxWidth().widthIn(max = 760.dp).align(Alignment.CenterHorizontally)
                .clip(CircleShape).background(Viola.raised).border(1.dp, Viola.line, CircleShape).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
            Arrangement.SpaceBetween,
        ) {
            val now = cursor
            fun line(kind: LineKind) { now?.let { (field, change) -> change(field.line(kind)) } }
            fun mark(mark: Int) { now?.let { (field, change) -> change(field.mark(mark)) } }
            Tool(Icons.Bold, "Bold", now?.first?.has(Mark.BOLD) == true) { mark(Mark.BOLD) }
            Tool(Icons.Italic, "Italic", now?.first?.has(Mark.ITALIC) == true) { mark(Mark.ITALIC) }
            Tool(Icons.Heading, "Heading", now?.first?.kind == LineKind.Heading) { line(LineKind.Heading) }
            Tool(Icons.Checks, "Checklist", now?.first?.kind == LineKind.Check) { line(LineKind.Check) }
            Tool(Icons.Bullets, "Bulleted list", now?.first?.kind == LineKind.Bullet) { line(LineKind.Bullet) }
            Tool(Icons.Numbers, "Numbered list", now?.first?.kind == LineKind.Number) { line(LineKind.Number) }
            Tool(Icons.Table, "Table", false) { asksTable = true }
            Tool(Icons.Clip, "Attach", false) { asksFile = true }
            Tool(Icons.Pencil, "Draw", isDrawing) { focus.clearFocus(); isDrawing = !isDrawing }
        }
    }
    if (asksTable) TableDialog({ asksTable = false }) { rows, columns ->
        asksTable = false
        val at = if (draft.body.parts.getOrNull(part) is NotePart.Writing) part else draft.body.parts.lastIndex
        val place = if (at == part) cursor?.first?.value?.selection?.end else null
        draft.change { body = body.tableAt(at, place ?: (body.parts[at] as NotePart.Writing).note.text.length, rows, columns) }
        cursor = null
        part = at + 2
    }
    if (asksFile) AlertDialog(
        onDismissRequest = { asksFile = false }, containerColor = Viola.raised, title = { Text("Add to this note") }, confirmButton = {}, dismissButton = { TextButton(onClick = { asksFile = false }) { Text("Cancel", color = Viola.quiet) } },
        text = {
            Column {
                for (way in Attach.entries) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { asksFile = false; onAttach(way) }.heightIn(min = 52.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Icon(way.icon, null, Modifier.size(21.dp), Viola.cream)
                    Text(way.words, style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
    )
}

@Composable
private fun StateLine(draft: NoteDraft, onRetry: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.Center, Alignment.CenterVertically) {
    val state = draft.state
    if (state is NoteDraft.State.Failed) {
        Text("Could not save: ${state.why}", Modifier.weight(1f, fill = false).padding(vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = Viola.late)
        TextButton(onClick = onRetry) { Text("Retry", color = Viola.cream) }
    } else Text(
        when {
            draft.isUploading -> "Uploading…"
            state == NoteDraft.State.Saving -> "Saving…"
            state == NoteDraft.State.Saved -> "Saved"
            else -> draft.note.moment?.atZone(ZoneId.systemDefault())?.format(noteDay).orEmpty()
        },
        style = MaterialTheme.typography.labelMedium, color = Viola.quiet,
    )
}

@Composable
private fun Tool(icon: ImageVector, words: String, isOn: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(42.dp).clip(CircleShape).background(if (isOn) Viola.cream else Color.Transparent).focusProperties { canFocus = false }.clickable(role = Role.Button, onClick = onClick).semantics { selected = isOn }, Alignment.Center,
) { Icon(icon, words, Modifier.size(20.dp), if (isOn) Color(0xFF17150F) else Viola.text) }

@Composable
private fun Files(draft: NoteDraft, addressOf: (NoteFile) -> String?, onFile: (NoteFile) -> Unit) {
    for (file in draft.files) key(file.id) {
        Row(Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(Viola.inset).clickable(onClickLabel = "Open", role = Role.Button) { onFile(file) }, verticalAlignment = Alignment.CenterVertically) {
            val address = if (file.isPicture) addressOf(file) else null
            if (address != null) AsyncImage(privatePicture(address), file.name, Modifier.weight(1f).heightIn(min = 80.dp, max = 340.dp), contentScale = ContentScale.Fit)
            else {
                Icon(if (file.isPicture) Icons.Picture else Icons.File, null, Modifier.padding(start = 14.dp).size(20.dp), Viola.cream)
                Words(file.name, Modifier.weight(1f).padding(12.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            }
            IconButton(onClick = { draft.change { files = files - file } }) { Icon(Icons.Close, "Remove ${file.name}", Modifier.size(18.dp), Viola.quiet) }
        }
    }
}

@Composable
private fun TableGrid(table: NotePart.Table, isLocked: Boolean, onFocus: (RichCursor, (NoteText) -> Unit) -> Unit, onRemove: () -> Unit, onChange: (List<List<NoteCell>>) -> Unit) = Column(Modifier.padding(vertical = 8.dp)) {
    val latest by rememberUpdatedState(table)
    val columns = table.rows.maxOf { it.size }
    BoxWithConstraints {
        // Many columns keep a width in which one can write, and the table moves sideways.
        val width = maxOf(maxWidth / columns, 92.dp)
        Column(Modifier.horizontalScroll(rememberScrollState()).border(1.dp, Color(0xFF52525B))) {
            table.rows.forEachIndexed { row, cells ->
                Row(Modifier.height(IntrinsicSize.Min)) {
                    cells.forEachIndexed { column, cell ->
                        val change = { new: NoteText -> onChange(latest.rows.mapIndexed { r, all -> if (r != row) all else all.mapIndexed { c, old -> if (c != column) old else old.copy(note = new) } }) }
                        val field = rememberRichCursor(cell.note)
                        RichField(
                            field, "Row ${row + 1}, column ${column + 1}", MaterialTheme.typography.bodyMedium.copy(fontWeight = if (cell.isHeader) FontWeight.Bold else FontWeight.Normal),
                            Modifier.width(width).fillMaxHeight().border(0.5.dp, Color(0xFF52525B)).padding(8.dp), isLocked = isLocked, onFocus = { onFocus(field, change) }, onChange = change,
                        )
                    }
                }
            }
        }
    }
    // It keeps its room while one draws, so the text stays under its drawing.
    TextButton(onClick = onRemove, Modifier.align(Alignment.End), enabled = !isLocked) { Text("Remove table", style = MaterialTheme.typography.labelMedium, color = if (isLocked) Color.Transparent else Viola.quiet) }
}

@Composable
private fun TableDialog(onClose: () -> Unit, onChoose: (Int, Int) -> Unit) {
    var rows by remember { mutableIntStateOf(2) }
    var columns by remember { mutableIntStateOf(2) }
    AlertDialog(
        onDismissRequest = onClose, containerColor = Viola.raised, title = { Text("Table size") },
        text = { Column { Count("Rows", rows, 20) { rows = it }; Count("Columns", columns, 10) { columns = it } } },
        confirmButton = { TextButton(onClick = { onChoose(rows, columns) }) { Text("Insert table", color = Viola.cream) } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = Viola.quiet) } },
    )
}

@Composable
private fun Count(title: String, value: Int, most: Int, onChange: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    IconButton(onClick = { onChange(value - 1) }, enabled = value > 1) { Icon(Icons.Minus, "Fewer", Modifier.size(20.dp)) }
    Text("$value", Modifier.widthIn(min = 28.dp), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    IconButton(onClick = { onChange(value + 1) }, enabled = value < most) { Icon(Icons.Plus, "More", Modifier.size(20.dp)) }
}

@Composable
private fun SketchBar(sketch: Sketch, onClear: () -> Unit) {
    var asksColor by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Viola.raised).border(1.dp, Viola.line, RoundedCornerShape(24.dp)).padding(6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.SpaceBetween) { for (tool in SketchTool.entries) Tool(tool.icon, tool.name, sketch.tool == tool) { sketch.tool = tool } }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClickLabel = "Choose", role = Role.Button) { asksColor = true }.semantics { contentDescription = "Drawing color" }, Alignment.Center) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(sketch.color).border(1.5.dp, Color.White.copy(alpha = 0.4f), CircleShape))
            }
            for (width in listOf(2, 4, 8, 16, 24)) Box(
                Modifier.size(42.dp).clip(CircleShape).background(if (sketch.width == width) Viola.cream.copy(alpha = 0.18f) else Color.Transparent).clickable(role = Role.RadioButton) { sketch.width = width }.semantics { contentDescription = "$width points wide"; selected = sketch.width == width }, Alignment.Center,
            ) { Box(Modifier.size(width.dp).clip(CircleShape).background(Viola.text)) }
            TextButton(onClick = onClear) { Text("Clear", color = Viola.late) }
        }
    }
    if (asksColor) ColorDialog("Drawing color", sketch.color, { sketch.color = Color(android.graphics.Color.parseColor(it)); asksColor = false }) { asksColor = false }
}
