package com.violakrd.workspace.ui.chats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.ChatMedia
import com.violakrd.workspace.core.ChatWords
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words

/** What is heard right now, over the messages, the list and the page of a chat. A tap goes to the message. */
@Composable
internal fun SoundBar(player: ChatPlayer, modifier: Modifier = Modifier, look: Glassy = Glassy.OnGlass, onOpen: (ChatPlayer.Track) -> Unit) {
    val track = player.track
    // While it closes it still says what was heard.
    var last by remember { mutableStateOf(track) }
    if (track != null) last = track
    AnimatedVisibility(track != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val shown = last ?: return@AnimatedVisibility
        val isVoice = shown.media.kind == ChatMedia.Kind.Voice
        val view = LocalView.current
        Row(
            modifier.fillMaxWidth().height(48.dp).then(if (look == Glassy.OnGlass) Modifier.clip(CircleShape).background(ChatLook.onGlass) else Modifier.clip(CircleShape).background(Color(0xF23A3324))).drawWithContent {
                drawContent()
                // Only the line follows the sound.
                val from = 24.dp.toPx()
                drawRoundRect(Viola.cream, Offset(from, size.height - 2.dp.toPx()), Size((size.width - 2 * from) * player.part, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
            }, verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(48.dp).clickable(role = Role.Button) { view.tick(); if (player.isPaused) player.resume() else player.pause() }.semantics { contentDescription = if (player.isPaused) "Play" else "Pause" }, Alignment.Center) { SoundKey(player, true, 32.dp) }
            Column(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "Go to the message") { onOpen(shown) }.padding(start = 4.dp), Arrangement.Center) {
                Words(shown.title, style = letters(14.5f, FontWeight.Medium), color = Color.White, maxLines = 1)
                Text((if (isVoice) "Voice message, " else "") + "${ChatWords.length(player.seconds.toDouble())} of ${ChatWords.length(player.length)}", style = letters(12.5f), color = ChatLook.soft, maxLines = 1)
            }
            if (isVoice) SpeedKey(player)
            Box(Modifier.size(48.dp).clickable(role = Role.Button) { view.tick(); player.stop() }.semantics { contentDescription = "Close the sound" }, Alignment.Center) { Icon(Icons.Close, null, Modifier.size(17.dp), Color.White) }
        }
    }
}

/** Play, pause, or a ring while the sound is on its way. */
@Composable
internal fun SoundKey(player: ChatPlayer?, isOn: Boolean, size: Dp = 46.dp) = Box(Modifier.size(size).clip(CircleShape).background(Viola.cream), Alignment.Center) {
    if (isOn && player != null && player.isLoading && !player.isPaused) CircularProgressIndicator(Modifier.size(size * .5f), Viola.onCream, strokeWidth = 2.dp)
    else Icon(if (isOn && player?.isPaused == false) Icons.Pause else Icons.Play, null, Modifier.size(size * .46f), Viola.onCream)
}

@Composable
internal fun SpeedKey(player: ChatPlayer, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val rate = if (player.rate % 1f == 0f) "${player.rate.toInt()}" else "${player.rate}"
    Box(modifier.clip(CircleShape).background(Viola.cream.copy(alpha = .18f)).clickable(role = Role.Button) { view.tick(); player.nextRate() }.semantics(true) { contentDescription = "Speed $rate" }.padding(horizontal = 12.dp, vertical = 5.dp)) {
        Text("$rate×", style = letters(12, FontWeight.SemiBold), color = Viola.cream, maxLines = 1)
    }
}

/** The voice as bars. A tap starts there, a finger moves through it. */
@Composable
internal fun SoundWave(media: ChatMedia, player: ChatPlayer?) {
    Box(Modifier.size((media.wave.size * 4.4f).coerceAtLeast(60f).dp, 23.dp).seeking(media, player).semantics { contentDescription = "Place in the voice message" }.drawBehind {
        // Only the drawing follows the sound, not the layout.
        val part = if (player?.playing == media.id) player.part else 0f
        media.wave.forEachIndexed { place, level ->
            val high = (3 + level * .19f).dp.toPx()
            drawRoundRect(Color.White.copy(alpha = if (place.toFloat() / media.wave.size < part) 1f else .38f), Offset(place * 4.4f.dp.toPx(), size.height - high), Size(2.4f.dp.toPx(), high), CornerRadius(1.2f.dp.toPx()))
        }
    })
}

/** The line of a song, with a knob for the finger. */
@Composable
internal fun SoundTrack(media: ChatMedia, player: ChatPlayer, modifier: Modifier = Modifier) = Box(modifier.height(20.dp).seeking(media, player).semantics { contentDescription = "Place in the music" }.drawBehind {
    val part = player.part; val knob = 5.5f.dp.toPx(); val high = 3.dp.toPx(); val top = (size.height - high) / 2
    drawRoundRect(Color.White.copy(alpha = .28f), Offset(0f, top), Size(size.width, high), CornerRadius(high))
    drawRoundRect(Viola.cream, Offset(0f, top), Size(size.width * part, high), CornerRadius(high))
    drawCircle(Viola.cream, knob, Offset(knob + (size.width - 2 * knob) * part, size.height / 2))
})

/** A finger on what is heard moves through it, and the pull for an answer and a scroll leave it alone. On anything else only a tap counts. */
private fun Modifier.seeking(media: ChatMedia, player: ChatPlayer?): Modifier = if (player == null) this else pointerInput(media.id, player) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val isOn = player.playing == media.id
        if (!isOn) { waitForUpOrCancellation()?.let { it.consume(); player.play(media, (it.position.x / size.width).coerceIn(0f, 1f)) }; return@awaitEachGesture }
        fun part(x: Float) = (x / size.width).coerceIn(0f, 1f)
        val pull = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume(); player.drag(part(change.position.x)) }
        if (pull == null) {
            // It was a tap, or the finger went up or down with the page.
            currentEvent.changes.firstOrNull { it.id == down.id }?.let { if (!it.pressed && !it.isConsumed) { it.consume(); player.seek(part(it.position.x)) } }
            return@awaitEachGesture
        }
        var x = pull.position.x
        horizontalDrag(pull.id) { x = it.position.x; it.consume(); player.drag(part(x)) }
        player.seek(part(x))
    }
}
