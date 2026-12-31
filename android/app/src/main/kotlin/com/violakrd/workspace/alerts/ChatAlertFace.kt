package com.violakrd.workspace.alerts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import com.violakrd.workspace.R
import com.violakrd.workspace.core.PushMessage
import com.violakrd.workspace.ui.chats.ChatLook
import com.violakrd.workspace.ui.parts.initials
import com.violakrd.workspace.ui.theme.Viola

/** The round picture of a chat as its alert wears it, the same as in the list of chats. */
internal object ChatAlertFace {
    /** Android cuts its circle out of the middle two thirds and may move the rest, so the ground goes to the edge. */
    private const val SIDE = 324
    private const val ROUND = SIDE * 2 / 3f
    private const val SIGN = "M520.04 43.31L520.04 251.65L261.06 418.21L0 251.65L0 43.31L123.41 124.32L123.41 195.62L261.06 285.42L397.6 195.62L397.6 124.32ZM397.6 0.02L397.6 124.32L261.06 214.68L123.41 124.32L123.41 0L261.06 86.62Z"

    fun draw(context: Context, face: PushMessage.Face, name: String, picture: Bitmap?): Bitmap {
        val made = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val middle = SIDE / 2f
        Canvas(made).run {
            fun put(picture: Bitmap, scale: Float) {
                val (wide, high) = picture.width * scale / 2 to picture.height * scale / 2
                drawBitmap(picture, null, RectF(middle - wide, middle - high, middle + wide, middle + high), paint)
            }
            when {
                face.look == "photo" && picture != null -> {
                    // Whole in the circle, and once more behind it for the part that only moves into view.
                    put(picture, SIDE / minOf(picture.width, picture.height).toFloat())
                    put(picture, ROUND / minOf(picture.width, picture.height))
                }
                face.look == "team" -> {
                    drawColor(Viola.cream.toArgb())
                    val scale = ROUND * .5f / 520.04f
                    translate(middle - 260.02f * scale, middle - 209.1f * scale); scale(scale, scale)
                    drawPath(PathParser.createPathFromPathData(SIGN), paint.apply { color = Viola.onCream.toArgb() })
                }
                // A client's logo stands whole and is never cut.
                face.look == "client" && picture != null -> { drawColor(LOGO_GROUND); put(picture, ROUND * .62f / maxOf(picture.width, picture.height)) }
                else -> {
                    val color = ChatLook.name(face.chat.sumOf { it.code }).toArgb()
                    paint.shader = LinearGradient(0f, middle - ROUND / 2, 0f, middle + ROUND / 2, color, ColorUtils.blendARGB(color, android.graphics.Color.BLACK, .4f), Shader.TileMode.CLAMP)
                    drawPaint(paint); paint.shader = null
                    paint.color = android.graphics.Color.WHITE; paint.textAlign = Paint.Align.CENTER; paint.textSize = ROUND * .36f
                    paint.typeface = runCatching { ResourcesCompat.getFont(context, R.font.outfit_semibold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
                    drawText(initials(name), middle, middle - (paint.ascent() + paint.descent()) / 2, paint)
                }
            }
        }
        return made
    }

    /** A card of the list with the light circle on it. */
    private const val LOGO_GROUND = 0xFF5C5647.toInt()
}
