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

    const val number = 131
    val lines get() = listOf(
        Line(Icons.Eye, "Who has seen it, and when", "Hold a message, or tap the small faces under it."),
        Line(Icons.Calendar, "Go to any day", "Tap a date in a chat and choose a day."),
        Line(Icons.Mic, "Sound goes on", "Voice messages and music play on when you leave the chat or lock the phone."),
        Line(Icons.Play, "Videos and sound, easier", "Drag to any place, play faster, and see who sent it and when."),
    )
}
