package com.violakrd.workspace.ui.stories

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.StorySong
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.MainButton
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** A photo or words with a song stay 15 seconds, or up to 30 when that is chosen. */
internal const val TUNE_SECONDS = 15.0
internal const val TUNE_MOST = 30.0
private val shelves = listOf(KURDISH, "Chill", "Lofi", "Cozy", "Acoustic", "Pop", "Oriental", "Happy", "Dance", "Ambient", "Midnight", "Cinematic", "Hip hop")
private const val SAVED = "Saved"
private const val KURDISH = "Kurdish"

internal fun clock(seconds: Double): String = "%d:%02d".format(Locale.ROOT, floor(seconds / 60).toInt(), floor(seconds % 60).toInt())

/** Songs often begin quietly, so a long one starts a little way in. */
internal fun tuneOf(song: StorySong, length: Double, isFilm: Boolean): Tune =
    Tune(song, if (song.seconds > length * 3) (song.seconds * .2).roundToInt().toDouble() else 0.0, if (isFilm) null else minOf(TUNE_SECONDS, song.seconds), 100, if (isFilm) 40 else 0)

internal fun Tune.lasts(length: Double): Double = minOf(length, song.seconds).let { minOf(it, plays ?: it) }

/** A film's song goes to its end unless a shorter part is chosen. */
internal fun Tune.part(start: Double, seconds: Double, length: Double, isFilm: Boolean): Tune {
    val most = minOf(length, song.seconds)
    return copy(start = start.coerceIn(0.0, (song.seconds - seconds).coerceAtLeast(0.0)), plays = if (isFilm && seconds >= most) null else seconds)
}

internal fun SignedIn.songAddress(song: Int): String = workspace.http.address("workspace/stories/music/$song/play").toString()

@Composable
internal fun BoxScope.SoundSheet(shown: Boolean, making: StoryMaking, length: Double, isSilent: Boolean, onSilent: (Boolean) -> Unit, person: SignedIn, onRestart: () -> Unit, onClose: () -> Unit) {
    val tune = making.tune
    val isFilm = making.kind == StoryKindFilm
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tune?.song?.id) {
        error = null
        if (tune != null) try { person.stories.prepare(tune.song.id) } catch (problem: IOException) { error = problem.message }
    }
    MusicPage(shown && tune == null, person, onClose, onSilent) { song -> onSilent(false); making.tune = tuneOf(song, length, isFilm); onRestart() }
    StorySheet(shown && tune != null, "Audio Editor", { onSilent(false); onClose() }, back = PaneGround) {
        if (tune != null) TuneEditor(if (making.isMuted) tune.copy(original = 0) else tune, person.stories.wave(tune.song.id), length, isFilm, isSilent, error, onSilent, { onSilent(false); making.tune = null }, { onSilent(false); onClose() }) { next ->
            val isMoved = next.start != tune.start || next.plays != tune.plays
            making.tune = next
            if (isFilm) making.mute(next.original == 0)
            if (isMoved) onRestart()
        }
    }
}

private val StoryKindFilm = com.violakrd.workspace.core.StoryKind.Video

