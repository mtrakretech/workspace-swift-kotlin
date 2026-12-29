package com.violakrd.workspace.ui.stories

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.location.LocationManagerCompat
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.MainButton
import com.violakrd.workspace.ui.parts.Portrait
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.planning.DayRow
import com.violakrd.workspace.ui.planning.TimeRow
import com.violakrd.workspace.ui.theme.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.coroutines.resume

private val emojis = "❤️ 🔥 😂 😍 🥰 😎 🤩 🥳 😅 😮 😢 😡 👏 🙌 👍 🙏 💪 🤝 👀 🎉 🎂 🎁 ✨ ⭐ 💯 ✅ ❌ ⚡ 💡 📸 🎬 🎨 ✏️ 📌 📅 ⏰ ☕ 🍕 🍔 🍰 🌹 🌸 🌙 ☀️ 🌧️ ❄️ 🎄 🚗 ✈️ 🏆 ⚽ 🎶 💜 💛 💚 🖤".split(' ')
private val moveNames = listOf("Still", "Beat", "Bounce", "Spin", "Shake", "Float", "Swing")

internal enum class StickerPage(val title: String, val type: String = "") {
    All("Stickers"), Mention("Mention", "mention"), Poll("Poll", "poll"), Question("Question", "question"), Countdown("Countdown", "countdown"), Weather("Weather", "weather"), Place("Location", "place"), Link("Link", "link");
    companion object { fun of(type: String?) = entries.firstOrNull { it.type.isNotEmpty() && it.type == type } ?: All }
}

/** Widgets, badges and emojis; also changes a poll, question, countdown, place or link that is on the story. */
@Composable
internal fun BoxScope.StickerTray(shown: Boolean, person: SignedIn, people: List<StoryMember>?, edit: StoryExtras.Sticker?, isFull: Boolean, onAdd: (StoryExtras.Sticker) -> Unit, onClose: () -> Unit) {
    var page by remember(shown) { mutableStateOf(StickerPage.of(edit?.type)) }
    androidx.activity.compose.BackHandler(shown && edit == null && page != StickerPage.All) { page = StickerPage.All }
    StorySheet(shown, page.title, onClose, full = page == StickerPage.All, back = PaneGround, actions = {
        if (edit == null && page != StickerPage.All) GlassIcon(Icons.Back, "Back to widgets", size = 20.dp) { page = StickerPage.All }
    }) {
        if (isFull && edit == null) Text("This story already has ${StoryLimits.STICKERS} stickers. Remove one first.", style = MaterialTheme.typography.bodyMedium, color = Viola.late)
        else StickerPages(page, { page = it }, person, people, edit, onAdd)
    }
}

@Composable
internal fun ColumnScope.StickerPages(page: StickerPage, onPage: (StickerPage) -> Unit, person: SignedIn?, people: List<StoryMember>?, edit: StoryExtras.Sticker?, onAdd: (StoryExtras.Sticker) -> Unit) {
    val view = LocalView.current
    fun add(type: String, text: String, more: StoryExtras.Sticker.() -> StoryExtras.Sticker = { this }) {
        view.tick()
        onAdd((edit ?: StoryExtras.Sticker(x = 50f, y = 38f, size = StoryLimits.firstSize(type))).copy(type = type, text = text).more())
    }
    when (page) {
        StickerPage.All -> Everything(onPage, ::add)
        StickerPage.Mention -> {
            Hint("They get a notification and can open this story.")
            PeopleList(people) { add("mention", it.name) { copy(user = it.id) } }
        }
        StickerPage.Poll -> PollForm(edit) { text, options -> add("poll", text) { copy(options = options) } }
        StickerPage.Question -> {
            var text by remember { mutableStateOf(edit?.text.orEmpty()) }
            fun done() = add("question", text.trim().ifEmpty { "Ask me a question" })
            PaneInput(text, { text = it }, "Ask me a question", words = "Question", onDone = ::done)
            MainButton("Done", Modifier.fillMaxWidth(), onClick = ::done)
        }
        StickerPage.Countdown -> CountdownForm(edit) { text, until -> add("countdown", text) { copy(until = until.toString()) } }
        StickerPage.Weather -> WeatherForm(person) { city, temp, icon -> add("weather", city) { copy(temp = temp, icon = icon) } }
        StickerPage.Place -> if (person != null) PlaceForm(person, edit) { name, lat, lng -> add("place", name) { copy(lat = lat, lng = lng) } }
        StickerPage.Link -> LinkForm(edit) { text, url -> add("link", text) { copy(url = url) } }
    }
}

