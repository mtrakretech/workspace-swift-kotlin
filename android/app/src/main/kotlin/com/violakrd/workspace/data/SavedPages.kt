package com.violakrd.workspace.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.violakrd.workspace.core.ChatFilesRule
import com.violakrd.workspace.core.City
import com.violakrd.workspace.core.KeepMedia
import com.violakrd.workspace.core.PlatformVersion
import com.violakrd.workspace.core.WorkspaceJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** The last answer of each main screen, so the app opens at once and still shows something without internet. */
class SavedPages(context: Context) {
    private val folder = context.noBackupFilesDir.resolve("pages")
    /** Goes up at every sign-out, so an answer that was still on its way is not written for the next person. */
    @Volatile var turn = 0
        private set

    fun <T> read(name: String, type: KSerializer<T>): T? = runCatching {
        WorkspaceJson.decodeFromString(type, folder.resolve(name).readText())
    }.getOrNull()

    suspend fun <T> write(name: String, type: KSerializer<T>, value: T, turn: Int = this.turn): Unit = withContext(Dispatchers.IO) {
        runCatching {
            val text = WorkspaceJson.encodeToString(type, value)
            synchronized(this@SavedPages) {
                if (turn != this@SavedPages.turn) return@runCatching
                folder.mkdirs()
                val fresh = folder.resolve("$name.new")
                fresh.writeText(text)
                fresh.renameTo(folder.resolve(name))
                many.firstOrNull { it.matches(name) }?.let { kind -> folder.listFiles { file -> kind.matches(file.name) }.orEmpty().sortedByDescending { it.lastModified() }.drop(MOST).forEach { it.delete() } }
            }
        }
    }

    suspend fun remove(name: String): Unit = withContext(Dispatchers.IO) { folder.resolve(name).delete() }

    /** At sign out. A phone can be shared, so nothing of the last person stays. */
    fun clear(): Unit = synchronized(this) {
        turn++
        folder.deleteRecursively()
    }

    private companion object {
        /** Pages with a month, a client or a board in their name, and conversations. Of each kind the ones used last stay. */
        val many = listOf(Regex("(calendar|production|reports|client|space)-\\d.*"), Regex("chat-talk-.*"))
        const val MOST = 60
    }
}

/** Choices that belong to the phone and not to an account. */
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var city: City
        get() = City.entries.firstOrNull { it.name == store.getString("city", null) } ?: City.Erbil
        set(value) = store.edit { putString("city", value.name) }

    private var grid by mutableStateOf(store.getBoolean("board-grid", true))
    /** The points behind the cards of a Space. */
    var hasGrid: Boolean
        get() = grid
        set(value) {
            grid = value
            store.edit { putBoolean("board-grid", value) }
        }

    private var news by mutableStateOf(store.getInt("seen-news", 0))
    /** The newest version whose news were opened. */
    var seenNews: Int
        get() = news
        set(value) {
            news = value
            store.edit { putInt("seen-news", value) }
        }

    /** When the moving introduction was last seen. It comes at most once a day. */
    var introSeenAt: Long
        get() = store.getLong("intro-seen-at", 0)
        set(value) = store.edit { putLong("intro-seen-at", value) }

    /** The version whose update was already told in the phone's alerts, so it is told once. */
    var toldUpdate: Int
        get() = store.getInt("told-update", 0)
        set(value) = store.edit { putInt("told-update", value) }

    /** The camera for stories opens on the side that was used last. */
    var filmsBack: Boolean
        get() = store.getBoolean("films-back", false)
        set(value) = store.edit { putBoolean("films-back", value) }

    /** Names for fonts that somebody fills in often. */
    var fontPresets: Map<String, Map<Int, String>>
        get() = store.getString("font-presets", null)?.let { runCatching { WorkspaceJson.decodeFromString(presetsType, it) }.getOrNull() }.orEmpty()
        set(value) = store.edit { putString("font-presets", WorkspaceJson.encodeToString(presetsType, value)) }

    /** What the server said last about old apps, so that one does not open without a connection either. */
    var version: PlatformVersion
        get() = PlatformVersion(store.getInt("oldest-build", 0), store.getString("newest-file", null))
        set(value) = store.edit { putInt("oldest-build", value.oldest); putString("newest-file", value.file) }

    /** How long the files of the chats stay, and how many GB of them the server allowed last. */
    var keepMedia: KeepMedia
        get() = KeepMedia.entries.firstOrNull { it.name == store.getString("keep-media", null) } ?: KeepMedia.Always
        set(value) = store.edit { putString("keep-media", value.name) }
    var chatLimit: Int
        get() = store.getInt("chat-limit", ChatFilesRule().phone)
        set(value) = store.edit { putInt("chat-limit", value) }

    var hasUsedAccount: Boolean
        get() = store.getBoolean("has-used-account", false)
        set(value) = store.edit { putBoolean("has-used-account", value) }
}

private val presetsType = MapSerializer(String.serializer(), MapSerializer(Int.serializer(), String.serializer()))
