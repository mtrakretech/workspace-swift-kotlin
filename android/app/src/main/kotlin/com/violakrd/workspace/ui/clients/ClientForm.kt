package com.violakrd.workspace.ui.clients

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.violakrd.workspace.ui.parts.ColorDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.ClientDraft
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.Chosen
import com.violakrd.workspace.ui.planning.FormSheet
import com.violakrd.workspace.ui.planning.SwitchRow
import com.violakrd.workspace.ui.planning.UploadRows
import com.violakrd.workspace.ui.theme.Viola

/** A new client, or a change to one: name, plan, logo, and the colors of the printed calendar. */
@Composable
fun ClientForm(start: ClientDraft, person: SignedIn, onlyPrint: Boolean = false, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(start) }
    var logo by remember { mutableStateOf(emptyList<Chosen>()) }
    FormSheet(
        if (onlyPrint) "Print settings" else if (start.id == null) "New client" else "Edit client", "Save", { draft.problem }, person, if (start.id == null) "The client is added." else "The client is changed.",
        { person.workspace.save(draft); person.clients.page.refresh() }, onClose,
    ) {
        if (!onlyPrint) {
        Panel(Modifier.fillMaxWidth()) {
            Field("Name", draft.name, { draft = draft.copy(name = it.take(255)) })
            Field("Description", draft.description, { draft = draft.copy(description = it.take(1000)) }, Modifier.padding(top = 12.dp), lines = 3)
            SwitchRow("Active client", draft.isActive) { draft = draft.copy(isActive = it) }
        }
        SectionTitle("Planned for each month")
        Panel(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Number("Reels", draft.reels, Modifier.weight(1f)) { draft = draft.copy(reels = it) }
                Number("Designs", draft.designs, Modifier.weight(1f)) { draft = draft.copy(designs = it) }
                Number("Stories", draft.stories, Modifier.weight(1f)) { draft = draft.copy(stories = it) }
            }
            Text("These are goals only. Tasks are added on their own.", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        }
        SectionTitle(if (onlyPrint) "Main logo" else "Logo")
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 12.dp, horizontal = 4.dp)) {
            logo.firstOrNull()?.let { AsyncImage(it.address, null, Modifier.padding(horizontal = 12.dp).size(84.dp).clip(CircleShape), contentScale = ContentScale.Crop) }
            UploadRows(logo, most = 1, picturesOnly = true) { logo = it; draft = draft.copy(logo = it.firstOrNull()?.upload) }
        }
        SectionTitle("Colors of the printed calendar")
        Panel(Modifier.fillMaxWidth()) {
            ColorRow("Main dark color", draft.primaryColor) { draft = draft.copy(primaryColor = it) }
            ColorRow("Month and post color", draft.accentColor) { draft = draft.copy(accentColor = it) }
            ColorRow("Reel marker color", draft.reelColor) { draft = draft.copy(reelColor = it) }
            ColorRow("Text color", draft.textColor) { draft = draft.copy(textColor = it) }
        }
    }
}

@Composable
private fun Number(label: String, value: Int, modifier: Modifier, onChange: (Int) -> Unit) =
    Field(label, if (value == 0) "" else "$value", { typed -> onChange(typed.filter(Char::isDigit).take(5).toIntOrNull() ?: 0) }, modifier, hint = "0", keyboard = KeyboardType.Number)

@Composable
private fun ColorRow(label: String, value: String, onChange: (String) -> Unit) {
    var isChoosing by remember { mutableStateOf(false) }
    if (isChoosing) ColorDialog(label, colorOf(value) ?: Color.White, onChoose = { onChange(it); isChoosing = false }) { isChoosing = false }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(
            Modifier.padding(top = 24.dp).size(48.dp).clip(CircleShape).background(colorOf(value) ?: Color.Transparent).border(1.dp, Viola.line, CircleShape)
                .clickable(onClickLabel = "Choose the color", role = Role.Button) { isChoosing = true }.semantics { contentDescription = label },
        )
        Field(label, value, { typed -> onChange("#" + typed.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }.take(6).uppercase()) }, Modifier.weight(1f), hint = "#0F3F35")
    }
}
