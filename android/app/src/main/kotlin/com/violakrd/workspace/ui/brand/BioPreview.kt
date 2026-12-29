package com.violakrd.workspace.ui.brand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.theme.Icons
import java.time.Instant

/** Custom fonts of a page that this phone can read, by their family. */
val LocalBioFonts = staticCompositionLocalOf<Map<String, FontFamily>> { emptyMap() }

/**
 * The page as a visitor sees it on a phone, drawn by the app from the same values as on the website. It has its own
 * text sizes, so the phone's large text does not change what visitors get.
 */
@Composable
fun BioLookOf(page: BioPage, now: Instant, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, 1f), LocalLayoutDirection provides if (page.isRightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        val panel = bioColor(page.color("panel"), Color.White)
        val text = bioColor(page.color("text"), Color.Black)
        val muted = bioColor(page.color("muted"), Color.Gray)
        val isSheet = page.look("cardStyle") == "sheet"
        Column(modifier.background(panel).padding(start = if (isSheet) 14.dp else 20.dp, end = if (isSheet) 14.dp else 20.dp, top = if (isSheet) 14.dp else 21.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Top(page, isSheet, text)
            Spacer(Modifier.height(if (isSheet) 50.dp else 37.dp))
            if (page.shows("avatar")) Photo(page, text)
            if (page.shows("kicker") && page.copy("kicker").isNotEmpty()) Row(Modifier.padding(bottom = 9.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                val accent = bioColor(page.color("accent"))
                Box(Modifier.size(6.dp).background(accent, CircleShape))
                BioWords(page.copy("kicker"), page, "kicker", 12f, accent, 700, .12f)
            }
            if (page.shows("title")) BioWords(page.title, page, "title", if (isSheet) 24f else 31f, text, 600, if (isSheet) 0f else -.02f, 1.2f, TextAlign.Center)
            if (page.shows("bio") && page.description.isNotEmpty()) BioWords(page.description, page, "bio", 16f, if (isSheet) text else muted, 400, 0f, 1.6f, TextAlign.Center, Modifier.padding(top = 8.dp))
            page.open?.now(now)?.let { (isOpen, words) -> OpenLine(page, isOpen, words, now, text) }
            val links = if (page.shows("links")) page.links.filter { it.isLive } else emptyList()
            val small = links.filter { it.isSmall }
            val rows = links - small.toSet()
            if (small.isNotEmpty()) FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) { for (link in small) Box(Modifier.size(44.dp), Alignment.Center) { LinkIcon(link.icon, bioColor(page.color("iconText")), Modifier.size(26.dp)) } }
            Spacer(Modifier.height(30.dp))
            if (page.shows("linksHeading") && (page.copy("sectionTitle").isNotEmpty() || page.shows("linkCount"))) Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                BioWords(page.copy("sectionTitle"), page, "sectionTitle", 18f, text, 600, modifier = Modifier.weight(1f, fill = false))
                if (page.shows("linkCount")) BioWords("${rows.size.toString().padStart(2, '0')} ${page.copy("linkCountSuffix")}", page, "linkCount", 12f, muted, 400, .14f)
            }
            if (links.isEmpty()) { if (page.shows("emptyLinks") && page.copy("emptyLinks").isNotEmpty()) BioWords(page.copy("emptyLinks"), page, "emptyLinks", 15f, muted, 400, 0f, 1.6f, TextAlign.Center, Modifier.fillMaxWidth().border(1.dp, bioColor(page.color("line")), RoundedCornerShape(page.size("linkRadius").dp)).padding(horizontal = 12.dp, vertical = 26.dp)) }
            else if (page.look("linkLayout") == "grid") Column(verticalArrangement = Arrangement.spacedBy(page.size("linkGap").dp)) {
                for (pair in rows.chunked(2)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(page.size("linkGap").dp)) { for (link in pair) LinkButton(link, page, text, muted, Modifier.weight(1f).fillMaxHeight()); if (pair.size == 1) Spacer(Modifier.weight(1f)) }
            } else Column(verticalArrangement = Arrangement.spacedBy(page.size("linkGap").dp)) { for (link in rows) LinkButton(link, page, text, muted, Modifier.fillMaxWidth()) }
            Foot(page, text, muted)
        }
    }
}

/** The page with what lies around it. */
@Composable
fun BioPreview(page: BioPage, now: Instant, modifier: Modifier = Modifier) {
    if (page.look("cardStyle") != "floating") return BioLookOf(page, now, modifier.fillMaxWidth())
    val round = RoundedCornerShape(page.size("radius").dp)
    val glow = page.has("glow")
    val first = bioColor(page.color("glow1"), Color.Transparent)
    val second = bioColor(page.color("glow2"), Color.Transparent)
    val ring = bioColor(page.color("line"), Color.Transparent)
    val hasRings = page.has("deco")
    Box(modifier.fillMaxWidth().clipToBounds().background(bioColor(page.color("page"))).drawBehind {
        if (glow) {
            drawRect(Brush.radialGradient(listOf(first, Color.Transparent), Offset(0f, 0f), size.width))
            drawRect(Brush.radialGradient(listOf(second, Color.Transparent), Offset(size.width, size.height), size.width))
        }
        if (hasRings) for (part in 1..3) drawCircle(ring.copy(alpha = .5f), size.width * .22f * part, Offset(size.width, 0f), style = Stroke(1.dp.toPx()))
    }.padding(horizontal = 14.dp, vertical = 22.dp)) {
        BioLookOf(page, now, Modifier.fillMaxWidth().shadow((page.size("shadow") / 4).dp, round).clip(round).border(1.dp, bioColor(page.color("cardBorder"), Color.Transparent), round))
    }
}

