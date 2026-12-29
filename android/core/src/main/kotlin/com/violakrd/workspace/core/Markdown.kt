package com.violakrd.workspace.core

/** The parts of a text as Viola AI writes it. */
public sealed interface MarkBlock {
    public data class Heading(val level: Int, val words: MarkWords) : MarkBlock
    public data class Paragraph(val words: MarkWords) : MarkBlock
    /** One line of a list. [sign] is a point or its number, [done] is set for a check box. */
    public data class Item(val depth: Int, val sign: String, val done: Boolean?, val words: MarkWords) : MarkBlock
    public data class Code(val language: String, val text: String) : MarkBlock
    public data class Quote(val blocks: List<MarkBlock>) : MarkBlock
    /** The first row is the head. All rows are as long as it. */
    public data class Table(val rows: List<List<MarkWords>>) : MarkBlock
    public data object Rule : MarkBlock
}

public data class MarkWords(val runs: List<Run>) {
    public data class Run(val text: String, val bold: Boolean = false, val italic: Boolean = false, val struck: Boolean = false, val code: Boolean = false, val link: String? = null)
    val plain: String get() = runs.joinToString("") { it.text }
}

public object Markdown {
    private val fence = Regex("""^ {0,3}(`{3,}|~{3,})\s*([^`\s]*).*$""")
    private val heading = Regex("""^ {0,3}(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val rule = Regex("""^ {0,3}([-*_])(\s*\1){2,}\s*$""")
    private val item = Regex("""^(\s*)([-*+]|\d{1,9}[.)])\s+(.*)$""")
    private val box = Regex("""^\[([ xX])]\s+(.*)$""")
    private val tableLine = Regex("""^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?\s*$""")

    /** Reads also a text that is still being written, where a code block or a table has no end yet. */
    public fun read(text: String, depth: Int = 0): List<MarkBlock> {
        val lines = text.replace("\r\n", "\n").split('\n')
        val found = mutableListOf<MarkBlock>()
        val open = mutableListOf<String>()
        fun close() {
            if (open.isNotEmpty()) found += MarkBlock.Paragraph(words(open.joinToString("\n").trim()))
            open.clear()
        }
        val indents = mutableListOf<Int>()
        var at = 0
        while (at < lines.size) {
            val line = lines[at]
            val fenced = fence.find(line)
            val marked = heading.find(line)
            val listed = item.find(line)
            when {
                fenced != null -> {
                    close()
                    val mark = fenced.groupValues[1]
                    val code = mutableListOf<String>()
                    at++
                    while (at < lines.size && !(lines[at].trim().startsWith(mark) && lines[at].trim().all { it == mark[0] })) code += lines[at++]
                    found += MarkBlock.Code(fenced.groupValues[2], code.joinToString("\n"))
                }
                line.isBlank() -> close()
                marked != null -> { close(); found += MarkBlock.Heading(marked.groupValues[1].length, words(marked.groupValues[2])) }
                rule.matches(line) -> { close(); found += MarkBlock.Rule }
                line.trimStart().startsWith(">") && depth < 4 -> {
                    close()
                    val inside = mutableListOf<String>()
                    while (at < lines.size && lines[at].trimStart().startsWith(">")) inside += lines[at++].trimStart().drop(1).removePrefix(" ")
                    at--
                    found += MarkBlock.Quote(read(inside.joinToString("\n"), depth + 1))
                }
                '|' in line && at + 1 < lines.size && '-' in lines[at + 1] && tableLine.matches(lines[at + 1]) && cells(line).size == cells(lines[at + 1]).size -> {
                    close()
                    val head = cells(line)
                    val rows = mutableListOf(head)
                    at += 2
                    while (at < lines.size && '|' in lines[at] && lines[at].isNotBlank()) rows += cells(lines[at++]).let { row -> List(head.size) { row.getOrElse(it) { "" } } }
                    at--
                    found += MarkBlock.Table(rows.map { row -> row.map(::words) })
                }
                listed != null && (open.isEmpty() || !listed.groupValues[2][0].isDigit() || listed.groupValues[2].dropLast(1) == "1") -> {
                    close()
                    val indent = listed.groupValues[1].replace("\t", "    ").length
                    if (found.lastOrNull() !is MarkBlock.Item) indents.clear()
                    while (indents.isNotEmpty() && indents.last() >= indent) indents.removeAt(indents.lastIndex)
                    indents += indent
                    val sign = listed.groupValues[2]
                    val check = box.find(listed.groupValues[3])
                    // Lines that go on with the same point.
                    val rest = mutableListOf(check?.groupValues?.get(2) ?: listed.groupValues[3])
                    while (at + 1 < lines.size && lines[at + 1].let { next -> next.isNotBlank() && item.find(next) == null && fence.find(next) == null && heading.find(next) == null && !next.trimStart().startsWith(">") && '|' !in next && !rule.matches(next) }) rest += lines[++at].trim()
                    found += MarkBlock.Item(indents.size - 1, if (sign[0].isDigit()) "${sign.dropLast(1)}." else "•", check?.let { it.groupValues[1] != " " }, words(rest.joinToString("\n")))
                }
                else -> open += line.trimStart()
            }
            at++
        }
        close()
        return found
    }

    private fun cells(line: String): List<String> {
        val inside = line.trim().removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
        val found = mutableListOf(StringBuilder())
        var code = false
        inside.forEachIndexed { place, letter ->
            if (letter == '`') code = !code
            when {
                letter == '|' && !code && inside.getOrNull(place - 1) != '\\' -> found += StringBuilder()
                letter == '\\' && inside.getOrNull(place + 1) == '|' -> {}
                else -> found.last().append(letter)
            }
        }
        return found.map { it.toString().trim() }
    }

    private const val SIGNS = "\\`*_{}[]()#+-.!|~>\"'"
    private val address = Regex("""https?://[^\s<>\[\]"']+""")

