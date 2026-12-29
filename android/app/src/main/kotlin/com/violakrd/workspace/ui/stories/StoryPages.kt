package com.violakrd.workspace.ui.stories

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

/** Who watched, wrote and voted, with the person's other stories above it. */
@Composable
internal fun BoxScope.InsightsPage(watch: StoryWatch, owner: StoryPerson, story: Story, news: StoryNews, onAdd: () -> Unit, onDelete: () -> Unit, onSave: () -> Unit) {
    AnimatedVisibility(watch.page == StoryPage.Seen && owner.mine, Modifier.matchParentSize(), slideInVertically(tween(260)) { it }, slideOutVertically(tween(200)) { it }) {
        val pull = rememberPull(watch::closePage)
        Column(Modifier.offset { IntOffset(0, pull.offset.toInt()) }.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures {} }.statusBarsPadding()) {
            Thumbs(watch, owner, story, onAdd, Modifier.pulls(pull))
            Insights(story, news.of(story), news.error.takeIf { news.id == story.id }, Modifier.weight(1f).nestedScroll(pull), Modifier.pulls(pull), onSave.takeIf { story.status == StoryStatus.Ready && watch.saving == null }, onDelete.takeIf { story.canManage }, watch::closePage)
        }
    }
}

@Composable
private fun Thumbs(watch: StoryWatch, owner: StoryPerson, story: Story, onAdd: () -> Unit, modifier: Modifier) {
    val list = rememberLazyListState()
    val view = LocalView.current
    val width = LocalWindowInfo.current.containerDpSize.width
    LaunchedEffect(watch.at.story) { list.animateScrollToItem(watch.at.story) }
    LazyRow(modifier.height(176.dp).fillMaxWidth(), list, PaddingValues(horizontal = max(16.dp, width / 2 - 46.dp)), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(owner.stories, key = { _, it -> it.id }) { index, one ->
            val isOn = one.id == story.id
            SmallStory(
                one, one.poster?.let { LocalFileAddress.current("/clients-calendar/workspace/$it") },
                Modifier.animateItem().size(if (isOn) 86.dp else 64.dp, if (isOn) 152.dp else 114.dp).clip(RoundedCornerShape(if (isOn) 16.dp else 12.dp)).clickable(role = Role.Button) { view.tick(); watch.pick(index) }
                    .clearAndSetSemantics { contentDescription = "Story ${index + 1}, ${one.views} views"; selected = isOn; onClick { watch.pick(index); true } },
            )
        }
        if (watch.canAdd) item("add") {
            Box(Modifier.size(64.dp, 114.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1F1F23)).clickable(role = Role.Button) { view.tick(); onAdd() }.semantics { contentDescription = "Add a story" }, Alignment.Center) { Icon(Icons.Camera, null, Modifier.size(22.dp), Color.White) }
        }
    }
}

