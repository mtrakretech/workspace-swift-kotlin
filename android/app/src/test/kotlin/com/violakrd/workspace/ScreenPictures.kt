package com.violakrd.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.calendar.CalendarHeader
import com.violakrd.workspace.ui.calendar.CalendarModel
import com.violakrd.workspace.ui.calendar.DayContent
import com.violakrd.workspace.ui.calendar.MonthContent
import com.violakrd.workspace.ui.clients.ClientFilesContent
import com.violakrd.workspace.ui.clients.ClientFoldersContent
import com.violakrd.workspace.ui.clients.ClientsContent
import com.violakrd.workspace.ui.clients.FileActions
import com.violakrd.workspace.ui.home.HomeActions
import com.violakrd.workspace.ui.home.HomeContent
import com.violakrd.workspace.ui.home.HomeState
import com.violakrd.workspace.ui.home.ReminderDetails
import com.violakrd.workspace.ui.home.TaskDetails
import com.violakrd.workspace.ui.inbox.InboxContent
import com.violakrd.workspace.ui.planning.DayRange
import com.violakrd.workspace.ui.production.ClientProductionContent
import com.violakrd.workspace.ui.production.ProductionContent
import com.violakrd.workspace.ui.production.RowCard
import com.violakrd.workspace.data.WinterMusic
import com.violakrd.workspace.ui.profile.ProfileContent
import com.violakrd.workspace.ui.profile.SnowChoices
import com.violakrd.workspace.ui.reports.LateWorkContent
import com.violakrd.workspace.ui.reports.ReportsContent
import com.violakrd.workspace.ui.shell.Dock
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.shell.Tab
import com.violakrd.workspace.ui.shell.TopBar
import com.violakrd.workspace.ui.shell.calendarSections
import com.violakrd.workspace.ui.theme.LocalWinter
import com.violakrd.workspace.ui.theme.Snowfall
import com.violakrd.workspace.ui.theme.Winter
import com.violakrd.workspace.ui.theme.night
import com.violakrd.workspace.ui.start.ApprovalContent
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.ViolaTheme
import com.violakrd.workspace.alerts.AlertState
import com.violakrd.workspace.ui.profile.AlertsContent
import androidx.compose.foundation.layout.height
import com.violakrd.workspace.data.AppUpdate
import com.violakrd.workspace.ui.planning.Chosen
import com.violakrd.workspace.ui.share.ShareContent
import com.violakrd.workspace.ui.share.ShareToClient
import com.violakrd.workspace.ui.share.Shared
import com.violakrd.workspace.ui.start.UpdateContent
import com.violakrd.workspace.ui.spaces.*
import com.violakrd.workspace.ui.sponsor.*
import com.violakrd.workspace.ui.tools.*
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.jsonObject
import androidx.compose.ui.graphics.asImageBitmap
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.calendar.ImportContent
import com.violakrd.workspace.ui.calendar.MonthPaper
import com.violakrd.workspace.ui.home.BusinessWaiting
import com.violakrd.workspace.ui.planning.FormBody
import com.violakrd.workspace.ui.start.Intro
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** Draws the main screens for different people from the invented answers, to be looked at after every change. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav", application = android.app.Application::class)
class ScreenPictures {
    private val now = Instant.parse("2026-12-28T11:20:00Z")
    private val today = LocalDate.parse("2026-12-28")

    private fun text(name: String) = File(System.getProperty("fixtures"), "$name.json").readText()
    private fun <T> read(name: String, type: KSerializer<T>): T = WorkspaceJson.decodeFromString(type, text(name))
    private fun <T> props(name: String, type: KSerializer<T>): T =
        WorkspaceJson.decodeFromJsonElement(type, WorkspaceJson.parseToJsonElement(text(name)).jsonObject.getValue("props"))

    private fun person(type: AccountType, vararg roles: String, name: String = "Rona Test", permissions: List<String> = emptyList(), clock: String? = "7", job: String? = "Graphic designer") =
        Account(7, "rona@example.com", name, jobTitle = job, attendanceEmployeeId = clock, roles = roles.toList(), permissions = permissions, accountType = type)

    private val admin = person(AccountType.SuperAdmin, "super-admin")
    private val designer = person(AccountType.Employee, "designer")
    private val client = person(AccountType.Client, "client", name = "Cedar Cafe", permissions = listOf("workspace-reports-view"), clock = null, job = null)

    @get:Rule val rule = createComposeRule()

