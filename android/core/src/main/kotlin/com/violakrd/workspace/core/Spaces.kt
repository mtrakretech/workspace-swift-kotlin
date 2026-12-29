package com.violakrd.workspace.core

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `GET /spaces`: the whiteboards. */
@Serializable
public data class SpacesPage(val spaces: List<Space> = emptyList(), val canEdit: Boolean = false)

@Serializable
public data class Space(val id: Int, val name: String = "", @SerialName("updated_at") val updatedAt: String? = null)

/** A place on a board. The board's own points are the website's pixels and the phone's dp. */
@Serializable
public data class Spot(val x: Int, val y: Int)

public enum class CardKind(public val title: String) { Text("Text"), Note("Note"), Comment("Comment"), Todo("List"), Reference("Reference"), Link("Link"), File("File"), Task("Task") }

@Serializable
public data class BoardCard(
    val id: Int,
    @SerialName("kind") val kindName: String = "text",
    val title: String? = null,
    val content: String? = null,
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("task_id") val taskId: Int? = null,
    val x: Int = 0,
    val y: Int = 0,
    @SerialName("wire_color") val color: String? = null,
    val assets: List<SpaceNode.Asset> = emptyList(),
) {
    val kind: CardKind
        get() = when (kindName) {
            "note" -> CardKind.Note; "comment" -> CardKind.Comment; "list" -> CardKind.Todo; "reference" -> CardKind.Reference
            "link" -> CardKind.Link; "file" -> CardKind.File; "task" -> CardKind.Task; else -> CardKind.Text
        }
    val isText: Boolean get() = kind in setOf(CardKind.Text, CardKind.Note, CardKind.Comment, CardKind.Todo)
    val shownTitle: String get() = title?.ifBlank { null } ?: kind.title
    val words: String get() = content.orEmpty()
    val spot: Spot get() = Spot(x, y)
}

@Serializable
public data class BoardLine(val id: Int, @SerialName("source_id") val source: Int, @SerialName("target_id") val target: Int)

/** The part of a board that changes while people work on it. */
@Serializable
public data class BoardCards(@SerialName("nodes") val cards: List<BoardCard> = emptyList(), @SerialName("connections") val lines: List<BoardLine> = emptyList()) {
    /** True when the board really is as [step] left it. The server answers a step back the same way when it refused it. */
    public fun shows(step: BoardStep): Boolean {
        fun card(id: Int) = cards.firstOrNull { it.id == id }
        return when (step) {
            is BoardStep.Move -> card(step.card)?.spot == step.to
            is BoardStep.Write -> card(step.card)?.let { it.words.trim() == step.after.trim() } == true
            is BoardStep.Line -> lines.any { it.source == step.source && it.target == step.target } == step.present
            is BoardStep.TaskLine -> card(step.card)?.let { it.taskId == step.after } == true
            is BoardStep.MoveTask -> true
            is BoardStep.Several -> step.steps.all(::shows)
        }
    }
}

/** `GET /spaces/{id}`: a whole board. */
@Serializable
public data class BoardPage(
    @SerialName("client") val space: Space,
    val clients: List<ClientRef> = emptyList(),
    @SerialName("nodes") val cards: List<BoardCard> = emptyList(),
    @SerialName("connections") val lines: List<BoardLine> = emptyList(),
    val library: List<Saved> = emptyList(),
    val tasks: List<WorkspaceTask> = emptyList(),
    val employees: List<Member> = emptyList(),
    val workTypes: List<WorkType> = emptyList(),
    val canEdit: Boolean = false,
    val canCreateTask: Boolean = false,
) {
    /** A piece that was kept to be used again on any board. */
    @Serializable
    public data class Saved(val id: Int, val title: String = "", val kind: String = "")

    /** The cards that are written on. A task has a card of its own kind. */
    val ideas: List<BoardCard> get() = cards.filter { it.kind != CardKind.Task }

    /** Each task with the card that put it on the board. Newest first, as the website lists them. */
    val taskCards: List<Pair<WorkspaceTask, BoardCard>>
        get() = tasks.mapNotNull { task -> cards.firstOrNull { it.kind == CardKind.Task && it.taskId == task.id }?.let { task to it } }

    /** The server sends every task there is. Only the ones on this board are kept. */
    public fun trimmed(): BoardPage {
        val used = cards.mapNotNullTo(mutableSetOf()) { it.taskId }
        return copy(tasks = tasks.filter { it.id in used })
    }

    public fun with(fresh: BoardCards): BoardPage = copy(cards = fresh.cards, lines = fresh.lines)

    /** A task came onto the board that this page knows nothing about yet. */
    public fun misses(fresh: BoardCards): Boolean = fresh.cards.any { it.kind == CardKind.Task && it.taskId != null && tasks.none { task -> task.id == it.taskId } }
}

/** Something done on a board that can be taken back, and done again. */
public sealed interface BoardStep {
    public val back: BoardStep

