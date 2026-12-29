package com.violakrd.workspace.ui.stories

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.webkit.MimeTypeMap
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.planning.picture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/** Opens photos and films for a story, checks them, and writes what will be sent. */
internal class StoryStudio(private val context: Context, private val folder: File) {
    private class Refused(words: String) : IOException(words)

    fun isFilm(address: Uri): Boolean {
        val type = context.contentResolver.getType(address) ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(address.path.orEmpty().substringAfterLast('.', "").lowercase())
        return type?.startsWith("video/") == true
    }

    fun room(end: String): File { folder.mkdirs(); return File(folder, "${System.nanoTime()}.$end") }

    /** Smaller, upright, without what a phone hides in its photos, and on a dark ground when it is see-through. */
    private fun open(address: Uri, most: Int = LONG): Bitmap? = try {
        context.picture(address, most)?.let { if (it.hasAlpha()) it.cut(null, LONG) else it }
    } catch (_: IOException) { null } catch (_: SecurityException) { null } catch (_: OutOfMemoryError) { null }

    @Throws(IOException::class)
    suspend fun photo(address: Uri): Bitmap = withContext(Dispatchers.IO) { open(address) } ?: throw Refused("This photo cannot be opened here. Try a JPG or PNG.")

    @Throws(IOException::class)
    suspend fun write(photo: Bitmap): File = withContext(Dispatchers.IO) { room("jpg").also { file -> file.outputStream().use { if (!photo.compress(Bitmap.CompressFormat.JPEG, 90, it)) throw Refused("The photo could not be saved. Please try again.") } } }

    /** Fills [making] from a chosen file. */
    @Throws(IOException::class)
    suspend fun take(address: Uri, can: StoryFeed.Can, making: StoryMaking) {
        val film = withContext(Dispatchers.IO) { isFilm(address) }
        if (if (film) !can.video else !can.photo) throw Refused(if (film) "You cannot post videos." else "You cannot post photos.")
        if (!film) {
            val photo = photo(address)
            making.file = write(photo); making.source = address; making.photo = photo; making.ratio = photo.width / photo.height.toFloat(); making.kind = StoryKind.Photo
            return
        }
        val file = withContext(Dispatchers.IO) { copy(address, can.videoMegabytes) }
        try { film(file, can, making) } catch (problem: IOException) { file.delete(); throw problem }
    }

    private fun copy(address: Uri, megabytes: Int): File {
        val most = megabytes * 1024L * 1024
        val file = room("mp4")
        try {
            (context.contentResolver.openInputStream(address) ?: throw Refused("This video could not be opened.")).use { from ->
                file.outputStream().use { to ->
                    val bytes = ByteArray(128 * 1024)
                    var done = 0L
                    while (true) {
                        val count = from.read(bytes)
                        if (count < 0) break
                        done += count
                        if (done > most) throw Refused("This video is larger than $megabytes MB.")
                        to.write(bytes, 0, count)
                    }
                }
            }
        } catch (_: SecurityException) { file.delete(); throw Refused("This video could not be opened.") } catch (problem: IOException) { file.delete(); throw problem }
        return file
    }

    @Throws(IOException::class)
    suspend fun film(file: File, can: StoryFeed.Can, making: StoryMaking) {
        val (seconds, ratio) = withContext(Dispatchers.IO) { measure(file) }
        if (seconds != null && seconds > can.videoSeconds + .9) throw Refused("This video is ${seconds.roundToInt()} seconds. The limit is ${can.videoSeconds}.")
        making.file = file; making.seconds = seconds; making.ratio = ratio ?: (9f / 16); making.kind = StoryKind.Video
    }

