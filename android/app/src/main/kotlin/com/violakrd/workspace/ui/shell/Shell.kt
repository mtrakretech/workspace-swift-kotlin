package com.violakrd.workspace.ui.shell

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import com.violakrd.workspace.core.Area
import com.violakrd.workspace.session.Notice
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.calendar.CalendarScreen
import com.violakrd.workspace.ui.clients.ClientFilesScreen
import com.violakrd.workspace.ui.clients.ClientFoldersScreen
import com.violakrd.workspace.ui.clients.ClientsScreen
import com.violakrd.workspace.ui.home.HomeScreen
import com.violakrd.workspace.ui.inbox.InboxScreen
import com.violakrd.workspace.ui.inbox.SearchScreen
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.production.ClientProductionScreen
import com.violakrd.workspace.ui.production.ProductionScreen
import com.violakrd.workspace.ui.reports.LateWorkScreen
import com.violakrd.workspace.ui.reports.ReportsScreen
import com.violakrd.workspace.ui.profile.ProfileScreen
import com.violakrd.workspace.ui.theme.DockIcons
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.ViolaFace
import com.violakrd.workspace.ui.theme.Words
import com.violakrd.workspace.ui.tools.ToolsScreen
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.time.LocalDate

/** The room the floating bars take. Every screen leaves it free at its ends. */
val LocalRoom = staticCompositionLocalOf { PaddingValues(0.dp) }

private val withTopBar = setOf<NavKey>(Place.Home, Place.Tools)
private val withoutDock = { place: NavKey -> place == Place.Search }

@Composable
fun Shell(person: SignedIn) {
    val navigator = rememberNavigator()
    val behind = rememberHazeState()
    val snackbars = remember { SnackbarHostState() }
    val owner = LocalLifecycleOwner.current

    LaunchedEffect(person, owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { person.follow() } }
    LaunchedEffect(person) {
        person.notices.collect { notice ->
            snackbars.currentSnackbarData?.dismiss()
            snackbars.showSnackbar(NoticeVisuals(notice))
        }
    }
    val link by person.graph.links.waiting.collectAsStateWithLifecycle()
    LaunchedEffect(link) {
        val destination = person.graph.links.take() ?: return@LaunchedEffect
        val opened = navigator.follow(destination, person.access) { day -> runCatching { LocalDate.parse(day) }.getOrNull()?.let(person.calendar::open) }
        if (!opened) person.tell("Your account cannot open this.", isProblem = true)
    }

    val top = navigator.top
    val bars = WindowInsets.safeDrawing.asPaddingValues()
    val hasTopBar = top in withTopBar
    val hasDock = !withoutDock(top)

    Box(Modifier.fillMaxSize().background(Viola.night)) {
        val entries = navigator.entries { place ->
            NavEntry(place) {
                val room = PaddingValues(
                    top = bars.calculateTopPadding() + if (place in withTopBar) 78.dp else 0.dp,
                    bottom = bars.calculateBottomPadding() + if (withoutDock(place)) 0.dp else 96.dp,
                )
                CompositionLocalProvider(LocalRoom provides room) { Screen(place as Place, person, navigator) }
            }
        }
        NavDisplay(
            entries = entries,
            modifier = Modifier.fillMaxSize().hazeSource(behind),
            transitionSpec = { fadeIn(tween(260)) + scaleIn(tween(320), 0.97f) togetherWith fadeOut(tween(140)) },
            popTransitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) + scaleOut(tween(220), targetScale = 0.97f) },
            predictivePopTransitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) + scaleOut(tween(220), targetScale = 0.92f) },
            onBack = navigator::back,
        )

        if (hasTopBar) {
            TopBar(
                unread = person.inbox.unread,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = bars.calculateTopPadding() + 8.dp).glass(behind, CircleShape),
                onSearch = { navigator.open(Place.Search) },
                onInbox = { navigator.open(Place.Inbox) },
            )
        }
        if (hasDock) {
            Dock(
                selected = navigator.tab,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bars.calculateBottomPadding() + 14.dp),
                surface = { shape -> Modifier.glass(behind, shape) },
                calendarBadge = person.updates.value?.production?.takeIf { person.access.canOpen(Area.Production) } ?: 0,
                onSelect = { navigator.select(it) },
            )
        }
        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).padding(bottom = bars.calculateBottomPadding() + if (hasDock) 92.dp else 16.dp)) { data ->
            NoticeCard(data.visuals.message, (data.visuals as? NoticeVisuals)?.notice?.isProblem == true)
        }
    }
}

@Composable
private fun Screen(place: Place, person: SignedIn, navigator: Navigator) {
    val openArea = { area: Area -> navigator.open(area) }
    val openLink = { link: String? -> person.graph.links.open(link) }
    when (place) {
        Place.Home -> HomeScreen(person)
        Place.Calendar -> CalendarScreen(person, openArea)
        Place.Tools -> ToolsScreen(person, openArea)
        Place.Profile -> ProfileScreen(person, openArea)
        Place.Assistant -> LaterScreen("Viola AI", null)
        Place.Inbox -> InboxScreen(person, openLink, navigator::back)
        Place.Search -> SearchScreen(person, openLink, navigator::back)
        Place.Clients -> ClientsScreen(person, { navigator.open(Place.ClientFolders(it.id, it.name)) }, navigator::back)
        is Place.ClientFolders -> ClientFoldersScreen(person, place.clientId, place.name, { navigator.open(Place.ClientFiles(place.clientId, it)) }, navigator::back)
        is Place.ClientFiles -> ClientFilesScreen(person, place.clientId, place.section, navigator::back)
        Place.Production -> ProductionScreen(person, { id, month -> navigator.open(Place.ClientProduction(id, month)) }, navigator::back)
        is Place.ClientProduction -> ClientProductionScreen(person, place.clientId, place.month, navigator::back)
        Place.Reports -> ReportsScreen(person, { navigator.open(Place.LateWork) }, navigator::back)
        Place.LateWork -> LateWorkScreen(person, navigator::back)
        is Place.Later -> LaterScreen(place.title, navigator::back)
    }
}

