package com.violakrd.workspace.ui.sponsor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.roomUnderHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Live Sponsor. Money and results stay in memory, never on the phone's disk. */
@Stable
class SponsorModel(private val person: SignedIn) {
    var period by mutableStateOf(SponsorPeriod.Month)
        private set
    var range by mutableStateOf(rangeOf(SponsorPeriod.Month))
        private set
    private var wantsFresh = false
    val campaigns = Remote(person) { person.workspace.campaigns(range.from, range.to, takeFresh()) }
    private var report: Triple<String, DayRange, Remote<CampaignReport>>? = null

    fun choose(period: SponsorPeriod, range: DayRange = rangeOf(period)) {
        this.period = period
        if (range == this.range) return
        this.range = range
        campaigns.startOver()
    }

    /** After midnight "Today" is another day. */
    fun open() {
        if (period != SponsorPeriod.Custom) choose(period)
        campaigns.refresh()
    }

    /** Asks Meta itself. Everything else can be ten minutes old. */
    fun fresh(what: Remote<*>) {
        wantsFresh = true
        what.refresh()
    }

    fun report(id: String): Remote<CampaignReport> = report?.takeIf { it.first == id && it.second == range }?.third
        ?: Remote(person) { person.workspace.campaign(id, range.from, range.to, takeFresh()) }.also { report = Triple(id, range, it) }

    private fun takeFresh() = wantsFresh.also { wantsFresh = false }

    private companion object { fun rangeOf(period: SponsorPeriod) = period.days(LocalDate.now(WorkspaceZone)).let { DayRange(it.first, it.second) } }
}

private val asked = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH)
private const val TEN_MINUTES = 600_000L

@Composable
fun SponsorScreen(person: SignedIn, onOpen: (String) -> Unit, onSettings: () -> Unit, onBack: () -> Unit) {
    val model = person.sponsor
    LaunchedEffect(model) { while (true) { model.open(); delay(TEN_MINUTES) } }
    SponsorContent(
        model.campaigns.value, model.campaigns.error, model.campaigns.loading, model.period, model.range, rememberNow(60_000).value, onBack,
        onPeriod = model::choose, onOpen = { onOpen(it.id) }, onSettings = onSettings.takeIf { person.access.isAdmin }, onFresh = { model.fresh(model.campaigns) },
    )
}

@Composable
private fun SponsorHead(title: String, loading: Boolean, onBack: () -> Unit, onFresh: () -> Unit, onSettings: (() -> Unit)? = null) = Header(title, onBack = onBack) {
    RoundButton(Icons.Refresh, "Refresh now", size = 44.dp, tint = if (loading) Viola.faint else Viola.text) { if (!loading) onFresh() }
    if (onSettings != null) RoundButton(Icons.Settings, "Sponsor settings", size = 44.dp, onClick = onSettings)
}

/** When Meta was last asked. */
@Composable
private fun SponsorMoment(moment: Instant?, isOld: Boolean, loading: Boolean, modifier: Modifier) = Text(
    if (loading) "Updating…" else if (moment == null) "Meta Ads" else "${if (isOld) "Last saved" else "Updated"} ${Clock.local(moment).format(asked)}",
    modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet,
)

