package com.violakrd.workspace.ui.shell

import com.violakrd.workspace.ui.parts.Unsaved
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import com.violakrd.workspace.core.Access
import com.violakrd.workspace.core.Area
import com.violakrd.workspace.core.ClientSection
import com.violakrd.workspace.core.Destination
import com.violakrd.workspace.ui.assistant.AiPage
import kotlinx.serialization.Serializable

/** Every screen that can stand on a tab's stack. */
@Serializable
sealed interface Place : NavKey {
    @Serializable data object Home : Place
    @Serializable data object Calendar : Place
    @Serializable data object Tools : Place
    @Serializable data object Profile : Place
    @Serializable data object Chats : Place
    @Serializable data class ChatRoom(val id: String) : Place
    /** Who is in a chat, and everything that was sent there. */
    @Serializable data class ChatInfo(val id: String) : Place
    /** Viola AI stands in the chats. */
    @Serializable data object Assistant : Place
    /** Another page of Viola AI, above its chat. */
    @Serializable data class Ai(val page: AiPage) : Place
    @Serializable data object Inbox : Place
    @Serializable data object Alerts : Place
    @Serializable data object Personal : Place
    @Serializable data object Security : Place
    @Serializable data object PastReminders : Place
    @Serializable data object ScreenTime : Place
    @Serializable data object Storage : Place
    @Serializable data object About : Place
    @Serializable data object StoryArchive : Place
    @Serializable data object StorySettings : Place
    @Serializable data object Users : Place
    @Serializable data object Roles : Place
    @Serializable data object Telegram : Place
    @Serializable data object Activity : Place
    @Serializable data object CalendarSettings : Place
    @Serializable data object Announcements : Place
    @Serializable data object Seo : Place
    @Serializable data object Mail : Place
    @Serializable data object Branding : Place
    @Serializable data object Appearance : Place
    @Serializable data object Production : Place
    @Serializable data object Reports : Place
    @Serializable data object Spaces : Place
    /** A whiteboard, with one card in the middle when a link names it. */
    @Serializable data class Board(val id: Int, val name: String = "", val card: Int? = null) : Place
    @Serializable data object LateWork : Place
    @Serializable data object Notes : Place
    @Serializable data class OneNote(val id: String) : Place
    @Serializable data object Inspiration : Place
    @Serializable data class Ideas(val category: String) : Place
    @Serializable data object Passwords : Place
    @Serializable data object Support : Place
    @Serializable data class SupportTalk(val id: String) : Place
    @Serializable data object Feedback : Place
    @Serializable data object Services : Place
    @Serializable data object Packages : Place
    @Serializable data object Sponsor : Place
    @Serializable data class Campaign(val id: String) : Place
    @Serializable data object SponsorSettings : Place
    @Serializable data object WorkTimer : Place
    @Serializable data object ManageAttendance : Place
    @Serializable data object WorkTotals : Place
    @Serializable data object TalkWithManager : Place
    @Serializable data object Fonts : Place
    @Serializable data object LogoBriefs : Place
    @Serializable data class OneLogoBrief(val id: String) : Place
    @Serializable data object SocialBriefs : Place
    @Serializable data class OneSocialBrief(val id: Int) : Place
    @Serializable data object Presentations : Place
    @Serializable data class OnePresentation(val id: String) : Place
    @Serializable data object MonthlyReport : Place
    @Serializable data object BioPages : Place
    @Serializable data class OneBioPage(val slug: String) : Place
    @Serializable data object Clients : Place
    @Serializable data class ClientFolders(val clientId: Int, val name: String = "") : Place
    @Serializable data class ClientFiles(val clientId: Int, val section: ClientSection) : Place
    @Serializable data class ClientProduction(val clientId: Int, val month: String? = null) : Place
    /** A part whose own screen is still being built. It never opens the website instead. */
    @Serializable data class Later(val title: String) : Place
}

enum class Tab(val title: String, val root: Place) {
    Home("Home", Place.Home),
    Calendar("Calendar", Place.Calendar),
    Tools("Tools", Place.Tools),
    Profile("Profile", Place.Profile),
    Chats("Chats", Place.Chats),
}

/** One stack for each tab, so a tab is where the person left it. Back from another tab's first screen leads Home. */
@Stable
class Navigator(private val selected: MutableState<Tab>, private val stacks: Map<Tab, NavBackStack<NavKey>>, searching: MutableState<Boolean> = mutableStateOf(false)) {
    var tab: Tab
        get() = selected.value
        private set(value) { selected.value = value }
    /** Search lies over the page it was opened from. It is no page of its own. */
    var isSearching: Boolean by searching
    val top: NavKey get() = stacks.getValue(tab).last()

