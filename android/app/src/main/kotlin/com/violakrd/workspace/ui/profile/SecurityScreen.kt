package com.violakrd.workspace.ui.profile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.PasswordDraft
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.launch

enum class SecurityPart { Password, Email }

/** What is written on this page. It lives in memory only, so no password ever reaches the phone's storage. */
data class SecurityForm(val password: PasswordDraft = PasswordDraft(), val oldEmail: String = "", val newEmail: String = "", val code: String = "", val isCodeSent: Boolean = false) {
    fun emailProblem(current: String): String? = when {
        !oldEmail.trim().equals(current, ignoreCase = true) -> "Current email does not match your account."
        !android.util.Patterns.EMAIL_ADDRESS.matcher(newEmail.trim()).matches() -> "Write the new email address."
        newEmail.trim().equals(current, ignoreCase = true) -> "This is already your email."
        isCodeSent && code.length != 6 -> "Write the 6 digits from the email."
        else -> null
    }
}

@Composable
fun SecurityScreen(person: SignedIn, onBack: () -> Unit) {
    var open by remember { mutableStateOf<SecurityPart?>(null) }
    var form by remember { mutableStateOf(SecurityForm()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun run(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        person.scope.launch {
            try { work() } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (failed: WorkspaceError) { problem = failed.message } finally { busy = false }
        }
    }
    SecurityContent(
        person.account.email, open, form, problem, busy, onBack,
        onOpen = { open = if (open == it) null else it; form = SecurityForm(); problem = null },
        // Another address needs another code.
        onChange = { form = if (it.newEmail != form.newEmail) it.copy(code = "", isCodeSent = false) else it; problem = null },
        onPassword = {
            problem = form.password.problem
            if (problem == null) run {
                person.workspace.change(form.password)
                open = null
                form = SecurityForm()
                person.tell("Password updated successfully.")
            }
        },
        onEmail = {
            problem = form.emailProblem(person.account.email)
            if (problem == null) run {
                if (!form.isCodeSent) {
                    person.workspace.askEmailCode(form.newEmail)
                    form = form.copy(isCodeSent = true)
                } else {
                    person.workspace.changeEmail(person.account, form.newEmail, form.code)
                    open = null
                    form = SecurityForm()
                    person.graph.session.checkNow()
                    person.tell("Email updated successfully.")
                }
            }
        },
    )
}

@Composable
fun SecurityContent(email: String, open: SecurityPart?, form: SecurityForm, problem: String?, busy: Boolean, onBack: () -> Unit, onOpen: (SecurityPart) -> Unit, onChange: (SecurityForm) -> Unit, onPassword: () -> Unit, onEmail: () -> Unit) =
    ProfilePage("Security", "Manage your password and email security", onBack) {
        Part(Icons.Lock, "Account Password", "Update your account password", open == SecurityPart.Password, { onOpen(SecurityPart.Password) }) {
            val draft = form.password
            Field("Current Password", draft.current, { onChange(form.copy(password = draft.copy(current = it))) }, secret = true, fills = ContentType.Password)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("New Password", draft.fresh, { onChange(form.copy(password = draft.copy(fresh = it))) }, secret = true, fills = ContentType.NewPassword)
                if (draft.fresh.isNotEmpty()) Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "Password strength" }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    repeat(3) { bar ->
                        Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (bar >= draft.strength) Viola.line else if (draft.fresh.length < 8) Viola.design else Viola.done))
                    }
                    Text(draft.strengthWords, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
                }
            }
            Field("Confirm New Password", draft.again, { onChange(form.copy(password = draft.copy(again = it))) }, secret = true, next = ImeAction.Done, fills = ContentType.NewPassword, onDone = onPassword)
            Problem(problem)
            MainButton("Change Password", Modifier.fillMaxWidth(), busy = busy, icon = Icons.Lock, onClick = onPassword)
        }
        Part(Icons.Mail, "Account Email", email, open == SecurityPart.Email, { onOpen(SecurityPart.Email) }) {
            Field("Current Email", form.oldEmail, { onChange(form.copy(oldEmail = it)) }, keyboard = KeyboardType.Email)
            Field("New Email", form.newEmail, { onChange(form.copy(newEmail = it)) }, keyboard = KeyboardType.Email, next = if (form.isCodeSent) ImeAction.Next else ImeAction.Done, onDone = onEmail)
            if (form.isCodeSent) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Field("Verification Code", form.code, { typed -> onChange(form.copy(code = typed.filter { it in '0'..'9' }.take(6))) }, keyboard = KeyboardType.Number, next = ImeAction.Done, fills = ContentType.SmsOtpCode, onDone = onEmail)
                Text("Sent to your current email. Expires in 10 minutes.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            Problem(problem)
            MainButton(if (form.isCodeSent) "Confirm Email Change" else "Send Verification Code", Modifier.fillMaxWidth(), busy = busy, icon = Icons.Mail, onClick = onEmail)
        }
    }

@Composable
private fun Problem(text: String?) {
    if (text != null) Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, style = MaterialTheme.typography.bodyMedium, color = Viola.late)
}

@Composable
private fun Part(icon: ImageVector, title: String, words: String, isOpen: Boolean, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Panel(Modifier.fillMaxWidth().semantics { stateDescription = if (isOpen) "Open" else "Closed" }, onClick = onClick) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(Viola.cream.copy(alpha = 0.10f)), Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), Viola.cream) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Words(words, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 2)
            }
            Icon(Icons.Down, null, Modifier.size(18.dp).rotate(if (isOpen) 180f else 0f), Viola.faint)
        }
    }
    AnimatedVisibility(isOpen) { Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(18.dp), content = content) }
}
