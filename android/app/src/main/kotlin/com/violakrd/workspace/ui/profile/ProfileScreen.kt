package com.violakrd.workspace.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.BuildConfig
import com.violakrd.workspace.core.Access
import com.violakrd.workspace.core.Account
import com.violakrd.workspace.core.Area
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words

@Composable
fun ProfileScreen(person: SignedIn, openArea: (Area) -> Unit) {
    ProfileContent(person.account, person.access, openArea, person.graph.session::signOut)
}

private class Entry(val area: Area, val title: String, val icon: ImageVector)

private val own = listOf(
    Entry(Area.ActivityLog, "Activity log", Icons.Activity), Entry(Area.ScreenTime, "Screen time", Icons.Screen), Entry(Area.StoryArchive, "Stories archive", Icons.Archive),
)
private val running = listOf(
    Entry(Area.Users, "Users", Icons.People), Entry(Area.Roles, "Roles", Icons.Shield), Entry(Area.Announcements, "Announcements", Icons.Megaphone),
    Entry(Area.StorySettings, "Stories settings", Icons.Sparkles), Entry(Area.CalendarSettings, "Calendar settings", Icons.Calendar), Entry(Area.Telegram, "Telegram", Icons.Send),
    Entry(Area.Seo, "SEO", Icons.Globe), Entry(Area.Storage, "Storage", Icons.Database),
)

@Composable
fun ProfileContent(account: Account, access: Access, openArea: (Area) -> Unit, onSignOut: () -> Unit) {
    val room = LocalRoom.current
    var asking by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = room.calculateTopPadding() + 24.dp, bottom = room.calculateBottomPadding() + 16.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
    ) {
        Portrait(account.avatarUrl, account.name, 108.dp, ring = Viola.cream)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Words(account.name, style = MaterialTheme.typography.headlineMedium, maxLines = 2, align = TextAlign.Center)
            Words(account.jobTitle?.ifBlank { null } ?: account.email, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, maxLines = 1)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (role in account.roles) Text(
                role.replace('-', ' ').replaceFirstChar { it.uppercase() },
                Modifier.clip(CircleShape).background(Viola.cream.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium, color = Viola.cream,
            )
        }
        Group(null, own.filter { access.canOpen(it.area) }, openArea)
        Group("Running the workspace", running.filter { access.canOpen(it.area) }, openArea)
        QuietButton("Sign out", Modifier.widthIn(max = 620.dp).fillMaxWidth(), Icons.SignOut, Viola.late) { asking = true }
        Text("Viola ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.labelSmall, color = Viola.faint)
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        confirmButton = { TextButton(onClick = { asking = false; onSignOut() }) { Text("Sign out", color = Viola.late) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Stay", color = Viola.cream) } },
        title = { Text("Sign out?") },
        text = { Text("Everything saved on this phone for your account is removed.") },
        containerColor = Color(0xFF1D1F22),
    )
}

@Composable
private fun Group(title: String?, rows: List<Entry>, openArea: (Area) -> Unit) {
    if (rows.isEmpty()) return
    val view = LocalView.current
    Column(Modifier.widthIn(max = 620.dp), Arrangement.spacedBy(10.dp)) {
        if (title != null) SectionTitle(title)
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(6.dp)) {
            for (row in rows) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { view.tick(); openArea(row.area) }.padding(12.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(13.dp)).background(Viola.inset), Alignment.Center) { Icon(row.icon, null, Modifier.size(19.dp), Viola.cream) }
                Text(row.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.Right, null, Modifier.size(18.dp), Viola.faint)
            }
        }
    }
}
