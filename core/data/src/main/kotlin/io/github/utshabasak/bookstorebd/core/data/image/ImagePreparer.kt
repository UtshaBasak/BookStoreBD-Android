package io.github.utshabasak.bookstorebd.core.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.utshabasak.bookstorebd.core.common.BookStoreDispatchers
import io.github.utshabasak.bookstorebd.core.common.Dispatcher
import io.github.utshabasak.bookstorebd.core.model.ImageUpload
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.roundToInt

/** How large a picture is ever shown, so nothing bigger is sent. */
enum class ImagePurpose(
    val maxSide: Int,
) {
    Avatar(AVATAR_SIDE),
    Banner(PHOTO_SIDE),
    Photo(PHOTO_SIDE),
}

private const val AVATAR_SIDE = 512
private const val PHOTO_SIDE = 1600

/**
 * Turns a picture the person chose into bytes ready to upload, scaled to the
 * largest size it will be shown at and saved as a JPEG, as the website does:
 * a phone photograph of several megabytes usually becomes a few hundred
 * kilobytes, which matters on a mobile connection.
 *
 * The original file is never sent, however small it is: it may say where and
 * when it was taken and on which phone, and a listing's photos are public. What
 * is drawn again carries the picture and nothing else.
 */
@Singleton
class ImagePreparer
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @Dispatcher(BookStoreDispatchers.IO) private val io: CoroutineDispatcher,
    ) {
        /** The picture as it will be sent, or null when it cannot be read. */
        suspend fun prepare(
            uri: Uri,
            purpose: ImagePurpose,
        ): ImageUpload? =
            withContext(io) {
                runCatching { scale(uri, purpose.maxSide) }
                    .getOrNull()
                    ?.let { ImageUpload(it, "image/jpeg", "${purpose.name.lowercase()}.jpg") }
            }

        private fun scale(
            uri: Uri,
            maxSide: Int,
        ): ByteArray {
            val bitmap = decode(uri)
            val factor = min(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
            val resized =
                if (factor < 1f) {
                    Bitmap.createScaledBitmap(bitmap, (bitmap.width * factor).roundToInt(), (bitmap.height * factor).roundToInt(), true)
                } else {
                    bitmap
                }
            return ByteArrayOutputStream().use { out ->
                onWhite(resized).compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            }
        }

        /** A JPEG has no transparency; without a background, what was clear would come out black. */
        private fun onWhite(bitmap: Bitmap): Bitmap {
            if (!bitmap.hasAlpha()) return bitmap
            return createBitmap(bitmap.width, bitmap.height).applyCanvas {
                drawColor(Color.WHITE)
                drawBitmap(bitmap, 0f, 0f, null)
            }
        }

        private fun decode(uri: Uri): Bitmap =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val read = context.contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream)
                upright(read ?: throw IOException("Not a picture"), uri)
            }

        /**
         * Android 8 reads a photo as the camera's sensor saw it and leaves the turn to its metadata, which is
         * not sent, so the turn is made here. Newer versions make it themselves.
         */
        private fun upright(
            bitmap: Bitmap,
            uri: Uri,
        ): Bitmap {
            val degrees =
                context.contentResolver
                    .openInputStream(uri)
                    ?.use { ExifInterface(it).rotationDegrees }
                    ?: 0
            if (degrees == 0) return bitmap
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
        }

        private companion object {
            const val JPEG_QUALITY = 85
        }
    }
