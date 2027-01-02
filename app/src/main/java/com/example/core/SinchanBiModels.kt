package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.DetectedUpiPayment
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.LoyaltyEvent
import com.example.data.LoyaltySettings
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.RefundRecord
import com.example.data.SplitPaymentRecord
import com.example.data.StaffShiftRecord
import com.example.data.StockBatch
import com.example.data.StockMovement
import com.example.data.Supplier
import com.example.data.SupplierPayment
import com.example.data.UdhaarDisputeEntity
import com.example.data.VerifiedUdhaarRecordEntity

object SinchanBiRules {
    const val LOW_MARGIN_PERCENT = 5.0
    const val SALES_DECLINE_ALERT_PERCENT = 25.0
    const val EXPENSE_SPIKE_MULTIPLIER = 1.5
    const val EXPENSE_SPIKE_MIN_AMOUNT = 50.0
    const val DEAD_STOCK_DAYS = SmartDashboardRules.DEAD_STOCK_DAYS
    const val EXPIRY_WARNING_DAYS = SmartDashboardRules.EXPIRY_WARNING_DAYS
    const val MAX_CHAT_MESSAGES = 120
    const val MAX_STORED_INSIGHTS = 150
}

enum class BiLanguage(val label: String, val ttsLocaleTag: String) {
    HINGLISH("Hinglish", "en-IN"),
    HINDI("हिन्दी", "hi-IN"),
    ENGLISH("English", "en-IN")
}

enum class BiDateRange(val label: String, val shortLabel: String) {
    TODAY("Today", "Today"),
    YESTERDAY("Yesterday", "Yesterday"),
    WEEK_7D("Last 7 Days", "7 Days"),
    MONTH_30D("Last 30 Days", "30 Days"),
    ALL_TIME("All Recorded", "All")
}

enum class BiEvidenceKind(val label: String) {
    ACTUAL_FACT("Actual Fact"),
    CALCULATED_METRIC("Calculated Metric"),
    ESTIMATED_TREND("Estimated Trend"),
    RECOMMENDATION("Recommendation"),
    UNAVAILABLE_DATA("Unavailable Data")
}

enum class BiConfidenceLevel(val label: String) {
    HIGH("High (complete records)"),
    MEDIUM("Medium (partial records)"),
    LOW("Low (missing cost/baseline)")
}

enum class BiInsightSeverity(val label: String) {
    CRITICAL("Critical"),
    WARNING("Warning"),
    INFO("Info")
}

enum class BiInsightCategory {
    SALES_DECLINE,
    EXPENSE_SPIKE,
    LOW_MARGIN,
    BELOW_COST,
    STOCKOUT_RISK,
    DEAD_STOCK,
    EXPIRY_RISK,
    CUSTOMER_DUES,
    SUPPLIER_DUES,
    MISSING_COST_DATA,
    SYNC_ISSUE
}

enum class BiInsightStatus { ACTIVE, REVIEWED, DISMISSED }

enum class BiQueryIntent {
    TODAY_SALES,
    COLLECTIONS,
    PROFIT_MARGIN,
    PERIOD_PERFORMANCE,
    PERIOD_COMPARISON,
    BEST_SELLERS,
    DECLINING_PRODUCTS,
    DEAD_STOCK,
    REORDER_LOW_STOCK,
    EXPIRY_CHECK,
    CUSTOMER_UDHAAR,
    CUSTOMER_DETAIL,
    LOYALTY_SUMMARY,
    SUPPLIER_DUES,
    SUPPLIER_DETAIL,
    EXPENSE_ANALYSIS,
    TOP_PROBLEM,
    DAILY_PRIORITIES,
    PRODUCT_DETAIL,
    TRANSACTION_LOOKUP,
    SYNC_STATUS,
    ACTION_DRAFT_PO,
    ACTION_ADD_STOCK,
    INVENTORY_FORECAST_REORDER,
    INCREASING_DEMAND,
    BEST_SUPPLIER_PRICE,
    STOCK_DISCREPANCY,
    EXPIRY_BEFORE_SELL,
    INVENTORY_HEALTH,
    CUSTOMER_REGULAR,
    CUSTOMER_INACTIVE_LONG,
    CUSTOMER_REPEAT,
    CUSTOMER_PREFERENCES,
    CUSTOMER_NEW_THIS_MONTH,
    CUSTOMER_DECLINING_FREQ,
    CUSTOMER_FOLLOW_UP,
    VERIFIED_UDHAAR_SUMMARY,
    UNVERIFIED_CREDIT_BILLS,
    PENDING_UDHAAR_ACK,
    TODAY_VERIFIED_UDHAAR,
    DISPUTED_UDHAAR,
    UDHAAR_ORIGINAL_RECEIPT,
    PARTIAL_PAYMENT_CUSTOMERS,
    CLARIFICATION_NEEDED,
    UNKNOWN
}

