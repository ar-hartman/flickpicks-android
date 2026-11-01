package com.flykpicks.android.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.NoPhotography
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The camera reading disc barcodes (blueprint §11.20, iOS `BarcodeScannerView`): CameraX's
 * preview with ML Kit looking for EAN-13, UPC-A (ISBNs are EAN-13s) and UPC-E, the symbologies
 * iOS reads. [onBarcodeDetected] gets the first one's raw value, once; the camera keeps showing
 * until this leaves the composition, and a new composition reads again.
 *
 * Asks for the camera first, explaining why when the system wants a reason and pointing to
 * Settings once it won't ask again. [showsGuide] draws the target and the "point at the barcode"
 * hint while the camera is live.
 */
@Composable
fun BarcodeScannerView(
    onBarcodeDetected: (String) -> Unit,
    modifier: Modifier = Modifier,
    showsGuide: Boolean = true,
) {
    CameraAccessGate(modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.fillMaxSize()) {
            CameraPreview(onBarcodeDetected, Modifier.fillMaxSize())
            if (showsGuide) {
                ScanTarget(Modifier.fillMaxSize())
                Text(
                    "Point at the barcode on the back of your disc",
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 24.dp, end = 24.dp, bottom = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    style = FlykType.Callout.copy(fontWeight = FontWeight.Medium),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** What stands between the user and the camera. */
internal enum class CameraBlock {
    /** The app hasn't been allowed the camera; asking will show the system's prompt. */
    NotAllowed,

    /** The system no longer prompts: only Settings can allow it. */
    DeniedPermanently,

    /** The device has no camera. */
    Unsupported,
}

/**
 * Shows [content] once the camera is allowed. The first time it opens without the permission it
 * asks straight away, since the user just tapped to scan, unless the system wants a reason given
 * first. Comes back from Settings with the answer.
 */
@Composable
private fun CameraAccessGate(modifier: Modifier, content: @Composable () -> Unit) {
    val context = LocalContext.current
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
        CameraBlockedPanel(CameraBlock.Unsupported, onAction = {}, modifier)
        return
    }
    val activity = LocalActivity.current
    var granted by remember { mutableStateOf(context.hasCameraPermission()) }
    // Whether this sheet already asked, and whether the answer was no. Saved so that rotating
    // with the system prompt up doesn't ask twice.
    var asked by rememberSaveable { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        granted = allowed
        refused = !allowed
    }
    // Back from Settings, or from the system prompt.
    LifecycleResumeEffect(Unit) {
        granted = context.hasCameraPermission()
        onPauseOrDispose {}
    }
    val wantsReason = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
    LaunchedEffect(Unit) {
        if (!granted && !asked && !wantsReason) {
            asked = true
            request.launch(Manifest.permission.CAMERA)
        }
    }

    when {
        granted -> Box(modifier) { content() }
        // Refused, and the system won't ask again (or never showed its prompt at all).
        refused && !wantsReason -> CameraBlockedPanel(CameraBlock.DeniedPermanently, onAction = { context.openAppSettings() }, modifier)
        else -> CameraBlockedPanel(
            CameraBlock.NotAllowed,
            onAction = {
                asked = true
                request.launch(Manifest.permission.CAMERA)
            },
            modifier,
        )
    }
}

/** Why there's no camera, on black, with the way forward when there is one (iOS's "not supported" message). */
@Composable
internal fun CameraBlockedPanel(block: CameraBlock, onAction: () -> Unit, modifier: Modifier = Modifier) {
    val (message, action) = when (block) {
        CameraBlock.NotAllowed -> "FlykPicks uses the camera to scan barcodes on your physical media." to "Allow Camera"
        CameraBlock.DeniedPermanently -> "Camera access is turned off for FlykPicks. Turn it on in Settings to scan barcodes." to "Open Settings"
        CameraBlock.Unsupported -> "Barcode scanning is not supported on this device." to null
    }
    Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                if (block == CameraBlock.NotAllowed) Icons.Outlined.CameraAlt else Icons.Outlined.NoPhotography,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.size(48.dp),
            )
            Text(message, style = FlykType.Subheadline, color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center)
            if (action != null) {
                DecoCTAButton(action, onClick = onAction, modifier = Modifier.padding(top = 8.dp).widthIn(max = 280.dp))
            }
        }
    }
}

