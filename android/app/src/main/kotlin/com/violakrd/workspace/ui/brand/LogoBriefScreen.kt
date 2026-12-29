package com.violakrd.workspace.ui.brand

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.clients.SearchField
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant

/**
 * The logo questionnaire. A client fills it in, the team reads what came, and a super admin does both and hands out
 * private links for people without an account.
 */
@Composable
fun LogoBriefScreen(person: SignedIn, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val desk = person.briefs
    val access = person.access
    var part by rememberSaveable { mutableIntStateOf(if (access.isAdmin || access.isClient) 0 else 1) }
    val isForm = part == 0
    if (isForm) QuestionnairePage(person, desk, if (access.isAdmin) ({ part = 1 }) else null, onBack)
    else {
        var deleting by remember { mutableStateOf<LogoBrief?>(null) }
        var editing by remember { mutableStateOf<BriefLinkDraft?>(null) }
        var ending by remember { mutableStateOf<Pair<BriefLink, Boolean>?>(null) }
        val doing = rememberDoing(person)
        val copy = rememberCopier(person)
        val now by rememberNow(30_000)
        LaunchedEffect(Unit) { desk.list.refresh(); if (access.isAdmin) desk.links.refresh() }
        BriefListContent(desk.list.value, desk.list.error, desk.links.value.takeIf { access.isAdmin }, now, BriefListActions(
            onForm = if (access.isAdmin) ({ part = 0 }) else null, onOpen = { onOpen(it.id) }, onDelete = if (access.isAdmin) ({ deleting = it }) else null, onRetry = { desk.list.refresh() }, onBack = onBack,
            onNewLink = { editing = BriefLinkDraft() }, onEditLink = { editing = BriefLinkDraft(it) }, onCopyLink = { copy(desk.api.address(it)) }, onRevokeLink = { ending = it to false }, onDeleteLink = { ending = it to true },
        ))
        deleting?.let { brief ->
            Question("Delete ${brief.data.brandNameEnglish.ifBlank { "this brief" }}?", { Text("The brief leaves the list for everybody. This cannot be undone.", color = Viola.quiet) }, "Delete", isDanger = true, onNo = { deleting = null }) {
                deleting = null
                doing("The brief is deleted.") { desk.api.delete(brief.id); desk.list.change { all -> all.filter { it.id != brief.id } } }
            }
        }
        editing?.let { start ->
            var draft by remember(start) { mutableStateOf(start) }
            val before = desk.links.value?.firstOrNull { it.token == start.token }
            FormSheet(if (start.token == null) "New client link" else "Edit link", if (start.token == null) "Create link" else "Save changes", { draft.problem(Instant.now(), before) }, person, "The link is saved.", { desk.api.save(draft, before); desk.links.refresh() }, { editing = null }) { LinkFields(draft) { draft = it } }
        }
        ending?.let { (link, forGood) ->
            Question(
                if (forGood) "Delete this link permanently?" else "Revoke access to this link?",
                { Text(if (forGood) "“${link.label}” and its saved draft will be removed. Submitted briefs stay safe." else "“${link.label}” will stop opening immediately. Its saved draft stays until you delete the link.", color = Viola.quiet) },
                if (forGood) "Delete link" else "Revoke link", isDanger = true, onNo = { ending = null },
            ) { ending = null; doing(if (forGood) "The link is deleted." else "The link is revoked.") { if (forGood) desk.api.delete(link) else desk.api.revoke(link); desk.links.refresh() } }
        }
    }
}

// The questionnaire

class QuestionnaireActions(
    val onChange: (LogoAnswers) -> Unit = {}, val onStep: (Int) -> Unit = {}, val onPictures: () -> Unit = {}, val onReset: () -> Unit = {}, val onSubmit: () -> Unit = {}, val onDone: () -> Unit = {},
    val onList: (() -> Unit)? = null, val onBack: () -> Unit = {},
)

