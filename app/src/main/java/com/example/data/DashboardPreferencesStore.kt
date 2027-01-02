package com.example.data

import android.content.Context
import com.example.core.DashboardDateRange
import com.example.core.DashboardPreferences
import com.example.core.DashboardQuickActionId
import com.example.core.DashboardSectionId
import org.json.JSONArray
import org.json.JSONObject

private const val DASHBOARD_PREFS_NAME = "dukan_dashboard_prefs_v1"

/**
 * Safe, user-scoped local persistence for Smart Business Dashboard customization.
 * Intentionally uses SharedPreferences JSON (matching RetailOpsStore / UpiPaymentStore)
 * to avoid any Room schema migration or backup compatibility impact.
 */
class DashboardPreferencesStore(context: Context, userId: String) {
    private val prefs = context.applicationContext.getSharedPreferences(DASHBOARD_PREFS_NAME, Context.MODE_PRIVATE)
    private val storageKey = "dashboard_prefs_${userId.ifBlank { "default" }}"

    @Synchronized
    fun load(): DashboardPreferences {
        val raw = prefs.getString(storageKey, null) ?: return DashboardPreferences()
        return runCatching { decodeDashboardPreferencesJson(JSONObject(raw)) }
            .getOrDefault(DashboardPreferences())
    }

    @Synchronized
    fun save(preferences: DashboardPreferences): DashboardPreferences {
        val normalized = preferences.normalized()
        prefs.edit()
            .putString(storageKey, encodeDashboardPreferencesJson(normalized).toString())
            .commit()
        return normalized
    }

    @Synchronized
    fun resetToDefaults(): DashboardPreferences {
        val defaults = DashboardPreferences()
        prefs.edit().remove(storageKey).commit()
        return defaults
    }
}

fun encodeDashboardPreferencesJson(prefs: DashboardPreferences): JSONObject {
    val norm = prefs.normalized()
    return JSONObject().apply {
        put("version", 1)
        put("preferredDateRange", norm.preferredDateRange.name)
        put("sectionOrder", JSONArray().apply {
            norm.sectionOrder.forEach { put(it.name) }
        })
        put("hiddenSections", JSONArray().apply {
            norm.hiddenSections.forEach { put(it.name) }
        })
        put("selectedQuickActions", JSONArray().apply {
            norm.selectedQuickActions.forEach { put(it.name) }
        })
    }
}

fun decodeDashboardPreferencesJson(json: JSONObject): DashboardPreferences {
    val range = json.optString("preferredDateRange")
        .let { raw -> DashboardDateRange.entries.firstOrNull { it.name == raw } }
        ?: DashboardDateRange.TODAY

    val orderArr = json.optJSONArray("sectionOrder")
    val order = buildList {
        if (orderArr != null) {
            for (i in 0 until orderArr.length()) {
                val name = orderArr.optString(i)
                DashboardSectionId.entries.firstOrNull { it.name == name }?.let(::add)
            }
        }
    }

    val hiddenArr = json.optJSONArray("hiddenSections")
    val hidden = buildSet {
        if (hiddenArr != null) {
            for (i in 0 until hiddenArr.length()) {
                val name = hiddenArr.optString(i)
                DashboardSectionId.entries.firstOrNull { it.name == name && it.isOptional }?.let(::add)
            }
        }
    }

    val actionArr = json.optJSONArray("selectedQuickActions")
    val actions = buildList {
        if (actionArr != null) {
            for (i in 0 until actionArr.length()) {
                val name = actionArr.optString(i)
                DashboardQuickActionId.entries.firstOrNull { it.name == name }?.let(::add)
            }
        }
    }

    return DashboardPreferences(
        sectionOrder = order.ifEmpty { DashboardSectionId.DEFAULT_ORDER },
        hiddenSections = hidden,
        selectedQuickActions = actions.ifEmpty { DashboardQuickActionId.DEFAULT_SELECTION },
        preferredDateRange = range
    ).normalized()
}
