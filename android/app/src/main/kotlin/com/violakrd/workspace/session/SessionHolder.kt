package com.violakrd.workspace.session

import android.webkit.CookieManager
import com.violakrd.workspace.data.Leftovers
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.annotation.ExperimentalCoilApi
import com.violakrd.workspace.BuildConfig
import com.violakrd.workspace.core.Account
import com.violakrd.workspace.core.Session
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.data.AppGraph
import com.violakrd.workspace.widget.TodayWidget
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.days

sealed interface SessionState {
    data object Starting : SessionState
    /** Nothing is known yet and the server cannot be reached. */
    data class Unreachable(val message: String) : SessionState
    data class SignedOut(val notice: String? = null) : SessionState
    /** The account is made and an administrator has not said yes. */
    data class Waiting(val session: Session) : SessionState
    data class In(val person: SignedIn) : SessionState
}

/** Who uses the app now, and every step between two people. */
class SessionHolder(private val graph: AppGraph) {
    private val scope = MainScope()
    private var started = false

    var state: SessionState by mutableStateOf(SessionState.Starting)
        private set

    /** Set when this build is older than the server allows. It covers everything else. */
    var updateFile: String? by mutableStateOf(null)
        private set

    fun start() {
        if (started) return
        started = true
        // The first start after the update: the app before this one kept its login in the web view.
        if (graph.cookies.isEmpty) {
            val old = runCatching { CookieManager.getInstance().getCookie(graph.site.toString()) }.getOrNull()
            graph.cookies.adopt(old, System.currentTimeMillis() + 30.days.inWholeMilliseconds)
        }
        scope.launch { Leftovers(graph.context).clear() }
        val known = if (graph.cookies.isEmpty) null else graph.pages.read("account", Account.serializer())
        if (known != null) enter(known)
        check()
        scope.launch { graph.fonts.fetchMissing() }
        scope.launch { graph.alerts.learnSound() }
    }

    fun check() {
        if (state is SessionState.Unreachable) state = SessionState.Starting
        scope.launch { checkNow() }
    }

    suspend fun checkNow() {
        try {
            take(graph.workspace.boot().session?.body ?: graph.workspace.session())
        } catch (_: WorkspaceError.SignedOut) {
            leave("Please sign in again.")
        } catch (error: WorkspaceError) {
            if (state == SessionState.Starting) state = SessionState.Unreachable(error.message.orEmpty())
        }
    }

    suspend fun signIn(email: String, password: String) {
        graph.workspace.signIn(email, password)
        take(graph.workspace.session())
    }

    /** The server ends the session and stops this phone's alerts. The phone forgets the person even when it is offline. */
    fun signOut() {
        scope.launch {
            try {
                graph.workspace.signOut(graph.alerts.leave())
            } catch (_: WorkspaceError) {
                // The session ends by itself on the server when nobody uses it.
            }
            leave(null)
        }
    }

    fun expired() = leave("Please sign in again.")

    fun lookForUpdate() {
        // The preview has its own numbers and its own place on the phone.
        if (BuildConfig.APPLICATION_ID != "com.violakrd.workspace") return
        scope.launch {
            try {
                val android = graph.workspace.versions().android
                updateFile = android.file?.takeIf { BuildConfig.VERSION_CODE < android.oldest }
            } catch (_: WorkspaceError) {
                // Asked again at the next start or when the server says that a new app is out.
            }
        }
    }

    private fun take(session: Session) {
        val account = session.user
        when {
            account != null -> enter(account)
            session.pending -> {
                graph.settings.hasUsedAccount = true
                state = SessionState.Waiting(session)
            }
            state is SessionState.In -> leave("Please sign in again.")
            else -> state = SessionState.SignedOut()
        }
    }

    private fun enter(account: Account) {
        val current = (state as? SessionState.In)?.person
        if (current?.account?.id == account.id) {
            current.account = account
        } else {
            current?.close()
            state = SessionState.In(SignedIn(graph, account))
        }
        graph.settings.hasUsedAccount = true
        scope.launch { graph.pages.write("account", Account.serializer(), account) }
    }

    @OptIn(ExperimentalCoilApi::class)
    private fun leave(notice: String?) {
        (state as? SessionState.In)?.person?.close()
        state = SessionState.SignedOut(notice)
        graph.cookies.clear()
        graph.pages.clear()
        graph.shared.value = null
        graph.settings.storyPlace = null
        TodayWidget.draw(graph.context, null)
        graph.downloads.clear()
        graph.stories.clear()
        graph.context.cacheDir.resolve("making").deleteRecursively()
        graph.pictures.memoryCache?.clear()
        graph.pictures.diskCache?.clear()
        runCatching { CookieManager.getInstance().removeAllCookies(null) }
    }
}