    private fun picture(name: String, tab: Tab? = null, topBar: Boolean = false, winter: Boolean = false, menu: Boolean = false, folded: Boolean = false, section: Area = Area.Calendar, content: @Composable () -> Unit) {
        // Some screens never stop moving, so the clock goes only as far as this says.
        rule.mainClock.autoAdvance = false
        rule.setContent { Whole(tab, topBar, winter, menu, folded, section, content) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onRoot().captureRoboImage("build/pictures/$name.png")
    }

    @Composable
    private fun Whole(tab: Tab?, topBar: Boolean, winter: Boolean, menu: Boolean, folded: Boolean, section: Area, content: @Composable () -> Unit) {
        ViolaTheme {
            CompositionLocalProvider(LocalWinter provides winter) {
                Box(Modifier.fillMaxSize().night(winter)) {
                    CompositionLocalProvider(LocalRoom provides PaddingValues(top = if (topBar) 100.dp else 28.dp, bottom = if (tab == null) 0.dp else 110.dp), content = content)
                    if (winter) Snowfall(moves = false)
                    val surface = { shape: Shape -> Modifier.background(if (winter) Winter.bar else Color(0xE6202020), shape).border(1.dp, Color(0x2EFFFFFF), shape) }
                    if (topBar) TopBar(3, 1, Modifier.align(Alignment.TopCenter).padding(top = 30.dp), surface, {}, {}, {})
                    if (tab != null) Dock(
                        tab, Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp), surface, section, calendarSections { true }, 2, folded, menu,
                    ) {}
                }
            }
        }
    }

    private fun home(account: Account) = HomeState(
        account, Access(account), props("dashboard", DashboardPage.serializer()), now = now,
        attendance = read("attendance", Attendance.serializer()), weather = read("weather", Weather.serializer()),
    )

    /** The faces belong to the website and not to this repository. A copy on this computer can be named to see them. */
    private val faces = System.getenv("INTRO_FACES")?.let { android.graphics.BitmapFactory.decodeFile(it)?.asImageBitmap() }
    @Test fun introOfNewPerson() = picture("1-intro-new") { Intro(false, faces, {}, {}) }
    @Test fun introAgain() = picture("1-intro") { Intro(true, faces, {}) }
    @Test fun businessWaiting() = picture("2-waiting-for-business", Tab.Home, topBar = true) { BusinessWaiting {} }
    @Test fun approval() = picture("1-waiting") { ApprovalContent(Session(pending = true, pendingUser = PersonCard("Lana Test"), administrator = PersonCard("Karo Test"))) {} }

    @Test fun homeOfStaff() = picture("2-home-designer", Tab.Home, topBar = true) { HomeContent(home(designer), HomeActions()) }
    @Test fun homeOfClient() = picture("2-home-client", Tab.Home, topBar = true) { HomeContent(home(client).copy(attendance = null), HomeActions()) }
    @Test fun homeInWinter() = picture("2-home-winter", Tab.Home, topBar = true, winter = true) { HomeContent(home(designer), HomeActions()) }

    @Test
    @Config(qualifiers = "w411dp-h2300dp-normal-long-notround-any-420dpi-keyshidden-nonav")
    fun homeWhole() = picture("2-home-whole", Tab.Home, topBar = true) { HomeContent(busyHome(), HomeActions()) }

    @Test
    @Config(qualifiers = "w411dp-h2300dp-normal-long-notround-any-420dpi-keyshidden-nonav")
    fun homeWholeInWinter() = picture("2-home-whole-winter", Tab.Home, topBar = true, winter = true) { HomeContent(busyHome(), HomeActions()) }

    @Test
    @Config(qualifiers = "w360dp-h2600dp-normal-long-notround-any-420dpi-keyshidden-nonav", fontScale = 1.3f)
    fun homeWholeLargeText() = picture("2-home-whole-large-text", Tab.Home, topBar = true) { HomeContent(busyHome(), HomeActions()) }

    /** Reminders of several days, people and times, one of them due and with a Kurdish note. */
    private fun busyHome(): HomeState {
        val state = home(designer)
        val first = state.page!!.calendarReminders.first()
        val team = listOf(ReminderPerson(7, "Rona Test"), ReminderPerson(8, "Lana Test"), ReminderPerson(9, "Karo Test"))
        return state.copy(page = state.page!!.copy(calendarReminders = listOf(
            first.copy(id = 4, client = "Blue Door Studio", note = "تکایە وێنەکان بنێرە پێش نیوەڕۆ، لەگەڵ the new logo", remindAtRaw = "2026-12-28 11:30:00", employees = team, canEdit = true),
            first, first.copy(id = 6, client = "Sample Bakery", remindAtRaw = "2026-12-29 09:00:00", canEdit = true),
        )))
    }

    @Test fun dockMenu() = picture("0-dock-menu", Tab.Calendar, topBar = true, menu = true, section = Area.Production) {}
    @Test fun dockFolded() = picture("0-dock-folded", Tab.Tools, folded = true) {}

    @Test fun homeOffline() = picture("2-home-offline", Tab.Home, topBar = true) { HomeContent(home(admin).copy(page = null, attendance = null, weather = null, problem = "You're offline."), HomeActions()) }

    @Test
    @Config(qualifiers = "w1000dp-h700dp-large-notlong-notround-any-240dpi-keyshidden-nonav")
    fun homeOnTablet() = picture("2-home-tablet", Tab.Home, topBar = true) { HomeContent(home(admin), HomeActions()) }