@Composable
fun SponsorContent(
    data: Campaigns?, problem: String?, loading: Boolean, period: SponsorPeriod, range: DayRange, now: Instant, onBack: () -> Unit,
    onPeriod: (SponsorPeriod, DayRange) -> Unit, onOpen: (Campaign) -> Unit, onSettings: (() -> Unit)?, onFresh: () -> Unit, startsWith: String = CampaignStatus.Running.code,
) {
    val room = LocalRoom.current
    var status by rememberSaveable { mutableStateOf(startsWith) }
    var client by rememberSaveable { mutableStateOf<String?>(null) }
    var order by rememberSaveable { mutableStateOf(CampaignOrder.Newest) }
    var search by rememberSaveable { mutableStateOf("") }
    var choosesDays by remember { mutableStateOf(false) }
    var choosesClient by remember { mutableStateOf(false) }
    val clients = remember(data) { data?.clients.orEmpty() }
    // A client with nothing in the newly chosen period must not leave an empty page behind.
    val chosen = client?.takeIf { name -> clients.any { it.name == name } }
    val found = remember(data, chosen, search) {
        data?.campaigns.orEmpty().filter { (chosen == null || it.client?.name == chosen) && "${it.name} ${it.client?.name.orEmpty()}".contains(search.trim(), ignoreCase = true) }
    }
    val shown = remember(found, status, order, now) { order.sort(if (status.isEmpty()) found else found.filter { it.status == status }, now) }
    val sum = remember(shown) { SponsorSum.of(shown) }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        SponsorHead("Live Sponsor", loading, onBack, onFresh, onSettings)
        LazyColumn(
            Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 0.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val wide = Modifier.widthIn(max = 720.dp).fillMaxWidth()
            item("moment") { SponsorMoment(data?.moment, data?.stale == true || problem != null, loading, wide) }
            item("period") { Box(wide) { Chips(SponsorPeriod.entries.map { it to if (it == SponsorPeriod.Custom && period == it) range.words else it.title }, period) { if (it == SponsorPeriod.Custom) choosesDays = true else onPeriod(it, DayRange(it.days(LocalDate.now(WorkspaceZone)).first, it.days(LocalDate.now(WorkspaceZone)).second)) } } }
            if (data == null) {
                item("none") { if (problem != null) Quiet(Icons.Megaphone, "The campaigns could not be loaded", problem, retry = onFresh) else Waiting() }
                return@LazyColumn
            }
            if (problem != null) item("old") { OldNews(problem) }
            item("search") {
                OutlinedTextField(
                    search, { search = it.take(100) }, wide, placeholder = { Text("Search campaigns", color = Viola.faint) }, visualTransformation = com.violakrd.workspace.ui.theme.brandLetters(), leadingIcon = { Icon(Icons.Search, null, Modifier.size(20.dp), Viola.quiet) },
                    trailingIcon = if (search.isEmpty()) null else ({ IconButton({ search = "" }) { Icon(Icons.Close, "Clear search", Modifier.size(18.dp), Viola.quiet) } }), singleLine = true, shape = CircleShape,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Viola.cream, unfocusedBorderColor = Viola.line, cursorColor = Viola.cream),
                )
            }
            item("filters") {
                Row(wide, Arrangement.spacedBy(8.dp)) {
                    if (clients.size > 1) SmallButton(chosen ?: "All clients", Icons.People) { choosesClient = true }
                    var opens by remember { mutableStateOf(false) }
                    Box {
                        SmallButton(order.title, Icons.Order) { opens = true }
                        DropdownMenu(opens, { opens = false }, containerColor = Viola.raised) {
                            for (one in CampaignOrder.entries) DropdownMenuItem({ Text(one.title, color = if (one == order) Viola.cream else Viola.text) }, { order = one; opens = false }, trailingIcon = if (one == order) ({ Icon(Icons.Check, "Chosen", Modifier.size(18.dp), Viola.cream) }) else null)
                        }
                    }
                }
            }
            item("status") {
                val counts = CampaignStatus.entries.map { it to found.count { one -> one.status == it.code } }.filter { (one, count) -> count > 0 || one.code == status || one == CampaignStatus.Running }
                Box(wide) { Chips(listOf("" to "All ${found.size}") + counts.map { (one, count) -> one.code to "${one.title} $count" }, status) { status = it } }
            }
            if (shown.isEmpty()) item("empty") {
                val name = CampaignStatus.entries.firstOrNull { it.code == status }?.title?.lowercase()
                Quiet(Icons.Megaphone, if (found.isNotEmpty()) "No $name campaigns ${if (chosen != null) "for $chosen " else ""}in this period" else if (search.isNotBlank() || chosen != null) "Nothing matches your search" else "No campaigns in this period")
                if (found.isNotEmpty()) QuietButton("Show all ${found.size}") { status = "" } else if (search.isNotBlank() || chosen != null) QuietButton("Clear search") { search = ""; client = null }
            } else {
                item("sum") { SumGrid(sum, shown.size, period, range, wide) }
                items(shown, { it.id }) { campaign -> CampaignCard(campaign, now, wide) { onOpen(campaign) } }
                if (shown.any { it.budget?.isSaved == true }) item("saved") { Text("Planned budgets are the last saved values, not checked live.", wide, style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
            }
        }
    }
    if (choosesDays) DaysSheet(range, { onPeriod(SponsorPeriod.Custom, it) }) { choosesDays = false }
    if (choosesClient) ChoiceSheet("Client", listOf(Option(-1, "All clients")) + clients.mapIndexed { place, one -> Option(place, one.name, one.logo, isClient = true) }, setOf(clients.indexOfFirst { it.name == chosen }), 1, { client = clients.getOrNull(it.first())?.name }) { choosesClient = false }
}

