package com.violakrd.workspace.ui.chats

import android.content.Context
import android.graphics.Paint
import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every emoji this phone can draw, in groups, with a name to search for. */
internal object EmojiBook {
    class One(val text: String, val name: String)
    class Group(val name: String, val icon: ImageVector, val all: List<One>)

    val quick = listOf("👍", "❤️", "🙏", "🤣", "🔥", "👌", "😁")

    /** Read once, away from the drawing: it asks the phone's font about a thousand signs. */
    val groups: List<Group> by lazy {
        val paint = Paint()
        fun make(name: String, icon: ImageVector, vararg ranges: IntRange) = Group(name, icon, ranges.flatMap { it }.mapNotNull { sign(it, paint) })
        listOf(
            make("Smileys", Icons.Smile, 0x1F600..0x1F64F, 0x1F910..0x1F92F, 0x1F970..0x1F97A, 0x1FAE0..0x1FAE8),
            make("People", Icons.Hand, 0x1F442..0x1F4AA, 0x1F590..0x1F596, 0x1F918..0x1F91F, 0x1F930..0x1F93E, 0x1F9B5..0x1F9DF, 0x1FAF0..0x1FAF8),
            make("Nature", Icons.Leaf, 0x1F400..0x1F43F, 0x1F980..0x1F9AE, 0x1F330..0x1F344, 0x1F30D..0x1F321, 0x2600..0x2604, 0x26C4..0x26C5),
            make("Food", Icons.Fork, 0x1F345..0x1F37F, 0x1F950..0x1F96F, 0x1F9C0..0x1F9CB),
            make("Activity", Icons.Ball, 0x1F380..0x1F3C6, 0x1F3C8..0x1F3D3, 0x26BD..0x26BE, 0x1F947..0x1F94F),
            make("Places", Icons.Car, 0x1F680..0x1F6C5, 0x1F3D4..0x1F3F0, 0x1F5FB..0x1F5FF, 0x1F6F4..0x1F6FC),
            make("Things", Icons.Bulb, 0x231A..0x231B, 0x1F4AB..0x1F53D, 0x1F56F..0x1F570, 0x1F9E0..0x1F9FF),
            make("Symbols", Icons.Heart, 0x2763..0x2764, 0x1F493..0x1F49F, 0x2705..0x2705, 0x2728..0x2728, 0x274C..0x274C, 0x2753..0x2757, 0x1F534..0x1F535, 0x1F7E0..0x1F7EB, 0x26A0..0x26A1, 0x2B50..0x2B50),
        )
    }

    private fun sign(code: Int, paint: Paint): One? {
        val plain = String(Character.toChars(code))
        val name = Character.getName(code)?.lowercase() ?: return null
        val isPicture = if (Build.VERSION.SDK_INT < 28) true else UCharacter.hasBinaryProperty(code, UProperty.EMOJI)
        val standsAlone = if (Build.VERSION.SDK_INT < 28) code >= 0x1F000 else UCharacter.hasBinaryProperty(code, UProperty.EMOJI_PRESENTATION)
        return if (isPicture && paint.hasGlyph(plain)) One(if (standsAlone) plain else plain + "\uFE0F", name) else null
    }

    fun found(words: String): List<One> {
        val wanted = words.lowercase().split(' ').filter { it.isNotEmpty() }
        return groups.flatMap { it.all }.filter { one -> wanted.all { it in one.name } }.distinctBy { it.text }
    }

    private const val KEY = "chat-emoji"
    private fun store(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun recent(context: Context): List<String> = store(context).getString(KEY, null)?.split(' ')?.filter { it.isNotEmpty() } ?: quick
    fun use(one: String, context: Context) = store(context).edit { putString(KEY, (listOf(one) + recent(context).filter { it != one }).take(24).joinToString(" ")) }
}

/** Groups on top, search under them, and all emoji: in place of the keyboard, and over a message for a reaction. */
@Composable
internal fun EmojiPanel(modifier: Modifier = Modifier, onChoose: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    var words by remember { mutableStateOf("") }
    val recent = remember { EmojiBook.recent(context) }
    val groups by produceState(emptyList<EmojiBook.Group>()) { value = withContext(Dispatchers.Default) { EmojiBook.groups } }
    val found = remember(words, groups) { if (words.isBlank()) null else EmojiBook.found(words) }
    // Where each group begins in the grid: its name takes one place.
    val starts = remember(groups) { groups.runningFold(recent.size + 1) { at, group -> at + group.all.size + 1 } }
    val now by remember(starts) { derivedStateOf { starts.indexOfLast { it <= grid.firstVisibleItemIndex } } }
    fun choose(one: String) { EmojiBook.use(one, context); onChoose(one) }

    Column(modifier.padding(horizontal = 12.dp).padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
        Row {
            @Composable fun Tab(name: String, icon: ImageVector, place: Int) = Box(
                Modifier.weight(1f).height(40.dp).clip(CircleShape).clickable(role = Role.Tab) { words = ""; scope.launch { grid.scrollToItem(if (place < 0) 0 else starts[place]) } }.semantics { contentDescription = name }, Alignment.Center,
            ) { Icon(icon, null, Modifier.size(20.dp), if (now == place || place < 0 && now < 0) Viola.cream else ChatLook.soft) }
            Tab("Recent", Icons.Clock, -1)
            groups.forEachIndexed { place, group -> Tab(group.name, group.icon, place) }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(CircleShape).background(ChatLook.cards[0]).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(Icons.Search, null, Modifier.size(17.dp), ChatLook.soft)
            ChatField(words, "Search", { words = it }, Modifier.weight(1f), letters(16), most = 40)
        }
        LazyVerticalGrid(GridCells.Adaptive(42.dp), Modifier.weight(1f, fill = false), grid, contentPadding = PaddingValues(bottom = 12.dp)) {
            fun part(name: String, all: List<String>) {
                item(name, { GridItemSpan(maxLineSpan) }, "name") { Text(name.uppercase(), Modifier.padding(top = 6.dp, bottom = 2.dp), style = letters(12), color = ChatLook.faint) }
                items(all.size, { "$name ${all[it]}" }, contentType = { "sign" }) { place ->
                    Box(Modifier.height(46.dp).clip(CircleShape).clickable(role = Role.Button) { choose(all[place]) }, Alignment.Center) { Text(all[place], fontSize = 28.sp, color = Color.White) }
                }
            }
            if (found != null) part("Found", found.map { it.text }) else {
                part("Recent", recent)
                for (group in groups) part(group.name, group.all.map { it.text }.distinct())
            }
        }
    }
}
