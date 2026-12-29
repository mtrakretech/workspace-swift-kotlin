package com.violakrd.workspace.ui.admin

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.MainButton
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val MOST = 3000

/** Puts marks around what is chosen, or around [empty] words, and leaves those words chosen. */
internal fun TextFieldValue.wrapped(before: String, after: String = "", empty: String = ""): TextFieldValue {
    val inside = text.substring(selection.min, selection.max).ifEmpty { empty }
    val start = selection.min + before.length
    val made = text.take(selection.min) + before + inside + after + text.drop(selection.max)
    return if (made.length > MOST) this else TextFieldValue(made, TextRange(start, start + inside.length))
}

@Composable
internal fun LayoutEditor(start: TelegramLayout, page: TelegramPage, person: SignedIn, onPage: (TelegramPage) -> Unit, onClose: () -> Unit) {
    val telegram = person.workspace.admin.telegram
    var layout by remember { mutableStateOf(start) }
    var preview by remember { mutableStateOf<TelegramPreview?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val doing = rememberDoing(person)
    // The server draws the preview. It is asked when the writing rests, and not for the same words twice.
    LaunchedEffect(layout.template, layout.direction, layout.type) {
        delay(900)
        try { preview = telegram.preview(layout); problem = null } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (error: IOException) { problem = error.message }
    }
    FormSheet(if (start.id == 0) "New layout" else "Edit layout", "Save template", { layout.problem }, person, "The template is saved.", { onPage(telegram.save(layout)) }, onClose) {
        LayoutFields(layout, page.productionTemplateDefault, preview, problem) { layout = it }
        if (start.id != 0) Group("Assign to groups") {
            if (page.places.isEmpty()) Hint("No destinations yet.", Modifier.padding(vertical = 8.dp))
            for (place in page.places) CheckRow(place.name, place.layout == start.id, enabled = !doing.isBusy) { doing(null) { onPage(telegram.save(place.copy(layout = if (place.layout == start.id) null else start.id))) } }
            Hint("This is saved at once.", Modifier.padding(bottom = 6.dp))
        }
        val places = page.places.filter { it.enabled }
        if (page.config.hasToken && places.isNotEmpty()) Group("Send a sample") {
            var to by remember { mutableStateOf<Int?>(null) }
            ChoiceRow("Test recipient", places.map { Option(it.id, it.name, isPlain = true) }, setOfNotNull(to)) { to = it.firstOrNull() }
            Hint("One message with invented data. No production row changes.")
            Box(Modifier.padding(8.dp)) { SmallButton(if (doing.isBusy) "Sending…" else "Send draft test", Icons.Send) { to?.let { id -> doing(null) { val fresh = telegram.test(layout, id); onPage(fresh); person.tell(fresh.flash?.success ?: "The test is sent.") } } } }
        }
    }
}

private class Mark(val words: String, val before: String, val after: String, val empty: String)
private val marks = listOf(
    Mark("Bold", "*", "*", "bold text"), Mark("Italic", "_", "_", "italic text"), Mark("Underline", "__", "__", "underlined text"), Mark("Strike", "~~", "~~", "struck text"),
    Mark("Spoiler", "||", "||", "hidden text"), Mark("Code", "`", "`", "code"), Mark("Table block", "\n```\n", "\n```\n", TelegramLayout.TABLE_BLOCK),
)
private val signs = listOf("🎬", "✅", "⬜", "❌", "📅", "👤", "⏰", "🔔", "📌", "🚀")

@Composable
internal fun ColumnScope.LayoutFields(layout: TelegramLayout, first: String, preview: TelegramPreview?, problem: String?, onChange: (TelegramLayout) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(layout.template, TextRange(layout.template.length))) }
    fun put(new: TextFieldValue) { if (new.text.length <= MOST) { text = new; if (new.text != layout.template) onChange(layout.copy(template = new.text)) } }
    Group {
        com.violakrd.workspace.ui.parts.Field("Layout name", layout.name, { onChange(layout.copy(name = it.take(100))) }, Pad)
        PickRow("Kind", types, layout.type) { onChange(layout.copy(type = it)) }
        Chips(listOf("ltr" to "Left to right", "rtl" to "Right to left"), layout.direction) { onChange(layout.copy(direction = it)) }
    }
    Group("Message") {
        Strip { for (mark in marks) Key(mark.words) { put(text.wrapped(mark.before, mark.after, mark.empty)) } }
        OutlinedTextField(
            text, ::put, Modifier.fillMaxWidth().padding(8.dp, 4.dp).heightIn(min = 200.dp).semantics { contentDescription = "Message layout" }, shape = RoundedCornerShape(18.dp),
            textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = if (layout.direction == "rtl") TextDirection.Rtl else TextDirection.Ltr),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Viola.cream, unfocusedBorderColor = Viola.line, cursorColor = Viola.cream, focusedContainerColor = Viola.inset, unfocusedContainerColor = Viola.inset),
        )
        Text("${text.text.length} / $MOST", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
        Strip { for (sign in signs) Key(sign) { put(text.wrapped(sign)) } }
        Strip { for (word in TelegramLayout.words) Key(word) { put(text.wrapped("{{$word}}")) } }
        Strip { for ((name, made) in listOf("Default" to first, "Table" to TelegramLayout.TABLE, "Compact" to TelegramLayout.SHORT, "Client status" to TelegramLayout.STATUS)) Key("$name layout") { put(TextFieldValue(made, TextRange(made.length))) } }
    }
    Group("Preview with invented data") {
        Wrong(problem)
        if (preview == null && problem == null) Hint("The preview is on its way.", Modifier.padding(vertical = 8.dp))
        val words = remember(preview?.html) { preview?.html?.let(::telegramWords) }
        if (!words.isNullOrEmpty()) Text(
            words, Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(16.dp)).background(Viola.inset).padding(14.dp),
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = if (layout.direction == "rtl") TextDirection.Rtl else TextDirection.Ltr),
        )
        val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, preview?.image) {
            value = preview?.image?.substringAfter("base64,", "")?.ifEmpty { null }?.let { code -> withContext(Dispatchers.Default) { runCatching { Base64.decode(code, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }.getOrNull() } }
        }
        picture?.let { Image(it, "Picture of the message", Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.FillWidth) }
    }
}

/** Telegram's few marks in the words of this phone. The server has already made everything else harmless. */
internal fun telegramWords(html: String): AnnotatedString = AnnotatedString.fromHtml(
    // A table stands on its spaces, which HTML would draw together.
    html.replace(Regex("(?s)<pre.*?</pre>")) { it.value.replace("  ", "\u00a0\u00a0") }.replace(Regex("<(/?)(?:code|pre)[^>]*>"), "<$1tt>").replace(Regex("</?tg-spoiler>"), "").replace("\n", "<br>"),
)

@Composable
private fun Strip(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp), Arrangement.spacedBy(6.dp), content = content)

@Composable
private fun Key(words: String, onTap: () -> Unit) = Box(Modifier.clip(CircleShape).background(Viola.inset).border(1.dp, Viola.line, CircleShape).clickable(role = Role.Button, onClick = onTap).heightIn(min = 44.dp).padding(horizontal = 14.dp), androidx.compose.ui.Alignment.Center) {
    Text(words, style = MaterialTheme.typography.labelLarge)
}
