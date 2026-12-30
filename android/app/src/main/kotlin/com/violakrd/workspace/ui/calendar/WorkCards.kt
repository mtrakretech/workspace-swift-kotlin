package com.violakrd.workspace.ui.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.color
import com.violakrd.workspace.ui.home.icon
import com.violakrd.workspace.ui.home.shownName
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.SwitchRow
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch

/** The website's surface for each state: dark, yellow or green, with a line in the same colour. */
private class Ground(val from: Color, val to: Color, val line: Color)
private val WorkState.ground: Ground get() = when (this) {
    WorkState.Open -> Ground(Color.Transparent, Color.Transparent, Color(0x12FFFFFF))
    WorkState.Done -> Ground(Color(0x33FACC15), Color(0x0BFACC15), Color(0x4DFACC15))
    WorkState.Published -> Ground(Color(0x2E10B981), Color(0x0D10B981), Color(0x4034D399))
}

/** One piece of work on its day, in the colour of its state, with the two marks a person can set on it. */
@Composable
internal fun WorkCard(task: WorkspaceTask, showPeople: Boolean, isBusy: Boolean, modifier: Modifier = Modifier, onPublish: () -> Unit, onFinish: () -> Unit, onOpen: () -> Unit) {
    val state = task.state(TaskPhase.Post)
    val ground = state.ground
    val from by animateColorAsState(ground.from, tween(350), label = "from")
    val to by animateColorAsState(ground.to, tween(350), label = "to")
    val line by animateColorAsState(ground.line, tween(350), label = "line")
    val shape = RoundedCornerShape(18.dp)
    val view = LocalView.current
    Row(
        modifier.fillMaxWidth().clip(shape).background(Color(0xFF1D1D1D)).background(Brush.linearGradient(listOf(from, to))).border(1.dp, line, shape)
            .clickable(role = Role.Button) { view.tick(); onOpen() }.semantics { if (state != WorkState.Open) stateDescription = state.name }.padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Logo(task.client?.mainLogoUrl, task.clientName, 42.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
            Words(task.clientName, maxLines = 2, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                KindBadge(task.workType)
                val people = if (showPeople) task.people else emptyList()
                if (people.isNotEmpty()) Faces(people.map { it.name to it.avatarUrl }, size = 24.dp)
                if (people.size == 1) Words(people.first().name, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
            }
        }
        if (task.canPublish) Mark(if (task.isPublished) Icons.Check else Icons.Send, if (task.isPublished) "Published. Mark as not published" else "Mark as published", Color(0xFF20D997), task.isPublished, !isBusy, onPublish)
        if (TaskPhase.Post in task.openSteps) Mark(Icons.Check, "Mark as done", Viola.design, false, !isBusy, onFinish)
    }
}

/** The website's small box for the kind of work: yellow for a design, red for a reel. */
@Composable
private fun KindBadge(type: WorkType?) {
    val color = (type?.kind ?: WorkKind.Other).color
    val shape = RoundedCornerShape(8.dp)
    Text(
        type?.shownName ?: "Task", Modifier.clip(shape).background(color.copy(alpha = 0.1f)).border(1.dp, color.copy(alpha = 0.2f), shape).padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = color, maxLines = 1,
    )
}

@Composable
private fun Mark(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, color: Color, isSet: Boolean, isReady: Boolean, onPress: () -> Unit) {
    val view = LocalView.current
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(isReady, role = Role.Button) { view.tick(); onPress() }.semantics { contentDescription = name }.alpha(if (isReady) 1f else 0.5f), Alignment.Center) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(color.copy(alpha = if (isSet) 0.19f else 0.1f)).border(1.dp, color.copy(alpha = if (isSet) 0.53f else 0.33f), CircleShape), Alignment.Center) {
            AnimatedContent(icon, transitionSpec = { fadeIn() + scaleIn(initialScale = 0.6f) togetherWith fadeOut() + scaleOut(targetScale = 0.6f) }, label = "mark") { Icon(it, null, Modifier.size(17.dp), color) }
        }
    }
}

/** Asks once before the work is finished, with a note and a word to the content writers, as on the website. */
@Composable
internal fun FinishSheet(task: WorkspaceTask, person: SignedIn, onClose: () -> Unit) {
    var note by remember { mutableStateOf(task.notes.orEmpty()) }
    var tells by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ModalBottomSheet({ if (!isBusy) onClose() }, containerColor = Viola.raised, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        FinishContent(task, note, { note = it.take(5000) }, tells, { tells = it }, isBusy) {
            isBusy = true
            scope.launch { if (person.home.finish(task, TaskPhase.Post, note.trim().ifBlank { null }, tells)) onClose(); isBusy = false }
        }
    }
}

