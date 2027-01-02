package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.RefundRecord
import com.example.data.ReorderSuggestion
import com.example.data.SplitPaymentRecord
import com.example.data.StaffShiftRecord
import com.example.data.StockBatch
import com.example.data.Supplier
import com.example.data.SupplierPayment
import com.example.data.decodeBillLine
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ceil

object SmartDashboardRules {
    const val BUSINESS_TIMEZONE_ID = "Asia/Kolkata"
    const val DEAD_STOCK_DAYS = 30
    const val EXPIRY_WARNING_DAYS = 15
    const val SALES_SWING_ALERT_RATIO = 0.30
    const val EXPENSE_SPIKE_MULTIPLIER = 1.5
    const val HIGH_EXPENSE_MIN_AMOUNT = 50.0
    const val ONE_DAY_MS = 86_400_000L
    const val PREVIEW_LIMIT = 5
}

enum class DashboardDateRange(val label: String, val shortLabel: String) {
    TODAY("Today", "Today"),
    WEEK_7D("Last 7 Days", "7 Days"),
    MONTH_30D("Last 30 Days", "30 Days")
}

enum class DashboardSectionId(
    val title: String,
    val description: String,
    val isOptional: Boolean = true
) {
    TODAY_SUMMARY("Today's Summary", "Sales, collections, credit, dues & profit", isOptional = false),
    ACTION_CENTER("Daily Action Center", "Prioritized tasks linked to workflows", isOptional = true),
    ALERTS("Business Alerts", "Risk & anomaly alerts with reasons", isOptional = true),
    SINCHAN("Sinchan Assistant", "Quick rule-based answers from local data", isOptional = true),
    QUICK_ACTIONS("Quick Actions", "Customizable one-tap shop shortcuts", isOptional = true),
    PERFORMANCE("Business Performance", "Day, week & month comparisons + trends", isOptional = true),
    INVENTORY("Smart Inventory", "Low, out-of-stock, expiry & dead stock", isOptional = true),
    CUSTOMER_SUPPLIER("Customers & Suppliers", "Dues, payments & purchase activity", isOptional = true),
    SMART_TOOLS("Smart Dukan Tools", "Wave 1–5 live modules & status", isOptional = true),
    RECENT_BILLS("Recent Bills", "Latest bills for receipt, share or return", isOptional = true);

    companion object {
        val DEFAULT_ORDER: List<DashboardSectionId> = entries.toList()
    }
}

enum class DashboardQuickActionId(val label: String) {
    PHOTO_SELL("Photo Sell"),
    SINCHAN("Sinchan"),
    SCAN_KHATA("Scan Khata"),
    WA_ORDERS("WA Orders"),
    LOYALTY("Loyalty"),
    CASH_CLOSE("Cash Close"),
    UPI_ALERTS("UPI Alerts"),
    ADD_PHOTO("Add Photo"),
    POS_BILL("New Bill"),
    INVENTORY("Inventory");

    companion object {
        val DEFAULT_SELECTION: List<DashboardQuickActionId> = listOf(
            PHOTO_SELL, SINCHAN, SCAN_KHATA, WA_ORDERS,
            LOYALTY, CASH_CLOSE, UPI_ALERTS, ADD_PHOTO
        )
    }
}

data class DashboardPreferences(
    val sectionOrder: List<DashboardSectionId> = DashboardSectionId.DEFAULT_ORDER,
    val hiddenSections: Set<DashboardSectionId> = emptySet(),
    val selectedQuickActions: List<DashboardQuickActionId> = DashboardQuickActionId.DEFAULT_SELECTION,
    val preferredDateRange: DashboardDateRange = DashboardDateRange.TODAY
) {
    fun normalized(): DashboardPreferences {
        val cleanedOrder = (sectionOrder + DashboardSectionId.DEFAULT_ORDER).distinct()
        val cleanedHidden = hiddenSections.filter { it.isOptional }.toSet()
        val cleanedActions = selectedQuickActions.distinct().ifEmpty {
            DashboardQuickActionId.DEFAULT_SELECTION
        }
        return copy(
            sectionOrder = cleanedOrder,
            hiddenSections = cleanedHidden,
            selectedQuickActions = cleanedActions
        )
    }

    fun visibleSections(): List<DashboardSectionId> =
        normalized().let { prefs -> prefs.sectionOrder.filter { !it.isOptional || it !in prefs.hiddenSections } }
}

enum class DashboardActionTarget {
    CASH_CLOSING,
    UPI_ALERTS,
    INVENTORY_ALL,
    INVENTORY_LOW,
    INVENTORY_OUT_OF_STOCK,
    INVENTORY_EXPIRING_15,
    INVENTORY_EXPIRED,
    INVENTORY_DEAD_STOCK,
    KHATA_CUSTOMERS,
    KHATA_SUPPLIERS,
    REORDER_PO,
    DATA_HEALTH,
    PROFIT_REPORTS,
    POS_BILLING,
    WHATSAPP_ORDERS
}

data class TodayBusinessSummary(
    val dateLabel: String = "",
    val businessDateIso: String = "",
    val grossSales: Double = 0.0,
    val returnsAndRefunds: Double = 0.0,
    val netSales: Double = 0.0,
    val billCount: Int = 0,
    val returnedBillCount: Int = 0,
    val cashBillCollections: Double = 0.0,
    val upiBillCollections: Double = 0.0,
    val udhaarRecoveredCash: Double = 0.0,
    val udhaarRecoveredUpi: Double = 0.0,
    val creditSales: Double = 0.0,
    val splitBillCount: Int = 0,
    val splitCashTotal: Double = 0.0,
    val splitUpiTotal: Double = 0.0,
    val splitCreditTotal: Double = 0.0,
    val todayExpenses: Double = 0.0,
    val supplierPaymentsToday: Double = 0.0,
    val outstandingCustomerDues: Double = 0.0,
    val grossProfit: Double? = null,
    val netProfit: Double? = null,
    val hasReliableCostData: Boolean = false,
    val missingCostBillCount: Int = 0,
    val costCoveredBillCount: Int = 0,
    val unverifiedUpiAlertCount: Int = 0,
    val pendingSyncCount: Int = 0,
    val failedSyncCount: Int = 0
) {
    val totalCashCollections: Double get() = roundTwo(cashBillCollections + udhaarRecoveredCash)
    val totalUpiCollections: Double get() = roundTwo(upiBillCollections + udhaarRecoveredUpi)
    val totalCollections: Double get() = roundTwo(totalCashCollections + totalUpiCollections)
    val totalSplitValue: Double get() = roundTwo(splitCashTotal + splitUpiTotal + splitCreditTotal)
    val isFullySynced: Boolean get() = pendingSyncCount == 0 && failedSyncCount == 0
}

data class PeriodComparison(
    val label: String = "",
    val currentRangeLabel: String = "",
    val previousRangeLabel: String = "",
    val currentSales: Double = 0.0,
    val previousSales: Double = 0.0,
    val salesDeltaPercent: Double? = null,
    val currentBills: Int = 0,
    val previousBills: Int = 0,
    val billsDeltaPercent: Double? = null,
    val currentCollections: Double = 0.0,
    val previousCollections: Double = 0.0,
    val collectionsDeltaPercent: Double? = null,
    val currentCreditSales: Double = 0.0,
    val currentExpenses: Double = 0.0,
    val previousExpenses: Double = 0.0,
    val currentGrossProfit: Double? = null,
    val previousGrossProfit: Double? = null,
    val profitDeltaPercent: Double? = null,
    val hasReliableCostData: Boolean = false,
    val hasPreviousBaseline: Boolean = false
)

