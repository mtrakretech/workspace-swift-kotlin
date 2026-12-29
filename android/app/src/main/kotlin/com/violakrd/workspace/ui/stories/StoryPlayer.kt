package com.violakrd.workspace.ui.stories

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.violakrd.workspace.core.StoryView
import okhttp3.OkHttpClient
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Tall pictures fill a phone's screen, their sides trimmed a little. Wide ones, and all of them on a wide screen, are shown whole. */
internal object StoryFit : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        val across = dstSize.width / srcSize.width; val down = dstSize.height / srcSize.height
        val scale = if (StoryView.fills(srcSize.width / srcSize.height, dstSize.width / dstSize.height)) max(across, down) else min(across, down)
        return ScaleFactor(scale, scale)
    }
}

/** The same for a film, which has no size of its own in Compose. */
internal fun Modifier.storyFit(ratio: Float): Modifier = clipToBounds().layout { item, limits ->
    val room = Size(limits.maxWidth.toFloat(), limits.maxHeight.toFloat())
    val scale = StoryFit.computeScaleFactor(Size(ratio, 1f), room).scaleX
    val placed = item.measure(Constraints.fixed((ratio * scale).roundToInt(), scale.roundToInt()))
    layout(limits.maxWidth, limits.maxHeight) { placed.place((limits.maxWidth - placed.width) / 2, (limits.maxHeight - placed.height) / 2) }
}

/** One player for all stories: the film, or the sound beside a photo or words. It is made when the first story needs it. */
@Stable
@OptIn(UnstableApi::class)
internal class StoryPlayer(private val context: Context, private val client: OkHttpClient) : Player.Listener {
    var player: ExoPlayer? by mutableStateOf(null)
        private set
    /** What it was last asked to play. */
    private var address: String? = null
    var isReady by mutableStateOf(false)
        private set
    /** The film has really drawn something, so the still picture above it can go. */
    var isDrawn by mutableStateOf(false)
        private set
    var hasEnded by mutableStateOf(false)
        private set
    var hasFailed by mutableStateOf(false)
        private set
    var ratio by mutableFloatStateOf(9f / 16)
        private set
    val isRunning: Boolean get() = player?.isPlaying == true
    val isWaiting: Boolean get() = player?.playbackState == Player.STATE_BUFFERING
    val share: Float get() = player?.let { if (it.duration > 0) (it.currentPosition / it.duration.toFloat()).coerceIn(0f, 1f) else 0f } ?: 0f
    val position: Long get() = player?.currentPosition ?: 0

    /** [from] and [until] cut a part out of it, in milliseconds. */
    fun show(next: String?, loops: Boolean = false, from: Long = 0, until: Long? = null) {
        val key = next?.let { "$it $from $until" }
        if (key == address) return
        address = key
        isReady = false; isDrawn = false; hasEnded = false; hasFailed = false
        if (next == null) { player?.stop(); player?.clearMediaItems(); return }
        val now = player ?: ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).build().also { it.addListener(this); player = it }
        val cut = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from).apply { if (until != null) setEndPositionMs(until) }.build()
        now.setMediaItem(MediaItem.Builder().setUri(next).setClippingConfiguration(cut).build())
        now.repeatMode = if (loops) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        now.prepare()
    }

    fun play(plays: Boolean) { player?.playWhenReady = plays }
    fun seek(milliseconds: Long) { player?.seekTo(milliseconds) }
    fun volume(share: Float) { player?.volume = share }

    fun release() { player?.release(); player = null; address = null }

    override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) isReady = true; hasEnded = state == Player.STATE_ENDED }
    override fun onRenderedFirstFrame() { isDrawn = true }
    override fun onPlayerError(error: PlaybackException) { hasFailed = true }
    override fun onVideoSizeChanged(size: VideoSize) { if (size.width > 0 && size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height }
}

/** A texture and not a window of its own, so the film turns with the cube and grows under two fingers. */
@OptIn(UnstableApi::class)
@Composable
internal fun Film(player: StoryPlayer, modifier: Modifier = Modifier) {
    val now = player.player ?: return
    PlayerSurface(now, modifier.fillMaxSize().storyFit(player.ratio), SURFACE_TYPE_TEXTURE_VIEW)
}
