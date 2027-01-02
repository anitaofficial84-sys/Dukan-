package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.LedgerEntry
import com.example.data.LoyaltyEvent
import com.example.data.Product
import com.example.data.RetailOpsSnapshot
import com.example.data.SplitPaymentRecord
import com.example.data.decodeBillLine
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Phase 9: Local-first Customer Relationship Intelligence Engine.
 * - Uses Asia/Kolkata boundaries exclusively.
 * - Deduplicates bills and excludes cancelled/void bills from purchase value.
 * - Reconciles split payments without double counting.
 * - Keeps old-balance repayments strictly separate from new purchases.
 * - Reuses LoyaltyEngine directly and never creates automatic discounts, coupons, or messages.
 */
object CustomerIntelligenceEngine {

    private fun billTs(b: Bill): Long = b.createdAt?.toDate()?.time ?: b.updatedAt?.toDate()?.time ?: 0L
    private fun ledgerTs(l: LedgerEntry): Long = l.createdAt?.toDate()?.time ?: l.updatedAt?.toDate()?.time ?: 0L
    private fun customerCreatedTs(c: Customer): Long = c.createdAt?.toDate()?.time ?: 0L

    private fun isCancelledBill(status: String): Boolean {
        val s = status.uppercase(Locale.US)
        return s == "CANCELLED" || s == "VOID"
    }

    private fun isReturnedBill(status: String): Boolean {
        val s = status.uppercase(Locale.US)
        return s == "RETURNED" || s == "EXCHANGED"
    }

    private fun isRepaymentLedgerEntry(entryType: String): Boolean {
        val t = entryType.uppercase(Locale.US)
        return t == "PAYMENT" || t == "JAMMA" || t == "RECEIVED" || t == "PAID"
    }

    private fun resolveDateWindow(
        range: CustomerIntelDateRange,
        customStartIso: String,
        customEndIso: String,
        nowMs: Long
    ): Triple<Long, Long, String> {
        val todayStart = istStartOfDayMillis(nowMs)
        val tomorrowStart = todayStart + CustomerIntelRules.ONE_DAY_MS
        return when (range) {
            CustomerIntelDateRange.TODAY -> Triple(todayStart, tomorrowStart, "Today (${istDateIso(nowMs)})")
            CustomerIntelDateRange.LAST_7D -> {
                val start = todayStart - 6L * CustomerIntelRules.ONE_DAY_MS
                Triple(start, tomorrowStart, "Last 7 days (${istDateIso(start)} to ${istDateIso(nowMs)})")
            }
            CustomerIntelDateRange.LAST_30D -> {
                val start = todayStart - 29L * CustomerIntelRules.ONE_DAY_MS
                Triple(start, tomorrowStart, "Last 30 days (${istDateIso(start)} to ${istDateIso(nowMs)})")
            }
            CustomerIntelDateRange.LAST_90D -> {
                val start = todayStart - 89L * CustomerIntelRules.ONE_DAY_MS
                Triple(start, tomorrowStart, "Last 90 days (${istDateIso(start)} to ${istDateIso(nowMs)})")
            }
            CustomerIntelDateRange.ALL_TIME -> Triple(0L, Long.MAX_VALUE, "All recorded history")
            CustomerIntelDateRange.CUSTOM -> {
                val s = parseIstIsoDateStartMillis(customStartIso) ?: (todayStart - 29L * CustomerIntelRules.ONE_DAY_MS)
                val e = parseIstIsoDateEndMillis(customEndIso)?.plus(1L) ?: tomorrowStart
                val safeStart = minOf(s, e - 1L)
                val safeEnd = maxOf(e, safeStart + 1L)
                Triple(safeStart, safeEnd, "${istDateIso(safeStart)} to ${istDateIso(safeEnd - 1L)}")
            }
        }
    }

