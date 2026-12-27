package io.github.utshabasak.bookstorebd.core.data

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.utshabasak.bookstorebd.core.data.image.ImagePreparer
import io.github.utshabasak.bookstorebd.core.data.image.ImagePurpose
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

// Real pictures, drawn and read as a phone does.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class ImagePreparerTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val preparer = ImagePreparer(context, UnconfinedTestDispatcher())

    private fun jpeg(
        bitmap: Bitmap,
        quality: Int,
    ): ByteArray = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    private fun clearPng(): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.TRANSPARENT) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    /** The JPEG with a metadata segment (APP1, where EXIF lives) put in after its first marker. */
    private fun ByteArray.withMetadata(text: String): ByteArray {
        val payload = "Exif\u0000\u0000$text".toByteArray(Charsets.ISO_8859_1)
        val length = payload.size + 2
        val segment = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + payload
        return copyOfRange(0, 2) + segment + copyOfRange(2, size)
    }

    private fun saved(bytes: ByteArray): Uri = Uri.fromFile(File(context.cacheDir, "picked").apply { writeBytes(bytes) })

    @Test
    fun `a small photo is sent without the place it was taken`() =
        runTest {
            // Squeezed hard already, as messaging apps do: drawn again it is larger, which is when the file itself was sent.
            val squeezed = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            for (x in 0 until 64) for (y in 0 until 64) squeezed.setPixel(x, y, Color.rgb(x * 37 % 256, y * 91 % 256, x * y % 256))
            val original = jpeg(squeezed, quality = 1).withMetadata("GPS 23.7461,90.3742")

            val sent = preparer.prepare(saved(original), ImagePurpose.Photo)!!

            assertThat(sent.bytes.toString(Charsets.ISO_8859_1)).doesNotContain("GPS 23.7461")
            assertThat(BitmapFactory.decodeByteArray(sent.bytes, 0, sent.bytes.size).width).isEqualTo(64)
            assertThat(sent.mimeType).isEqualTo("image/jpeg")
        }

    /** EXIF holding one thing: the picture is to be turned a quarter to the right to stand upright. */
    private val sideways =
        byteArrayOf(0x4D, 0x4D, 0, 0x2A, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0)

    @Test
    @Config(sdk = [27])
    fun `a sideways photo is sent upright from Android 8 too`() =
        runTest {
            val wide = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
            val original = jpeg(wide, quality = 90).withMetadata(sideways.toString(Charsets.ISO_8859_1))

            val sent = preparer.prepare(saved(original), ImagePurpose.Photo)!!

            val shown = BitmapFactory.decodeByteArray(sent.bytes, 0, sent.bytes.size)
            assertThat(shown.width to shown.height).isEqualTo(40 to 80)
        }

    @Test
    fun `a file that is not a picture is not sent at all`() =
        runTest {
            assertThat(preparer.prepare(saved("GPS 23.7461,90.3742".toByteArray()), ImagePurpose.Photo)).isNull()
        }

    @Test
    fun `what is transparent becomes white`() =
        runTest {
            val sent = preparer.prepare(saved(clearPng()), ImagePurpose.Avatar)!!

            assertThat(BitmapFactory.decodeByteArray(sent.bytes, 0, sent.bytes.size).getPixel(32, 32)).isEqualTo(Color.WHITE)
        }
}
