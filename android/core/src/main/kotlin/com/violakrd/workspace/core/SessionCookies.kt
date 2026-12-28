package com.violakrd.workspace.core

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** Where the session is kept between starts. The phone's version encrypts it and leaves it out of backups. */
public interface CookieVault {
    public fun read(): List<String>
    public fun write(cookies: List<String>)
}

/**
 * The session's cookies. They are saved the moment they change: the old app lost logins because the phone closed it
 * before they were written.
 */
public class SessionCookies(private val site: HttpUrl, private val vault: CookieVault, private val now: () -> Long = System::currentTimeMillis) : CookieJar {
    private val cookies = LinkedHashMap<String, Cookie>()

    init {
        vault.read().mapNotNull { Cookie.parse(site, it) }.forEach { cookies[it.key] = it }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(this) {
        cookies.values.filter { it.expiresAt > now() && it.matches(url) }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        // Only our own site keeps a session here.
        if (url.host == site.host) add(cookies)
    }

    /**
     * Takes over cookies written as a browser sends them (`a=1; b=2`), such as the old app's login. A cookie that is
     * already here stays: a web view that only passed the host's check must not replace the person's own session.
     */
    public fun adopt(header: String?, keepUntil: Long, replace: Boolean = false) {
        val known = synchronized(this) { cookies.values.filter { it.expiresAt > now() }.map { it.name }.toSet() }
        val found = header.orEmpty().split(';').mapNotNull { part ->
            val name = part.substringBefore('=').trim()
            val value = part.substringAfter('=', "").trim()
            if (name.isEmpty() || !replace && name in known) null
            else runCatching { Cookie.Builder().name(name).value(value).domain(site.host).secure().httpOnly().expiresAt(keepUntil).build() }.getOrNull()
        }
        if (found.isNotEmpty()) add(found)
    }

    /** The same session for a page shown inside the app, written as a server sends cookies. */
    public fun forWebView(): List<String> = synchronized(this) { cookies.values.filter { it.expiresAt > now() }.map { it.toString() } }

    public val isEmpty: Boolean get() = synchronized(this) { cookies.isEmpty() }

    public fun clear() {
        synchronized(this) { cookies.clear() }
        vault.write(emptyList())
    }

    private fun add(fresh: List<Cookie>) {
        val saved = synchronized(this) {
            fresh.forEach { if (it.expiresAt <= now()) cookies.remove(it.key) else cookies[it.key] = it }
            cookies.values.map { it.toString() }
        }
        vault.write(saved)
    }

    private val Cookie.key: String get() = "$name|$domain|$path"
}