    fun analyze(
        customers: List<Customer>,
        bills: List<Bill>,
        products: List<Product> = emptyList(),
        ledger: List<LedgerEntry> = emptyList(),
        retailOps: RetailOpsSnapshot = RetailOpsSnapshot(),
        syncSummary: OfflineSyncSummary = OfflineSyncSummary(),
        prefs: CustomerIntelPreferences = CustomerIntelPreferences(),
        dateRange: CustomerIntelDateRange = CustomerIntelDateRange.LAST_30D,
        customStartIso: String = "",
        customEndIso: String = "",
        isOffline: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): CustomerIntelligenceReport {
        val normPrefs = prefs.normalized()
        val todayStart = istStartOfDayMillis(nowMs)
        val tomorrowStart = todayStart + CustomerIntelRules.ONE_DAY_MS
        val todayIso = istDateIso(nowMs)
        val (winStart, winEnd, winLabel) = resolveDateWindow(dateRange, customStartIso, customEndIso, nowMs)

        val monthStart = todayStart - 29L * CustomerIntelRules.ONE_DAY_MS
        val prevMonthStart = monthStart - 30L * CustomerIntelRules.ONE_DAY_MS
        val ninetyStart = todayStart - 89L * CustomerIntelRules.ONE_DAY_MS

        // Deduplicate bills safely by id and (billNumber + total + IST date)
        val seenIds = HashSet<String>()
        val seenSignatures = HashSet<String>()
        var duplicateBillsSkipped = 0
        var cancelledBillsExcluded = 0
        val dedupedBills = mutableListOf<Bill>()

        for (b in bills) {
            if (b.id.isNotBlank() && !seenIds.add(b.id)) {
                duplicateBillsSkipped++
                continue
            }
            val ts = billTs(b)
            if (b.billNumber.isNotBlank() && ts > 0L) {
                val sig = "${b.billNumber.trim().uppercase(Locale.US)}|${roundTwo(b.totalAmount)}|${istDateIso(ts)}"
                if (!seenSignatures.add(sig)) {
                    duplicateBillsSkipped++
                    continue
                }
            }
            if (isCancelledBill(b.status)) {
                cancelledBillsExcluded++
                continue
            }
            dedupedBills.add(b)
        }

        val splitByBillId = retailOps.splitPayments
            .filter { it.billId.isNotBlank() }
            .associateBy { it.billId }
        val splitByBillNum = retailOps.splitPayments
            .filter { it.billNumber.isNotBlank() }
            .associateBy { it.billNumber.trim().uppercase(Locale.US) }

        val productById = products.associateBy { it.id }
        val billsByCustomer = dedupedBills.filter { it.customerId.isNotBlank() }.groupBy { it.customerId }
        val cancelledByCustomer = bills.filter { it.customerId.isNotBlank() && isCancelledBill(it.status) }
            .distinctBy { it.id.ifBlank { "${it.billNumber}|${billTs(it)}" } }
            .groupBy { it.customerId }
        val refundsByCustomer = retailOps.refundRecords.filter { it.customerId.isNotBlank() }.groupBy { it.customerId }
        val ledgerByCustomer = ledger.filter { it.customerId.isNotBlank() }.groupBy { it.customerId }
        val txByCustomer = retailOps.customerTransactions.filter { it.customerId.isNotBlank() }.groupBy { it.customerId }
        val loyaltyByCustomer = retailOps.loyaltyEvents.filter { it.customerId.isNotBlank() }.groupBy { it.customerId }

        var totalSplitReconciled = 0
        var totalOldBalancePaymentsExcluded = 0.0

        val globalProductAgg = mutableMapOf<String, MutableProductAgg>()
        val profiles = mutableListOf<CustomerIntelligenceProfile>()

        val sortedUniqueCustomers = customers.distinctBy { it.id.ifBlank { "${it.name}|${it.phone}" } }

        for (c in sortedUniqueCustomers) {
            val cAllBills = billsByCustomer[c.id].orEmpty()
            val cCompletedAll = cAllBills.filter { !isReturnedBill(it.status) }.sortedBy { billTs(it) }
            val cReturnedAll = cAllBills.filter { isReturnedBill(it.status) }
            val cCancelledCount = cancelledByCustomer[c.id].orEmpty().size
            val cCompletedInWin = cCompletedAll.filter {
                val ts = billTs(it)
                ts in winStart until winEnd
            }

            // Reconcile payment breakdown in selected window without double-counting split bills
            var cashPaid = 0.0
            var upiPaid = 0.0
            var creditSales = 0.0
            var splitBillCount = 0

            for (b in cCompletedInWin) {
                val split: SplitPaymentRecord? = splitByBillId[b.id]
                    ?: splitByBillNum[b.billNumber.trim().uppercase(Locale.US)]
                if (split != null) {
                    splitBillCount++
                    totalSplitReconciled++
                    cashPaid += split.cashAmount.coerceAtLeast(0.0)
                    upiPaid += split.upiAmount.coerceAtLeast(0.0)
                    creditSales += split.creditAmount.coerceAtLeast(0.0)
                } else {
                    val mode = b.paymentMode.uppercase(Locale.US)
                    val due = b.dueAmount.coerceAtLeast(0.0)
                    val paid = b.paidAmount.coerceAtLeast(0.0)
                    when {
                        mode == "UPI" -> {
                            upiPaid += paid
                            creditSales += due
                        }
                        mode == "CREDIT" || mode == "UDHAAR" -> {
                            creditSales += due
                            cashPaid += paid
                        }
                        mode.contains("SPLIT") -> {
                            splitBillCount++
                            totalSplitReconciled++
                            // Conservative fallback if SplitPaymentRecord missing: allocate paid to cash and due to credit
                            cashPaid += paid
                            creditSales += due
                        }
                        else -> {
                            cashPaid += paid
                            creditSales += due
                        }
                    }
                }
            }

            // Old-balance repayments strictly tracked separately from purchase value
            val seenPayKeys = HashSet<String>()
            var oldBalancePayments = 0.0
            for (le in ledgerByCustomer[c.id].orEmpty()) {
                val ts = ledgerTs(le)
                if (ts !in winStart until winEnd) continue
                if (!isRepaymentLedgerEntry(le.entryType)) continue
                val key = le.id.ifBlank { "${ts}|${roundTwo(le.amount)}" }
                if (seenPayKeys.add(key)) {
                    oldBalancePayments += le.amount.coerceAtLeast(0.0)
                }
            }
            for (tx in txByCustomer[c.id].orEmpty()) {
                if (tx.txType.uppercase(Locale.US) != "PAYMENT") continue
                if (tx.timestampMillis !in winStart until winEnd) continue
                val key = tx.sourceKey.ifBlank { tx.id.ifBlank { "${tx.timestampMillis}|${roundTwo(tx.paidAmount)}" } }
                if (seenPayKeys.add(key) && ledgerByCustomer[c.id].orEmpty().none {
                        isRepaymentLedgerEntry(it.entryType) &&
                            abs(ledgerTs(it) - tx.timestampMillis) < 5_000L &&
                            abs(it.amount - tx.paidAmount.coerceAtLeast(tx.totalAmount)) < 0.05
                    }
                ) {
                    oldBalancePayments += tx.paidAmount.coerceAtLeast(tx.totalAmount).coerceAtLeast(0.0)
                }
            }
            oldBalancePayments = roundTwo(oldBalancePayments)
            totalOldBalancePaymentsExcluded += oldBalancePayments

            // Refunds in window
            val refundTotal = roundTwo(
                refundsByCustomer[c.id].orEmpty()
                    .filter { it.timestampMillis in winStart until winEnd }
                    .sumOf { it.refundAmount.coerceAtLeast(0.0) } +
                    cReturnedAll.filter { billTs(it) in winStart until winEnd }
                        .filter { rb ->
                            refundsByCustomer[c.id].orEmpty().none {
                                (rb.id.isNotBlank() && it.billId == rb.id) ||
                                    (rb.billNumber.isNotBlank() && it.billNumber.equals(rb.billNumber, ignoreCase = true))
                            }
                        }
                        .sumOf { it.totalAmount.coerceAtLeast(0.0) }
            )

            val periodValue = roundTwo(cCompletedInWin.sumOf { it.totalAmount.coerceAtLeast(0.0) })
            val lifetimeValue = roundTwo(cCompletedAll.sumOf { it.totalAmount.coerceAtLeast(0.0) })
            val lifetimeBills = cCompletedAll.size

            val bills90d = cCompletedAll.filter { billTs(it) in ninetyStart until tomorrowStart }
            val spend90d = roundTwo(bills90d.sumOf { it.totalAmount.coerceAtLeast(0.0) })
            val recentBills30d = cCompletedAll.filter { billTs(it) in monthStart until tomorrowStart }
            val priorBills30d = cCompletedAll.filter { billTs(it) in prevMonthStart until monthStart }
            val recentSpend30d = roundTwo(recentBills30d.sumOf { it.totalAmount.coerceAtLeast(0.0) })
            val priorSpend30d = roundTwo(priorBills30d.sumOf { it.totalAmount.coerceAtLeast(0.0) })

            val firstPurchaseMs = cCompletedAll.map(::billTs).filter { it > 0L }.minOrNull()
            val lastPurchaseMs = cCompletedAll.map(::billTs).filter { it > 0L }.maxOrNull()
            val daysSinceLast = lastPurchaseMs?.let {
                ((todayStart - istStartOfDayMillis(it)) / CustomerIntelRules.ONE_DAY_MS).toInt().coerceAtLeast(0)
            }
            val relStartMs = listOfNotNull(firstPurchaseMs, customerCreatedTs(c).takeIf { it > 0L }).minOrNull() ?: nowMs
            val relDurationDays = ((todayStart - istStartOfDayMillis(relStartMs)) / CustomerIntelRules.ONE_DAY_MS).toInt().coerceAtLeast(0)

            val billTimestampsAsc = cCompletedAll.map(::billTs).filter { it > 0L }.sorted()
            val intervals = if (billTimestampsAsc.size >= 2) {
                billTimestampsAsc.zipWithNext { a, b ->
                    ((istStartOfDayMillis(b) - istStartOfDayMillis(a)) / CustomerIntelRules.ONE_DAY_MS).toDouble().coerceAtLeast(0.0)
                }
            } else emptyList()
            val typicalIntervalDays = if (intervals.isNotEmpty()) roundTwo(intervals.average()) else null
            val previousIntervalDays = if (intervals.size >= 2) {
                roundTwo(intervals.dropLast(1).average())
            } else typicalIntervalDays

            val avgBillValue = if (lifetimeBills > 0) roundTwo(lifetimeValue / lifetimeBills) else 0.0
            val activeMonths = max(1.0, relDurationDays / 30.0)
            val freqPerMonth = roundTwo(lifetimeBills / activeMonths)

            // Product & category preferences + co-occurrence combos (from all completed bills for reliable patterns)
            val prodAgg = mutableMapOf<String, CustomerProdAgg>()
            val catCount = mutableMapOf<String, Int>()
            val pairCount = mutableMapOf<Pair<String, String>, Int>()

            for (b in cCompletedAll) {
                val bTs = billTs(b)
                val bProductNames = mutableSetOf<String>()
                val inWindow = bTs in winStart until winEnd

                for (raw in b.itemsSummary) {
                    val line = decodeBillLine(raw) ?: continue
                    if (line.name.isBlank() || line.qty <= 0.0) continue
                    val pObj = productById[line.productId]
                    val cat = pObj?.category?.ifBlank { "General" } ?: "General"
                    val key = line.productId.ifBlank { line.name.lowercase(Locale.US) }
                    val pa = prodAgg.getOrPut(key) {
                        CustomerProdAgg(line.productId, line.name, cat)
                    }
                    pa.totalQty = roundTwo(pa.totalQty + line.qty)
                    if (bTs > 0L) pa.dates.add(bTs)
                    catCount[cat] = (catCount[cat] ?: 0) + 1
                    bProductNames.add(line.name)

                    if (inWindow) {
                        val g = globalProductAgg.getOrPut(key) {
                            MutableProductAgg(line.productId, line.name, cat)
                        }
                        g.totalQty = roundTwo(g.totalQty + line.qty)
                        g.totalRevenue = roundTwo(g.totalRevenue + line.qty * line.price)
                        g.customerIds.add(c.id)
                    }
                }
                val sortedNames = bProductNames.sorted()
                for (i in sortedNames.indices) {
                    for (j in i + 1 until sortedNames.size) {
                        val pair = sortedNames[i] to sortedNames[j]
                        pairCount[pair] = (pairCount[pair] ?: 0) + 1
                    }
                }
            }

            val topProdPrefs = prodAgg.values.map { pa ->
                val ascDates = pa.dates.sorted()
                val pIntervals = if (ascDates.size >= 2) {
                    ascDates.zipWithNext { a, b ->
                        ((istStartOfDayMillis(b) - istStartOfDayMillis(a)) / CustomerIntelRules.ONE_DAY_MS).toDouble().coerceAtLeast(1.0)
                    }
                } else emptyList()
                val pTypInt = if (pIntervals.isNotEmpty()) roundTwo(pIntervals.average()) else null
                val pLast = ascDates.lastOrNull() ?: 0L
                val pDaysSince = if (pLast > 0L) ((todayStart - istStartOfDayMillis(pLast)) / CustomerIntelRules.ONE_DAY_MS).toInt().coerceAtLeast(0) else null
                val reminderDue = pTypInt != null && ascDates.size >= 2 && pDaysSince != null && pDaysSince >= (pTypInt * 0.9)
                val reason = if (reminderDue && pTypInt != null && pDaysSince != null) {
                    "Typically purchased every ${roundTwo(pTypInt)}d; last bought ${pDaysSince}d ago (${ascDates.size}x)."
                } else ""
                CustomerProductPreferenceItem(
                    productId = pa.productId,
                    productName = pa.productName,
                    category = pa.category,
                    totalQty = pa.totalQty,
                    purchaseCount = ascDates.size,
                    lastPurchaseDateMs = pLast,
                    typicalIntervalDays = pTypInt,
                    isRepeatReminderDue = reminderDue,
                    reminderReason = reason
                )
            }.sortedWith(compareByDescending<CustomerProductPreferenceItem> { it.purchaseCount }.thenByDescending { it.totalQty })

            val combos = pairCount.entries
                .filter { it.value >= 2 }
                .sortedByDescending { it.value }
                .take(5)
                .map { CustomerProductCombo(it.key.first, it.key.second, it.value) }

            val remindersDue = topProdPrefs.filter { it.isRepeatReminderDue }

            // Repeat rate & purchase frequency trend
            val repeatProdCount = prodAgg.values.count { it.dates.size >= 2 }
            val repeatPurchaseRate = if (prodAgg.isNotEmpty()) roundTwo((repeatProdCount.toDouble() / prodAgg.size) * 100.0) else 0.0
            val freqTrendPercent = if (priorBills30d.isNotEmpty()) {
                roundTwo(((recentBills30d.size - priorBills30d.size).toDouble() / priorBills30d.size) * 100.0)
            } else null

            // Loyalty snapshot (reuses LoyaltyEngine directly + duplicate detection)
            val cLoyaltyEvents = loyaltyByCustomer[c.id].orEmpty().sortedByDescending { it.timestampMillis }
            val loySummary = LoyaltyEngine.summarizeCustomer(c, retailOps.loyaltyEvents, retailOps.loyaltySettings)
            val dupKeys = mutableSetOf<String>()
            var dupLoyaltyCount = 0
            for (ev in cLoyaltyEvents) {
                val k = ev.idempotencyKey.ifBlank { "${ev.type}|${ev.billId.ifBlank { ev.billNumber }}|${ev.pointsDelta}" }
                if (!dupKeys.add(k)) dupLoyaltyCount++
            }
            val minRedeemableRs = 10.0
            val rewardEligible = retailOps.loyaltySettings.enabled && loySummary.rupeeValue >= minRedeemableRs
            val availableRewards = if (rewardEligible) (loySummary.rupeeValue / minRedeemableRs).toInt() else 0
            val loyaltySnap = CustomerLoyaltySnapshot(
                summary = loySummary,
                availableRewardsCount = availableRewards,
                rewardEligible = rewardEligible,
                expiryRuleNote = "No point expiry rule configured.",
                duplicateEventsDetected = dupLoyaltyCount,
                recentHistory = cLoyaltyEvents.take(15)
            )

            // Payment behaviour note
            val payNote = buildPaymentBehaviourNote(
                cashPaid = cashPaid,
                upiPaid = upiPaid,
                creditSales = creditSales,
                oldBalancePayments = oldBalancePayments,
                outstanding = c.udhaarBalance,
                completedCount = cCompletedInWin.size
            )
            val payments = CustomerPaymentBreakdown(
                cashPaid = roundTwo(cashPaid),
                upiPaid = roundTwo(upiPaid),
                creditSales = roundTwo(creditSales),
                oldBalancePayments = oldBalancePayments,
                refundTotal = refundTotal,
                outstandingBalance = roundTwo(c.udhaarBalance.coerceAtLeast(0.0)),
                splitBillCount = splitBillCount,
                completedBillCount = cCompletedInWin.size,
                cancelledBillCount = cCancelledCount,
                returnedBillCount = cReturnedAll.size,
                paymentBehaviourNote = payNote
            )

            // Customer Value Estimate (A. Historical vs B. Estimated Future)
            var costAvailableSum = 0.0
            var revenueWithCostSum = 0.0
            var missingCostBills = 0
            for (b in cCompletedAll) {
                val hasCost = b.totalCost > 0.001 || b.itemsSummary.any { (decodeBillLine(it)?.cost ?: 0.0) > 0.001 }
                if (hasCost) {
                    val cost = if (b.totalCost > 0.001) b.totalCost else b.itemsSummary.sumOf { raw ->
                        val l = decodeBillLine(raw)
                        if (l != null && l.cost > 0.0) l.cost * l.qty else 0.0
                    }
                    costAvailableSum += cost
                    revenueWithCostSum += b.totalAmount
                } else {
                    missingCostBills++
                }
            }
            val hasReliableCost = cCompletedAll.isNotEmpty() && missingCostBills == 0 && revenueWithCostSum > 0.001
            val histMargin = if (hasReliableCost) roundTwo(revenueWithCostSum - costAvailableSum) else null
            val futureEstimate = if (lifetimeBills >= CustomerIntelRules.MIN_BILLS_FOR_FUTURE_ESTIMATE && relDurationDays >= 14) {
                roundTwo(avgBillValue * freqPerMonth * (CustomerIntelRules.FUTURE_ESTIMATE_DAYS / 30.0))
            } else null
            val futureConf = when {
                lifetimeBills >= 6 && relDurationDays >= 45 && daysSinceLast != null && daysSinceLast <= normPrefs.inactiveDaysThreshold -> CustomerConfidence.HIGH
                lifetimeBills >= 4 && relDurationDays >= 21 -> CustomerConfidence.MEDIUM
                lifetimeBills >= CustomerIntelRules.MIN_BILLS_FOR_FUTURE_ESTIMATE -> CustomerConfidence.LOW
                else -> CustomerConfidence.INSUFFICIENT
            }
            val valueEstimate = CustomerValueEstimate(
                historicalCompletedValue = lifetimeValue,
                historicalContributionMargin = histMargin,
                hasReliableCost = hasReliableCost,
                missingCostBillCount = missingCostBills,
                avgBillValue = avgBillValue,
                purchaseFrequencyPerMonth = freqPerMonth,
                relationshipDurationDays = relDurationDays,
                repeatPurchaseRate = repeatPurchaseRate,
                estimatedFuture90dValue = futureEstimate,
                futureConfidence = futureConf,
                futureExplanation = if (futureEstimate != null) {
                    "Estimate: avg ${formatInr(avgBillValue)} × ${roundTwo(freqPerMonth)}/mo × 3 mo = ${formatInr(futureEstimate)} (not guaranteed)."
                } else {
                    "Need at least ${CustomerIntelRules.MIN_BILLS_FOR_FUTURE_ESTIMATE} completed bills across 14+ days for a reliable future estimate."
                },
                limitations = if (!hasReliableCost) {
                    "Profit contribution unavailable: purchase cost missing on $missingCostBills bill(s)."
                } else {
                    "Based solely on historical completed purchases; excludes cancelled bills & old-balance repayments."
                },
                isEstimate = true
            )

            // Retention Signal (neutral & evidence-based)
            val spendChangePct = if (priorSpend30d > 0.01) {
                roundTwo(((recentSpend30d - priorSpend30d) / priorSpend30d) * 100.0)
            } else null
            val intervalStretched = previousIntervalDays != null &&
                previousIntervalDays > 0.0 &&
                daysSinceLast != null &&
                lifetimeBills >= CustomerIntelRules.MIN_BILLS_FOR_RETENTION_CHECK &&
                daysSinceLast >= previousIntervalDays * normPrefs.atRiskIntervalMultiplier &&
                daysSinceLast >= 14
            val spendDropped = priorSpend30d > 0.01 && spendChangePct != null &&
                spendChangePct <= -CustomerIntelRules.DEFAULT_AT_RISK_MIN_DECLINE_PERCENT &&
                lifetimeBills >= CustomerIntelRules.MIN_BILLS_FOR_RETENTION_CHECK
            val isAtRisk = (intervalStretched || spendDropped) &&
                !(daysSinceLast != null && daysSinceLast >= normPrefs.inactiveDaysThreshold && relDurationDays >= normPrefs.minHistoryDaysForInactive)

            val retentionSignal = if (isAtRisk) {
                val rReason = buildString {
                    if (intervalStretched && previousIntervalDays != null && daysSinceLast != null) {
                        append("Gap ${daysSinceLast}d vs typical ${roundTwo(previousIntervalDays)}d interval.")
                    }
                    if (spendDropped && spendChangePct != null) {
                        if (isNotEmpty()) append(" ")
                        append("30d spend changed ${spendChangePct.toInt()}% (${formatInr(recentSpend30d)} vs ${formatInr(priorSpend30d)}).")
                    }
                }
                CustomerRetentionSignal(
                    isFlagged = true,
                    previousIntervalDays = previousIntervalDays,
                    currentDaysSincePurchase = daysSinceLast,
                    recentSpend30d = recentSpend30d,
                    priorSpend30d = priorSpend30d,
                    spendChangePercent = spendChangePct,
                    reason = rReason,
                    evidenceSummary = "$lifetimeBills completed bill(s), last purchase ${daysSinceLast ?: 0}d ago.",
                    confidence = if (lifetimeBills >= 4) CustomerConfidence.HIGH else CustomerConfidence.MEDIUM,
                    suggestedFollowUp = "Optional polite check-in or share a repeat-item reminder (manual approval required)."
                )
            } else {
                CustomerRetentionSignal(
                    isFlagged = false,
                    previousIntervalDays = previousIntervalDays,
                    currentDaysSincePurchase = daysSinceLast,
                    recentSpend30d = recentSpend30d,
                    priorSpend30d = priorSpend30d,
                    spendChangePercent = spendChangePct,
                    reason = if (lifetimeBills < CustomerIntelRules.MIN_BILLS_FOR_RETENTION_CHECK) {
                        "Insufficient history (need ≥2 completed bills to detect retention shifts)."
                    } else "No significant drop detected.",
                    evidenceSummary = "$lifetimeBills completed bill(s) recorded.",
                    confidence = if (lifetimeBills >= 3) CustomerConfidence.MEDIUM else CustomerConfidence.INSUFFICIENT
                )
            }

            // Transparent Rule-Based Multi-Segment Assignment
            val segments = mutableListOf<CustomerSegmentAssignment>()
            val isNew = relDurationDays <= normPrefs.newCustomerWindowDays && lifetimeBills <= 2
            if (isNew) {
                segments.add(
                    CustomerSegmentAssignment(
                        CustomerSegment.NEW_CUSTOMER,
                        "First recorded activity ${relDurationDays}d ago with $lifetimeBills bill(s).",
                        "≤${normPrefs.newCustomerWindowDays}d history & ≤2 bills"
                    )
                )
            }
            if (bills90d.size >= normPrefs.regularMinBills90d) {
                segments.add(
                    CustomerSegmentAssignment(
                        CustomerSegment.REGULAR_CUSTOMER,
                        "${bills90d.size} completed bill(s) in the last 90 days.",
                        "≥${normPrefs.regularMinBills90d} bills in 90d"
                    )
                )
            }
            if (bills90d.size >= normPrefs.frequentMinBills90d) {
                segments.add(
                    CustomerSegmentAssignment(
                        CustomerSegment.FREQUENT_CUSTOMER,
                        "${bills90d.size} completed bill(s) in 90 days — frequent buyer.",
                        "≥${normPrefs.frequentMinBills90d} bills in 90d"
                    )
                )
            }
            if (spend90d >= normPrefs.highActivityMinSpend90d) {
                segments.add(
                    CustomerSegmentAssignment(
                        CustomerSegment.HIGH_PURCHASE_ACTIVITY,
                        "Completed spend of ${formatInr(spend90d)} in the last 90 days.",
                        "≥${formatInr(normPrefs.highActivityMinSpend90d, false)} spend in 90d"
                    )
                )
            }
            // Returning customer: bought recently (<=30d) after a prior gap >= inactive threshold
            val hadReturnGap = intervals.isNotEmpty() && intervals.last() >= normPrefs.inactiveDaysThreshold &&
                daysSinceLast != null && daysSinceLast <= 30
            if (hadReturnGap) {
                segments.add(
                    CustomerSegmentAssignment(
                        CustomerSegment.RETURNING_CUSTOMER,
                        "Returned ${daysSinceLast}d ago after a ${intervals.last().toInt()}d gap.",
                        "Recent bill after ≥${normPrefs.inactiveDaysThreshold}d gap"
                    )
                )
            }
            // Inactive: strictly guarded by sufficient history (never flags 1-bill or brand-new customers)
            val isInactive = lifetimeBills >= 2 &&
                relDurationDays >= normPrefs.minHistoryDaysForInactive &&
                daysSinceLast != null &&
                daysSinceLast >= normPrefs.inactiveDaysThreshold
            if (isInactive) {
                segments.add(
                    CustomerSegmentAssignment(
                        CustomerSegment.INACTIVE_CUSTOMER,
                        "No completed purchase for ${daysSinceLast}d (${lifetimeBills} prior bills over ${relDurationDays}d).",
                        "≥2 bills, ≥${normPrefs.minHistoryDaysForInactive}d history & ≥${normPrefs.inactiveDaysThreshold}d idle"
                    )
                )
            }
            if (isAtRisk) {
                segments.add(
                    CustomerSegmentAssignment(
                        CustomerSegment.AT_RISK_CUSTOMER,
                        retentionSignal.reason,
                        "Interval ≥${normPrefs.atRiskIntervalMultiplier}x typical or spend drop ≥25%"
                    )
                )
            }
            if (loySummary.currentPoints > 0 || loySummary.lifetimeEarned > 0) {
                segments.add(
                    CustomerSegmentAssignment(
                        CustomerSegment.LOYALTY_MEMBER,
                        "Holds ${loySummary.currentPoints} pts (${loySummary.tier.label} tier).",
                        "Points balance or earned history > 0"
                    )
                )
            }

            profiles.add(
                CustomerIntelligenceProfile(
                    customer = c,
                    periodPurchaseValue = periodValue,
                    periodCompletedBills = cCompletedInWin.size,
                    lifetimeCompletedValue = lifetimeValue,
                    lifetimeCompletedBills = lifetimeBills,
                    billsLast90d = bills90d.size,
                    spendLast90d = spend90d,
                    avgBillValue = avgBillValue,
                    purchaseFrequencyPerMonth = freqPerMonth,
                    typicalIntervalDays = typicalIntervalDays,
                    lastPurchaseDateMs = lastPurchaseMs,
                    daysSinceLastPurchase = daysSinceLast,
                    firstPurchaseDateMs = firstPurchaseMs,
                    isRepeatCustomer = lifetimeBills >= 2,
                    hasInsufficientHistory = lifetimeBills < 2,
                    segments = segments,
                    payments = payments,
                    topProducts = topProdPrefs.take(6),
                    categoryPreferences = catCount.entries.sortedByDescending { it.value }.associate { it.key to it.value },
                    productCombos = combos,
                    repeatRemindersDue = remindersDue,
                    retention = retentionSignal,
                    value = valueEstimate,
                    loyalty = loyaltySnap,
                    frequencyTrendPercent = freqTrendPercent
                )
            )
        }

        val sortedProfiles = profiles.sortedWith(
            compareByDescending<CustomerIntelligenceProfile> { it.periodPurchaseValue }
                .thenByDescending { it.lifetimeCompletedValue }
        )

        val topProducts = globalProductAgg.values.map { g ->
            TopCustomerProductStat(
                productId = g.productId,
                productName = g.productName,
                category = g.category,
                totalQty = g.totalQty,
                uniqueCustomers = g.customerIds.size,
                totalRevenue = g.totalRevenue
            )
        }.sortedByDescending { it.totalQty }.take(15)

        val loyaltyOverview = CustomerLoyaltyOverview(
            loyaltyMembersCount = sortedProfiles.count { it.segments.any { s -> s.segment == CustomerSegment.LOYALTY_MEMBER } },
            totalPointsOutstanding = sortedProfiles.sumOf { it.loyalty.summary.currentPoints },
            totalPointsRupeeValue = roundTwo(sortedProfiles.sumOf { it.loyalty.summary.rupeeValue }),
            totalPointsEarned = sortedProfiles.sumOf { it.loyalty.summary.lifetimeEarned },
            totalPointsRedeemed = sortedProfiles.sumOf { it.loyalty.summary.lifetimeRedeemed },
            rewardEligibleCount = sortedProfiles.count { it.loyalty.rewardEligible },
            duplicateEventsPreventedOrDetected = sortedProfiles.sumOf { it.loyalty.duplicateEventsDetected },
            expiryRuleNote = "No point expiry rule configured."
        )

        val offerSuggestions = buildOfferSuggestions(sortedProfiles, retailOps.loyaltySettings.pointValueInRupees)
        val retentionTrends = buildRetentionTrends(sortedUniqueCustomers, dedupedBills, todayStart)

        val freshness = when {
            isOffline && syncSummary.hasPendingWork ->
                "Offline • cached (${syncSummary.pendingCount + syncSummary.failedCount} pending sync)"
            isOffline -> "Offline • cached local records"
            syncSummary.failedCount > 0 ->
                "${syncSummary.failedCount} sync failed • local records shown"
            syncSummary.pendingCount > 0 ->
                "${syncSummary.pendingCount} pending sync • local records shown"
            else -> "Synced • IST $todayIso"
        }

        return CustomerIntelligenceReport(
            generatedAtMillis = nowMs,
            businessDateIso = todayIso,
            dateRange = dateRange,
            dateRangeLabel = winLabel,
            customStartIso = customStartIso,
            customEndIso = customEndIso,
            isOffline = isOffline,
            pendingSyncCount = syncSummary.pendingCount,
            failedSyncCount = syncSummary.failedCount,
            freshnessLabel = freshness,
            duplicateBillsSkipped = duplicateBillsSkipped,
            cancelledBillsExcluded = cancelledBillsExcluded,
            splitBillsReconciled = totalSplitReconciled,
            oldBalancePaymentsExcludedFromSales = roundTwo(totalOldBalancePaymentsExcluded),
            totalCustomers = sortedProfiles.size,
            activeCustomersInRange = sortedProfiles.count { it.periodCompletedBills > 0 },
            profiles = sortedProfiles,
            newCustomers = sortedProfiles.filter { p -> p.segments.any { it.segment == CustomerSegment.NEW_CUSTOMER } },
            repeatCustomers = sortedProfiles.filter { it.isRepeatCustomer },
            regularCustomers = sortedProfiles.filter { p -> p.segments.any { it.segment == CustomerSegment.REGULAR_CUSTOMER } },
            frequentCustomers = sortedProfiles.filter { p -> p.segments.any { it.segment == CustomerSegment.FREQUENT_CUSTOMER } },
            highActivityCustomers = sortedProfiles.filter { p -> p.segments.any { it.segment == CustomerSegment.HIGH_PURCHASE_ACTIVITY } },
            returningCustomers = sortedProfiles.filter { p -> p.segments.any { it.segment == CustomerSegment.RETURNING_CUSTOMER } },
            atRiskCustomers = sortedProfiles.filter { p -> p.segments.any { it.segment == CustomerSegment.AT_RISK_CUSTOMER } },
            inactiveCustomers = sortedProfiles.filter { p -> p.segments.any { it.segment == CustomerSegment.INACTIVE_CUSTOMER } },
            loyaltyMembers = sortedProfiles.filter { p -> p.segments.any { it.segment == CustomerSegment.LOYALTY_MEMBER } },
            topPurchasedProducts = topProducts,
            loyaltyOverview = loyaltyOverview,
            offerSuggestions = offerSuggestions,
            retentionTrends = retentionTrends,
            preferencesUsed = normPrefs
        )
    }

