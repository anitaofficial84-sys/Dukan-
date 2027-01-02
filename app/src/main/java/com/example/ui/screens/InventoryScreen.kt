package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.exportProductsToCsv
import com.example.core.formatInr
import com.example.core.ProductScanMatcher
import com.example.core.ScanMatchKind
import com.example.core.formatQty
import com.example.data.IdentifiedProduct
import com.example.data.Product
import com.example.data.RetailOpsSnapshot
import com.example.data.Supplier
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Layers
import com.example.ui.components.CardShape28
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.NumberWheelDialog
import com.example.ui.components.PhotoRecognitionFastAddSheet
import com.example.ui.components.ProductBatchesDialog
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.components.StockAdjustmentAuditDialog
import com.example.ui.components.StockMovementsDialog
import com.example.ui.theme.MonoFamily
import com.example.viewmodel.ScanResultPayload
import com.example.viewmodel.VisionState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(
    products: List<Product>,
    suppliers: List<Supplier>,
    visionState: VisionState,
    retailOps: RetailOpsSnapshot = RetailOpsSnapshot(),
    onLiveBarcodeDetected: (String, Bitmap?) -> Unit = { _, _ -> },
    onIdentifyPhoto: (Bitmap) -> Unit,
    onLearnRecognizedProduct: (Product, IdentifiedProduct?, Long) -> Unit = { _, _, _ -> },
    onCancelScan: () -> Unit = {},
    onRetryScan: () -> Unit = {},
    onResetVision: () -> Unit,
    onSaveProduct: (Product) -> Unit,
    onSaveProductWithSupplier: (Product, String, String) -> Unit = { p, _, _ -> onSaveProduct(p) },
    onBulkImport: (List<Product>) -> Unit,
    onAdjustStock: (Product, Double, Double) -> Unit,
    onAdjustStockWithAudit: (Product, Double, Double, Double, String) -> Unit = { p, n, d, _, _ -> onAdjustStock(p, n, d) },
    onAddStockBatch: (Product, String, String, Double, Double) -> Unit = { _, _, _, _, _ -> },
    onDeleteProduct: (String) -> Unit,
    onShowMessage: (String) -> Unit = {},
    deadStockIds: Set<String> = emptySet(),
    initialFilterRequest: Pair<Int, String>? = null,
    initialActionRequest: Pair<Int, String>? = null,
    onOpenInventoryIntel: () -> Unit = {},
    productPhotoGalleryContent: (@Composable (String) -> Unit)? = null
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("ALL") } // ALL, LOW, EXPIRING, DAMAGED, DEAD_STOCK
    var editingProduct by remember { mutableStateOf<Product?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var showBulkDialog by remember { mutableStateOf(false) }
    var showQuickPack by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var pendingReviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pendingFastAddPayload by remember { mutableStateOf<ScanResultPayload?>(null) }
    var pendingLearnedContext by remember { mutableStateOf<Pair<IdentifiedProduct, Long>?>(null) }
    var scannedFromAi by remember { mutableStateOf(false) }
    var duplicateMatch by remember { mutableStateOf<Product?>(null) }
    var duplicateIsExactBarcode by remember { mutableStateOf(false) }
    var exactBarcodeFoundPayload by remember { mutableStateOf<ScanResultPayload?>(null) }
    var adjustTarget by remember { mutableStateOf<Product?>(null) }
    var auditTarget by remember { mutableStateOf<Pair<Product, String>?>(null) }
    var batchTarget by remember { mutableStateOf<Product?>(null) }
    var movementTarget by remember { mutableStateOf<Product?>(null) }
    var showAllMovements by remember { mutableStateOf(false) }

    LaunchedEffect(initialFilterRequest?.first) {
        val filter = initialFilterRequest?.second
        if (!filter.isNullOrBlank()) {
            filterMode = filter
        }
    }
    var lastHandledActionId by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(initialActionRequest?.first, products) {
        val req = initialActionRequest ?: return@LaunchedEffect
        if (lastHandledActionId == req.first) return@LaunchedEffect
        when {
            req.second == "PHOTO" -> {
                onResetVision()
                pendingReviewBitmap = null
                showScanner = true
                lastHandledActionId = req.first
            }
            req.second == "CSV" -> {
                showBulkDialog = true
                lastHandledActionId = req.first
            }
            req.second.startsWith("OPEN:") -> {
                val targetId = req.second.removePrefix("OPEN:")
                val matched = products.firstOrNull { it.id == targetId }
                if (matched != null) {
                    editingProduct = matched
                    showEditorSheet = true
                    lastHandledActionId = req.first
                }
            }
        }
    }

    val csvExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val csv = exportProductsToCsv(products)
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(csv) }
            }.onSuccess {
                onShowMessage("Exported ${products.size} products to CSV")
            }.onFailure {
                onShowMessage("Failed to export CSV: ${it.localizedMessage ?: "error"}")
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null && visionState !is VisionState.Loading) {
            val rawBitmap = com.example.data.AppPrivateImageStore(context.applicationContext)
                .decodeUriToBitmapSampled(context, uri, maxDimensionPx = 1024)
            if (rawBitmap != null) {
                if (showScanner) {
                    pendingReviewBitmap = rawBitmap
                } else {
                    showScanner = true
                    pendingReviewBitmap = rawBitmap
                }
            } else {
                onShowMessage("Could not read selected image. Please try another photo.")
            }
        }
    }

    LaunchedEffect(visionState) {
        if (visionState is VisionState.Success) {
            val payload = visionState.result
            showScanner = false
            pendingReviewBitmap = null
            when (payload.matchKind) {
                ScanMatchKind.EXACT_BARCODE -> {
                    val existing = payload.matchedProduct
                    if (existing != null) {
                        exactBarcodeFoundPayload = payload
                    }
                    onResetVision()
                }
                ScanMatchKind.POSSIBLE_NAME,
                ScanMatchKind.NEW_PRODUCT -> {
                    pendingFastAddPayload = payload
                    onResetVision()
                }
            }
        }
    }

    val filtered = remember(products, query, filterMode, deadStockIds) {
        val q = query.trim().lowercase()
        val nowMs = System.currentTimeMillis()
        val todayIso = com.example.core.istDateIso(nowMs)
        val fifteenDays = com.example.core.istDateIso(nowMs + com.example.core.SmartDashboardRules.EXPIRY_WARNING_DAYS.toLong() * com.example.core.SmartDashboardRules.ONE_DAY_MS)
        val thirtyDays = com.example.core.istDateIso(nowMs + 30L * com.example.core.SmartDashboardRules.ONE_DAY_MS)
        products.filter { p ->
            val matchQ = q.isEmpty() ||
                p.name.lowercase().contains(q) ||
                p.sku.lowercase().contains(q) ||
                p.brand.lowercase().contains(q) ||
                p.category.lowercase().contains(q)
            val expDate = p.expiryDate.take(10)
            val matchFilter = when (filterMode) {
                "LOW" -> p.stockQty <= p.minStock
                "OUT_OF_STOCK" -> p.stockQty <= 0.001
                "EXPIRING_15" -> p.stockQty > 0.001 && expDate.length >= 10 && expDate in todayIso..fifteenDays
                "EXPIRING" -> p.stockQty > 0.001 && expDate.length >= 10 && expDate <= thirtyDays
                "EXPIRED" -> p.stockQty > 0.001 && expDate.length >= 10 && expDate < todayIso
                "DAMAGED" -> p.damagedQty > 0
                "DEAD_STOCK" -> p.id in deadStockIds
                else -> true
            }
            matchQ && matchFilter
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Inventory",
                                style = MaterialTheme.typography.headlineMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${products.size} products • Batches, FEFO & audit",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = onOpenInventoryIntel,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("inventory_intel_button")
                            ) {
                                Icon(Icons.Default.Insights, contentDescription = "Open Inventory Intelligence", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Intel")
                            }
                            TextButton(
                                onClick = { showAllMovements = true },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("inventory_movements_button")
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Audit (${retailOps.stockMovements.size})")
                            }
                        }
                    }
                    Button(
                        onClick = {
                            onResetVision()
                            pendingReviewBitmap = null
                            showScanner = true
                        },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("add_product_by_photo_button")
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Add Product by Photo",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = { showQuickPack = true },
                            shape = RoundedCornerShape(50.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("quick_pack_button")
                        ) {
                            Icon(Icons.Default.FlashOn, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "Ready List",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onResetVision()
                                pendingReviewBitmap = null
                                showScanner = true
                            },
                            shape = RoundedCornerShape(50.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("photo_identify_button")
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "Barcode",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { showBulkDialog = true },
                            shape = RoundedCornerShape(50.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("bulk_csv_button")
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "CSV",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // AI Vision Status banner
                when (visionState) {
                    is VisionState.Loading -> {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(visionState.message, style = MaterialTheme.typography.bodyMedium)
                                }
                                TextButton(onClick = onCancelScan) {
                                    Text("Cancel")
                                }
                            }
                        }
                    }
                    is VisionState.Error -> {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    visionState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                if (visionState.canRetry) {
                                    TextButton(onClick = onRetryScan) { Text("Retry") }
                                }
                                TextButton(onClick = onResetVision) { Text("Dismiss") }
                            }
                        }
                    }
                    else -> Unit
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search product, SKU, brand, category…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                val nowForChips = remember { System.currentTimeMillis() }
                val todayChipIso = remember(nowForChips) { com.example.core.istDateIso(nowForChips) }
                val fifteenChipIso = remember(nowForChips) {
                    com.example.core.istDateIso(nowForChips + com.example.core.SmartDashboardRules.EXPIRY_WARNING_DAYS.toLong() * com.example.core.SmartDashboardRules.ONE_DAY_MS)
                }
                val lowCount = remember(products) { products.count { it.stockQty <= it.minStock } }
                val outCount = remember(products) { products.count { it.stockQty <= 0.001 } }
                val exp15Count = remember(products, todayChipIso, fifteenChipIso) {
                    products.count { it.stockQty > 0.001 && it.expiryDate.length >= 10 && it.expiryDate.take(10) in todayChipIso..fifteenChipIso }
                }
                val expiredCount = remember(products, todayChipIso) {
                    products.count { it.stockQty > 0.001 && it.expiryDate.length >= 10 && it.expiryDate.take(10) < todayChipIso }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "ALL" to "All (${products.size})",
                        "LOW" to "Low Stock ($lowCount)",
                        "OUT_OF_STOCK" to "Out ($outCount)",
                        "EXPIRING_15" to "Exp ≤15d ($exp15Count)",
                        "EXPIRED" to "Expired ($expiredCount)",
                        "EXPIRING" to "Expiring 30d",
                        "DEAD_STOCK" to "Dead Stock (${deadStockIds.size})",
                        "DAMAGED" to "Damaged"
                    ).forEach { (key, label) ->
                        item(key = key) {
                            FilterChip(
                                selected = filterMode == key,
                                onClick = { filterMode = key },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Inventory2,
                    title = if (products.isEmpty()) "Your catalogue is empty" else "No matching products",
                    description = "Tap Add to pick from 70 top Haryana items with ready prices, or add custom items in seconds.",
                    primaryActionLabel = "Open Haryana List",
                    onPrimaryAction = { showQuickPack = true }
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 148.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filtered, key = { it.id }) { prod ->
                        val isLow = prod.stockQty <= prod.minStock
                        SoftCard(
                            shape = CardShape28,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            prod.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            listOf(prod.brand, prod.variant, prod.category, prod.sku.takeIf { it.isNotBlank() }?.let { "SKU: $it" })
                                                .filterNotNull()
                                                .filter { it.isNotBlank() }
                                                .joinToString(" • "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    StatusPill(
                                        text = "${formatQty(prod.stockQty)} ${prod.unit}",
                                        containerColor = if (isLow) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = if (isLow) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Cost ${formatInr(prod.purchasePrice)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("Sell ${formatInr(prod.sellingPrice)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                    Text("MRP ${formatInr(prod.mrp)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    val margin = prod.sellingPrice - prod.purchasePrice
                                    if (prod.purchasePrice > 0 && margin > 0) {
                                        StatusPill(
                                            text = "+${formatInr(margin)}",
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                val activeBatches = remember(retailOps.stockBatches, prod.id) {
                                    retailOps.stockBatches.filter { it.productId == prod.id && it.qtyRemaining > 0.001 }
                                }
                                val expiredQty = retailOps.expiredQtyByProductId[prod.id] ?: 0.0
                                if (prod.expiryDate.isNotBlank() || activeBatches.isNotEmpty() || expiredQty > 0.0) {
                                    Text(
                                        listOfNotNull(
                                            prod.expiryDate.takeIf { it.isNotBlank() }?.let { "Expiry $it" },
                                            prod.batchNo.takeIf { it.isNotBlank() }?.let { "Batch ${prod.batchNo}" },
                                            activeBatches.takeIf { it.isNotEmpty() }?.let { "${it.size} FEFO lot(s)" },
                                            expiredQty.takeIf { it > 0.0 }?.let { "Exp Loss ${formatQty(it)}" }
                                        ).joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }

                                HorizontalDivider()

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        item(key = "wheel_${prod.id}") {
                                            TextButton(
                                                onClick = { adjustTarget = prod },
                                                modifier = Modifier.testTag("adjust_stock_button")
                                            ) {
                                                Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Wheel")
                                            }
                                        }
                                        item(key = "batches_${prod.id}") {
                                            TextButton(onClick = { batchTarget = prod }) {
                                                Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Batches")
                                            }
                                        }
                                        item(key = "damage_${prod.id}") {
                                            TextButton(onClick = { auditTarget = prod to "DAMAGED" }) {
                                                Icon(Icons.Default.WarningAmber, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                                Spacer(Modifier.width(4.dp))
                                                Text("Dmg/Exp (${formatQty(prod.damagedQty + expiredQty)})")
                                            }
                                        }
                                        item(key = "log_${prod.id}") {
                                            TextButton(onClick = { movementTarget = prod }) {
                                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Log")
                                            }
                                        }
                                    }
                                    Row {
                                        IconButton(onClick = {
                                            editingProduct = prod
                                            showEditorSheet = true
                                        }) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit product", modifier = Modifier.size(20.dp))
                                        }
                                        IconButton(onClick = { onDeleteProduct(prod.id) }) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete product", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showQuickPack = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 112.dp)
                .testTag("add_product_fab")
        ) {
            Icon(Icons.Default.Add, contentDescription = "Add product from Haryana list")
        }
    }

    if (showScanner) {
        LabelScannerDialog(
            products = products,
            visionState = visionState,
            enablePhotoReview = true,
            externalReviewBitmap = pendingReviewBitmap,
            onConsumeExternalReviewBitmap = { pendingReviewBitmap = null },
            onLiveBarcodeDetected = onLiveBarcodeDetected,
            onBitmapCaptured = { bmp -> onIdentifyPhoto(bmp) },
            onPickGallery = {
                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onCancelScan = onCancelScan,
            onRetryScan = onRetryScan,
            onAddManuallyWithBarcode = { code ->
                onResetVision()
                showScanner = false
                pendingReviewBitmap = null
                val existing = ProductScanMatcher.findByBarcode(products, code)
                if (existing != null) {
                    exactBarcodeFoundPayload = ScanResultPayload(
                        identified = ProductScanMatcher.productToIdentified(existing),
                        matchKind = ScanMatchKind.EXACT_BARCODE,
                        matchedProduct = existing,
                        usedAi = false
                    )
                } else {
                    duplicateMatch = null
                    duplicateIsExactBarcode = false
                    scannedFromAi = true
                    editingProduct = Product(sku = code)
                    showEditorSheet = true
                }
            },
            onDismissError = onResetVision,
            onDismiss = {
                onCancelScan()
                pendingReviewBitmap = null
                showScanner = false
            }
        )
    }

    val fastPayload = pendingFastAddPayload
    if (fastPayload != null) {
        PhotoRecognitionFastAddSheet(
            payload = fastPayload,
            allProducts = products,
            onSaveProduct = { draftProduct, identified, fingerprint ->
                onSaveProduct(draftProduct)
                onLearnRecognizedProduct(draftProduct, identified, fingerprint)
                query = ""
                filterMode = "ALL"
                pendingFastAddPayload = null
            },
            onReviewDetails = { draftProduct, identified, possibleDup, fingerprint ->
                pendingFastAddPayload = null
                duplicateMatch = possibleDup
                duplicateIsExactBarcode = false
                scannedFromAi = true
                pendingLearnedContext = identified to fingerprint
                editingProduct = draftProduct
                showEditorSheet = true
            },
            onViewExisting = { existing ->
                pendingFastAddPayload = null
                duplicateMatch = null
                duplicateIsExactBarcode = false
                scannedFromAi = false
                editingProduct = existing
                showEditorSheet = true
            },
            onRetake = {
                pendingFastAddPayload = null
                onResetVision()
                showScanner = true
            },
            onDismiss = {
                pendingFastAddPayload = null
            }
        )
    }

    val foundPayload = exactBarcodeFoundPayload
    val foundExisting = foundPayload?.matchedProduct
    if (foundPayload != null && foundExisting != null) {
        ExistingProductFoundDialog(
            existing = foundExisting,
            scannedInfo = foundPayload.identified,
            usedAi = foundPayload.usedAi,
            onViewEdit = {
                exactBarcodeFoundPayload = null
                duplicateMatch = null
                duplicateIsExactBarcode = false
                scannedFromAi = false
                editingProduct = foundExisting
                showEditorSheet = true
            },
            onUpdateStockAndLabel = {
                exactBarcodeFoundPayload = null
                duplicateMatch = foundExisting
                duplicateIsExactBarcode = true
                scannedFromAi = true
                editingProduct = foundExisting.copy(stockQty = 0.0)
                showEditorSheet = true
            },
            onScanAgain = {
                exactBarcodeFoundPayload = null
                onResetVision()
                showScanner = true
            },
            onDismiss = {
                exactBarcodeFoundPayload = null
            }
        )
    }

    if (showEditorSheet && editingProduct != null) {
        ProductEditorSheet(
            initial = editingProduct!!,
            allProducts = products,
            suppliers = suppliers,
            isFromScan = scannedFromAi,
            duplicateMatch = duplicateMatch,
            duplicateIsExactBarcode = duplicateIsExactBarcode,
            productPhotoGalleryContent = productPhotoGalleryContent,
            onSwitchToExisting = { existing ->
                duplicateMatch = null
                duplicateIsExactBarcode = false
                scannedFromAi = false
                editingProduct = existing
            },
            onDismiss = {
                showEditorSheet = false
                scannedFromAi = false
                duplicateMatch = null
                duplicateIsExactBarcode = false
                pendingLearnedContext = null
            },
            onSave = { prod, newSupName, newSupPhone ->
                onSaveProductWithSupplier(prod, newSupName, newSupPhone)
                pendingLearnedContext?.let { (id, fp) ->
                    onLearnRecognizedProduct(prod, id, fp)
                }
                query = ""
                showEditorSheet = false
                scannedFromAi = false
                duplicateMatch = null
                duplicateIsExactBarcode = false
                pendingLearnedContext = null
            },
            onUpdateDuplicate = if (duplicateMatch != null) {
                { updated, newSupName, newSupPhone ->
                    onSaveProductWithSupplier(updated, newSupName, newSupPhone)
                    pendingLearnedContext?.let { (id, fp) ->
                        onLearnRecognizedProduct(updated, id, fp)
                    }
                    query = ""
                    showEditorSheet = false
                    scannedFromAi = false
                    duplicateMatch = null
                    duplicateIsExactBarcode = false
                    pendingLearnedContext = null
                }
            } else null,
            onSaveAndNext = if (editingProduct!!.id.isBlank() && duplicateMatch == null) {
                { product, newSupName, newSupPhone ->
                    onSaveProductWithSupplier(product, newSupName, newSupPhone)
                    pendingLearnedContext?.let { (id, fp) ->
                        onLearnRecognizedProduct(product, id, fp)
                    }
                }
            } else null
        )
    }

    if (showQuickPack) {
        QuickPackSheet(
            existingProductNames = remember(products) { products.map { it.name }.toSet() },
            onDismiss = { showQuickPack = false },
            onAddItems = { items ->
                onBulkImport(items)
                showQuickPack = false
            },
            onCustomItem = { prefillName ->
                showQuickPack = false
                scannedFromAi = false
                duplicateMatch = null
                duplicateIsExactBarcode = false
                editingProduct = Product(name = prefillName)
                showEditorSheet = true
            }
        )
    }

    if (showBulkDialog) {
        BulkCsvImportDialog(
            canExport = products.isNotEmpty(),
            onExportCsv = {
                showBulkDialog = false
                csvExporter.launch("dukan_inventory_${System.currentTimeMillis() / 1000}.csv")
            },
            onDismiss = { showBulkDialog = false },
            onImport = { list ->
                onBulkImport(list)
                showBulkDialog = false
            }
        )
    }

    if (adjustTarget != null) {
        val p = adjustTarget!!
        NumberWheelDialog(
            title = "Adjust Stock",
            subtitle = p.name,
            initialValue = p.stockQty.toInt(),
            minValue = 0,
            maxValue = 1000,
            unitLabel = p.unit,
            onDismiss = { adjustTarget = null },
            onConfirm = { newQty ->
                onAdjustStockWithAudit(p, newQty.toDouble(), 0.0, 0.0, "Number wheel adjustment")
                adjustTarget = null
            }
        )
    }

    if (auditTarget != null) {
        val (p, initialMode) = auditTarget!!
        StockAdjustmentAuditDialog(
            product = p,
            initialMode = initialMode,
            expiredCountForProduct = retailOps.expiredQtyByProductId[p.id] ?: 0.0,
            onDismiss = { auditTarget = null },
            onConfirm = { newStock, addDmg, addExp, reason ->
                onAdjustStockWithAudit(p, newStock, addDmg, addExp, reason)
                auditTarget = null
            }
        )
    }

    if (batchTarget != null) {
        val liveProd = products.firstOrNull { it.id == batchTarget!!.id } ?: batchTarget!!
        ProductBatchesDialog(
            product = liveProd,
            batches = retailOps.stockBatches,
            onDismiss = { batchTarget = null },
            onAddBatch = { batchNo, expiryDate, qty, cost ->
                onAddStockBatch(liveProd, batchNo, expiryDate, qty, cost)
            }
        )
    }

    if (movementTarget != null) {
        StockMovementsDialog(
            movements = retailOps.stockMovements,
            filterProductId = movementTarget!!.id,
            filterProductName = movementTarget!!.name,
            onDismiss = { movementTarget = null }
        )
    }

    if (showAllMovements) {
        StockMovementsDialog(
            movements = retailOps.stockMovements,
            onDismiss = { showAllMovements = false }
        )
    }
}

@Composable
private fun ExistingProductFoundDialog(
    existing: Product,
    scannedInfo: com.example.data.IdentifiedProduct,
    usedAi: Boolean,
    onViewEdit: () -> Unit,
    onUpdateStockAndLabel: () -> Unit,
    onScanAgain: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(
                    text = if (usedAi) "Barcode Match Found" else "Instant Local Match",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary
                )
                Text(
                    existing.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Already in your inventory. Existing stock, prices, and history are preserved.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        if (existing.sku.isNotBlank()) {
                            Text(
                                "Barcode: ${existing.sku}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            "Current Stock: ${formatQty(existing.stockQty)} ${existing.unit} (Min: ${formatQty(existing.minStock)})",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Cost ${formatInr(existing.purchasePrice)} • Sell ${formatInr(existing.sellingPrice)} • MRP ${formatInr(existing.mrp)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (existing.expiryDate.isNotBlank() || existing.batchNo.isNotBlank()) {
                            Text(
                                listOfNotNull(
                                    existing.expiryDate.takeIf { it.isNotBlank() }?.let { "Exp $it" },
                                    existing.batchNo.takeIf { it.isNotBlank() }?.let { "Batch $it" }
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (existing.priceHistory.isNotEmpty()) {
                            Text(
                                "History (${existing.priceHistory.size}): ${existing.priceHistory.first().replace("|", " • ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (usedAi && (scannedInfo.expiryDate.isNotBlank() || scannedInfo.estimatedMrp > 0)) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                "Label read: " + listOfNotNull(
                                    scannedInfo.estimatedMrp.takeIf { it > 0 }?.let { "MRP ${formatInr(it)}" },
                                    scannedInfo.expiryDate.takeIf { it.isNotBlank() }?.let { "Exp $it" }
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onViewEdit,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("existing_match_view_button")
                    ) {
                        Text("View / Edit", maxLines = 1)
                    }
                    Button(
                        onClick = onUpdateStockAndLabel,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .weight(1.2f)
                            .heightIn(min = 48.dp)
                            .testTag("existing_match_update_button")
                    ) {
                        Text("Add Stock / Update", maxLines = 1)
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(onClick = onScanAgain) {
                        Text("Scan Another")
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Close")
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProductEditorSheet(
    initial: Product,
    allProducts: List<Product> = emptyList(),
    suppliers: List<Supplier>,
    isFromScan: Boolean = false,
    duplicateMatch: Product? = null,
    duplicateIsExactBarcode: Boolean = false,
    onSwitchToExisting: (Product) -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (Product, String, String) -> Unit,
    onUpdateDuplicate: ((Product, String, String) -> Unit)? = null,
    onSaveAndNext: ((Product, String, String) -> Unit)? = null,
    productPhotoGalleryContent: (@Composable (String) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isNew = initial.id.isBlank()
    val hasAdvancedValues = remember(initial) {
        !isNew && (
            initial.sku.isNotBlank() ||
                initial.brand.isNotBlank() ||
                initial.variant.isNotBlank() ||
                initial.batchNo.isNotBlank() ||
                initial.expiryDate.isNotBlank() ||
                initial.gstPercent > 0 ||
                initial.publishedOnline
            )
    }

    var name by remember(initial) { mutableStateOf(initial.name) }
    var sku by remember(initial) { mutableStateOf(initial.sku) }
    var category by remember(initial) { mutableStateOf(initial.category) }
    var brand by remember(initial) { mutableStateOf(initial.brand) }
    var variant by remember(initial) { mutableStateOf(initial.variant) }
    var unit by remember(initial) { mutableStateOf(initial.unit.ifBlank { "pcs" }) }
    var buyPrice by remember(initial) { mutableStateOf(if (initial.purchasePrice > 0) initial.purchasePrice.toString() else "") }
    var sellPrice by remember(initial) { mutableStateOf(if (initial.sellingPrice > 0) initial.sellingPrice.toString() else "") }
    var mrp by remember(initial) { mutableStateOf(if (initial.mrp > 0) initial.mrp.toString() else "") }
    var gst by remember(initial) { mutableStateOf(initial.gstPercent.toInt().toString()) }
    var stock by remember(initial) { mutableStateOf(if (initial.stockQty > 0) formatQty(initial.stockQty) else "") }
    var minStock by remember(initial) { mutableStateOf(formatQty(initial.minStock)) }
    var batch by remember(initial) { mutableStateOf(initial.batchNo) }
    var expiry by remember(initial) { mutableStateOf(initial.expiryDate) }
    var online by remember(initial) { mutableStateOf(initial.publishedOnline) }
    var showMoreDetails by remember(initial) { mutableStateOf(hasAdvancedValues || isFromScan) }
    var showWheelStock by remember { mutableStateOf(false) }
    var selectedSupplierId by remember(initial) { mutableStateOf(initial.supplierId) }
    var selectedSupplierName by remember(initial) { mutableStateOf(initial.supplierName) }
    var addingNewSupplier by remember(initial) { mutableStateOf(false) }
    var newSupplierName by remember(initial) { mutableStateOf("") }
    var newSupplierPhone by remember(initial) { mutableStateOf("") }
    var lastSavedName by remember { mutableStateOf<String?>(null) }
    var savedCount by remember { mutableStateOf(0) }
    var isSubmitting by remember(initial) { mutableStateOf(false) }

    val sellPriceValue = sellPrice.toDoubleOrNull()
    val costPriceValue = buyPrice.toDoubleOrNull() ?: 0.0
    val liveBarcodeConflict = remember(sku, allProducts, initial.id, duplicateMatch?.id) {
        val excludeId = duplicateMatch?.id?.takeIf { it.isNotBlank() } ?: initial.id
        ProductScanMatcher.hasDuplicateBarcodeConflict(allProducts, sku, excludeId)
    }
    val canSave = name.isNotBlank() && sellPrice.isNotBlank() && (sellPriceValue ?: -1.0) >= 0.0 && !isSubmitting
    val canCreateWithoutDuplicateBarcode = canSave && liveBarcodeConflict == null && !duplicateIsExactBarcode
    val liveMargin = if (sellPriceValue != null && costPriceValue > 0.0 && sellPriceValue > 0.0) {
        sellPriceValue - costPriceValue
    } else null
    val liveMarginPct = if (liveMargin != null && sellPriceValue != null && sellPriceValue > 0.0) {
        ((liveMargin / sellPriceValue) * 100.0).toInt()
    } else null

    fun buildProduct(): Product {
        val sup = suppliers.firstOrNull { it.id == selectedSupplierId }
        val resolvedSell = sellPrice.toDoubleOrNull() ?: 0.0
        return initial.copy(
            name = name.trim(),
            sku = sku.trim(),
            category = category.trim().ifEmpty { "General" },
            brand = brand.trim(),
            variant = variant.trim(),
            unit = unit.trim().ifEmpty { "pcs" },
            purchasePrice = buyPrice.toDoubleOrNull() ?: 0.0,
            sellingPrice = resolvedSell,
            mrp = mrp.toDoubleOrNull() ?: resolvedSell,
            gstPercent = (gst.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0),
            stockQty = stock.toDoubleOrNull() ?: 0.0,
            minStock = minStock.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 5.0,
            batchNo = batch.trim(),
            expiryDate = expiry.trim(),
            supplierId = if (addingNewSupplier) "" else (sup?.id ?: selectedSupplierId),
            supplierName = if (addingNewSupplier) newSupplierName.trim() else (sup?.name ?: selectedSupplierName),
            publishedOnline = online
        )
    }

    fun pendingSupplierName(): String = if (addingNewSupplier) newSupplierName.trim() else ""
    fun pendingSupplierPhone(): String = if (addingNewSupplier) newSupplierPhone.trim() else ""

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                    Text(
                        when {
                            isFromScan -> "Confirm Scanned Item"
                            isNew -> "Quick Add Item"
                            else -> "Edit Product"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        when {
                            isFromScan -> "Check detected details, add Cost & Qty."
                            isNew -> "Name, Sell Price, Cost & Stock. Rest is optional."
                            else -> "Update price, cost, stock or item details."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (savedCount > 0) {
                    StatusPill(
                        text = "$savedCount added",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (isFromScan && (sku.isNotBlank() || mrp.isNotBlank() || expiry.isNotBlank() || batch.isNotBlank())) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (sku.isNotBlank()) {
                        item {
                            StatusPill(
                                text = "SKU $sku",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (mrp.isNotBlank()) {
                        item {
                            StatusPill(
                                text = "MRP ₹$mrp",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (expiry.isNotBlank()) {
                        item {
                            StatusPill(
                                text = "Exp $expiry",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    if (batch.isNotBlank()) {
                        item {
                            StatusPill(
                                text = "Batch $batch",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary
                            )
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
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Text(
                            "Duplicate Barcode Detected",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            "Barcode \"${sku.trim()}\" already belongs to \"${liveBarcodeConflict.name}\" (Stock: ${formatQty(liveBarcodeConflict.stockQty)} ${liveBarcodeConflict.unit}).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        OutlinedButton(
                            onClick = { onSwitchToExisting(liveBarcodeConflict) },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("View / Edit Existing")
                        }
                    }
                }
            } else if (duplicateMatch != null && onUpdateDuplicate != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Text(
                            if (duplicateIsExactBarcode) "Update Existing Product (Barcode Match)" else "Possible Match in Inventory",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            "${duplicateMatch.name} • Stock: ${formatQty(duplicateMatch.stockQty)} ${duplicateMatch.unit}" +
                                " • Cost: ${formatInr(duplicateMatch.purchasePrice)} • Sell: ${formatInr(duplicateMatch.sellingPrice)}" +
                                if (duplicateMatch.expiryDate.isNotBlank()) " • Exp: ${duplicateMatch.expiryDate}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            if (duplicateIsExactBarcode) {
                                "Existing prices & history are preserved. Enter +Qty to add stock and tap \"Update Existing\"."
                            } else {
                                "Matched by name only. Tap \"Update Existing\" to merge, or \"Save New\" if it is a different item."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            if (lastSavedName != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            "Saved \"$lastSavedName\"! Add next item",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Item Name *") },
                placeholder = { Text("e.g. Parle-G, Sugar, Lux Soap") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("product_name_input")
            )

            productPhotoGalleryContent?.invoke(initial.id)

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = sellPrice,
                    onValueChange = { sellPrice = it },
                    label = { Text("Sell ₹ *") },
                    placeholder = { Text("0") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("product_sell_input")
                )
                OutlinedTextField(
                    value = buyPrice,
                    onValueChange = { buyPrice = it },
                    label = { Text("Cost ₹") },
                    placeholder = { Text("0") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("product_buy_input")
                )
                OutlinedTextField(
                    value = stock,
                    onValueChange = { stock = it },
                    label = { Text(if (duplicateMatch != null) "+Qty" else "Stock") },
                    placeholder = { Text("0") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(0.9f)
                        .testTag("product_stock_input")
                )
            }

            if (liveMargin != null && liveMarginPct != null) {
                StatusPill(
                    text = if (liveMargin >= 0) {
                        "Profit ${formatInr(liveMargin)} / $unit ($liveMarginPct%)"
                    } else {
                        "Loss ${formatInr(-liveMargin)} / $unit"
                    },
                    containerColor = if (liveMargin >= 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                    contentColor = if (liveMargin >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Unit",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("pcs", "kg", "pkt", "L", "box").forEach { option ->
                        item {
                            FilterChip(
                                selected = unit.equals(option, ignoreCase = true),
                                onClick = { unit = option },
                                label = { Text(option) }
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (duplicateMatch != null) "Quick Add Qty" else "Quick Stock",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf("5", "10", "20", "50").forEach { qty ->
                        FilterChip(
                            selected = stock == qty,
                            onClick = { stock = qty },
                            label = { Text(qty) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Minimum stock (default 5) + Optional Supplier picker / inline creator
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = minStock,
                        onValueChange = { minStock = it },
                        label = { Text("Minimum Stock") },
                        placeholder = { Text("5") },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("product_min_stock_input")
                    )
                    Text(
                        text = "Auto-adds to Order List when stock ≤ minimum",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1.3f)
                    )
                }

                Text(
                    "Supplier (Optional)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = !addingNewSupplier && selectedSupplierId.isBlank() && selectedSupplierName.isBlank(),
                            onClick = {
                                addingNewSupplier = false
                                selectedSupplierId = ""
                                selectedSupplierName = ""
                            },
                            label = { Text("None") }
                        )
                    }
                    items(suppliers, key = { it.id }) { sup ->
                        FilterChip(
                            selected = !addingNewSupplier && selectedSupplierId == sup.id,
                            onClick = {
                                addingNewSupplier = false
                                selectedSupplierId = sup.id
                                selectedSupplierName = sup.name
                            },
                            label = { Text(sup.name, maxLines = 1) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = addingNewSupplier,
                            onClick = {
                                addingNewSupplier = true
                                selectedSupplierId = ""
                                selectedSupplierName = ""
                            },
                            label = { Text("+ New") }
                        )
                    }
                }
                AnimatedVisibility(visible = addingNewSupplier) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = newSupplierName,
                            onValueChange = { newSupplierName = it },
                            label = { Text("Supplier Name") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("product_new_supplier_name_input")
                        )
                        OutlinedTextField(
                            value = newSupplierPhone,
                            onValueChange = { newSupplierPhone = it },
                            label = { Text("WhatsApp #") },
                            placeholder = { Text("10 digit") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("product_new_supplier_phone_input")
                        )
                    }
                }
            }

            Surface(
                onClick = { showMoreDetails = !showMoreDetails },
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("more_details_toggle")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "More Details (Optional)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "MRP, GST, barcode, brand, batch, expiry",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (showMoreDetails) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (showMoreDetails) "Hide more details" else "Show more details",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            AnimatedVisibility(visible = showMoreDetails) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = mrp,
                            onValueChange = { mrp = it },
                            label = { Text("MRP ₹") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = gst,
                            onValueChange = { gst = it },
                            label = { Text("GST %") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = sku,
                            onValueChange = { sku = it },
                            label = { Text("Barcode / SKU") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = category,
                            onValueChange = { category = it },
                            label = { Text("Category") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = brand,
                            onValueChange = { brand = it },
                            label = { Text("Brand") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = variant,
                            onValueChange = { variant = it },
                            label = { Text("Size / Colour") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = batch,
                            onValueChange = { batch = it },
                            label = { Text("Batch No") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = expiry,
                            onValueChange = { expiry = it },
                            label = { Text("Expiry YYYY-MM-DD") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1.2f)
                        )
                    }
                    TextButton(onClick = { showWheelStock = true }) {
                        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Use Number Wheel for Stock Qty")
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Show in Mini Online Store", style = MaterialTheme.typography.bodyLarge)
                        Switch(checked = online, onCheckedChange = { online = it })
                    }

                    if (initial.priceHistory.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Price History", style = MaterialTheme.typography.titleSmall)
                        initial.priceHistory.take(4).forEach { row ->
                            Text(
                                row.replace("|", " • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            if (duplicateMatch != null && onUpdateDuplicate != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (duplicateIsExactBarcode) {
                        OutlinedButton(
                            onClick = { onSwitchToExisting(duplicateMatch) },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("view_existing_product_button")
                        ) {
                            Text("View Existing", fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                if (!isSubmitting) {
                                    isSubmitting = true
                                    onSave(buildProduct(), pendingSupplierName(), pendingSupplierPhone())
                                }
                            },
                            enabled = canCreateWithoutDuplicateBarcode,
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("save_as_new_product_button")
                        ) {
                            Text("Save New", fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    Button(
                        onClick = {
                            if (!isSubmitting) {
                                isSubmitting = true
                                val updated = ProductScanMatcher.mergeUpdateSafely(
                                    existing = duplicateMatch,
                                    addStockQty = stock.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                                    editedPurchasePrice = buyPrice.toDoubleOrNull(),
                                    editedSellingPrice = sellPrice.toDoubleOrNull(),
                                    editedMrp = mrp.toDoubleOrNull(),
                                    editedMinStock = minStock.toDoubleOrNull(),
                                    editedSku = sku,
                                    editedExpiry = expiry,
                                    editedBatch = batch,
                                    editedSupplierId = if (addingNewSupplier) "" else selectedSupplierId,
                                    editedSupplierName = if (addingNewSupplier) "" else selectedSupplierName
                                )
                                onUpdateDuplicate(
                                    updated,
                                    pendingSupplierName(),
                                    pendingSupplierPhone()
                                )
                            }
                        },
                        enabled = liveBarcodeConflict == null && !isSubmitting,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(52.dp)
                            .testTag("update_duplicate_product_button")
                    ) {
                        Text(if (isSubmitting) "Updating…" else "Update Existing", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isNew && onSaveAndNext != null) {
                        OutlinedButton(
                            onClick = {
                                val built = buildProduct()
                                onSaveAndNext(built, pendingSupplierName(), pendingSupplierPhone())
                                lastSavedName = built.name
                                savedCount += 1
                                // Keep chosen unit, category & supplier for rapid batch entry
                                name = ""
                                sellPrice = ""
                                stock = ""
                                sku = ""
                                buyPrice = ""
                                mrp = ""
                                batch = ""
                                expiry = ""
                            },
                            enabled = canCreateWithoutDuplicateBarcode,
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("save_and_next_product_button")
                        ) {
                            Text(
                                "Save & Next",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (!isSubmitting) {
                                isSubmitting = true
                                onSave(buildProduct(), pendingSupplierName(), pendingSupplierPhone())
                            }
                        },
                        enabled = canCreateWithoutDuplicateBarcode,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("save_product_button")
                    ) {
                        Text(
                            when {
                                isSubmitting -> "Saving…"
                                isNew -> "Save"
                                else -> "Update Product"
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (showWheelStock) {
        NumberWheelDialog(
            title = "Stock Quantity",
            initialValue = stock.toDoubleOrNull()?.toInt() ?: 0,
            minValue = 0,
            maxValue = 1000,
            unitLabel = unit.ifBlank { "pcs" },
            onDismiss = { showWheelStock = false },
            onConfirm = {
                stock = it.toString()
                showWheelStock = false
            }
        )
    }
}

@Composable
private fun BulkCsvImportDialog(
    canExport: Boolean,
    onExportCsv: () -> Unit,
    onDismiss: () -> Unit,
    onImport: (List<Product>) -> Unit
) {
    val context = LocalContext.current
    var csvText by remember { mutableStateOf("") }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { content ->
                csvText = content
            }
        }
    }

    val parsed = remember(csvText) {
        csvText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.lowercase().startsWith("name,") }
            .mapNotNull { line ->
                val cols = line.split(",").map { it.trim().removeSurrounding("\"") }
                if (cols.isEmpty() || cols[0].isBlank()) return@mapNotNull null
                val sell = cols.getOrNull(4)?.toDoubleOrNull() ?: 0.0
                Product(
                    name = cols[0],
                    sku = cols.getOrNull(1).orEmpty(),
                    category = cols.getOrNull(2).orEmpty().ifEmpty { "General" },
                    purchasePrice = cols.getOrNull(3)?.toDoubleOrNull() ?: 0.0,
                    sellingPrice = sell,
                    mrp = cols.getOrNull(5)?.toDoubleOrNull() ?: sell,
                    gstPercent = cols.getOrNull(6)?.toDoubleOrNull() ?: 0.0,
                    stockQty = cols.getOrNull(7)?.toDoubleOrNull() ?: 0.0,
                    unit = cols.getOrNull(8).orEmpty().ifEmpty { "pcs" }
                )
            }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("CSV Import & Export") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Format: name, sku, category, buyPrice, sellPrice, mrp, gst%, stock, unit. Duplicate barcodes are automatically skipped.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel")) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import File", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onExportCsv,
                        enabled = canExport,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("export_csv_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Export CSV", maxLines = 1)
                    }
                }
                OutlinedTextField(
                    value = csvText,
                    onValueChange = { csvText = it },
                    placeholder = { Text("Tata Salt 1kg,8904043901015,Grocery,22,26,28,0,40,pkt\nParle-G 80g,8901719110016,Snacks,4.2,5,5,18,120,pkt") },
                    minLines = 4,
                    maxLines = 7,
                    textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "${parsed.size} valid row(s) ready to import",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(parsed) },
                enabled = parsed.isNotEmpty()
            ) {
                Text("Import ${parsed.size}")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
