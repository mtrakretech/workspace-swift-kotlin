package com.violakrd.workspace.ui.spaces

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

@Stable
class SpacesModel(private val person: SignedIn) {
    val list = Remote(person, Remote.Saved(person.graph.pages, "spaces", SpacesPage.serializer())) { person.workspace.spaces() }
    private val boards = mutableMapOf<Int, BoardModel>()

    fun board(id: Int): BoardModel = boards.getOrPut(id) { BoardModel(person, id) }

    /** Somebody changed something on a board. Only the ones on the screen care. */
    fun refreshOpen() = boards.values.filter { it.isOpen }.forEach { it.page.refresh() }
}

/** A line between two things on a board. A task's own line has no [line] of the server. */
@Immutable
data class BoardWire(val from: BoardItem, val to: BoardItem, val color: String?, val line: BoardLine?)

fun BoardPage.wires(): List<BoardWire> {
    val byId = ideas.associateBy { it.id }
    val shownTasks = taskCards.mapTo(mutableSetOf()) { it.first.id }
    return ideas.filter { it.taskId in shownTasks }.map { BoardWire(BoardItem(it.id), BoardItem(it.taskId!!, isTask = true), it.color, null) } +
        lines.mapNotNull { line -> byId[line.source]?.let { from -> if (line.target in byId) BoardWire(BoardItem(line.source), BoardItem(line.target), from.color, line) else null } }
}

/** Where everything lies. The website puts tasks at the right side, one below the other, until somebody moves them. */
fun BoardPage.spots(taskPlaces: Map<Int, Spot>): Map<BoardItem, Spot> =
    ideas.associate { BoardItem(it.id) to it.spot } + taskCards.mapIndexed { place, (task, _) -> BoardItem(task.id, isTask = true) to (taskPlaces[task.id] ?: Spot(740, 65 + place * 170)) }

/** What moves on a board while a finger is on it. Nothing here waits for the server. */
@Stable
class BoardScene(startsWith: BoardView? = null) {
    /** Null until the board was measured and fits on the screen. */
    var view by mutableStateOf(startsWith)
    /** Where cards are that were moved and are not saved yet. */
    val held = mutableStateMapOf<BoardItem, Spot>()
    /** Width and height of each card, in the board's points. */
    val sizes = mutableStateMapOf<BoardItem, BoardPoint>()
    /** A line that a finger is pulling: from where, from which side, and the finger. */
    var pulled by mutableStateOf<Triple<BoardItem, Boolean, BoardPoint>?>(null)
    /** A handle was touched, and the next touched card gets the line. */
    var waiting by mutableStateOf<Pair<BoardItem, Boolean>?>(null)
    /** Two cards that were just joined. */
    var joined by mutableStateOf<BoardWire?>(null)

    private var glidesFrom by mutableStateOf<Map<BoardItem, BoardPoint>>(emptyMap())
    private val glide = Animatable(1f)

    fun place(spots: Map<BoardItem, Spot>, item: BoardItem): BoardPoint {
        val spot = held[item] ?: spots[item] ?: Spot(0, 0)
        val to = BoardPoint(spot.x.toFloat(), spot.y.toFloat())
        val from = glidesFrom[item] ?: return to
        val part = glide.value
        return BoardPoint(from.x + (to.x - from.x) * part, from.y + (to.y - from.y) * part)
    }

    fun box(spots: Map<BoardItem, Spot>, item: BoardItem): BoardBox {
        val place = place(spots, item)
        val size = sizes[item] ?: BoardPoint(BoardShape.WIDTH, 140f)
        return BoardBox(place.x, place.y, size.x, size.y)
    }

    /** Everything that [change] puts elsewhere slides there. */
    suspend fun slide(spots: Map<BoardItem, Spot>, change: () -> Unit) {
        val from = spots.keys.associateWith { place(spots, it) }
        glide.snapTo(0f)
        glidesFrom = from
        change()
        glide.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
        glidesFrom = emptyMap()
    }
}

/**
 * One open board. A change shows at once and is saved one after the other; reading waits for the changes before it, so an
 * old answer never puts a card back.
 */
@Stable
class BoardModel(private val person: SignedIn, val space: Int) {
    private val turn = Mutex()
    /** The first answer is always the whole board: the copy on the phone may be old. */
    private var wantsWhole = true
    var isOpen = false
    val scene = BoardScene()
    val page: Remote<BoardPage> = Remote(person, Remote.Saved(person.graph.pages, "space-$space", BoardPage.serializer())) { load() }
    var history by mutableStateOf(BoardHistory())
        private set
    var isSaving by mutableStateOf(false)
        private set

