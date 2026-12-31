package com.violakrd.workspace.ui.shell

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.SideEffect
import com.violakrd.workspace.ui.parts.LocalUnsaved
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.home.RemindersAsked
import com.violakrd.workspace.ui.theme.rememberMoves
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
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import com.violakrd.workspace.core.Area
import com.violakrd.workspace.core.Tool
import com.violakrd.workspace.core.unread
import com.violakrd.workspace.core.parseWorkspaceDay
import com.violakrd.workspace.session.Notice
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.brand.*
import com.violakrd.workspace.ui.calendar.CalendarScreen
import com.violakrd.workspace.ui.clients.ClientFilesScreen
import com.violakrd.workspace.ui.clients.ClientFoldersScreen
import com.violakrd.workspace.ui.clients.ClientsScreen
import com.violakrd.workspace.ui.home.BusinessWaiting
import com.violakrd.workspace.ui.home.HomeScreen
import com.violakrd.workspace.ui.inbox.InboxScreen
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.production.ClientProductionScreen
import com.violakrd.workspace.ui.production.ProductionScreen
import com.violakrd.workspace.ui.reports.LateWorkScreen
import com.violakrd.workspace.ui.reports.ReportsScreen
import com.violakrd.workspace.ui.profile.*
import com.violakrd.workspace.ui.share.ShareScreen
import com.violakrd.workspace.alerts.AnswerService
import com.violakrd.workspace.ui.assistant.*
import com.violakrd.workspace.ui.chats.*
import com.violakrd.workspace.ui.theme.DockIcons
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import com.violakrd.workspace.ui.notes.NoteScreen
import com.violakrd.workspace.ui.notes.NotesScreen
import com.violakrd.workspace.ui.time.ManageAttendanceScreen
import com.violakrd.workspace.ui.time.TalkScreen
import com.violakrd.workspace.ui.time.WorkTimerScreen
import com.violakrd.workspace.ui.time.WorkTotalsScreen
import com.violakrd.workspace.ui.spaces.BoardScreen
import com.violakrd.workspace.ui.spaces.SpacesScreen
import com.violakrd.workspace.ui.sponsor.*
import com.violakrd.workspace.ui.stories.*
import com.violakrd.workspace.ui.tools.*
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The room the floating bars take. Every screen leaves it free at its ends. */
val LocalRoom = staticCompositionLocalOf { PaddingValues(0.dp) }

