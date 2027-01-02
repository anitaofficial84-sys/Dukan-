package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.example.core.CustomerDateRangeFilter
import com.example.core.CustomerKhataEngine
import com.example.core.CustomerProfileSummary
import com.example.core.CustomerTimelineEntry
import com.example.core.CustomerTxFilter
import com.example.core.UdhaarHistoryFilter
import com.example.core.UdhaarReconciledSummary
import com.example.core.VerifiedUdhaarEngine
import com.example.core.formatDateOnlyIst
import com.example.core.formatDateTimeIst
import com.example.core.formatInr
import com.example.core.formatIsoDateIst
import com.example.core.formatQty
import com.example.core.roundTwo
import com.example.core.sharePlainTextStatement
import com.example.core.shareTextMessage
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.LedgerEntry
import com.example.data.LoyaltyEvent
import com.example.data.RefundRecord
import com.example.data.ShopSettings
import com.example.data.SplitPaymentRecord
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.WhatsAppGreen
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerAccountHistorySheet(
    customer: Customer,
    shop: ShopSettings,
    bills: List<Bill>,
    ledger: List<LedgerEntry>,
    loyaltyEvents: List<LoyaltyEvent>,
    customerTransactions: List<CustomerTransactionRecord>,
    splitPayments: List<SplitPaymentRecord>,
    refundRecords: List<RefundRecord>,
    onOpenBill: (Bill) -> Unit,
    onRecordAdjustment: (
        customer: Customer,
        targetTx: CustomerTransactionRecord,
        isCreditAdjustment: Boolean,
        amount: Double,
        paymentMode: String,
        reason: String
    ) -> Unit,
    verifiedUdhaarSummaries: List<UdhaarReconciledSummary> = emptyList(),
    onOpenVerifiedUdhaarReceipt: (UdhaarReconciledSummary) -> Unit = {},
    onVerifyExistingBill: (Bill, Customer) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var dateFilter by remember { mutableStateOf(CustomerDateRangeFilter.ALL) }
    var typeFilter by remember { mutableStateOf(CustomerTxFilter.ALL) }
    var customFromIso by remember {
        mutableStateOf(formatIsoDateIst(System.currentTimeMillis() - 7L * 86_400_000L))
    }
    var customToIso by remember { mutableStateOf(formatIsoDateIst(System.currentTimeMillis())) }
    var selectedEntryForDetail by remember { mutableStateOf<CustomerTimelineEntry?>(null) }
    var adjustmentTarget by remember { mutableStateOf<CustomerTransactionRecord?>(null) }

    val timelineAsc = remember(
        customer, bills, ledger, customerTransactions, splitPayments, refundRecords
    ) {
        CustomerKhataEngine.buildCustomerTimeline(
            customer = customer,
            persistedTransactions = customerTransactions,
            bills = bills,
            ledger = ledger,
            splitPayments = splitPayments,
            refunds = refundRecords
        )
    }

    val profileSummary = remember(customer, timelineAsc) {
        CustomerKhataEngine.computeCustomerProfileSummary(customer, timelineAsc)
    }

    var udhaarFilter by remember { mutableStateOf(UdhaarHistoryFilter.ALL) }
    val custUdhaarSummaries = remember(verifiedUdhaarSummaries, customer.id) {
        verifiedUdhaarSummaries.filter { it.record.customerId == customer.id }
    }
    val summaryByBillKey = remember(custUdhaarSummaries) {
        buildMap<String, UdhaarReconciledSummary> {
            custUdhaarSummaries.forEach { s ->
                if (s.record.billId.isNotBlank()) put(s.record.billId, s)
                if (s.record.billNumber.isNotBlank()) put("NUM:${s.record.billNumber.uppercase()}", s)
            }
        }
    }

    val filteredAsc = remember(timelineAsc, typeFilter, dateFilter, customFromIso, customToIso, udhaarFilter, summaryByBillKey) {
        val base = CustomerKhataEngine.filterCustomerTimeline(
            timeline = timelineAsc,
            typeFilter = typeFilter,
            dateFilter = dateFilter,
            customFromIso = customFromIso,
            customToIso = customToIso
        )
        if (udhaarFilter == UdhaarHistoryFilter.ALL) {
            base
        } else {
            base.filter { entry ->
                val tx = entry.record
                val matched = summaryByBillKey[tx.billId] ?: summaryByBillKey["NUM:${tx.billNumber.uppercase()}"]
                matched != null && VerifiedUdhaarEngine.matchesFilter(matched, udhaarFilter)
            }
        }
    }
    val filteredDesc = remember(filteredAsc) { filteredAsc.asReversed() }
    val custLoyaltyCount = remember(loyaltyEvents, customer.id) {
        loyaltyEvents.count { it.customerId == customer.id }
    }

    val periodLabel = remember(dateFilter, customFromIso, customToIso) {
        if (dateFilter == CustomerDateRangeFilter.CUSTOM) {
            "$customFromIso to $customToIso"
        } else {
            dateFilter.label
        }
    }
    val statementText = remember(customer, shop, timelineAsc, filteredAsc, periodLabel) {
        CustomerKhataEngine.buildComprehensiveCustomerStatement(
            customer = customer,
            shop = shop,
            allTimelineAsc = timelineAsc,
            filteredTimelineAsc = filteredAsc,
            periodLabel = periodLabel
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp)
        ) {
            // Header
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        customer.name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${customer.phone.ifBlank { "No phone" }} • ${customer.groupName} • ${customer.loyaltyPoints} pts ($custLoyaltyCount events)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val lastPurchaseText = profileSummary.lastPurchaseMillis?.let {
                        "Last Purchase: ${formatDateOnlyIst(it)}${if (profileSummary.lastPurchaseBillNumber.isNotBlank()) " (${profileSummary.lastPurchaseBillNumber})" else ""}"
                    } ?: "No purchases recorded yet"
                    Text(
                        lastPurchaseText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Outstanding Debt", style = MaterialTheme.typography.labelSmall)
                    Text(
                        formatInr(profileSummary.outstandingBalance, true),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        fontFamily = MonoFamily,
                        color = if (profileSummary.outstandingBalance > 0.01) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Profile Totals Card — clearly distinguishes Purchases vs Payments vs Outstanding
            CustomerProfileMetricsCard(customer = customer, summary = profileSummary)

            // Share / Export Statement Buttons
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        shareTextMessage(context, "Khata Statement - ${customer.name}", statementText, customer.phone)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("share_customer_statement_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("WhatsApp", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = {
                        sharePlainTextStatement(context, "Statement - ${customer.name}", statementText)
                    },
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("export_customer_statement_button")
                ) {
                    Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export Stmt", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // Date Filter Chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                CustomerDateRangeFilter.entries.forEach { df ->
                    item {
                        FilterChip(
                            selected = dateFilter == df,
                            onClick = { dateFilter = df },
                            label = { Text(df.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("khata_date_filter_${df.name.lowercase()}")
                        )
                    }
                }
            }

            if (dateFilter == CustomerDateRangeFilter.CUSTOM) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = customFromIso,
                        onValueChange = { customFromIso = it },
                        label = { Text("From (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customToIso,
                        onValueChange = { customToIso = it },
                        label = { Text("To (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Type / Method Filter Chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                CustomerTxFilter.entries.forEach { tf ->
                    item {
                        FilterChip(
                            selected = typeFilter == tf,
                            onClick = { typeFilter = tf },
                            label = { Text(tf.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("khata_type_filter_${tf.name.lowercase()}")
                        )
                    }
                }
            }

            if (custUdhaarSummaries.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    UdhaarHistoryFilter.entries.forEach { uf ->
                        item {
                            FilterChip(
                                selected = udhaarFilter == uf,
                                onClick = { udhaarFilter = uf },
                                label = { Text("Udhaar: ${uf.label}", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("khata_udhaar_filter_${uf.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // Chronological Timeline
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 310.dp)
            ) {
                if (filteredDesc.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No transactions match the selected filters for ${customer.name}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(filteredDesc, key = { it.record.id }) { entry ->
                        val matchedSummary = summaryByBillKey[entry.record.billId]
                            ?: summaryByBillKey["NUM:${entry.record.billNumber.uppercase()}"]
                        CustomerTimelineRowCard(
                            entry = entry,
                            udhaarSummary = matchedSummary,
                            onClick = { selectedEntryForDetail = entry }
                        )
                    }
                }
            }
        }
    }

    val activeDetail = selectedEntryForDetail
    if (activeDetail != null) {
        val activeSummary = summaryByBillKey[activeDetail.record.billId]
            ?: summaryByBillKey["NUM:${activeDetail.record.billNumber.uppercase()}"]
        CustomerTransactionDetailDialog(
            entry = activeDetail,
            udhaarSummary = activeSummary,
            onOpenVerifiedUdhaarReceipt = { sum ->
                selectedEntryForDetail = null
                onOpenVerifiedUdhaarReceipt(sum)
            },
            onVerifyBill = activeDetail.linkedBill?.let { linked ->
                {
                    selectedEntryForDetail = null
                    onVerifyExistingBill(linked, customer)
                }
            },
            onOpenBill = { bill ->
                selectedEntryForDetail = null
                onOpenBill(bill)
            },
            onRequestAdjustment = { tx ->
                selectedEntryForDetail = null
                adjustmentTarget = tx
            },
            onDismiss = { selectedEntryForDetail = null }
        )
    }

    val adjTx = adjustmentTarget
    if (adjTx != null) {
        AuditableAdjustmentDialog(
            customer = customer,
            targetTx = adjTx,
            onDismiss = { adjustmentTarget = null },
            onConfirm = { isCreditAdj, amount, mode, reason ->
                onRecordAdjustment(customer, adjTx, isCreditAdj, amount, mode, reason)
                adjustmentTarget = null
            }
        )
    }
}

@Composable
private fun CustomerProfileMetricsCard(
    customer: Customer,
    summary: CustomerProfileSummary
) {
    val diff = roundTwo(customer.udhaarBalance - summary.outstandingBalance)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricMiniItem("Purchases (${summary.purchaseCount})", formatInr(summary.totalPurchases, true), Modifier.weight(1f))
                MetricMiniItem("Cash Paid", formatInr(summary.totalCashPaid, true), Modifier.weight(1f))
                MetricMiniItem("UPI Paid", formatInr(summary.totalUpiPaid, true), Modifier.weight(1f))
            }
            HorizontalDivider()
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricMiniItem("Credit Billed", formatInr(summary.totalCreditPurchases, true), Modifier.weight(1f))
                MetricMiniItem("Khata Received", formatInr(summary.totalPaymentsReceived, true), Modifier.weight(1f))
                MetricMiniItem("Refunds / Txns", "${formatInr(summary.totalRefunds)} (${summary.transactionCount})", Modifier.weight(1f))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (abs(diff) <= 0.05) {
                        "Ledger reconciled 100% (Cash & UPI do not add debt)"
                    } else {
                        "Ledger balance ${formatInr(summary.outstandingBalance, true)} (sync diff ${formatInr(diff, true)})"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (abs(diff) <= 0.05) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}

@Composable
private fun MetricMiniItem(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            fontFamily = MonoFamily,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CustomerTimelineRowCard(
    entry: CustomerTimelineEntry,
    udhaarSummary: UdhaarReconciledSummary? = null,
    onClick: () -> Unit
) {
    val tx = entry.record
    val methodLabel = CustomerKhataEngine.formatPaymentMethodDisplay(tx.paymentMethod)
    val badgeTitle = when (tx.txType) {
        "PURCHASE" -> tx.billNumber.ifBlank { "PURCHASE" }
        "PAYMENT" -> "PAYMENT RECEIVED"
        "REFUND" -> "REFUND ${tx.billNumber}"
        "OPENING" -> "OPENING BALANCE"
        "ADJUSTMENT_CREDIT" -> "CREDIT ADJUSTMENT"
        "ADJUSTMENT_DEBIT" -> "DEBIT ADJUSTMENT"
        else -> tx.txType
    }

    val amountColor = when {
        tx.txType == "PAYMENT" || tx.txType == "ADJUSTMENT_CREDIT" -> MaterialTheme.colorScheme.primary
        tx.txType == "REFUND" -> MaterialTheme.colorScheme.secondary
        tx.creditAmount > 0.01 -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_tx_row_${tx.id}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    Text(badgeTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    StatusPill(
                        text = methodLabel,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                    if (udhaarSummary != null) {
                        UdhaarStatusPill(udhaarSummary.record.status)
                        if (udhaarSummary.activeDisputeCount > 0) {
                            StatusPill(
                                text = "Disputed",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        }
                    } else if (tx.txType == "PURCHASE" && tx.creditAmount > 0.01) {
                        StatusPill(
                            text = "Unverified",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (tx.syncStatus != com.example.core.SyncStatus.SYNCED) {
                        StatusPill(
                            text = if (tx.syncStatus == com.example.core.SyncStatus.FAILED) "Sync Retry" else "Pending Sync",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
                Text(
                    text = when (tx.txType) {
                        "PAYMENT" -> "-${formatInr(tx.paidAmount, true)}"
                        "ADJUSTMENT_CREDIT" -> "-${formatInr(tx.creditReversedAmount, true)}"
                        else -> formatInr(tx.totalAmount, true)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    fontFamily = MonoFamily,
                    color = amountColor
                )
            }

            val upiNote = if (tx.paymentMethod.contains("UPI", ignoreCase = true) && !tx.bankVerified) {
                " • Not bank-verified"
            } else ""
            Text(
                text = formatDateTimeIst(tx.timestampMillis) + " IST • ${tx.paymentStatus}$upiNote",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (entry.decodedItems.isNotEmpty()) {
                val itemsText = entry.decodedItems.take(3).joinToString(", ") { "${it.name} ×${formatQty(it.qty)}" } +
                    if (entry.decodedItems.size > 3) " +${entry.decodedItems.size - 3} more" else ""
                Text(
                    text = itemsText,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (tx.note.isNotBlank()) {
                Text(
                    text = tx.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                val paymentBreakdown = when (tx.txType) {
                    "PURCHASE" -> "Paid ${formatInr(tx.paidAmount)} • Credit ${formatInr(tx.creditAmount)}"
                    "REFUND" -> "Refund ${formatInr(tx.refundAmount)} • Credit Rev ${formatInr(tx.creditReversedAmount)}"
                    else -> if (tx.paymentReference.isNotBlank()) "Ref: ${tx.paymentReference}" else "Ledger Entry"
                }
                Text(paymentBreakdown, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "Bal: ${formatInr(entry.runningOutstandingAfter, true)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    fontFamily = MonoFamily
                )
            }
        }
    }
}

@Composable
private fun CustomerTransactionDetailDialog(
    entry: CustomerTimelineEntry,
    udhaarSummary: UdhaarReconciledSummary? = null,
    onOpenVerifiedUdhaarReceipt: (UdhaarReconciledSummary) -> Unit = {},
    onVerifyBill: (() -> Unit)? = null,
    onOpenBill: (Bill) -> Unit,
    onRequestAdjustment: (CustomerTransactionRecord) -> Unit,
    onDismiss: () -> Unit
) {
    val tx = entry.record
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (tx.txType) {
                    "PURCHASE" -> "Bill ${tx.billNumber.ifBlank { "Details" }}"
                    "PAYMENT" -> "Payment Details"
                    "REFUND" -> "Refund / Return ${tx.billNumber}"
                    else -> "${tx.txType.replace('_', ' ')} Details"
                }
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text("Date & Time: ${formatDateTimeIst(tx.timestampMillis)} IST", style = MaterialTheme.typography.bodySmall)
                Text("Method: ${CustomerKhataEngine.formatPaymentMethodDisplay(tx.paymentMethod)} • Status: ${tx.paymentStatus}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                if (tx.syncStatus != com.example.core.SyncStatus.SYNCED) {
                    Text(
                        text = if (tx.syncStatus == com.example.core.SyncStatus.FAILED) {
                            "Cloud Sync: Saved locally • retry queued"
                        } else {
                            "Cloud Sync: Saved offline • sync pending"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                if (tx.paymentMethod.contains("UPI", ignoreCase = true) && !tx.bankVerified) {
                    Text(
                        text = "Verification: Recorded manually/locally (Not bank-verified)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (tx.paymentReference.isNotBlank()) {
                    Text("Payment Ref: ${tx.paymentReference}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                if (entry.decodedItems.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Items Purchased", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    entry.decodedItems.forEach { item ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${item.name} (${formatQty(item.qty)} × ${formatInr(item.price, true)})", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Text(formatInr(item.qty * item.price, true), style = MaterialTheme.typography.bodySmall, fontFamily = MonoFamily)
                        }
                    }
                }
                HorizontalDivider()
                if (tx.subtotal > 0.0) {
                    DetailAmtRow("Subtotal", tx.subtotal)
                }
                if (tx.discount > 0.0) {
                    DetailAmtRow("Discount", -tx.discount)
                }
                if (tx.taxAmount > 0.0) {
                    DetailAmtRow("GST Tax", tx.taxAmount)
                }
                DetailAmtRow("Total Amount", tx.totalAmount, bold = true)
                if (tx.cashAmount > 0.009) DetailAmtRow("Cash Portion", tx.cashAmount)
                if (tx.upiAmount > 0.009) DetailAmtRow("UPI Portion", tx.upiAmount)
                if (tx.creditAmount > 0.009) DetailAmtRow("Credit / Udhaar Added", tx.creditAmount)
                if (tx.refundAmount > 0.009) DetailAmtRow("Cash/UPI Refunded", tx.refundAmount)
                if (tx.creditReversedAmount > 0.009) DetailAmtRow("Credit Reversed", tx.creditReversedAmount)
                DetailAmtRow("Outstanding After Tx", entry.runningOutstandingAfter, bold = true)
                if (tx.note.isNotBlank()) {
                    Text("Note: ${tx.note}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(4.dp))
                if (udhaarSummary != null) {
                    Button(
                        onClick = { onOpenVerifiedUdhaarReceipt(udhaarSummary) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("open_verified_udhaar_receipt_button")
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Verified Udhaar Receipt (${udhaarSummary.record.receiptNumber})")
                    }
                } else if (entry.linkedBill != null && entry.linkedBill.dueAmount > 0.01 &&
                    entry.linkedBill.status != "RETURNED" && entry.linkedBill.status != "EXCHANGED" && onVerifyBill != null
                ) {
                    Button(
                        onClick = onVerifyBill,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("verify_existing_credit_bill_button")
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Verify Credit Udhaar")
                    }
                }
                if (entry.linkedBill != null) {
                    OutlinedButton(
                        onClick = { onOpenBill(entry.linkedBill) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Full Receipt / Return")
                    }
                }
                OutlinedButton(
                    onClick = { onRequestAdjustment(tx) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("record_adjustment_button")
                ) {
                    Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Record Adjustment / Reversal")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun DetailAmtRow(label: String, amount: Double, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Text(
            formatInr(amount, true),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            fontFamily = MonoFamily
        )
    }
}

@Composable
private fun AuditableAdjustmentDialog(
    customer: Customer,
    targetTx: CustomerTransactionRecord,
    onDismiss: () -> Unit,
    onConfirm: (isCreditAdjustment: Boolean, amount: Double, mode: String, reason: String) -> Unit
) {
    var isCreditAdjustment by remember { mutableStateOf(true) }
    var amountText by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("CASH") }
    var reason by remember { mutableStateOf("") }
    val parsed = amountText.toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Auditable Adjustment • ${customer.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "History is never overwritten. This creates an immutable audit adjustment linked to ${targetTx.billNumber.ifBlank { targetTx.id.take(10) }}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isCreditAdjustment,
                        onClick = { isCreditAdjustment = true },
                        label = { Text("Reduce Debt (-)", style = MaterialTheme.typography.labelSmall) }
                    )
                    FilterChip(
                        selected = !isCreditAdjustment,
                        onClick = { isCreditAdjustment = false },
                        label = { Text("Add Charge (+)", style = MaterialTheme.typography.labelSmall) }
                    )
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Adjustment Amount (₹) *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("adjustment_amount_input")
                )
                if (isCreditAdjustment) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("CASH", "UPI").forEach { m ->
                            FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m) })
                        }
                    }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason for adjustment *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("adjustment_reason_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(isCreditAdjustment, parsed, mode, reason) },
                enabled = parsed > 0.0 && reason.isNotBlank(),
                modifier = Modifier.testTag("confirm_adjustment_button")
            ) { Text("Post Adjustment") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
