package com.violakrd.workspace.ui.stories

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.*
import kotlinx.coroutines.*
import kotlin.math.*
import kotlin.random.Random

/** Watches stories: a tap goes on, a hold pauses, sideways turns to the next person, down closes, up opens what belongs to it. */
@Composable
fun StoryViewer(opening: StoryOpening, person: SignedIn, onAdd: () -> Unit, onClose: () -> Unit) {
    val watch = remember(opening) { StoryWatch(opening, person, onClose) }
    val context = LocalContext.current
    val player = remember(opening) { StoryPlayer(context, person.graph.downloads.streams) }
    DisposableEffect(opening) { person.chats.hush(); onDispose { player.release(); watch.left() } }
    val activity = remember(opening) { StoryNews(person) }
    CompositionLocalProvider(LocalStoryFiles provides person.graph.stories) { StoryStage(watch, player, activity, person, onAdd) }
}

/** What the server knows about one's own story: read when it is on, and again when something about stories changed. */
@Stable
internal class StoryNews(private val person: SignedIn) {
    var id by mutableIntStateOf(0)
        private set
    var data: StoryActivity? by mutableStateOf(null)
    var error: String? by mutableStateOf(null)
        private set

    fun of(story: Story) = data.takeIf { id == story.id }

    /** True when a new comment has come since the last look. */
    suspend fun load(story: Int): Boolean {
        if (id != story) { id = story; data = null; error = null }
        val before = data?.replies?.size
        try {
            val fresh = person.workspace.activity(story)
            if (id == story) { data = fresh; error = null }
            return before != null && fresh.replies.size > before
        } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (problem: java.io.IOException) { if (id == story && data == null) error = problem.message }
        return false
    }
}

/** Where the cube stands: 0 is the front, 1 the next person, -1 the one before. */
@Stable
internal class Cube(private val scope: CoroutineScope, private val watch: StoryWatch) {
    var share by mutableFloatStateOf(0f)
        private set
    var beside: StorySpot? by mutableStateOf(null)
        private set
    private var step = 1
    private var running: Job? = null
    private var arriving: StorySpot? = null
    val isMoving get() = running?.isActive == true

    /** Ends a movement at once, so the next one begins from a clean state. */
    fun settle() { if (!isMoving) return; running?.cancel(); end(arriving) }
    /** A finger takes the cube in the middle of its way: it stays where it is. Nothing when it stands still. */
    fun grab(): Float? { if (!isMoving) return null; running?.cancel(); return share }
    /** A tap on a cube that was on its way lets it go on. */
    fun goOn() = glide(arriving, .6f)

    fun drag(value: Float) {
        val way = if (value < 0) -1 else 1
        val target = watch.first(watch.at.person + way)
        if (beside != target) { beside = target; step = way }
        // Without a neighbour the side gives way only a little.
        share = if (target != null) value.coerceIn(-1f, 1f) else value * .22f
        watch.isTurning = true
    }

    fun release(onward: Boolean, speed: Float) = glide(if (onward) beside else null, speed)
    fun play(target: StorySpot, step: Int) { settle(); beside = target; this.step = step; watch.isTurning = true; glide(target, 0f) }

    private fun glide(target: StorySpot?, speed: Float) {
        val from = share; val to = if (target != null) step.toFloat() else 0f
        arriving = target
        val time = (abs(to - from) * 420).coerceIn(140f, 420f) / (1 + min(1.4f, speed))
        running = scope.launch {
            animate(from, to, animationSpec = tween(time.toInt(), easing = { 1 - (1 - it).pow(3) })) { value, _ -> share = value }
            end(target)
        }
    }

    private fun end(target: StorySpot?) {
        arriving = null
        if (target != null) watch.arrive(target)
        share = 0f; beside = null; watch.isTurning = false
    }

    /** One side of it. Both sides share an edge, which stays as high as the screen. */
    fun pose(isFront: Boolean): GraphicsLayerScope.() -> Unit = {
        if (share != 0f) {
            val bend = abs(share) * PI.toFloat() / 2; val way = sign(share); val half = size.width / 2
            val edge = half * (cos(bend) - sin(bend))
            cameraDistance = 1400 * density / 72
            if (isFront) { transformOrigin = TransformOrigin(if (way > 0) 1f else 0f, .5f); rotationY = -90 * share; translationX = way * (edge - half) }
            else { transformOrigin = TransformOrigin(if (way > 0) 0f else 1f, .5f); rotationY = 90 * (way - share); translationX = way * (edge + half) }
        }
    }
    /** The side that turns away gets darker. */
    fun shade(isFront: Boolean): Float = if (share == 0f) 0f else (if (isFront) abs(share) else 1 - abs(share)) * .6f
}

