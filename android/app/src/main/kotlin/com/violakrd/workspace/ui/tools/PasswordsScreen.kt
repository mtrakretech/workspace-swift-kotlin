package com.violakrd.workspace.ui.tools

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The team's shared accounts. They exist in memory only, and only while the lock is open. */
@Stable
class PasswordsModel(private val person: SignedIn) {
    var isOpen by mutableStateOf(false)
        private set
    var list by mutableStateOf<Remote<List<SavedLogin>>?>(null)
        private set
    private val away = AwayLock(GRACE)

    fun unlock() {
        away.back(SystemClock.elapsedRealtime())
        list = Remote(person) { person.workspace.logins() }.also { it.refresh() }
        isOpen = true
    }

    fun lock() {
        isOpen = false
        list = null
    }

    /** Somebody who copies a name and a password goes back and forth, so the lock waits a minute. */
    suspend fun left() {
        val time = SystemClock.elapsedRealtime()
        away.left(time)
        delay(GRACE)
        if (away.isSince(time)) lock()
    }

    /** The phone may have put the app to sleep before the minute was over. */
    fun back() { if (away.back(SystemClock.elapsedRealtime())) lock() }

    private companion object { const val GRACE = 60_000L }
}

@Composable
fun PasswordsScreen(person: SignedIn, onBack: () -> Unit) {
    val model = person.passwords
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = person.scope
    // Hidden in the list of open apps and in every screenshot.
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (activity?.isChangingConfigurations != true) model.lock()
        }
    }
    LifecycleStartEffect(model) {
        model.back()
        onStopOrDispose { if (model.isOpen) scope.launch { model.left() } }
    }
    val keyguard = remember { context.getSystemService(KeyguardManager::class.java) }
    var hasLock by remember { mutableStateOf(keyguard.isDeviceSecure) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) model.unlock() }
    fun unlock() {
        hasLock = keyguard.isDeviceSecure
        // The phone's own question: fingerprint, face, pattern or code, whatever the person uses.
        @Suppress("DEPRECATION")
        keyguard.createConfirmDeviceCredentialIntent("Password Manager", "Show that it is you.")?.let { runCatching { ask.launch(it) } }
    }
    var hasAsked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { person.seen(Tool.Passwords.id); if (!model.isOpen && !hasAsked) { hasAsked = true; unlock() } }

    val list = model.list
    if (!model.isOpen || list == null) {
        LockedContent(hasLock, onBack, ::unlock) { runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) } }
        return
    }
    var shown by remember { mutableStateOf<Int?>(null) }
    var edited by remember { mutableStateOf<SavedLogin?>(null) }
    var gone by remember { mutableStateOf<SavedLogin?>(null) }
    val isAdmin = person.access.isAdmin
    val login = list.value?.firstOrNull { it.id == shown }
    if (login == null) PasswordsContent(list.value, list.error, onBack, { shown = it.id }, if (isAdmin) ({ edited = SavedLogin() }) else null) { list.refresh() }
    else {
        BackHandler { shown = null }
        LoginContent(login, { shown = null }, { words, name -> context.copySecret(words); person.tell("$name copied.") }, if (isAdmin) ({ edited = login }) else null, if (isAdmin) ({ gone = login }) else null)
    }
    edited?.let { start -> LoginForm(start, person) { edited = null } }
    gone?.let { one ->
        Question("Delete “${one.name}”?", { Text("This saved account will be permanently deleted. This cannot be undone.") }, yes = "Delete", isDanger = true, onNo = { gone = null }) {
            gone = null
            scope.launch { if (person.attempt { person.workspace.delete(one) }) { shown = null; person.tell("The account is deleted."); model.list?.refresh() } }
        }
    }
}

