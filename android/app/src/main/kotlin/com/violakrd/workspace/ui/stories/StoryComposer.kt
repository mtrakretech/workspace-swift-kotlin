package com.violakrd.workspace.ui.stories

import androidx.compose.ui.semantics.contentDescription
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.rememberKeeper
import com.violakrd.workspace.ui.parts.success
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

internal enum class StoryTool(val title: String, val icon: ImageVector?) {
    Text("Text", null), Stickers("Stickers", Icons.Smile), Audio("Audio", Icons.Music), Sound("Sound", Icons.Speaker), Effects("Effects", null), Draw("Draw", Icons.Pencil), Save("Save", Icons.Download)
}

/** The camera, and what comes after it: words, stickers, music, colours and drawing on a photo, a film or a coloured ground. */
@Composable
internal fun StoryComposer(person: SignedIn, making: StoryMaking) {
    val model = person.stories
    val feed = model.feed
    if (feed == null || !feed.can.post) { LaunchedEffect(Unit) { model.drop() }; return }
    val can = feed.can
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val moves = rememberMoves()
    val studio = remember { StoryStudio(context, model.folder) }
    val hands = remember(making) { StoryHands(making) }
    val onlyWords = !can.photo && !can.video

    // It grows out of the row and sinks back into it when it is posted.
    val rise = remember(making) { Animatable(if (moves) 0f else 1f) }
    var goesUp by remember(making) { mutableStateOf(false) }
    var isLeaving by remember(making) { mutableStateOf(false) }
    // The first picture takes the longest. The page starts to move when that is done, so no step of the way is lost.
    LaunchedEffect(making) { if (moves) { withFrameNanos {}; withFrameNanos {} }; rise.animateTo(1f, tween(260, easing = CubicBezierEasing(.2f, .8f, .2f, 1f))) }
    fun leave(up: Boolean = false, then: () -> Unit) {
        if (isLeaving) return
        isLeaving = true; goesUp = up
        scope.launch { if (moves) rise.animateTo(0f, tween(220, easing = CubicBezierEasing(.4f, 0f, .6f, 1f))); then() }
    }

    var isTyping by remember(making) { mutableStateOf(onlyWords && making.isEmpty) }
    var isDrawing by remember(making) { mutableStateOf(false) }
    var isLooking by remember(making) { mutableStateOf(false) }
    var isTuning by remember(making) { mutableStateOf(false) }
    var isSilent by remember(making) { mutableStateOf(false) }
    var hasTools by remember(making) { mutableStateOf(false) }
    var tray by remember(making) { mutableStateOf(false) }
    var several by remember(making) { mutableStateOf<List<Uri>?>(null) }
    var isReading by remember(making) { mutableStateOf(false) }
    var isSaving by remember(making) { mutableStateOf(false) }
    var isSending by remember(making) { mutableStateOf(false) }
    var isTinting by remember(making) { mutableStateOf(false) }
    var note by remember(making) { mutableStateOf("") }
    /** How much of a film is written again, in percent. */
    var made by remember(making) { mutableStateOf<Int?>(null) }
    var people by remember { mutableStateOf<List<StoryMember>?>(null) }

    fun reads(work: suspend () -> Unit) {
        if (isReading) return
        making.error = ""; isReading = true
        scope.launch { try { work() } catch (problem: IOException) { making.error = problem.message.orEmpty() } finally { isReading = false } }
    }
    fun choose(files: List<Uri>) {
        if (files.isEmpty()) return
        model.chose(files, studio::isFilm)
        if (files.size == 1) reads { studio.take(files[0], can, making) } else { making.error = ""; several = files.take(MOST) }
    }
    val pick = rememberLauncherForActivityResult(PickMultipleVisualMedia(MOST)) { choose(it) }
    var sending by remember(making) { mutableStateOf<Job?>(null) }
    // Going back while the story is made ready ends that first: nothing is sent that was left.
    fun back() { sending?.cancel(); sending = null; isSending = false; if (isLeaving) return; if (making.kind != null && !onlyWords) { making.clear(); isTyping = false; isLooking = false; note = "" } else leave { model.drop() } }
    BackHandler {
        when {
            hasTools -> hasTools = false
            tray -> tray = false
            isTuning -> { isSilent = false; isTuning = false }
            isDrawing -> isDrawing = false
            isTyping -> isTyping = false
            several != null -> if (!isReading) several = null
            else -> back()
        }
    }
    LaunchedEffect(making) {
        if (onlyWords && making.kind == null) making.kind = StoryKind.Text
        val given = making.given; making.given = emptyList()
        if (given.isNotEmpty()) choose(given)
        // It was posted and came back: only the file was kept.
        val file = making.file
        if (making.photo == null && file != null && making.kind == StoryKind.Photo) reads { making.photo = studio.look(studio.reopen(file), making.look) }
    }
    val hasKind = making.kind != null
    LaunchedEffect(hasKind) {
        if (!hasKind) return@LaunchedEffect
        if (people == null) people = model.people()
        val shelf = model.shelf.lowercase()
        if (!model.isFresh(shelf)) model.songs(shelf)
    }
    LaunchedEffect(note) { if (note.isNotEmpty()) { delay(4_000); note = "" } }

    // The film, and the song beside it
    val film = remember(making) { StoryPlayer(context, person.graph.downloads.streams) }
    val song = remember(making) { StoryPlayer(context, person.graph.downloads.streams) }
    DisposableEffect(making) { onDispose { film.release(); song.release() } }
    var isAway by remember { mutableStateOf(false) }
    LifecycleResumeEffect(making) { isAway = false; onPauseOrDispose { isAway = true } }
    val isFilm = making.kind == StoryKind.Video
    val length = if (isFilm) minOf(can.videoSeconds.toDouble(), making.seconds ?: can.videoSeconds.toDouble()) else TUNE_MOST
    TuneAlong(making, film, song, isFilm, length, isSilent, isAway || isLeaving, person)

    fun tint(next: Int) {
        val file = making.file ?: return
        making.look = next; isTinting = true
        scope.launch {
            try { val made = studio.look(studio.reopen(file), next); if (making.look == next) making.photo = made }
            catch (problem: IOException) { making.error = problem.message.orEmpty() } finally { if (making.look == next) isTinting = false }
        }
    }
    val exporter = remember { StoryExporter() }
    StoryExportHost(exporter)
    val keep = rememberKeeper(person)
    /** The film with [top] and one's own stickers in it, for sending or keeping. */
    suspend fun burn(film: File, top: android.graphics.Bitmap?, hasSound: Boolean): File {
        made = 0
        return burnFilm(context, film, studio.room("mp4"), making.ratio, making.view.crop(making.ratio, hands.ratio), filmSheet(making.pictures, top, hands.ratio), hasSound) { made = it }
    }
    fun save() {
        if (isSaving || isSending) return
        isSaving = true; making.error = ""; note = ""
        keep {
            try {
                val file = making.file
                val top = if (!making.hasLayers) null else exporter.draw { StoryLayers(making.caption, making.packed, making.extras) }
                val saved = if (isFilm) file?.let { film ->
                    if (top == null && making.pictures.isEmpty() && making.view.zoom <= 1f && !making.isMuted) return@let person.graph.downloads.keep("story.mp4", film)
                    val made = if (top == null && making.pictures.isEmpty() && making.view.zoom <= 1f) silentFilm(context, film, studio.room("mp4")) else burn(film, top, !making.isMuted)
                    try { person.graph.downloads.keep("story.mp4", made) } finally { made.delete() }
                } else {
                    val photo = if (making.kind == StoryKind.Photo) studio.seen(making, hands.ratio) else null
                    val ground = StoryWords.backs[making.words.back].split(',')
                    // One's own stickers lie on the photo itself, under everything else.
                    val under = if (making.pictures.isEmpty()) photo else burned(photo, ground, making.pictures, hands.ratio)
                    person.graph.downloads.keep("story.jpg", whole(under, ground, top).written(android.graphics.Bitmap.CompressFormat.JPEG, 93))
                }
                if (saved == null) making.error = "This story could not be saved."
                else note = if (isFilm && making.tune != null) "Saved without the song. After posting you can save it with the song." else "Saved"
            } catch (stopped: CancellationException) { throw stopped } catch (problem: Exception) { making.error = told(problem) } catch (_: OutOfMemoryError) { making.error = NO_ROOM } finally { isSaving = false; made = null }
        }
    }
    val ownIsAllowed = can.photo || isFilm
    val isNobody = NewStory.audience(can).isNobody || can.hours.isEmpty()
    fun share() {
        if (isNobody) { making.error = NO_AUDIENCE; return }
        if (isSending || isSaving) return
        view.tick(); isSending = true; making.error = ""; note = ""
        sending = scope.launch {
            try {
                val own = making.pictures
                val file = when (making.kind) {
                    StoryKind.Photo -> if (own.isNotEmpty()) studio.write(burned(studio.seen(making, hands.ratio), emptyList(), own, hands.ratio)) else if (making.look == 0 && making.view.zoom <= 1f) making.file else studio.write(studio.seen(making, hands.ratio))
                    // With a song the server turns the film's own sound down to nothing. Alone, the sound is not even sent.
                    StoryKind.Video -> if (own.isEmpty()) making.file?.let { if (making.isMuted && making.tune == null) silentFilm(context, it, studio.room("mp4")) else it } else making.file?.let { burn(it, null, !making.isMuted || making.tune != null) }?.also { if (it.length() > can.videoMegabytes * 1024L * 1024) { it.delete(); throw IOException("With your stickers this video is larger than ${can.videoMegabytes} MB. Please use a shorter one.") } }
                    else -> if (own.isEmpty()) null else studio.write(burned(null, StoryWords.backs[making.words.back].split(','), own, hands.ratio))
                }
                making.sends(file)
                // A film that was made again is already cut to the screen.
                making.ready = making.story(can, if (isFilm && own.isEmpty()) making.view.crop(making.ratio, hands.ratio) else null)
                leave(up = true) { making.photo = null; model.post(listOf(making)) }
            } catch (stopped: CancellationException) { throw stopped } catch (problem: Exception) { making.error = told(problem); isSending = false } catch (_: OutOfMemoryError) { making.error = NO_ROOM; isSending = false } finally { made = null }
        }
    }
    fun shareAll(files: List<Uri>) = reads {
        if (isNobody) throw IOException(NO_AUDIENCE)
        val all = mutableListOf<StoryMaking>()
        try {
            for (file in files) all += StoryMaking().also { studio.take(file, can, it); it.photo = null; it.toSend = it.file; it.ready = it.story(can, null) }
        } catch (problem: IOException) { all.forEach { it.forget() }; throw problem }
        view.success()
        leave(up = true) { model.post(all) }
    }
    fun use(tool: StoryTool) {
        val wasOpen = hasTools
        note = ""; hasTools = false
        if (tool == StoryTool.Effects) { isLooking = wasOpen || !isLooking; return }
        if (tool == StoryTool.Save) { save(); return }
        if (tool == StoryTool.Sound) { making.mute(!making.isMuted); return }
        isLooking = false
        when (tool) { StoryTool.Text -> isTyping = true; StoryTool.Stickers -> tray = true; StoryTool.Audio -> isTuning = true; else -> isDrawing = true }
    }
    fun tap(key: Int?) {
        val one = making.stickers.firstOrNull { it.key == key }
        when {
            one != null -> if (one.look.type == "badge") { view.tick(); one.sticker = one.sticker.copy(move = (listOf<String?>(null) + StoryLimits.moves).let { it[(it.indexOf(one.look.move) + 1) % it.size] }) }
            isLooking -> isLooking = false
            else -> isTyping = true
        }
    }

    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = rise.value.coerceIn(0f, 1f)) }.graphicsLayer {
        val now = rise.value
        val size = if (goesUp) .2f + .8f * now else .8f + .2f * now
        scaleX = size; scaleY = size; alpha = (now * 1.6f).coerceAtMost(1f); if (goesUp) translationY = -this.size.height * .34f * (1 - now)
        if (now < 1f) { clip = true; shape = RoundedCornerShape((44 * (1 - now)).dp) }
    }) {
        if (making.kind == null) {
            StoryCamera(
                feed, studio, isReading, person.graph.settings.filmsBack, model.lastChosen, { person.graph.settings.filmsBack = it },
                onPhoto = { file -> reads { val photo = studio.photo(Uri.fromFile(file)); file.delete(); making.file = studio.write(photo); making.photo = photo; making.ratio = photo.width / photo.height.toFloat(); making.kind = StoryKind.Photo } },
                onFilm = { file -> reads { try { studio.film(file, can, making) } catch (problem: IOException) { file.delete(); throw problem } } },
                onError = { making.error = it }, onGallery = { making.error = ""; pick.launch(PickVisualMediaRequest(if (!can.video) PickVisualMedia.ImageOnly else if (!can.photo) PickVisualMedia.VideoOnly else PickVisualMedia.ImageAndVideo)) },
                onClose = ::back,
            )
            if (making.error.isNotEmpty() && several == null) Notice(making.error, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp, start = 24.dp, end = 24.dp), isProblem = true)
            SeveralFiles(several, isReading, making.error, can.photo && several.orEmpty().let { files -> files.size < 7 && files.none(studio::isFilm) }, { files -> reads { studio.collage(files, making); several = null } }, ::shareAll) { if (!isReading) { several = null; making.error = "" } }
        } else {
            EditorPicture(making, hands, film, isTyping, isDrawing, ::tap)
            val isBare = !isTyping && !isDrawing
            if (isBare) EditorBars(
                making, hands, isLooking, isBusy = isSending || isTinting || isReading, isSaving, message = made?.let { "Putting everything on your video… $it%" } ?: making.error.ifEmpty { note }, isProblem = making.error.isNotEmpty(),
                onBack = ::back, onShare = ::share, onTool = ::use, onMore = { hasTools = true }, onBackground = { making.words = making.words.copy(back = it) }, onLook = ::tint,
            )
            if (isTyping) WordsEditor(making, hands, people.orEmpty()) { if (making.caption.isBlank()) making.caption = ""; isTyping = false }
            if (isDrawing) DrawingPad(making.lines, { making.lines = it }) { isDrawing = false }
            ToolTray(hasTools, making, isLooking, isSaving, ::use) { hasTools = false }
            CompositionLocalProvider(LocalStoryMoves provides true) {
                SoundSheet(isTuning, making, length, isSilent, { isSilent = it }, person, onRestart = { if (isFilm) film.seek(0) }) { isTuning = false }
                StickerTray(tray, if (ownIsAllowed) person.graph.ownStickers else null, making.stickers.size >= StoryLimits.STICKERS, onOwn = { making.add(StoryExtras.Sticker(StoryLimits.OWN, "Your sticker", x = 50f, y = 38f, size = StoryLimits.firstSize(StoryLimits.OWN)), it); tray = false }, onAdd = { making.add(it); tray = false }) { tray = false }
            }
        }
    }
}