@Composable
private fun Everything(onPage: (StickerPage) -> Unit, add: (String, String, StoryExtras.Sticker.() -> StoryExtras.Sticker) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var query by remember(tab) { mutableStateOf("") }
    Segments(listOf("Widgets", "Stickers", "Emojis"), tab) { tab = it }
    fun fits(name: String) = query.trim().lowercase() in name.lowercase()
    if (tab < 2) FindLine(query, { query = it }, if (tab == 0) "Search widgets…" else "Search stickers…", Modifier.fillMaxWidth())
    when (tab) {
        0 -> {
            val time = remember { LocalTime.now().let { "%02d:%02d".format(Locale.ROOT, it.hour, it.minute) } }
            val tiles = listOf(
                Triple("Location", Icons.Pin) { onPage(StickerPage.Place) }, Triple("Mention", Icons.At) { onPage(StickerPage.Mention) }, Triple("Poll", Icons.Chart) { onPage(StickerPage.Poll) },
                Triple("Questions", Icons.Ask) { onPage(StickerPage.Question) }, Triple("Countdown", Icons.Hourglass) { onPage(StickerPage.Countdown) }, Triple("Link", Icons.Link) { onPage(StickerPage.Link) },
                Triple("Weather", Icons.CloudSun) { onPage(StickerPage.Weather) }, Triple("Today", Icons.Calendar) { add("date", LocalDate.now(WorkspaceZone).toString()) { this } }, Triple("Time $time", Icons.Clock) { add("time", time) { this } },
            ).filter { fits(it.first) }
            if (tiles.isEmpty()) Hint("Nothing found. Try another word.") else Tiles(tiles)
        }
        1 -> {
            val shown = badges.filter { fits(it.text) }
            if (shown.isEmpty()) Hint("Nothing found. Try another word.")
            for (row in shown.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (badge in row) Box(
                    Modifier.weight(1f).height(76.dp).pane(RoundedCornerShape(20.dp)).clickable(role = Role.Button) { add("badge", badge.text) { copy(look = badge.look, move = badge.move) } }.semantics { contentDescription = "Add ${badge.text}" }, Alignment.Center,
                ) { StickerLook(StoryExtras.Sticker("badge", badge.text, look = badge.look, move = badge.move), if (badge.text.length > 12) 10.dp else 14.dp) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        else -> {
            var move by remember { mutableIntStateOf(1) }
            val name = (listOf<String?>(null) + StoryLimits.moves)[move]
            Text("Emojis move like this · tap one on the story to change it", style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            Pills(moveNames, move) { move = it }
            val letter = with(LocalDensity.current) { 32.dp.toSp() }
            Column {
                for ((at, row) in emojis.chunked(7).withIndex()) Row {
                    for (emoji in row) Box(Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { add("emoji", emoji) { copy(move = name) } }.semantics { contentDescription = "Add $emoji" }, Alignment.Center) {
                        // Only the first row shows the movement; all of them would be a lot to look at.
                        Moving(name.takeIf { at == 0 }, 32.dp) { Text(emoji, fontSize = letter) }
                    }
                }
            }
            var typed by remember { mutableStateOf("") }
            fun other() { if (typed.isNotBlank()) add("emoji", typed.trim()) { copy(move = name) } }
            PaneInput(typed, { typed = it }, "Any other emoji", most = 16, onDone = ::other) { GlassButton("Add", isOn = typed.isNotBlank(), onClick = ::other) }
        }
    }
}

@Composable
private fun PeopleList(people: List<StoryMember>?, onPick: (StoryMember) -> Unit) {
    var query by remember { mutableStateOf("") }
    FindLine(query, { query = it }, "Search", Modifier.fillMaxWidth())
    val shown = StoryNames.match(people.orEmpty(), query)
    if (shown.isEmpty()) Hint(if (people != null) "No matches." else "Loading people…")
    Column { for (one in shown) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { onPick(one) }.padding(6.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Portrait(one.avatar, one.name, 40.dp); Words(one.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1) } }
}

@Composable
private fun PollForm(edit: StoryExtras.Sticker?, onDone: (String, List<String>) -> Unit) {
    var text by remember { mutableStateOf(edit?.text.orEmpty()) }
    val options = remember { mutableStateListOf<String>().apply { addAll(edit?.options.orEmpty().ifEmpty { listOf("", "") }) } }
    val chosen = options.map { it.trim() }.filter { it.isNotEmpty() }
    PaneInput(text, { text = it }, "Ask a question (optional)", words = "Question", action = ImeAction.Next)
    options.forEachIndexed { index, option -> PaneInput(option, { options[index] = it }, "Option ${index + 1}", most = 40, action = if (index == options.lastIndex) ImeAction.Done else ImeAction.Next) }
    if (options.size < 4) Row(Modifier.clip(CircleShape).clickable(role = Role.Button) { options += "" }.heightIn(min = 44.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(Icons.Plus, null, Modifier.size(16.dp), Viola.cream); Text("Add an option", style = MaterialTheme.typography.labelLarge, color = Viola.cream)
    }
    MainButton("Done", Modifier.fillMaxWidth(), enabled = chosen.size > 1) { onDone(text.trim(), chosen) }
}

@Composable
private fun CountdownForm(edit: StoryExtras.Sticker?, onDone: (String, Instant) -> Unit) {
    var text by remember { mutableStateOf(edit?.text.orEmpty()) }
    val zone = ZoneId.systemDefault()
    var until by remember { mutableStateOf(parseWorkspaceTime(edit?.until)?.atZone(zone)?.toLocalDateTime() ?: LocalDateTime.now().plusHours(25).truncatedTo(ChronoUnit.HOURS)) }
    var wrong by remember { mutableStateOf(false) }
    PaneInput(text, { text = it }, "What are you waiting for?", words = "Countdown name", most = 60)
    Column(Modifier.pane(RoundedCornerShape(16.dp))) {
        DayRow("Day", until.toLocalDate()) { until = LocalDateTime.of(it, until.toLocalTime()); wrong = false }
        TimeRow("Time", until.toLocalTime()) { until = LocalDateTime.of(until.toLocalDate(), it); wrong = false }
    }
    if (wrong) Problem("Choose a time that is still to come.")
    MainButton("Done", Modifier.fillMaxWidth()) { val moment = until.atZone(zone).toInstant(); if (moment.isAfter(Instant.now())) onDone(text.trim(), moment) else wrong = true }
}

@Composable
private fun LinkForm(edit: StoryExtras.Sticker?, onDone: (String, String) -> Unit) {
    var address by remember { mutableStateOf(edit?.url.orEmpty()) }
    var text by remember { mutableStateOf(edit?.text.orEmpty()) }
    var wrong by remember { mutableStateOf(false) }
    fun done() {
        val url = StoryLimits.webAddress(address)
        if (url == null) wrong = true else onDone(text.trim().ifEmpty { java.net.URI(url).host.removePrefix("www.").take(60) }, url)
    }
    PaneInput(address, { address = it; wrong = false }, "Web address", most = 500, action = ImeAction.Next)
    PaneInput(text, { text = it }, "Words on the sticker (optional)", words = "Words on the sticker", most = 60, onDone = ::done)
    if (wrong) Problem("This is not a web address. Example: violakrd.com")
    MainButton("Done", Modifier.fillMaxWidth(), enabled = address.isNotBlank(), onClick = ::done)
}

internal fun skyEmoji(code: String, isDay: Boolean): String = listOf(
    "Thunder|Storm|Hail" to "⛈️", "Snow|Flurr|Blizzard|Sleet|Wintry" to "❄️", "Rain|Drizzle|Shower" to "🌧️", "Fog|Haze|Smok|Dust" to "🌫️", "Wind|Breez" to "💨", "Partly|MostlyClear" to "🌤️", "Cloud" to "☁️",
).firstOrNull { Regex(it.first).containsMatchIn(code) }?.second ?: if (isDay) "☀️" else "🌙"

@Composable
private fun WeatherForm(person: SignedIn?, onDone: (String, Int, String) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<City?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Hint("Choose the city. The story keeps the weather of this moment.")
    Tiles(City.entries.map { city ->
        Triple(if (busy == city) "Loading…" else city.name, null) {
            busy = city; error = null
            scope.launch {
                try { val now = person!!.workspace.weather(city).current; onDone(city.name, Math.round(now.temperature).toInt(), skyEmoji(now.conditionCode, now.daylight)) }
                catch (problem: IOException) { error = problem.message ?: "The weather is not available now. Please try again later." }
                busy = null
            }
        }
    }, isOn = busy == null)
    Problem(error)
}

// Places

private class NoPosition : IOException("Your position is not available. Allow location, or move the map.")

@SuppressLint("MissingPermission")
private suspend fun Context.position(): Location {
    val manager = getSystemService(LocationManager::class.java)
    val sources = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        .filter { it != LocationManager.GPS_PROVIDER || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED }
    sources.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }?.takeIf { System.currentTimeMillis() - it.time < 60_000 }?.let { return it }
    // The network knows a place inside a building, where satellites are not seen.
    for (source in sources.asReversed()) withTimeoutOrNull(12_000) {
        suspendCancellableCoroutine { next ->
            val stop = android.os.CancellationSignal()
            next.invokeOnCancellation { stop.cancel() }
            LocationManagerCompat.getCurrentLocation(manager, source, stop, mainExecutor) { if (next.isActive) next.resume(it) }
        }
    }?.let { return it }
    throw NoPosition()
}

/** Move the map under the pin, or search. The name on the story can be anything. */
@Composable
private fun PlaceForm(person: SignedIn, edit: StoryExtras.Sticker?, onDone: (String, Double, Double) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val settings = person.graph.settings
    val map = remember {
        val last = settings.storyPlace
        if (edit?.lat != null && edit.lng != null) MapSpot(edit.lat!!, edit.lng!!, 16f) else if (last != null) MapSpot(last.first, last.second, 14f) else MapSpot(36.1911, 44.0092, 13f)
    }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<StoryPlace>?>(null) }
    var name by remember { mutableStateOf(edit?.text.orEmpty()) }
    // A name from the search belongs to that point only; one that was typed stays.
    var isTyped by remember { mutableStateOf(edit != null) }
    var busy by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(what: String, work: suspend () -> Unit) {
        if (busy.isNotEmpty()) return
        busy = what; error = null
        scope.launch { try { work() } catch (problem: IOException) { error = problem.message.orEmpty() } finally { busy = "" } }
    }
    fun search() { if (query.trim().length > 1) run("search") { found = person.workspace.storyPlaces(query) } }
    fun locate() = run("locate") { val at = context.position(); view.tick(); if (!isTyped) name = ""; map.go(at.latitude, at.longitude, 17f) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers -> if (answers.values.any { it }) locate() else error = NoPosition().message }

    FindLine(query, { query = it }, "Search for a place", Modifier.fillMaxWidth(), ::search)
    found?.let { places ->
        if (places.isEmpty()) Hint("Nothing found. Try another name, or move the map.")
        else Column(Modifier.pane(RoundedCornerShape(16.dp))) {
            for (place in places) Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { view.tick(); found = null; isTyped = false; name = place.name.take(60); map.go(place.lat, place.lng, 16f) }.padding(14.dp, 9.dp)) {
                Words(place.name, style = MaterialTheme.typography.titleSmall, maxLines = 1); Words(place.about, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
            }
        }
    }
    PlaceMap(map, moves = true, client = person.graph.tiles, words = "Map", onMoved = { if (!isTyped) name = "" }) {
        Box(
            Modifier.align(Alignment.BottomStart).padding(10.dp).size(46.dp).clip(CircleShape).background(Color(0xF0161616)).clickable(enabled = busy.isEmpty(), role = Role.Button) {
                if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate()
                else ask.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }.semantics { contentDescription = "My position" }, Alignment.Center,
        ) { Icon(Icons.Locate, null, Modifier.size(22.dp), Color.White) }
    }
    PaneInput(name, { isTyped = it.isNotEmpty(); name = it }, "Name on the story (or leave empty)", words = "Place name", most = 60)
    Problem(error)
    MainButton(when (busy) { "name" -> "Finding the name…"; "locate" -> "Finding you…"; else -> "Add this place" }, Modifier.fillMaxWidth(), enabled = busy.isEmpty()) {
        run("name") {
            val lat = Math.round(map.lat * 100_000) / 100_000.0; val lng = Math.round(map.lng * 100_000) / 100_000.0
            val label = name.trim().ifEmpty { person.workspace.storyPlaces(lat, lng).firstOrNull()?.name.orEmpty() }
            if (label.isEmpty()) throw IOException("This point has no name. Type one.")
            settings.storyPlace = lat to lng
            onDone(label.take(60), lat, lng)
        }
    }
}
