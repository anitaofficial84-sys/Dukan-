package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.example.core.DukanUpiNotificationListener
import com.example.core.GOOGLE_PAY_CONSUMER_PKG
import com.example.core.GOOGLE_PAY_MERCHANT_PKG
import com.example.core.UpiPaymentEngine
import com.example.core.formatDateTimeIst
import com.example.core.formatInr
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.example.data.PaymentAuditOrigin
import com.example.data.ShopSettings
import com.example.data.UpiPaymentSnapshot
import com.example.ui.components.CardShape28
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.MonoFamily

@Composable
fun UpiPaymentSettingsScreen(
    shop: ShopSettings,
    upiOps: UpiPaymentSnapshot,
    notificationAccessEnabled: Boolean,
    isServiceConnected: Boolean,
    onSaveUpiSettings: (payeeName: String, upiId: String) -> Unit,
    onSetDetectionEnabled: (enabled: Boolean, privacyAcknowledged: Boolean) -> Unit,
    onOpenPaisaMila: () -> Unit,
    onReviewDetected: (DetectedUpiPayment) -> Unit,
    onDismissDetected: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    var payeeName by remember(upiOps.settings.payeeName, shop.shopName) {
        mutableStateOf(upiOps.settings.payeeName.ifBlank { shop.shopName })
    }
    var upiId by remember(upiOps.settings.upiId, shop.upiId) {
        mutableStateOf(upiOps.settings.upiId.ifBlank { shop.upiId })
    }
    var upiValidationError by remember { mutableStateOf("") }
    var showTestQrDialog by remember { mutableStateOf(false) }
    var showPermissionExplainer by remember { mutableStateOf(false) }
    var consentChecked by remember(upiOps.settings.privacyAcknowledged) {
        mutableStateOf(upiOps.settings.privacyAcknowledged)
    }

    val installedGPay = remember(context) {
        DukanUpiNotificationListener.getInstalledGooglePayPackages(context)
    }
    val hasGPayConsumer = GOOGLE_PAY_CONSUMER_PKG in installedGPay
    val hasGPayMerchant = GOOGLE_PAY_MERCHANT_PKG in installedGPay

    val pendingDetections = remember(upiOps.detectedPayments) {
        upiOps.detectedPayments.filter {
            it.status == DetectedPaymentStatus.PENDING_REVIEW || it.status == DetectedPaymentStatus.UNMATCHED
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("upi_settings_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Smart UPI & Dynamic QR", style = MaterialTheme.typography.titleLarge)
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. UPI Settings Card
            item {
                SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("UPI Payment Settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "Saved locally on this device. Used to generate offline dynamic QR codes for every bill with zero paid APIs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = payeeName,
                            onValueChange = { payeeName = it },
                            label = { Text("Shop / Payee Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("upi_payee_name_input")
                        )
                        OutlinedTextField(
                            value = upiId,
                            onValueChange = {
                                upiId = it
                                upiValidationError = ""
                            },
                            label = { Text("Merchant UPI ID (VPA) *") },
                            placeholder = { Text("example: myshop@okaxis") },
                            isError = upiValidationError.isNotBlank(),
                            supportingText = if (upiValidationError.isNotBlank()) {
                                { Text(upiValidationError) }
                            } else null,
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("upi_id_input")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = {
                                    val check = UpiPaymentEngine.validateUpiId(upiId)
                                    if (!check.isValid) {
                                        upiValidationError = check.errorMessage
                                    } else {
                                        upiValidationError = ""
                                        onSaveUpiSettings(payeeName.trim(), upiId.trim())
                                    }
                                },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("save_upi_settings_button")
                            ) {
                                Text("Save UPI ID", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    val check = UpiPaymentEngine.validateUpiId(upiId)
                                    if (!check.isValid) {
                                        upiValidationError = check.errorMessage
                                    } else {
                                        upiValidationError = ""
                                        showTestQrDialog = true
                                    }
                                },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("test_upi_qr_button")
                            ) {
                                Text("Test ₹1 QR")
                            }
                        }
                    }
                }
            }

            // 2. Notification Access & Health Card
            item {
                SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text("Google Pay Alerts", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            StatusPill(
                                text = when {
                                    !notificationAccessEnabled -> "OFF"
                                    isServiceConnected -> "LISTENING"
                                    else -> "GRANTED"
                                },
                                containerColor = if (notificationAccessEnabled) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.errorContainer,
                                contentColor = if (notificationAccessEnabled) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onErrorContainer
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill(
                                text = if (hasGPayConsumer) "GPay: Installed" else "GPay: Not Found",
                                containerColor = if (hasGPayConsumer) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                            StatusPill(
                                text = if (hasGPayMerchant) "GPay Biz: Installed" else "GPay Biz: Not Found",
                                containerColor = if (hasGPayMerchant) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        if (!hasGPayConsumer && !hasGPayMerchant) {
                            Text(
                                "Google Pay was not detected on this phone. You can still generate dynamic UPI QR codes and confirm payments manually using Paisa Mila.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Enable Assisted Detection", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Strictly optional • Google Pay incoming alerts only",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = upiOps.settings.detectionEnabled && notificationAccessEnabled,
                                onCheckedChange = { wantOn ->
                                    if (wantOn) {
                                        if (!notificationAccessEnabled) {
                                            showPermissionExplainer = true
                                        } else {
                                            onSetDetectionEnabled(true, true)
                                        }
                                    } else {
                                        onSetDetectionEnabled(false, upiOps.settings.privacyAcknowledged)
                                    }
                                },
                                modifier = Modifier.testTag("upi_detection_toggle")
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { showPermissionExplainer = true },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("open_notification_access_button")
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (notificationAccessEnabled) "Manage Access" else "Enable Access")
                            }
                            OutlinedButton(
                                onClick = onOpenPaisaMila,
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("upi_settings_paisa_mila_button")
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Paisa Mila")
                            }
                        }

                        if (notificationAccessEnabled) {
                            TextButton(
                                onClick = {
                                    onSetDetectionEnabled(false, upiOps.settings.privacyAcknowledged)
                                    DukanUpiNotificationListener.openNotificationAccessSettings(context)
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("revoke_notification_access_button")
                            ) {
                                Text(
                                    "Disable & Revoke Notification Access",
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // 3. Step-by-Step Setup & Privacy Explanation (Steps 1–7)
            item {
                SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("How It Works & Privacy (Steps 1–7)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        val steps = listOf(
                            "1. Save your Merchant UPI ID above and test the ₹1 QR.",
                            "2. Show the bill's Dynamic UPI QR to your customer to scan.",
                            "3. (Optional) Grant Android Notification Access for Dukan.",
                            "4. Dukan reads ONLY verified Google Pay & Google Pay Business incoming payment alerts.",
                            "5. Outgoing payments, OTPs, promos, bank alerts, and all other apps are ignored.",
                            "6. Matched payments ALWAYS ask for your confirmation before updating bills or Khata.",
                            "7. Notifications stay strictly on this device — never uploaded, never bank-verified. Manual Paisa Mila always works even if access is OFF."
                        )
                        steps.forEach { step ->
                            Text(
                                text = step,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(
                                    "Important: Detected notifications are assisted hints only and are NOT bank-verified settlement proofs. Raw notification body text is never stored.",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }

            // 4. Detected Payments Queue
            item {
                Text(
                    "Detected Payments Pending Review (${pendingDetections.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (pendingDetections.isEmpty()) {
                item {
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "No pending Google Pay payment alerts. Use Paisa Mila anytime to manually confirm a payment.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(pendingDetections, key = { it.id }) { event ->
                    SoftCard(
                        shape = CardShape28,
                        onClick = { onReviewDetected(event) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detected_payment_card_${event.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${formatInr(event.amount, true)} • ${event.senderName.ifBlank { "Sender not shown" }}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "${event.sourceLabel} • ${formatDateTimeIst(event.postTimeMillis.takeIf { it > 0L } ?: event.detectedAtMillis)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    if (event.status == DetectedPaymentStatus.UNMATCHED) "Unmatched • Tap to assign bill" else "Tap to review & confirm",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = { onDismissDetected(event.id) },
                                modifier = Modifier.testTag("dismiss_queue_event_${event.id}")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss payment alert")
                            }
                        }
                    }
                }
            }

            // 5. Confirmation Audit History
            item {
                Text(
                    "Payment Confirmation Log (${upiOps.auditHistory.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            if (upiOps.auditHistory.isEmpty()) {
                item {
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Confirmed Paisa Mila and Google Pay-assisted settlements will appear here with timestamps and remaining balances.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(upiOps.auditHistory.take(40), key = { it.id }) { audit ->
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "${audit.billNumber} • ${audit.customerName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    formatInr(audit.amountReceived, true),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            val originLabel = if (audit.origin == PaymentAuditOrigin.NOTIFICATION_ASSISTED) {
                                "Google Pay notification (assisted)"
                            } else {
                                "Manual Paisa Mila"
                            }
                            val syncLabel = when (audit.syncStatus) {
                                com.example.core.SyncStatus.SYNCED -> "Cloud synced"
                                com.example.core.SyncStatus.FAILED -> "Sync retry queued"
                                else -> "Pending cloud sync"
                            }
                            val bankLabel = if (audit.bankVerified) "Bank-verified" else "Not bank-verified"
                            Text(
                                "${audit.paymentMethod} • $originLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "$syncLabel • $bankLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (audit.syncStatus == com.example.core.SyncStatus.SYNCED) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                }
                            )
                            if (audit.senderName.isNotBlank() || audit.paymentReference.isNotBlank()) {
                                val extra = listOfNotNull(
                                    audit.senderName.takeIf { it.isNotBlank() }?.let { "Sender: $it" },
                                    audit.paymentReference.takeIf { it.isNotBlank() }?.let { "Ref: $it" }
                                ).joinToString(" • ")
                                Text(extra, style = MaterialTheme.typography.labelSmall, fontFamily = MonoFamily)
                            }
                            Text(
                                "Confirmed ${formatDateTimeIst(audit.confirmationTimestampMillis)} • Remaining due: ${formatInr(audit.remainingOutstandingAfter, true)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTestQrDialog) {
        val testUri = remember(upiId, payeeName) {
            UpiPaymentEngine.buildUpiPaymentUri(
                upiId = upiId,
                payeeName = payeeName.ifBlank { shop.shopName },
                amount = 1.0,
                billNumber = "TEST-UPI"
            ).getOrNull()
        }
        val testBmp = remember(testUri) {
            testUri?.let { UpiPaymentEngine.generateQrBitmap(it, 480) }
        }
        AlertDialog(
            onDismissRequest = { showTestQrDialog = false },
            title = { Text("Test ₹1 UPI QR") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (testBmp != null) {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Image(
                                bitmap = testBmp.asImageBitmap(),
                                contentDescription = "Test ₹1 UPI QR code",
                                modifier = Modifier
                                    .size(200.dp)
                                    .padding(10.dp)
                            )
                        }
                        Text(upiId.trim(), fontFamily = MonoFamily, style = MaterialTheme.typography.bodySmall)
                        Text(
                            "Scan from another phone to confirm your Merchant UPI ID resolves correctly before billing customers.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text("Could not generate test QR. Please verify your UPI ID format.")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showTestQrDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Done") }
            }
        )
    }

    if (showPermissionExplainer) {
        AlertDialog(
            onDismissRequest = { showPermissionExplainer = false },
            title = { Text("Notification Access Disclosure") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "To assist with incoming UPI payment alerts, Android requires Notification Access. Before continuing:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    HorizontalDivider()
                    Text("• Dukan reads ONLY verified Google Pay & Google Pay Business incoming payment notifications.", style = MaterialTheme.typography.bodySmall)
                    Text("• OTPs, bank SMS, chats, promos, outgoing payments, and other apps are completely ignored.", style = MaterialTheme.typography.bodySmall)
                    Text("• Nothing is uploaded to any server. Raw notification body text is never stored.", style = MaterialTheme.typography.bodySmall)
                    Text("• This feature is strictly optional — manual Paisa Mila always works without it.", style = MaterialTheme.typography.bodySmall)
                    Text("• You can revoke access anytime inside Android Settings or from this screen.", style = MaterialTheme.typography.bodySmall)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = consentChecked,
                            onCheckedChange = { consentChecked = it },
                            modifier = Modifier.testTag("upi_privacy_consent_checkbox")
                        )
                        Text(
                            "I understand notifications are local-only hints and not bank-verified proof.",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = consentChecked,
                    onClick = {
                        showPermissionExplainer = false
                        onSetDetectionEnabled(true, true)
                        DukanUpiNotificationListener.openNotificationAccessSettings(context)
                        onShowMessage("Enable 'Dukan Smart UPI Payment Detection' in Android settings.")
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("proceed_notification_settings_button")
                ) {
                    Text("Open Android Settings")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPermissionExplainer = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Not Now") }
            }
        )
    }
}
