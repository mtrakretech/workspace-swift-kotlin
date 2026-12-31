package com.violakrd.workspace.session

import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.Destination
import com.violakrd.workspace.core.Access
import com.violakrd.workspace.core.Account
import com.violakrd.workspace.core.Area
import com.violakrd.workspace.core.ClientLogo
import com.violakrd.workspace.core.Fetch
import com.violakrd.workspace.core.Live
import com.violakrd.workspace.core.Pulse
import com.violakrd.workspace.core.SectionUpdates
import com.violakrd.workspace.core.Workspace
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.data.AppGraph
import com.violakrd.workspace.ui.assistant.AssistantModel
import com.violakrd.workspace.ui.brand.BriefDesk
import com.violakrd.workspace.ui.brand.BioDesk
import com.violakrd.workspace.ui.brand.FontDesk
import com.violakrd.workspace.ui.brand.PresentationDesk
import com.violakrd.workspace.ui.brand.ReportDesk
import com.violakrd.workspace.ui.brand.SocialDesk
import com.violakrd.workspace.ui.calendar.CalendarModel
import com.violakrd.workspace.ui.chats.ChatDesk
import com.violakrd.workspace.ui.clients.ClientsModel
import com.violakrd.workspace.ui.home.HomeModel
import com.violakrd.workspace.ui.inbox.InboxModel
import com.violakrd.workspace.ui.production.ProductionModel
import com.violakrd.workspace.ui.reports.ReportsModel
import com.violakrd.workspace.ui.notes.NotesModel
import com.violakrd.workspace.ui.spaces.SpacesModel
import com.violakrd.workspace.ui.sponsor.SponsorModel
import com.violakrd.workspace.ui.stories.StoriesModel
import com.violakrd.workspace.ui.time.TalkModel
import com.violakrd.workspace.ui.time.WorkTimeModel
import com.violakrd.workspace.ui.tools.InspirationModel
import com.violakrd.workspace.ui.tools.PasswordsModel
import com.violakrd.workspace.ui.tools.SupportModel
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.HttpUrl

class Notice(val text: String, val isProblem: Boolean)

/** One signed-in person: what they may do, and the data of every screen. It ends with the sign-out, data and all. */
@Stable
class SignedIn(val graph: AppGraph, account: Account) {
    val scope: CoroutineScope = MainScope()
    val workspace: Workspace = graph.workspace

    var account: Account by mutableStateOf(account)
    val access: Access get() = Access(account)

    val notices = MutableSharedFlow<Notice>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    val home = HomeModel(this)
    val calendar = CalendarModel(this)
    val production = ProductionModel(this)
    val clients = ClientsModel(this)
    val reports = ReportsModel(this)
    val inbox = InboxModel(this)
    val workTime = WorkTimeModel(this)
    val talk = TalkModel(this)
    val notes = NotesModel(this)
    val inspiration = InspirationModel(this)
    val passwords = PasswordsModel(this)
    val support = SupportModel(this)
    val sponsor = SponsorModel(this)
    val spaces = SpacesModel(this)
    val assistant = AssistantModel(this)
    val chats = ChatDesk(this)
    val stories = StoriesModel(this)
    val fonts by lazy { FontDesk(this) }
    val briefs by lazy { BriefDesk(this) }
    val studio by lazy { ReportDesk(this) }
    val bio by lazy { BioDesk(this) }
    val social by lazy { SocialDesk(this) }
    val presentations by lazy { PresentationDesk(this) }
    /** Something about stories changed: a new one, a view, a comment or an answer. */
    val storyMarks = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val feedback = Remote(this) { workspace.feedback() }
    /** People who wait for a yes. Only a super admin may ask for them. */
    val approvals = Remote(this) { if (access.isAdmin) workspace.approvals() else emptyList() }
    /** A client whose account has no business yet: the server refuses Home and the calendar until an administrator links one. */
    val waitsForBusiness: Boolean get() = access.isClient && home.page.refused
    val updates = Remote(this, Remote.Saved(graph.pages, "updates", SectionUpdates.serializer())) { workspace.sectionUpdates() }
    val toolOrder = Remote(this, Remote.Saved(graph.pages, "tool-order", ListSerializer(String.serializer()))) { workspace.toolOrder() }