    /** Nothing when this phone cannot read the film; the server still checks and converts it. */
    private fun measure(file: File): Pair<Double?, Float?> {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.path)
            fun number(key: Int) = reader.extractMetadata(key)?.toFloatOrNull()
            val wide = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH); val high = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val lies = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).let { it == 90f || it == 270f }
            number(MediaMetadataRetriever.METADATA_KEY_DURATION)?.let { it / 1000.0 } to (if (wide == null || high == null || wide <= 0 || high <= 0) null else if (lies) high / wide else wide / high)
        } catch (_: RuntimeException) { null to null } finally { reader.release() }
    }

    /** Two to six photos as one. */
    @Throws(IOException::class)
    suspend fun collage(files: List<Uri>, making: StoryMaking) {
        val photos = files.map { photo(it) }
        val made = withContext(Dispatchers.Default) {
            Bitmap.createBitmap(STORY_WIDTH, STORY_HEIGHT, Bitmap.Config.ARGB_8888).also { whole ->
                val canvas = Canvas(whole).apply { drawColor(android.graphics.Color.BLACK) }
                photos.zip(collageCells(files.size)).forEach { (photo, cell) -> canvas.drawBitmap(photo, middle(photo.width, photo.height, cell.width() / cell.height().toFloat()), cell, Paint(Paint.FILTER_BITMAP_FLAG)) }
            }
        }
        making.file = write(made); making.photo = made; making.ratio = 9f / 16; making.kind = StoryKind.Photo
    }

    suspend fun reopen(file: File): Bitmap = photo(Uri.fromFile(file))

    /** The photo in another look, from the untouched one. */
    suspend fun look(photo: Bitmap, look: Int): Bitmap = if (StoryLook.all[look].isPlain) photo else withContext(Dispatchers.Default) {
        val colors = IntArray(photo.width * photo.height)
        photo.getPixels(colors, 0, photo.width, 0, 0, photo.width, photo.height)
        StoryLook.all[look].apply(colors)
        Bitmap.createBitmap(colors, photo.width, photo.height, Bitmap.Config.ARGB_8888)
    }

    /** The photo as it lies on the screen, cut from the sharpest file there is. */
    @Throws(IOException::class)
    suspend fun seen(making: StoryMaking, screen: Float): Bitmap {
        val shown = making.photo ?: reopen(making.file ?: throw Refused("The photo could not be saved. Please try again."))
        val crop = making.view.crop(making.ratio, screen) ?: return shown
        val sharp = making.source?.let { withContext(Dispatchers.IO) { open(it, (LONG / max(crop.w, crop.h)).toInt().coerceIn(LONG, 4_096)) } } ?: photo(Uri.fromFile(making.file))
        return look(withContext(Dispatchers.Default) { sharp.cut(crop, LONG) }, making.look)
    }

    companion object {
        const val LONG = 1920

        /** Where every photo of a collage lies, with a thin line between them. */
        fun collageCells(count: Int): List<Rect> {
            val rows = storyCollage(count); val gap = 4
            return rows.flatMapIndexed { row, columns -> List(columns) { column ->
                val wide = STORY_WIDTH / columns; val high = STORY_HEIGHT / rows.size
                Rect(
                    column * wide + if (column > 0) gap else 0, row * high + if (row > 0) gap else 0,
                    (column + 1) * wide - if (column < columns - 1) gap else 0, (row + 1) * high - if (row < rows.lastIndex) gap else 0,
                )
            } }
        }

        /** The largest part in the middle with this shape. */
        fun middle(width: Int, height: Int, ratio: Float): Rect {
            val wide = minOf(width.toFloat(), height * ratio); val high = wide / ratio
            val left = ((width - wide) / 2).roundToInt(); val top = ((height - high) / 2).roundToInt()
            return Rect(left, top, left + wide.roundToInt(), top + high.roundToInt())
        }

        fun Bitmap.cut(crop: StoryCrop?, most: Int): Bitmap {
            val part = crop ?: StoryCrop(.0, .0, 1.0, 1.0)
            val from = Rect((part.x * width).roundToInt(), (part.y * height).roundToInt(), ((part.x + part.w) * width).roundToInt(), ((part.y + part.h) * height).roundToInt())
            val scale = minOf(1f, most / max(from.width(), from.height()).toFloat())
            val made = Bitmap.createBitmap((from.width() * scale).roundToInt().coerceAtLeast(1), (from.height() * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            Canvas(made).apply { drawColor(0xFF111111.toInt()); drawBitmap(this@cut, from, Rect(0, 0, made.width, made.height), Paint(Paint.FILTER_BITMAP_FLAG)) }
            return made
        }
    }
}