@Composable
internal fun Insights(story: Story, data: StoryActivity?, error: String?, modifier: Modifier, header: Modifier, onSave: (() -> Unit)?, onDelete: (() -> Unit)?, onClose: () -> Unit) {
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val now by rememberNow(30_000)
    fun past(at: String) = ago(parseWorkspaceTime(at), now).let { if (it == "now" || it.isEmpty()) it else "$it ago" }
    Column(modifier.fillMaxWidth().clip(shape).background(StoryGlass.sheet).border(1.dp, Color(0x24FFFFFF), shape)) {
        Column(header) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), Alignment.Center) { Box(Modifier.size(42.dp, 5.dp).clip(CircleShape).background(Color(0x40FFFFFF))) }
            Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Story insights", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                if (onSave != null) GlassIcon(Icons.Download, "Save to device", size = 20.dp, onClick = onSave)
                if (onDelete != null) GlassIcon(Icons.Trash, "Delete story", size = 20.dp, onClick = onDelete)
                GlassIcon(Icons.Close, "Close panel", size = 18.dp, onClick = onClose)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 30.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            item("counts") {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x0DFFFFFF)).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Count(Icons.Eye, data?.viewers?.size ?: story.views, "Views"); Count(Icons.Message, data?.replies?.size ?: story.replies, "Replies"); Count(Icons.Heart, data?.viewers?.count { it.emoji != null }, "Likes")
                }
            }
            if (error != null) item("error") { Text(error, Modifier.padding(top = 18.dp), color = Viola.late, style = MaterialTheme.typography.bodyMedium) }
            if (data == null) { if (error == null) item("waits") { Waiting() }; return@LazyColumn }
            for (sticker in story.extras?.stickers.orEmpty().filter { it.id != null }) {
                val answers = data.answers.filter { it.sticker == sticker.id }
                item("title-${sticker.id}") { Words(sticker.text.ifBlank { "Poll" }, Modifier.padding(top = 22.dp, bottom = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
                if (sticker.type == "poll") item("poll-${sticker.id}") { PollResult(sticker, answers) }
                else if (answers.isEmpty()) item("none-${sticker.id}") { Hint("No answers yet.") }
                else items(answers, key = { "answer-${it.key}" }) { PersonLine(it.avatar, it.name, it.body, ago(parseWorkspaceTime(it.at), now)) }
            }
            if (data.replies.isNotEmpty()) {
                item("replies") { Text("Replies", Modifier.padding(top = 22.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
                items(data.replies, key = { "reply-${it.key}" }) { PersonLine(it.avatar, it.name, it.body, past(it.at)) }
            }
            item("space") { Spacer(Modifier.height(14.dp)) }
            if (data.viewers.isEmpty()) item("nobody") { Hint("No views yet.") }
            items(data.viewers.sortedBy { it.emoji == null }, key = { "viewer-${it.id}" }) { PersonLine(it.avatar, it.name, null, past(it.at), it.emoji) }
        }
    }
}

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)

@Composable
private fun RowScope.Count(icon: ImageVector, count: Int?, name: String) = Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(15.dp), Color.White)
    Text("${count?.let { "%,d".format(java.util.Locale.ENGLISH, it) } ?: "–"} $name", style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp), maxLines = 1)
}

@Composable
private fun PersonLine(avatar: String?, name: String, words: String?, time: String, emoji: String? = null) = Column {
    Row(Modifier.semantics(mergeDescendants = true) {}.padding(vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box {
            Portrait(avatar, name, 48.dp)
            if (emoji != null) Text(emoji, Modifier.align(Alignment.BottomEnd).offset(5.dp, 4.dp), fontSize = with(LocalDensity.current) { 18.dp.toSp() })
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Words(name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), maxLines = 1)
            if (!words.isNullOrBlank()) Words(words, style = MaterialTheme.typography.bodyMedium)
        }
        Text(time, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = Viola.quiet)
    }
    HorizontalDivider(Modifier.padding(start = 62.dp), color = Color(0x1FFFFFFF))
}

