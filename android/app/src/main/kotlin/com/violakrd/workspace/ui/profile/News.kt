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
        Line(Icons.Upload, "Big files", "Send up to 1700 MB. Others see the message at once, and it goes on when you leave the app."),
        Line(Icons.Play, "Videos start at once", "They play while they load. What you opened stays on your phone."),
        Line(Icons.Drive, "Storage", "See what chats keep on this phone and clear it. It is in the + menu of Chats."),
    )
}
