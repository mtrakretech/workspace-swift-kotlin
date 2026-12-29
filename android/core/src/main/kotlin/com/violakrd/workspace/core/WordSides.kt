package com.violakrd.workspace.core

private const val FROM_RIGHT = '\u200F'

private fun isFromRight(letter: Int) = letter in 0x0590..0x08FF || letter in 0xFB1D..0xFEFC
private inline fun String.eachLetter(work: (Int) -> Unit) { var at = 0; while (at < length) { val letter = codePointAt(at); work(letter); at += Character.charCount(letter) } }

/** How many letters of a text are read from each side. A name that the server set apart with invisible marks can be left out. */
private class Sides(text: String, withNames: Boolean) {
    var right = 0; var left = 0; var beginsRight = false
    val isEmpty: Boolean get() = right + left == 0

    init {
        var depth = 0
        text.eachLetter { letter ->
            when {
                letter in 0x2066..0x2068 -> depth++
                letter == 0x2069 -> depth = maxOf(0, depth - 1)
                !withNames && depth > 0 || !Character.isAlphabetic(letter) -> Unit
                isFromRight(letter) -> { if (isEmpty) beginsRight = true; right++ }
                else -> left++
            }
        }
    }
}

/**
 * Kurdish and Arabic are read from the right. A Kurdish sentence may begin with a Latin name, so the letters are counted;
 * a name that the server set apart says nothing about the sentence around it.
 */
public val String.readsFromRight: Boolean get() {
    val sides = Sides(this, withNames = false).takeUnless { it.isEmpty } ?: Sides(this, withNames = true)
    return sides.beginsRight || sides.right > 0 && sides.right * 2 >= sides.left
}

/** The same text for the screen. A mark that nobody sees keeps a Latin name at the beginning of its Kurdish sentence, on the right. */
public val String.sided: String get() = if (readsFromRight && !Sides(this, withNames = false).beginsRight) FROM_RIGHT + this else this

/** The parts that the server set apart: names of clients and people inside a sentence. */
private fun String.namesSetApart(): List<String> {
    val names = mutableListOf<String>()
    var name: StringBuilder? = null
    for (letter in this) when (letter) {
        in '\u2066'..'\u2068' -> name = StringBuilder()
        '\u2069' -> { name?.let { names += it.toString().trim() }; name = null }
        else -> name?.append(letter)
    }
    return names
}

/** A client's name with its logo, for places where the server sends only words. */
public class ClientLogo private constructor(public val name: String, public val logo: String) {
    public companion object {
        /** Null when one of the two is missing. */
        public fun of(name: String?, logo: String?): ClientLogo? = if (name.isNullOrBlank() || logo.isNullOrBlank()) null else ClientLogo(name.trim(), logo)
    }
}

/**
 * The logo of the client that a notification is about. A name that the server set apart counts first, then a whole name
 * anywhere in the words, the longest one before a shorter one inside it.
 */
public fun List<ClientLogo>.logoIn(texts: List<String>): String? {
    for (name in texts.flatMap { it.namesSetApart() }) firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it.logo }
    // A name of one or two letters is found in half of all sentences.
    val names = filter { it.name.length > 2 }.sortedByDescending { it.name.length }
    return texts.firstNotNullOfOrNull { text -> names.firstOrNull { text.holds(it.name) }?.logo }
}

/** Whether the whole name stands in the text, not only as a part of a longer word. Kurdish endings may touch a Latin name. */
private fun String.holds(name: String): Boolean {
    var at = indexOf(name, ignoreCase = true)
    while (at >= 0) {
        val end = at + name.length
        val before = if (at > 0) codePointBefore(at) else null; val after = if (end < length) codePointAt(end) else null
        if (!isOneWord(before, name.codePointAt(0)) && !isOneWord(name.codePointBefore(name.length), after)) return true
        at = indexOf(name, at + 1, ignoreCase = true)
    }
    return false
}

private fun isOneWord(one: Int?, other: Int?): Boolean {
    if (one == null || other == null) return false
    fun isLetter(letter: Int) = Character.isAlphabetic(letter) || Character.isDigit(letter)
    return isLetter(one) && isLetter(other) && isFromRight(one) == isFromRight(other)
}
