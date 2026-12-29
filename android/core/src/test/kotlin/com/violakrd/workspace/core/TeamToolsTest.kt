package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class TeamToolsTest {
    private val board = WorkspaceJson.decodeFromString(BoardShape.serializer(), Fixtures.text("inspiration")).board
    private val now = Instant.parse("2026-12-28T11:00:00Z")

    @kotlinx.serialization.Serializable private class BoardShape(val board: InspirationBoard)

    @Test fun `an idea opens its post or its picture`() {
        assertEquals(listOf("insp_2", "insp_1"), board.ideas("custom-coffee").map { it.id })
        assertEquals("/clients-calendar/workspace/inspiration/images/team-bbb.jpg", board.cover("custom-coffee"))
        assertNull(board.cover("custom-cars"))
        val (photo, post, old) = board.items
        assertFalse(photo.opensLink)
        assertNull(photo.linkWords)
        assertTrue(post.opensLink)
        assertEquals("Instagram", post.linkWords)
        // The link of an old idea stands in its note, and is not shown twice.
        assertEquals("https://example.com/look", old.link)
        assertEquals("", old.words)
        assertEquals("example.com", old.linkWords)
        assertTrue(old.opensLink)
        // Our own photo with a link stays a photo.
        assertFalse(post.copy(linkPreview = false).opensLink)
        assertNull(Idea.platformOf("https://notinstagram.com/x"))
        assertEquals("X", Idea.platformOf("www.x.com/a"))
    }

    @Test fun `changing the words of an old idea keeps its link`() {
        val old = board.items[2]
        val written = old.written("Nice cut", now)
        assertEquals("https://example.com/look", written.sourceUrl)
        assertEquals("Nice cut", written.words)
        assertEquals(old.createdAt, written.createdAt)
        assertEquals("https://www.a.com", old.linked("www.a.com", now).sourceUrl)
        assertNull(old.linked("", now).link)
    }

    @Test fun `a board keeps everything the app does not change`() {
        val text = WorkspaceJson.encodeToString(InspirationBoard.serializer(), board)
        assertEquals(board, WorkspaceJson.decodeFromString(InspirationBoard.serializer(), text))
        val renamed = board.renamed("custom-coffee", " Cafes ")
        assertEquals(listOf("Cafes", "Cafes", "مۆدە"), renamed.items.map { it.category })
        assertEquals(listOf("insp_3"), board.without("custom-coffee").items.map { it.id })
        assertEquals("""{"items":[],"categories":[],"revision":0}""", WorkspaceJson.encodeToString(InspirationBoard.serializer(), InspirationBoard()))
        assertEquals("A category with this name already exists.", board.problem("coffee SHOPS"))
        assertNull(board.problem("Coffee shops", own = "custom-coffee"))
        val new = Idea.new(board.categories[0], "/x.jpg", "", "Hello", now = now)
        assertEquals("Hello", new.title)
        assertEquals(new, board.with(new).items.first())
        assertTrue(Regex("custom-[a-z0-9-]{1,80}").matches(InspirationBoard.Category.new("A").id))
    }

    @Test fun `a category gets a sign from its name`() {
        assertEquals(CategorySign.Coffee, CategorySign.of("Coffee shops"))
        assertEquals(CategorySign.Car, CategorySign.of("Cars"))
        assertEquals(CategorySign.Other, CategorySign.of("مۆدە"))
        assertEquals(CategorySign.Other, CategorySign.of("Scarves"))
    }

    @Test fun `a login goes whole to the server and never into a log`() {
        val login = SavedLogin(3, "Test", "https://a.example.com", null, "secret-word", "", null)
        assertFalse("secret-word" in login.toString())
        assertEquals("""{"id":3,"name":"Test","url":"https://a.example.com","email":null,"password":"secret-word","codes":null,"twoFactor":null}""", login.body().toString())
        assertNull(login.problem)
        assertEquals("The website needs to start with https:// or http://.", login.copy(url = "javascript:alert(1)").problem)
        assertNull(login.copy(url = "javascript:alert(1)").site)
    }

    @Test fun `the accounts close after a minute away`() {
        val lock = AwayLock(60_000)
        assertFalse(lock.back(5))
        lock.left(1_000)
        assertFalse(lock.back(60_000))
        // Leaving twice counts from the second time.
        lock.left(70_000)
        assertFalse(lock.isSince(1_000))
        assertTrue(lock.isSince(70_000))
        assertTrue(lock.back(130_000))
        assertFalse(lock.isSince(70_000))
    }

    @Test fun `support knows who may be called and what waits`() {
        val home = WorkspaceJson.decodeFromString(SupportHome.serializer(), Fixtures.text("support"))
        assertEquals(listOf(false, true), home.threads.map { it.approved })
        assertEquals(listOf("Video or reel", "Direct conversation"), home.threads.map { it.title })
        assertEquals("+0000000000", home.callable)
        assertNull(home.copy(email = "a@example.com?bcc=b@example.com").writable)
        assertTrue(home.isManager)
        assertEquals(2, WorkspaceJson.decodeFromString(SupportTalk.serializer(), Fixtures.text("support-thread")).messages.size)
    }

    @Test fun `feedback shows the newest first`() {
        val page = WorkspaceJson.decodeFromString(FeedbackPage.serializer(), Fixtures.text("feedback"))
        assertEquals(listOf(4, 5), page.newestFirst.map { it.rating })
        assertTrue(page.newestFirst[1].isClient)
        assertEquals(4, page.own?.rating)
    }

    private val ads = WorkspaceJson.decodeFromString(Campaigns.serializer(), Fixtures.text("sponsor-campaigns"))

    @Test fun `campaigns are ordered with the empty ones last`() {
        fun order(by: CampaignOrder) = by.sort(ads.campaigns, now).map { it.id }
        assertEquals(listOf("103", "102", "101"), order(CampaignOrder.Newest))
        assertEquals(listOf("103", "101", "102"), order(CampaignOrder.Ending))
        assertEquals(listOf("103", "101", "102"), order(CampaignOrder.Cheap))
        assertEquals(listOf("101", "103", "102"), order(CampaignOrder.Costly))
        assertEquals(listOf("103", "101", "102"), order(CampaignOrder.Name))
        assertEquals(listOf("Test Cafe", "Test Shop"), ads.clients.map { it.name })
    }

    @Test fun `the sum keeps kinds of results apart`() {
        val sum = SponsorSum.of(ads.campaigns)
        assertEquals(160.5, sum.spend, 0.001)
        assertEquals(listOf(SponsorSum.Kind("messages", 250.0, 150.5)), sum.results)
        assertEquals(listOf("$0.602", "$0.60", "$1,234.50", "$0.00", "—"), listOf(0.602, 0.6, 1234.5, 0.0, null).map(SponsorWords::money))
        assertEquals("message", SponsorWords.one("messages"))
        assertEquals("1.80%", SponsorWords.rate(900, 50_000))
    }

    @Test fun `the time of a campaign in words`() {
        val (long, open, short) = ads.campaigns
        assertEquals("43 h left", long.timing(now).words)
        assertEquals("No end date", open.timing(now).words)
        assertEquals("6 h left", short.timing(now).words)
        assertTrue(short.timing(now).isSoon)
        assertEquals("Ended 28 Dec", short.timing(now.plusSeconds(86_400)).words)
        assertEquals("Until 30 Dec", long.copy(status = "paused").timing(now).words)
        assertEquals("2 days left", long.timing(now.minusSeconds(6 * 3600)).words)
    }

    @Test fun `periods follow the website`() {
        val monday = LocalDate.of(2026, 12, 28)
        assertEquals(monday to monday, SponsorPeriod.Week.days(monday))
        assertEquals(LocalDate.of(2026, 12, 21) to LocalDate.of(2026, 12, 27), SponsorPeriod.Week.days(monday.minusDays(1)))
        assertEquals(LocalDate.of(2026, 12, 22), SponsorPeriod.Seven.days(monday).first)
        assertEquals(LocalDate.of(2026, 11, 29), SponsorPeriod.Thirty.days(monday).first)
        val report = WorkspaceJson.decodeFromString(CampaignReport.serializer(), Fixtures.text("sponsor-report"))
        assertEquals(3, report.daily.size)
        assertEquals(monday, report.daily.last().day)
    }
}
