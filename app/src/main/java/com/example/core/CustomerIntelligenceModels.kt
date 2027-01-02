package com.example.core

import com.example.data.Customer
import com.example.data.LoyaltyEvent

object CustomerIntelRules {
    const val ONE_DAY_MS = 86_400_000L
    const val DEFAULT_NEW_CUSTOMER_WINDOW_DAYS = 30
    const val DEFAULT_REGULAR_MIN_BILLS_90D = 3
    const val DEFAULT_FREQUENT_MIN_BILLS_90D = 6
    const val DEFAULT_HIGH_ACTIVITY_MIN_SPEND_90D = 5000.0
    const val DEFAULT_INACTIVE_DAYS_THRESHOLD = 60
    const val DEFAULT_MIN_HISTORY_DAYS_FOR_INACTIVE = 30
    const val DEFAULT_AT_RISK_INTERVAL_MULTIPLIER = 1.8
    const val DEFAULT_AT_RISK_MIN_DECLINE_PERCENT = 25.0
    const val FUTURE_ESTIMATE_DAYS = 90
    const val MIN_BILLS_FOR_RETENTION_CHECK = 2
    const val MIN_BILLS_FOR_FUTURE_ESTIMATE = 3
}

enum class CustomerIntelDateRange(val label: String, val shortLabel: String) {
    TODAY("Today", "Today"),
    LAST_7D("Last 7 days", "7d"),
    LAST_30D("Last 30 days", "30d"),
    LAST_90D("Last 90 days", "90d"),
    ALL_TIME("All time", "All"),
    CUSTOM("Custom range", "Custom")
}

enum class CustomerConfidence(val label: String) {
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low"),
    INSUFFICIENT("Insufficient")
}

enum class CustomerSegment(val label: String, val shortTag: String) {
    NEW_CUSTOMER("New Customer", "New"),
    REGULAR_CUSTOMER("Regular Customer", "Regular"),
    FREQUENT_CUSTOMER("Frequent Customer", "Frequent"),
    HIGH_PURCHASE_ACTIVITY("High Purchase Activity", "High Activity"),
    RETURNING_CUSTOMER("Returning Customer", "Returning"),
    AT_RISK_CUSTOMER("At-Risk Customer", "At Risk"),
    INACTIVE_CUSTOMER("Inactive Customer", "Inactive"),
    LOYALTY_MEMBER("Loyalty Member", "Loyalty")
}

enum class CustomerOfferCategory(val label: String) {
    REPEAT_PURCHASE_REMINDER("Repeat Purchase Reminder"),
    LOYALTY_REWARD_REMINDER("Loyalty Reward Reminder"),
    REGULAR_APPRECIATION("Regular Customer Appreciation"),
    INACTIVE_FOLLOW_UP("Inactive Follow-Up"),
    CATEGORY_OFFER("Category Offer Idea")
}

data class CustomerIntelPreferences(
    val newCustomerWindowDays: Int = CustomerIntelRules.DEFAULT_NEW_CUSTOMER_WINDOW_DAYS,
    val regularMinBills90d: Int = CustomerIntelRules.DEFAULT_REGULAR_MIN_BILLS_90D,
    val frequentMinBills90d: Int = CustomerIntelRules.DEFAULT_FREQUENT_MIN_BILLS_90D,
    val highActivityMinSpend90d: Double = CustomerIntelRules.DEFAULT_HIGH_ACTIVITY_MIN_SPEND_90D,
    val inactiveDaysThreshold: Int = CustomerIntelRules.DEFAULT_INACTIVE_DAYS_THRESHOLD,
    val minHistoryDaysForInactive: Int = CustomerIntelRules.DEFAULT_MIN_HISTORY_DAYS_FOR_INACTIVE,
    val atRiskIntervalMultiplier: Double = CustomerIntelRules.DEFAULT_AT_RISK_INTERVAL_MULTIPLIER
) {
    fun normalized(): CustomerIntelPreferences {
        val reg = regularMinBills90d.coerceIn(2, 50)
        val freq = frequentMinBills90d.coerceIn(reg, 100)
        return copy(
            newCustomerWindowDays = newCustomerWindowDays.coerceIn(7, 90),
            regularMinBills90d = reg,
            frequentMinBills90d = freq,
            highActivityMinSpend90d = highActivityMinSpend90d.coerceIn(500.0, 1_000_000.0),
            inactiveDaysThreshold = inactiveDaysThreshold.coerceIn(15, 365),
            minHistoryDaysForInactive = minHistoryDaysForInactive.coerceIn(14, 180),
            atRiskIntervalMultiplier = atRiskIntervalMultiplier.coerceIn(1.2, 5.0)
        )
    }
}