@Composable
internal fun StoryStage(watch: StoryWatch, player: StoryPlayer, news: StoryNews, person: SignedIn, onAdd: () -> Unit) {
    val scope = rememberCoroutineScope()
    val cube = remember(watch) { Cube(scope, watch) }
    val moves = rememberMoves()
    val view = LocalView.current
    val owner = watch.owner; val story = watch.story
    val files = person.graph.stories
    LaunchedEffect(watch) { watch.turn = { spot, step -> if (moves) cube.play(spot, step) else watch.arrive(spot) } }
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    // The page grows a touch past its size and settles, and sinks back the same way.
    val rise = remember { Animatable(if (moves) 0f else 1f) }
    // The circle it grows out of, and at the end the one of whoever is on then.
    var circle by remember { mutableStateOf(StoryCircles.of(watch)) }
    val sunk = remember { mutableFloatStateOf(0f) }
    // The first picture takes the longest. The page starts to grow when that is done, so no step of the way is lost.
    LaunchedEffect(Unit) { if (moves) { withFrameNanos {}; withFrameNanos {} }; rise.animateTo(1f, tween(if (circle != null) 380 else 300, easing = CubicBezierEasing(.2f, .8f, .2f, 1f))) }
    LaunchedEffect(watch.isClosing) {
        if (!watch.isClosing) return@LaunchedEffect
        circle = StoryCircles.of(watch)
        if (moves) rise.animateTo(0f, if (circle != null) tween(320, easing = CubicBezierEasing(.3f, 0f, .1f, 1f)) else tween(210, easing = CubicBezierEasing(.4f, 0f, .7f, .4f)))
        watch.onClose()
    }
    BackHandler { if (watch.page != null) watch.closePage() else if (watch.isTyping) watch.isTyping = false else watch.close() }
    if (owner == null || story == null) { LaunchedEffect(Unit) { watch.onClose() }; return }

    val media = rememberStoryMedia(watch, story, player, files)
    var isAway by remember { mutableStateOf(false) }
    LifecycleResumeEffect(watch) { isAway = false; onPauseOrDispose { isAway = true } }
    val progress = remember(watch) { mutableFloatStateOf(0f) }
    StoryClock(watch, story, media, player, progress, isAway)
    LoadAhead(watch, media.isLoaded, person)
    if (owner.mine && story.canSeeViewers && story.status == StoryStatus.Ready) LaunchedEffect(story.id) {
        if (news.load(story.id)) view.success()
        if (story.unread > 0) { view.success(); watch.change(story.id) { it.copy(unread = 0) } }
        person.storyMarks.collect { if (news.load(story.id)) view.success() }
    }
    var isDeleting by remember { mutableStateOf(false) }
    val keep = rememberKeeper(person)
    val exporter = remember { StoryExporter() }
    StoryExportHost(exporter)

    Box(Modifier.fillMaxSize().drawWithContent { drawRect(Color.Black, alpha = (1 - sunk.floatValue / size.height).coerceIn(.3f, 1f) * (rise.value * if (circle != null) 1f else 1.6f).coerceIn(0f, 1f)); drawContent() }) {
        cube.beside?.let { spot ->
            val other = watch.people.getOrNull(spot.person); val first = watch.storyAt(spot)
            if (other != null && first != null) Side(cube, false) { StorySide(other, first, spot.story, watch, files.address(first.stillPath ?: "", false).takeIf { first.stillPath != null }) }
        }
        // The finger is measured here, on what never moves. Measured on the story itself, each step of the finger moved the
        // ground it was measured on, and a story that was held halfway shook.
        val gestures = rememberUpdatedState(StoryTouch(watch, owner, story, cube, sunk))
        val closer = remember(story.id) { Closer() }
        Box(Modifier.fillMaxSize().pointerInput(watch) { awaitEachGesture { touch(gestures, scope, view) } }) {
            Side(cube, true, Modifier.graphicsLayer { onItsWay(rise.value, sunk.floatValue, circle) }) { StoryCanvas(watch, owner, story, media, player, closer) }
        }
        SideEffect { gestures.value.closer = closer }
        // What floats on it turns with it, but lies above the touch, so its buttons get their own.
        Side(cube, true, Modifier.graphicsLayer {
            onItsWay(rise.value, sunk.floatValue, circle)
            alpha = ((rise.value - .55f) / .45f).coerceIn(0f, 1f) * (1 - sunk.floatValue / 160.dp.toPx()).coerceIn(0f, 1f)
        }, hasShade = false) {
            StoryTop(owner.stories.size, watch.at.story, progress, watch)
            StoryBottom(watch, owner, story, news.of(story))
            Cheers(watch)
        }
        InsightsPage(watch, owner, story, news, onAdd = { watch.close(); onAdd() }, onDelete = { isDeleting = true; watch.isAsking = true }) {
            watch.closePage()
            keep { exporter.save(story, person, watch) }
        }
        SongPage(watch, story, person)
        AnswerPage(watch)
        PlacePage(watch, person)
    }
    if (isDeleting) Question(
        "Delete this story?", { Text(if (watch.isArchive) "Delete this story from your archive? This cannot be undone." else "Delete this story for everyone? This cannot be undone.") }, "Delete", isDanger = true,
        onNo = { isDeleting = false; watch.isAsking = false },
    ) { isDeleting = false; watch.isAsking = false; watch.delete() }
}

/** The small picture of a film, or the photo itself. */
internal val Story.stillPath: String? get() = if (status != StoryStatus.Ready) null else if (kind == StoryKind.Photo) media else poster

/** How a story looks on its way out of [circle] and back into it, and below a finger that pulls it down. Without a circle the page grows a little in its place. */
private fun GraphicsLayerScope.onItsWay(rise: Float, sunk: Float, circle: androidx.compose.ui.geometry.Rect?) {
    val low = 1 - min(.35f, sunk / 1600.dp.toPx())
    val corner = 28.dp.toPx() * (sunk / 40.dp.toPx()).coerceAtMost(1f)
    if (circle != null && size.width > 0) {
        val grown = androidx.compose.ui.util.lerp(circle.width / min(size.width, size.height), low, rise)
        scaleX = grown; scaleY = grown
        translationX = (circle.center.x - size.width / 2) * (1 - rise)
        translationY = (circle.center.y - size.height / 2) * (1 - rise) + sunk * rise
        alpha = (rise / .12f).coerceIn(0f, 1f)
        if (rise < 1f || sunk > 0) { clip = true; shape = CircleToPage(rise.coerceIn(0f, 1f), corner) }
    } else {
        val grown = if (rise < .72f) .72f + (1.012f - .72f) * rise / .72f else 1.012f - .012f * (rise - .72f) / .28f
        scaleX = grown * low; scaleY = grown * low; translationY = sunk
        alpha = (rise / .35f).coerceAtMost(1f)
        if (rise < 1f || sunk > 0) { clip = true; shape = RoundedCornerShape(max(corner, 44.dp.toPx() * (1 - rise))) }
    }
}