    /** The logos of all clients this person has seen so far, for places where the server sends only words. */
    val clientLogos: List<ClientLogo> by derivedStateOf {
        val lists = calendar.lists; val day = home.page.value
        val tasks = day?.run { yesterdayTasks + todayTasks + tomorrowTasks }.orEmpty()
        (clients.page.value?.clients.orEmpty().map { ClientLogo.of(it.name, it.logoUrl) } +
            (lists?.clients.orEmpty() + lists?.clientPreviewClients.orEmpty() + tasks.mapNotNull { it.client }).map { ClientLogo.of(it.name, it.mainLogoUrl) } +
            production.board.value?.clients.orEmpty().map { ClientLogo.of(it.name, it.logoUrl) } +
            day?.calendarReminders.orEmpty().map { ClientLogo.of(it.client, it.clientLogo) }).filterNotNull().distinctBy { it.name.lowercase() }
    }

    private val phone = UUID.randomUUID()
    /** Counts the time in the app for Screen Time. */
    val pulse = Pulse(SystemClock::elapsedRealtime) { active, flush -> workspace.pulse(phone, active, flush) }

    /** Runs while the app is on screen. Push does the rest. */
    suspend fun follow() = try { graph.ahead.isWatched = true; graph.alerts.isRead = ::isRead; watch() } finally { graph.ahead.isWatched = false; graph.alerts.isRead = { false } }

    /** An alert of a chat also brings its message, and nothing covers the chat that is open. */
    private fun isRead(address: String?): Boolean {
        val chat = (Destination.parse(address) as? Destination.ChatRoom)?.id ?: return false
        scope.launch { chats.moved(isOnlySeen = false) }
        return chats.shown == chat
    }

    private suspend fun follow(areas: Set<String>) = coroutineScope {
        if (areas.any { it in setOf("tasks", "clients", "people") }) {
            home.page.refresh()
            calendar.refresh()
        }
        if (areas.any { it in setOf("stories", "story-activity") }) { home.page.refresh(); storyMarks.tryEmit(Unit) }
        if ("tasks" in areas) launch { graph.alerts.showReminders() }
        if ("attendance" in areas) { home.refreshAttendance(); workTime.refresh(); talk.refresh() }
        if ("inbox" in areas) inbox.refresh()
        if ("production" in areas) production.refresh()
        if (areas.any { it in setOf("clients", "updates") }) clients.refresh()
        if (areas.any { it in setOf("tasks", "clients", "production") }) reports.refresh()
        if (areas.any { it in setOf("updates", "production", "inspiration") }) updates.refresh()
        if ("inspiration" in areas && inspiration.board.value != null) inspiration.board.refresh()
        if ("spaces" in areas && spaces.list.value != null) spaces.list.refresh()
        if (areas.any { it in setOf("spaces", "space-content") }) spaces.refreshOpen()
        if ("support" in areas) support.refresh()
        // Never while something is being fetched or saved here: that reads the newest document by itself.
        if ("report" in areas && access.buildsReports && studio.book.value != null && !studio.isBusy) studio.book.refresh()
        if ("bio" in areas && access.canOpen(Area.BioLink)) bio.changedElsewhere()
        if ("updates" in areas && social.list.value != null) social.list.refresh()
        if ("branding" in areas && presentations.all.value != null) presentations.refresh()
        if ("ai" in areas) assistant.changedElsewhere()
        if (areas.any { it in setOf("clients", "tasks", "people") } && assistant.clients.value != null) assistant.clients.refresh()
        if ("settings" in areas) toolOrder.refresh()
        if ("people" in areas) { graph.session.checkNow(); approvals.refresh() }
        if ("app" in areas) graph.session.lookForUpdate()
    }

