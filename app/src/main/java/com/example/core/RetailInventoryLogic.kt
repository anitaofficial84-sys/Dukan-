package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.RefundRecord
import com.example.data.ReorderSuggestion
import com.example.data.SplitPaymentRecord
import com.example.data.StockBatch
import com.example.data.Supplier
import com.example.data.SupplierPayment
import com.example.data.decodeBillLine
import com.example.data.decodePoLine
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

private val EXCLUDED_BILL_STATUSES = setOf("RETURNED", "EXCHANGED", "CANCELLED", "VOID")

fun isExcludedBillStatus(status: String): Boolean =
    status.trim().uppercase() in EXCLUDED_BILL_STATUSES

data class FefoAllocationResult(
    val updatedBatches: List<StockBatch>,
    val allocatedCost: Double,
    val batchSummary: String,
    val nextBatchNo: String,
    val nextExpiryDate: String
)

object FefoEngine {
    /**
     * Sorts active batches for a product by:
     * 1) Non-blank expiryDate ascending (earliest expiry goes first - FEFO)
     * 2) Blank expiryDate after dated batches, ordered by receivedAtMillis ascending (FIFO)
     */
    fun sortBatchesForSale(batches: List<StockBatch>): List<StockBatch> {
        return batches.sortedWith(
            compareBy<StockBatch>(
                { it.expiryDate.isBlank() },
                { it.expiryDate.ifBlank { "9999-12-31" } },
                { it.receivedAtMillis }
            )
        )
    }

    fun allocateForSale(
        allBatches: List<StockBatch>,
        product: Product,
        qtyToSell: Double
    ): FefoAllocationResult {
        if (qtyToSell <= 0.0) {
            return FefoAllocationResult(
                updatedBatches = allBatches,
                allocatedCost = 0.0,
                batchSummary = "",
                nextBatchNo = product.batchNo,
                nextExpiryDate = product.expiryDate
            )
        }
        val otherBatches = allBatches.filterNot { it.productId == product.id }
        val existingForProd = allBatches.filter { it.productId == product.id && it.qtyRemaining > 0.0001 }
        val seededForProd = if (existingForProd.isEmpty() && product.stockQty > 0.0) {
            listOf(
                StockBatch(
                    productId = product.id,
                    batchNo = product.batchNo.ifBlank { "MAIN" },
                    expiryDate = product.expiryDate,
                    qtyRemaining = product.stockQty,
                    purchasePrice = product.purchasePrice,
                    supplierName = product.supplierName
                )
            )
        } else {
            existingForProd
        }

        val sorted = sortBatchesForSale(seededForProd).toMutableList()
        var remainingToSell = roundTwo(qtyToSell)
        var totalCost = 0.0
        val usedLabels = mutableListOf<String>()

        for (i in sorted.indices) {
            if (remainingToSell <= 0.0001) break
            val b = sorted[i]
            val take = minOf(b.qtyRemaining, remainingToSell)
            if (take > 0.0001) {
                val unitCost = if (b.purchasePrice > 0.0) b.purchasePrice else product.purchasePrice
                totalCost += take * unitCost
                val batchLabel = b.batchNo.ifBlank { "MAIN" }
                usedLabels += "${formatQty(take)}@$batchLabel"
                sorted[i] = b.copy(qtyRemaining = roundTwo((b.qtyRemaining - take).coerceAtLeast(0.0)))
                remainingToSell = roundTwo((remainingToSell - take).coerceAtLeast(0.0))
            }
        }
        if (remainingToSell > 0.0001) {
            // Fallback cost if sold qty exceeded recorded batches
            totalCost += remainingToSell * product.purchasePrice
        }

        val activeRemaining = sortBatchesForSale(sorted.filter { it.qtyRemaining > 0.0001 })
        val nextFront = activeRemaining.firstOrNull()
        return FefoAllocationResult(
            updatedBatches = otherBatches + activeRemaining,
            allocatedCost = roundTwo(totalCost),
            batchSummary = usedLabels.joinToString(", "),
            nextBatchNo = nextFront?.batchNo ?: product.batchNo,
            nextExpiryDate = nextFront?.expiryDate ?: product.expiryDate
        )
    }