private fun words(period: SponsorPeriod, range: DayRange) = when (period) { SponsorPeriod.Custom -> range.words; SponsorPeriod.Maximum -> "in total"; else -> period.title.lowercase() }

@Composable
private fun SumGrid(sum: SponsorSum, count: Int, period: SponsorPeriod, range: DayRange, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(10.dp)) {
    Figure("Spent ${words(period, range)}", SponsorWords.money(sum.spend), "$count ${if (count == 1) "campaign" else "campaigns"}", Modifier.fillMaxWidth(), isMain = true)
    val cells = sum.results.map { Triple(SponsorWords.type(it.type).replaceFirstChar(Char::uppercase), SponsorWords.number(it.count), "${SponsorWords.money(it.spend / it.count)} per ${SponsorWords.one(it.type)}") } + listOf(
        Triple("Times seen", SponsorWords.number(sum.impressions), if (sum.impressions == 0L) "—" else "${SponsorWords.money(sum.spend / sum.impressions * 1000)} per 1,000"),
        Triple("All clicks", SponsorWords.number(sum.clicks), if (sum.impressions == 0L) "—" else "${SponsorWords.rate(sum.clicks, sum.impressions)} click rate"),
    )
    for (pair in cells.chunked(2)) Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) { for ((name, value, foot) in pair) Figure(name, value, foot, Modifier.weight(1f).fillMaxHeight()) }
}

@Composable
private fun Figure(name: String, value: String, foot: String, modifier: Modifier, isMain: Boolean = false) = Panel(modifier, padding = PaddingValues(14.dp), line = if (isMain) Viola.cream.copy(alpha = 0.4f) else null) {
    Text(name, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
    Text(value, Modifier.padding(vertical = 3.dp), style = if (isMain) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge, color = if (isMain) Viola.cream else Viola.text)
    Text(foot, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
}

private fun colorOf(status: String) = when (status) {
    CampaignStatus.Running.code -> Viola.done; CampaignStatus.Error.code -> Viola.late; CampaignStatus.Review.code, CampaignStatus.Quiet.code -> Viola.design; else -> Viola.quiet
}

@Composable
private fun CampaignCard(campaign: Campaign, now: Instant, modifier: Modifier, onOpen: () -> Unit) = Panel(modifier, onClick = onOpen) {
    CampaignName(campaign, now)
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
        Number("Spent", SponsorWords.money(campaign.spend), campaign.budget?.planned?.let { "${SponsorWords.money(it)} planned" }, Modifier.weight(1f))
        Number("Results", SponsorWords.number(campaign.results), SponsorWords.type(campaign.resultType), Modifier.weight(1f))
        Number("Cost each", SponsorWords.money(campaign.cost), "per ${SponsorWords.one(campaign.resultType)}", Modifier.weight(1f))
    }
    if (campaign.status == CampaignStatus.Error.code) Issues(campaign, Modifier.padding(top = 12.dp))
}

@Composable
private fun CampaignName(campaign: Campaign, now: Instant) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo(campaign.client?.logo, campaign.client?.name ?: campaign.name, 44.dp)
        Column(Modifier.weight(1f)) {
            Words(campaign.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            campaign.client?.let { Words(it.name, style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1) }
        }
    }
    val time = campaign.timing(now)
    Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val color = colorOf(campaign.status)
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(campaign.statusWords, style = MaterialTheme.typography.labelLarge, color = color)
        Text(time.words, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = if (time.isSoon) Viola.late else Viola.quiet, textAlign = TextAlign.End)
    }
    time.part?.let { part ->
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Viola.line)) { Box(Modifier.fillMaxWidth(part).fillMaxHeight().clip(CircleShape).background(if (time.isSoon) Viola.late else Viola.cream)) }
    }
}

