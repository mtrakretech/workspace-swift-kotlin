package com.violakrd.workspace.ui.stories

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.ui.theme.Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import kotlin.math.*

/** The middle of a map. The world is one square: 0 to 1 from west to east and from north to south, as map tiles count it. */
@Stable
class MapSpot(lat: Double, lng: Double, zoom: Float) {
    var x by mutableDoubleStateOf(across(lng)); private set
    var y by mutableDoubleStateOf(down(lat)); private set
    var zoom by mutableFloatStateOf(zoom); private set
    val lat: Double get() = Math.toDegrees(atan(sinh(PI * (1 - 2 * y))))
    val lng: Double get() = x * 360 - 180

    fun go(lat: Double, lng: Double, zoom: Float) { x = across(lng); y = down(lat); this.zoom = zoom }

    /** [side] is how long the whole world is on the screen now. */
    fun move(by: Offset, side: Double) { x = (x - by.x / side).let { it - floor(it) }; y = (y - by.y / side).coerceIn(0.0, 1.0) }
    fun zoom(by: Float) { zoom = (zoom + log2(by)).coerceIn(3f, 19f) }

    companion object {
        fun across(lng: Double): Double = (lng + 180) / 360
        fun down(lat: Double): Double = Math.toRadians(lat.coerceIn(-85.0, 85.0)).let { (1 - ln(tan(it) + 1 / cos(it)) / PI) / 2 }
    }
}

internal data class Tile(val zoom: Int, val x: Int, val y: Int)

/** The tiles that cover a map of this size, the nearest to the middle first. [tile] is the size of one on the screen. */
internal fun tiles(spot: MapSpot, zoom: Int, width: Float, height: Float, tile: Float): List<Tile> {
    val count = 1 shl zoom
    val middleX = spot.x * count; val middleY = spot.y * count
    val rows = floor(middleY - height / 2 / tile).toInt().coerceAtLeast(0)..floor(middleY + height / 2 / tile).toInt().coerceAtMost(count - 1)
    val columns = floor(middleX - width / 2 / tile).toInt()..floor(middleX + width / 2 / tile).toInt()
    return rows.flatMap { y -> columns.map { x -> Tile(zoom, x, y) } }.sortedBy { hypot(it.x + .5 - middleX, it.y + .5 - middleY) }
}

/** A map of OpenStreetMap under a pin that stays in the middle. Its credit has to stay on it. */
@Composable
internal fun PlaceMap(spot: MapSpot, moves: Boolean, client: OkHttpClient, words: String, modifier: Modifier = Modifier, onMoved: () -> Unit = {}, inside: @Composable BoxScope.() -> Unit = {}) {
    val density = LocalDensity.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    val pictures = remember { mutableStateMapOf<Tile, ImageBitmap>() }
    val base = with(density) { 256.dp.toPx() }
    val zoom = spot.zoom.roundToInt()
    val scale = 2f.pow(spot.zoom - zoom)
    fun side() = (1 shl zoom) * (base * scale).toDouble()
    val wanted by remember(size) { derivedStateOf { if (size == IntSize.Zero) emptyList() else spot.zoom.roundToInt().let { tiles(spot, it, size.width.toFloat(), size.height.toFloat(), base * 2f.pow(spot.zoom - it)) } } }
    LaunchedEffect(wanted) { load(wanted, pictures, client) }
    val touch = if (!moves) Modifier else Modifier.pointerInput(Unit) {
        detectTransformGestures { _, pan, by, _ -> spot.zoom(by); spot.move(pan, (1 shl spot.zoom.roundToInt()) * (base * 2f.pow(spot.zoom - spot.zoom.roundToInt())).toDouble()); if (pan != Offset.Zero) onMoved() }
    }.pointerInput(Unit) { detectTapGestures(onDoubleTap = { spot.zoom(2f) }) }
    val context = LocalContext.current
    Box(modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFFDDD9D0)).onSizeChanged { size = it }.then(touch).semantics { contentDescription = words }) {
        Canvas(Modifier.fillMaxSize()) {
            val whole = side(); val each = base * scale
            fun draw(tile: Tile, picture: ImageBitmap) {
                val long = whole / (1 shl tile.zoom)
                val left = size.width / 2 + tile.x * long - spot.x * whole; val top = size.height / 2 + tile.y * long - spot.y * whole
                if (left > size.width || top > size.height || left + long < 0 || top + long < 0) return
                drawImage(picture, dstOffset = IntOffset(floor(left).toInt(), floor(top).toInt()), dstSize = IntSize(ceil(long).toInt() + 1, ceil(long).toInt() + 1), filterQuality = FilterQuality.Medium)
            }
            // What was there before stays under the new ones until they come.
            for ((tile, picture) in pictures.entries.filter { it.key.zoom != zoom }.sortedBy { it.key.zoom }) draw(tile, picture)
            for (tile in tiles(spot, zoom, size.width.toFloat(), size.height.toFloat(), each)) pictures[tile]?.let { draw(tile, it) }
        }
        Icon(Icons.Pin, null, Modifier.align(Alignment.Center).offset(y = (-20).dp).size(42.dp), Color(0xFFED4956))
        Text(
            "© OpenStreetMap contributors", Modifier.align(Alignment.BottomEnd).background(Color(0xCCFFFFFF)).clickable { openOutside(context, "https://www.openstreetmap.org/copyright") }.padding(6.dp, 3.dp),
            style = MaterialTheme.typography.labelSmall, color = Color(0xFF0369A1),
        )
        inside()
    }
}

private suspend fun load(wanted: List<Tile>, pictures: SnapshotStateMap<Tile, ImageBitmap>, client: OkHttpClient) = kotlinx.coroutines.coroutineScope {
    if (pictures.size > 90) pictures.keys.filter { it !in wanted }.take(pictures.size - 60).forEach(pictures::remove)
    val gate = Semaphore(4)
    for (tile in wanted) if (tile !in pictures) launch {
        gate.withPermit {
            val picture = withContext(Dispatchers.IO) {
                val count = 1 shl tile.zoom
                try {
                    client.newCall(Request.Builder().url("https://tile.openstreetmap.org/${tile.zoom}/${Math.floorMod(tile.x, count)}/${tile.y}.png").build()).execute().use { answer ->
                        if (answer.isSuccessful) answer.body.bytes().let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap() else null
                    }
                } catch (_: IOException) { null }
            }
            if (picture != null) pictures[tile] = picture
        }
    }
}
