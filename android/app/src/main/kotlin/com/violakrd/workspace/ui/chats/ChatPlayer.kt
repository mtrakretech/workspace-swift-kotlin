package com.violakrd.workspace.ui.chats

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.compose.runtime.*
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.violakrd.workspace.MainActivity
import com.violakrd.workspace.core.ChatMedia
import com.violakrd.workspace.ui.parts.isLost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Plays one voice message or song at a time. There is one player for all chats: it goes on when the chat is left or the phone
 * is locked, and stops when a recording starts or somebody signs out.
 */
@Stable
@OptIn(UnstableApi::class)
internal class ChatPlayer(
    private val context: Context, private val source: DataSource.Factory, private val scope: CoroutineScope,
    /** Where a sound is read from: this phone, or the server while it comes. */
    private val resolve: (Track) -> String?, private val onRest: () -> Unit = {},
    /** The desk knows whose message it is and which voice message comes after it. */
    private val about: (ChatMedia) -> Track = { Track(it, it.name.orEmpty()) }, private val next: (Track) -> Track? = { null }, 
    /** With the sound when the server did not give it, and without when it cannot be played. */
    private val onProblem: (Track?) -> Unit,
) {
    /** What is heard, and where it stands. The title is who sent the voice message, or the name of the song. */
    @Immutable
    data class Track(val media: ChatMedia, val title: String, val chat: String? = null, val message: String? = null)

    var track: Track? by mutableStateOf(null)
        private set
    val playing: String? get() = track?.media?.id
    var isPaused by mutableStateOf(false)
        private set
    /** The sound is still on its way to this phone. */
    var isLoading by mutableStateOf(false)
        private set
    /** From 0 to 1. It changes all the time, so only drawings should read it. */
    var part by mutableFloatStateOf(0f)
        private set
    /** In seconds. */
    var length by mutableDoubleStateOf(0.0)
        private set
    /** Whole seconds, for the words beside it. */
    val seconds: Int by derivedStateOf { (part * length).toInt() }

    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** How fast voice messages are played. It stays for the next one. */
    var rate by mutableFloatStateOf(store.getFloat(RATE, 1f).takeIf { it in rates } ?: 1f)
        private set
    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private var clock: Job? = null
    private var isSeeking = false
    /** Where a finger put it while the sound was still on its way. */
    private var wanted: Float? = null

    fun press(media: ChatMedia) {
        if (playing != media.id) return play(about(media))
        if (isPaused) resume() else pause()
    }
    fun pause() { player?.pause() }
    fun resume() { player?.play() }

    /** Starts at a place of it, from 0 to 1. */
    fun play(media: ChatMedia, from: Float) { play(about(media)); if (track != null && from > .02f) { part = from; wanted = from } }

    fun play(track: Track) {
        val media = track.media
        val address = resolve(track) ?: return onProblem(track)
        val now = player ?: make()
        this.track = track; isPaused = false; isLoading = true; isSeeking = false; wanted = null; part = 0f; length = media.seconds ?: 0.0
        val isVoice = media.kind == ChatMedia.Kind.Voice
        now.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(if (isVoice) C.AUDIO_CONTENT_TYPE_SPEECH else C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        // Music is always heard as it was made.
        now.setPlaybackSpeed(if (isVoice) rate else 1f)
        val words = MediaMetadata.Builder().setTitle(track.title).setArtist(if (isVoice) "Voice message" else "Viola").build()
        now.setMediaItem(MediaItem.Builder().setUri(address).setMediaId(media.id).setMediaMetadata(words).build())
        now.prepare(); now.play()
        SoundService.show(context, session)
        if (clock == null) clock = scope.launch { while (true) { follow(); delay(if (isPaused) 200 else 33) } }
    }

    private fun follow() {
        val now = player ?: return
        if (now.duration <= 0) return
        length = now.duration / 1000.0
        wanted?.let { wanted = null; seek(it) }
        if (!isSeeking && !isPaused && now.playbackState == Player.STATE_READY) part = (now.currentPosition.toFloat() / now.duration).coerceIn(0f, 1f)
    }

    private fun make(): ExoPlayer {
        val made = ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(source)).setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build()
        made.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { isLoading = state == Player.STATE_BUFFERING; if (state == Player.STATE_ENDED) ended() }
            override fun onPlayerError(error: PlaybackException) { val lost = track.takeIf { error.isLost }; stop(); onProblem(lost) }
            // Also a call, another app that plays, or headphones that were pulled out.
            override fun onPlayWhenReadyChanged(plays: Boolean, reason: Int) { if (player === made) isPaused = !plays }
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) { if (reason == Player.DISCONTINUITY_REASON_SEEK && !isSeeking && made.duration > 0) part = (new.positionMs.toFloat() / made.duration).coerceIn(0f, 1f) }
        })
        player = made
        // The keys on the lock screen and the headphones. Where the phone cannot have them, the sound plays all the same.
        session = runCatching {
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            MediaSession.Builder(context, made).setId("chats").setSessionActivity(open).build()
        }.getOrNull()
        return made
    }

    /** After a voice message the next one plays by itself. */
    private fun ended() { val after = track?.let(next); if (after != null) play(after) else stop() }

    /** From 1× to 1.5× to 2× and back. */
    fun nextRate() {
        rate = rates[(rates.indexOf(rate) + 1) % rates.size]
        store.edit().putFloat(RATE, rate).apply()
        if (track?.media?.kind == ChatMedia.Kind.Voice) player?.setPlaybackSpeed(rate)
    }

    /** A finger is on it: the picture follows it, and the sound moves when it is lifted. */
    fun drag(to: Float) { isSeeking = true; part = to.coerceIn(0f, 1f) }
    fun seek(to: Float) {
        part = to.coerceIn(0f, 1f)
        player?.let { if (it.duration > 0) it.seekTo((it.duration * part.coerceAtMost(.995f)).toLong()) else wanted = part }
        isSeeking = false
    }

    fun stop() {
        clock?.cancel(); clock = null
        val old = player; player = null
        SoundService.hide(session)
        session?.release(); session = null
        old?.release()
        onRest()
        track = null; isPaused = false; isLoading = false; isSeeking = false; part = 0f; length = 0.0
    }

    private companion object { const val RATE = "chat-voice-rate"; val rates = listOf(1f, 1.5f, 2f) }
}

/** Keeps the app awake while something is heard, and puts the player into the phone's own notification and lock screen. */
@OptIn(UnstableApi::class)
class SoundService : MediaSessionService() {
    override fun onCreate() { super.onCreate(); running = this; waiting?.let(::addSession) }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int { waiting?.let { if (!isSessionAdded(it)) addSession(it) }; super.onStartCommand(intent, flags, startId); return START_NOT_STICKY }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = waiting
    // The app was swiped away: it is quiet then.
    override fun onTaskRemoved(rootIntent: Intent?) { waiting?.player?.pause(); stopSelf() }
    override fun onDestroy() { running = null; super.onDestroy() }

    companion object {
        private var waiting: MediaSession? = null
        private var running: SoundService? = null

        fun show(context: Context, session: MediaSession?) {
            waiting = session ?: return
            val now = running
            // Something is played by a finger on the screen, so the phone lets it start. If not, the sound plays as long as the app is open.
            if (now == null) runCatching { context.startService(Intent(context, SoundService::class.java)) } else if (!now.isSessionAdded(session)) now.addSession(session)
        }
        fun hide(session: MediaSession?) {
            session ?: return
            if (waiting === session) waiting = null
            running?.let { if (it.isSessionAdded(session)) it.removeSession(session); it.stopSelf() }
        }
    }
}
