package com.violakrd.workspace.ui.clients

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.Client
import com.violakrd.workspace.core.ClientAsset
import com.violakrd.workspace.core.ClientPage
import com.violakrd.workspace.core.ClientSection
import com.violakrd.workspace.core.ClientsPage
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.planning.Chosen
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

@Stable
class ClientsModel(private val person: SignedIn) {
    val page = Remote(person, Remote.Saved(person.graph.pages, "clients", ClientsPage.serializer())) { person.workspace.clients() }
    private val open = mutableMapOf<Int, ClientModel>()

    fun client(id: Int): ClientModel = open.getOrPut(id) { ClientModel(person, id) }

    /** Somebody changed a client or a file. */
    fun refresh() {
        if (page.value != null) page.refresh()
        open.values.filter { it.page.value != null }.forEach { it.page.refresh() }
    }

    suspend fun delete(client: Client): Boolean = person.attempt {
        val fresh = person.workspace.delete(client)
        page.change { fresh }
        open.remove(client.id)
        person.changed("${client.name} is deleted.")
    }
}

/** One client's folders. Files go on being sent when the person looks at something else in the app. */
@Stable
class ClientModel(private val person: SignedIn, val id: Int) {
    val page = Remote(person, Remote.Saved(person.graph.pages, "client-$id", ClientPage.serializer())) { person.workspace.client(id) }
    val sending = mutableStateListOf<Sending>()
    private var line: Job? = null

    @Stable
    inner class Sending(val section: ClientSection, val file: Chosen, val path: String? = null) {
        val name: String get() = path ?: file.upload.name
        var part: Float by mutableStateOf(0f)
            internal set
        var problem: String? by mutableStateOf(null)
            internal set
        internal var isDone = false
    }

    fun open() {
        page.refresh()
        // Reading the page takes the client's red number off, so the numbers are asked for again.
        if ((person.updates.value?.clients?.get("$id") ?: 0) > 0) person.scope.launch {
            page.refresh().join()
            person.updates.refresh()
        }
    }

    fun send(files: List<Chosen>, section: ClientSection) {
        sending += files.map { Sending(section, it) }
        next()
    }

    /** A whole folder: every file remembers its place in it. */
    fun sendFolder(files: List<Pair<Chosen, String>>, section: ClientSection) {
        sending += files.map { (file, path) -> Sending(section, file, path) }
        next()
    }

    fun retry(item: Sending) {
        item.problem = null
        item.part = 0f
        next()
    }

    /** One after the other: a phone's connection carries one file better than five at once. */
    private fun next() {
        if (line?.isActive == true) return
        line = person.scope.launch {
            var saved = 0
            while (true) {
                val item = sending.firstOrNull { it.problem == null && !it.isDone } ?: break
                try {
                    person.workspace.upload(item.file.upload, id, item.section, item.path) { item.part = it }
                    item.isDone = true
                    saved++
                    page.refresh().join()
                    sending.remove(item)
                } catch (_: WorkspaceError.SignedOut) {
                    return@launch person.expired()
                } catch (problem: WorkspaceError) {
                    item.problem = problem.message
                } catch (_: IOException) {
                    item.problem = "This file could not be read. Choose it again."
                }
            }
            if (saved > 0) person.tell(if (saved == 1) "The file is saved." else "$saved files are saved.")
        }
    }

    suspend fun delete(asset: ClientAsset): Boolean {
        val worked = person.attempt { person.workspace.delete(asset, id) }
        if (worked) page.change { page -> page.copy(assets = page.assets.filter { it.id != asset.id }) }
        page.refresh()
        return worked
    }

}
