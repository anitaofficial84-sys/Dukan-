package com.example.data

import android.content.Context
import com.example.core.InventoryDemandRules
import com.example.core.InventoryIntelPreferences
import org.json.JSONObject

private const val INV_INTEL_PREFS_NAME = "dukan_inventory_intel_prefs_v1"

/**
 * Strictly local, user-scoped preferences for Phase 8 Inventory Demand Intelligence
 * (lead time & review period). Zero Room schema migrations.
 */
class InventoryIntelPreferencesStore(context: Context, userId: String) {
    private val prefs = context.applicationContext.getSharedPreferences(INV_INTEL_PREFS_NAME, Context.MODE_PRIVATE)
    private val storageKey = "inv_intel_${userId.ifBlank { "default" }}"

    @Synchronized
    fun load(): InventoryIntelPreferences {
        val raw = prefs.getString(storageKey, null) ?: return InventoryIntelPreferences()
        return runCatching {
            val o = JSONObject(raw)
            InventoryIntelPreferences(
                defaultLeadTimeDays = o.optInt("leadTimeDays", InventoryDemandRules.DEFAULT_LEAD_TIME_DAYS),
                reviewPeriodDays = o.optInt("reviewPeriodDays", InventoryDemandRules.DEFAULT_REVIEW_PERIOD_DAYS)
            ).normalized()
        }.getOrDefault(InventoryIntelPreferences())
    }

    @Synchronized
    fun save(value: InventoryIntelPreferences): InventoryIntelPreferences {
        val norm = value.normalized()
        val obj = JSONObject().apply {
            put("version", 1)
            put("leadTimeDays", norm.defaultLeadTimeDays)
            put("reviewPeriodDays", norm.reviewPeriodDays)
        }
        prefs.edit().putString(storageKey, obj.toString()).commit()
        return norm
    }

    @Synchronized
    fun reset(): InventoryIntelPreferences {
        val defaults = InventoryIntelPreferences()
        save(defaults)
        return defaults
    }
}
