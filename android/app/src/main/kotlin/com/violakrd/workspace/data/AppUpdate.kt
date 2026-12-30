package com.violakrd.workspace.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.violakrd.workspace.BuildConfig
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Loads a new version of this app from our own site and hands it to Android's installer. */
class AppUpdate(private val context: Context, private val client: OkHttpClient, private val site: HttpUrl) {
    sealed interface Step {
        data object Ready : Step
        data class Loading(val percent: Int) : Step
        /** Android has to be told once that this app may install one. */
        data object Allow : Step
        /** Android's installer was opened. */
        data object Installing : Step
        data object Failed : Step
    }

    var step: Step by mutableStateOf(Step.Ready)
        private set
    /** The file on the phone, and the address it came from: a still newer version is loaded anew. */
    private var loaded: Pair<HttpUrl, File>? = null

    private val mayInstall: Boolean get() = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    /** Back from the phone's settings with the permission: it goes on by itself. */
    fun isAllowedNow(): Boolean = step == Step.Allow && mayInstall

    suspend fun start(file: String) {
        if (step is Step.Loading) return
        val address = site.resolve(file)?.takeIf { it.host == site.host && (it.isHttps || !site.isHttps) }
        if (address == null) { step = Step.Failed; return }
        if (!mayInstall) {
            step = Step.Allow
            if (Build.VERSION.SDK_INT >= 26) open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null)))
            return
        }
        step = Step.Loading(0)
        val app = loaded?.takeIf { it.first == address && it.second.exists() }?.second ?: load(address)
        loaded = app?.let { address to it }
        step = if (app != null && install(app)) Step.Installing else Step.Failed
    }

    private suspend fun load(address: HttpUrl): File? = withContext(Dispatchers.IO) {
        val file = context.cacheDir.resolve("updates").apply { mkdirs() }.resolve("viola.apk")
        try {
            client.newCall(Request.Builder().url(address).build()).execute().use { answer ->
                if (!answer.isSuccessful) return@withContext null
                val size = answer.body.contentLength()
                file.outputStream().use { out ->
                    val source = answer.body.byteStream()
                    val part = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val count = source.read(part)
                        if (count < 0) break
                        out.write(part, 0, count)
                        done += count
                        if (size > 0) (done * 100 / size).toInt().let { if (Step.Loading(it) != step) step = Step.Loading(it) }
                    }
                }
            }
            file.takeIf(::isNewer)
        } catch (_: IOException) {
            null
        }
    }

    /** It must be this app and newer than this one. Android itself refuses one that is not signed with our key. */
    private fun isNewer(file: File): Boolean {
        val found = context.packageManager.getPackageArchiveInfo(file.path, 0) ?: return false
        return found.packageName == context.packageName && PackageInfoCompat.getLongVersionCode(found) > BuildConfig.VERSION_CODE
    }

    private fun install(app: File): Boolean = open(
        Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", app), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )

    private fun open(intent: Intent): Boolean = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}
