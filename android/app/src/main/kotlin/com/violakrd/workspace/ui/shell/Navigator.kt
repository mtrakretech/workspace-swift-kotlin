package com.violakrd.workspace.ui.shell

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
import kotlinx.serialization.Serializable

/** Every screen that can stand on a tab's stack. */
@Serializable
sealed interface Place : NavKey {
    @Serializable data object Home : Place
    @Serializable data object Calendar : Place
    @Serializable data object Tools : Place
    @Serializable data object Profile : Place
    @Serializable data object Assistant : Place
    @Serializable data object Inbox : Place
    @Serializable data object Search : Place
    @Serializable data object Production : Place
    @Serializable data object Clients : Place
    @Serializable data class ClientFolders(val clientId: Int, val name: String = "") : Place
    @Serializable data class ClientFiles(val clientId: Int, val section: ClientSection) : Place
    @Serializable data class ClientProduction(val clientId: Int, val month: String? = null) : Place
    /** A part that is still the website's own page, shown inside the app. */
    @Serializable data class Web(val title: String, val path: String) : Place
}

enum class Tab(val title: String, val root: Place) {
    Home("Home", Place.Home),
    Calendar("Calendar", Place.Calendar),
    Tools("Tools", Place.Tools),
    Profile("Profile", Place.Profile),
    Assistant("Viola AI", Place.Assistant),
}

/** One stack for each tab, so a tab is where the person left it. Back from another tab's first screen leads Home. */
@Stable
class Navigator(selected: MutableState<Tab>, private val stacks: Map<Tab, NavBackStack<NavKey>>) {
    var tab: Tab by selected
        private set
    val top: NavKey get() = stacks.getValue(tab).last()

    /** A second press on the open tab goes back to its first screen. True when it was already there. */
    fun select(tab: Tab): Boolean {
        val stack = stacks.getValue(tab)
        val wasOpen = this.tab == tab
        if (wasOpen) while (stack.size > 1) stack.removeAt(stack.lastIndex)
        this.tab = tab
        return wasOpen
    }

    fun open(place: Place, on: Tab = tab) {
        tab = on
        val stack = stacks.getValue(on)
        if (stack.last() != place) stack.add(place)
    }

    fun back() {
        val stack = stacks.getValue(tab)
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else tab = Tab.Home
    }

    @Composable
    fun entries(screen: (NavKey) -> NavEntry<NavKey>): List<NavEntry<NavKey>> {
        val all = stacks.mapValues { (tab, stack) ->
            key(tab) { rememberDecoratedNavEntries(stack, listOf(rememberSaveableStateHolderNavEntryDecorator()), screen) }
        }
        return if (tab == Tab.Home) all.getValue(Tab.Home) else all.getValue(Tab.Home) + all.getValue(tab)
    }
}

@Composable
fun rememberNavigator(): Navigator {
    val selected = rememberSaveable { mutableStateOf(Tab.Home) }
    val stacks = Tab.entries.associateWith { tab -> key(tab) { rememberNavBackStack(tab.root) } }
    return remember { Navigator(selected, stacks) }
}

