package com.flykpicks.android.image

import android.content.Context
import com.flykpicks.android.api.UserFacingError
import com.flykpicks.android.service.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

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
        EncodedAvatar(jpegBytes(decodeUpright(context, photoUri, MAX_SIDE), JPEG_QUALITY), "image/jpeg")
    }

    companion object {
        const val MAX_SIDE = 1024
        private const val JPEG_QUALITY = 90
    }
}
