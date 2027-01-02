package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.SplitPaymentRecord
import com.example.data.StockMovementType
import com.example.data.decodeBillLine
import com.example.data.decodePoLine
import java.util.Locale

/**
 * Component 4 of the Sinchan Business Brain: BusinessAnalysisEngine.
 * Deep analysis across Sales, Profit, Inventory, Customers, Suppliers, and Expenses.
 * Reuses Phase 6 SmartDashboardSnapshot for headline totals and Asia/Kolkata windowing
 * so financial figures never diverge from the dashboard.
 */
object BusinessAnalysisEngine {

    private fun billTs(b: Bill): Long = b.createdAt?.toDate()?.time ?: b.updatedAt?.toDate()?.time ?: 0L
    private fun expTs(e: Expense): Long = e.createdAt?.toDate()?.time ?: 0L
    private fun ledgerTs(l: LedgerEntry): Long = l.createdAt?.toDate()?.time ?: 0L
    private fun isReturned(status: String): Boolean {
        val s = status.uppercase(Locale.US)
        return s == "RETURNED" || s == "EXCHANGED"
    }

    fun analyze(ctx: BiBusinessContext): BiDeepAnalysisReport {
        val nowMs = ctx.nowMs
        val todayStart = istStartOfDayMillis(nowMs)
        val tomorrowStart = todayStart + SmartDashboardRules.ONE_DAY_MS
        val weekStart = todayStart - 6L * SmartDashboardRules.ONE_DAY_MS
        val prevWeekStart = weekStart - 7L * SmartDashboardRules.ONE_DAY_MS
        val monthStart = todayStart - 29L * SmartDashboardRules.ONE_DAY_MS
        val prevMonthStart = monthStart - 30L * SmartDashboardRules.ONE_DAY_MS
        val todayIso = istDateIso(nowMs)
        val expiry15Iso = istDateIso(todayStart + SinchanBiRules.EXPIRY_WARNING_DAYS.toLong() * SmartDashboardRules.ONE_DAY_MS)

        val splitByBill = ctx.splitPayments.filter { it.billId.isNotBlank() }.associateBy { it.billId }

        val salesToday = buildSalesIntel(ctx, splitByBill, todayStart, tomorrowStart, todayStart - SmartDashboardRules.ONE_DAY_MS, todayStart)
        val sales7d = buildSalesIntel(ctx, splitByBill, weekStart, tomorrowStart, prevWeekStart, weekStart)
        val sales30d = buildSalesIntel(ctx, splitByBill, monthStart, tomorrowStart, prevMonthStart, monthStart)

        val profitToday = buildProfitIntel(ctx, todayStart, tomorrowStart, salesToday)
        val profit30d = buildProfitIntel(ctx, monthStart, tomorrowStart, sales30d)

        val inv = ctx.dashboardSnapshot.inventory
        val moves30 = ctx.movements.filter { it.timestampMillis in monthStart until tomorrowStart }
        val movIn = roundTwo(moves30.filter {
            it.type == StockMovementType.PURCHASE || it.type == StockMovementType.RETURN
        }.sumOf { it.qtyDelta.coerceAtLeast(0.0) })
        val movOut = roundTwo(moves30.filter {
            it.type == StockMovementType.SALE || it.type == StockMovementType.DAMAGED || it.type == StockMovementType.EXPIRED
        }.sumOf { kotlin.math.abs(it.qtyDelta) })

        val dead30 = ctx.products.filter { p ->
            p.stockQty > 0.001 && ctx.bills.none { b ->
                !isReturned(b.status) && billTs(b) in monthStart until tomorrowStart &&
                    b.itemsSummary.any { raw -> (decodeBillLine(raw)?.productId == p.id) }
            }
        }.sortedByDescending { it.stockQty * it.purchasePrice }

        val exp15 = ctx.products.filter {
            it.stockQty > 0.001 && it.expiryDate.length >= 10 && it.expiryDate.take(10) in todayIso..expiry15Iso
        }.sortedBy { it.expiryDate }

        val expiredProds = ctx.products.filter {
            it.stockQty > 0.001 && it.expiryDate.length >= 10 && it.expiryDate.take(10) < todayIso
        }.sortedBy { it.expiryDate }

        val expiredBatches = ctx.batches.filter {
            it.qtyRemaining > 0.001 && it.expiryDate.length >= 10 && it.expiryDate.take(10) < todayIso
        }.sortedBy { it.expiryDate }

        val inventoryIntel = BiInventoryIntelligence(
            totalSkus = ctx.products.size,
            lowStockCount = inv.lowStockCount,
            outOfStockCount = inv.outOfStockCount,
            deadStock30d = dead30,
            expiring15d = exp15,
            expiredProducts = expiredProds,
            expiredBatches = expiredBatches,
            movementInQty30d = movIn,
            movementOutQty30d = movOut,
            stockCostValue = inv.stockCostValue,
            missingCostProductCount = inv.missingCostProductCount
        )

        val customerIntel = buildCustomerIntel(ctx, monthStart, tomorrowStart, prevMonthStart)
        val supplierIntel = buildSupplierIntel(ctx)
        val expenseIntel = buildExpenseIntel(ctx, todayStart, tomorrowStart, weekStart, monthStart, prevMonthStart, profit30d)

        val invIntelReport = InventoryDemandEngine.analyze(
            products = ctx.products,
            bills = ctx.bills,
            suppliers = ctx.suppliers,
            purchaseOrders = ctx.purchaseOrders,
            retailOps = com.example.data.RetailOpsSnapshot(
                stockBatches = ctx.batches,
                stockMovements = ctx.movements,
                refundRecords = ctx.refunds,
                supplierPayments = ctx.supplierPayments,
                splitPayments = ctx.splitPayments,
                staffShifts = ctx.staffShifts
            ),
            syncSummary = ctx.syncSummary,
            prefs = ctx.inventoryIntelPrefs,
            isOffline = ctx.isOffline,
            nowMs = nowMs
        )

        val custIntelReport = CustomerIntelligenceEngine.analyze(
            customers = ctx.customers,
            bills = ctx.bills,
            products = ctx.products,
            ledger = ctx.ledger,
            retailOps = com.example.data.RetailOpsSnapshot(
                stockBatches = ctx.batches,
                stockMovements = ctx.movements,
                refundRecords = ctx.refunds,
                supplierPayments = ctx.supplierPayments,
                splitPayments = ctx.splitPayments,
                staffShifts = ctx.staffShifts,
                customerTransactions = ctx.customerTransactions,
                loyaltyEvents = ctx.loyaltyEvents,
                loyaltySettings = ctx.loyaltySettings
            ),
            syncSummary = ctx.syncSummary,
            prefs = ctx.customerIntelPrefs,
            dateRange = ctx.customerIntelDateRange,
            customStartIso = ctx.customerIntelCustomStartIso,
            customEndIso = ctx.customerIntelCustomEndIso,
            isOffline = ctx.isOffline,
            nowMs = nowMs
        )

        val partialReport = BiDeepAnalysisReport(
            generatedAtMillis = nowMs,
            businessDateIso = todayIso,
            salesToday = salesToday,
            sales7d = sales7d,
            sales30d = sales30d,
            profitToday = profitToday,
            profit30d = profit30d,
            inventory = inventoryIntel,
            customers = customerIntel,
            suppliers = supplierIntel,
            expenses = expenseIntel,
            inventoryIntelligence = invIntelReport,
            customerIntelligence = custIntelReport
        )

        val recs = BusinessRecommendationEngine.buildRecommendations(ctx, partialReport)
        val insights = BusinessRecommendationEngine.detectProactiveInsights(ctx, partialReport)

        return partialReport.copy(
            recommendations = recs,
            generatedInsights = insights
        )
    }

