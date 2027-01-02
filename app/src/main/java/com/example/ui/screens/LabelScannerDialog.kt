package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.ProductScanMatcher
import com.example.data.Product
import com.example.ui.components.PhotoCropRotateOverlay
import com.example.viewmodel.VisionState
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val SCANNER_TAG = "LabelScanner"

@OptIn(ExperimentalGetImage::class)
@Composable
fun LabelScannerDialog(
    products: List<Product>,
    visionState: VisionState,
    onLiveBarcodeDetected: (String, Bitmap?) -> Unit,
    onBitmapCaptured: (Bitmap) -> Unit,
    onPickGallery: () -> Unit,
    onCancelScan: () -> Unit,
    onRetryScan: () -> Unit,
    onAddManuallyWithBarcode: (String) -> Unit,
    onDismissError: () -> Unit,
    onDismiss: () -> Unit,
    enablePhotoReview: Boolean = false,
    externalReviewBitmap: Bitmap? = null,
    onConsumeExternalReviewBitmap: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var isCapturing by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var suppressedBarcode by remember { mutableStateOf("") }
    var pendingReviewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(externalReviewBitmap) {
        if (externalReviewBitmap != null && enablePhotoReview) {
            pendingReviewBitmap = externalReviewBitmap
            onConsumeExternalReviewBitmap()
        }
    }

    val latestProducts by rememberUpdatedState(products)
    val latestVisionState by rememberUpdatedState(visionState)
    val latestIsCapturing by rememberUpdatedState(isCapturing)
    val latestPendingReview by rememberUpdatedState(pendingReviewBitmap)
    val latestSuppressedBarcode by rememberUpdatedState(suppressedBarcode)
    val latestOnLiveBarcode by rememberUpdatedState(onLiveBarcodeDetected)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Dialog(
        onDismissRequest = {
            onCancelScan()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (hasCameraPermission && cameraError == null) {
                val previewView = remember {
                    PreviewView(context).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                }

                DisposableEffect(lifecycleOwner) {
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                    var provider: ProcessCameraProvider? = null
                    val mainExecutor = ContextCompat.getMainExecutor(context)
                    val analysisExecutor = Executors.newSingleThreadExecutor()
                    val barcodeScanner = BarcodeScanning.getClient(
                        BarcodeScannerOptions.Builder()
                            .setBarcodeFormats(
                                Barcode.FORMAT_EAN_13,
                                Barcode.FORMAT_EAN_8,
                                Barcode.FORMAT_UPC_A,
                                Barcode.FORMAT_UPC_E,
                                Barcode.FORMAT_CODE_128,
                                Barcode.FORMAT_CODE_39,
                                Barcode.FORMAT_CODE_93,
                                Barcode.FORMAT_ITF,
                                Barcode.FORMAT_CODABAR,
                                Barcode.FORMAT_QR_CODE,
                                Barcode.FORMAT_DATA_MATRIX
                            )
                            .build()
                    )
                    val frameBusy = AtomicBoolean(false)
                    var lastLiveBarcode = ""
                    var lastLiveTimestampMs = 0L

                    cameraProviderFuture.addListener({
                        runCatching {
                            provider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val capture = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                .build()
                            imageCapture = capture

                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()

                            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                val state = latestVisionState
                                if (state is VisionState.Loading ||
                                    state is VisionState.Success ||
                                    latestIsCapturing ||
                                    latestPendingReview != null ||
                                    !frameBusy.compareAndSet(false, true)
                                ) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }

                                val mediaImage = imageProxy.image
                                if (mediaImage == null) {
                                    frameBusy.set(false)
                                    imageProxy.close()
                                    return@setAnalyzer
                                }

                                val input = InputImage.fromMediaImage(
                                    mediaImage,
                                    imageProxy.imageInfo.rotationDegrees
                                )

                                barcodeScanner.process(input)
                                    .addOnSuccessListener { barcodes ->
                                        val raw = barcodes.firstNotNullOfOrNull {
                                            it.rawValue?.takeIf(String::isNotBlank)
                                        }
                                        val normalized = raw?.let(ProductScanMatcher::normalizeBarcode).orEmpty()
                                        if (normalized.isEmpty()) return@addOnSuccessListener

                                        val now = SystemClock.elapsedRealtime()
                                        val isLocalHit = ProductScanMatcher.findByBarcode(
                                            latestProducts,
                                            normalized
                                        ) != null

                                        if (isLocalHit) {
                                            if (normalized == lastLiveBarcode && now - lastLiveTimestampMs < 1500L) {
                                                return@addOnSuccessListener
                                            }
                                            lastLiveBarcode = normalized
                                            lastLiveTimestampMs = now
                                            mainExecutor.execute {
                                                latestOnLiveBarcode(normalized, null)
                                            }
                                            return@addOnSuccessListener
                                        }

                                        // For unknown barcodes, avoid spamming live AI/error triggers
                                        if (latestVisionState is VisionState.Error ||
                                            normalized == latestSuppressedBarcode ||
                                            (normalized == lastLiveBarcode && now - lastLiveTimestampMs < 3500L)
                                        ) {
                                            return@addOnSuccessListener
                                        }

                                        val frameBitmap = imageProxyToScaledBitmap(imageProxy, maxDim = 1024)
                                        lastLiveBarcode = normalized
                                        lastLiveTimestampMs = now
                                        mainExecutor.execute {
                                            latestOnLiveBarcode(normalized, frameBitmap)
                                        }
                                    }
                                    .addOnCompleteListener {
                                        frameBusy.set(false)
                                        imageProxy.close()
                                    }
                            }

                            provider?.unbindAll()
                            activeCamera = provider?.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                capture,
                                analysis
                            )
                        }.onFailure { err ->
                            Log.w(SCANNER_TAG, "Failed to start CameraX", err)
                            cameraError = "Camera could not start on this device. You can pick a photo from Gallery."
                        }
                    }, mainExecutor)

                    onDispose {
                        runCatching {
                            activeCamera?.cameraControl?.enableTorch(false)
                            provider?.unbindAll()
                            barcodeScanner.close()
                            analysisExecutor.shutdownNow()
                        }
                    }
                }

                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                // Dark scrim with clear rounded framing cutout for label / barcode
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                ) {
                    drawRect(color = Color.Black.copy(alpha = 0.48f))
                    val boxWidth = size.width * 0.84f
                    val boxHeight = size.height * 0.34f
                    val left = (size.width - boxWidth) / 2f
                    val top = (size.height - boxHeight) / 2.2f
                    val corner = CornerRadius(28.dp.toPx(), 28.dp.toPx())

                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(left, top),
                        size = Size(boxWidth, boxHeight),
                        cornerRadius = corner,
                        blendMode = BlendMode.Clear
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.92f),
                        topLeft = Offset(left, top),
                        size = Size(boxWidth, boxHeight),
                        cornerRadius = corner,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }

                // Helpful hint under top bar
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 64.dp, start = 24.dp, end = 24.dp)
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(50.dp)
                    ) {
                        Text(
                            text = "Point at barcode for instant match, or tap shutter for MRP & expiry",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            } else {
                // Permission denied or camera unavailable fallback
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(
                                Icons.Default.CameraAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = if (cameraError != null) "Camera Unavailable" else "Camera Permission Needed",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = cameraError
                                    ?: "Allow camera access to scan barcodes, MRP, and expiry labels, or pick a photo from Gallery.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (cameraError == null) {
                                Button(
                                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Text("Allow Camera", fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                onClick = onPickGallery,
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Pick from Gallery", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Scanning / AI reading overlay with clear progress and Cancel button
            if (visionState is VisionState.Loading || isCapturing) {
                val loadingMessage = if (isCapturing) {
                    "Capturing photo…"
                } else {
                    (visionState as? VisionState.Loading)?.message ?: "Reading barcode…"
                }
                val detectedBarcode = (visionState as? VisionState.Loading)?.detectedBarcode.orEmpty()

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.58f))
                        .padding(horizontal = 24.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 3.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (detectedBarcode.isNotEmpty()) {
                                            "Barcode $detectedBarcode"
                                        } else {
                                            "Scanning Product…"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = loadingMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.End,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (detectedBarcode.isNotEmpty()) {
                                            suppressedBarcode = detectedBarcode
                                        }
                                        isCapturing = false
                                        onCancelScan()
                                    },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("scanner_cancel_loading_button")
                                ) {
                                    Text("Cancel")
                                }
                            }
                        }
                    }
                }
            }

            // Top bar placed above loading overlay so Close remains accessible at all times
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                IconButton(
                    onClick = {
                        onCancelScan()
                        onDismiss()
                    },
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                        .testTag("scanner_close_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close scanner", tint = Color.White)
                }

                if (hasCameraPermission && cameraError == null && activeCamera?.cameraInfo?.hasFlashUnit() == true) {
                    IconButton(
                        onClick = {
                            val next = !torchEnabled
                            torchEnabled = next
                            activeCamera?.cameraControl?.enableTorch(next)
                        },
                        modifier = Modifier
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                            .testTag("scanner_flash_button")
                    ) {
                        Icon(
                            if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = if (torchEnabled) "Turn flash off" else "Turn flash on",
                            tint = Color.White
                        )
                    }
                }
            }

            // Error / Offline / Timeout banner inside scanner with Retry, Add Manually & Dismiss
            if (visionState is VisionState.Error) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 112.dp)
                        .fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            visionState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (visionState.detectedBarcode.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        suppressedBarcode = ""
                                        onAddManuallyWithBarcode(visionState.detectedBarcode)
                                    },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("scanner_add_manually_button")
                                ) {
                                    Text("Add Manually")
                                }
                            }
                            if (visionState.canRetry) {
                                Button(
                                    onClick = {
                                        suppressedBarcode = ""
                                        onRetryScan()
                                    },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("scanner_retry_button")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Retry")
                                }
                            }
                            TextButton(
                                onClick = {
                                    suppressedBarcode = visionState.detectedBarcode
                                    onDismissError()
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("OK")
                            }
                        }
                    }
                }
            }

            // Bottom shutter & Gallery controls
            if (hasCameraPermission && cameraError == null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 24.dp, start = 16.dp, end = 16.dp)
                ) {
                    Surface(
                        onClick = {
                            if (visionState !is VisionState.Loading && !isCapturing) {
                                suppressedBarcode = ""
                                onPickGallery()
                            }
                        },
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("scanner_gallery_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Gallery", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Shutter button
                    Surface(
                        onClick = {
                            val capture = imageCapture ?: return@Surface
                            if (isCapturing || visionState is VisionState.Loading) return@Surface
                            suppressedBarcode = ""
                            isCapturing = true
                            onDismissError()
                            capture.takePicture(
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        val bitmap = try {
                                            imageProxyToScaledBitmap(image, maxDim = 1024)
                                        } finally {
                                            image.close()
                                        }
                                        isCapturing = false
                                        if (bitmap != null) {
                                            if (enablePhotoReview) {
                                                pendingReviewBitmap = bitmap
                                            } else {
                                                onBitmapCaptured(bitmap)
                                            }
                                        } else {
                                            cameraError = "Could not capture image. Please try Gallery."
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        Log.w(SCANNER_TAG, "Capture failed", exception)
                                        isCapturing = false
                                        cameraError = "Capture failed. Please try again or pick from Gallery."
                                    }
                                }
                            )
                        },
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(74.dp)
                            .border(4.dp, Color.White, CircleShape)
                            .testTag("scanner_shutter_button")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                Icons.Default.CameraAlt,
                                contentDescription = "Scan label",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(86.dp))
                }
            }

            val activeReview = pendingReviewBitmap
            if (activeReview != null && enablePhotoReview) {
                PhotoCropRotateOverlay(
                    initialBitmap = activeReview,
                    onRetake = { pendingReviewBitmap = null },
                    onPickAnother = { onPickGallery() },
                    onAnalyze = { cropped ->
                        pendingReviewBitmap = null
                        onBitmapCaptured(cropped)
                    },
                    onClose = {
                        pendingReviewBitmap = null
                        onCancelScan()
                        onDismiss()
                    }
                )
            }
        }
    }
}

private fun imageProxyToScaledBitmap(image: ImageProxy, maxDim: Int): Bitmap? {
    val raw = runCatching { image.toBitmap() }.getOrNull() ?: return null
    val rotation = image.imageInfo.rotationDegrees
    val rotated = if (rotation != 0) {
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also {
            if (it != raw) raw.recycle()
        }
    } else {
        raw
    }
    val longest = maxOf(rotated.width, rotated.height)
    if (longest <= maxDim) return rotated
    val scale = maxDim.toFloat() / longest.toFloat()
    val w = (rotated.width * scale).toInt().coerceAtLeast(1)
    val h = (rotated.height * scale).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(rotated, w, h, true).also {
        if (it != rotated) rotated.recycle()
    }
}
