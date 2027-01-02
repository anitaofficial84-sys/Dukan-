package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.core.CustomerKhataEngine
import com.example.core.DEFAULT_REMINDER_TEMPLATE
import com.example.core.SupplierPriceOffer
import com.example.core.dueMillisFromDays
import com.example.core.formatDateShort
import com.example.core.formatDueDateShort
import com.example.core.formatInr
import com.example.core.renderReminderMessage
import com.example.core.shareTextMessage
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.LedgerEntry
import com.example.data.PoLineParsed
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.ReminderLog
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopSettings
import com.example.data.Supplier
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import com.example.core.UdhaarReconciledSummary
import com.example.ui.components.AutoReminderSettingsSheet
import com.example.ui.components.CardShape28
import com.example.ui.components.CircularIconBadge
import com.example.ui.components.CustomerAccountHistorySheet
import com.example.ui.components.DuePeriodSelector
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ReminderHistorySheet
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.components.SupplierDetailSheet
import com.example.ui.components.SupplierPaymentDialog
import com.example.ui.components.SupplierPriceCompareDialog
import com.example.ui.theme.WhatsAppGreen
import com.example.viewmodel.PoInvoiceScanState
import androidx.compose.material.icons.filled.VerifiedUser

@Composable
fun KhataScreen(
    shop: ShopSettings,
    customers: List<Customer>,
    ledger: List<LedgerEntry>,
    bills: List<Bill> = emptyList(),
    suppliers: List<Supplier>,
    purchaseOrders: List<PurchaseOrder>,
    products: List<Product>,
    reminderLogs: List<ReminderLog>,
    retailOps: RetailOpsSnapshot = RetailOpsSnapshot(),
    priceComparison: List<SupplierPriceOffer> = emptyList(),
    poInvoiceState: PoInvoiceScanState = PoInvoiceScanState.Idle,
    onSaveCustomer: (Customer) -> Unit,
    onRecordKhata: (Customer, String, Double, String, String, Int, String) -> Unit,
    onRecordAdjustment: (Customer, CustomerTransactionRecord, Boolean, Double, String, String) -> Unit = { _, _, _, _, _, _ -> },
    onToggleAutoReminder: (Customer, Boolean) -> Unit,
    onSaveReminderTemplate: (String) -> Unit,
    onReminderSent: (Customer, String, String, String, String) -> Unit,
    onShowMessage: (String) -> Unit,
    onSaveSupplier: (Supplier) -> Unit,
    onRecordSupplierPayment: (Supplier, Double, String, String) -> Unit = { _, _, _, _ -> },
    onScanPurchaseInvoice: (Bitmap) -> Unit = {},
    onResetPoInvoiceScan: () -> Unit = {},
    onOpenBill: (Bill) -> Unit = {},
    onCreatePo: (String, String, List<PoLineParsed>, Double, String, String) -> Unit,
    onUpdatePoStatus: (PurchaseOrder, String) -> Unit,
    orderListCount: Int = 0,
    onOpenOrderList: () -> Unit = {},
    onOpenNotebookScanner: () -> Unit = {},
    initialTabRequest: Triple<Int, Int, Boolean>? = null,
    initialCustomerOpenRequest: Pair<Int, String>? = null,
    onOpenCustomerIntel: () -> Unit = {},
    verifiedUdhaarSummaries: List<UdhaarReconciledSummary> = emptyList(),
    onOpenVerifiedUdhaarRegistry: () -> Unit = {},
    onOpenVerifiedUdhaarReceipt: (UdhaarReconciledSummary) -> Unit = {},
    onVerifyExistingBill: (Bill, Customer) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) } // 0 = Customers, 1 = Suppliers, 2 = POs
    var showCustomerDialog by remember { mutableStateOf(false) }
    var showSupplierDialog by remember { mutableStateOf(false) }
    var showPoDialog by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(initialTabRequest?.first) {
        if (initialTabRequest != null) {
            tab = initialTabRequest.second.coerceIn(0, 2)
            if (initialTabRequest.third) {
                showPoDialog = true
            }
        }
    }
    var showReminderSettings by remember { mutableStateOf(false) }
    var showReminderHistory by remember { mutableStateOf(false) }
    var khataTarget by remember { mutableStateOf<Pair<Customer, String>?>(null) }
    var statementCustomer by remember { mutableStateOf<Customer?>(null) }
    var detailSupplier by remember { mutableStateOf<Supplier?>(null) }
    var paySupplierTarget by remember { mutableStateOf<Supplier?>(null) }
    var showPriceCompare by remember { mutableStateOf(false) }

    var lastHandledCustomerReqId by remember { mutableStateOf<Int?>(null) }
    androidx.compose.runtime.LaunchedEffect(initialCustomerOpenRequest?.first, customers) {
        val req = initialCustomerOpenRequest ?: return@LaunchedEffect
        if (lastHandledCustomerReqId == req.first) return@LaunchedEffect
        val matched = customers.firstOrNull { it.id == req.second }
        if (matched != null) {
            tab = 0
            statementCustomer = matched
            lastHandledCustomerReqId = req.first
        }
    }

    val totalUdhaar = remember(customers) { customers.sumOf { it.udhaarBalance } }
    val totalSupplierDue = remember(suppliers) { suppliers.sumOf { it.outstandingBalance } }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Khata & Supply", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = onOpenCustomerIntel,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("khata_customer_intel_button")
                    ) {
                        Icon(Icons.Default.Insights, contentDescription = "Open Customer Intelligence", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Intel")
                    }
                }
                Spacer(Modifier.height(10.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        shape = SegmentedButtonDefaults.itemShape(0, 3)
                    ) { Text("Customers") }
                    SegmentedButton(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        shape = SegmentedButtonDefaults.itemShape(1, 3)
                    ) { Text("Suppliers") }
                    SegmentedButton(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        shape = SegmentedButtonDefaults.itemShape(2, 3)
                    ) { Text("Orders (${purchaseOrders.size})") }
                }
            }

            when (tab) {
                0 -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 148.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            SoftCard(
                                containerColor = MaterialTheme.colorScheme.surface,
                                shape = CardShape28,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(18.dp)) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            CircularIconBadge(
                                                icon = Icons.Default.AccountBalanceWallet,
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                iconTint = MaterialTheme.colorScheme.primary,
                                                size = 46.dp,
                                                iconSize = 22.dp
                                            )
                                            Column {
                                                Text("Total Udhaar to Collect", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(formatInr(totalUdhaar), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        StatusPill(
                                            text = "${customers.count { it.udhaarBalance > 0 }} pending",
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        OutlinedButton(
                                            onClick = { showReminderSettings = true },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("open_reminder_settings_button")
                                        ) {
                                            Icon(Icons.Default.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Reminders", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            onClick = { showReminderHistory = true },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("open_reminder_history_button")
                                        ) {
                                            Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("History (${reminderLogs.size})", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = onOpenNotebookScanner,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("open_notebook_scanner_button")
                                    ) {
                                        Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Scan Paper Khata Notebook", maxLines = 1)
                                    }
                                    val openDisputesCount = verifiedUdhaarSummaries.sumOf { it.activeDisputeCount }
                                    OutlinedButton(
                                        onClick = onOpenVerifiedUdhaarRegistry,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("open_verified_udhaar_registry_button")
                                    ) {
                                        Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (openDisputesCount > 0) {
                                                "Verified Udhaar (${verifiedUdhaarSummaries.size} • $openDisputesCount dispute)"
                                            } else {
                                                "Verified Udhaar (${verifiedUdhaarSummaries.size})"
                                            },
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        if (customers.isEmpty()) {
                            item {
                                EmptyStatePanel(
                                    icon = Icons.Default.AccountBalanceWallet,
                                    title = "No customers in Khata",
                                    description = "Track customer udhaar, payments, loyalty points, special pricing groups (VIP/Wholesale), and send WhatsApp reminders.",
                                    primaryActionLabel = "Add Customer",
                                    onPrimaryAction = { showCustomerDialog = true }
                                )
                            }
                        } else {
                            items(customers, key = { it.id }) { cust ->
                                val custSummary = remember(
                                    cust, bills, ledger, retailOps.customerTransactions, retailOps.splitPayments, retailOps.refundRecords
                                ) {
                                    val timeline = CustomerKhataEngine.buildCustomerTimeline(
                                        customer = cust,
                                        persistedTransactions = retailOps.customerTransactions,
                                        bills = bills,
                                        ledger = ledger,
                                        splitPayments = retailOps.splitPayments,
                                        refunds = retailOps.refundRecords
                                    )
                                    CustomerKhataEngine.computeCustomerProfileSummary(cust, timeline)
                                }
                                SoftCard(
                                    shape = CardShape28,
                                    onClick = { statementCustomer = cust },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.padding(16.dp)
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.Top,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(cust.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                                Text(
                                                    "${cust.phone.ifBlank { "No phone" }} • ${cust.groupName}${if (cust.discountPercent > 0) " (${cust.discountPercent.toInt()}% off)" else ""}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Default.Stars, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(
                                                        "${custSummary.transactionCount} txns • Purchases ${formatInr(custSummary.totalPurchases.coerceAtLeast(cust.totalPurchased))} • ${cust.loyaltyPoints} pts",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text("Udhaar", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(
                                                    formatInr(custSummary.outstandingBalance),
                                                    style = MaterialTheme.typography.titleLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (custSummary.outstandingBalance > 0.01) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        val isOverdue = cust.udhaarBalance > 0.01 &&
                                            cust.dueDateMillis > 0L &&
                                            System.currentTimeMillis() >= cust.dueDateMillis
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Overdue reminder",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = when {
                                                        !cust.autoReminderEnabled -> "Paused for this customer"
                                                        cust.udhaarBalance <= 0.01 -> "Paid — reminders stopped"
                                                        cust.dueDateMillis > 0L && isOverdue -> "Overdue since ${formatDueDateShort(cust.dueDateMillis)}"
                                                        cust.dueDateMillis > 0L -> "Due ${formatDueDateShort(cust.dueDateMillis)}"
                                                        else -> "Set due period on next udhaar"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isOverdue && cust.autoReminderEnabled) MaterialTheme.colorScheme.error
                                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Switch(
                                                checked = cust.autoReminderEnabled,
                                                onCheckedChange = { enabled -> onToggleAutoReminder(cust, enabled) },
                                                modifier = Modifier.testTag("auto_reminder_switch_${cust.id}")
                                            )
                                        }
                                        HorizontalDivider()
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            OutlinedButton(
                                                onClick = { khataTarget = cust to "UDHAAR" },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("+ Udhaar") }
                                            Button(
                                                onClick = { khataTarget = cust to "PAYMENT" },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("Got Paid") }
                                            if (cust.udhaarBalance > 0) {
                                                Button(
                                                    onClick = {
                                                        val tpl = cust.reminderMessageTemplate
                                                            .ifBlank { shop.reminderTemplate }
                                                            .ifBlank { DEFAULT_REMINDER_TEMPLATE }
                                                        val msg = renderReminderMessage(
                                                            template = tpl,
                                                            customerName = cust.name,
                                                            shopName = shop.shopName,
                                                            pendingAmount = cust.udhaarBalance,
                                                            upiId = shop.upiId,
                                                            dueDateMillis = cust.dueDateMillis
                                                        )
                                                        shareTextMessage(context, "Payment Reminder", msg, cust.phone)
                                                        onReminderSent(
                                                            cust,
                                                            "WhatsApp ${formatInr(cust.udhaarBalance)} reminder",
                                                            "WHATSAPP",
                                                            "SENT",
                                                            msg
                                                        )
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                ) {
                                                    Icon(Icons.Default.NotificationsActive, contentDescription = "Send WhatsApp reminder", modifier = Modifier.size(18.dp))
                                                }
                                            }
                                            TextButton(
                                                onClick = { statementCustomer = cust },
                                                modifier = Modifier.heightIn(min = 48.dp).testTag("customer_statement_button_${cust.id}")
                                            ) {
                                                Text("History")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (ledger.isNotEmpty()) {
                            item {
                                Spacer(Modifier.height(6.dp))
                                Text("Recent Khata History", style = MaterialTheme.typography.titleLarge)
                            }
                            items(ledger.take(10), key = { it.id }) { entry ->
                                SoftCard(
                                    shape = CardShape28,
                                    shadowElevation = 6.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(14.dp)
                                    ) {
                                        Column {
                                            Text(entry.customerName, style = MaterialTheme.typography.titleSmall)
                                            Text("${formatDateShort(entry.createdAt)} • ${entry.paymentMode}${if (entry.note.isNotBlank()) " • ${entry.note}" else ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Text(
                                            "${if (entry.entryType == "PAYMENT") "-" else "+"}${formatInr(entry.amount)}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (entry.entryType == "PAYMENT") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 148.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            SoftCard(
                                containerColor = MaterialTheme.colorScheme.surface,
                                shape = CardShape28,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.padding(18.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            CircularIconBadge(
                                                icon = Icons.Default.LocalShipping,
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                iconTint = MaterialTheme.colorScheme.primary,
                                                size = 46.dp,
                                                iconSize = 22.dp
                                            )
                                            Column {
                                                Text("Total Supplier Outstanding", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(formatInr(totalSupplierDue), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        StatusPill(
                                            text = "${suppliers.size} vendors",
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            onClick = onOpenOrderList,
                                            shape = RoundedCornerShape(50.dp),
                                            modifier = Modifier
                                                .weight(1.3f)
                                                .heightIn(min = 48.dp)
                                                .testTag("suppliers_open_order_list_button")
                                        ) {
                                            Icon(Icons.Default.LocalShipping, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = if (orderListCount > 0) "Order List ($orderListCount)" else "Order List",
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { showPriceCompare = true },
                                            shape = RoundedCornerShape(50.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("suppliers_price_compare_button")
                                        ) {
                                            Icon(Icons.Default.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Prices", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                        if (suppliers.isEmpty()) {
                            item {
                                EmptyStatePanel(
                                    icon = Icons.Default.LocalShipping,
                                    title = "No suppliers added",
                                    description = "Save wholesalers & distributors to track dues, issue purchase orders, and compare buying prices.",
                                    primaryActionLabel = "Add Supplier",
                                    onPrimaryAction = { showSupplierDialog = true }
                                )
                            }
                        } else {
                            items(suppliers, key = { it.id }) { sup ->
                                SoftCard(
                                    shape = CardShape28,
                                    onClick = { detailSupplier = sup },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(sup.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                                Text("${sup.phone.ifBlank { "No phone" }} • ${sup.category.ifBlank { "Wholesale" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                if (sup.address.isNotBlank()) {
                                                    Text(sup.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text("Due", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(formatInr(sup.outstandingBalance), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if (sup.outstandingBalance > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                        HorizontalDivider()
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            OutlinedButton(
                                                onClick = { detailSupplier = sup },
                                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                            ) {
                                                Text("History")
                                            }
                                            Button(
                                                onClick = { paySupplierTarget = sup },
                                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("pay_supplier_button_${sup.id}")
                                            ) {
                                                Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Pay Due")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 148.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            SoftCard(
                                shape = CardShape28,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(16.dp)
                                ) {
                                    Text(
                                        "Purchase Orders & Invoice Scanner",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Scan a supplier bill photo to auto-draft items, costs, and GST into a purchase order.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Button(
                                        onClick = { showPoDialog = true },
                                        shape = RoundedCornerShape(50.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("khata_scan_purchase_invoice_button")
                                    ) {
                                        Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Scan Purchase Invoice / New PO")
                                    }
                                }
                            }
                        }
                        if (purchaseOrders.isEmpty()) {
                            item {
                                EmptyStatePanel(
                                    icon = Icons.Default.ReceiptLong,
                                    title = "No purchase orders",
                                    description = "Create a PO or use Smart Reorder from the Home tab. When marked Received, stock updates automatically!",
                                    primaryActionLabel = "Create Purchase Order",
                                    onPrimaryAction = { showPoDialog = true }
                                )
                            }
                        } else {
                            items(purchaseOrders, key = { it.id }) { po ->
                                SoftCard(
                                    shape = CardShape28,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(16.dp)
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("${po.poNumber} • ${po.supplierName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                                Text("${formatDateShort(po.createdAt)} • ${po.itemCount} units${if (po.invoiceRef.isNotBlank()) " • Inv: ${po.invoiceRef}" else ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            StatusPill(
                                                text = po.status,
                                                containerColor = when (po.status) {
                                                    "RECEIVED" -> MaterialTheme.colorScheme.primaryContainer
                                                    "RETURNED" -> MaterialTheme.colorScheme.errorContainer
                                                    else -> MaterialTheme.colorScheme.secondaryContainer
                                                },
                                                contentColor = when (po.status) {
                                                    "RECEIVED" -> MaterialTheme.colorScheme.primary
                                                    "RETURNED" -> MaterialTheme.colorScheme.error
                                                    else -> MaterialTheme.colorScheme.secondary
                                                }
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                            Text("Total ${formatInr(po.totalAmount)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            Text("Due ${formatInr(po.dueAmount)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                                        }
                                        if (po.status == "ORDERED") {
                                            Button(
                                                onClick = { onUpdatePoStatus(po, "RECEIVED") },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Mark Goods Received (Auto Stock +)")
                                            }
                                        } else if (po.status == "RECEIVED") {
                                            OutlinedButton(
                                                onClick = { onUpdatePoStatus(po, "RETURNED") },
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Purchase Return (Stock -)")
                                            }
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
            onClick = {
                when (tab) {
                    0 -> showCustomerDialog = true
                    1 -> showSupplierDialog = true
                    else -> showPoDialog = true
                }
            },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 112.dp)
                .testTag("khata_add_fab")
        ) {
            Icon(Icons.Default.Add, contentDescription = "Add record")
        }
    }

    if (showCustomerDialog) {
        AddCustomerDialog(onDismiss = { showCustomerDialog = false }) {
            onSaveCustomer(it)
            showCustomerDialog = false
        }
    }
    if (showSupplierDialog) {
        AddSupplierDialog(onDismiss = { showSupplierDialog = false }) {
            onSaveSupplier(it)
            showSupplierDialog = false
        }
    }
    if (showPoDialog) {
        CreatePoDialog(
            suppliers = suppliers,
            products = products,
            poInvoiceState = poInvoiceState,
            onScanPurchaseInvoice = onScanPurchaseInvoice,
            onResetScan = onResetPoInvoiceScan,
            onDismiss = {
                onResetPoInvoiceScan()
                showPoDialog = false
            },
            onCreate = { sId, sName, lines, paid, inv, note ->
                onResetPoInvoiceScan()
                onCreatePo(sId, sName, lines, paid, inv, note)
                showPoDialog = false
            }
        )
    }
    if (khataTarget != null) {
        val (cust, type) = khataTarget!!
        KhataEntryDialog(
            customer = cust,
            entryType = type,
            onDismiss = { khataTarget = null },
            onConfirm = { amt, mode, note, dueDays, ref ->
                onRecordKhata(cust, type, amt, mode, note, dueDays, ref)
                khataTarget = null
            }
        )
    }
    if (statementCustomer != null) {
        val liveCust = customers.firstOrNull { it.id == statementCustomer!!.id } ?: statementCustomer!!
        CustomerAccountHistorySheet(
            customer = liveCust,
            shop = shop,
            bills = bills,
            ledger = ledger,
            loyaltyEvents = retailOps.loyaltyEvents,
            customerTransactions = retailOps.customerTransactions,
            splitPayments = retailOps.splitPayments,
            refundRecords = retailOps.refundRecords,
            onOpenBill = onOpenBill,
            onRecordAdjustment = onRecordAdjustment,
            verifiedUdhaarSummaries = verifiedUdhaarSummaries,
            onOpenVerifiedUdhaarReceipt = onOpenVerifiedUdhaarReceipt,
            onVerifyExistingBill = onVerifyExistingBill,
            onDismiss = { statementCustomer = null }
        )
    }
    if (detailSupplier != null) {
        val liveSup = suppliers.firstOrNull { it.id == detailSupplier!!.id } ?: detailSupplier!!
        SupplierDetailSheet(
            supplier = liveSup,
            purchaseOrders = purchaseOrders,
            payments = retailOps.supplierPayments,
            onPayDue = { paySupplierTarget = liveSup },
            onDismiss = { detailSupplier = null }
        )
    }
    if (paySupplierTarget != null) {
        val liveSup = suppliers.firstOrNull { it.id == paySupplierTarget!!.id } ?: paySupplierTarget!!
        SupplierPaymentDialog(
            supplier = liveSup,
            onDismiss = { paySupplierTarget = null },
            onConfirm = { amount, mode, note ->
                onRecordSupplierPayment(liveSup, amount, mode, note)
                paySupplierTarget = null
            }
        )
    }
    if (showPriceCompare) {
        SupplierPriceCompareDialog(
            offers = priceComparison,
            onDismiss = { showPriceCompare = false }
        )
    }
    if (showReminderSettings) {
        AutoReminderSettingsSheet(
            shop = shop,
            onSaveTemplate = onSaveReminderTemplate,
            onShowMessage = onShowMessage,
            onDismiss = { showReminderSettings = false }
        )
    }
    if (showReminderHistory) {
        ReminderHistorySheet(
            logs = reminderLogs,
            onDismiss = { showReminderHistory = false }
        )
    }
}

@Composable
private fun AddCustomerDialog(onDismiss: () -> Unit, onSave: (Customer) -> Unit) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("REGULAR") }
    var discount by remember { mutableStateOf("0") }
    var openingUdhaar by remember { mutableStateOf("") }
    var dueDays by remember { mutableIntStateOf(7) }
    val openingAmt = openingUdhaar.toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Customer") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(name, { name = it }, label = { Text("Customer Name *") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone (for SMS & WhatsApp)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("REGULAR", "VIP", "WHOLESALE").forEach { g ->
                        FilterChip(
                            selected = group == g,
                            onClick = {
                                group = g
                                discount = when (g) { "VIP" -> "5"; "WHOLESALE" -> "10"; else -> "0" }
                            },
                            label = { Text(g, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(discount, { discount = it }, label = { Text("Discount %") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(openingUdhaar, { openingUdhaar = it }, label = { Text("Opening Due ₹") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                if (openingAmt > 0.0) {
                    DuePeriodSelector(
                        selectedDays = dueDays,
                        onDaysChange = { dueDays = it }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeOpening = openingUdhaar.toDoubleOrNull() ?: 0.0
                    onSave(
                        Customer(
                            name = name.trim(),
                            phone = phone.trim(),
                            groupName = group,
                            discountPercent = discount.toDoubleOrNull() ?: 0.0,
                            udhaarBalance = safeOpening,
                            duePeriodDays = dueDays,
                            dueDateMillis = if (safeOpening > 0.01) dueMillisFromDays(dueDays) else 0L
                        )
                    )
                },
                enabled = name.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun KhataEntryDialog(
    customer: Customer,
    entryType: String,
    onDismiss: () -> Unit,
    onConfirm: (Double, String, String, Int, String) -> Unit
) {
    var amount by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(if (entryType == "UDHAAR") "CREDIT" else "UPI") }
    var note by remember { mutableStateOf("") }
    var paymentRef by remember { mutableStateOf("") }
    var dueDays by remember { mutableIntStateOf(customer.duePeriodDays.takeIf { it in 1..365 } ?: 7) }
    val parsedAmount = amount.toDoubleOrNull() ?: 0.0
    val remainingAfterPayment = (customer.udhaarBalance - parsedAmount).coerceAtLeast(0.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entryType == "PAYMENT") "Record Payment • ${customer.name}" else "Add Udhaar • ${customer.name}") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Amount (₹) *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("khata_entry_amount_input")
                )
                if (entryType == "PAYMENT") {
                    Text(
                        text = if (parsedAmount > 0 && remainingAfterPayment <= 0.01) {
                            "Full balance cleared — auto reminders will stop."
                        } else {
                            "Remaining balance: ${formatInr(remainingAfterPayment)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (parsedAmount > 0 && remainingAfterPayment <= 0.01) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("UPI", "CASH").forEach { m ->
                            FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m) })
                        }
                    }
                    OutlinedTextField(
                        value = paymentRef,
                        onValueChange = { paymentRef = it },
                        label = { Text("UPI UTR / Receipt Ref # (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    DuePeriodSelector(
                        selectedDays = dueDays,
                        onDaysChange = { dueDays = it }
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(parsedAmount, mode, note, dueDays, paymentRef) },
                enabled = parsedAmount > 0.0,
                modifier = Modifier.testTag("khata_entry_save_button")
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AddSupplierDialog(onDismiss: () -> Unit, onSave: (Supplier) -> Unit) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("FMCG") }
    var address by remember { mutableStateOf("") }
    var due by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Supplier") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Supplier Name *") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(category, { category = it }, label = { Text("Category") }, singleLine = true)
                OutlinedTextField(address, { address = it }, label = { Text("City / Address") }, singleLine = true)
                OutlinedTextField(due, { due = it }, label = { Text("Opening Balance ₹") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(Supplier(name = name.trim(), phone = phone.trim(), category = category.trim(), address = address.trim(), outstandingBalance = due.toDoubleOrNull() ?: 0.0))
                },
                enabled = name.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun CreatePoDialog(
    suppliers: List<Supplier>,
    products: List<Product>,
    poInvoiceState: PoInvoiceScanState,
    onScanPurchaseInvoice: (Bitmap) -> Unit,
    onResetScan: () -> Unit,
    onDismiss: () -> Unit,
    onCreate: (String, String, List<PoLineParsed>, Double, String, String) -> Unit
) {
    val context = LocalContext.current
    val firstSup = suppliers.firstOrNull()
    val firstProd = products.firstOrNull()
    var supplierName by remember { mutableStateOf(firstSup?.name ?: "") }
    var productName by remember { mutableStateOf(firstProd?.name ?: "") }
    var qty by remember { mutableStateOf("10") }
    var unitCost by remember { mutableStateOf(firstProd?.purchasePrice?.toString() ?: "") }
    var paid by remember { mutableStateOf("0") }
    var invRef by remember { mutableStateOf("") }
    var multiLines by remember { mutableStateOf<List<PoLineParsed>>(emptyList()) }

    val invoicePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val bmp = com.example.data.AppPrivateImageStore(context.applicationContext)
                .decodeUriToBitmapSampled(context, uri, maxDimensionPx = 1024)
            if (bmp != null) onScanPurchaseInvoice(bmp)
        }
    }

    LaunchedEffect(poInvoiceState) {
        if (poInvoiceState is PoInvoiceScanState.Success) {
            val draft = poInvoiceState.draft
            if (draft.supplierName.isNotBlank()) supplierName = draft.supplierName
            if (draft.invoiceRef.isNotBlank()) invRef = draft.invoiceRef
            val mapped = draft.items.map { parsed ->
                val matchedProd = products.firstOrNull { p ->
                    p.name.equals(parsed.name.trim(), ignoreCase = true) ||
                        p.name.contains(parsed.name.trim(), ignoreCase = true)
                }
                PoLineParsed(
                    productId = matchedProd?.id ?: "",
                    name = matchedProd?.name ?: parsed.name.trim(),
                    qty = parsed.qty.coerceAtLeast(1.0),
                    unitCost = parsed.unitCost.coerceAtLeast(0.0)
                )
            }
            if (mapped.isNotEmpty()) {
                multiLines = mapped
                productName = mapped.first().name
                qty = mapped.first().qty.toString()
                unitCost = mapped.first().unitCost.toString()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Purchase Order") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedButton(
                    onClick = {
                        onResetScan()
                        invoicePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = poInvoiceState !is PoInvoiceScanState.Loading,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("scan_po_invoice_button")
                ) {
                    if (poInvoiceState is PoInvoiceScanState.Loading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Scanning Purchase Bill…")
                    } else {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan Purchase Bill Photo (AI)")
                    }
                }
                if (poInvoiceState is PoInvoiceScanState.Error) {
                    Text(
                        poInvoiceState.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (multiLines.isNotEmpty()) {
                    Text(
                        "Scanned ${multiLines.size} line(s) from bill — review below or edit first line:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    multiLines.forEach { l ->
                        Text(
                            "• ${l.name} — ${l.qty} x ${formatInr(l.unitCost)}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                OutlinedTextField(supplierName, { supplierName = it }, label = { Text("Supplier Name *") }, singleLine = true)
                OutlinedTextField(productName, { productName = it }, label = { Text("Item Name *") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(qty, { qty = it }, label = { Text("Qty") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(unitCost, { unitCost = it }, label = { Text("Unit Cost ₹") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(paid, { paid = it }, label = { Text("Paid ₹") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(invRef, { invRef = it }, label = { Text("Invoice #") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val matchedSup = suppliers.firstOrNull { it.name.equals(supplierName.trim(), true) }
                    val linesToUse = if (multiLines.isNotEmpty()) {
                        multiLines
                    } else {
                        val matchedProd = products.firstOrNull { it.name.equals(productName.trim(), true) }
                        listOf(
                            PoLineParsed(
                                productId = matchedProd?.id ?: "",
                                name = productName.trim(),
                                qty = qty.toDoubleOrNull() ?: 1.0,
                                unitCost = unitCost.toDoubleOrNull() ?: 0.0
                            )
                        )
                    }
                    onCreate(
                        matchedSup?.id ?: "general",
                        supplierName.trim(),
                        linesToUse,
                        paid.toDoubleOrNull() ?: 0.0,
                        invRef,
                        ""
                    )
                },
                enabled = supplierName.isNotBlank() && (multiLines.isNotEmpty() || (productName.isNotBlank() && (qty.toDoubleOrNull() ?: 0.0) > 0))
            ) { Text("Create PO") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
