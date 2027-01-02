package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.SinchanCommandParser
import com.example.core.SinchanIntentType
import com.example.core.SinchanMicState
import com.example.core.SinchanParsedCommand
import com.example.core.SinchanSpeechController
import com.example.core.SinchanWakeForegroundService
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.Product
import com.example.core.roundTwo
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Module 2: Sinchan Voice Assistant dialog.
 * Default mode: Tap-to-Talk (zero raw audio stored).
 * Optional modes: In-App Hands-Free and explicitly opted-in Foreground Service wake listening.
 * Every stock/billing/khata mutation requires explicit preview confirmation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SinchanVoiceDialog(
    products: List<Product>,
    customers: List<Customer>,
    bills: List<Bill>,
    isDuplicateCommand: suspend (String) -> Boolean,
    onExecuteConfirmedCommand: suspend (SinchanParsedCommand, String, String) -> Result<String>,
    onAuditCancelledOrInfo: (SinchanParsedCommand, String, String, String) -> Unit,
    onOpenCustomerKhata: (Customer) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedLocale by remember { mutableStateOf("hi-IN") }
    var handsFreeEnabled by remember { mutableStateOf(false) }
    var transcriptInput by remember { mutableStateOf("") }
    var parsedCommand by remember { mutableStateOf<SinchanParsedCommand?>(null) }
    var triggerMode by remember { mutableStateOf("TAP_TO_TALK") }
    var duplicateWarning by remember { mutableStateOf(false) }
    var checkingDuplicate by remember { mutableStateOf(false) }
    var resultBanner by remember { mutableStateOf("") }
    var isErrorBanner by remember { mutableStateOf(false) }
    var isExecuting by remember { mutableStateOf(false) }
    var showFgsDisclosure by remember { mutableStateOf(false) }
    var pendingEnableFgs by remember { mutableStateOf(false) }

    val fgsRunning by SinchanWakeForegroundService.isRunning.collectAsStateWithLifecycle()
    val fgsStatusMessage by SinchanWakeForegroundService.statusMessage.collectAsStateWithLifecycle()

    LaunchedEffect(fgsStatusMessage, fgsRunning) {
        if (!fgsRunning && fgsStatusMessage.contains("Could not", ignoreCase = true) ||
            fgsStatusMessage.contains("permission", ignoreCase = true)
        ) {
            resultBanner = fgsStatusMessage
            isErrorBanner = true
        }
    }

    fun refreshDuplicateState(cmd: SinchanParsedCommand) {
        if (!cmd.requiresConfirmation || cmd.commandFingerprint.isBlank()) {
            duplicateWarning = false
            checkingDuplicate = false
            return
        }
        checkingDuplicate = true
        scope.launch {
            duplicateWarning = isDuplicateCommand(cmd.commandFingerprint)
            checkingDuplicate = false
        }
    }

    fun evaluateTranscript(raw: String, mode: String) {
        if (raw.isBlank()) return
        transcriptInput = raw
        triggerMode = mode
        resultBanner = ""
        isErrorBanner = false
        val parsed = SinchanCommandParser.parseCommand(raw, products, customers)
        parsedCommand = parsed
        refreshDuplicateState(parsed)
        if (parsed.intent in setOf(SinchanIntentType.TODAY_SALES, SinchanIntentType.CHECK_STOCK, SinchanIntentType.SHOW_KHATA)) {
            onAuditCancelledOrInfo(parsed, selectedLocale, mode, "INFO")
        }
    }

    val speechController = remember(context) {
        SinchanSpeechController(
            context = context,
            onFinalTranscript = { spoken ->
                evaluateTranscript(spoken, if (handsFreeEnabled) "IN_APP_WAKE" else "TAP_TO_TALK")
            },
            onPartialTranscript = { partial ->
                transcriptInput = partial
            }
        )
    }

    val micState by speechController.state.collectAsStateWithLifecycle()
    val statusText by speechController.statusText.collectAsStateWithLifecycle()

    DisposableEffect(speechController) {
        onDispose { speechController.destroy() }
    }

    LaunchedEffect(Unit) {
        SinchanWakeForegroundService.wakeTranscripts.collect { spoken ->
            evaluateTranscript(spoken, "FGS_WAKE")
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            SinchanWakeForegroundService.start(context, selectedLocale)
        } else {
            resultBanner = "Notification permission denied. Background wake mode requires a persistent notification."
            isErrorBanner = true
        }
    }

    val recordAudioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val resumeFgs = pendingEnableFgs
        pendingEnableFgs = false
        if (granted) {
            if (resumeFgs) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val hasNotif = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!hasNotif) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        return@rememberLauncherForActivityResult
                    }
                }
                SinchanWakeForegroundService.start(context, selectedLocale)
            } else {
                speechController.startListening(selectedLocale, handsFree = handsFreeEnabled)
            }
        } else {
            resultBanner = "Microphone permission denied. You can still type commands below."
            isErrorBanner = true
        }
    }

    fun startMicClick() {
        if (micState == SinchanMicState.LISTENING) {
            speechController.stopListening()
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            speechController.startListening(selectedLocale, handsFree = handsFreeEnabled)
        } else {
            pendingEnableFgs = false
            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun enableFgsWithPermissions() {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            pendingEnableFgs = true
            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotif = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasNotif) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        SinchanWakeForegroundService.start(context, selectedLocale)
    }

    if (showFgsDisclosure) {
        AlertDialog(
            onDismissRequest = { showFgsDisclosure = false },
            title = { Text("Enable background wake listening?") },
            text = {
                Text(
                    "When enabled, Dukan runs a visible foreground notification with a Stop & Disable button. " +
                        "Audio is NOT recorded or continuously uploaded, and Android battery optimization or device limits may pause listening. " +
                        "It will NOT auto-restart after reboot or closing the app."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFgsDisclosure = false
                        enableFgsWithPermissions()
                    },
                    modifier = Modifier.testTag("sinchan_fgs_confirm_btn")
                ) { Text("Enable Now") }
            },
            dismissButton = {
                TextButton(onClick = { showFgsDisclosure = false }) { Text("Keep Tap-to-Talk") }
            }
        )
    }

    val todayStats = remember(bills) {
        val startOfDay = com.example.core.istStartOfDayMillis()
        val todayBills = bills.filter {
            (it.createdAt?.toDate()?.time ?: 0L) >= startOfDay && !com.example.core.isExcludedBillStatus(it.status)
        }
        val total = roundTwo(todayBills.sumOf { it.totalAmount })
        todayBills.size to total
    }

    Dialog(
        onDismissRequest = {
            speechController.stopListening()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sinchan Voice Assistant",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Offline-first • No raw audio saved • Preview required",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = {
                        speechController.stopListening()
                        onDismiss()
                    }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close Sinchan")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Language chips
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SinchanSpeechController.LOCALES.forEach { loc ->
                        FilterChip(
                            selected = selectedLocale == loc.code,
                            onClick = { selectedLocale = loc.code },
                            label = { Text(loc.label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Big Mic status & control card
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (micState == SinchanMicState.LISTENING) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(
                                    if (micState == SinchanMicState.LISTENING) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                                .clickable { startMicClick() }
                                .testTag("sinchan_mic_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when {
                                    micState == SinchanMicState.LISTENING -> Icons.Rounded.Stop
                                    micState == SinchanMicState.UNAVAILABLE -> Icons.Rounded.MicOff
                                    else -> Icons.Rounded.Mic
                                },
                                contentDescription = if (micState == SinchanMicState.LISTENING) "Stop listening" else "Tap to talk to Sinchan",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        if (micState == SinchanMicState.LISTENING || fgsRunning) {
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = {
                                    speechController.stopListening()
                                    if (fgsRunning) SinchanWakeForegroundService.stop(context)
                                },
                                modifier = Modifier.testTag("sinchan_stop_all_btn")
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Stop & Disable Mic")
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Optional Wake Modes
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("In-App Hands-Free", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "Keep listening while this dialog is open.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = handsFreeEnabled,
                                onCheckedChange = { enabled ->
                                    handsFreeEnabled = enabled
                                    if (!enabled && micState == SinchanMicState.LISTENING) {
                                        speechController.stopListening()
                                    }
                                },
                                modifier = Modifier.testTag("sinchan_handsfree_switch")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Background Wake Service (Opt-In)", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "Uses persistent notification. May drain battery or be paused by OEM settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = fgsRunning,
                                onCheckedChange = { wantOn ->
                                    if (wantOn) showFgsDisclosure = true
                                    else SinchanWakeForegroundService.stop(context)
                                },
                                modifier = Modifier.testTag("sinchan_fgs_switch")
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Type fallback input (great when offline voice pack isn't installed)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = transcriptInput,
                        onValueChange = { transcriptInput = it },
                        label = { Text("Command (e.g. '2 kg sugar udhaar Raju')") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sinchan_command_input")
                    )
                    Button(
                        onClick = { evaluateTranscript(transcriptInput, "TAP_TO_TALK") },
                        enabled = transcriptInput.isNotBlank(),
                        modifier = Modifier.testTag("sinchan_parse_btn")
                    ) { Text("Parse") }
                }

                if (resultBanner.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isErrorBanner) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = resultBanner,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // Parsed preview / ambiguity resolution / read-only answer
                parsedCommand?.let { cmd ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Preview: ${cmd.intent.name.replace('_', ' ')}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )

                            // Ambiguous product picker
                            if (cmd.ambiguousProducts.size > 1) {
                                Text(
                                    text = "Multiple products matched. Pick one:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    cmd.ambiguousProducts.forEach { prod ->
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                val updated = SinchanCommandParser.applySelection(cmd, selectedProduct = prod)
                                                parsedCommand = updated
                                                refreshDuplicateState(updated)
                                            },
                                            label = { Text("${prod.name} (₹${prod.sellingPrice})") }
                                        )
                                    }
                                }
                            }

                            // Ambiguous customer picker
                            if (cmd.ambiguousCustomers.size > 1) {
                                Text(
                                    text = "Multiple customers matched. Pick one:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    cmd.ambiguousCustomers.forEach { cust ->
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                val updated = SinchanCommandParser.applySelection(cmd, selectedCustomer = cust)
                                                parsedCommand = updated
                                                refreshDuplicateState(updated)
                                            },
                                            label = { Text(cust.name) }
                                        )
                                    }
                                }
                            }

                            when (cmd.intent) {
                                SinchanIntentType.TODAY_SALES -> {
                                    Text(
                                        text = "Today's recorded sales: ₹${todayStats.second} across ${todayStats.first} bill(s).",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                SinchanIntentType.CHECK_STOCK -> {
                                    cmd.resolvedProduct?.let { p ->
                                        Text(
                                            text = "${p.name}: ${roundTwo(p.stockQty)} ${p.unit} in stock (Sell ₹${roundTwo(p.sellingPrice)}).",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                SinchanIntentType.SHOW_KHATA -> {
                                    cmd.resolvedCustomer?.let { c ->
                                        Text(
                                            text = "${c.name}: Pending Udhaar ₹${roundTwo(c.udhaarBalance)}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        OutlinedButton(onClick = {
                                            onOpenCustomerKhata(c)
                                            onDismiss()
                                        }) {
                                            Text("Open ${c.name}'s Khata")
                                        }
                                    }
                                }
                                SinchanIntentType.ADD_STOCK,
                                SinchanIntentType.CREDIT_SALE,
                                SinchanIntentType.PAID_SALE -> {
                                    cmd.resolvedProduct?.let { p ->
                                        Text("Product: ${p.name} (Stock: ${roundTwo(p.stockQty)} ${p.unit})")
                                    }
                                    cmd.qty?.let { q ->
                                        Text("Quantity: ${roundTwo(q)} ${cmd.unit}")
                                    }
                                    cmd.resolvedCustomer?.let { c ->
                                        Text("Customer: ${c.name} (Current due: ₹${roundTwo(c.udhaarBalance)})")
                                    }
                                    if (cmd.intent != SinchanIntentType.ADD_STOCK) {
                                        Text("Payment Mode: ${cmd.paymentModeHint}")
                                    }
                                    if (cmd.estimatedTotal > 0.0) {
                                        Text(
                                            text = if (cmd.intent == SinchanIntentType.ADD_STOCK) {
                                                "Est. Stock Value: ₹${cmd.estimatedTotal}"
                                            } else {
                                                "Bill Total (real inventory price): ₹${cmd.estimatedTotal}"
                                            },
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                SinchanIntentType.UNKNOWN -> Unit
                            }

                            if (cmd.unitMismatchWarning.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(cmd.unitMismatchWarning, style = MaterialTheme.typography.bodySmall)
                                }
                            }

                            cmd.validationErrors.forEach { err ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }

                            if (duplicateWarning) {
                                Text(
                                    text = "This exact command was already confirmed moments ago (duplicate protection active).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            if (cmd.requiresConfirmation) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            onAuditCancelledOrInfo(cmd, selectedLocale, triggerMode, "CANCELLED")
                                            parsedCommand = null
                                            resultBanner = "Cancelled — no changes saved."
                                            isErrorBanner = false
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("sinchan_cancel_btn")
                                    ) { Text("Cancel") }

                                    Button(
                                        onClick = {
                                            if (isExecuting) return@Button
                                            isExecuting = true
                                            scope.launch {
                                                val res = onExecuteConfirmedCommand(cmd, selectedLocale, triggerMode)
                                                res.onSuccess { msg ->
                                                    resultBanner = msg
                                                    isErrorBanner = false
                                                    parsedCommand = null
                                                    transcriptInput = ""
                                                }.onFailure { err ->
                                                    resultBanner = err.message ?: "Failed to execute command."
                                                    isErrorBanner = true
                                                }
                                                isExecuting = false
                                            }
                                        },
                                        enabled = cmd.canConfirm && !duplicateWarning && !checkingDuplicate && !isExecuting,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("sinchan_confirm_btn")
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            when {
                                                isExecuting -> "Saving..."
                                                checkingDuplicate -> "Checking..."
                                                else -> "Confirm"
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
    }
}
