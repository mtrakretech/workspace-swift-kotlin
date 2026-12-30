package com.violakrd.workspace.ui.start

import androidx.compose.ui.unit.em
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.violakrd.workspace.core.PersonCard
import com.violakrd.workspace.core.Session
import com.violakrd.workspace.data.AppUpdate
import com.violakrd.workspace.session.SessionHolder
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.violakrd.workspace.ui.brand.ViolaMark
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.ViolaFace
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun StartScreen(model: SignInModel, notice: String?, faces: ImageBitmap?) {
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
            if (step == StartStep.Welcome) Intro(returning = false, faces, onContinue = { model.go(StartStep.SignUp) }, onSignIn = { model.go(StartStep.SignIn) })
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
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                ViolaMark(Modifier.size(58.dp, 47.dp), Viola.cream)
                Text("VIOLA WORKSPACE", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.em), color = Viola.cream)
            }
            val (title, words) = when (step) {
                StartStep.SignUp -> "Create your account" to "An administrator says yes before you can come in."
                StartStep.SignUpCode -> "Check your email" to "We sent four digits to ${model.email.trim()}."
                StartStep.Forgot -> "Forgot your password?" to "We send four digits to your email."
                StartStep.ForgotCode -> "Choose a new password" to "Enter the four digits from the email first."
                else -> "Sign in to Viola" to "Sign in to continue to your workspace."
            }
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center)
                Text(words, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, textAlign = TextAlign.Center)
            }
            Message(model.problem, isProblem = true)
            Message(model.notice ?: notice.takeIf { step == StartStep.SignIn && model.problem == null }, isProblem = false)

            when (step) {
                StartStep.SignIn -> {
                    Field("Email", model.email, { model.email = it }, hint = "you@example.com", keyboard = KeyboardType.Email, fills = ContentType.Username)
                    Field("Password", model.password, { model.password = it }, secret = true, next = ImeAction.Go, fills = ContentType.Password, onDone = act(model::signIn))
                    TextButton(onClick = { model.go(StartStep.Forgot) }, Modifier.align(Alignment.End)) { Text("Forgot password?", color = Viola.quiet) }
                    MainButton("Sign in", Modifier.fillMaxWidth(), busy = model.busy, onClick = act(model::signIn))
                    QuietButton("Create an account", Modifier.fillMaxWidth()) { model.go(StartStep.SignUp) }
                }
                StartStep.SignUp -> {
                    PhotoPicker(model)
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
private fun PhotoPicker(model: SignInModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { address -> if (address != null) scope.launch { model.choose(context, address) } }
    val photo = model.photo
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.fillMaxWidth().height(104.dp).clip(shape).background(Color(0xFF101010)).border(1.dp, Color(0xFF242424), shape)
            .clickable(onClickLabel = "Choose a photo", role = Role.Button) { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            .semantics { contentDescription = "Profile photo" },
        Alignment.Center,
    ) {
        Box(Modifier.size(74.dp).clip(CircleShape).background(Color(0xFF252727)).border(1.dp, Viola.cream.copy(alpha = if (photo == null) 0.27f else 1f), CircleShape), Alignment.Center) {
            if (photo != null) Image(remember(photo) { photo.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Camera, null, Modifier.size(24.dp), Color(0xFFC9C6BD))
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

/** A new version is out: a card over whatever is open, which stays until it is installed. The file comes from our own site; the phone installs it over this one. */
@Composable
fun UpdatePopup(update: AppUpdate, file: String) {
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(update, file) {
        if (update.isAllowedNow()) scope.launch { update.start(file) }
        onPauseOrDispose {}
    }
    Dialog({}, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) { UpdateContent(update.step) { scope.launch { update.start(file) } } }
}

@Composable
fun UpdateContent(step: AppUpdate.Step, onStart: () -> Unit) {
    val percent = (step as? AppUpdate.Step.Loading)?.percent
    val shape = RoundedCornerShape(30.dp)
    Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().clip(shape).background(Viola.raised).border(1.dp, Viola.line, shape).verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(ViolaFace, null, Modifier.size(60.dp), Viola.cream)
        Spacer(Modifier.height(18.dp))
        Text("Update Viola", style = MaterialTheme.typography.headlineMedium, color = Viola.cream)
        Text("New version of the app is ready.", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyLarge, color = Viola.quiet, textAlign = TextAlign.Center)
        Words("ڤیۆلا نوێ بکەرەوە", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge, color = Viola.cream, align = TextAlign.Center)
        Words("وەشانێکی نوێی ئەپەکە ئامادەیە.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge, color = Viola.quiet, align = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        if (percent != null) LinearProgressIndicator({ percent / 100f }, Modifier.widthIn(max = 380.dp).fillMaxWidth().padding(bottom = 14.dp), Viola.cream, Viola.line)
        MainButton(
            if (percent != null) "Downloading $percent%" else if (step == AppUpdate.Step.Failed) "Try again" else "Update Now",
            Modifier.widthIn(max = 380.dp).fillMaxWidth(), enabled = percent == null, icon = Icons.Download, onClick = onStart,
        )
        val words = when (step) {
            AppUpdate.Step.Allow -> "Allow Viola to install apps in the settings that opened, then come back here."
            AppUpdate.Step.Failed -> "The update could not be loaded. Look at your connection."
            AppUpdate.Step.Installing -> "Your phone asks whether to install it. Say yes."
            else -> null
        }
        if (words != null) Text(words, Modifier.padding(top = 16.dp).widthIn(max = 380.dp), style = MaterialTheme.typography.bodyMedium, color = if (step == AppUpdate.Step.Failed) Viola.late else Viola.quiet, textAlign = TextAlign.Center)
    }
}