private const val MOST = 10
private const val NO_ROOM = "Your phone has no room for this picture now. Close other apps and try again."
/** Our own words as they are; anything else that went wrong in the phone in one sentence. */
private fun told(problem: Exception): String = (problem as? IOException)?.message ?: "This did not work on your phone. Please try again."
private const val NO_AUDIENCE = "No default audience is set in Stories settings."

/** The chosen part of the song: beside the film, or over and over with a photo or words. */
@Composable
private fun TuneAlong(making: StoryMaking, film: StoryPlayer, song: StoryPlayer, isFilm: Boolean, length: Double, isSilent: Boolean, isAway: Boolean, person: SignedIn) {
    val file = making.file
    LaunchedEffect(isFilm, file) { film.show(file?.takeIf { isFilm }?.let { Uri.fromFile(it).toString() }, loops = true) }
    LaunchedEffect(isAway, isFilm, film.player) { film.play(isFilm && !isAway) }
    val tune = making.tune
    val original = if (isSilent || making.isMuted) 0f else (tune?.original ?: 100) / 100f
    LaunchedEffect(original, film.player) { film.volume(original) }
    val from = tune?.start ?: 0.0; val lasts = tune?.lasts(length) ?: 0.0
    LaunchedEffect(tune?.song?.id, from, lasts, isSilent, isFilm) {
        if (tune == null || isSilent) song.show(null)
        else song.show(person.songAddress(tune.song.id), loops = !isFilm, from = (from * 1000).toLong(), until = ((from + lasts) * 1000).toLong())
    }
    LaunchedEffect(song.player, tune?.volume) { song.volume((tune?.volume ?: 100) / 100f) }
    LaunchedEffect(song.player, isAway, tune?.song?.id, isSilent) { song.play(tune != null && !isSilent && !isAway) }
    if (isFilm && tune != null && !isSilent && !isAway) LaunchedEffect(tune.song.id, from, lasts) {
        // The song starts again with the film.
        var last = 0L
        while (true) { val now = film.position; if (now < last - 200) { song.seek(now.coerceAtMost((lasts * 1000).toLong())); song.play(true) }; last = now; delay(100) }
    }
}

