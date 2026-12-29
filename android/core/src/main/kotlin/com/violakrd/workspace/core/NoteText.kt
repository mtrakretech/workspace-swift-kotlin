package com.violakrd.workspace.core

public enum class LineKind { Plain, Heading, Bullet, Number, Check;
    public val isList: Boolean get() = this == Bullet || this == Number || this == Check
}

public data class NoteLine(val kind: LineKind = LineKind.Plain, val level: Int = 0, val checked: Boolean = false)

/** How a letter looks. Bold and italic can stand together. */
public object Mark {
    public const val BOLD: Int = 1
    public const val ITALIC: Int = 2
}

/**
 * Writing with bold and italic letters and with lines that are a list, a checklist or a heading. [marks] has one sign
 * for each letter of [text], and [lines] one entry for each line. Every change makes a new one.
 */
public data class NoteText(val text: String = "", val marks: String = "0".repeat(text.length), val lines: List<NoteLine> = List(text.count { it == '\n' } + 1) { NoteLine() }) {
    init {
        require(marks.length == text.length && lines.size == text.count { it == '\n' } + 1) { "The marks do not fit the text." }
    }

    public data class Edited(val note: NoteText, val cursor: Int)

    private val starts: IntArray by lazy { IntArray(lines.size).also { found -> var line = 1; text.forEachIndexed { place, letter -> if (letter == '\n') found[line++] = place + 1 } } }

    public fun lineAt(place: Int): Int = starts.binarySearch(place.coerceIn(0, text.length)).let { if (it >= 0) it else -it - 2 }

    /** Where a line begins, and where it ends before its break. */
    public fun range(line: Int): IntRange = starts[line] until (if (line == lines.lastIndex) text.length else starts[line + 1] - 1)

    public fun hasMark(place: Int, mark: Int): Boolean = marks.getOrNull(place)?.let { it.digitToInt() and mark != 0 } == true

    /** What a letter typed at [place] looks like: the same as the one before it in the line. */
    public fun marksAt(place: Int): Int = if (place > 0 && text.getOrNull(place - 1) != '\n') marks[place - 1].digitToInt() else 0

    /**
     * The keyboard only says what the text is now. This finds what changed and moves the looks with it. Enter goes on
     * with a list and ends it on an empty line. Deleting back from the start of a list line first takes the line out of
     * its list.
     */
    public fun typed(now: String, cursor: Int, look: Int? = null): Edited {
        if (now == text) return Edited(this, cursor)
        val after = commonEnd(now, minOf(now.length - cursor, text.length, now.length).coerceAtLeast(0))
        val before = commonStart(now, minOf(text.length, now.length) - after)
        val added = now.substring(before, now.length - after)
        val removed = text.substring(before, text.length - after)
        val first = lineAt(before)
        val last = lineAt(text.length - after)

        if (added == "\n" && removed.isEmpty() && lines[first].kind.isList && range(first).isEmpty()) {
            return Edited(copy(lines = lines.replaced(first, NoteLine())), before)
        }
        if (added.isEmpty() && removed == "\n" && lines[last].kind != LineKind.Plain && cursor == before) {
            return Edited(copy(lines = lines.replaced(last, NoteLine())), before + 1)
        }
        val sign = (look ?: marksAt(before)).digitToChar()
        val follows = lines[first].let { if (it.kind == LineKind.Heading) NoteLine() else it.copy(checked = false) }
        val breaks = added.count { it == '\n' }
        // The rest of the line goes down with the last break, and the tick stays with the words it was made for.
        val newLines = when {
            breaks == 0 -> listOf(lines[first])
            before == range(first).first && removed.isEmpty() -> List(breaks) { follows } + lines[first]
            else -> listOf(lines[first]) + List(breaks) { follows }
        }
        return Edited(
            NoteText(now, marks.take(before) + sign.toString().repeat(added.length) + marks.takeLast(after), lines.take(first) + newLines + lines.drop(last + 1)), cursor,
        )
    }

    private fun commonStart(other: String, most: Int): Int { var n = 0; while (n < most && text[n] == other[n]) n++; return n }
    private fun commonEnd(other: String, most: Int): Int { var n = 0; while (n < most && text[text.length - 1 - n] == other[other.length - 1 - n]) n++; return n }

    /** Switches a look on, or off when the whole range has it already. */
    public fun marked(from: Int, until: Int, mark: Int): NoteText {
        val letters = (from until until).filter { text[it] != '\n' }
        val isOn = letters.isNotEmpty() && letters.all { hasMark(it, mark) }
        return copy(marks = marks.mapIndexed { place, sign -> if (place !in from until until) sign else (sign.digitToInt().let { if (isOn) it and mark.inv() else it or mark }).digitToChar() }.joinToString(""))
    }