@Composable
private fun Number(name: String, value: String, foot: String?, modifier: Modifier) = Column(modifier) {
    Text(name, style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
    Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    if (foot != null) Text(foot, style = MaterialTheme.typography.labelSmall, color = Viola.faint)
}

@Composable
private fun Issues(campaign: Campaign, modifier: Modifier = Modifier) {
    for (issue in campaign.issues) if (issue.words.isNotBlank()) Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Viola.late.copy(alpha = 0.12f)).padding(12.dp), Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Warning, null, Modifier.size(18.dp), Viola.late)
        Words(issue.words, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun CampaignScreen(person: SignedIn, id: String, onBack: () -> Unit) {
    val model = person.sponsor
    val report = remember(id, model.range) { model.report(id) }
    LaunchedEffect(report) { while (true) { report.refresh(); delay(TEN_MINUTES) } }
    CampaignContent(report.value, report.error, report.loading, model.period, model.range, rememberNow(60_000).value, onBack) { model.fresh(report) }
}

@Composable
fun CampaignContent(report: CampaignReport?, problem: String?, loading: Boolean, period: SponsorPeriod, range: DayRange, now: Instant, onBack: () -> Unit, onFresh: () -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        SponsorHead("Campaign", loading, onBack, onFresh)
        if (report == null) {
            if (problem != null) Quiet(Icons.Megaphone, "The report could not be loaded", problem, retry = onFresh) else Waiting()
            return@Column
        }
        val it = report.campaign
        LazyColumn(
            Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 0.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val wide = Modifier.widthIn(max = 720.dp).fillMaxWidth()
            item("moment") { SponsorMoment(report.moment, report.stale || problem != null, loading, wide) }
            if (problem != null) item { OldNews(problem) }
            item { Panel(wide) { CampaignName(it, now) } }
            if (it.issues.isNotEmpty()) item { Column(wide, Arrangement.spacedBy(8.dp)) { Issues(it) } }
            item {
                Row(wide.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
                    Figure("Spent ${words(period, range)}", SponsorWords.money(it.spend), it.budget?.planned?.let { all -> "${SponsorWords.money(all)} planned" } ?: "no plan known", Modifier.weight(1f).fillMaxHeight(), isMain = true)
                    Figure(SponsorWords.type(it.resultType).replaceFirstChar(Char::uppercase), SponsorWords.number(it.results), "${SponsorWords.money(it.cost)} per ${SponsorWords.one(it.resultType)}", Modifier.weight(1f).fillMaxHeight())
                }
            }
            if (report.daily.isNotEmpty()) item { Days(report.daily, now, wide) }
            item {
                Facts(
                    "Numbers", wide, "People reached is added up per day, so one person can count more than once.",
                    listOfNotNull(
                        "Times seen" to SponsorWords.number(it.impressions), "People reached" to SponsorWords.number(it.reach), "All clicks" to SponsorWords.number(it.clicks), "Click rate" to SponsorWords.rate(it.clicks, it.impressions),
                        if (it.resultType == "link_clicks") null else "Link clicks" to SponsorWords.number(it.linkClicks), if (it.resultType == "messages") null else "Messages" to SponsorWords.number(it.messages),
                        "Likes, comments and views" to SponsorWords.number(it.engagement),
                    ),
                )
            }
            item {
                val budget = it.budget
                Facts(
                    "Details", wide, null,
                    listOf(
                        "Started" to sponsorDay(it.starts, now), "Ends" to sponsorDay(it.ends, now), "Goal" to it.objective?.let { goal -> SponsorWords.type(goal.removePrefix("OUTCOME_")).lowercase().replaceFirstChar(Char::uppercase) }, "Budget" to budget?.let { one -> "${SponsorWords.money(one.amount)} ${one.type}" },
                        "Planned total" to budget?.planned?.let(SponsorWords::money), "Planned, not spent in this period" to budget?.planned?.let { all -> SponsorWords.money(maxOf(0.0, all - it.spend)) },
                        "Budget checked" to budget?.takeIf { one -> one.isSaved }?.let { one -> "Saved ${one.moment?.let { at -> sponsorDay(at, now) } ?: "earlier"}, not live" },
                        "Page" to it.page?.takeIf { name -> name != "Unassigned" }, "Instagram" to it.instagram, "Business" to it.business, "Ad account" to it.account, "Campaign ID" to it.id,
                    ).mapNotNull { (name, value) -> value?.takeIf { words -> words.isNotBlank() && words != "—" }?.let { words -> name to words } },
                )
            }
        }
    }
}

