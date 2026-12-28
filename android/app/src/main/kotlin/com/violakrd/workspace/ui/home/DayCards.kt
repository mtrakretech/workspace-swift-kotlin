package com.violakrd.workspace.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.LocalDate
import kotlin.math.roundToInt

/** The person's own day at the fingerprint clock. In Sorani, so it reads from the right. */
@Composable
fun AttendanceCard(attendance: Attendance?) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Viola.cream), Alignment.Center) { Icon(Icons.Fingerprint, null, Modifier.size(26.dp), Viola.onCream) }
                Column(Modifier.weight(1f)) {
                    Words(AttendanceWords.headline(attendance), style = MaterialTheme.typography.titleMedium)
                    parseWorkspaceDay(attendance?.date)?.let { Words(AttendanceWords.day(it), style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
                }
            }
            if (attendance?.state == AttendanceState.Ready) {
                Spacer(Modifier.height(14.dp))
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                    Mark(AttendanceWords.arrival, AttendanceWords.time(attendance.arrival), if (attendance.arrival == null) Viola.quiet else Viola.done, Modifier.weight(1f).fillMaxHeight())
                    Mark(AttendanceWords.departure, AttendanceWords.time(attendance.departure), if (attendance.departure == null) Viola.quiet else Viola.late, Modifier.weight(1f).fillMaxHeight())
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Clock, null, Modifier.size(16.dp), Viola.cream)
                    Words("${AttendanceWords.shift}: ${AttendanceWords.from} – ${AttendanceWords.until}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                }
            }
        }
    }
}

@Composable
private fun Mark(name: String, time: String, color: Color, modifier: Modifier) = Inset(modifier) {
    Words(name, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    Spacer(Modifier.height(3.dp))
    Words(time, style = MaterialTheme.typography.titleMedium, color = color)
}

fun Sky.icon(daylight: Boolean): ImageVector = when (this) {
    Sky.Clear -> if (daylight) Icons.Sun else Icons.Moon
    Sky.PartlyCloudy -> if (daylight) Icons.CloudSun else Icons.CloudMoon
    Sky.Cloudy -> Icons.Cloud
    Sky.Fog -> Icons.Fog
    Sky.Drizzle -> Icons.Drizzle
    Sky.Rain -> Icons.Rain
    Sky.Thunder -> Icons.Thunder
    Sky.Snow -> Icons.Snow
    Sky.Wind -> Icons.Wind
}

val Sky.color: Color get() = when (this) {
    Sky.Clear, Sky.PartlyCloudy -> Color(0xFFFFD166)
    Sky.Rain, Sky.Drizzle -> Color(0xFF7CC4FF)
    Sky.Thunder -> Color(0xFFB9A5FF)
    Sky.Snow -> Color(0xFFE3F4FF)
    Sky.Cloudy, Sky.Fog, Sky.Wind -> Color(0xFFC9D3DC)
}

@Composable
fun WeatherCard(weather: Weather, city: City, onCity: (City) -> Unit) {
    val links = LocalUriHandler.current
    val today = Clock.local(rememberNow(60_000).value).toLocalDate()
    val sky = skyFor(weather.current.conditionCode)
    val chance = weather.days.firstOrNull { it.day == today }?.precipitationChance?.let { (it * 100).roundToInt() } ?: 0
    Panel(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(sky.icon(weather.current.daylight), null, Modifier.size(44.dp), sky.color)
            Text("${weather.current.temperature.roundToInt()}°", style = MaterialTheme.typography.displayMedium)
            Column(Modifier.weight(1f)) {
                Text(skyWords(weather.current.conditionCode), style = MaterialTheme.typography.titleSmall, maxLines = 2)
                Text(if (chance > 0) "$chance% chance of rain" else "No rain today", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            CityPicker(city, onCity)
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for (day in weather.days.take(7)) Forecast(day, today)
        }
        // Apple asks for its name and this link wherever its weather is shown.
        if (weather.attribution.legal.startsWith("https://")) Text(
            "Weather by Apple",
            Modifier.padding(top = 12.dp).align(Alignment.End).clickable { runCatching { links.openUri(weather.attribution.legal) } },
            style = MaterialTheme.typography.labelSmall, color = Viola.faint,
        )
    }
}

@Composable
private fun Forecast(day: WeatherDay, today: LocalDate) {
    val date = day.day ?: return
    val isToday = date == today
    val name = if (isToday) "Today" else date.format(Clock.weekday)
    val sky = skyFor(day.conditionCode)
    Column(
        Modifier.semantics(mergeDescendants = true) { contentDescription = "$name, ${skyWords(day.conditionCode)}, ${day.temperatureMax.roundToInt()} to ${day.temperatureMin.roundToInt()} degrees" },
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        Text(name, style = MaterialTheme.typography.labelSmall, color = if (isToday) Viola.cream else Viola.quiet)
        Icon(sky.icon(true), null, Modifier.size(20.dp), sky.color)
        Text("${day.temperatureMax.roundToInt()}°", style = MaterialTheme.typography.labelMedium)
        Text("${day.temperatureMin.roundToInt()}°", style = MaterialTheme.typography.labelSmall, color = Viola.faint)
    }
}

@Composable
private fun CityPicker(city: City, onCity: (City) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(CircleShape).background(Viola.inset).clickable(onClickLabel = "Choose the city") { open = true }.padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            Text(city.name, style = MaterialTheme.typography.labelMedium)
            Icon(Icons.Down, null, Modifier.size(14.dp), Viola.quiet)
        }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium, containerColor = Color(0xFF26282B)) {
            for (one in City.entries) DropdownMenuItem({ Text(one.name) }, { open = false; onCity(one) }, trailingIcon = if (one == city) ({ Icon(Icons.Check, null, Modifier.size(18.dp), Viola.cream) }) else null)
        }
    }
}