@Composable
fun TopBar(unread: Int, modifier: Modifier = Modifier, onSearch: () -> Unit, onInbox: () -> Unit) {
    val view = LocalView.current
    Row(modifier.widthIn(max = 520.dp).padding(7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f, fill = false).widthIn(min = 200.dp).height(46.dp).clip(CircleShape).background(Color(0x14FFFFFF))
                .clickable(role = Role.Button) { view.tick(); onSearch() }.padding(horizontal = 16.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.Search, null, Modifier.size(20.dp), Viola.quiet)
            Text("Search", style = MaterialTheme.typography.bodyLarge, color = Viola.quiet)
        }
        RoundButton(Icons.Bell, "Notifications", size = 46.dp, badge = unread, onClick = onInbox)
    }
}

private val dockItem = 54.dp

/** Home, Calendar, Tools and Profile in one capsule, and Viola AI in a circle of its own. */
@Composable
fun Dock(selected: Tab, modifier: Modifier = Modifier, surface: (androidx.compose.ui.graphics.Shape) -> Modifier, calendarBadge: Int = 0, onSelect: (Tab) -> Unit) {
    val capsule = Tab.entries - Tab.Assistant
    val place by animateDpAsState(dockItem * capsule.indexOf(selected).coerceAtLeast(0), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "place")
    val shown by animateFloatAsState(if (selected == Tab.Assistant) 0f else 1f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "shown")
    Row(modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.then(surface(CircleShape)).padding(6.dp)) {
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(place.roundToPx(), 0) }.size(dockItem).clip(CircleShape).background(Viola.cream.copy(alpha = shown)))
            Row {
                for (tab in capsule) {
                    DockItem(tab, tab == selected, dockItem, if (tab == Tab.Calendar) calendarBadge else 0) { onSelect(tab) }
                }
            }
        }
        val open = selected == Tab.Assistant
        Box(Modifier.then(surface(CircleShape)).padding(6.dp)) {
            Box(Modifier.size(dockItem).clip(CircleShape).background(if (open) Viola.cream else Color.Transparent))
            DockItem(Tab.Assistant, open, dockItem, 0) { onSelect(Tab.Assistant) }
        }
    }
}

@Composable
private fun DockItem(tab: Tab, isSelected: Boolean, size: Dp, badge: Int, onClick: () -> Unit) {
    val view = LocalView.current
    val icons = when (tab) {
        Tab.Home -> DockIcons.Home
        Tab.Calendar -> DockIcons.Calendar
        Tab.Tools -> DockIcons.Tools
        Tab.Profile -> DockIcons.Profile
        Tab.Assistant -> null
    }
    Box(
        Modifier.size(size).clip(CircleShape)
            .clickable(remember { MutableInteractionSource() }, ripple(color = Viola.cream), role = Role.Tab) { view.tick(); onClick() }
            .semantics { contentDescription = tab.title; selected = isSelected },
        Alignment.Center,
    ) {
        when {
            icons == null -> Icon(ViolaFace, null, Modifier.size(26.dp), if (isSelected) Viola.onCream else Viola.cream)
            isSelected -> Icon(icons.filled, null, Modifier.size(24.dp), Color.Unspecified)
            else -> Icon(icons.outline, null, Modifier.size(24.dp), Viola.text)
        }
        Unread(badge, Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 4.dp))
    }
}

private class NoticeVisuals(val notice: Notice) : SnackbarVisuals {
    override val message = notice.text
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = if (notice.isProblem) SnackbarDuration.Long else SnackbarDuration.Short
}

@Composable
fun NoticeCard(text: String, isProblem: Boolean) {
    val view = LocalView.current
    LaunchedEffect(text) { if (!isProblem) view.success() }
    Row(
        Modifier.padding(horizontal = 20.dp).widthIn(max = 460.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF26282B)).padding(horizontal = 16.dp, vertical = 14.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(if (isProblem) Icons.Warning else Icons.Done, null, Modifier.size(20.dp), if (isProblem) Viola.late else Viola.done)
        Words(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The first line of a screen without the floating bar. */
@Composable
fun Header(title: String, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        if (onBack != null) RoundButton(Icons.Back, "Back", size = 44.dp, onClick = onBack)
        Words(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, maxLines = 1)
        actions()
    }
}

/** Stands in for a screen that is still being built. */
@Composable
fun LaterScreen(title: String, onBack: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().padding(top = LocalRoom.current.calculateTopPadding(), bottom = LocalRoom.current.calculateBottomPadding())) {
        Header(title, onBack = onBack)
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Quiet(Icons.Sparkles, "This part is being built", "It comes to the app in one of the next test versions.") }
    }
}
