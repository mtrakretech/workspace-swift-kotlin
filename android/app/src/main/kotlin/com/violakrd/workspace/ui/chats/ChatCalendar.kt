package com.violakrd.workspace.ui.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.ChatDay
import com.violakrd.workspace.core.WorkspaceZone
import com.violakrd.workspace.ui.parts.Waiting
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** The days of a chat. A day with messages can be chosen, and the chat goes to its first message. */
@Composable
internal fun ChatCalendar(desk: ChatDesk, chat: String, shown: LocalDate?, onClose: () -> Unit, onGo: (ChatDay) -> Unit) {
    var days by remember { mutableStateOf(desk.daysHere(chat)) }
    var isWhole by remember { mutableStateOf(false) }
    var isAsked by remember { mutableStateOf(false) }
    LaunchedEffect(chat) { desk.days(chat)?.let { days = it; isWhole = true }; isAsked = true }
    ChatSheet("Go to a day", if (!isAsked) "Looking for the days with messages" else if (isWhole) "Days with messages are bright" else "Only the days on this phone", onClose, share = .74f) {
        CalendarBody(days, shown, onGo)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColumnScope.CalendarBody(days: List<ChatDay>, shown: LocalDate?, onGo: (ChatDay) -> Unit) {
    val today = LocalDate.now(WorkspaceZone)
    if (days.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Waiting() } else {
        val view = LocalView.current
        val known = remember(days) { days.associateBy { it.day } }
        val years = minOf(days.first().day.year, today.year)..maxOf(days.last().day.year, today.year)
        // The calendar remembers which days can be pressed, so it is made again when the server has named them all. The month stays.
        val month = remember { mutableLongStateOf((shown ?: days.last().day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()) }
        val state = remember(known) {
            // The words of the chats are English.
            DatePickerState(Locale.US, initialDisplayedMonthMillis = month.longValue, yearRange = years, selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() in known
                override fun isSelectableYear(year: Int) = year in years
            })
        }
        LaunchedEffect(state) { snapshotFlow { state.displayedMonthMillis }.collect { month.longValue = it } }
        LaunchedEffect(state.selectedDateMillis) {
            val day = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() } ?: return@LaunchedEffect
            known[day]?.let { view.tick(); onGo(it) }
        }
        Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            DatePicker(
                state, title = null, headline = null, showModeToggle = false,
                colors = DatePickerDefaults.colors(
                    containerColor = Color.Transparent, weekdayContentColor = ChatLook.soft, navigationContentColor = Color.White, yearContentColor = Color.White, currentYearContentColor = Viola.cream,
                    selectedYearContentColor = Viola.onCream, selectedYearContainerColor = Viola.cream, dayContentColor = Color.White, disabledDayContentColor = Color(0x47FFFFFF),
                    selectedDayContentColor = Viola.onCream, selectedDayContainerColor = Viola.cream, todayContentColor = Viola.cream, todayDateBorderColor = Viola.cream, dividerColor = Color.Transparent,
                ),
            )
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp)) {
        DayKey("First message", Icons.Up, days.firstOrNull(), onGo)
        DayKey("Today", Icons.Calendar, days.lastOrNull()?.takeIf { it.day == today }, onGo)
    }
}

@Composable
private fun RowScope.DayKey(title: String, icon: ImageVector, day: ChatDay?, onGo: (ChatDay) -> Unit) {
    val view = LocalView.current
    val color = Color.White.copy(alpha = if (day == null) .4f else 1f)
    Row(Modifier.weight(1f).height(48.dp).clearGlass(CircleShape).clickable(day != null, role = Role.Button) { view.tick(); day?.let(onGo) }, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(17.dp), color)
        Text(title, style = letters(16, FontWeight.SemiBold), color = color, maxLines = 1)
    }
}
