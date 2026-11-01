package com.flykpicks.android.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * The scanner's ML Kit set-up reads the barcodes printed on discs, with the digits as printed
 * (the server normalizes widths), and nothing else. Barcodes are drawn with ZXing, as a camera
 * frame would show them.
 */
class DiscBarcodeDecodingTest {

    private val scanner = BarcodeScanning.getClient(DiscBarcodeOptions)

    @After
    fun tearDown() = scanner.close()

    private fun image(contents: String, format: BarcodeFormat, width: Int = 720, height: Int = 300): InputImage {
        val matrix = MultiFormatWriter().encode(contents, format, width, height, mapOf(EncodeHintType.MARGIN to 40))
        val bitmap = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
        }
        return InputImage.fromBitmap(bitmap, 0)
    }

    private fun read(image: InputImage): List<Barcode> = Tasks.await(scanner.process(image), 10, TimeUnit.SECONDS)

    @Test
    fun anEan13_readsAsPrinted() {
        val read = read(image("4006381333931", BarcodeFormat.EAN_13)).single()
        assertEquals("4006381333931", read.rawValue)
        assertEquals(Barcode.FORMAT_EAN_13, read.format)
    }

    @Test
    fun aUpcA_readsAsItsTwelveDigits() {
        val read = read(image("012569593466", BarcodeFormat.UPC_A)).single()
        assertEquals("012569593466", read.rawValue)
        assertEquals(Barcode.FORMAT_UPC_A, read.format)
    }

    @Test
    fun aUpcE_readsAsItsEightDigits() {
        assertEquals("01234565", read(image("01234565", BarcodeFormat.UPC_E)).single().rawValue)
    }

    @Test
    fun anIsbn_isAnEan13() {
        val read = read(image("9780306406157", BarcodeFormat.EAN_13)).single()
        assertEquals("9780306406157", read.rawValue)
        assertEquals(Barcode.TYPE_ISBN, read.valueType)
    }

    @Test
    fun aQrCode_isNotRead() {
        assertTrue(read(image("012569593466", BarcodeFormat.QR_CODE, 400, 400)).isEmpty())
    }
}
