package com.violakrd.workspace

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.shell.Tab
import com.violakrd.workspace.ui.stories.*
import com.violakrd.workspace.ui.stories.Spot
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.YearMonth

/** Stories: the player, the editor with its pages, the archive and the settings. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", application = android.app.Application::class)
class StoryPictures : Pictures() {
    private val web = AiServer()
    private var signed: SignedIn? = null
    private fun signedIn(account: Account) = web.person(account).also { signed = it }
    @After fun stop() { signed?.scope?.cancel(); web.server.close() }

    private val feed get() = props("dashboard", DashboardPage.serializer()).stories!!
    private val songs get() = read("story-songs", StorySongs.serializer()).tracks
    private val settings get() = read("story-settings", StorySettingsPage.serializer())
    private val archive get() = read("story-archive", StoryArchivePage.serializer())

    /** The ground a story stands on: nothing of the app's own bars. */
    private fun full(name: String, content: @Composable BoxScope.() -> Unit) = picture(name) { CompositionLocalProvider(LocalContentColor provides Color.White) { Box(Modifier.fillMaxSize().background(Color.Black), content = content) } }

    private fun photo() = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawRect(0f, 0f, 540f, 960f, Paint().apply { shader = LinearGradient(0f, 0f, 540f, 960f, intArrayOf(0xFF24434D.toInt(), 0xFFB56B45.toInt(), 0xFF1D1A2A.toInt()), null, Shader.TileMode.CLAMP) })
    }
    private fun making(kind: StoryKind) = StoryMaking().apply { this.kind = kind; if (kind == StoryKind.Photo) { photo = photo(); file = java.io.File("photo.jpg") } }
    private fun decorated() = making(StoryKind.Photo).apply {
        caption = "ڕۆژێکی خۆش لەگەڵ @Karo Test"; tags = listOf(StoryExtras.Tag(9, "Karo Test")); at = Spot(50f, 62f, 28f, -4f)
        add(StoryExtras.Sticker("emoji", "🔥", x = 78f, y = 18f, size = 72f, move = "beat"))
        add(StoryExtras.Sticker("poll", "Tea or coffee?", x = 50f, y = 30f, size = 20f, options = listOf("Tea", "Coffee")))
        add(StoryExtras.Sticker("place", "Erbil Citadel", x = 34f, y = 10f, size = 26f, lat = 36.19, lng = 44.0))
        lines = listOf(StoryExtras.Line("#fdcb5c", 14f, listOf(200f, 1300f, 400f, 1350f, 600f, 1300f, 800f, 1350f)))
    }

    @Test fun storyOfAnother() = full("e14-viewer-words") { StoryViewer(StoryOpening(feed, 9), signedIn(designer), {}, {}) }
    @Test fun storyAsClient() = full("e14-viewer-client") { StoryViewer(StoryOpening(feed.copy(can = feed.can.copy(post = false, reply = false)), 9), signedIn(client), {}, {}) }
    @Test fun myStory() = full("e14-viewer-mine") { StoryViewer(StoryOpening(feed, 7), signedIn(designer), {}, {}) }
    @Test @Config(fontScale = 1.6f) fun storyLargeText() = full("e14-viewer-large-text") { StoryViewer(StoryOpening(feed, 9), signedIn(designer), {}, {}) }
    @Test fun insights() = full("e14-insights") { Insights(feed.mine!!.stories[0], read("story-activity", StoryActivity.serializer()), null, Modifier.fillMaxSize().padding(top = 40.dp), Modifier, {}, {}, {}) }

    private fun editor(name: String, making: StoryMaking, isLooking: Boolean = false, message: String = "") = full(name) {
        val hands = remember { StoryHands(making) }
        EditorPicture(making, hands, null, false, false) {}
        EditorBars(making, hands, isLooking, false, false, message, message.isNotEmpty(), {}, {}, {}, {}, {}, {})
    }
    @Test fun editorPhoto() = editor("e14-editor-photo", decorated())
    @Test fun editorFilm() = editor("e14-editor-film", making(StoryKind.Video).apply { caption = "Good morning" })
    @Test fun editorFilmMuted() = editor("e14-editor-film-muted", making(StoryKind.Video).apply { caption = "Good morning"; mute(true) })
    @Test fun aFilmWithoutItsSoundKeepsItsSong() {
        val made = making(StoryKind.Video).apply { tune = tuneOf(songs[0], 20.0, true); mute(true) }
        org.junit.Assert.assertEquals(0, made.story(feed.can, null).sound?.original)
        made.mute(false)
        org.junit.Assert.assertEquals(40, made.story(feed.can, null).sound?.original)
        made.mute(true); made.tune = null
        org.junit.Assert.assertNull(made.story(feed.can, null).sound)
    }
    @Test fun editorWords() = editor("e14-editor-empty", making(StoryKind.Text))
    @Test fun editorBackgrounds() = editor("e14-editor-backgrounds", making(StoryKind.Text).apply { caption = "Good morning"; words = StoryWords(back = 2) }, isLooking = true)
    @Test fun editorProblem() = editor("e14-editor-problem", decorated(), message = "You're offline.")
    @Test @Config(fontScale = 1.6f) fun editorLargeText() = editor("e14-editor-large-text", decorated(), isLooking = true)
    @Test fun wordsEditor() = full("e14-words") { val made = decorated(); val hands = remember { StoryHands(made) }; EditorPicture(made, hands, null, true, false) {}; WordsEditor(made, hands, listOf(StoryMember(9, "Karo Test"))) {} }
    @Test fun drawing() = full("e14-drawing") { val made = decorated(); EditorPicture(made, remember { StoryHands(made) }, null, false, true) {}; DrawingPad(made.lines, {}) {} }
    @Test fun allTools() = full("e14-tools") { ToolTray(true, decorated(), false, false, {}) {} }
    @Test fun severalFiles() = full("e14-several") { SeveralFiles(List(4) { android.net.Uri.parse("content://x/$it") }, false, "", true, {}, {}) {} }

    private fun camera(name: String, isRecording: Boolean = false, words: String = "", isProblem: Boolean = false, label: String = "") = full(name) {
        CameraLook(isRecording, false, FlashWay.Auto, words, isProblem, label, false, feed.can, null, { 1f }, {}, {}, {}, {}, {}, {}, {}, {}, {}) { Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF24434D), Color(0xFFB56B45), Color(0xFF1D1A2A))))) }
    }
    @Test fun camera() = camera("e14-camera")
    @Test fun cameraRecording() = camera("e14-camera-film", isRecording = true, label = "2.4×")
    @Test fun cameraRefused() = camera("e14-camera-refused", words = StoryLens.NO_CAMERA, isProblem = true)

    private fun ownPicture() = java.io.File.createTempFile("own", ".png").also { file ->
        val picture = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also { Canvas(it).drawCircle(256f, 256f, 200f, Paint().apply { color = 0xFF34D399.toInt() }) }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun tray(name: String, own: List<java.io.File>? = emptyList(), error: String? = null) = full(name) {
        Column(Modifier.fillMaxSize().background(PaneGround).padding(16.dp, 40.dp), Arrangement.spacedBy(14.dp)) { StickerShelves(own, error, false, {}, {}, {}) {} }
    }
    /** The first picture is opened alone: the drawing library of these tests stops the whole run when two threads open its first ones together. */
    @org.junit.Before fun warm() { android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(ownPicture())) }
    @Test fun trayWhole() = tray("e14-tray", listOf(ownPicture(), ownPicture()))
    @Test fun trayWithoutOwn() = tray("e14-tray-clients", null)
    @Test fun trayProblem() = tray("e14-tray-problem", error = "This picture cannot be opened here. Try a PNG.")
    @Test @Config(fontScale = 1.6f) fun trayLargeText() = tray("e14-tray-large-text")
    @Test fun trayFull() = full("e14-tray-full") { StickerTray(true, null, true, {}, {}) {} }

    private fun music(name: String, list: List<StorySong>?, shelf: String?, error: String? = null, limited: Boolean = false) = full(name) {
        Column(Modifier.fillMaxSize().background(PaneGround).padding(16.dp, 40.dp), Arrangement.spacedBy(14.dp)) { MusicContent("", {}, shelf, list, limited, error, 2, true, 71f, {}, {}, {}, {}, {}, {}) }
    }
    @Test fun music() = music("e14-music", songs, "Chill")
    @Test fun musicSaved() = music("e14-music-saved-empty", emptyList(), "Saved")
    @Test fun musicKurdish() = music("e14-music-kurdish-empty", emptyList(), "Kurdish")
    @Test fun musicLimited() = music("e14-music-limited", songs.take(2), null, limited = true)
    @Test fun musicOffline() = music("e14-music-offline", null, "Chill", "You're offline.")
    @Test fun soundEditor() = full("e14-sound") {
        Column(Modifier.fillMaxSize().background(PaneGround).padding(16.dp, 40.dp), Arrangement.spacedBy(16.dp)) { TuneEditor(tuneOf(songs[0], 42.0, true).copy(plays = 15.0), List(368) { 20 + it * 37 % 80 }, 42.0, true, false, null, {}, {}, {}) {} }
    }

    private fun archive(name: String, tab: Int, list: List<Story>? = archive.stories, error: String? = null) = picture(name, Tab.Profile) {
        StoryArchiveContent(tab, {}, list, false, error, today, YearMonth.of(2026, 12), list, { null }, {}, {}, {}, { _, _ -> }, {})
    }
    @Test fun archiveGrid() = archive("e14-archive", 0)
    @Test fun archiveScrolled() = pictureScrolled("e14-archive-scrolled", Tab.Profile) {
        StoryArchiveContent(0, {}, List(5) { round -> archive.stories.map { it.copy(id = it.id + round * 1000) } }.flatten(), false, null, today, YearMonth.of(2026, 12), archive.stories, { null }, {}, {}, {}, { _, _ -> }, {})
    }
    @Test fun archiveMonth() = archive("e14-archive-month", 1)
    @Test fun archiveEmpty() = archive("e14-archive-empty", 0, emptyList())
    @Test fun archiveOffline() = archive("e14-archive-offline", 0, null, "You're offline.")

    private fun settings(name: String, page: StorySettingsPage? = settings, error: String? = null, check: StoryCheck? = null) = picture(name, Tab.Profile) { StorySettingsContent(page, error, false, check?.let { 11 }, check, null, StorySettingsActions()) }
    @Test @Config(qualifiers = "w412dp-h3300dp-xhdpi") fun settingsWhole() = settings("e14-settings", check = StoryCheck(settings.base, settings.base.mapValues { kotlinx.serialization.json.JsonPrimitive("Team default") }))
    @Test fun settingsOffline() = settings("e14-settings-offline", null, "You're offline.")
    @Test @Config(qualifiers = "w412dp-h3300dp-xhdpi", fontScale = 1.5f) fun settingsLargeText() = settings("e14-settings-large-text")
    @Test @Config(qualifiers = "w412dp-h3000dp-xhdpi") fun ruleOfTeam() = picture("e14-rule-team", Tab.Profile) {
        RuleEditor(settings, settings.rule("team").let { rule -> listOf("watch_from", "share").fold(rule) { all, key -> all.with(key, settings.base[key]) }.with("hours", settings.base["hours"]).with("ring", kotlinx.serialization.json.JsonArray(settings.general.ringNew.map { kotlinx.serialization.json.JsonPrimitive(it) })) }, false, {}) {}
    }
    @Test fun ruleOfPerson() = picture("e14-rule-person", Tab.Profile) { RuleEditor(settings, settings.rule("user", 21), false, {}) {} }

    // Under the finger

    private fun touchedStory(): () -> androidx.compose.ui.geometry.Rect {
        rule.mainClock.autoAdvance = false
        rule.setContent { com.violakrd.workspace.ui.theme.ViolaTheme { StoryViewer(StoryOpening(feed, 9), signedIn(designer), {}, {}) } }
        rule.mainClock.advanceTimeBy(1_500)
        return { rule.mainClock.advanceTimeByFrame(); rule.onNodeWithContentDescription("Story by", substring = true).fetchSemanticsNode().boundsInRoot }
    }

    @Test fun `a story that is held halfway to the next one stands still`() {
        val place = touchedStory()
        rule.onRoot().performTouchInput { down(center) }
        repeat(8) { rule.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(width * .06f, 0f)) }; place() }
        val held = place()
        // A resting finger trembles by a pixel. The story must not do more than that.
        repeat(12) { turn ->
            rule.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(if (turn % 2 == 0) 1f else -1f, 0f)) }
            val now = place()
            org.junit.Assert.assertEquals("turn $turn", held.width, now.width, 6f); org.junit.Assert.assertEquals("turn $turn", held.left, now.left, 6f)
        }
        rule.onRoot().performTouchInput { up() }
    }

    @Test fun `a story that is pulled down stays under the finger`() {
        val place = touchedStory()
        val top = place().center.y
        rule.onRoot().performTouchInput { down(center) }
        repeat(10) { rule.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, 30f)) }; place() }
        repeat(8) { turn ->
            rule.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, if (turn % 2 == 0) 1f else -1f)) }
            org.junit.Assert.assertEquals("turn $turn", top + 300, place().center.y, 6f)
        }
        rule.onRoot().performTouchInput { up() }
    }

    /** On its way: half turned, pulled down, and between its circle and the whole page. */
    @Test fun storyOnItsWay() {
        rule.mainClock.autoAdvance = false
        var isOpen by mutableStateOf(false)
        val person = signedIn(designer)
        rule.setContent { com.violakrd.workspace.ui.theme.ViolaTheme { Box(Modifier.fillMaxSize().background(Color(0xFF101416))) {
            Box(Modifier.statusBarsPadding()) { com.violakrd.workspace.ui.home.StoriesRow(feed, { isOpen = true }, {}, null) }
            if (isOpen) StoryViewer(StoryOpening(feed, 9), person, {}, { isOpen = false })
        } } }
        fun shot(name: String) = rule.onRoot().captureRoboImage("build/pictures/$name.png")
        rule.mainClock.advanceTimeBy(500); rule.runOnIdle { isOpen = true }
        for (step in 1..4) { rule.mainClock.advanceTimeBy(64); shot("s1-story-opens-$step") }
        rule.mainClock.advanceTimeBy(1_500)
        rule.onRoot().performTouchInput { down(center) }
        repeat(8) { rule.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(width * .06f, 0f)) }; rule.mainClock.advanceTimeByFrame() }
        shot("s2-story-half-turned")
        rule.onRoot().performTouchInput { up() }; rule.mainClock.advanceTimeBy(1_500)
        rule.onRoot().performTouchInput { down(center) }
        repeat(8) { rule.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, 60f)) }; rule.mainClock.advanceTimeByFrame() }
        shot("s3-story-pulled")
        rule.onRoot().performTouchInput { up() }; rule.mainClock.advanceTimeBy(180); shot("s4-story-closes")
        rule.mainClock.advanceTimeBy(1_000); org.junit.Assert.assertFalse(isOpen)
    }
}
