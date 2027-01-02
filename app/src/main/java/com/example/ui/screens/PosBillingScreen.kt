package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.PendingCreditCheckoutDraft
import com.example.core.ProductScanMatcher
import com.example.core.formatDateShort
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.core.roundTwo
import com.example.data.Bill
import com.example.data.CartItem
import com.example.data.Customer
import com.example.data.DiscountCoupon
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.Product
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopSettings
import com.example.ui.components.CardShape28
import com.example.ui.components.DailyClosingReportDialog
import com.example.ui.components.DuePeriodSelector
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.LinePriceEditDialog
import com.example.ui.components.NumberWheelDialog
import com.example.ui.components.RefundRecordsDialog
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.components.softCardShadow
import com.example.ui.theme.MonoFamily
import com.example.viewmodel.VisionState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosBillingScreen(
    products: List<Product>,
    customers: List<Customer>,
    bills: List<Bill>,
    cart: List<CartItem>,
    selectedCustomer: Customer?,
    shop: ShopSettings = ShopSettings(),
    ledger: List<LedgerEntry> = emptyList(),
    expenses: List<Expense> = emptyList(),
    retailOps: RetailOpsSnapshot = RetailOpsSnapshot(),
    isCheckingOut: Boolean = false,
    onAddToCart: (Product, Double) -> Unit,
    onSetCartQty: (String, Double) -> Unit,
    onSetCartPrice: (String, Double) -> Unit = { _, _ -> },
    onSelectCustomer: (Customer?) -> Unit,
    onCreateCustomerInline: (Customer, (Customer) -> Unit) -> Unit = { _, _ -> },
    onCheckout: (
        paymentMode: String,
        discount: Double,
        paidAmount: Double,
        notes: String,
        dueDays: Int,
        splitCash: Double,
        splitUpi: Double,
        couponCode: String,
        couponDiscount: Double,
        pointsRedeemed: Int,
        paymentReference: String,
        partialPaidMode: String
    ) -> Unit,
    onOpenBill: (Bill) -> Unit,
    onGoToInventory: () -> Unit,
    pendingDetectedCount: Int = 0,
    onOpenPaisaMila: () -> Unit = {},
    onReviewDetectedPayments: () -> Unit = {},
    onOpenPhotoSell: () -> Unit = {},
    onOpenSinchan: () -> Unit = {},
    onBuildCreditDraft: ((
        paymentMode: String,
        discount: Double,
        paidAmount: Double,
        notes: String,
        dueDays: Int,
        splitCash: Double,
        splitUpi: Double,
        couponCode: String,
        couponDiscount: Double,
        pointsRedeemed: Int,
        paymentReference: String,
        partialPaidMode: String
    ) -> PendingCreditCheckoutDraft?)? = null,
    onRequestCreditVerification: ((PendingCreditCheckoutDraft) -> Unit)? = null,
    onShowMessage: (String) -> Unit = {}
) {
    var tab by remember { mutableIntStateOf(0) } // 0 = New Bill, 1 = Bills & Returns
    var query by remember { mutableStateOf("") }
    var billFilter by remember { mutableStateOf("ALL") } // ALL, RETURNS, CREDIT
    var showCartSheet by remember { mutableStateOf(false) }
    var wheelProduct by remember { mutableStateOf<Product?>(null) }
    var priceEditLine by remember { mutableStateOf<CartItem?>(null) }
    var showBarcodeScanner by remember { mutableStateOf(false) }
    var showClosingReport by remember { mutableStateOf(false) }
    var showRefundsDialog by remember { mutableStateOf(false) }
    var scanFeedbackError by remember { mutableStateOf<VisionState>(VisionState.Idle) }

    val filteredProducts = remember(products, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) products
        else products.filter {
            it.name.lowercase().contains(q) ||
                it.sku.lowercase().contains(q) ||
                it.brand.lowercase().contains(q) ||
                it.category.lowercase().contains(q)
        }
    }

    val filteredBills = remember(bills, billFilter) {
        when (billFilter) {
            "RETURNS" -> bills.filter { it.status == "RETURNED" || it.status == "EXCHANGED" }
            "CREDIT" -> bills.filter { it.dueAmount > 0.01 }
            else -> bills
        }
    }

    val cartSubtotal = remember(cart) { roundTwo(cart.sumOf { it.effectiveSellingPrice * it.qty }) }
    val cartTax = remember(cart) { roundTwo(cart.sumOf { (it.effectiveSellingPrice * it.qty) * (it.product.gstPercent / 100.0) }) }
    val cartItemsCount = remember(cart) { cart.sumOf { it.qty.toInt().coerceAtLeast(1) } }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar + Segmented Mode
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("POS Billing", style = MaterialTheme.typography.headlineMedium)
                    OutlinedButton(
                        onClick = onOpenPaisaMila,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("pos_paisa_mila_button")
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Paisa Mila", maxLines = 1)
                    }
                }
                if (pendingDetectedCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onReviewDetectedPayments)
                            .testTag("pos_detected_upi_banner")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "$pendingDetectedCount Google Pay alert(s) pending review — Tap to confirm",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Review",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        modifier = Modifier.testTag("pos_tab_new")
                    ) { Text("Quick Bill") }
                    SegmentedButton(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        modifier = Modifier.testTag("pos_tab_bills")
                    ) { Text("Bills & Returns (${bills.size})") }
                }
            }

            if (tab == 0) {
                // Search / Barcode quick entry + Camera Barcode Button
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search name or scan barcode…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                scanFeedbackError = VisionState.Idle
                                showBarcodeScanner = true
                            },
                            modifier = Modifier.testTag("pos_scan_barcode_button")
                        ) {
                            Icon(
                                Icons.Default.QrCodeScanner,
                                contentDescription = "Scan barcode to add to bill",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            val match = ProductScanMatcher.findByBarcode(products, query)
                                ?: filteredProducts.singleOrNull()
                            if (match != null) {
                                onAddToCart(match, 1.0)
                                onShowMessage("Added ${match.name}")
                                query = ""
                            }
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("pos_search_input")
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenPhotoSell,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("pos_photo_sell_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Photo Sell", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenSinchan,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("pos_sinchan_voice_button")
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sinchan", maxLines = 1)
                    }
                }
                Spacer(Modifier.height(10.dp))

                if (products.isEmpty()) {
                    EmptyStatePanel(
                        icon = Icons.Default.ShoppingCart,
                        title = "Add products to start billing",
                        description = "Once items are in Inventory, tap any product card for instant one-tap billing with GST and thermal receipts.",
                        primaryActionLabel = "Go to Inventory",
                        onPrimaryAction = onGoToInventory
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 152.dp),
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = 4.dp,
                            bottom = if (cart.isNotEmpty()) 200.dp else 132.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredProducts, key = { it.id }) { product ->
                            val inCartLine = cart.firstOrNull { it.product.id == product.id }
                            val inCartQty = inCartLine?.qty ?: 0.0
                            SoftCard(
                                containerColor = if (inCartQty > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                shape = CardShape28,
                                shadowElevation = if (inCartQty > 0) 6.dp else 10.dp,
                                onClick = { onAddToCart(product, 1.0) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(14.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        StatusPill(
                                            text = if (product.stockQty <= product.minStock) "Low ${formatQty(product.stockQty)}" else "${formatQty(product.stockQty)} ${product.unit}",
                                            containerColor = if (product.stockQty <= product.minStock) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                            contentColor = if (product.stockQty <= product.minStock) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (inCartQty > 0) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary,
                                                shape = CircleShape,
                                                modifier = Modifier
                                                    .clickable { wheelProduct = product }
                                            ) {
                                                Text(
                                                    text = formatQty(inCartQty),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = product.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (product.variant.isNotBlank() || product.brand.isNotBlank()) {
                                        Text(
                                            text = listOf(product.brand, product.variant).filter { it.isNotBlank() }.joinToString(" • "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = formatInr(inCartLine?.effectiveSellingPrice ?: product.sellingPrice),
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = if (product.gstPercent > 0) "GST ${product.gstPercent.toInt()}%" else "No GST",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Bills, Refunds & Daily Closing Report header
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { showClosingReport = true },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("daily_closing_report_button")
                        ) {
                            Icon(Icons.Default.Assessment, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Closing Report", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { showRefundsDialog = true },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("refund_log_button")
                        ) {
                            Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Refunds (${retailOps.refundRecords.size})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("ALL" to "All", "RETURNS" to "Returns/Exch", "CREDIT" to "With Due").forEach { (key, label) ->
                            FilterChip(
                                selected = billFilter == key,
                                onClick = { billFilter = key },
                                label = { Text(label) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))

                if (filteredBills.isEmpty()) {
                    EmptyStatePanel(
                        icon = Icons.Default.ReceiptLong,
                        title = if (bills.isEmpty()) "No bills yet" else "No matching bills",
                        description = "Completed bills, returns, and exchanges appear here with one-tap thermal receipt and WhatsApp sharing."
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 132.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(filteredBills, key = { it.id }) { bill ->
                            SoftCard(
                                shape = CardShape28,
                                onClick = { onOpenBill(bill) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.padding(16.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "${bill.billNumber} • ${bill.customerName}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "${formatDateShort(bill.createdAt)} • ${bill.itemCount} items • ${bill.paymentMode}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            "Profit: ${formatInr(bill.grossProfit)}" + if (bill.dueAmount > 0.01) " • Due ${formatInr(bill.dueAmount)}" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            formatInr(bill.totalAmount),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        StatusPill(
                                            text = bill.status.replace("_", " "),
                                            containerColor = when (bill.status) {
                                                "RETURNED" -> MaterialTheme.colorScheme.errorContainer
                                                "EXCHANGED" -> MaterialTheme.colorScheme.tertiaryContainer
                                                "PARTIAL_PAID" -> MaterialTheme.colorScheme.secondaryContainer
                                                else -> MaterialTheme.colorScheme.primaryContainer
                                            },
                                            contentColor = when (bill.status) {
                                                "RETURNED" -> MaterialTheme.colorScheme.error
                                                "EXCHANGED" -> MaterialTheme.colorScheme.tertiary
                                                "PARTIAL_PAID" -> MaterialTheme.colorScheme.secondary
                                                else -> MaterialTheme.colorScheme.primary
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sticky Floating Cart Bar
        if (tab == 0 && cart.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CardShape28,
                onClick = { showCartSheet = true },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 108.dp)
                    .softCardShadow(shape = CardShape28, elevation = 14.dp)
                    .testTag("pos_checkout_bar")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
                ) {
                    Column {
                        Text(
                            "$cartItemsCount item(s) in bill",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                        )
                        Text(
                            formatInr(cartSubtotal + cartTax, showDecimals = true),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            fontFamily = MonoFamily
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Review & Pay", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }

    if (wheelProduct != null) {
        val wp = wheelProduct!!
        val currentQty = cart.firstOrNull { it.product.id == wp.id }?.qty?.toInt() ?: 1
        NumberWheelDialog(
            title = wp.name,
            subtitle = "Set billing quantity",
            initialValue = currentQty,
            minValue = 0,
            maxValue = maxOf(500, wp.stockQty.toInt()),
            unitLabel = wp.unit,
            onDismiss = { wheelProduct = null },
            onConfirm = { newQty ->
                onSetCartQty(wp.id, newQty.toDouble())
                wheelProduct = null
            }
        )
    }

    if (priceEditLine != null) {
        val line = priceEditLine!!
        LinePriceEditDialog(
            productName = line.product.name,
            currentPrice = line.effectiveSellingPrice,
            onDismiss = { priceEditLine = null },
            onConfirm = { newPrice ->
                onSetCartPrice(line.product.id, newPrice)
                priceEditLine = null
            }
        )
    }

    if (showBarcodeScanner) {
        LabelScannerDialog(
            products = products,
            visionState = scanFeedbackError,
            onLiveBarcodeDetected = { rawCode, _ ->
                val matched = ProductScanMatcher.findByBarcode(products, rawCode)
                if (matched != null) {
                    onAddToCart(matched, 1.0)
                    onShowMessage("Added ${matched.name} (${formatInr(matched.sellingPrice)})")
                    scanFeedbackError = VisionState.Idle
                    showBarcodeScanner = false
                } else {
                    scanFeedbackError = VisionState.Error(
                        message = "Barcode $rawCode is not in your Inventory. Add it in Stock tab first.",
                        detectedBarcode = rawCode,
                        canRetry = false
                    )
                }
            },
            onBitmapCaptured = {
                scanFeedbackError = VisionState.Error(
                    message = "Point directly at the barcode inside the frame for instant billing.",
                    canRetry = false
                )
            },
            onPickGallery = {},
            onCancelScan = {
                scanFeedbackError = VisionState.Idle
                showBarcodeScanner = false
            },
            onRetryScan = { scanFeedbackError = VisionState.Idle },
            onAddManuallyWithBarcode = {
                showBarcodeScanner = false
                onGoToInventory()
            },
            onDismissError = { scanFeedbackError = VisionState.Idle },
            onDismiss = {
                scanFeedbackError = VisionState.Idle
                showBarcodeScanner = false
            }
        )
    }

    if (showCartSheet) {
        CheckoutBottomSheet(
            cart = cart,
            customers = customers,
            coupons = retailOps.coupons.filter { it.isActive },
            selectedCustomer = selectedCustomer,
            isCheckingOut = isCheckingOut,
            onSelectCustomer = onSelectCustomer,
            onCreateCustomerInline = onCreateCustomerInline,
            onSetQty = onSetCartQty,
            onEditPrice = { priceEditLine = it },
            onOpenWheel = { wheelProduct = it },
            onDismiss = { showCartSheet = false },
            onConfirmCheckout = { mode, discount, paid, notes, dueDays, sCash, sUpi, cCode, cDisc, pts, ref, pMode ->
                onCheckout(mode, discount, paid, notes, dueDays, sCash, sUpi, cCode, cDisc, pts, ref, pMode)
                showCartSheet = false
            },
            onRequestCreditVerification = if (onBuildCreditDraft != null && onRequestCreditVerification != null) {
                { mode, discount, paid, notes, dueDays, sCash, sUpi, cCode, cDisc, pts, ref, pMode ->
                    val draft = onBuildCreditDraft(
                        mode, discount, paid, notes, dueDays, sCash, sUpi, cCode, cDisc, pts, ref, pMode
                    )
                    if (draft != null) {
                        showCartSheet = false
                        onRequestCreditVerification(draft)
                        true
                    } else {
                        false
                    }
                }
            } else null
        )
    }

    if (showClosingReport) {
        DailyClosingReportDialog(
            shopName = shop.shopName,
            bills = bills,
            ledger = ledger,
            expenses = expenses,
            refunds = retailOps.refundRecords,
            supplierPayments = retailOps.supplierPayments,
            splitPayments = retailOps.splitPayments,
            onDismiss = { showClosingReport = false }
        )
    }

    if (showRefundsDialog) {
        RefundRecordsDialog(
            refunds = retailOps.refundRecords,
            onDismiss = { showRefundsDialog = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CheckoutBottomSheet(
    cart: List<CartItem>,
    customers: List<Customer>,
    coupons: List<DiscountCoupon>,
    selectedCustomer: Customer?,
    isCheckingOut: Boolean,
    onSelectCustomer: (Customer?) -> Unit,
    onCreateCustomerInline: (Customer, (Customer) -> Unit) -> Unit,
    onSetQty: (String, Double) -> Unit,
    onEditPrice: (CartItem) -> Unit,
    onOpenWheel: (Product) -> Unit,
    onDismiss: () -> Unit,
    onConfirmCheckout: (
        mode: String,
        discount: Double,
        paid: Double,
        notes: String,
        dueDays: Int,
        splitCash: Double,
        splitUpi: Double,
        couponCode: String,
        couponDiscount: Double,
        pointsRedeemed: Int,
        paymentReference: String,
        partialPaidMode: String
    ) -> Unit,
    onRequestCreditVerification: ((
        mode: String,
        discount: Double,
        paid: Double,
        notes: String,
        dueDays: Int,
        splitCash: Double,
        splitUpi: Double,
        couponCode: String,
        couponDiscount: Double,
        pointsRedeemed: Int,
        paymentReference: String,
        partialPaidMode: String
    ) -> Boolean)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var paymentMode by remember { mutableStateOf("CASH") }
    var partialPaidMode by remember { mutableStateOf("CASH") }
    var discountText by remember {
        val autoDisc = if (selectedCustomer != null && selectedCustomer.discountPercent > 0) {
            val sub = cart.sumOf { it.effectiveSellingPrice * it.qty }
            roundTwo(sub * selectedCustomer.discountPercent / 100.0).toString()
        } else ""
        mutableStateOf(autoDisc)
    }
    var paidText by remember { mutableStateOf("") }
    var splitCashText by remember { mutableStateOf("") }
    var splitUpiText by remember { mutableStateOf("") }
    var paymentReferenceText by remember { mutableStateOf("") }
    var selectedCoupon by remember { mutableStateOf<DiscountCoupon?>(null) }
    var redeemPoints by remember { mutableStateOf(false) }
    var notesText by remember { mutableStateOf("") }
    var dueDays by remember { mutableIntStateOf(selectedCustomer?.duePeriodDays?.takeIf { it in 1..365 } ?: 7) }
    var showCustomerMenu by remember { mutableStateOf(false) }
    var customerSearch by remember { mutableStateOf("") }
    var showQuickAddCustomer by remember { mutableStateOf(false) }
    var localSubmitted by remember { mutableStateOf(false) }

    val subtotal = roundTwo(cart.sumOf { it.effectiveSellingPrice * it.qty })
    val manualDiscount = (discountText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, subtotal)
    val couponDiscount = selectedCoupon?.let { c ->
        if (subtotal >= c.minBillAmount) {
            if (c.discountPercent > 0) roundTwo(subtotal * c.discountPercent / 100.0) else c.flatDiscount
        } else 0.0
    } ?: 0.0
    val availablePts = selectedCustomer?.loyaltyPoints ?: 0
    val pointsRedeemed = if (redeemPoints && availablePts > 0) {
        minOf(availablePts, (subtotal - manualDiscount - couponDiscount).coerceAtLeast(0.0).toInt())
    } else 0
    val combinedDiscount = roundTwo((manualDiscount + couponDiscount + pointsRedeemed).coerceIn(0.0, subtotal))

    val taxableRatio = if (subtotal > 0) (subtotal - combinedDiscount) / subtotal else 1.0
    val tax = roundTwo(cart.sumOf { (it.effectiveSellingPrice * it.qty * taxableRatio) * (it.product.gstPercent / 100.0) })
    val total = roundTwo((subtotal - combinedDiscount + tax).coerceAtLeast(0.0))

    val splitCash = splitCashText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val splitUpi = splitUpiText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val splitCredit = roundTwo((total - splitCash - splitUpi).coerceAtLeast(0.0))

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text("Checkout Bill", style = MaterialTheme.typography.headlineSmall)

            // Cart lines with editable qty & selling price
            cart.forEach { line ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onEditPrice(line) }
                    ) {
                        Text(line.product.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${formatInr(line.effectiveSellingPrice)} each • GST ${line.product.gstPercent.toInt()}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (line.customSellingPrice != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Default.Edit, contentDescription = "Edit price", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onSetQty(line.product.id, line.qty - 1.0) }) {
                            Icon(Icons.Default.Remove, contentDescription = "Decrease quantity", modifier = Modifier.size(18.dp))
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            onClick = { onOpenWheel(line.product) }
                        ) {
                            Text(
                                formatQty(line.qty),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                        IconButton(onClick = { onSetQty(line.product.id, line.qty + 1.0) }) {
                            Icon(Icons.Default.Add, contentDescription = "Increase quantity", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onSetQty(line.product.id, 0.0) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove item", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            HorizontalDivider()

            // Customer Identification: Walk-in (unlinked) vs Linked Customer + Quick New Customer
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            color = if (selectedCustomer != null) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            shape = RoundedCornerShape(14.dp),
                            onClick = { showCustomerMenu = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pos_customer_picker")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Icon(
                                    Icons.Default.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (selectedCustomer != null) {
                                            "Linked: ${selectedCustomer.name}"
                                        } else {
                                            "Walk-in Sale (No Account)"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (selectedCustomer != null) {
                                            val phoneStr = selectedCustomer.phone.ifBlank { "No phone" }
                                            "$phoneStr • Udhaar ${formatInr(selectedCustomer.udhaarBalance)} • ${selectedCustomer.loyaltyPoints} pts"
                                        } else {
                                            "Tap to link customer (optional for Cash/UPI)"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        DropdownMenu(
                            expanded = showCustomerMenu,
                            onDismissRequest = { showCustomerMenu = false }
                        ) {
                            OutlinedTextField(
                                value = customerSearch,
                                onValueChange = { customerSearch = it },
                                placeholder = { Text("Search name / phone…") },
                                singleLine = true,
                                modifier = Modifier
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                    .width(240.dp)
                            )
                            DropdownMenuItem(
                                text = { Text("Walk-in Sale (Unlinked)") },
                                onClick = {
                                    onSelectCustomer(null)
                                    redeemPoints = false
                                    showCustomerMenu = false
                                }
                            )
                            customers.filter {
                                val q = customerSearch.trim().lowercase()
                                q.isEmpty() || it.name.lowercase().contains(q) || it.phone.lowercase().contains(q)
                            }.forEach { c ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${c.name}${if (c.phone.isNotBlank()) " (${c.phone})" else ""} • Due ${formatInr(c.udhaarBalance)}")
                                    },
                                    onClick = {
                                        onSelectCustomer(c)
                                        if (c.discountPercent > 0) {
                                            discountText = roundTwo(subtotal * c.discountPercent / 100.0).toString()
                                        }
                                        showCustomerMenu = false
                                    }
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { showQuickAddCustomer = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("pos_new_customer_button")
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = "Add new customer", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New")
                    }
                }
            }

            // Active Coupons row (if any configured)
            if (coupons.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    coupons.forEach { coupon ->
                        val eligible = subtotal >= coupon.minBillAmount
                        item {
                            FilterChip(
                                selected = selectedCoupon?.id == coupon.id,
                                enabled = eligible,
                                onClick = {
                                    selectedCoupon = if (selectedCoupon?.id == coupon.id) null else coupon
                                },
                                label = {
                                    val label = if (coupon.discountPercent > 0) "${coupon.code} (${coupon.discountPercent.toInt()}%)" else "${coupon.code} (-₹${coupon.flatDiscount.toInt()})"
                                    Text(label, style = MaterialTheme.typography.labelSmall)
                                }
                            )
                        }
                    }
                }
            }

            if (availablePts > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Redeem $availablePts loyalty pts (1 pt = ₹1)",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Switch(checked = redeemPoints, onCheckedChange = { redeemPoints = it })
                }
            }

            // Payment mode chips (including SPLIT!)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("CASH", "UPI", "SPLIT", "PARTIAL", "CREDIT").forEach { mode ->
                    item {
                        FilterChip(
                            selected = paymentMode == mode,
                            onClick = { paymentMode = mode },
                            label = { Text(mode, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("payment_mode_${mode.lowercase()}")
                        )
                    }
                }
            }

            val splitOverTotal = paymentMode == "SPLIT" && (splitCash + splitUpi) > total + 0.01
            if (paymentMode == "SPLIT") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = splitCashText,
                        onValueChange = { splitCashText = it },
                        label = { Text("Cash ₹") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("split_cash_input")
                    )
                    OutlinedTextField(
                        value = splitUpiText,
                        onValueChange = { splitUpiText = it },
                        label = { Text("UPI ₹") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("split_upi_input")
                    )
                }
                if (splitOverTotal) {
                    Text(
                        "Cash + UPI (${formatInr(splitCash + splitUpi, true)}) exceeds bill total (${formatInr(total, true)}).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    val splitTypeSummary = when {
                        splitCash > 0.009 && splitUpi > 0.009 && splitCredit > 0.01 ->
                            "Split: Cash + UPI + ${formatInr(splitCredit, true)} Credit"
                        splitCash > 0.009 && splitCredit > 0.01 ->
                            "Split: Cash + ${formatInr(splitCredit, true)} Credit"
                        splitUpi > 0.009 && splitCredit > 0.01 ->
                            "Split: UPI + ${formatInr(splitCredit, true)} Credit"
                        splitCash > 0.009 && splitUpi > 0.009 ->
                            "Split: Cash + UPI (Full Paid)"
                        else -> "Enter Cash and/or UPI amounts (unpaid balance becomes Credit)"
                    }
                    Text(
                        splitTypeSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (splitCredit > 0.01) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = discountText,
                    onValueChange = { discountText = it },
                    label = { Text("Discount (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                if (paymentMode == "PARTIAL") {
                    OutlinedTextField(
                        value = paidText,
                        onValueChange = { paidText = it },
                        label = { Text("Paid Now (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("partial_paid_input")
                    )
                }
            }

            if (paymentMode == "PARTIAL") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Paid via:", style = MaterialTheme.typography.labelMedium)
                    listOf("CASH", "UPI").forEach { m ->
                        FilterChip(
                            selected = partialPaidMode == m,
                            onClick = { partialPaidMode = m },
                            label = { Text(m) }
                        )
                    }
                }
            }

            val partialPaidVal = (paidText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, total)
            val creditComponent = when (paymentMode) {
                "CREDIT" -> total
                "PARTIAL" -> roundTwo((total - partialPaidVal).coerceAtLeast(0.0))
                "SPLIT" -> splitCredit
                else -> 0.0
            }
            val needsCustomerForCredit = creditComponent > 0.01 && selectedCustomer == null

            if (needsCustomerForCredit) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Link or create a customer above to record ${formatInr(creditComponent, true)} Credit / Udhaar.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (paymentMode == "UPI" || paymentMode == "SPLIT" || paymentMode == "PARTIAL") {
                OutlinedTextField(
                    value = paymentReferenceText,
                    onValueChange = { paymentReferenceText = it },
                    label = { Text("Payment Reference / UPI UTR (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("pos_payment_ref_input")
                )
            }

            if (creditComponent > 0.01) {
                DuePeriodSelector(
                    selectedDays = dueDays,
                    onDaysChange = { dueDays = it }
                )
            }

            OutlinedTextField(
                value = notesText,
                onValueChange = { notesText = it },
                label = { Text("Bill note (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Subtotal", style = MaterialTheme.typography.bodyMedium)
                        Text(formatInr(subtotal, true), fontFamily = MonoFamily)
                    }
                    if (manualDiscount > 0) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Discount", style = MaterialTheme.typography.bodyMedium)
                            Text("-${formatInr(manualDiscount, true)}", fontFamily = MonoFamily, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (couponDiscount > 0) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Coupon (${selectedCoupon?.code.orEmpty()})", style = MaterialTheme.typography.bodyMedium)
                            Text("-${formatInr(couponDiscount, true)}", fontFamily = MonoFamily, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (pointsRedeemed > 0) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Loyalty Points", style = MaterialTheme.typography.bodyMedium)
                            Text("-${formatInr(pointsRedeemed.toDouble(), true)}", fontFamily = MonoFamily, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("GST Tax", style = MaterialTheme.typography.bodyMedium)
                        Text(formatInr(tax, true), fontFamily = MonoFamily)
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Grand Total", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(formatInr(total, true), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, fontFamily = MonoFamily)
                    }
                }
            }

            Button(
                onClick = {
                    if (localSubmitted || isCheckingOut) return@Button
                    val paid = when (paymentMode) {
                        "PARTIAL" -> partialPaidVal
                        "SPLIT" -> roundTwo(splitCash + splitUpi)
                        "CREDIT" -> 0.0
                        else -> total
                    }
                    if (creditComponent > 0.01 && selectedCustomer != null && onRequestCreditVerification != null) {
                        val started = onRequestCreditVerification(
                            paymentMode,
                            manualDiscount,
                            paid,
                            notesText,
                            dueDays,
                            splitCash,
                            splitUpi,
                            selectedCoupon?.code.orEmpty(),
                            couponDiscount,
                            pointsRedeemed,
                            paymentReferenceText,
                            partialPaidMode
                        )
                        if (started) return@Button
                    }
                    localSubmitted = true
                    onConfirmCheckout(
                        paymentMode,
                        manualDiscount,
                        paid,
                        notesText,
                        dueDays,
                        splitCash,
                        splitUpi,
                        selectedCoupon?.code.orEmpty(),
                        couponDiscount,
                        pointsRedeemed,
                        paymentReferenceText,
                        partialPaidMode
                    )
                },
                enabled = !isCheckingOut && !localSubmitted &&
                    !needsCustomerForCredit &&
                    !splitOverTotal &&
                    (paymentMode != "SPLIT" || (splitCash + splitUpi) > 0.0),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("confirm_checkout_button")
            ) {
                val actionLabel = when {
                    isCheckingOut || localSubmitted -> "Saving Bill…"
                    creditComponent > 0.01 && selectedCustomer != null && onRequestCreditVerification != null ->
                        "Review & Verify Udhaar • ${formatInr(creditComponent, true)}"
                    else -> "Complete Bill • ${formatInr(total, true)}"
                }
                Text(
                    actionLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    if (showQuickAddCustomer) {
        QuickPosCustomerDialog(
            onDismiss = { showQuickAddCustomer = false },
            onCreate = { newCust ->
                onCreateCustomerInline(newCust) { saved ->
                    onSelectCustomer(saved)
                }
                showQuickAddCustomer = false
            }
        )
    }
}

@Composable
private fun QuickPosCustomerDialog(
    onDismiss: () -> Unit,
    onCreate: (Customer) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("REGULAR") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Customer for Bill") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Customer Name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("quick_customer_name_input")
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone Number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth().testTag("quick_customer_phone_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("REGULAR", "VIP", "WHOLESALE").forEach { g ->
                        FilterChip(
                            selected = group == g,
                            onClick = { group = g },
                            label = { Text(g, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val disc = when (group) {
                        "VIP" -> 5.0
                        "WHOLESALE" -> 10.0
                        else -> 0.0
                    }
                    onCreate(
                        Customer(
                            name = name.trim(),
                            phone = phone.trim(),
                            groupName = group,
                            discountPercent = disc
                        )
                    )
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("quick_customer_save_button")
            ) { Text("Add & Link") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
