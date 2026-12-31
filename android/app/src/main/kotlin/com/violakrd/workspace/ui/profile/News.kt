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

    const val number = 129
    val lines get() = listOf(
        Line(Icons.Flash, "Chats are always up to date", "New messages come by themselves, in the list and in an open chat."),
        Line(Icons.Message, "See who is typing", "Also when somebody records or sends a photo, a video or a file."),
        Line(Icons.Keyboard, "Tap to hide the keyboard", "In chats and in Viola AI, tap anywhere beside the field."),
    )
}