    public data class Move(val card: Int, val from: Spot, val to: Spot) : BoardStep { override val back: Move get() = Move(card, to, from) }
    /** The place of a task's card is only known to this phone, as it is only known to one browser on the website. */
    public data class MoveTask(val task: Int, val from: Spot, val to: Spot) : BoardStep { override val back: MoveTask get() = MoveTask(task, to, from) }
    public data class Write(val card: Int, val before: String, val after: String) : BoardStep { override val back: Write get() = Write(card, after, before) }
    public data class Line(val source: Int, val target: Int, val present: Boolean) : BoardStep { override val back: Line get() = copy(present = !present) }
    public data class TaskLine(val card: Int, val before: Int?, val after: Int?) : BoardStep { override val back: TaskLine get() = TaskLine(card, after, before) }
    public data class Several(val steps: List<BoardStep>) : BoardStep { override val back: Several get() = Several(steps.asReversed().map { it.back }) }
}

/** What was done on a board since it was opened. */
public data class BoardHistory(val done: List<BoardStep> = emptyList(), val undone: List<BoardStep> = emptyList()) {
    public fun plus(step: BoardStep): BoardHistory = BoardHistory((done + step).takeLast(100))
    public fun stepBack(): BoardHistory = if (done.isEmpty()) this else BoardHistory(done.dropLast(1), undone + done.last())
    /** Without what was done to a card that is gone. */
    public fun without(card: Int): BoardHistory = BoardHistory(done.filterNot { it.touches(card) }, undone.filterNot { it.touches(card) })
    private fun BoardStep.touches(card: Int): Boolean = when (this) {
        is BoardStep.Move -> this.card == card; is BoardStep.Write -> this.card == card; is BoardStep.TaskLine -> this.card == card
        is BoardStep.Line -> source == card || target == card; is BoardStep.MoveTask -> false; is BoardStep.Several -> steps.any { it.touches(card) }
    }
    public fun stepOn(): BoardHistory = if (undone.isEmpty()) this else BoardHistory(done + undone.last(), undone.dropLast(1))
}

/** A new task made on the board, or the changes to one that lies on it. */
public data class BoardTask(val clientId: Int? = null, val personId: Int? = null, val workTypeId: Int? = null, val day: LocalDate) {
    val problem: String? get() = when { clientId == null -> "Choose a client."; personId == null -> "Choose a person."; workTypeId == null -> "Choose a type."; else -> null }

    public companion object {
        /** The day is the one that the server changes for this task. */
        public fun of(task: WorkspaceTask, today: LocalDate): BoardTask =
            BoardTask(task.clientId, task.userId, task.workTypeId, task.productionDay ?: task.prepareDay?.takeIf { task.scheduledDay == null } ?: task.scheduledDay ?: today)
    }
}

/** Bold and italic letters are written with stars, the way the website reads them. */
public object BoardText {
    private val marked = Regex("""\*\*([^*\n]+)\*\*|\*([^*\n]+)\*""")

    public fun read(words: String): NoteText {
        val text = StringBuilder()
        val marks = StringBuilder()
        fun add(piece: String, mark: Int) { text.append(piece); marks.append(mark.digitToChar().toString().repeat(piece.length)) }
        var last = 0
        for (found in marked.findAll(words)) {
            add(words.substring(last, found.range.first), 0)
            if (found.groupValues[1].isNotEmpty()) add(found.groupValues[1], Mark.BOLD) else add(found.groupValues[2], Mark.ITALIC)
            last = found.range.last + 1
        }
        add(words.substring(last), 0)
        return NoteText(text.toString(), marks.toString())
    }

    public fun write(note: NoteText): String = buildString {
        var place = 0
        while (place < note.text.length) {
            fun sign(at: Int) = when { note.text[at] == '\n' -> ""; note.hasMark(at, Mark.BOLD) -> "**"; note.hasMark(at, Mark.ITALIC) -> "*"; else -> "" }
            val sign = sign(place)
            var end = place
            while (end < note.text.length && sign(end) == sign) end++
            val piece = note.text.substring(place, end)
            // A star inside would end the marks too early.
            if ('*' in piece) append(piece) else append(sign).append(piece).append(sign)
            place = end
        }
    }
}

/** One thing that lies on a board: an idea's card, or a task's. */
public data class BoardItem(val id: Int, val isTask: Boolean = false)

public data class BoardPoint(val x: Float, val y: Float) {
    public fun to(other: BoardPoint): Float = hypot(x - other.x, y - other.y)
}

public data class BoardBox(val left: Float, val top: Float, val width: Float, val height: Float) {
    public fun holds(point: BoardPoint, around: Float = 0f): Boolean =
        point.x >= left - around && point.x <= left + width + around && point.y >= top - around && point.y <= top + height + around
}