data class DashboardTrendPoint(
    val label: String = "",
    val dateIso: String = "",
    val sales: Double = 0.0,
    val collections: Double = 0.0,
    val billCount: Int = 0,
    val grossProfit: Double? = null
)

data class BusinessPerformanceOverview(
    val todayVsYesterday: PeriodComparison = PeriodComparison("Today vs Yesterday"),
    val thisWeekVsLastWeek: PeriodComparison = PeriodComparison("7 Days vs Previous 7 Days"),
    val thisMonthVsLastMonth: PeriodComparison = PeriodComparison("30 Days vs Previous 30 Days"),
    val trend7Days: List<DashboardTrendPoint> = emptyList(),
    val averageDailyExpenseBaseline: Double = 0.0,
    val expenseBaselineDaysWithData: Int = 0
)

data class SmartInventoryOverview(
    val totalProducts: Int = 0,
    val lowStockCount: Int = 0,
    val outOfStockCount: Int = 0,
    val expiringSoonCount15d: Int = 0,
    val expiredProductCount: Int = 0,
    val expiredBatchCount: Int = 0,
    val deadStockCount30d: Int = 0,
    val reorderSuggestionCount: Int = 0,
    val stockCostValue: Double? = null,
    val hasReliableStockCostData: Boolean = false,
    val missingCostProductCount: Int = 0,
    val stockedProductCount: Int = 0,
    val topLowStock: List<Product> = emptyList(),
    val topOutOfStock: List<Product> = emptyList(),
    val topExpiringSoon: List<Product> = emptyList(),
    val topExpiredProducts: List<Product> = emptyList(),
    val topDeadStock: List<Product> = emptyList(),
    val topReorderSuggestions: List<ReorderSuggestion> = emptyList()
)

data class RecentPaymentRow(
    val id: String,
    val customerName: String,
    val amount: Double,
    val paymentMode: String,
    val timestampMillis: Long,
    val note: String = ""
)

data class CustomerSupplierOverview(
    val totalCustomers: Int = 0,
    val activeCustomers30d: Int = 0,
    val customersWithDuesCount: Int = 0,
    val pendingCustomerDues: Double = 0.0,
    val recentPayments: List<RecentPaymentRow> = emptyList(),
    val totalSuppliers: Int = 0,
    val suppliersWithDuesCount: Int = 0,
    val totalSupplierOutstanding: Double = 0.0,
    val importantPendingSuppliers: List<Supplier> = emptyList(),
    val recentPurchaseOrders: List<PurchaseOrder> = emptyList(),
    val recentSupplierPayments: List<SupplierPayment> = emptyList()
)

data class DailyActionTask(
    val id: String,
    val title: String,
    val subtitle: String,
    val badgeText: String,
    val priority: Int,
    val target: DashboardActionTarget,
    val isUrgent: Boolean = false
)

enum class BusinessAlertSeverity { CRITICAL, WARNING, INFO }

enum class BusinessAlertCategory {
    SALES, INVENTORY, EXPIRY, EXPENSE, PAYMENTS, SYNC
}

data class BusinessAlert(
    val id: String,
    val title: String,
    val whyAppeared: String,
    val metricText: String,
    val severity: BusinessAlertSeverity,
    val category: BusinessAlertCategory,
    val target: DashboardActionTarget
)

enum class SinchanQuestionId(val shortLabel: String, val fullQuestion: String) {
    PERFORMANCE("Today's performance", "How is my shop performing today?"),
    ATTENTION("Needs attention", "What needs my attention?"),
    RESTOCK("Restock list", "Which products need restocking?"),
    OUTSTANDING("Money outstanding", "How much money is outstanding?"),
    YESTERDAY_DIFF("Vs yesterday", "What changed compared with yesterday?")
}

data class SinchanDashboardAnswer(
    val questionId: SinchanQuestionId,
    val questionText: String,
    val answerText: String,
    val basisText: String,
    val hasData: Boolean
)

data class SmartDashboardSnapshot(
    val isLoading: Boolean = false,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    val isEmptyShop: Boolean = true,
    val selectedRange: DashboardDateRange = DashboardDateRange.TODAY,
    val businessDateIso: String = "",
    val businessDateDisplay: String = "",
    val timezoneId: String = SmartDashboardRules.BUSINESS_TIMEZONE_ID,
    val todaySummary: TodayBusinessSummary = TodayBusinessSummary(),
    val performance: BusinessPerformanceOverview = BusinessPerformanceOverview(),
    val inventory: SmartInventoryOverview = SmartInventoryOverview(),
    val people: CustomerSupplierOverview = CustomerSupplierOverview(),
    val actionTasks: List<DailyActionTask> = emptyList(),
    val alerts: List<BusinessAlert> = emptyList(),
    val sinchanAnswers: Map<SinchanQuestionId, SinchanDashboardAnswer> = emptyMap(),
    val syncSummary: OfflineSyncSummary = OfflineSyncSummary(),
    val unverifiedUpiCount: Int = 0
)

private val istTimeZone: TimeZone get() = TimeZone.getTimeZone(SmartDashboardRules.BUSINESS_TIMEZONE_ID)

fun istCalendar(millis: Long): Calendar = Calendar.getInstance(istTimeZone).apply {
    timeInMillis = millis
}

fun istDateIso(millis: Long): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = istTimeZone }
    return sdf.format(Date(millis))
}

fun istShortDate(millis: Long): String {
    val sdf = SimpleDateFormat("d MMM", Locale.US).apply { timeZone = istTimeZone }
    return sdf.format(Date(millis))
}

fun istDayOfWeekShort(millis: Long): String {
    val sdf = SimpleDateFormat("EEE", Locale.US).apply { timeZone = istTimeZone }
    return sdf.format(Date(millis))
}

fun istRangeLabel(startInclusiveMs: Long, endExclusiveMs: Long): String {
    val lastInclusive = (endExclusiveMs - 1L).coerceAtLeast(startInclusiveMs)
    val startStr = istShortDate(startInclusiveMs)
    val endStr = istShortDate(lastInclusive)
    return if (startStr == endStr) startStr else "$startStr – $endStr"
}

private data class BillCostEvaluation(
    val hasReliableCost: Boolean,
    val computedCost: Double,
    val computedGrossProfit: Double
)

/**
 * Determines whether a bill has reliable purchase-cost information.
 * Never treats missing/zero cost on a positive-revenue bill as 100% gross profit.
 */
private fun evaluateBillCost(bill: Bill): BillCostEvaluation {
    if (bill.totalAmount <= 0.001) {
        return BillCostEvaluation(hasReliableCost = true, computedCost = 0.0, computedGrossProfit = 0.0)
    }
    val lines = bill.itemsSummary.mapNotNull(::decodeBillLine)
    if (lines.isNotEmpty()) {
        val pricedLines = lines.filter { it.qty > 0.0 && it.price > 0.0 }
        if (pricedLines.isNotEmpty() && pricedLines.all { it.cost > 0.001 }) {
            val totalCost = roundTwo(pricedLines.sumOf { it.cost * it.qty })
            val netRevenueExTax = if (bill.taxAmount > 0.0) {
                (bill.totalAmount - bill.taxAmount).coerceAtLeast(0.0)
            } else {
                bill.totalAmount
            }
            // Prefer stored grossProfit if consistent with reliable cost, else compute safely.
            val profit = if (bill.totalCost > 0.001) {
                roundTwo(bill.grossProfit)
            } else {
                roundTwo(netRevenueExTax - totalCost)
            }
            return BillCostEvaluation(
                hasReliableCost = true,
                computedCost = if (bill.totalCost > 0.001) roundTwo(bill.totalCost) else totalCost,
                computedGrossProfit = profit
            )
        }
        return BillCostEvaluation(hasReliableCost = false, computedCost = 0.0, computedGrossProfit = 0.0)
    }
    return if (bill.totalCost > 0.001) {
        BillCostEvaluation(
            hasReliableCost = true,
            computedCost = roundTwo(bill.totalCost),
            computedGrossProfit = roundTwo(bill.grossProfit)
        )
    } else {
        BillCostEvaluation(hasReliableCost = false, computedCost = 0.0, computedGrossProfit = 0.0)
    }
}