    private fun buildSalesIntel(
        ctx: BiBusinessContext,
        splitByBill: Map<String, SplitPaymentRecord>,
        startMs: Long,
        endMs: Long,
        prevStartMs: Long,
        prevEndMs: Long
    ): BiSalesIntelligence {
        val activeBills = ctx.bills.filter { !isReturned(it.status) && billTs(it) in startMs until endMs }
        val prevBills = ctx.bills.filter { !isReturned(it.status) && billTs(it) in prevStartMs until prevEndMs }

        val fullReturnedIds = ctx.bills
            .asSequence()
            .filter { isReturned(it.status) && billTs(it) in startMs until endMs }
            .map { it.id }
            .toSet()

        val partialRefunds = ctx.refunds
            .filter { it.timestampMillis in startMs until endMs && it.billId !in fullReturnedIds }
            .sumOf { it.refundAmount.coerceAtLeast(0.0) }
        val totalReturns = ctx.refunds
            .filter { it.timestampMillis in startMs until endMs }
            .sumOf { it.refundAmount.coerceAtLeast(0.0) }

        val grossSales = activeBills.sumOf { it.totalAmount.coerceAtLeast(0.0) }
        val netSales = roundTwo((grossSales - partialRefunds).coerceAtLeast(0.0))

        var billCashUpi = 0.0
        var creditSales = 0.0
        activeBills.forEach { b ->
            val split = splitByBill[b.id]
            if (split != null && (split.cashAmount > 0.001 || split.upiAmount > 0.001 || split.creditAmount > 0.001)) {
                billCashUpi += split.cashAmount.coerceAtLeast(0.0) + split.upiAmount.coerceAtLeast(0.0)
                creditSales += split.creditAmount.coerceAtLeast(0.0)
            } else {
                when (b.paymentMode.uppercase(Locale.US)) {
                    "CASH", "UPI" -> {
                        billCashUpi += b.paidAmount.coerceAtLeast(0.0)
                        if (b.dueAmount > 0.001) creditSales += b.dueAmount
                    }
                    "CREDIT" -> {
                        billCashUpi += b.paidAmount.coerceAtLeast(0.0)
                        creditSales += b.dueAmount.coerceAtLeast(0.0)
                    }
                    else -> {
                        billCashUpi += b.paidAmount.coerceAtLeast(0.0)
                        creditSales += b.dueAmount.coerceAtLeast(0.0)
                    }
                }
            }
        }
        val ledgerRecoveries = ctx.ledger
            .filter { ledgerTs(it) in startMs until endMs && it.entryType.equals("PAYMENT", true) && !it.note.startsWith("Reversal for", true) }
            .sumOf { it.amount.coerceAtLeast(0.0) }

        val avgBill = if (activeBills.isNotEmpty()) roundTwo(netSales / activeBills.size) else 0.0

        data class ProdAcc(
            val name: String,
            var qty: Double = 0.0,
            var rev: Double = 0.0,
            var profitSum: Double = 0.0,
            var allCostKnown: Boolean = true
        )

        val curProd = mutableMapOf<String, ProdAcc>()
        activeBills.forEach { b ->
            b.itemsSummary.forEach { raw ->
                val line = decodeBillLine(raw) ?: return@forEach
                val key = line.productId.ifBlank { line.name }
                val acc = curProd.getOrPut(key) { ProdAcc(line.name) }
                acc.qty += line.qty.coerceAtLeast(0.0)
                acc.rev += (line.qty * line.price).coerceAtLeast(0.0)
                if (line.cost > 0.001) {
                    acc.profitSum += (line.price - line.cost) * line.qty
                } else if (line.price > 0.001 && line.qty > 0.001) {
                    acc.allCostKnown = false
                }
            }
        }

        val prevProd = mutableMapOf<String, Pair<String, Pair<Double, Double>>>() // id -> (name, (qty, rev))
        prevBills.forEach { b ->
            b.itemsSummary.forEach { raw ->
                val line = decodeBillLine(raw) ?: return@forEach
                val key = line.productId.ifBlank { line.name }
                val old = prevProd[key]
                val addRev = (line.qty * line.price).coerceAtLeast(0.0)
                prevProd[key] = if (old == null) {
                    Triple(line.name, line.qty, addRev).let { it.first to (it.second to it.third) }
                } else {
                    old.first to ((old.second.first + line.qty) to (old.second.second + addRev))
                }
            }
        }

        val totalProdRev = curProd.values.sumOf { it.rev }.coerceAtLeast(0.01)
        val bestSellers = curProd.entries.map { (id, acc) ->
            val rev = roundTwo(acc.rev)
            val share = roundTwo((acc.rev / totalProdRev) * 100.0)
            val prof = if (acc.allCostKnown) roundTwo(acc.profitSum) else null
            val margin = if (acc.allCostKnown && rev > 0.01) roundTwo((acc.profitSum / acc.rev) * 100.0) else null
            BiProductSaleStat(id, acc.name, roundTwo(acc.qty), rev, share, prof, margin, acc.allCostKnown)
        }.sortedByDescending { it.revenue }

        val allKeys = (curProd.keys + prevProd.keys).distinct()
        val changes = allKeys.mapNotNull { key ->
            val cur = curProd[key]
            val prev = prevProd[key]
            val curRev = roundTwo(cur?.rev ?: 0.0)
            val prevRev = roundTwo(prev?.second?.second ?: 0.0)
            val curQty = roundTwo(cur?.qty ?: 0.0)
            val prevQty = roundTwo(prev?.second?.first ?: 0.0)
            if (prevRev <= 0.01 && curRev <= 0.01) return@mapNotNull null
            val delta = if (prevRev > 0.01) roundTwo(((curRev - prevRev) / prevRev) * 100.0) else null
            BiProductChangeStat(
                productId = key,
                productName = cur?.name ?: prev?.first ?: key,
                currentRevenue = curRev,
                previousRevenue = prevRev,
                currentQty = curQty,
                previousQty = prevQty,
                deltaPercent = delta
            )
        }

        val declining = changes
            .filter { it.previousRevenue > 0.01 && (it.deltaPercent ?: 0.0) <= -SinchanBiRules.SALES_DECLINE_ALERT_PERCENT }
            .sortedBy { it.deltaPercent ?: 0.0 }

        val spikes = changes
            .filter { it.previousRevenue > 0.01 && (it.deltaPercent ?: 0.0) >= 40.0 }
            .sortedByDescending { it.deltaPercent ?: 0.0 }

        return BiSalesIntelligence(
            totalSales = netSales,
            totalCollections = roundTwo(billCashUpi + ledgerRecoveries),
            creditSales = roundTwo(creditSales),
            billCount = activeBills.size,
            averageBillValue = avgBill,
            returnsAndRefunds = roundTwo(totalReturns),
            bestSellers = bestSellers.take(10),
            decliningProducts = declining.take(8),
            demandSpikes = spikes.take(8),
            topProductConcentrationPercent = bestSellers.firstOrNull()?.revenueSharePercent ?: 0.0
        )
    }

