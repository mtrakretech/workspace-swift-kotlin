package com.violakrd.workspace.ui.profile

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.alerts.AlertState
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.MainButton
import com.violakrd.workspace.ui.parts.Panel
import com.violakrd.workspace.ui.parts.Question
import com.violakrd.workspace.ui.parts.QuietButton
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.underHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.launch

/** Turns alerts on. It asks Android first, and opens the phone's settings where Android no longer asks. */
@Composable
fun rememberTurnOnAlerts(person: SignedIn): () -> Unit {
    val context = LocalContext.current
    val shade = person.graph.shade
    fun openSettings() { runCatching { context.startActivity(shade.settings()) } }
    fun turnOn() { person.scope.launch { person.graph.alerts.turnOn(person.account.id) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isAllowed ->
        // Refused twice, Android answers by itself without asking, so only the settings are left.
        val asksAgain = context.activity()?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
        if (isAllowed) turnOn() else if (!asksAgain) openSettings()
    }
    return {
        when {
            shade.isAllowed -> turnOn()
            Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> openSettings()
        }
    }
}

private tailrec fun android.content.Context.activity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
fun AlertsScreen(person: SignedIn, onBack: () -> Unit) {
    val alerts = person.graph.alerts
    val context = LocalContext.current
    val turnOn = rememberTurnOnAlerts(person)
    LaunchedEffect(Unit) { alerts.look(person.account.id) }
    AlertsContent(
        alerts.state, alerts.isBusy, alerts.problem, onBack, turnOn,
        onOff = { person.scope.launch { if (alerts.turnOff(person.account.id)) person.tell("Alerts are off on this phone. Your inbox still has everything.") } },
        onTest = { person.scope.launch { if (alerts.test()) person.tell("A test alert is on its way.") } },
        onSettings = { runCatching { context.startActivity(person.graph.shade.settings()) } },
    )
}

@Composable
fun AlertsContent(state: AlertState, isBusy: Boolean, problem: String?, onBack: () -> Unit, onOn: () -> Unit, onOff: () -> Unit, onTest: () -> Unit, onSettings: () -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Notifications", onBack = onBack)
        Column(
            Modifier.reachesUp().fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = underHeader(4.dp), bottom = room.calculateBottomPadding() + 16.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
        ) {
            Panel(Modifier.widthIn(max = 620.dp).fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(Viola.cream.copy(alpha = 0.10f)), Alignment.Center) { Icon(Icons.Bell, null, Modifier.size(20.dp), Viola.cream) }
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        Text("Device alerts", style = MaterialTheme.typography.titleMedium)
                        Text("Get alerts when the workspace is closed.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                    }
                }
                Text(
                    when (state) {
                        AlertState.Checking -> "Checking this phone…"
                        AlertState.Unavailable -> "This version of the app cannot get alerts yet. Your inbox in the app has everything."
                        AlertState.Blocked -> "Your phone does not let Viola show alerts yet."
                        AlertState.Off -> "Off on this phone. Your inbox still has everything."
                        AlertState.On -> "On for this phone."
                    },
                    Modifier.padding(top = 14.dp), style = MaterialTheme.typography.bodyMedium, color = if (state == AlertState.On) Viola.cream else Viola.quiet,
                )
                if (problem != null) Text(problem, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.reel)
                when (state) {
                    AlertState.Unavailable -> Unit
                    AlertState.On -> Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
                        MainButton("Send a test alert", Modifier.fillMaxWidth(), busy = isBusy, icon = Icons.Bell, onClick = onTest)
                        QuietButton("Turn off on this phone", Modifier.fillMaxWidth(), onClick = onOff)
                    }
                    else -> MainButton("Turn on alerts", Modifier.padding(top = 14.dp).fillMaxWidth(), busy = isBusy, icon = Icons.Bell, onClick = onOn)
                }
            }
            if (state != AlertState.Unavailable) Panel(Modifier.widthIn(max = 620.dp).fillMaxWidth(), onClick = onSettings) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        Text("Sound, vibration and lock screen", style = MaterialTheme.typography.titleMedium)
                        Text("Opens your phone's settings for Viola.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                    }
                    Icon(Icons.Right, null, Modifier.size(18.dp), Viola.faint)
                }
            }
        }
    }
}

/** The website asks on every visit. The app asks once a day, and only while the phone allows nothing. */
@Composable
fun AlertsOffer(person: SignedIn) {
    val alerts = person.graph.alerts
    var isOpen by remember { mutableStateOf(false) }
    LaunchedEffect(alerts.state) { if (alerts.offers()) { isOpen = true; alerts.offered() } }
    val turnOn = rememberTurnOnAlerts(person)
    if (isOpen) AlertsQuestion({ isOpen = false }) { isOpen = false; turnOn() }
}

@Composable
fun AlertsQuestion(onNo: () -> Unit, onYes: () -> Unit) = Question(
    "Turn on alerts?", { Text("Then you hear of new tasks, reminders and updates, also when the app is closed.", color = Viola.quiet) },
    yes = "Turn on", no = "Not now", onNo = onNo, onYes = onYes,
)
