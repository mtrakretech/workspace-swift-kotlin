package com.violakrd.workspace.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Which addresses the app may ask for the icon of a saved account: the account's own website, and nothing at home or in the office. */
public object SiteAddress {
    /** The name two accounts of one service share: `https://www.Example.com/login` and `example.com` are both `example.com`. */
    public fun host(text: String?): String? = whole(text)?.let { bare(it.host) }

    /** The website's front door. The saved path, question and names in front of the address never leave the phone. */
    public fun origin(text: String?): HttpUrl? {
        val site = whole(text)?.takeIf { isPublic(it.host) } ?: return null
        // A port of the open protocol does not speak the closed one.
        return HttpUrl.Builder().scheme("https").host(site.host).port(if (site.isHttps) site.port else 443).build()
    }

    private fun whole(text: String?): HttpUrl? {
        val words = text?.trim().orEmpty()
        return (if ("://" in words) words else "https://$words").toHttpUrlOrNull()
    }

    private fun bare(host: String): String {
        val low = host.lowercase().removeSuffix(".")
        return if (low.startsWith("www.") && low.count { it == '.' } > 1) low.drop(4) else low
    }

    private val closed = setOf("local", "localhost", "internal", "intranet", "lan", "home", "corp", "private", "arpa", "test", "invalid", "onion")

    /** A name of the open internet. Numbers are refused in every way of writing them: no real ending begins with a digit. */
    public fun isPublic(host: String): Boolean {
        val parts = bare(host).split('.')
        return parts.size > 1 && parts.none { it.isEmpty() } && ':' !in host && parts.last().first().isLetter() && parts.last() !in closed
    }

    /** The number a name leads to: 4 or 16 bytes. A public name can still point into the person's own network. */
    public fun isPublic(number: ByteArray): Boolean {
        val n = number.map { it.toInt() and 0xFF }
        if (n.size == 4) return when {
            n[0] == 0 || n[0] == 10 || n[0] == 127 || n[0] >= 224 -> false
            n[0] == 169 && n[1] == 254 || n[0] == 192 && n[1] == 168 -> false
            n[0] == 100 && n[1] in 64..127 || n[0] == 172 && n[1] in 16..31 -> false
            n[0] == 192 && n[1] == 0 && n[2] == 0 -> false
            else -> true
        }
        if (n.size != 16) return false
        // An older number inside a newer one.
        val old = number.copyOfRange(12, 16)
        if (n.take(10).all { it == 0 } && n[10] == 0xFF && n[11] == 0xFF) return isPublic(old)
        if (n.take(12) == listOf(0, 0x64, 0xFF, 0x9B, 0, 0, 0, 0, 0, 0, 0, 0)) return isPublic(old)
        return !n.take(12).all { it == 0 } && n[0] and 0xFE != 0xFC && n[0] != 0xFF && !(n[0] == 0xFE && n[1] and 0x80 == 0x80)
    }

    /** The same website, also under another of its names: `accounts.example.com` and `example.com`. */
    public fun isSame(one: String, other: String): Boolean = family(one) == family(other)

    private fun family(host: String): String {
        val parts = bare(host).split('.')
        val two = parts.takeLast(2).joinToString(".")
        val isShared = two in sharedEndings || parts.last().length == 2 && parts.size > 2 && parts[parts.size - 2] in countryEndings
        return if (isShared) parts.takeLast(3).joinToString(".") else two
    }

    private val countryEndings = setOf("co", "com", "org", "net", "gov", "edu", "ac", "or", "ne", "go")

    /** Hosts that give every customer a name of their own. */
    private val sharedEndings = setOf(
        "github.io", "gitlab.io", "vercel.app", "netlify.app", "pages.dev", "workers.dev", "web.app", "firebaseapp.com", "herokuapp.com", "myshopify.com", "wordpress.com",
        "blogspot.com", "wixsite.com", "webflow.io", "framer.app", "notion.site", "cloudfront.net", "amazonaws.com", "azurewebsites.net", "onrender.com", "fly.dev", "canva.site",
    )
}

/** An icon that a page or its manifest names, with the size it says it has. */
public data class IconLink(val url: HttpUrl, val side: Int) {
    public companion object {
        /** Sharp enough for the largest place that shows it. */
        public const val ENOUGH: Int = 160

        /** The smallest sharp one first, because it is quick; then the others from the largest down. */
        internal fun ordered(links: List<IconLink>): List<IconLink> {
            val (sharp, small) = links.partition { it.side >= ENOUGH }
            return (sharp.sortedBy { it.side } + small.sortedByDescending { it.side }).distinctBy { it.url }
        }
    }
}

