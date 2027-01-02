package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.core.CameraCaptureHelper
import com.example.core.LocalOcrEngine
import com.example.core.PhotoMatchCandidate
import com.example.core.PhotoMatchEngine
import com.example.core.PhotoSellValidationResult
import com.example.data.AppPrivateImageStore
import com.example.data.CartItem
import com.example.data.IdentifiedProduct
import com.example.data.Product
import com.example.data.ProductPhotoEntity
import com.example.core.roundTwo
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * Module 1A: Instant Photo-to-Bill dialog for POS.
 * On-device first (barcode -> SHA-256 -> visual signature -> ML Kit OCR).
 * Optional online AI fallback is gated behind an explicit external-processing consent dialog.
 * Never fabricates selling prices or silently creates products.
 */
@Composable
fun PhotoSellDialog(
    products: List<Product>,
    savedPhotos: List<ProductPhotoEntity>,
    cart: List<CartItem>,
    decodeUri: (Uri) -> Bitmap?,
    onRequestOnlineAiFallback: suspend (Bitmap) -> Result<IdentifiedProduct>,
    onConfirmAddToCart: (product: Product, qty: Double, usedOnlineAi: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isAnalyzing by remember { mutableStateOf(false) }
    var detectedBarcode by remember { mutableStateOf("") }
    var detectedOcrPreview by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<PhotoMatchCandidate>>(emptyList()) }
    var selectedCandidate by remember { mutableStateOf<PhotoMatchCandidate?>(null) }
    var qtyText by remember { mutableStateOf("1") }
    var statusMessage by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf("") }
    var usedOnlineAi by remember { mutableStateOf(false) }
    var showAiConsentDialog by remember { mutableStateOf(false) }

    fun analyzeLocally(bitmap: Bitmap) {
        scope.launch {
            isAnalyzing = true
            errorMessage = ""
            statusMessage = "Checking barcode & text on device..."
            candidates = emptyList()
            selectedCandidate = null
            usedOnlineAi = false

            val barcode = detectFirstBarcode(bitmap)
            detectedBarcode = barcode

            val ocr = LocalOcrEngine.extractMixedScriptText(bitmap).getOrNull()
            val ocrText = ocr?.fullText.orEmpty()
            detectedOcrPreview = ocrText.lineSequence().take(3).joinToString(" • ")

            val ranked = withContext(Dispatchers.Default) {
                val jpegHash = runCatching {
                    val scaled = AppPrivateImageStore.downscaleIfNeeded(bitmap, 1280)
                    val bytes = ByteArrayOutputStream().use { out ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, 84, out)
                        out.toByteArray()
                    }
                    AppPrivateImageStore.sha256Hex(bytes)
                }.getOrDefault("")
                val sig = AppPrivateImageStore.computeVisualSignature(bitmap)

                PhotoMatchEngine.rankCandidates(
                    products = products,
                    savedPhotos = savedPhotos,
                    detectedBarcode = barcode,
                    photoSha256 = jpegHash,
                    visualSignature = sig,
                    ocrText = ocrText
                )
            }
            candidates = ranked
            selectedCandidate = ranked.firstOrNull()
            qtyText = "1"
            statusMessage = when {
                ranked.isEmpty() -> "No confident on-device match found. Try retaking closer, use Gallery, or ask optional online AI."
                ranked.size == 1 -> "1 match found on device. Confirm product & quantity."
                else -> "${ranked.size} possible matches found. Choose the correct product."
            }
            isAnalyzing = false
        }
    }

    fun runConsentedOnlineAi() {
        val bmp = capturedBitmap ?: return
        scope.launch {
            isAnalyzing = true
            errorMessage = ""
            statusMessage = "Asking online AI for packaging suggestion..."
            val result = onRequestOnlineAiFallback(bmp)
            result.onSuccess { hint ->
                usedOnlineAi = true
                val ranked = withContext(Dispatchers.Default) {
                    PhotoMatchEngine.rankCandidates(
                        products = products,
                        savedPhotos = savedPhotos,
                        detectedBarcode = detectedBarcode.ifBlank { hint.skuHint },
                        ocrText = detectedOcrPreview,
                        identifiedHint = hint
                    )
                }
                candidates = ranked
                selectedCandidate = ranked.firstOrNull()
                statusMessage = if (ranked.isEmpty()) {
                    "AI suggested '${hint.name.ifBlank { "unknown" }}' (${hint.confidence}), which isn't in your inventory yet."
                } else {
                    "AI suggestion matched ${ranked.size} inventory item(s). Review carefully before adding."
                }
            }.onFailure { err ->
                errorMessage = err.message ?: "Online AI fallback unavailable right now."
                statusMessage = ""
            }
            isAnalyzing = false
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { ok ->
        val uri = pendingCaptureUri
        pendingCaptureUri = null
        if (ok && uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    decodeUri(uri).also { CameraCaptureHelper.deleteTempCaptureUri(context, uri) }
                }
                if (bmp != null) {
                    capturedBitmap = bmp
                    analyzeLocally(bmp)
                } else {
                    errorMessage = "Could not open captured photo."
                }
            }
        } else {
            CameraCaptureHelper.deleteTempCaptureUri(context, uri)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = CameraCaptureHelper.createTempCaptureUri(context, "sell")
            pendingCaptureUri = uri
            takePictureLauncher.launch(uri)
        } else {
            errorMessage = "Camera permission is required to capture a product photo."
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { decodeUri(uri) }
                if (bmp != null) {
                    capturedBitmap = bmp
                    analyzeLocally(bmp)
                } else {
                    errorMessage = "Could not read selected image."
                }
            }
        }
    }

    fun launchCamera() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            val uri = CameraCaptureHelper.createTempCaptureUri(context, "sell")
            pendingCaptureUri = uri
            takePictureLauncher.launch(uri)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (showAiConsentDialog) {
        AlertDialog(
            onDismissRequest = { showAiConsentDialog = false },
            icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
            title = { Text("Send photo for AI lookup?") },
            text = {
                Text(
                    "On-device matching couldn't confidently identify this item. " +
                        "With your approval, only this product photo will be processed by Firebase AI Logic to suggest a match. " +
                        "No bill or stock changes happen automatically."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAiConsentDialog = false
                        runConsentedOnlineAi()
                    },
                    modifier = Modifier.testTag("photo_sell_ai_consent_confirm")
                ) { Text("Allow Once") }
            },
            dismissButton = {
                TextButton(onClick = { showAiConsentDialog = false }) { Text("Keep Offline") }
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Photo Sell",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "On-device barcode, photo & text matching",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close Photo Sell")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { launchCamera() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("photo_sell_capture_btn")
                    ) {
                        Icon(Icons.Rounded.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Take Photo")
                    }
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("photo_sell_gallery_btn")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Gallery")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                capturedBitmap?.let { bmp ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Captured product photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            if (detectedBarcode.isNotBlank()) {
                                Text(
                                    text = "Barcode: $detectedBarcode",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (detectedOcrPreview.isNotBlank()) {
                                Text(
                                    text = detectedOcrPreview,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (statusMessage.isNotBlank()) {
                                Text(
                                    text = statusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                if (isAnalyzing) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Matching against inventory...", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                if (errorMessage.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (capturedBitmap != null && !isAnalyzing && (candidates.isEmpty() || (candidates.firstOrNull()?.score ?: 0.0) < 0.85)) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { showAiConsentDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("photo_sell_online_ai_btn")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Improve Match with Online AI (Optional)")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(candidates, key = { it.product.id }) { candidate ->
                        val isSelected = selectedCandidate?.product?.id == candidate.product.id
                        val prod = candidate.product
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isSelected) 2.dp else 0.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { selectedCandidate = candidate }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = prod.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = when (candidate.confidenceLabel) {
                                                "HIGH" -> MaterialTheme.colorScheme.primaryContainer
                                                "MEDIUM" -> MaterialTheme.colorScheme.secondaryContainer
                                                else -> MaterialTheme.colorScheme.errorContainer
                                            }
                                        ) {
                                            Text(
                                                text = "${candidate.confidenceLabel} ${(candidate.score * 100).toInt()}%",
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = buildString {
                                            if (prod.brand.isNotBlank()) append("${prod.brand} • ")
                                            append("Stock: ${prod.stockQty} ${prod.unit}")
                                            if (prod.sellingPrice > 0.0) {
                                                append(" • ₹${roundTwo(prod.sellingPrice)}")
                                            } else {
                                                append(" • Price Missing")
                                            }
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (prod.sellingPrice <= 0.0 || prod.stockQty <= 0.0) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    Text(
                                        text = candidate.reasonText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected product",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                selectedCandidate?.let { picked ->
                    val existingQty = cart.firstOrNull { it.product.id == picked.product.id }?.qty ?: 0.0
                    val parsedQty = qtyText.toDoubleOrNull() ?: 0.0
                    val validation = PhotoMatchEngine.validatePhotoSellSelection(
                        product = picked.product,
                        requestedQty = parsedQty,
                        existingCartQty = existingQty
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = {
                                val next = (parsedQty - 1.0).coerceAtLeast(1.0)
                                qtyText = if (next % 1.0 == 0.0) next.toInt().toString() else roundTwo(next).toString()
                            }
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Decrease quantity")
                        }
                        OutlinedTextField(
                            value = qtyText,
                            onValueChange = { qtyText = it },
                            label = { Text("Qty (${picked.product.unit})") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("photo_sell_qty_input")
                        )
                        IconButton(
                            onClick = {
                                val next = parsedQty + 1.0
                                qtyText = if (next % 1.0 == 0.0) next.toInt().toString() else roundTwo(next).toString()
                            }
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Increase quantity")
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    when (validation) {
                        is PhotoSellValidationResult.Valid -> {
                            Button(
                                onClick = {
                                    onConfirmAddToCart(picked.product, validation.qty, usedOnlineAi)
                                    onDismiss()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("photo_sell_add_to_bill_btn")
                            ) {
                                Text("Add to Bill • ₹${validation.lineTotal}")
                            }
                        }
                        is PhotoSellValidationResult.Invalid -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = validation.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Button(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Cannot Add to Bill") }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun detectFirstBarcode(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
    val scanner = BarcodeScanning.getClient()
    val image = InputImage.fromBitmap(bitmap, 0)
    scanner.process(image)
        .addOnSuccessListener { barcodes ->
            val value = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue.orEmpty()
            if (cont.isActive) cont.resume(value)
        }
        .addOnFailureListener {
            if (cont.isActive) cont.resume("")
        }
}
