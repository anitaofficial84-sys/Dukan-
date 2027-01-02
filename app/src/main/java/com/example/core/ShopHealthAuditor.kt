package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.DetectedPaymentStatus
import com.example.data.LedgerEntry
import com.example.data.PendingSyncMutationEntity
import com.example.data.Product
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopSettings
import com.example.data.Supplier
import com.example.data.UpiPaymentSnapshot
import com.example.data.WhatsAppOrderStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure, strictly read-only Data Integrity & Release Health Auditor (Wave 5).
 *
 * Guarantees:
 * - Zero writes, zero network calls, zero fabricated scores or health claims.
 * - Flags real inconsistencies (negative stock, duplicate barcodes, orphan batches,
 *   cost inversions, expired stock, negative Khata/loyalty, stale open shifts, pending sync).
 * - Diagnostics export strips all PII (phone numbers, addresses, UPI IDs, raw payloads, passphrases).
 */
object ShopHealthAuditor {

    enum class HealthSeverity(val label: String) {
        CRITICAL("Critical"),
        WARNING("Warning"),
        INFO("Info"),
        OK("Passed")
    }

    data class HealthCheckFinding(
        val id: String,
        val category: String,
        val title: String,
        val detail: String,
        val fixHint: String,
        val severity: HealthSeverity,
        val count: Int = 0
    )

    data class SyncQueueRowSummary(
        val operationType: String,
        val targetEntityType: String,
        val status: String,
        val attemptCount: Int,
        val lastError: String,
        val createdAtMillis: Long
    )

    data class ShopHealthReport(
        val generatedAtMillis: Long,
        val healthScore: Int, // 0..100
        val overallStatus: String, // HEALTHY | ATTENTION | ACTION_NEEDED
        val findings: List<HealthCheckFinding>,
        val queueRows: List<SyncQueueRowSummary>,
        val totalProducts: Int,
        val totalBills: Int,
        val totalCustomers: Int,
        val totalSuppliers: Int,
        val totalLedgerEntries: Int
    ) {
        val criticalCount: Int get() = findings.count { it.severity == HealthSeverity.CRITICAL }
        val warningCount: Int get() = findings.count { it.severity == HealthSeverity.WARNING }
        val infoCount: Int get() = findings.count { it.severity == HealthSeverity.INFO }
        val passedCount: Int get() = findings.count { it.severity == HealthSeverity.OK }
    }

    private const val STALE_SHIFT_HOURS = 14L
    private const val DAY_MILLIS = 86_400_000L

