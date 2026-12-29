package com.violakrd.workspace.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.WINTER_MELODY_RATE
import com.violakrd.workspace.core.winterMelody
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The soft bells of Snow Mode. They start only after a touch, rest while the app is away and stop for any other sound. */
@Stable
class WinterMusic(context: Context) {
    enum class State(val words: String) {
        Off("Soft winter bells · tap to play"), Starting("Starting music…"), Playing("Playing softly · tap to turn off"),
        Paused("Music paused · tap to turn off"), Failed("Music could not start · tap to retry");

        val isOn: Boolean get() = this == Starting || this == Playing || this == Paused
    }

    var state: State by mutableStateOf(State.Off)
        private set
    private val sounds = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var track: AudioTrack? = null
    private val others = AudioManager.OnAudioFocusChangeListener { change -> if (change < 0) stop() }

    suspend fun start() {
        if (state.isOn) return
        state = State.Starting
        try {
            val melody = withContext(Dispatchers.Default) { winterMelody() }
            // Turned off again while the melody was worked out.
            if (state != State.Starting) return
            @Suppress("DEPRECATION")
            val isOurs = sounds.requestAudioFocus(others, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!isOurs) { state = State.Failed; return }
            track = AudioTrack(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(WINTER_MELODY_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                melody.size * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE,
            ).apply {
                write(melody, 0, melody.size)
                setLoopPoints(0, melody.size, -1)
                setVolume(0.7f)
                play()
            }
            state = State.Playing
        } catch (stopped: CancellationException) {
            stop()
            throw stopped
        } catch (_: Exception) {
            stop()
            state = State.Failed
        }
    }

    fun stop() {
        track?.release()
        track = null
        @Suppress("DEPRECATION")
        sounds.abandonAudioFocus(others)
        state = State.Off
    }

    fun rest() {
        if (state != State.Playing) return
        track?.pause()
        state = State.Paused
    }

    fun goOn() {
        if (state != State.Paused) return
        track?.play()
        state = State.Playing
    }
}
