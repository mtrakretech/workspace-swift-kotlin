package com.violakrd.workspace.ui.brand

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.violakrd.workspace.core.BioColors
import com.violakrd.workspace.core.BioLink
import com.violakrd.workspace.core.QrCode
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.core.WorkspaceJson
import com.violakrd.workspace.session.SignedIn
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Where a logo goes: the browser tab, the photo of the page, or a link. */
enum class LogoUse(val title: String) { Tab("Tab icon from a client"), Photo("Photo from a client"), Icon("Link icon from a client") }

internal const val INK = "#17131b"
/** A colour of a page. The server also takes names and rgb(), which this app only has to survive. */
internal fun bioColor(words: String, other: Color = Color.Gray): Color = Color(bioInt(words) ?: return other)
private fun bioInt(words: String): Int? = runCatching { android.graphics.Color.parseColor(if (Regex("#[0-9a-fA-F]{3}").matches(words)) "#" + words.drop(1).map { "$it$it" }.joinToString("") else words) }.getOrNull()

/** A logo without the empty space around it, and how light its colours are. A picture that fills its whole box [isSolid]. */
class LogoArt(val picture: Bitmap, val light: Float, val isSolid: Boolean) {
    /** Colours to start with, so that the logo can be seen: many are white on nothing. Empty means its own, or none. */
    fun start(use: LogoUse, surface: String, text: String): Pair<String, String> =
        if (use == LogoUse.Tab) "" to (if (isSolid) "" else if (light > .72f) INK else "#ffffff") else (if (!isSolid && abs(light - lightOf(surface)) < .3f) text else "") to ""
    fun isHardToSee(surface: String): Boolean = !isSolid && abs(light - lightOf(surface)) < .2f

