package com.violakrd.workspace.ui.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.ui.stories.pane
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola

/** One line of a [GlassGroup]. */
class GlassLine(val icon: ImageVector, val title: String, val badge: Int = 0, val color: Color? = null, val end: ImageVector? = Icons.Right, val isBusy: Boolean = false, val open: () -> Unit)

/** Lines that belong together, on one sheet of glass with a thin line between them. */
@Composable
fun GlassGroup(title: String?, rows: List<GlassLine>, modifier: Modifier = Modifier) {
    if (rows.isEmpty()) return
    GlassSheet(title, modifier) {
        val view = LocalView.current
        rows.forEachIndexed { place, row ->
            if (place > 0) GlassDivider()
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { view.tick(); row.open() }.heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 8.dp),
                Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
            ) {
                Icon(row.icon, null, Modifier.size(22.dp), row.color ?: Viola.cream)
                Text(row.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), color = row.color ?: Viola.text)
                if (row.badge > 0) Unread(row.badge)
                if (row.isBusy) CircularProgressIndicator(Modifier.size(18.dp), Viola.cream, 2.dp) else if (row.end != null) Icon(row.end, null, Modifier.size(17.dp), Viola.faint)
            }
        }
    }
}

@Composable
fun GlassSheet(title: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    if (title != null) Text(title, Modifier.padding(start = 18.dp, top = 10.dp).semantics { heading() }, style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    Column(Modifier.fillMaxWidth().pane(RoundedCornerShape(26.dp)).padding(vertical = 4.dp), content = content)
}

@Composable
fun GlassDivider() = Box(Modifier.padding(start = 56.dp).fillMaxWidth().height(0.5.dp).background(Color(0x1FFFFFFF)))