@Composable
internal fun BoxScope.EditorPicture(making: StoryMaking, hands: StoryHands, film: StoryPlayer?, isTyping: Boolean, isDrawing: Boolean, onTap: (Int?) -> Unit) {
    val view = LocalView.current
    val tap by rememberUpdatedState(onTap)
    Box(
        Modifier.matchParentSize().background(if (making.kind == StoryKind.Text) storyGround(StoryWords.backs[making.words.back].split(',')) else SolidColor(Color.Black)).onSizeChanged(hands::measured)
            .then(if (isTyping || isDrawing) Modifier else Modifier.pointerInput(hands) { moveThings(hands, { making.kind != StoryKind.Text }, { tap(it) }) { view.tick() } })
            .semantics { contentDescription = "Your story"; if (making.caption.isBlank()) onClick("Write on the story") { tap(null); true } },
    ) {
        val placed = Modifier.fillMaxSize().graphicsLayer { val now = making.view; scaleX = now.zoom; scaleY = now.zoom; translationX = now.x * size.width; translationY = now.y * size.height }
        if (making.kind == StoryKind.Photo) making.photo?.let { Image(remember(it) { it.asImageBitmap() }, "Your photo", placed, contentScale = StoryFit, filterQuality = FilterQuality.Medium) }
        if (making.kind == StoryKind.Video && film != null) {
            if (film.hasFailed) Notice("This phone cannot preview the video. It will be converted after you post it.", Modifier.align(Alignment.Center).padding(horizontal = 40.dp))
            else Film(film, placed)
        }
        StoryField(Modifier.fillMaxSize()) { LiveThings(hands, isTyping) { tap(it.takeIf { key -> key != 0 }) } }
    }
}

