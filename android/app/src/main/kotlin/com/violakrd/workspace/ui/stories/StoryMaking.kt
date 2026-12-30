package com.violakrd.workspace.ui.stories

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import com.violakrd.workspace.core.*
import java.io.File

/** Where something lies on a story: its middle in percent of the field, its size and its turn. */
internal data class Spot(val x: Float = 50f, val y: Float = 50f, val size: Float = 28f, val turn: Float = 0f)

/** [picture] is one of one's own. Where it lies is kept apart from what it is, so moving it composes nothing again. */
@Stable
internal class Placed(val key: Int, sticker: StoryExtras.Sticker, val picture: ImageBitmap? = null) {
    var look by mutableStateOf(sticker)
        private set
    var spot by mutableStateOf(Spot(sticker.x, sticker.y, sticker.size, sticker.turn))
    var sticker: StoryExtras.Sticker
        get() = look.copy(x = spot.x, y = spot.y, size = spot.size, turn = spot.turn)
        set(value) { look = value; spot = Spot(value.x, value.y, value.size, value.turn) }
}

/** A song beside the story. [plays] is null when it goes on to the end of a film. */
internal data class Tune(val song: StorySong, val start: Double, val plays: Double?, val volume: Int = 100, val original: Int = 0)

/** A story that is being made: everything that lies on it, until it is posted. It outlives the screen, so nothing is lost when sending fails. */
@Stable
internal class StoryMaking {
    /** From another app, to be opened first. */
    var given: List<Uri> = emptyList()
    var kind: StoryKind? by mutableStateOf(null)
    /** The photo made small, or the film. */
    var file: File? by mutableStateOf(null)
    /** The photo as it was chosen, for a sharper cut. */
    var source: Uri? = null
    /** The photo as it is seen, with its look. */
    var photo: Bitmap? by mutableStateOf(null)
    var look by mutableIntStateOf(0)
    var view by mutableStateOf(StoryView())
    var ratio by mutableFloatStateOf(9f / 16)
    /** Of the film, in seconds. */
    var seconds: Double? by mutableStateOf(null)

    var caption by mutableStateOf("")
    /** Everything but the place, which is in [at]. */
    var words by mutableStateOf(StoryWords())
    var at by mutableStateOf(START)
    val stickers = mutableStateListOf<Placed>()
    var lines by mutableStateOf(emptyList<StoryExtras.Line>())
    var tags by mutableStateOf(emptyList<StoryExtras.Tag>())
    var tune: Tune? by mutableStateOf(null)
    /** A film without its own sound. A song beside it still plays. */
    var isMuted by mutableStateOf(false)
        private set
    var error by mutableStateOf("")
    private var count = 0

    /** Beside a song the film can have been turned down to nothing, and then "on" would not be heard. */
    fun mute(off: Boolean) { isMuted = off; if (!off) tune?.let { if (it.original == 0) tune = it.copy(original = 40) } }

    /** What goes out, once it is posted. */
    var ready: NewStory? = null
    var toSend: File? = null

    /** Words, a drawing or stickers that the server lays over the picture. */
    val hasLayers: Boolean get() = caption.isNotBlank() || lines.isNotEmpty() || stickers.any { it.picture == null }
    val isEmpty: Boolean get() = caption.isBlank() && stickers.isEmpty() && lines.isEmpty()
    val packed: StoryWords get() = words.copy(x = at.x.toInt(), y = at.y.toInt(), size = Math.round(at.size), turn = Math.round(at.turn))
    val extras: StoryExtras get() = StoryExtras(stickers.filter { it.picture == null }.map { it.sticker }, lines, if (caption.isBlank()) emptyList() else tags)

    /** The pictures of one's own, which lie under everything else, as they will when they are part of the photo. */
    val pictures: List<Placed> get() = stickers.filter { it.picture != null }

    fun add(sticker: StoryExtras.Sticker, picture: ImageBitmap? = null) { stickers += Placed(++count, sticker.copy(y = sticker.y + stickers.size % 5 * 7), picture) }

    /** Words with a picture of one's own on them go out as a photo. */
    fun story(can: StoryFeed.Can, crop: StoryCrop?): NewStory = NewStory(
        if (kind == StoryKind.Text && pictures.isNotEmpty()) StoryKind.Photo else kind ?: StoryKind.Text, caption.trim(), packed, extras, tune?.let { NewStory.Sound(it.song.id, it.plays, it.start, it.volume, if (isMuted) 0 else it.original) }, crop, NewStory.hours(can), NewStory.audience(can),
    )

    /** Back to the camera with nothing on it. */
    fun clear() {
        forget(); given = emptyList(); kind = null; source = null; look = 0; view = StoryView(); seconds = null; caption = ""; words = StoryWords(); at = START
        stickers.clear(); lines = emptyList(); tags = emptyList(); tune = null; isMuted = false; error = ""; ready = null
    }

    /** The file that is sent. An earlier one that was made for this is not needed any more. */
    fun sends(made: File?) { toSend?.let { if (it != file && it != made) it.delete() }; toSend = made }

    fun forget() { file?.delete(); toSend?.delete(); file = null; toSend = null; photo = null }

    companion object { val START = Spot(50f, 50f, 28f, 0f) }
}
