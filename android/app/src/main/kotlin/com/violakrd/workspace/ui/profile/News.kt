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

    const val number = 126
    val lines get() = listOf(
        Line(Icons.Message, "Chats", "The team in one chat, and a group for every client."),
        Line(Icons.Plus, "More than words", "Send photos, videos, files, voice messages, places and checklists."),
        Line(Icons.Sparkles, "Viola AI is in Chats", "Find it at the top of your chats, with a cleaner look."),
        Line(Icons.Activity, "Faster", "Pages open sooner and scroll more smoothly."),
    )
}
