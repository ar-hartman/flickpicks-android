package com.flykpicks.android.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Decodes the image at [uri] (any format the platform reads, HEIC included, turned upright from
 * its EXIF orientation) at most [maxSide] px a side, with transparency flattened onto white.
 * Throws [UnreadablePhotoException] for anything that isn't a readable image. Blocking: call it
 * off the main thread.
 */
internal fun decodeUpright(context: Context, uri: String, maxSide: Int): Bitmap {
    val decoded = try {
        val source = ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = maxSide.toFloat() / max(info.size.width, info.size.height)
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
    return if (decoded.hasAlpha()) onWhite(decoded) else decoded
}

/** [bitmap] as a JPEG. Only the pixels are written: no location or camera metadata. */
internal fun jpegBytes(bitmap: Bitmap, quality: Int): ByteArray =
    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

private fun onWhite(bitmap: Bitmap): Bitmap {
    val flat = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
    Canvas(flat).apply {
        drawColor(Color.WHITE)
        drawBitmap(bitmap, 0f, 0f, null)
    }
    return flat
}