@Composable
private fun QuestionnairePage(person: SignedIn, desk: BriefDesk, onList: (() -> Unit)?, onBack: () -> Unit) {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(PickMultipleVisualMedia(LogoChoices.MOST_PICTURES)) { if (it.isNotEmpty()) desk.addPictures(context, it) }
    var asks by remember { mutableStateOf<String?>(null) }
    // The server takes a brief only from a client with exactly one business, so nobody writes one for nothing.
    if (person.access.isClient && person.account.businessIds.size != 1) {
        ListPage("Logo Branding Brief", onBack) { item { Quiet(Icons.Briefcase, "This form needs one business", if (person.account.businessIds.isEmpty()) "Your account is not linked to a business yet. Ask Viola to link it." else "Your account has more than one business. Ask Viola for a private link to this form.") } }
        return
    }
    QuestionnaireContent(desk.answers, desk.step, desk.problems, desk.isSending, desk.sent, QuestionnaireActions(
        desk::change, { desk.go(it) }, { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, { asks = "reset" }, { if (desk.isReady()) asks = "submit" }, { desk.sent = null }, onList, onBack,
    ))
    if (asks == "submit") Question("Submit this brief to Viola?", { Text("Our design team reads it next.", color = Viola.quiet) }, "Submit", onNo = { asks = null }) { asks = null; desk.submit() }
    if (asks == "reset") Question("Discard this draft and start over?", { Text("Everything you wrote here goes away.", color = Viola.quiet) }, "Discard", isDanger = true, onNo = { asks = null }) { asks = null; desk.startOver() }
}

@Composable
fun QuestionnaireContent(answers: LogoAnswers, step: Int, problems: Map<String, String>, isSending: Boolean, sent: LogoBrief?, actions: QuestionnaireActions) {
    // Each step starts at its top.
    key(step, sent == null) {
        ListPage("Logo Branding Brief", actions.onBack) {
            if (actions.onList != null) item("parts") { Box(Wide) { Chips(listOf(0 to "Questionnaire", 1 to "Designer dashboard"), 0) { if (it == 1) actions.onList.invoke() } } }
            if (sent != null) { item { Thanks(sent, actions.onDone) }; return@ListPage }
            item("progress") { Progress(step, actions.onStep) }
            item("fields") { Column(Wide, Arrangement.spacedBy(12.dp)) { StepFields(step, answers, problems, actions) } }
            item("buttons") {
                Column(Wide, Arrangement.spacedBy(10.dp)) {
                    if (problems.isNotEmpty()) Wrong(if (problems.size == 1) "One answer is missing above." else "${problems.size} answers are missing above.")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (step > 1) QuietButton("Previous", Modifier.weight(1f), Icons.Left) { actions.onStep(step - 1) }
                        if (step < 5) MainButton("Next step", Modifier.weight(1f)) { actions.onStep(step + 1) } else MainButton("Submit brief", Modifier.weight(1f), busy = isSending, icon = Icons.Send, onClick = actions.onSubmit)
                    }
                    if (!answers.isEmpty && !isSending) TextButton(actions.onReset, Modifier.align(Alignment.CenterHorizontally)) { Text("Start over", color = Viola.late) }
                    Hint("Your answers stay here while the app is open. They reach Viola when you submit.")
                }
            }
        }
    }
}

@Composable
private fun Progress(step: Int, onStep: (Int) -> Unit) = Panel(Wide) {
    // Five names do not fit beside each other in large text, so only the name of this step stands there.
    val isLarge = LocalDensity.current.fontScale > 1.2f
    Row { Text("Step $step of 5", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text("${step * 20}%", style = MaterialTheme.typography.titleSmall, color = Viola.cream) }
    if (isLarge) Text(LogoChoices.steps[step - 1], style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(6.dp)) {
        LogoChoices.steps.forEachIndexed { place, name ->
            val number = place + 1
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Tab, onClickLabel = "Open") { onStep(number) }.semantics(mergeDescendants = true) { contentDescription = "Step $number, $name" + if (number < step) ", done" else "" }.padding(vertical = 4.dp),
                Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
            ) {
                val color = if (number < step) Viola.done else if (number == step) Viola.cream else Viola.line
                Box(Modifier.size(30.dp).clip(CircleShape).background(if (number <= step) color else Viola.inset).border(1.dp, color, CircleShape), Alignment.Center) {
                    if (number < step) Icon(Icons.Check, null, Modifier.size(16.dp), Viola.night) else Text("$number", style = MaterialTheme.typography.labelMedium, color = if (number == step) Viola.onCream else Viola.quiet)
                }
                if (!isLarge) Text(name, style = MaterialTheme.typography.labelSmall, color = if (number == step) Viola.cream else Viola.quiet, textAlign = TextAlign.Center, maxLines = 2)
            }
        }
    }
}

