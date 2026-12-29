package com.violakrd.workspace

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.stories.*
import com.violakrd.workspace.ui.stories.Spot
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Making, posting and watching stories, against a server of invented answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class StoryTest {
    private val web = AiServer()
    private lateinit var person: SignedIn
    private val model get() = person.stories
    private val dashboard = File(System.getProperty("fixtures"), "dashboard.json").readText()
    private val feed = WorkspaceJson.decodeFromJsonElement(DashboardPage.serializer(), WorkspaceJson.parseToJsonElement(dashboard).jsonObject.getValue("props")).stories!!
    private val song = StorySong(1, "Morning Light", "The Examples", 184.0)

    @Before fun start() {
        person = web.person(Account(7, "rona@example.com", "Rona Test", roles = listOf("designer"), accountType = AccountType.Employee))
        web.answer("GET /clients-calendar/workspace/csrf", """{"token":"t"}""")
        web.answer("POST /clients-calendar/workspace/stories", """{"ok":true}""")
    }
    @After fun stop() { person.scope.cancel(); web.server.close() }

    private fun words(text: String) = StoryMaking().apply { kind = StoryKind.Text; caption = text; ready = story(feed.can, null) }

    @Test fun `several stories go out one after another`() {
        model.post(listOf(words("one"), words("two")))
        assertNotNull(model.progress)
        until("both are posted") { model.progress == null }
        assertEquals(listOf("one", "two"), web.sent("POST /clients-calendar/workspace/stories").map { it["caption"]?.jsonPrimitive?.content })
        assertNull(model.making)
    }

    @Test fun `what fails opens again with everything on it, and the rest waits behind it`() {
        web.answer("POST /clients-calendar/workspace/stories", """{"message":"You have reached today's limit."}""", 422)
        val first = words("one")
        model.post(listOf(first, words("two")))
        until("it came back") { model.making != null }
        assertSame(first, model.making)
        assertEquals("one", first.caption)
        assertEquals("You have reached today's limit.", first.error)
        assertEquals("never sent twice", 1, web.sent("POST /clients-calendar/workspace/stories").size)
        web.answer("POST /clients-calendar/workspace/stories", """{"ok":true}""")
        model.post(listOf(first))
        until("the rest followed") { model.progress == null }
        assertEquals(listOf("one", "one", "two"), web.sent("POST /clients-calendar/workspace/stories").map { it["caption"]?.jsonPrimitive?.content })
    }

    @Test fun `leaving the editor throws the rest away`() {
        web.answer("POST /clients-calendar/workspace/stories", """{"message":"No."}""", 422)
        model.post(listOf(words("one"), words("two")))
        until("it came back") { model.making != null }
        model.drop()
        web.answer("POST /clients-calendar/workspace/stories", """{"ok":true}""")
        model.post(listOf(words("three")))
        until("posted") { model.progress == null }
        assertEquals("three", web.sent("POST /clients-calendar/workspace/stories").last()["caption"]?.jsonPrimitive?.content)
        assertEquals(2, web.sent("POST /clients-calendar/workspace/stories").size)
    }

    @Test fun `the player goes from story to story and person to person`() {
        val watch = StoryWatch(StoryOpening(feed, 9), person) {}
        assertEquals(302, watch.story?.id)
        watch.move(1); assertEquals(303, watch.story?.id)
        watch.move(1); assertEquals(21, watch.owner?.id)
        watch.move(-1); assertEquals(9, watch.owner?.id)
        watch.move(1, whole = true); watch.move(1); watch.move(1)
        assertTrue("after the last one it closes", watch.isClosing)
    }

    @Test fun `a vote that the server refuses is taken back`() {
        web.answer("POST /clients-calendar/workspace/stories/302/answer", """{"message":"Too late."}""", 422)
        val watch = StoryWatch(StoryOpening(feed, 9), person) {}
        watch.vote("p1", 1)
        assertEquals(1, watch.story?.choice("p1"))
        until("the answer") { watch.notice.isNotEmpty() }
        assertEquals("Too late.", watch.notice)
        assertNull(watch.story?.choice("p1"))
    }

    @Test fun `a deleted story leaves the archive`() {
        web.answer("GET /clients-calendar/workspace/stories/archive", File(System.getProperty("fixtures"), "story-archive.json").readText())
        web.answer("POST /clients-calendar/workspace/stories/290/delete", """{"ok":true}""")
        val archive = StoryArchive(person)
        archive.load()
        until("the archive") { archive.stories != null }
        val all = archive.stories!!
        archive.open(all, all.first { it.id == 290 })
        val watch = StoryWatch(model.opening!!, person) {}
        assertEquals(290, watch.story?.id)
        assertTrue(watch.isArchive && !watch.canAdd)
        watch.delete()
        until("it is gone") { archive.stories!!.none { it.id == 290 } }
        assertEquals(all.size - 1, archive.stories!!.size)
    }

    @Test fun `a story from an alert opens, or says that it is over`() {
        web.answer("GET /clients-calendar/workspace/stories", """{"stories":${WorkspaceJson.parseToJsonElement(dashboard).jsonObject.getValue("props").jsonObject.getValue("stories")}}""")
        kotlinx.coroutines.runBlocking { model.open(303) }
        assertEquals(303, model.opening?.story)
        model.watched()
        kotlinx.coroutines.runBlocking { model.open(9999) }
        assertNull(model.opening)
    }

    @Test fun `days of the archive are like people, the oldest first`() {
        val page = WorkspaceJson.decodeFromString(StoryArchivePage.serializer(), File(System.getProperty("fixtures"), "story-archive.json").readText())
        val days = archiveFeed(page.feed, page.stories).people
        assertEquals(page.stories.map { it.id }.toSet(), days.flatMap { one -> one.stories.map { it.id } }.toSet())
        val times = days.flatMap { it.stories }.map { it.createdRaw }
        assertEquals(times.sorted(), times)
        assertTrue(days.all { one -> one.mine && one.stories.all { it.seen } })
    }

    @Test fun `things move, snap to the middle and stay on the story`() {
        val field = Size(400f, 800f)
        assertEquals(Spot(50f, 60f, 28f, 0f), moved(Spot(40f, 50f), Offset(38f, 80f), field, 1f, 0f, 10f..80f))
        assertEquals("upright again when nearly so", 0f, moved(Spot(turn = 8f), Offset.Zero, field, 1f, -6f, 10f..80f).turn, 0f)
        val far = moved(Spot(), Offset(9_000f, -9_000f), field, 40f, 20f, 10f..80f)
        assertEquals(Spot(98f, 3f, 80f, 20f), far)
    }

    @Test fun `a song starts a little way in and keeps inside its length`() {
        assertEquals(37.0, tuneOf(song, 30.0, false).start, 0.0)
        assertEquals(15.0, tuneOf(song, 30.0, false).plays!!, 0.0)
        assertEquals("a short one from its start", 0.0, tuneOf(song.copy(seconds = 60.0), 30.0, false).start, 0.0)
        val film = tuneOf(song, 42.0, true)
        assertNull(film.plays); assertEquals(40, film.original); assertEquals(42.0, film.lasts(42.0), 0.0)
        assertEquals(179.0, film.part(500.0, 5.0, 42.0, true).start, 0.0)
        assertNull("the whole film", film.part(0.0, 42.0, 42.0, true).plays)
        assertEquals("3:04", clock(184.0))
    }

    @Test fun `the sky becomes a small picture`() {
        assertEquals(listOf("☀️", "🌙", "🌧️", "☁️", "🌤️", "⛈️"), listOf("Clear" to true, "Clear" to false, "HeavyRain" to true, "Cloudy" to true, "PartlyCloudy" to true, "Thunderstorms" to false).map { skyEmoji(it.first, it.second) })
    }

    @Test fun `the map asks for the pictures around the middle`() {
        val near = tiles(MapSpot(36.1911, 44.0092, 13f), 13, 800f, 500f, 256f)
        assertTrue(near.size in 9..15)
        assertEquals("the middle one first", 13, near.first().zoom)
        assertEquals(5097, near.first().x)
        assertEquals(near.size, near.distinct().size)
    }

    @Test fun `photos of a collage fill the whole story`() {
        for (count in 2..6) {
            val cells = StoryStudio.collageCells(count)
            assertEquals(count, cells.size)
            assertTrue(cells.minOf { it.left } == 0 && cells.minOf { it.top } == 0 && cells.maxOf { it.right } == STORY_WIDTH && cells.maxOf { it.bottom } == STORY_HEIGHT)
        }
    }
}
