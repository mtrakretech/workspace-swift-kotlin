package com.violakrd.workspace

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.home.ReminderActions
import com.violakrd.workspace.ui.home.RemindersCard
import com.violakrd.workspace.ui.shell.DockFold
import com.violakrd.workspace.ui.shell.Navigator
import com.violakrd.workspace.ui.shell.Place
import com.violakrd.workspace.ui.shell.open
import com.violakrd.workspace.ui.shell.Tab
import com.violakrd.workspace.ui.shell.calendarSections
import com.violakrd.workspace.ui.shell.follow
import com.violakrd.workspace.ui.profile.ProfileContent
import com.violakrd.workspace.ui.theme.ViolaTheme
import com.violakrd.workspace.ui.tools.ToolsContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.violakrd.workspace.core.Applicant
import com.violakrd.workspace.core.InboxItem
import com.violakrd.workspace.ui.inbox.InboxContent
import com.violakrd.workspace.ui.start.smileAt
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** What happens after a touch or a link, which the pictures cannot show. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1400dp-420dpi", application = android.app.Application::class)
class BehaviourTest {
    @get:Rule val rule = createComposeRule()

    private fun access(type: AccountType, vararg roles: String, permissions: List<String> = emptyList()) =
        Access(Account(7, "rona@example.com", "Rona Test", roles = roles.toList(), permissions = permissions, accountType = type))
    private val admin = access(AccountType.SuperAdmin, "super-admin")
    private val client = access(AccountType.Client, "client")

    private fun navigator() = Navigator(mutableStateOf(Tab.Home), Tab.entries.associateWith { NavBackStack<NavKey>(it.root) })

    private fun Navigator.to(link: String, access: Access, day: (String?, Int?) -> Unit = { _, _ -> }, reminders: (String?) -> Unit = {}) =
        follow(Destination.parse(link), access, day, reminders)

    private fun openNote(body: String, isDrawing: Boolean = false): com.violakrd.workspace.ui.notes.NoteDraft {
        val draft = com.violakrd.workspace.ui.notes.NoteDraft(Note("1", "Trip", body, "2026-12-28T10:00:00.000Z"), isNew = false)
        rule.setContent { ViolaTheme { com.violakrd.workspace.ui.notes.NoteContent(draft, androidx.compose.runtime.rememberCoroutineScope(), {}, {}, {}, {}, { null }, {}, startsDrawing = isDrawing) } }
        return draft
    }
    private val com.violakrd.workspace.ui.notes.NoteDraft.html get() = note.body.removePrefix(NoteBody.PREFIX)

    @Test fun `writing, bold and a step back in a note`() {
        val draft = openNote("one")
        assertFalse(draft.isChanged)
        val field = rule.onNodeWithContentDescription("Note body")
        field.performTextInputSelection(androidx.compose.ui.text.TextRange(3))
        field.performTextInput(" two")
        assertEquals("<div>one two</div>", draft.html)
        rule.onNodeWithContentDescription("Bold").performClick()
        field.performTextInput(" three")
        assertEquals("<div>one two<b> three</b></div>", draft.html)
        rule.onNodeWithContentDescription("Checklist").performClick()
        assertTrue(draft.html, "checkbox" in draft.html)
        while (draft.canUndo) rule.onNodeWithContentDescription("Undo").performClick()
        rule.waitForIdle()
        // Back at the start the old text is there letter for letter, also in the field.
        assertEquals("one", draft.note.body)
        field.performTextInput("!")
        assertTrue(draft.html, "one" in draft.html && "two" !in draft.html)
    }

