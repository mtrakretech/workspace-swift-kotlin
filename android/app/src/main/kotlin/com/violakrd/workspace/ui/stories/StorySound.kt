package com.violakrd.workspace.ui.stories

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** A photo or words with a song stay 15 seconds, or up to 30 when that is chosen. */
internal const val TUNE_SECONDS = 15.0
internal const val TUNE_MOST = 30.0
private val shelves = listOf("Chill", "Lofi", "Cozy", "Acoustic", "Pop", "Oriental", "Happy", "Dance", "Ambient", "Midnight", "Cinematic", "Hip hop")
private const val SAVED = "Saved"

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
        if (tune != null) TuneEditor(tune, person.stories.wave(tune.song.id), length, isFilm, isSilent, error, onSilent, { onSilent(false); making.tune = null }, { onSilent(false); onClose() }) { next ->
            val isMoved = next.start != tune.start || next.plays != tune.plays
            making.tune = next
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

/** The song's wave with the part that plays in a frame. Only the frame moves; at the side it takes the wave along. */
@Composable
private fun Trimmer(seconds: Double, start: Double, plays: Double, wave: List<Int>?, onChange: (Double) -> Unit) {
    val second = with(LocalDensity.current) { 9.dp.toPx() }
    val edge = with(LocalDensity.current) { 26.dp.toPx() }
    val scroll = rememberScrollState()
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var room by remember { mutableIntStateOf(0) }
    var moving by remember { mutableStateOf<Double?>(null) }
    var pull by remember { mutableIntStateOf(0) }
    val shown = moving ?: start
    val now by rememberUpdatedState(start); val change by rememberUpdatedState(onChange)
    fun limit(value: Double) = Math.round(value.coerceIn(0.0, (seconds - plays).coerceAtLeast(0.0)) * 10) / 10.0
    // What was chosen stands in the middle.
    LaunchedEffect(start, plays, room) { if (moving == null && room > 0) scroll.animateScrollTo(((start + plays / 2) * second - room / 2).toInt().coerceAtLeast(0)) }
    LaunchedEffect(pull) { while (pull != 0) { delay(16); val went = scroll.scrollBy(pull * second * .5f); moving = moving?.let { limit(it + went / second) } } }
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text("Part that plays", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            Text("${clock(shown)} – ${clock(shown + plays)} (${plays.roundToInt()}s)", style = MaterialTheme.typography.bodyMedium)
        }
        Box(Modifier.fillMaxWidth().onSizeChanged { room = it.width }.horizontalScroll(scroll)) {
            Box(Modifier.size((seconds * 9).dp, 64.dp)) {
                Canvas(Modifier.fillMaxWidth().height(46.dp)) {
                    fun bars(color: Color) { for (index in 0 until (seconds * 2).toInt()) { val x = (index + .5f) * second / 2; val half = maxOf(1.5f, (wave?.getOrNull(index) ?: 0) * .17f).dp.toPx(); drawLine(color, Offset(x, center.y - half), Offset(x, center.y + half), 2.dp.toPx(), StrokeCap.Round) } }
                    bars(Color(0x59FFFFFF))
                    clipRect((shown * second).toFloat(), 0f, ((shown + plays) * second).toFloat(), size.height) { bars(Color.White) }
                }
                Box(
                    Modifier.offset { androidx.compose.ui.unit.IntOffset((shown * second).toInt(), 0) }.size((plays * 9).dp, 46.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x24F4E8BE)).border(2.dp, Viola.cream, RoundedCornerShape(10.dp))
                        .pointerInput(plays, seconds) {
                            detectHorizontalDragGestures(
                                onDragStart = { view.tick(); moving = now; scope.launch { scroll.stopScroll() } },
                                onDragEnd = { pull = 0; moving?.let { change(it) }; moving = null }, onDragCancel = { pull = 0; moving = null },
                            ) { finger, by ->
                                finger.consume()
                                val next = limit((moving ?: now) + by / second); moving = next
                                val left = next * second - scroll.value; val right = left + plays * second
                                pull = if (by < 0 && left < edge) -1 else if (by > 0 && right > room - edge) 1 else if (left >= edge && right <= room - edge) 0 else pull
                            }
                        }.semantics {
                            contentDescription = "Part that plays"; stateDescription = "${clock(shown)} to ${clock(shown + plays)}"
                            progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), 0f..(seconds - plays).coerceAtLeast(.1).toFloat())
                            setProgress { change(limit(it.toDouble())); true }
                        },
                ) { for (side in listOf(Alignment.CenterStart, Alignment.CenterEnd)) Box(Modifier.align(side).size(13.dp, 46.dp).background(Viola.cream), Alignment.Center) { Box(Modifier.size(2.dp, 16.dp).background(OnCream)) } }
                for (at in 0..(seconds / 10).toInt()) Text(clock(at * 10.0), Modifier.offset((at * 90).dp, 49.dp), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = Viola.quiet)
            }
        }
    }
}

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
    if (songs.isEmpty()) { Hint(if (shelf == SAVED) "Tap the bookmark on a song to keep it here." else "No songs found. Try another word."); return }
    val pager = rememberPagerState { songs.size }
    LaunchedEffect(current, songs) { val index = songs.indexOfFirst { it.id == current }; if (index >= 0) pager.animateScrollToPage(index) }
    HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 10.dp), pageSpacing = 10.dp) { index ->
        val song = songs[index]
        SongPlayer(song, song.id == current, song.id == current && isPlaying, at, { onListen(song) }, onSeek) { onPick(song) }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        items(songs, key = { it.id }) { song ->
            val isOn = song.id == current
            Row(
                Modifier.fillMaxWidth().heightIn(min = 72.dp).then(if (isOn) Modifier.pane(RoundedCornerShape(16.dp)) else Modifier).clickable(role = Role.Button, onClickLabel = if (isOn && isPlaying) "Pause" else "Listen") { onListen(song) }.padding(8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Box(contentAlignment = Alignment.Center) { SongCover(null, 52.dp, image = song.image); Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0xE61C1C20)), Alignment.Center) { Icon(if (isOn && isPlaying) Icons.Pause else Icons.Play, null, Modifier.size(17.dp), Color.White) } }
                Column(Modifier.weight(1f)) {
                    SongNames(song.title, "${song.artist} • ${clock(song.seconds)}", Modifier, isOn)
                    if (isOn) SongWave(song.id, (at / song.seconds).toFloat())
                }
                GlassIcon(Icons.Bookmark, if (song.saved) "Remove ${song.title} from saved" else "Save ${song.title}", size = 20.dp, tint = if (song.saved) Viola.cream else Color(0xA6FFFFFF)) { onKeep(song) }
                Box(Modifier.size(44.dp).clickable(role = Role.Button) { view.tick(); onPick(song) }.semantics { contentDescription = "Use ${song.title}" }, Alignment.Center) { Box(Modifier.size(32.dp).pane(CircleShape), Alignment.Center) { Icon(Icons.Plus, null, Modifier.size(18.dp), Color.White) } }
            }
        }
    }
}