    /** Makes every touched line one of [kind], or plain again when they all are already. */
    public fun lined(from: Int, until: Int, kind: LineKind): NoteText {
        val touched = lineAt(from)..lineAt(until)
        val isOn = touched.all { lines[it].kind == kind }
        return copy(lines = lines.mapIndexed { place, line -> if (place !in touched) line else if (isOn) NoteLine() else NoteLine(kind, line.level, line.checked && kind == LineKind.Check) })
    }

    public fun ticked(line: Int): NoteText = if (lines[line].kind != LineKind.Check) this else copy(lines = lines.replaced(line, lines[line].copy(checked = !lines[line].checked)))

    private fun <T> List<T>.replaced(place: Int, by: T) = mapIndexed { at, one -> if (at == place) by else one }

    /** The signs before each line: a dot, a number or a box. */
    public val signs: List<String>
        get() {
            val counts = HashMap<Int, Int>()
            return lines.map { line ->
                if (line.kind == LineKind.Number) { counts.keys.removeAll { it > line.level }; counts[line.level] = (counts[line.level] ?: 0) + 1 } else if (line.kind == LineKind.Plain || line.level == 0) counts.clear()
                "    ".repeat(line.level) + when (line.kind) {
                    LineKind.Bullet -> "•  "
                    LineKind.Number -> "${counts[line.level]}.  "
                    LineKind.Check -> if (line.checked) "☑  " else "☐  "
                    else -> ""
                }
            }
        }

    public fun shown(): ShownNote {
        val written = StringBuilder()
        val starts = ArrayList<Int>()
        val out = IntArray(text.length + 1)
        val signs = signs
        for (line in lines.indices) {
            starts += written.length
            written.append(signs[line])
            val range = range(line)
            for (place in range) { out[place] = written.length; written.append(text[place]) }
            out[range.last + 1] = written.length
            if (line < lines.lastIndex) written.append('\n')
        }
        return ShownNote(written.toString(), starts, signs, out)
    }
}

/** The text as it is drawn, with the signs of its lists in it. They are not part of the writing, so the cursor skips them. */
public class ShownNote internal constructor(public val text: String, private val starts: List<Int>, public val signs: List<String>, private val out: IntArray) {
    /** A place in the writing, as a place in [text]. */
    public fun shown(place: Int): Int = out[place.coerceIn(0, out.size - 1)]

    /** A place in [text], as a place in the writing. Inside a sign it is the start of its line. */
    public fun written(place: Int): Int = out.asList().binarySearch(place).let { if (it >= 0) it else minOf(-it - 1, out.size - 1) }

    /** The line whose sign was touched, or null. */
    public fun signAt(place: Int): Int? = starts.indices.firstOrNull { signs[it].isNotEmpty() && place in starts[it] until starts[it] + signs[it].length }
}

/** A note's body: writing, and tables between it. */
public sealed interface NotePart {
    public data class Writing(val note: NoteText = NoteText()) : NotePart
    public data class Table(val rows: List<List<NoteCell>>) : NotePart
}

public data class NoteCell(val note: NoteText = NoteText(), val isHeader: Boolean = false)

/** There is always writing before, between and after the tables, so the cursor finds a place everywhere. */
public data class NoteBody(val parts: List<NotePart> = listOf(NotePart.Writing())) {
    /** All words, for the search and for sharing. */
    val plain: String
        get() = parts.joinToString("\n") { part ->
            when (part) {
                is NotePart.Writing -> part.note.signs.zip(part.note.text.split('\n')) { sign, line -> sign.replace("  ", " ") + line }.joinToString("\n")
                is NotePart.Table -> part.rows.joinToString("\n") { row -> row.joinToString("\t") { it.note.text.replace('\n', ' ') } }
            }
        }.trim()

    val isEmpty: Boolean get() = parts.all { it is NotePart.Writing && it.note.text.isBlank() }

    public fun with(part: Int, new: NotePart): NoteBody = NoteBody(parts.mapIndexed { place, old -> if (place == part) new else old })

    /** Puts an empty table after the line in which the cursor stands. */
    public fun tableAt(part: Int, cursor: Int, rows: Int, columns: Int): NoteBody {
        val note = (parts[part] as? NotePart.Writing)?.note ?: return this
        val line = note.lineAt(cursor)
        val end = note.range(line).last + 1
        val head = NoteText(note.text.take(end), note.marks.take(end), note.lines.take(line + 1))
        val tail = if (line == note.lines.lastIndex) NoteText() else NoteText(note.text.drop(end + 1), note.marks.drop(end + 1), note.lines.drop(line + 1))
        val table = NotePart.Table(List(rows.coerceIn(1, 20)) { List(columns.coerceIn(1, 10)) { NoteCell() } })
        return NoteBody(parts.take(part) + NotePart.Writing(head) + table + NotePart.Writing(tail) + parts.drop(part + 1))
    }

