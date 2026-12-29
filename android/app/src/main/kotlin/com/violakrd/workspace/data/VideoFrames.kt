package com.violakrd.workspace.data

import android.media.MediaMetadataRetriever
import android.os.Build
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The beginning of a film on our own site, as a picture. */
data class VideoFrame(val address: String)

/** Asks the server only for the part of the film that holds the picture. */
class VideoFrames(private val cookies: CookieJar, private val userAgent: String) : Fetcher.Factory<VideoFrame> {
    private val atOnce = Semaphore(2)

    override fun create(data: VideoFrame, options: Options, imageLoader: ImageLoader): Fetcher = Fetcher { atOnce.withPermit { withContext(Dispatchers.IO) { read(data) } } }

    private fun read(frame: VideoFrame): FetchResult? {
        val address = frame.address.toHttpUrlOrNull() ?: return null
        val session = cookies.loadForRequest(address).joinToString("; ") { "${it.name}=${it.value}" }
        val film = MediaMetadataRetriever()
        return try {
            film.setDataSource(frame.address, mapOf("Cookie" to session, "User-Agent" to userAgent))
            val picture = if (Build.VERSION.SDK_INT >= 27) film.getScaledFrameAtTime(100_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 480) else film.getFrameAtTime(100_000)
            picture?.let { ImageFetchResult(it.asImage(), isSampled = true, DataSource.NETWORK) }
        } catch (_: RuntimeException) {
            // The film's own mark stays in the place of the picture.
            null
        } finally {
            runCatching { film.release() }
        }
    }

    object Name : Keyer<VideoFrame> { override fun key(data: VideoFrame, options: Options): String = "frame ${data.address}" }
}
