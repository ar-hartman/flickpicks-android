package com.flykpicks.android.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.flykpicks.android.service.IoDispatcher
import com.flykpicks.android.ui.components.DiscBarcodeOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * One photo of a disc's case, ready to send with a submission (DEC-45). [thumbnail] is a small
 * copy for the form; null where none could be drawn (tests).
 */
class DiscPhoto(val bytes: ByteArray, val mimeType: String, val thumbnail: Bitmap?)

/** Turns a photo the user took or picked into a disc-submission upload. */
interface DiscPhotoEncoder {
    /** [photoUri] is a content URI, as a string. Throws [UnreadablePhotoException]. */
    suspend fun encode(photoUri: String): DiscPhoto
}

/**
 * The server takes JPEG or PNG, at most 5 MB a photo and 16 MB a submission, and keeps at most
 * 2048 px a side. Phone cameras write 12+ MP HEIC or JPEG files, often over 5 MB, so each photo
 * is decoded here, upright, and sent as a JPEG of at most [MAX_SIDE] px a side: around 1 MB,
 * so three stay well under 16 MB. If one still comes out over [MAX_BYTES], it's sent at a lower
 * quality. Nothing of the original file but its pixels is sent: no location or camera metadata.
 */
class ImageDecoderDiscPhotoEncoder @Inject constructor(
    @ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) : DiscPhotoEncoder {

    override suspend fun encode(photoUri: String): DiscPhoto = withContext(io) {
        val bitmap = decodeUpright(context, photoUri, MAX_SIDE)
        var bytes = jpegBytes(bitmap, JPEG_QUALITY)
        for (quality in FALLBACK_QUALITIES) {
            if (bytes.size <= MAX_BYTES) break
            bytes = jpegBytes(bitmap, quality)
        }
        DiscPhoto(bytes, "image/jpeg", thumbnail(bitmap))
    }

    private fun thumbnail(bitmap: Bitmap): Bitmap {
        val scale = THUMBNAIL_SIDE.toFloat() / max(bitmap.width, bitmap.height)
        if (scale >= 1f) return bitmap
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1),
            true,
        )
    }

    companion object {
        /** What the server keeps (`releasePhotos.maxSidePixels`). */
        const val MAX_SIDE = 2048
        const val MAX_BYTES = 5 * 1024 * 1024
        private const val JPEG_QUALITY = 88
        private val FALLBACK_QUALITIES = listOf(75, 60)
        private const val THUMBNAIL_SIDE = 320
    }
}

/**
 * Reads the retail barcodes off a photo of a case's back, so the form can ask for a retake
 * before the photo is sent (CLI-29's optional check). The server reads it again and only flags a
 * mismatch for an admin; neither check refuses a submission.
 */
interface BackPhotoBarcodeReader {
    /** The barcodes found, as the scanner reports them; null when the photo couldn't be read at all. */
    suspend fun read(photo: DiscPhoto): Set<String>?
}

/** ML Kit, with the formats the scanner looks for. */
class MlKitBackPhotoBarcodeReader @Inject constructor(
    @param:IoDispatcher private val io: CoroutineDispatcher,
) : BackPhotoBarcodeReader {

    override suspend fun read(photo: DiscPhoto): Set<String>? {
        val bitmap = withContext(io) { BitmapFactory.decodeByteArray(photo.bytes, 0, photo.bytes.size) } ?: return null
        val scanner = BarcodeScanning.getClient(DiscBarcodeOptions)
        return try {
            suspendCancellableCoroutine { continuation ->
                scanner.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { found -> continuation.resume(found.mapNotNullTo(LinkedHashSet()) { it.rawValue }) }
                    .addOnFailureListener { continuation.resume(null) }
            }
        } finally {
            scanner.close()
        }
    }
}

/**
 * Whether [found] holds [scanned], comparing digits only and padding to GTIN-14, so a UPC-A read
 * as an EAN-13 with its leading zero still matches.
 */
fun barcodesMatch(scanned: String, found: Set<String>): Boolean {
    val wanted = scanned.gtin14() ?: return false
    return found.any { it.gtin14() == wanted }
}

private fun String.gtin14(): String? = filter(Char::isDigit).takeIf { it.isNotEmpty() && it.length <= 14 }?.padStart(14, '0')
