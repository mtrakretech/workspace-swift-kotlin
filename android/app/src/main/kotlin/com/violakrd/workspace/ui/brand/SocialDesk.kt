package com.violakrd.workspace.ui.brand

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.planning.asItIs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** What stays on this phone until the brief is sent. The secret of the draft is not in it. */
@Serializable internal data class KeptBrief(val answers: JsonObject = JsonObject(emptyMap()), val step: Int = 0, val files: List<String> = emptyList(), val language: String = "en")

/** The briefs of the server. [briefs] is null while the server has no list for the app yet. */
class SocialList(val briefs: List<SocialBrief>?)

/**
 * The Social Media Brief. The server keeps the draft from the first answer on. The secret of a draft lives only in
 * the memory, so after the app was closed the answers go into a new draft, and files have to be added again.
 */
@Stable
class SocialDesk(private val person: SignedIn) {
    enum class Saving { None, Under, Done, OnPhone }

    val api = person.workspace.socialBriefs
    val list = Remote(person) { SocialList(api.all()) }
    private val pages = person.graph.pages

    var form by mutableStateOf<SocialForm?>(null)
        private set
    var answers by mutableStateOf(SocialAnswers())
        private set
    var step by mutableIntStateOf(0)
        private set
    var language by mutableStateOf("en")
        private set
    var files by mutableStateOf(emptyList<SocialFile>())
        private set
    /** Files that belonged to an earlier draft and are not in this one. */
    var lost by mutableStateOf(emptyList<String>())
        private set
    var problems by mutableStateOf(emptyMap<String, String>())
        private set
    var saving by mutableStateOf(Saving.None)
        private set
    /** The question whose file is on its way. */
    var uploading by mutableStateOf<String?>(null)
        private set
    var isSending by mutableStateOf(false)
        private set
    var isSent by mutableStateOf(false)
        private set
    private var token: String? = null
    private var waiting: Job? = null
    private val line = Mutex()

    /** The questions stand in a file of the app, which is too large to read while a screen is drawn. */
    suspend fun open(context: Context) {
        if (form != null) return
        val (made, kept) = withContext(Dispatchers.IO) { SocialForm(context.assets.open("social-brief.json").use { it.readBytes().decodeToString() }) to pages.read(KEPT, KeptBrief.serializer()) }
        if (form != null) return
        if (kept != null && answers.isEmpty) { answers = SocialAnswers(kept.answers); step = kept.step.coerceIn(0, made.pages("en").lastIndex); lost = kept.files; language = kept.language }
        form = made
    }

    fun change(new: SocialAnswers) {
        answers = new
        // A field that is right now loses its red words at once, and nothing new turns red while somebody writes.
        if (problems.isNotEmpty()) problems = form?.problems(new, step, language).orEmpty().filterKeys { it in problems }
        soon()
    }
    fun speak(code: String) { language = code; if (problems.isNotEmpty()) problems = form?.problems(answers, step, code).orEmpty(); soon() }

    /** The button "Next" asks for what is missing; the names of the parts lead anywhere. */
    fun go(to: Int, isNext: Boolean = false) {
        problems = if (isNext) form?.problems(answers, step, language).orEmpty() else emptyMap()
        if (problems.isEmpty()) { step = to; soon() }
    }

    /** Leads to the first part that misses something. */
    fun isReady(): Boolean {
        val all = form ?: return false
        val missing = all.pages(language).indices.firstOrNull { all.problems(answers, it, language).isNotEmpty() } ?: return true
        step = missing
        problems = all.problems(answers, missing, language)
        return false
    }

    private fun soon() {
        waiting?.cancel()
        waiting = person.scope.launch { delay(MOMENT); person.scope.launch { save() } }
    }
    fun saveNow() { if (waiting?.isActive == true) { waiting?.cancel(); person.scope.launch { save() } } }

    private suspend fun keep() = pages.write(KEPT, KeptBrief.serializer(), KeptBrief(answers.tidy().whole, step, lost + files.map { it.name }, language))

    private suspend fun save() = line.withLock {
        if (isSent) return@withLock
        keep()
        if (answers.isEmpty) return@withLock
        saving = Saving.Under
        person.quietly({ saving = Saving.OnPhone }) { onServer { api.keep(it, answers, step) }; saving = Saving.Done }
        if (saving == Saving.Under) saving = Saving.OnPhone
    }

    /** A draft that the server closed or no longer knows is started again. It did nothing with what it refused. */
    private suspend fun <T> onServer(work: suspend (String) -> T): T {
        val now = token ?: begin()
        return try { work(now) } catch (gone: WorkspaceError.Server) { if (gone.status in GONE) work(begin()) else throw gone }
    }
    private suspend fun begin(): String {
        val new = api.start(person.access.isClient)
        token = new
        lost = lost + files.map { it.name }
        files = emptyList()
        return new
    }

    fun add(context: Context, ask: String, chosen: List<Uri>) {
        if (uploading != null) return
        uploading = ask
        person.scope.launch {
            for (address in chosen) {
                val file = withContext(Dispatchers.IO) { context.asItIs(address) }
                if (file == null) { person.tell("One file could not be read. Choose it again.", isProblem = true); break }
                if (file.type !in SocialForm.files || file.size > SocialForm.MOST_EACH) { person.tell("${file.name}: choose JPG, PNG, WebP, PDF, Word or ZIP files of up to 10 MB each.", isProblem = true); break }
                val went = line.withLock { person.attempt { val new = onServer { api.add(it, ask, file) }; files = files + new; lost = lost - new.name; keep() } }
                if (!went) break
            }
            uploading = null
        }
    }

    fun remove(file: SocialFile) {
        val now = token ?: return
        person.scope.launch { line.withLock { person.attempt {
            try { api.remove(now, file.id) } catch (gone: WorkspaceError.Server) { if (gone.status != 404) throw gone }
            files = files - file
            keep()
        } } }
    }

    fun submit() {
        if (isSending) return
        isSending = true
        waiting?.cancel()
        person.scope.launch {
            line.withLock { if (person.attempt { onServer { api.submit(it, answers) } }) { isSent = true; clear() } }
            isSending = false
            if (list.value != null) list.refresh()
        }
    }

    fun startOver() { person.scope.launch { line.withLock { clear() } } }
    fun again() { isSent = false }

    private suspend fun clear() {
        waiting?.cancel()
        token = null; answers = SocialAnswers(); step = 0; files = emptyList(); lost = emptyList(); problems = emptyMap(); saving = Saving.None
        pages.write(KEPT, KeptBrief.serializer(), KeptBrief(language = language))
    }

    private companion object { const val KEPT = "social-brief-draft"; const val MOMENT = 900L; val GONE = setOf(404, 409, 410, 423) }
}