private data class WindowAccounting(
    val grossSales: Double,
    val returnsAndRefunds: Double,
    val netSales: Double,
    val billCount: Int,
    val returnedBillCount: Int,
    val cashBillCollections: Double,
    val upiBillCollections: Double,
    val udhaarRecoveredCash: Double,
    val udhaarRecoveredUpi: Double,
    val creditSales: Double,
    val splitBillCount: Int,
    val splitCashTotal: Double,
    val splitUpiTotal: Double,
    val splitCreditTotal: Double,
    val expenses: Double,
    val supplierPayments: Double,
    val grossProfit: Double?,
    val hasReliableCostData: Boolean,
    val costCoveredBillCount: Int,
    val missingCostBillCount: Int
) {
    val totalCollections: Double
        get() = roundTwo(cashBillCollections + upiBillCollections + udhaarRecoveredCash + udhaarRecoveredUpi)
}

private fun billTimestampMs(bill: Bill): Long =
    bill.createdAt?.toDate()?.time ?: bill.updatedAt?.toDate()?.time ?: 0L

private fun ledgerTimestampMs(entry: LedgerEntry): Long =
    entry.createdAt?.toDate()?.time ?: 0L

private fun expenseTimestampMs(expense: Expense): Long =
    expense.createdAt?.toDate()?.time ?: 0L

private fun isReturnedBillStatus(status: String): Boolean {
    val s = status.uppercase(Locale.US)
    return s == "RETURNED" || s == "EXCHANGED"
}

private fun computeWindowAccounting(
    bills: List<Bill>,
    splitByBillId: Map<String, SplitPaymentRecord>,
    ledger: List<LedgerEntry>,
    refunds: List<RefundRecord>,
    expenses: List<Expense>,
    supplierPayments: List<SupplierPayment>,
    startMs: Long,
    endMs: Long
): WindowAccounting {
    var grossSales = 0.0
    var activeBillCount = 0
    var returnedBillCount = 0
    var returnedBillsValue = 0.0
    var cashBill = 0.0
    var upiBill = 0.0
    var creditSales = 0.0
    var splitCount = 0
    var splitCash = 0.0
    var splitUpi = 0.0
    var splitCredit = 0.0
    var reliableProfitSum = 0.0
    var costCovered = 0
    var costMissing = 0

    val refundedBillIdsInWindow = mutableSetOf<String>()

    bills.forEach { b ->
        val ts = billTimestampMs(b)
        if (ts !in startMs until endMs) return@forEach

        if (isReturnedBillStatus(b.status)) {
            returnedBillCount++
            returnedBillsValue += b.totalAmount.coerceAtLeast(0.0)
            return@forEach
        }

        activeBillCount++
        grossSales += b.totalAmount.coerceAtLeast(0.0)

        val split = splitByBillId[b.id]
        val hasSplitAmounts = split != null &&
            (split.cashAmount > 0.001 || split.upiAmount > 0.001 || split.creditAmount > 0.001)

        if (hasSplitAmounts) {
            // Double-count guard: split payments always take precedence over bill.paidAmount/dueAmount
            val sCash = split.cashAmount.coerceAtLeast(0.0)
            val sUpi = split.upiAmount.coerceAtLeast(0.0)
            val sCredit = split.creditAmount.coerceAtLeast(0.0)
            cashBill += sCash
            upiBill += sUpi
            creditSales += sCredit

            val distinctChannels = listOf(sCash > 0.001, sUpi > 0.001, sCredit > 0.001).count { it }
            if (distinctChannels >= 2 || b.paymentMode.uppercase(Locale.US).startsWith("SPLIT")) {
                splitCount++
                splitCash += sCash
                splitUpi += sUpi
                splitCredit += sCredit
            }
        } else {
            val mode = b.paymentMode.uppercase(Locale.US)
            val paid = b.paidAmount.coerceAtLeast(0.0)
            val due = b.dueAmount.coerceAtLeast(0.0)
            when {
                mode == "CASH" -> {
                    cashBill += paid
                    if (due > 0.001) creditSales += due
                }
                mode == "UPI" -> {
                    upiBill += paid
                    if (due > 0.001) creditSales += due
                }
                mode == "CREDIT" -> {
                    if (paid > 0.001) cashBill += paid
                    creditSales += due
                }
                mode.startsWith("SPLIT") -> {
                    splitCount++
                    if (paid > 0.001) {
                        cashBill += paid
                        splitCash += paid
                    }
                    if (due > 0.001) {
                        creditSales += due
                        splitCredit += due
                    }
                }
                else -> {
                    cashBill += paid
                    creditSales += due
                }
            }
        }

        val costEval = evaluateBillCost(b)
        if (costEval.hasReliableCost) {
            costCovered++
            reliableProfitSum += costEval.computedGrossProfit
        } else {
            costMissing++
        }
    }

    var refundOutflow = 0.0
    refunds.forEach { r ->
        if (r.timestampMillis in startMs until endMs) {
            refundOutflow += r.refundAmount.coerceAtLeast(0.0)
            if (r.billId.isNotBlank()) refundedBillIdsInWindow.add(r.billId)
        }
    }

    // Avoid double-subtracting a full return that already excluded the bill from activeBillCount
    val partialRefundAdjustment = if (refundOutflow > 0.001) {
        val fullReturnedIds = bills
            .asSequence()
            .filter { isReturnedBillStatus(it.status) && billTimestampMs(it) in startMs until endMs }
            .map { it.id }
            .toSet()
        refunds.filter { it.timestampMillis in startMs until endMs && it.billId !in fullReturnedIds }
            .sumOf { it.refundAmount.coerceAtLeast(0.0) }
    } else 0.0

    val totalReturnsDisplay = roundTwo(refundOutflow.coerceAtLeast(returnedBillsValue))
    val netSales = roundTwo((grossSales - partialRefundAdjustment).coerceAtLeast(0.0))

    var udhaarCash = 0.0
    var udhaarUpi = 0.0
    ledger.forEach { entry ->
        val ts = ledgerTimestampMs(entry)
        if (ts !in startMs until endMs) return@forEach
        if (entry.entryType.equals("PAYMENT", true) && !entry.note.startsWith("Reversal for", true)) {
            val amt = entry.amount.coerceAtLeast(0.0)
            if (entry.paymentMode.equals("UPI", true)) udhaarUpi += amt else udhaarCash += amt
        }
    }

    val expensesTotal = roundTwo(
        expenses.filter { expenseTimestampMs(it) in startMs until endMs }
            .sumOf { it.amount.coerceAtLeast(0.0) }
    )
    val supplierPayTotal = roundTwo(
        supplierPayments.filter { it.timestampMillis in startMs until endMs }
            .sumOf { it.amount.coerceAtLeast(0.0) }
    )

    // Profit is only reported when EVERY active bill in the window has reliable cost data.
    val hasReliableProfit = activeBillCount > 0 && costMissing == 0
    val adjustedProfit = if (hasReliableProfit) {
        roundTwo(reliableProfitSum - partialRefundAdjustment)
    } else null

    return WindowAccounting(
        grossSales = roundTwo(grossSales),
        returnsAndRefunds = totalReturnsDisplay,
        netSales = netSales,
        billCount = activeBillCount,
        returnedBillCount = returnedBillCount,
        cashBillCollections = roundTwo(cashBill),
        upiBillCollections = roundTwo(upiBill),
        udhaarRecoveredCash = roundTwo(udhaarCash),
        udhaarRecoveredUpi = roundTwo(udhaarUpi),
        creditSales = roundTwo(creditSales),
        splitBillCount = splitCount,
        splitCashTotal = roundTwo(splitCash),
        splitUpiTotal = roundTwo(splitUpi),
        splitCreditTotal = roundTwo(splitCredit),
        expenses = expensesTotal,
        supplierPayments = supplierPayTotal,
        grossProfit = adjustedProfit,
        hasReliableCostData = hasReliableProfit,
        costCoveredBillCount = costCovered,
        missingCostBillCount = costMissing
    )
}

