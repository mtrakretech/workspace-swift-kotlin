package com.violakrd.workspace.ui.stories

import android.net.Uri
import androidx.compose.runtime.*
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** Stories as a whole: what is open above the app, what is on its way to the server, and the lists the editor needs. */
@Stable
class StoriesModel(private val person: SignedIn) {
    var opening: StoryOpening? by mutableStateOf(null)
        private set
    /** The camera and the editor. */
    internal var making: StoryMaking? by mutableStateOf(null)
        private set
    /** From 0 to 1 while stories are sent. */
    var progress: Float? by mutableStateOf(null)
        private set
    private val queue = ArrayDeque<StoryMaking>()
    private var last: Uri? by mutableStateOf(null)

    val feed: StoryFeed? get() = person.home.page.value?.stories
    internal val folder = File(person.graph.context.cacheDir, "making")

    fun watch(feed: StoryFeed, who: Int, story: Int? = null, isArchive: Boolean = false) { opening = StoryOpening(feed, who, story, isArchive) }
    fun watched() { opening = null }
    /** Deleted in the player; the archive leaves them out. */
    internal val deleted = mutableStateSetOf<Int>()

    /** [files] come from another app or are empty for the camera. */
    fun add(files: List<Uri> = emptyList()) {
        if (making == null) making = StoryMaking().apply { given = files.take(10) }
    }

    /** From an alert: the feed that Home has may be older than the story, so it is asked for first. */
    suspend fun open(story: Int) {
        try {
            val fresh = person.workspace.stories()
            if (fresh != null) person.home.page.change { it.copy(stories = fresh) }
            val holder = fresh?.people?.firstOrNull { one -> one.stories.any { it.id == story } }
            if (holder == null) person.tell("This story is over.") else watch(fresh, holder.id, story)
        } catch (_: WorkspaceError.SignedOut) { person.expired() } catch (problem: IOException) { person.tell(problem.message.orEmpty(), isProblem = true) }
    }

    /** Left without posting: what waited behind it goes too. */
    internal fun drop() {
        making?.forget()
        making = null
        if (progress == null) { queue.forEach { it.forget() }; queue.clear() }
    }

    /** Sends one after another while the app goes on. The one that fails opens again; those behind it follow when it is posted. */
    internal fun post(stories: List<StoryMaking>) {
        making = null
        queue.addAll(0.takeIf { progress == null } ?: queue.size, stories)
        if (progress != null) return
        progress = 0f
        person.scope.launch {
            var done = 0
            var failed: StoryMaking? = null
            try {
                while (queue.isNotEmpty()) {
                    val one = queue.first()
                    send(one) { progress = (done + it) / (done + queue.size) }
                    queue.removeFirst()
                    one.forget()
                    done++
                }
                person.tell(if (done == 1) "Your story is posted." else "Your $done stories are posted.")
            } catch (_: WorkspaceError.SignedOut) {
                person.expired()
            } catch (problem: IOException) {
                failed = queue.removeFirst().also { it.error = problem.message.orEmpty() }
            } finally {
                progress = null
                person.home.page.refresh()
            }
            if (failed != null) {
                // Somebody who already makes the next one is not interrupted.
                if (making == null) making = failed else { queue.addFirst(failed); person.tell("A story could not be posted: ${failed.error}", isProblem = true) }
            }
        }
    }

    private suspend fun send(one: StoryMaking, report: (Float) -> Unit) {
        val story = one.ready ?: return
        val file = one.toSend
        val upload = file?.let { person.workspace.uploadForStory(it, story.kind.name.lowercase()) { sent -> report((sent / it.length().coerceAtLeast(1).toFloat()).coerceAtMost(.95f)) } }
        person.workspace.postStory(story, upload)
    }

    /** The newest photo that was chosen, for the camera's gallery button. */
    val lastChosen: Uri? get() = last
    internal fun chose(files: List<Uri>, isFilm: (Uri) -> Boolean) { files.firstOrNull { !isFilm(it) }?.let { last = it } }

    private var members: List<StoryMember>? = null
    /** The team, for names on a story. */
    suspend fun people(): List<StoryMember>? = members ?: quietly { person.workspace.storyPeople() }?.also { members = it }

    // Songs

    private class Kept(val list: StorySongs, val at: Long)
    private val lists = mutableStateMapOf<String, Kept>()
    private val waves = mutableStateMapOf<Int, List<Int>>()
    internal var shelf = "Chill"
    val saved: List<StorySong>? get() = lists[SAVED]?.list?.tracks
    /** Null is the saved ones. */
    internal fun known(words: String?): StorySongs? = lists[words ?: SAVED]?.list
    /** An answer from our own library only is asked for again. */
    internal fun isFresh(words: String?): Boolean = words != null && lists[words]?.let { !it.list.limited && System.currentTimeMillis() - it.at < 600_000 } == true
    @Throws(IOException::class)
    internal suspend fun load(words: String?): StorySongs = person.workspace.storySongs(words).let { it.copy(tracks = it.tracks.distinctBy(StorySong::id)) }.also { lists[words ?: SAVED] = Kept(it, System.currentTimeMillis()) }
    suspend fun songs(words: String?): List<StorySong>? = quietly { load(words) }?.tracks

    /** Null when it worked, or what to tell. */
    suspend fun keep(song: Int, saved: Boolean): String? {
        fun mark(value: Boolean) { for ((key, kept) in lists.toMap()) lists[key] = Kept(kept.list.copy(tracks = kept.list.tracks.map { if (it.id == song) it.copy(saved = value) else it }), kept.at) }
        mark(saved)
        return try { person.workspace.keepSong(song, saved); null } catch (problem: IOException) { mark(!saved); problem.message.orEmpty() }
    }

    internal fun wave(song: Int): List<Int>? = waves[song]
    /** Brings the song to our server meanwhile, so posting does not wait for it. */
    @Throws(IOException::class)
    internal suspend fun prepare(song: Int) { if (song !in waves) waves[song] = person.workspace.prepareSong(song) }

    private companion object { const val SAVED = ":saved" }
}
