package com.violakrd.workspace.ui.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.IntentCompat
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.Panel
import com.violakrd.workspace.ui.parts.Quiet
import com.violakrd.workspace.ui.parts.Waiting
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import com.violakrd.workspace.ui.tools.IdeaForm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What another app handed over, until the person says where it goes. */
class Shared(val words: SharedWords, val files: List<Uri>) {
    val isEmpty: Boolean get() = files.isEmpty() && words.text.isBlank()

    companion object {
        const val MOST = 30

        /** Null when the intent shares nothing. */
        fun of(intent: Intent?, context: Context): Shared? {
            if (intent?.action != Intent.ACTION_SEND && intent?.action != Intent.ACTION_SEND_MULTIPLE) return null
            val files = if (intent.action == Intent.ACTION_SEND) listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                else IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
            // Only files that the other app lends. An address of this app's own folders would let it send out what is private here.
            val lent = files.filter { it.scheme == "content" && it.authority?.substringAfter('@')?.startsWith(context.packageName) == false }
            return Shared(SharedWords(intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString().orEmpty(), intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()), lent.distinct().take(MOST)).takeUnless { it.isEmpty }
        }
    }
}

private enum class Way { Client, Idea }

/** Asks where the shared things belong. Each way ends in the same form or list that the section itself has. */
@Composable
fun ShareScreen(person: SignedIn, shared: Shared, onFiles: (Int, ClientSection) -> Unit, onNote: (String) -> Unit, onChat: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var way by remember { mutableStateOf<Way?>(null) }
    var category by remember { mutableStateOf<InspirationBoard.Category?>(null) }
    val files by produceState<List<Chosen>?>(null, shared) {
        value = withContext(Dispatchers.IO) { shared.files.mapNotNull { one -> context.asItIs(one)?.let { Chosen(one, it) } } }
    }
    val picked = category
    if (picked != null) return IdeaForm(person, picked, files.orEmpty().filter { it.upload.type.startsWith("image/") }, shared.words.link.orEmpty(), shared.words.rest, onClose)
    Dialog(onClose, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler(way != null) { way = null }
        when (way) {
            null -> ShareContent(
                files, shared, person.access, onClose, onStory = person.stories.feed?.can?.takeIf { it.post }?.let { can ->
                    val fit = files.orEmpty().filter { can.photo && it.upload.type.startsWith("image/") || can.video && it.upload.type.startsWith("video/") }.map { it.address }
                    if (fit.isEmpty()) null else ({ person.stories.add(fit); onClose() })
                },
                onClient = { way = Way.Client }, onIdea = { way = Way.Idea },
                onNote = {
                    val id = person.notes.create()
                    val draft = person.notes.draft(id)!!
                    draft.change {
                        title = shared.words.title.take(200)
                        if (shared.words.text.isNotBlank()) body = NoteBody.parse(shared.words.text.removePrefix(NoteBody.PREFIX))
                    }
                    person.notes.attachAll(draft, files.orEmpty().map { it.upload })
                    onNote(id)
                    onClose()
                },
                onChat = {
                    person.scope.launch {
                        val fit = withContext(Dispatchers.IO) { shared.files.take(AiQuestion.MOST_FILES).mapNotNull { one -> context.readable(one)?.let { Chosen(one, it) } } }
                        person.assistant.startWith(shared.words.text, fit)
                        onChat()
                        onClose()
                    }
                },
            )
            Way.Client -> {
                val clients = person.clients.page
                LaunchedEffect(Unit) { clients.refresh() }
                var client by remember { mutableStateOf<Int?>(null) }
                var section by remember { mutableStateOf(ClientSection.BrandAssets) }
                var problem by remember { mutableStateOf<String?>(null) }
                FormBody("Client folder", "Upload", problem ?: clients.error, false, { way = null }, {
                    val chosen = client
                    if (chosen == null) problem = "Choose a client." else {
                        person.clients.client(chosen).send(files.orEmpty(), section)
                        onFiles(chosen, section)
                        onClose()
                    }
                }) { ShareToClient(clients.value?.clients.orEmpty(), client, { client = it; problem = null }, section) { section = it } }
            }
            Way.Idea -> {
                val board = person.inspiration.board
                LaunchedEffect(Unit) { board.refresh() }
                FormBody("Which category?", "Back", null, false, { way = null }, { way = null }) {
                    val known = board.value
                    if (known == null) { if (board.error == null) Waiting() else Quiet(Icons.Offline, "The categories could not be loaded", board.error, retry = { board.refresh() }) }
                    else if (known.categories.isEmpty()) Quiet(Icons.Bulb, "No categories yet", "Add one in Inspiration first.")
                    else for (one in known.categories) Way(Icons.Bulb, one.name, null) { category = one }
                }
            }
        }
    }
}

@Composable
fun ShareContent(files: List<Chosen>?, shared: Shared, access: Access, onClose: () -> Unit, onClient: () -> Unit, onIdea: () -> Unit, onNote: () -> Unit, onChat: () -> Unit, onStory: (() -> Unit)? = null) {
    FormBody("Add to Viola", "Cancel", null, false, onClose, onClose) {
        if (files == null) return@FormBody Waiting()
        Panel(Modifier.fillMaxWidth()) {
            for (file in files.take(5)) Row(Modifier.padding(vertical = 5.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(if (file.upload.type.startsWith("image/")) Icons.Picture else Icons.File, null, Modifier.size(20.dp), Viola.cream)
                Words(file.upload.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            }
            if (files.size > 5) Text("and ${files.size - 5} more", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            if (files.size < shared.files.size) Text("Some files could not be opened.", style = MaterialTheme.typography.bodyMedium, color = Viola.late)
            if (shared.words.text.isNotBlank()) Paragraph(shared.words.text, Modifier.padding(vertical = 5.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 6)
        }
        val hasPictures = files.any { it.upload.type.startsWith("image/") }
        if (files.isNotEmpty() && access.canOpen(Area.ClientAssets) && access.canUploadAssets) Way(Icons.Folder, "Client folder", "Upload the files for a client", onClient)
        if (onStory != null) Way(Icons.Camera, "Story", "Add it to your story", onStory)
        if (access.canOpen(Area.Assistant)) Way(Icons.Sparkles, "Viola AI", "Ask something about it", onChat)
        if (access.canOpen(Area.Notes)) Way(Icons.Note, "New note", "Only you can see your notes", onNote)
        if (access.canOpen(Area.Inspiration) && (hasPictures || shared.words.text.isNotBlank())) Way(Icons.Bulb, "Inspiration", "Save it as an idea", onIdea)
    }
}

@Composable
fun ShareToClient(clients: List<Client>, client: Int?, onClient: (Int) -> Unit, section: ClientSection, onSection: (ClientSection) -> Unit) {
    Group("Where") {
        ChoiceRow("Client", clients.map { Option(it.id, it.name, it.logoUrl, isClient = true) }, setOfNotNull(client)) { it.firstOrNull()?.let(onClient) }
    }
    Group("Folder") { Chips(ClientSection.entries.filter { !it.holdsEntries }.map { it to it.title }, section, onSection) }
}

@Composable
private fun Way(icon: ImageVector, title: String, words: String?, onClick: () -> Unit) = Panel(Modifier.fillMaxWidth(), onClick = onClick) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), Viola.cream)
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Words(title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            if (words != null) Text(words, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        }
        Icon(Icons.Right, null, Modifier.size(18.dp), Viola.faint)
    }
}
