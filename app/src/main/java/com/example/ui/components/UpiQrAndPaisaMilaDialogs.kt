package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.BillMatchType
import com.example.core.UpiPaymentEngine
import com.example.core.formatDateTimeIst
import com.example.core.formatInr
import com.example.core.roundTwo
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.DetectedUpiPayment
import com.example.data.ShopSettings
import com.example.data.UpiSettings
import com.example.ui.theme.MonoFamily
import kotlin.math.abs

@Composable
fun DynamicUpiQrDialog(
    bill: Bill,
    shop: ShopSettings,
    upiSettings: UpiSettings,
    onOpenUpiSettings: () -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val resolvedUpiId = upiSettings.upiId.trim().ifBlank { shop.upiId.trim() }
    val resolvedPayee = upiSettings.payeeName.trim().ifBlank { shop.shopName.trim().ifBlank { "Dukan Store" } }
    val qrAmount = remember(bill) {
        if (bill.dueAmount > 0.01) roundTwo(bill.dueAmount) else roundTwo(bill.totalAmount)
    }
    val isOutstandingOnly = bill.dueAmount > 0.01

    val uriResult = remember(resolvedUpiId, resolvedPayee, qrAmount, bill.billNumber) {
        UpiPaymentEngine.buildUpiPaymentUri(
            upiId = resolvedUpiId,
            payeeName = resolvedPayee,
            amount = qrAmount,
            billNumber = bill.billNumber
        )
    }
    val qrBitmap = remember(uriResult) {
        uriResult.getOrNull()?.let { UpiPaymentEngine.generateQrBitmap(it, 540) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = {
            Text(
                text = "Dynamic UPI QR • ${bill.billNumber}",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                val uri = uriResult.getOrNull()
                if (uri != null && qrBitmap != null) {
                    Text(
                        text = formatInr(qrAmount, true),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (isOutstandingOnly) {
                            "Exact pending balance for ${bill.customerName}"
                        } else {
                            "Bill total for ${bill.customerName}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "UPI QR code for ${bill.billNumber} amount ${formatInr(qrAmount, true)}",
                            modifier = Modifier
                                .size(220.dp)
                                .padding(12.dp)
                                .testTag("dynamic_upi_qr_image")
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Text(resolvedPayee, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                text = resolvedUpiId,
                                fontFamily = MonoFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Note: ${bill.billNumber}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("UPI ID", resolvedUpiId))
                                onShowMessage("UPI ID copied: $resolvedUpiId")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("copy_upi_id_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy ID")
                        }
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                                runCatching { context.startActivity(intent) }
                                    .onFailure { onShowMessage("No compatible UPI app found on this device.") }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("open_upi_app_button")
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Open UPI")
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Displaying or scanning this QR does NOT prove payment. Confirm via Paisa Mila or Google Pay notification after money is received.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                } else {
                    val errText = uriResult.exceptionOrNull()?.localizedMessage
                        ?: "Configure a valid Merchant UPI ID in UPI Settings first."
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenUpiSettings()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("qr_open_upi_settings_button")
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open UPI Settings")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("close_upi_qr_dialog_button")
            ) {
                Text("Close")
            }
        }
    )
}

@Composable
fun PaisaMilaDialog(
    pendingBills: List<Bill>,
    initialBill: Bill? = null,
    onDismiss: () -> Unit,
    onConfirm: (
        bill: Bill,
        amountReceived: Double,
        paymentMethod: String,
        paymentReference: String,
        note: String
    ) -> Unit
) {
    val defaultBill = initialBill?.takeIf { it.dueAmount > 0.01 } ?: pendingBills.firstOrNull()
    var selectedBillId by remember(defaultBill?.id) { mutableStateOf(defaultBill?.id.orEmpty()) }
    var search by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("UPI") }
    var amountText by remember(selectedBillId) {
        val b = pendingBills.firstOrNull { it.id == selectedBillId } ?: initialBill
        mutableStateOf(b?.dueAmount?.let { if (it > 0.01) String.format("%.2f", it) else "" }.orEmpty())
    }
    var refText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf("") }
    var submittedOnce by remember { mutableStateOf(false) }

    val selectableBills = remember(pendingBills, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) pendingBills
        else pendingBills.filter {
            it.billNumber.lowercase().contains(q) || it.customerName.lowercase().contains(q)
        }
    }
    val selectedBill = remember(pendingBills, selectedBillId, initialBill) {
        pendingBills.firstOrNull { it.id == selectedBillId }
            ?: initialBill?.takeIf { it.id == selectedBillId }
    }
    val parsedAmount = amountText.toDoubleOrNull() ?: 0.0
    val remainingPreview = selectedBill?.let { roundTwo((it.dueAmount - parsedAmount).coerceAtLeast(0.0)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Paisa Mila — Confirm Payment") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (pendingBills.isEmpty()) {
                    Text(
                        text = "No pending bills with an outstanding balance right now. Any unpaid or partial bill will appear here for manual confirmation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    if (pendingBills.size > 3) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            label = { Text("Find bill # or customer") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text("Select pending bill", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    selectableBills.take(8).forEach { bill ->
                        val isSelected = bill.id == selectedBillId
                        Surface(
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedBillId = bill.id
                                    validationError = ""
                                }
                                .testTag("paisa_mila_bill_${bill.billNumber}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = {
                                        selectedBillId = bill.id
                                        validationError = ""
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${bill.billNumber} • ${bill.customerName}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Total ${formatInr(bill.totalAmount, true)} • Due ${formatInr(bill.dueAmount, true)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    Text("Payment method", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("UPI", "CASH", "BANK", "OTHER").forEach { option ->
                            FilterChip(
                                selected = method == option,
                                onClick = { method = option },
                                label = { Text(option) },
                                modifier = Modifier.testTag("paisa_mila_mode_$option")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = it
                            validationError = ""
                        },
                        label = { Text("Amount received (₹) *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("paisa_mila_amount_input")
                    )

                    if (selectedBill != null && parsedAmount > 0.0) {
                        val statusHint = when {
                            parsedAmount > selectedBill.dueAmount + 0.01 ->
                                "Exceeds bill due (${formatInr(selectedBill.dueAmount, true)}). Please review amount."
                            (selectedBill.dueAmount - parsedAmount) > 0.01 ->
                                "Partial payment • Remaining due: ${formatInr(remainingPreview ?: 0.0, true)}"
                            else -> "Full settlement • Remaining due: ₹0.00"
                        }
                        Text(
                            text = statusHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (parsedAmount > selectedBill.dueAmount + 0.01) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                    }

                    OutlinedTextField(
                        value = refText,
                        onValueChange = { refText = it },
                        label = { Text("UPI Ref / UTR # (optional — leave blank if unknown)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("paisa_mila_ref_input")
                    )

                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (validationError.isNotBlank()) {
                        Text(
                            text = validationError,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (pendingBills.isNotEmpty()) {
                Button(
                    enabled = !submittedOnce && selectedBill != null,
                    onClick = {
                        val bill = selectedBill
                        val amt = amountText.toDoubleOrNull() ?: 0.0
                        when {
                            bill == null -> validationError = "Please select a pending bill."
                            amt <= 0.009 -> validationError = "Enter a received amount greater than ₹0."
                            amt > bill.dueAmount + 0.01 ->
                                validationError = "Amount exceeds remaining due (${formatInr(bill.dueAmount, true)})."
                            else -> {
                                submittedOnce = true
                                onConfirm(bill, roundTwo(amt), method, refText.trim(), noteText.trim())
                                onDismiss()
                            }
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_paisa_mila_button")
                ) {
                    Text("Confirm Payment")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Cancel") }
        }
    )
}

@Composable
fun DetectedPaymentReviewDialog(
    event: DetectedUpiPayment,
    allBills: List<Bill>,
    customers: List<Customer>,
    onConfirmAllocation: (bill: Bill, amountReceived: Double, note: String) -> Unit,
    onDismissEvent: () -> Unit,
    onDismiss: () -> Unit
) {
    val matchResult = remember(event.amount, allBills) {
        UpiPaymentEngine.matchPendingBills(event.amount, allBills)
    }
    var selectedBillId by remember(event.id, matchResult) {
        mutableStateOf(
            when (matchResult.matchType) {
                BillMatchType.SINGLE_EXACT -> matchResult.exactCandidates.firstOrNull()?.id.orEmpty()
                else -> ""
            }
        )
    }
    val selectedBill = remember(selectedBillId, matchResult.allPendingBills) {
        matchResult.allPendingBills.firstOrNull { it.id == selectedBillId }
    }
    var allocateText by remember(selectedBillId, event.amount) {
        val suggested = selectedBill?.let { minOf(event.amount, it.dueAmount) } ?: event.amount
        mutableStateOf(String.format("%.2f", roundTwo(suggested)))
    }
    var errorMsg by remember { mutableStateOf("") }
    var submittedOnce by remember { mutableStateOf(false) }

    val customerMap = remember(customers) { customers.associateBy { it.id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (matchResult.matchType) {
                    BillMatchType.SINGLE_EXACT -> "Match Found — Confirm?"
                    BillMatchType.MULTIPLE_EXACT -> "Multiple Matching Bills"
                    BillMatchType.UNMATCHED -> "Unmatched Payment"
                }
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Text(
                            text = formatInr(event.amount, true),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "Sender: ${event.senderName.ifBlank { "Sender not shown" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "${event.sourceLabel} • ${formatDateTimeIst(event.postTimeMillis.takeIf { it > 0L } ?: event.detectedAtMillis)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                        )
                        Text(
                            text = "NOT bank-verified. Check Google Pay app before confirming.",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                when (matchResult.matchType) {
                    BillMatchType.SINGLE_EXACT -> {
                        Text(
                            "One pending bill matches this exact amount. Confirm to record payment — nothing is posted automatically.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    BillMatchType.MULTIPLE_EXACT -> {
                        Text(
                            "${matchResult.exactCandidates.size} pending bills match ${formatInr(event.amount, true)}. Select the exact bill manually.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    BillMatchType.UNMATCHED -> {
                        Text(
                            "No single pending bill matches ${formatInr(event.amount, true)} exactly. Pick a bill manually for partial/reviewed allocation or dismiss.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                val candidateList = if (matchResult.exactCandidates.isNotEmpty()) {
                    matchResult.exactCandidates + matchResult.allPendingBills.filter { b ->
                        matchResult.exactCandidates.none { it.id == b.id }
                    }
                } else {
                    matchResult.allPendingBills
                }

                if (candidateList.isEmpty()) {
                    Text(
                        "There are no pending bills right now. You can dismiss this notification or keep it for review later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    candidateList.take(8).forEach { bill ->
                        val isExact = abs(bill.dueAmount - event.amount) <= 0.01
                        val isSelected = bill.id == selectedBillId
                        val custPhone = customerMap[bill.customerId]?.phone.orEmpty()
                        Surface(
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                if (isSelected) 1.5.dp else 1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedBillId = bill.id
                                    errorMsg = ""
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = {
                                        selectedBillId = bill.id
                                        errorMsg = ""
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${bill.billNumber} • ${bill.customerName}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val meta = buildString {
                                        append("Due ${formatInr(bill.dueAmount, true)}")
                                        if (custPhone.isNotBlank()) append(" • $custPhone")
                                        if (isExact) append(" • EXACT MATCH")
                                    }
                                    Text(
                                        meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isExact) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (selectedBill != null) {
                        val isMismatch = abs(selectedBill.dueAmount - event.amount) > 0.01
                        if (isMismatch) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .padding(10.dp)
                            ) {
                                Text(
                                    "Amount mismatch: bill due is ${formatInr(selectedBill.dueAmount, true)}, notification says ${formatInr(event.amount, true)}. Invoice total will NOT be altered; allocate only the confirmed amount.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                        OutlinedTextField(
                            value = allocateText,
                            onValueChange = {
                                allocateText = it
                                errorMsg = ""
                            },
                            label = { Text("Amount to allocate to ${selectedBill.billNumber} (₹)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("detected_allocate_amount_input")
                        )
                    }
                }

                if (errorMsg.isNotBlank()) {
                    Text(errorMsg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (selectedBill != null) {
                Button(
                    enabled = !submittedOnce,
                    onClick = {
                        val amt = allocateText.toDoubleOrNull() ?: 0.0
                        when {
                            amt <= 0.009 -> errorMsg = "Enter a positive amount to allocate."
                            amt > selectedBill.dueAmount + 0.01 ->
                                errorMsg = "Cannot allocate more than remaining due (${formatInr(selectedBill.dueAmount, true)})."
                            else -> {
                                submittedOnce = true
                                val senderNote = event.senderName.ifBlank { "Google Pay sender" }
                                onConfirmAllocation(
                                    selectedBill,
                                    roundTwo(amt),
                                    "${event.sourceLabel} ($senderNote)"
                                )
                                onDismiss()
                            }
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_detected_payment_button")
                ) {
                    Text("Confirm & Record")
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        onDismissEvent()
                        onDismiss()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dismiss_detected_event_button")
                ) {
                    Text("Dismiss Event", color = MaterialTheme.colorScheme.error)
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Later") }
            }
        }
    )
}
