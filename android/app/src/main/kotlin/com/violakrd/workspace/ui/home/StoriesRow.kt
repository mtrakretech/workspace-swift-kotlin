package com.violakrd.workspace.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.core.StoryFeed
import com.violakrd.workspace.core.StoryPerson
import com.violakrd.workspace.ui.parts.Portrait
import com.violakrd.workspace.ui.parts.tick
import com.violakrd.workspace.ui.stories.storyCircle
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.Words

/** The circles of everyone who has a story, one's own first. */
@Composable
fun StoriesRow(feed: StoryFeed, onOpen: (StoryPerson) -> Unit, onAdd: () -> Unit, sending: Float? = null) {
    val mine = feed.mine
    LazyRow(contentPadding = PaddingValues(horizontal = 10.dp)) {
        if (feed.can.post || mine != null) item("mine") {
            val name = when {
                sending != null -> "Posting…"
                mine == null || mine.hasReady || mine.hasFailed -> "Your story"
                else -> "Preparing…"
            }
            Box {
                StoryCircle(name, feed.me.name, feed.me.avatar, mine, feed, if (mine == null) "Add a story" else "Watch your story", mine?.unread ?: 0, sending) {
                    if (mine == null) onAdd() else onOpen(mine)
                }
                if (feed.can.post) AddMark(Modifier.align(Alignment.TopEnd).padding(top = 47.dp), onAdd)
            }
        }
        items(feed.others, key = { it.id }) { person ->
            StoryCircle(person.name.substringBefore(' '), person.name, person.avatar, person, feed, "Watch the story of ${person.name}" + if (person.hasNew) ", new" else "", 0) { onOpen(person) }
        }
    }
}

@Composable
private fun AddMark(modifier: Modifier, onAdd: () -> Unit) {
    val view = LocalView.current
    // The touch field is larger than the mark, as a finger needs.
    Box(
        modifier.size(38.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { view.tick(); onAdd() }.semantics { contentDescription = "Add a story" },
        Alignment.Center,
    ) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(Viola.night).padding(3.dp).clip(CircleShape).background(Color.White), Alignment.Center) {
            Icon(Icons.Plus, null, Modifier.size(15.dp), Color(0xFF111111))
        }
    }
}

@Composable
private fun StoryCircle(name: String, fullName: String, avatar: String?, person: StoryPerson?, feed: StoryFeed, words: String, unread: Int, sending: Float? = null, onClick: () -> Unit) {
    val view = LocalView.current
    Column(
        Modifier.width(84.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { view.tick(); onClick() }
            .clearAndSetSemantics { contentDescription = if (unread > 0) "$words, $unread new comments" else words; onClick { onClick(); true } }
            .padding(vertical = 2.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(76.dp).storyCircle(person?.id), Alignment.Center) {
            if (sending != null) Sending(sending) else if (person != null) Ring(person, feed)
            Portrait(avatar, fullName, 66.dp, ring = Color.Transparent, fill = Color(0xFF2A2A2E))
            if (unread > 0) Box(
                Modifier.align(Alignment.TopEnd).defaultMinSize(20.dp, 20.dp).clip(CircleShape).background(Color(0xFFEF4444)).border(2.dp, Viola.night, CircleShape).padding(horizontal = 6.dp),
                Alignment.Center,
            ) { Text(if (unread > 99) "99+" else "$unread", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color.White) }
        }
        Words(name, Modifier.widthIn(max = 80.dp), style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = Color(0xFFD4D4D8), maxLines = 1)
    }
}

/** Fills while a new story is on its way. */
@Composable
private fun Sending(share: Float) {
    val now by animateFloatAsState(share, label = "sending")
    Canvas(Modifier.size(76.dp)) {
        drawCircle(Color(0x40FFFFFF), 36.dp.toPx(), style = Stroke(2.5.dp.toPx()))
        drawArc(Viola.cream, -90f, 360 * now.coerceAtLeast(.03f), false, Offset(2.dp.toPx(), 2.dp.toPx()), Size(72.dp.toPx(), 72.dp.toPx()), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun Ring(person: StoryPerson, feed: StoryFeed) {
    val colors = remember(person, feed.settings) { feed.ring(person)?.mapNotNull(::parseColor)?.takeIf { it.size == 2 } }
    val failed = person.hasFailed
    Canvas(Modifier.size(76.dp)) {
        val brush = when {
            failed -> SolidColor(Color(0xFFEF4444))
            colors != null -> Brush.linearGradient(colors, Offset(0f, size.height), Offset(size.width, 0f))
            else -> SolidColor(Color(0xFF6F6F79))
        }
        drawCircle(brush, 36.dp.toPx(), style = Stroke(if (failed || colors != null) 2.5.dp.toPx() else 2.dp.toPx()))
    }
}

/** Further down Home: who has something new. It leads back up to the circles. */
@Composable
fun NewStories(people: List<StoryPerson>, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    Row(
        modifier.height(36.dp).clip(CircleShape).background(Color(0xEB2A2A2E)).border(1.dp, Color(0x38FFFFFF), CircleShape)
            .clickable(role = Role.Button) { view.tick(); onClick() }
            .semantics(mergeDescendants = true) { contentDescription = "New stories from ${people.joinToString(", ") { it.name }}. Go up" }
            .padding(start = 11.dp, end = 6.dp),
        Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.Up, null, Modifier.size(18.dp), Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            for (person in people.take(3)) Portrait(person.avatar, person.name, 26.dp, ring = Color(0xB3FFFFFF), fill = Color(0xFF2A2A2E))
        }
    }
}

