package com.violakrd.workspace.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
    ProfileContent(person.account, person.access, person.updates.value?.counts.orEmpty(), openArea, openPage, rememberPhotoChange(person), person.graph.session::signOut, hasNews = person.graph.settings.seenNews < News.number)
}

@Composable
fun ProfileContent(account: Account, access: Access, unread: Map<String, Int>, openArea: (Area) -> Unit, openPage: (Place) -> Unit, onPhoto: () -> Unit, onSignOut: () -> Unit, hasNews: Boolean = false) {
    val room = LocalRoom.current
    var asking by remember { mutableStateOf(false) }
    fun row(area: Area, icon: ImageVector, title: String, badge: Int = 0) = if (access.canOpen(area)) GlassLine(icon, title, badge) { openArea(area) } else null
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = room.calculateTopPadding() + 28.dp, bottom = room.calculateBottomPadding() + 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 620.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Person(account, onPhoto)
            GlassGroup("Account", listOf(
                GlassLine(Icons.Person, "Personal Information") { openPage(Place.Personal) },
                GlassLine(Icons.Lock, "Security") { openPage(Place.Security) },
                GlassLine(Icons.Bell, "Notifications") { openPage(Place.Alerts) },
            ))
            GlassGroup("Activity", listOfNotNull(
                // The archive and the settings are one page, with a chooser for those who have both.
                row(if (access.canOpen(Area.StoryArchive)) Area.StoryArchive else Area.StorySettings, Icons.Archive, "Stories"),
                row(Area.ScreenTime, Icons.Screen, "Screen Time"),
                // One log: the page itself shows everybody to those who may see everybody.
                row(Area.ActivityLog, Icons.Activity, "Activity log", if (access.isAdmin) unread["activity-log"] ?: 0 else 0),
            ))
            GlassGroup("Workspace", listOfNotNull(
                row(Area.Users, Icons.People, "Users", unread["users"] ?: 0),
                row(Area.Roles, Icons.Shield, "Roles"),
                row(Area.Announcements, Icons.Megaphone, "Announcements"),
                row(Area.Mail, Icons.Mail, "Email & access"),
                row(Area.Branding, Icons.Star, "Workspace branding"),
                row(Area.Appearance, Icons.Palette, "Appearance & content"),
            ))
            GlassGroup("App", listOf(
                GlassLine(Icons.Database, "Storage") { openPage(Place.Storage) },
                GlassLine(Icons.Info, "About Viola", if (hasNews) 1 else 0) { openPage(Place.About) },
            ))
            GlassGroup(null, listOf(GlassLine(Icons.SignOut, "Log Out", color = Color(0xFFFB7185), end = null) { asking = true }), Modifier.padding(top = 10.dp))
        }
    }
    if (asking) Question(
        "Log out of Viola?", { Text("You will need to sign in again. Everything saved on this phone for your account is removed.", color = Viola.quiet) },
        "Log Out", isDanger = true, onNo = { asking = false },
    ) { asking = false; onSignOut() }
}

@Composable
private fun Person(account: Account, onPhoto: () -> Unit) {
    // The photo itself is the button, without a sign on it.
    Portrait(account.avatarUrl, account.name, 104.dp, Modifier.clip(CircleShape).clickable(onClickLabel = "Change profile photo", role = Role.Button, onClick = onPhoto), ring = Viola.cream)
    Column(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Words(account.name, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold), color = Viola.cream, maxLines = 2, align = TextAlign.Center)
        Words(account.jobTitle?.ifBlank { null } ?: account.email, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, maxLines = 1)
    }
}
