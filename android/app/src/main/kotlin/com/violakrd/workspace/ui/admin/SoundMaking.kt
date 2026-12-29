package com.violakrd.workspace.ui.admin

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.violakrd.workspace.core.SoundWave
import com.violakrd.workspace.core.Upload
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** The first 29 seconds of a sound file, as the server and both kinds of phone take it. Null when this phone cannot read it. */
internal suspend fun Context.alertSound(address: Uri): Upload? = withContext(Dispatchers.Default) {
    val reader = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        reader.setDataSource(this@alertSound, address, null)
        val track = (0 until reader.trackCount).firstOrNull { reader.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: return@withContext null
        reader.selectTrack(track)
        val format = reader.getTrackFormat(track)
        // Ordinary 16-bit points, also from a file that holds finer ones.
        if (android.os.Build.VERSION.SDK_INT >= 24) format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
        decoder.configure(format, null, null, 0)
        decoder.start()
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val parts = mutableListOf<ShortArray>()
        var count = 0L
        val about = MediaCodec.BufferInfo()
        var allRead = false
        while (true) {
            coroutineContext.ensureActive()
            if (!allRead) decoder.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { place ->
                val size = reader.readSampleData(decoder.getInputBuffer(place)!!, 0)
                if (size < 0) { allRead = true; decoder.queueInputBuffer(place, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
                else { decoder.queueInputBuffer(place, 0, size, reader.sampleTime, 0); reader.advance() }
            }
            val place = decoder.dequeueOutputBuffer(about, 10_000)
            if (place == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) decoder.outputFormat.let {
                rate = it.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = it.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (it.containsKey(MediaFormat.KEY_PCM_ENCODING) && it.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT) return@withContext null
            }
            if (place < 0) continue
            val points = decoder.getOutputBuffer(place)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
            parts += ShortArray(points.remaining()).also(points::get)
            count += parts.last().size
            decoder.releaseOutputBuffer(place, false)
            if (about.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || count >= SoundWave.MOST_SECONDS.toLong() * rate * channels) break
        }
        if (count < channels) return@withContext null
        val all = ShortArray(count.toInt())
        var at = 0
        for (part in parts) { part.copyInto(all, at); at += part.size }
        val wave = SoundWave.wav(all, channels, rate)
        Upload("sound.wav", "audio/wav", wave.size.toLong()) { wave.inputStream() }
    } catch (_: java.io.IOException) {
        null
    } catch (_: IllegalStateException) {
        // A codec says it this way when a file is broken.
        null
    } catch (_: IllegalArgumentException) {
        null
    } finally {
        codec?.release()
        reader.release()
    }
}
