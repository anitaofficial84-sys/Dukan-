package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.ProductScanMatcher
import com.example.core.ScanMatchKind
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.data.IdentifiedProduct
import com.example.data.Product
import com.example.viewmodel.ScanResultPayload
import kotlin.math.abs

fun rotateBitmapClockwise90(source: Bitmap): Bitmap {
    val matrix = Matrix().apply { postRotate(90f) }
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
}

fun cropBitmapNormalized(
    source: Bitmap,
    leftFrac: Float,
    topFrac: Float,
    rightFrac: Float,
    bottomFrac: Float
): Bitmap {
    val l = leftFrac.coerceIn(0f, 0.9f)
    val t = topFrac.coerceIn(0f, 0.9f)
    val r = rightFrac.coerceIn(l + 0.1f, 1f)
    val b = bottomFrac.coerceIn(t + 0.1f, 1f)
    if (l <= 0.01f && t <= 0.01f && r >= 0.99f && b >= 0.99f) return source

    val x = (l * source.width).toInt().coerceIn(0, (source.width - 1).coerceAtLeast(0))
    val y = (t * source.height).toInt().coerceIn(0, (source.height - 1).coerceAtLeast(0))
    val w = ((r - l) * source.width).toInt().coerceIn(1, (source.width - x).coerceAtLeast(1))
    val h = ((b - t) * source.height).toInt().coerceIn(1, (source.height - y).coerceAtLeast(1))
    return Bitmap.createBitmap(source, x, y, w, h)
}