    private fun buildProfitIntel(
        ctx: BiBusinessContext,
        startMs: Long,
        endMs: Long,
        salesIntel: BiSalesIntelligence
    ): BiProfitIntelligence {
        val activeBills = ctx.bills.filter { !isReturned(it.status) && billTs(it) in startMs until endMs }
        val fullReturnedIds = ctx.bills
            .asSequence()
            .filter { isReturned(it.status) && billTs(it) in startMs until endMs }
            .map { it.id }
            .toSet()
        val partialRefunds = ctx.refunds
            .filter { it.timestampMillis in startMs until endMs && it.billId !in fullReturnedIds }
            .sumOf { it.refundAmount.coerceAtLeast(0.0) }

        var coveredBills = 0
        var missingBills = 0
        var profitSum = 0.0
        var totalDiscount = 0.0

        activeBills.forEach { b ->
            totalDiscount += b.discount.coerceAtLeast(0.0)
            val lines = b.itemsSummary.mapNotNull(::decodeBillLine)
            val costReliable = when {
                b.totalAmount <= 0.001 -> true
                lines.isNotEmpty() -> {
                    val priced = lines.filter { it.qty > 0.0 && it.price > 0.0 }
                    priced.isNotEmpty() && priced.all { it.cost > 0.001 }
                }
                else -> b.totalCost > 0.001
            }
            if (costReliable) {
                coveredBills++
                val billProfit = if (lines.isNotEmpty() && b.totalCost <= 0.001) {
                    val netExTax = if (b.taxAmount > 0.0) (b.totalAmount - b.taxAmount).coerceAtLeast(0.0) else b.totalAmount
                    netExTax - lines.sumOf { it.cost * it.qty }
                } else {
                    b.grossProfit
                }
                profitSum += billProfit
            } else {
                missingBills++
            }
        }

        val reliableOverall = activeBills.isNotEmpty() && missingBills == 0
        val grossProfit = if (reliableOverall) roundTwo(profitSum - partialRefunds) else null
        val windowExpenses = ctx.expenses.filter { expTs(it) in startMs until endMs }.sumOf { it.amount.coerceAtLeast(0.0) }
        val netProfit = grossProfit?.let { roundTwo(it - windowExpenses) }

        val lowMargin = salesIntel.bestSellers.filter {
            it.hasReliableCost && it.marginPercent != null && it.marginPercent < SinchanBiRules.LOW_MARGIN_PERCENT && it.revenue > 0.01
        }.sortedBy { it.marginPercent ?: 0.0 }

        val belowCost = ctx.products.filter {
            it.purchasePrice > 0.001 && it.sellingPrice > 0.001 && it.sellingPrice + 0.001 < it.purchasePrice
        }

        val priceIncreases = detectPurchasePriceIncreases(ctx.purchaseOrders, ctx.products)

        return BiProfitIntelligence(
            grossProfit = grossProfit,
            netProfitAfterExpenses = netProfit,
            hasReliableOverallCost = reliableOverall,
            missingCostBillCount = missingBills,
            totalActiveBillCount = activeBills.size,
            totalDiscountImpact = roundTwo(totalDiscount),
            lowMarginProducts = lowMargin,
            belowCostProducts = belowCost,
            priceIncreaseAlerts = priceIncreases
        )
    }

