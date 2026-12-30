package com.violakrd.workspace.ui.planning

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.WorkspaceZone
import com.violakrd.workspace.core.ClientRef
import com.violakrd.workspace.core.Member
import com.violakrd.workspace.core.PlannedModes
import com.violakrd.workspace.core.TaskMode
import com.violakrd.workspace.core.TaskPhase
import com.violakrd.workspace.core.Upload
import com.violakrd.workspace.core.WorkDays
import com.violakrd.workspace.core.WorkLimits
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset

@Immutable
/** One choice. [isPlain] is for things that have no face, such as a model. */
data class Option(val id: Int, val name: String, val picture: String? = null, val isPlain: Boolean = false, val isClient: Boolean = false)

/** A client has a logo, a person a photo in a circle. */
@Composable
private fun OptionPicture(one: Option, size: androidx.compose.ui.unit.Dp) { if (one.isClient) Logo(one.picture, one.name, size) else Portrait(one.picture, one.name, size) }

fun List<ClientRef>.asOptions(): List<Option> = mapNotNull { one -> one.id?.let { Option(it, one.name, one.mainLogoUrl, isClient = true) } }
@JvmName("peopleAsOptions")
fun List<Member>.asOptions(): List<Option> = map { Option(it.id, it.name, it.avatarUrl) }

/** One line of a form: its name, and at its end what was chosen. */
@Composable
fun FormRow(title: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, end: @Composable RowScope.() -> Unit) {
    val whole = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
        .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp)
    // Beside a long choice large words would break letter by letter, so the choice goes below them.
    if (isLargeText) FlowRow(whole, Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(title, Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodyLarge, color = Viola.quiet)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = end)
    } else Row(
        whole,
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Viola.quiet)
        end()
    }
}

@Composable
fun ChoiceRow(title: String, options: List<Option>, chosen: Set<Int>, most: Int = 1, onChoose: (Set<Int>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    FormRow(title, onClick = { open = true }) {
        val picked = options.filter { it.id in chosen }
        when (picked.size) {
            0 -> Text("Choose", style = MaterialTheme.typography.bodyLarge, color = Viola.faint)
            1 -> {
                if (!picked[0].isPlain) OptionPicture(picked[0], 28.dp)
                Words(picked[0].name, Modifier.widthIn(max = 180.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            }
            else -> if (picked.none { it.isClient }) Faces(picked.map { it.name to it.picture }, size = 28.dp) else Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                picked.take(4).forEach { OptionPicture(it, 28.dp) }
                if (picked.size > 4) Text("+${picked.size - 4}", style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
            }
        }
        Icon(Icons.Right, null, Modifier.size(16.dp), Viola.faint)
    }
    if (open) ChoiceSheet(title, options, chosen, most, onChoose) { open = false }
}

@Composable
internal fun ChoiceSheet(title: String, options: List<Option>, chosen: Set<Int>, most: Int, onChoose: (Set<Int>) -> Unit, onClose: () -> Unit) {
    var search by remember { mutableStateOf("") }
    val isSearched = options.size > 8 || options.size > 4 && options.any { it.isClient || it.picture != null }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Viola.raised, sheetState = state) {
        // The title and the search stay where they are: the list below moves, and a short answer does not pull the sheet down.
        Column(Modifier.then(if (options.size > 8) Modifier.fillMaxHeight(0.92f) else Modifier).imePadding()) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                if (most > 1) TextButton(onClick = onClose) { Text("Done", color = Viola.cream) }
            }
            if (isSearched) Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) { com.violakrd.workspace.ui.clients.SearchField(search, "Search") { search = it } }
            LazyColumn(Modifier.weight(1f, fill = options.size > 8), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(options.filter { it.name.contains(search.trim(), ignoreCase = true) }, key = { it.id }) { one ->
                    val isChosen = one.id in chosen
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (isChosen) Viola.cream.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable {
                                when {
                                    most == 1 -> { onChoose(setOf(one.id)); onClose() }
                                    isChosen -> onChoose(chosen - one.id)
                                    chosen.size < most -> onChoose(chosen + one.id)
                                }
                            }.padding(8.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        if (!one.isPlain) OptionPicture(one, 38.dp)
                        Words(one.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        if (isChosen) Icon(Icons.Check, "Chosen", Modifier.size(20.dp), Viola.cream)
                    }
                }
            }
        }
    }
}

