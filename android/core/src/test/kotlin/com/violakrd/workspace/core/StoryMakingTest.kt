package com.violakrd.workspace.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StoryMakingTest {
    private val people = listOf(StoryMember(1, "Ali"), StoryMember(2, "Ali Hassan"), StoryMember(3, "Lana Test"))
    private val settings = WorkspaceJson.decodeFromString(StorySettingsPage.serializer(), Fixtures.text("story-settings"))

    @Test fun `the longest name wins`() {
        assertEquals(listOf(2), StoryNames.tags("Well done @Ali Hassan!", people).map { it.user })
        assertEquals(listOf(1, 3), StoryNames.tags("@Ali and @Lana Test", people).map { it.user })
        assertTrue(StoryNames.tags("@Alina", people).isEmpty())
        assertEquals(listOf(0..3), StoryNames.places("@Ali and me", listOf(StoryExtras.Tag(1, "Ali"))))
    }

    @Test fun `typing after an at sign asks for people`() {
        assertEquals("", StoryNames.query("Hi @"))
        assertEquals("Lana T", StoryNames.query("Hi @Lana T"))
        assertNull(StoryNames.query("mail@home"))
        assertNull(StoryNames.query("@Lana Test and"))
        assertEquals(listOf(3), StoryNames.match(people, "lan").map { it.id })
    }

    @Test fun `a straight line keeps its two ends`() {
        val line = (0..100).flatMap { listOf(it.toFloat(), it * 2f) }
        assertEquals(listOf(0f, 0f, 100f, 200f), StoryPen.thin(line))
        assertEquals(listOf(0f, 0f, 50f, 80f, 100f, 0f), StoryPen.thin(listOf(0f, 0f, 50f, 80f, 100f, 0f)))
    }

    @Test fun `only web addresses can be linked`() {
        assertEquals("https://violakrd.com", StoryLimits.webAddress(" violakrd.com "))
        assertNotNull(StoryLimits.webAddress("http://example.com/a?b=c"))
        for (wrong in listOf("hello", "javascript:alert(1)", "https://a b.com", "https://me@example.com", "")) assertNull(wrong, StoryLimits.webAddress(wrong))
    }

    @Test fun `a zoomed picture is cut where it was seen`() {
        val screen = 9f / 16
        assertNull(StoryView().crop(screen, screen))
        // Twice as large and in the middle: the middle half.
        assertEquals(StoryCrop(.25, .25, .5, .5), StoryView(2f).crop(screen, screen))
        // It cannot leave the edge of the screen.
        assertEquals(StoryView(2f, .5f, -.5f), StoryView(2f, 3f, -3f).bound(screen, screen))
        // A wide photo that is drawn whole can be made to fill the height.
        val wide = StoryView(4f).bound(1.5f, screen)
        assertEquals(2 / 3.0, wide.crop(1.5f, screen)!!.h, .001)
        assertEquals(StoryView(1.5f, .1f, 0f).follow(1.5f, 0f, 0f, .2f, 0f).x, .3f, .0001f)
    }

    @Test fun `a story is written as the website writes it`() {
        val story = NewStory(
            StoryKind.Photo, " Hello ", StoryWords(font = 1),
            StoryExtras(listOf(StoryExtras.Sticker("emoji", "🔥", x = 33.333f, size = 72f, turn = -10f, move = "beat"), StoryExtras.Sticker("badge", "NEW", look = 0)), listOf(StoryExtras.Line("#ffffff", 14f, listOf(1.4f, 2.6f)))),
            NewStory.Sound(4, 15.0, 3.5), audience = NewStory.Audience(team = true),
        ).body("u1")
        val extras = story.getValue("extras").jsonObject
        val fire = extras.getValue("stickers").jsonArray[0].jsonObject
        assertEquals("33.3", fire.getValue("x").jsonPrimitive.content)
        assertEquals("350.0", fire.getValue("turn").jsonPrimitive.content)
        assertFalse("options" in fire || "look" in fire || "lat" in fire)
        assertTrue("look" in extras.getValue("stickers").jsonArray[1].jsonObject)
        assertEquals("[1,3]", extras.getValue("lines").jsonArray[0].jsonObject.getValue("points").toString())
        assertEquals("Hello", story.getValue("caption").jsonPrimitive.content)
        assertEquals(StoryWords(font = 1).pack(), story.getValue("background").jsonPrimitive.content)
        assertEquals("{\"team\":true,\"clients\":false,\"roles\":[],\"users\":[]}", story.getValue("audience").toString())
        val plain = NewStory(StoryKind.Photo).body("u1")
        assertFalse("extras" in plain || "background" in plain || "sound" in plain || "crop" in plain)
    }

    @Test fun `who sees it comes from the settings`() {
        assertEquals(NewStory.Audience(team = true), NewStory.audience(StoryFeed.Can(share = listOf("team"), shareDefault = listOf("team", "clients"))))
        assertTrue(NewStory.audience(StoryFeed.Can()).isNobody)
        assertEquals(6, NewStory.hours(StoryFeed.Can(hours = listOf(6, 12))))
    }

    @Test fun `rules read like sentences`() {
        assertEquals("Watches, posts.", settings.rule("team").summary(settings.base))
        assertEquals("Watches, cannot post.", settings.rule("clients").summary(settings.base))
        assertEquals("manages others, 1 more setting.", settings.rule("role", 3).summary())
        assertEquals("Nothing set yet.", settings.rule("role", 5).summary())
        assertEquals(listOf(3, 4), settings.ruledRoles.map { it.id })
        assertEquals(listOf(5, 6), settings.freeRoles.map { it.id })
        assertEquals("team", StoryPermissions.show("watch_from", settings.base["watch_from"], settings))
        assertEquals("general colours", StoryPermissions.show("ring", JsonNull, settings))
        assertEquals("yes", StoryPermissions.show("watch", JsonPrimitive(true), settings))
        assertEquals("6 hours, 2 days", StoryPermissions.show("hours", WorkspaceJson.parseToJsonElement("[6,48]"), settings))
        assertEquals(listOf(6, 24), StoryPermissions.hours("6, 24 6 x 0"))
    }

    private val server = MockWebServer().also { it.start() }
    private val workspace = Workspace(WorkspaceHttp(server.url("/").toString().toHttpUrl(), okhttp3.CookieJar.NO_COOKIES, "ViolaTest/1"))
    @After fun stop() = server.close()

    private fun answers(vararg codes: Int) {
        server.enqueue(json("""{"token":"t"}"""))
        for (code in codes) server.enqueue(json("""{"received":1}""", code))
    }
    private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
    private fun file(size: Int) = File.createTempFile("story", ".bin").apply { deleteOnExit(); writeBytes(ByteArray(size) { (it % 251).toByte() }) }

    @Test fun `a large file goes up in parts, and a lost part is sent again`(): Unit = runBlocking {
        answers(200, 503, 200)
        val steps = mutableListOf<Long>()
        workspace.uploadForStory(file(7 * 1024 * 1024), "video", retryAfter = 1) { steps += it }
        assertEquals(listOf(6L * 1024 * 1024, 7L * 1024 * 1024), steps)
        val sent = List(server.requestCount) { server.takeRequest() }.filter { it.url.encodedPath.endsWith("stories/upload") }.map { it.body!! }
        assertEquals(3, sent.size)
        assertTrue(sent[1].size in 1_048_576..1_050_000 && sent[2].size == sent[1].size)
    }

    @Test fun `a refused file is not sent again`() {
        answers(422)
        assertThrows(WorkspaceError.Invalid::class.java) { runBlocking { workspace.uploadForStory(file(10), "photo", 1) } }
    }

    @Test fun `a phone is filled and a wide screen shows the whole story`() {
        val phone = 9f / 20; val tablet = 3f / 4
        assertTrue(StoryView.fills(9f / 16, phone) && StoryView.fills(3f / 4, phone) && StoryView.fills(9f / 16, .6f))
        assertTrue(!StoryView.fills(9f / 16, tablet) && !StoryView.fills(.8f, phone) && !StoryView.fills(1.5f, phone))
        // Zoomed twice on a tablet, a story still stands inside the sides of the screen's width.
        assertTrue(StoryView(1f).bound(9f / 16, tablet) == StoryView(1f) && StoryView(1.2f, 1f).bound(9f / 16, tablet).x == 0f)
    }

    @Test fun `an own song needs no page`() {
        val song = WorkspaceJson.decodeFromString(StorySongs.serializer(), """{"tracks":[{"id":4,"title":"Song","artist":"Karo Test","seconds":30,"page":"","license":"Used with permission","image":"https://example.com/a.jpg"}]}""").tracks.single()
        assertEquals("Used with permission" to "", song.license to song.page)
    }
}