enum class BiActionTarget {
    INVENTORY_ALL,
    INVENTORY_LOW,
    INVENTORY_OUT_OF_STOCK,
    INVENTORY_EXPIRING_15,
    INVENTORY_EXPIRED,
    INVENTORY_DEAD_STOCK,
    KHATA_CUSTOMERS,
    KHATA_SUPPLIERS,
    UPI_ALERTS,
    CASH_CLOSING,
    PROFIT_REPORTS,
    DATA_HEALTH,
    LOYALTY,
    POS_BILLING,
    DRAFT_REORDER_PO,
    INVENTORY_INTELLIGENCE,
    CUSTOMER_INTELLIGENCE,
    VERIFIED_UDHAAR
}

/**
 * Confirmation-gated action preview for any operation that modifies stock, POs, or bills.
 * Sinchan NEVER executes these automatically.
 */
data class BiActionPreview(
    val id: String,
    val title: String,
    val description: String,
    val impactSummary: String,
    val kind: BiActionPreviewKind,
    val productId: String = "",
    val productName: String = "",
    val qty: Double = 0.0,
    val unit: String = "",
    val supplierId: String = "",
    val supplierName: String = "",
    val estimatedCost: Double = 0.0,
    val poLines: List<com.example.data.PoLineParsed> = emptyList()
)

enum class BiActionPreviewKind {
    DRAFT_REORDER_PO,
    ADD_STOCK
}

data class BiQueryCandidate(
    val label: String,
    val resolvedQuery: String,
    val entityType: String,
    val entityId: String
)

data class SinchanBiParsedQuery(
    val rawText: String,
    val normalizedText: String,
    val detectedLanguage: BiLanguage,
    val intent: BiQueryIntent,
    val dateRange: BiDateRange,
    val explicitDateRange: Boolean,
    val matchedProduct: Product? = null,
    val ambiguousProducts: List<Product> = emptyList(),
    val matchedCustomer: Customer? = null,
    val ambiguousCustomers: List<Customer> = emptyList(),
    val matchedSupplier: Supplier? = null,
    val ambiguousSuppliers: List<Supplier> = emptyList(),
    val qtyHint: Double? = null,
    val clarificationPrompt: String = "",
    val candidates: List<BiQueryCandidate> = emptyList()
) {
    val isAmbiguous: Boolean
        get() = intent == BiQueryIntent.CLARIFICATION_NEEDED ||
            ambiguousProducts.size > 1 ||
            ambiguousCustomers.size > 1 ||
            ambiguousSuppliers.size > 1
}

data class BiAnswerBlock(
    val kind: BiEvidenceKind,
    val title: String,
    val body: String
)

data class BiNavigationLink(
    val label: String,
    val target: BiActionTarget
)

data class BiChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val language: BiLanguage = BiLanguage.HINGLISH,
    val timestampMillis: Long = System.currentTimeMillis(),
    val intent: BiQueryIntent? = null,
    val dateRange: BiDateRange? = null,
    val blocks: List<BiAnswerBlock> = emptyList(),
    val calculationBasis: String = "",
    val sourceFreshness: String = "",
    val references: List<String> = emptyList(),
    val followUps: List<String> = emptyList(),
    val links: List<BiNavigationLink> = emptyList(),
    val candidates: List<BiQueryCandidate> = emptyList(),
    val actionPreview: BiActionPreview? = null,
    val ttsSummary: String = ""
)

data class BiRecommendation(
    val id: String,
    val priority: Int,
    val title: String,
    val whatIsHappening: String,
    val whyItHappened: String,
    val supportingRecords: List<String>,
    val suggestedAction: String,
    val riskIfIgnored: String,
    val confidence: BiConfidenceLevel,
    val actionTarget: BiActionTarget,
    val actionLabel: String,
    val isSuggestionOnly: Boolean = true,
    val actionPreview: BiActionPreview? = null
)

