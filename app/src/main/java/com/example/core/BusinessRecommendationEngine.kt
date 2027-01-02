package com.example.core

import com.example.data.PoLineParsed

/**
 * Component 5 of the Sinchan Business Brain: BusinessRecommendationEngine.
 * Produces:
 * - Prioritized 6-field suggestions backed by real local records (never fabricated numbers).
 * - Duplicate-safe proactive insights across 11 rule-based detectors using balanced thresholds
 *   (5% low-margin, 25% sales decline, 1.5x expense spike, 30d dead stock, 15d expiry).
 */
object BusinessRecommendationEngine {

    fun buildRecommendations(
        ctx: BiBusinessContext,
        report: BiDeepAnalysisReport
    ): List<BiRecommendation> {
        val recs = mutableListOf<BiRecommendation>()
        val dash = ctx.dashboardSnapshot

        // 1. Sync recovery recommendation
        if (ctx.syncSummary.failedCount > 0) {
            recs.add(
                BiRecommendation(
                    id = "rec_sync_failed",
                    priority = 1,
                    title = "Resolve failed offline sync records",
                    whatIsHappening = "${ctx.syncSummary.failedCount} local mutation(s) failed remote sync while ${ctx.syncSummary.pendingCount} remain queued.",
                    whyItHappened = ctx.syncSummary.lastSyncError.ifBlank { "Network interruption or retryable remote error recorded in pending_sync_mutations." },
                    supportingRecords = listOf(
                        "Failed mutations: ${ctx.syncSummary.failedCount}",
                        "Queued mutations: ${ctx.syncSummary.pendingCount}"
                    ),
                    suggestedAction = "Suggestion: Open Data Health when internet is available and trigger retry sync. Records remain safely stored locally.",
                    riskIfIgnored = "Other devices or cloud backups may stay out of date until sync completes.",
                    confidence = BiConfidenceLevel.HIGH,
                    actionTarget = BiActionTarget.DATA_HEALTH,
                    actionLabel = "Open Data Health"
                )
            )
        }

        // 2. Selling below purchase cost
        if (report.profit30d.belowCostProducts.isNotEmpty()) {
            val top = report.profit30d.belowCostProducts.take(4)
            recs.add(
                BiRecommendation(
                    id = "rec_below_cost",
                    priority = 2,
                    title = "Review products priced below purchase cost",
                    whatIsHappening = "${report.profit30d.belowCostProducts.size} product(s) currently have selling price lower than purchase price.",
                    whyItHappened = "Recorded selling price is below recorded purchase price in the local product catalog.",
                    supportingRecords = top.map {
                        "${it.name}: Buy ${formatInr(it.purchasePrice)} vs Sell ${formatInr(it.sellingPrice)}"
                    },
                    suggestedAction = "Suggestion: Verify whether the purchase price or selling price was mistyped, or intentionally cleared for expiry, before billing further.",
                    riskIfIgnored = "Each unit sold reduces gross profit and creates avoidable cash loss.",
                    confidence = BiConfidenceLevel.HIGH,
                    actionTarget = BiActionTarget.INVENTORY_ALL,
                    actionLabel = "Review Inventory"
                )
            )
        }

        // 3. Expired or expiring stock (<=15d)
        if (report.inventory.expiredProducts.isNotEmpty() || report.inventory.expiredBatches.isNotEmpty() || report.inventory.expiring15d.isNotEmpty()) {
            val expiredTotal = report.inventory.expiredProducts.size + report.inventory.expiredBatches.size
            val support = buildList {
                report.inventory.expiredProducts.take(3).forEach {
                    add("Expired: ${it.name} (${it.expiryDate}, stock ${formatQty(it.stockQty)})")
                }
                report.inventory.expiring15d.take(3).forEach {
                    add("Expiring ≤15d: ${it.name} (${it.expiryDate}, stock ${formatQty(it.stockQty)})")
                }
            }
            recs.add(
                BiRecommendation(
                    id = "rec_expiry",
                    priority = 3,
                    title = if (expiredTotal > 0) "Separate expired stock immediately" else "Clear stock expiring within 15 days",
                    whatIsHappening = "$expiredTotal expired record(s) and ${report.inventory.expiring15d.size} product(s) expiring within ${SinchanBiRules.EXPIRY_WARNING_DAYS} days.",
                    whyItHappened = "Recorded expiry dates are earlier than or within 15 days of ${report.businessDateIso} (IST) with positive stock.",
                    supportingRecords = support,
                    suggestedAction = "Suggestion: Move expired items off shelves, check supplier return eligibility, and prioritize FEFO selling on nearing-expiry packs.",
                    riskIfIgnored = "Direct write-off loss and customer trust risk if expired packs are billed.",
                    confidence = BiConfidenceLevel.HIGH,
                    actionTarget = if (expiredTotal > 0) BiActionTarget.INVENTORY_EXPIRED else BiActionTarget.INVENTORY_EXPIRING_15,
                    actionLabel = if (expiredTotal > 0) "Open Expired" else "Open Expiring"
                )
            )
        }

        // 4. Out-of-stock / low-stock reorder suggestion (with confirmation preview!)
        val reorderList = dash.inventory.topReorderSuggestions
        if (reorderList.isNotEmpty()) {
            val firstSup = ctx.suppliers.firstOrNull()
            val poLines = reorderList.take(8).map {
                PoLineParsed(
                    productId = it.product.id,
                    name = it.product.name,
                    qty = it.suggestedQty,
                    unitCost = it.product.purchasePrice
                )
            }
            val estTotal = roundTwo(poLines.sumOf { it.qty * it.unitCost })
            recs.add(
                BiRecommendation(
                    id = "rec_reorder",
                    priority = 4,
                    title = "Restock out-of-stock and low-stock items",
                    whatIsHappening = "${report.inventory.outOfStockCount} out-of-stock and ${report.inventory.lowStockCount} low-stock SKU(s) detected.",
                    whyItHappened = "Remaining stock is at or below the product's configured minimum stock level.",
                    supportingRecords = reorderList.take(4).map {
                        "${it.product.name}: stock ${formatQty(it.product.stockQty)} / min ${formatQty(it.product.minStock)}, suggest ${formatQty(it.suggestedQty)} ${it.product.unit}"
                    },
                    suggestedAction = "Suggestion: Review quantities and supplier prices, then confirm a draft purchase order before sending to your supplier.",
                    riskIfIgnored = "Missed daily sales and customers switching to nearby shops for essentials.",
                    confidence = if (reorderList.any { it.avgDailySales > 0.0 }) BiConfidenceLevel.HIGH else BiConfidenceLevel.MEDIUM,
                    actionTarget = BiActionTarget.DRAFT_REORDER_PO,
                    actionLabel = "Preview Draft PO",
                    actionPreview = BiActionPreview(
                        id = "prev_po_${report.businessDateIso}",
                        title = "Draft Reorder Purchase Order",
                        description = "Create a local DRAFT purchase order for ${poLines.size} low/out-of-stock item(s) under ${firstSup?.name ?: "Primary Supplier"}.",
                        impactSummary = "Creates PO draft only (no cash paid, no stock changed until received). Est. cost: ${if (estTotal > 0.01) formatInr(estTotal) else "Unavailable (missing purchase prices)"}.",
                        kind = BiActionPreviewKind.DRAFT_REORDER_PO,
                        supplierId = firstSup?.id ?: "general_supplier",
                        supplierName = firstSup?.name ?: "Primary Supplier",
                        estimatedCost = estTotal,
                        poLines = poLines
                    )
                )
            )
        }

        // 5. Declining product sales (>=25% drop vs previous 7-day period)
        if (report.sales7d.decliningProducts.isNotEmpty()) {
            val topDecline = report.sales7d.decliningProducts.take(4)
            recs.add(
                BiRecommendation(
                    id = "rec_declining_sales",
                    priority = 5,
                    title = "Investigate declining 7-day product sales",
                    whatIsHappening = "${report.sales7d.decliningProducts.size} product(s) dropped by ≥${SinchanBiRules.SALES_DECLINE_ALERT_PERCENT.toInt()}% vs the previous 7-day period.",
                    whyItHappened = "Actual 7-day billed revenue fell significantly compared with the prior 7 IST days.",
                    supportingRecords = topDecline.map {
                        "${it.productName}: ${formatInr(it.currentRevenue)} vs ${formatInr(it.previousRevenue)} (${it.deltaPercent?.toInt() ?: 0}%)"
                    },
                    suggestedAction = "Suggestion: Review shelf availability, competitor pricing, and recent purchase-price changes before placing repeat orders.",
                    riskIfIgnored = "Capital can stay tied up in slowing inventory while revenue drifts lower.",
                    confidence = BiConfidenceLevel.MEDIUM,
                    actionTarget = BiActionTarget.INVENTORY_ALL,
                    actionLabel = "Check Products"
                )
            )
        }

        // 6. Low-margin products (<5%)
        if (report.profit30d.lowMarginProducts.isNotEmpty()) {
            recs.add(
                BiRecommendation(
                    id = "rec_low_margin",
                    priority = 6,
                    title = "Review low-margin products (<5%)",
                    whatIsHappening = "${report.profit30d.lowMarginProducts.size} product(s) earned under ${SinchanBiRules.LOW_MARGIN_PERCENT.toInt()}% gross margin in the last 30 days.",
                    whyItHappened = "Small gap between recorded selling price (or heavy discount) and recorded purchase price.",
                    supportingRecords = report.profit30d.lowMarginProducts.take(4).map {
                        "${it.productName}: margin ${it.marginPercent?.let { m -> "$m%" } ?: "Unavailable"} on ${formatInr(it.revenue)} sales"
                    },
                    suggestedAction = "Suggestion: Compare supplier offers and review discount rules before renewing stock.",
                    riskIfIgnored = "High sales volume may generate little net cash after operating expenses.",
                    confidence = BiConfidenceLevel.HIGH,
                    actionTarget = BiActionTarget.PROFIT_REPORTS,
                    actionLabel = "Open Profit Report"
                )
            )
        }

        // 7. Unusual expense spike (>=1.5x baseline)
        if (report.expenses.isSpikeDetected) {
            val ratio = if (report.expenses.avgDailyBaseline > 0.01) {
                roundTwo(report.expenses.todayExpenses / report.expenses.avgDailyBaseline)
            } else 0.0
            recs.add(
                BiRecommendation(
                    id = "rec_expense_spike",
                    priority = 7,
                    title = "Audit today's expense spike",
                    whatIsHappening = "Today's expenses (${formatInr(report.expenses.todayExpenses)}) are ${ratio}× your recent daily average (${formatInr(report.expenses.avgDailyBaseline)}).",
                    whyItHappened = "Recorded operating spend today exceeded the 1.5× threshold across ${report.expenses.baselineActiveDays} active prior day(s).",
                    supportingRecords = listOf(
                        "Today expenses: ${formatInr(report.expenses.todayExpenses)}",
                        "Recent daily avg: ${formatInr(report.expenses.avgDailyBaseline)}"
                    ),
                    suggestedAction = "Suggestion: Confirm whether this was a one-time bill (rent/electricity) or a duplicate expense entry.",
                    riskIfIgnored = "Recurring unreviewed expenses erode net monthly profit.",
                    confidence = BiConfidenceLevel.MEDIUM,
                    actionTarget = BiActionTarget.PROFIT_REPORTS,
                    actionLabel = "View Expenses"
                )
            )
        }

        // 8. Dead stock (30d)
        if (report.inventory.deadStock30d.isNotEmpty()) {
            recs.add(
                BiRecommendation(
                    id = "rec_dead_stock",
                    priority = 8,
                    title = "Free cash from 30-day dead stock",
                    whatIsHappening = "${report.inventory.deadStock30d.size} stocked product(s) had zero sales in the last ${SinchanBiRules.DEAD_STOCK_DAYS} days.",
                    whyItHappened = "No active non-returned bill line matched these products in the 30-day IST window.",
                    supportingRecords = report.inventory.deadStock30d.take(4).map {
                        "${it.name}: ${formatQty(it.stockQty)} ${it.unit}" +
                            if (it.purchasePrice > 0.001) " (cost ${formatInr(it.stockQty * it.purchasePrice)})" else " (cost missing)"
                    },
                    suggestedAction = "Suggestion: Pause reordering these items and consider front-shelf placement or modest combo offers.",
                    riskIfIgnored = "Working capital remains locked and items may approach expiry.",
                    confidence = BiConfidenceLevel.MEDIUM,
                    actionTarget = BiActionTarget.INVENTORY_DEAD_STOCK,
                    actionLabel = "Open Dead Stock"
                )
            )
        }

        // 9. Missing cost data
        if (report.profit30d.missingCostBillCount > 0 || report.inventory.missingCostProductCount > 0) {
            recs.add(
                BiRecommendation(
                    id = "rec_missing_cost",
                    priority = 9,
                    title = "Complete missing purchase-cost records",
                    whatIsHappening = "${report.profit30d.missingCostBillCount} recent bill(s) and ${report.inventory.missingCostProductCount} stocked product(s) lack purchase cost.",
                    whyItHappened = "Purchase price was left at 0 when products were added or billed.",
                    supportingRecords = listOf(
                        "Bills missing cost (30d): ${report.profit30d.missingCostBillCount}/${report.profit30d.totalActiveBillCount}",
                        "Stocked SKUs missing cost: ${report.inventory.missingCostProductCount}/${report.inventory.totalSkus}"
                    ),
                    suggestedAction = "Suggestion: Update purchase price from supplier bills so gross profit, margins, and stock value become accurate.",
                    riskIfIgnored = "Profit and stock valuation stay unavailable, making margin checks unreliable.",
                    confidence = BiConfidenceLevel.HIGH,
                    actionTarget = BiActionTarget.INVENTORY_ALL,
                    actionLabel = "Update Costs"
                )
            )
        }

        // 10. Pending customer dues & supplier dues (neutral phrasing!)
        if (report.customers.totalPendingDues > 0.01) {
            recs.add(
                BiRecommendation(
                    id = "rec_customer_dues",
                    priority = 10,
                    title = "Send polite payment reminders for open dues",
                    whatIsHappening = "${formatInr(report.customers.totalPendingDues)} is currently pending across ${report.customers.customersWithDues.size} customer account(s).",
                    whyItHappened = "Open credit balances remain unpaid in customer Khata records.",
                    supportingRecords = report.customers.customersWithDues.take(4).map {
                        "${it.name}: ${formatInr(it.udhaarBalance)}"
                    },
                    suggestedAction = "Suggestion: Review account history first, then send gentle WhatsApp/SMS reminders for older balances.",
                    riskIfIgnored = "Slower cash recovery can tighten supplier payment liquidity.",
                    confidence = BiConfidenceLevel.HIGH,
                    actionTarget = BiActionTarget.KHATA_CUSTOMERS,
                    actionLabel = "Open Khata"
                )
            )
        }

        if (report.suppliers.totalOutstanding > 0.01) {
            recs.add(
                BiRecommendation(
                    id = "rec_supplier_dues",
                    priority = 11,
                    title = "Plan upcoming supplier settlements",
                    whatIsHappening = "${formatInr(report.suppliers.totalOutstanding)} is outstanding across ${report.suppliers.pendingSuppliers.size} supplier(s).",
                    whyItHappened = "Unpaid balances exist on recorded supplier accounts/purchase orders.",
                    supportingRecords = report.suppliers.pendingSuppliers.take(4).map {
                        "${it.name}: ${formatInr(it.outstandingBalance)}"
                    },
                    suggestedAction = "Suggestion: Match available cash/UPI collections against upcoming supplier due dates before placing new credit POs.",
                    riskIfIgnored = "Potential credit holds or delayed replenishment of fast-moving items.",
                    confidence = BiConfidenceLevel.HIGH,
                    actionTarget = BiActionTarget.KHATA_SUPPLIERS,
                    actionLabel = "Open Suppliers"
                )
            )
        }

        return recs.sortedBy { it.priority }
    }

