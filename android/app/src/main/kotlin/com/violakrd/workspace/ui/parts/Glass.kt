package com.violakrd.workspace.ui.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.ui.theme.Winter
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

/** What lies behind the glass bars. The screens draw into it and the bars blur it. */
val LocalBehind = staticCompositionLocalOf<HazeState?> { null }

private val glass = HazeBlurStyle {
    blurRadius(26.dp)
    noiseFactor(0.04f)
    backgroundColor(Color(0xFF101113))
    colorEffects(listOf(HazeColorEffect.tint(Color(0x99141518))))
    // Android 11 and older cannot blur what is behind, so they get a nearly solid bar.
    fallbackColorEffect(HazeColorEffect.tint(Color(0xF2161719)))
}

private val glassLine = Brush.verticalGradient(listOf(Color(0x47FFFFFF), Color(0x14FFFFFF)))

/** Over falling snow a blur would be worked out again for every frame, so in winter the bars are nearly solid. */
fun Modifier.glass(behind: HazeState, shape: Shape, isWinter: Boolean = false): Modifier =
    (if (isWinter) clip(shape).background(Winter.bar) else clip(shape).hazeBlur(HazeInput.Sources(behind), glass)).border(1.dp, glassLine, shape)