/** Where an area lives: its tab, and its screen there. The parts without a native screen open as the website's page. */
fun Area.place(access: Access): Pair<Tab, Place> = when (this) {
    Area.Home -> Tab.Home to Place.Home
    Area.Calendar -> Tab.Calendar to Place.Calendar
    Area.Tools -> Tab.Tools to Place.Tools
    Area.Profile -> Tab.Profile to Place.Profile
    Area.Assistant -> Tab.Assistant to Place.Assistant
    Area.Inbox -> Tab.Home to Place.Inbox
    Area.Search -> Tab.Home to Place.Search
    Area.Production -> Tab.Calendar to Place.Production
    Area.Spaces -> Tab.Calendar to Place.Web("Spaces", "/clients-calendar/spaces")
    Area.Reports -> Tab.Calendar to Place.Web("Reports", "/clients-calendar/reports")
    Area.LateWork -> Tab.Calendar to Place.Web("Late work", "/clients-calendar/reports/late-work")
    Area.CalendarSettings -> Tab.Profile to Place.Web("Calendar settings", "/clients-calendar/settings")
    Area.ClientAssets -> Tab.Tools to Place.Clients
    Area.Inspiration -> Tab.Tools to Place.Web("Inspiration", "/?tool=inspiration")
    Area.Passwords -> Tab.Tools to Place.Web("Password Manager", "/?tool=password-manager")
    Area.Feedback -> Tab.Tools to Place.Web("Feedback", "/?tool=feedback")
    Area.AttendanceRequests -> Tab.Tools to Place.Web("Talk with Manager", "/?tool=attendance-requests")
    Area.LogoBrief -> Tab.Tools to Place.Web("Logo Branding Brief", "/?tool=logo-branding-brief")
    Area.WorkTimer, Area.TeamAttendance -> Tab.Tools to Place.Web("Work Timer", "/")
    Area.Notes -> Tab.Tools to Place.Web("Notes", "/")
    Area.Services -> Tab.Tools to Place.Web("Viola Services", "/")
    Area.Packages -> Tab.Tools to Place.Web("Viola Packages", "/")
    Area.Support -> Tab.Tools to Place.Web("Support", "/")
    Area.MonthlyReport -> Tab.Tools to Place.Web("Monthly Report", if (access.isAdmin) "/monthly-report/" else "/")
    Area.SocialBrief -> Tab.Tools to Place.Web("Social Media Brief", "/")
    Area.LiveSponsor -> Tab.Tools to Place.Web("Live Sponsor", "/")
    Area.BrandingPresentation -> Tab.Tools to Place.Web("Branding Presentation", "/branding-presentation/")
    Area.FontStudio -> Tab.Tools to Place.Web("Font", "/")
    Area.BioLink -> Tab.Tools to Place.Web("Bio Link", "/bio-link/")
    Area.Users -> Tab.Profile to Place.Web("Users", "/clients-calendar/users")
    Area.Roles -> Tab.Profile to Place.Web("Roles", "/clients-calendar/roles")
    Area.Telegram -> Tab.Profile to Place.Web("Telegram", "/clients-calendar/settings/telegram")
    Area.ActivityLog -> Tab.Profile to Place.Web("Activity log", "/clients-calendar/activity-logs")
    Area.ScreenTime, Area.StoryArchive, Area.Announcements, Area.StorySettings, Area.Seo, Area.Storage ->
        Tab.Profile to Place.Web(name.replace(Regex("(?<=[a-z])(?=[A-Z])"), " "), "/")
}

fun Navigator.open(area: Area, access: Access) {
    val (tab, place) = area.place(access)
    if (place == tab.root) {
        if (this.tab != tab) select(tab)
    } else open(place, tab)
}

/** Follows an alert or a link. False when this account may not open it. */
fun Navigator.follow(destination: Destination, access: Access, openDay: (String?) -> Unit): Boolean {
    fun go(area: Area, place: Place? = null): Boolean {
        if (!access.canOpen(area)) return false
        if (place == null) open(area, access) else open(place, area.place(access).first)
        return true
    }
    return when (destination) {
        is Destination.Open -> go(destination.area)
        is Destination.CalendarDay -> go(Area.Calendar).also { if (it) openDay(destination.date) }
        is Destination.Reminders -> go(Area.Home)
        is Destination.ProductionClient -> go(Area.Production, Place.ClientProduction(destination.clientId, destination.month))
        is Destination.ClientAssets -> go(Area.ClientAssets, Place.ClientFolders(destination.clientId))
        is Destination.Story -> go(Area.Home, Place.Web("Story", "/?story=${destination.id}"))
        is Destination.SupportThread -> go(Area.Support, Place.Web("Support", "/?support=${destination.id}"))
        Destination.Approvals -> go(Area.Users, Place.Web("Users", "/clients-calendar/users?approvals=1"))
        Destination.Unknown -> go(Area.Inbox)
    }
}