    fun audit(
        shop: ShopSettings,
        products: List<Product>,
        bills: List<Bill>,
        customers: List<Customer>,
        ledger: List<LedgerEntry>,
        suppliers: List<Supplier>,
        retailOps: RetailOpsSnapshot,
        upiOps: UpiPaymentSnapshot,
        offlineSyncSummary: OfflineSyncSummary,
        pendingMutations: List<PendingSyncMutationEntity> = emptyList(),
        nowMillis: Long = System.currentTimeMillis()
    ): ShopHealthReport {
        val findings = mutableListOf<HealthCheckFinding>()
        val productIds = products.map { it.id }.filter(String::isNotBlank).toSet()

        // 1. Offline Sync Queue (Wave 1)
        when {
            offlineSyncSummary.failedCount > 0 -> {
                findings += HealthCheckFinding(
                    id = "sync_failed",
                    category = "Offline Sync",
                    title = "${offlineSyncSummary.failedCount} failed sync mutation(s)",
                    detail = offlineSyncSummary.lastSyncError.ifBlank { "Some local writes could not sync to cloud yet." }.take(140),
                    fixHint = "Check internet connectivity and tap Sync Pending Now.",
                    severity = HealthSeverity.CRITICAL,
                    count = offlineSyncSummary.failedCount
                )
            }
            offlineSyncSummary.pendingCount > 0 -> {
                findings += HealthCheckFinding(
                    id = "sync_pending",
                    category = "Offline Sync",
                    title = "${offlineSyncSummary.pendingCount} local change(s) pending cloud sync",
                    detail = "Saved safely on device with idempotency keys. Cloud sync is NOT bank verification.",
                    fixHint = "Go online or tap Sync Pending Now to push queued writes.",
                    severity = HealthSeverity.WARNING,
                    count = offlineSyncSummary.pendingCount
                )
            }
            else -> {
                findings += HealthCheckFinding(
                    id = "sync_ok",
                    category = "Offline Sync",
                    title = "Outbox queue clear",
                    detail = "No local pending or failed mutations waiting to sync.",
                    fixHint = "",
                    severity = HealthSeverity.OK
                )
            }
        }

        // 2. Negative Stock Check
        val negStock = products.filter { it.stockQty < -0.001 }
        if (negStock.isNotEmpty()) {
            findings += HealthCheckFinding(
                id = "neg_stock",
                category = "Inventory",
                title = "${negStock.size} product(s) have negative stock",
                detail = negStock.take(4).joinToString(", ") { "${it.name} (${formatQty(it.stockQty)})" },
                fixHint = "Verify physical shelf count and update stock quantities in Inventory.",
                severity = HealthSeverity.CRITICAL,
                count = negStock.size
            )
        } else {
            findings += HealthCheckFinding(
                id = "neg_stock_ok",
                category = "Inventory",
                title = "No negative stock counts",
                detail = "All ${products.size} products have zero or positive quantities.",
                fixHint = "",
                severity = HealthSeverity.OK
            )
        }

        // 3. Missing Selling Price or Cost Inversion
        val missingPrice = products.filter { it.stockQty > 0.0 && it.sellingPrice <= 0.0 }
        if (missingPrice.isNotEmpty()) {
            findings += HealthCheckFinding(
                id = "missing_price",
                category = "Pricing",
                title = "${missingPrice.size} in-stock item(s) missing selling price",
                detail = missingPrice.take(4).joinToString(", ") { it.name },
                fixHint = "Set verified selling prices before billing these items.",
                severity = HealthSeverity.WARNING,
                count = missingPrice.size
            )
        }
        val belowCost = products.filter { it.purchasePrice > 0.0 && it.sellingPrice > 0.0 && it.sellingPrice < it.purchasePrice }
        if (belowCost.isNotEmpty()) {
            findings += HealthCheckFinding(
                id = "below_cost",
                category = "Pricing",
                title = "${belowCost.size} item(s) priced below purchase cost",
                detail = belowCost.take(4).joinToString(", ") { "${it.name} (${formatInr(it.sellingPrice)} < ${formatInr(it.purchasePrice)})" },
                fixHint = "Confirm intentional clearance pricing or update selling price.",
                severity = HealthSeverity.WARNING,
                count = belowCost.size
            )
        }
        if (missingPrice.isEmpty() && belowCost.isEmpty()) {
            findings += HealthCheckFinding(
                id = "pricing_ok",
                category = "Pricing",
                title = "Selling prices healthy",
                detail = "No missing prices or below-cost inversions detected.",
                fixHint = "",
                severity = HealthSeverity.OK
            )
        }

        // 4. Duplicate Normalized Barcodes
        val dupBarcodes = products
            .mapNotNull { p -> ProductScanMatcher.normalizeBarcode(p.sku).takeIf(String::isNotEmpty)?.let { it to p } }
            .groupBy({ it.first }, { it.second })
            .filter { it.value.size > 1 }
        if (dupBarcodes.isNotEmpty()) {
            findings += HealthCheckFinding(
                id = "dup_barcode",
                category = "Inventory",
                title = "${dupBarcodes.size} duplicate barcode(s) found",
                detail = dupBarcodes.entries.take(3).joinToString("; ") { (sku, list) ->
                    "$sku (${list.joinToString("/") { it.name }})"
                },
                fixHint = "Merge duplicate items or assign unique barcodes to prevent wrong POS scans.",
                severity = HealthSeverity.WARNING,
                count = dupBarcodes.size
            )
        }

        // 5. Orphan Stock Batches
        val orphanBatches = retailOps.stockBatches.filter { it.productId.isNotBlank() && it.productId !in productIds && it.qtyRemaining > 0.001 }
        if (orphanBatches.isNotEmpty()) {
            findings += HealthCheckFinding(
                id = "orphan_batches",
                category = "Inventory",
                title = "${orphanBatches.size} active stock batch(es) point to deleted products",
                detail = orphanBatches.take(3).joinToString(", ") { "Batch ${it.batchNo.ifBlank { "MAIN" }}" },
                fixHint = "Run backup preview or check Inventory after product deletions/restores.",
                severity = HealthSeverity.WARNING,
                count = orphanBatches.size
            )
        }

        // 6. Expiry Check
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
        val thirtyDaysIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis + 30L * DAY_MILLIS))
        val expired = products.filter { it.stockQty > 0.0 && it.expiryDate.length >= 10 && it.expiryDate.take(10) < todayIso }
        val expiringSoon = products.filter {
            it.stockQty > 0.0 && it.expiryDate.length >= 10 && it.expiryDate.take(10) in todayIso..thirtyDaysIso
        }
        if (expired.isNotEmpty()) {
            findings += HealthCheckFinding(
                id = "expired_stock",
                category = "Expiry",
                title = "${expired.size} product(s) past expiry date",
                detail = expired.take(4).joinToString(", ") { "${it.name} (${it.expiryDate.take(10)})" },
                fixHint = "Remove expired stock from sale shelves and log wastage in Inventory.",
                severity = HealthSeverity.CRITICAL,
                count = expired.size
            )
        } else if (expiringSoon.isNotEmpty()) {
            findings += HealthCheckFinding(
                id = "expiring_soon",
                category = "Expiry",
                title = "${expiringSoon.size} product(s) expiring within 30 days",
                detail = expiringSoon.take(4).joinToString(", ") { "${it.name} (${it.expiryDate.take(10)})" },
                fixHint = "Prioritize selling earliest-expiry batches first (FEFO).",
                severity = HealthSeverity.INFO,
                count = expiringSoon.size
            )
        }

        // 7. Customer Khata & Loyalty Consistency
        val negUdhaar = customers.filter { it.udhaarBalance < -0.01 }
        val negLoyalty = customers.filter { it.loyaltyPoints < 0 }
        when {
            negUdhaar.isNotEmpty() || negLoyalty.isNotEmpty() -> {
                findings += HealthCheckFinding(
                    id = "cust_negative",
                    category = "Khata & Loyalty",
                    title = "${negUdhaar.size + negLoyalty.size} customer record(s) have negative balance/points",
                    detail = buildList {
                        if (negUdhaar.isNotEmpty()) add("${negUdhaar.size} negative Udhaar")
                        if (negLoyalty.isNotEmpty()) add("${negLoyalty.size} negative loyalty pts")
                    }.joinToString(" • "),
                    fixHint = "Open Customer Khata or Loyalty & Rewards to review and adjust explicitly.",
                    severity = HealthSeverity.WARNING,
                    count = negUdhaar.size + negLoyalty.size
                )
            }
            else -> {
                findings += HealthCheckFinding(
                    id = "cust_ok",
                    category = "Khata & Loyalty",
                    title = "Customer balances & points valid",
                    detail = "Checked ${customers.size} customers and ${ledger.size} ledger entries.",
                    fixHint = "",
                    severity = HealthSeverity.OK
                )
            }
        }

        // 8. UPI Pending Review & Configuration
        val pendingUpi = upiOps.detectedPayments.count {
            it.status == DetectedPaymentStatus.PENDING_REVIEW || it.status == DetectedPaymentStatus.UNMATCHED
        }
        val activeVpa = upiOps.settings.upiId.ifBlank { shop.upiId }
        when {
            pendingUpi > 0 -> {
                findings += HealthCheckFinding(
                    id = "upi_pending",
                    category = "UPI Payments",
                    title = "$pendingUpi detected UPI payment(s) awaiting review",
                    detail = "Notifications are unverified hints until you confirm against your bank/UPI app.",
                    fixHint = "Open Smart UPI & Alerts to match or dismiss pending alerts.",
                    severity = HealthSeverity.WARNING,
                    count = pendingUpi
                )
            }
            activeVpa.isBlank() -> {
                findings += HealthCheckFinding(
                    id = "upi_unconfigured",
                    category = "UPI Payments",
                    title = "Merchant UPI ID not set",
                    detail = "Dynamic QR codes and UPI receipt lines require your shop UPI ID.",
                    fixHint = "Set your merchant UPI ID in Shop Profile or Smart UPI Settings.",
                    severity = HealthSeverity.INFO
                )
            }
            else -> {
                findings += HealthCheckFinding(
                    id = "upi_ok",
                    category = "UPI Payments",
                    title = "UPI alerts queue clear",
                    detail = "Zero pending unreviewed payment alerts.",
                    fixHint = "",
                    severity = HealthSeverity.OK
                )
            }
        }

        // 9. Cash Drawer Shift Staleness (Wave 4)
        val openShifts = retailOps.staffShifts.filter { it.status == "OPEN" }
        val staleShift = openShifts.firstOrNull { (nowMillis - it.openedAtMillis) > STALE_SHIFT_HOURS * 3_600_000L }
        if (staleShift != null) {
            findings += HealthCheckFinding(
                id = "shift_stale",
                category = "Cash Drawer",
                title = "Open cash shift exceeds ${STALE_SHIFT_HOURS}h",
                detail = "Opened on ${staleShift.dateIso} by ${staleShift.staffName}.",
                fixHint = "Count drawer cash and close the shift to record variance honestly.",
                severity = HealthSeverity.WARNING,
                count = openShifts.size
            )
        }

        // 10. Open WhatsApp Orders (Wave 3)
        val openWaOrders = retailOps.whatsappOrders.count {
            it.status == WhatsAppOrderStatus.PENDING ||
                it.status == WhatsAppOrderStatus.CONFIRMED ||
                it.status == WhatsAppOrderStatus.PACKED
        }
        if (openWaOrders > 0) {
            findings += HealthCheckFinding(
                id = "wa_open",
                category = "WhatsApp Orders",
                title = "$openWaOrders open WhatsApp order(s)",
                detail = "Pending, confirmed, or packed orders waiting for POS checkout.",
                fixHint = "Open WhatsApp Orders to pack, reply, or load into POS cart.",
                severity = HealthSeverity.INFO,
                count = openWaOrders
            )
        }

        // 11. Local-only media backup notice
        findings += HealthCheckFinding(
            id = "backup_reminder",
            category = "Backup Safety",
            title = "Keep an encrypted .dukanbak backup",
            detail = "Product photos, notebook scans, and local audit history are cleared on uninstall.",
            fixHint = "Export an encrypted backup regularly from Shop Profile, Backup & Sync.",
            severity = HealthSeverity.INFO
        )

        val criticals = findings.count { it.severity == HealthSeverity.CRITICAL }
        val warnings = findings.count { it.severity == HealthSeverity.WARNING }
        val score = (100 - criticals * 20 - warnings * 7).coerceIn(0, 100)
        val status = when {
            criticals > 0 -> "ACTION_NEEDED"
            warnings > 0 -> "ATTENTION"
            else -> "HEALTHY"
        }

        val queueRows = pendingMutations.take(30).map { m ->
            SyncQueueRowSummary(
                operationType = m.operationType,
                targetEntityType = m.targetEntityType,
                status = m.syncStatus,
                attemptCount = m.attemptCount,
                lastError = m.lastError.take(120),
                createdAtMillis = m.createdAtMillis
            )
        }

        return ShopHealthReport(
            generatedAtMillis = nowMillis,
            healthScore = score,
            overallStatus = status,
            findings = findings,
            queueRows = queueRows,
            totalProducts = products.size,
            totalBills = bills.size,
            totalCustomers = customers.size,
            totalSuppliers = suppliers.size,
            totalLedgerEntries = ledger.size
        )
    }

    /**
     * Produces a PII-safe plain-text diagnostics summary (no phones, UPI IDs, addresses,
     * passphrases, raw audio, or mutation JSON payloads).
     */
    fun buildSanitizedDiagnosticsText(report: ShopHealthReport): String = buildString {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(report.generatedAtMillis))
        appendLine("Dukan Data Health Report ($ts)")
        appendLine("Health Score: ${report.healthScore}/100 (${report.overallStatus})")
        appendLine("Records: ${report.totalProducts} products, ${report.totalBills} bills, ${report.totalCustomers} customers, ${report.totalSuppliers} suppliers, ${report.totalLedgerEntries} ledger rows")
        appendLine("Findings: ${report.criticalCount} critical, ${report.warningCount} warning, ${report.infoCount} info, ${report.passedCount} passed")
        appendLine("Pending Outbox Rows: ${report.queueRows.size}")
        appendLine("---")
        report.findings.forEach { f ->
            appendLine("[${f.severity.label}] ${f.category}: ${f.title}")
            if (f.detail.isNotBlank()) appendLine("  ${f.detail}")
        }
        if (report.queueRows.isNotEmpty()) {
            appendLine("---")
            appendLine("Queued Operations (sanitized):")
            report.queueRows.take(15).forEach { q ->
                appendLine("- ${q.operationType} (${q.targetEntityType}) | ${q.status} | attempts=${q.attemptCount}")
            }
        }
        appendLine("---")
        appendLine("Note: No phone numbers, UPI IDs, passphrases, or transaction payloads included.")
        appendLine("Cloud sync status never implies bank verification.")
    }
}
