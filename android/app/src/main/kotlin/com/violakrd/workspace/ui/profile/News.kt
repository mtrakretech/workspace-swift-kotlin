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

    const val number = 128
    val lines get() = listOf(
        Line(Icons.Bell, "Chats have their own sound", "They ring with your phone’s own sound, so you know it is a message."),
        Line(Icons.Pictures, "A photo for every group", "Administrators can choose a picture for each chat, also for the team."),
        Line(Icons.Hand, "Feel it", "A light tap when a chat opens and when something is sent."),
        Line(Icons.People, "A cleaner member list", "Only the names and who is online."),
    )
}
