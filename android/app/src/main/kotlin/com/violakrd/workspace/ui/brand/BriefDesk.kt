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
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The logo questionnaire. What is written stays in the memory while the person looks at other screens, and is never kept on the phone. */
@Stable
class BriefDesk(private val person: SignedIn) {
    private val folder = File(person.graph.context.cacheDir, "opened/briefs")
    val api = LogoBriefs(person.workspace.http, folder)
    val list = Remote(person) { withContext(Dispatchers.IO) { api.all() } }
    val links = Remote(person) { api.links() }
    val businesses = Remote(person) { api.businesses() }

    var answers by mutableStateOf(LogoAnswers())
    var step by mutableIntStateOf(1)
        private set
    var problems by mutableStateOf(emptyMap<String, String>())
        private set
    var isSending by mutableStateOf(false)
        private set
    var sent by mutableStateOf<LogoBrief?>(null)

    fun change(new: LogoAnswers) {
        answers = new
        // A field that is right now loses its red words at once, and nothing new turns red while somebody writes.
        if (problems.isNotEmpty()) problems = problems.keys.intersect(new.problems(step).keys).associateWith { new.problems(step).getValue(it) }
    }

    /** Back always works. Forward only when this step is complete. */
    fun go(to: Int): Boolean {
        problems = if (to > step) answers.problems(step) else emptyMap()
        if (problems.isNotEmpty()) return false
        // Nobody jumps over a step that still misses something.
        step = (step until to).firstOrNull { answers.problems(it).isNotEmpty() } ?: to
        return true
    }
    fun isReady(): Boolean { problems = answers.problems(5); return problems.isEmpty() }
    fun startOver() { answers = LogoAnswers(); step = 1; problems = emptyMap() }

    fun submit() {
        if (isSending) return
        isSending = true
        person.scope.launch {
            person.attempt { sent = api.submit(answers); startOver() }
            isSending = false
            if (!person.access.isClient && list.value != null) list.refresh()
        }
    }

    fun addPictures(context: Context, chosen: List<Uri>) {
        person.scope.launch {
            val before = answers.uploadedLogos
            var together = before.sumOf { it.size }
            val new = mutableListOf<BriefPicture>()
            val problem = withContext(Dispatchers.IO) {
                try {
                    for (address in chosen) {
                        val file = context.asItIs(address) ?: return@withContext "One picture could not be read. Choose it again."
                        if (file.type !in kinds || file.size > LogoChoices.MOST_EACH) return@withContext "Choose PNG, JPG or WebP pictures of up to 10 MB each."
                        if (before.size + new.size == LogoChoices.MOST_PICTURES) return@withContext "Up to ${LogoChoices.MOST_PICTURES} pictures fit into a brief."
                        together += file.size
                        if (together > LogoChoices.MOST_TOGETHER) return@withContext "The pictures may have 18 MB together."
                        val id = UUID.randomUUID().toString()
                        val copy = File(folder.apply { mkdirs() }, "$id.${file.type.substringAfter('/').replace("jpeg", "jpg")}")
                        context.contentResolver.openInputStream(address)?.use { from -> copy.outputStream().use { from.copyTo(it) } } ?: return@withContext "One picture could not be read. Choose it again."
                        new += BriefPicture(id, file.name, copy.path, copy.length())
                    }
                    null
                } catch (_: IOException) { "One picture could not be read. Choose it again." }
            }
            if (new.isNotEmpty()) answers = answers.copy(uploadedLogos = answers.uploadedLogos + new)
            if (problem != null) person.tell(problem, isProblem = true)
        }
    }

    private companion object { val kinds = setOf("image/png", "image/jpeg", "image/webp") }
}
