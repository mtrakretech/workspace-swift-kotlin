package com.violakrd.workspace.ui.stories

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.*
import com.violakrd.workspace.core.*
import java.io.File

/** Where something lies on a story: its middle in percent of the field, its size and its turn. */
internal data class Spot(val x: Float = 50f, val y: Float = 50f, val size: Float = 28f, val turn: Float = 0f)

internal class Placed(val key: Int, sticker: StoryExtras.Sticker) {
    var sticker by mutableStateOf(sticker)
    var spot: Spot
        get() = Spot(sticker.x, sticker.y, sticker.size, sticker.turn)
        set(value) { sticker = sticker.copy(x = value.x, y = value.y, size = value.size, turn = value.turn) }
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
    var error by mutableStateOf("")
    private var count = 0

    /** What goes out, once it is posted. */
    var ready: NewStory? = null
    var toSend: File? = null

    val isEmpty: Boolean get() = caption.isBlank() && stickers.isEmpty() && lines.isEmpty()
    val packed: StoryWords get() = words.copy(x = at.x.toInt(), y = at.y.toInt(), size = Math.round(at.size), turn = Math.round(at.turn))
    val extras: StoryExtras get() = StoryExtras(stickers.map { it.sticker }, lines, if (caption.isBlank()) emptyList() else tags)

    fun add(sticker: StoryExtras.Sticker) { stickers += Placed(++count, sticker.copy(y = sticker.y + stickers.size % 5 * 7)) }

    fun story(can: StoryFeed.Can, crop: StoryCrop?): NewStory = NewStory(
        kind!!, caption.trim(), packed, extras, tune?.let { NewStory.Sound(it.song.id, it.plays, it.start, it.volume, it.original) }, crop, NewStory.hours(can), NewStory.audience(can),
    )

    /** Back to the camera with nothing on it. */
    fun clear() {
        forget(); given = emptyList(); kind = null; source = null; look = 0; view = StoryView(); seconds = null; caption = ""; words = StoryWords(); at = START
        stickers.clear(); lines = emptyList(); tags = emptyList(); tune = null; error = ""; ready = null
    }

    fun forget() { file?.delete(); toSend?.delete(); file = null; toSend = null; photo = null }

    companion object { val START = Spot(50f, 50f, 28f, 0f) }
}