data class BiInsight(
    val id: String,
    val fingerprint: String,
    val category: BiInsightCategory,
    val severity: BiInsightSeverity,
    val title: String,
    val summary: String,
    val supportingEvidence: String,
    val generatedAtMillis: Long,
    val businessDateIso: String,
    val status: BiInsightStatus = BiInsightStatus.ACTIVE,
    val actionTarget: BiActionTarget,
    val actionLabel: String
)

// Deep analysis domain models
data class BiProductSaleStat(
    val productId: String,
    val productName: String,
    val qtySold: Double,
    val revenue: Double,
    val revenueSharePercent: Double,
    val grossProfit: Double?,
    val marginPercent: Double?,
    val hasReliableCost: Boolean
)

data class BiProductChangeStat(
    val productId: String,
    val productName: String,
    val currentRevenue: Double,
    val previousRevenue: Double,
    val currentQty: Double,
    val previousQty: Double,
    val deltaPercent: Double?
)

data class BiSalesIntelligence(
    val totalSales: Double = 0.0,
    val totalCollections: Double = 0.0,
    val creditSales: Double = 0.0,
    val billCount: Int = 0,
    val averageBillValue: Double = 0.0,
    val returnsAndRefunds: Double = 0.0,
    val bestSellers: List<BiProductSaleStat> = emptyList(),
    val decliningProducts: List<BiProductChangeStat> = emptyList(),
    val demandSpikes: List<BiProductChangeStat> = emptyList(),
    val topProductConcentrationPercent: Double = 0.0
)

data class BiProfitIntelligence(
    val grossProfit: Double? = null,
    val netProfitAfterExpenses: Double? = null,
    val hasReliableOverallCost: Boolean = false,
    val missingCostBillCount: Int = 0,
    val totalActiveBillCount: Int = 0,
    val totalDiscountImpact: Double = 0.0,
    val lowMarginProducts: List<BiProductSaleStat> = emptyList(),
    val belowCostProducts: List<Product> = emptyList(),
    val priceIncreaseAlerts: List<String> = emptyList()
)

data class BiInventoryIntelligence(
    val totalSkus: Int = 0,
    val lowStockCount: Int = 0,
    val outOfStockCount: Int = 0,
    val deadStock30d: List<Product> = emptyList(),
    val expiring15d: List<Product> = emptyList(),
    val expiredProducts: List<Product> = emptyList(),
    val expiredBatches: List<StockBatch> = emptyList(),
    val movementInQty30d: Double = 0.0,
    val movementOutQty30d: Double = 0.0,
    val stockCostValue: Double? = null,
    val missingCostProductCount: Int = 0
)

data class BiCustomerInsightRow(
    val customer: Customer,
    val billCount: Int,
    val recentSpend30d: Double,
    val priorSpend30d: Double,
    val isRepeatBuyer: Boolean,
    val isDecliningActivity: Boolean
)

data class BiCustomerIntelligence(
    val totalCustomers: Int = 0,
    val activeCustomers30d: Int = 0,
    val repeatCustomersCount: Int = 0,
    val totalPendingDues: Double = 0.0,
    val customersWithDues: List<Customer> = emptyList(),
    val decliningCustomers: List<BiCustomerInsightRow> = emptyList(),
    val recentRepaymentsCount: Int = 0,
    val recentRepaymentsTotal: Double = 0.0,
    val loyaltyMembersCount: Int = 0,
    val totalLoyaltyPoints: Int = 0
)

data class BiSupplierInsightRow(
    val supplier: Supplier,
    val poCount: Int,
    val totalPurchased: Double,
    val concentrationPercent: Double
)

data class BiSupplierPriceComparison(
    val productName: String,
    val lowestSupplier: String,
    val lowestPrice: Double,
    val highestSupplier: String,
    val highestPrice: Double,
    val spreadPercent: Double
)

data class BiSupplierIntelligence(
    val totalSuppliers: Int = 0,
    val totalOutstanding: Double = 0.0,
    val pendingSuppliers: List<Supplier> = emptyList(),
    val supplierRows: List<BiSupplierInsightRow> = emptyList(),
    val priceComparisons: List<BiSupplierPriceComparison> = emptyList(),
    val priceIncreaseCount: Int = 0
)

data class BiExpenseIntelligence(
    val todayExpenses: Double = 0.0,
    val weekExpenses: Double = 0.0,
    val monthExpenses: Double = 0.0,
    val prevMonthExpenses: Double = 0.0,
    val avgDailyBaseline: Double = 0.0,
    val baselineActiveDays: Int = 0,
    val isSpikeDetected: Boolean = false,
    val categoryTotals30d: Map<String, Double> = emptyMap(),
    val expenseToProfitRatioPercent: Double? = null
)

