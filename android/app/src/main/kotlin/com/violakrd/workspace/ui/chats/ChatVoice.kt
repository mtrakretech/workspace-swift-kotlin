package com.violakrd.workspace.ui.chats

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.compose.runtime.*
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.violakrd.workspace.core.ChatMedia
import com.violakrd.workspace.ui.planning.picture
import java.io.File
import java.util.UUID
import kotlin.math.log10
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient

/** Plays one voice message at a time. */
@Stable
@OptIn(UnstableApi::class)
internal class ChatPlayer(private val context: Context, private val client: OkHttpClient, private val scope: CoroutineScope, private val resolve: (String) -> String?, private val onProblem: () -> Unit) {
    var playing: String? by mutableStateOf(null)
        private set
    var isPaused by mutableStateOf(false)
        private set
    var part by mutableFloatStateOf(0f)
        private set
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** How fast voice messages are played. It stays for the next one. */
    var rate by mutableFloatStateOf(store.getFloat(RATE, 1f).takeIf { it in rates } ?: 1f)
        private set
    private var player: ExoPlayer? = null
    private var clock: Job? = null

    fun press(media: ChatMedia) {
        val now = player
        if (playing == media.id && now != null) {
            if (isPaused) now.play() else now.pause()
            isPaused = !isPaused
            return
        }
        stop()
        val address = if (media.isHere) media.address else resolve(media.address) ?: return onProblem()
        val made = ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true).setHandleAudioBecomingNoisy(true).build()
        made.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) stop() }
            override fun onPlayerError(error: PlaybackException) { stop(); onProblem() }
            // A call, or the headphones were pulled out.
            override fun onPlayWhenReadyChanged(plays: Boolean, reason: Int) { if (player === made) isPaused = !plays }
        })
        player = made; playing = media.id; isPaused = false; part = 0f
        // Music is always heard as it was made.
        if (media.kind == ChatMedia.Kind.Voice) made.setPlaybackSpeed(rate)
        made.setMediaItem(MediaItem.fromUri(address)); made.playWhenReady = true; made.prepare()
        clock = scope.launch { while (true) { part = if (made.duration > 0) (made.currentPosition.toFloat() / made.duration).coerceIn(0f, 1f) else 0f; delay(50) } }
    }

    /** From 1× to 1.5× to 2× and back. */
    fun nextRate() {
        rate = rates[(rates.indexOf(rate) + 1) % rates.size]
        store.edit().putFloat(RATE, rate).apply()
        player?.setPlaybackSpeed(rate)
    }

    fun seek(to: Float) { val now = player ?: return; if (now.duration > 0) { now.seekTo((now.duration * to.coerceIn(0f, .99f)).toLong()); part = to } }

    fun stop() {
        clock?.cancel(); clock = null
        val old = player; player = null
        old?.release()
        playing = null; isPaused = false; part = 0f
    }

    private companion object { const val RATE = "chat-voice-rate"; val rates = listOf(1f, 1.5f, 2f) }
}

/** Takes up a voice message. Waking the microphone takes the phone a moment, so that happens beside the screen and one after the other. */
@Stable
internal class ChatRecorder(private val context: Context, private val scope: CoroutineScope) {
    /** True from the touch on, also while the microphone is still waking up. */
    var isOn by mutableStateOf(false)
        private set
    var seconds by mutableDoubleStateOf(0.0)
        private set
    var loudness by mutableFloatStateOf(0f)
        private set
    private var clock: Job? = null
    private var wave = mutableListOf<Int>()
    private val beside = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val turn = Mutex()
    // Touched only while it is one's turn.
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    @Volatile private var from = 0L
    private val sound = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focus: Any? = null

    /** `onFail` is told when the phone does not let it record now. */
    fun start(onFail: () -> Unit) {
        if (isOn) return
        isOn = true; seconds = 0.0; loudness = 0f
        val wave = mutableListOf<Int>().also { wave = it }
        clock = scope.launch {
            val made = withContext(beside.coroutineContext) { turn.withLock { wake() } }
            if (made == null) { isOn = false; onFail(); return@launch }
            while (true) {
                delay(80)
                val level = runCatching { made.maxAmplitude }.getOrDefault(0)
                loudness = if (level <= 0) 0f else ((20 * log10(level / 32767f) + 50) / 50).coerceIn(0f, 1f)
                seconds = (System.nanoTime() - from) / 1e9
                wave += (loudness * 100).toInt()
            }
        }
    }

