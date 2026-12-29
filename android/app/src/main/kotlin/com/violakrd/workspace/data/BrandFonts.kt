package com.violakrd.workspace.data

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.violakrd.workspace.core.WorkspaceHttp
import com.violakrd.workspace.ui.theme.Brand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException

/** One weight of the brand: a Latin file, and a Kurdish file for the letters that the first one does not have. */
@RequiresApi(29)
private data class Letters(val latin: File, val arabic: File, override val weight: FontWeight) : AndroidFont(FontLoadingStrategy.Blocking, Loader, FontVariation.Settings()) {
    override val style = FontStyle.Normal

    private object Loader : TypefaceLoader {
        override fun loadBlocking(context: Context, font: AndroidFont): Typeface? = try {
            val letters = font as Letters
            fun family(file: File) = android.graphics.fonts.FontFamily.Builder(android.graphics.fonts.Font.Builder(file).build()).build()
            Typeface.CustomFallbackBuilder(family(letters.latin)).addCustomFallback(family(letters.arabic)).build()
        } catch (_: IOException) { null }
        override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? = loadBlocking(context, font)
    }
}

/**
 * The brand's fonts are not in this public repository. The app gets them once from the website it belongs to and keeps
 * them; until then the phone's own fonts stand in.
 */
class BrandFonts(private val context: Context, private val http: WorkspaceHttp) {
    private val folder = context.noBackupFilesDir.resolve("fonts")
    private val latin = listOf(
        "ViolaEng-Light" to FontWeight.Light, "ViolaEng-Regular" to FontWeight.Normal, "ViolaEng-Medium" to FontWeight.Medium,
        "ViolaEng-SemiBold" to FontWeight.SemiBold, "ViolaEng-Bold" to FontWeight.Bold,
    )
    private val arabic = listOf("ViolaKrd-Regular" to FontWeight.Normal, "ViolaKrd-Bold" to FontWeight.Bold)

    var brand: Brand by mutableStateOf(read())
        private set

    private fun read() = Brand(if (Build.VERSION.SDK_INT >= 29) both() else family(latin), family(arabic))

    /** The Latin letters with the Kurdish ones behind them, so a field or a button never falls back to the phone's own Arabic font. */
    @RequiresApi(29)
    private fun both(): FontFamily {
        fun files(all: List<Pair<String, FontWeight>>) = all.map { (name, weight) -> folder.resolve("$name.ttf") to weight }
        val first = files(latin); val second = files(arabic)
        if ((first + second).any { !it.first.exists() }) return family(latin)
        return FontFamily(first.map { (file, weight) -> Letters(file, second.last { it.second <= weight || it == second[0] }.first, weight) })
    }

    private fun family(files: List<Pair<String, FontWeight>>): FontFamily {
        val here = files.map { (name, weight) -> folder.resolve("$name.ttf") to weight }
        return if (here.all { it.first.exists() }) FontFamily(here.map { (file, weight) -> Font(file, weight) }) else FontFamily.Default
    }

    /** For drawing on paper. */
    fun typeface(isArabic: Boolean, isBold: Boolean): Typeface {
        val file = folder.resolve((if (isArabic) "ViolaKrd" else "ViolaEng") + (if (isBold) "-Bold" else "-Regular") + ".ttf")
        return if (file.exists()) Typeface.createFromFile(file) else if (isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    /** An own font of a Bio Link page, for its preview. Null when this phone cannot read it. */
    suspend fun ofPage(address: String): FontFamily? = withContext(Dispatchers.IO) {
        try {
            val file = File(context.cacheDir, "opened/bio-fonts/${address.hashCode().toUInt()}.ttf")
            if (!file.exists()) http.client.newCall(Request.Builder().url(address).build()).execute().use { answer ->
                val bytes = answer.body.bytes()
                if (!answer.isSuccessful || !isFont(bytes)) return@withContext null
                file.parentFile?.mkdirs()
                file.writeBytes(bytes)
            }
            FontFamily(Typeface.createFromFile(file))
        } catch (_: IOException) { null } catch (_: RuntimeException) { null }
    }

    suspend fun fetchMissing() {
        val missing = (latin + arabic).map { it.first }.filter { !folder.resolve("$it.ttf").exists() }
        if (missing.isEmpty()) return
        withContext(Dispatchers.IO) { folder.mkdirs(); missing.forEach(::fetch) }
        brand = read()
    }

    private fun fetch(name: String) {
        val address = http.resolve("/fonts/$name.ttf") ?: return
        try {
            http.client.newCall(Request.Builder().url(address).build()).execute().use { answer ->
                val bytes = answer.body.bytes()
                // The host's check page would arrive here as a web page, and a broken font crashes every text.
                if (!answer.isSuccessful || !isFont(bytes)) return
                val fresh = folder.resolve("$name.part")
                fresh.writeBytes(bytes)
                fresh.renameTo(folder.resolve("$name.ttf"))
            }
        } catch (_: IOException) {
            // The next start tries again.
        }
    }

    private fun isFont(bytes: ByteArray): Boolean {
        val start = bytes.take(4)
        return bytes.size > 10_000 && (start == listOf<Byte>(0, 1, 0, 0) || start == "OTTO".encodeToByteArray().toList() || start == "true".encodeToByteArray().toList())
    }
}