data class CustomerSegmentAssignment(
    val segment: CustomerSegment,
    val explanation: String,
    val criteriaLabel: String
)

data class CustomerProductPreferenceItem(
    val productId: String,
    val productName: String,
    val category: String,
    val totalQty: Double,
    val purchaseCount: Int,
    val lastPurchaseDateMs: Long,
    val typicalIntervalDays: Double?,
    val isRepeatReminderDue: Boolean,
    val reminderReason: String = ""
)

data class CustomerProductCombo(
    val productA: String,
    val productB: String,
    val coOccurrenceBills: Int
)

data class CustomerPaymentBreakdown(
    val cashPaid: Double = 0.0,
    val upiPaid: Double = 0.0,
    val creditSales: Double = 0.0,
    val oldBalancePayments: Double = 0.0,
    val refundTotal: Double = 0.0,
    val outstandingBalance: Double = 0.0,
    val splitBillCount: Int = 0,
    val completedBillCount: Int = 0,
    val cancelledBillCount: Int = 0,
    val returnedBillCount: Int = 0,
    val paymentBehaviourNote: String = "No completed transactions in selected period."
)

data class CustomerValueEstimate(
    val historicalCompletedValue: Double = 0.0,
    val historicalContributionMargin: Double? = null,
    val hasReliableCost: Boolean = false,
    val missingCostBillCount: Int = 0,
    val avgBillValue: Double = 0.0,
    val purchaseFrequencyPerMonth: Double = 0.0,
    val relationshipDurationDays: Int = 0,
    val repeatPurchaseRate: Double = 0.0,
    val estimatedFuture90dValue: Double? = null,
    val futureConfidence: CustomerConfidence = CustomerConfidence.INSUFFICIENT,
    val futureExplanation: String = "Not enough history for a reliable future estimate.",
    val limitations: String = "",
    val isEstimate: Boolean = true
)

data class CustomerLoyaltySnapshot(
    val summary: LoyaltyEngine.CustomerLoyaltySummary,
    val availableRewardsCount: Int = 0,
    val rewardEligible: Boolean = false,
    val expiryRuleNote: String = "No point expiry rule configured.",
    val duplicateEventsDetected: Int = 0,
    val recentHistory: List<LoyaltyEvent> = emptyList()
)

data class CustomerRetentionSignal(
    val isFlagged: Boolean = false,
    val previousIntervalDays: Double? = null,
    val currentDaysSincePurchase: Int? = null,
    val recentSpend30d: Double = 0.0,
    val priorSpend30d: Double = 0.0,
    val spendChangePercent: Double? = null,
    val reason: String = "",
    val evidenceSummary: String = "",
    val confidence: CustomerConfidence = CustomerConfidence.INSUFFICIENT,
    val suggestedFollowUp: String = "",
    val disclaimer: String = "App cannot know why a customer visited less frequently; no automated message is sent."
)

data class CustomerOfferSuggestion(
    val id: String,
    val customerId: String,
    val customerName: String,
    val customerPhone: String,
    val category: CustomerOfferCategory,
    val title: String,
    val reason: String,
    val supportingEvidence: String,
    val suggestedOfferText: String,
    val estimatedImpactText: String?,
    val confidence: CustomerConfidence,
    val requiresApproval: Boolean = true
)

data class CustomerRetentionTrendPoint(
    val label: String,
    val activeCustomers: Int,
    val returningCustomers: Int,
    val newCustomers: Int,
    val rangeStartIso: String,
    val rangeEndIso: String
)

