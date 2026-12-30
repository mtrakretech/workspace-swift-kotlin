package com.violakrd.workspace.core

import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

class SiteIconTest {
    private val site = "https://app.example.com/".toHttpUrl()

    // The accounts of one service

    private fun login(id: Int, name: String, url: String? = null, email: String? = null) = SavedLogin(id, name, url, email)
    @kotlinx.serialization.Serializable private class Page(val items: List<SavedLogin>)

    @Test fun `accounts of one service stand together`() {
        val groups = LoginGroup.groups(WorkspaceJson.decodeFromString(Page.serializer(), Fixtures.text("ios-passwords-many")).items)
        assertEquals(listOf("Studio AI" to 3, "Stock photos" to 2, "Printing house" to 1), groups.map { it.name to it.logins.size })
        assertEquals(SavedLogin(name = "Studio AI", url = "https://studio.example.com/"), groups[0].another)
    }

    @Test fun `the website decides and the name helps`() {
        val groups = LoginGroup.groups(listOf(
            login(9, "Mail", "https://mail.example.com"), login(8, "studio", ""), login(7, "Studio", "http://www.Studio.example/login?next=1"), login(6, "Mail", "https://mail.example.org"),
            login(5, "STUDIO 2", "studio.example"), login(4, "Safe"), login(3, " safe "), login(2, ""), login(1, ""),
        ))
        assertEquals(listOf(listOf(9), listOf(8, 7, 5), listOf(6), listOf(4, 3), listOf(2), listOf(1)), groups.map { all -> all.logins.map { it.id } })
        assertEquals(groups.size, groups.map { it.id }.toSet().size)
    }

    @Test fun `a service with several names`() {
        fun name(vararg names: String) = LoginGroup("x", names.mapIndexed { place, one -> login(place, one, "https://www.photos.example.com/in") }).name
        assertEquals("Photos", name("Photos"))
        assertEquals("Photos Pro", name("Photos Pro", "photos pro 2"))
        assertEquals("photos.example.com", name("Cedar page", "Lake page"))
    }

    @Test fun `the search finds an email inside a service`() {
        val group = LoginGroup("x", listOf(login(1, "Studio", "https://studio.example.com", "one@example.com"), login(2, "Studio", "", "two@example.com")))
        assertEquals(listOf(listOf(2), listOf(1, 2), listOf(1, 2), emptyList()), listOf("TWO@", "stud", " ", "nobody").map { words -> group.found(words).map { it.id } })
    }

    // Where the app may ask

    @Test fun `only the front door of a public site`() {
        assertEquals("https://app.example.com/", SiteAddress.origin("https://me:secret@App.Example.com/login?user=me#x").toString())
        assertEquals("https://example.com/", SiteAddress.origin("http://example.com:8080/a").toString())
        assertEquals("https://example.com:8443/", SiteAddress.origin("https://example.com:8443").toString())
        for (bad in listOf(
            null, "", "ftp://example.com", "javascript:alert(1)", "https://localhost", "https://printer", "https://router.local", "https://nas.home.arpa", "http://192.168.1.1", "https://127.1",
            "https://2130706433", "https://10.0.0.0x1", "https://[::1]/", "https://[fe80::1]",
        )) assertNull(bad, SiteAddress.origin(bad))
    }

    @Test fun `numbers of the own network`() {
        fun check(number: String, isPublic: Boolean) = assertEquals(number, isPublic, SiteAddress.isPublic(InetAddress.getByName(number).address))
        for (bad in listOf("127.0.0.1", "10.1.1.1", "172.20.0.1", "192.168.0.1", "169.254.169.254", "100.100.0.1", "0.0.0.0", "239.1.1.1", "::1", "::", "fd00::1", "fe80::1", "64:ff9b::a00:1")) check(bad, false)
        for (good in listOf("93.184.216.34", "172.32.0.1", "192.0.78.1", "2606::1", "64:ff9b::5db8:d822")) check(good, true)
        assertFalse(SiteAddress.isPublic(ByteArray(10) + byteArrayOf(-1, -1, 10, 0, 0, 1)))
        assertFalse(SiteAddress.isPublic(ByteArray(0)))
    }

    @Test fun `what belongs to the site`() {
        assertTrue(SiteAddress.isSame("cdn.example.com", "app.example.com") && SiteAddress.isSame("www.shop.co.uk", "shop.co.uk"))
        for ((one, other) in listOf("example.org" to "example.com", "a.co.uk" to "b.co.uk", "a.vercel.app" to "b.vercel.app", "example.com.other.net" to "example.com")) assertFalse(one, SiteAddress.isSame(one, other))
        assertEquals("https://www.example.com/i.png?v=2", SiteIconFinder.allowed("http://me:x@www.example.com:80/i.png?v=2#a".toHttpUrl(), site).toString())
        for (bad in listOf("https://icons.other.net/i.png", "https://127.0.0.1/i.png")) assertNull(SiteIconFinder.allowed(bad.toHttpUrl(), site))
    }

    // What a page says