@Composable
internal fun ColumnScope.TuneEditor(tune: Tune, wave: List<Int>?, length: Double, isFilm: Boolean, isSilent: Boolean, error: String?, onSilent: (Boolean) -> Unit, onRemove: () -> Unit, onDone: () -> Unit, onChange: (Tune) -> Unit) {
    val most = minOf(length, tune.song.seconds)
    val plays = tune.lasts(length)
    Row(Modifier.fillMaxWidth().pane(RoundedCornerShape(16.dp)).padding(start = 10.dp, end = 4.dp, top = 9.dp, bottom = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        SongCover(null, 48.dp, image = tune.song.image)
        SongNames(tune.song.title, tune.song.artist, Modifier.weight(1f))
        GlassIcon(if (isSilent) Icons.Play else Icons.Pause, if (isSilent) "Play" else "Pause", size = 22.dp) { onSilent(!isSilent) }
        GlassIcon(Icons.Trash, "Remove sound", size = 20.dp, onClick = onRemove)
    }
    Trimmer(tune.song.seconds, tune.start, plays, wave) { onChange(tune.part(it, plays, length, isFilm)) }
    val lengths = listOf(5.0, 10.0, 15.0, 30.0).filter { it <= most }.let { if (isFilm && most !in it) it + most else it }
    if (lengths.size > 1) Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text("Clip duration", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        Segments(lengths.map { if (it in listOf(5.0, 10.0, 15.0, 30.0)) "${it.toInt()}s" else "All" }, lengths.indexOfFirst { abs(it - plays) < .05 }) { onChange(tune.part(tune.start, lengths[it], length, isFilm)) }
    }
    if (isFilm) { Loudness("Music", tune.volume) { onChange(tune.copy(volume = it)) }; Loudness("Video sound", tune.original) { onChange(tune.copy(original = it)) } }
    Problem(error)
    MainButton("Done", Modifier.fillMaxWidth(), onClick = onDone)
}

@Composable
private fun Loudness(name: String, value: Int, onChange: (Int) -> Unit) = Column {
    Text("$name  $value%", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    Row(Modifier.height(44.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon(if (value > 0) Icons.Speaker else Icons.SpeakerOff, null, Modifier.size(21.dp), Color.White)
        Level(value.toFloat(), 0f..100f, name, Modifier.weight(1f)) { onChange((it / 5).roundToInt() * 5) }
    }
}

@Composable
private fun SongNames(title: String, artist: String, modifier: Modifier, isOn: Boolean = false) = Column(modifier, Arrangement.spacedBy(2.dp)) {
    Words(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = if (isOn) Viola.cream else Color.White, maxLines = 1)
    Words(artist, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = Viola.quiet, maxLines = 1)
}

/**
 * The part that plays stands in a frame in the middle, always equally wide, and the song's wave is pulled along under it.
 * Below it lies the whole song, where a tap jumps to any part.
 */
@Composable
private fun Trimmer(seconds: Double, start: Double, plays: Double, wave: List<Int>?, onChange: (Double) -> Unit) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var moving by remember { mutableStateOf<Double?>(null) }
    val now by rememberUpdatedState(start); val change by rememberUpdatedState(onChange)
    val most = (seconds - plays).coerceAtLeast(0.0)
    fun limit(value: Double) = Math.round(value.coerceIn(0.0, most) * 10) / 10.0
    var rolling by remember { mutableStateOf<Job?>(null) }
    fun rest() { moving?.let { change(limit(it)) }; moving = null }
    // "Done" can come while the wave still rolls.
    DisposableEffect(Unit) { onDispose { rest() } }
    val shown = moving ?: start
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text("Slide to choose the part", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            Text("${clock(shown)} – ${clock(shown + plays)}", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = Viola.cream)
        }
        Canvas(
            Modifier.fillMaxWidth().height(76.dp).pane(RoundedCornerShape(20.dp)).pointerInput(plays, seconds) {
                val second = size.width * FRAME / plays.coerceAtLeast(1.0)
                val speed = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { rolling?.cancel(); speed.resetTracking(); view.tick(); moving = moving ?: now },
                    onDragEnd = {
                        // The wave rolls out, as a list does.
                        val pace = -speed.calculateVelocity().x / second
                        rolling = scope.launch { try { AnimationState(0f, pace.toFloat()).let { roll -> var last = 0f; roll.animateDecay(exponentialDecay(1.6f, .05f)) { moving = ((moving ?: now) + value - last).coerceIn(0.0, most); last = value } } } finally { if (isActive) rest() } }
                    }, onDragCancel = { rest() },
                ) { finger, by -> finger.consume(); speed.addPosition(finger.uptimeMillis, finger.position); moving = ((moving ?: now) - by / second).coerceIn(0.0, most) }
            }.semantics {
                contentDescription = "Part that plays"; stateDescription = "${clock(shown)} to ${clock(shown + plays)}"
                progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), 0f..most.coerceAtLeast(.1).toFloat())
                setProgress { change(limit(it.toDouble())); true }
            },
        ) {
            val frame = size.width * FRAME; val left = (size.width - frame) / 2; val second = frame / plays.coerceAtLeast(1.0).toFloat()
            // As many bars as there is room for; a long part shows every second or third of them.
            val step = maxOf(.5, 5.dp.toPx() / second.toDouble())
            val from = maxOf(0, floor((shown - left / second) / step).toInt()); val to = minOf((seconds / step).toInt(), floor((shown + (left + frame) / second + left / second) / step).toInt())
            for (index in from until to) {
                val at = (index + .5) * step; val x = left + ((at - shown) * second).toFloat()
                val half = maxOf(2f, (wave?.getOrNull((at * 2).toInt()) ?: 0) * .26f).coerceAtMost(28f).dp.toPx()
                drawLine(if (at >= shown && at <= shown + plays) Viola.cream else Color(0x4DFFFFFF), Offset(x, center.y - half), Offset(x, center.y + half), 3.dp.toPx(), StrokeCap.Round)
            }
            drawRoundRect(Color(0x1FF4E8BE), Offset(left, 0f), Size(frame, size.height), CornerRadius(16.dp.toPx()))
            drawRoundRect(Viola.cream, Offset(left, 1.dp.toPx()), Size(frame, size.height - 2.dp.toPx()), CornerRadius(16.dp.toPx()), style = Stroke(2.5.dp.toPx()))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("0:00", style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
            Canvas(
                Modifier.weight(1f).height(44.dp).clearAndSetSemantics {}.pointerInput(plays, seconds) {
                    awaitEachGesture {
                        val down = awaitFirstDown(); down.consume(); rolling?.cancel()
                        fun at(x: Float) { moving = (x / size.width * seconds - plays / 2).coerceIn(0.0, most) }
                        at(down.position.x); view.tick()
                        drag(down.id) { it.consume(); at(it.position.x) }
                        rest()
                    }
                },
            ) {
                val bars = (size.width / 4.dp.toPx()).toInt().coerceAtLeast(1)
                for (index in 0 until bars) {
                    val at = (index + .5) / bars * seconds; val x = (index + .5f) / bars * size.width
                    val half = maxOf(1.5f, (wave?.getOrNull((at * 2).toInt()) ?: 0) * .1f).coerceAtMost(11f).dp.toPx()
                    drawLine(if (at >= shown && at <= shown + plays) Viola.cream else Color(0x40FFFFFF), Offset(x, center.y - half), Offset(x, center.y + half), 2.dp.toPx(), StrokeCap.Round)
                }
                val left = (shown / seconds).toFloat() * size.width; val wide = maxOf(8.dp.toPx(), (plays / seconds).toFloat() * size.width)
                drawRoundRect(Viola.cream, Offset(left, 6.dp.toPx()), Size(wide, size.height - 12.dp.toPx()), CornerRadius(7.dp.toPx()), style = Stroke(1.5.dp.toPx()))
            }
            Text(clock(seconds), style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
        }
    }
}