    /** Takes a table out and joins the writing around it. */
    public fun withoutTable(part: Int): NoteBody {
        val before = (parts.getOrNull(part - 1) as? NotePart.Writing)?.note ?: return this
        val after = (parts.getOrNull(part + 1) as? NotePart.Writing)?.note ?: return this
        val joined = when {
            after.text.isEmpty() -> before
            before.text.isEmpty() -> after
            else -> NoteText(before.text + "\n" + after.text, before.marks + "0" + after.marks, before.lines + after.lines)
        }
        return NoteBody(parts.take(part - 1) + NotePart.Writing(joined) + parts.drop(part + 2))
    }

    public fun html(): String = PREFIX + buildString {
        for (part in parts) when (part) {
            is NotePart.Writing -> if (part.note.text.isNotEmpty() || part.note.lines[0].kind != LineKind.Plain || parts.size == 1) writing(part.note)
            is NotePart.Table -> {
                append("<table><tbody>")
                for (row in part.rows) {
                    append("<tr>")
                    for (cell in row) {
                        val tag = if (cell.isHeader) "th" else "td"
                        append("<$tag>")
                        if (cell.note.lines.size == 1 && cell.note.lines[0].kind == LineKind.Plain) letters(cell.note, cell.note.text.indices) else writing(cell.note)
                        append("</$tag>")
                    }
                    append("</tr>")
                }
                append("</tbody></table>")
            }
        }
    }

    private fun StringBuilder.writing(note: NoteText) {
        val open = ArrayList<String>()
        fun close(until: Int) { while (open.size > until) append("</li></${open.removeAt(open.lastIndex)}>") }
        note.lines.forEachIndexed { place, line ->
            val range = note.range(place)
            if (line.kind == LineKind.Bullet || line.kind == LineKind.Number) {
                val list = if (line.kind == LineKind.Bullet) "ul" else "ol"
                close(line.level + 1)
                if (open.size == line.level + 1 && open.last() != list) close(line.level)
                if (open.size == line.level + 1) append("</li><li>") else while (open.size < line.level + 1) { append("<$list><li>"); open += list }
                letters(note, range)
                return@forEachIndexed
            }
            close(0)
            val tag = if (line.kind == LineKind.Heading) "h2" else "div"
            append("<$tag>")
            if (line.kind == LineKind.Check) append("<input type=\"checkbox\" aria-label=\"Checklist item\" contenteditable=\"false\"${if (line.checked) " checked=\"\"" else ""}>")
            letters(note, range)
            append("</$tag>")
        }
        close(0)
    }

    private fun StringBuilder.letters(note: NoteText, range: IntRange) {
        if (range.isEmpty()) { append("<br>"); return }
        var place = range.first
        while (place <= range.last) {
            val sign = note.marks[place]
            var end = place
            while (end <= range.last && note.marks[end] == sign) end++
            val look = sign.digitToInt()
            if (look and Mark.BOLD != 0) append("<b>")
            if (look and Mark.ITALIC != 0) append("<i>")
            append(note.text.substring(place, end).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\u00A0", "&nbsp;"))
            if (look and Mark.ITALIC != 0) append("</i>")
            if (look and Mark.BOLD != 0) append("</b>")
            place = end
        }
    }

    public companion object {
        public const val PREFIX: String = "<!--viola-rich-->"

        /** Reads what the website wrote, or an old note without any formatting. */
        public fun parse(body: String): NoteBody =
            if (body.startsWith(PREFIX)) HtmlNote(body.removePrefix(PREFIX)).read() else NoteBody(listOf(NotePart.Writing(NoteText(body.replace("\r\n", "\n")))))
    }
}

/** Reads the few tags the website allows in a note. Any other one is skipped and its words stay. */
private class HtmlNote(private val html: String) {
    private class Writer {
        val text = StringBuilder()
        val marks = StringBuilder()
        val lines = ArrayList<NoteLine>()
        private var kind = NoteLine()
        private var started = false

