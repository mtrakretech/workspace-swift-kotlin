package com.violakrd.workspace.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import com.violakrd.workspace.ui.start.Intro
import com.violakrd.workspace.ui.start.rememberIntroFaces
import com.violakrd.workspace.ui.start.ApprovalScreen
import com.violakrd.workspace.ui.start.SignInModel
import com.violakrd.workspace.ui.start.StartScreen
import com.violakrd.workspace.ui.start.UpdatePopup
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola

@Composable
fun Root(graph: AppGraph) {
    setSingletonImageLoaderFactory { graph.pictures }
    val address = remember(graph) { { link: String? -> graph.workspace.file(link)?.toString() } }
    CompositionLocalProvider(LocalFileAddress provides address) {
        Box(Modifier.fillMaxSize().background(Viola.night)) {
            val owner = LocalLifecycleOwner.current
            LaunchedEffect(graph, owner) {
                owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (true) {
                        graph.session.lookForUpdate()
                        delay(10_000)
                    }
                }
            }
            var intro by rememberSaveable { mutableStateOf(false) }
            LifecycleStartEffect(graph) {
                // At most once a day, and never in the way of an alert that the person just tapped.
                val settings = graph.settings
                if (settings.hasUsedAccount && graph.links.waiting.value == null && System.currentTimeMillis() - settings.introSeenAt >= 24 * 60 * 60_000L) {
                    intro = true
                    settings.introSeenAt = System.currentTimeMillis()
                }
                onStopOrDispose {}
            }
            val faces = rememberIntroFaces(graph, wanted = intro || !graph.settings.hasUsedAccount)
            val update = graph.session.updateFile
            // An app that is too old stops here: whatever was open is closed, with its films, its sound and its questions to the server.
            if (update == null) {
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
                        is SessionState.SignedOut -> StartScreen(remember { SignInModel(graph) }, state.notice, faces)
                        is SessionState.Waiting -> ApprovalScreen(state.session, graph.session)
                        is SessionState.In -> Shell(state.person)
                    }
                }
                AnimatedVisibility(intro, enter = EnterTransition.None, exit = fadeOut(tween(260))) {
                    BackHandler { intro = false }
                    Intro(returning = true, faces, onContinue = { intro = false })
                }
            } else UpdatePopup(graph.update, update)
        }
    }
}