    @Test
    @Config(fontScale = 1.3f)
    fun homeInLargeText() = picture("2-home-large-text", Tab.Home, topBar = true) { HomeContent(home(designer), HomeActions()) }

    @Test fun task() = picture("3-task") {
        val task = props("dashboard", DashboardPage.serializer()).todayTasks[1].copy(notes = "تکایە لۆگۆی نوێ بەکاربهێنە، لەگەڵ the winter colours.")
        Box(Modifier.fillMaxWidth().padding(top = 40.dp)) { TaskDetails(task, Access(designer)) }
    }

    @Test fun reminder() = picture("3-reminder") {
        Box(Modifier.fillMaxWidth().padding(top = 40.dp)) { ReminderDetails(props("dashboard", DashboardPage.serializer()).calendarReminders.first(), now) }
    }

    @Test
    @Config(qualifiers = "w411dp-h1150dp-normal-long-notround-any-420dpi-keyshidden-nonav")
    fun month() = picture("4-calendar", Tab.Calendar, topBar = true) { Month(busyMonth(), CalendarModel.Filter()) }

    @Test
    @Config(qualifiers = "w360dp-h1300dp-normal-long-notround-any-420dpi-keyshidden-nonav", fontScale = 1.3f)
    fun monthLargeText() = picture("4-calendar-large-text", Tab.Calendar, topBar = true) { Month(busyMonth(), CalendarModel.Filter(clientId = busyMonth().clientPreviewClients.first().id)) }

    @Test fun monthOfClient() = picture("4-calendar-client", Tab.Calendar, topBar = true) { Month(busyMonth().copy(canCreateTasks = false), CalendarModel.Filter(), isClient = true) }

    @Composable
    private fun Month(page: CalendarPage, filter: CalendarModel.Filter, isClient: Boolean = false) {
        val month = YearMonth.of(2026, 12)
        MonthContent(month, today, page, null, isClient, {}, {}) { CalendarHeader(month, page, filter, isClient, true, {}, {}, {}, {}, {}, {}, if (isClient) null else ({})) }
    }

    /** One day with one piece of work, others with two to seven, as in a real month. */
    private fun busyMonth(): CalendarPage {
        val page = props("calendar", CalendarPage.serializer())
        val some = page.entries.values.flatten()
        return page.copy(entries = page.entries + listOf(7 to 3, 9 to 4, 14 to 7, 18 to 2, 28 to 1).associate { (day, count) ->
            "2026-12-%02d".format(day) to List(count) { some[it % some.size].copy(key = "$day-$it", taskId = day * 100 + it) }
        })
    }
    @Test fun day() = picture("4-day") {
        val page = props("calendar", CalendarPage.serializer())
        DayContent(page.days.keys.minOf { LocalDate.parse(it) }, page, Access(admin), now, {}, {})
    }

