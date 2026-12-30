package com.violakrd.workspace.ui.tools

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.SiteAddress
import com.violakrd.workspace.core.SiteIconFinder
import com.violakrd.workspace.core.SiteReader
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** The icons of the saved websites. They stay in memory only, because they tell which services the team uses, and go when the lock closes. */
class SiteIcons(private val scope: CoroutineScope, private val reader: SiteReader = SiteReader()) {
    private val found = mutableMapOf<String, Deferred<ImageBitmap?>>()
    private val few = Semaphore(4)

    /** Null when the site has none. Without a connection the next look asks again. */
    suspend fun icon(url: String): ImageBitmap? {
        val site = SiteAddress.origin(url) ?: return null
        return found.getOrPut(site.toString()) {
            scope.async(Dispatchers.Default) {
                few.withPermit {
                    try { SiteIconFinder(::side) { file, kind -> reader.read(file, kind, site) }.icon(site)?.let(::bitmap) }
                    catch (_: java.io.IOException) { withContext(Dispatchers.Main.immediate) { found.remove(site.toString()) }; null }
                }
            }
        }.await()
    }

    fun forget() {
        found.values.forEach { it.cancel() }
        found.clear()
    }

    private companion object {
        private fun measured(data: ByteArray) = BitmapFactory.Options().apply { inJustDecodeBounds = true; BitmapFactory.decodeByteArray(data, 0, data.size, this) }
        fun side(data: ByteArray): Int? = measured(data).let { minOf(it.outWidth, it.outHeight) }.takeIf { it > 0 }

        /** Never larger than its place needs: a site could name a picture of ten thousand points. */
        fun bitmap(data: ByteArray): ImageBitmap? {
            val size = measured(data)
            val options = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((minOf(size.outWidth, size.outHeight) / IconSide).coerceAtLeast(1)) }
            return BitmapFactory.decodeByteArray(data, 0, data.size, options)?.takeIf { it.width <= 2048 && it.height <= 2048 }?.asImageBitmap()
        }
        const val IconSide = 160
    }
}

val LocalSiteIcons = staticCompositionLocalOf<SiteIcons?> { null }

/** The service's own icon, or its first letter while there is none. */
@Composable
fun ServiceIcon(url: String, name: String, size: Dp = 46.dp) {
    val icons = LocalSiteIcons.current
    val icon by produceState<ImageBitmap?>(null, url, icons) { value = if (icons == null || url.isEmpty()) null else icons.icon(url) }
    Box(Modifier.size(size).clip(RoundedCornerShape(28)).background(Viola.inset), Alignment.Center) {
        val picture = icon
        if (picture == null) Words(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = Viola.cream)
        else {
            // A small one stays small, so it is never blurred. White under it, as most are drawn for a light page.
            val isSharp = minOf(picture.width, picture.height) >= 96
            Box(Modifier.matchParentSize().background(Color.White))
            Image(picture, null, if (isSharp) Modifier.matchParentSize() else Modifier.size(size * 0.55f), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
        }
    }
}
