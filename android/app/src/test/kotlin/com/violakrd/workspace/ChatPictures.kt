package com.violakrd.workspace

import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import com.violakrd.workspace.alerts.ChatAlertFace
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.chats.*
import com.violakrd.workspace.ui.shell.Navigator
import com.violakrd.workspace.ui.shell.Place
import com.violakrd.workspace.ui.shell.Tab
import com.violakrd.workspace.ui.shell.follow
import com.violakrd.workspace.ui.shell.rememberNavigator
import java.time.Instant
import kotlinx.coroutines.cancel
import kotlinx.serialization.builtins.ListSerializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The chats with invented people and messages: how they look, and that a finger does what it should. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav", application = android.app.Application::class)
class ChatPictures : Pictures() {
    private val web = AiServer()
    private lateinit var person: SignedIn
    private lateinit var navigator: Navigator
    private val base = "/clients-calendar/workspace/chats"
    @After fun stop() { person.scope.cancel(); person.graph.outbox.leave(); person.graph.shelf.leave(); person.graph.pages.clear(); web.server.close() }

    private val people = listOf(
        ChatPerson(7, "Rona Test", tag = "Founder", standing = ChatPerson.Standing.Owner, isOnline = true), ChatPerson(2, "Karo Test", tag = "Designer", isOnline = true),
        ChatPerson(3, "Sara Test", tag = "Editor", standing = ChatPerson.Standing.Admin, isOnline = true), ChatPerson(4, "Dilan Test", tag = "Reels"), ChatPerson(5, "هێمن تاقیکردنەوە"),
    )
    private var seq = 0L
    private fun said(from: Int?, text: String = "", id: String = "m${seq + 1}", change: ChatMessage.() -> ChatMessage = { this }): ChatMessage {
        seq++
        return ChatMessage(id = id, from = from, text = text, at = Instant.now().minusSeconds(4_000 - seq * 60), seq = seq).change()
    }
    private val messages = listOf(
        said(null, "Rona Test created the group"),
        said(2, "Good morning. The menu for the cafe is ready, please look at it."),
        said(2, "بەیانیتان باش، دیزاینەکە تەواو بوو"),
        said(7, "Looks great! See https://www.example.com/menu") { copy(seen = mapOf(2 to Instant.now(), 3 to Instant.now()), replyTo = "m2", reactions = listOf(ChatReaction("🔥", listOf(2, 3)))) },
        said(3) { copy(media = listOf(ChatMedia(kind = ChatMedia.Kind.Voice, address = "/v", seconds = 14.0, wave = List(42) { (it * 37) % 100 }))) },
        said(3) { copy(media = listOf(ChatMedia(kind = ChatMedia.Kind.File, address = "/f", name = "Winter menu final.pdf", bytes = 2_400_000))) },
        said(7, "🎉"),
        said(4) { copy(poll = ChatPoll("Before Thursday", listOf(ChatPoll.Option(0, "Photos of the cakes", listOf(2)), ChatPoll.Option(1, "Edit the reel")), isChecklist = true)) },
        said(7, "I will be there at five") { copy(forwardedFrom = "Karo Test", isPinned = true, seen = mapOf(2 to Instant.now()), reactions = listOf(ChatReaction("❤️", listOf(2)))) },
    )
    private fun chats() = listOf(
        Chat("t", Chat.Kind.Team, "Viola Team", people, last = messages.last(), revision = 9, isPinned = true, pinned = listOf(messages.last()), about = "Everybody of Viola", unread = 0),
        Chat("g", Chat.Kind.Group, "Reels", people.take(3), last = messages[1], unread = 4, revision = 1),
        Chat("h", Chat.Kind.Group, "Photo day", people.drop(1), last = messages[2], revision = 1, isMuted = true),
        Chat("c", Chat.Kind.Client, "Cedar Test Cafe", people.take(2), last = messages[4], unread = 1, revision = 1, clientId = 3),
    )