    private fun detectPurchasePriceIncreases(
        purchaseOrders: List<PurchaseOrder>,
        products: List<Product>
    ): List<String> {
        val byProd = mutableMapOf<String, MutableList<Pair<Long, Double>>>()
        val prodName = mutableMapOf<String, String>()
        purchaseOrders.filter { it.status != "RETURNED" }.forEach { po ->
            val ts = po.createdAt?.toDate()?.time ?: 0L
            po.itemsSummary.forEach { raw ->
                val line = decodePoLine(raw) ?: return@forEach
                if (line.unitCost <= 0.001) return@forEach
                val key = line.productId.ifBlank { line.name.lowercase(Locale.US) }
                prodName[key] = line.name
                byProd.getOrPut(key) { mutableListOf() }.add(ts to line.unitCost)
            }
        }
        val alerts = mutableListOf<String>()
        byProd.forEach { (key, list) ->
            if (list.size < 2) return@forEach
            val sorted = list.sortedBy { it.first }
            val oldest = sorted.first().second
            val latest = sorted.last().second
            if (oldest > 0.01 && latest > oldest * 1.05) {
                val pct = roundTwo(((latest - oldest) / oldest) * 100.0)
                alerts.add("${prodName[key] ?: key}: ${formatInr(oldest)} → ${formatInr(latest)} (+${pct.toInt()}%)")
            }
        }
        // Check explicit product priceHistory entries formatted with numeric changes if POs are sparse
        if (alerts.isEmpty()) {
            products.forEach { p ->
                val parsedPrices = p.priceHistory.mapNotNull { entry ->
                    Regex("""(\d+(?:\.\d+)?)""").findAll(entry).lastOrNull()?.groupValues?.get(1)?.toDoubleOrNull()
                }
                if (parsedPrices.size >= 2 && parsedPrices.first() > 0.01 && parsedPrices.last() > parsedPrices.first() * 1.05) {
                    val pct = roundTwo(((parsedPrices.last() - parsedPrices.first()) / parsedPrices.first()) * 100.0)
                    alerts.add("${p.name}: ${formatInr(parsedPrices.first())} → ${formatInr(parsedPrices.last())} (+${pct.toInt()}%)")
                }
            }
        }
        return alerts.take(6)
    }

