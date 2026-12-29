package com.violakrd.workspace.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** The pictures somebody uses as stickers. They lie on this phone only, outside its backup, and go at sign-out. */
@Stable
class OwnStickers(context: Context) {
    private val folder = File(context.noBackupFilesDir, "own-stickers")

    /** The newest first. Null until they were looked up. */
    var all: List<File>? by mutableStateOf(null)
        private set

    suspend fun load() { all = withContext(Dispatchers.IO) { folder.listFiles()?.filter { it.name.endsWith(".png") }?.sortedByDescending { it.name }.orEmpty() } }

    /** Keeps [picture] in the middle of a see-through square. */
    @Throws(IOException::class)
    suspend fun add(picture: Bitmap): File {
        val file = withContext(Dispatchers.IO) {
            folder.mkdirs()
            // The name keeps the order, and a half-written file never shows.
            val half = File(folder, "new"); val whole = File(folder, "%020d.png".format(java.util.Locale.ROOT, System.currentTimeMillis()))
            val isWritten = half.outputStream().use { square(picture).compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!isWritten || !half.renameTo(whole)) { half.delete(); throw IOException("The sticker could not be kept. Please try again.") }
            whole
        }
        load()
        return file
    }

    suspend fun remove(file: File) { withContext(Dispatchers.IO) { file.delete() }; load() }
    suspend fun open(file: File): Bitmap? = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path) }
    fun clear() { folder.deleteRecursively(); all = null }

    companion object {
        const val SIDE = 512
        const val MOST = 40

        /** The whole picture, never cut, with see-through room beside it. */
        fun square(picture: Bitmap): Bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).also { made ->
            val scale = SIDE / maxOf(picture.width, picture.height).toFloat(); val wide = picture.width * scale; val high = picture.height * scale
            Canvas(made).drawBitmap(picture, null, RectF((SIDE - wide) / 2, (SIDE - high) / 2, (SIDE + wide) / 2, (SIDE + high) / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
    }
}
