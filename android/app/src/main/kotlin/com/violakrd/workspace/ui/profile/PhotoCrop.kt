package com.violakrd.workspace.ui.profile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.parts.RoundButton
import com.violakrd.workspace.ui.parts.rememberPhotoTaker
import com.violakrd.workspace.ui.planning.picture
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which square of a photo is seen. [x] and [y] go from one end of what is hidden to the other. */
data class Crop(val width: Int, val height: Int, val zoom: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f) {
    /** The square's side in points of the photo. */
    val side: Float get() = minOf(width, height) / zoom
    val left: Float get() = (width - side) * x
    val top: Float get() = (height - side) * y

    /** The fingers moved the photo by these shares of the frame. */
    fun moved(across: Float, down: Float): Crop {
        fun slide(at: Float, hidden: Float, by: Float) = if (hidden <= 0f) at else (at - by * side / hidden).coerceIn(0f, 1f)
        return copy(x = slide(x, width - side, across), y = slide(y, height - side, down))
    }
    fun zoomed(by: Float): Crop = copy(zoom = (zoom * by).coerceIn(1f, 3f))
}

private const val PHOTO = 900

/** The chosen square as the server gets it. */
internal fun Bitmap.cut(crop: Crop): ByteArray {
    val square = Bitmap.createBitmap(PHOTO, PHOTO, Bitmap.Config.ARGB_8888)
    val from = Rect(crop.left.toInt(), crop.top.toInt(), (crop.left + crop.side).toInt(), (crop.top + crop.side).toInt())
    Canvas(square).apply { drawColor(android.graphics.Color.BLACK); drawBitmap(this@cut, from, Rect(0, 0, PHOTO, PHOTO), Paint(Paint.FILTER_BITMAP_FLAG)) }
    return ByteArrayOutputStream().also { square.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
}

/** Opens the choice for a new profile photo, and does the rest until it is on the server. */
@Composable
fun rememberPhotoChange(person: SignedIn): () -> Unit {
    val context = LocalContext.current
    var asks by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun open(address: Uri, after: () -> Unit = {}) {
        person.scope.launch {
            val photo = withContext(Dispatchers.IO) { runCatching { context.picture(address, 2400) }.getOrNull().also { after() } }
            problem = null
            if (photo == null) person.tell("This image could not be opened.", isProblem = true) else chosen = photo
        }
    }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(::open) }
    val take = rememberPhotoTaker(person, "profile") { shot -> open(shot.address) { shot.file.delete() } }
    if (asks) PhotoMenu(
        hasPhoto = person.account.avatarUrl != null,
        onPick = { asks = false; pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, onTake = { asks = false; take() },
        onDelete = {
            asks = false
            person.scope.launch { if (person.attempt { person.workspace.removePhoto() }) { person.graph.session.checkNow(); person.tell("Your photo is removed.") } }
        },
    ) { asks = false }
    chosen?.let { photo ->
        CropDialog(photo, busy, problem, { if (!busy) chosen = null }) { crop ->
            busy = true
            problem = null
            person.scope.launch {
                try {
                    person.workspace.setPhoto(withContext(Dispatchers.Default) { photo.cut(crop) })
                    chosen = null
                    person.graph.session.checkNow()
                    person.tell("Profile photo updated.")
                } catch (_: WorkspaceError.SignedOut) {
                    person.expired()
                } catch (failed: WorkspaceError) {
                    problem = failed.message
                } finally {
                    busy = false
                }
            }
        }
    }
    return { asks = true }
}

private val card = Color(0xF0181B20)
private val cardLine = Color(0x38DCE6FF)

@Composable
fun PhotoMenu(hasPhoto: Boolean, onPick: () -> Unit, onTake: () -> Unit, onDelete: () -> Unit, onClose: () -> Unit) = Dialog(onClose) {
    PhotoChoices(hasPhoto, onPick, onTake, onDelete, onClose)
}

@Composable
fun PhotoChoices(hasPhoto: Boolean, onPick: () -> Unit, onTake: () -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.widthIn(max = 330.dp).fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(card).border(1.dp, cardLine, RoundedCornerShape(30.dp)).padding(14.dp), Arrangement.spacedBy(9.dp)) {
        @Composable fun choice(text: String, color: Color = Color.White, isOn: Boolean = true, onClick: () -> Unit) = Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).alpha(if (isOn) 1f else 0.4f).clip(CircleShape).background(Color(0x13FFFFFF)).clickable(isOn, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
            Alignment.Center,
        ) { Text(text, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = color, textAlign = TextAlign.Center) }
        choice("Upload Photo", onClick = onPick)
        choice("Take a new Photo", onClick = onTake)
        choice("Delete Photo", Color(0xFFFF7E7E), hasPhoto, onDelete)
        choice("Cancel", onClick = onClose)
    }
}

@Composable
private fun CropDialog(photo: Bitmap, busy: Boolean, problem: String?, onClose: () -> Unit, onDone: (Crop) -> Unit) = Dialog(onClose) { CropCard(photo, busy, problem, onClose, onDone) }

@Composable
fun CropCard(photo: Bitmap, busy: Boolean, problem: String?, onClose: () -> Unit, onDone: (Crop) -> Unit) {
    var crop by remember(photo) { mutableStateOf(Crop(photo.width, photo.height)) }
    var isMoving by remember { mutableStateOf(false) }
    val image = remember(photo) { photo.asImageBitmap() }
    Column(
        Modifier.widthIn(max = 340.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(card).border(1.dp, cardLine, RoundedCornerShape(28.dp)).padding(24.dp),
        Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally,
    ) {
        Text("Drag to move, pinch to zoom", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, textAlign = TextAlign.Center)
        Box(contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(
                Modifier.widthIn(max = 240.dp).fillMaxWidth().aspectRatio(1f).border(8.dp, Color(0x0AFFFFFF), CircleShape).padding(8.dp).clip(CircleShape).border(1.dp, Color(0x48F4E8BE), CircleShape)
                    .semantics { contentDescription = "Your photo. Drag to move it, pinch to zoom." }
                    .pointerInput(photo, busy) {
                        if (!busy) awaitEachGesture {
                            awaitFirstDown()
                            isMoving = true
                            do {
                                val event = awaitPointerEvent()
                                val pan = event.calculatePan()
                                crop = crop.zoomed(event.calculateZoom()).moved(pan.x / size.width, pan.y / size.height)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } while (event.changes.any { it.pressed })
                            isMoving = false
                        }
                    },
            ) {
                drawImage(
                    image, IntOffset(crop.left.toInt(), crop.top.toInt()), IntSize(crop.side.toInt(), crop.side.toInt()), IntOffset.Zero,
                    IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium,
                )
                if (isMoving) for (part in 1..2) {
                    val at = size.width * part / 3
                    drawLine(Color(0x66FFFFFF), Offset(at, 0f), Offset(at, size.height), 1.dp.toPx())
                    drawLine(Color(0x66FFFFFF), Offset(0f, at), Offset(size.width, at), 1.dp.toPx())
                }
            }
            if (busy) CircularProgressIndicator(color = Viola.cream)
        }
        if (problem != null) Text(problem, style = MaterialTheme.typography.bodyMedium, color = Viola.late, textAlign = TextAlign.Center)
        Row(Modifier.alpha(if (busy) 0.4f else 1f), Arrangement.spacedBy(18.dp)) {
            RoundButton(Icons.Close, "Cancel", size = 48.dp) { onClose() }
            RoundButton(Icons.Check, "Use this photo", size = 48.dp, tint = Viola.cream) { if (!busy) onDone(crop) }
        }
    }
}