/** A few short choices side by side. */
@Composable
fun <T> Chips(options: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) {
    // The chosen one can be further along the row than the screen is wide.
    // Only the row itself moves: the page around it stays where it is.
    val scroll = rememberScrollState()
    var end by remember { mutableIntStateOf(0) }
    // Kurdish and Arabic rows begin at the right, and the scroll counts from there.
    val isFromRight = LocalLayoutDirection.current == LayoutDirection.Rtl
    LaunchedEffect(end > 0) { if (end > scroll.viewportSize) scroll.scrollTo(end - scroll.viewportSize) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp)) {
        for ((value, name) in options) FilterChip(
            value == chosen, { onChoose(value) }, { Text(name, Modifier.padding(vertical = 4.dp)) }, if (value == chosen) Modifier.onPlaced { place -> val bounds = place.boundsInParent(); end = (if (isFromRight) (place.parentLayoutCoordinates?.size?.width ?: 0) - bounds.left else bounds.right).toInt() } else Modifier, shape = CircleShape,
            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Viola.cream, selectedLabelColor = Viola.onCream),
        )
    }
}

@Composable
fun SwitchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Viola.quiet)
    Switch(on, null, Modifier.minimumInteractiveComponentSize(), colors = SwitchDefaults.colors(checkedTrackColor = Viola.cream, checkedThumbColor = Viola.onCream))
}

@Composable
fun DayRow(title: String, day: LocalDate, from: LocalDate? = null, onChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    FormRow(title, onClick = { open = true }) { Text(day.format(Clock.day), style = MaterialTheme.typography.titleSmall, color = Viola.cream) }
    if (open) DayDialog(day, onChange, from = from) { open = false }
}

/** A day in a box of its own, beside the fields for words and looking like them. No day before [from] can be chosen. */
@Composable
fun DayField(title: String, day: LocalDate, modifier: Modifier = Modifier, from: LocalDate? = null, onChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val words = day.format(Clock.dayOfYear)
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
        Row(
            Modifier.fillMaxWidth().clip(shape).background(Color(0xFF141517)).border(1.dp, Viola.line, shape).clickable(role = Role.Button) { open = true }
                .heightIn(min = 56.dp).padding(horizontal = 14.dp).semantics(mergeDescendants = true) { contentDescription = title },
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.Calendar, null, Modifier.size(18.dp), Viola.cream)
            Text(words, style = MaterialTheme.typography.bodyLarge.copy(fontSize = tight(15, 1.2f)), maxLines = 1)
        }
    }
    if (open) DayDialog(day, onChange, from = from) { open = false }
}

@Composable
fun DayDialog(day: LocalDate, onChoose: (LocalDate) -> Unit, onRemove: (() -> Unit)? = null, from: LocalDate? = null, onClose: () -> Unit) {
    // The picker counts in UTC days, whatever the phone's zone is.
    val first = from?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
    val state = rememberDatePickerState(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), selectableDates = if (first == null) DatePickerDefaults.AllDates else remember(first) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= first
            override fun isSelectableYear(year: Int) = year >= from.year
        }
    })
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onChoose(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onClose()
            }) { Text("Choose", color = Viola.cream) }
        },
        dismissButton = {
            if (onRemove == null) TextButton(onClick = onClose) { Text("Cancel", color = Viola.quiet) }
            else TextButton(onClick = { onRemove(); onClose() }) { Text("Remove the day", color = Viola.quiet) }
        },
    ) { DatePicker(state, showModeToggle = false) }
}

@Composable
fun TimeRow(title: String, time: LocalTime, onChange: (LocalTime) -> Unit) {
    var open by remember { mutableStateOf(false) }
    FormRow(title, onClick = { open = true }) { Text(time.format(Clock.time), style = MaterialTheme.typography.titleSmall, color = Viola.cream) }
    if (open) {
        val state = rememberTimePickerState(time.hour, time.minute, is24Hour = false)
        TimePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { onChange(LocalTime.of(state.hour, state.minute)); open = false }) { Text("Choose", color = Viola.cream) } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel", color = Viola.quiet) } },
            title = { TimePickerDialogDefaults.Title(TimePickerDisplayMode.Picker) },
        ) { TimePicker(state) }
    }
}

/** Post, Prepare, both or Production, with the days that go with it. */
@Composable
fun DaysRows(days: WorkDays, onChange: (WorkDays) -> Unit) {
    Chips(PlannedModes.map { it to when (it) { TaskMode.Post -> "Post"; TaskMode.Prepare -> "Prepare"; TaskMode.Both -> "Prepare and post"; else -> "Production" } }, days.mode) { onChange(days.copy(mode = it)) }
    if (days.mode == TaskMode.Prepare || days.mode == TaskMode.Both) DayRow(TaskPhase.Prepare.label, days.prepare) { onChange(days.copy(prepare = it)) }
    if (days.mode == TaskMode.Post || days.mode == TaskMode.Both) DayRow(TaskPhase.Post.label, days.post) { onChange(days.copy(post = it)) }
    if (days.mode == TaskMode.Production) DayRow(TaskPhase.Production.label, days.production) { onChange(days.copy(production = it)) }
}

