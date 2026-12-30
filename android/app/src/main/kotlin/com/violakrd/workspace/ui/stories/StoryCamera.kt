package com.violakrd.workspace.ui.stories

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.StoryFeed
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sign

internal enum class FlashWay { Off, On, Auto }

/** The phone's camera: one picture for looking, one for photos, one for films. */
@Stable
internal class StoryLens(private val context: Context, private val studio: StoryStudio) {
    var surface: SurfaceRequest? by mutableStateOf(null)
        private set
    var isBack by mutableStateOf(false)
        private set
    var isReady by mutableStateOf(false)
        private set
    var isRecording by mutableStateOf(false)
        private set
    var problem by mutableStateOf("")
    var zoom by mutableFloatStateOf(1f)
        private set
    /** The front camera has no light of its own, so the screen is one. */
    var isLit by mutableStateOf(false)
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var recording: Recording? = null
    private var hasPhotos = true

    private val shape = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(ResolutionStrategy(android.util.Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
    private val look = Preview.Builder().setResolutionSelector(shape).build().apply { setSurfaceProvider { surface = it } }
    private val photos = ImageCapture.Builder().setResolutionSelector(shape).setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    private val films = VideoCapture.Builder(Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD))).setTargetVideoEncodingBitRate(5_000_000).build())
        .setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build()

    suspend fun open(owner: LifecycleOwner, back: Boolean, canPhoto: Boolean, canFilm: Boolean) {
        isReady = false; problem = ""
        try {
            val all = provider ?: ProcessCameraProvider.awaitInstance(context).also { provider = it }
            fun side(isBack: Boolean) = if (isBack) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            val wanted = if (all.hasCamera(side(back))) back else !back
            fun bind(photo: Boolean): Camera {
                all.unbindAll()
                val uses = listOfNotNull(look, photos.takeIf { photo }, films.takeIf { canFilm })
                return all.bindToLifecycle(owner, side(wanted), *uses.toTypedArray())
            }
            // Some older phones cannot do all three at once. A running film goes on in the other camera.
            camera = try { bind(canPhoto).also { hasPhotos = canPhoto } } catch (few: IllegalArgumentException) { if (!canFilm) throw few; hasPhotos = false; bind(false) }
            isBack = wanted; zoom = 1f; isReady = true
        } catch (stopped: CancellationException) { throw stopped } catch (_: Exception) { problem = NO_CAMERA }
    }

    fun close() { recording?.stop(); recording = null; light(false); provider?.unbindAll() }

    fun zoomTo(value: Float): Float {
        val now = camera ?: return zoom
        val most = now.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f; val least = now.cameraInfo.zoomState.value?.minZoomRatio ?: 1f
        zoom = value.coerceIn(least, most.coerceAtMost(10f))
        now.cameraControl.setZoomRatio(zoom)
        return zoom
    }

    fun light(on: Boolean) {
        if (!on) isLit = false
        if (isBack) { if (camera?.cameraInfo?.hasFlashUnit() == true) camera?.cameraControl?.enableTorch(on) } else isLit = on
    }

    @Throws(IOException::class)
    suspend fun photo(flash: FlashWay, isDark: Boolean): File {
        if (!hasPhotos) throw IOException("The photo could not be saved. Please try again.")
        val lights = !isBack && (flash == FlashWay.On || flash == FlashWay.Auto && isDark)
        // The camera needs a moment to get used to the light.
        if (lights) { isLit = true; delay(650) }
        photos.flashMode = if (!isBack) ImageCapture.FLASH_MODE_OFF else when (flash) { FlashWay.Off -> ImageCapture.FLASH_MODE_OFF; FlashWay.On -> ImageCapture.FLASH_MODE_ON; FlashWay.Auto -> ImageCapture.FLASH_MODE_AUTO }
        val file = studio.room("jpg")
        val order = ImageCapture.OutputFileOptions.Builder(file).setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = !isBack }).build()
        try {
            suspendCancellableCoroutine { next ->
                photos.takePicture(order, context.mainExecutor, object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(results: ImageCapture.OutputFileResults) { if (next.isActive) next.resume(Unit) }
                    override fun onError(problem: ImageCaptureException) { if (next.isActive) next.resumeWithException(IOException("The photo could not be saved. Please try again.")) }
                })
            }
        } finally { isLit = false }
        return file
    }

    /** [onDone] gets the film, or null when it was too short to be one, or what to tell when it did not work. */
    @SuppressLint("MissingPermission")
    fun record(seconds: Int, hasSound: Boolean, onDone: (File?, String?) -> Unit) {
        if (isRecording || !isReady) return
        val file = studio.room("mp4"); instead = null
        val order = FileOutputOptions.Builder(file).setDurationLimitMillis(seconds * 1000L).build()
        isRecording = true
        @OptIn(ExperimentalPersistentRecording::class)
        recording = try {
            films.output.prepareRecording(context, order).let { if (hasSound) it.withAudioEnabled() else it }.asPersistentRecording().start(context.mainExecutor) { event ->
                if (event !is VideoRecordEvent.Finalize) return@start
                recording = null; isRecording = false; light(false)
                val next = instead; instead = null
                if (next != null) { file.delete(); next(); return@start }
                val isWhole = !event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                val isShort = event.error == VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA || event.recordingStats.recordedDurationNanos < 600_000_000
                if (isWhole && !isShort) onDone(file, null) else { file.delete(); onDone(null, if (isShort) null else NO_FILM) }
            }
        } catch (_: RuntimeException) { isRecording = false; file.delete(); onDone(null, NO_FILM); null }
    }

    private var instead: (() -> Unit)? = null
    /** [instead] throws away what was filmed and comes when the camera is free again: the finger only wanted a photo. */
    fun stop(instead: (() -> Unit)? = null) { val now = recording; if (now == null) instead?.invoke() else { this.instead = instead; now.stop() } }

    companion object { const val NO_CAMERA = "The camera is not available. Allow it in your settings, or choose from your photos."; private const val NO_FILM = "The video could not be saved. Please try again." }
}

