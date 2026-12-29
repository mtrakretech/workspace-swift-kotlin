package com.violakrd.workspace.ui.notes

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.temporal.ChronoUnit

/** The person's own notes. They are private, so they are in memory only and never written to the phone. */
@Stable
class NotesModel(private val person: SignedIn) {
    val list = Remote(person) { person.workspace.notes() }

    /** Notes that are open, and those whose last change did not reach the server yet. */
    private val drafts = mutableStateMapOf<String, NoteDraft>()
    private val oneByOne = Mutex()

    /** What the list shows: the server's notes with the changes that are still here. */
    val shown: Notes?
        get() {
            val known = list.value
            val mine = drafts.values.filter { it.isChanged }.map { it.note }.filter { it.hasContent }
            if (known == null && mine.isEmpty()) return null
            val ids = mine.map { it.id }.toSet()
            return Notes(mine + known?.notes.orEmpty().filter { it.id !in ids })
        }

    fun isUnsaved(id: String): Boolean = drafts[id]?.isChanged == true

    fun create(): String = Note.new().let { fresh -> drafts[fresh.id] = NoteDraft(fresh, isNew = true); fresh.id }

    /** Null when the note is not known, such as after the app was away for long. */
    fun draft(id: String): NoteDraft? = drafts[id] ?: list.value?.notes?.firstOrNull { it.id == id }?.let { NoteDraft(it, isNew = false).also { draft -> drafts[id] = draft } }

    private var later: Job? = null

    /** Saves when the person stops writing for a moment. */
    fun saveSoon(draft: NoteDraft) {
        later?.cancel()
        later = person.scope.launch { delay(5_000); person.scope.launch { save(draft) } }
    }

    /** Leaves a note. What could not be saved stays in the list and can be opened again. */
    fun close(draft: NoteDraft) {
        draft.watchers--
        later?.cancel()
        person.scope.launch { if (save(draft) && draft.watchers == 0) drafts.values.removeAll { it === draft } }
    }

    fun saveNow(draft: NoteDraft) { later?.cancel(); person.scope.launch { save(draft) } }

    suspend fun save(draft: NoteDraft): Boolean = oneByOne.withLock {
        draft.settle()
        if (!draft.isChanged) return true
        val mine = draft.note
        if (draft.base == null && !mine.hasContent) return true
        draft.state = NoteDraft.State.Saving
        try {
            val merged = person.workspace.save(mine, draft.base)
            draft.saved(mine, merged)
            list.change { merged.notes }
            if (merged.isCopy) {
                merged.mine?.let { second -> drafts.entries.removeAll { it.value === draft }; drafts[second.id] = draft }
                person.tell("This note was also changed somewhere else. Yours is kept as a second note.")
            }
            true
        } catch (_: WorkspaceError.SignedOut) {
            draft.state = NoteDraft.State.Failed("You are signed out.")
            person.expired()
            false
        } catch (problem: WorkspaceError) {
            draft.state = NoteDraft.State.Failed(problem.message.orEmpty())
            false
        }
    }

    fun delete(note: Note) = person.scope.launch {
        oneByOne.withLock {
            person.attempt {
                // A note that never reached the server is only here.
                val left = if (list.value?.notes?.any { it.id == note.id } == true) person.workspace.delete(note) else null
                drafts.remove(note.id)
                left?.let { notes -> list.change { notes } }
            }
        }
    }

    /** What another app shared. The words are saved as well when a file does not get through. */
    fun attachAll(draft: NoteDraft, files: List<Upload>) {
        draft.isUploading = files.isNotEmpty()
        person.scope.launch {
            for (file in files.take(50)) if (!person.attempt { person.workspace.attach(file).let { kept -> draft.change { this.files = this.files + kept } } }) break
            draft.isUploading = false
            save(draft)
        }
    }

    fun attach(draft: NoteDraft, file: Upload) {
        if (draft.isUploading) return
        if (draft.files.size >= 50) return person.tell("A note can have 50 files.", isProblem = true)
        draft.isUploading = true
        person.scope.launch {
            person.attempt {
                val kept = person.workspace.attach(file)
                draft.change { files = files + kept }
            }
            draft.isUploading = false
            save(draft)
        }
    }
}

/** One note while it is open. */
@Stable
class NoteDraft(note: Note, isNew: Boolean) {
    sealed interface State {
        data object Quiet : State
        data object Saving : State
        data object Saved : State
        data class Failed(val why: String) : State
    }

    /** The note as the server knows it. Null as long as it is only here. */
    var base: Note? = note.takeUnless { isNew }
        private set
    private var id by mutableStateOf(note.id)
    private var changedAt by mutableStateOf(note.updatedAt)
    var title by mutableStateOf(note.title)
    var body by mutableStateOf(NoteBody.parse(note.body))
    var files by mutableStateOf(note.files)
    var sketch by mutableStateOf(note.sketch?.ifEmpty { null })
    var state by mutableStateOf<State>(State.Quiet)
    var isUploading by mutableStateOf(false)
    var isChanged by mutableStateOf(false)
        private set
    /** How many screens show it. Turning the phone opens the next one before the last one is done. */
    var watchers = 0

    private var firstBody = body
    private var firstHtml = note.body
    /** A drawing that is still being turned into a picture. */
    var drawing: Job? = null
    suspend fun settle() { drawing?.join() }

    /** The body stays letter for letter as it was when nobody wrote in it. */
    val note: Note get() = Note(id, title, if (body == firstBody) firstHtml else body.html(), changedAt, sketch, files.ifEmpty { if (base?.attachments != null) emptyList() else null })

    private data class Step(val title: String, val body: NoteBody, val files: List<NoteFile>, val sketch: String?)
    private var past by mutableStateOf(emptyList<Step>())
    private var lastTyped = 0L
    val canUndo: Boolean get() = past.isNotEmpty()

    /** [isTyping] puts letters that follow each other quickly into one step back. */
    fun change(isTyping: Boolean = false, what: NoteDraft.() -> Unit) {
        val before = Step(title, body, files, sketch)
        what()
        if (Step(title, body, files, sketch) == before) return
        val now = System.currentTimeMillis()
        if (!isTyping || now - lastTyped > 450) past = (past + before).takeLast(50)
        lastTyped = if (isTyping) now else 0
        touched()
    }

    fun undo() {
        val step = past.lastOrNull() ?: return
        past = past.dropLast(1)
        title = step.title; body = step.body; files = step.files; sketch = step.sketch
        lastTyped = 0
        touched()
    }

    private fun touched() {
        changedAt = "${Instant.now().truncatedTo(ChronoUnit.MILLIS)}"
        isChanged = true
        state = State.Quiet
    }

    fun saved(sent: Note, answer: Notes.Merged) {
        // Written on while the last change was on its way: that part is still to be saved.
        isChanged = note != sent
        base = answer.mine
        answer.mine?.let { if (it.id != id) { id = it.id; title = if (title == sent.title) it.title else title } }
        state = if (isChanged) State.Quiet else State.Saved
    }
}
