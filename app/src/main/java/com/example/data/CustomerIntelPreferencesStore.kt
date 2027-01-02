package com.example.data

import android.content.Context
import com.example.core.CustomerIntelPreferences
import com.example.core.CustomerIntelRules
import org.json.JSONObject

private const val CUST_INTEL_PREFS_NAME = "dukan_customer_intel_prefs_v1"

/**
 * Strictly local, user-scoped preferences for Phase 9 Customer Relationship Intelligence
 * segment thresholds. Zero Room schema migrations.
 */
class CustomerIntelPreferencesStore(context: Context, userId: String) {
    private val prefs = context.applicationContext.getSharedPreferences(CUST_INTEL_PREFS_NAME, Context.MODE_PRIVATE)
    private val storageKey = "cust_intel_${userId.ifBlank { "default" }}"

    @Synchronized
    fun load(): CustomerIntelPreferences {
        val raw = prefs.getString(storageKey, null) ?: return CustomerIntelPreferences()
        return runCatching {
            val o = JSONObject(raw)
            CustomerIntelPreferences(
                newCustomerWindowDays = o.optInt("newDays", CustomerIntelRules.DEFAULT_NEW_CUSTOMER_WINDOW_DAYS),
                regularMinBills90d = o.optInt("regularMin90d", CustomerIntelRules.DEFAULT_REGULAR_MIN_BILLS_90D),
                frequentMinBills90d = o.optInt("frequentMin90d", CustomerIntelRules.DEFAULT_FREQUENT_MIN_BILLS_90D),
                highActivityMinSpend90d = o.optDouble("highSpend90d", CustomerIntelRules.DEFAULT_HIGH_ACTIVITY_MIN_SPEND_90D),
                inactiveDaysThreshold = o.optInt("inactiveDays", CustomerIntelRules.DEFAULT_INACTIVE_DAYS_THRESHOLD),
                minHistoryDaysForInactive = o.optInt("minHistInactive", CustomerIntelRules.DEFAULT_MIN_HISTORY_DAYS_FOR_INACTIVE),
                atRiskIntervalMultiplier = o.optDouble("atRiskMult", CustomerIntelRules.DEFAULT_AT_RISK_INTERVAL_MULTIPLIER)
            ).normalized()
        }.getOrDefault(CustomerIntelPreferences())
    }

    @Synchronized
    fun save(value: CustomerIntelPreferences): CustomerIntelPreferences {
        val norm = value.normalized()
        val obj = JSONObject().apply {
            put("version", 1)
            put("newDays", norm.newCustomerWindowDays)
            put("regularMin90d", norm.regularMinBills90d)
            put("frequentMin90d", norm.frequentMinBills90d)
            put("highSpend90d", norm.highActivityMinSpend90d)
            put("inactiveDays", norm.inactiveDaysThreshold)
            put("minHistInactive", norm.minHistoryDaysForInactive)
            put("atRiskMult", norm.atRiskIntervalMultiplier)
        }
        prefs.edit().putString(storageKey, obj.toString()).commit()
        return norm
    }

    @Synchronized
    fun reset(): CustomerIntelPreferences {
        val defaults = CustomerIntelPreferences()
        save(defaults)
        return defaults
    }
}
