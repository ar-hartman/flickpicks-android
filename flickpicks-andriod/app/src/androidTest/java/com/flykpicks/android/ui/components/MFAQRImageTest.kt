package com.flykpicks.android.ui.components

import androidx.compose.ui.graphics.toPixelMap
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The QR code an authenticator app scans decodes back to the server's `otpauth://` URI. */
class MFAQRImageTest {

    private val uri = "otpauth://totp/FlykPicks:ada@example.com?secret=JBSWY3DPEHPK3PXP&issuer=FlykPicks"

    @Test
    fun theQrCode_decodesBackToTheUri() {
        val bitmap = qrCodeBitmap(uri)!!
        val modules = bitmap.toPixelMap()

        // On screen the white frame is the quiet zone; a decoder needs one in the image itself.
        val quiet = 4
        val scale = 4
        val size = (modules.width + quiet * 2) * scale
        val pixels = IntArray(size * size) { index ->
            val x = index % size / scale - quiet
            val y = index / size / scale - quiet
            val dark = x in 0 until modules.width && y in 0 until modules.height && modules[x, y].red < 0.5f
            if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val source = RGBLuminanceSource(size, size, pixels)

        assertEquals(uri, QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text)
        assertEquals("one pixel per module, no margin", modules.width, modules.height)
    }

    @Test
    fun nothingToEncode_isNoImage() {
        assertNull(qrCodeBitmap(""))
    }
}