/** The part of the width that the frame takes. */
private const val FRAME = .62f

/** What is asked for: one of the shelves, the saved songs, or a search. */
@Composable
private fun BoxScope.MusicPage(shown: Boolean, person: SignedIn, onClose: () -> Unit, onListening: (Boolean) -> Unit, onPick: (StorySong) -> Unit) {
    val model = person.stories
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val focus = LocalFocusManager.current
    StorySheet(shown, "Audio", onClose, full = true, back = PaneGround, scrolls = false) {
        val player = remember { StoryPlayer(context, person.graph.downloads.streams) }
        var shelf by remember { mutableStateOf<String?>(model.shelf) }
        var words by remember { mutableStateOf("") }
        var asked by remember { mutableStateOf(model.shelf.lowercase()) }
        val key = if (shelf == SAVED) null else asked
        val list = model.known(key)
        var error by remember { mutableStateOf<String?>(null) }
        var current by remember { mutableIntStateOf(0) }
        var isPlaying by remember { mutableStateOf(false) }
        var at by remember { mutableFloatStateOf(0f) }
        DisposableEffect(Unit) { onDispose { player.release(); if (isPlaying) onListening(false) } }
        LaunchedEffect(isPlaying) { onListening(isPlaying); player.play(isPlaying); while (isPlaying) { delay(250); at = player.position / 1000f } }
        LaunchedEffect(player.hasEnded, player.hasFailed) { if (player.hasEnded) { isPlaying = false; at = 0f; player.seek(0) }; if (player.hasFailed) { isPlaying = false; current = 0; error = "This song cannot be played now." } }
        LaunchedEffect(key) {
            isPlaying = false; current = 0; at = 0f; player.show(null); error = null
            if (!model.isFresh(key)) try { model.load(key) } catch (problem: IOException) { if (model.known(key) == null) error = problem.message }
        }
        fun listen(song: StorySong) {
            view.tick(); error = null
            if (current == song.id) { isPlaying = !isPlaying; return }
            current = song.id; at = 0f; player.show(person.songAddress(song.id)); isPlaying = true; player.play(true)
        }
        MusicContent(
            words, { words = it }, shelf, list?.tracks, list?.limited == true && shelf != SAVED, error, current, isPlaying, at,
            onFind = { if (words.trim().length > 1) { focus.clearFocus(); shelf = null; asked = words.trim().lowercase() } },
            onShelf = { words = ""; shelf = it; model.shelf = it; asked = it.lowercase() },
            onListen = ::listen, onSeek = { at = it; player.seek((it * 1000).toLong()) }, onPick = { isPlaying = false; onPick(it) },
            onKeep = { song -> view.tick(); scope.launch { error = model.keep(song.id, !song.saved) } },
        )
    }
}

