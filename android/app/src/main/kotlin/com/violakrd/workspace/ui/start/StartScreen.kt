package com.violakrd.workspace.ui.start

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.violakrd.workspace.R
import com.violakrd.workspace.core.PersonCard
import com.violakrd.workspace.core.Session
import com.violakrd.workspace.session.SessionHolder
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.ViolaFace
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun StartScreen(model: SignInModel, notice: String?) {
    BackHandler(model.step !in setOf(StartStep.Welcome, StartStep.SignIn)) { model.back() }
    Box(Modifier.fillMaxSize()) {
        Glow()
        AnimatedContent(
            model.step,
            Modifier.fillMaxSize(),
            transitionSpec = {
                val way = if (targetState > initialState) 1 else -1
                fadeIn(tween(280)) + slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 12 * way } togetherWith fadeOut(tween(120))
            },
            label = "step",
        ) { step ->
            if (step == StartStep.Welcome) Welcome(onOpen = { model.go(StartStep.SignIn) }, onCreate = { model.go(StartStep.SignUp) })
            else StartForm(step, model, notice)
        }
    }
}

/** A soft cream light that wanders behind the first screens. */
@Composable
private fun Glow() {
    val move = rememberInfiniteTransition(label = "glow")
    val x by move.animateFloat(0.15f, 0.85f, infiniteRepeatable(tween(14_000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "x")
    val y by move.animateFloat(0.05f, 0.3f, infiniteRepeatable(tween(11_000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "y")
    Canvas(Modifier.fillMaxSize()) {
        fun light(color: Color, at: Offset, radius: Float) = drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), at, radius), radius, at)
        light(Color(0x29F4E8BE), Offset(size.width * x, size.height * y), size.width * 0.9f)
        light(Color(0x1FFB4B55), Offset(size.width * (1 - x), size.height * (0.9f - y)), size.width * 0.8f)
    }
}

@Composable
fun Welcome(onOpen: () -> Unit, onCreate: () -> Unit) {
    val float = rememberInfiniteTransition(label = "face")
    val lift by float.animateFloat(-6f, 6f, infiniteRepeatable(tween(2_600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "lift")
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.graphicsLayer { translationY = lift.dp.toPx() }.size(132.dp).clip(RoundedCornerShape(42.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF26282B), Color(0xFF111214)))).border(1.dp, Viola.line, RoundedCornerShape(42.dp)),
            Alignment.Center,
        ) { Icon(ViolaFace, null, Modifier.size(78.dp), Viola.cream) }
        Spacer(Modifier.height(36.dp))
        Text("Your whole workspace,\nin your hand", style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text("Tasks, clients, reports and your team, live.", style = MaterialTheme.typography.bodyLarge, color = Viola.quiet, textAlign = TextAlign.Center)
        Spacer(Modifier.weight(1.3f))
        Column(Modifier.widthIn(max = 440.dp), Arrangement.spacedBy(12.dp)) {
            MainButton("Open workspace", Modifier.fillMaxWidth(), onClick = onOpen)
            QuietButton("Create account", Modifier.fillMaxWidth(), onClick = onCreate)
        }
    }
}

@Composable
fun StartForm(step: StartStep, model: SignInModel, notice: String?) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    fun act(work: suspend () -> Unit): () -> Unit = {
        focus.clearFocus()
        scope.launch { work() }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(24.dp), Arrangement.spacedBy(18.dp)) {
            if (step != StartStep.SignIn) RoundButton(Icons.Back, "Back", size = 44.dp) { model.back() } else Spacer(Modifier.height(44.dp))
            Image(painterResource(R.drawable.wordmark), "Viola", Modifier.height(26.dp), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart)
            val (title, words) = when (step) {
                StartStep.SignUp -> "Create your account" to "An administrator says yes before you can come in."
                StartStep.SignUpCode -> "Check your email" to "We sent four digits to ${model.email.trim()}."
                StartStep.Forgot -> "Forgot your password?" to "We send four digits to your email."
                StartStep.ForgotCode -> "Choose a new password" to "Enter the four digits from the email first."
                else -> "Welcome back" to "Sign in to your workspace."
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.headlineLarge)
                Text(words, style = MaterialTheme.typography.bodyLarge, color = Viola.quiet)
            }
            Message(model.problem, isProblem = true)
            Message(model.notice ?: notice.takeIf { step == StartStep.SignIn && model.problem == null }, isProblem = false)

            when (step) {
                StartStep.SignIn -> {
                    Field("Email", model.email, { model.email = it }, hint = "you@example.com", keyboard = KeyboardType.Email, fills = ContentType.Username)
                    Field("Password", model.password, { model.password = it }, secret = true, next = ImeAction.Go, fills = ContentType.Password, onDone = act(model::signIn))
                    TextButton(onClick = { model.go(StartStep.Forgot) }, Modifier.align(Alignment.End)) { Text("Forgot password?", color = Viola.cream) }
                    MainButton("Sign in", Modifier.fillMaxWidth(), busy = model.busy, onClick = act(model::signIn))
                    TextButton(onClick = { model.go(StartStep.SignUp) }, Modifier.align(Alignment.CenterHorizontally)) { Text("Create an account", color = Viola.quiet) }
                }
                StartStep.SignUp -> {
                    PhotoPicker(model, Modifier.align(Alignment.CenterHorizontally))
                    Field("Name", model.name, { model.name = it }, hint = "First and last name", fills = ContentType.PersonFullName)
                    Field("Email", model.email, { model.email = it }, hint = "you@example.com", keyboard = KeyboardType.Email, fills = ContentType.NewUsername)
                    Field("Password", model.password, { model.password = it }, secret = true, fills = ContentType.NewPassword)
                    Field("Password again", model.repeated, { model.repeated = it }, secret = true, next = ImeAction.Go, fills = ContentType.NewPassword, onDone = act(model::signUp))
                    MainButton("Continue", Modifier.fillMaxWidth(), busy = model.busy, onClick = act(model::signUp))
                }
                StartStep.SignUpCode -> {
                    CodeBoxes(model.code) { model.code = it; if (it.length == 4) act(model::confirmSignUp)() }
                    MainButton("Confirm", Modifier.fillMaxWidth(), busy = model.busy, onClick = act(model::confirmSignUp))
                    TextButton(onClick = act(model::sendCodeAgain), Modifier.align(Alignment.CenterHorizontally)) { Text("Send a new code", color = Viola.cream) }
                }
                StartStep.Forgot -> {
                    Field("Email", model.email, { model.email = it }, hint = "you@example.com", keyboard = KeyboardType.Email, next = ImeAction.Go, fills = ContentType.Username, onDone = act(model::forgot))
                    MainButton("Send the code", Modifier.fillMaxWidth(), busy = model.busy, onClick = act(model::forgot))
                }
                StartStep.ForgotCode -> {
                    CodeBoxes(model.code) { model.code = it }
                    Field("New password", model.password, { model.password = it }, secret = true, fills = ContentType.NewPassword)
                    Field("New password again", model.repeated, { model.repeated = it }, secret = true, next = ImeAction.Go, fills = ContentType.NewPassword, onDone = act(model::reset))
                    MainButton("Change password", Modifier.fillMaxWidth(), busy = model.busy, onClick = act(model::reset))
                }
                StartStep.Welcome -> Unit
            }
        }
    }
}

