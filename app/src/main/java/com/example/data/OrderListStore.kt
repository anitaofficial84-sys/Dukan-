package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.core.formatQty
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private const val PREFS_NAME = "dukan_order_list_prefs"

data class OrderListItem(
    val id: String = UUID.randomUUID().toString(),
    val productId: String = "",
    val name: String = "",
    val unit: String = "pcs",
    val currentStock: Double = 0.0,
    val minStock: Double = 5.0,
    val orderQty: Double = 0.0,
    val supplierId: String = "",
    val supplierName: String = "",
    val supplierPhone: String = "",
    val isManual: Boolean = false
)

data class OrderListSnapshot(
    val items: List<OrderListItem> = emptyList(),
    val dismissedProductIds: Set<String> = emptySet(),
    val maintainQtyByProductId: Map<String, Double> = emptyMap()
)

class OrderListStore(context: Context, userId: String) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val storageKey = "snapshot_${userId.ifBlank { "default" }}"

    fun load(): OrderListSnapshot {
        val raw = prefs.getString(storageKey, null) ?: return OrderListSnapshot()
        return runCatching {
            val root = JSONObject(raw)
            val itemsJson = root.optJSONArray("items") ?: JSONArray()
            val items = buildList {
                for (i in 0 until itemsJson.length()) {
                    val o = itemsJson.optJSONObject(i) ?: continue
                    add(
                        OrderListItem(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            productId = o.optString("productId"),
                            name = o.optString("name"),
                            unit = o.optString("unit").ifBlank { "pcs" },
                            currentStock = o.optDouble("currentStock", 0.0),
                            minStock = o.optDouble("minStock", 5.0),
                            orderQty = o.optDouble("orderQty", 0.0).coerceAtLeast(0.0),
                            supplierId = o.optString("supplierId"),
                            supplierName = o.optString("supplierName"),
                            supplierPhone = o.optString("supplierPhone"),
                            isManual = o.optBoolean("isManual", false)
                        )
                    )
                }
            }
            val dismissedJson = root.optJSONArray("dismissedProductIds") ?: JSONArray()
            val dismissed = buildSet {
                for (i in 0 until dismissedJson.length()) {
                    val id = dismissedJson.optString(i)
                    if (id.isNotBlank()) add(id)
                }
            }
            val maintainObj = root.optJSONObject("maintainQtyByProductId") ?: JSONObject()
            val maintain = buildMap {
                val keys = maintainObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = maintainObj.optDouble(k, 0.0)
                    if (v > 0.0) put(k, v)
                }
            }
            OrderListSnapshot(items = items, dismissedProductIds = dismissed, maintainQtyByProductId = maintain)
        }.getOrDefault(OrderListSnapshot())
    }

    @Synchronized
    fun save(snapshot: OrderListSnapshot) {
        val itemsArr = JSONArray()
        snapshot.items.forEach { item ->
            itemsArr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("productId", item.productId)
                    put("name", item.name)
                    put("unit", item.unit)
                    put("currentStock", item.currentStock)
                    put("minStock", item.minStock)
                    put("orderQty", item.orderQty.coerceAtLeast(0.0))
                    put("supplierId", item.supplierId)
                    put("supplierName", item.supplierName)
                    put("supplierPhone", item.supplierPhone)
                    put("isManual", item.isManual)
                }
            )
        }
        val dismissedArr = JSONArray()
        snapshot.dismissedProductIds.forEach { dismissedArr.put(it) }
        val maintainObj = JSONObject()
        snapshot.maintainQtyByProductId.forEach { (k, v) ->
            if (v > 0.0) maintainObj.put(k, v)
        }
        val root = JSONObject().apply {
            put("items", itemsArr)
            put("dismissedProductIds", dismissedArr)
            put("maintainQtyByProductId", maintainObj)
        }
        prefs.edit().putString(storageKey, root.toString()).commit()
    }
}

/**
 * Pure sync function implementing all Low Stock & Order List rules:
 * - stockQty <= minStock -> auto-add if missing and not dismissed (no duplicates)
 * - stockQty > minStock -> auto-remove non-manual entry and clear from dismissed list
 * - preserve user-edited orderQty for items already in the list
 */