    /** Whether two columns fit. Something else from the list then takes the place of what stands beside it. */
    var isWide: Boolean = false
    val unsaved = Unsaved()
    /** Chats are being chosen, and the buttons for them stand in place of the dock. */
    var isChoosingChats: Boolean by mutableStateOf(false)
    /** The chat that opens with its search. */
    var chatSearch: String? by mutableStateOf(null)
    /** The message that the next chat opens at. */
    var chatMessage: String? by mutableStateOf(null)

    /** Which part of the calendar tab is open: the calendar itself, Production, Spaces or Reports. */
    val section: Area get() = when (stacks.getValue(Tab.Calendar).getOrNull(1)) {
        Place.Production, is Place.ClientProduction -> Area.Production
        Place.Reports, Place.LateWork -> Area.Reports
        Place.Spaces, is Place.Board -> Area.Spaces
        else -> Area.Calendar
    }

    /** Opens a part of the calendar tab from the dock's menu. The one that is already open stays where the person left it. */
    fun openSection(area: Area) {
        val isOpen = section == area
        tab = Tab.Calendar
        if (isOpen) return
        val stack = stacks.getValue(Tab.Calendar)
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (area != Area.Calendar) stack.add(area.place().second)
    }

    /** Leaves the calendar tab on the calendar, for a link to one of its days. */
    fun openCalendar() = openSection(Area.Calendar)

