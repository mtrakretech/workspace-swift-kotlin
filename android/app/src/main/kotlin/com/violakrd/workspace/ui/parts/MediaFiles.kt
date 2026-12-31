package com.violakrd.workspace.ui.parts

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.io.File
import okhttp3.OkHttpClient

/** Where films and sounds are read from: our own site, and files that are still on this phone only. */
@OptIn(UnstableApi::class)
internal object MediaFiles {
    private const val MOST = 80L * 1024 * 1024
    private var kept: SimpleCache? = null

    fun of(context: Context, client: OkHttpClient): DataSource.Factory = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))

    /** What was heard once is on the phone, so it begins at once the next time and can be moved through without waiting. */
    @Synchronized fun kept(context: Context, client: OkHttpClient): DataSource.Factory {
        val cache = kept ?: SimpleCache(File(context.cacheDir, "chat-sound"), LeastRecentlyUsedCacheEvictor(MOST), StandaloneDatabaseProvider(context.applicationContext)).also { kept = it }
        // Files of this phone need no second copy.
        val net = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(OkHttpDataSource.Factory(client)).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DefaultDataSource.Factory(context, net)
    }

    /** Somebody signed out: nothing of the talks stays. */
    @Synchronized fun forget() { kept?.let { cache -> runCatching { cache.keys.toList().forEach(cache::removeResource) } } }
}