@Composable
internal fun BoxScope.EditorBars(
    making: StoryMaking, hands: StoryHands, isLooking: Boolean, isBusy: Boolean, isSaving: Boolean, message: String, isProblem: Boolean,
    onBack: () -> Unit, onShare: () -> Unit, onTool: (StoryTool) -> Unit, onMore: () -> Unit, onBackground: (Int) -> Unit, onLook: (Int) -> Unit,
) {
    if (hands.held != null) { Bin(hands.isOnBin, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 60.dp)); return }
    val isText = making.kind == StoryKind.Text
    Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(14.dp, 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            GlassIcon(Icons.Close, "Back", Modifier.storyGlass(), size = 18.dp, onClick = onBack)
            GlassButton("Share", isOn = !isBusy && if (isText) !making.isEmpty else making.file != null, onClick = onShare)
        }
        if (message.isNotEmpty()) Notice(message, isProblem = isProblem)
    }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        if (!isLooking && making.isEmpty) Text("Tap to type", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium.copy(shadow = StoryGlass.shadow), color = Color.White)
        Snug {
        if (isLooking) if (isText) Looks(StoryLook.backNames.zip(StoryWords.backs.map { it.split(',') }), making.words.back, onBackground) else Looks(StoryLook.all.map { it.name to it.swatch }, making.look, onLook)
        }
        Snug { ToolBar(making, isLooking, isSaving, onTool, onMore) }
    }
}