    @Test fun `every press of the capture button is a photo or a film, never nothing`() {
        val done = mutableListOf<String>()
        val films = mutableStateOf(false)
        rule.setContent { ViolaTheme { com.violakrd.workspace.ui.stories.CameraLook(
            films.value, false, com.violakrd.workspace.ui.stories.FlashWay.Off, "", false, "", false, StoryFeed.Can(post = true, photo = true, video = true), null, { 1f }, {}, {},
            onPhoto = { done += "photo" }, onFilm = { films.value = true; done += "film" }, onStop = { isShort -> films.value = false; done += if (isShort) "photo instead" else "end" }, onZoom = {}, onFlip = {}, onGallery = {}, onClose = {},
        ) {} } }
        fun press(milliseconds: Long): List<String> {
            done.clear()
            rule.onNodeWithContentDescription("Take a photo, hold for video").performTouchInput { down(center); advanceEventTime(milliseconds); up() }
            rule.mainClock.advanceTimeBy(1_000); rule.waitForIdle()
            return done.toList()
        }
        for (one in listOf(20L, 90L, 150L, 190L)) assertEquals("$one ms", listOf("photo"), press(one))
        assertEquals(listOf("film", "photo instead"), press(300))
        assertEquals(listOf("film", "end"), press(1_500))
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `a touch on a box ticks it and one on its words does not`() {
        val draft = openNote(NoteBody.PREFIX + "<div><input type=\"checkbox\">Book the boat</div>")
        val field = rule.onNodeWithContentDescription("Note body")
        field.performTouchInput { click(Offset(width * 0.25f, 30f)) }
        assertFalse("checked" in draft.html)
        rule.mainClock.advanceTimeBy(1_000)
        field.performTouchInput { click(Offset(12f, 30f)) }
        rule.waitForIdle()
        assertTrue(draft.html, "checked=\"\"" in draft.html)
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `a stroke becomes a picture and can be taken back`() {
        val draft = openNote("one", isDrawing = true)
        rule.onNodeWithContentDescription("Note body").performTouchInput { down(Offset(60f, 60f)); moveTo(Offset(200f, 120f)); moveTo(Offset(300f, 90f)); up() }
        rule.waitUntil(5_000) { draft.sketch != null }
        assertTrue(draft.sketch!!.startsWith("data:image/png;base64,"))
        assertTrue(com.violakrd.workspace.ui.notes.Sketch.read(draft.sketch)!!.width > 100)
        rule.onNodeWithContentDescription("Undo").performClick()
        rule.waitForIdle()
        assertEquals(null, draft.sketch)
    }

    @Test fun `every address of an alert opens a native screen`() {
        val links = listOf(
            "/?story=88", "/?support=t-1", "/?approvals=1", "/?conversation=9", "/?notifications=1", "/?tool=stories", "/?tool=inspiration", "/?tool=logo-branding-brief",
            "/?tool=social-media-brief", "/?tool=feedback", "/?tool=attendance-requests", "/?tool=password-manager", "/clients-calendar/dashboard#reminder-12",
            "/clients-calendar/calendar?date=2026-12-28", "/clients-calendar/tasks", "/clients-calendar/production-team/4?month=2026-12", "/clients-calendar/reports",
            "/clients-calendar/reports/late-work", "/clients-calendar/clients/6?section=Logos", "/clients-calendar/users", "/clients-calendar/roles", "/clients-calendar/spaces",
            "/clients-calendar/settings", "/clients-calendar/settings/telegram", "/clients-calendar/activity-logs", "/?unknown=1",
        )
        for (link in links) assertTrue(link, navigator().to(link, admin))
    }

    @Test fun `a client cannot follow a link into the team's parts`() {
        for (link in listOf("/clients-calendar/production-team/4", "/clients-calendar/users", "/?approvals=1", "/clients-calendar/spaces", "/?tool=password-manager", "/clients-calendar/settings/telegram", "/clients-calendar/reports/late-work")) {
            val navigator = navigator()
            assertFalse(link, navigator.to(link, client))
            assertEquals(link, Place.Home, navigator.top)
        }
    }

    @Test fun `an open folder leads straight into one of its parts`() {
        val chosen = mutableListOf<Any>()
        val page = ClientsPage(listOf(Client(4, "Cedar", description = "Warm and calm")))
        val open = androidx.compose.runtime.mutableStateOf<Int?>(null)
        rule.mainClock.autoAdvance = false
        rule.setContent { ViolaTheme { com.violakrd.workspace.ui.clients.ClientsContent(page, null, client, emptyMap(), {}, { open.value = it.id; chosen += "all" }, {}, {}, {}, {}, opened = open.value, onSection = { _, it -> chosen += it }) } }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithContentDescription("Cedar").performClick()
        rule.mainClock.advanceTimeBy(1_500)
        // The name flies out as far as the title of the page allows, and can be pressed there.
        val folder = rule.onNodeWithContentDescription("Cedar").fetchSemanticsNode().boundsInRoot
        rule.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(folder.center.x - 10 * density, folder.top + 24 * density)) }
        rule.mainClock.advanceTimeBy(200)
        assertEquals(listOf<Any>("all", ClientSection.Brief), chosen)
    }

