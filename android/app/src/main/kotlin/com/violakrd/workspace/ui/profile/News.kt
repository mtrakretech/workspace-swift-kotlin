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

    const val number = 130
    val lines get() = listOf(
        Line(Icons.Bell, "Alerts that say more", "Who reacted to you, mentioned you or replied. A tap opens that very message."),
        Line(Icons.Flash, "Faster than before", "Messages, typing and alerts arrive almost at the same moment."),
        Line(Icons.Heart, "Tap twice for a heart", "And a small button for reactions on photos and videos."),
        Line(Icons.Eye, "See who has seen it", "Small faces stand under the last message each person has read."),
    )
}