    fun restoreForReturn(
        allBatches: List<StockBatch>,
        product: Product,
        qtyToRestore: Double,
        referenceNo: String
    ): List<StockBatch> {
        if (qtyToRestore <= 0.0) return allBatches
        val other = allBatches.filterNot { it.productId == product.id }
        val prodBatches = allBatches.filter { it.productId == product.id }.toMutableList()
        val matchIdx = prodBatches.indexOfFirst {
            it.batchNo == product.batchNo && it.expiryDate == product.expiryDate
        }
        if (matchIdx >= 0) {
            val old = prodBatches[matchIdx]
            prodBatches[matchIdx] = old.copy(qtyRemaining = roundTwo(old.qtyRemaining + qtyToRestore))
        } else {
            prodBatches.add(
                StockBatch(
                    productId = product.id,
                    batchNo = product.batchNo.ifBlank { "RET-$referenceNo" },
                    expiryDate = product.expiryDate,
                    qtyRemaining = roundTwo(qtyToRestore),
                    purchasePrice = product.purchasePrice,
                    supplierName = product.supplierName
                )
            )
        }
        return other + sortBatchesForSale(prodBatches.filter { it.qtyRemaining > 0.0001 })
    }
}

data class DuplicateSafeImportResult(
    val uniqueProductsToInsert: List<Product>,
    val skippedDuplicates: List<Product>
)

fun filterDuplicateSafeProducts(
    incoming: List<Product>,
    existing: List<Product>
): DuplicateSafeImportResult {
    val seenCodes = existing
        .mapNotNull { ProductScanMatcher.normalizeBarcode(it.sku).takeIf(String::isNotEmpty) }
        .toMutableSet()
    val seenNames = existing
        .map { "${it.name.trim().lowercase()}|${it.variant.trim().lowercase()}" }
        .toMutableSet()

    val toInsert = mutableListOf<Product>()
    val skipped = mutableListOf<Product>()

    incoming.filter { it.name.isNotBlank() }.forEach { prod ->
        val normSku = ProductScanMatcher.normalizeBarcode(prod.sku)
        val nameKey = "${prod.name.trim().lowercase()}|${prod.variant.trim().lowercase()}"
        val isDuplicateCode = normSku.isNotEmpty() && normSku in seenCodes
        val isDuplicateUnnamedBarcode = normSku.isEmpty() && nameKey in seenNames
        if (isDuplicateCode || isDuplicateUnnamedBarcode) {
            skipped += prod
        } else {
            if (normSku.isNotEmpty()) seenCodes += normSku
            seenNames += nameKey
            toInsert += prod
        }
    }
    return DuplicateSafeImportResult(toInsert, skipped)
}

fun escapeCsvCell(value: String): String {
    val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
    val escaped = value.replace("\"", "\"\"")
    return if (needsQuotes) "\"$escaped\"" else escaped
}

fun exportProductsToCsv(products: List<Product>): String {
    val header = "Name,Barcode,Category,Brand,Variant,Unit,PurchasePrice,SellingPrice,MRP,GSTPercent,StockQty,MinStock,DamagedQty,BatchNo,ExpiryDate,SupplierName"
    val lines = products.map { p ->
        listOf(
            p.name, p.sku, p.category, p.brand, p.variant, p.unit,
            formatQty(p.purchasePrice), formatQty(p.sellingPrice), formatQty(p.mrp),
            formatQty(p.gstPercent), formatQty(p.stockQty), formatQty(p.minStock),
            formatQty(p.damagedQty), p.batchNo, p.expiryDate, p.supplierName
        ).joinToString(",") { escapeCsvCell(it) }
    }
    return (listOf(header) + lines).joinToString("\n")
}

data class ProductMarginRow(
    val productId: String,
    val name: String,
    val soldQty: Double,
    val revenue: Double,
    val profit: Double,
    val marginPercent: Double
)

