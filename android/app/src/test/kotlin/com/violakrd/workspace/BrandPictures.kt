package com.violakrd.workspace

import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.brand.*
import com.violakrd.workspace.ui.planning.FormBody
import com.violakrd.workspace.ui.shell.Tab
import java.io.File
import java.time.Instant
import java.time.YearMonth
import kotlinx.serialization.Serializable
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@Serializable private data class Briefs(val submissions: List<LogoBrief>)
@Serializable private data class Links(val links: List<BriefLink>)
@Serializable private data class Works(val reports: List<PublishedWork>)
@Serializable private data class Fonts(val files: List<SharedFont>)

/** Logo Brief, Font and the published report. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h1500dp-xhdpi", application = android.app.Application::class)
class BrandPictures : Pictures() {
    private val briefNow = Instant.parse("2026-12-29T09:00:00Z")
    private val briefs get() = read("logo-brief-list", Briefs.serializer()).submissions
    private val links get() = read("logo-brief-links", Links.serializer()).links

    private fun questions(name: String, step: Int, answers: LogoAnswers = briefs[0].data, problems: Map<String, String> = emptyMap()) = picture(name, Tab.Tools) { QuestionnaireContent(answers, step, problems, false, null, QuestionnaireActions()) }
    @Test fun step1() = questions("g17-logo-step1", 1)
    @Test fun step1Missing() = questions("g17-logo-step1-missing", 1, LogoAnswers(), LogoAnswers().problems(1))
    @Test fun step2() = questions("g17-logo-step2", 2)
    @Test fun step3() = questions("g17-logo-step3", 3)
    @Test fun step4() = questions("g17-logo-step4", 4)
    @Test fun step5() = questions("g17-logo-step5", 5)
    @Test @Config(fontScale = 1.6f) fun step2Large() = questions("g17-logo-step2-large-text", 2)
    @Test fun sent() = picture("g17-logo-sent", Tab.Tools) { QuestionnaireContent(LogoAnswers(), 1, emptyMap(), false, briefs[0], QuestionnaireActions(onList = {})) }
    @Test fun list() = picture("g17-logo-list", Tab.Tools) { BriefListContent(briefs, null, links, briefNow, BriefListActions(onForm = {}, onDelete = {})) }
    @Test fun listStaff() = picture("g17-logo-list-staff", Tab.Tools) { BriefListContent(briefs, "You're offline.", null, briefNow, BriefListActions()) }
    @Test fun listOffline() = picture("g17-logo-list-offline", Tab.Tools) { BriefListContent(null, "You're offline.", null, briefNow, BriefListActions()) }
    @Test fun listEmpty() = picture("g17-logo-list-empty", Tab.Tools) { BriefListContent(emptyList(), null, null, briefNow, BriefListActions()) }
    @Test @Config(qualifiers = "w412dp-h3000dp-xhdpi") fun details() = picture("g17-logo-details", Tab.Tools) { BriefContent(read("logo-brief-whole", LogoBriefDetails.serializer()), null, true, listOf(BriefBusiness("11", "Cafe Sample")), "https://workspace.example/logo-brief/share/abc", false, BriefActions()) }
    @Test fun linkForm() = picture("g17-logo-link-form", Tab.Tools) { FormBody("Edit link", "Save changes", null, false, {}, {}) { LinkFields(BriefLinkDraft(links[0])) {} } }

    private val fonts = listOf(DeskFont("1", "Sample Sans.ttf", File("a"), File("b"), File("a")), DeskFont("2", "Sample Kurdish.woff2", File("c"), problem = "Only TTF and OTF fonts can be changed. The original stays as it is.", isChosen = false))
    @Test @Config(qualifiers = "w412dp-h2200dp-xhdpi") fun font() = picture("g17-font", Tab.Tools) { FontContent(FontDeskState(fonts, mapOf(1 to "Sample Sans"), presets = mapOf("Viola" to mapOf(1 to "A")), note = "1 font could not be changed. The reason stands under the name."), read("shared-fonts", Fonts.serializer()).files, null, FontActions()) }
    @Test fun fontEmpty() = picture("g17-font-empty", Tab.Tools) { FontContent(FontDeskState(), emptyList(), null, FontActions()) }

    private val work get() = read("published-work", Works.serializer()).reports
    @Test fun published() = picture("g17-published", Tab.Tools) { PublishedContent(work, null, "r1", YearMonth.of(2026, 12), true, PublishedActions(onTable = {})) }
    @Test fun publishedEmpty() = picture("g17-published-empty", Tab.Tools) { PublishedContent(work, null, "r2", YearMonth.of(2026, 12), false, PublishedActions()) }

    @Test @Config(qualifiers = "w840dp-h1188dp-xhdpi") fun paper() {
        val long = briefs[0].copy(data = briefs[0].data.copy(aboutBusiness = "We bake fresh bread every morning, and our cakes travel to the whole city. ".repeat(40), logoIdea = "نانێک کە لە خۆر دەچێت. ".repeat(6)))
        val paper = BriefPaper(long, emptyList()) { _, bold -> if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT }
        org.junit.Assert.assertTrue(paper.pages in 2..5)
        val sheets = android.graphics.Bitmap.createBitmap(420 * paper.pages, 594, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheets).apply { drawColor(android.graphics.Color.WHITE) }
        for (page in 0 until paper.pages) { canvas.save(); canvas.translate(420f * page, 0f); paper.draw(canvas, page, 420f, 594f); canvas.restore() }
        File("build/pictures/g17-logo-paper.png").apply { parentFile!!.mkdirs() }.outputStream().use { sheets.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    // The builder of the report
    private fun json(name: String) = kotlinx.serialization.json.Json.parseToJsonElement(text(name)) as kotlinx.serialization.json.JsonObject
    private val book get() = reportBook(json("report-store")["workspace"] as kotlinx.serialization.json.JsonObject, json("report-store-clients"))
    private val december = ReportChoice(ReportPeriod.of(YearMonth.of(2026, 12)), setOf(ReportNetwork.Instagram, ReportNetwork.Facebook))
    private val colors = listOf(0xFF7A5C3E, 0xFF35524A, 0xFF8C3B4A).map { color -> android.graphics.Bitmap.createBitmap(300, 380, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(color.toInt()) } }
    private val drawn = ReportPictures({ _, bold -> if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT }, { null }, { post -> colors[post.code.hashCode().mod(3)].takeIf { post.pictures.isNotEmpty() } })
    private fun studio(name: String, state: StudioState) = picture(name, Tab.Tools) { androidx.compose.runtime.CompositionLocalProvider(LocalReportPictures provides drawn) { StudioContent(state, StudioActions()) } }
    @Test @Config(qualifiers = "w412dp-h1900dp-xhdpi") fun studioClients() = studio("g17-report-clients", StudioState(book, december, now = briefNow, step = "Fetching Instagram for Cafe Sample", working = "s1"))
    @Test @Config(qualifiers = "w412dp-h1900dp-xhdpi", fontScale = 1.6f) fun studioClientsLarge() = studio("g17-report-clients-large-text", StudioState(book, december.copy(period = ReportPeriod.weekOf(java.time.LocalDate.of(2026, 12, 29))), now = briefNow, unsaved = 1))
    @Test @Config(qualifiers = "w412dp-h2600dp-xhdpi") fun studioBuilder() = studio("g17-report-builder", StudioState(book, december.copy(only = "s1"), now = briefNow, part = 1))
    @Test @Config(qualifiers = "w412dp-h1900dp-xhdpi") fun studioSources() = studio("g17-report-sources", StudioState(book, december, now = briefNow, part = 2, keys = 2, log = "Synced 2 of 3 clients. Skipped 1 without matching profiles."))
    @Test fun studioOffline() = studio("g17-report-offline", StudioState(null, null, "You're offline."))
    @Test @Config(qualifiers = "w412dp-h1900dp-xhdpi") fun studioForm() = picture("g17-report-form", Tab.Tools) { FormBody("Edit client", "Save client", null, false, {}, {}) { ClientFields(ReportClientDraft(book.clients.first())) {} } }

    @Test fun monthlyPaper() {
        val whole = json("report-store")["workspace"] as kotlinx.serialization.json.JsonObject
        val clients = whole["clients"] as kotlinx.serialization.json.JsonArray
        val first = clients.first() as kotlinx.serialization.json.JsonObject
        // Fourteen posts fill a first page, a whole one and part of a third.
        val posts = (first["posts"] as kotlinx.serialization.json.JsonArray).first() as kotlinx.serialization.json.JsonObject
        val many = kotlinx.serialization.json.JsonArray(List(14) { place -> kotlinx.serialization.json.JsonObject(posts + mapOf("url" to kotlinx.serialization.json.JsonPrimitive("https://www.instagram.com/p/N$place/"), "code" to kotlinx.serialization.json.JsonPrimitive("N$place"), "type" to kotlinx.serialization.json.JsonPrimitive(if (place % 3 == 0) "Reel" else "Image"))) })
        val book = reportBook(kotlinx.serialization.json.JsonObject(whole + ("clients" to kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonObject(first + ("posts" to many))) + clients.drop(1)))), json("report-store-clients"))
        val paper = MonthlyPaper(book, december, java.time.LocalDate.of(2026, 12, 29), drawn.face, drawn.logo, drawn.post)
        org.junit.Assert.assertEquals(listOf(3, 9, 2, 0, 0), paper.sheets.map { it.posts.size })
        val sheets = android.graphics.Bitmap.createBitmap(604 * paper.sheets.size, 842, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheets).apply { drawColor(android.graphics.Color.WHITE) }
        for (page in paper.sheets.indices) { canvas.save(); canvas.translate(604f * page, 0f); canvas.clipRect(0f, 0f, 595f, 842f); paper.draw(canvas, page, 595f, 842f); canvas.restore() }
        File("build/pictures/g17-report-paper.png").outputStream().use { sheets.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    // Bio Link

    @Serializable private data class BioList(val profiles: List<BioSummary>)
    @Serializable private data class BioOwners(val clients: List<BioClient>)
    private val bioPages get() = read("bio-pages", BioList.serializer()).profiles
    private val bioClients get() = read("bio-clients", BioOwners.serializer()).clients
    private val cedar get() = BioPage(json("bio-page") as kotlinx.serialization.json.JsonObject).with("avatar", "")
    private fun bioAddress(page: BioSummary) = if (page.address?.ready == true) "https://${page.address!!.host}" else "https://workspace.example/bio-link/${page.slug}"
    private fun bio(name: String, section: BioSection, page: BioPage? = cedar, change: (BioState) -> BioState = { it }) = picture(name, Tab.Tools) {
        BioEditorContent(change(BioState("cedar-cafe", page, section = section, address = "https://cedar.violakrd.com", clients = bioClients, stats = read("bio-stats", BioStats.serializer()))), briefNow, BioActions())
    }
    private fun bioList(name: String, pages: List<BioSummary>?, problem: String? = null) = picture(name, Tab.Tools) { BioPagesContent(pages, problem, briefNow, ::bioAddress, BioPagesActions()) }
    @Test fun bioList() = bioList("g17-bio-list", bioPages)
    @Test @Config(fontScale = 1.6f) fun bioListLarge() = bioList("g17-bio-list-large-text", bioPages)
    @Test fun bioListEmpty() = bioList("g17-bio-list-empty", emptyList())
    @Test fun bioListOffline() = bioList("g17-bio-list-offline", null, "You're offline.")
    @Test fun bioOverview() = bio("g17-bio-overview", BioSection.Overview) { it.copy(isChanged = true, problem = "You're offline.") }
    @Test @Config(qualifiers = "w412dp-h4600dp-xhdpi") fun bioProfile() = bio("g17-bio-profile", BioSection.Profile)
    @Test @Config(qualifiers = "w412dp-h2600dp-xhdpi") fun bioLinks() = bio("g17-bio-links", BioSection.Links, cedar.linked(cedar.links + BioLink.new()))
    @Test fun bioInsights() = bio("g17-bio-insights", BioSection.Insights, cedar.showing("monthlySummary", true)) { it.copy(message = BioMessage("پوختەی مانگ", "سڵاو {name}، مانگی پێشوو ١٢٤٠ کەس پەڕەکەتیان بینیوە.", 1240)) }
    @Test @Config(qualifiers = "w412dp-h6400dp-xhdpi") fun bioLooks() = bio("g17-bio-appearance", BioSection.Looks) { it.copy(isPhotoHard = true) }
    @Test fun bioSearch() = bio("g17-bio-search", BioSection.Search)
    @Test @Config(qualifiers = "w412dp-h2600dp-xhdpi", fontScale = 1.6f) fun bioLinksLarge() = bio("g17-bio-links-large-text", BioSection.Links)
    @Test @Config(qualifiers = "w1100dp-h900dp-xhdpi") fun bioTablet() = bio("g17-bio-tablet", BioSection.Overview)

    private fun preview(name: String, page: BioPage) = picture(name, Tab.Tools) { BioSheetBody("Preview", {}) { BioPreview(page, briefNow, androidx.compose.ui.Modifier) } }
    @Test fun bioPreview() = preview("g17-bio-preview-modern", cedar)
    private fun styled(id: String, theme: Int) = BioLooks.styles.first { it.id == id }.let { style -> style.shows.entries.fold(cedar.looking(style.theme).looking(BioLooks.themes[theme].colors)) { page, (key, on) -> page.showing(key, on) } }
    @Test fun bioPreviewClassic() = preview("g17-bio-preview-classic", styled("classic", 1).saying("footerText", "Made with care"))
    @Test fun bioPreviewTiles() = preview("g17-bio-preview-tiles", styled("tiles", 5))
    @Test fun bioPreviewKurdish() = preview("g17-bio-preview-kurdish", styled("modern", 7).with("language", "ckb").with("title", "کافێی سێدار").with("description", "قاوەی لەسەرخۆ و کێکی تازە.").let { page -> page.linked(page.links.mapIndexed { place, link -> link.titled(listOf("مینیو", "واتساپ", "شوێنمان", "ئینستاگرام", "کۆن")[place]).described(if (place == 0) "خواردنەوەی زستان" else "") }) })

    @Test fun bioNew() = picture("g17-bio-new", Tab.Tools) { BioSheetBody("New page", {}) { NewBioForm(NewBioState(bioClients, null, bioPages, "Nova Gym", "nova-gym", bioClients[2], problem = "Could not load this logo. Press Create again to make the page without the logo."), {}, {}, {}) {} } }
    @Test fun bioAddresses() = picture("g17-bio-address", Tab.Tools) { BioSheetBody("Address · Blue Hill Homes", {}) { BioAddressContent(bioPages[2], bioPages[2].address, "https://workspace.example/bio-link", null, false, {}, {}) {} } }
    private val mark get() = LogoArt.of(android.graphics.Bitmap.createBitmap(200, 120, android.graphics.Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).drawOval(20f, 10f, 180f, 110f, android.graphics.Paint(1).apply { color = 0xFF6B3F22.toInt() }) })
    private fun face(@Suppress("UNUSED_PARAMETER") arabic: Boolean, bold: Boolean) = if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
    @Test fun bioCode() = picture("g17-bio-code", Tab.Tools) { BioSheetBody("QR code · Cedar Cafe", {}) { BioCodeContent(bioPages[1], "https://cedar.violakrd.com", mark, ::face, {}) {} } }
    @Test fun bioLogo() = picture("g17-bio-logo", Tab.Tools) { BioSheetBody(LogoUse.Photo.title, {}) { ClientLogoContent(LogoUse.Photo, cedar, bioClients, null, bioClients[0], mark, false, {}) { _, _ -> } } }

    /** The files that people print. A separate reader checks them. */
    @Test fun bioCodeFiles() {
        for (shape in QrShape.entries) for (card in listOf(null, QrCard("#3b271c", "#fbeee0", "کافێی سێدار", "cedar.violakrd.com"))) {
            val art = QrArt("https://cedar.violakrd.com", "#17131b", shape, mark, card, ::face)
            val name = "build/pictures/qr-${shape.name.lowercase()}-${if (card == null) "code" else "card"}"
            File("$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { art.bitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            File("$name.svg").writeText(art.svg())
        }
    }
}
