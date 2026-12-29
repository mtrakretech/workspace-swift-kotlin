package com.violakrd.workspace.ui.stories

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.io.IOException

/** What the player opens with. In the archive every "person" is one day of your own old stories. */
class StoryOpening(val feed: StoryFeed, val person: Int, val story: Int? = null, val isArchive: Boolean = false)

internal data class StorySpot(val person: Int, val story: Int)
internal enum class StoryPage { Seen, Answer, Song, Place }
internal class Cheer(val emoji: String, val from: Offset?, val key: Long = System.nanoTime())

/** The player: who and what is on, what stops it, and what the person does with a story. */
@Stable
internal class StoryWatch(private val opening: StoryOpening, private val person: SignedIn, val onClose: () -> Unit) {
    val isArchive get() = opening.isArchive
    val can get() = opening.feed.can
    val settings get() = opening.feed.settings
    val canAdd get() = can.post && !isArchive

    var people by mutableStateOf(opening.feed.people)
        private set
    var at by mutableStateOf(start())
        private set
    val owner: StoryPerson? get() = people.getOrNull(at.person)
    val story: Story? get() = owner?.stories?.getOrNull(at.story)

    // Everything that stops the clock.
    var isHeld by mutableStateOf(false)
    var isStopped by mutableStateOf(false)
    var isTyping by mutableStateOf(false)
    var isPicking by mutableStateOf(false)
    var isDragging by mutableStateOf(false)
    var isAsking by mutableStateOf(false)
    var isTurning by mutableStateOf(false)
    var saving: Story? by mutableStateOf(null)
    var page: StoryPage? by mutableStateOf(null)
        private set
    val isPaused get() = isHeld || isStopped || isTyping || isPicking || isDragging || isAsking || isTurning || saving != null || page != null

    var isClosing by mutableStateOf(false)
        private set
    var notice by mutableStateOf("")
    /** The question or place whose page is open. It stays while the page moves away. */
    var asked: StoryExtras.Sticker? by mutableStateOf(null)
        private set
    val cheers = mutableStateListOf<Cheer>()
    /** Turns to the neighbour with a movement. The screen sets it. */
    var turn: (StorySpot, Int) -> Unit = { spot, _ -> at = spot }
    var isSharing by mutableStateOf(false)
        private set

    private val reports = mutableListOf<Job>()
    private val counted = mutableSetOf<Int>()
    private var deleted = 0

    private fun start(): StorySpot {
        val people = opening.feed.people
        val holder = if (opening.story == null) -1 else people.indexOfFirst { one -> one.stories.any { it.id == opening.story } }
        val who = (if (holder >= 0) holder else people.indexOfFirst { it.id == opening.person }).coerceAtLeast(0)
        val wanted = people.getOrNull(who)?.stories?.indexOfFirst { it.id == opening.story } ?: -1
        return StorySpot(who, if (wanted >= 0) wanted else people.getOrNull(who)?.firstNew ?: 0)
    }

    fun first(who: Int): StorySpot? = people.getOrNull(who)?.let { StorySpot(who, it.firstNew) }
    fun storyAt(spot: StorySpot?): Story? = spot?.let { people.getOrNull(it.person)?.stories?.getOrNull(it.story) }
    /** The ones that come next, for loading them early. */
    val next: List<Story> get() = people.drop(at.person).take(4).flatMapIndexed { index, one -> one.stories.drop(if (index == 0) at.story + 1 else one.firstNew) }.take(5)
    val neighbours: List<Story> get() = listOfNotNull(storyAt(first(at.person + 1)), storyAt(first(at.person - 1)))

    fun arrive(spot: StorySpot) { calm(); at = spot }
    fun pick(index: Int) { at = at.copy(story = index) }
    private fun calm() { page = null; notice = ""; isHeld = false; isStopped = false }

    /** One story on or back; [whole] skips the rest of this person. */
    fun move(step: Int, whole: Boolean = false) {
        calm()
        val current = owner ?: return close()
        val index = at.story + step
        if (!whole && index in current.stories.indices) { at = at.copy(story = index); return }
        val other = at.person + step
        if (other >= people.size) return close()
        if (other < 0) { at = StorySpot(0, 0); return }
        turn(first(other)!!, step)
    }

