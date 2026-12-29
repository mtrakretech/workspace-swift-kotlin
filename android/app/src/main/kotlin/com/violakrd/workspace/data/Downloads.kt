package com.violakrd.workspace.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/** Files that need the person's session. They lie in the cache, are shown by the phone's own apps, and go at sign-out. */
class Downloads(private val context: Context, private val client: OkHttpClient) {
    private val folder = File(context.cacheDir, "opened")

    /** For sound and film, which start before the whole file is here. */
    val streams: OkHttpClient get() = patient

    /** A large file on a slow connection takes its time, so only a standstill ends it. */
    private val patient = client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    private suspend fun fetch(address: HttpUrl, into: () -> OutputStream) = withContext(Dispatchers.IO) {
        patient.newCall(Request.Builder().url(address).build()).execute().use { answer ->
            if (!answer.isSuccessful) throw IOException("${answer.code}")
            into().use { answer.body.byteStream().copyTo(it) }
        }
    }

    /** Puts it where the person chose. Null when it worked, or what to tell them. */
    suspend fun save(address: HttpUrl, place: Uri): String? = try {
        fetch(address) { context.contentResolver.openOutputStream(place) ?: throw IOException("closed") }
        null
    } catch (_: IOException) {
        "This file could not be saved."
    }

    /** A copy inside the app's own cache, for a viewer. Null when it could not be loaded. */
    suspend fun copy(address: HttpUrl, name: String): File? {
        // The name comes from the server, so nothing in it may lead to another folder.
        val safe = name.replace(Regex("[/\\\\\\p{Cntrl}]"), "_").trim('.', ' ').ifEmpty { "file" }.takeLast(120)
        val file = File(folder, "${System.nanoTime()}/$safe")
        return try {
            fetch(address) {
                file.parentFile!!.mkdirs()
                file.outputStream()
            }
            file
        } catch (_: IOException) {
            file.delete()
            null
        }
    }

    /** Null when it worked, or what to tell the person. */
    suspend fun open(address: HttpUrl, name: String): String? {
        val file = copy(address, name) ?: return "This file could not be opened."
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
