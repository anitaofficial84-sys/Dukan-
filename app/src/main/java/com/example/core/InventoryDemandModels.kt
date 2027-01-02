package com.example.core

import com.example.data.PoLineParsed
import com.example.data.Product

object InventoryDemandRules {
    const val ONE_DAY_MS = 86_400_000L
    const val DEFAULT_LEAD_TIME_DAYS = 2
    const val DEFAULT_REVIEW_PERIOD_DAYS = 7
    const val SAFETY_STOCK_DAYS = 1.5
    const val MIN_HISTORY_DAYS_FOR_SMA = 5
    const val MIN_SALE_EVENTS_FOR_FORECAST = 2
    const val MIN_DAYS_FOR_WMA = 14
    const val MIN_DAYS_FOR_SES = 28
    const val MIN_DAYS_FOR_DOW = 28
    const val MIN_DAYS_FOR_WEEKEND_PATTERN = 21
    const val MIN_DAYS_FOR_MONTH_PATTERN = 45
    const val SES_ALPHA = 0.35
    const val TREND_CHANGE_THRESHOLD_PERCENT = 20.0
    const val SEASONAL_UPLIFT_PERCENT = 25.0
    const val DISCREPANCY_TOLERANCE = 0.01
    const val DISCONTINUED_IDLE_DAYS = 90
    const val EXCESS_STOCK_DAYS_COVER = 90.0
}

enum class ForecastMethod(val label: String) {
    SIMPLE_MOVING_AVERAGE("Simple Moving Average"),
    WEIGHTED_MOVING_AVERAGE("Weighted Moving Average"),
    EXPONENTIAL_SMOOTHING("Exponential Smoothing"),
    DOW_ADJUSTED_SMOOTHING("Day-of-Week Adjusted Smoothing"),
    INSUFFICIENT_DATA("Insufficient Data")
}

enum class ForecastConfidence(val label: String) {
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low"),
    INSUFFICIENT("Insufficient")
}

enum class DemandTrendStatus(val label: String) {
    INCREASING("Increasing"),
    STABLE("Stable"),
    DECLINING("Declining"),
    NEW_PRODUCT("New Product"),
    DISCONTINUED_CANDIDATE("Possible Discontinued"),
    ZERO_STOCK_PAUSED("Paused (Out of Stock)"),
    NO_SALES("No Sales Recorded")
}

enum class SeasonalPatternKind(val label: String) {
    WEEKEND_SURGE("Weekend Surge"),
    MONTH_START_SURGE("Month-Start Surge"),
    MONTH_END_SURGE("Month-End Surge"),
    FESTIVAL_WINDOW("Historical Festival Uplift")
}

data class InventoryIntelPreferences(
    val defaultLeadTimeDays: Int = InventoryDemandRules.DEFAULT_LEAD_TIME_DAYS,
    val reviewPeriodDays: Int = InventoryDemandRules.DEFAULT_REVIEW_PERIOD_DAYS
) {
    fun normalized(): InventoryIntelPreferences = copy(
        defaultLeadTimeDays = defaultLeadTimeDays.coerceIn(0, 60),
        reviewPeriodDays = reviewPeriodDays.coerceIn(1, 60)
    )
}

data class ProductDemandMetrics(
    val product: Product,
    val unitsToday: Double = 0.0,
    val units7d: Double = 0.0,
    val unitsPrev7d: Double = 0.0,
    val units30d: Double = 0.0,
    val unitsPrev30d: Double = 0.0,
    val units90d: Double = 0.0,
    val unitsReturned30d: Double = 0.0,
    val salesFrequency30d: Int = 0,
    val activeHistoryDays: Int = 0,
    val zeroStockDaysDetected: Int = 0,
    val daysSinceLastSale: Int? = null,
    val avgDailyDemand: Double = 0.0,
    val weeklyDemand: Double = 0.0,
    val monthlyDemand: Double = 0.0,
    val change7dPercent: Double? = null,
    val change30dPercent: Double? = null,
    val demandAccelerationPercent: Double? = null,
    val trendStatus: DemandTrendStatus = DemandTrendStatus.NO_SALES,
    val dayOfWeekAvg: Map<Int, Double> = emptyMap(),
    val seasonalNote: String = ""
)

data class ProductDemandForecast(
    val product: Product,
    val horizonDays: Int,
    val predictedDemand: Double?,
    val historicalAvgDaily: Double,
    val method: ForecastMethod,
    val dataPeriodLabel: String,
    val activeHistoryDays: Int,
    val confidence: ForecastConfidence,
    val confidenceScore: Int,
    val limitations: String,
    val formulaExplanation: String,
    val isReliable: Boolean,
    val isGuaranteed: Boolean = false
)

data class ProductForecastBundle(
    val product: Product,
    val demand: ProductDemandMetrics,
    val forecast7d: ProductDemandForecast,
    val forecast14d: ProductDemandForecast,
    val forecast30d: ProductDemandForecast
)

data class SmartReorderPlan(
    val product: Product,
    val usableStock: Double,
    val expiredStockExcluded: Double,
    val damagedStockExcluded: Double,
    val incomingPendingPoQty: Double,
    val pendingPoNumbers: List<String>,
    val avgDailyDemand: Double,
    val forecastDailyDemand: Double,
    val leadTimeDays: Int,
    val reviewPeriodDays: Int,
    val safetyStock: Double,
    val targetStock: Double,
    val recommendedQty: Double,
    val packSize: Double,
    val packSizeLabel: String,
    val estimatedUnitCost: Double,
    val estimatedTotalCost: Double?,
    val supplierId: String,
    val supplierName: String,
    val formulaExplanation: String,
    val inputsSummary: String,
    val isBlockedByPendingPo: Boolean,
    val hasInsufficientHistory: Boolean,
    val confidence: ForecastConfidence
) {
    fun toPoLine(): PoLineParsed = PoLineParsed(
        productId = product.id,
        name = product.name,
        qty = recommendedQty,
        unitCost = estimatedUnitCost
    )
}