@Composable
private fun Side(cube: Cube, isFront: Boolean, modifier: Modifier = Modifier, hasShade: Boolean = true, content: @Composable BoxScope.() -> Unit) = Box(
    Modifier.fillMaxSize().then(modifier).graphicsLayer(cube.pose(isFront)).drawWithContent { drawContent(); val dark = if (hasShade) cube.shade(isFront) else 0f; if (dark > 0) drawRect(Color.Black, alpha = dark) }, content = content,
)

// What is on the screen

/** The file of the story that is on: whether it is here, and where it is read from. */
@Stable
internal class StoryMedia {
    var isLoaded by mutableStateOf(false)
    var isBroken by mutableStateOf(false)
    var again by mutableStateOf(false)
}

@Composable
private fun rememberStoryMedia(watch: StoryWatch, story: Story, player: StoryPlayer, files: com.violakrd.workspace.data.StoryFiles): StoryMedia {
    val media = remember(story.id, story.status) { StoryMedia().apply { isLoaded = story.kind == StoryKind.Text } }
    val isFilm = story.kind == StoryKind.Video
    val path = if (story.status != StoryStatus.Ready) null else if (isFilm) story.media else story.audio
    LaunchedEffect(story.id, story.status, media.again) {
        player.show(path?.let { files.address(it, media.again) })
        if (isFilm) { snapshotFlow { player.isReady }.collect { if (it) media.isLoaded = true } }
    }
    LaunchedEffect(player.hasFailed, story.id) {
        if (!player.hasFailed || path == null) return@LaunchedEffect
        if (!media.again) { delay(500); media.again = true } else if (isFilm) media.isBroken = true
    }
    return media
}

/** One clock for each story: it moves the line, measures how long it was watched and goes on when the time is up. */
@Composable
private fun StoryClock(watch: StoryWatch, story: Story, media: StoryMedia, player: StoryPlayer, progress: MutableFloatState, isAway: Boolean) {
    val isFilm = story.kind == StoryKind.Video
    val away by rememberUpdatedState(isAway)
    val pauses = watch.isPaused || isAway || watch.isClosing
    LaunchedEffect(pauses, story.id, media.isLoaded, player.player) { player.play(!pauses && (isFilm || media.isLoaded)) }
    var hasEnded by remember(story.id) { mutableStateOf(false) }
    LaunchedEffect(story.id, story.status, media.isLoaded) {
        progress.floatValue = 0f
        if (story.status != StoryStatus.Ready || !media.isLoaded) return@LaunchedEffect
        watch.saw(story)
        val total = if (story.audio != null && story.durationMs != null) story.durationMs!!.toFloat() else watch.settings.photoSeconds * 1000f
        var elapsed = 0f; var watched = 0f; var silent = 0f; var reported = false
        fun report() {
            if (reported && (watched < 250 || watch.owner?.mine == true)) return
            watch.report(story, watched.toLong(), hasEnded, reported)
            reported = true; watched = 0f
        }
        try {
            var last = withInfiniteAnimationFrameMillis { it }
            var wasAway = false
            while (true) {
                val now = withInfiniteAnimationFrameMillis { it }
                val delta = (now - last).coerceAtMost(500).toFloat(); last = now
                if (away && !wasAway) report()
                wasAway = away
                val stands = watch.isPaused || away
                // A song that is still on its way does not hold up the picture for long; it joins in when it arrives.
                val waitsForSound = !isFilm && story.audio != null && !player.isRunning && !player.hasFailed && !player.hasEnded && silent < 2_500
                if (waitsForSound && !stands) silent += delta
                if (!stands && (if (isFilm) player.isRunning else !waitsForSound)) { elapsed += delta; watched += delta }
                val share = if (isFilm) (if (player.hasEnded) 1f else player.share) else elapsed / total
                progress.floatValue = share.coerceAtMost(1f)
                // Its end can come under an open page. Then it goes on when the page is closed.
                if (share >= 1f) { hasEnded = true; if (!stands) { watch.move(1); break } }
            }
            awaitCancellation()
        } finally {
            report()
        }
    }
}

/** The next pictures are ready before the story changes, so the old one never leaves an empty screen behind. Then the next films. */
@Composable
private fun LoadAhead(watch: StoryWatch, isLoaded: Boolean, person: SignedIn) {
    val context = LocalContext.current
    val window = LocalWindowInfo.current.containerSize
    LaunchedEffect(watch.at, isLoaded) {
        if (!isLoaded) return@LaunchedEffect
        val files = person.graph.stories
        val coming = (watch.next + watch.neighbours).distinctBy { it.id }
        for (one in coming) one.stillPath?.let { person.graph.pictures.enqueue(storyPicture(context, files.address(it), window)) }
        if (watch.isArchive) return@LaunchedEffect
        // The film on the screen comes first: on a slow connection a second one would make it stop.
        delay(2_500)
        for (one in (coming.take(1) + watch.neighbours).distinctBy { it.id }) (if (one.kind == StoryKind.Video) one.media else one.audio)?.let { files.keep(it) }
    }
}

private fun storyPicture(context: android.content.Context, address: String, size: IntSize) =
    ImageRequest.Builder(context).data(address).size(size.width.coerceAtLeast(1), size.height.coerceAtLeast(1)).scale(Scale.FILL).precision(Precision.INEXACT).crossfade(false).build()

