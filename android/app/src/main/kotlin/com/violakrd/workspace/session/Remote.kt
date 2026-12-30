package com.violakrd.workspace.session

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.data.SavedPages
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer

/**
 * One answer of the server on a screen: the last one stays visible while a new one is on its way, and an error never
 * takes away what is already there.
 */
@Stable
class Remote<T : Any>(
    private val person: SignedIn,
    private val saved: Saved<T>? = null,
    private val load: suspend () -> T,
) {
    /** The [name] can change with what a screen looks at, such as its month. */
    class Saved<T>(val pages: SavedPages, val type: KSerializer<T>, val name: () -> String) {
        constructor(pages: SavedPages, name: String, type: KSerializer<T>) : this(pages, type, { name })
    }

    private var held: T? by mutableStateOf(null)
    private var isSet by mutableStateOf(false)
    /** Whether the server has answered since the app started. Until then the copy on the phone is shown. */
    var isFresh: Boolean by mutableStateOf(false)
        private set
    /** Read once, when somebody looks or when [warm] did it before. */
    private val copy = lazy { kept() }
    var value: T?
        get() = if (isSet) held else copy.value
        private set(new) { held = new; isSet = true }

    /** Reads the copy away from the main thread, so the page that shows it opens without waiting for the disk. */
    fun warm() { copy.value }

    var loading: Boolean by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set
    /** The server says that this is not for the person, which is not the same as a bad connection. */
    var refused: Boolean by mutableStateOf(false)
        private set
    private var job: Job? = null

    /** Asks again. While one request runs a second one would bring the same, so it only runs once more afterwards. */
    fun refresh(): Job {
        job?.takeIf { it.isActive }?.let { return it }
        return person.scope.launch { refreshNow() }.also { job = it }
    }

    private fun kept(): T? = saved?.let { it.pages.read(it.name(), it.type) }

    /** The screen now looks at something else, so what is here belongs to the past. */
    fun startOver() {
        val running = job
        value = kept()
        isFresh = false
        error = null
        job = person.scope.launch {
            running?.cancelAndJoin()
            refreshNow()
        }
    }

    suspend fun refreshNow() {
        loading = true
        try {
            val fresh = load()
            value = fresh
            isFresh = true
            error = null
            refused = false
            saved?.let { it.pages.write(it.name(), it.type, fresh) }
        } catch (_: WorkspaceError.SignedOut) {
            person.expired()
        } catch (problem: WorkspaceError.NotAllowed) {
            refused = true
            value = null
            error = problem.message
            // What is not for the person any more does not stay on the phone either.
            saved?.let { it.pages.remove(it.name()) }
        } catch (problem: WorkspaceError) {
            error = problem.message
        } finally {
            loading = false
        }
    }

    /** Shows a change before the server has confirmed it. The next refresh brings the server's own word. */
    fun change(how: (T) -> T) {
        value = value?.let(how)
    }
}

/** Runs a change and tells the person when the server refused it. Returns whether it went through. */
suspend fun SignedIn.attempt(work: suspend () -> Unit): Boolean = try {
    work()
    true
} catch (_: WorkspaceError.SignedOut) {
    expired()
    false
} catch (problem: WorkspaceError) {
    tell(problem.message.orEmpty(), isProblem = true)
    false
}
