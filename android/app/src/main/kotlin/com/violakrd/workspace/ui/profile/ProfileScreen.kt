package com.violakrd.workspace.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.violakrd.workspace.BuildConfig
import com.violakrd.workspace.core.Access
import com.violakrd.workspace.core.Account
import com.violakrd.workspace.core.Area
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.shell.Place
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(person: SignedIn, openArea: (Area) -> Unit, openPage: (Place) -> Unit) {
    ProfileContent(person.account, person.access, person.updates.value?.counts.orEmpty(), openArea, openPage, rememberPhotoChange(person), person.graph.session::signOut)
}

private class Line(val icon: ImageVector, val title: String, val words: String, val badge: Int = 0, val open: () -> Unit)

@Composable
fun ProfileContent(account: Account, access: Access, unread: Map<String, Int>, openArea: (Area) -> Unit, openPage: (Place) -> Unit, onPhoto: () -> Unit, onSignOut: () -> Unit) {
    val room = LocalRoom.current
    var asking by remember { mutableStateOf(false) }
    fun row(area: Area, icon: ImageVector, title: String, words: String, badge: Int = 0) = if (access.canOpen(area)) Line(icon, title, words, badge) { openArea(area) } else null
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = room.calculateTopPadding() + 28.dp, bottom = room.calculateBottomPadding() + 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 620.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Person(account, onPhoto)
            Group(null, listOfNotNull(
                Line(Icons.Person, "Personal Information", "Your name and contact details") { openPage(Place.Personal) },
                Line(Icons.Alarm, "Reminders", "History, status and who set them") { openPage(Place.PastReminders) },
                row(Area.StoryArchive, Icons.Archive, "Stories archive", "Your old stories, only you can see them"),
            ))
            Title("Account preferences")
            Card(Icons.Globe, "Language", "English")
            Group(null, listOf(
                Line(Icons.Lock, "Security", "Account password") { openPage(Place.Security) },
                Line(Icons.Bell, "Notifications", "Device alerts & permissions") { openPage(Place.Alerts) },
            ))
            Group("Advanced Features", listOfNotNull(
                row(Area.ActivityLog, Icons.Clock, "Activity log", "Your workspace actions"),
                row(Area.ScreenTime, Icons.Screen, "Screen Time", if (access.leadsTeam) "Team workspace screen time" else "Your workspace screen time"),
                row(Area.Announcements, Icons.Megaphone, "Announcements", "Manage workspace announcements"),
            ))
            Group("Workspace administration", listOfNotNull(
                row(Area.Users, Icons.People, "Users", "Manage workspace accounts", unread["users"] ?: 0),
                row(Area.Roles, Icons.Shield, "Roles", "Manage roles and permissions"),
                if (access.isAdmin) row(Area.ActivityLog, Icons.Activity, "Activity log", "Review sign-ins and workspace activity", unread["activity-log"] ?: 0) else null,
                row(Area.StorySettings, Icons.Sparkles, "Stories", "Who can watch, post and manage stories"),
                row(Area.Seo, Icons.Globe, "SEO Viola", "Browser tab and link previews"),
                row(Area.CalendarSettings, Icons.Calendar, "Calendar settings", "Words and colours of the calendar"),
                row(Area.Telegram, Icons.Send, "Telegram", "Alerts and reports in Telegram"),
                row(Area.Mail, Icons.Mail, "Email & access", "Delivery, signup rules and templates"),
                row(Area.Branding, Icons.Star, "Workspace branding", "Logo, name and shared theme"),
                row(Area.Appearance, Icons.Palette, "Appearance & content", "Colours and text by section"),
            ))
            Card(Icons.Database, "Storage", if (access.isAdmin) "Review disk usage and safe cleanup guidance" else "What this app keeps on your phone") { openPage(Place.Storage) }
            Card(Icons.SignOut, "Log Out", null, color = Color(0xFFFB7185)) { asking = true }
            Text("Viola ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.labelSmall, color = Viola.faint)
        }
    }
    if (asking) Question(
        "Log out of Viola?", { Text("You will need to sign in again. Everything saved on this phone for your account is removed.", color = Viola.quiet) },
        "Log Out", isDanger = true, onNo = { asking = false },
    ) { asking = false; onSignOut() }
}

@Composable
private fun Person(account: Account, onPhoto: () -> Unit) {
    Box {
        Portrait(account.avatarUrl, account.name, 128.dp, ring = Viola.cream)
        RoundButton(Icons.Pencil, "Change profile photo", Modifier.align(Alignment.BottomEnd).offset(6.dp, 4.dp).background(Color(0xFF222426), CircleShape), 44.dp, Viola.cream, onClick = onPhoto)
    }
    Column(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Words(account.name, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold), color = Viola.cream, maxLines = 2, align = TextAlign.Center)
        Words(account.jobTitle?.ifBlank { null } ?: account.email, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, maxLines = 1)
    }
}

@Composable
private fun Title(text: String) = Text(
    text, Modifier.fillMaxWidth().padding(start = 4.dp, top = 10.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Color(0xFFBBBCC6),
)

@Composable
private fun Group(title: String?, rows: List<Line>) {
    if (rows.isEmpty()) return
    if (title != null) Title(title)
    for (row in rows) Card(row.icon, row.title, row.words, badge = row.badge, onClick = row.open)
}


/** One line of the profile: a card of its own, with a number or an arrow at its end. */
@Composable
private fun Card(icon: ImageVector, title: String, words: String?, color: Color = Viola.cream, badge: Int = 0, onClick: (() -> Unit)? = null) {
    Panel(
        Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(color.copy(alpha = 0.10f)), Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), color) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = if (color == Viola.cream) Viola.text else color)
                if (words != null) Text(words, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            if (badge > 0) Unread(badge)
            if (onClick != null) Icon(Icons.Right, null, Modifier.size(18.dp), Viola.faint)
        }
    }
}