@Composable
private fun BoxScope.StoryCanvas(watch: StoryWatch, owner: StoryPerson, story: Story, media: StoryMedia, player: StoryPlayer, closer: Closer) {
    val context = LocalContext.current
    val window = LocalWindowInfo.current.containerSize
    val files = com.violakrd.workspace.ui.stories.LocalStoryFiles.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val words = "Story by ${owner.name}, ${watch.at.story + 1} of ${owner.stories.size}. ${story.caption.orEmpty()}"
    Box(
        Modifier.matchParentSize().background(if (story.kind == StoryKind.Text) storyGround(story.back) else SolidColor(Color.Black))
            .semantics {
                contentDescription = words
                customActions = listOf(
                    CustomAccessibilityAction("Next story") { watch.move(1); true }, CustomAccessibilityAction("Previous story") { watch.move(-1); true },
                    CustomAccessibilityAction(if (watch.isStopped) "Go on" else "Pause") { watch.isStopped = !watch.isStopped; true }, CustomAccessibilityAction("Close") { watch.close(); true },
                )
            }
            .graphicsLayer { scaleX = closer.zoom; scaleY = closer.zoom; translationX = closer.x; translationY = closer.y },
    ) {
        val address = files?.let { store -> story.stillPath?.let { store.address(it, media.again) } }
        if (story.kind == StoryKind.Video && story.status == StoryStatus.Ready) Film(player)
        if (address != null && !(story.kind == StoryKind.Video && player.isDrawn)) key(story.id) {
            AsyncImage(
                remember(address, window) { storyPicture(context, address, window) }, null, Modifier.fillMaxSize(), contentScale = StoryFit,
                onSuccess = { if (story.kind == StoryKind.Photo) media.isLoaded = true },
                onError = { if (story.kind == StoryKind.Photo) { if (media.again) media.isBroken = true else scope.launch { delay(500); media.again = true } } },
            )
        }
        key(story.id) { StoryField(Modifier.fillMaxSize()) {
            // Someone who watches answers on the story; its owner sees the answers in the insights.
            val answering = if (owner.mine) null else Answering(story, watch::vote) { watch.open(StoryPage.Answer, it) }
            StoryLayers(story.caption, story.words, story.extras, answering) { sticker ->
                view.tick()
                if (sticker.type == "link") StoryLimits.webAddress(sticker.url.orEmpty())?.let { openOutside(context, it) } else watch.open(StoryPage.Place, sticker)
            }
            PlainCaption(story, if (story.extras?.song != null) 134.dp else 90.dp)
        } }
        var isLate by remember(story.id) { mutableStateOf(false) }
        LaunchedEffect(story.id) { delay(1_200); isLate = true }
        val status = when {
            story.status == StoryStatus.Preparing -> "Preparing your video. It appears for others when it is ready."
            story.status == StoryStatus.Failed -> "This video could not be converted. Delete it and try another file."
            media.isBroken -> "This story could not be loaded."
            !media.isLoaded && isLate -> "Loading…"
            else -> null
        }
        if (status != null) Text(
            status, Modifier.align(Alignment.Center).fillMaxWidth(.8f).wrapContentWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF27272A)).padding(18.dp, 12.dp),
            style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = Color.White,
        )
    }
}

internal fun openOutside(context: android.content.Context, address: String) {
    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(address)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Where the files of stories come from. Pictures in tests have none. */
internal val LocalStoryFiles = staticCompositionLocalOf<com.violakrd.workspace.data.StoryFiles?> { null }

// Touch

/** Two fingers bring a part closer; it springs back when they leave. */
internal class Closer {
    var zoom by mutableFloatStateOf(1f); var x by mutableFloatStateOf(0f); var y by mutableFloatStateOf(0f)
    suspend fun back() { val (z, a, b) = Triple(zoom, x, y); animate(1f, 0f, animationSpec = tween(220)) { left, _ -> zoom = 1 + (z - 1) * left; x = a * left; y = b * left } }
}

private class StoryTouch(val watch: StoryWatch, val owner: StoryPerson, val story: Story, val cube: Cube, val sunk: MutableFloatState) { var closer = Closer() }
private enum class TouchWay { Turn, Close, Up }

private suspend fun AwaitPointerEventScope.touch(now: State<StoryTouch>, scope: CoroutineScope, view: android.view.View) {
    val down = awaitFirstDown()
    val watch = now.value.watch
    if (watch.isClosing) return
    if (watch.isTyping || watch.isPicking) { watch.isTyping = false; watch.isPicking = false; do { val event = awaitPointerEvent() } while (event.changes.any { it.pressed }); return }
    val cube = now.value.cube; val sunk = now.value.sunk
    // Taken in the middle of a turn, the cube stays where it is and follows from there.
    val held = cube.grab()
    val began = down.uptimeMillis
    val speed = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
    var way: TouchWay? = if (held != null) TouchWay.Turn else null
    if (held != null) watch.isDragging = true
    var lastAt = down.uptimeMillis
    while (true) {
        // A finger that rests shows the picture without anything on it.
        val event = if (way == null && !watch.isHeld) withTimeoutOrNull(200 - (lastAt - began).coerceIn(0, 199)) { awaitPointerEvent() } else awaitPointerEvent()
        if (event == null) { watch.isHeld = true; continue }
        if (way == null && event.changes.count { it.pressed } > 1) {
            watch.isHeld = true
            val closer = now.value.closer
            zoom(closer)
            watch.isHeld = false
            scope.launch { closer.back() }
            return
        }
        val finger = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
        lastAt = finger.uptimeMillis
        val moved = finger.position - down.position
        if (finger.isConsumed && way == null && finger.pressed) continue
        if (!finger.pressed) {
            watch.isHeld = false
            speed.addPosition(finger.uptimeMillis, finger.position)
            finger.consume()
            if (held != null && moved.getDistance() < 10.dp.toPx() && finger.uptimeMillis - began <= 250) { watch.isDragging = false; cube.goOn(); return }
            finish(now.value, way, moved, (held ?: 0f) - moved.x / size.width, speed.calculateVelocity(), finger.uptimeMillis - began, down.position, view, scope)
            return
        }
        if (way == null) {
            if (moved.getDistance() < 10.dp.toPx()) continue
            watch.isHeld = false
            way = if (abs(moved.x) > abs(moved.y)) TouchWay.Turn else if (moved.y > 0) TouchWay.Close else TouchWay.Up
            if (way != TouchWay.Up) watch.isDragging = true
        }
        finger.consume()
        speed.addPosition(finger.uptimeMillis, finger.position)
        when (way) {
            TouchWay.Turn -> cube.drag(if (held != null) held - moved.x / size.width else -(moved.x - sign(moved.x) * min(abs(moved.x), 10.dp.toPx())) / size.width)
            TouchWay.Close -> sunk.floatValue = max(0f, moved.y)
            TouchWay.Up -> if (moved.y < -60.dp.toPx() && now.value.owner.mine && now.value.story.canSeeViewers) {
                view.tick(); watch.open(StoryPage.Seen)
                do { val rest = awaitPointerEvent(); rest.changes.forEach { it.consume() } } while (rest.changes.any { it.pressed })
                return
            }
        }
    }
}

private suspend fun AwaitPointerEventScope.zoom(closer: Closer) {
    val middle = Offset(size.width / 2f, size.height / 2f)
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.none { it.pressed }) return
        val next = (closer.zoom * event.calculateZoom()).coerceIn(1f, 4f)
        val at = event.calculateCentroid().let { if (it == Offset.Unspecified) middle else it } - middle
        val pan = event.calculatePan(); val by = next / closer.zoom
        val farX = size.width * (next - 1) / 2; val farY = size.height * (next - 1) / 2
        closer.x = ((closer.x - at.x) * by + at.x + pan.x).coerceIn(-farX, farX); closer.y = ((closer.y - at.y) * by + at.y + pan.y).coerceIn(-farY, farY)
        closer.zoom = next
        event.changes.forEach { it.consume() }
    }
}

