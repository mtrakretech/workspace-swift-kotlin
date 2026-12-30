package com.violakrd.workspace.ui.tools

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.violakrd.workspace.ui.brand.ViolaMark
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.reachesUp
import com.violakrd.workspace.ui.shell.underHeader
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.ArrowOut
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola
import com.violakrd.workspace.ui.theme.WeddingRing
import com.violakrd.workspace.ui.theme.rememberMoves

private class Service(val color: Color, val name: String, val icon: ImageVector, vararg val items: String)

private val services = listOf(
    Service(Color(0xFFBD6282), "Brand Identity", Icons.Fingerprint, "Brand Identity Development", "Logo Design & Visual Identity Systems", "Brand Guidelines & Creative Direction"),
    Service(Color(0xFFCB6848), "Media Production", Icons.Video, "Content Production", "Professional Videography & Photography", "Video Production & Post-Production"),
    Service(Color(0xFF5968BB), "Design & Visuals", Icons.Palette, "Graphic Design & Marketing Visuals", "Motion Graphics & Animation", "3D Design, CGI & Visual Effects (VFX)"),
    Service(Color(0xFF438577), "IT Technology", Icons.Code, "Website Design & Development", "Mobile Application Development", "UI/UX Design & Digital Product Interfaces"),
    Service(Color(0xFF9A732F), "Business Systems", Icons.Store, "POS & Cashier Systems", "Digital Menu Systems For Restaurants & Cafes"),
    Service(Color(0xFF9565B0), "Social Marketing", Icons.Megaphone, "Social Media & Campaign Management", "Digital Advertising & Ads Management", "Account Promotion & Sponsoring"),
    Service(Color(0xFF377EAA), "Professional Printing", Icons.Printer, "Business Cards & Stationery", "Brochures, Flyers & Posters", "Packaging, Labels & Custom Print Solutions"),
    Service(Color(0xFFBA6273), "Wedding Events", WeddingRing, "Wedding Photography & Videography", "Engagement & Graduation Coverage", "Highlight Reels & Visual Storytelling"),
)

@Composable
fun ServicesScreen(onBack: () -> Unit, startsWith: Int = -1) {
    val room = LocalRoom.current
    var open by rememberSaveable { mutableIntStateOf(startsWith) }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Services", onBack = onBack)
        Column(
            Modifier.reachesUp().fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = underHeader(4.dp), bottom = room.calculateBottomPadding() + 16.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally,
        ) {
            services.forEachIndexed { place, service -> ServiceCard(service, place == open, Modifier.widthIn(max = 640.dp).fillMaxWidth().arriving(place)) { open = if (place == open) -1 else place } }
        }
    }
}

/** One service. Pressed, its colour rises from the bottom, a ring of light leaves it, and what belongs to it comes line by line. */
@Composable
private fun ServiceCard(service: Service, isOpen: Boolean, modifier: Modifier, onPress: () -> Unit) {
    val moves = rememberMoves()
    val time = if (moves) 700 else 0
    val rise by animateFloatAsState(if (isOpen) 1f else 0f, tween(time, easing = Glide), label = "colour")
    val sign by animateColorAsState(if (isOpen) Color.White else service.color, tween(time / 2), label = "sign")
    val size by animateFloatAsState(if (isOpen) 21f else 16f, tween(time, easing = Glide), label = "name")
    val flash = remember { Animatable(1f) }
    val spot = remember { BringIntoViewRequester() }
    var wasOpen by remember { mutableStateOf(isOpen) }
    LaunchedEffect(isOpen) {
        if (isOpen && !wasOpen && moves) { flash.snapTo(0f); flash.animateTo(1f, tween(500)) }
    }
    LaunchedEffect(isOpen) {
        // The last ones would open behind the bar. It is measured when it has its whole height.
        if (isOpen && !wasOpen) { kotlinx.coroutines.delay(time / 2L); spot.bringIntoView() }
        wasOpen = isOpen
    }
    val deep = remember(service) { lerp(service.color, Color.Black, 0.32f) }
    Box(modifier.bringIntoViewRequester(spot)) {
        Panel(
            Modifier.fillMaxWidth().semantics { stateDescription = if (isOpen) "Open" else "Closed" }, onClick = onPress, padding = PaddingValues(0.dp),
            fill = Brush.verticalGradient(listOf(service.color.copy(alpha = 0.18f), service.color.copy(alpha = 0.04f))), line = service.color.copy(alpha = 0.25f + 0.75f * rise),
        ) {
            Column(
                Modifier.fillMaxWidth().drawBehind {
                    val high = this.size.height * rise
                    if (high > 0) drawRect(Brush.linearGradient(listOf(service.color, deep), Offset.Zero, Offset(this.size.width, this.size.height)), Offset(0f, this.size.height - high), Size(this.size.width, high))
                }.padding(16.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(sign.copy(alpha = 0.16f)), Alignment.Center) { Icon(service.icon, null, Modifier.size(22.dp), sign) }
                    Text(service.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.copy(fontSize = size.sp, lineHeight = (size + 7).sp), color = Color.White)
                    Icon(Icons.Down, null, Modifier.size(20.dp).rotate(180 * rise), Color.White.copy(alpha = 0.6f))
                }
                AnimatedVisibility(isOpen, enter = expandVertically(tween(time, easing = Glide)) + fadeIn(tween(time / 3)), exit = shrinkVertically(tween(time, easing = Glide)) + fadeOut(tween(time / 4))) {
                    Column(Modifier.padding(top = 14.dp)) { service.items.forEachIndexed { place, item -> Offering(item, place, moves) } }
                }
            }
        }
        if (flash.value < 1f) Box(
            Modifier.matchParentSize().graphicsLayer { val grown = 0.94f + 0.18f * flash.value; scaleX = grown; scaleY = grown; alpha = 0.6f * (1 - flash.value) }.border(2.dp, service.color, PanelShape),
        )
    }
}