/** Tap for a photo, hold for a film, slide to come closer. */
@Composable
internal fun StoryCamera(feed: StoryFeed, studio: StoryStudio, isBusy: Boolean, startsBack: Boolean, lastChosen: Uri?, onSide: (Boolean) -> Unit, onPhoto: (File) -> Unit, onFilm: (File) -> Unit, onError: (String) -> Unit, onGallery: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val can = feed.can
    val lens = remember { StoryLens(context, studio) }
    var flash by remember { mutableStateOf(FlashWay.Off) }
    var note by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var isTaking by remember { mutableStateOf(false) }
    val dark = rememberDarkness()
    fun allowed(what: String) = context.checkSelfPermission(what) == PackageManager.PERMISSION_GRANTED
    fun open(back: Boolean) = scope.launch { lens.open(owner, back, can.photo, can.video); if (lens.isReady) onSide(lens.isBack) }
    var wasAsked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (allowed(Manifest.permission.CAMERA)) open(startsBack) else lens.problem = StoryLens.NO_CAMERA
    }
    val wanted = listOfNotNull(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO.takeIf { can.video })
    LaunchedEffect(Unit) { if (wanted.all(::allowed)) open(startsBack) else ask.launch(wanted.toTypedArray()) }
    DisposableEffect(Unit) { onDispose { lens.close() } }
    LaunchedEffect(label) { if (label.isNotEmpty()) { delay(1_000); label = "" } }
    // The screen gives more light while it is a lamp.
    DisposableEffect(lens.isLit) {
        val window = (context as? Activity)?.window
        fun shine(value: Float) { window?.attributes = window?.attributes?.apply { screenBrightness = value } }
        if (lens.isLit) shine(1f)
        onDispose { shine(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }

    fun zoomTo(value: Float) {
        val before = lens.zoom; val now = lens.zoomTo(value)
        if (!lens.isRecording && floor(before) != floor(now)) view.tick()
        label = "%.1f".format(Locale.ROOT, now).removeSuffix(".0") + "×"
    }
    fun photo() {
        if (!can.photo || !lens.isReady || isTaking || isBusy) return
        view.tick(); isTaking = true
        scope.launch { try { onPhoto(lens.photo(flash, dark())) } catch (problem: IOException) { onError(problem.message.orEmpty()) } finally { isTaking = false } }
    }
    fun film() {
        if (!can.video || !lens.isReady || isBusy) return
        val hasSound = allowed(Manifest.permission.RECORD_AUDIO)
        lens.record(can.videoSeconds, hasSound) { file, problem ->
            note = ""
            // Too short to be a film, so a photo was meant. Nobody presses this button for nothing.
            if (file != null) { view.tick(); onFilm(file) } else if (problem != null) onError(problem) else if (can.photo) photo()
        }
        // The lamp waits until it is clear that this is no photo.
        if (flash == FlashWay.On || flash == FlashWay.Auto && dark()) scope.launch { delay(300); if (lens.isRecording) lens.light(true) }
        if (!hasSound) note = "No sound: allow the microphone in your settings."
    }
    // The microphone would hear the buzz.
    fun flip() {
        if (!lens.isReady || isTaking) return
        if (!lens.isRecording) view.tick()
        val wasLit = lens.isRecording && flash == FlashWay.On
        if (wasLit) lens.light(false)
        scope.launch { lens.open(owner, !lens.isBack, can.photo, can.video); if (lens.isReady) { onSide(lens.isBack); if (wasLit) lens.light(true) } }
    }

    CameraLook(
        lens.isRecording, lens.isLit, flash, lens.problem.ifEmpty { note }, lens.problem.isNotEmpty(), label, isBusy || isTaking || !lens.isReady && !lens.isRecording, can, lastChosen, { lens.zoom },
        onTryAgain = {
            if (allowed(Manifest.permission.CAMERA)) open(lens.isBack)
            // When the phone does not ask any more, only its settings help.
            else if (wasAsked && (context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            else { wasAsked = true; ask.launch(wanted.toTypedArray()) }
        },
        onFlash = { flash = FlashWay.entries[(flash.ordinal + 1) % 3]; note = ""; label = "Flash ${flash.name.lowercase()}" },
        onPhoto = ::photo, onFilm = ::film, onStop = { isShort -> if (isShort) lens.stop(instead = ::photo) else lens.stop() }, onZoom = ::zoomTo, onFlip = ::flip, onGallery = onGallery, onClose = onClose,
    ) {
        val surface = lens.surface
        if (surface != null) CameraXViewfinder(surface, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, isTapToFocusEnabled = true, isPinchToZoomEnabled = false)
        val cover by animateFloatAsState(if (lens.isReady) 0f else 1f, tween(if (lens.isReady) 220 else 90), label = "cover")
        if (cover > 0) Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover }.background(Color(0xFF111111)))
    }
}

/** Whether it is dark around the phone, for the flash that decides by itself. */
@Composable
private fun rememberDarkness(): () -> Boolean {
    val context = LocalContext.current
    val lux = remember { floatArrayOf(1_000f) }
    DisposableEffect(Unit) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val ear = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) { lux[0] = event.values[0] }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensors?.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sensors.registerListener(ear, it, SensorManager.SENSOR_DELAY_NORMAL) }
        onDispose { sensors?.unregisterListener(ear) }
    }
    return { lux[0] < 12 }
}

