package com.violakrd.workspace.ui.brand

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What lies on the desk, and what is written in the form beside it. */
data class FontDeskState(
    val fonts: List<DeskFont> = emptyList(), val names: Map<Int, String> = emptyMap(), val archive: String = "viola-fonts", val presets: Map<String, Map<Int, String>> = emptyMap(),
    val words: String = "The quick brown fox — مرحبا بالعالم — سڵاو", val isRtl: Boolean = false, val size: Int = 36, val isBusy: Boolean = false, val note: String? = null,
) {
    val chosen: List<DeskFont> get() = fonts.filter { it.isChosen }
}

/** The fonts stay on the desk while the person looks at other screens. Their files lie in the cache and go at sign-out. */
@Stable
class FontDesk(private val person: SignedIn) {
    private val folder get() = File(person.graph.context.cacheDir, "opened/fonts")
    var state by mutableStateOf(FontDeskState(presets = person.graph.settings.fontPresets))
    val library = Remote(person) { person.workspace.fonts.all() }

    private fun work(what: suspend () -> Unit) {
        if (state.isBusy) return
        state = state.copy(isBusy = true, note = null)
        person.scope.launch {
            try { what() } catch (problem: FontProblem) { say(problem.message.orEmpty()) } catch (_: IOException) { say("This file could not be read. Choose it again.") } finally { state = state.copy(isBusy = false) }
        }
    }
    private fun say(words: String) { state = state.copy(note = words) }
    fun change(font: DeskFont) { state = state.copy(fonts = state.fonts.map { if (it.id == font.id) font else it }) }

    fun add(context: Context, files: List<Uri>) = work {
        val new = mutableListOf<DeskFont>()
        try {
            withContext(Dispatchers.IO) {
                for (address in files) {
                    val name = context.asItIs(address)?.name ?: throw IOException()
                    val left = FontFiles.MOST_TOGETHER - new.sumOf { it.original.length() }
                    val stream = context.contentResolver.openInputStream(address) ?: throw IOException()
                    when {
                        FontFiles.isZip(name) -> new += FontFiles.unpack(stream, folder, left)
                        FontFiles.isFont(name) -> stream.use { new += FontFiles.take(name, it, folder, left) }
                        else -> throw FontProblem("$name is no font and no ZIP.")
                    }
                }
            }
        } catch (problem: Exception) {
            new.forEach { it.original.delete() }
            throw problem
        }
        state = state.copy(fonts = state.fonts + new)
        say("${many(new.size, "font")} added. The originals stay unchanged.")
    }

    fun remove(font: DeskFont) {
        state = state.copy(fonts = state.fonts - font)
        setOfNotNull(font.original, font.edited, font.previous).forEach { it.delete() }
    }

    fun rename() {
        val changes = FontNames.filled(state.names)
        FontNames.problem(state.names)?.let { return say(it) }
        if (state.chosen.isEmpty()) return say("Select fonts first.")
        work {
            val new = withContext(Dispatchers.IO) {
                state.fonts.associate { font ->
                    font.id to if (!font.isChosen) font else try {
                        val file = File(folder, "${font.id}-${System.nanoTime()}").apply { writeBytes(FontNames.renamed(font.edited.readBytes(), changes)) }
                        font.copy(edited = file, previous = font.edited, problem = null)
                    } catch (problem: FontProblem) { font.copy(problem = problem.message) }
                }
            }
            // The person may have written a file's name meanwhile.
            state = state.copy(fonts = state.fonts.map { font -> new[font.id]?.let { font.copy(edited = it.edited, previous = it.previous, problem = it.problem) } ?: font })
            val failed = new.values.count { it.isChosen && it.problem != null }
            say(if (failed == 0) "The new names are in the selected fonts." else "${many(failed, "font")} could not be changed. The reason stands under the name.")
        }
    }
    fun undo() { state = state.copy(fonts = state.fonts.map { font -> font.previous?.takeIf { font.isChosen }?.let { font.copy(edited = it, previous = null, problem = null) } ?: font }) }
    fun reset() { state = state.copy(fonts = state.fonts.map { if (it.isChosen) it.copy(edited = it.original, previous = null, problem = null) else it }) }

    fun keepPreset(name: String) {
        val presets = state.presets + (name.trim() to FontNames.filled(state.names))
        person.graph.settings.fontPresets = presets
        state = state.copy(presets = presets, note = "The preset is saved on this phone.")
    }

    fun save() {
        val fonts = state.chosen
        if (fonts.isEmpty()) return say("Select fonts first.")
        work {
            var saved = 0
            val worked = person.attempt { for (font in fonts) { person.workspace.fonts.save(font.copy(name = FontFiles.safe(font.name))); saved++ } }
            library.refresh()
            say(if (worked) "The selected fonts are in the shared library." else "$saved of ${fonts.size} fonts were saved. The others are not in the library.")
        }
    }

