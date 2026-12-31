package com.violakrd.workspace

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import com.violakrd.workspace.ui.parts.MediaFiles
import java.io.File
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Films and sounds that are still on their way lie on this phone and have a file address. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@androidx.annotation.OptIn(UnstableApi::class)
class MediaFilesTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun read(from: androidx.media3.datasource.DataSource.Factory): ByteArray {
        val file = File(context.cacheDir, "film.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val source = from.createDataSource()
        source.open(DataSpec(Uri.fromFile(file)))
        return ByteArray(3).also { source.read(it, 0, 3); source.close() }
    }
    @Test fun `a film of this phone can be read`() = assertArrayEquals(byteArrayOf(1, 2, 3), read(MediaFiles.of(context, OkHttpClient())))
    @Test fun `a sound of this phone can be read`() = assertArrayEquals(byteArrayOf(1, 2, 3), read(MediaFiles.kept(context, OkHttpClient())))
}
