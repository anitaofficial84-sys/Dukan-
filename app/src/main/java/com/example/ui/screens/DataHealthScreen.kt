package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.OfflineSyncSummary
import com.example.core.ShopHealthAuditor
import com.example.core.shareTextMessage
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.LedgerEntry
import com.example.data.PendingSyncMutationEntity
import com.example.data.Product
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopSettings
import com.example.data.Supplier
import com.example.data.UpiPaymentSnapshot
import com.example.ui.components.CardShape28
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.MonoFamily

@Composable
fun DataHealthScreen(
    shop: ShopSettings,
    products: List<Product>,
    bills: List<Bill>,
    customers: List<Customer>,
    ledger: List<LedgerEntry>,
    suppliers: List<Supplier>,
    retailOps: RetailOpsSnapshot,
    upiOps: UpiPaymentSnapshot,
    offlineSyncSummary: OfflineSyncSummary,
    onLoadPendingMutations: suspend () -> List<PendingSyncMutationEntity>,
    onSyncNow: () -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var refreshTick by remember { mutableIntStateOf(0) }
    var pendingMutations by remember { mutableStateOf<List<PendingSyncMutationEntity>>(emptyList()) }

    LaunchedEffect(refreshTick, offlineSyncSummary.pendingCount, offlineSyncSummary.failedCount, offlineSyncSummary.isSyncing) {
        pendingMutations = runCatching { onLoadPendingMutations() }.getOrDefault(emptyList())
    }

    val report = remember(
        shop, products, bills, customers, ledger, suppliers, retailOps, upiOps, offlineSyncSummary, pendingMutations, refreshTick
    ) {
        ShopHealthAuditor.audit(
            shop = shop,
            products = products,
            bills = bills,
            customers = customers,
            ledger = ledger,
            suppliers = suppliers,
            retailOps = retailOps,
            upiOps = upiOps,
            offlineSyncSummary = offlineSyncSummary,
            pendingMutations = pendingMutations
        )
    }

    val (scoreBg, scoreFg, statusText) = when (report.overallStatus) {
        "ACTION_NEEDED" -> Triple(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.error, "Action Needed")
        "ATTENTION" -> Triple(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.secondary, "Attention")
        else -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, "Healthy")
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("Data Health & Sync", style = MaterialTheme.typography.titleLarge)
            }
            IconButton(
                onClick = { refreshTick++ },
                modifier = Modifier.testTag("health_refresh_btn")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh audit")
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Health Score Summary Card
            item {
                SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth().testTag("health_score_card")) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(18.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.HealthAndSafety, contentDescription = null, tint = scoreFg)
                                Text("Shop Health Score", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            StatusPill(text = statusText, containerColor = scoreBg, contentColor = scoreFg)
                        }
                        Text(
                            "${report.healthScore} / 100",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            fontFamily = MonoFamily,
                            color = scoreFg
                        )
                        LinearProgressIndicator(
                            progress = { (report.healthScore / 100f).coerceIn(0f, 1f) },
                            color = scoreFg,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "${report.criticalCount} critical • ${report.warningCount} warning • ${report.infoCount} info • ${report.passedCount} passed",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    onSyncNow()
                                    refreshTick++
                                },
                                enabled = !offlineSyncSummary.isSyncing,
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sync_pending_now_btn")
                            ) {
                                Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (offlineSyncSummary.isSyncing) "Syncing..." else "Sync Pending")
                            }
                            OutlinedButton(
                                onClick = {
                                    val text = ShopHealthAuditor.buildSanitizedDiagnosticsText(report)
                                    runCatching {
                                        shareTextMessage(context, "Dukan Diagnostics Report", text)
                                    }.onFailure {
                                        onShowMessage("No app available to share diagnostics.")
                                    }
                                },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("share_diagnostics_btn")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share Report")
                            }
                        }
                    }
                }
            }

            // Offline Outbox Queue Panel (Read-Only)
            if (report.queueRows.isNotEmpty()) {
                item {
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth().testTag("sync_queue_card")) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                            Text("Pending Outbox Queue (${report.queueRows.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Read-only view of queued local writes. Cloud sync never implies bank verification.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider()
                            report.queueRows.take(15).forEach { q ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${q.operationType} (${q.targetEntityType})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "Attempts: ${q.attemptCount}" + if (q.lastError.isNotBlank()) " • ${q.lastError}" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (q.status == "FAILED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    StatusPill(
                                        text = q.status,
                                        containerColor = if (q.status == "FAILED") MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = if (q.status == "FAILED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Categorized Integrity Findings
            item {
                Text("Integrity Checks (${report.findings.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(report.findings, key = { it.id }) { finding ->
                val (icon, bg, fg) = when (finding.severity) {
                    ShopHealthAuditor.HealthSeverity.CRITICAL -> Triple(Icons.Default.ErrorOutline, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.error)
                    ShopHealthAuditor.HealthSeverity.WARNING -> Triple(Icons.Default.WarningAmber, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.secondary)
                    ShopHealthAuditor.HealthSeverity.INFO -> Triple(Icons.Default.Info, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
                    ShopHealthAuditor.HealthSeverity.OK -> Triple(Icons.Default.CheckCircle, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)
                }
                SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(icon, contentDescription = finding.severity.label, tint = fg, modifier = Modifier.size(22.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.weight(1f)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(finding.category, style = MaterialTheme.typography.labelSmall, color = fg, fontWeight = FontWeight.Bold)
                                StatusPill(text = finding.severity.label, containerColor = bg, contentColor = fg)
                            }
                            Text(finding.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            if (finding.detail.isNotBlank()) {
                                Text(finding.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (finding.fixHint.isNotBlank()) {
                                Text("Tip: ${finding.fixHint}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            // Honest Physical-Device Release Checklist Card
            item {
                SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth().testTag("device_checklist_card")) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(16.dp)) {
                        Text("Phone Verification Checklist", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Recommended checks on a real Android phone before daily shop rollout:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        listOf(
                            "1. Camera barcode scan, Photo Sell & product gallery save/delete.",
                            "2. Hindi/Hinglish Sinchan voice command & mic foreground notification.",
                            "3. Notebook scan OCR, duplicate detection & cancel/import safety.",
                            "4. Export encrypted .dukanbak backup and test restore on fresh install.",
                            "5. Airplane-mode checkout -> force-stop -> restart -> online sync.",
                            "6. Share PDF/PNG receipt, CSV report & WhatsApp order reply."
                        ).forEach { line ->
                            Text(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
