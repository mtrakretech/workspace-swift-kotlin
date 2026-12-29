package com.violakrd.workspace.ui.stories

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.data.OwnStickers
import com.violakrd.workspace.ui.parts.success
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.planning.picture
import com.violakrd.workspace.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val OWN_NAME = "My stickers"
private const val COLUMNS = 12

/** All stickers in their groups, and the pictures somebody brought along. [own] is null for who may not post photos. */
@Composable
internal fun BoxScope.StickerTray(shown: Boolean, own: OwnStickers?, isFull: Boolean, onOwn: (ImageBitmap) -> Unit, onAdd: (StoryExtras.Sticker) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var error by remember(shown) { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    if (own != null && shown) LaunchedEffect(own) { if (own.all == null) own.load() }
    fun run(work: suspend () -> Unit) {
        if (isBusy) return
        isBusy = true; error = null
        scope.launch { try { work() } catch (problem: IOException) { error = problem.message } finally { isBusy = false } }
    }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { address ->
        if (address != null && own != null) run {
            val picture = withContext(Dispatchers.IO) { try { context.picture(address, OwnStickers.SIDE * 2) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } } ?: throw IOException("This picture cannot be opened here. Try a PNG.")
            own.add(picture); view.success()
        }
    }
    StorySheet(shown, "Stickers", onClose, full = true, back = PaneGround, scrolls = false) {
        if (isFull) Text("This story already has ${StoryLimits.STICKERS} stickers. Remove one first.", style = MaterialTheme.typography.bodyMedium, color = Viola.late)
        else StickerShelves(
            own?.let { it.all.orEmpty() }, error, isBusy, onPick = { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
            onOwn = { file -> run { val picture = own?.open(file) ?: throw IOException("This sticker is not on your phone any more."); view.tick(); onOwn(picture.asImageBitmap()) } },
            onRemove = { file -> run { own?.remove(file) } },
        ) { one -> view.tick(); onAdd(StoryExtras.Sticker("badge", one.text, x = 50f, y = 38f, size = StoryLimits.firstSize("badge"), look = one.look, move = one.move)) }
    }
}

@Composable
internal fun ColumnScope.StickerShelves(own: List<File>?, error: String?, isBusy: Boolean, onPick: () -> Unit, onOwn: (File) -> Unit, onRemove: (File) -> Unit, onAdd: (StickerIdea) -> Unit) {
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val ownCells = if (own == null) 0 else own.size + 1
    /** The names of the shelves, with where each begins in the grid. */
    val starts = remember(ownCells) {
        buildList {
            var at = 0
            if (ownCells > 0) { add(OWN_NAME to 0); at = ownCells + 1 }
            for (group in stickerGroups) { add(group.name to at); at += group.stickers.size + 1 }
        }
    }
    val chosen by remember(starts) { derivedStateOf { if (!grid.canScrollForward && grid.canScrollBackward) starts.lastIndex else starts.indexOfLast { it.second <= grid.firstVisibleItemIndex }.coerceAtLeast(0) } }
    Pills(starts.map { it.first }, chosen) { scope.launch { grid.animateScrollToItem(starts[it].second) } }
    Problem(error)
    LazyVerticalGrid(GridCells.Fixed(COLUMNS), Modifier.weight(1f).fillMaxWidth(), grid, contentPadding = PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        fun title(name: String) = item("title $name", span = { GridItemSpan(COLUMNS) }, contentType = "title") { Words(name, Modifier.padding(top = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Viola.quiet) }
        if (own != null) {
            title(OWN_NAME)
            item("add", span = { GridItemSpan(COLUMNS / 4) }, contentType = "own") { NewSticker(isBusy, own.size >= OwnStickers.MOST, onPick) }
            items(own, key = { it.name }, span = { GridItemSpan(COLUMNS / 4) }, contentType = { "own" }) { file -> OwnSticker(file, { onOwn(file) }) { onRemove(file) } }
        }
        for (group in stickerGroups) {
            title(group.name)
            items(group.stickers, key = { it.text }, span = { GridItemSpan(COLUMNS / 2) }, contentType = { "sticker" }) { one ->
                Box(
                    Modifier.fillMaxWidth().height(82.dp).pane(RoundedCornerShape(22.dp)).clickable(role = Role.Button) { onAdd(one) }.semantics { contentDescription = "Add ${one.text}" }, Alignment.Center,
                ) { StickerLook(StoryExtras.Sticker("badge", one.text, look = one.look, move = one.move), if (one.text.length > 15) 9.dp else if (one.text.length > 11) 11.dp else 14.dp) }
            }
        }
    }
}

@Composable
private fun NewSticker(isBusy: Boolean, isFull: Boolean, onPick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.aspectRatio(1f).pane(shape).border(1.dp, Viola.cream.copy(alpha = .5f), shape).clickable(enabled = !isBusy && !isFull, role = Role.Button, onClick = onPick)
            .semantics(mergeDescendants = true) { contentDescription = if (isFull) "Remove a sticker to add another" else "Add your own PNG" },
        Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) { Icon(Icons.Plus, null, Modifier.size(22.dp), if (isFull) Viola.quiet else Viola.cream); Text(if (isBusy) "…" else if (isFull) "Full" else "PNG", style = MaterialTheme.typography.labelMedium, color = Viola.quiet, maxLines = 1) }
}

@Composable
private fun OwnSticker(file: File, onUse: () -> Unit, onRemove: () -> Unit) = Box(Modifier.aspectRatio(1f)) {
    AsyncImage(file, null, Modifier.fillMaxSize().pane(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onUse).semantics { contentDescription = "Add your sticker" }.padding(8.dp))
    Box(Modifier.align(Alignment.TopEnd).size(36.dp).clickable(role = Role.Button, onClick = onRemove).semantics { contentDescription = "Delete this sticker" }.padding(6.dp).background(Color(0xE61C1C20), CircleShape), Alignment.Center) { Icon(Icons.Close, null, Modifier.size(12.dp), Color.White) }
}