    /** A square picture with the logo in the middle. */
    fun draw(use: LogoUse, color: String, background: String): Bitmap {
        val side = if (use == LogoUse.Tab) 256 else 512
        val back = bioInt(background)
        val whole = RectF(0f, 0f, side.toFloat(), side.toFloat())
        return createBitmap(side, side).also { bitmap ->
            val canvas = Canvas(bitmap)
            // The page cuts the photo to its own shape; the others get round corners here.
            if (back != null) Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = back }.let { if (use == LogoUse.Photo) canvas.drawRect(whole, it) else canvas.drawRoundRect(whole, side * .22f, side * .22f, it) }
            val room = side * if (back == null) .98f else if (use == LogoUse.Photo) .64f else .76f
            val scale = min(room / picture.width, room / picture.height)
            val wide = picture.width * scale / 2
            val high = picture.height * scale / 2
            canvas.drawBitmap(tinted(color), null, RectF(side / 2 - wide, side / 2 - high, side / 2 + wide, side / 2 + high), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    fun tinted(color: String): Bitmap {
        val tint = bioInt(color) ?: return picture
        return createBitmap(picture.width, picture.height).also { bitmap ->
            val canvas = Canvas(bitmap)
            canvas.drawBitmap(picture, 0f, 0f, null)
            canvas.drawRect(0f, 0f, picture.width.toFloat(), picture.height.toFloat(), Paint().apply { this.color = tint; xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
        }
    }

    companion object {
        fun lightOf(hex: String): Float = bioInt(hex)?.let { light(it) } ?: 1f
        private fun light(color: Int) = (.299f * (color shr 16 and 255) + .587f * (color shr 8 and 255) + .114f * (color and 255)) / 255

        fun of(source: Bitmap): LogoArt {
            val picture = if (source.config == Bitmap.Config.ARGB_8888) source else source.copy(Bitmap.Config.ARGB_8888, false)
            val row = IntArray(picture.width)
            var left = picture.width; var top = picture.height; var right = -1; var bottom = -1
            var sum = 0.0; var weight = 0.0
            for (y in 0 until picture.height) {
                picture.getPixels(row, 0, picture.width, 0, y, picture.width, 1)
                for (x in row.indices) {
                    val alpha = row[x] ushr 24
                    if (alpha < 12) continue
                    left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
                    sum += light(row[x]) * alpha
                    weight += alpha
                }
            }
            if (right < 0) throw WorkspaceError.Server(422, "This logo is empty.")
            val cut = Bitmap.createBitmap(picture, left, top, right - left + 1, bottom - top + 1)
            return LogoArt(cut, (sum / weight).toFloat(), weight / 255 > cut.width.toDouble() * cut.height * .97)
        }
    }
}

internal suspend fun SignedIn.readLogo(context: Context, address: String): LogoArt {
    val answer = graph.pictures.execute(ImageRequest.Builder(context).data(address).size(1024).allowHardware(false).build())
    if (answer !is SuccessResult) throw WorkspaceError.Server(422, "Could not load this logo. Check your connection and try again.")
    return withContext(Dispatchers.Default) { LogoArt.of(answer.image.toBitmap()) }
}

internal suspend fun Bitmap.file(isJpg: Boolean): ByteArray = withContext(Dispatchers.Default) { ByteArrayOutputStream().also { compress(if (isJpg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 94, it) }.toByteArray() }

// Codes

enum class QrShape(val label: String) { Soft("Soft"), Dots("Dots"), Square("Classic") }

/** The card around a code, with the name and the address of the page. */
class QrCard(val color: String, val text: String, val title: String, val address: String)

/** The website's code: soft shapes, round corners and the logo in the middle, on a card or alone, as a picture or as SVG. */
class QrArt(address: String, private val color: String, private val shape: QrShape, private val logo: LogoArt?, private val card: QrCard?, private val face: (Boolean, Boolean) -> Typeface) {
    private val code = QrCode(address)
    private val count = code.count
    // An odd number of squares keeps the white plate of the logo in the middle of the grid.
    private val hole = if (logo == null) 0 else (count / 4).let { if (it % 2 == 0) it - 1 else it }
    private val from = (count - hole) / 2
    /** The small square near the last corner is drawn whole, like the big ones. */
    private val mark = if (count in 22..44) count - 9 else 0

    private fun isDark(x: Int, y: Int): Boolean {
        val isCorner = y < 7 && (x < 7 || x >= count - 7) || y >= count - 7 && x < 7
        val isMark = mark > 0 && x in mark until mark + 5 && y in mark until mark + 5
        val isHole = hole > 0 && x in from until from + hole && y in from until from + hole
        return code.isDark(x, y) && !isCorner && !isMark && !isHole
    }

    private val squares: String by lazy {
        buildString {
            for (y in 0 until count) for (x in 0 until count) if (isDark(x, y)) when (shape) {
                QrShape.Square -> append("M$x ${y}h1v1h-1z")
                QrShape.Dots -> append("M$x.01 $y.5a.49 .49 0 1 0 .98 0a.49 .49 0 1 0 -.98 0z")
                QrShape.Soft -> {
                    // A corner is round only where both of its sides are free, so neighbours flow together.
                    val up = isDark(x, y - 1); val down = isDark(x, y + 1); val left = isDark(x - 1, y); val right = isDark(x + 1, y)
                    fun corner(isFree: Boolean, round: String, square: String) = if (isFree) "a.5 .5 0 0 1 $round" else "l$square"
                    append("M$x $y.5").append(corner(!up && !left, ".5 -.5", "0 -.5l.5 0")).append(corner(!up && !right, ".5 .5", ".5 0l0 .5")).append(corner(!down && !right, "-.5 .5", "0 .5l-.5 0")).append(corner(!down && !left, "-.5 -.5", "-.5 0l0 -.5")).append("z")
                }
            }
        }
    }

    private class Box(val x: Float, val y: Float, val side: Float, val round: Float, val color: String, val line: Float = 0f)
    private val boxes: List<Box> = buildList {
        val (outer, middle, inner) = when (shape) { QrShape.Square -> listOf(0f, 0f, 0f); QrShape.Dots -> listOf(2.6f, 1.8f, 1.3f); QrShape.Soft -> listOf(2.2f, 1.35f, .95f) }
        for ((x, y) in listOf(0 to 0, count - 7 to 0, 0 to count - 7)) { add(Box(x + 0f, y + 0f, 7f, outer, color)); add(Box(x + 1f, y + 1f, 5f, middle, "#ffffff")); add(Box(x + 2f, y + 2f, 3f, inner, color)) }
        if (mark > 0) { add(Box(mark + .5f, mark + .5f, 4f, outer / 3, color, line = 1f)); add(Box(mark + 2f, mark + 2f, 1f, inner / 4, color)) }
    }

    private val middle: Bitmap? by lazy {
        // A pale logo would vanish on the white plate, so it gets the colour of the code. A photo gets soft corners.
        val own = logo ?: return@lazy null
        if (!own.isSolid) return@lazy if (own.light > .72f) own.tinted(color) else own.picture
        if (shape == QrShape.Square) return@lazy own.picture
        val round = min(own.picture.width, own.picture.height) * .2f
        createBitmap(own.picture.width, own.picture.height).also { bitmap ->
            Canvas(bitmap).apply { clipPath(Path().apply { addRoundRect(RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()), round, round, Path.Direction.CW) }); drawBitmap(own.picture, 0f, 0f, null) }
        }
    }
    /** The logo fits whole into its place. */
    private val middleFrame: RectF? get() = middle?.let { picture ->
        val room = hole - 1f
        val scale = min(room / picture.width, room / picture.height)
        val center = count / 2f
        RectF(center - picture.width * scale / 2, center - picture.height * scale / 2, center + picture.width * scale / 2, center + picture.height * scale / 2)
    }

    val ratio: Float get() = if (card == null) 1f else WIDE / HIGH

    fun draw(canvas: Canvas, width: Float) {
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = android.graphics.Color.WHITE }
        val whole = count + QUIET * 2
        canvas.save()
        if (card == null) {
            canvas.drawRect(0f, 0f, width, width, white)
            canvas.scale(width / whole, width / whole)
        } else {
            canvas.scale(width / WIDE, width / WIDE)
            canvas.drawRect(0f, 0f, WIDE, HIGH, Paint().apply { this.color = bioInt(card.color) ?: android.graphics.Color.WHITE })
            canvas.drawRoundRect(RectF(120f, 120f, 1080f, 1080f), 72f, 72f, white)
            words(canvas, card.title, 88f, true, 1220f)
            words(canvas, card.address, 42f, false, 1334f)
            canvas.translate(120f, 120f)
            canvas.scale(PLATE / whole, PLATE / whole)
        }
        canvas.translate(QUIET.toFloat(), QUIET.toFloat())
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = bioInt(this@QrArt.color) ?: android.graphics.Color.BLACK }
        canvas.drawPath(PathParser.createPathFromPathData(squares), ink)
        for (box in boxes) canvas.drawRoundRect(RectF(box.x, box.y, box.x + box.side, box.y + box.side), box.round, box.round, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = bioInt(box.color) ?: android.graphics.Color.BLACK; if (box.line > 0) { style = Paint.Style.STROKE; strokeWidth = box.line } })
        middleFrame?.let { canvas.drawBitmap(middle!!, null, it, Paint(Paint.FILTER_BITMAP_FLAG)) }
        canvas.restore()
    }

    private fun words(canvas: Canvas, text: String, size: Float, isBold: Boolean, middle: Float) {
        val isArabic = text.any { it in '\u0600'..'\u06FF' }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bioInt(card!!.text) ?: android.graphics.Color.BLACK; typeface = face(isArabic, isBold); textSize = size; textAlign = Paint.Align.CENTER }
        paint.textSize = min(size, size * PLATE / max(1f, paint.measureText(text)))
        canvas.drawText(text, WIDE / 2, middle - (paint.ascent() + paint.descent()) / 2, paint)
    }