private val week = listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)

@Composable
fun WeekdayRow(chosen: Set<DayOfWeek>, onChange: (Set<DayOfWeek>) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp)) {
        for (day in week) {
            val on = day in chosen
            Box(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Viola.cream else Viola.inset)
                    .clickable(role = Role.Checkbox) { onChange(if (on) chosen - day else chosen + day) },
                Alignment.Center,
            ) { Text(day.name.take(1) + day.name.substring(1, 3).lowercase(), style = MaterialTheme.typography.labelSmall, color = if (on) Viola.onCream else Viola.text, maxLines = 1) }
        }
    }
}

/** A chosen file with its address on the phone, for its small picture. */
@Immutable
data class Chosen(val address: Uri, val upload: Upload)

/** The files of a whole folder, each with its place inside it, such as `Logos/print/black.pdf`. */
suspend fun Context.filesInside(tree: Uri): List<Pair<Chosen, String>> = withContext(Dispatchers.IO) {
    val found = mutableListOf<Pair<Chosen, String>>()
    fun walk(id: String, path: String, depth: Int) {
        val inside = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        contentResolver.query(inside, columns, null, null, null)?.use { row ->
            while (row.moveToNext()) {
                val child = row.getString(0)
                val name = row.getString(1) ?: continue
                if (name.startsWith(".")) continue
                if (row.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) { if (depth < 12) walk(child, "$path/$name", depth + 1) }
                else {
                    val address = DocumentsContract.buildDocumentUriUsingTree(tree, child)
                    upload(address, asItIs = true)?.let { found += Chosen(address, it) to "$path/$name" }
                }
            }
        }
    }
    val root = DocumentsContract.getTreeDocumentId(tree)
    var name = "Folder"
    contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, root), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0)?.let { found -> name = found } }
    walk(root, name, 0)
    found
}

/** One chosen file without any change to it. */
internal fun Context.asItIs(address: Uri): Upload? = upload(address, asItIs = true)

/** A picture in a form that the server reads, and any other file as it is. */
internal fun Context.readable(address: Uri): Upload? = upload(address)

/** A file of a brand goes to the server exactly [asItIs]. For a task, a picture that the server cannot read becomes a JPEG. */
private fun Context.upload(address: Uri, asItIs: Boolean = false): Upload? = runCatching {
    var name = "file"
    var size = -1L
    contentResolver.query(address, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { row ->
        if (row.moveToFirst()) {
            row.getString(0)?.let { name = it }
            if (!row.isNull(1)) size = row.getLong(1)
        }
    }
    // Some places do not say how large a file is, and the server wants to know before it comes.
    if (size < 0) size = contentResolver.openInputStream(address)!!.use { stream -> generateSequence { stream.read(ByteArray(64 * 1024)).takeIf { it >= 0 } }.sumOf { it.toLong() } }
    val type = contentResolver.getType(address) ?: "application/octet-stream"
    if (!asItIs && type.startsWith("image/") && (type !in readable || size > 10L shl 20)) return smaller(address, name)
    val resolver = contentResolver
    Upload(name, type, size) { resolver.openInputStream(address) ?: throw java.io.FileNotFoundException(name) }
}.getOrNull()

/** The picture formats the server reads. */
private val readable = setOf("image/jpeg", "image/png", "image/webp", "image/gif")

/** A photo, upright and no longer than [most] at its longer side. */
internal fun Context.picture(address: Uri, most: Int): Bitmap? {
    return if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, address)) { decoder, info, _ ->
        val scale = minOf(1f, most / maxOf(info.size.width, info.size.height).toFloat())
        decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(address)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply { inSampleSize = (maxOf(bounds.outWidth, bounds.outHeight) / most).coerceAtLeast(1).takeHighestOneBit() }
        val turn = contentResolver.openInputStream(address)?.use { stream ->
            when (android.media.ExifInterface(stream).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 0)) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f }
        } ?: 0f
        contentResolver.openInputStream(address)?.use { BitmapFactory.decodeStream(it, null, options) }?.let {
            if (turn == 0f) it else Bitmap.createBitmap(it, 0, 0, it.width, it.height, android.graphics.Matrix().apply { postRotate(turn) }, true)
        }
    }
}