@Composable
internal fun CameraLook(
    isRecording: Boolean, isLit: Boolean, flash: FlashWay, words: String, isProblem: Boolean, label: String, isBusy: Boolean, can: StoryFeed.Can, lastChosen: Any?, zoom: () -> Float,
    onTryAgain: () -> Unit, onFlash: () -> Unit, onPhoto: () -> Unit, onFilm: () -> Unit, onStop: (Boolean) -> Unit, onZoom: (Float) -> Unit, onFlip: () -> Unit, onGallery: () -> Unit, onClose: () -> Unit, picture: @Composable BoxScope.() -> Unit,
) {
    val records by rememberUpdatedState(isRecording)
    val flip by rememberUpdatedState(onFlip); val near by rememberUpdatedState(onZoom)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier.matchParentSize().pointerInput(Unit) {
                var lastTap = 0L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val from = zoom(); var grown = 1f; var hasMoved = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) { val now = event.changes.first().uptimeMillis; if (hasMoved || now - down.uptimeMillis > 300) lastTap = 0 else if (now - lastTap < 320) { lastTap = 0; flip() } else lastTap = now; break }
                        if (pressed.size > 1) { hasMoved = true; grown *= event.calculateZoom(); near(from * grown); event.changes.forEach { it.consume() } }
                        else {
                            val up = (down.position.y - pressed[0].position.y).toDp().value
                            if (abs(up) > 12) { if (records && !hasMoved || records) near(from * exp(up / 170)); hasMoved = true }
                        }
                    }
                }
            }.semantics { contentDescription = "Camera" }, content = picture,
        )
        Guides()
        if (isLit) Box(Modifier.matchParentSize().then(if (isRecording) Modifier.border(56.dp, Color.White) else Modifier.background(Color.White)))
        if (words.isNotEmpty()) Column(Modifier.align(Alignment.Center).padding(horizontal = 40.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            Notice(words)
            if (isProblem && !isRecording) Text("Try again", Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onTryAgain).padding(18.dp, 12.dp), style = MaterialTheme.typography.labelLarge, color = Viola.cream)
        }
        val ink = if (isLit) Color.Black else Color.White
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(8.dp), Arrangement.SpaceBetween) {
            GlassIcon(Icons.Close, "Close", size = 27.dp, tint = ink, onClick = onClose)
            Box { GlassIcon(if (flash == FlashWay.Off) Icons.FlashOff else Icons.Flash, "Flash ${flash.name.lowercase()}", size = 24.dp, tint = ink, onClick = onFlash); if (flash == FlashWay.Auto) Text("A", Modifier.align(Alignment.BottomEnd).padding(6.dp), style = MaterialTheme.typography.labelSmall, color = ink) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            if (label.isNotEmpty()) Text(label, Modifier.clip(CircleShape).background(Color(0x99000000)).padding(14.dp, 6.dp), style = MaterialTheme.typography.labelLarge)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val shape = RoundedCornerShape(14.dp)
                Box(
                    Modifier.size(48.dp).graphicsLayer { alpha = if (isRecording) .4f else 1f }.clip(shape).background(Color(0x99161616)).border(2.dp, Color.White, shape).clickable(enabled = !isBusy && !isRecording, role = Role.Button, onClick = onGallery).semantics { contentDescription = "Choose from your photos" }, Alignment.Center,
                ) { Icon(Icons.Picture, null, Modifier.size(23.dp), Color.White); if (lastChosen != null) AsyncImage(lastChosen, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Shutter(isRecording, !isProblem && !isBusy, can, zoom, onPhoto, onFilm, onStop, onZoom)
                Box(
                    Modifier.size(48.dp).storyGlass(fill = Color(0x99161616)).clickable(enabled = !isProblem, role = Role.Button, onClick = onFlip).semantics { contentDescription = "Switch camera" }, Alignment.Center,
                ) { Icon(Icons.Refresh, null, Modifier.size(24.dp), Color.White) }
            }
        }
    }
}