data class SupplierPriceOffer(
    val productKey: String,
    val productName: String,
    val offers: List<Triple<String, Double, Long>> // supplierName, unitCost, dateMillis
)

data class CustomerSalesSummary(
    val customer: Customer,
    val billCount: Int,
    val totalBilled: Double,
    val totalPaid: Double
)

data class SupplierPerformanceRow(
    val supplier: Supplier,
    val poCount: Int,
    val totalPurchased: Double,
    val avgCostPerUnit: Double
)

data class CashFlowSummary(
    val cashSalesIn: Double = 0.0,
    val upiSalesIn: Double = 0.0,
    val creditGiven: Double = 0.0,
    val udhaarCollectedCash: Double = 0.0,
    val udhaarCollectedUpi: Double = 0.0,
    val refundsOut: Double = 0.0,
    val expensesOut: Double = 0.0,
    val supplierPaymentsOut: Double = 0.0
) {
    val totalCashIn: Double get() = roundTwo(cashSalesIn + udhaarCollectedCash)
    val totalUpiIn: Double get() = roundTwo(upiSalesIn + udhaarCollectedUpi)
    val totalInflow: Double get() = roundTwo(totalCashIn + totalUpiIn)
    val totalOutflow: Double get() = roundTwo(refundsOut + expensesOut + supplierPaymentsOut)
    val netCashFlow: Double get() = roundTwo(totalInflow - totalOutflow)
}

data class PeriodProfitReport(
    val label: String,
    val revenue: Double = 0.0,
    val costOfGoods: Double = 0.0,
    val grossProfit: Double = 0.0,
    val expenses: Double = 0.0,
    val netProfit: Double = 0.0,
    val billCount: Int = 0
)

data class DetailedBusinessAnalytics(
    val todayReport: PeriodProfitReport = PeriodProfitReport("Today"),
    val weekReport: PeriodProfitReport = PeriodProfitReport("7 Days"),
    val prevWeekRevenue: Double = 0.0,
    val monthReport: PeriodProfitReport = PeriodProfitReport("30 Days"),
    val prevMonthRevenue: Double = 0.0,
    val allTimeGrossProfit: Double = 0.0,
    val allTimeExpenses: Double = 0.0,
    val allTimeNetProfit: Double = 0.0,
    val cashFlowToday: CashFlowSummary = CashFlowSummary(),
    val cashFlow30Days: CashFlowSummary = CashFlowSummary(),
    val expenseByCategory: Map<String, Double> = emptyMap(),
    val productMargins: List<ProductMarginRow> = emptyList(),
    val fastMovers: List<ProductMarginRow> = emptyList(),
    val deadStock: List<Product> = emptyList(),
    val expiringProducts: List<Product> = emptyList(),
    val expiredBatches: List<StockBatch> = emptyList(),
    val customerSales: List<CustomerSalesSummary> = emptyList(),
    val supplierPerformance: List<SupplierPerformanceRow> = emptyList(),
    val purchasePriceComparison: List<SupplierPriceOffer> = emptyList(),
    val stockCostValuation: Double = 0.0,
    val stockRetailValuation: Double = 0.0
)