private fun AwaitPointerEventScope.finish(now: StoryTouch, way: TouchWay?, moved: Offset, turned: Float, speed: Velocity, time: Long, from: Offset, view: android.view.View, scope: CoroutineScope) {
    val watch = now.watch
    // In dp for each millisecond, as the website measures it.
    val across = -speed.x / density / 1000; val along = speed.y / density / 1000
    when (way) {
        TouchWay.Turn -> {
            val step = if (turned > 0) 1 else -1; val share = abs(turned); val pace = across * step
            val onward = share > .5f && pace > -.25f || share > .04f && pace > .3f
            watch.isDragging = false
            if (onward && step > 0 && watch.first(watch.at.person + 1) == null) { now.cube.release(false, 0f); watch.close() }
            else now.cube.release(onward && watch.first(watch.at.person + step) != null, abs(pace))
        }
        TouchWay.Close -> if (moved.y > 110.dp.toPx() || moved.y > 40.dp.toPx() && along > .6f) watch.close() else {
            watch.isDragging = false
            scope.launch { animate(now.sunk.floatValue, 0f, animationSpec = tween(200)) { value, _ -> now.sunk.floatValue = value } }
        }
        TouchWay.Up -> if (moved.y < -50.dp.toPx() && !now.owner.mine && watch.can.reply && now.story.status == StoryStatus.Ready) { view.tick(); watch.isTyping = true }
        // Every tap moves at once. A second tap is never waited for: the heart likes a story.
        null -> if (time <= 250) watch.move(if (from.x < size.width / 3f) -1 else 1)
    }
}

// What floats on it

@Composable
private fun BoxScope.StoryTop(count: Int, at: Int, progress: FloatState, watch: StoryWatch) {
    AnimatedVisibility(!watch.isHeld, Modifier.align(Alignment.TopCenter), fadeIn(tween(120)), fadeOut(tween(120))) { Column(Modifier.statusBarsPadding().padding(20.dp, 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        StoryLines(count, at, { progress.floatValue })
        val words = watch.saving?.let { if (it.kind == StoryKind.Video) "Making your video…" else "Saving…" } ?: watch.notice
        Box(Modifier.fillMaxWidth()) {
            if (words.isNotEmpty()) Text(
                words, Modifier.align(Alignment.Center).padding(horizontal = 52.dp).semantics { liveRegion = LiveRegionMode.Polite }.clip(RoundedCornerShape(20.dp)).background(Color(0xFF27272A)).padding(14.dp, 8.dp), style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = Color.White,
            )
            GlassIcon(Icons.Close, "Close", Modifier.align(Alignment.CenterEnd).storyGlass(), size = 18.dp) { watch.close() }
        }
        LaunchedEffect(watch.notice) { if (watch.notice.isNotEmpty()) { delay(2_800); watch.notice = "" } }
    } }
}

@Composable
private fun BoxScope.StoryBottom(watch: StoryWatch, owner: StoryPerson, story: Story, activity: StoryActivity?) {
    val view = LocalView.current
    AnimatedVisibility(!watch.isHeld, Modifier.align(Alignment.BottomCenter), fadeIn(tween(120)), fadeOut(tween(120))) {
        Column(Modifier.fillMaxWidth().imePadding().then(if (watch.isTyping) Modifier.padding(bottom = 12.dp) else Modifier.navigationBarsPadding().padding(bottom = 20.dp)).padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
            if (!watch.isTyping && !watch.isPicking) {
                if (story.mentionsMe && story.status == StoryStatus.Ready) Row(
                    Modifier.align(Alignment.CenterHorizontally).height(44.dp).clip(CircleShape).background(Color.White).clickable(role = Role.Button) { view.tick(); watch.share() }.padding(horizontal = 18.dp),
                    Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
                ) { Icon(Icons.Plus, null, Modifier.size(18.dp), Color(0xFF111111)); Text("Add to your story", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Color(0xFF111111)) }
                if (owner.mine && activity != null && activity.replies.isNotEmpty()) Comments(activity.replies)
                story.extras?.song?.let { song -> TuneCard(song) { view.tick(); watch.open(StoryPage.Song) } }
            }
            if (watch.isTyping) ReplyBox(watch, owner, story)
            else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.End), Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { WhoCard(owner, story, watch.isArchive) }
                if (owner.mine) Row(Modifier.height(50.dp).storyGlass().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.height(44.dp).clip(CircleShape).clickable(role = Role.Button) { view.tick(); watch.open(StoryPage.Seen) }.padding(horizontal = 9.dp)
                            .semantics(mergeDescendants = true) { contentDescription = "Activity" + if (story.views > 0) ", ${story.views} views" else "" },
                        Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
                    ) { Icon(Icons.Eye, null, Modifier.size(23.dp), Color.White); if (story.views > 0) Text("${story.views}", style = MaterialTheme.typography.labelMedium, color = Color.White) }
                    if (watch.isArchive && watch.can.post) GlassButton("Share again", isOn = !watch.isSharing) { watch.shareAgain() }
                } else if (story.status == StoryStatus.Ready && (watch.can.react && watch.settings.emojis.isNotEmpty() || watch.can.reply)) Row(Modifier.height(50.dp).storyGlass().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (watch.can.react && watch.settings.emojis.isNotEmpty()) HeartButton(watch.settings.emojis, story.emoji, watch) { emoji, from, always -> view.success(); watch.react(emoji, from, always) }
                    if (watch.can.reply) GlassButton("Reply") { watch.isTyping = true }
                }
            }
        }
    }
}