    private suspend fun watch() = coroutineScope {
        // The marks are watched beside everything else, so nothing that loads slowly keeps a new message waiting.
        val moved = mutableSetOf<String>()
        val others = Fetch(this, emptyList()) {
            // A short wait of its own for each phone, so the whole team does not ask in the same moment.
            delay(Random.nextLong(1_200))
            val areas = moved.toSet()
            moved.clear()
            follow(areas)
            true
        }
        launch {
            // Whoever is in the chats sees what is new there at once. Something may have been written between the first pages and the first marks.
            Live({ Live.pace(chats.isWatched, chats.quiet) }, { 0 }, { chats.moved(isOnlySeen = false) }) { workspace.liveMarks() }.changes().collect { areas ->
                if ("chat-doing" in areas) chats.lookWhoIsDoing()
                if (areas.any { it == "chats" || it == "chat-seen" }) chats.moved(isOnlySeen = "chats" !in areas)
                moved += areas - setOf("chats", "chat-seen", "chat-doing")
                if (moved.isNotEmpty()) others.run()
            }
        }
        refreshAll()
        launch { loadAhead() }
        // The phone's permission may have changed while the app was away.
        launch { try { pulse.run() } finally { scope.launch { try { workspace.pulse(phone, active = false, flush = true) } catch (_: WorkspaceError) { /* The server ends it by itself after a minute. */ } } } }
        launch { graph.alerts.look(account.id); graph.alerts.showReminders() }
        launch {
            // A slow second way, for a change that the marks missed.
            while (true) {
                delay(60_000)
                home.refresh()
                inbox.refresh()
                updates.refresh()
                approvals.refresh()
                chats.refresh()
            }
        }
    }

    init {
        // The copies on the phone, off the main thread and side by side with the first picture of Home.
        scope.launch(Dispatchers.IO) { for (page in listOf(clients.page, production.board, reports.page, spaces.list, inspiration.board, reports.late, assistant.chats)) page.warm() }
    }

    /**
     * The other main pages, one after another once Home is there, so each of them opens at once. Only what did not come yet.
     * Notes and the team's day stay in memory. Pages that change something by being read wait for the person.
     */
    private suspend fun loadAhead() {
        delay(2_500)
        val pages = buildList {
            if (access.canOpen(Area.ClientAssets)) add(clients.page)
            if (access.canOpen(Area.Production)) add(production.board)
            if (access.canOpen(Area.Spaces)) add(spaces.list)
            if (access.canOpen(Area.Reports)) add(reports.page)
            if (access.canOpen(Area.LateWork)) add(reports.late)
            if (access.canOpen(Area.Notes)) add(notes.list)
            if (access.canOpen(Area.Inspiration)) add(inspiration.board)
            if (access.canOpen(Area.TeamAttendance)) add(workTime.team)
            if (access.canOpen(Area.Assistant)) add(assistant.chats)
            // Last, because it is a question for every day of the month.
            if (access.canOpen(Area.TeamAttendance)) add(workTime.totals)
        }
        for (page in pages) if (!page.isFresh) page.refresh().join()
    }

    private fun refreshAll() {
        home.refresh()
        inbox.refresh()
        chats.refresh()
        chats.readShown()
        updates.refresh()
        toolOrder.refresh()
        approvals.refresh()
        if (access.canOpen(Area.Calendar)) calendar.refresh()
    }

    /** The person looks at a section, so its number of new things goes away. */
    fun seen(section: String) {
        val known = updates.value ?: return
        val through = known.through[section] ?: return
        if ((known.counts[section] ?: 0) == 0) return
        scope.launch {
            attempt { workspace.markSeen(section, through) }
            updates.refresh()
        }
    }

    fun tell(text: String, isProblem: Boolean = false) {
        notices.tryEmit(Notice(text, isProblem))
    }

    /** After a form that sent something itself. */
    fun changed(words: String) {
        tell(words)
        home.page.refresh()
        calendar.refresh()
    }

    /** Opens a file of our own site, which needs the session. */
    fun openFile(address: HttpUrl, name: String) {
        scope.launch { graph.downloads.open(address, name)?.let { tell(it, isProblem = true) } }
    }

    fun expired() = graph.session.expired()

    fun close() {
        passwords.lock()
        chats.silence()
        scope.cancel()
    }
}
