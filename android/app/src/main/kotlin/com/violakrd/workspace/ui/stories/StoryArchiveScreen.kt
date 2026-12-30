package com.violakrd.workspace.ui.stories

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.Quiet
import com.violakrd.workspace.ui.parts.RoundButton
import com.violakrd.workspace.ui.parts.Waiting
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.underHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** One's own stories that have left Home: as a list, and by month. */
@Stable
class StoryArchive(private val person: SignedIn) {
    private var feed by mutableStateOf<StoryFeed?>(null)
    private var list by mutableStateOf<List<Story>?>(null)
    private val months = mutableStateMapOf<YearMonth, List<Story>>()
    private val gone get() = person.stories.deleted
    val stories: List<Story>? get() = list?.filter { it.id !in gone }
    var more by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set
    private var isLoading = false
    fun of(month: YearMonth): List<Story>? = months[month]?.filter { it.id !in gone }

    fun load(next: Boolean = false) {
        if (isLoading) return
        isLoading = true; error = null
        ask({ isLoading = false }) {
            val page = person.workspace.storyArchive(before = if (next) list?.lastOrNull()?.id else null)
            feed = page.feed; more = page.more
            list = if (next) (list.orEmpty() + page.stories).distinctBy { it.id } else page.stories
        }
    }

    fun load(month: YearMonth) {
        if (month in months) return
        error = null
        ask { val page = person.workspace.storyArchive(month = month); feed = page.feed; months[month] = page.stories }
    }

    private fun ask(after: () -> Unit = {}, work: suspend () -> Unit) {
        person.scope.launch { try { work() } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (problem: IOException) { error = problem.message.orEmpty() } finally { after() } }
    }

    fun open(stories: List<Story>, story: Story) { person.stories.watch(archiveFeed(feed ?: return, stories), feed!!.me.id, story.id, isArchive = true) }
}

private val Story.day: LocalDate get() = created?.atZone(WorkspaceZone)?.toLocalDate() ?: LocalDate.EPOCH

/** One day after another, like one person after another on Home. */
internal fun archiveFeed(feed: StoryFeed, stories: List<Story>): StoryFeed = feed.copy(
    people = stories.sortedWith(compareBy({ it.createdRaw }, { it.id })).groupBy { it.day }.values.map { day -> StoryPerson(feed.me.id, feed.me.name, feed.me.avatar, mine = true, stories = day.map { it.copy(seen = true) }) },
)

@Composable
fun StoryArchiveScreen(person: SignedIn, onBack: () -> Unit) = StoryPages(person, false, onBack)

/** The archive and the settings are one page. Whoever has both chooses at its top. */
@Composable
fun StoryPages(person: SignedIn, startsWithSettings: Boolean, onBack: () -> Unit) {
    val hasBoth = person.access.canOpen(Area.StoryArchive) && person.access.canOpen(Area.StorySettings)
    var isSettings by rememberSaveable { mutableStateOf(startsWithSettings) }
    val chooser: @Composable () -> Unit = { if (hasBoth) StoryChooser(isSettings) { isSettings = it } }
    if (isSettings) SettingsPage(person, chooser, onBack) else ArchivePage(person, chooser, onBack)
}

@Composable
internal fun StoryChooser(isSettings: Boolean, onChoose: (Boolean) -> Unit) = Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(CircleShape).background(Color(0xFF1B1C1E)).padding(4.dp)) {
    val view = LocalView.current
    for ((name, value) in listOf("Archive" to false, "Settings" to true)) Box(
        Modifier.weight(1f).clip(CircleShape).background(if (value == isSettings) Viola.cream else Color.Transparent).clickable(role = Role.Tab) { view.tick(); onChoose(value) }
            .semantics { selected = value == isSettings }.heightIn(min = 44.dp), Alignment.Center,
    ) { Text(name, style = MaterialTheme.typography.titleSmall, color = if (value == isSettings) Viola.onCream else Viola.quiet) }
}