/** The heart. A tap opens the emojis; holding it and sliding to one chooses it when the finger is lifted. */
@Composable
private fun HeartButton(emojis: List<String>, chosen: String?, watch: StoryWatch, onReact: (String, Offset?, Boolean) -> Unit) {
    val view = LocalView.current
    val density = LocalDensity.current
    var over by remember { mutableStateOf<Int?>(null) }
    var heart by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val width = min(48f, (LocalWindowInfo.current.containerDpSize.width.value - 60) / emojis.size).dp
    val react by rememberUpdatedState(onReact)
    fun spot(index: Int): Offset = with(density) { Offset(heart.right + 20.dp.toPx() - width.toPx() * (emojis.size - index - .5f), heart.top - 36.dp.toPx()) }
    /** The emoji above or beside the finger. Back on the heart means none. */
    fun under(at: Offset): Int? = with(density) {
        val left = spot(0).x - width.toPx() / 2; val end = left + width.toPx() * emojis.size
        if (at.y > heart.top && at.y < heart.bottom || at.y > heart.bottom || at.y < heart.top - 144.dp.toPx() || at.x < left - 16.dp.toPx() || at.x > end + 16.dp.toPx()) null
        else ((at.x - left) / width.toPx()).toInt().coerceIn(emojis.indices)
    }
    DisposableEffect(Unit) { onDispose { watch.isPicking = false } }
    Box(Modifier.onGloballyPositioned { val at = it.positionInRoot(); heart = androidx.compose.ui.geometry.Rect(at, androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }) {
        if (watch.isPicking) androidx.compose.ui.window.Popup(
            remember { object : androidx.compose.ui.window.PopupPositionProvider {
                override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                    IntOffset((anchorBounds.right + with(density) { 26.dp.roundToPx() } - popupContentSize.width).coerceIn(0, max(0, windowSize.width - popupContentSize.width)), anchorBounds.top - popupContentSize.height - with(density) { 8.dp.roundToPx() })
            } },
        ) {
            Row(Modifier.padding(top = 60.dp).height(56.dp).background(Color(0xE6161616), CircleShape).border(1.dp, StoryGlass.line, CircleShape).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                emojis.forEachIndexed { index, emoji ->
                    val grown by animateFloatAsState(if (over == index) 1f else 0f, spring(.55f, 600f), label = "over")
                    val born = remember { Animatable(0f) }
                    LaunchedEffect(Unit) { delay(index * 28L); born.animateTo(1f, spring(.55f, 500f)) }
                    Box(
                        Modifier.size(width, 48.dp).padding(horizontal = 2.dp).clip(CircleShape).background(if (chosen == emoji) Color(0x2EFFFFFF) else Color.Transparent)
                            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Button) { react(emoji, spot(index), false); watch.isPicking = false }.semantics { contentDescription = "React $emoji" },
                        Alignment.Center,
                    ) { Text(emoji, Modifier.wrapContentSize(unbounded = true).graphicsLayer { val size = born.value * (1 + .6f * grown); scaleX = size; scaleY = size; translationY = -16.dp.toPx() * grown }, fontSize = with(density) { 27.dp.toSp() }) }
                }
            }
        }
        Box(
            Modifier.size(44.dp).pointerInput(emojis, chosen) {
                awaitEachGesture {
                    val down = awaitFirstDown(); down.consume()
                    val from = heart.topLeft
                    if (emojis.size < 2) { if (waitForUpOrCancellation() != null) react(chosen ?: emojis[0], heart.center, false); return@awaitEachGesture }
                    val wasOpen = watch.isPicking; var slid = false; var last: Int? = null
                    if (!wasOpen) { view.tick(); watch.isPicking = true }
                    while (true) {
                        val finger = awaitPointerEvent().changes.first()
                        finger.consume()
                        if (!finger.pressed) break
                        if (!slid && (finger.position - down.position).getDistance() < 10.dp.toPx()) continue
                        slid = true
                        val next = under(from + finger.position)
                        if (next != last) { last = next; over = next; if (next != null) view.tick() }
                    }
                    over = null
                    if (last != null) { react(emojis[last], spot(last), true); watch.isPicking = false }
                    // A tap leaves the emojis open to choose from; a second tap, or a slide that ended nowhere, puts them away.
                    else if (wasOpen || slid) watch.isPicking = false
                }
            }.semantics {
                role = Role.Button; contentDescription = if (emojis.size < 2) (if (chosen != null) "Remove like" else "Like") else "React"
                onClick { if (emojis.size < 2) react(chosen ?: emojis[0], heart.center, false) else watch.isPicking = !watch.isPicking; true }
            },
            Alignment.Center,
        ) {
            if (chosen != null && !chosen.startsWith("❤")) Text(chosen, fontSize = with(density) { 22.dp.toSp() })
            else Icon(if (chosen != null) FullHeart else Icons.Heart, null, Modifier.size(24.dp), if (chosen != null) Color(0xFFFF3040) else Color.White)
        }
    }
}