    suspend fun pack(): File? = withContext(Dispatchers.IO) {
        try { File(folder.apply { mkdirs() }, "package.zip").also { file -> file.outputStream().use { FontFiles.pack(state.chosen, it) } } } catch (_: IOException) { null }
    }
}

class FontActions(
    val onChange: (FontDeskState) -> Unit = {}, val onFont: (DeskFont) -> Unit = {}, val onRemove: (DeskFont) -> Unit = {}, val onAdd: () -> Unit = {}, val onRename: () -> Unit = {}, val onUndo: () -> Unit = {}, val onReset: () -> Unit = {},
    val onKeepPreset: (String) -> Unit = {}, val onDownload: (DeskFont) -> Unit = {}, val onZip: () -> Unit = {}, val onSave: () -> Unit = {}, val onShared: (SharedFont, Boolean) -> Unit = { _, _ -> }, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {},
)

@Composable
fun FontScreen(person: SignedIn, onBack: () -> Unit) {
    val desk = person.fonts
    val context = androidx.compose.ui.platform.LocalContext.current
    val keeper = rememberKeeper(person)
    val saver = rememberSaver(person)
    // Phones know few kinds of font by name, so every file may be chosen and the name decides.
    val pick = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) desk.add(context, it) }
    fun keep(file: File, name: String) = keeper {
        val saved = person.graph.downloads.keep(name, file)
        if (saved == null) person.tell("This file could not be saved.", isProblem = true) else person.tell("Saved to Downloads/Viola: $saved")
    }
    LaunchedEffect(Unit) { desk.library.refresh() }
    FontContent(desk.state, desk.library.value, desk.library.error, FontActions(
        { desk.state = it }, desk::change, desk::remove, { pick.launch(arrayOf("*/*")) }, desk::rename, desk::undo, desk::reset, desk::keepPreset, { keep(it.edited, FontFiles.safe(it.name)) },
        {
            if (desk.state.chosen.isEmpty()) person.tell("Select fonts first.", isProblem = true)
            else person.scope.launch { desk.pack()?.let { keep(it, FontFiles.safe(desk.state.archive.removeSuffix(".zip")) + ".zip") } ?: person.tell("The ZIP could not be made.", isProblem = true) }
        },
        desk::save, { font, isEdited -> saver(person.workspace.fonts.address(font, isEdited), FontFiles.safe(font.name)) }, { desk.library.refresh() }, onBack,
    ))
}

@Composable
fun FontContent(state: FontDeskState, library: List<SharedFont>?, problem: String?, actions: FontActions, search: String = "") {
    var words by remember { mutableStateOf(search) }
    var naming by remember { mutableStateOf(false) }
    ListPage("Font", actions.onBack) {
        item("add") {
            Panel(Wide) {
                Text("Font Studio", style = MaterialTheme.typography.titleMedium)
                Text("Change the names inside fonts, try them and share them. TTF and OTF can be changed; other formats stay as they are. Up to 20 MB each and 100 MB at once.", Modifier.padding(top = 4.dp, bottom = 12.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                MainButton("Add fonts or a ZIP", Modifier.fillMaxWidth(), busy = state.isBusy, icon = Icons.Upload, onClick = actions.onAdd)
                state.note?.let { Hint(it, Modifier.padding(top = 10.dp)) }
            }
        }
        if (state.fonts.isNotEmpty()) {
            item("fonts") { FontList(state, words, { words = it }, actions) }
            item("names") { FontNamesPart(state, actions) { naming = true } }
            item("try") { Playground(state, actions.onChange) }
        }
        library(library, problem, actions)
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        Question("Save preset", { Field("Preset name", name, { name = it }) }, "Save", onNo = { naming = false }) { if (name.isNotBlank()) { actions.onKeepPreset(name); naming = false } }
    }
}

@Composable
private fun FontList(state: FontDeskState, search: String, onSearch: (String) -> Unit, actions: FontActions) = Panel(Wide) {
    fun all(on: Boolean) = actions.onChange(state.copy(fonts = state.fonts.map { it.copy(isChosen = on) }))
    SectionTitle("Fonts", count = state.fonts.size)
    if (state.fonts.size > 6) SearchField(search, "Search fonts", onSearch)
    FlowRow(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        SmallButton("Select all", Icons.CheckAll) { all(true) }
        if (state.chosen.isNotEmpty()) { SmallButton("Clear selection", Icons.Close) { all(false) }; if (state.chosen.any { it.isChanged }) SmallButton("Reset selected", Icons.Undo, onClick = actions.onReset) }
    }
    for (font in state.fonts.filter { it.name.contains(search.trim(), ignoreCase = true) }) key(font.id) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(font.isChosen, { actions.onFont(font.copy(isChosen = it)) }, Modifier.semantics { contentDescription = "Select ${font.name}" }, colors = CheckboxDefaults.colors(checkedColor = Viola.cream, checkmarkColor = Viola.onCream))
            Field(if (font.isChanged) "File name · changed" else "File name", font.name, { actions.onFont(font.copy(name = it)) }, Modifier.weight(1f).padding(vertical = 4.dp), problem = font.problem)
            RoundButton(Icons.Download, "Download ${font.name}", size = 44.dp) { actions.onDownload(font) }
            RoundButton(Icons.Close, "Take ${font.name} off the list", size = 44.dp, tint = Viola.quiet) { actions.onRemove(font) }
        }
    }
    HorizontalDivider(Modifier.padding(vertical = 10.dp), color = Viola.line)
    Field("Name of the ZIP", state.archive, { actions.onChange(state.copy(archive = it)) })
    FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp), maxItemsInEachRow = if (isLargeText) 1 else 2) {
        QuietButton("Download ZIP", Modifier.weight(1f), Icons.Archive, onClick = actions.onZip)
        MainButton("Save to library", Modifier.weight(1f), enabled = state.chosen.isNotEmpty(), busy = state.isBusy, onClick = actions.onSave)
    }
}