@Composable
internal fun ColumnScope.MusicContent(
    words: String, onWords: (String) -> Unit, shelf: String?, songs: List<StorySong>?, isLimited: Boolean, error: String?, current: Int, isPlaying: Boolean, at: Float,
    onFind: () -> Unit, onShelf: (String) -> Unit, onListen: (StorySong) -> Unit, onSeek: (Float) -> Unit, onPick: (StorySong) -> Unit, onKeep: (StorySong) -> Unit,
) {
    val view = LocalView.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FindLine(words, onWords, "Search songs or artists", Modifier.weight(1f), onFind)
        val isSaved = shelf == SAVED
        Box(
            Modifier.size(44.dp).then(if (isSaved) Modifier.clip(CircleShape).background(Cream) else Modifier.pane(CircleShape)).clickable(role = Role.Button) { view.tick(); onShelf(SAVED) }.semantics { contentDescription = "Saved songs"; selected = isSaved }, Alignment.Center,
        ) { Icon(Icons.Bookmark, null, Modifier.size(19.dp), if (isSaved) OnCream else Color.White) }
    }
    Pills(shelves, shelves.indexOf(shelf)) { onShelf(shelves[it]) }
    Problem(error)
    if (isLimited) Hint("The song service has reached its search limit for now. These songs come from your own library.")
    if (songs == null) { if (error == null) Hint("Looking for songs…"); return }
    if (songs.isEmpty()) { Hint(when (shelf) { SAVED -> "Tap the bookmark on a song to keep it here."; KURDISH -> "Kurdish songs appear here when an admin adds them in Story settings on the website."; else -> "No songs found. Try another word." }); return }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(songs, key = { it.id }) { song ->
            val isOn = song.id == current
            SongRow(song, isOn, isOn && isPlaying, at, Modifier.animateItem(), { onListen(song) }, onSeek, { onKeep(song) }) { view.tick(); onPick(song) }
        }
    }
}

/** A tap listens, and the song that is on opens up: its place can be moved there. "Use" puts it on the story. */
@Composable
private fun SongRow(song: StorySong, isOn: Boolean, isPlaying: Boolean, at: Float, modifier: Modifier, onListen: () -> Unit, onSeek: (Float) -> Unit, onKeep: () -> Unit, onPick: () -> Unit) = Column(
    modifier.fillMaxWidth().then(if (isOn) Modifier.pane(RoundedCornerShape(22.dp)) else Modifier.clip(RoundedCornerShape(22.dp))).animateContentSize(),
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(role = Role.Button, onClickLabel = if (isPlaying) "Pause" else "Listen", onClick = onListen).padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            SongCover(null, 54.dp, image = song.image)
            Box(Modifier.size(32.dp).clip(CircleShape).then(if (isOn) Modifier.background(Cream) else Modifier.background(Color(0xCC1C1C20))), Alignment.Center) { Icon(if (isPlaying) Icons.Pause else Icons.Play, null, Modifier.size(16.dp), if (isOn) OnCream else Color.White) }
        }
        SongNames(song.title, "${song.artist} • ${clock(song.seconds)}", Modifier.weight(1f), isOn)
        GlassIcon(Icons.Bookmark, if (song.saved) "Remove ${song.title} from saved" else "Save ${song.title}", size = 20.dp, tint = if (song.saved) Viola.cream else Color(0xA6FFFFFF), onClick = onKeep)
        if (isOn) GlassButton("Use", Modifier.semantics { contentDescription = "Use ${song.title}" }, onClick = onPick)
        else Box(Modifier.height(38.dp).pane(CircleShape).clickable(role = Role.Button, onClick = onPick).semantics { contentDescription = "Use ${song.title}" }.padding(horizontal = 16.dp), Alignment.Center) { Text("Use", style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1) }
    }
    if (isOn) Row(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(clock(at.toDouble()), style = MaterialTheme.typography.labelMedium, color = Viola.cream)
        Box(Modifier.weight(1f)) { Level(at, 0f..song.seconds.toFloat().coerceAtLeast(1f), "Place in the song", Modifier.fillMaxWidth(), onChange = onSeek) }
        Text(clock(song.seconds), style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
    }
}