    fun bitmap(): Bitmap {
        val width = if (card == null) 1600 else 2400
        return createBitmap(width, (width / ratio).toInt()).also { draw(Canvas(it), width.toFloat()) }
    }

    /** For a print shop. The words are a picture, because a file has no fonts of its own and Kurdish needs the right one. */
    fun svg(): String {
        val whole = count + QUIET * 2
        fun picture(bitmap: Bitmap, frame: RectF): String {
            val data = "data:image/png;base64," + Base64.encodeToString(ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), Base64.NO_WRAP)
            return "<image x=\"${frame.left}\" y=\"${frame.top}\" width=\"${frame.width()}\" height=\"${frame.height()}\" href=\"$data\" xlink:href=\"$data\"/>"
        }
        val drawing = buildString {
            append("<path d=\"$squares\" fill=\"$color\"/>")
            for (box in boxes) append("<rect x=\"${box.x}\" y=\"${box.y}\" width=\"${box.side}\" height=\"${box.side}\" rx=\"${box.round}\" ").append(if (box.line > 0) "fill=\"none\" stroke=\"${box.color}\"/>" else "fill=\"${box.color}\"/>")
            middleFrame?.let { append(picture(middle!!, it)) }
        }
        fun open(wide: Int, high: Int, shownWide: Int, shownHigh: Int) = "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" viewBox=\"0 0 $wide $high\" width=\"$shownWide\" height=\"$shownHigh\">"
        if (card == null) return "${open(whole, whole, 1600, 1600)}<rect width=\"$whole\" height=\"$whole\" fill=\"#ffffff\"/><g transform=\"translate($QUIET $QUIET)\">$drawing</g></svg>"
        val lines = createBitmap(1920, 500).also { bitmap -> Canvas(bitmap).apply { scale(2f, 2f); translate(-120f, -1130f); words(this, card.title, 88f, true, 1220f); words(this, card.address, 42f, false, 1334f) } }
        val scale = PLATE / whole
        return "${open(1200, 1500, 1200, 1500)}<rect width=\"1200\" height=\"1500\" fill=\"${card.color}\"/><rect x=\"120\" y=\"120\" width=\"960\" height=\"960\" rx=\"72\" fill=\"#ffffff\"/>" +
            "<g transform=\"translate(${120 + QUIET * scale} ${120 + QUIET * scale}) scale($scale)\">$drawing</g>${picture(lines, RectF(120f, 1130f, 1080f, 1380f))}</svg>"
    }

    companion object {
        /** Empty squares around a code. Scanners need them. */
        private const val QUIET = 4
        private const val WIDE = 1200f
        private const val HIGH = 1500f
        private const val PLATE = 960f

        /** The text colour of the page on its card when it can be read there, else black or white. */
        fun textOn(card: String, text: String): String = when {
            !BioColors.isHex(card) -> INK
            BioColors.isHex(text) && BioColors.contrast(text, card) >= 4.5 -> text
            BioColors.contrast("#ffffff", card) > BioColors.contrast(INK, card) -> "#ffffff"
            else -> INK
        }
    }
}