    private fun buildPaymentBehaviourNote(
        cashPaid: Double,
        upiPaid: Double,
        creditSales: Double,
        oldBalancePayments: Double,
        outstanding: Double,
        completedCount: Int
    ): String {
        if (completedCount == 0 && oldBalancePayments <= 0.01) {
            return if (outstanding > 0.01) "No new bills; pending balance ${formatInr(outstanding)}."
            else "No completed transactions in selected period."
        }
        val parts = mutableListOf<String>()
        val totalNew = cashPaid + upiPaid + creditSales
        if (totalNew > 0.01) {
            when {
                upiPaid >= cashPaid && upiPaid >= creditSales -> parts.add("Mostly UPI (${formatInr(upiPaid)})")
                creditSales > cashPaid && creditSales > upiPaid -> parts.add("High credit use (${formatInr(creditSales)})")
                else -> parts.add("Mostly Cash (${formatInr(cashPaid)})")
            }
        }
        if (oldBalancePayments > 0.01) {
            parts.add("repaid ${formatInr(oldBalancePayments)} toward old dues (not counted as sales)")
        }
        return parts.joinToString(" • ").ifBlank { "Recorded transactions balanced." }
    }

    private fun buildOfferSuggestions(
        profiles: List<CustomerIntelligenceProfile>,
        pointValueRs: Double
    ): List<CustomerOfferSuggestion> {
        val out = mutableListOf<CustomerOfferSuggestion>()
        for (p in profiles) {
            val c = p.customer
            // 1. Repeat purchase reminder
            val dueItem = p.repeatRemindersDue.firstOrNull()
            if (dueItem != null) {
                out.add(
                    CustomerOfferSuggestion(
                        id = "offer_repeat_${c.id}_${dueItem.productId.ifBlank { dueItem.productName }}",
                        customerId = c.id,
                        customerName = c.name,
                        customerPhone = c.phone,
                        category = CustomerOfferCategory.REPEAT_PURCHASE_REMINDER,
                        title = "Restock check: ${dueItem.productName}",
                        reason = dueItem.reminderReason,
                        supportingEvidence = "Bought ${dueItem.purchaseCount}x (total ${formatQty(dueItem.totalQty)}).",
                        suggestedOfferText = "Namaste ${c.name}, ${dueItem.productName} aapke paas khatam hone wala ho sakta hai — zaroorat ho to order bata dein.",
                        estimatedImpactText = if (p.avgBillValue > 0.0) "Typical order ~${formatInr(p.avgBillValue)}" else null,
                        confidence = if (dueItem.purchaseCount >= 3) CustomerConfidence.HIGH else CustomerConfidence.MEDIUM
                    )
                )
            }
            // 2. Loyalty reward reminder
            if (p.loyalty.rewardEligible) {
                val valRs = roundTwo(p.loyalty.summary.currentPoints * pointValueRs)
                out.add(
                    CustomerOfferSuggestion(
                        id = "offer_loyalty_${c.id}",
                        customerId = c.id,
                        customerName = c.name,
                        customerPhone = c.phone,
                        category = CustomerOfferCategory.LOYALTY_REWARD_REMINDER,
                        title = "Loyalty points reminder (${p.loyalty.summary.currentPoints} pts)",
                        reason = "Customer holds ${p.loyalty.summary.currentPoints} redeemable points worth ${formatInr(valRs)}.",
                        supportingEvidence = "${p.loyalty.summary.tier.label} tier • ${p.loyalty.summary.eventCount} loyalty event(s).",
                        suggestedOfferText = "Namaste ${c.name}, aapke paas ${p.loyalty.summary.currentPoints} loyalty points (${formatInr(valRs)}) available hain. Agli shopping par redeem kar sakte hain!",
                        estimatedImpactText = "Max point value ${formatInr(valRs)} (manual confirmation required)",
                        confidence = CustomerConfidence.HIGH
                    )
                )
            }
            // 3. Inactive customer follow-up
            if (p.segments.any { it.segment == CustomerSegment.INACTIVE_CUSTOMER }) {
                out.add(
                    CustomerOfferSuggestion(
                        id = "offer_inactive_${c.id}",
                        customerId = c.id,
                        customerName = c.name,
                        customerPhone = c.phone,
                        category = CustomerOfferCategory.INACTIVE_FOLLOW_UP,
                        title = "Gentle check-in (${p.daysSinceLastPurchase ?: 0}d idle)",
                        reason = "No completed purchase in ${p.daysSinceLastPurchase ?: 0}d after ${p.lifetimeCompletedBills} earlier bill(s).",
                        supportingEvidence = "Lifetime spend ${formatInr(p.lifetimeCompletedValue)}; avg bill ${formatInr(p.avgBillValue)}.",
                        suggestedOfferText = "Namaste ${c.name}, kaafi din se dukaan par mulaqat nahi hui. Sab theek hai? Koi bhi samaan chahiye to batayein!",
                        estimatedImpactText = null,
                        confidence = CustomerConfidence.MEDIUM
                    )
                )
            }
            // 4. Regular appreciation / category offer
            if (p.segments.any { it.segment == CustomerSegment.FREQUENT_CUSTOMER || it.segment == CustomerSegment.HIGH_PURCHASE_ACTIVITY }) {
                val topCat = p.categoryPreferences.keys.firstOrNull()
                out.add(
                    CustomerOfferSuggestion(
                        id = "offer_reg_${c.id}",
                        customerId = c.id,
                        customerName = c.name,
                        customerPhone = c.phone,
                        category = if (topCat != null) CustomerOfferCategory.CATEGORY_OFFER else CustomerOfferCategory.REGULAR_APPRECIATION,
                        title = if (topCat != null) "Thank-you note ($topCat)" else "Thank-you note (Regular)",
                        reason = "${p.billsLast90d} completed bills (${formatInr(p.spendLast90d)}) in last 90 days.",
                        supportingEvidence = if (topCat != null) "Most bought category: $topCat." else "Repeat purchase rate ${p.value.repeatPurchaseRate.toInt()}%.",
                        suggestedOfferText = if (topCat != null) {
                            "Dhanyavaad ${c.name}! Aap hamare regular customer hain. Is hafte $topCat items par fresh stock available hai."
                        } else {
                            "Dhanyavaad ${c.name}! Aap hamare regular customer hain. Agli visit par fresh stock aur best service ready hai."
                        },
                        estimatedImpactText = null,
                        confidence = CustomerConfidence.HIGH
                    )
                )
            }
        }
        return out.take(30)
    }