@Composable
internal fun FinishContent(task: WorkspaceTask, note: String, onNote: (String) -> Unit, tells: Boolean, onTells: (Boolean) -> Unit, isBusy: Boolean, onConfirm: () -> Unit) =
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(task.client?.mainLogoUrl, task.clientName, 50.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Text("Mark as done", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Words(task.clientName, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, maxLines = 1)
            }
        }
        Field("Note, if you like", note, onNote, hint = "Add a note…", lines = 3)
        SwitchRow("Notify content writers", tells, onTells)
        MainButton("Confirm", Modifier.fillMaxWidth(), busy = isBusy, icon = Icons.Check, onClick = onConfirm)
    }

/** Finished work steps back to its dark outline in the month, as on the website. */
internal fun Modifier.outlined(): Modifier = drawWithCache {
    val paint = Paint().apply { colorFilter = ColorFilter.tint(Color(0xFF404040), BlendMode.SrcIn) }
    onDrawWithContent { drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), paint); drawContent(); it.restore() } }
}

private val CalendarFigure.accent: Color get() = when (title) {
    "Designs" -> Viola.design
    "Reels" -> Viola.reel
    "Completed", "Posts done" -> Color(0xFF72B88A)
    "Pending", "XAM" -> Color(0xFFE08B92)
    else -> Color(0xFFE9DFBD)
}

private val CalendarFigure.icon get() = when (title) {
    "Clients scheduled" -> Icons.Person
    "Total scheduled" -> Icons.Calendar
    "Designs", "Extra Design" -> Icons.Palette
    "Stories" -> com.violakrd.workspace.ui.theme.FolderIcons.Layers
    "Completed", "Posts done", "Reels posted" -> Icons.Check
    "Pending" -> Icons.Clock
    "Reels editing" -> Icons.Clapper
    else -> Icons.Video
}

/** The figures of the month. A press on one narrows the month to what it counts, and a second press ends that. */
@Composable
internal fun Figures(figures: List<CalendarFigure>, chosen: CalendarFocus?, onChoose: (CalendarFocus?) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    figures.chunked(2).forEachIndexed { line, row ->
        Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
            row.forEachIndexed { place, one -> FigureTile(one, one.focus != null && one.focus == chosen, Modifier.weight(1f).fillMaxHeight().arriving(line * 2 + place)) { onChoose(if (chosen == one.focus) null else one.focus) } }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun FigureTile(one: CalendarFigure, isOn: Boolean, modifier: Modifier, onPress: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val accent = one.accent
    val (left, right, line) = when (one.title) {
        "Completed", "Posts done" -> Triple(Color(0xFF234231), Color(0xFF151D18), Color(0x3372B88A))
        "Pending", "XAM" -> Triple(Color(0xFF43262A), Color(0xFF201619), Color(0x33CC7A80))
        "Designs", "Reels" -> Triple(accent.copy(alpha = 0.08f), accent.copy(alpha = 0.08f), accent.copy(alpha = 0.25f))
        else -> Triple(Color(0x08FFFFFF), Color(0x08FFFFFF), Color(0x10FFFFFF))
    }
    val on by animateFloatAsState(if (isOn) 1f else 0f, tween(300, easing = Glide), label = "on")
    val view = LocalView.current
    Row(
        modifier.scale(1 + 0.03f * on).heightIn(min = 48.dp).clip(shape).background(Brush.horizontalGradient(listOf(left, right))).background(accent.copy(alpha = 0.26f * on)).border(1.dp, line, shape)
            .then(if (one.focus == null) Modifier.semantics(mergeDescendants = true) {} else Modifier.selectable(isOn, role = Role.Button) { view.tick(); onPress() }).padding(horizontal = 10.dp, vertical = 8.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(lerp(Color(0x0CFFFFFF), accent, on)), Alignment.Center) { Icon(one.icon, null, Modifier.size(15.dp), lerp(accent, Color(0xFF12100E), on)) }
        Text(one.title, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall.copy(hyphens = androidx.compose.ui.text.style.Hyphens.Auto), color = lerp(Color(0xFFAAAAB2), Color.White, on))
        Text("${counting(one.count)}", Modifier.clearAndSetSemantics { contentDescription = "${one.count}" }, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = if (one.title == "Designs" || one.title == "Reels") accent else Color(0xFFEEEEEE))
    }
}