    private fun load(account: Account = admin, messages: List<ChatMessage> = this.messages, files: String = "") {
        web.answer("GET $base", """{"chats":${WorkspaceJson.encodeToString(ListSerializer(Chat.serializer()), chats())},"people":${WorkspaceJson.encodeToString(ListSerializer(ChatPerson.serializer()), people + ChatPerson(9, "Lana Test", tag = "Writer"))}$files}""")
        for (id in listOf("t", "g", "h", "c")) web.answer("GET $base/$id/messages", """{"messages":${WorkspaceJson.encodeToString(ListSerializer(ChatMessage.serializer()), messages)},"revision":9,"isWhole":true,"more":false,"places":[{"person":2,"message":"m9"},{"person":3,"message":"m9"},{"person":5,"message":"m8"},{"person":4,"message":"m2"}]}""")
        web.answer("POST $base/read", "{}")
        web.answer("GET /clients-calendar/workspace/csrf", """{"token":"t"}""")
        person = web.person(account)
        person.graph.pages.clear()
        person.chats.refresh()
        until("the chats") { person.chats.isReady && person.chats.isKnown("t") && person.chats.isKnown("g") }
    }
    /** The invented server answers in real time and the page moves on the pretend clock, so both get some. */
    private fun settle(ms: Long = 1_200) { repeat(8) { Thread.sleep(6); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20)); rule.mainClock.advanceTimeBy(ms / 8) } }
    private fun shot(name: String) {
        rule.onAllNodes(isRoot()).onLast().captureRoboImage("build/pictures/$name.png")
        val problems = rule.touchProblems()
        assertTrue("$name: ${problems.joinToString("\n")}", problems.isEmpty())
    }
    private fun room(name: String, id: String = "t", place: Place? = null) {
        picture(name) { navigator = rememberNavigator(); if (place is Place.ChatInfo) ChatInfoScreen(person, id, navigator) else ChatRoomScreen(person, id, navigator) }
        settle(); shot(name)
    }

    @Test fun list() { load(); picture("chats", tab = Tab.Chats) { navigator = rememberNavigator(); ChatsScreen(person, navigator) } }
    @Test fun choosing() {
        load()
        picture("chats-choosing") { navigator = rememberNavigator(); ChatsScreen(person, navigator) }
        rule.onNodeWithContentDescription("More").performClick(); settle()
        rule.onNodeWithText("Manage").performClick(); settle()
        rule.onNodeWithText("Archive").assertIsNotEnabled()
        rule.onNodeWithText("Reels").performClick(); settle()
        rule.onNodeWithText("Archive").assertIsEnabled()
        rule.onNodeWithText("Delete").assertIsEnabled()
        shot("chats-choosing")
    }
    @Test fun clients() {
        load()
        picture("chats-clients", tab = Tab.Chats) { navigator = rememberNavigator(); ChatsScreen(person, navigator) }
        rule.onNodeWithText("Clients").performClick()
        settle(2_000); shot("chats-clients")
        rule.onNodeWithText("Cedar Test Cafe").assertExists()
        rule.onNodeWithText("Reels").assertDoesNotExist()
    }
    @Test fun room() { load(); room("chat-room"); rule.onNodeWithText("Photos of the cakes").assertExists(); for (role in listOf("Designer", "Editor", "Reels")) rule.onNodeWithText(role, useUnmergedTree = true).assertDoesNotExist() }
    @Test fun held() {
        load(); room("chat-held")
        rule.onAllNodesWithText("I will be there at five", useUnmergedTree = true).onFirst().performTouchInput { down(center) }
        settle(800)
        rule.onNodeWithText("Reply").assertExists()
        rule.onNodeWithText("Edit").assertDoesNotExist()
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { up() }
        settle(); shot("chat-held")
        rule.onNodeWithText("Reply").performClick()
        settle()
        rule.onNodeWithText("Reply to You").assertExists()
        shot("chat-reply")
    }
    @Test fun `who writes is shown in the list and in the chat`() {
        load()
        web.answer("GET $base/doing", """{"doing":[{"chat":"t","person":2,"what":"recording"}]}""")
        picture("chats-writing", tab = Tab.Chats) { navigator = rememberNavigator(); ChatsScreen(person, navigator) }
        until("the line") { settle(200); rule.onAllNodesWithText("Karo is recording", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        shot("chats-writing")
    }
    @Test fun `who sends something is shown in the open chat`() {
        load(); room("chat-writing")
        web.answer("GET $base/doing", """{"doing":[{"chat":"t","person":2,"what":"photo"}]}""")
        person.chats.lookWhoIsDoing()
        until("the line") { settle(200); rule.onAllNodesWithText("is sending a photo", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Karo is sending a photo", useUnmergedTree = true).assertExists(); settle(900)
        shot("chat-writing")
    }
    @Test fun `a card that is pulled aside has clear corners`() {
        load(); picture("chats-pulled", tab = Tab.Chats) { navigator = rememberNavigator(); ChatsScreen(person, navigator) }; settle()
        rule.onNodeWithText("Reels", useUnmergedTree = true).performTouchInput { down(center); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(40f, 0f)) } }
        settle(600)
        shot("chats-pulled")
    }
    @Test fun `the pictures on alerts`() {
        load()
        val logo = android.graphics.Bitmap.createBitmap(200, 80, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFCC3344.toInt()) }
        val photo = android.graphics.Bitmap.createBitmap(200, 300, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3366CC.toInt()) }
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val all = listOf(PushMessage.Face("a", "team") to null, PushMessage.Face("b", "client") to logo, PushMessage.Face("c", "photo") to photo, PushMessage.Face("d", "group") to null).map { (face, picture) -> ChatAlertFace.draw(context, face, "Reels Team", picture) }
        val sheet = android.graphics.Bitmap.createBitmap(all.sumOf { it.width }, all[0].height, android.graphics.Bitmap.Config.ARGB_8888)
        all.forEachIndexed { place, one -> android.graphics.Canvas(sheet).drawBitmap(one, place * one.width.toFloat(), 0f, null) }
        java.io.File("build/pictures/chat-alert-faces.png").outputStream().use { sheet.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        // The middle of each: cream around the sign, the logo, the photo, white letters on a colour.
        assertEquals(0xFF3366CC.toInt(), all[2].getPixel(all[2].width / 2, all[2].height / 2))
        assertEquals(0xFFCC3344.toInt(), all[1].getPixel(all[1].width / 2, all[1].height / 2))
    }
    @Test fun `small faces show how far each person has read`() {
        load(); room("chat-places")
        rule.onNodeWithContentDescription("Seen by Karo Test, Sara Test").assertExists()
        rule.onNodeWithContentDescription("Seen by هێمن تاقیکردنەوە").assertExists()
        // Who wrote later has seen the older ones.
        rule.onNodeWithContentDescription("Seen by Dilan Test").assertDoesNotExist()
    }
    /** Two pictures from others and one of one's own, after all the rest. */
    private fun withPictures(): List<ChatMessage> {
        fun photo(id: String, seq: Long, from: Int, kind: ChatMedia.Kind = ChatMedia.Kind.Photo) = ChatMessage(id = id, from = from, at = Instant.now().minusSeconds(100 - seq), seq = seq, media = listOf(ChatMedia(kind = kind, address = "/p", width = 1400, height = 1000)))
        return messages.takeLast(3) + photo("p1", 20, 3) + photo("p2", 21, 7, ChatMedia.Kind.Video)
    }
    private fun openPictures(name: String) {
        load()
        web.answer("GET $base/t/messages", """{"messages":${WorkspaceJson.encodeToString(ListSerializer(ChatMessage.serializer()), withPictures())},"revision":10,"isWhole":true,"more":false,"places":[{"person":2,"message":"p1"},{"person":3,"message":"p2"}]}""")
        for (id in listOf("p1", "p2")) web.answer("POST $base/t/messages/$id/react", "{}")
        room(name); nothingNew()
    }
    /** From here on the server only confirms, so what was done here stays. */
    private fun nothingNew() = web.answer("GET $base/t/messages", """{"messages":[],"revision":10,"isWhole":false,"more":false}""")
    private fun reactions(id: String) = person.chats.messages("t").first { it.id == id }.reactions
    private val hearts = listOf(ChatReaction("❤️", listOf(7)))

    @Test fun `two taps give a heart and two more take it back`() {
        load(); web.answer("POST $base/t/messages/m8/react", "{}"); room("chat-heart"); nothingNew()
        val said = rule.onAllNodesWithText("Before Thursday", useUnmergedTree = true).onFirst()
        said.performTouchInput { doubleClick() }; settle(300)
        assertEquals(hearts, reactions("m8"))
        settle(1_500)
        said.performTouchInput { doubleClick() }; settle(300)
        assertEquals(emptyList<ChatReaction>(), reactions("m8"))
    }
    @Test fun `one tap opens a photo, two give it a heart and do not open it`() {
        openPictures("chat-photo-react")
        val photo = rule.onAllNodesWithContentDescription("Photo").onFirst()
        photo.performTouchInput { doubleClick() }; settle(1_000)
        assertEquals(hearts, reactions("p1"))
        rule.onNodeWithContentDescription("Close").assertDoesNotExist()
        photo.performTouchInput { click() }; settle(1_000)
        assertEquals(hearts, reactions("p1"))
        rule.onNodeWithContentDescription("Close").assertExists()
    }
    @Test fun `only photos and videos have a button for reactions`() {
        openPictures("chat-photo-react")
        rule.onAllNodesWithContentDescription("React").assertCountEquals(2)
        rule.onAllNodesWithContentDescription("React").onFirst().performClick(); settle()
        rule.onNodeWithText("Reply").assertDoesNotExist()
        shot("chat-photo-reactions")
        rule.onAllNodesWithText("🔥").onLast().performClick(); settle()
        assertEquals(1, person.chats.messages("t").count { it.reactions == listOf(ChatReaction("🔥", listOf(7))) })
    }

    @Test fun `the time and the button for reactions stand in opposite corners of a picture`() {
        openPictures("chat-photo-react")
        // Somebody else's reaction must not push the time back over the button.
        fun check() {
            val times = times()
            val keys = rule.onAllNodesWithContentDescription("React").fetchSemanticsNodes().map { it.boundsInRoot }
            assertEquals(2, keys.size)
            for (key in keys) {
                val near = times.filter { it.bottom <= key.bottom && it.bottom > key.top - 120 }.maxBy { it.bottom }
                assertTrue("$near is over $key", near.right < key.left || near.left > key.right)
            }
        }
        check()
        web.answer("GET $base/t/messages", """{"messages":${WorkspaceJson.encodeToString(ListSerializer(ChatMessage.serializer()), withPictures().map { if (it.id == "p1") it.copy(reactions = listOf(ChatReaction("🔥", listOf(2)))) else it })},"revision":11,"isWhole":true,"more":false}""")
        kotlinx.coroutines.MainScope().launch { person.chats.sync("t") }; settle()
        assertEquals(1, reactions("p1").size)
        shot("chat-photo-others"); check()
    }

    private fun times() = rule.onAllNodes(SemanticsMatcher("a time") { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { Regex("\\d{1,2}:\\d\\d [AP]M").matches(it.text) } == true }, useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }

    @Test fun `a reaction and the time stand on one centred line`() {
        load(); room("chat-one-line")
        val heart = rule.onAllNodesWithText("❤️", useUnmergedTree = true).onLast().fetchSemanticsNode().boundsInRoot
        val time = times().minBy { kotlin.math.abs(it.center.y - heart.center.y) }
        assertEquals(heart.center.y, time.center.y, 3f)
    }

    @Test fun `the button for reactions goes once I reacted and comes back when I take it off`() {
        openPictures("chat-photo-react")
        val id = person.chats.messages("t").first { m -> m.media.any { it.isSeen } }.id
        person.chats.react("🔥", id, "t"); settle()
        rule.onAllNodesWithContentDescription("React").assertCountEquals(1)
        // The corner is free now, so the time goes there.
        val fire = rule.onAllNodesWithText("🔥", useUnmergedTree = true).onLast().fetchSemanticsNode().boundsInRoot
        val time = times().minBy { kotlin.math.abs(it.center.y - fire.center.y) }
        assertTrue("$time is not at the right", time.left > fire.right + 200)
        shot("chat-photo-reacted")
        person.chats.react("🔥", id, "t"); settle()
        assertTrue("${reactions(id)}", reactions(id).isEmpty())
        rule.onAllNodesWithContentDescription("React").assertCountEquals(2)
    }

    private fun hold(words: String) {
        rule.onAllNodesWithText(words, substring = true, useUnmergedTree = true).onFirst().performTouchInput { down(center) }
        settle(800)
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { up() }; settle()
    }
    private fun seenBy(message: String, vararg people: Int) = web.answer("GET $base/t/messages/$message/seen", """{"seen":[${people.mapIndexed { place, id -> """{"person":$id,"at":${Instant.now().epochSecond - 3_600 * place}}""" }.joinToString(",")}]}""")

    @Test fun `a held message says at once who has seen it and when`() {
        load(); seenBy("m9", 2, 3, 4, 5); room("chat-seen")
        hold("I will be there at five")
        // Three at once, the rest one press away. A name and a time for each.
        until("the answer") { settle(200); rule.onAllNodesWithText("All 4 who have seen it").fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasText("Today at", substring = true) or hasText("Yesterday at", substring = true)).assertCountEquals(3)
        shot("chat-seen-menu")
        rule.onNodeWithText("All 4 who have seen it").performClick(); settle()
        rule.onNodeWithText("4 Seen").assertExists()
        rule.onAllNodesWithText("هێمن تاقیکردنەوە").onLast().assertExists()
        shot("chat-seen")
    }
    @Test fun `messages of others say it too`() {
        load(); seenBy("m8", 2); room("chat-seen-others")
        hold("Before Thursday")
        until("the answer") { settle(200); rule.onAllNodesWithText("Today at", substring = true).fetchSemanticsNodes().size == 1 || rule.onAllNodesWithText("Yesterday at", substring = true).fetchSemanticsNodes().size == 1 }
        shot("chat-seen-others")
    }
    @Test fun `nobody has seen it yet`() {
        load(); seenBy("m4"); web.answer("GET $base/t/messages", """{"messages":${WorkspaceJson.encodeToString(ListSerializer(ChatMessage.serializer()), listOf(messages[3].copy(seen = emptyMap())))},"revision":9,"isWhole":true,"more":false,"places":[]}""")
        room("chat-unseen"); hold("Looks great!")
        rule.onNodeWithText("Not seen yet").assertExists()
        shot("chat-unseen")
    }
    @Test fun `the small faces open the whole list`() {
        load(); seenBy("m9", 3, 2); room("chat-faces-list")
        rule.onNodeWithContentDescription("Seen by Karo Test, Sara Test").performClick(); settle()
        rule.onNodeWithText("2 Seen").assertExists()
        rule.onNodeWithText("Reply").assertDoesNotExist()
        shot("chat-faces-list")
    }
    @Test fun `the day opens a calendar, and a day in it leads to its first message`() {
        load()
        val day = Instant.now().atZone(WorkspaceZone).toLocalDate()
        web.answer("GET $base/t/days", """{"days":[{"at":${messages[1].at.epochSecond},"message":"m2"}]}""")
        room("chat-calendar")
        rule.onNodeWithContentDescription("Search").performClick(); settle()
        rule.onNodeWithContentDescription("Go to a day").performClick(); settle()
        rule.onNodeWithText("Days with messages are bright").assertExists()
        shot("chat-calendar")
        rule.onNodeWithText("First message").performClick(); settle(); settle()
        rule.onNodeWithText("Days with messages are bright").assertDoesNotExist()
        // It is quoted once more further down.
        val spots = rule.onAllNodesWithText("Good morning. The menu", substring = true).fetchSemanticsNodes().map { it.boundsInRoot.top }
        assertTrue("$spots", spots.any { it in 100f..900f })
        shot("chat-first-day")
        assertTrue(day >= messages[1].at.atZone(WorkspaceZone).toLocalDate())
    }
    @Test fun `what is heard stands over the chat and goes on when the chat is left`() {
        load(); room("chat-sound")
        rule.onNodeWithContentDescription("Play the voice message").performClick(); settle(300)
        rule.onNodeWithText("Voice message,", substring = true).assertExists()
        rule.onNodeWithContentDescription("Close the sound").assertExists()
        shot("chat-sound")
        assertEquals("Sara Test", person.chats.player.track?.title)
        rule.runOnIdle { navigator.back() }
        assertTrue(person.chats.player.playing != null)
        rule.onNodeWithContentDescription("Close the sound").performClick(); settle(400)
        assertEquals(null, person.chats.player.playing)
    }
    @Test fun `a finger moves through a voice message and does not answer it`() {
        load(); room("chat-seek")
        rule.onNodeWithContentDescription("Play the voice message").performClick(); settle(300)
        rule.onNodeWithContentDescription("Place in the voice message").performTouchInput { down(centerLeft + androidx.compose.ui.geometry.Offset(8f, 0f)); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(width * .05f, 0f)) } }
        settle(100)
        assertEquals(.5f, person.chats.player.part, .12f)
        shot("chat-seek")
        rule.onNodeWithContentDescription("Place in the voice message").performTouchInput { up() }; settle(200)
        rule.onNodeWithText("Reply to Sara Test").assertDoesNotExist()
    }
    @Test fun `every file says who sent it and when`() {
        load(); room("chat-info-files", place = Place.ChatInfo("t"))
        rule.onNodeWithText("Files").performScrollTo().performClick(); settle()
        rule.onNode(hasText("\u2068Sara Test\u2069, ", substring = true) and (hasText("AM", substring = true) or hasText("PM", substring = true))).assertExists()
        shot("chat-info-files")
    }

    @Test fun `a tap on the messages takes the keyboard away and keeps the words`() {
        load(); room("chat-tap")
        val field = rule.onNode(hasSetTextAction())
        field.performClick(); field.performTextInput("One moment"); settle()
        field.assertIsFocused()
        rule.onAllNodesWithText("I will be there at five", useUnmergedTree = true).onFirst().performClick(); settle()
        rule.onNode(hasSetTextAction()).assertIsNotFocused()
        rule.onNode(hasSetTextAction()).assertTextContains("One moment")
    }

    @Test fun `what is written is sent and the field is empty again`() {
        load(); room("chat-write", "g")
        web.answer("POST $base/g/messages", """{"error":"later"}""", 500)
        rule.onNodeWithContentDescription("Record a voice message").assertExists()
        rule.onNodeWithContentDescription("Type something").performTextInput("سڵاو")
        settle()
        rule.onNodeWithContentDescription("Send").performClick()
        settle()
        assertEquals("سڵاو", person.chats.messages("g").last().text)
        rule.onNodeWithContentDescription("Record a voice message").assertExists()
        shot("chat-write")
    }
    @Test fun `somebody is called by name`() {
        load(); room("chat-call")
        val field = rule.onNodeWithContentDescription("Type something")
        field.performTextInput("Hello @"); settle()
        // Whoever writes is not in the list.
        rule.onNode(hasText("Dilan Test") and hasText("Reels")).assertExists()
        rule.onNode(hasText("Rona Test") and hasText("Founder") and hasClickAction()).assertDoesNotExist()
        shot("chat-call")
        field.performTextInput("sa"); settle()
        rule.onNode(hasText("Dilan Test") and hasText("Reels")).assertDoesNotExist()
        rule.onNode(hasText("Sara Test") and hasText("Editor") and hasClickAction()).performClick(); settle()
        field.assertTextContains("Hello @Sara Test ", substring = true)
        // The cursor stands behind the name.
        field.performTextInput("come"); settle()
        field.assertTextContains("Hello @Sara Test come", substring = true)
        rule.onNodeWithContentDescription("Send").performClick(); settle()
        assertEquals("Hello @Sara Test come", person.chats.messages("t").last().text)
        shot("chat-called")
    }
    @Test fun `the search finds words in messages`() {
        load()
        web.answer("POST $base/search", """{"found":[{"chat":"t","message":${WorkspaceJson.encodeToString(ChatMessage.serializer(), messages[1])}},{"chat":"g","message":${WorkspaceJson.encodeToString(ChatMessage.serializer(), messages[2])}}]}""")
        picture("chats-found", tab = Tab.Chats) { navigator = rememberNavigator(); ChatsScreen(person, navigator) }
        rule.onNodeWithContentDescription("Search").performClick(); settle()
        rule.onNode(hasSetTextAction()).performTextInput("menu"); settle(2_000); settle()
        until("the messages") { settle(200); rule.onAllNodesWithText("Messages").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Nothing found").assertDoesNotExist()
        shot("chats-found")
        rule.onNodeWithText("Good morning. The menu", substring = true).performClick()
        assertEquals("m2", navigator.chatMessage)
    }
    @Test fun `a found message is shown in its place`() {
        load()
        picture("chat-found") { navigator = rememberNavigator(); remember { navigator.chatMessage = "m2" }; ChatRoomScreen(person, "t", navigator) }
        settle(); settle()
        // It is far from the end, so the button to the end is there, and the message stands inside the screen.
        rule.onNodeWithContentDescription("To the last message").assertExists()
        val spot = rule.onAllNodesWithText("Good morning. The menu", substring = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        assertTrue("$spot", spot > 300f)
        assertEquals(null, navigator.chatMessage)
        shot("chat-found")
    }
    @Test fun `an alert about a message of the open chat moves to that message`() {
        load(); lateinit var navigator: Navigator
        picture("chat-alert") { navigator = rememberNavigator(); remember { navigator.follow(Destination.parse("/?chat=t"), person.access, { _, _ -> }, {}) }; ChatRoomScreen(person, "t", navigator) }
        settle(); rule.onNodeWithContentDescription("To the last message").assertDoesNotExist()
        rule.runOnIdle { navigator.follow(Destination.parse("/?chat=t&message=m2"), person.access, { _, _ -> }, {}); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }; settle(); settle()
        rule.onNodeWithContentDescription("To the last message").assertExists()
        assertEquals(null, navigator.chatMessage)
    }
    @Test fun `an alert that is faster than its message still opens it`() {
        load()
        picture("chat-alert-new") { navigator = rememberNavigator(); ChatRoomScreen(person, "t", navigator) }
        settle()
        web.answer("GET $base/t/messages", """{"messages":[${WorkspaceJson.encodeToString(ChatMessage.serializer(), messages.last().copy(id = "new", from = 2, text = "Just now", media = emptyList(), reactions = emptyList(), seq = (messages.mapNotNull { it.seq }.maxOrNull() ?: 0) + 1))}],"revision":10,"isWhole":false,"more":false,"places":[]}""")
        val scope = kotlinx.coroutines.MainScope()
        scope.launch { person.chats.reach("new", "t") }
        until("the new message") { person.chats.messages("t").any { it.id == "new" } }
        scope.cancel()
    }
    @Test fun `a search that fails says so`() {
        load()
        web.answer("POST $base/search", """{"message":"Too many searches."}""", 429)
        picture("chats-not-found", tab = Tab.Chats) { navigator = rememberNavigator(); ChatsScreen(person, navigator) }
        rule.onNodeWithContentDescription("Search").performClick(); settle()
        rule.onNode(hasSetTextAction()).performTextInput("zzz"); settle(2_000)
        until("an end") { settle(200); rule.onAllNodes(hasContentDescription("Loading")).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Nothing found").assertDoesNotExist()
        shot("chats-not-found")
    }
    @Test fun `a voice message can be played faster`() {
        load(); room("chat-speed")
        rule.onNodeWithContentDescription("Play the voice message").performClick(); settle(300)
        rule.onAllNodesWithContentDescription("Speed 1").onLast().performClick(); settle(300)
        rule.onAllNodesWithContentDescription("Speed 1.5").onLast().assertExists()
        shot("chat-speed")
        rule.onAllNodesWithContentDescription("Speed 1.5").onLast().performClick(); settle(300)
        rule.onAllNodesWithContentDescription("Speed 2").onLast().performClick(); settle(300)
        rule.onAllNodesWithContentDescription("Speed 1").onLast().assertExists()
    }
    @Test fun info() { load(); room("chat-info", place = Place.ChatInfo("t")) }
    @Test fun search() {
        load(); room("chat-search")
        rule.onNodeWithContentDescription("Search").performClick(); settle()
        rule.onNodeWithContentDescription("Search here").performTextInput("menu"); settle(2_000)
        rule.onNodeWithText("1 of 2").assertExists()
        shot("chat-search")
    }
    @Test fun share() { load(); picture("chat-share") { ChatSheetBody("Share", "To Viola Team", Modifier.fillMaxSize()) { AttachBody(person, person.chats.chat("t")!!, AttachPart.Gallery) {} } } }
    @Test fun file() { load(); picture("chat-share-file") { ChatSheetBody("Share", "To Viola Team", Modifier.fillMaxSize()) { AttachBody(person, person.chats.chat("t")!!, AttachPart.File) {} } } }
    @Test fun checklist() { load(); picture("chat-share-list") { ChatSheetBody("Share", "To Viola Team", Modifier.fillMaxSize()) { AttachBody(person, person.chats.chat("t")!!, AttachPart.Checklist) {} } } }
    @Test fun edit() { load(); picture("chat-edit") { ChatSheetBody("Edit", null, Modifier.fillMaxSize()) { EditBody(person, person.chats.chat("t")!!) {} } } }
    @Test fun people() { load(); picture("chat-people") { ChatSheetBody("New Group", "3 members", Modifier.fillMaxSize()) { PeopleGrid(person.chats.people, setOf(2, 3)) {} } } }
    @Test fun emoji() { load(); picture("chat-emoji") { ChatSheetBody("Emoji", null, Modifier.fillMaxSize()) { EmojiPanel {} } }; settle(); shot("chat-emoji") }

    @Test fun `pictures go in one message and each file in its own`() {
        load()
        val made = messagesOf(listOf(ChatMedia(kind = ChatMedia.Kind.Photo), ChatMedia(kind = ChatMedia.Kind.File), ChatMedia(kind = ChatMedia.Kind.Video), ChatMedia(kind = ChatMedia.Kind.Music)), " Look ")
        assertEquals(listOf(2, 1, 1), made.map { it.media.size })
        assertEquals("Look", made[0].text)
    }

    // Big files
    private val limits = ""","files":{"limits":{"photo":30,"video":1700,"voice":20,"music":1700,"file":1700},"phone":50}"""
    private fun film(id: String, waiting: Int? = null, from: Int = 7) = said(from, id = "w$id") { copy(media = listOf(ChatMedia(id, ChatMedia.Kind.Video, "/x/$id", preview = "/x/$id/p", seconds = 74.0, width = 720, height = 900, bytes = 340L shl 20, waiting = waiting, source = id))) }
    private fun paper(id: String, waiting: Int? = null, from: Int = 7, name: String = "Winter film raw.zip") = said(from, id = "w$id") { copy(media = listOf(ChatMedia(id, ChatMedia.Kind.File, "/x/$id", name = name, bytes = 340L shl 20, waiting = waiting, source = id))) }
    private fun kept(id: String, kind: ChatMedia.Kind, bytes: Long, chat: String) {
        val file = java.io.File(person.graph.context.cacheDir, "chat/$id/$id.bin").apply { parentFile!!.mkdirs() }
        java.io.RandomAccessFile(file, "rw").use { it.setLength(bytes) }
        val before = ChatMedia("local-$id", kind, android.net.Uri.fromFile(file).toString(), name = "$id.bin", bytes = bytes)
        val shelf = person.graph.shelf
        shelf.sent(listOf(shelf.adopt(before, chat)), listOf(before.copy(id = id, address = "/x/$id", source = id)), isStillGoing = false)
    }
    @Test fun `films on their way`() { load(messages = listOf(film("a", 40), film("b", 100), film("c", -1, from = 2)), files = limits); room("chat-waiting"); rule.onNodeWithText("40%").assertExists(); rule.onAllNodesWithText("Cancel").assertCountEquals(1); rule.onNodeWithText("Getting ready").assertExists(); rule.onNodeWithText("Could not be prepared").assertExists() }
    @Test fun `files on their way and not here yet`() {
        val here = paper("here", name = "Menu.pdf")
        load(messages = listOf(paper("a", 40), paper("b", 100), paper("c", -1, from = 2), paper("d", 62, from = 2), paper("e", from = 2), here, film("f", from = 3)), files = limits)
        kept("here", ChatMedia.Kind.File, 4L shl 20, "t")
        room("chat-files"); rule.onAllNodesWithText("On its way • 340.0 MB").assertCountEquals(2); rule.onAllNodesWithText("Cancel").assertCountEquals(1)
    }
    @Test fun storage() {
        load(files = limits)
        kept("p", ChatMedia.Kind.Photo, 420L shl 20, "t"); kept("v", ChatMedia.Kind.Video, 1500L shl 20, "c"); kept("s", ChatMedia.Kind.Voice, 60L shl 20, "g"); kept("d", ChatMedia.Kind.File, 230L shl 20, "t")
        picture("chat-storage") { ChatSheetBody("Storage", "Files of chats on this phone", Modifier.fillMaxSize()) { ChatStorageBody(person) } }
        settle(); shot("chat-storage")
        rule.onNode(hasScrollAction()).performTouchInput { swipeUp() }; settle(); shot("chat-storage-end")
        rule.onNodeWithContentDescription("Clear the files of Cedar Test Cafe").performClick(); settle(); shot("chat-storage-clear")
        rule.onNodeWithText("Clear the files of “Cedar Test Cafe”?").assertExists()
        rule.onAllNodesWithText("Clear").onLast().performClick(); settle()
        rule.onNodeWithContentDescription("Clear the files of Cedar Test Cafe").assertDoesNotExist()
    }
    @Test fun `storage with nothing in it`() { load(); picture("chat-storage-empty") { ChatSheetBody("Storage", "Files of chats on this phone", Modifier.fillMaxSize()) { ChatStorageBody(person) } }; settle(); shot("chat-storage-empty"); rule.onNodeWithText("No files on this phone yet").assertExists() }
}
