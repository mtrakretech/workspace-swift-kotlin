package com.violakrd.workspace.ui.stories

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Crop
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import com.violakrd.workspace.core.StoryCrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.min
import kotlin.math.roundToInt

// The server knows no pictures as stickers. So one's own are drawn into what is sent: the photo, or every picture of the film.

/** The shape of what is sent: this screen's, and never wider than a story. [longest] is for films, which phones write only up to a size. */
internal fun burnSize(screen: Float, longest: Int? = null): IntSize {
    val shape = min(screen, 9f / 16)
    // A film's sides are even numbers.
    return if (longest == null) IntSize(STORY_WIDTH, (STORY_WIDTH / shape).roundToInt()) else IntSize((longest * shape / 2).roundToInt() * 2, longest)
}

/** Every sticker where it lies in the 9 by 16 field in the middle. */
private fun DrawScope.drawOwn(pictures: List<Placed>) {
    val wide = min(size.width, size.height * 9 / 16); val high = wide * 16 / 9
    for (one in pictures) {
        val spot = one.spot; val side = (wide * spot.size / 400).roundToInt()
        val middle = Offset((size.width - wide) / 2 + wide * spot.x / 100, (size.height - high) / 2 + high * spot.y / 100)
        rotate(spot.turn, middle) { drawImage(one.picture!!, dstOffset = IntOffset((middle.x - side / 2f).roundToInt(), (middle.y - side / 2f).roundToInt()), dstSize = IntSize(side, side), filterQuality = FilterQuality.High) }
    }
}

private fun drawn(size: IntSize, draw: DrawScope.() -> Unit): Bitmap {
    val made = ImageBitmap(size.width, size.height)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(made), Size(size.width.toFloat(), size.height.toFloat()), draw)
    return made.asAndroidBitmap()
}

/** The photo, or the colours under words, as they fill this screen, with one's own stickers on it. */
internal suspend fun burned(photo: Bitmap?, back: List<String>, pictures: List<Placed>, screen: Float): Bitmap = withContext(Dispatchers.Default) {
    drawn(burnSize(screen)) {
        if (photo == null) drawRect(storyGround(back)) else {
            drawRect(Color.Black)
            // On a tablet the photo fills more than the part that is sent.
            val room = Size(maxOf(size.width, size.height * screen), size.height)
            val scale = StoryFit.computeScaleFactor(Size(photo.width.toFloat(), photo.height.toFloat()), room).scaleX
            val wide = (photo.width * scale).roundToInt(); val high = (photo.height * scale).roundToInt()
            drawImage(photo.asImageBitmap(), dstOffset = IntOffset(((size.width - wide) / 2).roundToInt(), ((size.height - high) / 2).roundToInt()), dstSize = IntSize(wide, high), filterQuality = FilterQuality.High)
        }
        drawOwn(pictures)
    }
}

/** A see-through sheet for a film: one's own stickers, and over them [top], a picture of the whole field. */
internal suspend fun filmSheet(pictures: List<Placed>, top: Bitmap?, screen: Float): Bitmap = withContext(Dispatchers.Default) {
    drawn(burnSize(screen, FILM_LONGEST)) {
        drawOwn(pictures)
        if (top != null) {
            val wide = min(size.width, size.height * 9 / 16); val high = wide * 16 / 9
            drawImage(soft(top).asImageBitmap(), dstOffset = IntOffset(((size.width - wide) / 2).roundToInt(), ((size.height - high) / 2).roundToInt()), dstSize = IntSize(wide.roundToInt(), high.roundToInt()), filterQuality = FilterQuality.High)
        }
    }
}

/** A picture of the graphics card cannot be drawn by hand. */
internal fun soft(picture: Bitmap): Bitmap = if (picture.config == Bitmap.Config.ARGB_8888) picture else picture.copy(Bitmap.Config.ARGB_8888, false) ?: throw IOException(NOT_MADE)

/** Writes [film] again as it is seen on this screen, with [sheet] on every picture. [ratio] is the film's own shape. */
@OptIn(UnstableApi::class)
@Throws(IOException::class)
internal suspend fun burnFilm(context: Context, film: File, into: File, ratio: Float, crop: StoryCrop?, sheet: Bitmap, hasSound: Boolean = true, onShare: (Int) -> Unit): File = withContext(Dispatchers.Main.immediate) {
    val effects = buildList<Effect> {
        if (crop != null) add(Crop((crop.x * 2 - 1).toFloat(), ((crop.x + crop.w) * 2 - 1).coerceAtMost(1.0).toFloat(), (1 - (crop.y + crop.h) * 2).coerceAtLeast(-1.0).toFloat(), (1 - crop.y * 2).toFloat()))
        val shown = if (crop != null) ratio * (crop.w / crop.h).toFloat() else ratio
        add(Presentation.createForWidthAndHeight(sheet.width, sheet.height, if (shown < .8f) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT))
        add(OverlayEffect(listOf(BitmapOverlay.createStaticBitmapOverlay(sheet))))
    }
    val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(film))).setEffects(Effects(emptyList(), effects)).setRemoveAudio(!hasSound).build()
    val order = Composition.Builder(if (hasSound) EditedMediaItemSequence.withAudioAndVideoFrom(listOf(item)) else EditedMediaItemSequence.withVideoFrom(listOf(item)))
        // The stickers keep their colours on a film with more light than usual.
        .setHdrMode(if (Build.VERSION.SDK_INT >= 29) Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL else Composition.HDR_MODE_KEEP_HDR).build()
    write(Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC), order, into, NOT_MADE, onShare)
}

/** The same [film] without its sound. The pictures are only copied, so it is quick and nothing gets worse. */
@OptIn(UnstableApi::class)
@Throws(IOException::class)
internal suspend fun silentFilm(context: Context, film: File, into: File): File = withContext(Dispatchers.Main.immediate) {
    val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(film))).setRemoveAudio(true).build()
    write(Transformer.Builder(context), Composition.Builder(EditedMediaItemSequence.withVideoFrom(listOf(item))).build(), into, NOT_SILENT) {}
}

@OptIn(UnstableApi::class)
private suspend fun write(how: Transformer.Builder, order: Composition, into: File, problem: String, onShare: (Int) -> Unit): File {
    val done = CompletableDeferred<Unit>()
    val maker = how.addListener(object : Transformer.Listener {
        override fun onCompleted(composition: Composition, result: ExportResult) { done.complete(Unit) }
        override fun onError(composition: Composition, result: ExportResult, trouble: ExportException) { done.completeExceptionally(IOException(problem)) }
    }).build()
    var isWhole = false
    return try {
        maker.start(order, into.path)
        coroutineScope {
            val look = launch { val share = ProgressHolder(); while (true) { delay(250); if (maker.getProgress(share) == Transformer.PROGRESS_STATE_AVAILABLE) onShare(share.progress) } }
            try { done.await() } finally { look.cancel() }
        }
        isWhole = true
        into
    } catch (stopped: CancellationException) { throw stopped } catch (_: IllegalStateException) { throw IOException(problem) } finally { if (!isWhole) { maker.cancel(); into.delete() } }
}

internal const val FILM_LONGEST = 1920
private const val NOT_SILENT = "The sound could not be taken out of this video. Please try again."
private const val NOT_MADE = "Your stickers could not be put on this story. Please try again, or remove them."