data class BiDeepAnalysisReport(
    val generatedAtMillis: Long = System.currentTimeMillis(),
    val businessDateIso: String = "",
    val salesToday: BiSalesIntelligence = BiSalesIntelligence(),
    val sales7d: BiSalesIntelligence = BiSalesIntelligence(),
    val sales30d: BiSalesIntelligence = BiSalesIntelligence(),
    val profitToday: BiProfitIntelligence = BiProfitIntelligence(),
    val profit30d: BiProfitIntelligence = BiProfitIntelligence(),
    val inventory: BiInventoryIntelligence = BiInventoryIntelligence(),
    val customers: BiCustomerIntelligence = BiCustomerIntelligence(),
    val suppliers: BiSupplierIntelligence = BiSupplierIntelligence(),
    val expenses: BiExpenseIntelligence = BiExpenseIntelligence(),
    val recommendations: List<BiRecommendation> = emptyList(),
    val generatedInsights: List<BiInsight> = emptyList(),
    val inventoryIntelligence: InventoryIntelligenceReport = InventoryIntelligenceReport(),
    val customerIntelligence: CustomerIntelligenceReport = CustomerIntelligenceReport()
)

data class BiBusinessContext(
    val products: List<Product> = emptyList(),
    val bills: List<Bill> = emptyList(),
    val customers: List<Customer> = emptyList(),
    val ledger: List<LedgerEntry> = emptyList(),
    val suppliers: List<Supplier> = emptyList(),
    val purchaseOrders: List<PurchaseOrder> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val batches: List<StockBatch> = emptyList(),
    val movements: List<StockMovement> = emptyList(),
    val refunds: List<RefundRecord> = emptyList(),
    val supplierPayments: List<SupplierPayment> = emptyList(),
    val splitPayments: List<SplitPaymentRecord> = emptyList(),
    val staffShifts: List<StaffShiftRecord> = emptyList(),
    val detectedUpiPayments: List<DetectedUpiPayment> = emptyList(),
    val customerTransactions: List<CustomerTransactionRecord> = emptyList(),
    val loyaltyEvents: List<LoyaltyEvent> = emptyList(),
    val loyaltySettings: LoyaltySettings = LoyaltySettings(),
    val syncSummary: OfflineSyncSummary = OfflineSyncSummary(),
    val dashboardSnapshot: SmartDashboardSnapshot = SmartDashboardSnapshot(),
    val inventoryIntelPrefs: InventoryIntelPreferences = InventoryIntelPreferences(),
    val customerIntelPrefs: CustomerIntelPreferences = CustomerIntelPreferences(),
    val customerIntelDateRange: CustomerIntelDateRange = CustomerIntelDateRange.LAST_30D,
    val customerIntelCustomStartIso: String = "",
    val customerIntelCustomEndIso: String = "",
    val isOffline: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val nowMs: Long = System.currentTimeMillis(),
    val verifiedUdhaarRecords: List<VerifiedUdhaarRecordEntity> = emptyList(),
    val udhaarDisputes: List<UdhaarDisputeEntity> = emptyList()
) {
    val freshnessLabel: String
        get() = when {
            isOffline && syncSummary.hasPendingWork ->
                "Offline • ${syncSummary.pendingCount + syncSummary.failedCount} pending sync"
            isOffline -> "Offline • cached local data"
            syncSummary.failedCount > 0 ->
                "${syncSummary.failedCount} sync failed • local records shown"
            syncSummary.pendingCount > 0 ->
                "${syncSummary.pendingCount} queued sync • local records shown"
            else -> "Synced • Local data (${dashboardSnapshot.businessDateDisplay.ifBlank { "IST" }})"
        }
}

data class SinchanBiUiState(
    val isLoading: Boolean = true,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    val freshnessLabel: String = "Local data",
    val businessDateIso: String = "",
    val report: BiDeepAnalysisReport = BiDeepAnalysisReport(),
    val chatMessages: List<BiChatMessage> = emptyList(),
    val insights: List<BiInsight> = emptyList(),
    val activeInsightCount: Int = 0,
    val selectedDateRange: BiDateRange = BiDateRange.TODAY,
    val ttsEnabled: Boolean = false,
    val suggestedQuestions: List<String> = emptyList(),
    val pendingSyncCount: Int = 0,
    val failedSyncCount: Int = 0
)