// The small pictures of the links

private class IconPath(val lines: String, val stroke: Float, val color: String?, val isEvenOdd: Boolean, val moveX: Float, val moveY: Float)
private object LinkIcons {
    private var all: Map<String, ImageVector>? = null
    fun of(context: Context, name: String): ImageVector? = (all ?: read(context).also { all = it })[name]

    private fun read(context: Context): Map<String, ImageVector> {
        val whole = WorkspaceJson.parseToJsonElement(context.assets.open("link-icons.json").use { it.readBytes().decodeToString() }) as JsonObject
        return whole.mapValues { (name, parts) ->
            val paths = (parts as JsonArray).filterIsInstance<JsonObject>().map { part ->
                val move = (part["move"] as? JsonArray)?.map { it.jsonPrimitive.floatOrNull ?: 0f }
                IconPath(part.getValue("d").jsonPrimitive.contentOrNull.orEmpty(), part["line"]?.jsonPrimitive?.floatOrNull ?: 0f, part["colour"]?.jsonPrimitive?.contentOrNull, part["evenOdd"] != null, move?.getOrNull(0) ?: 0f, move?.getOrNull(1) ?: 0f)
            }
            ImageVector.Builder(name, 32.dp, 32.dp, 32f, 32f).apply {
                for (path in paths) {
                    addGroup(translationX = path.moveX, translationY = path.moveY)
                    val ink = SolidColor(path.color?.let { bioColor(it) } ?: Color.Black)
                    addPath(addPathNodes(path.lines), if (path.isEvenOdd) PathFillType.EvenOdd else PathFillType.NonZero, fill = if (path.stroke > 0) null else ink, stroke = if (path.stroke > 0) ink else null, strokeLineWidth = path.stroke, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
                    clearGroup()
                }
            }.build()
        }
    }
}

/** Turns the address of a page's picture into one that the phone can load. */
val LocalBioMedia = staticCompositionLocalOf<(String) -> String?> { { null } }

private val markPaths = listOf("M520.04 43.31v208.34L261.06 418.21 0 251.65V43.31l123.41 81.01v71.3l137.65 89.8 136.54-89.8v-71.3Z", "M397.6 0v124.32l-136.54 90.36-137.65-90.36V0l137.65 86.62Z")
private val markPicture: ImageVector by lazy { ImageVector.Builder("Viola", 24.dp, 19.3.dp, 520.04f, 418.21f).apply { for (path in markPaths) addPath(addPathNodes(path), fill = SolidColor(Color.Black)) }.build() }
@Composable internal fun ViolaMark(modifier: Modifier, color: Color) = Image(rememberVectorPainter(markPicture), null, modifier, colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color))

/** The picture of a link as visitors see it: one of the built-in ones, or an own picture. */
@Composable
fun LinkIcon(name: String, color: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val drawn = remember(name) { if (name in BioLink.icons) LinkIcons.of(context, name) else null }
    if (drawn != null) Image(rememberVectorPainter(drawn), null, modifier, colorFilter = if (name == "google") null else androidx.compose.ui.graphics.ColorFilter.tint(color))
    else if (name.isNotEmpty()) AsyncImage(LocalBioMedia.current(name), null, modifier, contentScale = if (Regex("\\.(png|svg)(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(name)) ContentScale.Fit else ContentScale.Crop)
    else Text("•", modifier, color = color)
}