@Composable
private fun Top(page: BioPage, isSheet: Boolean, text: Color) = Row(Modifier.fillMaxWidth().height(if (isSheet) 40.dp else 43.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    val button = bioColor(page.color("topButton"), Color.White)
    val ink = bioColor(page.color("topButtonText"), text)
    val shape: Shape = if (isSheet) RoundedCornerShape(14.dp) else CircleShape
    val side = if (isSheet) 40.dp else 44.dp
    if (page.look("brandStyle") == "name") Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        val name = page.copy("brandName").ifEmpty { page.title }
        if (page.shows("brand")) Box(Modifier.size(36.dp).background(bioColor(page.color("accentSoft")), RoundedCornerShape(12.dp)), Alignment.Center) { Text(name.trim().take(1).uppercase(), color = bioColor(page.color("iconText")), fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif) }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (page.shows("brand")) BioWords(name, page, "brand", 15f, text, 700, .1f, most = 1)
            if (page.shows("brandTag") && page.copy("brandTag").isNotEmpty()) BioWords(page.copy("brandTag"), page, "brandTag", 12f, bioColor(page.color("muted")), 400, .17f, most = 1)
        }
    } else if (page.shows("brand")) Box(Modifier.size(side).clip(shape).background(button), Alignment.Center) {
        if (page.look("brandStyle") == "viola") ViolaMark(Modifier.size(22.dp), ink)
        else if (page.avatar.isEmpty()) Text(page.title.trim().take(1).uppercase(), color = ink, fontWeight = FontWeight.Bold)
        else AsyncImage(LocalBioMedia.current(page.avatar), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    } else Spacer(Modifier.size(1.dp))
    if (page.shows("shareButton")) Box(Modifier.size(side).clip(shape).background(button), Alignment.Center) { Icon(Icons.Share, null, Modifier.size(18.dp), ink) }
}

internal fun photoShape(name: String): Shape = when (name) { "square" -> RoundedCornerShape(0.dp); "rounded" -> RoundedCornerShape(22); else -> CircleShape }

@Composable
private fun Photo(page: BioPage, text: Color) {
    val hasRing = page.has("avatarRing")
    val shape = photoShape(page.look("avatarShape"))
    val isWhole = page.look("avatarFit") == "contain"
    val back = bioColor(page.color("avatarBg"))
    Box(Modifier.padding(bottom = 15.dp).then(if (hasRing) Modifier.border(1.dp, bioColor(page.color("line")), shape).padding(6.dp) else Modifier).size(page.size("avatarSize").coerceIn(48, 220).dp).clip(shape).background(if (hasRing || page.avatar.isEmpty()) back else Color.Transparent), Alignment.Center) {
        if (page.avatar.isEmpty()) Text(page.title.trim().take(1).uppercase(), Modifier.alpha(.6f), color = text, fontSize = 38.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Serif)
        else AsyncImage(LocalBioMedia.current(page.avatar), null, Modifier.fillMaxSize(if (hasRing && isWhole) .76f else 1f), contentScale = if (isWhole) ContentScale.Fit else ContentScale.Crop)
    }
}

@Composable
private fun OpenLine(page: BioPage, isOpen: Boolean, words: String, now: Instant, text: Color) {
    var isWeek by remember { mutableStateOf(false) }
    val hasWeek = page.shows("hoursWeek")
    Row(Modifier.padding(top = 4.dp).heightIn(min = 44.dp).then(if (hasWeek) Modifier.clickable { isWeek = !isWeek } else Modifier), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(Color(if (isOpen) 0xFF23A55A else 0xFFD8574A), CircleShape))
        Text(words, color = text, fontSize = 13.sp)
        if (hasWeek) Icon(Icons.Down, if (isWeek) "Hide the week" else "Show the week", Modifier.size(14.dp).rotate(if (isWeek) 180f else 0f), text)
    }
    if (hasWeek && isWeek) Column(Modifier.widthIn(max = 300.dp).fillMaxWidth().background(bioColor(page.color("button"), Color.White), RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 6.dp)) {
        page.open?.nextWeek(now)?.forEachIndexed { place, day ->
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), Arrangement.SpaceBetween) {
                Column { Text(day.day, color = text, fontSize = 14.sp, fontWeight = if (place == 0) FontWeight.Bold else null); if (day.name.isNotEmpty()) Text(day.name, color = text, fontSize = 12.sp) }
                Text(day.time, color = text, fontSize = 14.sp, fontWeight = if (place == 0) FontWeight.Bold else null)
            }
        }
    }
}