fun computeCashFlowForWindow(
    bills: List<Bill>,
    ledger: List<LedgerEntry>,
    refunds: List<RefundRecord>,
    expenses: List<Expense>,
    supplierPayments: List<SupplierPayment>,
    splitPayments: List<SplitPaymentRecord>,
    startMs: Long,
    endMs: Long
): CashFlowSummary {
    val splitByBillId = splitPayments.associateBy { it.billId }
    var cashIn = 0.0
    var upiIn = 0.0
    var creditGiven = 0.0

    bills.forEach { b ->
        val t = b.createdAt?.toDate()?.time ?: return@forEach
        if (t !in startMs until endMs) return@forEach
        if (isExcludedBillStatus(b.status)) return@forEach
        val split = splitByBillId[b.id]
        if (split != null && (split.cashAmount > 0.0 || split.upiAmount > 0.0 || split.creditAmount > 0.0)) {
            cashIn += split.cashAmount
            upiIn += split.upiAmount
            creditGiven += split.creditAmount
        } else {
            when (b.paymentMode.uppercase()) {
                "CASH" -> cashIn += b.paidAmount
                "UPI" -> upiIn += b.paidAmount
                "CREDIT" -> creditGiven += b.dueAmount
                else -> {
                    cashIn += b.paidAmount
                    creditGiven += b.dueAmount
                }
            }
        }
    }

    var udhaarCash = 0.0
    var udhaarUpi = 0.0
    ledger.forEach { entry ->
        val t = entry.createdAt?.toDate()?.time ?: return@forEach
        if (t !in startMs until endMs) return@forEach
        if (entry.entryType == "PAYMENT" && !entry.note.startsWith("Reversal for")) {
            if (entry.paymentMode.equals("UPI", ignoreCase = true)) {
                udhaarUpi += entry.amount
            } else {
                udhaarCash += entry.amount
            }
        }
    }

    val refundsOut = refunds
        .filter { it.timestampMillis in startMs until endMs }
        .sumOf { it.refundAmount }
    val expensesOut = expenses
        .filter { (it.createdAt?.toDate()?.time ?: 0L) in startMs until endMs }
        .sumOf { it.amount }
    val supOut = supplierPayments
        .filter { it.timestampMillis in startMs until endMs }
        .sumOf { it.amount }

    return CashFlowSummary(
        cashSalesIn = roundTwo(cashIn),
        upiSalesIn = roundTwo(upiIn),
        creditGiven = roundTwo(creditGiven),
        udhaarCollectedCash = roundTwo(udhaarCash),
        udhaarCollectedUpi = roundTwo(udhaarUpi),
        refundsOut = roundTwo(refundsOut),
        expensesOut = roundTwo(expensesOut),
        supplierPaymentsOut = roundTwo(supOut)
    )
}