private fun percentDelta(current: Double, previous: Double): Double? {
    if (previous <= 0.009) return null
    return roundTwo(((current - previous) / previous) * 100.0)
}

private fun buildPeriodComparison(
    label: String,
    currentRangeLabel: String,
    previousRangeLabel: String,
    current: WindowAccounting,
    previous: WindowAccounting
): PeriodComparison {
    val hasBaseline = previous.billCount > 0 || previous.netSales > 0.009 || previous.totalCollections > 0.009
    val canCompareProfit = current.hasReliableCostData && previous.hasReliableCostData &&
        current.grossProfit != null && previous.grossProfit != null && previous.grossProfit > 0.009
    return PeriodComparison(
        label = label,
        currentRangeLabel = currentRangeLabel,
        previousRangeLabel = previousRangeLabel,
        currentSales = current.netSales,
        previousSales = previous.netSales,
        salesDeltaPercent = percentDelta(current.netSales, previous.netSales),
        currentBills = current.billCount,
        previousBills = previous.billCount,
        billsDeltaPercent = percentDelta(current.billCount.toDouble(), previous.billCount.toDouble()),
        currentCollections = current.totalCollections,
        previousCollections = previous.totalCollections,
        collectionsDeltaPercent = percentDelta(current.totalCollections, previous.totalCollections),
        currentCreditSales = current.creditSales,
        currentExpenses = current.expenses,
        previousExpenses = previous.expenses,
        currentGrossProfit = current.grossProfit,
        previousGrossProfit = previous.grossProfit,
        profitDeltaPercent = if (canCompareProfit) {
            percentDelta(current.grossProfit, previous.grossProfit)
        } else null,
        hasReliableCostData = current.hasReliableCostData,
        hasPreviousBaseline = hasBaseline
    )
}

