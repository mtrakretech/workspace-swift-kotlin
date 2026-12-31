package com.violakrd.workspace.data

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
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

    /** Only the status, for something the server still makes. Null without a connection. */
    suspend fun status(address: HttpUrl): Int? = withContext(Dispatchers.IO) {
        try { patient.newCall(Request.Builder().url(address).build()).execute().use { it.code } } catch (_: IOException) { null }
    }

    private suspend fun fetch(address: HttpUrl, into: () -> OutputStream) = withContext(Dispatchers.IO) {
        patient.newCall(Request.Builder().url(address).build()).execute().use { answer ->
            if (!answer.isSuccessful) throw IOException("${answer.code}")
            into().use { answer.body.byteStream().copyTo(it) }
        }
    }

    /** Into the phone's own `Downloads/Viola`, where it stays. The name it got there, or null when it did not work. */
    suspend fun keep(address: HttpUrl, name: String): String? = keep(name) { fetch(address, it) }

    /** The same for something the app made itself, such as a story as a picture. */
    suspend fun keep(name: String, bytes: ByteArray): String? = keep(name) { into -> withContext(Dispatchers.IO) { into().use { it.write(bytes) } } }

    suspend fun keep(name: String, file: File): String? = keep(name) { into -> withContext(Dispatchers.IO) { into().use { out -> file.inputStream().use { it.copyTo(out) } } } }

    private suspend fun keep(name: String, write: suspend (() -> OutputStream) -> Unit): String? = if (Build.VERSION.SDK_INT >= 29) keepInStore(clean(name), write) else keepAsFile(clean(name), write)

    @RequiresApi(29)
    private suspend fun keepInStore(name: String, write: suspend (() -> OutputStream) -> Unit): String? {
        val store = context.contentResolver
        val place = store.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, typeOf(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, PLACE)
            // Nobody sees half a file.
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: return null
        return try {
            write { store.openOutputStream(place) ?: throw IOException("closed") }
            store.update(place, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            // The phone adds a number when the name is taken.
            store.query(place, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
        } catch (_: IOException) {
            store.delete(place, null, null)
            null
        } catch (stopped: CancellationException) {
            store.delete(place, null, null)
            throw stopped
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun keepAsFile(name: String, write: suspend (() -> OutputStream) -> Unit): String? {
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).resolve("Viola")
        val end = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        val file = generateSequence(0) { it + 1 }.map { folder.resolve(if (it == 0) name else "${name.removeSuffix(end)} ($it)$end") }.first { !it.exists() }
        return try {
            write { folder.mkdirs(); file.outputStream() }
            MediaScannerConnection.scanFile(context, arrayOf(file.path), null, null)
            file.name
        } catch (_: IOException) {
            file.delete()
            null
        }
    }

    private fun typeOf(name: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    /** The name comes from the server, so nothing in it may lead to another folder. */
    private fun clean(name: String) = name.replace(Regex("[/\\\\\\p{Cntrl}]"), "_").trim('.', ' ').ifEmpty { "file" }.takeLast(120)

    /** A copy inside the app's own cache, for a viewer. Null when it could not be loaded. */
    suspend fun copy(address: HttpUrl, name: String): File? {
        val file = File(folder, "${System.nanoTime()}/${clean(name)}")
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
        return open(copy(address, name) ?: return "This file could not be opened.")
    }

    /** The same for a file that is on this phone already. */
    fun open(file: File): String? {
        val show = Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", file), typeOf(file.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(show)
            null
        } catch (_: ActivityNotFoundException) {
            "No app on this phone opens this kind of file."
        }
    }

    /** Hands a copy to another app that the person chooses. Null when it worked. */
    suspend fun share(address: HttpUrl, name: String): String? {
        send(copy(address, name) ?: return "This file could not be opened.")
        return null
    }

    /** The same for something the app wrote itself, such as a table. */
    suspend fun share(name: String, text: String) {
        val file = File(folder, "${System.nanoTime()}/${clean(name)}")
        withContext(Dispatchers.IO) { file.parentFile!!.mkdirs(); file.writeText(text) }
        send(file)
    }

    private fun send(file: File) {
        val send = Intent(Intent.ACTION_SEND).setType(typeOf(file.name)).putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context, "${context.packageName}.files", file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun clear() {
        folder.deleteRecursively()
    }

    companion object {
        const val PLACE = "Download/Viola"
    }
}
