package com.violakrd.workspace.ui.parts

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.PlayerSurface
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient

/** A film or a sound of our own site. It starts by itself, rests when the app is left, and ends with the screen. */
@OptIn(UnstableApi::class)
@Composable
fun Player(address: String, client: OkHttpClient, isFilm: Boolean, name: String, onOutside: () -> Unit) {
    val context = LocalContext.current
    val player = remember(address) {
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(client)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(if (isFilm) C.AUDIO_CONTENT_TYPE_MOVIE else C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).build().apply { setMediaItem(MediaItem.fromUri(address)); playWhenReady = true; prepare() }
    }
    var isPlaying by remember(player) { mutableStateOf(false) }
    var isWaiting by remember(player) { mutableStateOf(true) }
    var failed by remember(player) { mutableStateOf(false) }
    var shape by remember(player) { mutableFloatStateOf(16f / 9f) }
    var at by remember(player) { mutableLongStateOf(0) }
    var length by remember(player) { mutableLongStateOf(0) }
    var showsControls by remember(player) { mutableStateOf(true) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(now: Boolean) { isPlaying = now }
            override fun onPlaybackStateChanged(state: Int) { isWaiting = state == Player.STATE_BUFFERING; length = player.duration.coerceAtLeast(0) }
            override fun onPlayerError(error: PlaybackException) { failed = true }
            override fun onVideoSizeChanged(size: VideoSize) { if (size.width > 0 && size.height > 0) shape = size.width * size.pixelWidthHeightRatio / size.height }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
    LaunchedEffect(player, isPlaying) { while (isPlaying) { at = player.currentPosition; delay(250) } }
    LaunchedEffect(isPlaying, showsControls) { if (isFilm && isPlaying && showsControls) { delay(3_000); showsControls = false } }

    if (failed) return Box(Modifier.fillMaxSize(), Alignment.Center) { CannotShow("This phone cannot play this file", onOutside) }
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Show the controls") { showsControls = !showsControls }, Alignment.Center) {
        if (isFilm) PlayerSurface(player, Modifier.aspectRatio(shape))
        else Column(Modifier.padding(32.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(128.dp).clip(CircleShape).background(Viola.raised), Alignment.Center) { Icon(Icons.Music, null, Modifier.size(52.dp), Viola.cream) }
            Words(name, style = MaterialTheme.typography.titleMedium, align = TextAlign.Center, maxLines = 3)
        }
        if (isWaiting) Waiting()
        if (showsControls || !isFilm) PlayerControls(
            isPlaying, at, length, Modifier.align(Alignment.BottomCenter),
            onPlay = { if (isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }, onSeek = { at = it; player.seekTo(it) },
        )
    }
}

@Composable
fun PlayerControls(isPlaying: Boolean, at: Long, length: Long, modifier: Modifier = Modifier, onPlay: () -> Unit, onSeek: (Long) -> Unit) {
    Row(modifier.fillMaxWidth().background(Color(0x66000000)).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        RoundButton(if (isPlaying) Icons.Pause else Icons.Play, if (isPlaying) "Pause" else "Play", size = 48.dp, tint = Viola.cream, onClick = onPlay)
        Text(clock(at), style = MaterialTheme.typography.labelMedium)
        Slider(
            at.coerceIn(0, maxOf(1, length)).toFloat(), { onSeek(it.toLong()) }, Modifier.weight(1f).semantics { contentDescription = "Place in the file" }, valueRange = 0f..maxOf(1, length).toFloat(),
            colors = SliderDefaults.colors(thumbColor = Viola.cream, activeTrackColor = Viola.cream, inactiveTrackColor = Color(0x40FFFFFF)),
        )
        Text(clock(length), style = MaterialTheme.typography.labelMedium)
    }
}

private fun clock(millis: Long): String = (millis / 1000).let { "%d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60) }

@Composable
fun CannotShow(words: String, onOutside: () -> Unit) = Column(Modifier.padding(32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
    Icon(Icons.Warning, null, Modifier.size(34.dp), Viola.cream)
    Text(words, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    MainButton("Open in another app", onClick = onOutside)
}
