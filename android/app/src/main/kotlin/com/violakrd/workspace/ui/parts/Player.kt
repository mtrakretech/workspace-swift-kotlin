package com.violakrd.workspace.ui.parts

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.media3.exoplayer.SeekParameters
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.PlayerSurface
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient

/**
 * A film or a sound of our own site. It starts by itself, rests when the app is left, and ends with the screen.
 * One tap shows the keys, two at a side go ten seconds back or on. [onLost] hears that the server did not give it.
 */
@OptIn(UnstableApi::class)
@Composable
fun Player(address: String, client: OkHttpClient, isFilm: Boolean, name: String, onKeys: (Boolean) -> Unit = {}, source: DataSource.Factory? = null, onLost: (() -> Unit)? = null, onOutside: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val player = remember(address) {
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(source ?: MediaFiles.of(context, client)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(if (isFilm) C.AUDIO_CONTENT_TYPE_MOVIE else C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).build().apply { setMediaItem(MediaItem.fromUri(address)); playWhenReady = true; prepare() }
    }
    var isPlaying by remember(player) { mutableStateOf(false) }
    var isWaiting by remember(player) { mutableStateOf(true) }
    var failed by remember(player) { mutableStateOf(false) }
    var shape by remember(player) { mutableFloatStateOf(16f / 9f) }
    val at = remember(player) { mutableLongStateOf(0) }
    var length by remember(player) { mutableLongStateOf(0) }
    var showsControls by remember(player) { mutableStateOf(true) }
    var rate by remember(player) { mutableFloatStateOf(1f) }
    // While a finger holds the knob the clock leaves it alone.
    var isHeld by remember(player) { mutableStateOf(false) }
    var resumes by remember(player) { mutableStateOf(false) }
    var jump by remember(player) { mutableStateOf<Jump?>(null) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(now: Boolean) { isPlaying = now }
            override fun onPlaybackStateChanged(state: Int) {
                isWaiting = state == Player.STATE_BUFFERING; length = player.duration.coerceAtLeast(0)
                if (state == Player.STATE_ENDED) { at.longValue = length; showsControls = true }
            }
            override fun onPlayerError(error: PlaybackException) { if (onLost != null && error.isLost) onLost() else failed = true }
            override fun onVideoSizeChanged(size: VideoSize) { if (size.width > 0 && size.height > 0) shape = size.width * size.pixelWidthHeightRatio / size.height }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
    // The screen stays on as long as a film runs.
    if (isFilm) DisposableEffect(view, isPlaying) { view.keepScreenOn = isPlaying; onDispose { view.keepScreenOn = false } }
    LaunchedEffect(player, isPlaying) { while (isPlaying) { if (!isHeld) at.longValue = player.currentPosition; delay(if (length in 1..60_000) 33 else 100) } }
    LaunchedEffect(isPlaying, showsControls, isHeld, rate) { if (isFilm && isPlaying && showsControls && !isHeld) { delay(3_000); showsControls = false } }
    val tellKeys by rememberUpdatedState(onKeys)
    LaunchedEffect(showsControls) { tellKeys(showsControls || !isFilm) }
    LaunchedEffect(jump) { if (jump != null) { delay(650); jump = null } }
    // Under a moving finger the nearest whole picture is quicker; when it is lifted the place is exact.
    fun go(to: Long) { val end = if (length > 0) length else Long.MAX_VALUE; at.longValue = to.coerceIn(0, end); player.setSeekParameters(if (isHeld) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT); player.seekTo(at.longValue) }

    if (failed) return Box(Modifier.fillMaxSize(), Alignment.Center) { CannotShow("This phone cannot play this file", onOutside) }
    Box(
        Modifier.fillMaxSize().pointerInput(player) {
            detectTapGestures(onTap = { showsControls = !showsControls }, onDoubleTap = { spot ->
                // As in every film app: a third at each side goes ten seconds, the middle stops and goes on.
                val way = if (spot.x < size.width / 3f) -1 else if (spot.x > size.width * 2 / 3f) 1 else 0
                view.tick()
                if (way == 0) { if (player.isPlaying) player.pause() else player.play() } else { go(player.currentPosition + way * STEP); jump = Jump(way, (jump?.takeIf { it.way == way }?.times ?: 0) + 1) }
            })
        }.semantics { onClick("Show the controls") { showsControls = !showsControls; true } },
        Alignment.Center,
    ) {
        if (isFilm) PlayerSurface(player, Modifier.aspectRatio(shape))
        else Column(Modifier.padding(32.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(128.dp).clip(CircleShape).background(Viola.raised), Alignment.Center) { Icon(Icons.Music, null, Modifier.size(52.dp), Viola.cream) }
            Words(name, style = MaterialTheme.typography.titleMedium, align = TextAlign.Center, maxLines = 3)
        }
        jump?.let { Text((if (it.way < 0) "−" else "+") + "${it.times * STEP / 1000} s", Modifier.align(if (it.way < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 36.dp).clip(CircleShape).background(Color(0x80000000)).padding(horizontal = 16.dp, vertical = 10.dp), Color.White, style = MaterialTheme.typography.titleMedium) }
        if (isWaiting && !isHeld) Waiting()
        AnimatedVisibility(showsControls || !isFilm, Modifier.align(Alignment.BottomCenter), fadeIn(tween(150)), fadeOut(tween(250))) {
            PlayerControls(
                isPlaying || isHeld && resumes, { at.longValue }, length, rate = rate,
                onPlay = { view.tick(); if (isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) go(0); player.play() } },
                onSeek = {
                    // The picture follows the finger, and the film goes on when it is lifted.
                    if (!isHeld) { isHeld = true; resumes = player.playWhenReady && player.playbackState != Player.STATE_ENDED; player.pause() }
                    go(it)
                },
                onDone = { isHeld = false; go(at.longValue); if (resumes) player.play() },
                onRate = { view.tick(); rate = RATES[(RATES.indexOf(rate) + 1) % RATES.size]; player.setPlaybackSpeed(rate) },
            )
        }
    }
}
private class Jump(val way: Int, val times: Int)
private const val STEP = 10_000L
private val RATES = listOf(1f, 1.5f, 2f, .5f)

@Composable
fun PlayerControls(isPlaying: Boolean, at: () -> Long, length: Long, modifier: Modifier = Modifier, rate: Float = 1f, onPlay: () -> Unit, onSeek: (Long) -> Unit, onDone: () -> Unit = {}, onRate: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().background(Color(0x66000000)).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        RoundButton(if (isPlaying) Icons.Pause else Icons.Play, if (isPlaying) "Pause" else "Play", size = 48.dp, tint = Viola.cream, onClick = onPlay)
        val seconds by remember(at) { derivedStateOf { at() / 1000 * 1000 } }
        Text(clock(seconds), style = MaterialTheme.typography.labelMedium)
        Slider(
            at().coerceIn(0, maxOf(1, length)).toFloat(), { onSeek(it.toLong()) }, Modifier.weight(1f).semantics { contentDescription = "Place in the file" }, valueRange = 0f..maxOf(1, length).toFloat(), onValueChangeFinished = onDone,
            colors = SliderDefaults.colors(thumbColor = Viola.cream, activeTrackColor = Viola.cream, inactiveTrackColor = Color(0x40FFFFFF)),
        )
        Text(clock(length), style = MaterialTheme.typography.labelMedium)
        if (onRate != null) {
            val words = if (rate % 1f == 0f) "${rate.toInt()}" else "$rate"
            Box(Modifier.heightIn(min = 44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onRate).semantics(true) { contentDescription = "Speed $words" }, Alignment.Center) {
                Text("$words×", Modifier.widthIn(min = 44.dp).clip(CircleShape).background(Viola.cream.copy(alpha = .18f)).padding(horizontal = 8.dp, vertical = 6.dp), Viola.cream, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

private fun clock(millis: Long): String = (millis / 1000).let { "%d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60) }

@Composable
fun CannotShow(words: String, onOutside: () -> Unit) = Column(Modifier.padding(32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
    Icon(Icons.Warning, null, Modifier.size(34.dp), Viola.cream)
    Text(words, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    MainButton("Open in another app", onClick = onOutside)
}

/** The connection or the server failed, and not the file. */
internal val PlaybackException.isLost: Boolean get() = errorCode in 2000..2999