@Composable
fun PhotoCropRotateOverlay(
    initialBitmap: Bitmap,
    onRetake: () -> Unit,
    onPickAnother: () -> Unit,
    onAnalyze: (Bitmap) -> Unit,
    onClose: () -> Unit
) {
    var currentBitmap by remember(initialBitmap) { mutableStateOf(initialBitmap) }
    var leftFrac by remember(currentBitmap) { mutableFloatStateOf(0.06f) }
    var topFrac by remember(currentBitmap) { mutableFloatStateOf(0.08f) }
    var rightFrac by remember(currentBitmap) { mutableFloatStateOf(0.94f) }
    var bottomFrac by remember(currentBitmap) { mutableFloatStateOf(0.92f) }
    var activeHandle by remember { mutableStateOf(-1) } // 0=TL, 1=TR, 2=BL, 3=BR, 4=MOVE

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.14f), CircleShape)
                        .testTag("photo_crop_close_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close photo review", tint = Color.White)
                }
                Text(
                    "Crop & Rotate Product",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = {
                        leftFrac = 0f; topFrac = 0f; rightFrac = 1f; bottomFrac = 1f
                    }
                ) {
                    Text("Full", color = Color.White)
                }
            }

            BoxWithConstraints(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                val bmp = currentBitmap
                val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val imgRatio = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
                val boxRatio = containerW / containerH
                val drawW: Float
                val drawH: Float
                if (imgRatio > boxRatio) {
                    drawW = containerW
                    drawH = containerW / imgRatio
                } else {
                    drawH = containerH
                    drawW = containerH * imgRatio
                }
                val offsetX = (containerW - drawW) / 2f
                val offsetY = (containerH - drawH) / 2f

                Image(
                    bitmap = imageBitmap,
                    contentDescription = "Captured product packaging",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(currentBitmap) {
                            detectDragGestures(
                                onDragStart = { pos ->
                                    val lx = offsetX + leftFrac * drawW
                                    val rx = offsetX + rightFrac * drawW
                                    val ty = offsetY + topFrac * drawH
                                    val by = offsetY + bottomFrac * drawH
                                    val threshold = 70f
                                    activeHandle = when {
                                        abs(pos.x - lx) < threshold && abs(pos.y - ty) < threshold -> 0
                                        abs(pos.x - rx) < threshold && abs(pos.y - ty) < threshold -> 1
                                        abs(pos.x - lx) < threshold && abs(pos.y - by) < threshold -> 2
                                        abs(pos.x - rx) < threshold && abs(pos.y - by) < threshold -> 3
                                        pos.x in lx..rx && pos.y in ty..by -> 4
                                        else -> -1
                                    }
                                },
                                onDragEnd = { activeHandle = -1 },
                                onDragCancel = { activeHandle = -1 },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val dx = dragAmount.x / drawW
                                    val dy = dragAmount.y / drawH
                                    val minSpan = 0.2f
                                    when (activeHandle) {
                                        0 -> {
                                            leftFrac = (leftFrac + dx).coerceIn(0f, rightFrac - minSpan)
                                            topFrac = (topFrac + dy).coerceIn(0f, bottomFrac - minSpan)
                                        }
                                        1 -> {
                                            rightFrac = (rightFrac + dx).coerceIn(leftFrac + minSpan, 1f)
                                            topFrac = (topFrac + dy).coerceIn(0f, bottomFrac - minSpan)
                                        }
                                        2 -> {
                                            leftFrac = (leftFrac + dx).coerceIn(0f, rightFrac - minSpan)
                                            bottomFrac = (bottomFrac + dy).coerceIn(topFrac + minSpan, 1f)
                                        }
                                        3 -> {
                                            rightFrac = (rightFrac + dx).coerceIn(leftFrac + minSpan, 1f)
                                            bottomFrac = (bottomFrac + dy).coerceIn(topFrac + minSpan, 1f)
                                        }
                                        4 -> {
                                            val w = rightFrac - leftFrac
                                            val h = bottomFrac - topFrac
                                            val nl = (leftFrac + dx).coerceIn(0f, 1f - w)
                                            val nt = (topFrac + dy).coerceIn(0f, 1f - h)
                                            leftFrac = nl; rightFrac = nl + w
                                            topFrac = nt; bottomFrac = nt + h
                                        }
                                    }
                                }
                            )
                        }
                ) {
                    val cropL = offsetX + leftFrac * drawW
                    val cropT = offsetY + topFrac * drawH
                    val cropW = (rightFrac - leftFrac) * drawW
                    val cropH = (bottomFrac - topFrac) * drawH
                    val dim = Color.Black.copy(alpha = 0.52f)

                    // Dim outside crop rectangle
                    drawRect(dim, Offset(offsetX, offsetY), Size(drawW, (cropT - offsetY).coerceAtLeast(0f)))
                    drawRect(dim, Offset(offsetX, cropT + cropH), Size(drawW, (offsetY + drawH - (cropT + cropH)).coerceAtLeast(0f)))
                    drawRect(dim, Offset(offsetX, cropT), Size((cropL - offsetX).coerceAtLeast(0f), cropH))
                    drawRect(dim, Offset(cropL + cropW, cropT), Size((offsetX + drawW - (cropL + cropW)).coerceAtLeast(0f), cropH))

                    drawRect(
                        color = Color.White,
                        topLeft = Offset(cropL, cropT),
                        size = Size(cropW, cropH),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                    val handleR = 8.dp.toPx()
                    listOf(
                        Offset(cropL, cropT),
                        Offset(cropL + cropW, cropT),
                        Offset(cropL, cropT + cropH),
                        Offset(cropL + cropW, cropT + cropH)
                    ).forEach { center ->
                        drawCircle(color = Color(0xFFFF9800), radius = handleR, center = center)
                        drawCircle(color = Color.White, radius = handleR * 0.55f, center = center)
                    }
                }
            }

            // Action Controls
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
                ) {
                    Text(
                        "Drag corners to frame the product packaging cleanly, rotate if sideways, then analyze.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = { currentBitmap = rotateBitmapClockwise90(currentBitmap) },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("photo_rotate_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Rotate 90°", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onRetake,
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("photo_retake_button")
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retake", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onPickAnother,
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("photo_gallery_another_button")
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Gallery", maxLines = 1)
                        }
                    }
                    Button(
                        onClick = {
                            val cropped = cropBitmapNormalized(currentBitmap, leftFrac, topFrac, rightFrac, bottomFrac)
                            onAnalyze(cropped)
                        },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("photo_analyze_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Analyze Product", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoRecognitionFastAddSheet(
    payload: ScanResultPayload,
    allProducts: List<Product>,
    onSaveProduct: (Product, IdentifiedProduct, Long) -> Unit,
    onReviewDetails: (Product, IdentifiedProduct, Product?, Long) -> Unit,
    onViewExisting: (Product) -> Unit,
    onRetake: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val idp = payload.identified
    val possibleDuplicate = if (payload.matchKind == ScanMatchKind.POSSIBLE_NAME) payload.matchedProduct else null
    val isHighConfidence = idp.confidence.equals("HIGH", ignoreCase = true) &&
        idp.name.isNotBlank() &&
        possibleDuplicate == null

    var name by remember(payload) { mutableStateOf(idp.name) }
    var brand by remember(payload) { mutableStateOf(idp.brand) }
    var category by remember(payload) { mutableStateOf(idp.category.ifBlank { "General" }) }
    var packSize by remember(payload) {
        mutableStateOf(idp.packSize.ifBlank { idp.variant })
    }
    var unit by remember(payload) { mutableStateOf(idp.unit.ifBlank { "pcs" }) }
    var sku by remember(payload) { mutableStateOf(idp.skuHint) }
    // Never fabricate purchase price, selling price, or initial stock! Leave blank for retailer input.
    var buyPrice by remember(payload) { mutableStateOf("") }
    var sellPrice by remember(payload) { mutableStateOf("") }
    var stock by remember(payload) { mutableStateOf("") }
    var minStock by remember(payload) { mutableStateOf("5") }
    var manualConfirmed by remember(payload) { mutableStateOf(false) }
    var isSaving by remember(payload) { mutableStateOf(false) }

    val liveBarcodeConflict = remember(sku, allProducts) {
        ProductScanMatcher.findByBarcode(allProducts, sku)
    }

    val sellNum = sellPrice.toDoubleOrNull()
    val stockNum = stock.toDoubleOrNull()
    val canOneTapSave = name.isNotBlank() &&
        sellNum != null && sellNum >= 0.0 &&
        stockNum != null && stockNum >= 0.0 &&
        liveBarcodeConflict == null &&
        possibleDuplicate == null &&
        (isHighConfidence || manualConfirmed) &&
        !isSaving

    fun buildCurrentDraft(): Product {
        val mergedVariant = listOf(packSize.trim(), idp.variant.trim())
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" • ")
        return Product(
            name = name.trim(),
            sku = sku.trim(),
            category = category.trim().ifEmpty { "General" },
            brand = brand.trim(),
            variant = mergedVariant.ifBlank { packSize.trim() },
            unit = unit.trim().ifEmpty { "pcs" },
            purchasePrice = buyPrice.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
            sellingPrice = sellNum?.coerceAtLeast(0.0) ?: 0.0,
            mrp = if (idp.estimatedMrp > 0.0) idp.estimatedMrp else (sellNum?.coerceAtLeast(0.0) ?: 0.0),
            gstPercent = idp.gstPercent,
            stockQty = stockNum?.coerceAtLeast(0.0) ?: 0.0,
            minStock = minStock.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 5.0,
            batchNo = idp.batchNo.trim(),
            expiryDate = idp.expiryDate.trim()
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    StatusPill(
                        text = when {
                            possibleDuplicate != null -> "Possible Existing Item"
                            !isHighConfidence -> "Low Confidence — Check Details"
                            !payload.usedAi -> "Smart Cache • High Confidence"
                            else -> "AI Recognized • High Confidence"
                        },
                        containerColor = if (isHighConfidence) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (isHighConfidence) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (isHighConfidence) "One-Photo Product Ready" else "Review Product Details",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(onClick = onRetake) {
                    Text("Retake")
                }
            }

            if (idp.productType.isNotBlank() || idp.manufacturer.isNotBlank() || idp.estimatedMrp > 0.0) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (idp.productType.isNotBlank()) {
                        item {
                            StatusPill(
                                text = idp.productType,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    if (idp.estimatedMrp > 0.0) {
                        item {
                            StatusPill(
                                text = "Printed MRP ${formatInr(idp.estimatedMrp)}",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (idp.manufacturer.isNotBlank()) {
                        item {
                            StatusPill(
                                text = "Mfg: ${idp.manufacturer}",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (possibleDuplicate != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(12.dp)) {
                        Text("Similar Product Already in Inventory", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "${possibleDuplicate.name} (${possibleDuplicate.variant.ifBlank { possibleDuplicate.unit }}) • Stock: ${formatQty(possibleDuplicate.stockQty)} • Sell: ${formatInr(possibleDuplicate.sellingPrice)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onViewExisting(possibleDuplicate) },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Open Existing")
                            }
                            TextButton(
                                onClick = {
                                    onReviewDetails(buildCurrentDraft(), idp, possibleDuplicate, payload.bitmapFingerprint)
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Merge / Compare")
                            }
                        }
                    }
                }
            }

            if (liveBarcodeConflict != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(12.dp)) {
                        Text(
                            "Duplicate Barcode (${sku.trim()})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            "Belongs to \"${liveBarcodeConflict.name}\" (Stock: ${formatQty(liveBarcodeConflict.stockQty)}). Duplicates cannot be saved.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        OutlinedButton(
                            onClick = { onViewExisting(liveBarcodeConflict) },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("View Existing Product")
                        }
                    }
                }
            }

            if (idp.notes.isNotBlank() && !isHighConfidence) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                        Text(idp.notes, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Product Name *") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().testTag("photo_fast_name_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = brand,
                    onValueChange = { brand = it },
                    label = { Text("Brand") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).testTag("photo_fast_brand_input")
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).testTag("photo_fast_category_input")
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = packSize,
                    onValueChange = { packSize = it },
                    label = { Text("Pack Size / Variant") },
                    placeholder = { Text("e.g. 500g, 1L") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).testTag("photo_fast_packsize_input")
                )
                OutlinedTextField(
                    value = sku,
                    onValueChange = { sku = it },
                    label = { Text("Barcode") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).testTag("photo_fast_barcode_input")
                )
            }

            HorizontalDivider()
            Text(
                "Enter store price & stock (never auto-guessed by AI):",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = buyPrice,
                    onValueChange = { buyPrice = it },
                    label = { Text("Purchase ₹") },
                    placeholder = { Text("Blank") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).testTag("photo_fast_buy_input")
                )
                OutlinedTextField(
                    value = sellPrice,
                    onValueChange = { sellPrice = it },
                    label = { Text("Selling ₹ *") },
                    placeholder = { Text("Required") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).testTag("photo_fast_sell_input")
                )
            }

            if (idp.estimatedMrp > 0.0 && sellPrice.isBlank()) {
                FilterChip(
                    selected = false,
                    onClick = { sellPrice = formatQty(idp.estimatedMrp) },
                    label = { Text("Tap to set Selling Price = Printed MRP ₹${formatQty(idp.estimatedMrp)}") },
                    modifier = Modifier.testTag("photo_use_mrp_chip")
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = stock,
                    onValueChange = { stock = it },
                    label = { Text("Initial Stock *") },
                    placeholder = { Text("Required") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).testTag("photo_fast_stock_input")
                )
                OutlinedTextField(
                    value = minStock,
                    onValueChange = { minStock = it },
                    label = { Text("Min Stock") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(0.8f).testTag("photo_fast_min_stock_input")
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("5", "10", "20", "50").forEach { q ->
                    FilterChip(
                        selected = stock == q,
                        onClick = { stock = q },
                        label = { Text(q) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (!isHighConfidence && possibleDuplicate == null) {
                FilterChip(
                    selected = manualConfirmed,
                    onClick = { manualConfirmed = !manualConfirmed },
                    leadingIcon = {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("I verified all recognized details") },
                    modifier = Modifier.testTag("photo_manual_confirm_chip")
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        onReviewDetails(buildCurrentDraft(), idp, possibleDuplicate, payload.bitmapFingerprint)
                    },
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("photo_review_details_button")
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Review Details", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = {
                        if (!isSaving && canOneTapSave) {
                            isSaving = true
                            onSaveProduct(buildCurrentDraft(), idp, payload.bitmapFingerprint)
                        }
                    },
                    enabled = canOneTapSave,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("photo_fast_save_button")
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (isSaving) "Saving…" else "Save Product",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (possibleDuplicate != null) {
                Text(
                    "Possible duplicate detected: tap \"Open Existing\" or \"Review Details\" to merge instead of creating a duplicate.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            } else if (!isHighConfidence && !manualConfirmed) {
                Text(
                    "Low confidence scan: confirm details above or tap \"Review Details\".",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            } else if (sellNum == null || stockNum == null) {
                Text(
                    "Enter Selling ₹ and Initial Stock above to save in one tap.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