@Composable
private fun ArchivePage(person: SignedIn, chooser: @Composable () -> Unit, onBack: () -> Unit) {
    val archive = remember { StoryArchive(person) }
    var tab by remember { mutableIntStateOf(0) }
    val today = remember { LocalDate.now(WorkspaceZone) }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    LaunchedEffect(Unit) { archive.load() }
    LaunchedEffect(tab, month) { if (tab == 1) archive.load(month) }
    val poster = { story: Story -> story.poster?.let { person.graph.stories.address(it) } }
    StoryArchiveContent(
        tab, { tab = it }, archive.stories, archive.more, archive.error, today, month, archive.of(month), poster, onMonth = { month = it }, onMore = { archive.load(next = true) },
        onRetry = { if (tab == 0) archive.load() else archive.load(month) }, onOpen = archive::open, onBack = onBack, chooser = chooser,
    )
}

@Composable
fun StoryArchiveContent(
    tab: Int, onTab: (Int) -> Unit, stories: List<Story>?, more: Boolean, error: String?, today: LocalDate, month: YearMonth, inMonth: List<Story>?, poster: (Story) -> Any?,
    onMonth: (YearMonth) -> Unit, onMore: () -> Unit, onRetry: () -> Unit, onOpen: (List<Story>, Story) -> Unit, onBack: () -> Unit, chooser: @Composable () -> Unit = {},
) {
    val room = LocalRoom.current
    val view = LocalView.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding()), horizontalAlignment = Alignment.CenterHorizontally) {
        Header("Stories", onBack = onBack)
        val head = @Composable { Column(horizontalAlignment = Alignment.CenterHorizontally) {
            chooser()
            Row(Modifier.widthIn(max = 940.dp).fillMaxWidth().height(52.dp).drawBehind { drawLine(Color(0x1FFFFFFF), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }) {
                listOf("Stories" to Icons.Pictures, "Calendar" to Icons.Calendar).forEachIndexed { index, (name, icon) ->
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Tab) { view.tick(); onTab(index) }.semantics { contentDescription = name; selected = index == tab }
                            .drawBehind { if (index == tab) drawLine(Color.White, Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), 2.dp.toPx()) },
                        Alignment.Center,
                    ) { Icon(icon, null, Modifier.size(24.dp), if (index == tab) Color.White else Color(0xFF85858F)) }
                }
            }
        } }
        if (tab == 0) ArchiveGrid(head, stories, more, error, today, poster, onMore, onRetry, onOpen)
        else ArchiveMonth(head, month, inMonth, error, today, poster, onMonth, onRetry, onOpen)
    }
}

private val shortMonth = DateTimeFormatter.ofPattern("MMM", Locale.UK)
private val longMonth = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK)
private val longDay = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)

