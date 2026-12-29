package com.violakrd.workspace.ui.assistant

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.violakrd.workspace.core.AiMessage
import com.violakrd.workspace.core.MarkBlock
import com.violakrd.workspace.core.Markdown
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.clients.Pages
import com.violakrd.workspace.ui.clients.ZoomPicture
import com.violakrd.workspace.ui.parts.RoundButton
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Words
import com.violakrd.workspace.ui.theme.isArabic
import java.util.Locale
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

internal class ShownFile(val name: String, val address: HttpUrl, val isPicture: Boolean)

/** A picture or a PDF on the whole screen, with ways to save it and to send it on. */
@Composable
internal fun FileSheet(person: SignedIn, file: ShownFile, onSave: () -> Unit, onClose: () -> Unit) =
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (file.isPicture) ZoomPicture(file.address, file.name, true) {} else Pages(person.graph.downloads, file.address, file.name) { person.openFile(file.address, file.name) }
            Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Color(0x66000000)).statusBarsPadding().padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                RoundButton(Icons.Close, "Close", size = 44.dp, onClick = onClose)
                Words(file.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                RoundButton(Icons.Share, "Share", size = 44.dp) { person.scope.launch { person.graph.downloads.share(file.address, file.name)?.let { person.tell(it, isProblem = true) } } }
                RoundButton(Icons.Download, "Save", size = 44.dp, onClick = onSave)
            }
        }
    }

internal fun shareWords(context: Context, words: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words)
    try { context.startActivity(Intent.createChooser(send, null)) } catch (_: ActivityNotFoundException) {}
}

/** An answer without its signs, as a person would read it out. Code and tables are left out. */
internal fun spoken(text: String): String {
    fun read(blocks: List<MarkBlock>): List<String> = blocks.flatMap { block ->
        when (block) {
            is MarkBlock.Heading -> listOf(block.words.plain + ".")
            is MarkBlock.Paragraph -> listOf(block.words.plain)
            is MarkBlock.Item -> listOf(block.words.plain)
            is MarkBlock.Quote -> read(block.blocks)
            is MarkBlock.Code, is MarkBlock.Table, MarkBlock.Rule -> emptyList()
        }
    }
    return read(Markdown.read(text)).filter { it.isNotBlank() }.joinToString("\n")
}

/** The phone's own voice. */
@Stable
internal class Voice(private val context: Context) {
    /** The message that is read right now. */
    var reads: String? by mutableStateOf(null)
        private set
    private var speaker: TextToSpeech? = null
    private var isReady = false

    fun read(message: AiMessage, onNoVoice: () -> Unit) {
        val wasRead = reads
        stop()
        if (wasRead == message.key) return
        reads = message.key
        fun speak() {
            val voice = speaker ?: return
            val text = spoken(message.content)
            // Few phones have a Kurdish voice. An Arabic one can at least read the letters.
            val wanted = if (text.count(::isArabic) > text.length / 3) listOf(Locale.forLanguageTag("ckb"), Locale.forLanguageTag("ku"), Locale.forLanguageTag("ar")) else listOf(Locale.ENGLISH)
            val language = wanted.firstOrNull { voice.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }
            if (text.isBlank() || language == null) { reads = null; onNoVoice(); return }
            voice.language = language
            val parts = text.chunked(TextToSpeech.getMaxSpeechInputLength() - 1)
            parts.forEachIndexed { place, part -> voice.speak(part, if (place == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (place == parts.lastIndex) message.key else "part") }
        }
        if (isReady) return speak()
        speaker = TextToSpeech(context) { status ->
            isReady = status == TextToSpeech.SUCCESS
            speaker?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) { if (reads == id) reads = null }
                @Deprecated("Android still asks for it") override fun onError(id: String?) { reads = null }
            })
            if (isReady) speak() else { reads = null; onNoVoice() }
        }
    }

    fun stop() { reads = null; if (isReady) speaker?.stop() }

    fun close() { reads = null; speaker?.shutdown(); speaker = null; isReady = false }
}
