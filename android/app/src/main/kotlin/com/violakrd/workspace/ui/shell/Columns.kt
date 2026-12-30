package com.violakrd.workspace.ui.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import com.violakrd.workspace.ui.theme.Viola

/** From this width on, a list stays beside what was opened from it: tablets, and phones that fold open. */
val TwoColumns: Dp = 680.dp

/** Whether [detail] reads well beside [list]. Boards, pickers and pages with columns of their own take the whole screen. */
fun standsBeside(list: NavKey, detail: NavKey): Boolean = when (list) {
    Place.Profile -> detail is Place && detail !in wholeScreen
    Place.Clients -> detail is Place.ClientFolders
    is Place.ClientFolders -> detail is Place.ClientFiles
    Place.Notes -> detail is Place.OneNote
    Place.Inspiration -> detail is Place.Ideas
    Place.Support -> detail is Place.SupportTalk
    Place.Sponsor -> detail is Place.Campaign || detail == Place.SponsorSettings
    Place.WorkTimer -> detail == Place.ManageAttendance || detail == Place.WorkTotals || detail == Place.TalkWithManager
    Place.Production -> detail is Place.ClientProduction
    Place.LogoBriefs -> detail is Place.OneLogoBrief
    Place.SocialBriefs -> detail is Place.OneSocialBrief
    Place.Presentations -> detail is Place.OnePresentation
    else -> false
}

private val wholeScreen = setOf<NavKey>(Place.Inbox, Place.Assistant)

private const val PLACE = "place"
fun placeOf(place: NavKey): Map<String, Any> = mapOf(PLACE to place)

/** The list on the left and the opened thing on the right. Closing the right one leaves the list alone. */
internal class TwoColumnStrategy(private val isWide: Boolean) : SceneStrategy<NavKey> {
    override fun SceneStrategyScope<NavKey>.calculateScene(entries: List<NavEntry<NavKey>>): Scene<NavKey>? {
        if (!isWide || entries.size < 2) return null
        val (list, detail) = entries.takeLast(2)
        val left = list.metadata[PLACE] as? NavKey ?: return null
        val right = detail.metadata[PLACE] as? NavKey ?: return null
        return if (standsBeside(left, right)) TwoColumnScene(list, detail, entries.dropLast(1)) else null
    }
}

private data class TwoColumnScene(val list: NavEntry<NavKey>, val detail: NavEntry<NavKey>, override val previousEntries: List<NavEntry<NavKey>>) : Scene<NavKey> {
    /** The same scene for everything opened from one list, so the list never moves. */
    override val key: Any = "beside ${list.contentKey}"
    override val entries: List<NavEntry<NavKey>> = listOf(list, detail)
    override val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(.42f).fillMaxHeight().semantics { isTraversalGroup = true }) { list.Content() }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Viola.line))
            AnimatedContent(detail, Modifier.weight(.58f).fillMaxHeight().semantics { isTraversalGroup = true }, { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) }, contentKey = { it.contentKey }, label = "beside") { it.Content() }
        }
    }
}