@Composable
private fun LinkButton(link: BioLink, page: BioPage, text: Color, muted: Color, modifier: Modifier) {
    val layout = page.look("linkLayout")
    val shape = RoundedCornerShape(page.size("linkRadius").dp)
    val icon = page.size("iconSize").coerceIn(24, 96).dp
    val ink = bioColor(page.color("iconText"))
    val isTile = page.has("iconTile")
    val isOwn = link.icon !in BioLink.icons
    val whole = modifier.clip(shape).background(bioColor(page.color("button"), Color.White)).then(if (page.has("linkBorder")) Modifier.border(1.dp, bioColor(page.color("line")), shape) else Modifier).heightIn(min = page.size("linkHeight").coerceIn(44, 160).dp)
    val picture = @Composable { Box(Modifier.size(icon).then(if (isTile) Modifier.clip(RoundedCornerShape(minOf(13, page.size("linkRadius") * 8 / 10).dp)).background(bioColor(page.color("iconBg"))) else Modifier), Alignment.Center) { LinkIcon(link.icon, ink, Modifier.fillMaxSize(if (isTile) (if (isOwn) .72f else .52f) else if (isOwn) 1f else .62f)) } }
    val words = @Composable { side: TextAlign ->
        val isPlain = layout == "classic"
        BioWords(link.title, page, "linkTitle", if (isPlain) 16f else 14f, text, if (isPlain) 600 else 500, if (isPlain) 0f else -.012f, 1.3f, side)
        if (link.subtitle.isNotEmpty()) BioWords(link.subtitle, page, "linkSubtitle", 14f, muted, 400, 0f, 1.4f, side)
    }
    val end = @Composable {
        when (page.look("linkAction")) {
            "arrow" -> Box(Modifier.size(32.dp).background(bioColor(page.color("accentSoft")), CircleShape), Alignment.Center) { Icon(Icons.Outside, null, Modifier.size(16.dp), ink) }
            "menu" -> Icon(Icons.More, null, Modifier.size(20.dp).alpha(.55f), text)
        }
    }
    when (layout) {
        "grid" -> Box(whole) {
            Column(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 12.dp, vertical = 18.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { picture(); words(TextAlign.Center) }
            Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) { end() }
        }
        "center", "text" -> Box(whole.padding(8.dp), Alignment.Center) {
            if (layout == "center") Box(Modifier.align(Alignment.CenterStart)) { picture() }
            Column(Modifier.padding(horizontal = if (layout == "center") icon + 8.dp else 44.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) { words(TextAlign.Center) }
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)) { end() }
        }
        else -> Row(whole.padding(horizontal = 13.dp, vertical = 10.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { picture(); Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { words(TextAlign.Start) }; end() }
    }
}

@Composable
private fun Foot(page: BioPage, text: Color, muted: Color) = Column(Modifier.padding(top = 28.dp), Arrangement.spacedBy(11.dp), Alignment.CenterHorizontally) {
    val line = page.copy("bottomLine").trim()
    if (line.isNotEmpty()) Text(buildAnnotatedString { for ((words, number) in phoneParts(line)) if (number == null) append(words) else withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append(words) } }, color = text, fontSize = 14.sp, lineHeight = 1.6.em, textAlign = TextAlign.Center)
    if (page.shows("footer")) {
        if (page.shows("footerRule")) Box(Modifier.size(34.dp, 1.dp).background(bioColor(page.color("line"))))
        if (page.copy("footerText").isNotEmpty()) BioWords(page.copy("footerText"), page, "footer", 12f, muted, 400, .06f, 1.6f, TextAlign.Center)
        if (page.shows("footerBrand")) BioWords(page.copy("footerBrand").ifEmpty { page.title }, page, "footerBrand", 12f, text, 400, .08f, modifier = Modifier.alpha(.7f))
    }
    if (page.shows("madeBy")) Text(buildAnnotatedString { append("Developed by "); withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Viola Agency") } }, Modifier.padding(top = 10.dp), color = text, fontSize = 13.sp)
}

/** A text in the style that the page gives to this element. A zero there keeps the ordinary size. */
@Composable
private fun BioWords(words: String, page: BioPage, element: String, size: Float, color: Color, weight: Int, spacing: Float = 0f, height: Float = 1.3f, align: TextAlign? = null, modifier: Modifier = Modifier, most: Int = Int.MAX_VALUE) {
    val own = page.text(element)
    val family = LocalBioFonts.current[own.font] ?: if (own.font == "serif") FontFamily.Serif else FontFamily.SansSerif
    Text(
        if (own.isUpper) words.uppercase() else words, modifier, color, maxLines = most, textAlign = align,
        style = TextStyle(fontFamily = family, fontSize = (if (own.size > 0) own.size.toFloat() else size).sp, fontWeight = FontWeight((if (own.weight > 0) own.weight.toInt() else weight).coerceIn(1, 1000)),
            // Letters of Arabic and Kurdish words belong together.
            letterSpacing = (if (own.spacing != 0.0) own.spacing.toFloat() else if (page.isRightToLeft) 0f else spacing).em, lineHeight = (if (own.height > 0) own.height.toFloat() else height).em),
    )
}