/** The phone does not show what was copied, and keyboards do not remember it. */
private fun Context.copySecret(words: String) {
    val clip = ClipData.newPlainText("", words)
    clip.description.extras = PersistableBundle().apply { putBoolean(if (android.os.Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

@Composable
fun LockedContent(hasLock: Boolean, onBack: () -> Unit, onUnlock: () -> Unit, onSettings: () -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding(), bottom = room.calculateBottomPadding())) {
        Header("Password Manager", onBack = onBack)
        Column(Modifier.weight(1f).fillMaxWidth().padding(32.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Box(Modifier.size(84.dp).clip(CircleShape).background(Viola.cream.copy(alpha = 0.1f)), Alignment.Center) { Icon(Icons.Lock, null, Modifier.size(34.dp), Viola.cream) }
            Text(if (hasLock) "Locked" else "This phone has no screen lock", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                if (hasLock) "The team's accounts open with your fingerprint, your face or your phone's lock." else "The team's accounts only open on a phone with a code, a pattern or a fingerprint. Set one in the phone's settings first.",
                style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, textAlign = TextAlign.Center,
            )
            if (hasLock) MainButton("Unlock", Modifier.padding(top = 8.dp), icon = Icons.Fingerprint, onClick = onUnlock)
            else {
                MainButton("Open settings", Modifier.padding(top = 8.dp), icon = Icons.Settings, onClick = onSettings)
                QuietButton("I have set a lock", onClick = onUnlock)
            }
        }
    }
}

@Composable
fun PasswordsContent(logins: List<SavedLogin>?, problem: String?, onBack: () -> Unit, onOpen: (SavedLogin) -> Unit, onAdd: (() -> Unit)?, onRetry: () -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Password Manager", onBack = onBack) { if (onAdd != null && logins != null) RoundButton(Icons.Plus, "Add account", size = 44.dp, tint = Viola.cream, onClick = onAdd) }
        if (logins == null) {
            if (problem != null) Quiet(Icons.Offline, "The accounts could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (problem != null) item { OldNews(problem) }
            if (logins.isEmpty()) item { Quiet(Icons.Key, "No saved accounts yet.") }
            else item { SectionTitle("Shared team accounts", Modifier.widthIn(max = 640.dp).fillMaxWidth(), logins.size) }
            items(logins, { it.id ?: 0 }) { login ->
                Panel(Modifier.widthIn(max = 640.dp).fillMaxWidth(), onClick = { onOpen(login) }, padding = PaddingValues(14.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        SiteSign(login)
                        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                            Words(login.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            Words(login.email ?: "No email saved", style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
                            Words("Added by ${login.createdBy ?: "Administrator"}", style = MaterialTheme.typography.labelSmall, color = Viola.faint, maxLines = 1)
                        }
                        Icon(Icons.Right, null, Modifier.size(20.dp), Viola.faint)
                    }
                }
            }
        }
    }
}

/** The website's own small sign, or the first letter. It is not kept on the phone, because it tells which services the team uses. */
@Composable
private fun SiteSign(login: SavedLogin) {
    val context = LocalContext.current
    val address = login.site?.toHttpUrlOrNull()?.resolve("/favicon.ico")?.takeIf { it.isHttps }?.toString()
    var loaded by remember(address) { mutableStateOf(false) }
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Viola.inset), Alignment.Center) {
        if (!loaded) Words(login.name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = Viola.cream)
        if (address != null) AsyncImage(
            remember(address) { ImageRequest.Builder(context).data(address).diskCachePolicy(CachePolicy.DISABLED).build() }, null, Modifier.size(26.dp), contentScale = ContentScale.Fit, onSuccess = { loaded = true },
        )
    }
}

@Composable
fun LoginContent(login: SavedLogin, onBack: () -> Unit, onCopy: (words: String, name: String) -> Unit, onEdit: (() -> Unit)?, onDelete: (() -> Unit)?, startsShown: Boolean = false) {
    val room = LocalRoom.current
    val links = LocalUriHandler.current
    var isShown by remember(login.id) { mutableStateOf(startsShown) }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(login.name, onBack = onBack) {
            if (onEdit != null) RoundButton(Icons.Pencil, "Edit", size = 44.dp, onClick = onEdit)
            if (onDelete != null) RoundButton(Icons.Trash, "Delete", size = 44.dp, tint = Viola.late, onClick = onDelete)
        }
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    SiteSign(login)
                    Portrait(login.createdByAvatar, login.createdBy ?: "Administrator", 30.dp)
                    Words("Added by ${login.createdBy ?: "Administrator"}", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                }
            }
            item {
                Panel(Modifier.widthIn(max = 640.dp).fillMaxWidth(), padding = PaddingValues(6.dp)) {
                    Part("Website", login.url, { onCopy(it, "Website") }) { login.site?.let { site -> RoundButton(Icons.Outside, "Open the website", size = 40.dp) { runCatching { links.openUri(site) } } } }
                    Part("Email or username", login.email, { onCopy(it, "Username") })
                    Part("Password", login.password, { onCopy(it, "Password") }, isHidden = !isShown) {
                        RoundButton(if (isShown) Icons.EyeOff else Icons.Eye, if (isShown) "Hide password" else "Show password", size = 40.dp) { isShown = !isShown }
                    }
                }
            }
            if (!login.codes.isNullOrBlank() || !login.twoFactor.isNullOrBlank()) item {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    SectionTitle("Recovery and two factor details")
                    Panel(Modifier.fillMaxWidth(), padding = PaddingValues(6.dp)) {
                        if (!login.codes.isNullOrBlank()) Part("Recovery codes", login.codes, { onCopy(it, "Recovery codes") }, isHidden = !isShown)
                        if (!login.twoFactor.isNullOrBlank()) Part("2FA information", login.twoFactor, { onCopy(it, "2FA information") }, isHidden = !isShown)
                    }
                }
            }
        }
    }
}

