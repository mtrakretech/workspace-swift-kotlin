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
import com.violakrd.workspace.data.WinterMusic
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.shell.Place
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.LocalWinter
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import com.violakrd.workspace.ui.theme.isSnowSeason
import kotlinx.coroutines.launch

/** The switches of the season. Null outside of it. */
class SnowChoices(val isOn: Boolean, val music: WinterMusic.State, val onSnow: (Boolean) -> Unit = {}, val onMusic: (Boolean) -> Unit = {})

@Composable
fun ProfileScreen(person: SignedIn, openArea: (Area) -> Unit, openPage: (Place) -> Unit) {
    val settings = person.graph.settings
    val music = person.graph.music
    val today = Clock.local(rememberNow(60_000).value).toLocalDate()
    val snow = if (!isSnowSeason(today)) null else SnowChoices(
        settings.hasSnow, music.state,
        onSnow = { settings.hasSnow = it; if (!it) music.stop() },
        onMusic = { if (it) person.scope.launch { music.start() } else music.stop() },
    )
    ProfileContent(person.account, person.access, person.updates.value?.counts.orEmpty(), snow, openArea, openPage, rememberPhotoChange(person), person.graph.session::signOut)
}

private class Line(val icon: ImageVector, val title: String, val words: String, val badge: Int = 0, val open: () -> Unit)

@Composable
fun ProfileContent(account: Account, access: Access, unread: Map<String, Int>, snow: SnowChoices?, openArea: (Area) -> Unit, openPage: (Place) -> Unit, onPhoto: () -> Unit, onSignOut: () -> Unit) {
    val room = LocalRoom.current
    var asking by remember { mutableStateOf(false) }
    fun row(area: Area, icon: ImageVector, title: String, words: String, badge: Int = 0) = if (access.canOpen(area)) Line(icon, title, words, badge) { openArea(area) } else null
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = room.calculateTopPadding() + 28.dp, bottom = room.calculateBottomPadding() + 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 620.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Person(account, onPhoto)
            if (snow != null) {
                Card(Icons.Snowflake, "Snow Mode", "Winter appearance on this device", 0, switch = snow.isOn) { snow.onSnow(!snow.isOn) }
                Card(Icons.Music, "Winter Music", if (snow.isOn) snow.music.words else "Turn on Snow Mode to play", 1, switch = snow.music.isOn, enabled = snow.isOn) { snow.onMusic(!snow.music.isOn) }
            }
            Group(null, listOfNotNull(
                Line(Icons.Person, "Personal Information", "Your name and contact details") { openPage(Place.Personal) },
                Line(Icons.Alarm, "Reminders", "History, status and who set them") { openPage(Place.PastReminders) },
                row(Area.StoryArchive, Icons.Archive, "Stories archive", "Your old stories, only you can see them"),
            ))
            Title("Account preferences")
            Card(Icons.Globe, "Language", "English", 0)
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
            Card(Icons.Database, "Storage", if (access.isAdmin) "Review disk usage and safe cleanup guidance" else "What this app keeps on your phone", 2) { openPage(Place.Storage) }
            Card(Icons.SignOut, "Log Out", null, 3, color = Color(0xFFFB7185)) { asking = true }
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
    val isWinter = LocalWinter.current
    Box(Modifier.padding(top = if (isWinter) 22.dp else 0.dp)) {
        Portrait(account.avatarUrl, account.name, 128.dp, ring = Viola.cream)
        // It lies over the top of the photo, a little to one side.
        if (isWinter) AsyncImage(LocalFileAddress.current("/seasonal/santa-hat.webp"), null, Modifier.align(Alignment.TopCenter).offset(6.dp, (-38).dp).requiredSize(140.dp, 64.dp).rotate(8f))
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
    rows.forEachIndexed { index, row -> Card(row.icon, row.title, row.words, index, badge = row.badge, onClick = row.open) }
}

private val winterCard = Brush.linearGradient(listOf(Color(0x29A8D3F5), Color(0x24203F5A)))

/** One line of the profile: a card of its own, with a switch, a number or an arrow at its end. */
@Composable
private fun Card(icon: ImageVector, title: String, words: String?, place: Int, color: Color = Viola.cream, badge: Int = 0, switch: Boolean? = null, enabled: Boolean = true, onClick: (() -> Unit)? = null) {
    val touch = if (switch == null) Modifier else Modifier.semantics(mergeDescendants = true) { role = Role.Switch; toggleableState = ToggleableState(switch) }
    Panel(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f).then(touch), onClick = onClick.takeIf { enabled }, padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), snow = place,
        fill = if (LocalWinter.current) winterCard else null,
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(color.copy(alpha = 0.10f)), Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), color) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = if (color == Viola.cream) Viola.text else color)
                if (words != null) Text(words, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            if (badge > 0) Unread(badge)
            if (switch != null) Track(switch) else if (onClick != null) Icon(Icons.Right, null, Modifier.size(18.dp), Viola.faint)
        }
    }
}

@Composable
private fun Track(isOn: Boolean) {
    val shape = RoundedCornerShape(50)
    Box(Modifier.size(46.dp, 26.dp).clip(shape).background(if (isOn) Viola.cream else Color(0x1FFFFFFF)).border(1.dp, Color(0x24FFFFFF), shape).padding(3.dp), if (isOn) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.size(20.dp).clip(CircleShape).background(if (isOn) Color(0xFF15181C) else Color(0xFFB8BBC2)))
    }
}
