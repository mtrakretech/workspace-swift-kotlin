package com.violakrd.workspace.ui.profile

import androidx.compose.ui.graphics.vector.ImageVector
import com.violakrd.workspace.ui.theme.Icons

/**
 * What the newest version brought. After an update it stands in Notifications until it was opened once, and in About always.
 *
 * For every release that people should hear of: raise [number] to its version code and write its lines anew. The iPhone has the same in `AboutView.swift`.
 */
object News {
    class Line(val icon: ImageVector, val title: String, val words: String)

    const val number = 125
    val lines get() = listOf(
        Line(Icons.Play, "Smoother stories", "They open out of their circle, and stand still under your finger."),
        Line(Icons.Person, "A tidier Profile", "Everything in four short groups."),
        Line(Icons.SpeakerOff, "Stories without sound", "Turn the sound of a video off and add a song."),
        Line(Icons.Info, "About Viola", "Your version, what is new, and where to get help."),
    )
}
