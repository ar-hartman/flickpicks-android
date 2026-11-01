package com.flykpicks.android.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import com.flykpicks.android.api.UserFacingError
import com.flykpicks.android.service.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

/** A picked photo, ready to upload as an avatar. */
class EncodedAvatar(val bytes: ByteArray, val mimeType: String)

/** The picked photo couldn't be read as an image. */
class UnreadablePhotoException(cause: Throwable) : IOException("Couldn't read the photo", cause), UserFacingError {
    override val userMessage get() = "Couldn't read that photo. Try another one."
}

/** Turns a photo the user picked into an avatar upload. */
interface AvatarPhotoEncoder {
    /** [photoUri] is the picker's content URI, as a string. Throws [UnreadablePhotoException]. */
    suspend fun encode(photoUri: String): EncodedAvatar
}

/**
 * The server takes JPEG or PNG up to 5 MB and stores at most 512 px a side. Phones mostly take
 * HEIC, and a full-size photo can be over 5 MB, so the photo is decoded here (any format the
 * platform reads, rotated upright) and sent as a JPEG of at most [MAX_SIDE] px a side. That
 * leaves the server twice its output size to scale down from. Transparency is flattened onto
 * white. Nothing of the original file but its pixels is sent: no location or camera metadata.
 *
 * iOS uploads the picker's original bytes, so HEIC photos are refused (ios-gaps.md G37).
 */
class ImageDecoderAvatarEncoder @Inject constructor(
    @ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) : AvatarPhotoEncoder {

    override suspend fun encode(photoUri: String): EncodedAvatar = withContext(io) {
        val source = ImageDecoder.createSource(context.contentResolver, Uri.parse(photoUri))
        val decoded = try {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = MAX_SIDE.toFloat() / max(info.size.width, info.size.height)
                if (scale < 1f) {
                    decoder.setTargetSize(
                        (info.size.width * scale).roundToInt().coerceAtLeast(1),
                        (info.size.height * scale).roundToInt().coerceAtLeast(1),
                    )
                }
            }
        } catch (e: Exception) {
            // IOException for a file that's gone or not an image, SecurityException for a grant
            // that has lapsed, IllegalArgumentException for a URI no provider serves.
            throw UnreadablePhotoException(e)
        }
        val opaque = if (decoded.hasAlpha()) onWhite(decoded) else decoded
        val out = ByteArrayOutputStream()
        opaque.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        EncodedAvatar(out.toByteArray(), "image/jpeg")
    }

    private fun onWhite(bitmap: Bitmap): Bitmap {
        val flat = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        return flat
    }

    companion object {
        const val MAX_SIDE = 1024
        private const val JPEG_QUALITY = 90
    }
}