@Composable
private fun FontNamesPart(state: FontDeskState, actions: FontActions, onKeep: () -> Unit) = Panel(Wide) {
    var isLong by remember { mutableStateOf(false) }
    Text("Names inside the fonts", style = MaterialTheme.typography.titleMedium)
    Text("Only filled fields change, in every selected font and every language it has them in. A name that a font does not have is not added.", Modifier.padding(top = 4.dp, bottom = 10.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    if (state.presets.isNotEmpty()) PickRow("Load preset", state.presets.keys.map { it to it }, null) { name -> if (name != null) actions.onChange(state.copy(names = state.presets.getValue(name))) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val filled = state.names.filterValues { it.isNotEmpty() }.keys
        for ((id, name) in FontNames.fields.filterIndexed { place, one -> isLong || place < 4 || one.first in filled }) key(id) { Field(name, state.names[id].orEmpty(), { actions.onChange(state.copy(names = state.names + (id to it))) }) }
        if (!isLong) SmallButton("Show all 16 names", Icons.Down) { isLong = true }
        MainButton("Apply to ${many(state.chosen.size, "font")}", Modifier.fillMaxWidth(), enabled = state.chosen.isNotEmpty(), busy = state.isBusy, onClick = actions.onRename)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.chosen.any { it.previous != null }) SmallButton("Undo last change", Icons.Undo, onClick = actions.onUndo)
            if (filled.isNotEmpty()) { SmallButton("Save as preset", Icons.Bookmark, onClick = onKeep); SmallButton("Clear the fields", Icons.Close) { actions.onChange(state.copy(names = emptyMap())) } }
        }
    }
}

@Composable
private fun Playground(state: FontDeskState, onChange: (FontDeskState) -> Unit) = Panel(Wide) {
    val file = state.chosen.firstOrNull()?.edited
    val family by produceState<FontFamily?>(null, file) { value = file?.let { withContext(Dispatchers.IO) { runCatching { FontFamily(Typeface.createFromFile(it)) }.getOrNull() } } }
    Text("Playground", style = MaterialTheme.typography.titleMedium)
    Text(state.chosen.firstOrNull()?.name ?: "Select a font to try it.", Modifier.padding(top = 2.dp, bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    CompositionLocalProvider(LocalLayoutDirection provides if (state.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Inset(Modifier.fillMaxWidth()) { Text(state.words, Modifier.fillMaxWidth(), fontFamily = family, fontSize = state.size.sp, lineHeight = (state.size * 1.4f).sp, color = Viola.text) }
    }
    Field("Words to try", state.words, { onChange(state.copy(words = it)) }, Modifier.padding(top = 12.dp), lines = 2)
    AmountRow("Size", state.size, 12..100, " px") { onChange(state.copy(size = it)) }
    SwitchRow("Right to left", state.isRtl) { onChange(state.copy(isRtl = it)) }
}

private fun LazyListScope.library(library: List<SharedFont>?, problem: String?, actions: FontActions) {
    item("library") {
        Panel(Wide) {
            SectionTitle("Shared library", count = library?.size)
            Loaded(library, problem, "The library", actions.onRetry) { fonts ->
                if (fonts.isEmpty()) Text("No saved fonts.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                for (font in fonts) key(font.id) {
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                        Text(font.name, style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SmallButton("Original", Icons.Download) { actions.onShared(font, false) }; SmallButton("Edited", Icons.Download) { actions.onShared(font, true) } }
                    }
                }
            }
        }
    }
}