fun buildSmartDashboardSnapshot(
    products: List<Product>,
    bills: List<Bill>,
    customers: List<Customer>,
    ledger: List<LedgerEntry>,
    suppliers: List<Supplier>,
    purchaseOrders: List<PurchaseOrder>,
    expenses: List<Expense>,
    batches: List<StockBatch>,
    refunds: List<RefundRecord>,
    supplierPayments: List<SupplierPayment>,
    splitPayments: List<SplitPaymentRecord>,
    staffShifts: List<StaffShiftRecord>,
    detectedUpiPayments: List<DetectedUpiPayment>,
    syncSummary: OfflineSyncSummary,
    selectedRange: DashboardDateRange = DashboardDateRange.TODAY,
    isLoading: Boolean = false,
    isOffline: Boolean = false,
    errorMessage: String? = null,
    nowMs: Long = System.currentTimeMillis()
): SmartDashboardSnapshot {
    val todayStart = istStartOfDayMillis(nowMs)
    val tomorrowStart = todayStart + SmartDashboardRules.ONE_DAY_MS
    val yesterdayStart = todayStart - SmartDashboardRules.ONE_DAY_MS

    val weekStart = todayStart - 6L * SmartDashboardRules.ONE_DAY_MS
    val prevWeekStart = weekStart - 7L * SmartDashboardRules.ONE_DAY_MS

    val monthStart = todayStart - 29L * SmartDashboardRules.ONE_DAY_MS
    val prevMonthStart = monthStart - 30L * SmartDashboardRules.ONE_DAY_MS

    val todayIso = istDateIso(nowMs)
    val todayDisplay = istShortDate(nowMs)
    val expiry15Iso = istDateIso(todayStart + SmartDashboardRules.EXPIRY_WARNING_DAYS.toLong() * SmartDashboardRules.ONE_DAY_MS)

    val splitByBillId = splitPayments.filter { it.billId.isNotBlank() }.associateBy { it.billId }

    val unverifiedUpiCount = detectedUpiPayments.count {
        it.status == DetectedPaymentStatus.PENDING_REVIEW || it.status == DetectedPaymentStatus.UNMATCHED
    }

    // Window accounting using Asia/Kolkata business days
    val todayAcc = computeWindowAccounting(bills, splitByBillId, ledger, refunds, expenses, supplierPayments, todayStart, tomorrowStart)
    val yesterdayAcc = computeWindowAccounting(bills, splitByBillId, ledger, refunds, expenses, supplierPayments, yesterdayStart, todayStart)
    val weekAcc = computeWindowAccounting(bills, splitByBillId, ledger, refunds, expenses, supplierPayments, weekStart, tomorrowStart)
    val prevWeekAcc = computeWindowAccounting(bills, splitByBillId, ledger, refunds, expenses, supplierPayments, prevWeekStart, weekStart)
    val monthAcc = computeWindowAccounting(bills, splitByBillId, ledger, refunds, expenses, supplierPayments, monthStart, tomorrowStart)
    val prevMonthAcc = computeWindowAccounting(bills, splitByBillId, ledger, refunds, expenses, supplierPayments, prevMonthStart, monthStart)

    val outstandingCustomerDues = roundTwo(customers.sumOf { it.udhaarBalance.coerceAtLeast(0.0) })

    val todaySummary = TodayBusinessSummary(
        dateLabel = "$todayDisplay (IST)",
        businessDateIso = todayIso,
        grossSales = todayAcc.grossSales,
        returnsAndRefunds = todayAcc.returnsAndRefunds,
        netSales = todayAcc.netSales,
        billCount = todayAcc.billCount,
        returnedBillCount = todayAcc.returnedBillCount,
        cashBillCollections = todayAcc.cashBillCollections,
        upiBillCollections = todayAcc.upiBillCollections,
        udhaarRecoveredCash = todayAcc.udhaarRecoveredCash,
        udhaarRecoveredUpi = todayAcc.udhaarRecoveredUpi,
        creditSales = todayAcc.creditSales,
        splitBillCount = todayAcc.splitBillCount,
        splitCashTotal = todayAcc.splitCashTotal,
        splitUpiTotal = todayAcc.splitUpiTotal,
        splitCreditTotal = todayAcc.splitCreditTotal,
        todayExpenses = todayAcc.expenses,
        supplierPaymentsToday = todayAcc.supplierPayments,
        outstandingCustomerDues = outstandingCustomerDues,
        grossProfit = todayAcc.grossProfit,
        netProfit = todayAcc.grossProfit?.let { roundTwo(it - todayAcc.expenses) },
        hasReliableCostData = todayAcc.hasReliableCostData,
        missingCostBillCount = todayAcc.missingCostBillCount,
        costCoveredBillCount = todayAcc.costCoveredBillCount,
        unverifiedUpiAlertCount = unverifiedUpiCount,
        pendingSyncCount = syncSummary.pendingCount,
        failedSyncCount = syncSummary.failedCount
    )

    // 7-day daily trend (IST)
    val trend7Days = (6 downTo 0).map { offset ->
        val dStart = todayStart - offset.toLong() * SmartDashboardRules.ONE_DAY_MS
        val dEnd = dStart + SmartDashboardRules.ONE_DAY_MS
        val dAcc = if (offset == 0) todayAcc else if (offset == 1) yesterdayAcc else {
            computeWindowAccounting(bills, splitByBillId, ledger, refunds, expenses, supplierPayments, dStart, dEnd)
        }
        DashboardTrendPoint(
            label = istDayOfWeekShort(dStart),
            dateIso = istDateIso(dStart),
            sales = dAcc.netSales,
            collections = dAcc.totalCollections,
            billCount = dAcc.billCount,
            grossProfit = dAcc.grossProfit
        )
    }

    // Recent daily expense baseline (previous 7 IST days excluding today)
    val prev7DayExpensesByDay = (1..7).map { offset ->
        val dStart = todayStart - offset.toLong() * SmartDashboardRules.ONE_DAY_MS
        val dEnd = dStart + SmartDashboardRules.ONE_DAY_MS
        expenses.filter { expenseTimestampMs(it) in dStart until dEnd }.sumOf { it.amount.coerceAtLeast(0.0) }
    }
    val expenseDaysWithData = prev7DayExpensesByDay.count { it > 0.001 }
    val avgExpenseBaseline = if (expenseDaysWithData > 0) {
        roundTwo(prev7DayExpensesByDay.filter { it > 0.001 }.average())
    } else 0.0

    val performance = BusinessPerformanceOverview(
        todayVsYesterday = buildPeriodComparison(
            label = "Today vs Yesterday",
            currentRangeLabel = istRangeLabel(todayStart, tomorrowStart),
            previousRangeLabel = istRangeLabel(yesterdayStart, todayStart),
            current = todayAcc,
            previous = yesterdayAcc
        ),
        thisWeekVsLastWeek = buildPeriodComparison(
            label = "This Week vs Prev Week",
            currentRangeLabel = istRangeLabel(weekStart, tomorrowStart),
            previousRangeLabel = istRangeLabel(prevWeekStart, weekStart),
            current = weekAcc,
            previous = prevWeekAcc
        ),
        thisMonthVsLastMonth = buildPeriodComparison(
            label = "This Month vs Prev Month",
            currentRangeLabel = istRangeLabel(monthStart, tomorrowStart),
            previousRangeLabel = istRangeLabel(prevMonthStart, monthStart),
            current = monthAcc,
            previous = prevMonthAcc
        ),
        trend7Days = trend7Days,
        averageDailyExpenseBaseline = avgExpenseBaseline,
        expenseBaselineDaysWithData = expenseDaysWithData
    )

    // Smart Inventory Overview (30-day dead-stock, 15-day expiry warning, reliable stock cost value)
    val sold30ByProduct = mutableMapOf<String, Double>()
    val activeCustomersSet = mutableSetOf<String>()
    val active30Cutoff = todayStart - (SmartDashboardRules.DEAD_STOCK_DAYS - 1L) * SmartDashboardRules.ONE_DAY_MS

    bills.forEach { b ->
        if (isReturnedBillStatus(b.status)) return@forEach
        val ts = billTimestampMs(b)
        if (ts in active30Cutoff until tomorrowStart) {
            if (b.customerId.isNotBlank()) activeCustomersSet.add(b.customerId)
            b.itemsSummary.forEach { raw ->
                val line = decodeBillLine(raw) ?: return@forEach
                sold30ByProduct[line.productId] = (sold30ByProduct[line.productId] ?: 0.0) + line.qty
            }
        }
    }
    ledger.forEach { entry ->
        if (ledgerTimestampMs(entry) in active30Cutoff until tomorrowStart && entry.customerId.isNotBlank()) {
            activeCustomersSet.add(entry.customerId)
        }
    }

    val outOfStock = products.filter { it.stockQty <= 0.001 }.sortedBy { it.name.lowercase(Locale.US) }
    val lowStockOnly = products.filter { it.stockQty > 0.001 && it.stockQty <= it.minStock }
        .sortedBy { it.stockQty - it.minStock }
    val expiringSoon15d = products.filter {
        it.stockQty > 0.001 && it.expiryDate.length >= 10 &&
            it.expiryDate.take(10) in todayIso..expiry15Iso
    }.sortedBy { it.expiryDate }
    val expiredProducts = products.filter {
        it.stockQty > 0.001 && it.expiryDate.length >= 10 && it.expiryDate.take(10) < todayIso
    }.sortedBy { it.expiryDate }
    val expiredBatches = batches.filter {
        it.qtyRemaining > 0.001 && it.expiryDate.length >= 10 && it.expiryDate.take(10) < todayIso
    }
    val deadStock30d = products.filter {
        it.stockQty > 0.001 && (sold30ByProduct[it.id] ?: 0.0) <= 0.001
    }.sortedByDescending { it.stockQty * it.purchasePrice }

    val reorderCandidates = products.filter { it.stockQty <= it.minStock }.map { prod ->
        val sold30 = sold30ByProduct[prod.id] ?: 0.0
        val avgDaily = (sold30 / SmartDashboardRules.DEAD_STOCK_DAYS.toDouble()).coerceAtLeast(0.0)
        val targetCover = maxOf(prod.minStock * 2.0, avgDaily * 14.0, 10.0)
        val suggested = ceil((targetCover - prod.stockQty).coerceAtLeast(prod.minStock.coerceAtLeast(5.0)))
        val daysLeft = if (avgDaily > 0.01) (prod.stockQty / avgDaily).toInt().coerceAtLeast(0) else 0
        ReorderSuggestion(
            product = prod,
            avgDailySales = roundTwo(avgDaily),
            suggestedQty = suggested,
            estimatedCost = roundTwo(suggested * prod.purchasePrice.coerceAtLeast(0.0)),
            daysLeftEstimate = daysLeft
        )
    }.sortedWith(compareBy<ReorderSuggestion> { it.product.stockQty > 0.001 }.thenBy { it.daysLeftEstimate })

    val stockedProducts = products.filter { it.stockQty > 0.001 }
    val missingCostProducts = stockedProducts.count { it.purchasePrice <= 0.001 }
    val hasReliableStockCost = stockedProducts.isNotEmpty() && missingCostProducts == 0
    val stockCostValue = if (hasReliableStockCost) {
        roundTwo(stockedProducts.sumOf { it.stockQty * it.purchasePrice })
    } else null

    val inventoryOverview = SmartInventoryOverview(
        totalProducts = products.size,
        lowStockCount = lowStockOnly.size,
        outOfStockCount = outOfStock.size,
        expiringSoonCount15d = expiringSoon15d.size,
        expiredProductCount = expiredProducts.size,
        expiredBatchCount = expiredBatches.size,
        deadStockCount30d = deadStock30d.size,
        reorderSuggestionCount = reorderCandidates.size,
        stockCostValue = stockCostValue,
        hasReliableStockCostData = hasReliableStockCost,
        missingCostProductCount = missingCostProducts,
        stockedProductCount = stockedProducts.size,
        topLowStock = lowStockOnly.take(SmartDashboardRules.PREVIEW_LIMIT),
        topOutOfStock = outOfStock.take(SmartDashboardRules.PREVIEW_LIMIT),
        topExpiringSoon = expiringSoon15d.take(SmartDashboardRules.PREVIEW_LIMIT),
        topExpiredProducts = expiredProducts.take(SmartDashboardRules.PREVIEW_LIMIT),
        topDeadStock = deadStock30d.take(SmartDashboardRules.PREVIEW_LIMIT),
        topReorderSuggestions = reorderCandidates.take(SmartDashboardRules.PREVIEW_LIMIT)
    )

    // Customer & Supplier Overview
    val customersWithDues = customers.filter { it.udhaarBalance > 0.01 }
    val recentPayments = ledger
        .filter { it.entryType.equals("PAYMENT", true) && !it.note.startsWith("Reversal for", true) }
        .sortedByDescending { ledgerTimestampMs(it) }
        .take(SmartDashboardRules.PREVIEW_LIMIT)
        .map {
            RecentPaymentRow(
                id = it.id,
                customerName = it.customerName.ifBlank { "Customer" },
                amount = roundTwo(it.amount),
                paymentMode = it.paymentMode.uppercase(Locale.US),
                timestampMillis = ledgerTimestampMs(it),
                note = it.note
            )
        }

    val suppliersWithDues = suppliers.filter { it.outstandingBalance > 0.01 }
        .sortedByDescending { it.outstandingBalance }
    val totalSupplierDue = roundTwo(suppliersWithDues.sumOf { it.outstandingBalance })
    val recentPos = purchaseOrders
        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
        .take(SmartDashboardRules.PREVIEW_LIMIT)
    val recentSupPays = supplierPayments
        .sortedByDescending { it.timestampMillis }
        .take(SmartDashboardRules.PREVIEW_LIMIT)

    val peopleOverview = CustomerSupplierOverview(
        totalCustomers = customers.size,
        activeCustomers30d = activeCustomersSet.size,
        customersWithDuesCount = customersWithDues.size,
        pendingCustomerDues = outstandingCustomerDues,
        recentPayments = recentPayments,
        totalSuppliers = suppliers.size,
        suppliersWithDuesCount = suppliersWithDues.size,
        totalSupplierOutstanding = totalSupplierDue,
        importantPendingSuppliers = suppliersWithDues.take(SmartDashboardRules.PREVIEW_LIMIT),
        recentPurchaseOrders = recentPos,
        recentSupplierPayments = recentSupPays
    )

    // Daily Action Center (prioritized)
    val hasOpenShift = staffShifts.any { it.status == "OPEN" }
    val todayClosedShift = staffShifts.any { it.status == "CLOSED" && it.dateIso == todayIso }
    val needsCashClosing = hasOpenShift || (todayAcc.cashBillCollections > 0.01 && !todayClosedShift)

    val tasks = mutableListOf<DailyActionTask>()
    if (syncSummary.failedCount > 0 || syncSummary.pendingCount > 0) {
        tasks.add(
            DailyActionTask(
                id = "task_sync",
                title = "Complete pending sync",
                subtitle = if (syncSummary.failedCount > 0) {
                    "${syncSummary.failedCount} failed, ${syncSummary.pendingCount} queued in offline outbox"
                } else {
                    "${syncSummary.pendingCount} local record(s) awaiting cloud sync"
                },
                badgeText = if (syncSummary.failedCount > 0) "${syncSummary.failedCount} failed" else "${syncSummary.pendingCount} queued",
                priority = 1,
                target = DashboardActionTarget.DATA_HEALTH,
                isUrgent = syncSummary.failedCount > 0
            )
        )
    }
    if (unverifiedUpiCount > 0) {
        tasks.add(
            DailyActionTask(
                id = "task_upi",
                title = "Review UPI payment alerts",
                subtitle = "$unverifiedUpiCount notification alert(s) pending manual verification (not bank-verified)",
                badgeText = "$unverifiedUpiCount unverified",
                priority = 2,
                target = DashboardActionTarget.UPI_ALERTS,
                isUrgent = true
            )
        )
    }
    if (needsCashClosing) {
        tasks.add(
            DailyActionTask(
                id = "task_cash_close",
                title = "Complete cash closing",
                subtitle = if (hasOpenShift) "Open register shift needs closing count" else "Cash sales recorded today (${formatInr(todayAcc.cashBillCollections)})",
                badgeText = if (hasOpenShift) "Shift open" else "Pending",
                priority = 3,
                target = DashboardActionTarget.CASH_CLOSING,
                isUrgent = hasOpenShift
            )
        )
    }
    if (expiredProducts.isNotEmpty() || expiredBatches.isNotEmpty() || expiringSoon15d.isNotEmpty()) {
        val expiredTotal = expiredProducts.size + expiredBatches.size
        tasks.add(
            DailyActionTask(
                id = "task_expiry",
                title = "Review expiry alerts",
                subtitle = buildString {
                    if (expiredTotal > 0) append("$expiredTotal expired")
                    if (expiredTotal > 0 && expiringSoon15d.isNotEmpty()) append(" • ")
                    if (expiringSoon15d.isNotEmpty()) append("${expiringSoon15d.size} expiring in ≤${SmartDashboardRules.EXPIRY_WARNING_DAYS}d")
                },
                badgeText = "${expiredProducts.size + expiringSoon15d.size} items",
                priority = 4,
                target = if (expiredProducts.isNotEmpty()) DashboardActionTarget.INVENTORY_EXPIRED else DashboardActionTarget.INVENTORY_EXPIRING_15,
                isUrgent = expiredTotal > 0
            )
        )
    }
    if (outOfStock.isNotEmpty() || lowStockOnly.isNotEmpty()) {
        tasks.add(
            DailyActionTask(
                id = "task_stock",
                title = "Check low-stock products",
                subtitle = "${outOfStock.size} out of stock • ${lowStockOnly.size} at or below min level",
                badgeText = "${outOfStock.size + lowStockOnly.size} SKUs",
                priority = 5,
                target = if (outOfStock.isNotEmpty()) DashboardActionTarget.INVENTORY_OUT_OF_STOCK else DashboardActionTarget.INVENTORY_LOW,
                isUrgent = outOfStock.isNotEmpty()
            )
        )
    }
    if (customersWithDues.isNotEmpty()) {
        tasks.add(
            DailyActionTask(
                id = "task_dues",
                title = "Follow up customer dues",
                subtitle = "${customersWithDues.size} customer(s) owe ${formatInr(outstandingCustomerDues)}",
                badgeText = formatInr(outstandingCustomerDues, showDecimals = false),
                priority = 6,
                target = DashboardActionTarget.KHATA_CUSTOMERS,
                isUrgent = false
            )
        )
    }
    if (reorderCandidates.isNotEmpty()) {
        val estCost = roundTwo(reorderCandidates.sumOf { it.estimatedCost })
        tasks.add(
            DailyActionTask(
                id = "task_reorder",
                title = "Review purchase suggestions",
                subtitle = if (estCost > 0.01) {
                    "${reorderCandidates.size} product(s) suggested (~${formatInr(estCost, showDecimals = false)})"
                } else {
                    "${reorderCandidates.size} product(s) suggested for reorder"
                },
                badgeText = "${reorderCandidates.size} PO lines",
                priority = 7,
                target = DashboardActionTarget.REORDER_PO,
                isUrgent = false
            )
        )
    }

    // Business Alerts (ONLY when supported by actual data, each with explicit "whyAppeared")
    val alerts = mutableListOf<BusinessAlert>()

    if (syncSummary.failedCount > 0 || syncSummary.pendingCount > 0 || isOffline) {
        val severity = if (syncSummary.failedCount > 0) BusinessAlertSeverity.CRITICAL else BusinessAlertSeverity.INFO
        val why = when {
            syncSummary.failedCount > 0 ->
                "${syncSummary.failedCount} mutation(s) failed remote sync in pending_sync_mutations${if (syncSummary.lastSyncError.isNotBlank()) ": ${syncSummary.lastSyncError}" else "."}"
            isOffline && syncSummary.pendingCount > 0 ->
                "Device is offline and ${syncSummary.pendingCount} local change(s) are safely queued awaiting reconnection."
            isOffline ->
                "Device appears offline. Dashboard is showing cached local records only."
            else ->
                "${syncSummary.pendingCount} local change(s) are queued and have not been confirmed synced yet."
        }
        alerts.add(
            BusinessAlert(
                id = "alert_sync",
                title = if (syncSummary.failedCount > 0) "Sync failures detected" else if (isOffline) "Offline mode active" else "Pending cloud sync",
                whyAppeared = why,
                metricText = "${syncSummary.failedCount} failed • ${syncSummary.pendingCount} queued",
                severity = severity,
                category = BusinessAlertCategory.SYNC,
                target = DashboardActionTarget.DATA_HEALTH
            )
        )
    }

    // Unusual sales swing (>= 30% vs yesterday baseline)
    val dayDeltaPct = performance.todayVsYesterday.salesDeltaPercent
    if (performance.todayVsYesterday.hasPreviousBaseline && dayDeltaPct != null &&
        abs(dayDeltaPct) >= SmartDashboardRules.SALES_SWING_ALERT_RATIO * 100.0
    ) {
        val isDrop = dayDeltaPct < 0
        alerts.add(
            BusinessAlert(
                id = "alert_sales_swing",
                title = if (isDrop) "Unusual sales drop today" else "Strong sales surge today",
                whyAppeared = "Today's net sales (${formatInr(todayAcc.netSales)}) changed by ${if (dayDeltaPct > 0) "+" else ""}${dayDeltaPct.toInt()}% vs yesterday's baseline (${formatInr(yesterdayAcc.netSales)}), crossing the ±30% threshold.",
                metricText = "${if (dayDeltaPct > 0) "+" else ""}${dayDeltaPct.toInt()}%",
                severity = if (isDrop) BusinessAlertSeverity.WARNING else BusinessAlertSeverity.INFO,
                category = BusinessAlertCategory.SALES,
                target = DashboardActionTarget.PROFIT_REPORTS
            )
        )
    }

    // Unusually high expenses (>= 1.5x recent daily baseline)
    if (expenseDaysWithData >= 2 && avgExpenseBaseline > 0.01 &&
        todayAcc.expenses >= avgExpenseBaseline * SmartDashboardRules.EXPENSE_SPIKE_MULTIPLIER &&
        todayAcc.expenses >= SmartDashboardRules.HIGH_EXPENSE_MIN_AMOUNT
    ) {
        val ratio = roundTwo(todayAcc.expenses / avgExpenseBaseline)
        alerts.add(
            BusinessAlert(
                id = "alert_expense_spike",
                title = "Unusually high expenses today",
                whyAppeared = "Today's expenses (${formatInr(todayAcc.expenses)}) are ${ratio}× your recent daily average (${formatInr(avgExpenseBaseline)} across $expenseDaysWithData active day(s)), exceeding the 1.5× threshold.",
                metricText = "${ratio}× avg",
                severity = BusinessAlertSeverity.WARNING,
                category = BusinessAlertCategory.EXPENSE,
                target = DashboardActionTarget.PROFIT_REPORTS
            )
        )
    }

    if (expiredProducts.isNotEmpty() || expiredBatches.isNotEmpty()) {
        alerts.add(
            BusinessAlert(
                id = "alert_expired",
                title = "Expired stock on shelf",
                whyAppeared = "${expiredProducts.size} product(s) and ${expiredBatches.size} batch(es) have expiry dates earlier than $todayIso (IST) with positive remaining stock.",
                metricText = "${expiredProducts.size + expiredBatches.size} expired",
                severity = BusinessAlertSeverity.CRITICAL,
                category = BusinessAlertCategory.EXPIRY,
                target = DashboardActionTarget.INVENTORY_EXPIRED
            )
        )
    } else if (expiringSoon15d.isNotEmpty()) {
        alerts.add(
            BusinessAlert(
                id = "alert_expiring_15",
                title = "Stock nearing expiry",
                whyAppeared = "${expiringSoon15d.size} stocked product(s) expire between $todayIso and $expiry15Iso (within ${SmartDashboardRules.EXPIRY_WARNING_DAYS} days).",
                metricText = "${expiringSoon15d.size} expiring",
                severity = BusinessAlertSeverity.WARNING,
                category = BusinessAlertCategory.EXPIRY,
                target = DashboardActionTarget.INVENTORY_EXPIRING_15
            )
        )
    }

    if (outOfStock.isNotEmpty() || lowStockOnly.isNotEmpty()) {
        alerts.add(
            BusinessAlert(
                id = "alert_low_stock",
                title = if (outOfStock.isNotEmpty()) "Out-of-stock risk" else "Low-stock risk",
                whyAppeared = "${outOfStock.size} product(s) have 0 remaining stock and ${lowStockOnly.size} product(s) are at or below their configured minimum stock level.",
                metricText = "${outOfStock.size} out • ${lowStockOnly.size} low",
                severity = if (outOfStock.isNotEmpty()) BusinessAlertSeverity.CRITICAL else BusinessAlertSeverity.WARNING,
                category = BusinessAlertCategory.INVENTORY,
                target = if (outOfStock.isNotEmpty()) DashboardActionTarget.INVENTORY_OUT_OF_STOCK else DashboardActionTarget.INVENTORY_LOW
            )
        )
    }

    if (unverifiedUpiCount > 0 || outstandingCustomerDues > 0.01 || totalSupplierDue > 0.01) {
        val parts = mutableListOf<String>()
        if (unverifiedUpiCount > 0) parts.add("$unverifiedUpiCount unverified UPI notification(s)")
        if (outstandingCustomerDues > 0.01) parts.add("${formatInr(outstandingCustomerDues)} customer dues")
        if (totalSupplierDue > 0.01) parts.add("${formatInr(totalSupplierDue)} supplier dues")
        alerts.add(
            BusinessAlert(
                id = "alert_payments",
                title = "Pending payments to review",
                whyAppeared = "Open balances/reviews detected: ${parts.joinToString(", ")}. Detected UPI alerts are not bank-verified.",
                metricText = if (unverifiedUpiCount > 0) "$unverifiedUpiCount UPI" else formatInr(outstandingCustomerDues + totalSupplierDue, showDecimals = false),
                severity = if (unverifiedUpiCount > 0) BusinessAlertSeverity.WARNING else BusinessAlertSeverity.INFO,
                category = BusinessAlertCategory.PAYMENTS,
                target = if (unverifiedUpiCount > 0) DashboardActionTarget.UPI_ALERTS else DashboardActionTarget.KHATA_CUSTOMERS
            )
        )
    }

    val isEmptyShop = products.isEmpty() && bills.isEmpty() && customers.isEmpty() && expenses.isEmpty()

    val baseSnapshot = SmartDashboardSnapshot(
        isLoading = isLoading,
        isOffline = isOffline,
        errorMessage = errorMessage,
        isEmptyShop = isEmptyShop,
        selectedRange = selectedRange,
        businessDateIso = todayIso,
        businessDateDisplay = todayDisplay,
        timezoneId = SmartDashboardRules.BUSINESS_TIMEZONE_ID,
        todaySummary = todaySummary,
        performance = performance,
        inventory = inventoryOverview,
        people = peopleOverview,
        actionTasks = tasks.sortedBy { it.priority },
        alerts = alerts.sortedBy {
            when (it.severity) {
                BusinessAlertSeverity.CRITICAL -> 0
                BusinessAlertSeverity.WARNING -> 1
                BusinessAlertSeverity.INFO -> 2
            }
        },
        syncSummary = syncSummary,
        unverifiedUpiCount = unverifiedUpiCount
    )

    val sinchanAnswers = SinchanQuestionId.entries.associateWith { qId ->
        answerSinchanQuestion(qId, baseSnapshot)
    }
    return baseSnapshot.copy(sinchanAnswers = sinchanAnswers)
}

