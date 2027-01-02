package com.example.data

import android.content.Context
import com.example.core.ProductScanMatcher
import org.json.JSONArray
import org.json.JSONObject

private const val RECOGNITION_CACHE_PREFS = "dukan_photo_recognition_cache"
private const val KEY_ENTRIES = "entries_v1"
private const val MAX_PERSISTED_ENTRIES = 150

data class CachedRecognizedEntry(
    val barcode: String = "",
    val fingerprint: Long = 0L,
    val signature: String = "",
    val identified: IdentifiedProduct,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

class RecognizedProductCacheStore(context: Context, userId: String = "default") {
    private val prefs = context.applicationContext.getSharedPreferences(RECOGNITION_CACHE_PREFS, Context.MODE_PRIVATE)
    private val storageKey = "${KEY_ENTRIES}_${userId.ifBlank { "default" }}"

    @Synchronized
    fun loadAll(): List<CachedRecognizedEntry> {
        val raw = prefs.getString(storageKey, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val idObj = o.optJSONObject("identified") ?: continue
                    val name = idObj.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(
                        CachedRecognizedEntry(
                            barcode = o.optString("barcode"),
                            fingerprint = o.optLong("fingerprint", 0L),
                            signature = o.optString("signature"),
                            identified = IdentifiedProduct(
                                name = name,
                                brand = idObj.optString("brand"),
                                category = idObj.optString("category", "General").ifBlank { "General" },
                                variant = idObj.optString("variant"),
                                unit = idObj.optString("unit", "pcs").ifBlank { "pcs" },
                                estimatedMrp = idObj.optDouble("estimatedMrp", 0.0).coerceAtLeast(0.0),
                                gstPercent = idObj.optDouble("gstPercent", 5.0).coerceIn(0.0, 28.0),
                                skuHint = idObj.optString("skuHint"),
                                expiryDate = idObj.optString("expiryDate"),
                                batchNo = idObj.optString("batchNo"),
                                productType = idObj.optString("productType"),
                                packSize = idObj.optString("packSize"),
                                manufacturer = idObj.optString("manufacturer"),
                                confidence = idObj.optString("confidence", "HIGH").ifBlank { "HIGH" },
                                notes = idObj.optString("notes")
                            ),
                            updatedAtMillis = o.optLong("updatedAtMillis", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun findByBarcode(rawBarcode: String): IdentifiedProduct? {
        val clean = ProductScanMatcher.normalizeBarcode(rawBarcode)
        if (clean.isEmpty()) return null
        return loadAll().firstOrNull { entry ->
            entry.barcode.isNotEmpty() && ProductScanMatcher.barcodesMatch(entry.barcode, clean)
        }?.identified
    }

    @Synchronized
    fun findByFingerprint(fingerprint: Long): IdentifiedProduct? {
        if (fingerprint == 0L) return null
        return loadAll().firstOrNull { it.fingerprint == fingerprint }?.identified
    }

    @Synchronized
    fun put(
        barcode: String,
        fingerprint: Long,
        identified: IdentifiedProduct
    ) {
        if (identified.name.isBlank()) return
        val normBarcode = ProductScanMatcher.normalizeBarcode(barcode.ifBlank { identified.skuHint })
        val sig = ProductScanMatcher.buildProductSignature(
            name = identified.name,
            brand = identified.brand,
            packSize = identified.packSize.ifBlank { identified.variant }
        )
        val existing = loadAll().toMutableList()
        existing.removeAll { entry ->
            (normBarcode.isNotEmpty() && entry.barcode == normBarcode) ||
                (fingerprint != 0L && entry.fingerprint == fingerprint) ||
                (sig.isNotEmpty() && entry.signature == sig)
        }
        existing.add(
            0,
            CachedRecognizedEntry(
                barcode = normBarcode,
                fingerprint = fingerprint,
                signature = sig,
                identified = identified.copy(skuHint = normBarcode.ifEmpty { identified.skuHint }),
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        saveList(existing.take(MAX_PERSISTED_ENTRIES))
    }

    @Synchronized
    fun clear() {
        prefs.edit().remove(storageKey).apply()
    }

    private fun saveList(entries: List<CachedRecognizedEntry>) {
        val arr = JSONArray()
        entries.forEach { entry ->
            val id = entry.identified
            arr.put(
                JSONObject().apply {
                    put("barcode", entry.barcode)
                    put("fingerprint", entry.fingerprint)
                    put("signature", entry.signature)
                    put("updatedAtMillis", entry.updatedAtMillis)
                    put(
                        "identified",
                        JSONObject().apply {
                            put("name", id.name)
                            put("brand", id.brand)
                            put("category", id.category)
                            put("variant", id.variant)
                            put("unit", id.unit)
                            put("estimatedMrp", id.estimatedMrp)
                            put("gstPercent", id.gstPercent)
                            put("skuHint", id.skuHint)
                            put("expiryDate", id.expiryDate)
                            put("batchNo", id.batchNo)
                            put("productType", id.productType)
                            put("packSize", id.packSize)
                            put("manufacturer", id.manufacturer)
                            put("confidence", id.confidence)
                            put("notes", id.notes)
                        }
                    )
                }
            )
        }
        prefs.edit().putString(storageKey, arr.toString()).apply()
    }
}
