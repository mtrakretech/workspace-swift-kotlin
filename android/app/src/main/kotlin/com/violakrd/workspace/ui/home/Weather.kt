package com.violakrd.workspace.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.parts.Clock
import com.violakrd.workspace.ui.parts.Panel
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val cardShape = RoundedCornerShape(18.dp)
private val dateForm = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** Two cards side by side: the weather now, and the week from Saturday to Friday. */
@Composable
fun WeatherCards(weather: Weather?, failed: Boolean, city: City, now: Instant, onCity: (City) -> Unit) {
    val today = Clock.local(now).toLocalDate()
    val (clock, seen) = com.violakrd.workspace.ui.parts.rememberClock()
    Row(seen.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) {
        Panel(Modifier.weight(1f).fillMaxHeight().heightIn(min = 190.dp), shape = cardShape, padding = PaddingValues(12.dp)) { Current(weather, failed, city, now, clock, onCity) }
        Panel(Modifier.weight(1f).fillMaxHeight().heightIn(min = 190.dp), shape = cardShape, padding = PaddingValues(12.dp)) { Week(weather, failed, city, today, clock) }
    }
}

@Composable
private fun ColumnScope.Current(weather: Weather?, failed: Boolean, city: City, now: Instant, clock: State<Float?>, onCity: (City) -> Unit) {
    if (weather == null) Text(if (failed) "Weather unavailable. Retrying automatically." else "Loading weather…", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    else {
        val sky = skyFor(weather.current.conditionCode)
        Box(Modifier.semantics { contentDescription = weatherWords(weather.current.conditionCode) }) { SkyIcon(sky, 60.dp, weather.current.daylight, clock, drift = 1.6f) }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${weather.current.temperature.roundToInt()}", style = MaterialTheme.typography.displaySmall.copy(fontSize = 38.sp, lineHeight = 44.sp))
            Text("°C", Modifier.padding(top = 7.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
    Spacer(Modifier.weight(1f).heightIn(min = 10.dp))
    CityPicker(city, weather, onCity)
    val here = Clock.local(now)
    Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        Icon(Icons.Calendar, null, Modifier.size(15.dp), Viola.quiet)
        Text(
            buildAnnotatedString {
                append(here.format(dateForm))
                append(" ")
                withStyle(SpanStyle(color = Viola.text, fontWeight = FontWeight.Bold)) { append(here.format(Clock.time).replace(' ', '\u00A0')) }
            },
            style = MaterialTheme.typography.labelSmall, color = Color(0xFFC9C9CC),
        )
    }
}

@Composable
private fun ColumnScope.Week(weather: Weather?, failed: Boolean, city: City, today: LocalDate, clock: State<Float?>) {
    Text("${city.name} Weekly Weather", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    if (weather == null) {
        Text(if (failed) "Forecast unavailable." else "Loading forecast…", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        return
    }
    Column(Modifier.weight(1f).padding(top = 6.dp), Arrangement.SpaceBetween) {
        for (date in weatherWeek(today)) WeekDay(date, date == today, weather, clock)
    }
}

@Composable
private fun WeekDay(date: LocalDate, isToday: Boolean, weather: Weather, clock: State<Float?>) {
    val day = weather.days.firstOrNull { it.day == date }
    val name = if (isToday) "Today" else date.format(Clock.weekday)
    // Today shows what the sky is now, as the big card does.
    val code = if (isToday) weather.current.conditionCode else day?.conditionCode
    val small = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 24.dp).clearAndSetSemantics {
            contentDescription = if (day == null) "$name, weather unavailable"
            else "$name, ${weatherWords(code.orEmpty())}, high ${day.temperatureMax.roundToInt()}, low ${day.temperatureMin.roundToInt()}"
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f), style = small, color = if (isToday) Viola.cream else Color(0xFFC9C9CC), fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        if (day == null || code == null) Text("—", Modifier.width(24.dp), style = small, color = Viola.faint, textAlign = TextAlign.Center)
        else SkyIcon(skyFor(code), 24.dp, !isToday || weather.current.daylight, clock)
        Text(
            if (day == null) buildAnnotatedString { append("—") } else buildAnnotatedString {
                append("${day.temperatureMax.roundToInt()}° ")
                withStyle(SpanStyle(color = Viola.faint, fontSize = 8.sp)) { append("${day.temperatureMin.roundToInt()}°") }
            },
            Modifier.weight(1f), style = small, textAlign = TextAlign.End, maxLines = 1,
        )
    }
}

@Composable
private fun CityPicker(city: City, weather: Weather?, onCity: (City) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val links = LocalUriHandler.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(Icons.Pin, null, Modifier.size(15.dp), Viola.quiet)
        Box {
            Row(
                Modifier.clip(CircleShape).background(Color(0x0FFFFFFF)).border(1.dp, Color(0x1FFFFFFF), CircleShape)
                    .clickable(onClickLabel = "Choose the city") { open = true }.padding(start = 11.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
            ) {
                Text(city.name, style = MaterialTheme.typography.labelMedium)
                Icon(Icons.Down, null, Modifier.size(14.dp), Viola.quiet)
            }
            DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium, containerColor = Color(0xFF26282B)) {
                for (one in City.entries) DropdownMenuItem(
                    { Text(one.name) }, { open = false; onCity(one) },
                    leadingIcon = { Icon(Icons.Pin, null, Modifier.size(16.dp)) },
                    trailingIcon = if (one == city) ({ Icon(Icons.Check, null, Modifier.size(18.dp), Viola.cream) }) else null,
                )
                // Apple asks for its name and this link where its weather is used.
                val source = weather?.attribution?.legal?.takeIf { it.startsWith("https://") }
                if (source != null) Text(
                    "Weather data: Apple Weather", Modifier.fillMaxWidth().clickable { runCatching { links.openUri(source) } }.padding(horizontal = 12.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.labelSmall, color = Viola.quiet,
                )
            }
        }
    }
}
