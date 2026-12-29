package com.violakrd.workspace.ui.brand

import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.PresentationFile
import com.violakrd.workspace.core.PresentationPage
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.clients.PdfPages
import com.violakrd.workspace.ui.clients.ZoomPicture
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ground = Color(0xFF080B0E)

/** The presentation as a client sees it: page under page over the whole screen, with its music. */
@Composable
internal fun PresentationShow(person: SignedIn, page: PresentationPage, onClose: () -> Unit) {
    val api = person.presentations.api
    val downloads = person.graph.downloads
    val music = page.sound?.let { rememberMusic(api.file(it.id).toString(), downloads.streams) }
    // PDFs without pictures of their pages are drawn here. Each is opened once, and closed with the show.
    val opened = remember { mutableStateMapOf<String, Result<PdfPages>>() }
    for (file in page.shown) if (file.isPdf) LaunchedEffect(file.id) {
        val copy = downloads.copy(api.file(file.id), file.name)
        opened[file.id] = withContext(Dispatchers.IO) { runCatching { PdfPages(checkNotNull(copy)) } }
    }
    DisposableEffect(Unit) { onDispose { opened.values.forEach { it.getOrNull()?.close() } } }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { ShowContent(page, opened, music?.isPlaying, { music?.turn() }, { api.file(it.id).toString() }, onClose) }
}

/** [isPlaying] is null without music. */
@Composable
internal fun ShowContent(page: PresentationPage, opened: Map<String, Result<PdfPages>>, isPlaying: Boolean?, onMusic: () -> Unit, address: (PresentationFile) -> Any?, onClose: () -> Unit) {
    var near by remember { mutableStateOf<Any?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().background(ground)) {
        val width = constraints.maxWidth.coerceIn(1, 1600)
        val leaf = Modifier.widthIn(max = 1100.dp).fillMaxWidth().clip(RoundedCornerShape(6.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 80.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item("title") {
                Column(Modifier.statusBarsPadding().padding(top = 72.dp, bottom = 16.dp, start = 12.dp, end = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                    Words(page.presentation.title, style = MaterialTheme.typography.headlineSmall)
                    if (page.presentation.client.isNotBlank()) Words(page.presentation.client, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                }
            }
            page.shown.forEach { file ->
                if (!file.isPdf) item(file.id) { Leaf(address(file), file.name, leaf) { near = address(file) } }
                else {
                    val answer = opened[file.id]
                    val pdf = answer?.getOrNull()
                    if (pdf == null) item(file.id) { Box(leaf.height(220.dp).background(Viola.inset), Alignment.Center) { if (answer == null) Waiting() else Text("${file.name} could not be opened.", Modifier.padding(20.dp), color = Viola.quiet) } }
                    else items(pdf.count, key = { "${file.id} $it" }) { number ->
                        val picture by produceState<Bitmap?>(null, pdf, number, width) { value = pdf.page(number, width) }
                        val shown = picture
                        if (shown == null) Box(leaf.aspectRatio(1.4f).background(Viola.inset), Alignment.Center) { Waiting() }
                        else Image(remember(shown) { shown.asImageBitmap() }, "Page ${number + 1} of ${pdf.count}", leaf.clickable(onClickLabel = "Look closer") { near = shown }, contentScale = ContentScale.FillWidth)
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp), Arrangement.spacedBy(8.dp)) {
            if (isPlaying != null) RoundButton(if (isPlaying) Icons.Speaker else Icons.SpeakerOff, if (isPlaying) "Stop the music" else "Play the music", size = 44.dp, onClick = onMusic)
            RoundButton(Icons.Close, "Close", size = 44.dp, onClick = onClose)
        }
    }
    near?.let { picture ->
        Dialog({ near = null }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                ZoomPicture(picture, "Page", true) {}
                RoundButton(Icons.Close, "Close", Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp), size = 44.dp) { near = null }
            }
        }
    }
}

@Composable
private fun Leaf(address: Any?, name: String, modifier: Modifier, onNear: () -> Unit) {
    var isHere by remember(address) { mutableStateOf(false) }
    var isMissing by remember(address) { mutableStateOf(false) }
    Box(modifier.then(if (isHere) Modifier.clickable(onClickLabel = "Look closer", onClick = onNear) else Modifier.heightIn(min = 220.dp).background(Viola.inset)), Alignment.Center) {
        AsyncImage(address, name, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth, onSuccess = { isHere = true }, onError = { isMissing = true })
        if (isMissing) Text("This page could not be loaded.", color = Viola.quiet) else if (!isHere) Waiting()
    }
}

@Stable
internal class Music(private val player: Player) {
    var isPlaying by mutableStateOf(false)
    fun turn() { if (player.isPlaying) player.pause() else player.play() }
}

/** The background music. It goes round and round, rests when the app is left and ends with the show. */
@OptIn(UnstableApi::class)
@Composable
private fun rememberMusic(address: String, client: okhttp3.OkHttpClient): Music {
    val context = LocalContext.current
    val player = remember(address) {
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(client)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true).setHandleAudioBecomingNoisy(true).build()
            .apply { setMediaItem(MediaItem.fromUri(address)); repeatMode = Player.REPEAT_MODE_ONE; playWhenReady = true; prepare() }
    }
    val music = remember(player) { Music(player) }
    DisposableEffect(player) {
        val listener = object : Player.Listener { override fun onIsPlayingChanged(now: Boolean) { music.isPlaying = now } }
        player.addListener(listener)
        onDispose { player.release() }
    }
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
    return music
}
