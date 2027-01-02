package com.example.core

import com.example.data.BackupRestorePreview
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.OrderListItem
import com.example.data.OrderListSnapshot
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.StaffMember
import com.example.data.Supplier
import com.example.data.UpiPaymentSnapshot
import com.example.data.decodeRetailOpsJson
import com.example.data.decodeUpiSnapshotJson
import com.example.data.encodeRetailOpsJson
import com.example.data.encodeUpiSnapshotJson
import com.google.firebase.Timestamp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

const val CURRENT_BACKUP_SCHEMA_VERSION = 2

object RetailBackupCodec {

    private fun safeFiniteDouble(obj: JSONObject, key: String, default: Double = 0.0): Double {
        if (!obj.has(key) || obj.isNull(key)) return default
        val raw = obj.optDouble(key, default)
        return if (raw.isFinite()) raw else default
    }

    private fun timestampOrNull(millis: Long): Timestamp? =
        if (millis > 0L) Timestamp(Date(millis)) else null

    private fun requireArrayIfPresent(root: JSONObject, key: String) {
        if (root.has(key) && !root.isNull(key)) {
            require(root.opt(key) is JSONArray) {
                "Backup file section '$key' is malformed (expected array)."
            }
        }
    }

    private fun requireObjectIfPresent(root: JSONObject, key: String) {
        if (root.has(key) && !root.isNull(key)) {
            require(root.opt(key) is JSONObject) {
                "Backup file section '$key' is malformed (expected object)."
            }
        }
    }