    public fun words(text: String): MarkWords {
        val found = mutableListOf<MarkWords.Run>()
        read(text, MarkWords.Run(""), found, 0)
        // Neighbours that look the same become one.
        val joined = mutableListOf<MarkWords.Run>()
        for (run in found) if (run.text.isNotEmpty()) {
            val last = joined.lastOrNull()
            if (last != null && last.copy(text = "") == run.copy(text = "")) joined[joined.lastIndex] = last.copy(text = last.text + run.text) else joined += run
        }
        return MarkWords(joined)
    }

    private fun read(text: String, look: MarkWords.Run, into: MutableList<MarkWords.Run>, depth: Int) {
        var at = 0
        val plain = StringBuilder()
        fun flush() { if (plain.isNotEmpty()) into += look.copy(text = plain.toString()); plain.clear() }
        fun inside(what: String, new: MarkWords.Run) { flush(); if (depth < 8) read(what, new, into, depth + 1) else into += new.copy(text = what) }
        while (at < text.length) {
            val letter = text[at]
            if (letter == '\\' && text.getOrNull(at + 1)?.let { it in SIGNS } == true) { plain.append(text[at + 1]); at += 2; continue }
            if (letter == '`') {
                val ticks = text.drop(at).takeWhile { it == '`' }
                val end = text.indexOf(ticks, at + ticks.length)
                if (end > 0) { flush(); into += look.copy(text = text.substring(at + ticks.length, end).trim(), code = true); at = end + ticks.length } else { plain.append(ticks); at += ticks.length }
                continue
            }
            if ((letter == '[' || letter == '!' && text.getOrNull(at + 1) == '[') && look.link == null) {
                val start = if (letter == '!') at + 1 else at
                val middle = closing(text, start, '[', ']')
                if (middle > 0 && text.getOrNull(middle + 1) == '(') {
                    val end = closing(text, middle + 1, '(', ')')
                    if (end > 0) {
                        val target = text.substring(middle + 2, end).trim().removePrefix("<").substringBefore(" \"").substringBefore('>').trim()
                        inside(text.substring(start + 1, middle).ifEmpty { target }, look.copy(link = target))
                        at = end + 1
                        continue
                    }
                }
            }
            if (letter == 'h' && look.link == null && (at == 0 || !text[at - 1].isLetterOrDigit())) {
                val link = address.matchAt(text, at)?.value?.trimEnd('.', ',', ';', ':', '!', '?', '*', '_')?.let { if (it.endsWith(")") && '(' !in it) it.dropLast(1) else it }
                if (link != null) { flush(); into += look.copy(text = link, link = link); at += link.length; continue }
            }
            val mark = listOf("**", "__", "~~", "*", "_").firstOrNull { text.startsWith(it, at) }
            if (mark != null) {
                val end = markEnd(text, at, mark)
                if (end > 0) {
                    inside(text.substring(at + mark.length, end), when (mark) { "**", "__" -> look.copy(bold = true); "~~" -> look.copy(struck = true); else -> look.copy(italic = true) })
                    at = end + mark.length
                } else { plain.append(mark); at += mark.length }
                continue
            }
            if (text.startsWith("<br", at) && text.indexOf('>', at) in at..at + 5) { plain.append('\n'); at = text.indexOf('>', at) + 1; continue }
            plain.append(letter)
            at++
        }
        flush()
    }

    private fun markEnd(text: String, at: Int, mark: String): Int {
        val first = text.getOrNull(at + mark.length)
        if (first == null || first.isWhitespace()) return -1
        // An underscore inside a word, as in a file's name, is no mark.
        if (mark[0] == '_' && text.getOrNull(at - 1)?.isLetterOrDigit() == true) return -1
        var end = text.indexOf(mark, at + mark.length + 1)
        while (end > 0) {
            // Of three signs at the end the last two are the outer ones: **bold *and leaning***.
            if (mark.length == 2) while (text.getOrNull(end + 2) == mark[0]) end++
            val isDouble = mark.length == 1 && (text.getOrNull(end + 1) == mark[0] || text[end - 1] == mark[0])
            val inWord = mark[0] == '_' && text.getOrNull(end + mark.length)?.isLetterOrDigit() == true
            if (!text[end - 1].isWhitespace() && text[end - 1] != '\\' && !isDouble && !inWord) return end
            end = text.indexOf(mark, end + if (isDouble) 2 else 1)
        }
        return -1
    }

    private fun closing(text: String, from: Int, open: Char, close: Char): Int {
        var deep = 0
        for (place in from until text.length) {
            if (text.getOrNull(place - 1) == '\\') continue
            if (text[place] == open) deep++
            if (text[place] == close && --deep == 0) return place
        }
        return -1
    }

    private val made = Regex("""^/api/conversations/[^/?#]+/artifacts\?(.*)$""")

    /** The name of the file when a link leads to something Viola AI made in a chat. */
    public fun madeFile(link: String?): String? {
        val query = made.find(link.orEmpty())?.groupValues?.get(1)?.split('&')?.associate { it.substringBefore('=') to it.substringAfter('=', "") } ?: return null
        return query["name"]?.takeIf { query["download"] == "1" }?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }?.ifBlank { null }
    }

    /** Links that may be opened: only real web addresses, without a name and password in them. */
    public fun webLink(link: String?): String? = runCatching { java.net.URI(link.orEmpty()) }.getOrNull()?.takeIf { it.scheme?.lowercase() in setOf("http", "https") && it.host != null && it.userInfo == null }?.toString()
}