@Composable
private fun BoxScope.Guides() = Canvas(Modifier.matchParentSize()) {
    for (part in 1..2) {
        drawLine(Color(0x40FFFFFF), Offset(size.width * part / 3, 0f), Offset(size.width * part / 3, size.height), 1.dp.toPx())
        drawLine(Color(0x40FFFFFF), Offset(0f, size.height * part / 3), Offset(size.width, size.height * part / 3), 1.dp.toPx())
    }
}

@Composable
private fun Shutter(isRecording: Boolean, isOn: Boolean, can: StoryFeed.Can, zoom: () -> Float, onPhoto: () -> Unit, onFilm: () -> Unit, onStop: (Boolean) -> Unit, onZoom: (Float) -> Unit) {
    val view = LocalView.current
    val onlyFilms = can.video && !can.photo
    val records by rememberUpdatedState(isRecording)
    val photo by rememberUpdatedState(onPhoto); val film by rememberUpdatedState(onFilm); val stop by rememberUpdatedState(onStop); val near by rememberUpdatedState(onZoom)
    val time = remember { Animatable(0f) }
    LaunchedEffect(isRecording) { time.snapTo(0f); if (isRecording) time.animateTo(1f, tween(can.videoSeconds * 1000, easing = LinearEasing)) }
    val inside by animateFloatAsState(if (isRecording) .5f else 1f, tween(150), label = "inside")
    // The button answers the finger at once, before it is clear whether it becomes a photo or a film.
    var isDown by remember { mutableStateOf(false) }
    val around by animateFloatAsState(if (isRecording) 1.18f else if (isDown) 1.1f else 1f, spring(.6f, 900f), label = "around")
    Box(
        Modifier.size(78.dp).graphicsLayer { alpha = if (isOn || isRecording) 1f else .5f; scaleX = around; scaleY = around }.pointerInput(isOn || isRecording, onlyFilms) {
            if (!isOn && !records) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                if (onlyFilms || !can.video) { if (waitForUpOrCancellation() != null) if (!onlyFilms) photo() else if (records) stop(false) else film(); return@awaitEachGesture }
                val from = zoom()
                // A usual tap is over by now and is a photo at once. Who lifts the finger a little later still gets the photo that was meant.
                isDown = true
                val up = try { withTimeoutOrNull(200) { waitForUpOrCancellation() ?: down } } finally { isDown = false }
                if (up != null) { photo(); return@awaitEachGesture }
                view.tick(); film()
                var held = 0L
                while (true) {
                    val finger = awaitPointerEvent().changes.first(); finger.consume()
                    held = finger.uptimeMillis - down.uptimeMillis
                    if (!finger.pressed) break
                    val moved = (down.position.y - finger.position.y).toDp().value
                    if (abs(moved) > 14) near(from * exp((moved - sign(moved) * 14) / 170))
                }
                stop(held < 350)
            }
        }.semantics {
            role = Role.Button
            contentDescription = if (isRecording) "Stop recording" else if (onlyFilms) "Start recording" else if (can.video) "Take a photo, hold for video" else "Take a photo"
            onClick { if (records) stop(false) else if (onlyFilms) film() else photo(); true }
            if (can.video && can.photo) onLongClick("Record a video") { film(); true }
        },
        Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color(0x66000000)); drawCircle(if (isRecording) Color(0x66FFFFFF) else Viola.cream, size.width / 2 - 2.dp.toPx(), style = Stroke(4.dp.toPx()))
            if (isRecording) drawArc(Color(0xFFFF3040), -90f, 360 * time.value, false, Offset(2.dp.toPx(), 2.dp.toPx()), Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
        }
        Box(Modifier.graphicsLayer { scaleX = inside; scaleY = inside }.size(62.dp).clip(if (isRecording) RoundedCornerShape(16.dp) else CircleShape).background(if (isRecording || onlyFilms) Color(0xFFFF3040) else Color.White))
    }
}
