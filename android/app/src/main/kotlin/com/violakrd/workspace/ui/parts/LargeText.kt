package com.violakrd.workspace.ui.parts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Whether this phone writes so large that things beside each other should stand below each other. */
val isLargeText: Boolean @Composable @ReadOnlyComposable get() = LocalDensity.current.fontScale > 1.3f

/** For one word in a tight place, like a tab: it grows with the phone's text only as far as it fits there. */
@Composable
@ReadOnlyComposable
fun tight(size: Int, most: Float): TextUnit { val scale = LocalDensity.current.fontScale; return (if (scale > most) size * most / scale else size.toFloat()).sp }