    @Test fun `the icons a page names`() {
        val page = IconPage("""
            <!doctype html><HEAD><!-- <link rel="icon" href="/old.png" sizes="512x512"> --><script>var a = '<link rel="icon" href="/fake.png">'</script>
            <link rel=stylesheet href=/a.css><LINK REL="Shortcut Icon" HREF='/favicon.ico'/><link rel="icon" type="image/svg+xml" href="/i.svg" sizes="any">
            <link href="/i.png?a=1&amp;b=2" sizes="16x16 96x96" rel="icon"><link rel="apple-touch-icon" href="touch.png"><link rel="mask-icon" href="/mask.svg">
            <link rel=icon href="data:image/png;base64,AAAA"><link rel="manifest" href="/app.webmanifest"><link rel="icon" href="
        """.trimIndent(), "https://app.example.com/en/".toHttpUrl())
        assertEquals(listOf("https://app.example.com/en/touch.png" to 180, "https://app.example.com/favicon.ico" to 32, "https://app.example.com/i.png?a=1&b=2" to 96), page.icons.map { it.url.toString() to it.side })
        assertEquals("/app.webmanifest", page.manifest?.encodedPath)
        assertEquals("https://cdn.example.com/x/a.png", IconPage("<base href='https://cdn.example.com/x/'><link rel=icon href=a.png>", site).icons.single().url.toString())
        assertTrue(IconPage("\uFFFD<\u0000", site).icons.isEmpty() && IconPage("<link rel=icon href=", site).icons.isEmpty())
    }

    @Test fun `the icons a manifest names`() {
        val text = """{"icons":[{"src":"/a.png","sizes":"192x192"},{"src":"/b.png","sizes":"512x512","purpose":"maskable"},{"src":"/c.png","sizes":"48x48 256x256","purpose":"any maskable"},{"src":"/d.svg","sizes":"any"},{}]}"""
        assertEquals(listOf(192, 256), IconPage.manifest(text, site).map { it.side })
        assertTrue(IconPage.manifest("<html>", site).isEmpty())
        val sizes = listOf(32, 512, 96, 192, 180).map { IconLink(site.resolve("/$it")!!, it) }
        assertEquals(listOf(180, 192, 512, 96, 32), IconLink.ordered(sizes + sizes).map { it.side })
    }

    // The search for the best one

    /** A website of files, where a picture's text is its size. */
    private class Web(private val files: Map<String, String> = emptyMap(), private val isDown: Boolean = false) {
        val asked = mutableListOf<HttpUrl>()
        val finder = SiteIconFinder({ it.decodeToString().toIntOrNull() }) { url, _ ->
            asked += url
            if (isDown) throw IOException("offline")
            files[url.encodedPath]?.let { SiteIconFinder.File(it.encodeToByteArray(), url) }
        }
        val paths get() = asked.map { it.encodedPath }
        suspend fun icon() = finder.icon("https://app.example.com/".toHttpUrl())?.decodeToString()
    }

    @Test fun `the best icon wins`() = runTest {
        // The one that says it is large is not a picture at all, so the next one is taken.
        val web = Web(mapOf(
            "/" to "<link rel=icon href=/32.png sizes=32x32><link rel=apple-touch-icon href=/broken.png><link rel=icon href=/192.png sizes=192x192><link rel=icon href=https://other.net/1.png sizes=512x512>",
            "/broken.png" to "<html>", "/192.png" to "192", "/32.png" to "32",
        ))
        assertEquals("192", web.icon())
        assertEquals(listOf("/", "/broken.png", "/192.png"), web.paths)
        assertTrue(web.asked.all { it.host == "app.example.com" })
    }

    @Test fun `the manifest and the usual places help`() = runTest {
        assertEquals("512", Web(mapOf("/" to "<link rel=icon href=/32.png sizes=32x32><link rel=manifest href=/m.json>", "/m.json" to """{"icons":[{"src":"/512.png","sizes":"512x512"}]}""", "/512.png" to "512")).icon())
        val closed = Web(mapOf("/favicon.ico" to "48"))
        assertEquals("48", closed.icon())
        assertEquals(listOf("/", "/apple-touch-icon.png", "/favicon.ico"), closed.paths)
        assertNull(Web().icon())
        // Icons that stand on another company's address are not asked for and do not use up the tries.
        assertEquals("48", Web(mapOf("/" to (1..9).joinToString("") { "<link rel=icon sizes=${it * 100}x1 href=https://other.net/$it.png>" }, "/favicon.ico" to "48")).icon())
        assertTrue(runCatching { Web(isDown = true).icon() }.exceptionOrNull() is IOException)
    }

    @Test fun `a public name that leads into the own network is not followed`() = runTest {
        val looked = mutableListOf<String>()
        val reader = SiteReader(Dns { host -> looked += host; listOf(InetAddress.getByAddress(host, byteArrayOf(127, 0, 0, 1))) })
        assertNull(reader.read(site, SiteIconFinder.Kind.Page, site))
        assertNull(reader.read("https://other.net/".toHttpUrl(), SiteIconFinder.Kind.Page, site))
        assertEquals(listOf("app.example.com"), looked)
    }
}