data class SeasonalDemandInsight(
    val productId: String,
    val productName: String,
    val patternKind: SeasonalPatternKind,
    val periodLabel: String,
    val comparisonPeriodLabel: String,
    val currentAvgDaily: Double,
    val baselineAvgDaily: Double,
    val changePercent: Double,
    val confidence: ForecastConfidence,
    val suggestedAction: String,
    val isObservedNotPrediction: Boolean = true
)

data class IntelSupplierPriceOffer(
    val supplierId: String,
    val supplierName: String,
    val previousPrice: Double?,
    val latestPrice: Double?,
    val averagePrice: Double?,
    val priceChangePercent: Double?,
    val lastPurchaseDateMs: Long,
    val purchaseCount: Int,
    val packSizeAndUnit: String,
    val hasMissingPrice: Boolean,
    val isLowestComparable: Boolean
)

data class SupplierPriceComparisonItem(
    val comparisonKey: String,
    val productId: String,
    val productName: String,
    val variant: String,
    val unitAndPackSize: String,
    val offers: List<IntelSupplierPriceOffer>,
    val lowestPrice: Double?,
    val highestPrice: Double?,
    val spreadPercent: Double?,
    val hasMissingPrices: Boolean
)

data class StockDiscrepancyItem(
    val productId: String,
    val productName: String,
    val unit: String,
    val openingStock: Double,
    val purchasesIn: Double,
    val salesOut: Double,
    val returnsIn: Double,
    val damagedOut: Double,
    val expiredOut: Double,
    val manualAdjustDelta: Double,
    val expectedStock: Double,
    val recordedStock: Double,
    val difference: Double,
    val lastUpdatedMillis: Long,
    val relevantMovementCount: Int,
    val possibleExplanations: List<String>
)

data class ExpiryBeforeSellWarning(
    val productId: String,
    val productName: String,
    val unit: String,
    val expiringQty: Double,
    val earliestExpiryIso: String,
    val daysToExpiry: Int,
    val avgDailyDemand: Double,
    val expectedSalesBeforeExpiry: Double,
    val atRiskQty: Double
)

data class HealthFactorScore(
    val name: String,
    val weightPercent: Int,
    val score: Int,
    val underlyingCountText: String,
    val explanation: String
)

data class InventoryHealthBreakdown(
    val overallScore: Int?,
    val statusLabel: String,
    val isSufficientData: Boolean,
    val factors: List<HealthFactorScore>,
    val formulaExplanation: String,
    val totalSkus: Int,
    val outOfStockCount: Int,
    val excessStockCount: Int,
    val expiringOrExpiredCount: Int,
    val deadStockCount: Int,
    val reorderCoveredCount: Int,
    val completeRecordCount: Int
)

data class InsufficientDataWarning(
    val productId: String,
    val productName: String,
    val reason: String,
    val activeHistoryDays: Int,
    val salesEvents30d: Int
)

data class InventoryIntelligenceReport(
    val generatedAtMillis: Long = System.currentTimeMillis(),
    val businessDateIso: String = "",
    val isOffline: Boolean = false,
    val pendingSyncCount: Int = 0,
    val failedSyncCount: Int = 0,
    val freshnessLabel: String = "Local records",
    val duplicateBillsSkipped: Int = 0,
    val cancelledBillsExcluded: Int = 0,
    val cancelledPosExcluded: Int = 0,
    val demandMetrics: List<ProductDemandMetrics> = emptyList(),
    val increasingDemand: List<ProductDemandMetrics> = emptyList(),
    val decliningDemand: List<ProductDemandMetrics> = emptyList(),
    val forecasts: List<ProductForecastBundle> = emptyList(),
    val reorderPlans: List<SmartReorderPlan> = emptyList(),
    val activeReorderSuggestions: List<SmartReorderPlan> = emptyList(),
    val seasonalPatterns: List<SeasonalDemandInsight> = emptyList(),
    val supplierPriceComparisons: List<SupplierPriceComparisonItem> = emptyList(),
    val stockDiscrepancies: List<StockDiscrepancyItem> = emptyList(),
    val expiryBeforeSellWarnings: List<ExpiryBeforeSellWarning> = emptyList(),
    val health: InventoryHealthBreakdown = InventoryHealthBreakdown(
        overallScore = null,
        statusLabel = "Insufficient data",
        isSufficientData = false,
        factors = emptyList(),
        formulaExplanation = "Insufficient inventory records.",
        totalSkus = 0,
        outOfStockCount = 0,
        excessStockCount = 0,
        expiringOrExpiredCount = 0,
        deadStockCount = 0,
        reorderCoveredCount = 0,
        completeRecordCount = 0
    ),
    val insufficientDataWarnings: List<InsufficientDataWarning> = emptyList(),
    val leadTimeDaysUsed: Int = InventoryDemandRules.DEFAULT_LEAD_TIME_DAYS,
    val reviewPeriodDaysUsed: Int = InventoryDemandRules.DEFAULT_REVIEW_PERIOD_DAYS
)
