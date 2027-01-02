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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.FefoEngine
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.data.Product
import com.example.data.StockBatch
import com.example.data.StockMovement
import com.example.data.StockMovementType
import com.example.ui.theme.MonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StockAdjustmentAuditDialog(
    product: Product,
    initialMode: String = "MANUAL", // MANUAL, DAMAGED, EXPIRED
    expiredCountForProduct: Double = 0.0,
    onDismiss: () -> Unit,
    onConfirm: (newStock: Double, addDamaged: Double, addExpired: Double, reason: String) -> Unit
) {
    var mode by remember(product.id, initialMode) { mutableStateOf(initialMode) }
    var qtyText by remember(product.id, initialMode) {
        mutableStateOf(
            if (initialMode == "MANUAL") formatQty(product.stockQty) else "1"
        )
    }
    var reason by remember(product.id, initialMode) { mutableStateOf("") }
    val parsed = qtyText.toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stock Correction & Audit") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    "${product.name} • Live: ${formatQty(product.stockQty)} ${product.unit} • Dmg: ${formatQty(product.damagedQty)} • Exp: ${formatQty(expiredCountForProduct)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        "MANUAL" to "Set Stock",
                        "DAMAGED" to "Damaged",
                        "EXPIRED" to "Expired"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = mode == key,
                            onClick = {
                                mode = key
                                qtyText = if (key == "MANUAL") formatQty(product.stockQty) else "1"
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it },
                    label = {
                        Text(
                            when (mode) {
                                "DAMAGED" -> "Damaged Qty to deduct (${product.unit}) *"
                                "EXPIRED" -> "Expired Qty to deduct (${product.unit}) *"
                                else -> "New Exact Stock Qty (${product.unit}) *"
                            }
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("stock_adjust_qty_input")
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Audit Reason (e.g. Physical count / Leakage)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("stock_adjust_reason_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeQty = parsed.coerceAtLeast(0.0)
                    when (mode) {
                        "DAMAGED" -> onConfirm((product.stockQty - safeQty).coerceAtLeast(0.0), safeQty, 0.0, reason)
                        "EXPIRED" -> onConfirm((product.stockQty - safeQty).coerceAtLeast(0.0), 0.0, safeQty, reason)
                        else -> onConfirm(safeQty, 0.0, 0.0, reason)
                    }
                },
                enabled = parsed >= 0.0 && (mode == "MANUAL" || parsed > 0.0)
            ) {
                Text("Save Adjustment")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ProductBatchesDialog(
    product: Product,
    batches: List<StockBatch>,
    onDismiss: () -> Unit,
    onAddBatch: (batchNo: String, expiryDate: String, qty: Double, purchasePrice: Double) -> Unit
) {
    val productBatches = remember(batches, product.id) {
        FefoEngine.sortBatchesForSale(batches.filter { it.productId == product.id && it.qtyRemaining > 0.001 })
    }
    var batchNo by remember { mutableStateOf("") }
    var expiryDate by remember { mutableStateOf("") }
    var qtyText by remember { mutableStateOf("") }
    var costText by remember { mutableStateOf(if (product.purchasePrice > 0) product.purchasePrice.toString() else "") }
    val parsedQty = qtyText.toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Batches & FEFO Order", style = MaterialTheme.typography.titleLarge)
                Text(
                    "${product.name} • Earliest expiry sells first",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                if (productBatches.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "No separate lots tracked yet (Live stock: ${formatQty(product.stockQty)} ${product.unit}" +
                                "${if (product.expiryDate.isNotBlank()) " • Exp: ${product.expiryDate}" else ""}). Add a batch below for FEFO tracking.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    productBatches.forEachIndexed { idx, batch ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${idx + 1}. ${batch.batchNo.ifBlank { "LOT" }}" + if (idx == 0) " (Next FEFO)" else "",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Exp: ${batch.expiryDate.ifBlank { "No expiry" }} • Cost ${formatInr(batch.purchasePrice)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(
                                    text = "${formatQty(batch.qtyRemaining)} ${product.unit}",
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                HorizontalDivider()
                Text("Add New Stock Batch", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = batchNo,
                        onValueChange = { batchNo = it },
                        label = { Text("Batch #") },
                        placeholder = { Text("LOT-01") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("batch_no_input")
                    )
                    OutlinedTextField(
                        value = expiryDate,
                        onValueChange = { expiryDate = it },
                        label = { Text("Expiry YYYY-MM-DD") },
                        placeholder = { Text("2027-06-30") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f).testTag("batch_expiry_input")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("+Qty *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("batch_qty_input")
                    )
                    OutlinedTextField(
                        value = costText,
                        onValueChange = { costText = it },
                        label = { Text("Cost ₹") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("batch_cost_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onAddBatch(
                        batchNo.trim(),
                        expiryDate.trim(),
                        parsedQty,
                        costText.toDoubleOrNull() ?: product.purchasePrice
                    )
                },
                enabled = parsedQty > 0.0,
                modifier = Modifier.testTag("add_batch_confirm_button")
            ) {
                Text("Add Batch")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun StockMovementsDialog(
    movements: List<StockMovement>,
    filterProductId: String? = null,
    filterProductName: String? = null,
    onDismiss: () -> Unit
) {
    val scoped = remember(movements, filterProductId) {
        if (filterProductId.isNullOrBlank()) movements
        else movements.filter { it.productId == filterProductId }
    }
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (filterProductName.isNullOrBlank()) "Stock Movement History (${scoped.size})"
                else "Movements • $filterProductName"
            )
        },
        text = {
            if (scoped.isEmpty()) {
                Text(
                    "No stock movements recorded yet. Sales, purchases, returns, and manual adjustments will appear here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                ) {
                    items(scoped.take(60), key = { it.id }) { m ->
                        val sign = if (m.qtyDelta >= 0) "+" else ""
                        val pillColor = when (m.type) {
                            StockMovementType.PURCHASE, StockMovementType.RETURN -> MaterialTheme.colorScheme.primaryContainer
                            StockMovementType.DAMAGED, StockMovementType.EXPIRED -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                        val textColor = when (m.type) {
                            StockMovementType.PURCHASE, StockMovementType.RETURN -> MaterialTheme.colorScheme.primary
                            StockMovementType.DAMAGED, StockMovementType.EXPIRED -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${m.productName} • ${m.type.name}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "${fmt.format(Date(m.timestampMillis))} • Stock ${formatQty(m.previousStock)} -> ${formatQty(m.newStock)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (m.reason.isNotBlank() || m.batchNo.isNotBlank()) {
                                        Text(
                                            listOfNotNull(
                                                m.batchNo.takeIf { it.isNotBlank() }?.let { "Batch $it" },
                                                m.reason.takeIf { it.isNotBlank() }
                                            ).joinToString(" • "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                StatusPill(
                                    text = "$sign${formatQty(m.qtyDelta)}",
                                    containerColor = pillColor,
                                    contentColor = textColor
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