    private fun buildCustomerIntel(
        ctx: BiBusinessContext,
        monthStart: Long,
        tomorrowStart: Long,
        prevMonthStart: Long
    ): BiCustomerIntelligence {
        val activeBills = ctx.bills.filter { !isReturned(it.status) && it.customerId.isNotBlank() }
        val byCust = activeBills.groupBy { it.customerId }
        val activeSet = mutableSetOf<String>()
        val rows = ctx.customers.map { c ->
            val cb = byCust[c.id].orEmpty()
            val curSpend = roundTwo(cb.filter { billTs(it) in monthStart until tomorrowStart }.sumOf { it.totalAmount })
            val prevSpend = roundTwo(cb.filter { billTs(it) in prevMonthStart until monthStart }.sumOf { it.totalAmount })
            if (curSpend > 0.01) activeSet.add(c.id)
            BiCustomerInsightRow(
                customer = c,
                billCount = cb.size,
                recentSpend30d = curSpend,
                priorSpend30d = prevSpend,
                isRepeatBuyer = cb.size >= 2,
                isDecliningActivity = prevSpend > 0.01 && curSpend < prevSpend * 0.70
            )
        }
        val repayments = ctx.ledger.filter {
            ledgerTs(it) in monthStart until tomorrowStart &&
                it.entryType.equals("PAYMENT", true) &&
                !it.note.startsWith("Reversal for", true)
        }
        repayments.forEach { if (it.customerId.isNotBlank()) activeSet.add(it.customerId) }

        val dueCustomers = ctx.customers.filter { it.udhaarBalance > 0.01 }.sortedByDescending { it.udhaarBalance }
        return BiCustomerIntelligence(
            totalCustomers = ctx.customers.size,
            activeCustomers30d = activeSet.size,
            repeatCustomersCount = rows.count { it.isRepeatBuyer },
            totalPendingDues = roundTwo(dueCustomers.sumOf { it.udhaarBalance }),
            customersWithDues = dueCustomers,
            decliningCustomers = rows.filter { it.isDecliningActivity }.sortedByDescending { it.priorSpend30d - it.recentSpend30d }.take(6),
            recentRepaymentsCount = repayments.size,
            recentRepaymentsTotal = roundTwo(repayments.sumOf { it.amount.coerceAtLeast(0.0) }),
            loyaltyMembersCount = ctx.customers.count { it.loyaltyPoints > 0 },
            totalLoyaltyPoints = ctx.customers.sumOf { it.loyaltyPoints.coerceAtLeast(0) }
        )
    }

