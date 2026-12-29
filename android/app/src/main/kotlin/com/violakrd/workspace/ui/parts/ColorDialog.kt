package com.violakrd.workspace.ui.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.ui.theme.Viola

/** Chooses a color by its hue, its strength and its light. The answer is written like `#0F3F35`. */
@Composable
fun ColorDialog(title: String, start: Color, onChoose: (String) -> Unit, onClose: () -> Unit) {
    val first = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(start.toArgb(), it) } }
    var hue by remember { mutableFloatStateOf(first[0]) }
    var strength by remember { mutableFloatStateOf(first[1]) }
    var light by remember { mutableFloatStateOf(first[2]) }
    val color = Color.hsv(hue.coerceIn(0f, 360f), strength, light)
    val written = "#%06X".format(color.toArgb() and 0xFFFFFF)
    AlertDialog(
        onDismissRequest = onClose, title = { Text(title) }, containerColor = Viola.raised,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(color).border(1.dp, Viola.line, RoundedCornerShape(18.dp)))
                    Text(written, style = MaterialTheme.typography.titleMedium)
                }
                Track("Hue", hue, 360f, List(7) { Color.hsv(it * 60f % 360, 1f, 1f) }) { hue = it }
                Track("Strength", strength, 1f, listOf(Color.hsv(hue.coerceIn(0f, 360f), 0f, light), Color.hsv(hue.coerceIn(0f, 360f), 1f, light))) { strength = it }
                Track("Light", light, 1f, listOf(Color.Black, Color.hsv(hue.coerceIn(0f, 360f), strength, 1f))) { light = it }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(written) }) { Text("Choose", color = Viola.cream) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = Viola.quiet) } },
    )
}

@Composable
private fun Track(name: String, value: Float, most: Float, colors: List<Color>, onChange: (Float) -> Unit) = Box(contentAlignment = Alignment.Center) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(16.dp).clip(CircleShape).background(Brush.horizontalGradient(colors)))
    Slider(
        value, onChange, Modifier.semantics { contentDescription = name }, valueRange = 0f..most,
        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent),
    )
}