    fun close() { isClosing = true }
    fun open(page: StoryPage, sticker: StoryExtras.Sticker? = null) { isHeld = false; notice = ""; if (sticker != null) asked = sticker; this.page = page }
    fun closePage() { page = null }

    // What the server hears

    /** The circle on Home turns quiet at once. */
    fun saw(story: Story) {
        if (isArchive || !counted.add(story.id)) return
        person.home.page.change { page -> page.copy(stories = page.stories?.watched(setOf(story.id))) }
    }

    fun report(story: Story, milliseconds: Long, finished: Boolean, again: Boolean) {
        if (isArchive || story.id == deleted) return
        reports += person.scope.launch { try { person.workspace.watched(story.id, milliseconds, finished, again) } catch (_: IOException) { /* Only a number is lost. */ } }
    }

    /** Home asks again when the last report has arrived, so a watched story does not look new once more. */
    fun left() { person.scope.launch { reports.toList().joinAll(); if (!isArchive) person.home.page.refresh() } }

    fun change(id: Int, how: (Story) -> Story) { people = people.map { one -> one.copy(stories = one.stories.map { if (it.id == id) how(it) else it }) } }

    private fun ask(onProblem: (IOException) -> Unit = {}, work: suspend () -> Unit) = person.scope.launch {
        try { work() } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (problem: IOException) { onProblem(problem); notice = problem.message.orEmpty() }
    }

    /** From the emoji row an emoji always arrives; only the heart's own list takes a reaction back. */
    fun react(emoji: String, from: Offset?, always: Boolean) {
        val target = story ?: return
        val value = if (!always && target.emoji == emoji) null else emoji
        if (value != null) cheers += Cheer(value, from)
        if (value == target.emoji) return
        change(target.id) { it.copy(emoji = value) }
        ask({ change(target.id) { it.copy(emoji = target.emoji) } }) { person.workspace.react(target.id, value) }
    }

    /** Whether the comment went out. */
    suspend fun reply(words: String): Boolean = try {
        story?.let { person.workspace.reply(it.id, words); notice = "Sent"; true } ?: false
    } catch (stopped: CancellationException) { throw stopped } catch (_: WorkspaceError.SignedOut) { person.expired(); false } catch (problem: IOException) { notice = problem.message.orEmpty(); false }

    fun vote(sticker: String, choice: Int) = answer(sticker, choice, null)
    fun write(words: String) { val sticker = asked?.id ?: return; closePage(); answer(sticker, null, words) }

    private fun answer(sticker: String, choice: Int?, words: String?) {
        val target = story ?: return
        change(target.id) { it.answered(sticker, choice) }
        // 409: it was answered before, on another phone.
        ask({ if ((it as? WorkspaceError.Server)?.status != 409) change(target.id) { now -> now.copy(answers = target.answers) } }) {
            person.workspace.answer(target.id, sticker, choice, words)
            if (words != null) notice = "Sent"
        }
    }

    /** Somebody who was mentioned puts a copy into their own story. */
    fun share() {
        val target = story ?: return
        change(target.id) { it.copy(mentionsMe = false) }
        // 422: it is there already.
        ask({ if (it !is WorkspaceError.Invalid) change(target.id) { now -> now.copy(mentionsMe = true) } }) {
            person.workspace.shareStory(target.id); notice = "Added to your story."; person.home.page.refresh()
        }
    }

    /** From the archive back to Home, as a new story. */
    fun shareAgain() {
        val target = story ?: return
        isSharing = true; page = null
        ask { try { person.workspace.repostStory(target.id); notice = "Shared to your story again."; person.home.page.refresh() } finally { isSharing = false } }
    }

    fun delete(onDeleted: () -> Unit = {}) {
        val target = story ?: return
        val position = at
        ask({ page = null }) {
            person.workspace.deleteStory(target.id)
            deleted = target.id
            person.stories.deleted += target.id
            person.home.page.change { it.copy(stories = it.stories?.changed(target.id) { null }) }
            onDeleted()
            page = null
            val left = people.getOrNull(position.person)?.stories.orEmpty().filter { it.id != target.id }
            if (left.isEmpty()) { close(); return@ask }
            people = people.mapIndexed { index, one -> if (index == position.person) one.copy(stories = left) else one }
            at = StorySpot(position.person, position.story.coerceAtMost(left.lastIndex))
        }
    }
}