/** One thing of a service. Its line is drawn from the left, and its words follow. */
@Composable
private fun Offering(words: String, place: Int, moves: Boolean) {
    val here = remember { Animatable(if (moves) 0f else 1f) }
    LaunchedEffect(Unit) { here.animateTo(1f, tween(350, 120 + place * 70, Glide)) }
    Row(
        Modifier.fillMaxWidth().drawBehind { drawLine(Color.White.copy(alpha = 0.2f), Offset.Zero, Offset(size.width * here.value, 0f), 1.dp.toPx()) }
            .graphicsLayer { alpha = here.value; translationY = (1 - here.value) * 12.dp.toPx() }.padding(vertical = 15.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Text(words, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = Color.White)
        Icon(ArrowOut, null, Modifier.size(18.dp), Color.White.copy(alpha = 0.5f))
    }
}

private class Plan(val name: String, vararg own: String) {
    val items = own.toList() + listOf("Product & interior\nStyling direction", "Monthly content planning\nand captions", "Moodboard & seasonal theme", "Targeted Ads Management")
}

private val plans = listOf(
    Plan("STANDARD", "4 Posts\n(Realistic Photo/Graphic)", "2 Reels", "Social Media Grid"),
    Plan("PLUS", "6 Posts\n(Realistic Photo/Graphic)", "3 Videos\n(Reel/Motion Visual/3D CGI)", "Social Media Grid\nand Story Design"),
    Plan("PREMIUM", "Unlimited Posts\n(Realistic Photo/Graphic)", "Unlimited Videos\n(Reel/Motion Visual/3D CGI)", "Social Media Grid\nand Story Design"),
)
private val planLine = Color(0xFF34383E)
private val planWords = Color(0xFFF3F1E9)
private val planQuiet = Color(0xFFA5A8B2)

/** The three plans as on the website: under each other on a phone, beside each other where there is room. */
@Composable
fun PackagesScreen(onBack: () -> Unit) {
    val room = LocalRoom.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth > 650.dp
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = room.calculateTopPadding() + 68.dp, bottom = room.calculateBottomPadding() + 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = if (isWide) 980.dp else 360.dp), Arrangement.spacedBy(if (isWide) 44.dp else 32.dp)) {
                PlansTitle(isWide, Modifier.arriving(0))
                if (isWide) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    plans.forEachIndexed { place, plan -> PlanColumn(plan, place, Modifier.weight(1f).arriving(place + 1)) }
                } else plans.forEachIndexed { place, plan -> PlanColumn(plan, place, Modifier.fillMaxWidth().arriving(place + 1)) }
            }
        }
        // The page has its title in the frame at its top, so the bar does not say it again.
        RoundButton(Icons.Left, "Back", Modifier.padding(start = 20.dp, top = room.calculateTopPadding() + 12.dp), 44.dp, onClick = onBack)
    }
}

@Composable
private fun PlansTitle(isWide: Boolean, modifier: Modifier) = Box(modifier.fillMaxWidth().clip(CircleShape).background(Color(0xFF141819)).border(2.dp, planLine, CircleShape), Alignment.CenterStart) {
    Text(
        "INVESTMENT & PACKAGES", Modifier.fillMaxWidth().padding(start = 70.dp, end = 14.dp, top = 12.dp, bottom = 12.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium.copy(fontSize = if (isWide) 26.sp else 16.sp, fontWeight = FontWeight.Medium), color = planWords, textAlign = TextAlign.Center,
    )
    Box(Modifier.size(64.dp).clip(CircleShape).background(Viola.cream), Alignment.Center) { ViolaMark(Modifier.size(31.dp, 25.dp), Color.Black) }
}

@Composable
private fun PlanColumn(plan: Plan, place: Int, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(16.dp)) {
    val isMain = place == 1
    Box(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(CircleShape).then(if (isMain) Modifier.background(Viola.cream) else Modifier.border(2.dp, planLine, CircleShape)).padding(vertical = 8.dp),
        Alignment.Center,
    ) {
        Text(plan.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp), color = if (isMain) Color(0xFF211B0F) else planWords)
    }
    val shape = RoundedCornerShape(38.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Color(0xFF131315)).background(Brush.linearGradient(listOf(Color(0x08FFFFFF), Color(0x20FFFFFF), Color(0x08FFFFFF)))).border(2.dp, planLine, shape).padding(28.dp),
        Arrangement.spacedBy(18.dp),
    ) {
        Text("Deliverables:", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodySmall, color = planQuiet)
        for (item in plan.items) Text(
            buildAnnotatedString {
                if (item.startsWith("Unlimited")) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Unlimited") }
                append(item.removePrefix("Unlimited"))
            },
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = (-0.3).sp), color = planWords,
        )
    }
    if (place == 2) Text("Tailored Plans\nAvailable Upon\nRequest", Modifier.fillMaxWidth().padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Light), color = planQuiet, textAlign = TextAlign.Center)
}