private val oneDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** One bar for each day. A tap says its numbers, and the table below has them all. */
@Composable
private fun Days(days: List<CampaignReport.Day>, now: Instant, modifier: Modifier) = Panel(modifier) {
    val most = days.maxOf { it.spend }
    var chosen by remember(days) { mutableIntStateOf(days.lastIndex) }
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val day = days[chosen.coerceIn(days.indices)]
    Text("Spent per day", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(SponsorWords.money(day.spend), style = MaterialTheme.typography.titleLarge, color = Viola.cream)
        Text(day.day?.format(oneDay).orEmpty(), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        // Bars stay wide enough for a finger. A long period scrolls and begins at its newest day.
        val step = maxOf(maxWidth / days.size, 14.dp)
        val scroll = rememberScrollState(Int.MAX_VALUE)
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).height(130.dp), verticalAlignment = Alignment.Bottom) {
            days.forEachIndexed { place, one ->
                Box(
                    Modifier.width(step).fillMaxHeight().clickable(role = Role.Button) { chosen = place }.semantics { contentDescription = "${one.day?.format(oneDay)}, ${SponsorWords.money(one.spend)}" }.padding(horizontal = 1.dp), Alignment.BottomCenter,
                ) { Box(Modifier.widthIn(max = 44.dp).fillMaxWidth().fillMaxHeight(if (most > 0) (one.spend / most).toFloat().coerceAtLeast(0.015f) else 0.015f).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(if (place == chosen) Viola.cream else Viola.cream.copy(alpha = 0.38f))) }
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Viola.line))
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) {
        // A few days each have their name under their own bar.
        for (one in if (days.size <= 7) days else listOf(days.first(), days.last())) Text(
            one.day?.format(oneDay).orEmpty(), if (days.size <= 7) Modifier.weight(1f) else Modifier, style = MaterialTheme.typography.labelSmall, color = Viola.quiet, textAlign = TextAlign.Center, maxLines = 1,
        )
    }
    TextButton({ isOpen = !isOpen }) { Text(if (isOpen) "Hide the numbers" else "Show every day", color = Viola.cream) }
    if (isOpen) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TableRow(listOf("Day", "Spent", "Seen", "Clicks", "Links"), Viola.quiet)
        for (one in days.asReversed()) TableRow(listOf(sponsorDay(one.day?.atStartOfDay(WorkspaceZone)?.toInstant(), now), SponsorWords.money(one.spend), SponsorWords.number(one.impressions), SponsorWords.number(one.clicks), SponsorWords.number(one.linkClicks)), Viola.text)
    }
    Text("Daily numbers are saved now and then, so they can be a little behind the totals.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
}

