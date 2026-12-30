package com.violakrd.workspace.ui.spaces

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.Space
import com.violakrd.workspace.core.SpacesPage
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.FormSheet
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.DockIcons
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant
import kotlinx.coroutines.launch

@Composable
fun SpacesScreen(person: SignedIn, onOpen: (Space) -> Unit, onBack: () -> Unit) {
    val list = person.spaces.list
    var adds by rememberSaveable { mutableStateOf(false) }
    var renamed by remember { mutableStateOf<Space?>(null) }
    var gone by remember { mutableStateOf<Space?>(null) }
    LaunchedEffect(list) { list.refresh() }
    SpacesContent(list.value, list.error, rememberNow(60_000).value, onBack, onOpen, { adds = true }, { renamed = it }, { gone = it }) { list.refresh() }
    if (adds) {
        var made by remember { mutableStateOf<Space?>(null) }
        SpaceForm("New space", "", person, "The space is ready.", { made = person.workspace.addSpace(it) }) { adds = false; list.refresh(); made?.let(onOpen) }
    }
    renamed?.let { space -> SpaceForm("Rename space", space.name, person, "The space is renamed.", { person.workspace.rename(space, it) }) { renamed = null; list.refresh() } }
    gone?.let { space ->
        Question("Delete “${space.name}”?", { Text("This deletes the space with everything on it, for everyone. The tasks stay in the calendar.") }, yes = "Delete", isDanger = true, onNo = { gone = null }) {
            gone = null
            person.scope.launch {
                if (person.attempt { person.workspace.delete(space) }) person.tell("The space is deleted.")
                list.refresh()
            }
        }
    }
}

@Composable
private fun SpaceForm(title: String, start: String, person: SignedIn, done: String, send: suspend (String) -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(start) }
    FormSheet(title, "Save", { if (name.isBlank()) "Give the space a name." else null }, person, done, { send(name) }, onClose) {
        Panel(Modifier.fillMaxWidth()) { Field("Space name", name, { name = it.take(255) }, hint = "Winter campaign") }
    }
}

@Composable
fun SpacesContent(
    page: SpacesPage?, problem: String?, now: Instant, onBack: () -> Unit, onOpen: (Space) -> Unit, onAdd: () -> Unit, onRename: (Space) -> Unit, onDelete: (Space) -> Unit, startsAsList: Boolean = false, onRetry: () -> Unit,
) {
    val room = LocalRoom.current
    var isList by rememberSaveable { mutableStateOf(startsAsList) }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Spaces", onBack = onBack) {
            if (page?.spaces.orEmpty().size > 1) RoundButton(if (isList) Icons.Cards else Icons.Bullets, if (isList) "Show as cards" else "Show as a list", size = 44.dp) { isList = !isList }
            if (page?.canEdit == true) RoundButton(Icons.Plus, "New space", size = 44.dp, tint = Viola.cream, onClick = onAdd)
        }
        if (page == null) {
            if (problem != null) Quiet(Icons.Offline, "The spaces could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        LazyVerticalGrid(
            if (isList) GridCells.Adaptive(340.dp) else GridCells.Adaptive(156.dp), Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (problem != null) item(span = { GridItemSpan(maxLineSpan) }) { Row { OldNews(problem) } }
            if (page.spaces.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Quiet(DockIcons.Spaces.outline, "No spaces yet", "A space is a board for ideas, files and links, joined to tasks in the calendar.") }
            items(page.spaces, { it.id }) { space ->
                val changed = remember(space.updatedAt, now) { runCatching { "Changed ${Clock.distance(now, Instant.parse(space.updatedAt))}" }.getOrNull() }
                val menu: @Composable () -> Unit = { if (page.canEdit) SpaceMenu({ onRename(space) }) { onDelete(space) } }
                Panel(Modifier.fillMaxWidth(), onClick = { onOpen(space) }, padding = PaddingValues(16.dp)) {
                    if (isList) Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(DockIcons.Spaces.outline, null, Modifier.size(24.dp), spaceColor)
                        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                            Words(space.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            if (changed != null) Text(changed, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
                        }
                        menu()
                    } else Column(Modifier.fillMaxWidth().heightIn(min = 128.dp)) {
                        Row(Modifier.fillMaxWidth().height(40.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Icon(DockIcons.Spaces.outline, null, Modifier.size(26.dp), spaceColor)
                            menu()
                        }
                        Spacer(Modifier.height(14.dp))
                        Words(space.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                        if (changed != null) Text(changed, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
                    }
                }
            }
        }
    }
}

private val spaceColor = androidx.compose.ui.graphics.Color(0xFFC79AFA)

@Composable
private fun SpaceMenu(onRename: () -> Unit, onDelete: () -> Unit) = Box {
    var opens by remember { mutableStateOf(false) }
    RoundButton(Icons.More, "Change this space", size = 40.dp) { opens = true }
    DropdownMenu(opens, { opens = false }, containerColor = Viola.raised) {
        MenuItem("Rename", Icons.Pencil) { opens = false; onRename() }
        MenuItem("Delete", Icons.Trash, Viola.late) { opens = false; onDelete() }
    }
}

@Composable
internal fun MenuItem(words: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: androidx.compose.ui.graphics.Color = Viola.text, onClick: () -> Unit) =
    DropdownMenuItem({ Text(words, color = color) }, onClick, leadingIcon = { Icon(icon, null, Modifier.size(18.dp), color) })
