package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class NotesTest {
    private fun body(html: String) = NoteBody.parse(NoteBody.PREFIX + html)
    private fun writing(html: String) = (body(html).parts.single() as NotePart.Writing).note
    private fun kinds(note: NoteText) = note.lines.map { it.kind }
    private fun again(html: String) = body(html).html().removePrefix(NoteBody.PREFIX)

    @Test fun `what a browser writes becomes lines`() {
        assertEquals("one\ntwo\n\nthree", writing("one<div>two</div><div><br></div><div>three</div>").text)
        assertEquals("a\n\nb", writing("a<br><br>b").text)
        assertEquals("a", writing("<div>a<br></div>").text)
        // The page keeps breaks and spaces as they are.
        assertEquals("a\n  b", writing("a\n  b").text)
        assertEquals("<x> & \u00A0é", writing("&lt;x&gt; &amp; &nbsp;&#233;").text)
        assertEquals("words", writing("<span onclick=\"x()\">words</span><!-- not me -->").text)
        assertEquals("", writing("").text)
        assertEquals("plain <b>text</b>", (NoteBody.parse("plain <b>text</b>").parts.single() as NotePart.Writing).note.text)
    }

    @Test fun `lists, boxes and headings keep their kind and depth`() {
        val note = writing("<h2>Plan</h2><ul><li>one</li><li>two<ul><li>deep</li></ul></li></ul><ol><li>first</li><li>second</li></ol><div><input type=\"checkbox\" aria-label=\"Checklist item\" checked=\"\">done</div><div><input type=\"checkbox\">open</div>")
        assertEquals("Plan\none\ntwo\ndeep\nfirst\nsecond\ndone\nopen", note.text)
        assertEquals(listOf(LineKind.Heading, LineKind.Bullet, LineKind.Bullet, LineKind.Bullet, LineKind.Number, LineKind.Number, LineKind.Check, LineKind.Check), kinds(note))
        assertEquals(listOf("", "•  ", "•  ", "    •  ", "1.  ", "2.  ", "☑  ", "☐  "), note.signs)
        // An empty point is a line too.
        assertEquals(2, writing("<ul><li>a</li><li><br></li></ul>").lines.size)
    }

    @Test fun `what the app writes reads the same again`() {
        for (html in listOf(
            "<div>one</div><div><br></div><div>two <b>bold</b> <i>slanted</i> <b><i>both</i></b></div>",
            "<ul><li>one</li><li>two<ul><li>deep</li></ul></li><li>three</li></ul><div>end</div>",
            "<ol><li>one</li></ol><ul><li>other</li></ul>",
            "<h2>Title</h2><div><input type=\"checkbox\" aria-label=\"Checklist item\" contenteditable=\"false\" checked=\"\">milk &amp; tea</div>",
            "<div>before</div><table><tbody><tr><th>a</th><th><br></th></tr><tr><td>1</td><td><b>2</b></td></tr></tbody></table><div>after</div>",
        )) {
            assertEquals(html, again(html))
            assertEquals(body(html), body(again(html)))
        }
    }

    @Test fun `a table stands between two pieces of writing and can go again`() {
        val start = NoteBody(listOf(NotePart.Writing(NoteText("one\ntwo"))))
        val with = start.tableAt(0, 1, 2, 3)
        assertEquals(3, with.parts.size)
        assertEquals(listOf("one", "two"), with.parts.filterIsInstance<NotePart.Writing>().map { it.note.text })
        assertEquals(listOf(3, 3), (with.parts[1] as NotePart.Table).rows.map { it.size })
        assertEquals(start, with.withoutTable(1))
        assertEquals(listOf(2, 2), (body("<table><tr><td>a</td><td>b</td></tr><tr><td>c</td></tr></table>").parts[1] as NotePart.Table).rows.map { it.size })
        assertFalse(with.isEmpty)
    }

    @Test fun `typing keeps the looks where they were`() {
        val note = writing("<div>a <b>bold</b> end</div>")
        assertEquals("<div>a <b>bolder</b> end</div>", NoteBody(listOf(NotePart.Writing(note.typed("a bolder end", 8).note))).html().removePrefix(NoteBody.PREFIX))
        // The same letter twice: the cursor says which one is new.
        assertEquals("100", NoteText("aa", "10").typed("aaa", 3).note.marks)
        assertEquals("110", NoteText("aa", "10").typed("aaa", 2).note.marks)
        assertEquals("33", NoteText().typed("ab", 2, Mark.BOLD or Mark.ITALIC).note.marks)
        val gone = note.typed("aend", 1).note
        assertEquals("0000", gone.marks)
    }

    @Test fun `enter goes on with a list and ends it on an empty line`() {
        val one = NoteText("milk", lines = listOf(NoteLine(LineKind.Check, checked = true)))
        val two = one.typed("milk\n", 5).note
        assertEquals(listOf(NoteLine(LineKind.Check, checked = true), NoteLine(LineKind.Check)), two.lines)
        val ended = two.typed("milk\n\n", 6)
        assertEquals("milk\n", ended.note.text)
        assertEquals(LineKind.Plain, ended.note.lines[1].kind)
        assertEquals(5, ended.cursor)
        // Enter before the words moves the tick down with them.
        assertEquals(listOf(false, true), one.typed("\nmilk", 1).note.lines.map { it.checked })
        assertEquals(listOf(LineKind.Heading, LineKind.Plain), kinds(NoteText("T", lines = listOf(NoteLine(LineKind.Heading))).typed("T\n", 2).note))
    }

    @Test fun `deleting back leaves the list first and then joins the lines`() {
        val note = NoteText("a\nb", lines = listOf(NoteLine(), NoteLine(LineKind.Bullet)))
        val first = note.typed("ab", 1)
        assertEquals("a\nb", first.note.text)
        assertEquals(LineKind.Plain, first.note.lines[1].kind)
        assertEquals(2, first.cursor)
        assertEquals("ab", first.note.typed("ab", 1).note.text)
        // Many lines at once, as when all is selected and written over.
        assertEquals(1, NoteText("a\nb\nc").typed("x", 1).note.lines.size)
        assertEquals("a\nx\nc", NoteText("a\nb\nc").typed("a\nx\nc", 3).note.text)
    }

    @Test fun `buttons switch looks and kinds on and off`() {
        val note = NoteText("one\ntwo")
        assertEquals("1110111", note.marked(0, 7, Mark.BOLD).marks.let { it.take(3) + "0" + it.drop(4) })
        assertEquals("0000", note.marked(0, 3, Mark.BOLD).marked(0, 3, Mark.BOLD).marks.take(4))
        assertEquals(listOf(LineKind.Number, LineKind.Number), kinds(note.lined(0, 5, LineKind.Number)))
        assertEquals(listOf(LineKind.Plain, LineKind.Plain), kinds(note.lined(0, 5, LineKind.Number).lined(0, 5, LineKind.Number)))
        assertTrue(note.lined(5, 5, LineKind.Check).ticked(1).lines[1].checked)
    }

    @Test fun `the cursor never stands inside a list's sign`() {
        val shown = NoteText("one\ntwo", lines = listOf(NoteLine(), NoteLine(LineKind.Bullet))).shown()
        assertEquals("one\n•  two", shown.text)
        assertEquals(listOf(0, 3, 7, 10), listOf(0, 3, 4, 7).map(shown::shown))
        assertEquals(listOf(3, 4, 4, 4, 4, 5), listOf(3, 4, 5, 6, 7, 8).map(shown::written))
        assertEquals(listOf(null, 1, 1, null), listOf(3, 4, 6, 7).map(shown::signAt))
        for (place in 0..7) assertEquals(place, shown.written(shown.shown(place)))
    }

    @Test fun `a change goes into the newest list and never over someone else's`() {
        val base = Note("a", "Trip", "x", "2026-12-28T10:00:00.000Z")
        val other = Note("b", "Other", "y", "2026-12-28T09:00:00.000Z")
        val mine = base.copy(body = "mine", updatedAt = "2026-12-28T11:00:00.000Z")
        assertEquals(listOf("mine", "y"), Notes(listOf(base, other)).with(mine, base).notes.notes.map { it.body })
        val changed = Notes(listOf(base.copy(body = "theirs", updatedAt = "2026-12-28T10:30:00.000Z"), other)).with(mine, base)
        assertTrue(changed.isCopy)
        assertEquals(listOf("Trip (2)", "Trip", "Other"), changed.notes.notes.map { it.title })
        // Deleted somewhere else while it was being written here: what was written stays.
        assertEquals(listOf("mine", "y"), Notes(listOf(other)).with(mine, base).notes.notes.map { it.body })
        // An empty note is no note.
        assertEquals(1, Notes(listOf(base, other)).with(base.copy(title = "", body = NoteBody().html()), base).notes.notes.size)
        assertNull(Notes().with(Note.new(), null).mine)
    }

    @Test fun `notes stand under the website's three titles`() {
        fun note(id: String, at: String) = Note(id, id, "", at)
        val notes = Notes(listOf(note("old", "2026-11-01T10:00:00.000Z"), note("week", "2026-12-25T10:00:00.000Z"), note("now", "2026-12-28T08:00:00.000Z"), note("newer", "2026-12-28T09:00:00.000Z")))
        val groups = notes.groups("", Instant.parse("2026-12-28T12:00:00Z"), ZoneOffset.UTC)
        assertEquals(listOf("Today" to listOf("newer", "now"), "Previous 7 days" to listOf("week"), "Earlier" to listOf("old")), groups.map { (title, all) -> title to all.map { it.id } })
        assertTrue(Note("x", body = NoteBody.PREFIX + "<div>Buy <b>milk</b></div>").fits("buy milk"))
    }

    @Test fun `only what the server knows is sent`() {
        val json = WorkspaceJson.encodeToString(Notes.serializer(), Notes(listOf(Note("a", "T", "b", "2026-12-28T10:00:00.000Z"))))
        assertEquals("""{"notes":[{"id":"a","title":"T","body":"b","updatedAt":"2026-12-28T10:00:00.000Z"}]}""", json)
        assertEquals("""{"notes":[]}""", WorkspaceJson.encodeToString(Notes.serializer(), Notes()))
    }
}
