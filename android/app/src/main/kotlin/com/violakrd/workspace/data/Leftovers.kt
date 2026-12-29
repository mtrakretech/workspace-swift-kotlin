package com.violakrd.workspace.data

import android.content.Context
import android.webkit.WebStorage
import androidx.core.content.edit
import androidx.work.WorkManager
import com.violakrd.workspace.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The first start of each version clears what nobody needs any more: the file it was installed from, and what the app
 * before this one (1.0.x, the website in a frame) kept on the phone. Its login is taken over before, by SessionHolder.
 */
class Leftovers(private val context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    suspend fun clear() {
        if (store.getInt(BUILD, 0) == BuildConfig.VERSION_CODE) return
        val isOldApp = withContext(Dispatchers.IO) {
            context.cacheDir.resolve("updates").deleteRecursively()
            val found = OLD_SETTINGS.any { context.dataDir().resolve("shared_prefs/$it.xml").exists() }
            if (found) {
                // Its stories lie in folders and ours are single files. They belong to one person, so they may not stay.
                runCatching { WorkManager.getInstance(context).cancelUniqueWork(StoryFiles.WORK) }
                context.noBackupFilesDir.resolve("stories").listFiles()?.filter { it.isDirectory }?.forEach { it.deleteRecursively() }
                context.filesDir.resolve("logos").deleteRecursively()
            }
            found
        }
        // The website's own notes in the frame. Its cookies stay: the host's browser check uses them.
        if (isOldApp) runCatching { WebStorage.getInstance().deleteAllData() }
        withContext(Dispatchers.IO) { if (isOldApp) OLD_SETTINGS.forEach { context.deleteSharedPreferences(it) } }
        // The last is where a story's map stood, from the time when stories could be made with a place on them.
        store.edit { putInt(BUILD, BuildConfig.VERSION_CODE); remove("story-place"); remove("snow") }
    }

    private fun Context.dataDir() = filesDir.parentFile!!

    private companion object {
        const val BUILD = "cleared-by-build"
        val OLD_SETTINGS = listOf("viola", "reminder_cards")
    }
}
