package com.violakrd.workspace.ui.theme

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle

/**
 * Text that people wrote. A sentence can hold Kurdish and English, and Compose picks one family for all of it, so the
 * Arabic letters get the brand's Kurdish font here.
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
    Text(
        text = remember(text, arabic) { brandText(text, arabic) },
        modifier = modifier, style = style, color = color, maxLines = maxLines, textAlign = align,
        overflow = TextOverflow.Ellipsis,
    )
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