data class TopCustomerProductStat(
    val productId: String,
    val productName: String,
    val category: String,
    val totalQty: Double,
    val uniqueCustomers: Int,
    val totalRevenue: Double
)

data class CustomerLoyaltyOverview(
    val loyaltyMembersCount: Int = 0,
    val totalPointsOutstanding: Int = 0,
    val totalPointsRupeeValue: Double = 0.0,
    val totalPointsEarned: Int = 0,
    val totalPointsRedeemed: Int = 0,
    val rewardEligibleCount: Int = 0,
    val duplicateEventsPreventedOrDetected: Int = 0,
    val expiryRuleNote: String = "No point expiry rule configured."
)

data class CustomerIntelligenceProfile(
    val customer: Customer,
    val periodPurchaseValue: Double,
    val periodCompletedBills: Int,
    val lifetimeCompletedValue: Double,
    val lifetimeCompletedBills: Int,
    val billsLast90d: Int,
    val spendLast90d: Double,
    val avgBillValue: Double,
    val purchaseFrequencyPerMonth: Double,
    val typicalIntervalDays: Double?,
    val lastPurchaseDateMs: Long?,
    val daysSinceLastPurchase: Int?,
    val firstPurchaseDateMs: Long?,
    val isRepeatCustomer: Boolean,
    val hasInsufficientHistory: Boolean,
    val segments: List<CustomerSegmentAssignment>,
    val payments: CustomerPaymentBreakdown,
    val topProducts: List<CustomerProductPreferenceItem>,
    val categoryPreferences: Map<String, Int>,
    val productCombos: List<CustomerProductCombo>,
    val repeatRemindersDue: List<CustomerProductPreferenceItem>,
    val retention: CustomerRetentionSignal,
    val value: CustomerValueEstimate,
    val loyalty: CustomerLoyaltySnapshot,
    val frequencyTrendPercent: Double?
)

data class CustomerIntelligenceReport(
    val generatedAtMillis: Long = System.currentTimeMillis(),
    val businessDateIso: String = "",
    val dateRange: CustomerIntelDateRange = CustomerIntelDateRange.LAST_30D,
    val dateRangeLabel: String = "Last 30 days",
    val customStartIso: String = "",
    val customEndIso: String = "",
    val isOffline: Boolean = false,
    val pendingSyncCount: Int = 0,
    val failedSyncCount: Int = 0,
    val freshnessLabel: String = "Local records",
    val duplicateBillsSkipped: Int = 0,
    val cancelledBillsExcluded: Int = 0,
    val splitBillsReconciled: Int = 0,
    val oldBalancePaymentsExcludedFromSales: Double = 0.0,
    val totalCustomers: Int = 0,
    val activeCustomersInRange: Int = 0,
    val profiles: List<CustomerIntelligenceProfile> = emptyList(),
    val newCustomers: List<CustomerIntelligenceProfile> = emptyList(),
    val repeatCustomers: List<CustomerIntelligenceProfile> = emptyList(),
    val regularCustomers: List<CustomerIntelligenceProfile> = emptyList(),
    val frequentCustomers: List<CustomerIntelligenceProfile> = emptyList(),
    val highActivityCustomers: List<CustomerIntelligenceProfile> = emptyList(),
    val returningCustomers: List<CustomerIntelligenceProfile> = emptyList(),
    val atRiskCustomers: List<CustomerIntelligenceProfile> = emptyList(),
    val inactiveCustomers: List<CustomerIntelligenceProfile> = emptyList(),
    val loyaltyMembers: List<CustomerIntelligenceProfile> = emptyList(),
    val topPurchasedProducts: List<TopCustomerProductStat> = emptyList(),
    val loyaltyOverview: CustomerLoyaltyOverview = CustomerLoyaltyOverview(),
    val offerSuggestions: List<CustomerOfferSuggestion> = emptyList(),
    val retentionTrends: List<CustomerRetentionTrendPoint> = emptyList(),
    val preferencesUsed: CustomerIntelPreferences = CustomerIntelPreferences()
)