    private fun wake(): MediaRecorder? {
        val into = ChatFiles.new(context, "voice.m4a")
        @Suppress("DEPRECATION") val made = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            made.setAudioSource(MediaRecorder.AudioSource.MIC)
            made.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            made.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            made.setAudioChannels(1); made.setAudioSamplingRate(24_000); made.setAudioEncodingBitRate(32_000)
            made.setOutputFile(into.path)
            made.prepare(); quiet(true); made.start()
        } catch (_: Exception) { made.release(); quiet(false); into.delete(); return null }
        recorder = made; file = into; from = System.nanoTime()
        return made
    }

    /** The message, or nothing when it was thrown away or there is nothing to hear in it. Also after the screen is gone nothing goes on recording. */
    fun finish(keeps: Boolean, then: (ChatMedia?) -> Unit = {}) {
        if (!isOn) return
        clock?.cancel(); clock = null; isOn = false; loudness = 0f
        val bars = small(wave, 42)
        val end = beside.async { turn.withLock { rest(keeps, bars) } }
        scope.launch { then(end.await()) }
    }

    private fun rest(keeps: Boolean, bars: List<Int>): ChatMedia? {
        val made = recorder ?: return null
        val into = file
        recorder = null; file = null
        val length = (System.nanoTime() - from) / 1e9
        // Stopped right after its start it throws, and there is nothing in the file.
        val isWhole = runCatching { made.stop() }.isSuccess
        made.release(); quiet(false)
        if (!keeps || !isWhole || into == null || length < .3) { into?.delete(); return null }
        return ChatMedia(kind = ChatMedia.Kind.Voice, address = ChatFiles.address(into), name = "voice.m4a", bytes = into.length(), seconds = length, wave = bars)
    }

    /** Music of another app rests while somebody speaks. */
    @Suppress("DEPRECATION")
    private fun quiet(isOn: Boolean) {
        if (Build.VERSION.SDK_INT >= 26) {
            if (isOn) focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).build().also { sound.requestAudioFocus(it) }
            else (focus as? AudioFocusRequest)?.let { sound.abandonAudioFocusRequest(it); focus = null }
        } else if (isOn) sound.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) else sound.abandonAudioFocus(null)
    }

    companion object {
        /** The loudness in as many bars as fit into a message. */
        fun small(wave: List<Int>, bars: Int): List<Int> = List(bars) { if (wave.isEmpty()) 0 else wave[minOf(wave.lastIndex, it * wave.size / bars)] }
    }
}

/** Files that wait on this phone until they are sent. */
internal object ChatFiles {
    fun new(context: Context, name: String): File {
        val folder = File(context.cacheDir, "chat/${UUID.randomUUID()}").apply { mkdirs() }
        return File(folder, name.replace(Regex("[/\\\\\\p{Cntrl}]"), "_").trim('.', ' ').ifEmpty { "file" }.takeLast(120))
    }
    fun address(file: File): String = Uri.fromFile(file).toString()

    /** What was sent or left behind goes away after a week. */
    fun clear(context: Context) {
        val old = System.currentTimeMillis() - 7 * 24 * 3_600_000L
        File(context.cacheDir, "chat").listFiles()?.filter { it.lastModified() < old }?.forEach { it.deleteRecursively() }
    }

    private fun photo(picture: Bitmap, context: Context): ChatMedia {
        val file = new(context, "photo.jpg")
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 86, it) }
        return ChatMedia(kind = ChatMedia.Kind.Photo, address = address(file), name = "photo.jpg", bytes = file.length(), width = picture.width, height = picture.height)
    }

    suspend fun photo(from: Uri, context: Context, most: Int = 2400): ChatMedia? = withContext(Dispatchers.IO) {
        runCatching { context.picture(from, most)?.let { photo(it, context) } }.getOrNull()
    }

    /** The first picture of a film that was chosen. */
    suspend fun still(from: Uri, context: Context): Bitmap? = withContext(Dispatchers.IO) {
        val film = MediaMetadataRetriever()
        try { film.setDataSource(context, from); film.getFrameAtTime(0)?.let { Bitmap.createScaledBitmap(it, 420, 420 * it.height / it.width, true) } } catch (_: Exception) { null } finally { runCatching { film.release() } }
    }

    suspend fun film(from: Uri, context: Context): ChatMedia? = withContext(Dispatchers.IO) {
        val file = copy(from, context) ?: return@withContext null
        val film = MediaMetadataRetriever()
        try {
            film.setDataSource(file.path)
            val seconds = (film.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000.0
            val still = film.getFrameAtTime(0) ?: return@withContext null
            val scale = minOf(1f, 1200f / maxOf(still.width, still.height))
            val small = if (scale < 1) Bitmap.createScaledBitmap(still, (still.width * scale).toInt(), (still.height * scale).toInt(), true) else still
            val picture = new(context, "still.jpg").also { to -> to.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 80, it) } }
            ChatMedia(kind = ChatMedia.Kind.Video, address = address(file), preview = address(picture), name = file.name, bytes = file.length(), width = small.width, height = small.height, seconds = seconds)
        } catch (_: Exception) { null } finally { runCatching { film.release() } }
    }

    /** A file that was chosen, copied to where the app may read it later. */
    suspend fun file(from: Uri, context: Context): ChatMedia? = withContext(Dispatchers.IO) {
        val file = copy(from, context) ?: return@withContext null
        val isSound = file.extension.lowercase() in setOf("mp3", "m4a", "wav", "aac", "flac")
        ChatMedia(kind = if (isSound) ChatMedia.Kind.Music else ChatMedia.Kind.File, address = address(file), name = file.name, bytes = file.length())
    }

    private fun copy(from: Uri, context: Context): File? = runCatching {
        val name = context.contentResolver.query(from, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: from.lastPathSegment ?: "file"
        val file = new(context, name)
        context.contentResolver.openInputStream(from)!!.use { given -> file.outputStream().use { given.copyTo(it) } }
        file.takeIf { it.length() > 0 }
    }.getOrNull()
}
