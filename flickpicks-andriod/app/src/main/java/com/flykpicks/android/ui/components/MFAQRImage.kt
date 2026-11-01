package com.flykpicks.android.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * An authenticator app's `otpauth://` URI as a QR code on white (iOS `MFAQRImage`, blueprint
 * §11.21): one pixel per module, scaled up without smoothing. A URI that can't be encoded shows a
 * placeholder.
 */
@Composable
fun MFAQRImage(uri: String, modifier: Modifier = Modifier, size: Dp = 200.dp) {
    val bitmap = remember(uri) { qrCodeBitmap(uri) }
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .clip(shape)
            .background(Color.White)
            .border(1.dp, Color.Gray.copy(alpha = 0.25f), shape)
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap,
                contentDescription = "QR code for your authenticator app",
                modifier = Modifier.size(size),
                filterQuality = FilterQuality.None,
            )
        } else {
            Box(Modifier.size(size).background(Color.Gray.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.QrCode2, contentDescription = null, tint = FlykColors.InkMuted, modifier = Modifier.size(40.dp))
            }
        }
    }
}

/** Error correction M, as iOS; no quiet zone, since the white frame around it serves as one. */
internal fun qrCodeBitmap(uri: String): ImageBitmap? {
    val matrix = try {
        QRCodeWriter().encode(
            uri,
            BarcodeFormat.QR_CODE,
            0,
            0,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0),
        )
    } catch (e: WriterException) {
        return null
    } catch (e: IllegalArgumentException) {
        return null
    }
    val pixels = IntArray(matrix.width * matrix.height) { index ->
        if (matrix.get(index % matrix.width, index / matrix.width)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

@Preview
@Composable
private fun MFAQRImagePreview() {
    FlykPicksTheme {
        MFAQRImage("otpauth://totp/FlykPicks:ada@example.com?secret=JBSWY3DPEHPK3PXP&issuer=FlykPicks")
    }
}
