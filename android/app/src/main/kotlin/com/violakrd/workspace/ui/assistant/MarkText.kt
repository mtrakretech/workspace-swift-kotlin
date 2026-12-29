package com.violakrd.workspace.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.MarkBlock
import com.violakrd.workspace.core.MarkWords
import com.violakrd.workspace.core.Markdown
import com.violakrd.workspace.ui.parts.RoundButton
import com.violakrd.workspace.ui.theme.*

/** What Viola AI wrote, with its headings, lists, tables and code. [file] draws the card of a document it made. */
@Composable
fun MarkText(text: String, modifier: Modifier = Modifier, onCopy: (String) -> Unit, onLink: (String) -> Unit, file: @Composable (String) -> Unit) {
    val blocks = remember(text) { Markdown.read(text) }
    Column(modifier, Arrangement.spacedBy(12.dp)) { for (block in blocks) Block(block, onCopy, onLink, file) }
}

@Composable
private fun Block(block: MarkBlock, onCopy: (String) -> Unit, onLink: (String) -> Unit, file: @Composable (String) -> Unit) {
    val body = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp)
    when (block) {
        is MarkBlock.Heading -> Sided(block.words.plain) {
            Marked(block.words, when (block.level) { 1 -> MaterialTheme.typography.headlineSmall; 2 -> MaterialTheme.typography.titleLarge; else -> MaterialTheme.typography.titleMedium }, onLink, Modifier.padding(top = 6.dp))
        }
        is MarkBlock.Paragraph -> {
            val files = block.words.runs.mapNotNull { Markdown.madeFile(it.link) }
            val rest = if (files.isEmpty()) block.words else MarkWords(block.words.runs.filter { Markdown.madeFile(it.link) == null })
            if (rest.plain.any { it.isLetterOrDigit() } || files.isEmpty()) Sided(rest.plain) { Marked(rest, body, onLink) }
            files.distinct().forEach { file(it) }
        }
        is MarkBlock.Item -> {
            val files = block.words.runs.mapNotNull { Markdown.madeFile(it.link) }
            Sided(block.words.plain) {
                Row(Modifier.padding(start = (minOf(block.depth, 5) * 18).dp), Arrangement.spacedBy(8.dp)) {
                    when (block.done) {
                        null -> Text(block.sign, Modifier.widthIn(min = 14.dp), style = body, color = Viola.cream)
                        else -> Icon(if (block.done == true) Icons.Checks else Icons.Square, if (block.done == true) "Done" else "Open", Modifier.padding(top = 4.dp).size(18.dp), Viola.cream)
                    }
                    Marked(block.words, body, onLink, Modifier.weight(1f))
                }
            }
            files.distinct().forEach { file(it) }
        }
        is MarkBlock.Quote -> Sided(block.blocks.firstOrNull()?.let { (it as? MarkBlock.Paragraph)?.words?.plain }.orEmpty()) {
            Column(Modifier.drawBehind { val x = if (layoutDirection == LayoutDirection.Rtl) size.width - 1.5.dp.toPx() else 1.5.dp.toPx(); drawLine(Color(0xFFB7AA80), Offset(x, 0f), Offset(x, size.height), 3.dp.toPx()) }.padding(start = 16.dp), Arrangement.spacedBy(8.dp)) {
                for (one in block.blocks) Block(one, onCopy, onLink, file)
            }
        }
        is MarkBlock.Code -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF090B10)).border(1.dp, Viola.lineSoft, RoundedCornerShape(14.dp))) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(block.language, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Viola.faint)
                    RoundButton(Icons.Copy, "Copy the code", size = 36.dp, tint = Viola.quiet) { onCopy(block.text) }
                }
                Text(block.text, Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 4.dp), fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp, softWrap = false)
            }
        }
        is MarkBlock.Table -> Sided(block.rows.first().joinToString(" ") { it.plain }) { MarkTable(block, onLink) }
        MarkBlock.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(Viola.line))
    }
}