@Composable
private fun ArchiveGrid(head: @Composable () -> Unit, stories: List<Story>?, more: Boolean, error: String?, today: LocalDate, poster: (Story) -> Any?, onMore: () -> Unit, onRetry: () -> Unit, onOpen: (List<Story>, Story) -> Unit) {
    if (stories == null || stories.isEmpty() && !more) head()
    if (stories == null) return if (error == null) Waiting() else Quiet(Icons.Offline, "The archive could not be loaded", error, retry = onRetry)
    if (stories.isEmpty() && !more) return Quiet(Icons.Archive, "No stories here yet", "Your stories stay here for 7 days after they leave Home. Save the ones you want to keep.")
    val view = LocalView.current
    val grid = rememberLazyGridState()
    // The next page comes shortly before the end.
    val isNear by remember(stories.size, more) { derivedStateOf { more && (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= stories.size - 9 } }
    LaunchedEffect(isNear, stories.size) { if (isNear) onMore() }
    LazyVerticalGrid(
        GridCells.Fixed(3), Modifier.reachesUp().widthIn(max = 940.dp).fillMaxSize(), grid, contentPadding = PaddingValues(top = underHeader(), bottom = LocalRoom.current.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item("head", span = { GridItemSpan(maxLineSpan) }) { head() }
        itemsIndexed(stories, { _, story -> story.id }) { index, story ->
            val day = story.day
            Box(Modifier.aspectRatio(9 / 16f).storyCircle(-story.id).clickable(role = Role.Button) { view.tick(); onOpen(stories, story) }.clearAndSetSemantics { contentDescription = "Story from ${day.format(longDay)}"; onClick { onOpen(stories, story); true } }) {
                SmallStory(story, poster(story), Modifier.fillMaxSize())
                if (index == 0 || stories[index - 1].day != day) Column(Modifier.padding(8.dp).widthIn(min = 44.dp).clip(RoundedCornerShape(9.dp)).background(Color.Black).padding(8.dp, 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${day.dayOfMonth}", style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold))
                    Text(day.format(shortMonth), style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp))
                    if (day.year < today.year) Text("${day.year}", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = Viola.quiet)
                }
                val length = story.durationMs ?: 0
                if (length > 0) Text(clock(Math.round(length / 1000.0).toDouble()), Modifier.align(Alignment.BottomStart).padding(10.dp, 8.dp), style = MaterialTheme.typography.bodyMedium.copy(shadow = StoryGlass.shadow))
            }
        }
        item("end", span = { GridItemSpan(maxLineSpan) }) {
            if (error != null) Quiet(Icons.Offline, "The rest could not be loaded", error, retry = onMore)
            else if (!more) Hint("Only you can see these. Each story is deleted 7 days after it leaves Home, so save the ones you want to keep.", Modifier.padding(horizontal = 26.dp, vertical = 14.dp))
        }
    }
}

@Composable
private fun ArchiveMonth(head: @Composable () -> Unit, month: YearMonth, stories: List<Story>?, error: String?, today: LocalDate, poster: (Story) -> Any?, onMonth: (YearMonth) -> Unit, onRetry: () -> Unit, onOpen: (List<Story>, Story) -> Unit) {
    val view = LocalView.current
    val days = remember(stories) { stories.orEmpty().sortedWith(compareBy({ it.createdRaw }, { it.id })).groupBy { it.day.dayOfMonth } }
    Column(Modifier.reachesUp().fillMaxSize().verticalScroll(rememberScrollState()).padding(top = underHeader(), bottom = LocalRoom.current.calculateBottomPadding() + 16.dp), horizontalAlignment = Alignment.CenterHorizontally) { head(); Column(Modifier.widthIn(max = 560.dp).padding(14.dp, 10.dp), Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Left, "Previous month", size = 44.dp) { view.tick(); onMonth(month.minusMonths(1)) }
            Text(month.format(longMonth), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (month < YearMonth.from(today)) RoundButton(Icons.Right, "Next month", size = 44.dp) { view.tick(); onMonth(month.plusMonths(1)) } else Spacer(Modifier.size(44.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (day in 0..6) Text(DayOfWeek.SUNDAY.plus(day.toLong()).getDisplayName(TextStyle.SHORT, Locale.ENGLISH), Modifier.weight(1f).padding(vertical = 6.dp), style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = Viola.quiet, textAlign = TextAlign.Center, maxLines = 1)
        }
        val blanks = month.atDay(1).dayOfWeek.value % 7
        val shape = RoundedCornerShape(10.dp)
        for (week in (List(blanks) { null } + (1..month.lengthOfMonth())).chunked(7)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (day in week) {
                val found = days[day]
                Box(
                    Modifier.weight(1f).aspectRatio(3 / 4f).then(
                        if (found == null) Modifier else Modifier.border(1.5.dp, Color(0x59FFFFFF), shape).clip(shape).clickable(role = Role.Button) { view.tick(); onOpen(stories.orEmpty(), found[0]) }
                            .clearAndSetSemantics { contentDescription = "$day ${month.format(longMonth)}, ${found.size} ${if (found.size == 1) "story" else "stories"}"; onClick { onOpen(stories.orEmpty(), found[0]); true } },
                    ), Alignment.Center,
                ) {
                    if (found != null) SmallStory(found[0], poster(found[0]), Modifier.fillMaxSize())
                    if (day != null) Text("$day", style = if (found != null) MaterialTheme.typography.titleMedium.copy(shadow = StoryGlass.shadow) else MaterialTheme.typography.bodyMedium, color = if (found != null) Color.White else Color(0xFF7C7C86))
                }
            }
            repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
        }
        if (stories == null) if (error != null) Quiet(Icons.Offline, "This month could not be loaded", error, retry = onRetry) else Waiting()
        else if (stories.isEmpty()) Hint("No stories in this month.", Modifier.align(Alignment.CenterHorizontally))
    } }
}
