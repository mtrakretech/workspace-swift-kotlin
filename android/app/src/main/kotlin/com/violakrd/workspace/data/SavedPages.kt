package com.violakrd.workspace.data

import android.content.Context
import androidx.core.content.edit
import com.violakrd.workspace.core.City
import com.violakrd.workspace.core.WorkspaceJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer

/** The last answer of each main screen, so the app opens at once and still shows something without internet. */
class SavedPages(context: Context) {
    private val folder = context.noBackupFilesDir.resolve("pages")

    fun <T> read(name: String, type: KSerializer<T>): T? = runCatching {
        WorkspaceJson.decodeFromString(type, folder.resolve(name).readText())
    }.getOrNull()

    suspend fun <T> write(name: String, type: KSerializer<T>, value: T): Unit = withContext(Dispatchers.IO) {
        runCatching {
            folder.mkdirs()
            val fresh = folder.resolve("$name.new")
            fresh.writeText(WorkspaceJson.encodeToString(type, value))
            fresh.renameTo(folder.resolve(name))
        }
    }

    /** At sign out. A phone can be shared, so nothing of the last person stays. */
    fun clear() {
        folder.deleteRecursively()
    }
}

/** Choices that belong to the phone and not to an account. */
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var city: City
        get() = City.entries.firstOrNull { it.name == store.getString("city", null) } ?: City.Erbil
        set(value) = store.edit { putString("city", value.name) }

    var hasSnow: Boolean
        get() = store.getBoolean("snow", true)
        set(value) = store.edit { putBoolean("snow", value) }

    var hasUsedAccount: Boolean
        get() = store.getBoolean("has-used-account", false)
        set(value) = store.edit { putBoolean("has-used-account", value) }
}
