package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.SupplierPriceOffer
import com.example.core.formatDateShort
import com.example.core.formatInr
import com.example.data.PurchaseOrder
import com.example.data.Supplier
import com.example.data.SupplierPayment
import com.example.ui.theme.MonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SupplierPaymentDialog(
    supplier: Supplier,
    onDismiss: () -> Unit,
    onConfirm: (amount: Double, mode: String, note: String) -> Unit
) {
    var amountText by remember(supplier.id) { mutableStateOf(if (supplier.outstandingBalance > 0) supplier.outstandingBalance.toInt().toString() else "") }
    var mode by remember { mutableStateOf("UPI") }
    var note by remember { mutableStateOf("") }
    val parsed = amountText.toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pay Supplier • ${supplier.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Current Due: ${formatInr(supplier.outstandingBalance, true)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Payment Amount (₹) *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("supplier_pay_amount_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("UPI", "CASH", "BANK").forEach { m ->
                        FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m) })
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Reference / Bill # (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(parsed, mode, note) },
                enabled = parsed > 0.0,
                modifier = Modifier.testTag("supplier_pay_confirm_button")
            ) { Text("Record Payment") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupplierDetailSheet(
    supplier: Supplier,
    purchaseOrders: List<PurchaseOrder>,
    payments: List<SupplierPayment>,
    onPayDue: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val supPos = remember(purchaseOrders, supplier.id, supplier.name) {
        purchaseOrders.filter { it.supplierId == supplier.id || it.supplierName.equals(supplier.name, true) }
    }
    val supPayments = remember(payments, supplier.id, supplier.name) {
        payments.filter { it.supplierId == supplier.id || it.supplierName.equals(supplier.name, true) }
    }
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(supplier.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("${supplier.phone.ifBlank { "No phone" }} • ${supplier.category}", style = MaterialTheme.typography.bodySmall)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Due Balance", style = MaterialTheme.typography.labelSmall)
                    Text(
                        formatInr(supplier.outstandingBalance, true),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (supplier.outstandingBalance > 0.01) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
            }

            Button(
                onClick = onPayDue,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text("Record Payment to ${supplier.name}", fontWeight = FontWeight.Bold)
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)
            ) {
                item { Text("Payment History (${supPayments.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
                if (supPayments.isEmpty()) {
                    item { Text("No supplier payments logged yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else {
                    items(supPayments, key = { it.id }) { pay ->
                        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.padding(12.dp)) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${pay.paymentMode}${if (pay.note.isNotBlank()) " • ${pay.note}" else ""}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Text(fmt.format(Date(pay.timestampMillis)), style = MaterialTheme.typography.labelSmall)
                                }
                                Text("-${formatInr(pay.amount, true)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(4.dp))
                    Text("Purchase Orders (${supPos.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                items(supPos, key = { it.id }) { po ->
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.padding(12.dp)) {
                            Column {
                                Text("${po.poNumber} • ${po.status}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                Text("${formatDateShort(po.createdAt)} • ${po.itemCount} units", style = MaterialTheme.typography.labelSmall)
                            }
                            Text(formatInr(po.totalAmount, true), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SupplierPriceCompareDialog(
    offers: List<SupplierPriceOffer>,
    onDismiss: () -> Unit
) {
    val validOffers = remember(offers) { offers.filter { it.offers.isNotEmpty() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Purchase Price Comparison") },
        text = {
            if (validOffers.isEmpty()) {
                Text(
                    "Receive purchase orders or assign products to suppliers to compare buying prices across vendors.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)
                ) {
                    items(validOffers, key = { it.productKey }) { offerGroup ->
                        val sorted = offerGroup.offers.sortedBy { it.second }
                        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(12.dp)) {
                                Text(offerGroup.productName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                sorted.forEachIndexed { idx, (supplierName, unitCost, _) ->
                                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            "${supplierName}${if (idx == 0) " (Lowest)" else ""}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (idx == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(formatInr(unitCost, true), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, fontFamily = MonoFamily)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
