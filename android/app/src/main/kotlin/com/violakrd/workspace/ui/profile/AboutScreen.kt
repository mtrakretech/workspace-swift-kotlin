package com.violakrd.workspace.ui.profile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.BuildConfig
import com.violakrd.workspace.core.Area
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.*
import com.violakrd.workspace.ui.stories.pane
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.ViolaLogo
import kotlinx.coroutines.launch

/** The version on this phone, what is new in it, and where to get help. */
@Composable
fun AboutScreen(person: SignedIn, openPage: (Place) -> Unit, onBack: () -> Unit) {
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var isAsking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { person.graph.settings.seenNews = News.number }
    AboutContent(
        isAsking, onBack,
        onCheck = {
            if (!isAsking) scope.launch {
                isAsking = true
                // An old app gets the update popup by itself.
                when (person.graph.session.askForUpdate()) {
                    true -> Unit
                    false -> person.tell("Viola is up to date.")
                    null -> person.tell("Viola could not check for updates. Try again when you are online.", isProblem = true)
                }
                isAsking = false
            }
        },
        onSupport = if (person.access.canOpen(Area.Support)) ({ openPage(Place.Support) }) else null,
        onFeedback = if (person.access.canOpen(Area.Feedback)) ({ openPage(Place.Feedback) }) else null,
        onSite = { runCatching { links.openUri(person.graph.site.toString()) } },
    )
}

@Composable
fun AboutContent(isAsking: Boolean, onBack: () -> Unit, onCheck: () -> Unit, onSupport: (() -> Unit)?, onFeedback: (() -> Unit)?, onSite: () -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("About", onBack = onBack)
        Column(
            Modifier.reachesUp().fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = underHeader(12.dp), bottom = room.calculateBottomPadding() + 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 620.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(104.dp).pane(CircleShape), Alignment.Center) { Icon(ViolaLogo, null, Modifier.size(52.dp), Viola.cream) }
                Column(Modifier.padding(top = 4.dp, bottom = 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    Text("Viola Workspace", style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp), color = Viola.cream)
                    Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                }
                GlassGroup(null, listOf(GlassLine(Icons.Refresh, "Check for updates", isBusy = isAsking, open = onCheck)))
                GlassSheet("What’s new") {
                    News.lines.forEachIndexed { place, line ->
                        if (place > 0) GlassDivider()
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(16.dp)) {
                            Icon(line.icon, null, Modifier.size(22.dp), Viola.cream)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(line.title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium))
                                Text(line.words, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                            }
                        }
                    }
                }
                GlassGroup("Help", listOfNotNull(
                    onSupport?.let { GlassLine(Icons.Message, "Support", open = it) },
                    onFeedback?.let { GlassLine(Icons.Star, "Give feedback", open = it) },
                    GlassLine(Icons.Globe, "Open the website", end = Icons.Outside, open = onSite),
                ))
            }
        }
    }
}
