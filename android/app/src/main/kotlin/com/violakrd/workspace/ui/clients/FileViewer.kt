package com.violakrd.workspace.ui.clients

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.violakrd.workspace.core.ClientAsset
import com.violakrd.workspace.core.MediaKind
import com.violakrd.workspace.data.Downloads
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.io.File

/** Pictures, films, sound and PDFs on the whole screen. A swipe leads to the next one, and pictures come closer with two fingers. */
@Composable
fun FileViewer(files: List<ClientAsset>, first: ClientAsset, actions: FileActions, downloads: Downloads, address: (ClientAsset) -> HttpUrl, onOutside: (ClientAsset) -> Unit, onClose: () -> Unit) {
    val pager = rememberPagerState(files.indexOfFirst { it.id == first.id }.coerceAtLeast(0)) { files.size }
    var closeUp by remember { mutableStateOf(false) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !closeUp, key = { files.getOrNull(it)?.id ?: it }) { place ->
                val file = files.getOrNull(place) ?: return@HorizontalPager
                val isShown = pager.settledPage == place
                val source = address(file)
                when (file.kind) {
                    MediaKind.Image -> ZoomPicture(actions.picture(file, false), file.shownName, isShown) { closeUp = it }
                    MediaKind.Video, MediaKind.Audio -> if (isShown) Player(source.toString(), downloads.streams, isFilm = file.kind == MediaKind.Video, name = file.shownName) { onOutside(file) }
                    else -> Pages(downloads, source, file.name) { onOutside(file) }
                }
            }
            val file = files.getOrNull(pager.currentPage) ?: return@Box
            Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Color(0x66000000)).statusBarsPadding().padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                RoundButton(Icons.Close, "Close", size = 44.dp, onClick = onClose)
                Column(Modifier.weight(1f)) {
                    Words(file.shownName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    if (files.size > 1) Text("${pager.currentPage + 1} of ${files.size}", style = MaterialTheme.typography.labelSmall, color = Viola.quiet)
                }
                if (file.kind != MediaKind.Image) RoundButton(Icons.Outside, "Open in another app", size = 44.dp) { onOutside(file) }
                RoundButton(Icons.Download, "Save", size = 44.dp) { actions.onSave(file) }
                actions.onDelete?.let { delete -> RoundButton(Icons.Trash, "Delete", size = 44.dp) { delete(file) } }
            }
        }
    }
}

/** The phone's own reader draws one page at a time and is not made for two at once. */
internal class PdfPages(file: File) : AutoCloseable {
    private val reader = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
    private val turn = Mutex()
    private var isClosed = false
    val count = reader.pageCount

    suspend fun page(number: Int, width: Int): Bitmap? = turn.withLock {
        if (isClosed) return null
        try { withContext(Dispatchers.IO) {
            reader.openPage(number).use { page ->
                val picture = Bitmap.createBitmap(width, (width.toLong() * page.height / page.width).toInt().coerceIn(1, width * 4), Bitmap.Config.ARGB_8888)
                picture.eraseColor(android.graphics.Color.WHITE)
                page.render(picture, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                picture
            }
        } } finally { if (isClosed) reader.close() }
    }

    /** A page that is still being drawn closes the reader when it is ready. */
    override fun close() {
        if (isClosed) return
        isClosed = true
        if (turn.tryLock()) reader.close()
    }
}

@Composable
internal fun Pages(downloads: Downloads, address: HttpUrl, name: String, onOutside: () -> Unit) {
    var pages by remember { mutableStateOf<PdfPages?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(address) {
        val file = downloads.copy(address, name)
        val opened = file?.let { withContext(Dispatchers.IO) { runCatching { PdfPages(it) }.getOrNull() } }
        if (opened == null) failed = true else pages = opened
    }
    DisposableEffect(pages) { onDispose { pages?.close() } }
    val open = pages
    when {
        failed -> Box(Modifier.fillMaxSize(), Alignment.Center) { CannotShow("This PDF cannot be shown here", onOutside) }
        open == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { Waiting() }
        else -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = constraints.maxWidth.coerceAtMost(1600)
            LazyColumn(contentPadding = PaddingValues(top = 110.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(open.count) { number ->
                    val picture by produceState<Bitmap?>(null, open, number, width) { value = open.page(number, width) }
                    val shown = picture
                    if (shown == null) Box(Modifier.fillMaxWidth().aspectRatio(0.707f).background(Color(0xFF1B1B1B)), Alignment.Center) { Waiting() }
                    else Image(remember(shown) { shown.asImageBitmap() }, "Page ${number + 1} of ${open.count}", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                }
            }
        }
    }
}
