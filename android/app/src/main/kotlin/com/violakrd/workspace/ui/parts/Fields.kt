package com.violakrd.workspace.ui.parts

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola

/** A field with its name above it, as on the website. */
@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "",
    problem: String? = null,
    secret: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    next: ImeAction = ImeAction.Next,
    fills: ContentType? = null,
    lines: Int = 1,
    onDone: () -> Unit = {},
) {
    var shown by remember { mutableStateOf(false) }
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        // TalkBack reads the label together with the field, not as words of its own.
        Text(label, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = Viola.quiet)
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth().semantics { if (label.isNotBlank()) text = AnnotatedString(label); if (fills != null) contentType = fills },
            placeholder = { Text(hint, color = Viola.faint) },
            isError = problem != null,
            supportingText = problem?.let { { Text(it) } },
            singleLine = lines == 1,
            minLines = lines,
            shape = RoundedCornerShape(18.dp),
            visualTransformation = if (secret && !shown) PasswordVisualTransformation() else com.violakrd.workspace.ui.theme.brandLetters(),
            trailingIcon = if (!secret) null else ({
                IconButton(onClick = { shown = !shown }) {
                    Icon(if (shown) Icons.EyeOff else Icons.Eye, if (shown) "Hide password" else "Show password", Modifier.size(20.dp), Viola.quiet)
                }
            }),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (secret) KeyboardType.Password else keyboard, imeAction = if (lines > 1) ImeAction.Default else next,
                capitalization = if (secret || keyboard == KeyboardType.Email) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
                autoCorrectEnabled = !(secret || keyboard == KeyboardType.Email),
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }, onGo = { onDone() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF141517), unfocusedContainerColor = Color(0xFF141517), errorContainerColor = Color(0xFF1C1313),
                focusedBorderColor = Viola.cream, unfocusedBorderColor = Viola.line, cursorColor = Viola.cream,
            ),
        )
    }
}