/** The part of a web page that names its icons. */
public class IconPage(html: String, address: HttpUrl) {
    public val icons: List<IconLink>
    public val manifest: HttpUrl?

    init {
        var base = address
        var found: HttpUrl? = null
        val touch = mutableListOf<IconLink>()
        val plain = mutableListOf<IconLink>()
        for ((name, values) in tags(html)) {
            val url = values["href"]?.trim()?.takeIf { it.isNotEmpty() }?.let { base.resolve(it) } ?: continue
            if (name == "base") { base = url; continue }
            val kinds = values["rel"].orEmpty().lowercase().split(' ', '\n', '\t', '\r').toSet()
            if ("manifest" in kinds) found = found ?: url
            if (!isPicture(url, values["type"])) continue
            val side = side(values["sizes"])
            if ("apple-touch-icon" in kinds || "apple-touch-icon-precomposed" in kinds) touch += IconLink(url, side ?: 180)
            else if ("icon" in kinds) plain += IconLink(url, side ?: 32)
        }
        icons = touch + plain
        manifest = found
    }

    internal companion object {
        @Serializable private class Manifest(val icons: List<Icon> = emptyList()) { @Serializable class Icon(val src: String? = null, val sizes: String? = null, val type: String? = null, val purpose: String? = null) }

        /** The icons of a web app's manifest. One made to be cut has a wide edge and one for a single colour has no colours, so both stay out. */
        fun manifest(text: String, address: HttpUrl): List<IconLink> = runCatching { WorkspaceJson.decodeFromString(Manifest.serializer(), text) }.getOrNull()?.icons.orEmpty().mapNotNull { one ->
            val url = one.src?.let { address.resolve(it) }?.takeIf { isPicture(it, one.type) } ?: return@mapNotNull null
            if (!one.purpose.isNullOrEmpty() && "any" !in one.purpose.lowercase()) null else IconLink(url, side(one.sizes) ?: 32)
        }

        /** Android has no reader for drawings of the web, and an icon written into the page itself is never a large one. */
        private fun isPicture(url: HttpUrl, type: String?) = !url.encodedPath.endsWith(".svg", ignoreCase = true) && type?.contains("svg", ignoreCase = true) != true

        /** `16x16 180x180` is 180. "any" says nothing about a bitmap. */
        private fun side(sizes: String?): Int? = sizes?.lowercase()?.split(' ')?.mapNotNull { it.substringBefore('x').toIntOrNull() }?.maxOrNull()

        /** Every `link` and `base`, without what stands in comments and scripts. */
        private fun tags(html: String): List<Pair<String, Map<String, String>>> {
            val found = mutableListOf<Pair<String, Map<String, String>>>()
            var at = 0
            fun starts(word: String) = html.startsWith(word, at, ignoreCase = true)
            fun skip(word: String) { at = html.indexOf(word, at, ignoreCase = true).let { if (it < 0) html.length else it + word.length } }
            fun isSpace() = html[at] <= ' '
            while (at < html.length) {
                val name = listOf("link", "base").firstOrNull { starts("<$it") && html.getOrNull(at + 5)?.let { next -> next <= ' ' || next == '/' } == true }
                when {
                    html[at] != '<' -> at = html.indexOf('<', at).let { if (it < 0) html.length else it }
                    starts("<!--") -> { at += 4; skip("-->") }
                    starts("<script") -> skip("</script")
                    starts("<style") -> skip("</style")
                    name == null -> at++
                    else -> {
                        at += 5
                        val values = mutableMapOf<String, String>()
                        while (at < html.length && html[at] != '>') {
                            if (isSpace() || html[at] == '/' || html[at] == '=') { at++; continue }
                            val start = at
                            while (at < html.length && !isSpace() && html[at] !in "=>/") at++
                            val key = html.substring(start, at).lowercase()
                            while (at < html.length && isSpace()) at++
                            if (html.getOrNull(at) != '=') { values.putIfAbsent(key, ""); continue }
                            at++
                            while (at < html.length && isSpace()) at++
                            val quote = html.getOrNull(at)?.takeIf { it == '"' || it == '\'' }
                            if (quote != null) at++
                            val first = at
                            while (at < html.length && if (quote != null) html[at] != quote else !isSpace() && html[at] != '>') at++
                            values.putIfAbsent(key, html.substring(first, at).replace("&amp;", "&"))
                            if (quote != null) at++
                        }
                        found += name to values
                    }
                }
            }
            return found
        }
    }
}

/** Finds the best icon a website has for itself. How a file is read and measured is given to it. */
public class SiteIconFinder(private val side: (ByteArray) -> Int?, private val read: suspend (HttpUrl, Kind) -> File?) {
    /** Of a page only the beginning is read, up to the end of its head. */
    public enum class Kind(public val most: Int) { Page(768 shl 10), Manifest(768 shl 10), Picture(2 shl 20) }