    private fun buildSupplierIntel(ctx: BiBusinessContext): BiSupplierIntelligence {
        val validPos = ctx.purchaseOrders.filter { it.status != "RETURNED" }
        val totalPoSpend = validPos.sumOf { it.totalAmount.coerceAtLeast(0.0) }.coerceAtLeast(0.01)
        val rows = ctx.suppliers.map { sup ->
            val sp = validPos.filter { it.supplierId == sup.id || (it.supplierId.isBlank() && it.supplierName.equals(sup.name, true)) }
            val amt = roundTwo(sp.sumOf { it.totalAmount.coerceAtLeast(0.0) })
            val conc = if (validPos.isNotEmpty()) roundTwo((amt / totalPoSpend) * 100.0) else 0.0
            BiSupplierInsightRow(sup, sp.size, amt, conc)
        }.sortedByDescending { it.totalPurchased }

        val pending = ctx.suppliers.filter { it.outstandingBalance > 0.01 }.sortedByDescending { it.outstandingBalance }

        val priceOffers = mutableMapOf<String, MutableList<Pair<String, Double>>>()
        val prodNames = mutableMapOf<String, String>()
        validPos.forEach { po ->
            po.itemsSummary.forEach { raw ->
                val line = decodePoLine(raw) ?: return@forEach
                if (line.unitCost <= 0.001) return@forEach
                val key = line.productId.ifBlank { line.name.lowercase(Locale.US) }
                prodNames[key] = line.name
                priceOffers.getOrPut(key) { mutableListOf() }.add(po.supplierName.ifBlank { "Supplier" } to line.unitCost)
            }
        }
        val comparisons = priceOffers.mapNotNull { (key, offers) ->
            val distinct = offers.distinctBy { it.first.lowercase(Locale.US) to it.second }
            if (distinct.size < 2) return@mapNotNull null
            val sorted = distinct.sortedBy { it.second }
            val low = sorted.first()
            val high = sorted.last()
            if (high.second <= low.second + 0.01) return@mapNotNull null
            BiSupplierPriceComparison(
                productName = prodNames[key] ?: key,
                lowestSupplier = low.first,
                lowestPrice = roundTwo(low.second),
                highestSupplier = high.first,
                highestPrice = roundTwo(high.second),
                spreadPercent = roundTwo(((high.second - low.second) / low.second) * 100.0)
            )
        }.sortedByDescending { it.spreadPercent }.take(6)

        return BiSupplierIntelligence(
            totalSuppliers = ctx.suppliers.size,
            totalOutstanding = roundTwo(pending.sumOf { it.outstandingBalance }),
            pendingSuppliers = pending,
            supplierRows = rows,
            priceComparisons = comparisons,
            priceIncreaseCount = detectPurchasePriceIncreases(ctx.purchaseOrders, ctx.products).size
        )
    }