    fun detectProactiveInsights(
        ctx: BiBusinessContext,
        report: BiDeepAnalysisReport
    ): List<BiInsight> {
        val dateIso = report.businessDateIso
        val nowMs = report.generatedAtMillis
        val list = mutableListOf<BiInsight>()

        fun addInsight(
            category: BiInsightCategory,
            entityKey: String,
            severity: BiInsightSeverity,
            title: String,
            summary: String,
            evidence: String,
            target: BiActionTarget,
            label: String
        ) {
            val fp = "${category.name}|$entityKey|$dateIso"
            list.add(
                BiInsight(
                    id = "ins_${category.name.lowercase()}_${entityKey.hashCode()}_$dateIso",
                    fingerprint = fp,
                    category = category,
                    severity = severity,
                    title = title,
                    summary = summary,
                    supportingEvidence = evidence,
                    generatedAtMillis = nowMs,
                    businessDateIso = dateIso,
                    status = BiInsightStatus.ACTIVE,
                    actionTarget = target,
                    actionLabel = label
                )
            )
        }

        // 1. Sales decline (>=25% vs yesterday)
        val dayPerf = ctx.dashboardSnapshot.performance.todayVsYesterday
        if (dayPerf.hasPreviousBaseline && (dayPerf.salesDeltaPercent ?: 0.0) <= -SinchanBiRules.SALES_DECLINE_ALERT_PERCENT) {
            addInsight(
                category = BiInsightCategory.SALES_DECLINE,
                entityKey = "day_overall",
                severity = BiInsightSeverity.WARNING,
                title = "Significant sales decline today",
                summary = "Net sales dropped ${dayPerf.salesDeltaPercent?.toInt()}% compared with yesterday (${dayPerf.previousRangeLabel}).",
                evidence = "Today: ${formatInr(dayPerf.currentSales)} (${dayPerf.currentBills} bills) vs Yesterday: ${formatInr(dayPerf.previousSales)} (${dayPerf.previousBills} bills).",
                target = BiActionTarget.PROFIT_REPORTS,
                label = "View Sales"
            )
        }

        // 2. Expense spike (>=1.5x)
        if (report.expenses.isSpikeDetected) {
            val ratio = roundTwo(report.expenses.todayExpenses / report.expenses.avgDailyBaseline.coerceAtLeast(1.0))
            addInsight(
                category = BiInsightCategory.EXPENSE_SPIKE,
                entityKey = "daily_expense",
                severity = BiInsightSeverity.WARNING,
                title = "Unusual expense increase today",
                summary = "Expenses hit ${ratio}× your recent daily baseline.",
                evidence = "Today: ${formatInr(report.expenses.todayExpenses)} vs avg ${formatInr(report.expenses.avgDailyBaseline)} (${report.expenses.baselineActiveDays} active days).",
                target = BiActionTarget.PROFIT_REPORTS,
                label = "Check Expenses"
            )
        }

        // 3. Selling below cost
        if (report.profit30d.belowCostProducts.isNotEmpty()) {
            val names = report.profit30d.belowCostProducts.take(3).joinToString(", ") { it.name }
            addInsight(
                category = BiInsightCategory.BELOW_COST,
                entityKey = "below_cost_catalog",
                severity = BiInsightSeverity.CRITICAL,
                title = "Products priced below purchase cost",
                summary = "${report.profit30d.belowCostProducts.size} SKU(s) sell below recorded purchase price.",
                evidence = "Affected: $names.",
                target = BiActionTarget.INVENTORY_ALL,
                label = "Inspect Prices"
            )
        }

        // 4. Low-margin products (<5%)
        if (report.profit30d.lowMarginProducts.isNotEmpty()) {
            val names = report.profit30d.lowMarginProducts.take(3).joinToString(", ") { "${it.productName} (${it.marginPercent}%)" }
            addInsight(
                category = BiInsightCategory.LOW_MARGIN,
                entityKey = "low_margin_30d",
                severity = BiInsightSeverity.WARNING,
                title = "Low-margin products (<5%)",
                summary = "${report.profit30d.lowMarginProducts.size} sold product(s) earned under 5% margin in 30 days.",
                evidence = "Lowest: $names.",
                target = BiActionTarget.PROFIT_REPORTS,
                label = "Open Margins"
            )
        }

        // 5. Stockout risk
        if (report.inventory.outOfStockCount > 0 || report.inventory.lowStockCount > 0) {
            addInsight(
                category = BiInsightCategory.STOCKOUT_RISK,
                entityKey = "stock_risk",
                severity = if (report.inventory.outOfStockCount > 0) BiInsightSeverity.CRITICAL else BiInsightSeverity.WARNING,
                title = if (report.inventory.outOfStockCount > 0) "Out-of-stock products detected" else "Low-stock risk",
                summary = "${report.inventory.outOfStockCount} out of stock and ${report.inventory.lowStockCount} below minimum level.",
                evidence = "Total tracked SKUs: ${report.inventory.totalSkus}.",
                target = if (report.inventory.outOfStockCount > 0) BiActionTarget.INVENTORY_OUT_OF_STOCK else BiActionTarget.INVENTORY_LOW,
                label = "Open Stock"
            )
        }

        // 6. Dead stock (30d)
        if (report.inventory.deadStock30d.isNotEmpty()) {
            val sample = report.inventory.deadStock30d.take(3).joinToString(", ") { it.name }
            addInsight(
                category = BiInsightCategory.DEAD_STOCK,
                entityKey = "dead_30d",
                severity = BiInsightSeverity.INFO,
                title = "Dead stock (no sales in 30 days)",
                summary = "${report.inventory.deadStock30d.size} stocked product(s) had zero billed sales in 30 IST days.",
                evidence = "Examples: $sample.",
                target = BiActionTarget.INVENTORY_DEAD_STOCK,
                label = "Review Dead Stock"
            )
        }

        // 7. Expiring / Expired inventory
        if (report.inventory.expiredProducts.isNotEmpty() || report.inventory.expiredBatches.isNotEmpty() || report.inventory.expiring15d.isNotEmpty()) {
            val expCount = report.inventory.expiredProducts.size + report.inventory.expiredBatches.size
            addInsight(
                category = BiInsightCategory.EXPIRY_RISK,
                entityKey = "expiry_check",
                severity = if (expCount > 0) BiInsightSeverity.CRITICAL else BiInsightSeverity.WARNING,
                title = if (expCount > 0) "Expired stock needs removal" else "Inventory expiring within 15 days",
                summary = "$expCount expired record(s), ${report.inventory.expiring15d.size} SKU(s) expiring within 15 days.",
                evidence = "Checked against $dateIso (IST).",
                target = if (expCount > 0) BiActionTarget.INVENTORY_EXPIRED else BiActionTarget.INVENTORY_EXPIRING_15,
                label = "Open Expiry"
            )
        }

        // 8. Increasing / open customer dues
        if (report.customers.totalPendingDues > 0.01) {
            val topNames = report.customers.customersWithDues.take(3).joinToString(", ") { "${it.name} (${formatInr(it.udhaarBalance, false)})" }
            addInsight(
                category = BiInsightCategory.CUSTOMER_DUES,
                entityKey = "cust_dues",
                severity = BiInsightSeverity.INFO,
                title = "Open customer dues pending",
                summary = "${formatInr(report.customers.totalPendingDues)} pending across ${report.customers.customersWithDues.size} customer account(s).",
                evidence = "Largest balances: $topNames.",
                target = BiActionTarget.KHATA_CUSTOMERS,
                label = "Open Khata"
            )
        }

        // 9. Pending supplier payments
        if (report.suppliers.totalOutstanding > 0.01) {
            val topSup = report.suppliers.pendingSuppliers.take(3).joinToString(", ") { "${it.name} (${formatInr(it.outstandingBalance, false)})" }
            addInsight(
                category = BiInsightCategory.SUPPLIER_DUES,
                entityKey = "sup_dues",
                severity = BiInsightSeverity.WARNING,
                title = "Pending supplier payments",
                summary = "${formatInr(report.suppliers.totalOutstanding)} owed across ${report.suppliers.pendingSuppliers.size} supplier(s).",
                evidence = "Top pending: $topSup.",
                target = BiActionTarget.KHATA_SUPPLIERS,
                label = "Open Suppliers"
            )
        }

        // 10. Missing purchase-cost data
        if (report.profit30d.missingCostBillCount > 0 || report.inventory.missingCostProductCount > 0) {
            addInsight(
                category = BiInsightCategory.MISSING_COST_DATA,
                entityKey = "missing_cost",
                severity = BiInsightSeverity.INFO,
                title = "Purchase-cost data incomplete",
                summary = "Profit/stock valuation is unavailable for items missing purchase price.",
                evidence = "${report.profit30d.missingCostBillCount} bill(s) and ${report.inventory.missingCostProductCount} stocked SKU(s) have ₹0 cost.",
                target = BiActionTarget.INVENTORY_ALL,
                label = "Fix Costs"
            )
        }

        // 11. Unresolved synchronization issues
        if (ctx.syncSummary.failedCount > 0 || ctx.syncSummary.pendingCount > 0) {
            addInsight(
                category = BiInsightCategory.SYNC_ISSUE,
                entityKey = "sync_outbox",
                severity = if (ctx.syncSummary.failedCount > 0) BiInsightSeverity.CRITICAL else BiInsightSeverity.INFO,
                title = if (ctx.syncSummary.failedCount > 0) "Unresolved sync failures" else "Pending offline sync queue",
                summary = "${ctx.syncSummary.failedCount} failed and ${ctx.syncSummary.pendingCount} queued mutation(s) awaiting cloud sync.",
                evidence = ctx.syncSummary.lastSyncError.ifBlank { "Recorded in local pending_sync_mutations outbox." },
                target = BiActionTarget.DATA_HEALTH,
                label = "Data Health"
            )
        }

        return list
    }
}