@Composable
private fun Message(text: String?, isProblem: Boolean) {
    AnimatedVisibility(text != null) {
        // Keeps the words while the box closes.
        val last = remember { mutableStateOf(text.orEmpty()) }
        if (text != null) last.value = text
        val color = if (isProblem) Viola.late else Viola.cream
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.12f)).padding(14.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Icon(if (isProblem) Icons.Warning else Icons.Done, null, Modifier.size(20.dp), color)
            Words(last.value, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PhotoPicker(model: SignInModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { address -> if (address != null) scope.launch { model.choose(context, address) } }
    val photo = model.photo
    Box(
        modifier.size(104.dp).clip(CircleShape).background(Viola.raised).border(1.dp, if (photo == null) Viola.line else Viola.cream, CircleShape)
            .clickable(onClickLabel = "Choose a photo") { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            .semantics { contentDescription = "Profile photo" },
        Alignment.Center,
    ) {
        if (photo != null) Image(remember(photo) { photo.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Camera, null, Modifier.size(26.dp), Viola.cream)
            Text("Add photo", style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
        }
    }
}

/** Four boxes over one field, so pasting and filling in from the email work. */
@Composable
fun CodeBoxes(code: String, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BasicTextField(
        value = code,
        onValueChange = { typed -> onChange(typed.filter { it.isDigit() }.take(4)) },
        modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Four digit code"; contentType = ContentType.SmsOtpCode },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        singleLine = true,
        decorationBox = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(4) { place ->
                    val isNext = place == code.length
                    Box(
                        Modifier.weight(1f).height(72.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF141517))
                            .border(if (isNext) 2.dp else 1.dp, if (isNext) Viola.cream else Viola.line, RoundedCornerShape(20.dp)),
                        Alignment.Center,
                    ) { Text(code.getOrNull(place)?.toString().orEmpty(), style = MaterialTheme.typography.headlineLarge) }
                }
            }
        },
    )
}

/** The account is made. It asks every five seconds and goes on by itself. */
@Composable
fun ApprovalScreen(session: Session, holder: SessionHolder) {
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            holder.checkNow()
        }
    }
    ApprovalContent(session, onSignOut = holder::signOut)
}

@Composable
fun ApprovalContent(session: Session, onSignOut: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Panel(Modifier.widthIn(max = 440.dp), padding = PaddingValues(24.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                Person(session.pendingUser, "You")
                LoadingIndicator(Modifier.padding(horizontal = 14.dp).size(44.dp), color = Viola.cream)
                Person(session.administrator, "Administrator")
            }
            Spacer(Modifier.height(24.dp))
            Text("Waiting for approval", Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                "Your email is confirmed. An administrator will look at your account, and this opens by itself.",
                Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            QuietButton("Sign out", Modifier.fillMaxWidth(), onClick = onSignOut)
        }
    }
}

@Composable
private fun Person(person: PersonCard?, role: String) {
    Column(Modifier.width(100.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Portrait(person?.avatarUrl, person?.name?.ifBlank { null } ?: "Viola", 68.dp, ring = Viola.cream)
        Words(person?.name?.ifBlank { null } ?: "Viola", style = MaterialTheme.typography.titleSmall, maxLines = 1, align = TextAlign.Center)
        Text(role, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
    }
}

/** This build is too old for the server. The file comes from our own site; the phone installs it over this one. */
@Composable
fun UpdateScreen(file: String) {
    val context = LocalContext.current
    val address = LocalFileAddress.current(file)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(ViolaFace, null, Modifier.size(84.dp), Viola.cream)
        Spacer(Modifier.height(28.dp))
        Text("Update Viola", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(10.dp))
        Text("A newer version is ready. This one can no longer be used.", style = MaterialTheme.typography.bodyLarge, color = Viola.quiet, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        MainButton("Download the update", Modifier.widthIn(max = 440.dp).fillMaxWidth(), enabled = address != null, icon = Icons.Download) {
            if (address != null) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, address.toUri())) }
        }
    }
}