fun syncOrderListWithInventory(
    current: OrderListSnapshot,
    products: List<Product>,
    suppliers: List<Supplier>
): OrderListSnapshot {
    val suppliersById = suppliers.associateBy { it.id }
    val suppliersByName = suppliers.associateBy { it.name.trim().lowercase() }
    val productsById = products.associateBy { it.id }

    val nextDismissed = current.dismissedProductIds.toMutableSet()
    val nextItems = current.items.toMutableList()

    // 1. Remove auto items that were restocked above minStock (or deleted) & clear dismissed flag when restocked
    nextItems.removeAll { item ->
        if (item.isManual || item.productId.isBlank()) return@removeAll false
        val prod = productsById[item.productId]
        if (prod == null) return@removeAll true
        prod.stockQty > prod.minStock
    }

    products.forEach { prod ->
        if (prod.id.isBlank()) return@forEach
        if (prod.stockQty > prod.minStock) {
            nextDismissed.remove(prod.id)
        }
    }

    // 2. Refresh existing items & add newly low-stock items without duplicates
    products.forEach { prod ->
        if (prod.id.isBlank()) return@forEach
        val resolvedSupplier = suppliersById[prod.supplierId]
            ?: prod.supplierName.trim().lowercase().takeIf { it.isNotEmpty() }?.let { suppliersByName[it] }
        val supId = resolvedSupplier?.id ?: prod.supplierId
        val supName = resolvedSupplier?.name ?: prod.supplierName
        val supPhone = resolvedSupplier?.phone.orEmpty()

        val existingIdx = nextItems.indexOfFirst { it.productId == prod.id }
        if (existingIdx >= 0) {
            val old = nextItems[existingIdx]
            nextItems[existingIdx] = old.copy(
                name = prod.name,
                unit = prod.unit.ifBlank { "pcs" },
                currentStock = prod.stockQty,
                minStock = prod.minStock,
                supplierId = supId.ifBlank { old.supplierId },
                supplierName = supName.ifBlank { old.supplierName },
                supplierPhone = supPhone.ifBlank { old.supplierPhone }
            )
        } else if (prod.stockQty <= prod.minStock && prod.id !in nextDismissed) {
            val maintainTarget = current.maintainQtyByProductId[prod.id] ?: 0.0
            val initialQty = if (maintainTarget > 0.0) {
                (maintainTarget - prod.stockQty).coerceAtLeast(0.0)
            } else {
                0.0
            }
            nextItems.add(
                OrderListItem(
                    productId = prod.id,
                    name = prod.name,
                    unit = prod.unit.ifBlank { "pcs" },
                    currentStock = prod.stockQty,
                    minStock = prod.minStock,
                    orderQty = initialQty,
                    supplierId = supId,
                    supplierName = supName,
                    supplierPhone = supPhone,
                    isManual = false
                )
            )
        }
    }

    // 3. Also keep manual items' supplier phone synced if supplier updated
    for (i in nextItems.indices) {
        val item = nextItems[i]
        if (item.isManual && (item.supplierId.isNotBlank() || item.supplierName.isNotBlank())) {
            val sup = suppliersById[item.supplierId]
                ?: item.supplierName.trim().lowercase().takeIf { it.isNotEmpty() }?.let { suppliersByName[it] }
            if (sup != null) {
                nextItems[i] = item.copy(
                    supplierId = sup.id,
                    supplierName = sup.name,
                    supplierPhone = sup.phone.ifBlank { item.supplierPhone }
                )
            }
        }
    }

    return current.copy(
        items = nextItems,
        dismissedProductIds = nextDismissed
    )
}

fun normalizeWhatsAppPhone91(rawPhone: String): String {
    val digits = rawPhone.filter { it.isDigit() }
    return when {
        digits.length == 10 -> "91$digits"
        digits.length == 11 && digits.startsWith("0") -> "91${digits.drop(1)}"
        digits.length >= 12 && digits.startsWith("91") -> digits
        digits.length >= 10 -> "91${digits.takeLast(10)}"
        else -> ""
    }
}

fun formatSupplierOrderMessage(
    supplierName: String,
    items: List<OrderListItem>,
    shopName: String
): String {
    val safeSupplier = supplierName.trim().ifBlank { "Bhai" }
    val safeShop = shopName.trim().ifBlank { "My Dukan" }
    val lines = items.mapIndexed { idx, item ->
        val qtyLabel = "${formatQty(item.orderQty)} ${item.unit}"
        "${idx + 1}. ${item.name} - $qtyLabel"
    }.joinToString("\n")
    return "Namaste $safeSupplier ji, ye saman bhej dijiye:\n$lines\nDhanyavaad, $safeShop"
}

fun buildSupplierWhatsAppIntent(
    context: Context,
    rawPhone: String,
    message: String
): Intent {
    val waNumber = normalizeWhatsAppPhone91(rawPhone)
    if (waNumber.isNotEmpty()) {
        val waUri = Uri.parse("https://wa.me/$waNumber?text=${Uri.encode(message)}")
        val intent = Intent(Intent.ACTION_VIEW, waUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) != null) {
            return intent
        }
    }
    return Intent.createChooser(
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
        },
        "Send on WhatsApp"
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