    @Test fun `Viola AI stands in the chats and leads back to them`() {
        val navigator = navigator()
        navigator.select(Tab.Tools)
        navigator.open(Area.Assistant)
        assertEquals(Place.Assistant, navigator.top)
        navigator.back()
        assertEquals(Place.Chats, navigator.top)
        navigator.back()
        assertEquals(Tab.Home, navigator.tab)
    }

    @Test fun `an alert about one message opens the chat at that message`() {
        val navigator = navigator()
        assertTrue(navigator.to("/?chat=a1&message=m7", client))
        assertEquals(Place.ChatRoom("a1"), navigator.top); assertEquals("m7", navigator.chatMessage)
        // An ordinary message opens where the reading stopped.
        assertTrue(navigator.to("/?chat=a1", client)); assertEquals(null, navigator.chatMessage)
    }

    @Test fun `an alert of a chat opens it over the list, also from another chat`() {
        val navigator = navigator()
        assertTrue(navigator.to("/?chat=a1", client))
        navigator.open(Place.ChatInfo("a1"))
        assertTrue(navigator.to("/?chat=b2", client))
        assertEquals(Place.ChatRoom("b2"), navigator.top)
        navigator.back()
        assertEquals(Place.Chats, navigator.top)
    }

    @Test fun `a reminder uncovers Home and names itself`() {
        val navigator = navigator()
        navigator.open(Place.Inbox)
        var named: String? = null
        navigator.to("viola://reminder/r12", client, reminders = { named = it })
        assertEquals(Place.Home, navigator.top)
        assertEquals("r12", named)
    }

    @Test fun `a day opens the calendar itself, not the part that was open`() {
        val navigator = navigator()
        navigator.openSection(Area.Production)
        assertEquals(Area.Production, navigator.section)
        var opened: Pair<String?, Int?>? = null
        navigator.to("/clients-calendar/calendar?task=41&date=2026-12-28", admin, day = { day, task -> opened = day to task })
        assertEquals(Place.Calendar, navigator.top)
        assertEquals("2026-12-28" to 41, opened)
    }

    @Test fun `the part that is open stays where it was`() {
        val navigator = navigator()
        navigator.openSection(Area.Reports)
        navigator.open(Place.LateWork)
        navigator.select(Tab.Home)
        navigator.openSection(Area.Reports)
        assertEquals(Place.LateWork, navigator.top)
        navigator.openSection(Area.Spaces)
        assertEquals(Area.Spaces, navigator.section)
    }

    @Test fun `the dock's menu holds only what a person may open`() {
        assertEquals(listOf(Area.Calendar, Area.Production, Area.Spaces, Area.Reports), calendarSections(admin::canOpen))
        assertEquals(listOf(Area.Calendar, Area.Reports), calendarSections(client::canOpen))
    }

    @Test fun `the dock folds on the way down and comes back on the way up`() {
        val fold = DockFold()
        fun move(by: Float, left: Float = 0f) = fold.onPostScroll(Offset(0f, by), Offset(0f, left), NestedScrollSource.UserInput)
        fold.at("home")
        move(-70f)
        assertFalse("still near the top", fold.folded)
        move(-30f)
        assertTrue(fold.folded)
        move(10f)
        assertTrue("a small move back is not enough", fold.folded)
        move(10f)
        assertFalse(fold.folded)
        move(-200f)
        assertTrue(fold.folded)
        move(0f, left = 5f)
        assertFalse("the list stands at its top", fold.folded)
        move(-200f)
        fold.at("tools")
        assertFalse("another place starts with the whole dock", fold.folded)
    }

    private fun reminder(canEdit: Boolean) = Reminder(5, "Call about the menu", "2026-12-28 15:00:00", client = "Cedar Cafe", userId = 7, employee = "Rona Test", canComplete = true, canEdit = canEdit)