fun buildDetailedBusinessAnalytics(
    products: List<Product>,
    allBills: List<Bill>,
    customers: List<Customer>,
    ledger: List<LedgerEntry>,
    suppliers: List<Supplier>,
    purchaseOrders: List<PurchaseOrder>,
    expenses: List<Expense>,
    batches: List<StockBatch>,
    refunds: List<RefundRecord>,
    supplierPayments: List<SupplierPayment>,
    splitPayments: List<SplitPaymentRecord>,
    nowMs: Long = System.currentTimeMillis()
): DetailedBusinessAnalytics {
    val activeBills = allBills.filter { !isExcludedBillStatus(it.status) }
    val startOfToday = istStartOfDayMillis(nowMs)
    val endOfTomorrow = startOfToday + 86_400_000L
    val weekStart = startOfToday - 6L * 86_400_000L
    val prevWeekStart = startOfToday - 13L * 86_400_000L
    val monthStart = startOfToday - 29L * 86_400_000L
    val prevMonthStart = startOfToday - 59L * 86_400_000L

    fun reportFor(label: String, fromMs: Long, toMs: Long): PeriodProfitReport {
        val windowBills = activeBills.filter {
            val t = it.createdAt?.toDate()?.time ?: nowMs
            t in fromMs until toMs
        }
        val windowExpenses = expenses.filter {
            val t = it.createdAt?.toDate()?.time ?: nowMs
            t in fromMs until toMs
        }
        val rev = roundTwo(windowBills.sumOf { it.totalAmount })
        val cost = roundTwo(windowBills.sumOf { it.totalCost })
        val gross = roundTwo(windowBills.sumOf { it.grossProfit })
        val exp = roundTwo(windowExpenses.sumOf { it.amount })
        return PeriodProfitReport(
            label = label,
            revenue = rev,
            costOfGoods = cost,
            grossProfit = gross,
            expenses = exp,
            netProfit = roundTwo(gross - exp),
            billCount = windowBills.size
        )
    }

    val prevWeekRev = roundTwo(
        activeBills.filter {
            val t = it.createdAt?.toDate()?.time ?: 0L
            t in prevWeekStart until weekStart
        }.sumOf { it.totalAmount }
    )
    val prevMonthRev = roundTwo(
        activeBills.filter {
            val t = it.createdAt?.toDate()?.time ?: 0L
            t in prevMonthStart until monthStart
        }.sumOf { it.totalAmount }
    )

    val marginAccum = mutableMapOf<String, Triple<String, Double, Pair<Double, Double>>>() // id -> (name, qty, (rev, profit))
    activeBills.forEach { bill ->
        bill.itemsSummary.forEach { raw ->
            val line = decodeBillLine(raw) ?: return@forEach
            val key = line.productId.ifBlank { line.name }
            val lineRev = line.qty * line.price
            val lineProfit = (line.price - line.cost) * line.qty
            val old = marginAccum[key]
            marginAccum[key] = if (old == null) {
                Triple(line.name, line.qty, lineRev to lineProfit)
            } else {
                Triple(old.first, old.second + line.qty, (old.third.first + lineRev) to (old.third.second + lineProfit))
            }
        }
    }
    val productMargins = marginAccum.entries.map { (id, v) ->
        val rev = roundTwo(v.third.first)
        val prof = roundTwo(v.third.second)
        val marginPct = if (rev > 0.01) roundTwo((prof / rev) * 100.0) else 0.0
        ProductMarginRow(id, v.first, roundTwo(v.second), rev, prof, marginPct)
    }.sortedByDescending { it.profit }

    val fastMovers = productMargins.sortedByDescending { it.soldQty }.take(8)

    val sold30ByProd = mutableMapOf<String, Double>()
    activeBills.filter { (it.createdAt?.toDate()?.time ?: nowMs) >= monthStart }.forEach { b ->
        b.itemsSummary.forEach { raw ->
            val line = decodeBillLine(raw) ?: return@forEach
            sold30ByProd[line.productId] = (sold30ByProd[line.productId] ?: 0.0) + line.qty
        }
    }
    val deadStock = products
        .filter { it.stockQty > 0.0 && (sold30ByProd[it.id] ?: 0.0) <= 0.001 }
        .sortedByDescending { it.stockQty * it.purchasePrice }

    val todayIso = istDateIso(nowMs)
    val thirtyAheadIso = istDateIso(nowMs + 30L * 86_400_000L)
    val expiringProducts = products.filter {
        it.expiryDate.length >= 10 && it.expiryDate <= thirtyAheadIso && it.stockQty > 0.0
    }.sortedBy { it.expiryDate }

    val expiredBatches = batches.filter {
        it.qtyRemaining > 0.001 && it.expiryDate.length >= 10 && it.expiryDate < todayIso
    }.sortedBy { it.expiryDate }

    val expByCategory = expenses.groupBy { it.category }
        .mapValues { (_, list) -> roundTwo(list.sumOf { it.amount }) }

    val billsByCustomer = activeBills.filter { it.customerId.isNotBlank() }.groupBy { it.customerId }
    val customerSales = customers.map { c ->
        val cBills = billsByCustomer[c.id].orEmpty()
        CustomerSalesSummary(
            customer = c,
            billCount = cBills.size,
            totalBilled = roundTwo(cBills.sumOf { it.totalAmount }),
            totalPaid = roundTwo(cBills.sumOf { it.paidAmount })
        )
    }.sortedByDescending { maxOf(it.totalBilled, it.customer.totalPurchased) }

    val posBySupplier = purchaseOrders.filter { it.status == "RECEIVED" || it.status == "ORDERED" }
        .groupBy { it.supplierId.ifBlank { it.supplierName } }
    val supPerf = suppliers.map { sup ->
        val supPos = posBySupplier[sup.id].orEmpty().ifEmpty { posBySupplier[sup.name].orEmpty() }
        val totalUnits = supPos.sumOf { it.itemCount.toDouble() }.coerceAtLeast(1.0)
        val totalAmt = supPos.sumOf { it.totalAmount }
        SupplierPerformanceRow(
            supplier = sup,
            poCount = supPos.size,
            totalPurchased = roundTwo(totalAmt),
            avgCostPerUnit = if (supPos.isNotEmpty()) roundTwo(totalAmt / totalUnits) else 0.0
        )
    }.sortedByDescending { it.totalPurchased }

    // Product-wise purchase price comparison across POs + current product suppliers
    val offerMap = mutableMapOf<String, MutableList<Triple<String, Double, Long>>>()
    val nameByKey = mutableMapOf<String, String>()
    purchaseOrders.filter { it.status != "RETURNED" }.forEach { po ->
        val ts = po.createdAt?.toDate()?.time ?: 0L
        po.itemsSummary.forEach { raw ->
            val line = decodePoLine(raw) ?: return@forEach
            val key = line.productId.ifBlank { line.name.trim().lowercase() }
            nameByKey[key] = line.name
            offerMap.getOrPut(key) { mutableListOf() }
                .add(Triple(po.supplierName.ifBlank { "Supplier" }, line.unitCost, ts))
        }
    }
    products.filter { it.supplierName.isNotBlank() && it.purchasePrice > 0.0 }.forEach { p ->
        val key = p.id.ifBlank { p.name.trim().lowercase() }
        nameByKey.putIfAbsent(key, p.name)
        val list = offerMap.getOrPut(key) { mutableListOf() }
        if (list.none { it.first.equals(p.supplierName, true) && it.second == p.purchasePrice }) {
            list.add(Triple(p.supplierName, p.purchasePrice, p.updatedAt?.toDate()?.time ?: 0L))
        }
    }
    val priceComparison = offerMap.entries
        .map { (key, list) ->
            SupplierPriceOffer(
                productKey = key,
                productName = nameByKey[key] ?: key,
                offers = list.sortedBy { it.second }
            )
        }
        .filter { it.offers.isNotEmpty() }
        .sortedBy { it.productName }

    return DetailedBusinessAnalytics(
        todayReport = reportFor("Today", startOfToday, endOfTomorrow),
        weekReport = reportFor("Last 7 Days", weekStart, endOfTomorrow),
        prevWeekRevenue = prevWeekRev,
        monthReport = reportFor("Last 30 Days", monthStart, endOfTomorrow),
        prevMonthRevenue = prevMonthRev,
        allTimeGrossProfit = roundTwo(activeBills.sumOf { it.grossProfit }),
        allTimeExpenses = roundTwo(expenses.sumOf { it.amount }),
        allTimeNetProfit = roundTwo(activeBills.sumOf { it.grossProfit } - expenses.sumOf { it.amount }),
        cashFlowToday = computeCashFlowForWindow(allBills, ledger, refunds, expenses, supplierPayments, splitPayments, startOfToday, endOfTomorrow),
        cashFlow30Days = computeCashFlowForWindow(allBills, ledger, refunds, expenses, supplierPayments, splitPayments, monthStart, endOfTomorrow),
        expenseByCategory = expByCategory,
        productMargins = productMargins,
        fastMovers = fastMovers,
        deadStock = deadStock,
        expiringProducts = expiringProducts,
        expiredBatches = expiredBatches,
        customerSales = customerSales,
        supplierPerformance = supPerf,
        purchasePriceComparison = priceComparison,
        stockCostValuation = roundTwo(products.sumOf { it.stockQty * it.purchasePrice }),
        stockRetailValuation = roundTwo(products.sumOf { it.stockQty * it.sellingPrice })
    )
}

