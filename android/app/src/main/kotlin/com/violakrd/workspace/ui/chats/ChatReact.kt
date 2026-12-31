package com.violakrd.workspace.ui.chats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.ui.theme.Icons

internal const val HEART = "❤️"
/** So long after a tap a second one still belongs to it. A photo waits as long before it opens. */
internal const val SECOND_TAP = 240L

/** Two quick taps, also over a photo or a button inside. What is under the second one is not pressed any more. */
@Composable
internal fun Modifier.twice(isOn: Boolean, onSecond: () -> Unit, onTwice: () -> Unit): Modifier {
    val second by rememberUpdatedState(onSecond)
    val both by rememberUpdatedState(onTwice)
    if (!isOn) return this
    return pointerInput(Unit) {
        awaitEachGesture {
            val first = awaitFirstDown(false, PointerEventPass.Initial)
            tapped(first) ?: return@awaitEachGesture
            val next = withTimeoutOrNull(SECOND_TAP) { awaitFirstDown(false, PointerEventPass.Initial) } ?: return@awaitEachGesture
            if ((next.position - first.position).getDistance() > 48.dp.toPx()) return@awaitEachGesture
            second()
            next.consume()
            val up = tapped(next) ?: return@awaitEachGesture
            up.consume()
            both()
        }
    }
}
/** The lifted finger, when it did not move and did not rest. */
private suspend fun AwaitPointerEventScope.tapped(down: PointerInputChange): PointerInputChange? = withTimeoutOrNull(300) {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val one = event.changes.firstOrNull { it.id == down.id }
        if (one == null || event.changes.size > 1 || (one.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull null
        if (!one.pressed) return@withTimeoutOrNull one
    }
    @Suppress("UNREACHABLE_CODE") null
}

/** A large heart that comes up over the message and goes again. */
@Composable
internal fun HeartBurst(count: Int, modifier: Modifier = Modifier) {
    if (count == 0) return
    val size = remember { Animatable(0f) }
    val gone = remember { Animatable(0f) }
    LaunchedEffect(count) {
        gone.snapTo(0f); size.snapTo(.2f)
        size.animateTo(1f, spring(.5f, 500f))
        gone.animateTo(1f, tween(240, 120))
    }
    Text(HEART, modifier.clearAndSetSemantics {}.graphicsLayer { alpha = 1f - gone.value; scaleX = size.value * (1f + gone.value * .35f); scaleY = scaleX }, fontSize = 60.sp, color = Color.White)
}

/** The small key at the lower corner of a photo or video. */
@Composable
internal fun ReactKey(modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.size(38.dp, 28.dp).clip(CircleShape).background(ChatLook.other).border(2.dp, ChatLook.dusk, CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "React" }, Alignment.Center,
) {
    Icon(Icons.Smile, null, Modifier.offset((-2).dp, 1.dp).size(16.dp), ChatLook.soft)
    Icon(Icons.Plus, null, Modifier.offset(9.dp, (-5).dp).size(9.dp), ChatLook.soft)
}
