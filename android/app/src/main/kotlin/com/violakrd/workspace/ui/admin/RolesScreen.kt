package com.violakrd.workspace.ui.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.FormSheet
import com.violakrd.workspace.ui.planning.Group
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words

class RolesActions(val onNew: () -> Unit = {}, val onEdit: (WorkspaceRole) -> Unit = {}, val onDelete: (WorkspaceRole) -> Unit = {}, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {})

@Composable
fun RolesScreen(person: SignedIn, onBack: () -> Unit) {
    val admin = person.workspace.admin
    val page = remember { Remote(person) { admin.roles() } }
    var editing by remember { mutableStateOf<RoleDraft?>(null) }
    var deleting by remember { mutableStateOf<WorkspaceRole?>(null) }
    val doing = rememberDoing(person)
    LaunchedEffect(Unit) { page.refresh() }
    RolesContent(page.value, page.error, RolesActions({ editing = RoleDraft() }, { editing = RoleDraft(it) }, { deleting = it }, { page.refresh() }, onBack))
    editing?.let { start ->
        var draft by remember(start) { mutableStateOf(start) }
        FormSheet(if (start.id == null) "New role" else "Edit role", if (start.id == null) "Create" else "Update", { draft.problem }, person, "The role is saved.", { admin.save(draft); page.refresh() }, { editing = null }) {
            RoleFields(draft, page.value?.permissions.orEmpty()) { draft = it }
        }
    }
    deleting?.let { role ->
        Question("Delete ${role.name}?", { Text("This might affect users currently assigned to it.", color = Viola.quiet) }, "Delete", isDanger = true, onNo = { deleting = null }) {
            deleting = null
            doing("The role is deleted.") { val fresh = admin.delete(role); page.change { fresh } }
        }
    }
}

@Composable
fun RolesContent(page: RolesPage?, problem: String?, actions: RolesActions, open: Int? = null) {
    var opened by remember { mutableStateOf(open) }
    ListPage("Roles", actions.onBack, { if (page != null) RoundButton(Icons.Plus, "New role", size = 44.dp, tint = Viola.cream, onClick = actions.onNew) }) {
        if (page == null) { item { Loaded(page, problem, "The roles", actions.onRetry) {} }; return@ListPage }
        if (problem != null) item("old") { OldNews(problem) }
        items(page.roles.filter { !it.isHidden }, key = { it.id }) { role ->
            Panel(Wide, onClick = { opened = role.id.takeIf { it != opened } }, padding = PaddingValues(14.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Icon(if (role.canEdit) Icons.Person else Icons.Lock, null, Modifier.size(20.dp), Viola.cream)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                        Words(role.name, style = MaterialTheme.typography.titleMedium)
                        Text("${role.slug} · ${many(role.permissions.size, "permission")}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                    }
                    if (role.canEdit) RoundButton(Icons.Pencil, "Edit ${role.name}", size = 40.dp) { actions.onEdit(role) }
                    if (role.canDelete) RoundButton(Icons.Trash, "Delete ${role.name}", size = 40.dp, tint = Viola.late) { actions.onDelete(role) }
                }
                role.description?.ifBlank { null }?.let { Paragraph(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet) }
                if (opened == role.id) {
                    if (role.permissions.isEmpty()) Text("No permissions assigned", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.faint)
                    else FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) { for (one in role.permissions) Tag(one.name, Viola.done) }
                }
            }
        }
    }
}

@Composable
internal fun ColumnScope.RoleFields(draft: RoleDraft, permissions: Map<String, List<Permission>>, onChange: (RoleDraft) -> Unit) {
    Group {
        Field("Role name", draft.name, { onChange(draft.named(it.take(255))) }, Pad)
        if (draft.id == null) Field("Slug", draft.slug, { onChange(draft.copy(slug = RoleDraft.slugOf(it))) }, Pad, keyboard = KeyboardType.Email)
        else Hint("Slug: ${draft.slug}. It stays as it is.", Modifier.padding(vertical = 4.dp))
        Field("Description", draft.description, { onChange(draft.copy(description = it.take(1000))) }, Pad, lines = 2)
    }
    for ((group, list) in permissions) Group(group.replaceFirstChar { it.uppercase() }) {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
            for (one in list) FilterChip(
                one.id in draft.permissions, { onChange(draft.copy(permissions = if (one.id in draft.permissions) draft.permissions - one.id else draft.permissions + one.id)) }, { Text(one.name) }, shape = CircleShape,
                leadingIcon = if (one.id !in draft.permissions) null else ({ Icon(Icons.Check, null, Modifier.size(16.dp), Viola.onCream) }), colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Viola.cream, selectedLabelColor = Viola.onCream),
            )
        }
    }
}
