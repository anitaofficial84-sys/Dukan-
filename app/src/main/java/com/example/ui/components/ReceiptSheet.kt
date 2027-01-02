package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.CustomerKhataEngine
import com.example.core.DigitalReceiptBuilder
import com.example.core.UdhaarAckStatus
import com.example.core.UdhaarReconciledSummary
import com.example.core.formatDateShort
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.core.shareTextMessage
import com.example.data.Bill
import com.example.data.LoyaltyEvent
import com.example.data.RefundRecord
import com.example.data.ShopSettings
import com.example.data.SplitPaymentRecord
import com.example.data.decodeBillLine
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.WhatsAppGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun buildThermalReceiptText(
    bill: Bill,
    shop: ShopSettings,
    splitPayment: SplitPaymentRecord? = null,
    refundRecord: RefundRecord? = null,
    billLoyaltyEvents: List<LoyaltyEvent> = emptyList(),
    isSyncPending: Boolean = false
): String {
    val lineWidth = if (shop.printerWidth == "80mm") 40 else 32
    val divider = "-".repeat(lineWidth)
    val model = DigitalReceiptBuilder.buildModel(
        bill = bill,
        shop = shop,
        splitPayment = splitPayment,
        refundRecord = refundRecord,
        billLoyaltyEvents = billLoyaltyEvents,
        isSyncPending = isSyncPending
    )
    return buildString {
        appendLine(model.shopName.uppercase())
        if (model.shopAddress.isNotBlank()) appendLine(model.shopAddress)
        if (model.shopPhone.isNotBlank()) appendLine("Ph: ${model.shopPhone}")
        if (model.shopGst.isNotBlank()) appendLine("GSTIN: ${model.shopGst}")
        appendLine(divider)
        appendLine("Bill: ${model.billNumber}   ${model.paymentMethodLabel}")
        appendLine("Date: ${model.dateLabel}")
        appendLine("Customer: ${model.customerName}")
        appendLine("Status: ${model.status}")
        appendLine(divider)
        bill.itemsSummary.forEach { raw ->
            val item = decodeBillLine(raw) ?: return@forEach
            val amt = item.qty * item.price
            appendLine(item.name)
            appendLine("  ${formatQty(item.qty)} x ₹${String.format("%.2f", item.price)} = ₹${String.format("%.2f", amt)}")
        }
        appendLine(divider)
        appendLine("Subtotal:   ${formatInr(model.subtotal, true)}")
        if (model.discountTotal > 0.009) appendLine("Discount:  -${formatInr(model.discountTotal, true)}")
        if (model.couponCode.isNotBlank() && model.couponDiscount > 0.009) {
            appendLine("Coupon (${model.couponCode}): -${formatInr(model.couponDiscount, true)}")
        }
        if (model.pointsRedeemed > 0) appendLine("Pts Used:   ${model.pointsRedeemed} pts")
        if (model.taxAmount > 0.009) appendLine("GST Tax:    ${formatInr(model.taxAmount, true)}")
        appendLine("TOTAL:      ${formatInr(model.grandTotal, true)}")
        if (model.cashPaid > 0.009 || model.upiPaid > 0.009) {
            if (model.cashPaid > 0.009) appendLine("  Cash Paid: ${formatInr(model.cashPaid, true)}")
            if (model.upiPaid > 0.009) appendLine("  UPI Paid:  ${formatInr(model.upiPaid, true)}")
        } else {
            appendLine("Paid:       ${formatInr(model.totalPaid, true)}")
        }
        if (model.outstandingBalance > 0.009) appendLine("UDHAAR DUE: ${formatInr(model.outstandingBalance, true)}")
        if (model.refundAmount > 0.009 || model.udhaarReversed > 0.009) {
            appendLine("Refunded:   ${formatInr(model.refundAmount, true)}")
            if (model.udhaarReversed > 0.009) appendLine("Due Reversed: ${formatInr(model.udhaarReversed, true)}")
        }
        if (model.paymentReference.isNotBlank()) appendLine("Ref #: ${model.paymentReference}")
        if (model.pointsEarned > 0) appendLine("Pts Earned: +${model.pointsEarned} pts")
        if (model.shopUpiId.isNotBlank()) appendLine("UPI: ${model.shopUpiId}")
        appendLine(divider)
        appendLine(model.verificationLabel)
        appendLine("Thank you! Visit again.")
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ReceiptBottomSheet(
    bill: Bill,
    shop: ShopSettings,
    customerPhone: String? = null,
    splitPayment: SplitPaymentRecord? = null,
    refundRecord: RefundRecord? = null,
    billLoyaltyEvents: List<LoyaltyEvent> = emptyList(),
    isSyncPending: Boolean = false,
    products: List<com.example.data.Product> = emptyList(),
    onShowMessage: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
    onShowUpiQr: (() -> Unit)? = null,
    onPaisaMila: (() -> Unit)? = null,
    onReturn: (() -> Unit)? = null,
    onExchange: (() -> Unit)? = null,
    udhaarSummary: UdhaarReconciledSummary? = null,
    onVerifyCreditBill: (() -> Unit)? = null,
    onOpenVerifiedUdhaarReceipt: ((UdhaarReconciledSummary) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDigitalView by remember { mutableStateOf(true) }
    var isExporting by remember { mutableStateOf(false) }

    val model = remember(bill, shop, splitPayment, refundRecord, billLoyaltyEvents, isSyncPending, products) {
        DigitalReceiptBuilder.buildModel(
            bill = bill,
            shop = shop,
            splitPayment = splitPayment,
            refundRecord = refundRecord,
            billLoyaltyEvents = billLoyaltyEvents,
            isSyncPending = isSyncPending,
            products = products
        )
    }
    val thermalText = remember(bill, shop, splitPayment, refundRecord, billLoyaltyEvents, isSyncPending) {
        buildThermalReceiptText(bill, shop, splitPayment, refundRecord, billLoyaltyEvents, isSyncPending)
    }
    val whatsappText = remember(model) {
        DigitalReceiptBuilder.buildWhatsAppReceiptText(model)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (showDigitalView) "Digital Receipt" else "Thermal (${shop.printerWidth})",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = showDigitalView,
                        onClick = { showDigitalView = true },
                        label = { Text("Digital") },
                        modifier = Modifier.testTag("receipt_mode_digital")
                    )
                    FilterChip(
                        selected = !showDigitalView,
                        onClick = { showDigitalView = false },
                        label = { Text("Thermal") },
                        modifier = Modifier.testTag("receipt_mode_thermal")
                    )
                }
            }

            if (isSyncPending) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("receipt_sync_pending_badge")
                ) {
                    Text(
                        text = "Saved offline on device • Cloud sync pending",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            if (showDigitalView) {
                DigitalReceiptCard(model = model)
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = thermalText,
                        fontFamily = MonoFamily,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            // Primary Share Row: WhatsApp + Print/Text
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        shareTextMessage(context, "Bill ${bill.billNumber}", whatsappText, customerPhone)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("whatsapp_share_bill_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("WhatsApp")
                }
                OutlinedButton(
                    onClick = {
                        shareTextMessage(context, "Print Receipt ${bill.billNumber}", thermalText)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("print_share_bill_button")
                ) {
                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Print / Text")
                }
            }

            Spacer(Modifier.height(8.dp))
            // Offline PDF & PNG Share Row (FileProvider — zero storage permissions)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    enabled = !isExporting,
                    onClick = {
                        scope.launch {
                            isExporting = true
                            val res = withContext(Dispatchers.IO) {
                                DigitalReceiptBuilder.generatePdfFile(context, model)
                            }
                            isExporting = false
                            res.onSuccess { file ->
                                runCatching {
                                    DigitalReceiptBuilder.shareReceiptFile(context, file, "application/pdf", "Receipt ${bill.billNumber} (PDF)")
                                }.onFailure { onShowMessage?.invoke("No app available to share PDF.") }
                            }.onFailure {
                                onShowMessage?.invoke("Could not create PDF receipt.")
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("share_receipt_pdf_button")
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share PDF")
                }
                OutlinedButton(
                    enabled = !isExporting,
                    onClick = {
                        scope.launch {
                            isExporting = true
                            val res = withContext(Dispatchers.IO) {
                                DigitalReceiptBuilder.generatePngFile(context, model)
                            }
                            isExporting = false
                            res.onSuccess { file ->
                                runCatching {
                                    DigitalReceiptBuilder.shareReceiptFile(context, file, "image/png", "Receipt ${bill.billNumber} (Image)")
                                }.onFailure { onShowMessage?.invoke("No app available to share image.") }
                            }.onFailure {
                                onShowMessage?.invoke("Could not create receipt image.")
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("share_receipt_png_button")
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share Image")
                }
            }

            if (bill.status != "RETURNED" && bill.status != "EXCHANGED" && (onShowUpiQr != null || (onPaisaMila != null && bill.dueAmount > 0.01))) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    if (onShowUpiQr != null) {
                        Button(
                            onClick = onShowUpiQr,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("receipt_show_upi_qr_button")
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Show UPI QR")
                        }
                    }
                    if (onPaisaMila != null && bill.dueAmount > 0.01) {
                        OutlinedButton(
                            onClick = onPaisaMila,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("receipt_paisa_mila_button")
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Paisa Mila")
                        }
                    }
                }
            }

            if (udhaarSummary != null && onOpenVerifiedUdhaarReceipt != null) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { onOpenVerifiedUdhaarReceipt(udhaarSummary) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("receipt_open_verified_udhaar_button")
                ) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Udhaar Ack: ${UdhaarAckStatus.displayLabel(udhaarSummary.record.status)} (${udhaarSummary.record.receiptNumber})")
                }
            } else if (bill.dueAmount > 0.01 && bill.customerId.isNotBlank() &&
                bill.status != "RETURNED" && bill.status != "EXCHANGED" && onVerifyCreditBill != null
            ) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onVerifyCreditBill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("receipt_verify_credit_udhaar_button")
                ) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Verify Credit Udhaar (Customer Ack)")
                }
            }

            if (bill.status != "RETURNED" && bill.status != "EXCHANGED" && (onReturn != null || onExchange != null)) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    if (onReturn != null) {
                        OutlinedButton(
                            onClick = onReturn,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("return_bill_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Return & Restock", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (onExchange != null) {
                        OutlinedButton(
                            onClick = onExchange,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("exchange_bill_button")
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Exchange")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DigitalReceiptCard(model: DigitalReceiptBuilder.DigitalReceiptModel) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("digital_receipt_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.shopName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (model.shopAddress.isNotBlank()) {
                        Text(model.shopAddress, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (model.shopPhone.isNotBlank()) {
                        Text("Ph: ${model.shopPhone}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (model.shopGst.isNotBlank()) {
                        Text("GSTIN: ${model.shopGst}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Surface(
                    color = when (model.status) {
                        "PAID" -> MaterialTheme.colorScheme.primaryContainer
                        "RETURNED", "EXCHANGED" -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = model.status,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Bill ${model.billNumber}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(model.dateLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Customer: ${model.customerName}", style = MaterialTheme.typography.bodySmall)
                Text(model.paymentMethodLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }

            HorizontalDivider()
            model.lines.forEach { line ->
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = line.name + if (line.variant.isNotBlank()) " (${line.variant})" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${formatQty(line.qty)} ${line.unit} × ${formatInr(line.unitPrice, true)}" +
                                if (line.gstPercent > 0.0) " • GST ${line.gstPercent.toInt()}%" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = formatInr(line.lineTotal, true),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = MonoFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            HorizontalDivider()
            ReceiptSummaryRow("Subtotal", formatInr(model.subtotal, true))
            if (model.discountTotal > 0.009) {
                ReceiptSummaryRow("Discount", "-${formatInr(model.discountTotal, true)}")
            }
            if (model.couponCode.isNotBlank() && model.couponDiscount > 0.009) {
                ReceiptSummaryRow("Coupon (${model.couponCode})", "-${formatInr(model.couponDiscount, true)}")
            }
            if (model.pointsRedeemed > 0) {
                ReceiptSummaryRow("Loyalty Redeemed", "${model.pointsRedeemed} pts")
            }
            if (model.taxAmount > 0.009) {
                ReceiptSummaryRow("GST Tax", formatInr(model.taxAmount, true))
            }
            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Grand Total", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = formatInr(model.grandTotal, true),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = MonoFamily,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (model.cashPaid > 0.009) ReceiptSummaryRow("Cash Paid", formatInr(model.cashPaid, true))
            if (model.upiPaid > 0.009) ReceiptSummaryRow("UPI Paid", formatInr(model.upiPaid, true))
            if (model.cashPaid <= 0.009 && model.upiPaid <= 0.009) {
                ReceiptSummaryRow("Amount Paid", formatInr(model.totalPaid, true))
            }
            if (model.outstandingBalance > 0.009) {
                ReceiptSummaryRow(
                    "Balance Due",
                    formatInr(model.outstandingBalance, true),
                    isEmphasis = true,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (model.refundAmount > 0.009 || model.udhaarReversed > 0.009) {
                ReceiptSummaryRow("Refunded", formatInr(model.refundAmount, true))
                if (model.udhaarReversed > 0.009) {
                    ReceiptSummaryRow("Udhaar Reversed", formatInr(model.udhaarReversed, true))
                }
            }
            if (model.paymentReference.isNotBlank()) {
                ReceiptSummaryRow("Payment Ref #", model.paymentReference)
            }
            if (model.pointsEarned > 0) {
                ReceiptSummaryRow("Loyalty Earned", "+${model.pointsEarned} pts", color = MaterialTheme.colorScheme.primary)
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("receipt_verification_status")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = model.verificationLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ReceiptSummaryRow(
    label: String,
    value: String,
    isEmphasis: Boolean = false,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = if (isEmphasis) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            fontWeight = if (isEmphasis) FontWeight.Bold else FontWeight.Normal,
            color = color
        )
        Text(
            text = value,
            style = if (isEmphasis) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            fontFamily = MonoFamily,
            fontWeight = if (isEmphasis) FontWeight.Bold else FontWeight.Medium,
            color = color
        )
    }
}
