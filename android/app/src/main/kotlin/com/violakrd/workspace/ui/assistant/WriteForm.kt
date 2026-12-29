package com.violakrd.workspace.ui.assistant

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Viola AI writes a text for a board, and the person changes it before it goes there. */
@Composable
fun WriteForm(person: SignedIn, onAdd: suspend (String) -> Unit, onClose: () -> Unit) {
    val ai = person.workspace.assistant
    val models = remember { Remote(person) { ai.models() } }
    LaunchedEffect(Unit) { models.refresh() }
    var model by remember { mutableStateOf<AiModel?>(null) }
    var wish by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val chosen = model ?: models.value?.firstOrNull()
    FormSheet("Write with Viola AI", "Add to the board", { if (job != null) "Viola AI is still writing." else if (result.isBlank()) "Ask Viola AI for a text first." else if (result.length > 10_000) "This is too long. A card holds 10,000 letters." else null }, person, "The text is on the board.", { onAdd(result.trim()) }, onClose) {
        WriteFields(models.value.orEmpty(), chosen, { model = it }, wish, { wish = it.take(AiQuestion.MOST) }, result, { result = it }, job != null, problem ?: models.error) {
            val running = job
            if (running != null) { running.cancel(); return@WriteFields }
            if (wish.isBlank() || chosen == null) return@WriteFields
            result = ""
            problem = null
            job = scope.launch {
                try {
                    ai.ask(AiQuestion(wish.trim(), model = chosen.modelId)).collect { event ->
                        if (event is AiEvent.Words) result += event.more
                        if (event is AiEvent.Failed) problem = event.words
                    }
                } catch (_: WorkspaceError.SignedOut) {
                    person.expired()
                } catch (error: WorkspaceError) {
                    problem = error.message
                } finally {
                    job = null
                }
            }
        }
    }
}

@Composable
fun WriteFields(models: List<AiModel>, model: AiModel?, onModel: (AiModel) -> Unit, wish: String, onWish: (String) -> Unit, result: String, onResult: (String) -> Unit, busy: Boolean, problem: String?, onWrite: () -> Unit) {
    if (models.size > 1) Panel(Modifier.fillMaxWidth(), padding = PaddingValues(4.dp)) {
        ChoiceRow("Model", models.mapIndexed { place, one -> Option(place, one.displayName, isPlain = true) }, setOf(models.indexOf(model))) { onModel(models[it.first()]) }
    }
    Field("What do you need?", wish, onWish, hint = "Describe the content you need…", lines = 4)
    QuietButton(if (busy) "Stop" else if (result.isEmpty()) "Generate" else "Generate again", Modifier.fillMaxWidth(), if (busy) Icons.Close else Icons.Sparkles, Viola.cream, onWrite)
    if (problem != null) Text(problem, style = MaterialTheme.typography.bodyMedium, color = Viola.late)
    if (busy && result.isEmpty()) Waiting()
    if (result.isNotEmpty()) Field("The text", result, { if (!busy) onResult(it) }, lines = 8)
}