    private fun buildRetentionTrends(
        customers: List<Customer>,
        dedupedBills: List<Bill>,
        todayStart: Long
    ): List<CustomerRetentionTrendPoint> {
        val points = mutableListOf<CustomerRetentionTrendPoint>()
        // 4 rolling 30-day buckets (oldest -> newest)
        val firstBillByCustomer = dedupedBills
            .filter { it.customerId.isNotBlank() && !isReturnedBill(it.status) && billTs(it) > 0L }
            .groupBy { it.customerId }
            .mapValues { (_, list) -> list.minOf { billTs(it) } }

        for (bucket in 3 downTo 0) {
            val end = todayStart - bucket * 30L * CustomerIntelRules.ONE_DAY_MS + CustomerIntelRules.ONE_DAY_MS
            val start = end - 30L * CustomerIntelRules.ONE_DAY_MS
            val activeIds = dedupedBills
                .filter { it.customerId.isNotBlank() && !isReturnedBill(it.status) && billTs(it) in start until end }
                .map { it.customerId }
                .toSet()
            var newCnt = 0
            var retCnt = 0
            for (cid in activeIds) {
                val first = firstBillByCustomer[cid] ?: customers.firstOrNull { it.id == cid }?.let(::customerCreatedTs) ?: 0L
                if (first in start until end) newCnt++ else retCnt++
            }
            val label = if (bucket == 0) "Last 30d" else "${bucket * 30 + 1}–${(bucket + 1) * 30}d ago"
            points.add(
                CustomerRetentionTrendPoint(
                    label = label,
                    activeCustomers = activeIds.size,
                    returningCustomers = retCnt,
                    newCustomers = newCnt,
                    rangeStartIso = istDateIso(start),
                    rangeEndIso = istDateIso(end - 1L)
                )
            )
        }
        return points
    }

    private class CustomerProdAgg(
        val productId: String,
        val productName: String,
        val category: String,
        var totalQty: Double = 0.0,
        val dates: MutableList<Long> = mutableListOf()
    )

    private class MutableProductAgg(
        val productId: String,
        val productName: String,
        val category: String,
        var totalQty: Double = 0.0,
        var totalRevenue: Double = 0.0,
        val customerIds: MutableSet<String> = mutableSetOf()
    )
}
