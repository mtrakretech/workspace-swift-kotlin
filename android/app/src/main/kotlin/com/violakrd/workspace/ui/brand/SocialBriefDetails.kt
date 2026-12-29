package com.violakrd.workspace.ui.brand

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.assistant.shareWords
import com.violakrd.workspace.ui.home.OldNews
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.time.Instant
import kotlinx.coroutines.launch

class SocialPageActions(
    val onBusiness: (Int?) -> Unit = {}, val onFile: (SocialFile) -> Unit = {}, val onEdit: () -> Unit = {}, val onPrint: () -> Unit = {}, val onDelete: () -> Unit = {}, val onNewLink: () -> Unit = {}, val onEditLink: (SocialInvitation) -> Unit = {},
    val onCopyLink: (SocialInvitation) -> Unit = {}, val onShareLink: (SocialInvitation) -> Unit = {}, val onRenewLink: (SocialInvitation) -> Unit = {}, val onRetry: () -> Unit = {}, val onBack: () -> Unit = {},
)

/** One brief with every answer. A super admin also changes it, links it to a business and hands out its links. */
@Composable
fun SocialBriefPageScreen(person: SignedIn, id: Int, onBack: () -> Unit) {
    val desk = person.social
    val context = LocalContext.current
    val isAdmin = person.access.isAdmin
    val page = remember(id) { Remote(person) { desk.api.one(id) } }
    val businesses = person.briefs.businesses
    val doing = rememberDoing(person)
    val copy = rememberCopier(person)
    val now by rememberNow(30_000)
    var editing by remember(id) { mutableStateOf<SocialState?>(null) }
    var link by remember(id) { mutableStateOf<InvitationDraft?>(null) }
    var asks by remember(id) { mutableStateOf<Any?>(null) }
    LaunchedEffect(id) { desk.open(context); page.refresh(); if (isAdmin) businesses.refresh() }
    val brief = page.value?.brief
    val form = desk.form
    val edited = editing
    if (edited != null && brief != null) {
        val leave = rememberLeaving(edited.answers != brief.answers) { editing = null }
        fun save() {
            val missing = edited.form.problems(edited.answers, 0, "en").filterKeys { it != "phone" }
            if (missing.isNotEmpty()) { editing = edited.copy(step = 0, problems = missing); return }
            editing = edited.copy(isBusy = true)
            doing("The brief is saved.") {
                try { desk.api.change(id, brief.answers, edited.answers); page.refresh().join(); desk.list.refresh(); editing = null } finally { editing = editing?.copy(isBusy = false) }
            }
        }
        SocialEditContent(edited, SocialActions({ editing = edited.copy(answers = it, problems = emptyMap()) }, { step, _ -> editing = edited.copy(step = step, problems = emptyMap()) }, { editing = edited.copy(language = it) }, onSend = ::save), leave)
    } else SocialPageContent(page.value, form, page.error, isAdmin, businesses.value, now, SocialPageActions(
        { client -> doing("The business is saved.") { desk.api.link(id, client); page.change { it.copy(brief = it.brief.copy(clientId = client)) } } },
        { file -> person.scope.launch { person.graph.downloads.open(desk.api.file(id, file.id), file.name)?.let { person.tell(it, isProblem = true) } } },
        { if (form != null && brief != null) editing = SocialState(form, brief.answers, files = null) },
        { if (form != null && brief != null) { val paper = socialPaper(brief, form, person.graph.fonts::typeface); context.printPages("Viola social media brief ${brief.name}", isPortrait = true, paper.pages, paper::draw) } },
        { asks = brief }, { link = InvitationDraft(label = "Client link", expires = java.time.LocalDate.now(WorkspaceZone).plusDays(30).atTime(18, 0)) }, { link = InvitationDraft(it) }, { copy(it.url) }, { shareWords(context, it.url) }, { asks = it }, { page.refresh() }, onBack,
    ))
    link?.let { start -> InvitationSheet(person, id, start, { link = null }) { page.refresh() } }
    when (val one = asks) {
        is SocialInvitation -> Question("Make a new address?", { Text("The address that “${one.label}” has now stops working, and a new one takes its place.", color = Viola.quiet) }, "New address", onNo = { asks = null }) { asks = null; doing("The link has a new address.") { desk.api.renew(id, one.id); page.refresh() } }
        is SocialBrief -> Question("Delete ${one.name}?", { Text("The answers and their files go away for everybody. This cannot be undone.", color = Viola.quiet) }, "Delete", isDanger = true, onNo = { asks = null }) {
            asks = null
            doing("The brief is deleted.") { desk.api.delete(setOf(id)); desk.list.change { all -> SocialList(all.briefs?.filter { it.id != id }) }; onBack() }
        }
    }
}