    private val pages = person.graph.pages
    private val places = MapSerializer(Int.serializer(), Spot.serializer())
    var taskPlaces: Map<Int, Spot> by mutableStateOf(pages.read("space-tasks-$space", places).orEmpty())
        private set

    private suspend fun load(): BoardPage = turn.withLock {
        val known = page.value
        if (known != null && !wantsWhole) {
            val fresh = person.workspace.boardCards(space)
            if (!known.misses(fresh)) return@withLock known.with(fresh)
        }
        person.workspace.board(space).also { wantsWhole = false }
    }

    private fun show(cards: BoardCards) {
        if (page.value?.misses(cards) == true) { wantsWhole = true; page.refresh() }
        page.change { it.with(cards) }
    }

    /** Runs a change that tells the person itself when it fails, also after the board was left. */
    private fun work(step: BoardStep? = null, after: () -> Unit = {}, what: suspend () -> Unit) = person.scope.launch {
        val worked = person.attempt { turn.withLock { isSaving = true; try { what() } finally { isSaving = false } } }
        if (worked && step != null) history = history.plus(step)
        after()
        if (!worked) page.refresh()
    }

    private fun card(id: Int) = page.value?.cards?.firstOrNull { it.id == id }
    private fun change(id: Int, how: (BoardCard) -> BoardCard) = page.change { it.copy(cards = it.cards.map { card -> if (card.id == id) how(card) else card }) }

    private fun placeTasks(moved: Map<Int, Spot>) {
        taskPlaces = taskPlaces + moved
        person.scope.launch { pages.write("space-tasks-$space", places, taskPlaces) }
    }

    fun move(item: BoardItem, from: Spot, to: Spot) {
        if (from == to) { scene.held.remove(item); return }
        if (item.isTask) {
            placeTasks(mapOf(item.id to to))
            scene.held.remove(item)
            history = history.plus(BoardStep.MoveTask(item.id, from, to))
            return
        }
        val card = card(item.id) ?: return
        scene.held[item] = to
        // A card that is already on its way somewhere else keeps that newer place.
        work(BoardStep.Move(card.id, from, to), { if (scene.held[item] == to) scene.held.remove(item) }) {
            person.workspace.move(space, card, to)
            change(card.id) { it.copy(x = to.x, y = to.y) }
        }
    }

    fun arrange(spots: Map<BoardItem, Spot>, width: Float, height: Float, onDone: () -> Unit) {
        val page = page.value ?: return
        val linked = page.wires().flatMapTo(mutableSetOf()) { listOf(it.from, it.to) }
        val new = BoardShape.arranged(spots.keys.map { it to scene.box(spots, it) }, linked, width, height).filter { (item, spot) -> spots[item] != spot }
        if (new.isEmpty()) { onDone(); return }
        val steps = new.map { (item, to) -> if (item.isTask) BoardStep.MoveTask(item.id, spots.getValue(item), to) else BoardStep.Move(item.id, spots.getValue(item), to) }
        person.scope.launch {
            scene.slide(spots) { scene.held.putAll(new) }
            onDone()
        }
        placeTasks(new.filterKeys { it.isTask }.mapKeys { it.key.id })
        work(BoardStep.Several(steps), { new.keys.forEach(scene.held::remove) }) {
            for ((item, to) in new) if (!item.isTask) {
                person.workspace.move(space, card(item.id) ?: continue, to)
                change(item.id) { it.copy(x = to.x, y = to.y) }
            }
        }
    }

    fun undo() = replay(history.done.lastOrNull()?.back, history::stepBack) { history.copy(done = history.done.dropLast(1)) }
    fun redo() = replay(history.undone.lastOrNull(), history::stepOn) { history.copy(undone = history.undone.dropLast(1)) }

    private fun replay(step: BoardStep?, then: () -> BoardHistory, without: () -> BoardHistory) {
        if (step == null || isSaving) return
        isSaving = true
        person.scope.launch {
            person.attempt {
                try {
                    val steps = if (step is BoardStep.Several) step.steps else listOf(step)
                    val tasks = steps.filterIsInstance<BoardStep.MoveTask>()
                    val fresh = if (tasks.size == steps.size) null else turn.withLock { person.workspace.replay(space, step) }
                    val before = page.value?.spots(taskPlaces).orEmpty()
                    history = then()
                    scene.slide(before) {
                        if (fresh != null) show(fresh)
                        if (tasks.isNotEmpty()) placeTasks(tasks.associate { it.task to it.to })
                    }
                } catch (problem: WorkspaceError.Invalid) {
                    // It can never be taken back any more, and must not stand before the others.
                    history = without()
                    page.refresh()
                    throw problem
                }
            }
            isSaving = false
        }
    }