/** One question with the answers that can stand together. */
@Composable
internal fun Many(title: String, choices: List<String>, chosen: List<String>, problem: String? = null, onlyOne: Boolean = false, names: (String) -> String = { it }, onChange: (List<String>) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Words(title, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (one in choices) FilterChip(
            one in chosen, { onChange(if (one in chosen) (if (onlyOne) chosen else chosen - one) else if (onlyOne) listOf(one) else chosen + one) }, { Words(names(one)) }, shape = CircleShape,
            leadingIcon = if (one in chosen) ({ Icon(Icons.Check, null, Modifier.size(16.dp)) }) else null,
            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Viola.cream, selectedLabelColor = Viola.onCream, selectedLeadingIconColor = Viola.onCream),
        )
    }
    Wrong(problem)
}

@Composable
private fun Card(title: String, words: String, content: @Composable ColumnScope.() -> Unit) = Panel(Modifier.fillMaxWidth()) {
    Text(title, style = MaterialTheme.typography.titleLarge)
    Text(words, Modifier.padding(top = 4.dp, bottom = 14.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@Composable
private fun StepFields(step: Int, a: LogoAnswers, problems: Map<String, String>, actions: QuestionnaireActions) {
    val change = actions.onChange
    when (step) {
        1 -> Card("Business information", "Start with your brand name, language and industry.") {
            Field("Brand name (English) *", a.brandNameEnglish, { change(a.copy(brandNameEnglish = it)) }, hint = "e.g. Viola Agency", problem = problems["brandNameEnglish"])
            Field("Brand name (Kurdish)", a.brandNameKurdish, { change(a.copy(brandNameKurdish = it)) }, hint = "ڤیۆلا")
            Field("Brand name (Arabic)", a.brandNameArabic, { change(a.copy(brandNameArabic = it)) }, hint = "وكالة فيولا")
            Many("Which languages should appear in the logo? *", LogoChoices.languages, a.languages, problems["languages"]) { change(a.copy(languages = it)) }
            Field("Industry *", a.industry, { change(a.copy(industry = it)) }, hint = "Restaurant, medical, technology…", problem = problems["industry"])
            Field("Tell us about your business *", a.aboutBusiness, { change(a.copy(aboutBusiness = it)) }, hint = "Your company, main products or services", problem = problems["aboutBusiness"], lines = 4)
        }
        2 -> {
            Card("Brand personality", "If your brand were a person, how would you describe it?") { Many("Select all that apply", LogoChoices.traits, a.personalityTraits) { change(a.copy(personalityTraits = it)) } }
            Card("Target audience", "Who are your customers? Fill in what you know.") {
                Field("Age group", a.audienceAge, { change(a.copy(audienceAge = it)) }, hint = "e.g. 25-45, teenagers")
                Many("Gender", LogoChoices.genders, listOf(a.audienceGender), onlyOne = true) { change(a.copy(audienceGender = it.first())) }
                Field("Location", a.audienceLocation, { change(a.copy(audienceLocation = it)) }, hint = "e.g. Erbil, Sulaymaniyah, global")
                Field("Profession", a.audienceProfession, { change(a.copy(audienceProfession = it)) }, hint = "e.g. students, business owners")
                Field("Income level", a.audienceIncome, { change(a.copy(audienceIncome = it)) }, hint = "e.g. premium, middle, all levels")
                Field("Other audience information", a.audienceOther, { change(a.copy(audienceOther = it)) }, hint = "e.g. active on social media")
            }
        }
        3 -> {
            Card("Logo preferences", "Tell us what kind of logo you have in mind.") {
                Many("What type of logo do you prefer? *", LogoChoices.types, listOf(a.logoType), problems["logoType"], onlyOne = true) { change(a.copy(logoType = it.first())) }
                Many("Which logo style do you like most?", LogoChoices.styles, a.logoStyle) { change(a.copy(logoStyle = it)) }
            }
            Card("Logo concept", "Let us know if you already have an idea.") { Field("Do you already have an idea for your logo?", a.logoIdea, { change(a.copy(logoIdea = it)) }, hint = "Describe it in your own words", lines = 4) }
        }
        4 -> {
            Card("Colors", "Share the colors you like.") {
                Field("Do you have preferred colors?", a.preferredColors, { change(a.copy(preferredColors = it)) }, hint = "e.g. gold and emerald, #f4e8be")
                Field("Are there colors that should not be used?", a.avoidedColors, { change(a.copy(avoidedColors = it)) }, hint = "e.g. no neon pink")
            }
            Card("Inspiration", "Add logos you like. 2 to 10 examples help us most.") {
                Pictures(a.uploadedLogos) { change(a.copy(uploadedLogos = a.uploadedLogos - it)) }
                if (a.uploadedLogos.size < LogoChoices.MOST_PICTURES) QuietButton("Add pictures", Modifier.fillMaxWidth(), Icons.Picture, onClick = actions.onPictures)
                Hint("PNG, JPG or WebP, up to 10 MB each and 18 MB together.")
                Many("What do you like about these logos?", LogoChoices.likes, a.logoLikes) { change(a.copy(logoLikes = it)) }
                Field("Other details you like about them", a.customLogoLikes, { change(a.copy(customLogoLikes = it)) })
                Field("Are there brands whose look inspires you?", a.inspiringBrands, { change(a.copy(inspiringBrands = it)) }, hint = "Write their names")
            }
        }
        else -> {
            Card("Competitors and slogan", "They help us give you a look of your own.") {
                Field("Who are your main competitors?", a.competitorNames, { change(a.copy(competitorNames = it)) }, lines = 2)
                Field("Competitor website or social media links", a.competitorLinks, { change(a.copy(competitorLinks = it)) }, keyboard = KeyboardType.Uri)
                Field("What do you like or dislike about their branding?", a.competitorLikesDislikes, { change(a.copy(competitorLikesDislikes = it)) }, lines = 3)
                Field("Slogan or tagline", a.slogan, { change(a.copy(slogan = it)) }, hint = "Exactly as it should appear")
                Field("Additional information", a.additionalInfo, { change(a.copy(additionalInfo = it)) }, hint = "Anything else our designers should know", lines = 3)
            }
            Card("Contact information", "So that our design lead can show you the concepts.") {
                Field("Full name *", a.fullName, { change(a.copy(fullName = it)) }, problem = problems["fullName"])
                Field("Company name", a.companyName, { change(a.copy(companyName = it)) }, hint = "If different from the brand name")
                Field("Phone / WhatsApp *", a.phoneWhatsApp, { change(a.copy(phoneWhatsApp = it)) }, hint = "+964 750 123 4567", problem = problems["phoneWhatsApp"], keyboard = KeyboardType.Phone)
                Field("Email address *", a.email, { change(a.copy(email = it)) }, hint = "contact@example.com", problem = problems["email"], keyboard = KeyboardType.Email)
                Many("Preferred contact method", LogoChoices.contacts, listOf(a.preferredContact), onlyOne = true) { change(a.copy(preferredContact = it.first())) }
            }
        }
    }
}

/** The client's examples. With [onRemove] each can be taken out again, and a tap calls [onOpen]. */
@Composable
internal fun Pictures(pictures: List<BriefPicture>, onOpen: ((BriefPicture) -> Unit)? = null, onRemove: ((BriefPicture) -> Unit)? = null) {
    if (pictures.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (one in pictures) key(one.id) {
            Column(Modifier.width(96.dp), Arrangement.spacedBy(4.dp)) {
                Box {
                    AsyncImage(LocalBriefFile.current(one), one.name, Modifier.size(96.dp).clip(RoundedCornerShape(14.dp)).background(Viola.inset).border(1.dp, Viola.line, RoundedCornerShape(14.dp)).then(if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button) { onOpen(one) }), contentScale = ContentScale.Fit)
                    if (onRemove != null) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).clip(CircleShape).background(Viola.night.copy(alpha = .8f))) { RoundButton(Icons.Close, "Remove ${one.name}", size = 36.dp) { onRemove(one) } }
                }
                Words(one.name, style = MaterialTheme.typography.labelSmall, color = Viola.quiet, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Thanks(brief: LogoBrief, onDone: () -> Unit) = Panel(Wide) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Icon(Icons.Done, null, Modifier.padding(top = 8.dp).size(44.dp), Viola.done)
        Text("Thank you.", style = MaterialTheme.typography.headlineMedium)
        Text("The logo brief for ${brief.data.brandNameEnglish} is ready for the design team.", style = MaterialTheme.typography.bodyLarge, color = Viola.quiet, textAlign = TextAlign.Center)
    }
    Column(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(8.dp)) { for ((name, value) in listOf("Contact" to brief.data.fullName, "WhatsApp" to brief.data.phoneWhatsApp, "Email" to brief.data.email)) FormRow(name) { Words(value, style = MaterialTheme.typography.bodyLarge) } }
    MainButton("Done", Modifier.fillMaxWidth(), onClick = onDone)
}

// What came

class BriefListActions(
    val onForm: (() -> Unit)? = null, val onOpen: (LogoBrief) -> Unit = {}, val onDelete: ((LogoBrief) -> Unit)? = null, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {},
    val onNewLink: () -> Unit = {}, val onEditLink: (BriefLink) -> Unit = {}, val onCopyLink: (BriefLink) -> Unit = {}, val onRevokeLink: (BriefLink) -> Unit = {}, val onDeleteLink: (BriefLink) -> Unit = {},
)

@Composable
fun BriefListContent(briefs: List<LogoBrief>?, problem: String?, links: List<BriefLink>?, now: Instant, actions: BriefListActions) {
    var words by rememberSaveable { mutableStateOf("") }
    var industry by rememberSaveable { mutableStateOf<String?>(null) }
    ListPage("Logo Branding Brief", actions.onBack) {
        if (actions.onForm != null) item("parts") { Box(Wide) { Chips(listOf(0 to "Questionnaire", 1 to "Designer dashboard"), 1) { if (it == 0) actions.onForm.invoke() } } }
        if (briefs == null) { item { Loaded(briefs, problem, "The briefs", actions.onRetry) {} }; return@ListPage }
        if (problem != null) item("old") { OldNews(problem) }
        item("numbers") {
            Row(Wide, Arrangement.spacedBy(10.dp)) {
                for ((name, number) in listOf("All briefs" to briefs.size, "With references" to briefs.count { it.data.uploadedLogos.isNotEmpty() })) Panel(Modifier.weight(1f), padding = PaddingValues(14.dp)) {
                    Text("$number", style = MaterialTheme.typography.headlineMedium, color = Viola.cream)
                    Text(name, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
                }
            }
        }
        val industries = briefs.map { it.data.industry }.filter { it.isNotBlank() }.distinct()
        if (briefs.isNotEmpty()) item("search") {
            Column(Wide, Arrangement.spacedBy(8.dp)) {
                SearchField(words, "Search briefs") { words = it }
                if (industries.size > 1) PickRow("Industry", listOf<Pair<String?, String>>(null to "All") + industries.map { it to it }, industry) { industry = it }
            }
        }
        val shown = briefs.shown(words, industry)
        if (shown.isEmpty()) item { Quiet(Icons.Page, "No briefs found", if (briefs.isEmpty()) "Client submissions will appear here." else "Try a different search or industry.") }
        items(shown, key = { it.id }) { BriefCard(it, now, actions) }
        if (links != null) links(links, now, actions)
    }
}

@Composable
private fun BriefCard(brief: LogoBrief, now: Instant, actions: BriefListActions) = Panel(Wide, onClick = { actions.onOpen(brief) }, padding = PaddingValues(14.dp)) {
    val data = brief.data
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Words(listOf(data.industry.ifBlank { "General" }, data.languages.joinToString(" + ")).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
            Words(data.brandNameEnglish.ifBlank { "Untitled brand" }, style = MaterialTheme.typography.titleLarge)
            Words(listOf(data.fullName, data.companyName, brief.sentAt?.let { Clock.distance(now, it) }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
        }
        if (actions.onDelete != null) RoundButton(Icons.Trash, "Delete ${data.brandNameEnglish}", size = 40.dp, tint = Viola.late) { actions.onDelete.invoke(brief) }
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Tag(brief.statusName, statusColor(brief.status))
        Spacer(Modifier.weight(1f))
        for (one in data.uploadedLogos.take(3)) AsyncImage(LocalBriefFile.current(one), null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Viola.inset), contentScale = ContentScale.Crop)
        if (data.uploadedLogos.size > 3) Text("+${data.uploadedLogos.size - 3}", style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
    }
}

internal fun statusColor(status: String?) = when (status) { "approved", "completed" -> Viola.done; "rejected" -> Viola.late; "archived" -> Viola.faint; else -> Viola.cream }

private fun LazyListScope.links(links: List<BriefLink>, now: Instant, actions: BriefListActions) {
    item("links") {
        Column(Wide.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
            SectionTitle("Private questionnaire links", count = links.size)
            Text("For clients without an account. They open the form with a 6-digit PIN.", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            QuietButton("Create a client link", Modifier.fillMaxWidth(), Icons.Plus, onClick = actions.onNewLink)
            if (links.isEmpty()) Text("No links yet. Create one to share a questionnaire.", style = MaterialTheme.typography.bodyMedium, color = Viola.faint)
        }
    }
    items(links, key = { "link-${it.token}" }) { link ->
        val state = link.state(now)
        Panel(Wide, padding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Words(link.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Tag(state, if (state == "Active") Viola.done else Viola.late) }
            val ends = if (link.revokedAt != null) emptyList() else listOfNotNull(BriefLink.remaining(link.pinExpiresAt, now)?.let { "PIN $it" }, BriefLink.remaining(link.linkExpiresAt, now)?.let { "Link $it" })
            Text((listOf("/form/${link.slug ?: (link.token.take(8) + "…")}") + ends).joinToString(" · "), Modifier.padding(top = 4.dp, bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Copy", Icons.Copy) { actions.onCopyLink(link) }
                if (link.revokedAt == null) { SmallButton("Edit", Icons.Pencil) { actions.onEditLink(link) }; SmallButton("Revoke", Icons.Lock) { actions.onRevokeLink(link) } }
                SmallButton("Delete", Icons.Trash, Viola.late) { actions.onDeleteLink(link) }
            }
        }
    }
}

@Composable
fun ColumnScope.LinkFields(draft: BriefLinkDraft, onChange: (BriefLinkDraft) -> Unit) {
    Field("Client label", draft.label, { onChange(draft.copy(label = it)) }, hint = "e.g. Acme Studio")
    Field("Custom URL (optional)", draft.slug, { onChange(draft.copy(slug = BriefLinkDraft.slug(it))) }, hint = "e.g. acme-studio", keyboard = KeyboardType.Uri)
    Field(if (draft.token == null) "6-digit PIN" else "New PIN (optional)", draft.pin, { words -> onChange(draft.copy(pin = words.filter { it in '0'..'9' }.take(6))) }, keyboard = KeyboardType.Number)
    Group {
        EndRows("PIN expires", draft.pinExpires) { onChange(draft.copy(pinExpires = it)) }
        EndRows("Link deactivates", draft.linkExpires) { onChange(draft.copy(linkExpires = it)) }
    }
    Hint("Times are in Baghdad. Without a time nothing expires. An expired PIN ends the access; a deactivated link also protects saved drafts.")
}

/** A moment that may be missing: a switch, and under it the day and the time. */
@Composable
internal fun EndRows(title: String, value: java.time.LocalDateTime?, onChange: (java.time.LocalDateTime?) -> Unit) {
    SwitchRow(title, value != null) { on -> onChange(if (on) java.time.LocalDate.now(WorkspaceZone).plusDays(7).atTime(18, 0) else null) }
    if (value != null) { DayRow("Day", value.toLocalDate()) { onChange(it.atTime(value.toLocalTime())) }; TimeRow("Time", value.toLocalTime()) { onChange(value.toLocalDate().atTime(it)) } }
}
