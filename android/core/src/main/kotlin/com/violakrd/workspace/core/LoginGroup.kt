package com.violakrd.workspace.core

/** A service with every account the team has there. The server keeps each account by itself. */
public data class LoginGroup(val id: String, val logins: List<SavedLogin>) {
    /** The website that most likely has the icon. */
    val url: String get() = logins.firstOrNull { SiteAddress.host(it.url) != null }?.url.orEmpty()

    /** "Studio AI", "Studio AI 2" and "Studio AI for reels" are one "Studio AI". Without a common word the website gives its name. */
    val name: String
        get() {
            val names = logins.map { it.name.trim() }.filter { it.isNotEmpty() }
            val first = names.firstOrNull() ?: return SiteAddress.host(url).orEmpty()
            val common = names.map { it.split(spaces) }.reduce { all, other -> all.zip(other).takeWhile { (one, two) -> one.equals(two, ignoreCase = true) }.map { it.first } }
            return if (common.isEmpty()) SiteAddress.host(url) ?: first else common.joinToString(" ")
        }

    /** The accounts a search means: all of them for the service's own name or website, otherwise the ones that hold the words. */
    public fun found(search: String): List<SavedLogin> {
        val words = search.trim()
        fun String?.holds() = this?.contains(words, ignoreCase = true) == true
        return if (words.isEmpty() || name.holds() || SiteAddress.host(url).holds()) logins else logins.filter { it.name.holds() || it.email.holds() }
    }

    /** The start of another account here. */
    val another: SavedLogin get() = SavedLogin(name = name, url = url.ifEmpty { null })

    public companion object {
        private val spaces = Regex("\\s+")

        /** Accounts of the same website belong together, and one without a website joins those with its name. The order stays the server's. */
        public fun groups(logins: List<SavedLogin>): List<LoginGroup> {
            fun SavedLogin.folded() = name.trim().lowercase()
            val sites = mutableMapOf<String, String>()
            for (one in logins) SiteAddress.host(one.url)?.let { sites.putIfAbsent(one.folded(), it) }
            return logins.groupBy { one ->
                val name = one.folded()
                (SiteAddress.host(one.url) ?: sites[name].takeIf { name.isNotEmpty() })?.let { "site $it" } ?: if (name.isEmpty()) "account ${one.id}" else "name $name"
            }.map { LoginGroup(it.key, it.value) }
        }
    }
}
