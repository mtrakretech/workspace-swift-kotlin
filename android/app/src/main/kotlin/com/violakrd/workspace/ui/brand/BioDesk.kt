package com.violakrd.workspace.ui.brand

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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

/** Bio Link: the list of pages, the clients to start one from, and every page that was opened for editing. */
@Stable
class BioDesk(private val person: SignedIn) {
    val door = person.workspace.bio
    val pages = Remote(person) { door.pages() }
    val clients = Remote(person) { door.clients() }
    private val open = mutableMapOf<String, BioEditor>()
    fun editor(slug: String): BioEditor = open.getOrPut(slug) { BioEditor(person, slug) }

    fun changedElsewhere() {
        if (pages.value != null) pages.refresh()
        open.values.forEach { it.refresh() }
    }

    /** Before the address of a page changes or the page goes away, nothing may be under way to the old one. */
    suspend fun close(slug: String) { open[slug]?.finish(); open -= slug }

    /** A new page. The client's logo becomes its photo and its tab icon, in colours that can be seen. */
    suspend fun create(context: Context, title: String, slug: String, client: BioClient?, withLogo: Boolean, step: (String) -> Unit): String {
        if (client == null) return door.create(title, slug)
        val colors = (BioColors.themes(client.colors).firstOrNull() ?: BioLooks.cleanWhite).colors
        var photo = ""
        var icon = ""
        if (!client.logo.isNullOrEmpty() && withLogo) {
            step("Preparing the logo…")
            val logo = person.readLogo(context, door.logo(client).toString())
            suspend fun send(use: LogoUse): String { val start = logo.start(use, colors.getValue("panel"), colors.getValue("text")); return door.upload(fileName(client.name, false), logo.draw(use, start.first, start.second).file(false)).first }
            photo = send(LogoUse.Photo)
            icon = send(LogoUse.Tab)
        }
        step("Creating…")
        return door.create(title, slug, client, colors, photo, icon)
    }

    companion object { fun fileName(client: String, isJpg: Boolean) = "${BioAddress.clean(client).ifEmpty { "client" }}-logo.${if (isJpg) "jpg" else "png"}" }
}

/**
 * One page that is being edited. It saves by itself a moment after the last change, as the website does. What
 * somebody else saves in the meantime comes in without touching the own changes.
 */
@Stable
class BioEditor(private val person: SignedIn, private val slug: String) {
    private val door = person.workspace.bio
    /** The page as the server knows it, and with what was changed here since. */
    private var base: BioPage? = null
    var page by mutableStateOf<BioPage?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var isSaving by mutableStateOf(false)
        private set
    /** Why the last changes did not reach the server. They stay here and can be sent again. */
    var problem by mutableStateOf<String?>(null)
        private set
    var isChanged by mutableStateOf(false)
        private set
    private val line = Mutex()
    private var waiting: Job? = null
    private var loading: Job? = null

    fun refresh() {
        if (loading?.isActive == true) return
        loading = person.scope.launch { line.withLock {
            person.quietly({ error = it }) {
                val new = door.page(slug)
                val old = base
                val mine = page
                page = if (old == null || mine == null || !isChanged) new else BioPage.merge(old, mine, new)
                base = new
                error = null
            }
        } }
    }

    fun change(what: (BioPage) -> BioPage) {
        val old = page ?: return
        val new = what(old)
        if (new == old) return
        page = new
        isChanged = true
        problem = new.problem()
        waiting?.cancel()
        if (problem == null) waiting = person.scope.launch { delay(MOMENT); person.scope.launch { save() } }
    }

    /** Sends at once what is still waiting, such as when the person leaves. */
    fun saveNow() {
        waiting?.cancel()
        if (isChanged) person.scope.launch { save() }
    }
    suspend fun finish() { waiting?.cancel(); save(); line.withLock {} }

    private suspend fun save() = line.withLock {
        val old = base ?: return@withLock
        val mine = page ?: return@withLock
        if (!isChanged || mine.problem() != null) return@withLock
        isSaving = true
        problem = null
        person.quietly({ problem = it }) {
            val sent = door.save(slug, old, mine)
            base = sent
            val now = page
            // Somebody may have typed on while the page was under way.
            if (now == null || now == mine) { page = sent; isChanged = false } else page = BioPage.merge(mine, now, sent)
        }
        isSaving = false
    }

    private companion object { const val MOMENT = 800L }
}

/** Like `attempt`, but the reason goes to the page itself instead of a message over it. */
internal suspend fun SignedIn.quietly(onProblem: (String) -> Unit, work: suspend () -> Unit) {
    try { work() } catch (error: WorkspaceError) { if (error is WorkspaceError.SignedOut) attempt { throw error } else onProblem(error.message.orEmpty()) }
}