@Composable
private fun TableRow(cells: List<String>, color: Color) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
    cells.forEachIndexed { place, words -> Text(words, Modifier.weight(if (place == 0) 1.2f else 1f), style = MaterialTheme.typography.labelMedium, color = color, textAlign = if (place == 0) TextAlign.Start else TextAlign.End, maxLines = 1) }
}

@Composable
private fun Facts(title: String, modifier: Modifier, foot: String?, facts: List<Pair<String, String>>) = Panel(modifier) {
    Text(title, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleMedium)
    for ((name, value) in facts) Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), Arrangement.spacedBy(16.dp)) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        Words(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, align = TextAlign.End)
    }
    if (foot != null) Text(foot, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
}

/** Where the numbers come from, and which Pages each client sees. Only for a super admin. */
@Composable
fun SponsorSettingsScreen(person: SignedIn, onBack: () -> Unit) {
    val settings = remember { Remote(person) { person.workspace.sponsorSettings() } }
    val clients = remember { Remote(person) { person.workspace.sponsorClients() } }
    var address by remember { mutableStateOf<String?>(null) }
    // Never in the saved state: the phone writes that to its disk.
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var test by remember { mutableStateOf<SponsorTest?>(null) }
    var client by remember { mutableStateOf<SponsorClient?>(null) }
    LaunchedEffect(Unit) { settings.refresh(); clients.refresh() }
    fun run(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        person.scope.launch { person.attempt(work); busy = false }
    }
    val shown = address ?: settings.value?.address.orEmpty()
    SponsorSettingsContent(
        settings.value, settings.error, shown, { address = it.take(2048); test = null }, key, { key = it.take(4096); test = null }, busy, test, clients.value, clients.error, onBack,
        onSave = {
            if (!shown.startsWith("https://")) person.tell("The address needs to start with https://.", isProblem = true)
            else run { person.workspace.saveSponsor(shown, key); key = ""; address = null; settings.refreshNow(); person.tell("Settings saved securely.") }
        },
        onTest = { run { test = person.workspace.testSponsor() } }, onClient = { client = it }, onRetry = { settings.refresh(); clients.refresh() },
    )
    client?.let { PagesForm(person, it) { client = null } }
}

