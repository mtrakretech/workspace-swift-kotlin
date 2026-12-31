package com.violakrd.workspace.ui.parts

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient

/** Where films and sounds are read from: our own site, and files that are still on this phone only. */
@OptIn(UnstableApi::class)
internal object MediaFiles {
    fun of(context: Context, client: OkHttpClient): DataSource.Factory = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))
}