    private fun buildExpenseIntel(
        ctx: BiBusinessContext,
        todayStart: Long,
        tomorrowStart: Long,
        weekStart: Long,
        monthStart: Long,
        prevMonthStart: Long,
        profit30d: BiProfitIntelligence
    ): BiExpenseIntelligence {
        val todayExp = roundTwo(ctx.expenses.filter { expTs(it) in todayStart until tomorrowStart }.sumOf { it.amount.coerceAtLeast(0.0) })
        val weekExp = roundTwo(ctx.expenses.filter { expTs(it) in weekStart until tomorrowStart }.sumOf { it.amount.coerceAtLeast(0.0) })
        val monthList = ctx.expenses.filter { expTs(it) in monthStart until tomorrowStart }
        val monthExp = roundTwo(monthList.sumOf { it.amount.coerceAtLeast(0.0) })
        val prevMonthExp = roundTwo(ctx.expenses.filter { expTs(it) in prevMonthStart until monthStart }.sumOf { it.amount.coerceAtLeast(0.0) })

        val prev7 = (1..7).map { offset ->
            val dStart = todayStart - offset.toLong() * SmartDashboardRules.ONE_DAY_MS
            val dEnd = dStart + SmartDashboardRules.ONE_DAY_MS
            ctx.expenses.filter { expTs(it) in dStart until dEnd }.sumOf { it.amount.coerceAtLeast(0.0) }
        }
        val activeDays = prev7.count { it > 0.001 }
        val avgDaily = if (activeDays > 0) roundTwo(prev7.filter { it > 0.001 }.average()) else 0.0
        val spike = activeDays >= 2 && avgDaily > 0.01 &&
            todayExp >= avgDaily * SinchanBiRules.EXPENSE_SPIKE_MULTIPLIER &&
            todayExp >= SinchanBiRules.EXPENSE_SPIKE_MIN_AMOUNT

        val catTotals = monthList
            .groupBy { it.category.trim().uppercase(Locale.US).ifBlank { "OTHER" } }
            .mapValues { (_, list) -> roundTwo(list.sumOf { it.amount.coerceAtLeast(0.0) }) }

        val ratio = if (profit30d.hasReliableOverallCost && profit30d.grossProfit != null && profit30d.grossProfit > 0.01) {
            roundTwo((monthExp / profit30d.grossProfit) * 100.0)
        } else null

        return BiExpenseIntelligence(
            todayExpenses = todayExp,
            weekExpenses = weekExp,
            monthExpenses = monthExp,
            prevMonthExpenses = prevMonthExp,
            avgDailyBaseline = avgDaily,
            baselineActiveDays = activeDays,
            isSpikeDetected = spike,
            categoryTotals30d = catTotals,
            expenseToProfitRatioPercent = ratio
        )
    }
}