private val withTopBar = setOf<NavKey>(Place.Home, Place.Calendar, Place.Tools, Place.Profile)
/** Where something to write in, or a board, needs the lower edge for itself. */
private val withoutDock = { place: NavKey -> place is Place.Board || place is Place.ChatRoom || place is Place.ChatInfo || place == Place.Assistant || place is Place.Ai || place == Place.TalkWithManager }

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
    // An answer of Viola AI goes on while the person looks at something else.
    LifecycleStartEffect(person) { AnswerService.seen(person.graph.context); onStopOrDispose { if (person.assistant.isAnswering) AnswerService.begin(person.graph.context) } }
    val link by person.graph.links.waiting.collectAsStateWithLifecycle()
    LaunchedEffect(link) {
        val destination = person.graph.links.take() ?: return@LaunchedEffect
        val opened = navigator.follow(
            destination, person.access,
            openDay = { day, task -> parseWorkspaceDay(day)?.let { person.calendar.open(it, task) } },
            showReminders = { person.home.asked = RemindersAsked(it) },
            openChat = person.assistant::open,
            openStory = { story -> person.scope.launch { person.stories.open(story) } },
        )
        if (!opened) person.tell("Your account cannot open this.", isProblem = true)
    }
    val shared by person.graph.shared.collectAsStateWithLifecycle()
    shared?.let { given ->
        ShareScreen(
            person, given, onFiles = { client, section -> navigator.open(Area.ClientAssets); navigator.open(Place.ClientFolders(client)); navigator.open(Place.ClientFiles(client, section)) },
            onNote = { navigator.open(Area.Notes); navigator.open(Place.OneNote(it)) }, onChat = navigator::chat,
        ) { person.graph.shared.value = null }
    }

    val top = navigator.top
    val bars = WindowInsets.safeDrawing.asPaddingValues()
    val hasTopBar = top in withTopBar
    val isTyping = WindowInsets.isImeVisible
    val hasDock = !withoutDock(top) && !isTyping && !navigator.isSearching && !(navigator.isChoosingChats && top == Place.Chats)
    // Writing is use of the app too, and Android does not count the keyboard as a touch.
    LaunchedEffect(person, isTyping) { while (isTyping) { person.pulse.touch(); delay(60_000) } }
    var menu by remember { mutableStateOf(false) }
    val fold = remember { DockFold() }
    val search = remember { Animatable(if (navigator.isSearching) 1f else 0f) }
    fold.density = LocalDensity.current
    LaunchedEffect(top) { fold.at(top) }

    val isWide = LocalWindowInfo.current.containerDpSize.width >= TwoColumns
    SideEffect { navigator.isWide = isWide }
    val columns = remember(isWide) { listOf(TwoColumnStrategy(isWide), SinglePaneSceneStrategy<NavKey>()) }

    CompositionLocalProvider(LocalUnsaved provides navigator.unsaved) { Box(Modifier.fillMaxSize().background(Viola.night).nestedScroll(fold)) {
        val entries = navigator.entries { place ->
            NavEntry(place, metadata = placeOf(place)) {
                val room = PaddingValues(
                    top = bars.calculateTopPadding() + if (place in withTopBar && (hasTopBar || !isWide)) 72.dp else 0.dp,
                    bottom = bars.calculateBottomPadding() + if (withoutDock(place)) 0.dp else 96.dp,
                )
                val head = rememberSaveable(saver = HeaderFold.saver) { HeaderFold() }
                CompositionLocalProvider(LocalRoom provides room, LocalHeaderFold provides head) {
                    Box(Modifier.nestedScroll(head), propagateMinConstraints = true) { Screen(place as Place, person, navigator) }
                }
            }
        }
        NavDisplay(
            entries = entries,
            modifier = Modifier.fillMaxSize().hazeSource(behind),
            sceneStrategies = columns,
            transitionSpec = { fadeIn(tween(260)) + scaleIn(tween(320), 0.97f) togetherWith fadeOut(tween(140)) },
            popTransitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) + scaleOut(tween(220), targetScale = 0.97f) },
            // Pulled back from an edge the page goes with the finger, and the one before it comes along underneath.
            predictivePopTransitionSpec = { edge ->
                val way = if (edge == NavigationEvent.EDGE_RIGHT) -1 else 1
                (slideInHorizontally(tween(300, easing = LinearEasing)) { -way * it / 4 } + fadeIn(tween(300, easing = LinearEasing), .5f) togetherWith slideOutHorizontally(tween(300, easing = LinearEasing)) { way * it }).apply { targetContentZIndex = -1f }
            },
            onBack = navigator::back,
        )

        if (menu) MenuBackdrop { menu = false }
        val surface = { shape: Shape -> Modifier.glass(behind, shape) }
        if (hasTopBar) TopBar(
            unread = person.inbox.unread + if (person.graph.settings.seenNews < News.number) 1 else 0,
            reminders = person.home.page.value?.calendarReminders?.size ?: 0,
            // Its capsule grows into the search. Each piece fades by itself: a layer around them all would cut the numbers off.
            modifier = Modifier.align(Alignment.TopCenter).padding(top = bars.calculateTopPadding() + 12.dp).graphicsLayer { alpha = 1 - (search.value * 2.5f).coerceIn(0f, 1f); compositingStrategy = CompositingStrategy.ModulateAlpha },
            surface = surface,
            onSearch = { menu = false; navigator.isSearching = true },
            onInbox = { navigator.open(Place.Inbox) },
            // Without one that waits, Home has no card to show, so the past ones open.
            onReminders = {
                if (person.home.page.value?.calendarReminders?.isEmpty() == true) navigator.open(Place.PastReminders)
                else { navigator.home(); person.home.asked = RemindersAsked(null) }
            },
        )
        if (hasDock) Dock(
            selected = navigator.tab,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bars.calculateBottomPadding() + 12.dp),
            surface = surface,
            section = navigator.section,
            parts = calendarSections(person.access::canOpen),
            badge = person.updates.value?.production?.takeIf { person.access.canOpen(Area.Production) } ?: 0,
            chats = person.chats.chats.unread,
            folded = fold.folded, open = menu, onOpen = { menu = it }, onUnfold = fold::unfold,
            onSection = { menu = false; navigator.openSection(it) },
            onSelect = { navigator.select(it) },
        )
        SearchOver(person, navigator.isSearching, search, surface, top = bars.calculateTopPadding() + 12.dp, onClose = { navigator.isSearching = false }) { person.graph.links.open(it) }
        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).padding(bottom = bars.calculateBottomPadding() + if (hasDock || top is Place.Board || top is Place.ChatRoom || top == Place.Assistant || top == Place.TalkWithManager) 92.dp else 16.dp)) { data ->
            NoticeCard(data.visuals.message, (data.visuals as? NoticeVisuals)?.notice?.isProblem == true)
        }

        CompositionLocalProvider(LocalBehind provides behind) { AlertsOffer(person) }
        // Stories cover everything, the bars too.
        person.stories.opening?.let { opening -> StoryViewer(opening, person, onAdd = { person.stories.watched(); person.stories.add() }, onClose = person.stories::watched) }
        person.stories.making?.let { making -> StoryComposer(person, making) }
    } }
}

