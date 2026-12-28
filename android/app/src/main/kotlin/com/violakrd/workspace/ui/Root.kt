package com.violakrd.workspace.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import coil3.compose.setSingletonImageLoaderFactory
import com.violakrd.workspace.data.AppGraph
import com.violakrd.workspace.session.SessionState
import com.violakrd.workspace.ui.parts.LocalFileAddress
import com.violakrd.workspace.ui.parts.Quiet
import com.violakrd.workspace.ui.parts.Waiting
import com.violakrd.workspace.ui.shell.Shell
import com.violakrd.workspace.ui.start.ApprovalScreen
import com.violakrd.workspace.ui.start.SignInModel
import com.violakrd.workspace.ui.start.StartScreen
import com.violakrd.workspace.ui.start.UpdateScreen
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola

@Composable
fun Root(graph: AppGraph) {
    setSingletonImageLoaderFactory { graph.pictures }
    val address = remember(graph) { { link: String? -> graph.workspace.file(link)?.toString() } }
    CompositionLocalProvider(LocalFileAddress provides address) {
        Box(Modifier.fillMaxSize().background(Viola.night)) {
            val update = graph.session.updateFile
            if (update != null) return@Box UpdateScreen(update)
            AnimatedContent(
                targetState = graph.session.state,
                // The same person with fresh data is the same screen.
                contentKey = { if (it is SessionState.In) it.person else it::class },
                transitionSpec = { fadeIn(tween(320)) + scaleIn(tween(320), 0.985f) togetherWith fadeOut(tween(160)) },
                label = "session",
            ) { state ->
                when (state) {
                    SessionState.Starting -> Box(Modifier.fillMaxSize(), Alignment.Center) { Waiting() }
                    is SessionState.Unreachable -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Quiet(Icons.Offline, "Could not reach your workspace", state.message, retry = graph.session::check)
                    }
                    is SessionState.SignedOut -> StartScreen(remember { SignInModel(graph) }, state.notice)
                    is SessionState.Waiting -> ApprovalScreen(state.session, graph.session)
                    is SessionState.In -> Shell(state.person)
                }
            }
        }
    }
}