    @Test fun `Done asks first and then finishes the reminder once`() {
        var finished = 0
        rule.setContent { ViolaTheme { RemindersCard(listOf(reminder(true)), Instant.parse("2026-12-28T12:30:00Z"), 7, ReminderActions(finish = { finished++ })) } }
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Call about the menu", substring = true, useUnmergedTree = true).performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Done", useUnmergedTree = true).performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Mark this reminder done?").assertIsDisplayed()
        assertEquals(0, finished)
        rule.onNodeWithText("Mark done").performClick()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(1, finished)
    }

    @Test fun `before its time a reminder says when it can be done, and only its owner edits it`() {
        rule.setContent { ViolaTheme { RemindersCard(listOf(reminder(false)), Instant.parse("2026-12-28T11:20:00Z"), 7, ReminderActions()) } }
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("At 3:00", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Edit", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("Delete", useUnmergedTree = true).assertDoesNotExist()
    }

    private fun tools(access: Access, onOrder: ((List<String>) -> Unit)?, onOpen: (Area) -> Unit) =
        rule.setContent { ViolaTheme { ToolsContent(access, emptyList(), null, null, 0L, onOrder, onOpen) } }

    @Test fun `an administrator holds a card and drops it on another place, and nothing opens`() {
        var order: List<String>? = null
        val opened = mutableListOf<Area>()
        tools(admin, { order = it }) { opened += it }
        val from = rule.onNodeWithText("Password Manager").fetchSemanticsNode().boundsInRoot.center
        val to = rule.onNodeWithText("Notes").fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput {
            down(from)
            advanceEventTime(900)
            moveTo(from + (to - from) / 2f)
            moveTo(to)
            up()
        }
        rule.waitForIdle()
        assertEquals(movedToolOrder(emptyList(), Tool.Passwords, Tool.Notes), order)
        assertEquals(emptyList<Area>(), opened)
        rule.onNodeWithText("Notes").performClick()
        assertEquals(listOf(Area.Notes), opened)
    }

    @Test fun `nobody else can move a card`() {
        tools(client, null) {}
        rule.onNodeWithText("Notes").assertIsDisplayed()
        val actions = rule.onNodeWithText("Notes", useUnmergedTree = false).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
        assertTrue(actions.isNullOrEmpty())
    }

    @Test fun `the profile shows administration to an administrator only, and asks before the log out`() {
        var out = 0
        rule.setContent { ViolaTheme { ProfileContent(client.account, client, emptyMap(), {}, {}, {}, { out++ }) } }
        for (hidden in listOf("Users", "Roles", "Announcements", "SEO Viola", "Telegram", "Calendar settings", "Stories archive")) rule.onNodeWithText(hidden).assertDoesNotExist()
        rule.onNodeWithText("Log Out").performScrollTo().performClick()
        assertEquals(0, out)
        rule.onNodeWithText("Log out of Viola?").assertIsDisplayed()
        rule.onAllNodesWithText("Log Out")[1].performClick()
        assertEquals(1, out)
    }

    @Test fun `the inbox keeps reminders apart, and a waiting person leads to the approval`() {
        var reviewed = 0
        val items = listOf(InboxItem(1, "New story"), InboxItem(2, "Call the printer", isReminder = true))
        rule.setContent { ViolaTheme { InboxContent(items, java.time.Instant.parse("2026-12-28T11:20:00Z"), listOf(Applicant(3, "Lana Test")), { reviewed++ }) {} } }
        rule.onNodeWithText("Call the printer").assertExists()
        rule.onNodeWithText("News").performClick()
        rule.onNodeWithText("Call the printer").assertDoesNotExist()
        rule.onNodeWithText("Lana Test").performClick()
        assertEquals(1, reviewed)
        rule.onNodeWithText("Reminders", substring = true).performClick()
        rule.onNodeWithText("Call the printer").assertExists()
        rule.onNodeWithText("Lana Test").assertDoesNotExist()
    }

    @Test fun `after an update the inbox leads to what is new, but not among the reminders`() {
        var opened = 0
        rule.setContent { ViolaTheme { InboxContent(emptyList(), Instant.parse("2026-12-28T11:20:00Z"), onNews = { opened++ }) {} } }
        rule.onNodeWithText("Nothing here yet").assertDoesNotExist()
        rule.onNodeWithText("Viola is updated").performClick()
        assertEquals(1, opened)
        rule.onNodeWithText("Reminders").performClick()
        rule.onNodeWithText("Viola is updated").assertDoesNotExist()
    }

    @Test fun `a face rests, smiles once and rests again`() {
        val moments = (0..999).map { smileAt(3, 3f, it / 1000f) }
        assertEquals(1, moments.first())
        assertEquals(1, moments.last())
        assertEquals(listOf(1, 2, 3, 2, 3, 2, 1), moments.fold(emptyList<Int>()) { seen, one -> if (seen.lastOrNull() == one) seen else seen + one })
    }

    @Test fun `another account of a service starts hidden`() {
        val logins = listOf(SavedLogin(1, "Studio", null, "one@example.com", "first-invented"), SavedLogin(2, "Studio", null, "two@example.com", "second-invented"))
        val shown = androidx.compose.runtime.mutableStateOf(logins[0])
        rule.setContent { ViolaTheme { com.violakrd.workspace.ui.tools.LoginContent(LoginGroup("x", logins), shown.value, {}, { shown.value = it }, { _, _ -> }, null, null, null) } }
        rule.onNodeWithContentDescription("Show password").performClick()
        rule.onNodeWithText("first-invented").assertExists()
        rule.onAllNodesWithText("two@example.com").onFirst().performClick()
        assertEquals(2, shown.value.id)
        rule.onNodeWithText("second-invented").assertDoesNotExist()
        rule.onNodeWithText("Add another account").assertDoesNotExist()
    }

    @Test fun `a password stays hidden until it is asked for, and staff cannot change it`() {
        val login = SavedLogin(1, "Test Service", "https://service.example.com", "team@example.com", "not-a-real-one")
        val copied = mutableListOf<String>()
        rule.setContent { ViolaTheme { com.violakrd.workspace.ui.tools.LoginContent(LoginGroup("x", listOf(login)), login, {}, {}, { words, _ -> copied += words }, null, null, null) } }
        rule.onNodeWithText("not-a-real-one").assertDoesNotExist()
        rule.onNodeWithContentDescription("Copy password").performClick()
        assertEquals(listOf("not-a-real-one"), copied)
        rule.onNodeWithText("not-a-real-one").assertDoesNotExist()
        rule.onNodeWithContentDescription("Show password").performClick()
        rule.onNodeWithText("not-a-real-one").assertExists()
        rule.onNodeWithContentDescription("Edit").assertDoesNotExist()
        rule.onNodeWithContentDescription("Delete").assertDoesNotExist()
    }

    @Test fun `a support link opens its conversation, and only the team reaches the passwords`() {
        val navigator = navigator()
        assertTrue(navigator.to("/?support=33333333-3333-4333-8333-333333333333", client))
        assertEquals(Place.SupportTalk("33333333-3333-4333-8333-333333333333"), navigator.top)
        assertFalse(navigator().to("/?tool=password-manager", client))
        assertFalse(navigator().to("/?tool=inspiration", client))
        val open = navigator()
        assertTrue(open.to("/?tool=password-manager", admin))
        assertEquals(Place.Passwords, open.top)
    }

    @Test fun `campaigns are found by status and by words`() {
        val data = WorkspaceJson.decodeFromString(Campaigns.serializer(), java.io.File(System.getProperty("fixtures"), "sponsor-campaigns.json").readText())
        val days = com.violakrd.workspace.ui.planning.DayRange(java.time.LocalDate.of(2026, 12, 1), java.time.LocalDate.of(2026, 12, 28))
        rule.setContent { ViolaTheme { com.violakrd.workspace.ui.sponsor.SponsorContent(data, null, false, SponsorPeriod.Month, days, java.time.Instant.parse("2026-12-28T11:00:00Z"), {}, { _, _ -> }, {}, null, {}) } }
        rule.onNodeWithText("Winter offer").assertExists()
        rule.onNodeWithText("Payment failed. Check the card.").assertDoesNotExist()
        rule.onNodeWithText("Error 1").performClick()
        rule.onNodeWithText("Payment failed. Check the card.").assertExists()
        rule.onNodeWithText("Winter offer").assertDoesNotExist()
        rule.onNodeWithText("Search campaigns").performTextInput("winter")
        rule.onNodeWithText("Show all 1").performClick()
        rule.onNodeWithText("Winter offer").assertExists()
    }

    // A board. One dp of the test's screen is 2.625 points, and the canvas begins at its top left corner.

    private val boardPage = WorkspaceJson.decodeFromJsonElement(
        BoardPage.serializer(), (WorkspaceJson.parseToJsonElement(java.io.File(System.getProperty("fixtures"), "space.json").readText()) as kotlinx.serialization.json.JsonObject).getValue("props"),
    ).trimmed()
    private val told = mutableListOf<String>()

    private fun openBoard(isHand: Boolean = false, canEdit: Boolean = true): com.violakrd.workspace.ui.spaces.BoardScene {
        val scene = com.violakrd.workspace.ui.spaces.BoardScene(BoardView(40f, 0f, 1f))
        rule.setContent {
            ViolaTheme {
                com.violakrd.workspace.ui.spaces.BoardCanvas(
                    boardPage.copy(canEdit = canEdit), scene, emptyMap(), true, isHand,
                    com.violakrd.workspace.ui.spaces.BoardActions(
                        { told += "open ${it.id}" }, { told += "hold ${it.id}" }, { item, from, to -> told += "drop ${item.id} $from $to" }, { from, isRight, to -> told += "join ${from.id} $isRight ${to.id}" }, { wire, _ -> told += "line ${wire.line?.id}" },
                    ),
                )
            }
        }
        rule.waitForIdle()
        return scene
    }
    private fun at(x: Int, y: Int) = Offset(x * 2.625f, y * 2.625f)

    // The first card lies at 40, 80, so on this screen its title begins at 80, 80.
    @Test fun `a card moves by its title and the board by everything else`() {
        val scene = openBoard()
        rule.onRoot().performTouchInput { swipe(at(200, 100), at(250, 140), 400) }
        assertEquals(1, told.size)
        assertTrue(told[0], told[0].startsWith("drop 31 Spot(x=40, y=80) Spot(x=90, y=120)"))
        assertEquals(BoardView(40f, 0f, 1f), scene.view)
        // Its words belong to the board.
        rule.onRoot().performTouchInput { down(at(200, 190)); moveTo(at(180, 220)); moveTo(at(170, 250)); advanceEventTime(400); moveTo(at(170, 250)); up() }
        rule.waitForIdle()
        assertEquals(1, told.size)
        assertEquals(10f, scene.view!!.x, 1f)
        assertEquals(60f, scene.view!!.y, 1f)
    }

    @Test fun `touching and holding a card, and touching a line`() {
        openBoard()
        rule.onRoot().performTouchInput { click(at(200, 170)) }
        rule.onRoot().performTouchInput { longClick(at(200, 170), 900) }
        // Halfway between the handles of the first card and the reference beside it.
        rule.onRoot().performTouchInput { click(at(400, 135)) }
        assertEquals(listOf("open 31", "hold 31", "line 11"), told)
    }

    @Test fun `a handle pulls a line, or waits for the next card`() {
        val scene = openBoard()
        val handle = at(40 + 40 + 292, 80 + 65)
        rule.onRoot().performTouchInput { swipe(handle, at(200, 420), 400) }
        assertEquals(listOf("join 31 true 32"), told)
        assertEquals(null, scene.pulled)
        rule.onRoot().performTouchInput { click(handle) }
        assertEquals(BoardItem(31) to true, scene.waiting)
        rule.onRoot().performTouchInput { click(at(200, 420)) }
        assertEquals("join 31 true 32", told.last())
        assertEquals(null, scene.waiting)
        // Pulled into nothing it changes nothing.
        rule.onRoot().performTouchInput { swipe(handle, at(200, 1200), 400) }
        assertEquals(2, told.size)
    }

    @Test fun `two fingers only bring the board closer`() {
        val scene = openBoard()
        rule.onRoot().performTouchInput {
            down(0, at(150, 100)); down(1, at(250, 100))
            repeat(5) { moveBy(0, Offset(-26f, 0f)); moveBy(1, Offset(26f, 0f)) }
            up(0); moveBy(1, Offset(200f, 0f)); up(1)
        }
        assertEquals(2f, scene.view!!.zoom, 0.1f)
        assertTrue(told.isEmpty())
        assertTrue(scene.held.isEmpty())
    }

    @Test fun `someone who may only read moves the board and opens cards`() {
        openBoard(canEdit = false)
        rule.onRoot().performTouchInput { swipe(at(200, 100), at(250, 140), 400) }
        rule.onRoot().performTouchInput { longClick(at(250, 220), 900) }
        assertTrue(told.toString(), told.none { it.startsWith("drop") || it.startsWith("hold") })
    }

    @Test fun `the hand leaves every card where it is`() {
        val scene = openBoard(isHand = true)
        rule.onRoot().performTouchInput { swipe(at(200, 100), at(250, 140), 400) }
        assertTrue(told.isEmpty())
        assertTrue(scene.view!!.x > 85f)
    }

    @Test fun `a link to a card opens its board for those who may`() {
        val navigator = navigator()
        assertTrue(navigator.to("/clients-calendar/spaces/5#node-31", admin))
        assertEquals(Place.Board(5, card = 31), navigator.top)
        assertEquals(Area.Spaces, navigator.section)
        assertFalse(navigator().to("/clients-calendar/spaces/5", client))
    }
}