/** Whoever opens a tool has seen its news. Client Assets counts for each client by itself. */
@Composable
internal fun SeenNews(place: Place, person: SignedIn) {
    val tool = remember(place) { Tool.entries.firstOrNull { it != Tool.ClientAssets && it.area?.place()?.second == place } } ?: return
    val knowsNews = person.updates.value != null
    LaunchedEffect(tool, knowsNews) { person.seen(tool.id) }
}

@Composable
private fun Screen(place: Place, person: SignedIn, navigator: Navigator) {
    val openArea = { area: Area -> navigator.open(area) }
    val openLink = { link: String? -> person.graph.links.open(link) }
    // Home and the calendar belong to a business. Profile and Tools stay open while an administrator still has to link one.
    if (person.waitsForBusiness && (place == Place.Home || place == Place.Calendar)) return BusinessWaiting { person.home.page.refreshNow() }
    SeenNews(place, person)
    when (place) {
        Place.Home -> HomeScreen(person) { navigator.open(Place.PastReminders) }
        Place.Calendar -> CalendarScreen(person)
        Place.Tools -> ToolsScreen(person, openArea)
        Place.Profile -> ProfileScreen(person, openArea) { navigator.open(it) }
        Place.Alerts -> AlertsScreen(person, navigator::back)
        Place.Personal -> PersonalScreen(person, navigator::back)
        Place.Security -> SecurityScreen(person, navigator::back)
        Place.PastReminders -> PastRemindersScreen(person, navigator::back)
        Place.ScreenTime -> ScreenTimeScreen(person, navigator::back)
        Place.Storage -> StorageScreen(person, navigator::back)
        Place.About -> AboutScreen(person, { navigator.open(it) }, navigator::back)
        Place.StoryArchive -> StoryArchiveScreen(person, navigator::back)
        Place.StorySettings -> StorySettingsScreen(person, navigator::back)
        Place.Users -> UsersScreen(person, { openArea(Area.Mail) }, navigator::back)
        Place.Roles -> RolesScreen(person, navigator::back)
        Place.Telegram -> TelegramScreen(person, navigator::back)
        Place.Activity -> ActivityScreen(person, navigator::back)
        Place.CalendarSettings -> CalendarSettingsScreen(person, if (person.access.canOpen(Area.Telegram)) ({ openArea(Area.Telegram) }) else null, navigator::back)
        Place.Announcements -> AnnouncementsScreen(person, navigator::back)
        Place.Seo -> SeoScreen(person, navigator::back)
        Place.Mail -> MailScreen(person, navigator::back)
        Place.Branding -> BrandingScreen(person, navigator::back)
        Place.Appearance -> AppearanceScreen(person, navigator::back)
        Place.Chats -> ChatsScreen(person, navigator)
        is Place.ChatRoom -> key(place.id) { ChatRoomScreen(person, place.id, navigator) }
        is Place.ChatInfo -> ChatInfoScreen(person, place.id, navigator)
        Place.Assistant -> AssistantScreen(person, navigator::back) { navigator.open(Place.Ai(it)) }
        is Place.Ai -> if (!place.page.isFor(person.access)) navigator.back() else when (place.page) {
            AiPage.Recent -> RecentChatsScreen(person, navigator::chat, navigator::back)
            AiPage.Memory -> MemoryScreen(person, navigator::back)
            // It opens over the talk.
            AiPage.Manners -> navigator.back()
            AiPage.Developer -> DeveloperScreen(person, navigator::back)
            AiPage.Administration -> AiAdminScreen(person, navigator::back)
        }
        Place.Inbox -> InboxScreen(person, openLink, { openArea(Area.Users) }, { navigator.open(Place.About) }, navigator::back)
        Place.Clients -> ClientsScreen(
            person, { navigator.open(Place.ClientFolders(it.id, it.name)) },
            { client, section -> navigator.open(Place.ClientFiles(client.id, section)) }, navigator::back,
        )
        is Place.ClientFolders -> ClientFoldersScreen(person, place.clientId, place.name, { navigator.open(Place.ClientFiles(place.clientId, it)) }, navigator::back)
        is Place.ClientFiles -> ClientFilesScreen(person, place.clientId, place.section, navigator::back)
        Place.Notes -> NotesScreen(person, { navigator.open(Place.OneNote(it)) }, navigator::back)
        is Place.OneNote -> NoteScreen(person, place.id, navigator::back)
        Place.Inspiration -> InspirationScreen(person, { navigator.open(Place.Ideas(it)) }, navigator::back)
        is Place.Ideas -> IdeasScreen(person, place.category, navigator::back)
        Place.Passwords -> PasswordsScreen(person, navigator::back)
        Place.Support -> SupportScreen(person, { navigator.open(Place.SupportTalk(it)) }, navigator::back)
        is Place.SupportTalk -> SupportTalkScreen(person, place.id, navigator::back)
        Place.Feedback -> FeedbackScreen(person, navigator::back)
        Place.Services -> ServicesScreen(navigator::back)
        Place.Packages -> PackagesScreen(navigator::back)
        Place.Sponsor -> SponsorScreen(person, { navigator.open(Place.Campaign(it)) }, { navigator.open(Place.SponsorSettings) }, navigator::back)
        is Place.Campaign -> CampaignScreen(person, place.id, navigator::back)
        Place.SponsorSettings -> SponsorSettingsScreen(person, navigator::back)
        Place.WorkTimer -> WorkTimerScreen(person, { navigator.open(Place.ManageAttendance) }, { navigator.open(Place.TalkWithManager) }, { navigator.open(Place.WorkTotals) }, navigator::back)
        Place.WorkTotals -> WorkTotalsScreen(person, navigator::back)
        Place.ManageAttendance -> ManageAttendanceScreen(person, navigator::back)
        Place.TalkWithManager -> TalkScreen(person, navigator::back)
        Place.Production -> ProductionScreen(person, { id, month -> navigator.open(Place.ClientProduction(id, month)) }, navigator::back)
        is Place.ClientProduction -> ClientProductionScreen(person, place.clientId, place.month, navigator::back)
        Place.Reports -> ReportsScreen(person, { navigator.open(Place.LateWork) }, navigator::back)
        Place.Spaces -> SpacesScreen(person, { navigator.open(Place.Board(it.id, it.name)) }, navigator::back)
        is Place.Board -> BoardScreen(person, place.id, place.name, place.card, navigator::back)
        Place.LateWork -> LateWorkScreen(person, navigator::back)
        Place.Fonts -> FontScreen(person, navigator::back)
        Place.LogoBriefs -> LogoBriefScreen(person, { navigator.open(Place.OneLogoBrief(it)) }, navigator::back)
        is Place.OneLogoBrief -> LogoBriefDetailsScreen(person, place.id, navigator::back)
        Place.SocialBriefs -> SocialBriefScreen(person, { navigator.open(Place.OneSocialBrief(it)) }, navigator::back)
        is Place.OneSocialBrief -> SocialBriefPageScreen(person, place.id, navigator::back)
        Place.Presentations -> PresentationsScreen(person, { navigator.open(Place.OnePresentation(it)) }, navigator::back)
        is Place.OnePresentation -> PresentationScreen(person, place.id, navigator::back)
        Place.BioPages -> BioPagesScreen(person, { navigator.open(Place.OneBioPage(it)) }, navigator::back)
        is Place.OneBioPage -> BioEditorScreen(person, place.slug, navigator::back)
        Place.MonthlyReport -> if (person.access.buildsReports) ReportStudioScreen(person, navigator::back) else PublishedScreen(person, navigator::back)
        is Place.Later -> LaterScreen(place.title, navigator::back)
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

/** The first line of a screen without the floating bar: the name in the middle, as on the iPhone, or between the buttons when it is long. */
@Composable
fun Header(title: String, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null, alwaysFloats: Boolean = false, actions: @Composable RowScope.() -> Unit = {}) {
    // A chat begins at its end, so its older lines are under the name from the start: [alwaysFloats].
    // Nothing lies behind it: the page scrolls up under it, and then the name and the buttons float, as the bar of Home does.
    val floats by animateFloatAsState(if (alwaysFloats || LocalHeaderFold.current?.isOver == true) 1f else 0f, tween(180), label = "header")
    CompositionLocalProvider(LocalFloating provides { floats }) { Layout(
        {
            Box { if (onBack != null) RoundButton(Icons.Left, "Back", size = 44.dp, onClick = onBack) }
            Box(Modifier.floating(CircleShape).padding(horizontal = 14.dp, vertical = 8.dp), Alignment.Center) { Words(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp), maxLines = 1, align = TextAlign.Center) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        },
        modifier.zIndex(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
    ) { (back, name, buttons), limits ->
        val free = limits.copy(minWidth = 0, minHeight = 0)
        val gap = 10.dp.roundToPx()
        val first = back.measure(free)
        val last = buttons.measure(free)
        val from = if (first.width > 0) first.width + gap else 0
        val until = limits.maxWidth - if (last.width > 0) last.width + gap else 0
        val middle = name.measure(free.copy(maxWidth = (until - from).coerceAtLeast(0)))
        val height = maxOf(first.height, middle.height, last.height, 44.dp.roundToPx())
        layout(limits.maxWidth, height) {
            first.placeRelative(0, (height - first.height) / 2)
            middle.placeRelative(((limits.maxWidth - middle.width) / 2).coerceAtMost(until - middle.width).coerceAtLeast(from), (height - middle.height) / 2)
            last.placeRelative(limits.maxWidth - last.width, (height - last.height) / 2)
        }
    } }
}

/** Stands in for a screen that is still being built. */
@Composable
fun LaterScreen(title: String, onBack: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().padding(top = LocalRoom.current.calculateTopPadding(), bottom = LocalRoom.current.calculateBottomPadding())) {
        Header(title, onBack = onBack)
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Quiet(Icons.Sparkles, "This part is being built", "It comes to the app in one of the next test versions.") }
    }
}
