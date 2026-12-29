package com.violakrd.workspace.ui.tools

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.parts.*
import com.violakrd.workspace.ui.planning.*
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola

private class Service(val color: Color, val name: String, val icon: ImageVector, vararg val items: String)

private val services = listOf(
    Service(Color(0xFFBD6282), "Brand Identity", Icons.Fingerprint, "Brand Identity Development", "Logo Design & Visual Identity Systems", "Brand Guidelines & Creative Direction"),
    Service(Color(0xFFCB6848), "Media Production", Icons.Video, "Content Production", "Professional Videography & Photography", "Video Production & Post-Production"),
    Service(Color(0xFF5968BB), "Design & Visuals", Icons.Palette, "Graphic Design & Marketing Visuals", "Motion Graphics & Animation", "3D Design, CGI & Visual Effects (VFX)"),
    Service(Color(0xFF438577), "IT Technology", Icons.Code, "Website Design & Development", "Mobile Application Development", "UI/UX Design & Digital Product Interfaces"),
    Service(Color(0xFF9A732F), "Business Systems", Icons.Store, "POS & Cashier Systems", "Digital Menu Systems For Restaurants & Cafes"),
    Service(Color(0xFF9565B0), "Social Marketing", Icons.Megaphone, "Social Media & Campaign Management", "Digital Advertising & Ads Management", "Account Promotion & Sponsoring"),
    Service(Color(0xFF377EAA), "Professional Printing", Icons.Printer, "Business Cards & Stationery", "Brochures, Flyers & Posters", "Packaging, Labels & Custom Print Solutions"),
    Service(Color(0xFFBA6273), "Wedding Events", Icons.Gem, "Wedding Photography & Videography", "Engagement & Graduation Coverage", "Highlight Reels & Visual Storytelling"),
)

@Composable
fun ServicesScreen(onBack: () -> Unit, startsWith: Int = -1) {
    val room = LocalRoom.current
    var open by rememberSaveable { mutableIntStateOf(startsWith) }
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Services", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = room.calculateBottomPadding() + 16.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally,
        ) {
            Text("Tap a service to explore", style = MaterialTheme.typography.bodyMedium, color = Viola.quiet)
            services.forEachIndexed { place, service ->
                val isOpen = place == open
                val turn by animateFloatAsState(if (isOpen) 180f else 0f, label = "arrow")
                Panel(
                    Modifier.widthIn(max = 640.dp).fillMaxWidth().semantics { stateDescription = if (isOpen) "Open" else "Closed" }, onClick = { open = if (isOpen) -1 else place }, padding = PaddingValues(12.dp),
                    fill = Brush.horizontalGradient(listOf(service.color.copy(alpha = if (isOpen) 0.62f else 0.42f), service.color.copy(alpha = if (isOpen) 0.34f else 0.16f))), line = service.color.copy(alpha = 0.55f),
                ) {
                    Column(Modifier.animateContentSize()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x33000000)), Alignment.Center) { Icon(service.icon, null, Modifier.size(21.dp), Color.White) }
                            Text(service.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Icon(Icons.Down, null, Modifier.size(20.dp).rotate(turn), Viola.text)
                        }
                        if (isOpen) Column(Modifier.padding(start = 58.dp, top = 10.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp)) { for (item in service.items) Text(item, style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            }
        }
    }
}

private class Plan(val name: String, vararg own: String) {
    val items = own.toList() + listOf("Product & interior styling direction", "Monthly content planning and captions", "Moodboard & seasonal theme", "Targeted Ads Management")
}

private val plans = listOf(
    Plan("STANDARD", "4 Posts (Realistic Photo/Graphic)", "2 Reels", "Social Media Grid"),
    Plan("PLUS", "6 Posts (Realistic Photo/Graphic)", "3 Videos (Reel/Motion Visual/3D CGI)", "Social Media Grid and Story Design"),
    Plan("PREMIUM", "Unlimited Posts (Realistic Photo/Graphic)", "Unlimited Videos (Reel/Motion Visual/3D CGI)", "Social Media Grid and Story Design"),
)

@Composable
fun PackagesScreen(onBack: () -> Unit) {
    val room = LocalRoom.current
    Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding())) {
        Header("Packages", onBack = onBack)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 720.dp
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = room.calculateBottomPadding() + 16.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally,
            ) {
                Text("Investment & packages", style = MaterialTheme.typography.titleLarge, color = Viola.cream)
                if (isWide) Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(14.dp)) { plans.forEachIndexed { place, plan -> PlanCard(plan, place == 1, Modifier.weight(1f).fillMaxHeight()) } }
                else plans.forEachIndexed { place, plan -> PlanCard(plan, place == 1, Modifier.fillMaxWidth()) }
                Text("Tailored Plans Available Upon Request", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium, color = Viola.quiet, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun PlanCard(plan: Plan, isFeatured: Boolean, modifier: Modifier) = Panel(modifier, line = if (isFeatured) Viola.cream.copy(alpha = 0.6f) else null, padding = PaddingValues(20.dp)) {
    Box(Modifier.clip(CircleShape).background(if (isFeatured) Viola.cream else Viola.inset).padding(horizontal = 18.dp, vertical = 8.dp)) {
        Text(plan.name, style = MaterialTheme.typography.titleMedium, color = if (isFeatured) Viola.onCream else Viola.cream)
    }
    Text("Deliverables", Modifier.padding(top = 16.dp, bottom = 10.dp), style = MaterialTheme.typography.labelLarge, color = Viola.quiet)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (item in plan.items) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Check, null, Modifier.padding(top = 3.dp).size(16.dp), Viola.cream)
            Text(item, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