/** Kurdish and Arabic parts begin on the right, whatever the parts around them do. */
@Composable
private fun Sided(text: String, content: @Composable () -> Unit) {
    val first = text.firstOrNull { it.isLetter() }
    CompositionLocalProvider(LocalLayoutDirection provides if (first != null && isArabic(first)) LayoutDirection.Rtl else LayoutDirection.Ltr) { Box(Modifier.fillMaxWidth()) { content() } }
}

@Composable
private fun Marked(words: MarkWords, style: TextStyle, onLink: (String) -> Unit, modifier: Modifier = Modifier) {
    val arabic = LocalBrand.current.arabic
    val open by rememberUpdatedState(onLink)
    val shown = remember(words, arabic) {
        buildAnnotatedString {
            for (run in words.runs) {
                val look = SpanStyle(
                    fontWeight = if (run.bold) FontWeight.Bold else null, fontStyle = if (run.italic) FontStyle.Italic else null, textDecoration = if (run.struck) TextDecoration.LineThrough else null,
                    fontFamily = if (run.code) FontFamily.Monospace else null, background = if (run.code) Color(0x14FFFFFF) else Color.Unspecified,
                )
                val text = if (run.code) AnnotatedString(run.text) else brandText(run.text, arabic)
                val link = run.link
                withStyle(look) {
                    if (link == null) append(text)
                    else withLink(LinkAnnotation.Clickable(link, TextLinkStyles(SpanStyle(Viola.cream, textDecoration = TextDecoration.Underline))) { open(link) }) { append(text) }
                }
            }
        }
    }
    Text(shown, modifier, style = style)
}

/** Every column is as wide as its longest cell, up to a limit, and the whole moves sideways. */
@Composable
private fun MarkTable(table: MarkBlock.Table, onLink: (String) -> Unit) {
    val columns = table.rows.first().size
    val line = Viola.line
    var downs by remember { mutableStateOf(emptyList<Int>()) }
    var acrosses by remember { mutableStateOf(emptyList<Int>()) }
    Layout(
        {
            table.rows.forEachIndexed { row, cells ->
                for (cell in cells) Box(Modifier.background(if (row == 0) Color(0x0FFFFFFF) else Color.Transparent).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Marked(cell, if (row == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium, onLink)
                }
            }
        },
        Modifier.horizontalScroll(rememberScrollState()).clip(RoundedCornerShape(12.dp)).border(1.dp, line, RoundedCornerShape(12.dp)).drawBehind {
            for (y in downs) drawLine(line, Offset(0f, y.toFloat()), Offset(size.width, y.toFloat()), 1f)
            for (x in acrosses) (if (layoutDirection == LayoutDirection.Rtl) size.width - x else x.toFloat()).let { drawLine(line, Offset(it, 0f), Offset(it, size.height), 1f) }
        },
    ) { cells, _ ->
        val most = 240.dp.roundToPx()
        val widths = List(columns) { column -> cells.filterIndexed { place, _ -> place % columns == column }.maxOf { it.maxIntrinsicWidth(Int.MAX_VALUE) }.coerceIn(48.dp.roundToPx(), most) }
        val heights = cells.chunked(columns).map { row -> row.mapIndexed { column, cell -> cell.minIntrinsicHeight(widths[column]) }.max() }
        val placed = cells.mapIndexed { place, cell -> cell.measure(androidx.compose.ui.unit.Constraints.fixed(widths[place % columns], heights[place / columns])) }
        downs = heights.runningReduce(Int::plus).dropLast(1)
        acrosses = widths.runningReduce(Int::plus).dropLast(1)
        layout(widths.sum(), heights.sum()) {
            placed.forEachIndexed { place, cell -> cell.placeRelative(widths.take(place % columns).sum(), heights.take(place / columns).sum()) }
        }
    }
}
