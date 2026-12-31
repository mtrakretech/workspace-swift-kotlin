package com.violakrd.workspace.data

import android.content.Context
import android.webkit.WebSettings
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.violakrd.workspace.BuildConfig
import com.violakrd.workspace.core.Destination
import com.violakrd.workspace.core.SessionCookies
import com.violakrd.workspace.core.Workspace
import com.violakrd.workspace.alerts.AlertShade
import com.violakrd.workspace.alerts.FirebaseTokens
import com.violakrd.workspace.alerts.PhoneAlerts
import com.violakrd.workspace.alerts.ReminderShade
import com.violakrd.workspace.core.WorkspaceHttp
import com.violakrd.workspace.session.SessionHolder
import com.violakrd.workspace.ui.share.Shared
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.Cache
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/** The parts of the app and how they hang together. Written by hand: there are few of them, and this shows them all. */
class AppGraph(val context: Context, val site: HttpUrl = BuildConfig.SITE.toHttpUrl()) {
    val cookies = SessionCookies(site, SecureVault(context))

    // The host's browser check gives its pass to one browser name, so the app and its web views share theirs.
    val userAgent = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault("Mozilla/5.0 (Linux; Android)") +
        " ViolaNative/${BuildConfig.VERSION_NAME}.${BuildConfig.VERSION_CODE}"
    private val http = WorkspaceHttp(site, cookies, userAgent, HiddenBrowserCheck(context, cookies, userAgent))
    val workspace = Workspace(http)
    val pages = SavedPages(context)
    val settings = Settings(context)
    val links = Links()
    val shade = AlertShade(context)
    val alerts = PhoneAlerts(context, workspace, shade, ReminderShade(context), FirebaseTokens.of(context), ::newStories)
    val fonts = BrandFonts(context, http)
    val downloads = Downloads(context, http.client)
    /** The files of the chats on this phone, and those on their way to the server. */
    val shelf = ChatShelf(context, downloads.streams, http::resolve, settings)
    val outbox = ChatOutbox(context, workspace.chats, shelf, pages)
    val stories = StoryFiles(context, http, downloads.streams)
    val ownStickers = OwnStickers(context)
    /** Map pictures. Their owner asks for a name and for copies that are kept, and gets nothing of the session. */
    val tiles: OkHttpClient by lazy {
        OkHttpClient.Builder().cache(Cache(context.cacheDir.resolve("maps"), 40L * 1024 * 1024))
            .addInterceptor { it.proceed(it.request().newBuilder().header("User-Agent", "ViolaWorkspace/${BuildConfig.VERSION_NAME} (Android)").build()) }.build()
    }
    val update = AppUpdate(context, downloads.streams, site)
    /** What another app gave to Viola. It waits for the person to be signed in and to say where it goes. */
    val shared = MutableStateFlow<Shared?>(null)

    val pictures: ImageLoader = ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { http.client }))
            add(VideoFrames(cookies, userAgent))
            add(VideoFrames.Name)
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
        .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("pictures")).maxSizeBytes(120L * 1024 * 1024).build() }
        .crossfade(180)
        .build()

    val ahead = Ahead(context, this)
    val session = SessionHolder(this)

    private fun newStories(ticket: String) = stories.arrived(ticket)
}

/** A place an alert or a link asked for. It waits here until the person is signed in and the screens are there. */
class Links {
    val waiting = MutableStateFlow<Destination?>(null)

    fun open(link: String?) {
        if (!link.isNullOrBlank()) waiting.value = Destination.parse(link)
    }

    fun take(): Destination? = waiting.value.also { waiting.value = null }
}