internal fun socialPaper(brief: SocialBrief, form: SocialForm, face: (Boolean, Boolean) -> android.graphics.Typeface) = BriefPaper(
    "VIOLA AGENCY / CLIENT CREATIVE BRIEF", brief.name, brief.date, form.pages("en").map { page -> page.title to page.asks.map { it.label to answer(brief, it) } }, emptyList(), face,
)

private fun answer(brief: SocialBrief, ask: Ask): String? = if (ask.kind == AskKind.Files) brief.files.filter { it.ask == ask.key }.joinToString("\n") { it.name }.ifEmpty { null } else brief.answers.words(ask)

@Composable
fun SocialEditContent(state: SocialState, actions: SocialActions, onBack: () -> Unit) = key(state.step) { ListPage("Edit the brief", onBack) { questions(state, actions, send = "Save changes") } }

@Composable
fun SocialPageContent(page: SocialBriefPage?, form: SocialForm?, problem: String?, isAdmin: Boolean, businesses: List<BriefBusiness>?, now: Instant, actions: SocialPageActions) {
    ListPage("Social brief", actions.onBack, { if (page != null) { if (isAdmin) RoundButton(Icons.Pencil, "Edit the answers", size = 44.dp, onClick = actions.onEdit); RoundButton(Icons.Printer, "Print or save as PDF", size = 44.dp, onClick = actions.onPrint) } }) {
        if (page == null || form == null) { item { Loaded(page, problem, "The brief", actions.onRetry) { Waiting() } }; return@ListPage }
        if (problem != null) item("old") { OldNews(problem) }
        val brief = page.brief
        item("head") {
            Column(Wide.padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp)) {
                Words(brief.name, style = MaterialTheme.typography.headlineLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tag(if (brief.isSubmitted) "Submitted" else "Draft", if (brief.isSubmitted) Viola.done else Viola.quiet)
                    brief.date?.let { Text("${Clock.local(it).format(Clock.day)}, ${Clock.local(it).format(Clock.time)}", style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
                }
            }
        }
        if (isAdmin && businesses != null) item("business") {
            Column(Wide) { Group {
                PickRow("Client business", listOf<Pair<Int?, String>>(null to "Not linked") + businesses.mapNotNull { one -> one.id.toIntOrNull()?.let { it to one.name } }, brief.clientId, actions.onBusiness)
                if (brief.clientId == null) Hint("Clients do not see a brief that is not linked.")
            } }
        }
        for (part in form.pages("en")) item(part.id) {
            Panel(Wide) {
                Text(part.title, Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.titleMedium, color = Viola.cream)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (ask in part.asks) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(ask.label, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
                        val files = brief.files.filter { it.ask == ask.key }
                        if (files.isNotEmpty()) for (file in files) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Open") { actions.onFile(file) }.heightIn(min = 48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            Icon(Icons.Clip, null, Modifier.size(18.dp), Viola.cream)
                            Words(file.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        } else {
                            val words = brief.answers.words(ask)
                            Paragraph(words ?: "Not provided", style = MaterialTheme.typography.bodyLarge, color = if (words == null) Viola.faint else Viola.text)
                        }
                    }
                }
            }
        }
        if (isAdmin) {
            item("links") {
                Column(Wide.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                    SectionTitle("Links for the client", count = page.links.size)
                    QuietButton("New link", Modifier.fillMaxWidth(), Icons.Plus, onClick = actions.onNewLink)
                }
            }
            for (link in page.links) item("link ${link.id}") {
                val isOver = link.isOver(now)
                Panel(Wide, padding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Words(link.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Tag(link.state(now), if (isOver) Viola.late else Viola.done) }
                    link.expires?.let { Text("Until ${Clock.local(it).format(Clock.day)}, ${Clock.local(it).format(Clock.time)}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Viola.quiet) }
                    FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                        if (!isOver) { SmallButton("Copy", Icons.Copy) { actions.onCopyLink(link) }; SmallButton("Share", Icons.Share) { actions.onShareLink(link) } }
                        SmallButton("Edit", Icons.Pencil) { actions.onEditLink(link) }
                        SmallButton("New address", Icons.Refresh) { actions.onRenewLink(link) }
                    }
                }
            }
            item("delete") { TextButton(actions.onDelete) { Text("Delete this brief", color = Viola.late) } }
        }
    }
}