@Composable
private fun PollResult(sticker: StoryExtras.Sticker, answers: List<StoryActivity.Answer>) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    sticker.options.forEachIndexed { index, option ->
        val voters = answers.filter { it.choice == index }
        val share = if (answers.isEmpty()) 0f else voters.size / answers.size.toFloat()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF24242A)).drawBehind { drawRect(Color(0xFF5B3DF5), size = size.copy(width = size.width * share)) }
                .semantics(mergeDescendants = true) {}.padding(horizontal = 13.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Words(option, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Faces(voters.map { it.name to it.avatar }, size = 24.dp)
            Text("${Math.round(share * 100)}%", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The songs are free to use as long as the artist is named and the source, with its licence, can be reached: the card opens it. */
@Composable
internal fun BoxScope.SongPage(watch: StoryWatch, story: Story, person: SignedIn) {
    val song = story.extras?.song
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var isSaved by remember(song?.id) { mutableStateOf(person.stories.saved?.any { it.id == song?.id } == true) }
    var problem by remember(song?.id) { mutableStateOf<String?>(null) }
    val shown = watch.page == StoryPage.Song && song != null
    LaunchedEffect(shown, song?.id) { if (shown && watch.can.post) person.stories.songs(null)?.let { list -> isSaved = list.any { it.id == song!!.id } } }
    StorySheet(shown, "Song", watch::closePage) {
        if (song == null) return@StorySheet
        SongCard(song, isSaved, problem, watch.can.post, { song.page?.let { openOutside(context, it) } }) {
            val next = !isSaved; isSaved = next; problem = null
            scope.launch { person.stories.keep(song.id, next)?.let { isSaved = !next; problem = it } }
        }
    }
}

@Composable
internal fun ColumnScope.SongCard(song: StoryExtras.Song, isSaved: Boolean, problem: String?, canSave: Boolean, onOpen: () -> Unit, onSave: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x14FFFFFF)).clickable(enabled = song.page != null, role = Role.Button, onClickLabel = "Open the song's page", onClick = onOpen).semantics(mergeDescendants = true) {}.padding(8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        SongCover(if (song.cover) song.id else null, 56.dp)
        Column(Modifier.weight(1f)) {
            Words(song.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), maxLines = 1)
            Words(song.artist, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = Viola.quiet, maxLines = 1)
            if (song.license != null) Text("Licence: ${song.license}", style = MaterialTheme.typography.bodySmall, color = Viola.faint, maxLines = 1)
        }
        if (song.page != null) Icon(Icons.Outside, null, Modifier.padding(end = 8.dp).size(18.dp), Viola.quiet)
    }
    if (canSave) Row(
        Modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(Color(0x14FFFFFF)).border(1.dp, Color(0x2EFFFFFF), CircleShape).clickable(role = Role.Checkbox, onClick = onSave), Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        Icon(if (isSaved) Icons.Check else Icons.Bookmark, null, Modifier.size(19.dp), if (isSaved) Viola.cream else Color.White)
        Text(if (isSaved) "Saved in your collection" else "Save to collection", style = MaterialTheme.typography.labelLarge, color = if (isSaved) Viola.cream else Color.White)
    }
    if (problem != null) Text(problem, color = Viola.late, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun SongCover(song: Int?, size: Dp, modifier: Modifier = Modifier, image: String? = null) = Box(modifier.size(size).clip(RoundedCornerShape(12.dp)).background(Color(0xFF3A3A40)), Alignment.Center) {
    Icon(Icons.Music, null, Modifier.size(size * .4f), Viola.cream)
    val address = image ?: song?.let { "/clients-calendar/workspace/stories/music/$it/cover" }
    if (address != null) AsyncImage(LocalFileAddress.current(address), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

@Composable
internal fun BoxScope.AnswerPage(watch: StoryWatch) {
    val shown = watch.page == StoryPage.Answer
    StorySheet(shown, watch.asked?.text.orEmpty(), watch::closePage) {
        var text by remember(watch.asked?.id) { mutableStateOf("") }
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(280); runCatching { field.requestFocus() } }
        fun send() { if (text.isNotBlank()) watch.write(text) }
        LineInput(text, { text = it }, "Type something…", "Your answer", Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x17FFFFFF)).focusRequester(field), 300, ImeAction.Send, ::send)
        MainButton("Send", Modifier.fillMaxWidth(), enabled = text.isNotBlank(), onClick = ::send)
    }
}

/** Where a place on a story is. */
@Composable
internal fun BoxScope.PlacePage(watch: StoryWatch, person: SignedIn) {
    val place = watch.asked?.takeIf { it.type == "place" && it.lat != null && it.lng != null }
    val context = LocalContext.current
    StorySheet(watch.page == StoryPage.Place && place != null, place?.text.orEmpty(), watch::closePage) {
        if (place == null) return@StorySheet
        val map = remember(place) { MapSpot(place.lat!!, place.lng!!, 15f) }
        PlaceMap(map, moves = false, client = person.graph.tiles, words = "Map of ${place.text}")
        MainButton("Open in Google Maps", Modifier.fillMaxWidth()) { openOutside(context, "https://www.google.com/maps/search/?api=1&query=${place.lat},${place.lng}") }
    }
}

/** Shares the lists of songs between the screens. Null when the server could not say. */
internal suspend fun <T> quietly(work: suspend () -> T): T? = try { work() } catch (_: IOException) { null }