@Composable
fun SponsorSettingsContent(
    settings: SponsorSettings?, problem: String?, address: String, onAddress: (String) -> Unit, key: String, onKey: (String) -> Unit, busy: Boolean, test: SponsorTest?,
    clients: List<SponsorClient>?, clientsProblem: String?, onBack: () -> Unit, onSave: () -> Unit, onTest: () -> Unit, onClient: (SponsorClient) -> Unit, onRetry: () -> Unit,
) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding()).imePadding()) {
        Header("Sponsor settings", onBack = onBack)
        if (settings == null) {
            if (problem != null) Quiet(Icons.Offline, "The settings could not be loaded", problem, retry = onRetry) else Waiting()
            return@Column
        }
        LazyColumn(
            Modifier.reachesUp().fillMaxSize(), contentPadding = roomUnderHeader(16.dp, 4.dp, room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val wide = Modifier.widthIn(max = 640.dp).fillMaxWidth()
            item {
                Panel(wide) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("Meta Ads API", style = MaterialTheme.typography.titleMedium)
                        Field("API address", address, onAddress, keyboard = KeyboardType.Uri)
                        Field("API key", key, onKey, hint = if (settings.hasKey) "Saved. Leave it empty to keep it" else "Enter the API key", secret = true)
                        MainButton("Save settings", Modifier.fillMaxWidth(), busy = busy, onClick = onSave)
                        if (settings.hasKey && key.isEmpty()) QuietButton("Test connection", Modifier.fillMaxWidth(), Icons.Activity) { if (!busy) onTest() }
                        if (test != null) {
                            Text(if (test.connected) "Connected" else "Connection failed", style = MaterialTheme.typography.titleSmall, color = if (test.connected) Viola.done else Viola.late)
                            for (step in test.results) Text(
                                listOfNotNull("${step.step}: ${if (step.passed) "passed" else step.error ?: "failed"}", step.version?.let { "v$it" }, step.lastRun?.let { "last refresh $it" }, step.count?.let { "$it found" }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = if (step.passed) Viola.quiet else Viola.late,
                            )
                        }
                    }
                }
            }
            item {
                Column(wide.padding(top = 8.dp), Arrangement.spacedBy(4.dp)) {
                    SectionTitle("Pages of each client", count = clients?.size)
                    Text("Choose a client's account and the Pages it can see in Live Sponsor.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                }
            }
            if (clients == null) item { if (clientsProblem != null) Quiet(Icons.Offline, "The clients could not be loaded", clientsProblem, retry = onRetry) else Waiting() }
            else if (clients.isEmpty()) item { Quiet(Icons.People, "No client accounts yet", "Create a client's account in Users first.") }
            else items(clients, { it.id }) { client ->
                Panel(wide, onClick = { onClient(client) }, padding = PaddingValues(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val name = client.business ?: client.name
                        Logo(client.logo ?: client.avatar, name, 42.dp)
                        Column(Modifier.weight(1f)) {
                            Words(name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            Words(listOfNotNull(client.name, client.email, if (client.isActive) null else "Inactive").joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1)
                        }
                        Icon(Icons.Right, null, Modifier.size(18.dp), Viola.faint)
                    }
                }
            }
        }
    }
}

@Composable
private fun PagesForm(person: SignedIn, client: SponsorClient, onClose: () -> Unit) {
    val pages = remember(client.id) { Remote(person) { person.workspace.sponsorPages(client.id) } }
    var chosen by remember(client.id) { mutableStateOf<Set<String>?>(null) }
    var search by remember { mutableStateOf("") }
    LaunchedEffect(pages) { pages.refresh() }
    val now = chosen ?: pages.value?.selected?.toSet().orEmpty()
    FormSheet(
        client.business ?: client.name, "Save Pages", { if (pages.value == null) "The Pages are not loaded yet." else if (now.size > 100) "Choose 100 Pages at most." else null }, person, "The Pages are saved.",
        { person.workspace.saveSponsorPages(client.id, now) }, onClose,
    ) {
        val all = pages.value?.pages?.filter { it.id.isNotBlank() }
        if (all == null) { if (pages.error != null) Quiet(Icons.Offline, "The Pages could not be loaded", pages.error, retry = { pages.refresh() }) else Waiting(); return@FormSheet }
        Text(if (now.isEmpty()) "Without a Page this account sees no campaigns." else "${now.size} ${if (now.size == 1) "Page" else "Pages"} chosen", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        if (all.size > 8) Field("Search", search, { search = it.take(100) }, hint = "Page or Instagram")
        val found = all.filter { "${it.page.orEmpty()} ${it.instagram.orEmpty()}".contains(search.trim(), ignoreCase = true) }
        if (found.isEmpty()) Text("No Pages found.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
        else Panel(Modifier.fillMaxWidth(), padding = PaddingValues(6.dp)) {
            for (page in found) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Checkbox) { chosen = if (page.id in now) now - page.id else now + page.id }.heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Checkbox(page.id in now, null, colors = CheckboxDefaults.colors(checkedColor = Viola.cream, checkmarkColor = Viola.onCream))
                Column(Modifier.weight(1f)) {
                    Words(page.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    page.instagram?.let { Text("Instagram: $it", style = MaterialTheme.typography.bodySmall, color = Viola.quiet, maxLines = 1) }
                }
            }
        }
    }
}
