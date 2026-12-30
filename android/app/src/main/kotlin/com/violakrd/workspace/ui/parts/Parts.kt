package com.violakrd.workspace.ui.parts

import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.stateDescription
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.WorkspaceZone
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Turns a path from the server into a full address, or null when it is not one of ours. */
val LocalFileAddress = staticCompositionLocalOf<(String?) -> String?> { { null } }

val PanelShape = RoundedCornerShape(22.dp)
private val panelFill = Brush.linearGradient(listOf(Viola.raised, Viola.raisedLow))
private val panelLine = Brush.linearGradient(listOf(Color(0x24FFFFFF), Color(0x0FFFFFFF)))

/** The raised surface everything sits on. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = PanelShape,
    padding: PaddingValues = PaddingValues(16.dp),
    fill: Brush? = null,
    line: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed && onClick != null) 0.97f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "press")
    val view = LocalView.current
    Column(
        modifier
            .graphicsLayer { scaleX = size; scaleY = size }
            .clip(shape)
            .background(fill ?: panelFill)
            .border(1.dp, line?.let(::SolidColor) ?: panelLine, shape)
            .then(
                if (onClick == null) Modifier
                else Modifier.combinedClickable(touch, ripple(color = Viola.cream), role = Role.Button, onLongClick = onLongClick) { view.tick(); onClick() },
            )
            .padding(padding),
        content = content,
    )
}

/** A darker field inside a panel. */
@Composable
fun Inset(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Viola.inset).padding(horizontal = 14.dp, vertical = 12.dp), content = content)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, count: Int? = null) {
    Row(modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text, style = MaterialTheme.typography.titleLarge)
        if (count != null) Counter(count)
    }
}

@Composable
fun Counter(count: Int, modifier: Modifier = Modifier) {
    Box(modifier.defaultMinSize(24.dp, 24.dp).clip(CircleShape).background(Viola.line).padding(horizontal = 7.dp), Alignment.Center) {
        Text("$count", style = MaterialTheme.typography.labelMedium, color = Viola.text)
    }
}

/** The number beside a day, in the website's gold circle. */
@Composable
fun GoldCount(count: Int, modifier: Modifier = Modifier) {
    Box(modifier.defaultMinSize(30.dp, 30.dp).clip(CircleShape).background(Color(0x26BD9A3B)).border(1.dp, Color(0x59BD9A3B), CircleShape).padding(horizontal = 8.dp), Alignment.Center) {
        Text("$count", style = MaterialTheme.typography.labelMedium, color = Viola.cream)
    }
}

/** A client's logo as it is: whole, without a circle, a frame or a colour behind it, as on the website. */
@Composable
fun Logo(address: String?, name: String, size: Dp, modifier: Modifier = Modifier) {
    val full = LocalFileAddress.current(address)
    var loaded by remember(full) { mutableStateOf(false) }
    Box(modifier.size(size).semantics { contentDescription = name }, Alignment.Center) {
        if (!loaded) Words(initials(name), color = Viola.cream, style = MaterialTheme.typography.titleSmall.copy(fontSize = with(LocalDensity.current) { (size * 0.42f).toSp() }, lineHeight = with(LocalDensity.current) { (size * 0.6f).toSp() }), maxLines = 1)
        if (full != null) AsyncImage(full, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, onSuccess = { loaded = true })
    }
}