fun answerSinchanQuestion(
    questionId: SinchanQuestionId,
    snapshot: SmartDashboardSnapshot
): SinchanDashboardAnswer {
    val t = snapshot.todaySummary
    val perf = snapshot.performance.todayVsYesterday
    val inv = snapshot.inventory
    val ppl = snapshot.people

    return when (questionId) {
        SinchanQuestionId.PERFORMANCE -> {
            if (t.billCount == 0 && t.totalCollections <= 0.01 && t.todayExpenses <= 0.01) {
                SinchanDashboardAnswer(
                    questionId = questionId,
                    questionText = questionId.fullQuestion,
                    answerText = "No sales, collections, or expenses have been recorded yet for ${t.dateLabel}.",
                    basisText = "Basis: 0 active bills, 0 expenses on ${snapshot.businessDateIso} (${snapshot.timezoneId}). Rule-based local summary.",
                    hasData = false
                )
            } else {
                val profitPart = if (t.hasReliableCostData && t.grossProfit != null) {
                    "Gross profit is ${formatInr(t.grossProfit)}."
                } else {
                    "Gross profit is unavailable because ${t.missingCostBillCount} bill(s) lack complete purchase-cost data."
                }
                SinchanDashboardAnswer(
                    questionId = questionId,
                    questionText = questionId.fullQuestion,
                    answerText = "Today's net sales are ${formatInr(t.netSales)} across ${t.billCount} bill(s). You collected ${formatInr(t.totalCollections)} (Cash ${formatInr(t.totalCashCollections)}, UPI ${formatInr(t.totalUpiCollections)}), issued ${formatInr(t.creditSales)} in credit, and logged ${formatInr(t.todayExpenses)} in expenses. $profitPart",
                    basisText = "Basis: ${t.billCount} active bill(s), ${t.returnedBillCount} returned, split bills=${t.splitBillCount}, date=${snapshot.businessDateIso} (${snapshot.timezoneId}). Rule-based.",
                    hasData = true
                )
            }
        }

        SinchanQuestionId.ATTENTION -> {
            if (snapshot.actionTasks.isEmpty() && snapshot.alerts.isEmpty()) {
                SinchanDashboardAnswer(
                    questionId = questionId,
                    questionText = questionId.fullQuestion,
                    answerText = "Everything looks clear right now — no pending syncs, unverified UPI alerts, expiry risks, or low-stock warnings.",
                    basisText = "Basis: ${inv.totalProducts} products, ${t.pendingSyncCount + t.failedSyncCount} pending/failed sync records, ${snapshot.unverifiedUpiCount} UPI alerts.",
                    hasData = true
                )
            } else {
                val topItems = snapshot.actionTasks.take(3).joinToString("; ") { "${it.title} (${it.badgeText})" }
                SinchanDashboardAnswer(
                    questionId = questionId,
                    questionText = questionId.fullQuestion,
                    answerText = "Top priorities: $topItems.",
                    basisText = "Basis: ${snapshot.actionTasks.size} action item(s) and ${snapshot.alerts.size} active alert(s) derived from local records on ${snapshot.businessDateIso}.",
                    hasData = true
                )
            }
        }

        SinchanQuestionId.RESTOCK -> {
            if (inv.topReorderSuggestions.isEmpty()) {
                SinchanDashboardAnswer(
                    questionId = questionId,
                    questionText = questionId.fullQuestion,
                    answerText = if (inv.totalProducts == 0) {
                        "Your catalog is empty, so there are no restock suggestions yet."
                    } else {
                        "All ${inv.totalProducts} tracked products are currently above their minimum stock threshold."
                    },
                    basisText = "Basis: ${inv.totalProducts} product(s), 0 at or below min stock. Dead-stock window=${SmartDashboardRules.DEAD_STOCK_DAYS}d.",
                    hasData = inv.totalProducts > 0
                )
            } else {
                val listText = inv.topReorderSuggestions.take(4).joinToString(", ") {
                    "${it.product.name} (stock ${formatQty(it.product.stockQty)}, suggest ${formatQty(it.suggestedQty)} ${it.product.unit})"
                }
                SinchanDashboardAnswer(
                    questionId = questionId,
                    questionText = questionId.fullQuestion,
                    answerText = "${inv.reorderSuggestionCount} product(s) need restocking (${inv.outOfStockCount} out of stock, ${inv.lowStockCount} low). Start with: $listText.",
                    basisText = "Basis: Min-stock rules + 30-day sales velocity across ${inv.totalProducts} product(s). Rule-based.",
                    hasData = true
                )
            }
        }

        SinchanQuestionId.OUTSTANDING -> {
            SinchanDashboardAnswer(
                questionId = questionId,
                questionText = questionId.fullQuestion,
                answerText = "Customers owe ${formatInr(ppl.pendingCustomerDues)} across ${ppl.customersWithDuesCount} account(s). You owe ${formatInr(ppl.totalSupplierOutstanding)} to ${ppl.suppliersWithDuesCount} supplier(s)." +
                    if (snapshot.unverifiedUpiCount > 0) " Also, ${snapshot.unverifiedUpiCount} UPI notification alert(s) remain unverified." else "",
                basisText = "Basis: ${ppl.totalCustomers} customer(s), ${ppl.totalSuppliers} supplier(s), ${snapshot.unverifiedUpiCount} pending UPI alerts (not bank-verified).",
                hasData = ppl.totalCustomers > 0 || ppl.totalSuppliers > 0
            )
        }

        SinchanQuestionId.YESTERDAY_DIFF -> {
            if (!perf.hasPreviousBaseline) {
                SinchanDashboardAnswer(
                    questionId = questionId,
                    questionText = questionId.fullQuestion,
                    answerText = "Yesterday (${perf.previousRangeLabel}) has no recorded sales or collections, so a percentage comparison is unavailable.",
                    basisText = "Basis: Today=${formatInr(perf.currentSales)} (${perf.currentBills} bills) vs Yesterday=₹0 (0 bills) in ${snapshot.timezoneId}.",
                    hasData = false
                )
            } else {
                val salesDelta = perf.salesDeltaPercent?.let { "${if (it > 0) "+" else ""}${it.toInt()}%" } ?: "unavailable"
                val collDelta = perf.collectionsDeltaPercent?.let { "${if (it > 0) "+" else ""}${it.toInt()}%" } ?: "unavailable"
                val billDelta = perf.currentBills - perf.previousBills
                SinchanDashboardAnswer(
                    questionId = questionId,
                    questionText = questionId.fullQuestion,
                    answerText = "Compared with yesterday (${perf.previousRangeLabel}): sales are ${formatInr(perf.currentSales)} vs ${formatInr(perf.previousSales)} ($salesDelta), bills changed by ${if (billDelta >= 0) "+" else ""}$billDelta (${perf.currentBills} vs ${perf.previousBills}), and collections changed by $collDelta.",
                    basisText = "Basis: IST day boundaries ${perf.currentRangeLabel} vs ${perf.previousRangeLabel}. Rule-based local comparison.",
                    hasData = true
                )
            }
        }
    }
}
