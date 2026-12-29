package com.violakrd.workspace

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import com.violakrd.workspace.core.NewStory
import com.violakrd.workspace.core.StoryExtras
import com.violakrd.workspace.core.StoryFeed
import com.violakrd.workspace.core.StoryKind
import com.violakrd.workspace.core.StoryLimits
import com.violakrd.workspace.data.OwnStickers
import com.violakrd.workspace.ui.stories.StoryMaking
import com.violakrd.workspace.ui.stories.burnSize
import com.violakrd.workspace.ui.stories.burned
import com.violakrd.workspace.ui.stories.filmSheet
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One's own pictures as stickers: kept on the phone, and drawn into what is sent. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class OwnPicturesTest {
    private fun plain(wide: Int, high: Int, color: Int) = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    private fun making() = StoryMaking().apply {
        kind = StoryKind.Text; caption = "Hello"
        add(StoryExtras.Sticker(StoryLimits.OWN, "", x = 50f, y = 50f, size = 100f), plain(64, 64, Color.RED).asImageBitmap())
        add(StoryExtras.Sticker("badge", "NEW", x = 20f, y = 20f, size = 30f))
    }

    @Test fun `a picture stands whole in a see-through square`() {
        val made = OwnStickers.square(plain(200, 100, Color.RED))
        assertEquals(512 to 512, made.width to made.height)
        assertEquals(Color.RED, made.getPixel(256, 256)); assertEquals(Color.RED, made.getPixel(4, 256)); assertEquals(Color.RED, made.getPixel(507, 256))
        assertEquals(0, Color.alpha(made.getPixel(256, 60))); assertEquals(0, Color.alpha(made.getPixel(256, 460)))
    }

    @Test fun `they stay on the phone until they are deleted or the person leaves`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val own = OwnStickers(context); own.clear()
        val first = own.add(plain(20, 20, Color.RED)); Thread.sleep(5); val second = own.add(plain(20, 20, Color.BLUE))
        assertEquals(listOf(second, first), OwnStickers(context).apply { load() }.all)
        assertEquals(Color.BLUE, own.open(second)!!.getPixel(256, 256))
        own.remove(second); assertEquals(listOf(first), own.all)
        own.clear(); assertEquals(emptyList<Any>(), OwnStickers(context).apply { load() }.all)
    }

    @Test fun `a word story with a picture goes out as a photo, and the server never hears of the picture`() {
        val story: NewStory = making().story(StoryFeed.Can(), null)
        assertEquals(StoryKind.Photo, story.kind)
        assertEquals(listOf("badge"), story.extras.stickers.map { it.type })
        assertEquals(StoryKind.Text, StoryMaking().apply { kind = StoryKind.Text; caption = "Hello" }.story(StoryFeed.Can(), null).kind)
    }

    @Test fun `it is drawn into the photo where it lay`() = runBlocking {
        val made = burned(plain(90, 160, Color.GREEN), emptyList(), making().pictures, 9f / 16)
        assertEquals(Color.RED, made.getPixel(made.width / 2, made.height * 54 / 100))
        assertEquals(Color.GREEN, made.getPixel(10, 10)); assertEquals(Color.GREEN, made.getPixel(made.width / 5, made.height / 5))
    }

    @Test fun `a film gets a see-through sheet of even sides`() = runBlocking {
        val sheet = filmSheet(making().pictures, null, 9f / 19.5f); val size = burnSize(9f / 19.5f, 1920)
        assertEquals(size.width to size.height, sheet.width to sheet.height); assertEquals(0, size.width % 2 + size.height % 2)
        assertEquals(0, Color.alpha(sheet.getPixel(5, 5)))
        assertEquals(Color.RED, sheet.getPixel(sheet.width / 2, sheet.height / 2))
    }
}