    fun encodeBackupBundle(bundle: ShopBackupBundle): String {
        val root = JSONObject()
        root.put("schemaVersion", CURRENT_BACKUP_SCHEMA_VERSION)
        root.put("exportedAtMillis", bundle.exportedAtMillis)
        root.put("shop", JSONObject().apply {
            put("shopName", bundle.shop.shopName)
            put("ownerName", bundle.shop.ownerName)
            put("phone", bundle.shop.phone)
            put("address", bundle.shop.address)
            put("upiId", bundle.shop.upiId)
            put("gstNumber", bundle.shop.gstNumber)
            put("printerWidth", bundle.shop.printerWidth)
            put("reminderTemplate", bundle.shop.reminderTemplate)
            put("createdAtMillis", bundle.shop.createdAt?.toDate()?.time ?: 0L)
            put("updatedAtMillis", bundle.shop.updatedAt?.toDate()?.time ?: 0L)
        })
        root.put("products", JSONArray().apply {
            bundle.products.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("sku", p.sku)
                    put("category", p.category)
                    put("brand", p.brand)
                    put("variant", p.variant)
                    put("unit", p.unit)
                    put("purchasePrice", p.purchasePrice)
                    put("sellingPrice", p.sellingPrice)
                    put("mrp", p.mrp)
                    put("gstPercent", p.gstPercent)
                    put("stockQty", p.stockQty)
                    put("minStock", p.minStock)
                    put("damagedQty", p.damagedQty)
                    put("batchNo", p.batchNo)
                    put("expiryDate", p.expiryDate)
                    put("supplierId", p.supplierId)
                    put("supplierName", p.supplierName)
                    put("priceHistory", JSONArray(p.priceHistory))
                    put("publishedOnline", p.publishedOnline)
                    put("createdAtMillis", p.createdAt?.toDate()?.time ?: 0L)
                    put("updatedAtMillis", p.updatedAt?.toDate()?.time ?: 0L)
                })
            }
        })
        root.put("bills", JSONArray().apply {
            bundle.bills.forEach { b ->
                put(JSONObject().apply {
                    put("id", b.id)
                    put("billNumber", b.billNumber)
                    put("customerId", b.customerId)
                    put("customerName", b.customerName)
                    put("paymentMode", b.paymentMode)
                    put("status", b.status)
                    put("subtotal", b.subtotal)
                    put("discount", b.discount)
                    put("taxAmount", b.taxAmount)
                    put("totalAmount", b.totalAmount)
                    put("paidAmount", b.paidAmount)
                    put("dueAmount", b.dueAmount)
                    put("totalCost", b.totalCost)
                    put("grossProfit", b.grossProfit)
                    put("itemCount", b.itemCount)
                    put("itemsSummary", JSONArray(b.itemsSummary))
                    put("notes", b.notes)
                    put("createdAtMillis", b.createdAt?.toDate()?.time ?: 0L)
                    put("updatedAtMillis", b.updatedAt?.toDate()?.time ?: 0L)
                })
            }
        })
        root.put("customers", JSONArray().apply {
            bundle.customers.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id)
                    put("name", c.name)
                    put("phone", c.phone)
                    put("groupName", c.groupName)
                    put("discountPercent", c.discountPercent)
                    put("totalPurchased", c.totalPurchased)
                    put("udhaarBalance", c.udhaarBalance)
                    put("loyaltyPoints", c.loyaltyPoints)
                    put("lastReminderNote", c.lastReminderNote)
                    put("lastPurchaseNote", c.lastPurchaseNote)
                    put("autoReminderEnabled", c.autoReminderEnabled)
                    put("dueDateMillis", c.dueDateMillis)
                    put("duePeriodDays", c.duePeriodDays)
                    put("lastAutoReminderAtMillis", c.lastAutoReminderAtMillis)
                    put("reminderMessageTemplate", c.reminderMessageTemplate)
                    put("createdAtMillis", c.createdAt?.toDate()?.time ?: 0L)
                    put("updatedAtMillis", c.updatedAt?.toDate()?.time ?: 0L)
                })
            }
        })
        root.put("ledger", JSONArray().apply {
            bundle.ledger.forEach { l ->
                put(JSONObject().apply {
                    put("id", l.id)
                    put("customerId", l.customerId)
                    put("customerName", l.customerName)
                    put("entryType", l.entryType)
                    put("amount", l.amount)
                    put("paymentMode", l.paymentMode)
                    put("note", l.note)
                    put("dueDays", l.dueDays)
                    put("createdAtMillis", l.createdAt?.toDate()?.time ?: 0L)
                    put("updatedAtMillis", l.updatedAt?.toDate()?.time ?: 0L)
                })
            }
        })
        root.put("suppliers", JSONArray().apply {
            bundle.suppliers.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("phone", s.phone)
                    put("category", s.category)
                    put("address", s.address)
                    put("outstandingBalance", s.outstandingBalance)
                    put("notes", s.notes)
                    put("createdAtMillis", s.createdAt?.toDate()?.time ?: 0L)
                    put("updatedAtMillis", s.updatedAt?.toDate()?.time ?: 0L)
                })
            }
        })
        root.put("purchaseOrders", JSONArray().apply {
            bundle.purchaseOrders.forEach { po ->
                put(JSONObject().apply {
                    put("id", po.id)
                    put("poNumber", po.poNumber)
                    put("supplierId", po.supplierId)
                    put("supplierName", po.supplierName)
                    put("status", po.status)
                    put("totalAmount", po.totalAmount)
                    put("paidAmount", po.paidAmount)
                    put("dueAmount", po.dueAmount)
                    put("itemCount", po.itemCount)
                    put("itemsSummary", JSONArray(po.itemsSummary))
                    put("invoiceRef", po.invoiceRef)
                    put("notes", po.notes)
                    put("createdAtMillis", po.createdAt?.toDate()?.time ?: 0L)
                    put("updatedAtMillis", po.updatedAt?.toDate()?.time ?: 0L)
                })
            }
        })
        root.put("expenses", JSONArray().apply {
            bundle.expenses.forEach { e ->
                put(JSONObject().apply {
                    put("id", e.id)
                    put("title", e.title)
                    put("category", e.category)
                    put("amount", e.amount)
                    put("paymentMode", e.paymentMode)
                    put("notes", e.notes)
                    put("createdAtMillis", e.createdAt?.toDate()?.time ?: 0L)
                    put("updatedAtMillis", e.updatedAt?.toDate()?.time ?: 0L)
                })
            }
        })
        root.put("staff", JSONArray().apply {
            bundle.staff.forEach { st ->
                put(JSONObject().apply {
                    put("id", st.id)
                    put("name", st.name)
                    put("phone", st.phone)
                    put("role", st.role)
                    put("permissions", st.permissions)
                    put("attendanceStatus", st.attendanceStatus)
                    put("monthlySalary", st.monthlySalary)
                    put("salesTotal", st.salesTotal)
                    put("createdAtMillis", st.createdAt?.toDate()?.time ?: 0L)
                    put("updatedAtMillis", st.updatedAt?.toDate()?.time ?: 0L)
                })
            }
        })
        root.put("orderList", JSONObject().apply {
            put("items", JSONArray().apply {
                bundle.orderList.items.forEach { item ->
                    put(JSONObject().apply {
                        put("id", item.id)
                        put("productId", item.productId)
                        put("name", item.name)
                        put("unit", item.unit)
                        put("currentStock", item.currentStock)
                        put("minStock", item.minStock)
                        put("orderQty", item.orderQty)
                        put("supplierId", item.supplierId)
                        put("supplierName", item.supplierName)
                        put("supplierPhone", item.supplierPhone)
                        put("isManual", item.isManual)
                    })
                }
            })
            put("dismissedProductIds", JSONArray(bundle.orderList.dismissedProductIds.toList()))
            put("maintainQtyByProductId", JSONObject(bundle.orderList.maintainQtyByProductId))
        })
        root.put("retailOps", encodeRetailOpsJson(bundle.retailOps))
        root.put("upiOps", encodeUpiSnapshotJson(bundle.upiOps))
        return root.toString(2)
    }

    fun parseAndValidateBackup(jsonString: String): Result<ShopBackupBundle> {
        return runCatching {
            val trimmed = jsonString.trim()
            require(trimmed.startsWith("{")) { "Invalid backup file: expected JSON object." }
            val root = JSONObject(trimmed)
            val version = root.optInt("schemaVersion", 0)
            require(version in 1..CURRENT_BACKUP_SCHEMA_VERSION) {
                "Unsupported backup schema version ($version)."
            }
            require(root.has("products") && root.opt("products") is JSONArray) {
                "Backup file is missing valid 'products' section."
            }
            // Validate types of optional sections when present (accepts older v1 files lacking newer keys)
            requireObjectIfPresent(root, "shop")
            requireArrayIfPresent(root, "bills")
            requireArrayIfPresent(root, "customers")
            requireArrayIfPresent(root, "ledger")
            requireArrayIfPresent(root, "suppliers")
            requireArrayIfPresent(root, "purchaseOrders")
            requireArrayIfPresent(root, "expenses")
            requireArrayIfPresent(root, "staff")
            requireObjectIfPresent(root, "orderList")
            requireObjectIfPresent(root, "retailOps")
            requireObjectIfPresent(root, "upiOps")

            val shopObj = root.optJSONObject("shop") ?: JSONObject()
            val shop = ShopSettings(
                shopName = shopObj.optString("shopName", "My Dukan").ifBlank { "My Dukan" },
                ownerName = shopObj.optString("ownerName", ""),
                phone = shopObj.optString("phone", ""),
                address = shopObj.optString("address", ""),
                upiId = shopObj.optString("upiId", ""),
                gstNumber = shopObj.optString("gstNumber", ""),
                printerWidth = if (shopObj.optString("printerWidth") == "80mm") "80mm" else "58mm",
                reminderTemplate = shopObj.optString("reminderTemplate", ""),
                createdAt = timestampOrNull(shopObj.optLong("createdAtMillis", 0L)),
                updatedAt = timestampOrNull(shopObj.optLong("updatedAtMillis", 0L))
            )

            val prodArr = root.optJSONArray("products") ?: JSONArray()
            val products = buildList {
                for (i in 0 until prodArr.length()) {
                    val o = prodArr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isEmpty()) continue
                    val histArr = o.optJSONArray("priceHistory") ?: JSONArray()
                    val hist = buildList {
                        for (h in 0 until histArr.length()) {
                            val v = histArr.optString(h)
                            if (v.isNotBlank()) add(v)
                        }
                    }
                    add(
                        Product(
                            id = o.optString("id"),
                            name = name,
                            sku = o.optString("sku"),
                            category = o.optString("category", "General").ifBlank { "General" },
                            brand = o.optString("brand"),
                            variant = o.optString("variant"),
                            unit = o.optString("unit", "pcs").ifBlank { "pcs" },
                            purchasePrice = safeFiniteDouble(o, "purchasePrice").coerceAtLeast(0.0),
                            sellingPrice = safeFiniteDouble(o, "sellingPrice").coerceAtLeast(0.0),
                            mrp = safeFiniteDouble(o, "mrp").coerceAtLeast(0.0),
                            gstPercent = safeFiniteDouble(o, "gstPercent").coerceIn(0.0, 100.0),
                            stockQty = safeFiniteDouble(o, "stockQty").coerceAtLeast(0.0),
                            minStock = safeFiniteDouble(o, "minStock", 5.0).coerceAtLeast(0.0),
                            damagedQty = safeFiniteDouble(o, "damagedQty").coerceAtLeast(0.0),
                            batchNo = o.optString("batchNo"),
                            expiryDate = o.optString("expiryDate"),
                            supplierId = o.optString("supplierId"),
                            supplierName = o.optString("supplierName"),
                            priceHistory = hist,
                            publishedOnline = o.optBoolean("publishedOnline", true),
                            createdAt = timestampOrNull(o.optLong("createdAtMillis", 0L)),
                            updatedAt = timestampOrNull(o.optLong("updatedAtMillis", 0L))
                        )
                    )
                }
            }

            val billsArr = root.optJSONArray("bills") ?: JSONArray()
            val bills = buildList {
                for (i in 0 until billsArr.length()) {
                    val o = billsArr.optJSONObject(i) ?: continue
                    val itemsArr = o.optJSONArray("itemsSummary") ?: JSONArray()
                    val items = buildList { for (k in 0 until itemsArr.length()) add(itemsArr.optString(k)) }
                    val createdMs = o.optLong("createdAtMillis", 0L)
                    val updatedMs = o.optLong("updatedAtMillis", 0L)
                    add(
                        Bill(
                            id = o.optString("id"),
                            billNumber = o.optString("billNumber").ifBlank { "INV-BAK-${i + 1}" },
                            customerId = o.optString("customerId"),
                            customerName = o.optString("customerName").ifBlank { "Walk-in" },
                            paymentMode = o.optString("paymentMode", "CASH"),
                            status = o.optString("status", "COMPLETED"),
                            subtotal = safeFiniteDouble(o, "subtotal").coerceAtLeast(0.0),
                            discount = safeFiniteDouble(o, "discount").coerceAtLeast(0.0),
                            taxAmount = safeFiniteDouble(o, "taxAmount").coerceAtLeast(0.0),
                            totalAmount = safeFiniteDouble(o, "totalAmount").coerceAtLeast(0.0),
                            paidAmount = safeFiniteDouble(o, "paidAmount").coerceAtLeast(0.0),
                            dueAmount = safeFiniteDouble(o, "dueAmount").coerceAtLeast(0.0),
                            totalCost = safeFiniteDouble(o, "totalCost").coerceAtLeast(0.0),
                            grossProfit = safeFiniteDouble(o, "grossProfit"),
                            itemCount = o.optInt("itemCount", 0).coerceAtLeast(0),
                            itemsSummary = items,
                            notes = o.optString("notes"),
                            createdAt = timestampOrNull(createdMs),
                            updatedAt = timestampOrNull(updatedMs)
                        )
                    )
                }
            }

            val custArr = root.optJSONArray("customers") ?: JSONArray()
            val customers = buildList {
                for (i in 0 until custArr.length()) {
                    val o = custArr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(
                        Customer(
                            id = o.optString("id"),
                            name = name,
                            phone = o.optString("phone"),
                            groupName = o.optString("groupName", "REGULAR").ifBlank { "REGULAR" },
                            discountPercent = safeFiniteDouble(o, "discountPercent").coerceIn(0.0, 50.0),
                            totalPurchased = safeFiniteDouble(o, "totalPurchased").coerceAtLeast(0.0),
                            udhaarBalance = safeFiniteDouble(o, "udhaarBalance").coerceAtLeast(0.0),
                            loyaltyPoints = o.optInt("loyaltyPoints", 0).coerceAtLeast(0),
                            lastReminderNote = o.optString("lastReminderNote"),
                            lastPurchaseNote = o.optString("lastPurchaseNote"),
                            autoReminderEnabled = o.optBoolean("autoReminderEnabled", true),
                            dueDateMillis = o.optLong("dueDateMillis", 0L).coerceAtLeast(0L),
                            duePeriodDays = o.optInt("duePeriodDays", 7).coerceIn(1, 365),
                            lastAutoReminderAtMillis = o.optLong("lastAutoReminderAtMillis", 0L).coerceAtLeast(0L),
                            reminderMessageTemplate = o.optString("reminderMessageTemplate"),
                            createdAt = timestampOrNull(o.optLong("createdAtMillis", 0L)),
                            updatedAt = timestampOrNull(o.optLong("updatedAtMillis", 0L))
                        )
                    )
                }
            }

            val ledgerArr = root.optJSONArray("ledger") ?: JSONArray()
            val ledger = buildList {
                for (i in 0 until ledgerArr.length()) {
                    val o = ledgerArr.optJSONObject(i) ?: continue
                    val createdMs = o.optLong("createdAtMillis", 0L)
                    val updatedMs = o.optLong("updatedAtMillis", 0L)
                    add(
                        LedgerEntry(
                            id = o.optString("id"),
                            customerId = o.optString("customerId"),
                            customerName = o.optString("customerName"),
                            entryType = o.optString("entryType", "UDHAAR"),
                            amount = safeFiniteDouble(o, "amount").coerceAtLeast(0.0),
                            paymentMode = o.optString("paymentMode", "CASH"),
                            note = o.optString("note"),
                            dueDays = o.optInt("dueDays", 0).coerceIn(0, 365),
                            createdAt = timestampOrNull(createdMs),
                            updatedAt = timestampOrNull(updatedMs)
                        )
                    )
                }
            }

            val supArr = root.optJSONArray("suppliers") ?: JSONArray()
            val suppliers = buildList {
                for (i in 0 until supArr.length()) {
                    val o = supArr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(
                        Supplier(
                            id = o.optString("id"),
                            name = name,
                            phone = o.optString("phone"),
                            category = o.optString("category"),
                            address = o.optString("address"),
                            outstandingBalance = safeFiniteDouble(o, "outstandingBalance").coerceAtLeast(0.0),
                            notes = o.optString("notes"),
                            createdAt = timestampOrNull(o.optLong("createdAtMillis", 0L)),
                            updatedAt = timestampOrNull(o.optLong("updatedAtMillis", 0L))
                        )
                    )
                }
            }

            val poArr = root.optJSONArray("purchaseOrders") ?: JSONArray()
            val pos = buildList {
                for (i in 0 until poArr.length()) {
                    val o = poArr.optJSONObject(i) ?: continue
                    val itemsArr = o.optJSONArray("itemsSummary") ?: JSONArray()
                    val items = buildList { for (k in 0 until itemsArr.length()) add(itemsArr.optString(k)) }
                    val createdMs = o.optLong("createdAtMillis", 0L)
                    val updatedMs = o.optLong("updatedAtMillis", 0L)
                    add(
                        PurchaseOrder(
                            id = o.optString("id"),
                            poNumber = o.optString("poNumber"),
                            supplierId = o.optString("supplierId"),
                            supplierName = o.optString("supplierName"),
                            status = o.optString("status", "ORDERED"),
                            totalAmount = safeFiniteDouble(o, "totalAmount").coerceAtLeast(0.0),
                            paidAmount = safeFiniteDouble(o, "paidAmount").coerceAtLeast(0.0),
                            dueAmount = safeFiniteDouble(o, "dueAmount").coerceAtLeast(0.0),
                            itemCount = o.optInt("itemCount", 0).coerceAtLeast(0),
                            itemsSummary = items,
                            invoiceRef = o.optString("invoiceRef"),
                            notes = o.optString("notes"),
                            createdAt = timestampOrNull(createdMs),
                            updatedAt = timestampOrNull(updatedMs)
                        )
                    )
                }
            }

            val expArr = root.optJSONArray("expenses") ?: JSONArray()
            val expenses = buildList {
                for (i in 0 until expArr.length()) {
                    val o = expArr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    if (title.isEmpty()) continue
                    val createdMs = o.optLong("createdAtMillis", 0L)
                    val updatedMs = o.optLong("updatedAtMillis", 0L)
                    add(
                        Expense(
                            id = o.optString("id"),
                            title = title,
                            category = o.optString("category", "OTHER"),
                            amount = safeFiniteDouble(o, "amount").coerceAtLeast(0.0),
                            paymentMode = o.optString("paymentMode", "CASH"),
                            notes = o.optString("notes"),
                            createdAt = timestampOrNull(createdMs),
                            updatedAt = timestampOrNull(updatedMs)
                        )
                    )
                }
            }

            val staffArr = root.optJSONArray("staff") ?: JSONArray()
            val staff = buildList {
                for (i in 0 until staffArr.length()) {
                    val o = staffArr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(
                        StaffMember(
                            id = o.optString("id"),
                            name = name,
                            phone = o.optString("phone"),
                            role = o.optString("role", "CASHIER"),
                            permissions = o.optString("permissions", "POS"),
                            attendanceStatus = o.optString("attendanceStatus", "PRESENT"),
                            monthlySalary = safeFiniteDouble(o, "monthlySalary").coerceAtLeast(0.0),
                            salesTotal = safeFiniteDouble(o, "salesTotal").coerceAtLeast(0.0),
                            createdAt = timestampOrNull(o.optLong("createdAtMillis", 0L)),
                            updatedAt = timestampOrNull(o.optLong("updatedAtMillis", 0L))
                        )
                    )
                }
            }

            val orderObj = root.optJSONObject("orderList") ?: JSONObject()
            val olItemsArr = orderObj.optJSONArray("items") ?: JSONArray()
            val olItems = buildList {
                for (i in 0 until olItemsArr.length()) {
                    val o = olItemsArr.optJSONObject(i) ?: continue
                    add(
                        OrderListItem(
                            id = o.optString("id"),
                            productId = o.optString("productId"),
                            name = o.optString("name"),
                            unit = o.optString("unit", "pcs"),
                            currentStock = safeFiniteDouble(o, "currentStock").coerceAtLeast(0.0),
                            minStock = safeFiniteDouble(o, "minStock", 5.0).coerceAtLeast(0.0),
                            orderQty = safeFiniteDouble(o, "orderQty").coerceAtLeast(0.0),
                            supplierId = o.optString("supplierId"),
                            supplierName = o.optString("supplierName"),
                            supplierPhone = o.optString("supplierPhone"),
                            isManual = o.optBoolean("isManual", false)
                        )
                    )
                }
            }
            val disArr = orderObj.optJSONArray("dismissedProductIds") ?: JSONArray()
            val disSet = buildSet {
                for (i in 0 until disArr.length()) {
                    val id = disArr.optString(i)
                    if (id.isNotBlank()) add(id)
                }
            }
            val maintObj = orderObj.optJSONObject("maintainQtyByProductId") ?: JSONObject()
            val maintMap = buildMap {
                val keys = maintObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = safeFiniteDouble(maintObj, k)
                    if (v > 0.0) put(k, v)
                }
            }

            val retailOps = root.optJSONObject("retailOps")?.let(::decodeRetailOpsJson) ?: RetailOpsSnapshot()
            val upiOps = root.optJSONObject("upiOps")?.let(::decodeUpiSnapshotJson) ?: UpiPaymentSnapshot()

            ShopBackupBundle(
                schemaVersion = version,
                exportedAtMillis = root.optLong("exportedAtMillis", 0L).coerceAtLeast(0L),
                shop = shop,
                products = products,
                bills = bills,
                customers = customers,
                ledger = ledger,
                suppliers = suppliers,
                purchaseOrders = pos,
                expenses = expenses,
                staff = staff,
                orderList = OrderListSnapshot(olItems, disSet, maintMap),
                retailOps = retailOps,
                upiOps = upiOps
            )
        }
    }

    fun buildBackupRestorePreview(
        bundle: ShopBackupBundle,
        existingProducts: List<Product>,
        existingBills: List<Bill>,
        existingCustomers: List<Customer>,
        existingSuppliers: List<Supplier>,
        existingLedger: List<LedgerEntry> = emptyList()
    ): BackupRestorePreview {
        val prodImport = filterDuplicateSafeProducts(bundle.products, existingProducts)
        val existingBillsByNum = existingBills.groupBy { it.billNumber.trim().uppercase() }
        var newBills = 0
        var duplicateBills = 0
        var collisionBills = 0
        bundle.bills.forEach { b ->
            val key = b.billNumber.trim().uppercase()
            val matches = existingBillsByNum[key].orEmpty()
            when {
                matches.isEmpty() -> newBills++
                matches.any { ex ->
                    BackupRestorePlanner.isSameFinancialBill(b, ex, ex.customerId)
                } -> duplicateBills++
                else -> collisionBills++
            }
        }

        val existingCustKeys = existingCustomers.map {
            BackupRestorePlanner.customerMatchKey(it)
        }.toSet()
        val newCustomers = bundle.customers.count {
            BackupRestorePlanner.customerMatchKey(it) !in existingCustKeys
        }

        val existingSupKeys = existingSuppliers.map { it.name.trim().lowercase() }.toSet()
        val newSuppliers = bundle.suppliers.count { it.name.trim().lowercase() !in existingSupKeys }

        val ledgerPlan = BackupRestorePlanner.planLedgerRestore(
            backupLedger = bundle.ledger,
            existingLedger = existingLedger,
            customerIdMap = emptyMap()
        )
        val pendingCount = bundle.retailOps.customerTransactions.count { it.syncStatus != SyncStatus.SYNCED } +
            bundle.upiOps.auditHistory.count { it.syncStatus != SyncStatus.SYNCED } +
            bundle.retailOps.loyaltyEvents.count { it.syncStatus != SyncStatus.SYNCED }

        val warnings = mutableListOf<String>()
        if (bundle.schemaVersion < CURRENT_BACKUP_SCHEMA_VERSION) {
            warnings += "Older v${bundle.schemaVersion} backup detected — it will be upgraded safely during restore."
        }
        if (prodImport.skippedDuplicates.isNotEmpty()) {
            warnings += "${prodImport.skippedDuplicates.size} products already exist by barcode/name and will be skipped safely."
        }
        if (duplicateBills > 0) {
            warnings += "$duplicateBills existing invoice numbers will be skipped to avoid duplicate billing."
        }
        if (collisionBills > 0) {
            warnings += "$collisionBills invoice number collision(s) detected with different totals — they will be preserved under collision-safe numbers."
        }
        if (pendingCount > 0) {
            warnings += "$pendingCount record(s) had pending cloud sync in this backup and will be preserved without blindly replaying stale mutations."
        }
        if (bundle.upiOps.settings.detectionEnabled) {
            warnings += "Re-enable Google Pay Notification Access in Android Settings on a new device."
        }

        return BackupRestorePreview(
            schemaVersion = bundle.schemaVersion,
            exportedAtMillis = bundle.exportedAtMillis,
            shopName = bundle.shop.shopName,
            productCount = bundle.products.size,
            newProductCount = prodImport.uniqueProductsToInsert.size,
            duplicateProductCount = prodImport.skippedDuplicates.size,
            billCount = bundle.bills.size,
            newBillCount = newBills,
            customerCount = bundle.customers.size,
            newCustomerCount = newCustomers,
            supplierCount = bundle.suppliers.size,
            newSupplierCount = newSuppliers,
            purchaseOrderCount = bundle.purchaseOrders.size,
            expenseCount = bundle.expenses.size,
            staffCount = bundle.staff.size,
            ledgerCount = bundle.ledger.size,
            stockBatchCount = bundle.retailOps.stockBatches.size,
            stockMovementCount = bundle.retailOps.stockMovements.size,
            refundCount = bundle.retailOps.refundRecords.size,
            supplierPaymentCount = bundle.retailOps.supplierPayments.size,
            orderListCount = bundle.orderList.items.size,
            warnings = warnings,
            upiAuditCount = bundle.upiOps.auditHistory.size,
            upiDetectedCount = bundle.upiOps.detectedPayments.size,
            collisionBillCount = collisionBills,
            pendingSyncRecordCount = pendingCount,
            ledgerDuplicateCount = ledgerPlan.skippedDuplicateCount,
            newLedgerCount = ledgerPlan.toInsert.size,
            loyaltyEventCount = bundle.retailOps.loyaltyEvents.size,
            whatsappOrderCount = bundle.retailOps.whatsappOrders.size,
            staffAttendanceCount = bundle.retailOps.staffAttendance.size,
            staffShiftCount = bundle.retailOps.staffShifts.size,
            expenseBudgetCount = bundle.retailOps.expenseBudgets.size
        )
    }
}
