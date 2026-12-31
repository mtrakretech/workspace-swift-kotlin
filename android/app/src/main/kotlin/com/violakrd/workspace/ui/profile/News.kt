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

    const val number = 127
    val lines get() = listOf(
        Line(Icons.At, "Call somebody by name", "Write @ and choose a name. It rings for them, also in a muted chat."),
        Line(Icons.Search, "Search in messages", "The search in Chats finds words in all your chats."),
        Line(Icons.Mic, "Faster voice messages", "Tap the speed to listen at 1.5× or 2×."),
        Line(Icons.Download, "Save videos", "Hold a video in a chat to save it to your phone."),
    )
}
