package com.example.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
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
import com.example.core.DEFAULT_REMINDER_TEMPLATE
import com.example.core.dueMillisFromDays
import com.example.core.formatDateShort
import com.example.core.formatDueDateShort
import com.example.core.formatInr
import com.example.core.hasNotificationPermission
import com.example.core.isWithinReminderWindow
import com.example.core.renderReminderMessage
import com.example.core.triggerUdhaarReminderCheckNow
import com.example.data.ReminderLog
import com.example.data.ShopSettings
import com.example.ui.theme.WhatsAppGreen

@Composable
fun DuePeriodSelector(
    selectedDays: Int,
    onDaysChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val presets = listOf(7, 15, 30)
    var isCustom by remember(selectedDays) { mutableStateOf(selectedDays !in presets) }
    var customText by remember { mutableStateOf(if (selectedDays !in presets) selectedDays.toString() else "10") }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Due period for auto reminder",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Due ${formatDueDateShort(dueMillisFromDays(selectedDays))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { days ->
                item {
                    FilterChip(
                        selected = !isCustom && selectedDays == days,
                        onClick = {
                            isCustom = false
                            onDaysChange(days)
                        },
                        label = { Text("${days}d", maxLines = 1, softWrap = false) },
                        modifier = Modifier.testTag("due_period_${days}d")
                    )
                }
            }
            item {
                FilterChip(
                    selected = isCustom,
                    onClick = {
                        isCustom = true
                        val parsed = customText.toIntOrNull()?.coerceIn(1, 365) ?: 10
                        onDaysChange(parsed)
                    },
                    label = { Text("Custom", maxLines = 1, softWrap = false) },
                    modifier = Modifier.testTag("due_period_custom")
                )
            }
        }
        if (isCustom) {
            OutlinedTextField(
                value = customText,
                onValueChange = { raw ->
                    val filtered = raw.filter { it.isDigit() }.take(3)
                    customText = filtered
                    filtered.toIntOrNull()?.takeIf { it in 1..365 }?.let(onDaysChange)
                },
                label = { Text("Custom due days (1–365)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("due_period_custom_input")
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoReminderSettingsSheet(
    shop: ShopSettings,
    onSaveTemplate: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var template by remember(shop.reminderTemplate) {
        mutableStateOf(shop.reminderTemplate.ifBlank { DEFAULT_REMINDER_TEMPLATE })
    }
    var notifGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    var permissionDeniedNote by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted || hasNotificationPermission(context)
        permissionDeniedNote = !notifGranted
    }

    val previewText = remember(template, shop.shopName, shop.upiId) {
        renderReminderMessage(
            template = template,
            customerName = "Ramesh",
            shopName = shop.shopName,
            pendingAmount = 850.0,
            upiId = shop.upiId,
            dueDateMillis = dueMillisFromDays(7)
        )
    }

    val withinWindow = isWithinReminderWindow()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Sms, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Udhaar Reminders", style = MaterialTheme.typography.headlineSmall)
            }

            // Permissions card
            Surface(
                color = if (notifGranted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (notifGranted) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = if (notifGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = if (notifGranted) "Reminder alerts active" else "Allow notification alerts",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = if (notifGranted) {
                            "Overdue alerts include one-tap Send SMS and Send on WhatsApp buttons — no SMS permission needed."
                        } else {
                            "Needed so Dukan can alert you when udhaar is overdue with one-tap SMS and WhatsApp buttons."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (permissionDeniedNote) {
                        Text(
                            text = "Notification permission was denied. Enable it in Android Settings or send reminders directly from Khata.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Button(
                            onClick = {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("grant_notification_permission_button")
                        ) {
                            Text("Allow Notifications")
                        }
                    }
                }
            }

            // Rules info strip
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Runs hourly • Only 10 AM–7 PM • Max 1 alert per 7 days per customer • One-tap SMS & WhatsApp • Zero SMS permission needed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Editable template
            OutlinedTextField(
                value = template,
                onValueChange = { template = it.take(320) },
                label = { Text("Editable SMS / WhatsApp message") },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reminder_template_input")
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("{customer}", "{shop}", "{amount}", "{upi}", "{due_date}").forEach { token ->
                    item {
                        FilterChip(
                            selected = token in template,
                            onClick = {
                                if (template.length + token.length + 1 <= 320) {
                                    template = if (template.endsWith(" ") || template.isEmpty()) "$template$token" else "$template $token"
                                }
                            },
                            label = { Text(token, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) }
                        )
                    }
                }
                item {
                    TextButton(onClick = { template = DEFAULT_REMINDER_TEMPLATE }) {
                        Text("Reset")
                    }
                }
            }

            // Preview card
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = CardShape28,
                modifier = Modifier
                    .fillMaxWidth()
                    .softCardShadow(shape = CardShape28, elevation = 6.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(16.dp)) {
                    Text("Live Preview", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text(previewText, style = MaterialTheme.typography.bodySmall)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        triggerUdhaarReminderCheckNow(context)
                        onShowMessage(
                            if (withinWindow) "Checking overdue customers now…"
                            else "Check queued (alerts arrive only 10 AM–7 PM)"
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("check_reminders_now_button")
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Check Now", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = {
                        onSaveTemplate(template.trim().ifBlank { DEFAULT_REMINDER_TEMPLATE })
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("save_reminder_template_button")
                ) {
                    Text("Save Message", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderHistorySheet(
    logs: List<ReminderLog>,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Reminder Sent History (${logs.size})", style = MaterialTheme.typography.headlineSmall)
            }
            HorizontalDivider()

            if (logs.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Sms,
                    title = "No reminders sent yet",
                    description = "Overdue reminder alerts and WhatsApp udhaar reminders will appear here with status and timestamps."
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    modifier = Modifier.heightIn(max = 420.dp)
                ) {
                    items(logs, key = { it.id }) { log ->
                        SoftCard(
                            shape = CardShape28,
                            shadowElevation = 6.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(16.dp)) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = log.customerName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${formatDateShort(log.createdAt)} • ${log.phone.ifBlank { "No phone" }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = formatInr(log.amount),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StatusPill(
                                        text = log.channel,
                                        containerColor = if (log.channel == "WHATSAPP") WhatsAppGreen.copy(alpha = 0.16f)
                                        else MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = if (log.channel == "WHATSAPP") WhatsAppGreen
                                        else MaterialTheme.colorScheme.primary
                                    )
                                    StatusPill(
                                        text = log.status.replace("_", " "),
                                        containerColor = when (log.status) {
                                            "SENT" -> MaterialTheme.colorScheme.primaryContainer
                                            "NO_PERMISSION" -> MaterialTheme.colorScheme.secondaryContainer
                                            else -> MaterialTheme.colorScheme.errorContainer
                                        },
                                        contentColor = when (log.status) {
                                            "SENT" -> MaterialTheme.colorScheme.primary
                                            "NO_PERMISSION" -> MaterialTheme.colorScheme.secondary
                                            else -> MaterialTheme.colorScheme.error
                                        }
                                    )
                                }
                                Text(
                                    text = log.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