@Composable
private fun SongPlayer(song: StorySong, isOn: Boolean, isPlaying: Boolean, at: Float, onListen: () -> Unit, onSeek: (Float) -> Unit, onPick: () -> Unit) = Column(Modifier.fillMaxWidth().pane(RoundedCornerShape(26.dp)).padding(14.dp), Arrangement.spacedBy(6.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SongCover(null, 72.dp, image = song.image)
        SongNames(song.title, song.artist, Modifier.weight(1f))
        GlassButton("Use", onClick = onPick)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Toggle(if (isPlaying) Icons.Pause else Icons.Play, "${if (isPlaying) "Pause" else "Listen to"} ${song.title}", onListen)
        if (isOn) Level(at, 0f..song.seconds.toFloat().coerceAtLeast(1f), "Place in the song", Modifier.weight(1f), onChange = onSeek)
        else Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Color(0x26FFFFFF)))
        Text(clock(if (isOn) at.toDouble() else song.seconds), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Toggle(icon: ImageVector, words: String, onClick: () -> Unit) = Box(Modifier.size(44.dp).clip(CircleShape).background(Cream).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = words }, Alignment.Center) { Icon(icon, null, Modifier.size(18.dp), OnCream) }

/** A shape of its own for every song, made from its number. It shows how far the song has played, not how loud it is. */
@Composable
private fun SongWave(id: Int, share: Float) = Canvas(Modifier.fillMaxWidth().padding(top = 3.dp).height(12.dp)) {
    val bars = 56; val step = size.width / bars
    for (at in 0 until bars) {
        val swell = abs(sin(at * (.07 + id % 5 * .02) + id)) * .8 + .2
        val high = ((2 + 22 * swell * (.3 + .7 * abs(sin(id * 1.7 + at * 2.31)))) / 26 * size.height).toFloat()
        val x = (at + .5f) * step
        drawLine(if (at / bars.toFloat() < share) Viola.cream else Color(0x40FFFFFF), Offset(x, center.y - high / 2), Offset(x, center.y + high / 2), step / 2)
    }
}