private fun StoryMaking.isUsing(tool: StoryTool, isLooking: Boolean) = tool == StoryTool.Audio && tune != null || tool == StoryTool.Sound && isMuted || tool == StoryTool.Effects && (isLooking || kind == StoryKind.Photo && look > 0)
private fun StoryMaking.has(tool: StoryTool) = when (tool) { StoryTool.Effects -> kind != StoryKind.Video; StoryTool.Sound -> kind == StoryKind.Video; else -> true }
private fun StoryMaking.titleOf(tool: StoryTool) = if (tool == StoryTool.Sound && isMuted) "No sound" else tool.title
private fun StoryMaking.iconOf(tool: StoryTool) = if (tool == StoryTool.Sound && isMuted) Icons.SpeakerOff else tool.icon

@Composable
private fun ToolPicture(tool: StoryTool, icon: ImageVector?, tint: Color) { if (tool == StoryTool.Effects) EffectsPicture() else if (icon != null) Icon(icon, null, Modifier.size(24.dp), tint) else Text("Aa", style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, fontWeight = FontWeight.Medium), color = tint) }

/** Three colours that mix where they meet, as light does. */
@Composable
private fun EffectsPicture() = androidx.compose.foundation.Canvas(Modifier.size(26.dp).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
    val round = size.width * .3f; val far = size.width * .19f
    for ((index, color) in listOf(Color(0xFFFF4D6D), Color(0xFF2FD07A), Color(0xFF4C8DFF)).withIndex()) {
        val turn = (index * 120 - 90) * kotlin.math.PI.toFloat() / 180
        drawCircle(color, round, androidx.compose.ui.geometry.Offset(center.x + far * kotlin.math.cos(turn), center.y + far * .15f + far * kotlin.math.sin(turn)), blendMode = BlendMode.Screen)
    }
}

