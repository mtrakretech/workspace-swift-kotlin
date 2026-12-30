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
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The team's shared accounts. They exist in memory only, and only while the lock is open. */
@Stable
class PasswordsModel(private val person: SignedIn) {
    var isOpen by mutableStateOf(false)
        private set
    var list by mutableStateOf<Remote<List<SavedLogin>>?>(null)
        private set
    val icons = SiteIcons(person.scope)
    private val away = AwayLock(GRACE)

    fun unlock() {
        away.back(SystemClock.elapsedRealtime())
        list = Remote(person) { person.workspace.logins() }.also { it.refresh() }
        isOpen = true
    }

    fun lock() {
        isOpen = false
        list = null
        icons.forget()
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
    LaunchedEffect(Unit) { if (!model.isOpen && !hasAsked) { hasAsked = true; unlock() } }

    val list = model.list
    if (!model.isOpen || list == null) {
        LockedContent(hasLock, onBack, ::unlock) { runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) } }
        return
    }
    var shown by remember { mutableStateOf<Int?>(null) }
    var edited by remember { mutableStateOf<SavedLogin?>(null) }
    var gone by remember { mutableStateOf<SavedLogin?>(null) }
    val isAdmin = person.access.isAdmin
    val all = list.value
    val groups = remember(all) { all?.let(LoginGroup::groups) }
    val service = groups?.firstOrNull { group -> group.logins.any { it.id == shown } }
    val login = service?.logins?.firstOrNull { it.id == shown }
    CompositionLocalProvider(LocalSiteIcons provides model.icons) {
        if (service == null || login == null) PasswordsContent(groups, list.error, onBack, { shown = it.id }, if (isAdmin) ({ edited = SavedLogin() }) else null) { list.refresh() }
        else {
            BackHandler { shown = null }
            LoginContent(
                service, login, { shown = null }, { shown = it.id }, { words, name -> context.copySecret(words); person.tell("$name copied.") },
                if (isAdmin) ({ edited = login }) else null, if (isAdmin) ({ gone = login }) else null, if (isAdmin) ({ edited = service.another }) else null,
            )
        }
    }
    edited?.let { start -> LoginForm(start, person) { edited = null } }
    gone?.let { one ->
        val isOneOfMany = (service?.logins?.size ?: 0) > 1 && !one.email.isNullOrBlank()
        Question("Delete “${if (isOneOfMany) one.email else one.name}”?", { Text("This saved account will be permanently deleted. This cannot be undone.") }, yes = "Delete", isDanger = true, onNo = { gone = null }) {
            gone = null
            // The service stays open while it has another account.
            val next = service?.logins?.let { own -> own.indexOf(one).let { own.getOrNull(it + 1) ?: own.getOrNull(it - 1) } }?.id
            scope.launch { if (person.attempt { person.workspace.delete(one) }) { if (shown == one.id) shown = next; person.tell("The account is deleted."); model.list?.refresh() } }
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
fun PasswordsContent(groups: List<LoginGroup>?, problem: String?, onBack: () -> Unit, onOpen: (SavedLogin) -> Unit, onAdd: (() -> Unit)?, startSearch: String = "", onRetry: () -> Unit) {
    val room = LocalRoom.current
    var search by remember { mutableStateOf(startSearch) }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Password Manager", onBack = onBack) { if (onAdd != null && groups != null) RoundButton(Icons.Plus, "Add account", size = 44.dp, tint = Viola.cream, onClick = onAdd) }
        if (groups == null) {
            if (problem != null) Quiet(Icons.Offline, "The accounts could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        val found = groups.map { it to it.found(search) }.filter { it.second.isNotEmpty() }
        LazyColumn(
            Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (problem != null) item { OldNews(problem) }
            if (groups.isEmpty()) item { Quiet(Icons.Key, "No saved accounts yet.") }
            else {
                item(key = "search") { Box(Modifier.widthIn(max = 640.dp).padding(bottom = 6.dp)) { SearchField(search, "Name or email") { search = it } } }
                if (found.isEmpty()) item { Quiet(Icons.Search, "Nothing found") }
            }
            itemsIndexed(found, { _, one -> one.first.id }) { place, (service, own) -> ServiceRow(service, own, Modifier.widthIn(max = 640.dp).fillMaxWidth().arriving(place)) { onOpen(own.first()) } }
        }
    }
}

@Composable
private fun ServiceRow(service: LoginGroup, found: List<SavedLogin>, modifier: Modifier, onOpen: () -> Unit) = Panel(modifier, onClick = onOpen, padding = PaddingValues(14.dp)) {
    val first = found.first()
    val count = service.logins.size
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        ServiceIcon(service.url, service.name)
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Words(service.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            // A search for an email shows the email it found.
            val emails = if (found.size < count) first.email else service.logins.mapNotNull { one -> one.email?.takeIf { it.isNotBlank() } }.joinToString()
            Words(emails?.ifBlank { null } ?: "No email saved", style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
            if (count > 1) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.People, null, Modifier.size(14.dp), Viola.cream)
                Text("$count accounts", style = MaterialTheme.typography.labelMedium, color = Viola.cream)
            } else Words("Added by ${first.createdBy ?: "Administrator"}", style = MaterialTheme.typography.labelSmall, color = Viola.faint, maxLines = 1)
        }
        Icon(Icons.Right, null, Modifier.size(20.dp), Viola.faint)
    }
}

/** The accounts of a service beside each other. The chosen one is cream. */
@Composable
private fun AccountSwitch(logins: List<SavedLogin>, chosen: SavedLogin, onChoose: (SavedLogin) -> Unit) {
    val place = logins.indexOfFirst { it.id == chosen.id }.coerceAtLeast(0)
    val state = rememberLazyListState(place)
    val view = LocalView.current
    LaunchedEffect(place) { state.animateScrollToItem(place) }
    LazyRow(Modifier.fillMaxWidth(), state, PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(logins, { _, one -> one.id ?: 0 }) { number, one ->
            val isOn = number == place
            val fill by animateColorAsState(if (isOn) Viola.cream else Color(0xFF222426), label = "fill")
            val ink by animateColorAsState(if (isOn) Color(0xFF12100E) else Color.White, label = "ink")
            Row(
                Modifier.heightIn(min = 44.dp).clip(CircleShape).background(fill).border(1.dp, if (isOn) Viola.cream else Viola.line, CircleShape)
                    .selectable(isOn, role = Role.Tab) { view.tick(); onChoose(one) }.semantics { stateDescription = "Account ${number + 1} of ${logins.size}" }.padding(start = 10.dp, end = 16.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(if (isOn) Color(0xFF12100E) else Color(0x24FFFFFF)), Alignment.Center) {
                    Text("${number + 1}", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = if (isOn) Viola.cream else Color.White)
                }
                Words(one.email?.ifBlank { null } ?: one.name.ifBlank { "Account ${number + 1}" }, Modifier.widthIn(max = 240.dp), style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1)
            }
        }
    }
}

/** One service: its accounts to switch between, and everything that is saved about the chosen one. */
@Composable
fun LoginContent(
    service: LoginGroup, login: SavedLogin, onBack: () -> Unit, onChoose: (SavedLogin) -> Unit, onCopy: (words: String, name: String) -> Unit,
    onEdit: (() -> Unit)?, onDelete: (() -> Unit)?, onAnother: (() -> Unit)?, startsShown: Boolean = false,
) {
    val room = LocalRoom.current
    val links = LocalUriHandler.current
    val isMany = service.logins.size > 1
    // Another account starts with its secrets hidden.
    var isShown by remember(login.id) { mutableStateOf(startsShown) }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(service.name, onBack = onBack) {
            if (onEdit != null) RoundButton(Icons.Pencil, "Edit", size = 44.dp, onClick = onEdit)
            if (onDelete != null) RoundButton(Icons.Trash, "Delete", size = 44.dp, tint = Viola.late, onClick = onDelete)
        }
        LazyColumn(
            Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (isMany) item("accounts") { AccountSwitch(service.logins, login, onChoose) }
            item {
                Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    ServiceIcon(service.url, service.name, 54.dp)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
                        if (isMany) Text("${service.logins.size} accounts", style = MaterialTheme.typography.titleSmall, color = Viola.cream)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Portrait(login.createdByAvatar, login.createdBy ?: "Administrator", 24.dp)
                            Words("Added by ${login.createdBy ?: "Administrator"}", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                        }
                    }
                }
            }
            item {
                Panel(Modifier.widthIn(max = 640.dp).fillMaxWidth(), padding = PaddingValues(6.dp)) {
                    if (isMany && login.name != service.name) Part("Name", login.name, { onCopy(it, "Name") })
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
            if (onAnother != null) item { QuietButton("Add another account", Modifier.widthIn(max = 640.dp).fillMaxWidth(), icon = Icons.Plus, onClick = onAnother) }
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
