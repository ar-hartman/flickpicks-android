package com.flykpicks.android.testing

import com.flykpicks.android.image.BackPhotoBarcodeReader
import com.flykpicks.android.image.DiscPhoto
import com.flykpicks.android.image.DiscPhotoEncoder
import com.flykpicks.android.image.UnreadablePhotoException
import mockwebserver3.RecordedRequest
import okhttp3.MultipartReader
import okio.Buffer
import org.junit.Assert.assertTrue
import java.io.IOException

/** Each photo becomes the bytes `jpeg:<uri>`, so a test can tell which photo went where. */
class FakePhotoEncoder : DiscPhotoEncoder {
    val unreadable = mutableSetOf<String>()

    override suspend fun encode(photoUri: String): DiscPhoto {
        if (photoUri in unreadable) throw UnreadablePhotoException(IOException("not an image"))
        return DiscPhoto("jpeg:$photoUri".toByteArray(), "image/jpeg", thumbnail = null)
    }
}

/** Finds [found] on every back photo; null is a reader that couldn't run. */
class FakeBackPhotoReader(var found: Set<String>? = null) : BackPhotoBarcodeReader {
    override suspend fun read(photo: DiscPhoto): Set<String>? = found
}

/** One part of a multipart request, as sent. */
class SentPart(val contentType: String?, val fileName: String?, val bytes: ByteArray) {
    val text: String get() = bytes.toString(Charsets.UTF_8)
}

/** [request]'s multipart parts by name, in the order sent. */
fun partsOf(request: RecordedRequest): Map<String, SentPart> {
    val type = checkNotNull(request.headers["Content-Type"])
    assertTrue(type, type.startsWith("multipart/form-data"))
    val reader = MultipartReader(Buffer().write(checkNotNull(request.body)), type.substringAfter("boundary="))
    val parts = LinkedHashMap<String, SentPart>()
    while (true) {
        val part = reader.nextPart() ?: break
        val disposition = checkNotNull(part.headers["Content-Disposition"])
        val name = Regex("""name="([^"]+)"""").find(disposition)!!.groupValues[1]
        val fileName = Regex("""filename="([^"]+)"""").find(disposition)?.groupValues?.get(1)
        parts[name] = SentPart(part.headers["Content-Type"], fileName, part.body.readByteArray())
    }
    return parts
}
