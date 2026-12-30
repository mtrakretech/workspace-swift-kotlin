package com.violakrd.workspace.ui.profile

import com.violakrd.workspace.ui.admin.rememberLeaving
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.underHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A page of the profile: its name, and one column under it that scrolls away from the keyboard. */
@Composable
internal fun ProfilePage(title: String, words: String?, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header(title, onBack = onBack)
        Column(Modifier.reachesUp().fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = underHeader(), bottom = room.calculateBottomPadding() + 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
                if (words != null) Text(words, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
                content()
            }
        }
    }
}

@Composable
fun PersonalScreen(person: SignedIn, onBack: () -> Unit) {
    val account = person.account
    val known = remember(account) { ProfileDraft(account) }
    var name by rememberSaveable { mutableStateOf(known.name) }
    var username by rememberSaveable { mutableStateOf(known.username) }
    var job by rememberSaveable { mutableStateOf(known.jobTitle) }
    var phone by rememberSaveable { mutableStateOf(known.phone) }
    val draft = ProfileDraft(name, username, job, phone)
    var state by remember { mutableStateOf(UsernameState.Same) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val changePhoto = rememberPhotoChange(person)
    LaunchedEffect(draft.plainUsername, known.plainUsername) {
        val wanted = draft.plainUsername
        state = when {
            wanted.isEmpty() || wanted == known.plainUsername -> UsernameState.Same
            !ProfileDraft.isUsername(wanted) -> UsernameState.Invalid
            else -> UsernameState.Checking
        }
        if (state != UsernameState.Checking) return@LaunchedEffect
        delay(350)
        state = try { if (person.workspace.isFree(wanted)) UsernameState.Free else UsernameState.Taken } catch (_: WorkspaceError) { UsernameState.Unknown }
    }
    PersonalContent(account, draft, state, problem, busy, rememberLeaving(draft != known && !busy, onBack), changePhoto, { name = it.name; username = it.username; job = it.jobTitle; phone = it.phone; problem = null }) {
        problem = draft.problem(state)
        if (problem == null && !busy) {
            busy = true
            person.scope.launch {
                val isSaved = person.attempt { person.workspace.save(draft, account.email) }
                busy = false
                if (isSaved) {
                    person.graph.session.checkNow()
                    person.tell("Profile updated successfully.")
                    onBack()
                }
            }
        }
    }
}

@Composable
fun PersonalContent(account: Account, draft: ProfileDraft, state: UsernameState, problem: String?, busy: Boolean, onBack: () -> Unit, onPhoto: () -> Unit, onChange: (ProfileDraft) -> Unit, onSave: () -> Unit) =
    ProfilePage("Profile Information", null, onBack) {
        Panel(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Portrait(account.avatarUrl, account.name, 52.dp)
                Column(Modifier.weight(1f)) {
                    Text("Profile Photo", style = MaterialTheme.typography.titleMedium)
                    Text("Visible to team members & clients", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                }
            }
            QuietButton("Change Photo", Modifier.padding(top = 12.dp).fillMaxWidth(), Icons.Camera, onClick = onPhoto)
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Field("Full Name", draft.name, { onChange(draft.copy(name = it.take(255))) }, hint = "Your name", fills = ContentType.PersonFullName)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // The kind of an email address keeps capitals and corrections away.
                    Field("Username", draft.username, { onChange(draft.copy(username = it.removePrefix("@").take(40))) }, hint = "Username", keyboard = KeyboardType.Email)
                    Text(
                        state.words, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
                        color = when (state) { UsernameState.Taken, UsernameState.Invalid -> Viola.late; UsernameState.Free -> Viola.done; else -> Viola.quiet },
                    )
                }
                Field("Job Title", draft.jobTitle, { onChange(draft.copy(jobTitle = it.take(120))) }, hint = "Job title")
                Field("Phone Number", draft.phone, { onChange(draft.copy(phone = it.take(40))) }, hint = "Phone number", keyboard = KeyboardType.Phone, next = ImeAction.Done, fills = ContentType.PhoneNumber)
            }
        }
        if (problem != null) Text(problem, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = Viola.late)
        MainButton("Update Information", Modifier.fillMaxWidth(), busy = busy, icon = Icons.Pencil, onClick = onSave)
    }