private val FullHeart by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("FullHeart", 24.dp, 24.dp, 24f, 24f).addPath(
        androidx.compose.ui.graphics.vector.addPathNodes("M2 9.5a5.5 5.5 0 0 1 9.591-3.676.56.56 0 0 0 .818 0A5.49 5.49 0 0 1 22 9.5c0 2.29-1.5 4-3 5.5l-5.492 5.313a2 2 0 0 1-3 .019L5 15c-1.5-1.5-3-3.2-3-5.5"),
        fill = SolidColor(Color.White),
    ).build()
}

/** The message box right above the keyboard, and the emojis on top of it. */
@Composable
private fun ReplyBox(watch: StoryWatch, owner: StoryPerson, story: Story) {
    var text by remember(story.id) { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    fun send() {
        if (text.isBlank() || isSending) return
        isSending = true
        scope.launch { if (watch.reply(text)) { view.success(); text = ""; watch.isTyping = false }; isSending = false }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (watch.can.react) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            watch.settings.emojis.forEachIndexed { index, emoji ->
                var at by remember { mutableStateOf(Offset.Zero) }
                Box(
                    Modifier.weight(1f, fill = false).size(52.dp, 60.dp).onGloballyPositioned { at = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) }
                        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Button) { view.success(); watch.react(emoji, at, true); watch.isTyping = false }.semantics { contentDescription = "React $emoji" },
                    Alignment.Center,
                ) { Reacting(emoji, index) { Text(emoji, fontSize = with(density) { 36.dp.toSp() }) }; if (story.emoji == emoji) Box(Modifier.align(Alignment.BottomCenter).size(6.dp).background(Color.White, CircleShape)) }
            }
        }
        LineInput(
            text, { text = it }, "Comment on story…", "Comment on the story of ${owner.name}", Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(Color(0xD92B2826)).border(1.dp, Color(0x66FFFFFF), CircleShape).focusRequester(field),
            action = ImeAction.Send, onDone = ::send,
        ) { if (text.isNotBlank()) GlassIcon(Icons.Send, "Send reply", size = 20.dp, isOn = !isSending, onClick = ::send) }
    }
}

/** The newest comments take turns at the bottom left of your own story. */
@Composable
private fun Comments(replies: List<StoryActivity.Reply>) {
    var index by remember { mutableIntStateOf(0) }
    val moves = rememberMoves()
    val view = LocalView.current
    val hearts = remember { mutableStateListOf<Long>() }
    if (replies.size > 1) LaunchedEffect(replies.size) { while (true) { delay(2_200); index++ } }
    val now = replies[index % replies.size]
    val others = replies.filter { it.id != now.id }.distinctBy { it.id }.take(2)
    Box {
        Row(
            Modifier.height(52.dp).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { view.tick(); hearts += System.nanoTime() }.semantics(mergeDescendants = true) { contentDescription = "${now.name}: ${now.body}" },
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Box(Modifier.size(50.dp, 46.dp)) {
                others.getOrNull(0)?.let { Portrait(it.avatar, it.name, 20.dp, Modifier.offset(14.dp)) }
                others.getOrNull(1)?.let { Portrait(it.avatar, it.name, 20.dp, Modifier.offset(0.dp, 18.dp)) }
                Box(Modifier.align(Alignment.BottomEnd)) { Portrait(now.avatar, now.name, 32.dp, ring = Color(0x66000000)) }
            }
            AnimatedContent(now, transitionSpec = { if (moves) (scaleIn(spring(.6f, 500f), .5f, TransformOrigin(0f, 1f)) + fadeIn()) togetherWith fadeOut(tween(90)) else EnterTransition.None togetherWith ExitTransition.None }, label = "comment") {
                Words(it.body.replace('\n', ' '), Modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xA6000000)).padding(13.dp, 8.dp), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = Color.White, maxLines = 1)
            }
        }
        for (key in hearts.toList()) key(key) { Rising("❤️", Offset(70f, 0f), 7, 90f) { hearts -= key } }
    }
}

// Reactions

/** Every emoji has a movement that suits it; others take turns. */
private val reactions = listOf("❤💛💚💙💜🖤🤍😍🥰💕" to 0, "🔥" to 1, "👏🙌🙏" to 2, "😂🤣😆😅" to 3, "😮😲😱🤯" to 4, "😢😭🥺😔" to 5, "👍💪👌✌👎" to 6, "🎉🎊🥳✨⭐💯" to 7)

@Composable
private fun Reacting(emoji: String, index: Int, content: @Composable () -> Unit) {
    val moves = rememberMoves()
    val time = remember { mutableLongStateOf(0) }
    val born = remember { Animatable(if (moves) 0f else 1f) }
    LaunchedEffect(Unit) {
        delay(index * 35L); born.animateTo(1f, spring(.55f, 500f))
        if (moves) { delay(300L + index * 95); val start = withInfiniteAnimationFrameMillis { it }; while (true) withInfiniteAnimationFrameMillis { time.longValue = it - start } }
    }
    val letter = remember(emoji) { String(Character.toChars(emoji.codePointAt(0))) }
    val kind = remember(emoji) { reactions.firstOrNull { letter in it.first }?.second ?: listOf(6, 4, 3, 0)[index % 4] }
    Box(Modifier.graphicsLayer {
        fun wave(length: Int, shift: Float = 0f) = sin((time.longValue % length / length.toFloat() + shift) * 2 * PI.toFloat())
        val on = if (time.longValue == 0L) 0f else 1f
        var big = born.value
        if (kind == 1 || kind == 6) transformOrigin = TransformOrigin(.5f, .92f)
        when (kind) {
            0 -> big *= 1 + .08f * max(0f, wave(1100)) * on
            1 -> { scaleX = big * (1 - .05f * wave(900) * on); scaleY = big * (1 + .1f * wave(900) * on); return@graphicsLayer }
            2 -> { rotationZ = -8 * wave(600) * on; translationY = 3 * wave(600) * on }
            3 -> { rotationZ = 11 * wave(440) * on; translationY = 4 * wave(440, .25f) * on }
            4 -> { rotationZ = 5 * wave(800) * on; translationY = -7 * abs(wave(1600)) * on }
            5 -> { rotationZ = 6 * wave(1600) * on; translationY = 6 * max(0f, wave(1600, .25f)) * on }
            6 -> rotationZ = 7 * wave(1400) * on
            else -> { rotationZ = 13 * wave(1400) * on; translationY = -8 * max(0f, wave(1400, .5f)) * on; big *= 1 + .1f * max(0f, wave(1400)) * on }
        }
        scaleX = big; scaleY = big
    }) { content() }
}