    /** What a site gave, and where it was in the end. */
    public class File(public val data: ByteArray, public val url: HttpUrl)

    /** Null when the site has none; an error when it could not be reached. */
    public suspend fun icon(site: HttpUrl): ByteArray? {
        var best: ByteArray? = null
        var bestSide = 0
        var problem: IOException? = null
        val tried = mutableSetOf<HttpUrl>()
        suspend fun ask(url: HttpUrl, kind: Kind): File? = try { allowed(url, site)?.let { read(it, kind) } } catch (error: IOException) { problem = error; null }

        /** True when a sharp one is there. */
        suspend fun take(links: List<IconLink>): Boolean {
            for (link in IconLink.ordered(links.mapNotNull { one -> allowed(one.url, site)?.let { IconLink(it, one.side) } })) {
                if (tried.size >= 6 || link.side <= bestSide || !tried.add(link.url)) continue
                val file = ask(link.url, Kind.Picture) ?: continue
                val size = side(file.data) ?: continue
                if (size <= bestSide) continue
                best = file.data
                bestSide = size
                if (size >= IconLink.ENOUGH) return true
            }
            return false
        }

        var links = emptyList<IconLink>()
        ask(site, Kind.Page)?.let { home ->
            val page = IconPage(home.data.decodeToString(), home.url)
            links = page.icons
            if (links.none { it.side >= IconLink.ENOUGH }) page.manifest?.let { ask(it, Kind.Manifest) }?.let { links = links + IconPage.manifest(it.data.decodeToString(), it.url) }
        }
        if (take(links)) return best
        // Many sites have these without saying so, and give them also to those who may not see the page.
        for ((path, size) in listOf("/apple-touch-icon.png" to 180, "/favicon.ico" to 48)) if (take(listOf(IconLink(site.resolve(path)!!, size)))) break
        if (best == null) problem?.let { throw it }
        return best
    }

    public companion object {
        /** The same address over the closed protocol, when it belongs to this website. */
        public fun allowed(url: HttpUrl, site: HttpUrl): HttpUrl? {
            if (!SiteAddress.isPublic(url.host) || !SiteAddress.isSame(url.host, site.host)) return null
            return url.newBuilder().username("").password("").fragment(null).apply { if (!url.isHttps) scheme("https").port(443) }.build()
        }
    }
}

/**
 * Reads the public files of a saved account's own website. It carries nothing about the person or the app: no cookies,
 * no passwords, no saved path, and only the closed protocol. Nothing of it is kept on the phone.
 */
public class SiteReader(names: Dns = Dns.SYSTEM) {
    /** A public name that leads into the person's own network. */
    private class OwnNetwork(host: String) : UnknownHostException(host)

    private val client = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES).cache(null).followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS)
        // The connection goes to exactly the numbers that were looked at here, so a name cannot lead elsewhere in between.
        .dns { host -> names.lookup(host).also { all: List<InetAddress> -> if (all.any { !SiteAddress.isPublic(it.address) }) throw OwnNetwork(host) } }
        .build()

    public suspend fun read(url: HttpUrl, kind: SiteIconFinder.Kind, site: HttpUrl): SiteIconFinder.File? = runInterruptible(Dispatchers.IO) {
        try {
            var next = SiteIconFinder.allowed(url, site)
            // Follows the site only to its own other addresses.
            repeat(6) {
                val here = next ?: return@runInterruptible null
                client.newCall(Request.Builder().url(here).header("User-Agent", AGENT).header("Accept-Language", "en").build()).execute().use { answer ->
                    if (answer.isRedirect) { next = answer.header("Location")?.let { here.resolve(it) }?.let { SiteIconFinder.allowed(it, site) }; return@repeat }
                    if (answer.code != 200 || kind != SiteIconFinder.Kind.Page && answer.body.contentLength() > kind.most) return@runInterruptible null
                    val data = Buffer()
                    while (data.size <= kind.most && answer.body.source().read(data, 8192) != -1L) {
                        // The icons stand in the head. The rest of the page is not needed.
                        if (kind == SiteIconFinder.Kind.Page && data.snapshot().utf8().contains("</head", ignoreCase = true)) break
                    }
                    return@runInterruptible if (data.size > kind.most && kind != SiteIconFinder.Kind.Page) null else SiteIconFinder.File(data.readByteArray(), here)
                }
            }
            null
        } catch (_: OwnNetwork) { null }
    }

    private companion object {
        // What every browser of an Android phone says, without the app's name, the phone's model or the person's language.
        const val AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"
    }
}