/** Any other picture, and a very large one, becomes a JPEG of at most 3000 points. */
internal fun Context.smaller(address: Uri, name: String, most: Int = 3000, quality: Int = 88): Upload? {
    val picture = picture(address, most)
    val bytes = ByteArrayOutputStream().also { picture?.compress(Bitmap.CompressFormat.JPEG, quality, it) ?: return null }.toByteArray()
    return Upload(name.substringBeforeLast('.') + ".jpg", "image/jpeg", bytes.size.toLong()) { bytes.inputStream() }
}

@Composable
fun UploadRows(files: List<Chosen>, most: Int = WorkLimits.FILES, picturesOnly: Boolean = false, asTheyAre: Boolean = false, onChange: (List<Chosen>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    val latest by rememberUpdatedState(files)
    fun add(addresses: List<Uri>) {
        if (addresses.isEmpty()) return
        scope.launch {
            val opened = withContext(Dispatchers.IO) { addresses.take(most - latest.size).map { it to context.upload(it, asTheyAre) } }
            problem = if (opened.any { it.second == null }) "One of them could not be opened." else null
            onChange(latest + opened.mapNotNull { (address, upload) -> upload?.let { Chosen(address, it) } })
        }
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxOf(2, most)), ::add)
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::add)

    for (file in files) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Viola.inset), Alignment.Center) {
            if (file.upload.isImage) AsyncImage(file.address, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.File, null, Modifier.size(18.dp), Viola.cream)
        }
        Words(file.upload.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        Text(android.text.format.Formatter.formatShortFileSize(context, file.upload.size), style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
        RoundButton(Icons.Close, "Remove ${file.upload.name}", size = 34.dp, tint = Viola.quiet) { onChange(files - file) }
    }
    if (files.size < most) Row(Modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp)) {
        SmallButton(if (picturesOnly) "Add pictures" else "Photos", Icons.Picture) {
            photos.launch(PickVisualMediaRequest(if (picturesOnly) ActivityResultContracts.PickVisualMedia.ImageOnly else ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        }
        if (!picturesOnly) SmallButton("Files", Icons.Clip) { documents.launch(arrayOf("*/*")) }
    }
    problem?.let { Text(it, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall, color = Viola.late) }
}

@Composable
fun SmallButton(text: String, icon: ImageVector, color: Color = Viola.cream, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(Viola.inset).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(17.dp), color)
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

/** Web addresses, each on a line of its own, with an empty one waiting at the end. */
@Composable
fun LinkRows(links: List<String>, onChange: (List<String>) -> Unit) {
    links.forEachIndexed { place, link ->
        Field(if (place == 0) "Links" else "Link ${place + 1}", link, { typed ->
            val all = links.toMutableList().also { it[place] = typed.trim() }
            onChange(if (all.last().isNotEmpty() && all.size < WorkLimits.LINKS) all + "" else all)
        }, Modifier.padding(horizontal = 8.dp), hint = "https://", keyboard = KeyboardType.Uri)
    }
}

/** The days that Production and Reports look at. */
data class DayRange(val from: LocalDate, val to: LocalDate) {
    /** The month these days are, when they are exactly one. */
    val month: YearMonth? get() = YearMonth.from(from).takeIf { of(it) == this }
    val words: String get() = month?.format(Clock.month) ?: "${from.format(Clock.shortDay)} to ${to.format(Clock.shortDay)} ${to.year}"

    /** A whole month further or back. */
    fun step(months: Long): DayRange = of(YearMonth.from(from).plusMonths(months))

    companion object {
        fun of(month: YearMonth) = DayRange(month.atDay(1), month.atEndOfMonth())
        fun thisMonth() = of(YearMonth.now(WorkspaceZone))
    }
}

@Composable
fun DaysSheet(range: DayRange, onChoose: (DayRange) -> Unit, onClose: () -> Unit) {
    var chosen by remember { mutableStateOf(range) }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Viola.raised) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 40.dp), Arrangement.spacedBy(8.dp)) {
            Text("Which days", Modifier.padding(4.dp), style = MaterialTheme.typography.headlineSmall)
            DayRow("From", chosen.from) { chosen = DayRange(it, maxOf(it, chosen.to)) }
            DayRow("Through", chosen.to) { chosen = DayRange(minOf(it, chosen.from), it) }
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) {
                QuietButton("This month", Modifier.weight(1f)) { onChoose(DayRange.thisMonth()); onClose() }
                MainButton("Show", Modifier.weight(1f)) { onChoose(chosen); onClose() }
            }
        }
    }
}
