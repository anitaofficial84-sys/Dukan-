package com.example.ui.components

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmsFailed
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.PendingCreditCheckoutDraft
import com.example.core.PinVerifyOutcome
import com.example.core.UdhaarAckMethod
import com.example.core.UdhaarAckStatus
import com.example.core.UdhaarDisputeCategory
import com.example.core.UdhaarDisputeStatus
import com.example.core.UdhaarHistoryFilter
import com.example.core.UdhaarItemSnapshot
import com.example.core.UdhaarReconciledSummary
import com.example.core.VerifiedUdhaarEngine
import com.example.core.formatDateTimeIst
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.core.roundTwo
import com.example.core.shareTextMessage
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.Product
import com.example.data.ShopSettings
import com.example.data.UdhaarDisputeEntity
import com.example.data.VerifiedUdhaarRecordEntity
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.WhatsAppGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun VerifiedUdhaarFlowDialog(
    draft: PendingCreditCheckoutDraft? = null,
    existingBill: Bill? = null,
    existingCustomer: Customer? = null,
    products: List<Product> = emptyList(),
    shop: ShopSettings,
    shopkeeperUid: String,
    shopkeeperEmail: String,
    hasCustomerPin: suspend (String) -> Boolean,
    getPinLockRemainingMs: suspend (String) -> Long,
    onSetupCustomerPin: suspend (customerId: String, rawPin: String) -> Result<Unit>,
    onVerifyCustomerPin: suspend (customerId: String, candidatePin: String) -> Result<PinVerifyOutcome>,
    onSubmitCheckoutDraft: suspend (
        draft: PendingCreditCheckoutDraft,
        ackMethod: String,
        signatureBitmap: Bitmap?,
        consentStatement: String,
        customerAcknowledged: Boolean,
        shopkeeperConfirmed: Boolean,
        saveAsUnverified: Boolean,
        customerDeclined: Boolean,
        cancelWithoutCredit: Boolean,
        notes: String
    ) -> Result<Pair<Bill?, VerifiedUdhaarRecordEntity?>>,
    onSubmitExistingBill: suspend (
        bill: Bill,
        customer: Customer,
        ackMethod: String,
        signatureBitmap: Bitmap?,
        consentStatement: String,
        customerAcknowledged: Boolean,
        shopkeeperConfirmed: Boolean,
        saveAsUnverified: Boolean,
        customerDeclined: Boolean,
        notes: String
    ) -> Result<VerifiedUdhaarRecordEntity>,
    resolveSignatureFile: (String) -> File?,
    onOpenReceiptDetail: ((VerifiedUdhaarRecordEntity) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val customer = draft?.customer ?: existingCustomer
    val billNumber = draft?.previewBillNumber ?: existingBill?.billNumber.orEmpty()
    val timestampMillis = draft?.timestampMillis ?: existingBill?.createdAt?.toDate()?.time ?: System.currentTimeMillis()
    val items: List<UdhaarItemSnapshot> = remember(draft, existingBill, products) {
        draft?.items ?: existingBill?.let { VerifiedUdhaarEngine.snapshotsFromBill(it, products) }.orEmpty()
    }
    val subtotal = draft?.subtotal ?: existingBill?.subtotal ?: 0.0
    val discount = draft?.totalDiscount ?: existingBill?.discount ?: 0.0
    val taxAmount = draft?.taxAmount ?: existingBill?.taxAmount ?: 0.0
    val grandTotal = draft?.grandTotal ?: existingBill?.totalAmount ?: 0.0
    val paidNow = draft?.paidNow ?: existingBill?.paidAmount ?: 0.0
    val newCredit = draft?.newCreditAmount ?: existingBill?.dueAmount ?: 0.0
    val previousDue = draft?.previousOutstandingBalance
        ?: roundTwo(((customer?.udhaarBalance ?: 0.0) - newCredit).coerceAtLeast(0.0))
    val combinedAfter = roundTwo(previousDue + newCredit)
    val customerId = customer?.id.orEmpty()

    if (customer == null || newCredit <= 0.01) {
        onDismiss()
        return
    }

    var step by remember { mutableIntStateOf(1) } // 1 = Pre-Check, 2 = Customer Review, 3 = Shopkeeper Confirm, 4 = Receipt
    var selectedMethod by remember { mutableStateOf(UdhaarAckMethod.DIGITAL_SIGNATURE) }
    var consentChecked by remember { mutableStateOf(false) }
    var signatureBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var notesText by remember { mutableStateOf(draft?.notes.orEmpty()) }

    // Customer ACK PIN state
    var pinConfigured by remember(customerId) { mutableStateOf(false) }
    var pinCheckingConfig by remember(customerId) { mutableStateOf(true) }
    var pinSetupMode by remember { mutableStateOf(false) }
    var pinVerifyInput by remember { mutableStateOf("") }
    var pinSetupInput by remember { mutableStateOf("") }
    var pinSetupConfirm by remember { mutableStateOf("") }
    var pinVerified by remember { mutableStateOf(false) }
    var pinLockRemainingMs by remember { mutableStateOf(0L) }
    var pinFeedback by remember { mutableStateOf<String?>(null) }
    var pinFeedbackIsError by remember { mutableStateOf(false) }

    // Decision path entering Step 3
    var pathCustomerDeclined by remember { mutableStateOf(false) }
    var pathSaveAsUnverified by remember { mutableStateOf(false) }

    var isSubmitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }
    var completedRecord by remember { mutableStateOf<VerifiedUdhaarRecordEntity?>(null) }
    var completedBill by remember { mutableStateOf<Bill?>(existingBill) }

    val otpStatus = remember { VerifiedUdhaarEngine.checkOtpProviderAvailability() }

    LaunchedEffect(customerId) {
        if (customerId.isNotBlank()) {
            pinCheckingConfig = true
            pinConfigured = hasCustomerPin(customerId)
            pinLockRemainingMs = getPinLockRemainingMs(customerId)
            pinSetupMode = !pinConfigured
            pinCheckingConfig = false
        }
    }

    LaunchedEffect(pinLockRemainingMs) {
        if (pinLockRemainingMs > 0L) {
            delay(1000L)
            pinLockRemainingMs = (pinLockRemainingMs - 1000L).coerceAtLeast(0L)
        }
    }

    BackHandler {
        if (!isSubmitting) {
            when (step) {
                2 -> step = 1
                3 -> step = 2
                else -> onDismiss()
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 560.dp)
                .heightIn(max = 760.dp)
                .testTag("verified_udhaar_flow_dialog")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header with Step Indicator
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VerifiedUser,
                                    contentDescription = "Verified Udhaar",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = when (step) {
                                        1 -> "Step 1/4 • Shopkeeper Pre-Check"
                                        2 -> "Step 2/4 • Customer Review & Ack"
                                        3 -> "Step 3/4 • Shopkeeper Confirm"
                                        else -> "Step 4/4 • Udhaar Receipt"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "${customer.name} • $billNumber",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { if (!isSubmitting) onDismiss() },
                            modifier = Modifier.testTag("udhaar_flow_close_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close dialog")
                        }
                    }
                }

                // Body
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    UdhaarDisclaimerBanner()

                    when (step) {
                        1 -> {
                            UdhaarFinancialSummaryCard(
                                customerName = customer.name,
                                customerPhone = customer.phone,
                                billNumber = billNumber,
                                timestampMillis = timestampMillis,
                                previousDue = previousDue,
                                grandTotal = grandTotal,
                                paidNow = paidNow,
                                newCredit = newCredit,
                                combinedAfter = combinedAfter
                            )
                            UdhaarItemsSnapshotCard(
                                items = items,
                                subtotal = subtotal,
                                discount = discount,
                                taxAmount = taxAmount,
                                grandTotal = grandTotal
                            )
                        }

                        2 -> {
                            // Customer-Facing High-Contrast Summary
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(14.dp)
                                ) {
                                    Text(
                                        text = "FOR CUSTOMER REVIEW (${customer.name})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "${formatDateTimeIst(timestampMillis)} IST • ${shop.shopName.ifBlank { "My Dukan" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                    UdhaarKeyValueRow("Items Total (${items.size} items)", formatInr(grandTotal, true))
                                    UdhaarKeyValueRow("Paid Today", formatInr(paidNow, true))
                                    UdhaarKeyValueRow("Previous Udhaar Balance", formatInr(previousDue, true))
                                    UdhaarKeyValueRow(
                                        "New Credit Added Today",
                                        formatInr(newCredit, true),
                                        bold = true,
                                        valueColor = MaterialTheme.colorScheme.error
                                    )
                                    UdhaarKeyValueRow(
                                        "Total Udhaar After Bill",
                                        formatInr(combinedAfter, true),
                                        bold = true,
                                        valueColor = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            UdhaarItemsSnapshotCard(
                                items = items,
                                subtotal = subtotal,
                                discount = discount,
                                taxAmount = taxAmount,
                                grandTotal = grandTotal
                            )

                            // Consent checkbox
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (consentChecked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                onClick = { consentChecked = !consentChecked },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("udhaar_consent_card")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Checkbox(
                                        checked = consentChecked,
                                        onCheckedChange = { consentChecked = it },
                                        modifier = Modifier.testTag("udhaar_customer_consent_checkbox")
                                    )
                                    Text(
                                        text = VerifiedUdhaarEngine.DEFAULT_CONSENT_STATEMENT,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            // Verification Method Tabs
                            Text(
                                text = "Choose Acknowledgement Method",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item {
                                    FilterChip(
                                        selected = selectedMethod == UdhaarAckMethod.DIGITAL_SIGNATURE,
                                        onClick = { selectedMethod = UdhaarAckMethod.DIGITAL_SIGNATURE },
                                        leadingIcon = {
                                            Icon(Icons.Default.Draw, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text("Digital Signature") },
                                        modifier = Modifier.testTag("udhaar_method_signature")
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = selectedMethod == UdhaarAckMethod.CUSTOMER_PIN,
                                        onClick = { selectedMethod = UdhaarAckMethod.CUSTOMER_PIN },
                                        leadingIcon = {
                                            Icon(Icons.Default.Pin, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text("Customer ACK PIN") },
                                        modifier = Modifier.testTag("udhaar_method_pin")
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = selectedMethod == UdhaarAckMethod.OTP_UNAVAILABLE,
                                        onClick = { selectedMethod = UdhaarAckMethod.OTP_UNAVAILABLE },
                                        leadingIcon = {
                                            Icon(Icons.Default.SmsFailed, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text("OTP (Unavailable)") },
                                        modifier = Modifier.testTag("udhaar_method_otp")
                                    )
                                }
                            }

                            when (selectedMethod) {
                                UdhaarAckMethod.DIGITAL_SIGNATURE -> {
                                    SignaturePad(
                                        customerName = customer.name,
                                        onSignatureChanged = { signatureBitmap = it }
                                    )
                                }

                                UdhaarAckMethod.CUSTOMER_PIN -> {
                                    CustomerAckPinSection(
                                        customerName = customer.name,
                                        isLoadingConfig = pinCheckingConfig,
                                        pinConfigured = pinConfigured,
                                        pinSetupMode = pinSetupMode,
                                        pinVerified = pinVerified,
                                        pinLockRemainingMs = pinLockRemainingMs,
                                        verifyInput = pinVerifyInput,
                                        setupInput = pinSetupInput,
                                        setupConfirmInput = pinSetupConfirm,
                                        feedback = pinFeedback,
                                        feedbackIsError = pinFeedbackIsError,
                                        onVerifyInputChange = {
                                            if (it.length <= 6 && it.all(Char::isDigit)) pinVerifyInput = it
                                        },
                                        onSetupInputChange = {
                                            if (it.length <= 6 && it.all(Char::isDigit)) pinSetupInput = it
                                        },
                                        onSetupConfirmChange = {
                                            if (it.length <= 6 && it.all(Char::isDigit)) pinSetupConfirm = it
                                        },
                                        onToggleSetupMode = { resetMode ->
                                            pinSetupMode = resetMode
                                            pinFeedback = null
                                            pinFeedbackIsError = false
                                            pinSetupInput = ""
                                            pinSetupConfirm = ""
                                            if (resetMode) pinVerified = false
                                        },
                                        onSavePin = {
                                            if (pinSetupInput != pinSetupConfirm) {
                                                pinFeedback = "PINs do not match."
                                                pinFeedbackIsError = true
                                                return@CustomerAckPinSection
                                            }
                                            scope.launch {
                                                onSetupCustomerPin(customerId, pinSetupInput)
                                                    .onSuccess {
                                                        pinConfigured = true
                                                        pinSetupMode = false
                                                        pinLockRemainingMs = 0L
                                                        pinVerifyInput = ""
                                                        pinSetupInput = ""
                                                        pinSetupConfirm = ""
                                                        pinVerified = true
                                                        pinFeedback = "Customer ACK PIN set and verified for this transaction."
                                                        pinFeedbackIsError = false
                                                    }
                                                    .onFailure { err ->
                                                        pinFeedback = err.localizedMessage ?: "Invalid PIN."
                                                        pinFeedbackIsError = true
                                                    }
                                            }
                                        },
                                        onVerifyPin = {
                                            scope.launch {
                                                onVerifyCustomerPin(customerId, pinVerifyInput)
                                                    .onSuccess { outcome ->
                                                        when (outcome) {
                                                            is PinVerifyOutcome.Verified -> {
                                                                pinVerified = true
                                                                pinLockRemainingMs = 0L
                                                                pinVerifyInput = ""
                                                                pinFeedback = "Customer ACK PIN verified."
                                                                pinFeedbackIsError = false
                                                            }
                                                            is PinVerifyOutcome.Mismatch -> {
                                                                pinVerified = false
                                                                pinFeedback = if (outcome.isNowLocked) {
                                                                    pinLockRemainingMs = outcome.updatedEntity.lockedUntilMillis - System.currentTimeMillis()
                                                                    "Too many incorrect attempts. Locked for 15 minutes."
                                                                } else {
                                                                    "Incorrect PIN (${outcome.attemptsRemaining} attempt(s) left)."
                                                                }
                                                                pinFeedbackIsError = true
                                                            }
                                                            is PinVerifyOutcome.Locked -> {
                                                                pinVerified = false
                                                                pinLockRemainingMs = outcome.remainingMillis
                                                                pinFeedback = "PIN locked. Wait or use Shopkeeper Reset PIN."
                                                                pinFeedbackIsError = true
                                                            }
                                                            PinVerifyOutcome.NotConfigured -> {
                                                                pinConfigured = false
                                                                pinSetupMode = true
                                                                pinFeedback = "No PIN set for ${customer.name}. Set up PIN first."
                                                                pinFeedbackIsError = true
                                                            }
                                                        }
                                                    }
                                                    .onFailure { err ->
                                                        pinFeedback = err.localizedMessage ?: "PIN verification error."
                                                        pinFeedbackIsError = true
                                                    }
                                            }
                                        }
                                    )
                                }

                                else -> {
                                    // Honest OTP Unavailability State — never fake or generate local OTPs
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("udhaar_otp_unavailable_card")
                                    ) {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.padding(14.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.SmsFailed,
                                                    contentDescription = "OTP unavailable",
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                                Text(
                                                    text = otpStatus.statusLabel,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            }
                                            Text(
                                                text = otpStatus.detail,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = notesText,
                                onValueChange = { notesText = it },
                                label = { Text("Acknowledgement Note (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        3 -> {
                            // Step 3: Explicit Shopkeeper Confirmation
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(14.dp)
                                ) {
                                    Text(
                                        text = "Shopkeeper Confirmation",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Signed-in Shopkeeper: ${shopkeeperEmail.ifBlank { shopkeeperUid.ifBlank { "Not signed in" } }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    HorizontalDivider()
                                    val summaryStatus = when {
                                        pathCustomerDeclined -> "Customer Declined Acknowledgement"
                                        pathSaveAsUnverified -> "Saving Without Customer Acknowledgement (Unverified)"
                                        else -> "Customer Acknowledged via ${UdhaarAckMethod.displayLabel(selectedMethod)}"
                                    }
                                    StatusPill(
                                        text = summaryStatus,
                                        containerColor = when {
                                            pathCustomerDeclined -> MaterialTheme.colorScheme.errorContainer
                                            pathSaveAsUnverified -> MaterialTheme.colorScheme.secondaryContainer
                                            else -> Color(0xFFDCFCE7)
                                        },
                                        contentColor = when {
                                            pathCustomerDeclined -> MaterialTheme.colorScheme.error
                                            pathSaveAsUnverified -> MaterialTheme.colorScheme.onSecondaryContainer
                                            else -> Color(0xFF166534)
                                        }
                                    )
                                    UdhaarKeyValueRow("Customer", customer.name)
                                    UdhaarKeyValueRow("Previous Due", formatInr(previousDue, true))
                                    UdhaarKeyValueRow("New Credit", formatInr(newCredit, true), bold = true)
                                    UdhaarKeyValueRow("Total After Bill", formatInr(combinedAfter, true), bold = true)

                                    if (signatureBitmap != null && !pathCustomerDeclined && !pathSaveAsUnverified) {
                                        Text("Captured Signature Preview:", style = MaterialTheme.typography.labelSmall)
                                        Image(
                                            bitmap = signatureBitmap!!.asImageBitmap(),
                                            contentDescription = "Customer signature preview",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(90.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color.White)
                                        )
                                    }

                                    if (pathCustomerDeclined) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = if (draft != null) {
                                                    "Customer declined acknowledgement. Cancelling now creates ZERO bills and ZERO udhaar — you can switch to Cash/UPI in POS."
                                                } else {
                                                    "Customer declined acknowledgement for ${formatInr(newCredit, true)}. Log as Customer Declined or dismiss."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.padding(10.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            // Step 4: Instant Verified Udhaar Receipt
                            val rec = completedRecord
                            if (rec != null) {
                                val sigBmp = rememberLoadedSignatureBitmap(resolveSignatureFile, rec.signatureRelativePath)
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(14.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column {
                                                Text(
                                                    text = rec.receiptNumber,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = MonoFamily
                                                )
                                                Text(
                                                    text = "Bill ${rec.billNumber} (v${rec.billVersion})",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            UdhaarStatusPill(rec.status)
                                        }
                                        HorizontalDivider()
                                        UdhaarKeyValueRow("Customer", rec.customerName)
                                        UdhaarKeyValueRow("Previous Due", formatInr(rec.previousOutstandingBalance, true))
                                        UdhaarKeyValueRow("New Credit Added", formatInr(rec.newCreditAmount, true), bold = true)
                                        UdhaarKeyValueRow("Ack Method", UdhaarAckMethod.displayLabel(rec.ackMethod))
                                        if (rec.customerAckAtMillis > 0L) {
                                            UdhaarKeyValueRow("Customer Ack", "${formatDateTimeIst(rec.customerAckAtMillis)} IST")
                                        }
                                        if (rec.shopkeeperConfirmedAtMillis > 0L) {
                                            UdhaarKeyValueRow(
                                                "Shopkeeper Conf.",
                                                "${rec.shopkeeperEmail.ifBlank { rec.shopkeeperUid }} (${formatDateTimeIst(rec.shopkeeperConfirmedAtMillis)} IST)"
                                            )
                                        }
                                        if (sigBmp != null) {
                                            Text(
                                                text = "Stored Signature (SHA-256: ${rec.signatureSha256.take(16)}…)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Image(
                                                bitmap = sigBmp.asImageBitmap(),
                                                contentDescription = "Customer signature on receipt",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(90.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Color.White)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!submitError.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = submitError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                HorizontalDivider()
                // Footer Actions
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    when (step) {
                        1 -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = onDismiss,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("udhaar_step1_cancel")
                                ) { Text("Cancel") }
                                Button(
                                    onClick = { step = 2 },
                                    modifier = Modifier
                                        .weight(1.4f)
                                        .heightIn(min = 48.dp)
                                        .testTag("udhaar_step1_continue")
                                ) { Text("Hand to Customer") }
                            }
                        }

                        2 -> {
                            val ackMethodReady = when (selectedMethod) {
                                UdhaarAckMethod.DIGITAL_SIGNATURE -> signatureBitmap != null
                                UdhaarAckMethod.CUSTOMER_PIN -> pinVerified
                                else -> false
                            }
                            Button(
                                onClick = {
                                    pathCustomerDeclined = false
                                    pathSaveAsUnverified = false
                                    submitError = null
                                    step = 3
                                },
                                enabled = consentChecked && ackMethodReady,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("udhaar_step2_ack_proceed")
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Continue to Shopkeeper Confirm")
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        pathCustomerDeclined = true
                                        pathSaveAsUnverified = false
                                        submitError = null
                                        step = 3
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("udhaar_step2_decline")
                                ) {
                                    Text("Declined", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        pathCustomerDeclined = false
                                        pathSaveAsUnverified = true
                                        submitError = null
                                        step = 3
                                    },
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .heightIn(min = 48.dp)
                                        .testTag("udhaar_step2_unverified")
                                ) {
                                    Text("Save Unverified", maxLines = 1)
                                }
                            }
                        }

                        3 -> {
                            if (pathCustomerDeclined) {
                                Button(
                                    onClick = {
                                        if (draft != null) {
                                            isSubmitting = true
                                            submitError = null
                                            scope.launch {
                                                onSubmitCheckoutDraft(
                                                    draft,
                                                    UdhaarAckMethod.CUSTOMER_DECLINED,
                                                    null,
                                                    VerifiedUdhaarEngine.DEFAULT_CONSENT_STATEMENT,
                                                    false,
                                                    false,
                                                    false,
                                                    true,
                                                    true,
                                                    notesText
                                                ).onSuccess {
                                                    isSubmitting = false
                                                    onDismiss()
                                                }.onFailure { err ->
                                                    isSubmitting = false
                                                    submitError = err.localizedMessage ?: "Failed to cancel."
                                                }
                                            }
                                        } else {
                                            onDismiss()
                                        }
                                    },
                                    enabled = !isSubmitting,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("udhaar_cancel_no_credit_button")
                                ) {
                                    Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (draft != null) "Cancel Without Creating Credit" else "Close Without Saving")
                                }

                                OutlinedButton(
                                    onClick = {
                                        isSubmitting = true
                                        submitError = null
                                        scope.launch {
                                            val result = if (draft != null) {
                                                onSubmitCheckoutDraft(
                                                    draft,
                                                    UdhaarAckMethod.CUSTOMER_DECLINED,
                                                    null,
                                                    VerifiedUdhaarEngine.DEFAULT_CONSENT_STATEMENT,
                                                    false,
                                                    true,
                                                    false,
                                                    true,
                                                    false,
                                                    notesText
                                                )
                                            } else {
                                                onSubmitExistingBill(
                                                    existingBill!!,
                                                    customer,
                                                    UdhaarAckMethod.CUSTOMER_DECLINED,
                                                    null,
                                                    VerifiedUdhaarEngine.DEFAULT_CONSENT_STATEMENT,
                                                    false,
                                                    true,
                                                    false,
                                                    true,
                                                    notesText
                                                ).map { existingBill to it }
                                            }
                                            isSubmitting = false
                                            result.onSuccess { (bill, rec) ->
                                                completedBill = bill
                                                completedRecord = rec
                                                step = 4
                                            }.onFailure { err ->
                                                submitError = err.localizedMessage ?: "Could not save declined record."
                                            }
                                        }
                                    },
                                    enabled = !isSubmitting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("udhaar_save_declined_anyway_button")
                                ) {
                                    Text("Record Credit as Customer Declined")
                                }
                            } else {
                                val confirmLabel = when {
                                    isSubmitting -> "Saving…"
                                    pathSaveAsUnverified -> "Confirm & Save Unverified Credit"
                                    else -> "Confirm & Issue Verified Udhaar"
                                }
                                Button(
                                    onClick = {
                                        isSubmitting = true
                                        submitError = null
                                        scope.launch {
                                            val isCustAck = !pathSaveAsUnverified
                                            val methodUsed = if (pathSaveAsUnverified) UdhaarAckMethod.NONE else selectedMethod
                                            val result = if (draft != null) {
                                                onSubmitCheckoutDraft(
                                                    draft,
                                                    methodUsed,
                                                    signatureBitmap,
                                                    VerifiedUdhaarEngine.DEFAULT_CONSENT_STATEMENT,
                                                    isCustAck,
                                                    true,
                                                    pathSaveAsUnverified,
                                                    false,
                                                    false,
                                                    notesText
                                                )
                                            } else {
                                                onSubmitExistingBill(
                                                    existingBill!!,
                                                    customer,
                                                    methodUsed,
                                                    signatureBitmap,
                                                    VerifiedUdhaarEngine.DEFAULT_CONSENT_STATEMENT,
                                                    isCustAck,
                                                    true,
                                                    pathSaveAsUnverified,
                                                    false,
                                                    notesText
                                                ).map { existingBill to it }
                                            }
                                            isSubmitting = false
                                            result.onSuccess { (bill, rec) ->
                                                completedBill = bill
                                                completedRecord = rec
                                                step = 4
                                            }.onFailure { err ->
                                                submitError = err.localizedMessage ?: "Failed to issue Verified Udhaar."
                                            }
                                        }
                                    },
                                    enabled = !isSubmitting && shopkeeperUid.isNotBlank(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag(
                                            if (pathSaveAsUnverified) "udhaar_confirm_unverified_button"
                                            else "udhaar_confirm_verified_button"
                                        )
                                ) {
                                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(confirmLabel)
                                }
                            }
                            TextButton(
                                onClick = { step = 2 },
                                enabled = !isSubmitting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("Back to Customer Review")
                            }
                        }

                        else -> {
                            val rec = completedRecord
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (rec != null) {
                                    OutlinedButton(
                                        onClick = {
                                            val quickSummary = UdhaarReconciledSummary(
                                                record = rec,
                                                linkedBill = completedBill,
                                                liveCustomerOutstanding = combinedAfter,
                                                originalCreditAmount = rec.newCreditAmount,
                                                paidSinceBill = 0.0,
                                                returnedOrReversedAmount = 0.0,
                                                currentBillRemainingDue = rec.newCreditAmount,
                                                settlementStatusLabel = "OUTSTANDING",
                                                isPaid = false,
                                                isPartialPaid = false,
                                                activeDisputeCount = 0,
                                                totalDisputeCount = 0,
                                                disputes = emptyList(),
                                                versionChain = listOf(rec)
                                            )
                                            shareTextMessage(
                                                context = context,
                                                title = "Verified Udhaar Receipt ${rec.receiptNumber}",
                                                message = VerifiedUdhaarEngine.buildReceiptShareText(quickSummary, shop),
                                                phone = rec.customerPhone.ifBlank { null }
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("udhaar_step4_share_button")
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Share")
                                    }
                                    if (onOpenReceiptDetail != null) {
                                        OutlinedButton(
                                            onClick = {
                                                onDismiss()
                                                onOpenReceiptDetail(rec)
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("udhaar_step4_open_detail_button")
                                        ) {
                                            Text("Full Record")
                                        }
                                    }
                                }
                                Button(
                                    onClick = onDismiss,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("udhaar_step4_done_button")
                                ) {
                                    Text("Done")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomerAckPinSection(
    customerName: String,
    isLoadingConfig: Boolean,
    pinConfigured: Boolean,
    pinSetupMode: Boolean,
    pinVerified: Boolean,
    pinLockRemainingMs: Long,
    verifyInput: String,
    setupInput: String,
    setupConfirmInput: String,
    feedback: String?,
    feedbackIsError: Boolean,
    onVerifyInputChange: (String) -> Unit,
    onSetupInputChange: (String) -> Unit,
    onSetupConfirmChange: (String) -> Unit,
    onToggleSetupMode: (Boolean) -> Unit,
    onSavePin: () -> Unit,
    onVerifyPin: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (pinVerified) Color(0xFF16A34A) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("udhaar_pin_section")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (pinSetupMode) "Set / Reset Customer ACK PIN" else "Verify Customer ACK PIN",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                if (pinVerified) {
                    StatusPill(
                        text = "PIN Verified ✓",
                        containerColor = Color(0xFFDCFCE7),
                        contentColor = Color(0xFF166534)
                    )
                }
            }

            Text(
                text = "Dedicated transaction ACK PIN for $customerName (never use UPI or phone PIN). Stored locally with salted PBKDF2 hash.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (isLoadingConfig) {
                Text("Checking PIN status…", style = MaterialTheme.typography.bodySmall)
            } else if (pinLockRemainingMs > 0L && !pinSetupMode) {
                val secsTotal = (pinLockRemainingMs / 1000L).coerceAtLeast(1L)
                val mins = secsTotal / 60L
                val secs = secsTotal % 60L
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        Text(
                            text = "PIN locked for ${mins}m ${secs}s after 5 failed attempts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
                TextButton(
                    onClick = { onToggleSetupMode(true) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("udhaar_shopkeeper_reset_pin_button")
                ) {
                    Text("Reset Customer PIN (Authenticated Shopkeeper)")
                }
            } else if (pinSetupMode || !pinConfigured) {
                OutlinedTextField(
                    value = setupInput,
                    onValueChange = onSetupInputChange,
                    label = { Text("New 4–6 digit ACK PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("udhaar_pin_setup_input")
                )
                OutlinedTextField(
                    value = setupConfirmInput,
                    onValueChange = onSetupConfirmChange,
                    label = { Text("Re-enter ACK PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("udhaar_pin_setup_confirm_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (pinConfigured) {
                        OutlinedButton(
                            onClick = { onToggleSetupMode(false) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) { Text("Back") }
                    }
                    Button(
                        onClick = onSavePin,
                        enabled = setupInput.length in 4..6 && setupConfirmInput.length in 4..6,
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                            .testTag("udhaar_pin_save_button")
                    ) { Text("Save & Verify PIN") }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = verifyInput,
                        onValueChange = onVerifyInputChange,
                        label = { Text("Customer 4–6 digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("udhaar_pin_verify_input")
                    )
                    Button(
                        onClick = onVerifyPin,
                        enabled = verifyInput.length in 4..6,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("udhaar_verify_pin_button")
                    ) { Text("Verify") }
                }
                TextButton(
                    onClick = { onToggleSetupMode(true) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("udhaar_forgot_reset_pin_button")
                ) {
                    Text("Forgot / Reset Customer PIN (Shopkeeper)")
                }
            }

            if (!feedback.isNullOrBlank()) {
                Text(
                    text = feedback,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (feedbackIsError) MaterialTheme.colorScheme.error else Color(0xFF166534)
                )
            }
        }
    }
}

@Composable
fun VerifiedUdhaarReceiptDialog(
    summary: UdhaarReconciledSummary,
    shop: ShopSettings,
    resolveSignatureFile: (String) -> File?,
    onConfirmPending: (VerifiedUdhaarRecordEntity) -> Unit,
    onVerifyNow: (VerifiedUdhaarRecordEntity) -> Unit,
    onReviseBill: suspend (
        previousRecord: VerifiedUdhaarRecordEntity,
        updatedItems: List<UdhaarItemSnapshot>,
        updatedDiscount: Double,
        updatedPaidAtBill: Double,
        reason: String
    ) -> Result<VerifiedUdhaarRecordEntity>,
    onRaiseDispute: suspend (
        record: VerifiedUdhaarRecordEntity,
        category: String,
        description: String
    ) -> Result<UdhaarDisputeEntity>,
    onUpdateDisputeStatus: suspend (
        dispute: UdhaarDisputeEntity,
        nextStatus: String,
        resolutionNotes: String
    ) -> Result<UdhaarDisputeEntity>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedAckId by remember(summary.record.ackId) { mutableStateOf(summary.record.ackId) }
    val inspectedRecord = summary.versionChain.firstOrNull { it.ackId == selectedAckId } ?: summary.record
    val inspectedItems = remember(inspectedRecord.itemsSnapshotJson) {
        VerifiedUdhaarEngine.decodeItemsSnapshotJson(inspectedRecord.itemsSnapshotJson)
    }
    val sigBmp = rememberLoadedSignatureBitmap(resolveSignatureFile, inspectedRecord.signatureRelativePath)

    var showDisputeDialog by remember { mutableStateOf(false) }
    var editingDispute by remember { mutableStateOf<UdhaarDisputeEntity?>(null) }
    var showRevisionDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onDismiss)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 560.dp)
                .heightIn(max = 760.dp)
                .testTag("verified_udhaar_receipt_dialog")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = inspectedRecord.receiptNumber,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            fontFamily = MonoFamily
                        )
                        Text(
                            text = "${inspectedRecord.customerName} • Bill ${inspectedRecord.billNumber} (v${inspectedRecord.billVersion})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    UdhaarStatusPill(inspectedRecord.status)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }
                HorizontalDivider()

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    UdhaarDisclaimerBanner()

                    if (summary.versionChain.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Revision History (Immutable Snapshots)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(summary.versionChain, key = { it.ackId }) { ver ->
                                    FilterChip(
                                        selected = ver.ackId == inspectedRecord.ackId,
                                        onClick = { selectedAckId = ver.ackId },
                                        label = {
                                            Text("v${ver.billVersion} • ${UdhaarAckStatus.displayLabel(ver.status)}")
                                        }
                                    )
                                }
                            }
                            if (inspectedRecord.status == UdhaarAckStatus.SUPERSEDED) {
                                Text(
                                    text = "Superseded reason: ${inspectedRecord.supersededReason}. Replaced by ${inspectedRecord.supersededByAckId}.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }

                    // Live Repayment & Balance Reconciliation Card
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Live Repayment Reconciliation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                StatusPill(
                                    text = summary.settlementStatusLabel,
                                    containerColor = if (summary.isPaid) Color(0xFFDCFCE7) else MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = if (summary.isPaid) Color(0xFF166534) else MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            UdhaarKeyValueRow("Original Credit (v${inspectedRecord.billVersion})", formatInr(inspectedRecord.newCreditAmount, true))
                            UdhaarKeyValueRow("Paid Since Bill", formatInr(summary.paidSinceBill, true))
                            if (summary.returnedOrReversedAmount > 0.009) {
                                UdhaarKeyValueRow("Returned / Reversed", formatInr(summary.returnedOrReversedAmount, true))
                            }
                            UdhaarKeyValueRow(
                                "Current Bill Remaining Due",
                                formatInr(summary.currentBillRemainingDue, true),
                                bold = true,
                                valueColor = if (summary.currentBillRemainingDue > 0.01) MaterialTheme.colorScheme.error else Color(0xFF166534)
                            )
                            UdhaarKeyValueRow("Customer Live Total Udhaar", formatInr(summary.liveCustomerOutstanding, true), bold = true)
                        }
                    }

                    UdhaarItemsSnapshotCard(
                        items = inspectedItems,
                        subtotal = inspectedRecord.subtotal,
                        discount = inspectedRecord.discountAmount,
                        taxAmount = inspectedRecord.taxAmount,
                        grandTotal = inspectedRecord.totalBillAmount
                    )

                    // Consent & Verification Metadata
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(14.dp)) {
                            Text("Consent & Confirmation Metadata", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            UdhaarKeyValueRow("Created At", "${formatDateTimeIst(inspectedRecord.createdAtMillis)} IST")
                            UdhaarKeyValueRow("Previous Due Before Bill", formatInr(inspectedRecord.previousOutstandingBalance, true))
                            UdhaarKeyValueRow("Paid at Billing", formatInr(inspectedRecord.paidAtBillTime, true))
                            UdhaarKeyValueRow("Ack Method", UdhaarAckMethod.displayLabel(inspectedRecord.ackMethod))
                            if (inspectedRecord.customerAckAtMillis > 0L) {
                                UdhaarKeyValueRow("Customer Ack Time", "${formatDateTimeIst(inspectedRecord.customerAckAtMillis)} IST")
                                Text(
                                    text = "Consent: \"${inspectedRecord.consentStatement}\"",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (inspectedRecord.shopkeeperConfirmedAtMillis > 0L) {
                                UdhaarKeyValueRow(
                                    "Shopkeeper Confirmed",
                                    "${inspectedRecord.shopkeeperEmail.ifBlank { inspectedRecord.shopkeeperUid }} • ${formatDateTimeIst(inspectedRecord.shopkeeperConfirmedAtMillis)} IST"
                                )
                            }
                            if (sigBmp != null) {
                                Text(
                                    text = "Signature SHA-256: ${inspectedRecord.signatureSha256.take(20)}…",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Image(
                                    bitmap = sigBmp.asImageBitmap(),
                                    contentDescription = "Customer stored signature",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(100.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                )
                            }
                        }
                    }

                    // Disputes section
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(14.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Disputes & Clarifications (${summary.totalDisputeCount})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                TextButton(
                                    onClick = { showDisputeDialog = true },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("udhaar_raise_dispute_button")
                                ) {
                                    Icon(Icons.Default.ReportProblem, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Raise Dispute")
                                }
                            }
                            if (summary.disputes.isEmpty()) {
                                Text(
                                    text = "No disputes recorded for this transaction.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                summary.disputes.forEach { d ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        onClick = { editingDispute = d },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(10.dp)) {
                                            Row(
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    UdhaarDisputeCategory.displayLabel(d.category),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                StatusPill(
                                                    text = UdhaarDisputeStatus.displayLabel(d.status),
                                                    containerColor = if (d.status in listOf(UdhaarDisputeStatus.OPEN, UdhaarDisputeStatus.UNDER_REVIEW))
                                                        MaterialTheme.colorScheme.errorContainer else Color(0xFFDCFCE7),
                                                    contentColor = if (d.status in listOf(UdhaarDisputeStatus.OPEN, UdhaarDisputeStatus.UNDER_REVIEW))
                                                        MaterialTheme.colorScheme.error else Color(0xFF166534)
                                                )
                                            }
                                            Text(d.description, style = MaterialTheme.typography.bodySmall)
                                            if (d.resolutionNotes.isNotBlank()) {
                                                Text(
                                                    "Resolution: ${d.resolutionNotes}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(14.dp)) {
                    if (inspectedRecord.status == UdhaarAckStatus.PENDING && inspectedRecord.customerAckAtMillis > 0L) {
                        Button(
                            onClick = { onConfirmPending(inspectedRecord) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("udhaar_receipt_shopkeeper_confirm_button")
                        ) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Shopkeeper Confirm Now")
                        }
                    } else if (inspectedRecord.status in listOf(UdhaarAckStatus.UNVERIFIED, UdhaarAckStatus.CUSTOMER_DECLINED) &&
                        inspectedRecord.ackId == summary.record.ackId
                    ) {
                        Button(
                            onClick = { onVerifyNow(inspectedRecord) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("udhaar_receipt_verify_now_button")
                        ) {
                            Icon(Icons.Default.Draw, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Complete Customer Verification")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                shareTextMessage(
                                    context = context,
                                    title = "Verified Udhaar Receipt ${inspectedRecord.receiptNumber}",
                                    message = VerifiedUdhaarEngine.buildReceiptShareText(
                                        summary.copy(record = inspectedRecord),
                                        shop
                                    ),
                                    phone = inspectedRecord.customerPhone.ifBlank { null }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("udhaar_receipt_share_button")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share Receipt")
                        }

                        if (inspectedRecord.status != UdhaarAckStatus.SUPERSEDED && inspectedRecord.ackId == summary.record.ackId) {
                            OutlinedButton(
                                onClick = { showRevisionDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("udhaar_receipt_revise_button")
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Revise Bill")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDisputeDialog) {
        UdhaarDisputeDialog(
            record = inspectedRecord,
            onDismiss = { showDisputeDialog = false },
            onSubmit = { cat, desc ->
                scope.launch {
                    onRaiseDispute(inspectedRecord, cat, desc)
                        .onSuccess { showDisputeDialog = false }
                }
            }
        )
    }

    val targetDispute = editingDispute
    if (targetDispute != null) {
        UdhaarDisputeUpdateDialog(
            dispute = targetDispute,
            onDismiss = { editingDispute = null },
            onSubmit = { nextStatus, notes ->
                scope.launch {
                    onUpdateDisputeStatus(targetDispute, nextStatus, notes)
                        .onSuccess { editingDispute = null }
                }
            }
        )
    }

    if (showRevisionDialog) {
        UdhaarRevisionDialog(
            record = inspectedRecord,
            onDismiss = { showRevisionDialog = false },
            onSubmit = { updatedItems, updatedDisc, updatedPaid, reason ->
                scope.launch {
                    onReviseBill(inspectedRecord, updatedItems, updatedDisc, updatedPaid, reason)
                        .onSuccess { newVer ->
                            selectedAckId = newVer.ackId
                            showRevisionDialog = false
                        }
                }
            }
        )
    }
}

@Composable
fun UdhaarDisputeDialog(
    record: VerifiedUdhaarRecordEntity,
    onDismiss: () -> Unit,
    onSubmit: (category: String, description: String) -> Unit
) {
    var category by remember { mutableStateOf(UdhaarDisputeCategory.AMOUNT_DISPUTE) }
    var description by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Raise Udhaar Dispute • ${record.billNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Disputes are logged strictly for audit and review. Financial balances are never changed automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("Dispute Category", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                UdhaarDisputeCategory.ALL.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = { Text(UdhaarDisputeCategory.displayLabel(cat)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Describe the issue (min 3 characters) *") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("udhaar_dispute_description_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(category, description) },
                enabled = description.trim().length >= 3,
                modifier = Modifier.testTag("udhaar_submit_dispute_button")
            ) { Text("Log Dispute") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun UdhaarDisputeUpdateDialog(
    dispute: UdhaarDisputeEntity,
    onDismiss: () -> Unit,
    onSubmit: (nextStatus: String, resolutionNotes: String) -> Unit
) {
    var nextStatus by remember { mutableStateOf(dispute.status) }
    var notes by remember { mutableStateOf(dispute.resolutionNotes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Dispute Status") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(dispute.description, style = MaterialTheme.typography.bodySmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(UdhaarDisputeStatus.ALL) { st ->
                        FilterChip(
                            selected = nextStatus == st,
                            onClick = { nextStatus = st },
                            label = { Text(UdhaarDisputeStatus.displayLabel(st), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Resolution Notes") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(nextStatus, notes) },
                modifier = Modifier.testTag("udhaar_update_dispute_save_button")
            ) { Text("Update") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun UdhaarRevisionDialog(
    record: VerifiedUdhaarRecordEntity,
    onDismiss: () -> Unit,
    onSubmit: (
        updatedItems: List<UdhaarItemSnapshot>,
        updatedDiscount: Double,
        updatedPaidAtBill: Double,
        reason: String
    ) -> Unit
) {
    val editableItems = remember(record.ackId) {
        mutableStateListOf<UdhaarItemSnapshot>().apply {
            addAll(VerifiedUdhaarEngine.decodeItemsSnapshotJson(record.itemsSnapshotJson))
        }
    }
    var discountText by remember(record.ackId) { mutableStateOf(record.discountAmount.toString()) }
    var paidText by remember(record.ackId) { mutableStateOf(record.paidAtBillTime.toString()) }
    var reason by remember { mutableStateOf("") }

    val subtotal = roundTwo(editableItems.sumOf { it.lineTotal })
    val discount = (discountText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, subtotal)
    val taxRatio = if (subtotal > 0.0) (subtotal - discount) / subtotal else 1.0
    val tax = roundTwo(editableItems.sumOf { (it.lineTotal * taxRatio) * (it.gstPercent / 100.0) })
    val total = roundTwo((subtotal - discount + tax).coerceAtLeast(0.0))
    val paid = (paidText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, total)
    val newCredit = roundTwo((total - paid).coerceAtLeast(0.0))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Revise Credit Bill (v${record.billVersion + 1})") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Original v${record.billVersion} stays immutable as SUPERSEDED. New v${record.billVersion + 1} requires fresh customer + shopkeeper confirmation.",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                editableItems.forEachIndexed { idx, item ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                            Text("${formatInr(item.unitPrice, true)}/${item.unit} = ${formatInr(item.lineTotal, true)}", style = MaterialTheme.typography.labelSmall, fontFamily = MonoFamily)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val nextQty = roundTwo((item.qty - 1.0).coerceAtLeast(1.0))
                                    editableItems[idx] = item.copy(qty = nextQty, lineTotal = roundTwo(nextQty * item.unitPrice))
                                }
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Decrease quantity", modifier = Modifier.size(18.dp))
                            }
                            Text(formatQty(item.qty), fontFamily = MonoFamily)
                            IconButton(
                                onClick = {
                                    val nextQty = roundTwo(item.qty + 1.0)
                                    editableItems[idx] = item.copy(qty = nextQty, lineTotal = roundTwo(nextQty * item.unitPrice))
                                }
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Increase quantity", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = discountText,
                        onValueChange = { discountText = it },
                        label = { Text("Discount (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = paidText,
                        onValueChange = { paidText = it },
                        label = { Text("Paid at Bill (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Revision Reason (min 3 chars) *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("udhaar_revision_reason_input")
                )

                Text(
                    text = "Revised Total: ${formatInr(total, true)} • New Credit: ${formatInr(newCredit, true)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    fontFamily = MonoFamily
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(editableItems.toList(), discount, paid, reason) },
                enabled = editableItems.isNotEmpty() && newCredit > 0.01 && reason.trim().length >= 3,
                modifier = Modifier.testTag("udhaar_submit_revision_button")
            ) { Text("Create v${record.billVersion + 1}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerifiedUdhaarRegistrySheet(
    summaries: List<UdhaarReconciledSummary>,
    onSelectSummary: (UdhaarReconciledSummary) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeFilter by remember { mutableStateOf(UdhaarHistoryFilter.ALL) }
    var search by remember { mutableStateOf("") }

    val filtered = remember(summaries, activeFilter, search) {
        val q = search.trim().lowercase(Locale.US)
        summaries.filter { s ->
            val matchesSearch = q.isEmpty() ||
                s.record.customerName.lowercase(Locale.US).contains(q) ||
                s.record.billNumber.lowercase(Locale.US).contains(q) ||
                s.record.receiptNumber.lowercase(Locale.US).contains(q)
            matchesSearch && VerifiedUdhaarEngine.matchesFilter(s, activeFilter)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Verified Udhaar Records", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                StatusPill(
                    text = "${summaries.size} bills",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary
                )
            }

            UdhaarDisclaimerBanner()

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                val verifiedCount = summaries.count { it.record.status == UdhaarAckStatus.VERIFIED }
                val pendingOrUnverified = summaries.count {
                    it.record.status in listOf(UdhaarAckStatus.PENDING, UdhaarAckStatus.UNVERIFIED, UdhaarAckStatus.CUSTOMER_DECLINED)
                }
                val openDisputes = summaries.sumOf { it.activeDisputeCount }
                MiniStatChip("Verified", "$verifiedCount", Color(0xFF166534), Modifier.weight(1f))
                MiniStatChip("Unverified/Pend", "$pendingOrUnverified", MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                MiniStatChip("Disputes", "$openDisputes", MaterialTheme.colorScheme.error, Modifier.weight(1f))
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text("Search customer, bill #, or ACK receipt…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("udhaar_registry_search_input")
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                items(UdhaarHistoryFilter.entries) { f ->
                    FilterChip(
                        selected = activeFilter == f,
                        onClick = { activeFilter = f },
                        label = { Text(f.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("udhaar_registry_filter_${f.name.lowercase(Locale.US)}")
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                if (filtered.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No Verified Udhaar records match this filter.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.record.ackId }) { summary ->
                        val r = summary.record
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            onClick = { onSelectSummary(summary) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("udhaar_registry_row_${r.ackId}")
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(r.customerName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${r.billNumber} (v${r.billVersion}) • ${r.receiptNumber}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    UdhaarStatusPill(r.status)
                                }
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${UdhaarAckMethod.displayLabel(r.ackMethod)} • ${formatDateTimeIst(r.createdAtMillis)} IST",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "Due ${formatInr(summary.currentBillRemainingDue, true)} / ${formatInr(summary.originalCreditAmount, true)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = MonoFamily
                                    )
                                }
                                if (summary.totalDisputeCount > 0) {
                                    Text(
                                        text = "${summary.totalDisputeCount} dispute(s) (${summary.activeDisputeCount} active)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun UdhaarStatusPill(status: String) {
    val (bg, fg) = when (status.uppercase(Locale.US)) {
        UdhaarAckStatus.VERIFIED -> Color(0xFFDCFCE7) to Color(0xFF166534)
        UdhaarAckStatus.PENDING -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.primary
        UdhaarAckStatus.CUSTOMER_DECLINED -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
        UdhaarAckStatus.SUPERSEDED -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    StatusPill(
        text = UdhaarAckStatus.displayLabel(status),
        containerColor = bg,
        contentColor = fg
    )
}

@Composable
private fun UdhaarDisclaimerBanner() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("udhaar_legal_disclaimer_banner")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = VerifiedUdhaarEngine.LEGAL_SUPPORT_DISCLAIMER,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun UdhaarFinancialSummaryCard(
    customerName: String,
    customerPhone: String,
    billNumber: String,
    timestampMillis: Long,
    previousDue: Double,
    grandTotal: Double,
    paidNow: Double,
    newCredit: Double,
    combinedAfter: Double
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(14.dp)) {
            Text(
                text = customerName + if (customerPhone.isNotBlank()) " ($customerPhone)" else "",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Bill $billNumber • ${formatDateTimeIst(timestampMillis)} IST",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            UdhaarKeyValueRow("Bill Grand Total", formatInr(grandTotal, true))
            UdhaarKeyValueRow("Paid at Billing", formatInr(paidNow, true))
            UdhaarKeyValueRow("Previous Udhaar Balance", formatInr(previousDue, true))
            UdhaarKeyValueRow("New Credit Added", formatInr(newCredit, true), bold = true, valueColor = MaterialTheme.colorScheme.error)
            UdhaarKeyValueRow("Combined Udhaar After Bill", formatInr(combinedAfter, true), bold = true, valueColor = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun UdhaarItemsSnapshotCard(
    items: List<UdhaarItemSnapshot>,
    subtotal: Double,
    discount: Double,
    taxAmount: Double,
    grandTotal: Double
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(14.dp)) {
            Text("Itemized Bill Snapshot (${items.size} items)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            items.forEach { item ->
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${item.name}${if (item.variant.isNotBlank()) " (${item.variant})" else ""} • ${formatQty(item.qty)} ${item.unit} × ${formatInr(item.unitPrice, true)}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatInr(item.lineTotal, true),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = MonoFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            UdhaarKeyValueRow("Subtotal", formatInr(subtotal, true))
            if (discount > 0.009) UdhaarKeyValueRow("Discount", "-${formatInr(discount, true)}")
            if (taxAmount > 0.009) UdhaarKeyValueRow("GST Tax", formatInr(taxAmount, true))
            UdhaarKeyValueRow("Bill Total", formatInr(grandTotal, true), bold = true)
        }
    }
}

@Composable
private fun UdhaarKeyValueRow(
    label: String,
    value: String,
    bold: Boolean = false,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
            fontFamily = MonoFamily,
            color = valueColor
        )
    }
}

@Composable
private fun MiniStatChip(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
        ) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color, fontFamily = MonoFamily)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
