package com.violakrd.workspace.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Files that need the person's session. They lie in the cache, are shown by the phone's own apps, and go at sign-out. */
class Downloads(private val context: Context, private val client: OkHttpClient) {
    private val folder = File(context.cacheDir, "opened")

    /** Null when it worked, or what to tell the person. */
    suspend fun open(address: HttpUrl, name: String): String? {
        val file = try {
            withContext(Dispatchers.IO) {
                client.newCall(Request.Builder().url(address).build()).execute().use { answer ->
                    if (!answer.isSuccessful) throw IOException("${answer.code}")
                    // The name comes from the server, so nothing in it may lead to another folder.
                    val safe = name.replace(Regex("[/\\\\\\p{Cntrl}]"), "_").trim('.', ' ').ifEmpty { "file" }.takeLast(120)
                    File(folder, "${System.nanoTime()}/$safe").also { file ->
                        file.parentFile!!.mkdirs()
                        file.outputStream().use { answer.body.byteStream().copyTo(it) }
                    }
                }
            }
        } catch (_: IOException) {
            return "This file could not be opened."
        }
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
        val show = Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", file), type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(show)
            null
        } catch (_: ActivityNotFoundException) {
            "No app on this phone opens this kind of file."
        }
    }

    fun clear() {
        folder.deleteRecursively()
    }
}
