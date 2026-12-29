package com.violakrd.workspace.ui.theme

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import com.violakrd.workspace.core.readsFromRight

/**
 * Text that people wrote. A sentence can hold Kurdish and English, and Compose picks one family for all of it, so the
 * Arabic letters get the brand's Kurdish font here. A Kurdish sentence is read from the right even when a Latin name begins it.
 */
@Composable
fun Words(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
) {
    val arabic = LocalBrand.current.arabic
    val isRight = remember(text) { text.readsFromRight }
    Text(
        text = remember(text, arabic) { brandText(text, arabic) },
        modifier = modifier, style = if (isRight) style.copy(textDirection = TextDirection.Rtl) else style, color = color, maxLines = maxLines, textAlign = align,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A whole paragraph of it. Kurdish and Arabic take the full width, so they stand at the right edge. */
@Composable
fun Paragraph(text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified, maxLines: Int = Int.MAX_VALUE) =
    Words(text, if (remember(text) { text.readsFromRight }) modifier.fillMaxWidth() else modifier, style, color, maxLines)

/** The brand's Kurdish letters inside a field that somebody writes in. */
@Composable
fun brandLetters(): VisualTransformation {
    val arabic = LocalBrand.current.arabic
    return remember(arabic) { VisualTransformation { TransformedText(brandText(it.text, arabic), OffsetMapping.Identity) } }
}

fun brandText(text: String, arabic: FontFamily): AnnotatedString {
    if (arabic == FontFamily.Default || text.none(::isArabic)) return AnnotatedString(text)
    return buildAnnotatedString {
        var start = 0
        while (start < text.length) {
            val inside = isArabic(text[start])
            var end = start
            // Spaces and marks stay with the letters before them, so a phrase is one piece.
            while (end < text.length && (isArabic(text[end]) == inside || !text[end].isLetterOrDigit())) end++
            val piece = text.substring(start, end)
            if (inside) withStyle(SpanStyle(fontFamily = arabic)) { append(piece) } else append(piece)
            start = end
        }
    }
}

internal fun isArabic(letter: Char): Boolean =
    letter in '\u0600'..'\u06FF' || letter in '\u0750'..'\u077F' || letter in '\u08A0'..'\u08FF' || letter in '\uFB50'..'\uFDFF' || letter in '\uFE70'..'\uFEFE'