/** The most used tools, and a button for all of them. */
@Composable
private fun ToolBar(making: StoryMaking, isLooking: Boolean, isSaving: Boolean, onTool: (StoryTool) -> Unit, onMore: () -> Unit) {
    val view = LocalView.current
    val shape = RoundedCornerShape(24.dp)
    Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().storyGlass(shape, StoryGlass.tool).padding(6.dp, 5.dp), verticalAlignment = Alignment.CenterVertically) {
        for (tool in StoryTool.entries.filter { it != StoryTool.Save && making.has(it) }) {
            val isOn = making.isUsing(tool, isLooking)
            Column(
                Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(18.dp)).background(if (isOn) Viola.cream else Color.Transparent).clickable(role = Role.Button) { view.tick(); onTool(tool) }.semantics(mergeDescendants = true) { selected = isOn },
                Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
            ) {
                Box(Modifier.height(26.dp), Alignment.Center) { ToolPicture(tool, making.iconOf(tool), if (isOn) OnCream else Color.White) }
                Text(making.titleOf(tool), style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = if (isOn) OnCream else Color.White, maxLines = 1, softWrap = false)
            }
        }
        Box(Modifier.padding(start = 4.dp).size(1.dp, 34.dp).background(Color(0x40FFFFFF)))
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { view.tick(); onMore() }.semantics { contentDescription = if (isSaving) "Saving. All tools" else "All tools" }, Alignment.Center) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0x26FFFFFF)), Alignment.Center) { Icon(Icons.Expand, null, Modifier.size(20.dp), Color.White) }
        }
    }
}

/** Every tool, as large tiles. */
@Composable
internal fun BoxScope.ToolTray(shown: Boolean, making: StoryMaking, isLooking: Boolean, isSaving: Boolean, onTool: (StoryTool) -> Unit, onClose: () -> Unit) = StorySheet(shown, "All tools", onClose, back = PaneGround) {
    val view = LocalView.current
    val tools = StoryTool.entries.filter { making.has(it) }
    for (row in tools.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (tool in row) {
            val isOn = making.isUsing(tool, isLooking); val waits = tool == StoryTool.Save && isSaving
            Column(Modifier.weight(1f).clickable(enabled = !waits, role = Role.Button) { view.tick(); onTool(tool) }.semantics(mergeDescendants = true) { selected = isOn }, Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) {
                val shape = RoundedCornerShape(18.dp)
                Box(Modifier.fillMaxWidth().height(68.dp).then(if (isOn) Modifier.clip(shape).background(Color(0x33F4E8BE)).border(1.dp, Viola.cream, shape) else Modifier.pane(shape)), Alignment.Center) { ToolPicture(tool, making.iconOf(tool), Color.White) }
                Text(if (waits) "Saving…" else making.titleOf(tool), style = MaterialTheme.typography.labelMedium, color = Color.White)
            }
        }
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** Round samples: colour looks, or the grounds of a story of words. */
@Composable
private fun Looks(options: List<Pair<String, List<String>>>, chosen: Int, onChoose: (Int) -> Unit) {
    val view = LocalView.current
    Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().storyGlass(RoundedCornerShape(24.dp), Color(0xE0161616)).horizontalScroll(rememberScrollState()).padding(6.dp, 8.dp), Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { index, (name, colors) ->
            Column(Modifier.width(58.dp).clickable(role = Role.RadioButton) { if (index != chosen) { view.tick(); onChoose(index) } }.semantics(mergeDescendants = true) { selected = index == chosen }, Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp).border(if (index == chosen) 2.5.dp else 1.dp, if (index == chosen) Viola.cream else Color(0x40FFFFFF), CircleShape).padding(4.dp).clip(CircleShape).background(storyGround(colors)))
                Text(name, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), color = Color.White, maxLines = 1)
            }
        }
    }
}

/** Several files were chosen at once: one picture made of all of them, or a story for each. */
@Composable
internal fun BoxScope.SeveralFiles(files: List<Uri>?, isBusy: Boolean, error: String, joins: Boolean, onCollage: (List<Uri>) -> Unit, onShare: (List<Uri>) -> Unit, onClose: () -> Unit) {
    var last by remember { mutableStateOf(files.orEmpty()) }
    if (files != null) last = files
    StorySheet(files != null, "${last.size} chosen", onClose, back = PaneGround) {
        Tiles(listOfNotNull(Triple("One collage", Icons.Grid) { onCollage(last) }.takeIf { joins }, Triple("Share ${last.size} stories", Icons.Pictures) { onShare(last) }), isOn = !isBusy)
        if (isBusy) Hint("Opening…")
        Problem(error)
    }
}