@Composable
private fun Part(name: String, words: String?, onCopy: (String) -> Unit, isHidden: Boolean = false, extra: @Composable () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(name, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
            if (words.isNullOrBlank()) Text("Not saved", style = MaterialTheme.typography.bodyLarge, color = Viola.faint)
            // A hidden word always has the same length, so it says nothing about the real one.
            else Text(if (isHidden) "••••••••••" else words, Modifier.semantics { if (isHidden) contentDescription = "Hidden" }, style = MaterialTheme.typography.bodyLarge)
        }
        if (!words.isNullOrBlank()) {
            extra()
            RoundButton(Icons.Copy, "Copy ${name.replaceFirstChar { it.lowercase() }}", size = 40.dp, tint = Viola.cream) { onCopy(words) }
        }
    }

@Composable
private fun LoginForm(start: SavedLogin, person: SignedIn, onClose: () -> Unit) {
    // Not in the saved state: the phone writes that to its disk.
    var login by remember { mutableStateOf(start) }
    FormSheet(if (start.id == null) "Add account" else "Edit account", "Save", { login.problem }, person, "The account is saved.", { person.workspace.save(login); person.passwords.list?.refresh() }, onClose) { LoginFields(login) { login = it } }
}

@Composable
fun LoginFields(login: SavedLogin, onChange: (SavedLogin) -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Field("Service name", login.name, { onChange(login.copy(name = it.take(200))) })
            Field("Website", login.url.orEmpty(), { onChange(login.copy(url = it.take(2048))) }, hint = "https://", keyboard = KeyboardType.Uri)
            Field("Email or username", login.email.orEmpty(), { onChange(login.copy(email = it.take(320))) }, keyboard = KeyboardType.Email)
            Field("Password", login.password.orEmpty(), { onChange(login.copy(password = it.take(4096))) }, secret = true)
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Recovery and two factor details", style = MaterialTheme.typography.titleMedium)
            Field("Recovery codes", login.codes.orEmpty(), { onChange(login.copy(codes = it.take(10_000))) }, lines = 3)
            Field("2FA information", login.twoFactor.orEmpty(), { onChange(login.copy(twoFactor = it.take(10_000))) }, lines = 2)
        }
    }
}