/** Which part of a board is on the screen, and how large. */
public data class BoardView(val x: Float = 0f, val y: Float = 0f, val zoom: Float = 1f) {
    public fun toBoard(point: BoardPoint): BoardPoint = BoardPoint((point.x - x) / zoom, (point.y - y) / zoom)

    public fun moved(byX: Float, byY: Float): BoardView = copy(x = x + byX, y = y + byY)

    /** Two fingers: what was between them stays between them. */
    public fun pinched(from: BoardPoint, to: BoardPoint, times: Float): BoardView {
        val new = (zoom * times).coerceIn(LEAST, MOST)
        return BoardView(to.x - (from.x - x) * new / zoom, to.y - (from.y - y) * new / zoom, new)
    }

    public companion object {
        public const val LEAST: Float = 0.01f
        public const val MOST: Float = 2f

        /** Everything at once, never larger than it is. */
        public fun of(boxes: List<BoardBox>, width: Float, height: Float, margin: Float = 24f): BoardView {
            if (boxes.isEmpty() || width <= 0 || height <= 0) return BoardView()
            val left = boxes.minOf { it.left } - BoardShape.ROOM
            val top = boxes.minOf { it.top }
            val wide = (boxes.maxOf { it.left + it.width } + BoardShape.ROOM - left).coerceAtLeast(1f)
            val high = (boxes.maxOf { it.top + it.height } - top).coerceAtLeast(1f)
            val zoom = minOf((width - 2 * margin).coerceAtLeast(1f) / wide, (height - 2 * margin).coerceAtLeast(1f) / high).coerceIn(LEAST, 1f)
            return BoardView((width - wide * zoom) / 2 - left * zoom, (height - high * zoom) / 2 - top * zoom, zoom)
        }

        /** One card in the middle, in its full size. */
        public fun at(box: BoardBox, width: Float, height: Float): BoardView =
            BoardView(width / 2 - box.left - box.width / 2, height / 2 - box.top - minOf(box.height, height * 0.8f) / 2)
    }
}

/** The sizes the website draws a board with, so that a board looks the same on both. */
public object BoardShape {
    public const val WIDTH: Float = 260f
    /** How far the round handles stand beside a card, and how far down. */
    public const val HANDLE_OUT: Float = 32f
    public const val HANDLE_DOWN: Float = 65f
    internal const val ROOM: Float = 52f

    public fun handle(card: BoardPoint, isRight: Boolean): BoardPoint = BoardPoint(card.x + if (isRight) WIDTH + HANDLE_OUT else -HANDLE_OUT, card.y + HANDLE_DOWN)

    /** The four points of the curve between two cards. */
    public fun wire(from: BoardPoint, to: BoardPoint): List<BoardPoint> {
        val goesRight = to.x >= from.x
        val start = handle(from, goesRight)
        val end = handle(to, !goesRight)
        val bend = maxOf(60f, abs(end.x - start.x) * 0.45f) * if (goesRight) 1 else -1
        return listOf(start, BoardPoint(start.x + bend, start.y), BoardPoint(end.x - bend, end.y), end)
    }

    private fun on(wire: List<BoardPoint>, t: Float): BoardPoint {
        val u = 1 - t
        val (a, b, c, d) = listOf(u * u * u, 3 * u * u * t, 3 * u * t * t, t * t * t)
        return BoardPoint(a * wire[0].x + b * wire[1].x + c * wire[2].x + d * wire[3].x, a * wire[0].y + b * wire[1].y + c * wire[2].y + d * wire[3].y)
    }

    /** How far a finger is from a curve. */
    public fun distance(wire: List<BoardPoint>, point: BoardPoint): Float {
        var last = wire[0]
        var least = Float.MAX_VALUE
        for (step in 1..24) {
            val next = on(wire, step / 24f)
            val long = (next.x - last.x).let { it * it } + (next.y - last.y).let { it * it }
            val along = if (long == 0f) 0f else (((point.x - last.x) * (next.x - last.x) + (point.y - last.y) * (next.y - last.y)) / long).coerceIn(0f, 1f)
            least = minOf(least, point.to(BoardPoint(last.x + (next.x - last.x) * along, last.y + (next.y - last.y) * along)))
            last = next
        }
        return least
    }

    /** A tidy grid, with the cards that belong together first. */
    public fun arranged(items: List<Pair<BoardItem, BoardBox>>, linked: Set<BoardItem>, width: Float, height: Float): Map<BoardItem, Spot> {
        if (items.isEmpty()) return emptyMap()
        val columns = ceil(sqrt(items.size * width / height.coerceAtLeast(1f))).toInt().coerceAtLeast(1)
        val across = ceil(items.maxOf { it.second.width }).toInt() + 140
        val down = ceil(items.maxOf { it.second.height }).toInt() + 100
        return items.sortedBy { it.first !in linked }.mapIndexed { place, (item, _) -> item to Spot(100 + place % columns * across, 80 + place / columns * down) }.toMap()
    }
}
