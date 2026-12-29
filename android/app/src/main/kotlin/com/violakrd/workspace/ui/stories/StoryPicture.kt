package com.violakrd.workspace.ui.stories

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

internal const val STORY_WIDTH = 1080
internal const val STORY_HEIGHT = 1920

/** Turns what lies on a story into a picture of 1080 by 1920, on any phone the same. */
@Stable
internal class StoryExporter {
    internal class Order(val content: @Composable StoryFieldScope.() -> Unit, val result: CompletableDeferred<ImageBitmap> = CompletableDeferred())
    internal var order: Order? by mutableStateOf(null)

    suspend fun draw(content: @Composable StoryFieldScope.() -> Unit): Bitmap {
        val next = Order(content)
        order = next
        return try { next.result.await().asAndroidBitmap() } finally { if (order === next) order = null }
    }

    /** Null when nothing lies on it. */
    suspend fun layers(story: Story): Bitmap? =
        if (story.caption.isNullOrBlank() && story.extras?.stickers.isNullOrEmpty() && story.extras?.lines.isNullOrEmpty()) null
        else draw { StoryLayers(story.caption, story.words, story.extras); PlainCaption(story, width * .07f) }

    /** The story as it looks, with its words and stickers: a picture, or a film that the server makes. */
    suspend fun save(story: Story, person: SignedIn, watch: StoryWatch) {
        if (watch.saving != null) return
        watch.saving = story
        val name = "story-${story.createdRaw.take(10)}-${story.id}"
        try {
            val top = layers(story)
            val saved = if (story.kind == StoryKind.Video) {
                val path = if (top == null) story.media!! else { person.workspace.makeStoryFilm(story.id, top.written(Bitmap.CompressFormat.PNG, 100)); film(story.id, person) }
                person.graph.downloads.keep(person.workspace.http.address("workspace/$path"), "$name.mp4")
            } else {
                val photo = story.media?.takeIf { story.kind == StoryKind.Photo }?.let { load(person, person.graph.stories.address(it)) ?: throw IOException("The photo could not be loaded. Please try again.") }
                person.graph.downloads.keep("$name.jpg", whole(photo, story.back, top).written(Bitmap.CompressFormat.JPEG, 93))
            }
            watch.notice = if (saved == null) "This story could not be saved." else "Saved."
        } catch (stopped: CancellationException) { throw stopped } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (problem: IOException) { watch.notice = problem.message.orEmpty() } finally { watch.saving = null }
    }

    /** Asks until the film is made: 202 says that the server still works on it. */
    private suspend fun film(story: Int, person: SignedIn): String {
        val path = "stories/$story/film"
        val end = System.currentTimeMillis() + 240_000
        while (System.currentTimeMillis() < end) {
            delay(1_500)
            when (person.graph.downloads.status(person.workspace.http.address("workspace/$path"))) {
                200 -> return path
                202, null -> Unit
                in 500..599 -> Unit
                else -> throw IOException("The video could not be made. Please try again.")
            }
        }
        throw IOException("The video takes too long. Please try again later.")
    }

    private suspend fun load(person: SignedIn, address: String): Bitmap? =
        (person.graph.pictures.execute(ImageRequest.Builder(person.graph.context).data(address).size(2_400).allowHardware(false).build()) as? SuccessResult)?.image?.toBitmap()
}

internal suspend fun Bitmap.written(form: Bitmap.CompressFormat, quality: Int): ByteArray = withContext(Dispatchers.Default) { ByteArrayOutputStream().also { compress(form, quality, it) }.toByteArray() }

/** The photo or the colours of a story, with [top] over them. */
internal suspend fun whole(photo: Bitmap?, back: List<String>, top: Bitmap?): Bitmap = withContext(Dispatchers.Default) {
    val made = ImageBitmap(STORY_WIDTH, STORY_HEIGHT)
    val room = androidx.compose.ui.geometry.Size(STORY_WIDTH.toFloat(), STORY_HEIGHT.toFloat())
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(made), room) {
        if (photo == null) drawRect(storyGround(back)) else {
            drawRect(Color.Black)
            val scale = StoryFit.computeScaleFactor(androidx.compose.ui.geometry.Size(photo.width.toFloat(), photo.height.toFloat()), room).scaleX
            val wide = (photo.width * scale).toInt(); val high = (photo.height * scale).toInt()
            drawImage(photo.asImageBitmap(), dstOffset = IntOffset((STORY_WIDTH - wide) / 2, (STORY_HEIGHT - high) / 2), dstSize = IntSize(wide, high), filterQuality = FilterQuality.High)
        }
        // A picture of the graphics card cannot be drawn by hand.
        if (top != null) drawImage((if (top.config == Bitmap.Config.ARGB_8888) top else top.copy(Bitmap.Config.ARGB_8888, false)).asImageBitmap())
    }
    made.asAndroidBitmap()
}

/** Lays out what is ordered in its true size, unseen, and hands over its picture. */
@Composable
internal fun StoryExportHost(exporter: StoryExporter) {
    val order = exporter.order ?: return
    key(order) {
        val layer = rememberGraphicsLayer()
        var isDrawn by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            snapshotFlow { isDrawn }.collect { if (it) { withFrameNanos {}; order.result.complete(layer.toImageBitmap()) } }
        }
        Box(Modifier.layout { item, _ -> val placed = item.measure(Constraints.fixed(STORY_WIDTH, STORY_HEIGHT)); layout(0, 0) { placed.place(0, 0) } }.drawWithContent {
            // Recorded, and never drawn on the screen itself.
            layer.record(size = IntSize(STORY_WIDTH, STORY_HEIGHT)) { this@drawWithContent.drawContent() }
            isDrawn = true
        }) {
            CompositionLocalProvider(LocalStoryMoves provides false, LocalDensity provides Density(STORY_WIDTH / 360f, 1f)) { StoryField(Modifier.requiredSize(360.dp, 640.dp)) { order.content(this) } }
        }
    }
}