/** One big emoji flies from its button to the middle, bounces and rises, with small ones after it. */
@Composable
private fun BoxScope.Cheers(watch: StoryWatch) {
    val moves = rememberMoves()
    var room by remember { mutableStateOf(IntSize.Zero) }
    Box(Modifier.matchParentSize().onSizeChanged { room = it }) {
        for (cheer in watch.cheers.toList()) key(cheer.key) {
            val time = remember { Animatable(0f) }
            LaunchedEffect(Unit) { time.animateTo(1f, tween(if (moves) 1_400 else 1_000, easing = LinearEasing)); watch.cheers.remove(cheer) }
            val tilt = remember { Random.nextFloat() * 30 - 15 }
            val density = LocalDensity.current
            Text(cheer.emoji, Modifier.align(Alignment.Center).wrapContentSize(unbounded = true).graphicsLayer {
                val now = time.value
                fun part(from: Float, to: Float) = ((now - from) / (to - from)).coerceIn(0f, 1f)
                if (!moves) { alpha = min(part(0f, .15f), 1 - part(.7f, 1f)); return@graphicsLayer }
                val flown = 1 - (1 - part(0f, .22f)).pow(3)
                val away = cheer.from?.let { Offset(it.x - room.width / 2f, it.y - room.height / 2f) } ?: Offset.Zero
                val rises = part(.58f, 1f).pow(2)
                val size = if (now < .22f) .36f + .89f * flown else if (now < .3f) 1.25f - .33f * part(.22f, .3f) else if (now < .36f) .92f + .08f * part(.3f, .36f) else 1 - .3f * rises
                scaleX = size; scaleY = size; rotationZ = tilt * flown
                translationX = away.x * (1 - flown); translationY = away.y * (1 - flown) - min(room.height / 2f, 340.dp.toPx()) * rises
                alpha = 1 - rises
            }, fontSize = with(density) { 100.dp.toSp() })
            if (moves) Box(Modifier.align(Alignment.Center)) { Rising(cheer.emoji, Offset.Zero, 8, 210f, 330) {} }
        }
    }
}

@Composable
private fun Rising(emoji: String, from: Offset, count: Int, wide: Float, wait: Int = 0, onEnd: () -> Unit) {
    if (!rememberMoves()) { LaunchedEffect(Unit) { onEnd() }; return }
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) { time.animateTo(1f, tween(2_100, wait, LinearEasing)); onEnd() }
    val density = LocalDensity.current
    for (index in 0 until count) {
        val side = remember { (Random.nextFloat() - .5f) * wide }; val high = remember { 150 + Random.nextInt(150) }; val size = remember { 18 + Random.nextInt(18) }
        Text(emoji, Modifier.wrapContentSize(unbounded = true).graphicsLayer {
            val now = ((time.value * 2_100 - index * 45) / 1_300).coerceIn(0f, 1f); val out = 1 - (1 - now).pow(2)
            alpha = if (now <= 0f) 0f else if (now < .3f) now / .3f else 1 - (now - .3f) / .7f
            val grown = if (now < .3f) .2f + now * 3 else 1.1f - (now - .3f) * .55f
            scaleX = grown; scaleY = grown; rotationZ = side / 4 * now
            translationX = (from.x + side * out) * density.density; translationY = (from.y - high * out) * density.density
        }, fontSize = with(density) { size.dp.toSp() })
    }
}

/** The neighbour on the other side of the cube: the same picture as the player, without anything that runs. */
@Composable
private fun BoxScope.StorySide(person: StoryPerson, story: Story, at: Int, watch: StoryWatch, still: String?) = CompositionLocalProvider(LocalStoryMoves provides false) {
    val context = LocalContext.current
    val window = LocalWindowInfo.current.containerSize
    Box(Modifier.matchParentSize().background(if (story.kind == StoryKind.Text) storyGround(story.back) else SolidColor(Color.Black))) {
        if (still != null) AsyncImage(remember(still) { storyPicture(context, still, window) }, null, Modifier.fillMaxSize(), contentScale = StoryFit)
        StoryField(Modifier.fillMaxSize()) { StoryLayers(story.caption, story.words, story.extras); PlainCaption(story, if (story.extras?.song != null) 134.dp else 90.dp) }
        Column(Modifier.statusBarsPadding().padding(20.dp, 14.dp), Arrangement.spacedBy(12.dp), Alignment.End) {
            StoryLines(person.stories.size, at, { 0f })
            GlassIcon(Icons.Close, "", Modifier.storyGlass(), size = 18.dp) {}
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(20.dp), Arrangement.spacedBy(8.dp)) {
            story.extras?.song?.let { TuneCard(it, onClick = null) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { WhoCard(person, story, watch.isArchive) }
                if (!person.mine && (watch.can.react || watch.can.reply)) Row(Modifier.height(50.dp).storyGlass().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    // As it looks once it is on, so nothing jumps when the turn ends.
                    if (watch.can.react && watch.settings.emojis.isNotEmpty()) Box(Modifier.size(44.dp), Alignment.Center) {
                        val chosen = story.emoji
                        if (chosen != null && !chosen.startsWith("❤")) Text(chosen, fontSize = with(LocalDensity.current) { 22.dp.toSp() })
                        else Icon(if (chosen != null) FullHeart else Icons.Heart, null, Modifier.size(24.dp), if (chosen != null) Color(0xFFFF3040) else Color.White)
                    }
                    if (watch.can.reply) GlassButton("Reply") {}
                }
            }
        }
    }
}
