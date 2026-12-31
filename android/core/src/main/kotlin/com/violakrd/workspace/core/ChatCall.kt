package com.violakrd.workspace.core

/** Calling somebody by name in a message: "@Sara Ali". The words are all that is sent, and the server finds the person in them again. */
public object ChatCall {
    private fun isLetter(one: Char) = one.isLetterOrDigit() || one == '_'
    /** An address such as sara@example.com calls nobody. */
    private fun opens(at: Int, text: String) = at == 0 || text[at - 1].let { !isLetter(it) && it != '.' }

    /** Where the name that is being written at the end begins, at its "@". */
    private fun start(text: String): Int? {
        val at = text.lastIndexOf('@')
        return at.takeIf { it >= 0 && opens(it, text) && text.length - it <= 60 && '\n' !in text.substring(it) }
    }

    /** Who can be meant by the name at the end of these words. */
    public fun offers(text: String, people: List<ChatPerson>, me: Int): List<ChatPerson> {
        val name = text.substring((start(text) ?: return emptyList()) + 1)
        return people.filter { one -> one.id != me && one.name.isNotEmpty() && (one.name.startsWith(name, true) || one.name.split(' ').any { it.isNotEmpty() && it.startsWith(name, true) }) }
    }

    public fun filled(text: String, person: ChatPerson): String = start(text)?.let { text.substring(0, it) + "@" + person.name + " " } ?: text

    /** Every name that is called in these words. The longest one counts, so "@Sara Ali" is not Sara. */
    public fun ranges(text: String, names: List<String>): List<IntRange> {
        if ('@' !in text) return emptyList()
        val longest = names.filter { it.isNotEmpty() }.sortedByDescending { it.length }
        val found = mutableListOf<IntRange>()
        var at = text.indexOf('@')
        while (at >= 0) {
            val name = if (opens(at, text)) longest.firstOrNull { text.startsWith(it, at + 1, true) && text.getOrNull(at + 1 + it.length)?.let(::isLetter) != true } else null
            if (name != null) found += at..at + name.length
            at = text.indexOf('@', at + 1 + (name?.length ?: 0))
        }
        return found
    }
}