    /** A second press on the open tab goes back to its first screen. True when it was already there. */
    fun select(tab: Tab): Boolean {
        val stack = stacks.getValue(tab)
        val wasOpen = this.tab == tab
        if (wasOpen && stack.size > 1) unsaved.before { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
        this.tab = tab
        return wasOpen
    }

    fun open(place: Place, on: Tab = tab) {
        tab = on
        val stack = stacks.getValue(on)
        if (stack.last() == place) return
        val list = if (isWide) stack.getOrNull(stack.lastIndex - 1) else null
        if (list != null && standsBeside(list, stack.last()) && standsBeside(list, place)) unsaved.before { stack[stack.lastIndex] = place } else stack.add(place)
    }

    /** Home's first screen. */
    fun home() {
        val stack = stacks.getValue(Tab.Home)
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        tab = Tab.Home
    }

    /** One page over the list of chats, whatever was open there before. */
    private fun overChats(place: Place?) {
        val stack = stacks.getValue(Tab.Chats)
        if (place == null || stack.getOrNull(1) != place) while (stack.size > 1) stack.removeAt(stack.lastIndex)
        while (stack.size > 2) stack.removeAt(stack.lastIndex)
        if (place != null && stack.size == 1) stack.add(place)
        tab = Tab.Chats
    }

    /** The talk with Viola AI, without the pages above it. */
    fun chat() = overChats(Place.Assistant)
    fun chat(id: String) = overChats(Place.ChatRoom(id))
    fun chats() = overChats(null)

    fun back() {
        val stack = stacks.getValue(tab)
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else tab = Tab.Home
    }

    @Composable
    fun entries(screen: (NavKey) -> NavEntry<NavKey>): List<NavEntry<NavKey>> {
        val all = stacks.mapValues { (tab, stack) ->
            key(tab) { rememberDecoratedNavEntries(stack, listOf(rememberSaveableStateHolderNavEntryDecorator()), screen) }
        }
        // What lies under the last one is what a swipe back shows.
        return listOf(Tab.Home, tab).distinct().flatMap(all::getValue)
    }
}

@Composable
fun rememberNavigator(): Navigator {
    val selected = rememberSaveable { mutableStateOf(Tab.Home) }
    val searching = rememberSaveable { mutableStateOf(false) }
    val stacks = Tab.entries.associateWith { tab -> key(tab) { rememberNavBackStack(tab.root) } }
    return remember { Navigator(selected, stacks, searching) }
}

/** Where an area lives: its tab, and its screen there. */
fun Area.place(): Pair<Tab, Place> = when (this) {
    Area.Home -> Tab.Home to Place.Home
    Area.Calendar -> Tab.Calendar to Place.Calendar
    Area.Tools -> Tab.Tools to Place.Tools
    Area.Profile -> Tab.Profile to Place.Profile
    Area.Assistant -> Tab.Chats to Place.Assistant
    Area.Inbox -> Tab.Home to Place.Inbox
    Area.Search -> Tab.Home to Place.Home
    Area.Production -> Tab.Calendar to Place.Production
    Area.Spaces -> Tab.Calendar to Place.Spaces
    Area.Reports -> Tab.Calendar to Place.Reports
    Area.LateWork -> Tab.Calendar to Place.LateWork
    Area.CalendarSettings -> Tab.Profile to Place.CalendarSettings
    Area.ClientAssets -> Tab.Tools to Place.Clients
    Area.Inspiration -> Tab.Tools to Place.Inspiration
    Area.Passwords -> Tab.Tools to Place.Passwords
    Area.Feedback -> Tab.Tools to Place.Feedback
    Area.AttendanceRequests -> Tab.Tools to Place.TalkWithManager
    Area.LogoBrief -> Tab.Tools to Place.LogoBriefs
    Area.WorkTimer -> Tab.Tools to Place.WorkTimer
    Area.TeamAttendance -> Tab.Tools to Place.ManageAttendance
    Area.Notes -> Tab.Tools to Place.Notes
    Area.Services -> Tab.Tools to Place.Services
    Area.Packages -> Tab.Tools to Place.Packages
    Area.Support -> Tab.Tools to Place.Support
    Area.MonthlyReport -> Tab.Tools to Place.MonthlyReport
    Area.SocialBrief -> Tab.Tools to Place.SocialBriefs
    Area.LiveSponsor -> Tab.Tools to Place.Sponsor
    Area.BrandingPresentation -> Tab.Tools to Place.Presentations
    Area.FontStudio -> Tab.Tools to Place.Fonts
    Area.BioLink -> Tab.Tools to Place.BioPages
    Area.Users -> Tab.Profile to Place.Users
    Area.Roles -> Tab.Profile to Place.Roles
    Area.Telegram -> Tab.Profile to Place.Telegram
    Area.ActivityLog -> Tab.Profile to Place.Activity
    Area.StoryArchive -> Tab.Profile to Place.StoryArchive
    Area.StorySettings -> Tab.Profile to Place.StorySettings
    Area.ScreenTime -> Tab.Profile to Place.ScreenTime
    Area.Storage -> Tab.Profile to Place.Storage
    Area.Announcements -> Tab.Profile to Place.Announcements
    Area.Seo -> Tab.Profile to Place.Seo
    Area.Mail -> Tab.Profile to Place.Mail
    Area.Branding -> Tab.Profile to Place.Branding
    Area.Appearance -> Tab.Profile to Place.Appearance
}

val Area.isBuilt: Boolean get() = place().second !is Place.Later

fun Navigator.open(area: Area) {
    if (area == Area.Search) { home(); isSearching = true; return }
    val (tab, place) = area.place()
    if (place == tab.root) {
        if (this.tab != tab) select(tab)
    } else open(place, tab)
}

/** Follows an alert or a link. False when this account may not open it. */
fun Navigator.follow(destination: Destination, access: Access, openDay: (String?, Int?) -> Unit, showReminders: (String?) -> Unit, openChat: (String) -> Unit = {}, openStory: (Int) -> Unit = {}): Boolean {
    isSearching = false
    fun go(area: Area, place: Place? = null): Boolean {
        if (!access.canOpen(area)) return false
        if (place == null) open(area) else open(place, area.place().first)
        return true
    }
    return when (destination) {
        is Destination.Open -> go(destination.area)
        is Destination.CalendarDay -> access.canOpen(Area.Calendar).also { if (it) { openCalendar(); openDay(destination.date, destination.task) } }
        is Destination.Reminders -> {
            // Home lies under everything else on its own tab, so whatever covers it goes away first.
            home()
            showReminders(destination.reminder)
            true
        }
        is Destination.ProductionClient -> go(Area.Production, Place.ClientProduction(destination.clientId, destination.month))
        is Destination.ClientAssets -> go(Area.ClientAssets, Place.ClientFolders(destination.clientId)).also { opened ->
            val section = ClientSection.of(destination.section)
            if (opened && section != null) open(Place.ClientFiles(destination.clientId, section))
        }
        is Destination.Board -> go(Area.Spaces, Place.Board(destination.space, card = destination.card))
        is Destination.Conversation -> access.canOpen(Area.Assistant).also { if (it) { chat(); openChat(destination.id) } }
        is Destination.ChatRoom -> { chatMessage = destination.message; chat(destination.id); true }
        is Destination.Story -> { home(); openStory(destination.id); true }
        is Destination.SupportThread -> go(Area.Support, Place.SupportTalk(destination.id))
        Destination.Approvals -> go(Area.Users)
        Destination.Unknown -> go(Area.Inbox)
    }
}