    private fun paper(name: String, isPortrait: Boolean, sheet: PrintedMonth) {
        val (width, height) = if (isPortrait) 1190 to 1684 else 1684 to 1190
        val picture = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(picture).apply { drawColor(android.graphics.Color.WHITE) }
        MonthPaper({ _, bold -> if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT }).draw(canvas, sheet, isPortrait, width.toFloat(), height.toFloat())
        File("build/pictures").mkdirs()
        File("build/pictures/$name.png").outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun printed() {
        val month = busyMonth()
        val client = month.entries.values.flatten().firstNotNullOf { it.client }
        val sheet = month.printed(client).single()
        val some = sheet.copy(days = sheet.days + mapOf(LocalDate.of(2026, 12, 8) to PrintedDay(designs = 1), LocalDate.of(2026, 12, 16) to PrintedDay(designs = 1, reels = 1), LocalDate.of(2026, 12, 21) to PrintedDay(production = 1), LocalDate.of(2026, 12, 11) to PrintedDay(designs = 1)))
        paper("8-print-landscape", false, some)
        paper("8-print-portrait", true, some)
        paper("8-print-kurdish", true, some.copy(client = some.client.copy(name = "کافێی چنار لە هەولێر", primaryColor = "#23395B", accentColor = "#F2A541")))
    }
    @Test fun import() = picture("4-import") {
        val page = props("calendar", CalendarPage.serializer())
        val schedule = Schedule("RONA", "KARO", listOf(ScheduleDay(1, listOf(page.clients.first().name, "Mystery"), emptyList()), ScheduleDay(2, emptyList(), listOf(page.clients.last().name))))
        val plan = ScheduleImport("1", "team-december.pdf", YearMonth.of(2026, 12), 1, page.employees.firstOrNull()?.id, null, schedule.rows(YearMonth.of(2026, 12)), page.clients)
        FormBody("Import PDF", "Add ${plan.count} tasks", plan.problem, false, {}, {}) { ImportContent(plan, schedule, null, false, page.copy(recentScheduleImports = listOf(PastImport("1", "team-november.pdf", "2026-11", 38, 2))), {}, {}) {} }
    }
    @Test fun clients() = picture("5-clients", Tab.Tools) {
        ClientsContent(props("clients", ClientsPage.serializer()), null, Access(admin), mapOf("1" to 3), {}, {}, {}, {}, {}, {})
    }
    @Test fun clientOpen() = picture("5-client-open", Tab.Tools) {
        val page = props("clients", ClientsPage.serializer())
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize(), androidx.compose.ui.Alignment.Center) {
            com.violakrd.workspace.ui.clients.OpenFolderContent(page.clients.first(), page.filled(page.clients.first()), {}) {}
        }
    }
    @Test fun colorChoice() = picture("5-color", Tab.Tools) { com.violakrd.workspace.ui.parts.ColorDialog("Main dark color", androidx.compose.ui.graphics.Color(0xFF1F6F54), {}) {} }
    @Test fun playerControls() = picture("5-player", Tab.Tools) {
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize(), androidx.compose.foundation.layout.Arrangement.Center) {
            com.violakrd.workspace.ui.parts.PlayerControls(true, 42_000, 95_000, onPlay = {}) {}
            com.violakrd.workspace.ui.parts.CannotShow("This phone cannot play this file") {}
        }
    }
    @Test fun reportPaper() {
        val report = props("reports", ReportPage.serializer())
        val many = List(34) { place -> report.printedPackages.let { it[place % it.size] } }
        fun sheet(name: String, isPackages: Boolean, page: Int) {
            val paper = com.violakrd.workspace.ui.reports.ReportPaper(report, isPackages, { _, bold -> if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT }, rows = many)
            org.junit.Assert.assertEquals(2, paper.pages)
            val picture = android.graphics.Bitmap.createBitmap(1190, 1684, android.graphics.Bitmap.Config.ARGB_8888)
            paper.draw(android.graphics.Canvas(picture).apply { drawColor(android.graphics.Color.WHITE) }, page, 1190f, 1684f)
            File("build/pictures").mkdirs()
            File("build/pictures/$name.png").outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        sheet("8-report-data", false, 0); sheet("8-report-data-2", false, 1); sheet("8-report-packages", true, 0)
    }
    private fun <T> plain(name: String, type: kotlinx.serialization.KSerializer<T>): T = WorkspaceJson.decodeFromString(type, text(name))
    private val noon = java.time.Instant.parse("2026-12-28T10:41:00Z")
    private val writtenNote = Note(
        "1", "Shoot at the lake", NoteBody.PREFIX + "<h2>Plan</h2><div>Bring <b>two cameras</b> and <i>all</i> batteries.</div><div><input type=\"checkbox\" checked=\"\">Book the boat</div><div><input type=\"checkbox\">کامێراکان بار بکە</div><ul><li>Wide shot</li><li>گرتەی نزیک</li></ul><table><tbody><tr><th>Time</th><th>What</th></tr><tr><td>10:00</td><td>Arrive</td></tr></tbody></table><div>See you there.</div>",
        "2026-12-28T09:20:00.000Z", attachments = listOf(NoteFile("f", "Permit.pdf")),
    )
    @Test fun notesList() = picture("7-notes", Tab.Tools) {
        com.violakrd.workspace.ui.notes.NotesContent(
            Notes(listOf(writtenNote, Note("2", "", NoteBody.PREFIX + "<div>بیرۆکە بۆ ڤیدیۆی نوێ</div><div>سبەی قسە دەکەین</div>", "2026-12-28T07:00:00.000Z"), Note("3", "Music ideas", "Slow piano", "2026-12-24T07:00:00.000Z"), Note("4", "Old list", "", "2026-10-02T07:00:00.000Z", sketch = "x"))),
            null, { it == "2" }, {}, {}, {}, {}, {}, noon,
        )
    }
    private fun notePicture(name: String, isDrawing: Boolean, note: Note = writtenNote) = picture(name, Tab.Tools) {
        com.violakrd.workspace.ui.notes.NoteContent(com.violakrd.workspace.ui.notes.NoteDraft(note, false), kotlinx.coroutines.MainScope(), {}, {}, {}, {}, { null }, {}, startsDrawing = isDrawing)
    }
    @Test fun note() = notePicture("7-note", false)
    @Test fun noteDrawing() = notePicture("7-note-draw", true)
    @Test fun noteNew() = notePicture("7-note-new", false, Note("9", updatedAt = "2026-12-28T09:20:00.000Z"))
    @Test fun workTimer() = picture("6-timer-team", Tab.Tools) {
        com.violakrd.workspace.ui.time.WorkTimerContent(plain("attendance", Attendance.serializer()), 0, true, false, plain("attendance-team", TeamDay.serializer()), null, 0, noon, true, {}, {}, {}, {})
    }
    @Test fun workTimerStaff() = picture("6-timer-staff", Tab.Tools) {
        com.violakrd.workspace.ui.time.WorkTimerContent(plain("attendance", Attendance.serializer()).copy(seconds = 31_000), 0, true, false, null, null, 0, noon, false, {}, null, {}, {})
    }
    private fun manage(name: String, part: com.violakrd.workspace.ui.time.ManagePart) = picture(name, Tab.Tools) {
        com.violakrd.workspace.ui.time.ManageAttendanceContent(plain("attendance-manage", ManagedDay.serializer()), null, LocalDate.of(2026, 12, 28), true, false, {}, {}, {}, startsWith = part)
    }
    @Test fun manageDay() = manage("6-manage-day", com.violakrd.workspace.ui.time.ManagePart.Day)
    @Test fun manageCorrections() = manage("6-manage-corrections", com.violakrd.workspace.ui.time.ManagePart.Corrections)
    @Test fun manageSync() = manage("6-manage-sync", com.violakrd.workspace.ui.time.ManagePart.Sync)
    @Test fun correctionForm() = picture("6-correction", Tab.Tools) {
        FormBody("New correction", "Save correction", null, false, {}, {}) { com.violakrd.workspace.ui.time.CorrectionFields(plain("attendance-manage", ManagedDay.serializer()), CorrectionDraft("8", start = LocalDate.of(2026, 12, 28), checkIn = "10:00")) {} }
    }
    @Test fun talkManager() = talkPicture("6-talk-manager", 7, true)
    @Test fun talkStaff() = talkPicture("6-talk-staff", 8, false)
    private fun talkPicture(name: String, me: Int, reviews: Boolean) = picture(name, Tab.Tools) {
        val chat = plain("attendance-chat", StaffChat.serializer())
        val asked = plain("attendance-requests", RequestPage.serializer()).items.data.filter { reviews || it.userId == me }
        com.violakrd.workspace.ui.time.TalkContent(talk(chat.messages, asked), chat.members.orEmpty(), me, reviews, asked.first().id, plain("attendance-thread", RequestThread.serializer()), false, true, null, {}, { null }, {}, {}, { _, _ -> }, {}, {}, {})
    }
    @Test fun requestForm() = picture("6-request", Tab.Tools) {
        FormBody("New attendance request", "Send request", null, false, {}, {}) { com.violakrd.workspace.ui.time.RequestFields(RequestKind.CheckIn, {}, LocalDate.of(2026, 12, 28), {}, "I am at the client's shop.", {}, null) {} }
    }
    @Test fun clientFolders() = picture("5-client-folders", Tab.Tools) { ClientFoldersContent(props("client", ClientPage.serializer()), null) {} }
    @Test fun clientLogos() = picture("5-client-logos", Tab.Tools) {
        ClientFilesContent(props("client", ClientPage.serializer()), null, ClientSection.Logos, false, FileActions(onDelete = {}), {}, {}, onLogo = {})
    }
    @Test fun clientNotes() = picture("5-client-notes", Tab.Tools) { ClientFilesContent(props("client", ClientPage.serializer()), null, ClientSection.Notes, false, FileActions(), {}, {}) }

    @Test fun production() = picture("4-production", Tab.Calendar) {
        ProductionContent(DayRange.of(YearMonth.of(2026, 12)), props("production-board", ProductionBoard.serializer()), null, {}, { _, _ -> }, {}, {}, {})
    }

    @Test fun productionOfClient() = picture("4-production-client", Tab.Calendar) {
        ClientProductionContent(props("production-month", ProductionMonth.serializer()), null, null, {}, {}, {}, {}, {}, {}, {}) { row ->
            RowCard(row, RowDraft(row), row.canEdit, if (row.version > 0) "Saved" else "Empty", {})
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp-normal-long-notround-any-420dpi-keyshidden-nonav")
    fun reports() = picture("4-reports", Tab.Calendar) {
        ReportsContent(DayRange.of(YearMonth.of(2026, 12)), null, props("reports", ReportPage.serializer()), null, true, {}, {}, {}, {}, {}, {}, paper = { com.violakrd.workspace.ui.reports.PaperRow({}, {}, {}) })
    }
    @Test fun lateWork() = picture("4-late-work", Tab.Calendar) {
        LateWorkContent(props("late-work", LateWorkPage.serializer()), null, setOf(61, 62), {}, {}, {}, { _, _ -> }, {})
    }

    private fun tools(account: Account) = @Composable {
        ToolsContent(Access(account), emptyList(), read("section-updates", SectionUpdates.serializer()), read("attendance", Attendance.serializer()), 0L) {}
    }

    @Test
    @Config(qualifiers = tall)
    fun toolsOfAdmin() = picture("5-tools-admin", Tab.Tools, topBar = true, content = tools(admin))
    @Test
    @Config(qualifiers = tall)
    fun toolsInWinter() = picture("5-tools-winter", Tab.Tools, topBar = true, winter = true, content = tools(designer))
    @Test
    @Config(qualifiers = tall, fontScale = 1.3f)
    fun toolsOfClient() = picture("5-tools-client-large-text", Tab.Tools, topBar = true, content = tools(client))

    private fun profile(account: Account, isWinter: Boolean = false) = @Composable {
        ProfileContent(account, Access(account), mapOf("users" to 2, "activity-log" to 14), SnowChoices(isWinter, WinterMusic.State.Off), {}, {}, {})
    }

    @Test
    @Config(qualifiers = tall)
    fun profileOfAdmin() = picture("6-profile-admin", Tab.Profile, topBar = true, content = profile(admin))
    @Test
    @Config(qualifiers = tall)
    fun profileInWinter() = picture("6-profile-winter", Tab.Profile, topBar = true, winter = true, content = profile(designer, isWinter = true))
    @Test
    @Config(qualifiers = tall, fontScale = 1.3f)
    fun profileOfClient() = picture("6-profile-client-large-text", Tab.Profile, topBar = true, content = profile(client))
    @Test fun inbox() = picture("7-inbox") { InboxContent(read("inbox", Inbox.serializer()).items, now, listOf(Applicant(3, "Lana Test", "lana@example.com"))) {} }

    // Step 8
    @kotlinx.serialization.Serializable private class Logins(val items: List<SavedLogin>)
    @kotlinx.serialization.Serializable private class Board(val board: InspirationBoard)
    private val logins get() = read("passwords", Logins.serializer()).items
    private val board get() = read("inspiration", Board.serializer()).board
    @Test fun passwordsLocked() = picture("b8-passwords-locked", Tab.Tools) { LockedContent(true, {}, {}, {}) }
    @Test fun passwords() = picture("b8-passwords", Tab.Tools) { PasswordsContent(logins, null, {}, {}, {}, {}) }
    @Test fun login() = picture("b8-password", Tab.Tools) { LoginContent(logins[0], {}, { _, _ -> }, {}, {}) }
    @Test fun loginOfStaff() = picture("b8-password-staff", Tab.Tools) { LoginContent(logins[0], {}, { _, _ -> }, null, null, startsShown = true) }
    @Test fun inspiration() = picture("b8-inspiration", Tab.Tools) { InspirationContent(board, null, {}, {}, {}, {}) }
    @Test fun ideas() = picture("b8-ideas", Tab.Tools) { IdeasContent("Coffee shops", board.items, null, {}, {}, {}, {}, {}, {}, {}) }
    @Test fun ideaForm() = picture("b8-idea-form") { FormBody("Add ideas", "Save", null, true, {}, {}) { IdeaFields(emptyList(), {}, "https://www.instagram.com/p/example", {}, "ڕووناکی گەرم", {}, "Fetching link cover…") } }
    @Test fun idea() = picture("b8-idea") { IdeaDetails(board.items[0], {}, {}, {}, {}) }
    @Test fun supportOfClient() = picture("b8-support-client", Tab.Tools) { SupportContent(read("support", SupportHome.serializer()).copy(isManager = false, phone = null), null, true, {}, {}, {}, {}, {}, {}) }
    @Test fun supportOfManager() = picture("b8-support-manager", Tab.Tools) { SupportContent(read("support", SupportHome.serializer()), null, false, {}, {}, {}, {}, {}, {}) }
    @Test fun supportTalk() = picture("b8-support-talk", Tab.Tools) { SupportTalkContent(read("support-thread", SupportTalk.serializer()), null, "Karo Test", true, "", {}, false, {}, {}, {}, {}, {}) }
    @Test fun supportAsk() = picture("b8-support-ask") { FormBody("New conversation", "ناردن", null, false, {}, {}) { SupportQuestion(SupportLanguage.Kurdish, {}, "video") {} } }
    @Test fun feedback() = picture("b8-feedback", Tab.Tools) { FeedbackContent(read("feedback", FeedbackPage.serializer()), null, {}, {}, {}) }
    @Test fun feedbackForm() = picture("b8-feedback-form") { FormBody("Edit your rating", "Save rating", null, false, {}, {}) { FeedbackFields(4, {}, "زۆر باشە", {}, {}) } }
    @Test fun services() = picture("b8-services", Tab.Tools) { ServicesScreen({}, startsWith = 2) }
    @Test @Config(qualifiers = "w411dp-h1700dp-normal-long-notround-any-420dpi-keyshidden-nonav") fun packages() = picture("b8-packages", Tab.Tools) { PackagesScreen {} }
    private fun sponsor(name: String, status: String = "running", isAdmin: Boolean = true) = picture(name, Tab.Tools) {
        SponsorContent(read("sponsor-campaigns", Campaigns.serializer()), null, false, SponsorPeriod.Month, DayRange(LocalDate.of(2026, 12, 1), today), now, {}, { _, _ -> }, {}, if (isAdmin) ({}) else null, {}, startsWith = status)
    }
    @Test @Config(qualifiers = "w411dp-h1500dp-normal-long-notround-any-420dpi-keyshidden-nonav") fun sponsorOfAdmin() = sponsor("b8-sponsor", "")
    @Test @Config(qualifiers = "w360dp-h1500dp-normal-long-notround-any-420dpi-keyshidden-nonav", fontScale = 1.3f) fun sponsorLargeText() = sponsor("b8-sponsor-large-text", "error", isAdmin = false)
    @Test @Config(qualifiers = "w411dp-h1900dp-normal-long-notround-any-420dpi-keyshidden-nonav") fun campaign() = picture("b8-campaign", Tab.Tools) {
        CampaignContent(read("sponsor-report", CampaignReport.serializer()), null, false, SponsorPeriod.Month, DayRange(LocalDate.of(2026, 12, 1), today), now, {}, {})
    }
    @Test @Config(qualifiers = "w411dp-h1100dp-normal-long-notround-any-420dpi-keyshidden-nonav") fun sponsorSettings() = picture("b8-sponsor-settings", Tab.Tools) {
        SponsorSettingsContent(
            SponsorSettings("https://ads.example.com", true), null, "https://ads.example.com", {}, "", {}, false, SponsorTest(false, listOf(SponsorTest.Step("health", true, version = "2.1"), SponsorTest.Step("accounts", false, "API key is wrong. Check Meta Ads API Settings."))),
            listOf(SponsorClient(9, "Client Test", "client@example.com", business = "Test Cafe"), SponsorClient(10, "Old Test", "old@example.com", false)), null, {}, {}, {}, {}, {},
        )
    }

    private val space get() = props("space", BoardPage.serializer()).trimmed()
    private fun board(name: String, page: BoardPage?, view: BoardView, scene: BoardScene.() -> Unit = {}) = picture(name) {
        val held = androidx.compose.runtime.remember { BoardScene(view).apply(scene) }
        BoardContent(page, "Winter campaign", if (page == null) "You're offline." else null, held, emptyMap(), true, false, BoardTools(onTask = {}, onUndo = {}), BoardActions(), {}, {}, {}, {})
    }
    @Test fun spaces() = picture("b9-spaces", Tab.Calendar, section = Area.Spaces) { SpacesContent(props("spaces", SpacesPage.serializer()), null, now, {}, {}, {}, {}, {}) {} }
    @Test @Config(fontScale = 1.3f) fun spacesAsList() = picture("b9-spaces-list", Tab.Calendar, section = Area.Spaces) { SpacesContent(props("spaces", SpacesPage.serializer()), null, now, {}, {}, {}, {}, {}, startsAsList = true) {} }
    @Test fun spacesNone() = picture("b9-spaces-none", Tab.Calendar, section = Area.Spaces) { SpacesContent(SpacesPage(canEdit = true), null, now, {}, {}, {}, {}, {}) {} }
    @Test fun boardWhole() = board("b9-board", space, BoardView(20f, 150f, 0.34f))
    @Test fun boardNear() = board("b9-board-near", space, BoardView(12f, -20f, 0.95f)) { waiting = BoardItem(31) to true }
    @Test fun boardRight() = board("b9-board-right", space, BoardView(-600f, 40f, 0.9f)) { pulled = Triple(BoardItem(33), true, BoardPoint(800f, 420f)) }
    @Test fun boardOfReader() = board("b9-board-reader", space.copy(canEdit = false), BoardView(12f, 40f, 0.6f))
    @Test fun boardEmpty() = board("b9-board-empty", space.copy(cards = emptyList(), lines = emptyList()), BoardView())
    @Test fun boardOffline() = board("b9-board-offline", null, BoardView())
    @Test fun cardOfText() = picture("b9-card") { Box(Modifier.background(Viola.raised).padding(top = 30.dp)) { CardDetails(space.cards[0], space, true, CardChoices()) } }
    @Test fun cardOfReference() = picture("b9-card-reference") { Box(Modifier.background(Viola.raised).padding(top = 30.dp)) { CardDetails(space.cards[2], space, true, CardChoices()) } }
    @Test fun cardOfTask() = picture("b9-card-task") { Box(Modifier.background(Viola.raised).padding(top = 30.dp)) { CardDetails(space.cards.last(), space, true, CardChoices()) } }
    @Test fun cardText() = picture("b9-text-form") { FormBody("Opening line", "Save", null, false, {}, {}) { TextFields(com.violakrd.workspace.ui.notes.RichCursor(BoardText.read(space.cards[0].words + "\n" + space.cards[1].words))) } }
    @Test fun cardFiles() = picture("b9-files-form") { FormBody("Add files or links", "Add", null, true, {}, {}) { ReferenceFields(emptyList(), {}, "https://example.com", {}, "Sending file 1 of 3…") } }
    @Test fun cardTask() = picture("b9-task-form") { FormBody("New task", "Create", null, false, {}, {}) { TaskFields(BoardTask(1, 7, 2, today), space) {} } }

    private fun alerts(name: String, state: AlertState, problem: String? = null) = picture(name, Tab.Profile) { AlertsContent(state, false, problem, {}, {}, {}, {}, {}) }
    @Test fun alertsOn() = alerts("c10-alerts-on", AlertState.On)
    @Test @Config(fontScale = 1.5f) fun alertsBlocked() = alerts("c10-alerts-blocked", AlertState.Blocked)
    @Test fun alertsProblem() = alerts("c10-alerts-problem", AlertState.Off, "You're offline.")
    @Test fun alertsUnavailable() = alerts("c10-alerts-none", AlertState.Unavailable)

    /** The reminder card as the phone unfolds it, on the phone's own light ground. */
    private fun reminders(name: String, vararg cards: ReminderCard) = picture(name) {
        val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
        val note = androidx.compose.runtime.remember {
            com.violakrd.workspace.alerts.ReminderShade(context).take(System.currentTimeMillis(), cards.toList())
            context.getSystemService(android.app.NotificationManager::class.java).activeNotifications.single().notification
        }
        androidx.compose.foundation.layout.Column(Modifier.background(androidx.compose.ui.graphics.Color(0xFFF8F9FD)).padding(16.dp), androidx.compose.foundation.layout.Arrangement.spacedBy(24.dp)) {
            @Suppress("DEPRECATION")
            for (view in listOf(note.bigContentView, note.contentView)) androidx.compose.ui.viewinterop.AndroidView({ view.apply(it, android.widget.FrameLayout(it)) }, Modifier.fillMaxWidth())
        }
    }
    private fun reminder(id: String, name: String, note: String, minutes: Long, colors: String, more: Int = 0) =
        ReminderCard(id, name, note, System.currentTimeMillis() / 1000 + minutes * 60 - 7, more, colors)
    @Test fun reminderCard() = reminders(
        "c11-card", reminder("r1", "Green Test Cafe & Restaurant", "Send the menu video and the three photos of the new dessert to the owner before the evening", 90, "0f5c3a,0a3a25,ffffff,8fe0b8", more = 1),
        reminder("r2", "Blue Test Gym", "ڤیدیۆی نوێ بنێرە بۆ کڕیار", 156, "123a8c,2a6be0,ffffff,8fb0e0"), reminder("t3", "White Test Shop", "Confirm the design for the new opening day offer", 223, "efeae0,d8cfbd,1a1a1a,8a7a5a"),
        reminder("t4", "Test", "", 300, ""),
    )
    @Test fun reminderCardLate() = reminders("c11-card-late", reminder("r1", "Green Test Cafe", "Send the menu video and the three photos of the new dessert to the owner before the evening", -1, "0f5c3a,0a3a25,ffffff,8fe0b8"))

    private fun widget(name: String, page: DashboardPage?, rows: Int, height: Int) = picture(name) {
        val at = page?.today?.atTime(13, 0)?.atZone(WorkspaceZone)?.toInstant() ?: now
        androidx.compose.ui.viewinterop.AndroidView({ com.violakrd.workspace.widget.TodayWidget.views(it.applicationContext, page, at, rows).apply(it.applicationContext, android.widget.FrameLayout(it)) }, Modifier.padding(24.dp).fillMaxWidth().height(height.dp))
    }
    @Test fun widgetLarge() = widget("c12-widget", props("dashboard", DashboardPage.serializer()), 5, 280)
    @Test fun widgetSmall() = widget("c12-widget-small", props("dashboard", DashboardPage.serializer()), 1, 110)
    @Test fun widgetSignedOut() = widget("c12-widget-out", null, 3, 110)

    private fun chosen(name: String, type: String) = Chosen(android.net.Uri.parse("content://media/$name"), Upload(name, type, 2_000_000) { ByteArray(0).inputStream() })
    @Test fun share() = picture("c12-share") {
        val files = listOf(chosen("IMG_2041.jpg", "image/jpeg"), chosen("وێنەی نوێ.png", "image/png"), chosen("brief.pdf", "application/pdf"))
        ShareContent(files, Shared(SharedWords("", "For the winter campaign https://www.example.com/p/1"), files.map { it.address }), Access(admin), {}, {}, {}, {})
    }
    @Test @Config(fontScale = 1.5f) fun shareToClient() = picture("c12-share-client") { FormBody("Client folder", "Upload", null, false, {}, {}) { ShareToClient(props("clients", ClientsPage.serializer()).clients, 1, {}, ClientSection.Logos, {}) } }
    @Test fun updateReady() = picture("c12-update") { UpdateContent(AppUpdate.Step.Ready) {} }
    @Test fun updateLoading() = picture("c12-update-loading") { UpdateContent(AppUpdate.Step.Loading(42)) {} }
    @Test @Config(fontScale = 1.5f) fun updateAllow() = picture("c12-update-allow") { UpdateContent(AppUpdate.Step.Allow) {} }
}

private const val tall = "w411dp-h2100dp-normal-long-notround-any-420dpi-keyshidden-nonav"
