package com.violakrd.workspace.ui.brand

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Paragraph
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words

/** The questionnaire as it stands on the screen. Without [files] it has no place for files, such as when an old brief is edited. */
data class SocialState(
    val form: SocialForm, val answers: SocialAnswers, val step: Int = 0, val language: String = "en", val problems: Map<String, String> = emptyMap(), val saying: String = "",
    val files: List<SocialFile>? = emptyList(), val lost: List<String> = emptyList(), val uploading: String? = null, val isBusy: Boolean = false,
)

class SocialActions(
    val onChange: (SocialAnswers) -> Unit = {}, val onStep: (Int, Boolean) -> Unit = { _, _ -> }, val onLanguage: (String) -> Unit = {}, val onFiles: (String) -> Unit = {}, val onRemove: (SocialFile) -> Unit = {},
    val onSend: () -> Unit = {}, val onReset: (() -> Unit)? = null,
)

/** One part of the form with everything around it. [send] is the word on the last button. */
internal fun LazyListScope.questions(state: SocialState, actions: SocialActions, send: String? = null) {
    val form = state.form
    val code = state.language
    val pages = form.pages(code)
    val page = pages[state.step]
    fun part(key: String, content: @Composable ColumnScope.() -> Unit) = item(key = key) {
        CompositionLocalProvider(LocalLayoutDirection provides if (form.isFromRight(code)) LayoutDirection.Rtl else LayoutDirection.Ltr) { Column(Wide, Arrangement.spacedBy(12.dp), content = content) }
    }
    item("language") { Box(Wide) { Chips(form.languages, code, actions.onLanguage) } }
    part("progress") {
        Panel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Words("${form.word(code, "step")} ${state.step + 1} ${form.word(code, "of")} ${pages.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Words(state.saying, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            }
            LinearProgressIndicator({ (state.step + 1f) / pages.size }, Modifier.fillMaxWidth().padding(vertical = 12.dp).height(6.dp), Viola.cream, Viola.line, gapSize = 0.dp, drawStopIndicator = {})
            Chips(pages.mapIndexed { place, one -> place to one.title }, state.step) { actions.onStep(it, false) }
        }
    }
    part("page ${page.id}") {
        Panel(Modifier.fillMaxWidth()) {
            Paragraph(page.title, style = MaterialTheme.typography.headlineSmall)
            Paragraph(page.words, Modifier.padding(top = 4.dp, bottom = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) { for (ask in page.asks) if (ask.kind != AskKind.Files || state.files != null) key(ask.key) { Question(ask, state, actions) } }
        }
    }
    part("buttons") {
        if (state.problems.isNotEmpty()) Wrong(form.word(code, "needsAttention"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.step > 0) QuietButton(form.word(code, "previous"), Modifier.weight(1f)) { actions.onStep(state.step - 1, false) }
            if (state.step < pages.lastIndex) MainButton(form.word(code, "next"), Modifier.weight(1f)) { actions.onStep(state.step + 1, true) }
            else MainButton(send ?: form.word(code, "submit"), Modifier.weight(1f), busy = state.isBusy, icon = Icons.Send, onClick = actions.onSend)
        }
        // Whoever changes an old brief is done after one part.
        if (send != null && state.step < pages.lastIndex) MainButton(send, Modifier.fillMaxWidth(), busy = state.isBusy, onClick = actions.onSend)
        if (actions.onReset != null && !state.answers.isEmpty && !state.isBusy) TextButton(actions.onReset, Modifier.align(Alignment.CenterHorizontally)) { Text("Start over", color = Viola.late) }
    }
}

@Composable
private fun Question(ask: Ask, state: SocialState, actions: SocialActions) {
    val form = state.form
    val code = state.language
    val answers = state.answers
    val label = if (ask.isRequired) "${ask.label} *" else ask.label
    val problem = state.problems[ask.key]
    val change = actions.onChange
    fun option(name: String) = form.option(code, name)
    @Composable fun Title() = Words(label, style = MaterialTheme.typography.titleSmall, color = Viola.text)
    when (ask.kind) {
        AskKind.Line, AskKind.Url, AskKind.Phone, AskKind.Email -> Field(
            label, answers.text(ask.key), { change(answers.saying(ask.key, it)) }, hint = ask.hint, problem = problem,
            keyboard = when (ask.kind) { AskKind.Url -> KeyboardType.Uri; AskKind.Phone -> KeyboardType.Phone; AskKind.Email -> KeyboardType.Email; else -> KeyboardType.Text },
        )
        AskKind.Paragraph -> Field(label, answers.text(ask.key), { change(answers.saying(ask.key, it)) }, hint = ask.hint, problem = problem, lines = 3)
        AskKind.Many, AskKind.One -> {
            val isOne = ask.kind == AskKind.One
            Many(label, ask.options, if (isOne) listOf(answers.text(ask.key)) else answers.list(ask.key), problem, isOne, ::option) { change(if (isOne) answers.saying(ask.key, it.first()) else answers.listing(ask.key, it)) }
        }
        AskKind.Three, AskKind.List -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val isThree = ask.kind == AskKind.Three
            val given = answers.list(ask.key)
            val rows = if (isThree) List(3) { given.getOrElse(it) { "" } } else given.ifEmpty { listOf("") }
            Title()
            rows.forEachIndexed { place, one ->
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Field("${if (isThree) form.word(code, "priority") + " " else ""}${place + 1}", one, { new -> change(answers.listing(ask.key, rows.mapIndexed { at, old -> if (at == place) new else old })) }, Modifier.weight(1f), hint = ask.hint)
                    if (!isThree && rows.size > 1) RoundButton(Icons.Close, "${form.word(code, "remove")} ${place + 1}", Modifier.padding(bottom = 4.dp), size = 44.dp) { change(answers.listing(ask.key, rows.filterIndexed { at, _ -> at != place })) }
                }
            }
            if (!isThree && rows.last().isNotBlank()) SmallButton(form.word(code, "addAnother"), Icons.Plus) { change(answers.listing(ask.key, rows + "")) }
        }
        AskKind.Links -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val rows = answers.accounts(ask.key).ifEmpty { listOf(SocialAccount(SocialForm.platforms[0])) }
            Title()
            Words(ask.hint, style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            rows.forEachIndexed { place, one ->
                fun put(new: SocialAccount) = change(answers.linking(ask.key, rows.mapIndexed { at, old -> if (at == place) new else old }))
                Inset(Modifier.fillMaxWidth()) {
                    Chips(SocialForm.platforms.map { it to option(it) }, one.platform) { put(one.copy(platform = it)) }
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Field(option(one.platform), one.url, { put(one.copy(url = it)) }, Modifier.weight(1f), hint = "https://…", keyboard = KeyboardType.Uri)
                        if (rows.size > 1) RoundButton(Icons.Close, "${form.word(code, "remove")} ${place + 1}", Modifier.padding(bottom = 4.dp), size = 44.dp) { change(answers.linking(ask.key, rows.filterIndexed { at, _ -> at != place })) }
                    }
                }
            }
            SmallButton(form.word(code, "addAccount"), Icons.Plus) { change(answers.linking(ask.key, rows + SocialAccount(SocialForm.platforms.firstOrNull { name -> rows.none { it.platform == name } } ?: "Other"))) }
        }
        AskKind.Ratings -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val given = answers.numbers(ask.key)
            Title()
            val isLarge = LocalDensity.current.fontScale > 1.3f
            for (name in ask.options) FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically, maxItemsInEachRow = if (isLarge) 1 else 2) {
                Words(option(name), if (isLarge) Modifier.padding(vertical = 6.dp) else Modifier.weight(1f).padding(end = 4.dp), style = if (isLarge) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // The digits stand from 1 to 5 in every language, as on the website.
                    for (number in 1..5) Digit("$number", "${option(name)}: $number", number <= (given[name] ?: 0)) { change(answers.counting(ask.key, if (given[name] == number) given - name else given + (name to number))) }
                }
            }
        }
        AskKind.Ranking -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val given = answers.numbers(ask.key)
            Title()
            for (name in ask.options.sortedBy { given[it] ?: 99 }) {
                val place = given[name]
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Viola.inset).border(1.dp, if (place == null) Viola.line else Viola.cream, RoundedCornerShape(16.dp))
                        .clickable(role = Role.Checkbox) { change(answers.ranking(ask.key, name)) }.semantics(mergeDescendants = true) { selected = place != null }.padding(horizontal = 14.dp, vertical = 12.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(if (place == null) Viola.line else Viola.cream), Alignment.Center) { if (place != null) Text("$place", style = MaterialTheme.typography.labelLarge, color = Viola.onCream) }
                    Words(option(name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        AskKind.Files -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val mine = state.files.orEmpty().filter { it.ask == ask.key }
            Title()
            for (file in mine) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Viola.inset).padding(start = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Icon(Icons.Clip, null, Modifier.size(18.dp), Viola.cream)
                Words(file.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                RoundButton(Icons.Trash, "${form.word(code, "remove")} ${file.name}", size = 44.dp, tint = Viola.late) { actions.onRemove(file) }
            }
            if (state.uploading == ask.key) Waiting(Modifier.align(Alignment.CenterHorizontally)) else QuietButton(form.word(code, "uploadButton"), Modifier.fillMaxWidth(), Icons.Upload) { actions.onFiles(ask.key) }
            Words(form.word(code, "uploadHelp"), style = MaterialTheme.typography.bodySmall, color = Viola.quiet)
            if (state.lost.isNotEmpty()) Words("Add again if you still need them: ${state.lost.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = Viola.late)
        }
        AskKind.Confirm -> Column {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).toggleable(answers.isYes(ask.key), role = Role.Checkbox) { change(answers.agreeing(ask.key, it)) }.padding(vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Checkbox(answers.isYes(ask.key), null, colors = CheckboxDefaults.colors(checkedColor = Viola.cream, checkmarkColor = Viola.onCream))
                Words(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            }
            Wrong(problem)
        }
    }
}

@Composable
private fun Digit(words: String, says: String, isOn: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(42.dp).clip(CircleShape).background(if (isOn) Viola.cream else Viola.inset).border(1.dp, if (isOn) Viola.cream else Viola.line, CircleShape).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = says; selected = isOn },
    Alignment.Center,
) { Text(words, style = MaterialTheme.typography.labelLarge, color = if (isOn) Viola.onCream else Viola.quiet) }
