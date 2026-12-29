package com.violakrd.workspace.ui.notes

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.em
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.theme.LocalBrand
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.brandText

/** What the buttons under a note work on: the field in which the cursor stands. */
@Stable
class RichCursor(note: NoteText) {
    var value by mutableStateOf(TextFieldValue(note.text))
    var note by mutableStateOf(note)
    /** How the next letter will look, after a button was pressed without anything selected. */
    var look by mutableStateOf<Int?>(null)

    fun has(mark: Int): Boolean = value.selection.run { if (collapsed) (look ?: note.marksAt(start)) and mark != 0 else (min until max).filter { note.text[it] != '\n' }.let { all -> all.isNotEmpty() && all.all { note.hasMark(it, mark) } } }
    val kind: LineKind get() = note.lines[note.lineAt(value.selection.min)].kind

    fun mark(mark: Int): NoteText {
        if (value.selection.collapsed) look = (look ?: note.marksAt(value.selection.start)) xor mark else note = note.marked(value.selection.min, value.selection.max, mark)
        return note
    }

    fun line(kind: LineKind): NoteText = note.lined(value.selection.min, value.selection.max, kind).also { note = it }

    fun typed(new: TextFieldValue): NoteText {
        if (new.text == note.text) {
            if (new.selection != value.selection) look = null
            value = new
            return note
        }
        val edited = note.typed(new.text, new.selection.end, look)
        look = null
        note = edited.note
        // The keyboard's own word stays open only when the text is really what it thinks it is.
        value = if (edited.note.text == new.text) new else TextFieldValue(edited.note.text, TextRange(edited.cursor))
        return note
    }
}

@Composable
fun rememberRichCursor(note: NoteText): RichCursor {
    val cursor = remember { RichCursor(note) }
    // A step back changes the text from outside. The field stays, so the keyboard does too.
    if (cursor.note != note) { cursor.note = note; if (cursor.value.text != note.text) cursor.value = TextFieldValue(note.text, TextRange(minOf(cursor.value.selection.end, note.text.length))) }
    return cursor
}

private class Drawn(private val note: NoteText, private val shown: ShownNote, private val arabic: FontFamily) : VisualTransformation {
    private val styled: TransformedText by lazy {
        val base = brandText(shown.text, arabic)
        TransformedText(
            buildAnnotatedString {
                append(base)
                var place = 0
                while (place < note.marks.length) {
                    val look = note.marks[place]
                    var end = place
                    while (end < note.marks.length && note.marks[end] == look) end++
                    if (look != '0') addStyle(SpanStyle(fontWeight = FontWeight.Bold.takeIf { note.hasMark(place, Mark.BOLD) }, fontStyle = FontStyle.Italic.takeIf { note.hasMark(place, Mark.ITALIC) }), shown.shown(place), shown.shown(end))
                    place = end
                }
                note.lines.forEachIndexed { line, kind ->
                    val range = note.range(line)
                    val from = shown.shown(range.first)
                    val to = shown.shown(range.last + 1)
                    if (kind.kind == LineKind.Heading) addStyle(SpanStyle(fontSize = 1.35.em, fontWeight = FontWeight.Bold), from, to)
                    if (kind.checked) addStyle(SpanStyle(color = Viola.quiet, textDecoration = TextDecoration.LineThrough), from, to)
                    if (shown.signs[line].isNotEmpty()) addStyle(SpanStyle(color = Viola.cream), from - shown.signs[line].length, from)
                }
            },
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = shown.shown(offset)
                override fun transformedToOriginal(offset: Int) = shown.written(offset)
            },
        )
    }

    override fun filter(text: AnnotatedString): TransformedText =
        // For one moment the field can be ahead of the note. Its plain text is right then.
        if (text.text == note.text) styled else TransformedText(text, OffsetMapping.Identity)
}

/** A field for writing with bold and italic letters, lists and boxes that can be ticked. */
@Composable
fun RichField(cursor: RichCursor, words: String, style: TextStyle, modifier: Modifier = Modifier, hint: String = "", isLocked: Boolean = false, onFocus: () -> Unit, onChange: (NoteText) -> Unit) {
    val arabic = LocalBrand.current.arabic
    val note = cursor.note
    val shown = remember(note) { note.shown() }
    val look = remember(note, shown, arabic) { Drawn(note, shown, arabic) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val latest by rememberUpdatedState(shown)
    val change by rememberUpdatedState(onChange)
    BasicTextField(
        cursor.value, { onChange(cursor.typed(it)) },
        modifier.semantics { contentDescription = words }.onFocusChanged { if (it.isFocused) onFocus() }.pointerInput(Unit) {
            // A touch on a box ticks it, and the keyboard stays away.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val drawn = layout ?: return@awaitEachGesture
                val line = latest.signAt(drawn.getOffsetForPosition(down.position))?.takeIf { cursor.note.lines.getOrNull(it)?.kind == LineKind.Check && down.position.y <= drawn.size.height } ?: return@awaitEachGesture
                down.consume()
                waitForUpOrCancellation(PointerEventPass.Initial)?.let { up ->
                    up.consume()
                    cursor.note = cursor.note.ticked(line)
                    change(cursor.note)
                }
            }
        },
        readOnly = isLocked, textStyle = style.copy(color = Viola.text, textDirection = TextDirection.Content), visualTransformation = look,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), cursorBrush = SolidColor(Viola.cream), onTextLayout = { layout = it },
        interactionSource = remember { MutableInteractionSource() },
        decorationBox = { field -> if (note.text.isEmpty() && note.lines.size == 1 && !note.lines[0].kind.isList && hint.isNotEmpty()) Text(hint, style = style, color = Viola.faint); field() },
    )
}