private fun Context.hasCameraPermission() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun Context.openAppSettings() {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/**
 * The back camera's preview, with every frame offered to [BarcodeAnalyzer] until one has a
 * barcode. TextureView-backed so the sheet it sits in can slide and clip it.
 */
@Composable
private fun CameraPreview(onBarcodeDetected: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val onDetected by rememberUpdatedState(onBarcodeDetected)
    val controller = remember(context) { LifecycleCameraController(context) }

    DisposableEffect(controller, lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val analyzer = BarcodeAnalyzer { onDetected(it) }
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.imageAnalysisResolutionSelector = AnalysisResolution
        controller.setImageAnalysisAnalyzer(executor, analyzer)
        controller.bindToLifecycle(lifecycleOwner)
        onDispose {
            controller.unbind()
            controller.clearImageAnalysisAnalyzer()
            analyzer.close()
            executor.shutdown()
        }
    }

    AndroidView(
        factory = {
            PreviewView(it).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
                this.controller = controller
            }
        },
        modifier = modifier,
        onRelease = { it.controller = null },
    )
}

// A 1D barcode needs a couple of pixels per bar; CameraX's default 640x480 is marginal for one
// held at arm's length.
private val AnalysisResolution = ResolutionSelector.Builder()
    .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
    .build()

/** The symbologies printed on discs, as iOS reads them (`.ean13`, which covers UPC-A, and `.upce`). */
internal val DiscBarcodeOptions: BarcodeScannerOptions = BarcodeScannerOptions.Builder()
    .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
    .build()

/**
 * Hands ML Kit each camera frame until a barcode turns up, then reports its raw value once and
 * lets every later frame go (iOS's `hasFired`). Results arrive on the main thread.
 */
private class BarcodeAnalyzer(private val onDetected: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val scanner = BarcodeScanning.getClient(DiscBarcodeOptions)
    private val fired = AtomicBoolean(false)

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) {
        val frame = image.image
        if (fired.get() || frame == null) {
            image.close()
            return
        }
        scanner.process(InputImage.fromMediaImage(frame, image.imageInfo.rotationDegrees))
            .addOnSuccessListener { barcodes ->
                val value = barcodes.firstNotNullOfOrNull { it.rawValue }
                if (value != null && fired.compareAndSet(false, true)) onDetected(value)
            }
            .addOnCompleteListener { image.close() }
    }

    /** Also silences a frame ML Kit is still reading, so nothing reports after the camera has gone. */
    fun close() {
        fired.set(true)
        scanner.close()
    }
}

/** A clear window in a dimmed frame, shaped for a barcode, to aim with. */
@Composable
private fun ScanTarget(modifier: Modifier) {
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val width = minOf(size.width - 64.dp.toPx(), 320.dp.toPx())
        val height = width * 0.55f
        val topLeft = Offset((size.width - width) / 2, (size.height - height) / 2)
        val window = androidx.compose.ui.geometry.Size(width, height)
        val corner = CornerRadius(16.dp.toPx())
        drawRect(Color.Black.copy(alpha = 0.35f))
        drawRoundRect(Color.Black, topLeft, window, corner, blendMode = BlendMode.Clear)
        drawRoundRect(Color.White.copy(alpha = 0.9f), topLeft, window, corner, style = Stroke(2.dp.toPx()))
    }
}

/** iOS's `barcode.viewfinder` symbol, which Material doesn't have: bars inside viewfinder corners. */
val BarcodeViewfinder: ImageVector by lazy {
    ImageVector.Builder("BarcodeViewfinder", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            // Corners.
            moveTo(3f, 8f); verticalLineTo(3f); horizontalLineTo(8f); verticalLineTo(5f); horizontalLineTo(5f); verticalLineTo(8f); close()
            moveTo(16f, 3f); horizontalLineTo(21f); verticalLineTo(8f); horizontalLineTo(19f); verticalLineTo(5f); horizontalLineTo(16f); close()
            moveTo(3f, 16f); horizontalLineTo(5f); verticalLineTo(19f); horizontalLineTo(8f); verticalLineTo(21f); horizontalLineTo(3f); close()
            moveTo(19f, 16f); horizontalLineTo(21f); verticalLineTo(21f); horizontalLineTo(16f); verticalLineTo(19f); horizontalLineTo(19f); close()
            // Bars.
            for ((x, w) in listOf(7f to 1.5f, 9.5f to 1f, 11.5f to 2f, 14.5f to 1f, 16.5f to 0.5f)) {
                moveTo(x, 7f); horizontalLineTo(x + w); verticalLineTo(17f); horizontalLineTo(x); close()
            }
        }
    }.build()
}

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun CameraBlockedPreview() {
    FlykPicksTheme { CameraBlockedPanel(CameraBlock.DeniedPermanently, onAction = {}) }
}

@Preview(device = "spec:width=411dp,height=891dp", showBackground = true, backgroundColor = 0xFF444444)
@Composable
private fun ScanTargetPreview() {
    FlykPicksTheme { ScanTarget(Modifier.fillMaxSize()) }
}