fun buildGroundedAiContextSummary(
    products: List<Product>,
    customers: List<Customer>,
    suppliers: List<Supplier>,
    detailed: DetailedBusinessAnalytics,
    lowStockSuggestions: List<ReorderSuggestion>,
    bestSellers: List<Pair<String, Double>>
): String {
    val lowList = lowStockSuggestions.take(6).joinToString("; ") {
        "${it.product.name}: stock ${formatQty(it.product.stockQty)} (min ${formatQty(it.product.minStock)}), reorder ${it.suggestedQty.toInt()}"
    }
    val topList = bestSellers.joinToString("; ") { "${it.first}: ${formatInr(it.second)}" }
    val deadList = detailed.deadStock.take(5).joinToString("; ") {
        "${it.name}: ${formatQty(it.stockQty)} ${it.unit} worth ${formatInr(it.stockQty * it.purchasePrice)}"
    }
    val expiringList = detailed.expiringProducts.take(5).joinToString("; ") {
        "${it.name} (exp ${it.expiryDate}, stock ${formatQty(it.stockQty)})"
    }
    val topDebtors = customers.filter { it.udhaarBalance > 0.01 }
        .sortedByDescending { it.udhaarBalance }
        .take(5)
        .joinToString("; ") { "${it.name}: ${formatInr(it.udhaarBalance)}" }
    val supplierDues = suppliers.filter { it.outstandingBalance > 0.01 }
        .sortedByDescending { it.outstandingBalance }
        .take(5)
        .joinToString("; ") { "${it.name}: ${formatInr(it.outstandingBalance)}" }
    val bestDeals = detailed.purchasePriceComparison.filter { it.offers.size >= 2 }.take(4).joinToString("; ") { cmp ->
        val best = cmp.offers.first()
        "${cmp.productName}: lowest ${formatInr(best.second)} (${best.first})"
    }

    return buildString {
        appendLine("RULES: Use ONLY facts below. If a figure is 0 or None recorded, state that no recorded data exists yet instead of guessing.")
        appendLine("INVENTORY: SKUs=${products.size}, Cost Value=${formatInr(detailed.stockCostValuation)}, Retail Value=${formatInr(detailed.stockRetailValuation)}")
        appendLine("TODAY: Revenue=${formatInr(detailed.todayReport.revenue)}, Gross Profit=${formatInr(detailed.todayReport.grossProfit)}, Expenses=${formatInr(detailed.todayReport.expenses)}, Net Profit=${formatInr(detailed.todayReport.netProfit)}, Bills=${detailed.todayReport.billCount}")
        appendLine("LAST 7 DAYS: Revenue=${formatInr(detailed.weekReport.revenue)} (Prev 7d=${formatInr(detailed.prevWeekRevenue)}), Gross=${formatInr(detailed.weekReport.grossProfit)}, Exp=${formatInr(detailed.weekReport.expenses)}, Net=${formatInr(detailed.weekReport.netProfit)}")
        appendLine("LAST 30 DAYS: Revenue=${formatInr(detailed.monthReport.revenue)} (Prev 30d=${formatInr(detailed.prevMonthRevenue)}), Gross=${formatInr(detailed.monthReport.grossProfit)}, Exp=${formatInr(detailed.monthReport.expenses)}, Net=${formatInr(detailed.monthReport.netProfit)}")
        appendLine("CASH FLOW TODAY: CashIn=${formatInr(detailed.cashFlowToday.totalCashIn)}, UpiIn=${formatInr(detailed.cashFlowToday.totalUpiIn)}, CreditGiven=${formatInr(detailed.cashFlowToday.creditGiven)}, Outflows=${formatInr(detailed.cashFlowToday.totalOutflow)}, NetCash=${formatInr(detailed.cashFlowToday.netCashFlow)}")
        appendLine("BEST SELLERS: ${topList.ifEmpty { "None recorded" }}")
        appendLine("LOW STOCK (${lowStockSuggestions.size}): ${lowList.ifEmpty { "None" }}")
        appendLine("DEAD STOCK (0 sales in 30d): ${deadList.ifEmpty { "None" }}")
        appendLine("EXPIRING <=30 DAYS (${detailed.expiringProducts.size}): ${expiringList.ifEmpty { "None" }}")
        appendLine("CUSTOMER UDHAAR (${customers.count { it.udhaarBalance > 0.01 }} pending): ${topDebtors.ifEmpty { "None" }}")
        appendLine("SUPPLIER DUES: ${supplierDues.ifEmpty { "None" }}")
        appendLine("SUPPLIER BEST PRICES: ${bestDeals.ifEmpty { "None recorded" }}")
    }
}

