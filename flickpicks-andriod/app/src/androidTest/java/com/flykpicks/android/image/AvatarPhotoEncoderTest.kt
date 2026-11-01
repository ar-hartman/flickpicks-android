package com.flykpicks.android.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Decoding and re-encoding real image files with the platform's ImageDecoder. */
class AvatarPhotoEncoderTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val encoder = ImageDecoderAvatarEncoder(context, Dispatchers.IO)
    private val files = mutableListOf<File>()

    @After
    fun deleteFiles() {
        files.forEach { it.delete() }
    }

    private fun file(name: String, write: (File) -> Unit): String =
        File(context.cacheDir, name).also { write(it); files += it }.let { Uri.fromFile(it).toString() }

    private fun png(width: Int, height: Int, fill: Int): String = file("photo-$width.png") { out ->
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(fill) }
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun aLargePhoto_becomesAJpegNoLargerThan1024ASide_keepingItsShape() = runBlocking {
        val avatar = encoder.encode(png(3000, 2000, Color.RED))

        assertEquals("image/jpeg", avatar.mimeType)
        // JPEG signature, which is what the server checks for.
        assertEquals(listOf(0xFF, 0xD8, 0xFF), avatar.bytes.take(3).map { it.toInt() and 0xFF })
        val decoded = BitmapFactory.decodeByteArray(avatar.bytes, 0, avatar.bytes.size)
        assertEquals(1024, decoded.width)
        assertEquals(683, decoded.height)
        assertTrue(avatar.bytes.size < 5 * 1024 * 1024)
    }

    @Test
    fun aSmallPhoto_keepsItsSize_andTransparencyTurnsWhite() = runBlocking {
        val avatar = encoder.encode(png(200, 300, Color.TRANSPARENT))

        val decoded = BitmapFactory.decodeByteArray(avatar.bytes, 0, avatar.bytes.size)
        assertEquals(200, decoded.width)
        assertEquals(300, decoded.height)
        val pixel = decoded.getPixel(100, 150)
        assertTrue("expected white, was #${Integer.toHexString(pixel)}", Color.red(pixel) > 250 && Color.green(pixel) > 250 && Color.blue(pixel) > 250)
    }

    @Test
    fun aFileThatIsntAnImage_orIsGone_isUnreadable() {
        val notAnImage = file("notes.txt") { it.writeText("not an image") }

        listOf(notAnImage, Uri.fromFile(File(context.cacheDir, "missing.jpg")).toString()).forEach { uri ->
            val error = runCatching { runBlocking { encoder.encode(uri) } }.exceptionOrNull()
            assertTrue("$uri: $error", error is UnreadablePhotoException)
        }
    }
}
