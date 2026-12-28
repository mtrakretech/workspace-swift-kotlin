package com.violakrd.workspace.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.Attendance
import com.violakrd.workspace.core.AttendanceState
import com.violakrd.workspace.core.AttendanceWords
import com.violakrd.workspace.core.parseWorkspaceDay
import com.violakrd.workspace.ui.parts.Panel
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.LocalWinter
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Winter
import com.violakrd.workspace.ui.theme.Words

/** The person's own day at the fingerprint clock. In Sorani, so it reads from the right. */
@Composable
fun AttendanceCard(attendance: Attendance?, failed: Boolean = false) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Panel(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), padding = PaddingValues(0.dp), snow = 2) {
            Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    Words(if (attendance == null && failed) AttendanceWords.unavailable else AttendanceWords.headline(attendance), style = MaterialTheme.typography.titleMedium, maxLines = 3)
                    parseWorkspaceDay(attendance?.date)?.let { Words(AttendanceWords.day(it), style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = Color(0xFFBCBCBC)) }
                }
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0x0DFFFFFF)).padding(4.dp).clip(CircleShape).background(Viola.cream), Alignment.Center) {
                    Icon(Icons.Fingerprint, null, Modifier.size(25.dp), Viola.onCream)
                }
            }
            val ready = attendance?.takeIf { it.state == AttendanceState.Ready }
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp)) {
                Cell(AttendanceWords.shift, "${AttendanceWords.from} – ${AttendanceWords.until}", Icons.Clock, Viola.cream, Modifier.fillMaxWidth())
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                    Cell(AttendanceWords.arrival, if (ready == null) "—" else AttendanceWords.time(ready.arrival), Icons.SignIn, Color(0xFF86D6A2), Modifier.weight(1f).fillMaxHeight())
                    Cell(AttendanceWords.departure, if (ready == null) "—" else AttendanceWords.time(ready.departure), Icons.SignOut, Color(0xFFEF929E), Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun Cell(name: String, value: String, icon: ImageVector, color: Color, modifier: Modifier) {
    val shape = RoundedCornerShape(12.dp)
    val isWinter = LocalWinter.current
    Column(
        modifier.clip(shape).background(if (isWinter) Winter.inset else Color(0x08FFFFFF)).then(if (isWinter) Modifier.border(1.dp, Winter.inset, shape) else Modifier).padding(horizontal = 12.dp, vertical = 10.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        Words(name, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = Color(0xFFC7C7C7))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(17.dp), color)
            Words(value, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 2)
        }
    }
}
