package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.CashFlowSummary
import com.example.core.computeCashFlowForWindow
import com.example.core.formatInr
import com.example.core.shareTextMessage
import com.example.data.Bill
import com.example.data.Expense
import com.example.data.RefundRecord
import com.example.data.SplitPaymentRecord
import com.example.data.SupplierPayment
import com.example.data.LedgerEntry
import com.example.ui.theme.MonoFamily
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun LinePriceEditDialog(
    productName: String,
    currentPrice: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var priceText by remember(currentPrice) { mutableStateOf(currentPrice.toString()) }
    val parsed = priceText.toDoubleOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Selling Price") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(productName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = { Text("Custom Unit Price (₹) *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("edit_line_price_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (parsed != null && parsed >= 0.0) onConfirm(parsed) },
                enabled = parsed != null && parsed >= 0.0
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun DailyClosingReportDialog(
    shopName: String,
    bills: List<Bill>,
    ledger: List<LedgerEntry>,
    expenses: List<Expense>,
    refunds: List<RefundRecord>,
    supplierPayments: List<SupplierPayment>,
    splitPayments: List<SplitPaymentRecord>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val startOfToday = remember { com.example.core.istStartOfDayMillis() }
    val todayBills = remember(bills, startOfToday) {
        bills.filter {
            ((it.createdAt ?: Timestamp.now()).toDate().time) >= startOfToday &&
                !com.example.core.isExcludedBillStatus(it.status)
        }
    }
    val cashFlow: CashFlowSummary = remember(bills, ledger, expenses, refunds, supplierPayments, splitPayments, startOfToday) {
        computeCashFlowForWindow(
            bills = bills,
            ledger = ledger,
            refunds = refunds,
            expenses = expenses,
            supplierPayments = supplierPayments,
            splitPayments = splitPayments,
            startMs = startOfToday,
            endMs = System.currentTimeMillis() + 60_000L
        )
    }
    val totalSales = todayBills.sumOf { it.totalAmount }
    val creditSales = todayBills.sumOf { it.dueAmount }
    val todayRefundsTotal = refunds.filter { it.timestampMillis >= startOfToday }.sumOf { it.refundAmount }
    val todayExpensesTotal = expenses.filter { ((it.createdAt ?: Timestamp.now()).toDate().time) >= startOfToday }.sumOf { it.amount }

    val shareReport = remember(shopName, todayBills.size, totalSales, cashFlow, todayRefundsTotal, todayExpensesTotal) {
        buildString {
            appendLine("*Daily Closing Report — $shopName*")
            appendLine("Date: ${SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata") }.format(Date())}")
            appendLine("Active Bills: ${todayBills.size}")
            appendLine("Total Sales: ${formatInr(totalSales, true)}")
            appendLine("Cash Inflow (Sales + Khata): ${formatInr(cashFlow.totalCashIn, true)}")
            appendLine("UPI Inflow (Sales + Khata): ${formatInr(cashFlow.totalUpiIn, true)}")
            appendLine("New Credit Udhaar Given: ${formatInr(creditSales, true)}")
            appendLine("Cash Refunds Paid: ${formatInr(todayRefundsTotal, true)}")
            appendLine("Shop Expenses Today: ${formatInr(todayExpensesTotal, true)}")
            appendLine("Net Cash Flow Today: ${formatInr(cashFlow.netCashFlow, true)}")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Daily Closing Report") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                ClosingRow("Active Bills Today", "${todayBills.size}")
                ClosingRow("Total Billed Sales", formatInr(totalSales, true), highlight = true)
                HorizontalDivider()
                ClosingRow("Cash Collected (Bills + Khata)", formatInr(cashFlow.totalCashIn, true))
                ClosingRow("UPI Collected (Bills + Khata)", formatInr(cashFlow.totalUpiIn, true))
                ClosingRow("Credit / Udhaar Billed", formatInr(creditSales, true))
                HorizontalDivider()
                ClosingRow("Refunds Issued", "-${formatInr(todayRefundsTotal, true)}")
                ClosingRow("Supplier Payments Out", "-${formatInr(cashFlow.supplierPaymentsOut, true)}")
                ClosingRow("Shop Expenses Out", "-${formatInr(todayExpensesTotal, true)}")
                HorizontalDivider()
                ClosingRow("Net Cash Flow Today", formatInr(cashFlow.netCashFlow, true), highlight = true)
                Text(
                    "Calculated from today's completed bills, Khata payments, split tender records, refunds, supplier payouts, and logged expenses.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = { shareTextMessage(context, "Daily Closing Report", shareReport) }) {
                Text("Share Summary")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun ClosingRow(label: String, value: String, highlight: Boolean = false) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            label,
            style = if (highlight) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = if (highlight) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            fontFamily = MonoFamily,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun RefundRecordsDialog(
    refunds: List<RefundRecord>,
    onDismiss: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Refund & Exchange Log (${refunds.size})") },
        text = {
            if (refunds.isEmpty()) {
                Text(
                    "No returns or exchanges recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)
                ) {
                    items(refunds.take(50), key = { it.id }) { rec ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(10.dp)) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "${rec.billNumber} • ${rec.customerName}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    StatusPill(
                                        text = rec.type,
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.error
                                    )
                                }
                                Text(
                                    "Refunded: ${formatInr(rec.refundAmount, true)}" +
                                        if (rec.udhaarReduced > 0.01) " • Udhaar Reversed: ${formatInr(rec.udhaarReduced, true)}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = MonoFamily
                                )
                                Text(
                                    "${fmt.format(Date(rec.timestampMillis))}${if (rec.note.isNotBlank()) " • ${rec.note}" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
