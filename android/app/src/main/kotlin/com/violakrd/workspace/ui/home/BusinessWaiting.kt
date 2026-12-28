package com.violakrd.workspace.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.ui.parts.MainButton
import com.violakrd.workspace.ui.parts.Panel
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A client who was approved but has no business yet. It asks again by itself. */
@Composable
fun BusinessWaiting(onCheck: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); onCheck() } }
    Column(Modifier.fillMaxSize().padding(LocalRoom.current).verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Panel(Modifier.widthIn(max = 440.dp).fillMaxWidth(), padding = PaddingValues(24.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Link, null, Modifier.size(34.dp), Viola.cream)
                Text("Waiting to be linked", Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(
                    "Your account is ready. Viola still has to link it to your business. Your calendar, files and reports then open here by themselves.",
                    Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = Viola.quiet, textAlign = TextAlign.Center,
                )
                MainButton("Check again", Modifier.padding(top = 8.dp).fillMaxWidth(), busy = busy) { scope.launch { busy = true; onCheck(); busy = false } }
            }
        }
    }
}