        fun line(line: NoteLine) { flush(); kind = line; if (line.kind != LineKind.Plain) started = true }
        fun check(checked: Boolean) { kind = NoteLine(LineKind.Check, kind.level, checked); started = true }
        fun letter(letter: Char, look: Int) {
            if (letter == '\n') { end(); return }
            begin(); text.append(letter); marks.append(look.digitToChar())
        }
        private var isOpen = false
        private fun begin() { if (!isOpen) { if (lines.isNotEmpty()) { text.append('\n'); marks.append('0') }; lines += kind; isOpen = true }; started = true; lines[lines.lastIndex] = kind }
        /** A break always ends a line, also an empty one. */
        fun end() { begin(); lines[lines.lastIndex] = kind; isOpen = false; started = false; kind = NoteLine() }
        fun flush() { if (started) end() else kind = NoteLine() }
        val isBlank: Boolean get() = lines.isEmpty() && !started
        fun done(): NoteText { flush(); return if (lines.isEmpty()) NoteText() else NoteText(text.toString(), marks.toString(), lines.toList()) }
    }

    private val parts = ArrayList<NotePart>()
    private var writer = Writer()
    private var rows: ArrayList<ArrayList<NoteCell>>? = null
    private var outside: Writer? = null
    private var isHeader = false
    private val lists = ArrayList<LineKind>()
    private var bold = 0
    private var italic = 0

    fun read(): NoteBody {
        var place = 0
        while (place < html.length) {
            val letter = html[place]
            if (letter == '<') {
                if (html.startsWith("<!--", place)) { place = html.indexOf("-->", place).let { if (it < 0) html.length else it + 3 }; continue }
                val end = html.indexOf('>', place)
                if (end > place + 1 && (html[place + 1].isLetter() || html[place + 1] == '/')) { tag(html.substring(place + 1, end)); place = end + 1; continue }
            }
            if (letter == '&') {
                val end = html.indexOf(';', place)
                val found = if (end in place + 2..place + 10) entity(html.substring(place + 1, end)) else null
                if (found != null) { found.forEach(::write); place = end + 1; continue }
            }
            write(letter)
            place++
        }
        if (rows != null) endTable()
        parts += NotePart.Writing(writer.done())
        return NoteBody(parts)
    }

    /** Between the cells of a table there are only the breaks of the source. */
    private fun write(letter: Char) { if (rows == null || outside != null) writer.letter(letter, (if (bold > 0) Mark.BOLD else 0) or (if (italic > 0) Mark.ITALIC else 0)) }

    private fun entity(name: String): String? = when (name) {
        "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> "\u00A0"
        else -> if (!name.startsWith("#")) null else runCatching { String(Character.toChars(if (name[1] in "xX") name.drop(2).toInt(16) else name.drop(1).toInt())) }.getOrNull()
    }

    private fun tag(inside: String) {
        val closes = inside.startsWith("/")
        val name = inside.trimStart('/').takeWhile { it.isLetterOrDigit() }.lowercase()
        when (name) {
            "br" -> writer.end()
            "b", "strong" -> bold = maxOf(0, bold + if (closes) -1 else 1)
            "i", "em" -> italic = maxOf(0, italic + if (closes) -1 else 1)
            "h2" -> writer.line(if (closes) NoteLine() else NoteLine(LineKind.Heading))
            "ul", "ol" -> { writer.flush(); if (closes) lists.removeLastOrNull() else lists += if (name == "ul") LineKind.Bullet else LineKind.Number }
            "li" -> if (closes) writer.flush() else writer.line(NoteLine(lists.lastOrNull() ?: LineKind.Bullet, maxOf(0, lists.size - 1)))
            "div", "p" -> if (lists.isEmpty()) writer.flush()
            "input" -> if ("checkbox" in inside) writer.check(Regex("\\schecked(\\s|=|/|$)").containsMatchIn(inside))
            "table" -> if (closes) endTable() else if (rows == null) { parts += NotePart.Writing(writer.done()); writer = Writer(); rows = ArrayList() }
            "tr" -> if (outside == null) { if (!closes) rows?.add(ArrayList()) }
            "td", "th" -> if (rows != null) {
                if (closes) endCell() else { endCell(); if (rows!!.isEmpty()) rows!!.add(ArrayList()); outside = writer; writer = Writer(); isHeader = name == "th" }
            }
        }
    }

    private fun endCell() {
        val before = outside ?: return
        rows!!.last() += NoteCell(writer.done(), isHeader)
        writer = before
        outside = null
        lists.clear()
    }

    private fun endTable() {
        endCell()
        val all = rows.orEmpty().filter { it.isNotEmpty() }
        rows = null
        if (all.isEmpty()) return
        // A table with rows of different lengths is filled up, so every row can be drawn and written.
        val widest = all.maxOf { it.size }
        parts += NotePart.Table(all.map { row -> row + List(widest - row.size) { NoteCell() } })
        writer = Writer()
    }
}
