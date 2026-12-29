package com.violakrd.workspace.core

import java.time.LocalDate
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpacesTest {
    private val whole = WorkspaceJson.decodeFromJsonElement(BoardPage.serializer(), WorkspaceJson.parseToJsonElement(Fixtures.text("space")).jsonObject.getValue("props"))
    private val board = whole.trimmed()

    @Test fun `a board keeps only its own tasks`() {
        assertEquals(listOf(201), board.tasks.map { it.id })
        assertEquals(listOf(201 to 36), board.taskCards.map { (task, card) -> task.id to card.id })
        assertEquals(listOf(31, 32, 33, 34, 35), board.ideas.map { it.id })
        assertEquals(listOf("Opening line", "Note", "Mood", "Link", "File"), board.ideas.map { it.shownTitle })
        val cards = BoardCards(board.cards, board.lines)
        assertFalse(board.misses(cards))
        assertTrue(board.misses(cards.copy(cards = cards.cards + BoardCard(40, "task", taskId = 202))))
    }

    @Test fun `stars become bold and italic letters and come back the same`() {
        val note = BoardText.read(board.cards[0].words)
        assertEquals("Start with warm light and a slow zoom.\nThen the cup.", note.text)
        assertTrue(note.hasMark(11, Mark.BOLD))
        assertTrue(note.hasMark(28, Mark.ITALIC))
        for (words in listOf(board.cards[0].words, board.cards[1].words, "", "2 * 3 * 4", "a ** b", "*", "one\n\ntwo\n")) assertEquals(words, BoardText.write(BoardText.read(words)))
        // Marks never go over the end of a line, where the website would not read them.
        assertEquals("**a**\n**b**", BoardText.write(NoteText("a\nb", "101")))
        assertEquals("**ab**", BoardText.write(NoteText("ab", "33")))
        assertEquals("a*b", BoardText.write(NoteText("a*b", "111")))
    }

    @Test fun `every step can be taken back and done again`() {
        val steps = listOf(
            BoardStep.Move(31, Spot(1, 2), Spot(3, 4)), BoardStep.MoveTask(201, Spot(1, 2), Spot(3, 4)), BoardStep.Write(31, "a", "b"),
            BoardStep.Line(31, 33, true), BoardStep.TaskLine(33, null, 201),
        )
        for (step in steps + BoardStep.Several(steps)) assertEquals(step, step.back.back)
        assertEquals(BoardStep.Line(31, 33, false), steps[3].back)
        assertEquals(steps.asReversed().map { it.back }, BoardStep.Several(steps).back.steps)
        var history = BoardHistory().plus(steps[0]).plus(steps[2])
        history = history.stepBack()
        assertEquals(listOf(steps[2]), history.undone)
        assertEquals(steps[2], history.stepOn().done.last())
        // Something new ends what could be done again.
        assertTrue(history.plus(steps[3]).undone.isEmpty())
        assertEquals(BoardHistory(), BoardHistory().stepBack().stepOn())
    }

    @Test fun `the board says whether a step really happened`() {
        val cards = BoardCards(board.cards, board.lines)
        assertTrue(cards.shows(BoardStep.Move(31, Spot(0, 0), Spot(40, 80))))
        assertFalse(cards.shows(BoardStep.Move(31, Spot(40, 80), Spot(0, 0))))
        assertTrue(cards.shows(BoardStep.Line(31, 33, true)))
        assertFalse(cards.shows(BoardStep.Line(33, 31, true)))
        assertTrue(cards.shows(BoardStep.TaskLine(33, null, 201)))
        // The server cuts the spaces at the end off.
        assertTrue(cards.shows(BoardStep.Write(34, "", "https://example.com/music \n")))
        assertFalse(cards.shows(BoardStep.Several(listOf(BoardStep.Line(31, 33, true), BoardStep.Write(99, "", "")))))
    }

    @Test fun `two fingers keep what is between them`() {
        // The same numbers as the website's own check.
        assertEquals(BoardView(-80f, -70f, 2f), BoardView().pinched(BoardPoint(100f, 100f), BoardPoint(120f, 130f), 2f))
        assertEquals(0.01f, BoardView().pinched(BoardPoint(0f, 0f), BoardPoint(0f, 0f), 0f).zoom)
        val view = BoardView(30f, -20f, 0.5f)
        val finger = BoardPoint(200f, 300f)
        val before = view.toBoard(finger)
        val after = view.pinched(finger, finger, 1.7f).toBoard(finger)
        assertEquals(0f, before.to(after), 0.01f)
    }

    @Test fun `the whole board fits on the screen`() {
        val boxes = listOf(BoardBox(40f, 80f, 260f, 200f), BoardBox(1500f, 900f, 260f, 400f))
        val view = BoardView.of(boxes, 400f, 800f)
        for (corner in listOf(BoardPoint(40f - 48, 80f), BoardPoint(1760f + 48, 1300f))) {
            val x = corner.x * view.zoom + view.x
            val y = corner.y * view.zoom + view.y
            assertTrue("$x $y", x in 0f..400f && y in 0f..800f)
        }
        assertEquals(1f, BoardView.of(boxes.take(1), 900f, 900f).zoom)
        assertEquals(BoardView(), BoardView.of(emptyList(), 400f, 800f))
    }

    @Test fun `a line leaves the side that looks at the other card and can be touched`() {
        val wire = BoardShape.wire(BoardPoint(0f, 0f), BoardPoint(500f, 200f))
        assertEquals(BoardPoint(292f, 65f), wire.first())
        assertEquals(BoardPoint(468f, 265f), wire.last())
        assertEquals(BoardPoint(-32f, 65f), BoardShape.wire(BoardPoint(500f, 0f), BoardPoint(0f, 0f)).last().let { BoardPoint(it.x - 324f, it.y) })
        assertTrue(BoardShape.distance(wire, BoardPoint(380f, 165f)) < 2f)
        assertTrue(BoardShape.distance(wire, BoardPoint(380f, 400f)) > 100f)
    }

    @Test fun `arranging puts linked cards first and none on another`() {
        val items = (1..7).map { BoardItem(it) to BoardBox(0f, 0f, 260f, 100f + it * 20) }
        val spots = BoardShape.arranged(items, setOf(BoardItem(6), BoardItem(3)), 400f, 800f)
        assertEquals(Spot(100, 80), spots[BoardItem(3)])
        assertEquals(Spot(500, 80), spots[BoardItem(6)])
        assertEquals(7, spots.values.toSet().size)
        assertEquals(setOf(80, 420, 760, 1100), spots.values.map { it.y }.toSet())
        assertTrue(BoardShape.arranged(emptyList(), emptySet(), 1f, 1f).isEmpty())
    }

    @Test fun `a task on a board changes the day that the server changes`() {
        val today = LocalDate.of(2026, 12, 28)
        val task = board.tasks[0]
        assertEquals(BoardTask(1, 7, 2, LocalDate.of(2026, 12, 30)), BoardTask.of(task, today))
        assertEquals(LocalDate.of(2026, 12, 29), BoardTask.of(task.copy(productionRaw = "2026-12-29"), today).day)
        assertEquals(LocalDate.of(2026, 12, 30), BoardTask.of(task.copy(prepareRaw = "2026-12-27"), today).day)
        assertEquals(LocalDate.of(2026, 12, 27), BoardTask.of(task.copy(scheduledRaw = null, prepareRaw = "2026-12-27"), today).day)
        assertEquals("Choose a client.", BoardTask(day = today).problem)
        assertNull(BoardTask(1, 7, 2, today).problem)
    }

    @Test fun `a link leads to a board and to one of its cards`() {
        assertEquals(Destination.Board(5, 31), Destination.parse("https://workspace.violakrd.com/clients-calendar/spaces/5#node-31"))
        assertEquals(Destination.Board(5), Destination.parse("/clients-calendar/spaces/5"))
        assertEquals(Destination.Open(Area.Spaces), Destination.parse("/clients-calendar/spaces"))
    }
}
