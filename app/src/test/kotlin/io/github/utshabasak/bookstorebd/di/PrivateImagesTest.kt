package io.github.utshabasak.bookstorebd.di

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import com.google.common.truth.Truth.assertThat
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PrivateImagesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @After fun reset() = SingletonImageLoader.reset()

    @Test
    fun `chat photos are never written to the phone's storage`() {
        val loader = AppModule.providesPrivateImageLoader(context) { OkHttpClient() }

        assertThat(loader.diskCache).isNull()
        assertThat(loader.memoryCache).isNotNull()
    }

    @Test
    fun `signing out empties the picture cache an older version kept chat photos in`() {
        val shared =
            ImageLoader
                .Builder(context)
                .diskCache {
                    coil3.disk.DiskCache
                        .Builder()
                        .directory(File(context.cacheDir, "image_cache").toOkioPath())
                        .build()
                }.build()
        SingletonImageLoader.setUnsafe(shared)
        val disk = shared.diskCache!!
        disk.openEditor("chat-photo")!!.apply {
            disk.fileSystem.write(data) { writeUtf8("photo") }
            commit()
        }
        val privateImages = AppModule.providesPrivateImageLoader(context) { OkHttpClient() }

        AppModule.providesPictureCleanUp(context) { privateImages }.clean()

        assertThat(disk.openSnapshot("chat-photo")).isNull()
    }
}