/** The red number on a button or a card. */
@Composable
fun Unread(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Box(modifier.defaultMinSize(19.dp, 19.dp).clip(CircleShape).background(Viola.reel).padding(horizontal = 5.dp), Alignment.Center) {
        Text(if (count > 99) "99+" else "$count", style = MaterialTheme.typography.labelSmall, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

/** A person's photo in a circle. The first letters stand in until it is there. A client has a [Logo], which is never cut. */
@Composable
fun Portrait(address: String?, name: String, size: Dp, modifier: Modifier = Modifier, ring: Color = Viola.line, fill: Color = Color(0xFF26282B)) {
    val full = LocalFileAddress.current(address)
    var loaded by remember(full) { mutableStateOf(false) }
    Box(modifier.size(size).clip(CircleShape).background(fill).border(1.dp, ring, CircleShape).semantics { contentDescription = name }, Alignment.Center) {
        if (!loaded) Words(initials(name), color = Viola.text, style = MaterialTheme.typography.labelMedium.copy(fontSize = (size.value * 0.34f).sp), maxLines = 1)
        if (full != null) AsyncImage(full, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { loaded = true })
    }
}

internal fun initials(name: String): String =
    name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase().ifEmpty { "?" }

/** The people on a task, overlapping. */
@Composable
fun Faces(people: List<Pair<String, String?>>, modifier: Modifier = Modifier, size: Dp = 22.dp, most: Int = 5) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(-(size / 3.2f)), verticalAlignment = Alignment.CenterVertically) {
        people.take(most).forEach { (name, photo) -> Portrait(photo, name, size, ring = Viola.raised) }
        if (people.size > most) {
            Box(Modifier.size(size).clip(CircleShape).background(Color(0xFF34373B)), Alignment.Center) {
                Text("+${people.size - most}", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp))
            }
        }
    }
}

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val view = LocalView.current
    Button(
        onClick = { view.tick(); if (!busy) onClick() },
        // While it works the words give way to a turning sign, and TalkBack still says what is going on.
        modifier = modifier.heightIn(min = 54.dp).semantics { if (busy) { contentDescription = text; stateDescription = "Working" } },
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.buttonColors(Viola.cream, Viola.onCream, Color(0xFF2B2A25), Viola.faint),
    ) {
        AnimatedContent(busy, label = "busy") { isBusy ->
            if (isBusy) LoadingIndicator(Modifier.size(28.dp), color = Viola.onCream)
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (icon != null) Icon(icon, null, Modifier.size(20.dp))
                Text(text, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = Viola.text, onClick: () -> Unit) {
    val view = LocalView.current
    OutlinedButton(
        onClick = { view.tick(); onClick() },
        modifier = modifier.heightIn(min = 50.dp),
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        border = androidx.compose.foundation.BorderStroke(1.dp, Viola.line),
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** How much the page has gone under what lies here, from 0 to 1. */
val LocalFloating = compositionLocalOf<() -> Float> { { 0f } }

/** A dark ground that comes when the page goes under it, so it can still be read. */
@Composable
fun Modifier.floating(shape: Shape): Modifier {
    val share = LocalFloating.current
    return drawBehind {
        val now = share()
        if (now > 0f) drawOutline(shape.createOutline(size, layoutDirection, this), Color(0xFF1B1C1E), alpha = 0.86f * now)
    }
}

/** A round glass button for the bars. */
@Composable
fun RoundButton(icon: ImageVector, words: String, modifier: Modifier = Modifier, size: Dp = 48.dp, tint: Color = Viola.text, badge: Int = 0, onClick: () -> Unit) {
    val view = LocalView.current
    Box(modifier) {
        Box(
            Modifier.size(size).floating(CircleShape).clip(CircleShape).background(Color(0x14FFFFFF)).border(1.dp, Viola.line, CircleShape)
                .clickable(role = Role.Button, onClickLabel = words) { view.tick(); onClick() }
                .semantics { contentDescription = if (badge > 0) "$words, $badge unread" else words },
            Alignment.Center,
        ) { Icon(icon, null, Modifier.size(size * 0.44f), tint) }
        Unread(badge, Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp))
    }
}

/** An arrow at the end of a line that names a month. */
@Composable
fun MonthStep(icon: ImageVector, words: String, onClick: () -> Unit) {
    val view = LocalView.current
    Box(Modifier.size(50.dp).clip(CircleShape).clickable(role = Role.Button) { view.tick(); onClick() }.semantics { contentDescription = words }, Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), Viola.cream) }
}

/** What a screen shows when it has nothing: still loading, a problem with a way to try again, or simply empty. */
@Composable
fun Quiet(icon: ImageVector, title: String, words: String? = null, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 36.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(Viola.inset), Alignment.Center) { Icon(icon, null, Modifier.size(24.dp), Viola.quiet) }
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (words != null) Words(words, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, align = TextAlign.Center)
        if (retry != null) QuietButton("Try again", Modifier.padding(top = 8.dp), Icons.Refresh, onClick = retry)
    }
}

@Composable
fun Waiting(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { LoadingIndicator(Modifier.size(52.dp), color = Viola.cream) }
}

/** The light tap under every press, once. The phone's own setting can switch it off. */
fun View.tick() {
    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
}

fun View.success() {
    performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
}

/** Erbil's time, moving while the screen is seen. */
@Composable
fun rememberNow(every: Long = 1_000): State<Instant> = produceState(Instant.now(), every) {
    while (true) {
        value = Instant.now()
        delay(every - System.currentTimeMillis() % every)
    }
}

object Clock {
    private fun form(pattern: String) = DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)
    val time: DateTimeFormatter = form("h:mm a")
    val day: DateTimeFormatter = form("EEEE, d MMMM")
    val shortDay: DateTimeFormatter = form("d MMM")
    val dayOfYear: DateTimeFormatter = form("d MMM yyyy")
    val weekday: DateTimeFormatter = form("EEE")
    val month: DateTimeFormatter = form("MMMM yyyy")

    fun local(moment: Instant): ZonedDateTime = moment.atZone(WorkspaceZone)

    /** "in 2 h 5 min", "12 min late", "3 days ago". */
    fun distance(from: Instant, to: Instant): String {
        val minutes = java.time.Duration.between(from, to).toMinutes()
        val far = kotlin.math.abs(minutes)
        val words = when {
            far < 1 -> return if (minutes >= 0) "now" else "just now"
            far < 60 -> "$far min"
            far < 24 * 60 -> "${far / 60} h" + if (far % 60 > 0) " ${far % 60} min" else ""
            far < 48 * 60 -> "1 day"
            else -> "${far / (24 * 60)} days"
        }
        return if (minutes >= 0) "in $words" else "$words ago"
    }
}

/** A question before something that cannot be taken back. */
@Composable
fun Question(title: String, words: @Composable () -> Unit, yes: String, no: String = "Cancel", isDanger: Boolean = false, onNo: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onNo,
    confirmButton = { TextButton(onClick = onYes) { Text(yes, color = if (isDanger) Viola.late else Viola.cream) } },
    dismissButton = { TextButton(onClick = onNo) { Text(no, color = Viola.quiet) } },
    title = { Text(title, style = MaterialTheme.typography.titleLarge) },
    text = words,
    containerColor = Color(0xFF1C1D1F),
)