    fun connect(from: BoardItem, isRight: Boolean, to: BoardItem) {
        val page = page.value ?: return
        if (from == to || from.isTask && to.isTask) return
        if (from.isTask || to.isTask) {
            val card = card(if (from.isTask) to.id else from.id) ?: return
            joinTask(card, if (from.isTask) from.id else to.id)
            return
        }
        val source = if (isRight) from.id else to.id
        val target = if (isRight) to.id else from.id
        if (page.lines.any { it.source == source && it.target == target }) return
        work(BoardStep.Line(source, target, true)) {
            val line = person.workspace.connect(space, source, target)
            this.page.change { it.copy(lines = it.lines.filter { one -> one.id != line.id } + line) }
            scene.joined = BoardWire(from, to, card(source)?.color, line)
        }
    }

    fun joinTask(card: BoardCard, task: Int?) {
        if (card.taskId == task) return
        val step = BoardStep.TaskLine(card.id, card.taskId, task)
        work(step) {
            show(person.workspace.replay(space, step))
            if (task != null) scene.joined = BoardWire(BoardItem(card.id), BoardItem(task, isTask = true), card.color, null)
        }
    }

    fun cut(wire: BoardWire) {
        val line = wire.line
        if (line == null) { card(wire.from.id)?.let { joinTask(it, null) }; return }
        work(BoardStep.Line(line.source, line.target, false)) {
            person.workspace.cut(space, line)
            page.change { it.copy(lines = it.lines - line) }
        }
    }

    fun rename(card: BoardCard, title: String) = work { person.workspace.name(space, card, title); change(card.id) { it.copy(title = title.trim().ifEmpty { null }) } }
    fun paint(card: BoardCard, color: String) = work { person.workspace.paint(space, card, color); change(card.id) { it.copy(color = color) } }
    fun duplicate(card: BoardCard) = work { person.workspace.duplicate(space, card); show(person.workspace.boardCards(space)) }
    fun keep(card: BoardCard, title: String) = work {
        person.workspace.keep(space, card, title)
        person.tell("Saved to the library.")
        wantsWhole = true
        page.refresh()
    }
    fun insert(piece: BoardPage.Saved, spot: Spot) = work { person.workspace.insert(space, piece, spot); show(person.workspace.boardCards(space)) }

    fun delete(card: BoardCard) = work {
        person.workspace.delete(space, card)
        page.change { it.copy(cards = it.cards - card, lines = it.lines.filter { line -> line.source != card.id && line.target != card.id }) }
        // Steps on a card that is gone can no longer be taken back.
        history = history.without(card.id)
    }

    // For the forms, which show a problem themselves.

    suspend fun addText(words: String, spot: Spot) = turn.withLock { show(person.workspace.addCard(space, "text", spot, words)) }

    suspend fun write(card: BoardCard, words: String) {
        val step = BoardStep.Write(card.id, card.words, words)
        turn.withLock {
            try {
                show(person.workspace.replay(space, step))
            } catch (_: WorkspaceError.Invalid) {
                throw WorkspaceError.Invalid("Someone changed this card while you were writing. Copy your words, close this page and open the card again.", emptyMap())
            }
        }
        history = history.plus(step)
    }

    suspend fun addReference(spot: Spot): Int = turn.withLock {
        val known = page.value?.cards.orEmpty().mapTo(mutableSetOf()) { it.id }
        val fresh = person.workspace.addCard(space, "reference", spot)
        show(fresh)
        fresh.cards.filter { it.id !in known && it.kind == CardKind.Reference && it.spot == spot }.maxOfOrNull { it.id } ?: throw WorkspaceError.Unreadable()
    }

    suspend fun attach(card: Int, file: Upload) = turn.withLock { person.workspace.attach(space, card, file) }
    suspend fun attach(card: Int, link: String) = turn.withLock { person.workspace.attach(space, card, link) }

    suspend fun save(task: BoardTask, card: BoardCard?, spot: Spot) {
        val known = page.value?.cards.orEmpty().mapTo(mutableSetOf()) { it.id }
        turn.withLock { if (card == null) person.workspace.addTask(space, task) else person.workspace.saveTask(space, card, task) }
        wantsWhole = true
        page.refreshNow()
        if (card == null) page.value?.cards.orEmpty().filter { it.id !in known && it.kind == CardKind.Task }.mapNotNull { it.taskId }.let { new -> if (new.isNotEmpty()) placeTasks(new.associateWith { spot }) }
    }
}
