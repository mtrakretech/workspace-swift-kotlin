package com.violakrd.workspace.ui.home

import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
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
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) {
        Panel(Modifier.weight(1f).fillMaxHeight().heightIn(min = 190.dp), shape = cardShape, padding = PaddingValues(12.dp), snow = 0) { Current(weather, failed, city, now, today, onCity) }
        Panel(Modifier.weight(1f).fillMaxHeight().heightIn(min = 190.dp), shape = cardShape, padding = PaddingValues(12.dp), snow = 1) { Week(weather, failed, city, today) }
    }
}

@Composable
private fun ColumnScope.Current(weather: Weather?, failed: Boolean, city: City, now: Instant, today: LocalDate, onCity: (City) -> Unit) {
    if (weather == null) Text(if (failed) "Weather unavailable. Retrying automatically." else "Loading weather…", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
    else {
        val sky = skyFor(weather.current.conditionCode)
        val chance = weather.days.firstOrNull { it.day == today }?.precipitationChance?.let { (it * 100).roundToInt() }
        SkyIcon(sky, 56.dp, weather.current.daylight)
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${weather.current.temperature.roundToInt()}", style = MaterialTheme.typography.displaySmall.copy(fontSize = 38.sp, lineHeight = 44.sp))
            Text("°C", Modifier.padding(top = 7.dp), style = MaterialTheme.typography.labelMedium)
        }
        Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(5.dp)) {
            SkyIcon(sky, 15.dp, weather.current.daylight)
            Text(
                weatherWords(weather.current.conditionCode) + if (chance != null) " · $chance% chance of precipitation today" else "",
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp), color = Color(0xFFC9C9CC),
            )
        }
    }
    Spacer(Modifier.weight(1f).heightIn(min = 10.dp))
    CityPicker(city, onCity)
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
private fun ColumnScope.Week(weather: Weather?, failed: Boolean, city: City, today: LocalDate) {
    val links = LocalUriHandler.current
    Text("${city.name} Weekly Weather", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    if (weather == null) {
        Text(if (failed) "Forecast unavailable." else "Loading forecast…", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        return
    }
    Column(Modifier.weight(1f).padding(top = 6.dp), Arrangement.SpaceBetween) {
        for (date in weatherWeek(today)) WeekDay(date, date == today, weather)
    }
    // Apple asks for its name and this link wherever its weather is shown.
    if (weather.attribution.legal.startsWith("https://")) Text(
        "Weather by Apple",
        Modifier.align(Alignment.End).clickable { runCatching { links.openUri(weather.attribution.legal) } }.padding(top = 5.dp),
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 12.sp), color = Viola.faint,
    )
}

@Composable
private fun WeekDay(date: LocalDate, isToday: Boolean, weather: Weather) {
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
        else SkyIcon(skyFor(code), 24.dp, !isToday || weather.current.daylight)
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
private fun CityPicker(city: City, onCity: (City) -> Unit) {
    var open by remember { mutableStateOf(false) }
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
            }
        }
    }
}

/** The website's drawn sky. */
@Composable
fun SkyIcon(sky: Sky, size: Dp, daylight: Boolean = true) {
    if (sky == Sky.Wind) Icon(Icons.Wind, null, Modifier.size(size), Color(0xFFC9D3DC))
    else Image(SkyPictures.of(sky, daylight), null, Modifier.size(size))
}

private object SkyPictures {
    private const val cloud = "M14 37a9 9 0 0 1-1.2-17.9A12 12 0 0 1 36 17.5 9.8 9.8 0 0 1 35 37Z"
    private val made = mutableMapOf<Pair<Sky, Boolean>, ImageVector>()

    fun of(sky: Sky, daylight: Boolean): ImageVector = made.getOrPut(sky to daylight) { build(sky, daylight) }

    private fun build(sky: Sky, daylight: Boolean) = ImageVector.Builder("Sky$sky$daylight", 48.dp, 48.dp, 48f, 48f).apply {
        when (sky) {
            Sky.Clear -> if (daylight) sun(24f, 24f, 10f) else fill("M22 8a16.5 16.5 0 1 0 18 22A14 14 0 0 1 22 8Z", SolidColor(Color(0xFFE5EDF7)))
            Sky.PartlyCloudy -> if (daylight) { sun(18f, 17f, 7.5f); cloud(8.5f, 10f, 0.86f) } else cloud()
            Sky.Cloudy, Sky.Wind -> cloud()
            Sky.Drizzle, Sky.Rain -> { for (x in listOf(15f, 24.5f, 34f)) line("M$x 34l-1.5 5", 0xFF58B4FF, 2.6f); cloud(y = -5f, dark = true) }
            Sky.Thunder -> {
                for (x in listOf(14f, 35f)) line("M$x 34l-1.5 5", 0xFF58B4FF, 2.6f)
                cloud(y = -5f, dark = true)
                fill("m26 25-7 10.5h5L21.5 45l9-12.5H25l3.5-7.5Z", SolidColor(Color(0xFFFFD34D)))
            }
            Sky.Snow -> { for (x in listOf(15f, 24.5f, 34f)) line("M$x 34v5.2m-2.25-3.9l4.5 2.6m0-2.6l-4.5 2.6", 0xFFD8F0FF, 1.7f); cloud(y = -5f) }
            Sky.Fog -> { line("M10 37h24M16 42.5h22", 0xFFB8CBD6, 2.4f); cloud(y = -5f) }
        }
    }.build()

    private fun ImageVector.Builder.fill(path: String, brush: Brush) = addPath(addPathNodes(path), fill = brush)
    private fun ImageVector.Builder.line(path: String, color: Long, width: Float) =
        addPath(addPathNodes(path), stroke = SolidColor(Color(color)), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)

    private fun ImageVector.Builder.cloud(x: Float = 0f, y: Float = 0f, scale: Float = 1f, dark: Boolean = false) {
        addGroup(translationX = x, translationY = y, scaleX = scale, scaleY = scale)
        fill(cloud, Brush.verticalGradient(if (dark) listOf(Color(0xFFB3C0CE), Color(0xFF65778B)) else listOf(Color(0xFFF5F9FC), Color(0xFFA9BBCA)), 10f, 37f))
        clearGroup()
    }

    private fun ImageVector.Builder.sun(x: Float, y: Float, radius: Float) {
        for (turn in 0..315 step 45) {
            addGroup(rotate = turn.toFloat(), translationX = x, translationY = y)
            line("M0 ${-radius - 4}v-3.6", 0xFFFFC53D, 2.6f)
            clearGroup()
        }
        addGroup(translationX = x, translationY = y)
        fill("M${-radius} 0a$radius $radius 0 1 0 ${2 * radius} 0a$radius $radius 0 1 0 ${-2 * radius} 0Z", Brush.verticalGradient(listOf(Color(0xFFFFDF70), Color(0xFFFFAD1F)), -radius, radius))
        clearGroup()
    }
}
