package com.example.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import com.example.data.Bill
import com.example.data.CartItem
import com.example.data.Customer
import com.example.data.Expense
import com.example.data.NotebookImportEntryEntity
import com.example.data.PendingSyncDao
import com.example.data.PendingSyncMutationEntity
import com.example.data.PoLineParsed
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.ShopSettings
import com.example.data.StaffMember
import com.example.data.Supplier
import com.example.data.UdhaarDisputeEntity
import com.example.data.VerifiedUdhaarRecordEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

private const val SYNC_TAG = "OfflineSync"

interface RemoteMutationGateway {
    suspend fun waitForPendingRemoteWrites(timeoutMs: Long = 8_000L): Boolean
    suspend fun checkDocumentSyncedOnServer(uid: String, collection: String, docId: String): Boolean?
    suspend fun replayMutation(uid: String, mutation: PendingSyncMutationEntity): Result<RemoteDispatchOutcome>
}

object OfflineMutationPayloadCodec {
    fun encodeStringList(items: List<String>): String = JSONArray(items).toString()

    fun decodeStringList(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) add(v)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun encodeCreateBill(
        billId: String,
        ledgerId: String,
        cart: List<CartItem>,
        customer: Customer?,
        paymentMode: String,
        discountAmount: Double,
        paidAmountInput: Double,
        notes: String,
        billSequence: Int,
        dueDays: Int,
        pointsRedeemed: Int,
        nextBatchByProductId: Map<String, Pair<String, String>>,
        loyaltyPointsEarnedOverride: Int? = null,
        totalCostOverride: Double? = null
    ): String = JSONObject().apply {
        put("billId", billId)
        put("ledgerId", ledgerId)
        put("paymentMode", paymentMode)
        put("discountAmount", discountAmount)
        put("paidAmountInput", paidAmountInput)
        put("notes", notes)
        put("billSequence", billSequence)
        put("dueDays", dueDays)
        put("pointsRedeemed", pointsRedeemed)
        if (loyaltyPointsEarnedOverride != null) {
            put("loyaltyPointsEarnedOverride", loyaltyPointsEarnedOverride)
        }
        if (totalCostOverride != null) {
            put("totalCostOverride", totalCostOverride)
        }
        if (customer != null) {
            put("customer", encodeCustomer(customer))
        }
        put("cart", JSONArray().apply {
            cart.forEach { item ->
                put(JSONObject().apply {
                    put("product", encodeProduct(item.product))
                    put("qty", item.qty)
                    if (item.customSellingPrice != null) {
                        put("customSellingPrice", item.customSellingPrice)
                    }
                })
            }
        })
        put("nextBatches", JSONObject().apply {
            nextBatchByProductId.forEach { (pid, pair) ->
                put(pid, JSONObject().apply {
                    put("batchNo", pair.first)
                    put("expiryDate", pair.second)
                })
            }
        })
    }.toString()

    fun encodeRecordBillPayment(
        ledgerId: String,
        bill: Bill,
        customer: Customer?,
        amountReceived: Double,
        paymentMethod: String,
        note: String
    ): String = JSONObject().apply {
        put("ledgerId", ledgerId)
        put("bill", encodeBill(bill))
        if (customer != null) put("customer", encodeCustomer(customer))
        put("amountReceived", amountReceived)
        put("paymentMethod", paymentMethod)
        put("note", note)
    }.toString()

    fun encodeReturnOrExchange(
        ledgerId: String,
        bill: Bill,
        productsById: Map<String, Product>,
        customer: Customer?,
        exchange: Boolean,
        note: String,
        loyaltyPointsDeltaOverride: Int = 0
    ): String = JSONObject().apply {
        put("ledgerId", ledgerId)
        put("bill", encodeBill(bill))
        if (customer != null) put("customer", encodeCustomer(customer))
        put("exchange", exchange)
        put("note", note)
        if (loyaltyPointsDeltaOverride != 0) {
            put("loyaltyPointsDeltaOverride", loyaltyPointsDeltaOverride)
        }
        put("products", JSONArray().apply {
            productsById.values.forEach { put(encodeProduct(it)) }
        })
    }.toString()

    fun encodeKhataEntry(
        ledgerId: String,
        customer: Customer,
        entryType: String,
        amount: Double,
        paymentMode: String,
        note: String,
        dueDays: Int
    ): String = JSONObject().apply {
        put("ledgerId", ledgerId)
        put("customer", encodeCustomer(customer))
        put("entryType", entryType)
        put("amount", amount)
        put("paymentMode", paymentMode)
        put("note", note)
        put("dueDays", dueDays)
    }.toString()

    fun encodeNotebookImport(
        batchId: String,
        rows: List<NotebookImportEntryEntity>,
        customersById: Map<String, Customer>,
        preallocatedLedgerIds: Map<String, String>
    ): String = JSONObject().apply {
        put("batchId", batchId)
        put("rows", JSONArray().apply {
            rows.forEach { r ->
                put(JSONObject().apply {
                    put("entryId", r.entryId)
                    put("batchId", r.batchId)
                    put("pageId", r.pageId)
                    put("entryKind", r.entryKind)
                    put("customerId", r.customerId)
                    put("customerNameRaw", r.customerNameRaw)
                    put("dateIso", r.dateIso)
                    put("productNameRaw", r.productNameRaw)
                    put("qty", r.qty)
                    put("unit", r.unit)
                    put("totalAmount", r.totalAmount)
                    put("paidAmount", r.paidAmount)
                    put("paymentMode", r.paymentMode)
                    put("balanceHint", r.balanceHint)
                    put("status", r.status)
                    put("duplicateFingerprint", r.duplicateFingerprint)
                    put("linkedLedgerId", preallocatedLedgerIds[r.entryId].orEmpty().ifBlank { r.linkedLedgerId })
                })
            }
        })
        put("customers", JSONArray().apply {
            customersById.values.forEach { put(encodeCustomer(it)) }
        })
    }.toString()

    fun encodeAdjustStock(product: Product, newStock: Double, addDamaged: Double): String = JSONObject().apply {
        put("product", encodeProduct(product))
        put("newStock", newStock)
        put("addDamaged", addDamaged)
    }.toString()

    fun encodeBulkProducts(
        items: List<Product>,
        docIdsByIndex: List<String>
    ): String = JSONObject().apply {
        put("items", JSONArray().apply { items.forEach { put(encodeProduct(it)) } })
        put("docIds", JSONArray(docIdsByIndex))
    }.toString()

    fun encodeCreatePo(
        poId: String,
        supplierId: String,
        supplierName: String,
        lines: List<PoLineParsed>,
        paidAmount: Double,
        invoiceRef: String,
        notes: String,
        poSequence: Int
    ): String = JSONObject().apply {
        put("poId", poId)
        put("supplierId", supplierId)
        put("supplierName", supplierName)
        put("lines", encodePoLines(lines))
        put("paidAmount", paidAmount)
        put("invoiceRef", invoiceRef)
        put("notes", notes)
        put("poSequence", poSequence)
    }.toString()

    fun encodeUpdatePoStatus(
        po: PurchaseOrder,
        newStatus: String,
        productsById: Map<String, Product>,
        supplier: Supplier?
    ): String = JSONObject().apply {
        put("po", encodePurchaseOrder(po))
        put("newStatus", newStatus)
        put("products", JSONArray().apply { productsById.values.forEach { put(encodeProduct(it)) } })
        if (supplier != null) put("supplier", encodeSupplier(supplier))
    }.toString()

    fun encodeSupplierPayment(supplier: Supplier, amount: Double): String = JSONObject().apply {
        put("supplier", encodeSupplier(supplier))
        put("amount", amount)
    }.toString()

    fun encodeAutoReminder(customer: Customer, enabled: Boolean): String = JSONObject().apply {
        put("customer", encodeCustomer(customer))
        put("enabled", enabled)
    }.toString()

    fun encodeMarkReminderSent(
        logId: String,
        customer: Customer,
        note: String,
        channel: String,
        status: String,
        message: String
    ): String = JSONObject().apply {
        put("logId", logId)
        put("customer", encodeCustomer(customer))
        put("note", note)
        put("channel", channel)
        put("status", status)
        put("message", message)
    }.toString()

    fun encodeSettingsMutation(settings: ShopSettings, exists: Boolean): String = JSONObject().apply {
        put("settings", encodeSettings(settings))
        put("exists", exists)
    }.toString()

    fun encodeVerifiedUdhaarRecord(r: VerifiedUdhaarRecordEntity, forceUpdate: Boolean = false): String = JSONObject().apply {
        put("ackId", r.ackId)
        put("userId", r.userId)
        put("billId", r.billId)
        put("billNumber", r.billNumber)
        put("billVersion", r.billVersion)
        put("customerId", r.customerId)
        put("customerName", r.customerName)
        put("customerPhone", r.customerPhone)
        put("status", r.status)
        put("ackMethod", r.ackMethod)
        put("itemsSnapshotJson", r.itemsSnapshotJson)
        put("subtotal", r.subtotal)
        put("discountAmount", r.discountAmount)
        put("taxAmount", r.taxAmount)
        put("totalBillAmount", r.totalBillAmount)
        put("paidAtBillTime", r.paidAtBillTime)
        put("previousOutstandingBalance", r.previousOutstandingBalance)
        put("newCreditAmount", r.newCreditAmount)
        put("consentStatement", r.consentStatement)
        put("signatureRelativePath", r.signatureRelativePath)
        put("signatureSha256", r.signatureSha256)
        put("customerAckAtMillis", r.customerAckAtMillis)
        put("shopkeeperUid", r.shopkeeperUid)
        put("shopkeeperEmail", r.shopkeeperEmail)
        put("shopkeeperConfirmedAtMillis", r.shopkeeperConfirmedAtMillis)
        put("supersedesAckId", r.supersedesAckId)
        put("supersededByAckId", r.supersededByAckId)
        put("supersededReason", r.supersededReason)
        put("receiptNumber", r.receiptNumber)
        put("notes", r.notes)
        put("syncStatus", r.syncStatus)
        put("idempotencyKey", r.idempotencyKey)
        put("createdAtMillis", r.createdAtMillis)
        put("updatedAtMillis", r.updatedAtMillis)
        put("forceUpdate", forceUpdate)
    }.toString()

    fun decodeVerifiedUdhaarRecord(o: JSONObject): VerifiedUdhaarRecordEntity = VerifiedUdhaarRecordEntity(
        ackId = o.optString("ackId"),
        userId = o.optString("userId"),
        billId = o.optString("billId"),
        billNumber = o.optString("billNumber"),
        billVersion = o.optInt("billVersion", 1),
        customerId = o.optString("customerId"),
        customerName = o.optString("customerName"),
        customerPhone = o.optString("customerPhone"),
        status = o.optString("status", UdhaarAckStatus.PENDING),
        ackMethod = o.optString("ackMethod", UdhaarAckMethod.NONE),
        itemsSnapshotJson = o.optString("itemsSnapshotJson", "[]"),
        subtotal = o.optDouble("subtotal", 0.0),
        discountAmount = o.optDouble("discountAmount", 0.0),
        taxAmount = o.optDouble("taxAmount", 0.0),
        totalBillAmount = o.optDouble("totalBillAmount", 0.0),
        paidAtBillTime = o.optDouble("paidAtBillTime", 0.0),
        previousOutstandingBalance = o.optDouble("previousOutstandingBalance", 0.0),
        newCreditAmount = o.optDouble("newCreditAmount", 0.0),
        consentStatement = o.optString("consentStatement"),
        signatureRelativePath = o.optString("signatureRelativePath"),
        signatureSha256 = o.optString("signatureSha256"),
        customerAckAtMillis = o.optLong("customerAckAtMillis", 0L),
        shopkeeperUid = o.optString("shopkeeperUid"),
        shopkeeperEmail = o.optString("shopkeeperEmail"),
        shopkeeperConfirmedAtMillis = o.optLong("shopkeeperConfirmedAtMillis", 0L),
        supersedesAckId = o.optString("supersedesAckId"),
        supersededByAckId = o.optString("supersededByAckId"),
        supersededReason = o.optString("supersededReason"),
        receiptNumber = o.optString("receiptNumber"),
        notes = o.optString("notes"),
        syncStatus = o.optString("syncStatus", SyncStatus.LOCAL_QUEUED),
        idempotencyKey = o.optString("idempotencyKey"),
        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
        updatedAtMillis = o.optLong("updatedAtMillis", System.currentTimeMillis())
    )

    fun encodeUdhaarDispute(d: UdhaarDisputeEntity, forceUpdate: Boolean = false): String = JSONObject().apply {
        put("disputeId", d.disputeId)
        put("userId", d.userId)
        put("ackId", d.ackId)
        put("billId", d.billId)
        put("billNumber", d.billNumber)
        put("billVersion", d.billVersion)
        put("customerId", d.customerId)
        put("customerName", d.customerName)
        put("category", d.category)
        put("status", d.status)
        put("description", d.description)
        put("resolutionNotes", d.resolutionNotes)
        put("openedAtMillis", d.openedAtMillis)
        put("updatedAtMillis", d.updatedAtMillis)
        put("resolvedAtMillis", d.resolvedAtMillis)
        put("syncStatus", d.syncStatus)
        put("idempotencyKey", d.idempotencyKey)
        put("forceUpdate", forceUpdate)
    }.toString()

    fun decodeUdhaarDispute(o: JSONObject): UdhaarDisputeEntity = UdhaarDisputeEntity(
        disputeId = o.optString("disputeId"),
        userId = o.optString("userId"),
        ackId = o.optString("ackId"),
        billId = o.optString("billId"),
        billNumber = o.optString("billNumber"),
        billVersion = o.optInt("billVersion", 1),
        customerId = o.optString("customerId"),
        customerName = o.optString("customerName"),
        category = o.optString("category", UdhaarDisputeCategory.OTHER_CLARIFICATION),
        status = o.optString("status", UdhaarDisputeStatus.OPEN),
        description = o.optString("description"),
        resolutionNotes = o.optString("resolutionNotes"),
        openedAtMillis = o.optLong("openedAtMillis", System.currentTimeMillis()),
        updatedAtMillis = o.optLong("updatedAtMillis", System.currentTimeMillis()),
        resolvedAtMillis = o.optLong("resolvedAtMillis", 0L),
        syncStatus = o.optString("syncStatus", SyncStatus.LOCAL_QUEUED),
        idempotencyKey = o.optString("idempotencyKey")
    )

    fun encodeProduct(p: Product): JSONObject = JSONObject().apply {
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
    }

    fun decodeProduct(o: JSONObject): Product = Product(
        id = o.optString("id"),
        name = o.optString("name"),
        sku = o.optString("sku"),
        category = o.optString("category", "General"),
        brand = o.optString("brand"),
        variant = o.optString("variant"),
        unit = o.optString("unit", "pcs"),
        purchasePrice = o.optDouble("purchasePrice", 0.0),
        sellingPrice = o.optDouble("sellingPrice", 0.0),
        mrp = o.optDouble("mrp", 0.0),
        gstPercent = o.optDouble("gstPercent", 0.0),
        stockQty = o.optDouble("stockQty", 0.0),
        minStock = o.optDouble("minStock", 5.0),
        damagedQty = o.optDouble("damagedQty", 0.0),
        batchNo = o.optString("batchNo"),
        expiryDate = o.optString("expiryDate"),
        supplierId = o.optString("supplierId"),
        supplierName = o.optString("supplierName"),
        priceHistory = buildList {
            val arr = o.optJSONArray("priceHistory") ?: JSONArray()
            for (i in 0 until arr.length()) add(arr.optString(i))
        },
        publishedOnline = o.optBoolean("publishedOnline", true)
    )

    fun encodeCustomer(c: Customer): JSONObject = JSONObject().apply {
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
    }

    fun decodeCustomer(o: JSONObject): Customer = Customer(
        id = o.optString("id"),
        name = o.optString("name"),
        phone = o.optString("phone"),
        groupName = o.optString("groupName", "REGULAR"),
        discountPercent = o.optDouble("discountPercent", 0.0),
        totalPurchased = o.optDouble("totalPurchased", 0.0),
        udhaarBalance = o.optDouble("udhaarBalance", 0.0),
        loyaltyPoints = o.optInt("loyaltyPoints", 0),
        lastReminderNote = o.optString("lastReminderNote"),
        lastPurchaseNote = o.optString("lastPurchaseNote"),
        autoReminderEnabled = o.optBoolean("autoReminderEnabled", true),
        dueDateMillis = o.optLong("dueDateMillis", 0L),
        duePeriodDays = o.optInt("duePeriodDays", 7),
        lastAutoReminderAtMillis = o.optLong("lastAutoReminderAtMillis", 0L),
        reminderMessageTemplate = o.optString("reminderMessageTemplate")
    )

    fun encodeBill(b: Bill): JSONObject = JSONObject().apply {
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
    }

    fun decodeBill(o: JSONObject): Bill = Bill(
        id = o.optString("id"),
        billNumber = o.optString("billNumber"),
        customerId = o.optString("customerId"),
        customerName = o.optString("customerName", "Walk-in"),
        paymentMode = o.optString("paymentMode", "CASH"),
        status = o.optString("status", "COMPLETED"),
        subtotal = o.optDouble("subtotal", 0.0),
        discount = o.optDouble("discount", 0.0),
        taxAmount = o.optDouble("taxAmount", 0.0),
        totalAmount = o.optDouble("totalAmount", 0.0),
        paidAmount = o.optDouble("paidAmount", 0.0),
        dueAmount = o.optDouble("dueAmount", 0.0),
        totalCost = o.optDouble("totalCost", 0.0),
        grossProfit = o.optDouble("grossProfit", 0.0),
        itemCount = o.optInt("itemCount", 0),
        itemsSummary = buildList {
            val arr = o.optJSONArray("itemsSummary") ?: JSONArray()
            for (i in 0 until arr.length()) add(arr.optString(i))
        },
        notes = o.optString("notes")
    )

    fun encodeSupplier(s: Supplier): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("name", s.name)
        put("phone", s.phone)
        put("category", s.category)
        put("address", s.address)
        put("outstandingBalance", s.outstandingBalance)
        put("notes", s.notes)
    }

    fun decodeSupplier(o: JSONObject): Supplier = Supplier(
        id = o.optString("id"),
        name = o.optString("name"),
        phone = o.optString("phone"),
        category = o.optString("category"),
        address = o.optString("address"),
        outstandingBalance = o.optDouble("outstandingBalance", 0.0),
        notes = o.optString("notes")
    )

    fun encodePurchaseOrder(po: PurchaseOrder): JSONObject = JSONObject().apply {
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
    }

    fun decodePurchaseOrder(o: JSONObject): PurchaseOrder = PurchaseOrder(
        id = o.optString("id"),
        poNumber = o.optString("poNumber"),
        supplierId = o.optString("supplierId"),
        supplierName = o.optString("supplierName"),
        status = o.optString("status", "ORDERED"),
        totalAmount = o.optDouble("totalAmount", 0.0),
        paidAmount = o.optDouble("paidAmount", 0.0),
        dueAmount = o.optDouble("dueAmount", 0.0),
        itemCount = o.optInt("itemCount", 0),
        itemsSummary = buildList {
            val arr = o.optJSONArray("itemsSummary") ?: JSONArray()
            for (i in 0 until arr.length()) add(arr.optString(i))
        },
        invoiceRef = o.optString("invoiceRef"),
        notes = o.optString("notes")
    )

    fun encodeExpense(e: Expense): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("title", e.title)
        put("category", e.category)
        put("amount", e.amount)
        put("paymentMode", e.paymentMode)
        put("notes", e.notes)
    }

    fun decodeExpense(o: JSONObject): Expense = Expense(
        id = o.optString("id"),
        title = o.optString("title"),
        category = o.optString("category", "OTHER"),
        amount = o.optDouble("amount", 0.0),
        paymentMode = o.optString("paymentMode", "CASH"),
        notes = o.optString("notes")
    )

    fun encodeStaff(m: StaffMember): JSONObject = JSONObject().apply {
        put("id", m.id)
        put("name", m.name)
        put("phone", m.phone)
        put("role", m.role)
        put("permissions", m.permissions)
        put("attendanceStatus", m.attendanceStatus)
        put("monthlySalary", m.monthlySalary)
        put("salesTotal", m.salesTotal)
    }

    fun decodeStaff(o: JSONObject): StaffMember = StaffMember(
        id = o.optString("id"),
        name = o.optString("name"),
        phone = o.optString("phone"),
        role = o.optString("role", "CASHIER"),
        permissions = o.optString("permissions", "POS"),
        attendanceStatus = o.optString("attendanceStatus", "PRESENT"),
        monthlySalary = o.optDouble("monthlySalary", 0.0),
        salesTotal = o.optDouble("salesTotal", 0.0)
    )

    fun encodeSettings(s: ShopSettings): JSONObject = JSONObject().apply {
        put("shopName", s.shopName)
        put("ownerName", s.ownerName)
        put("phone", s.phone)
        put("address", s.address)
        put("upiId", s.upiId)
        put("gstNumber", s.gstNumber)
        put("printerWidth", s.printerWidth)
        put("reminderTemplate", s.reminderTemplate)
    }

    fun decodeSettings(o: JSONObject): ShopSettings = ShopSettings(
        shopName = o.optString("shopName", "My Dukan"),
        ownerName = o.optString("ownerName"),
        phone = o.optString("phone"),
        address = o.optString("address"),
        upiId = o.optString("upiId"),
        gstNumber = o.optString("gstNumber"),
        printerWidth = if (o.optString("printerWidth") == "80mm") "80mm" else "58mm",
        reminderTemplate = o.optString("reminderTemplate")
    )

    fun encodePoLines(lines: List<PoLineParsed>): JSONArray = JSONArray().apply {
        lines.forEach { l ->
            put(JSONObject().apply {
                put("productId", l.productId)
                put("name", l.name)
                put("qty", l.qty)
                put("unitCost", l.unitCost)
            })
        }
    }

    fun decodePoLines(arr: JSONArray): List<PoLineParsed> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                PoLineParsed(
                    productId = o.optString("productId"),
                    name = o.optString("name"),
                    qty = o.optDouble("qty", 0.0),
                    unitCost = o.optDouble("unitCost", 0.0)
                )
            )
        }
    }
}

/**
 * Coordinates durable local-first outbox storage (Room PendingSyncDao), idempotency enforcement,
 * automatic connectivity-recovery sync, and promotion of local transaction/audit sync statuses.
 */
class OfflineMutationCoordinator(
    private val pendingSyncDao: PendingSyncDao,
    private val gateway: RemoteMutationGateway,
    private val userId: String,
    private val onMutationSyncedCallback: suspend (idempotencyKey: String) -> Unit = {},
    private val isNetworkAvailable: () -> Boolean = { true },
    private val nowMillis: () -> Long = { System.currentTimeMillis() }
) {
    private val syncMutex = Mutex()
    private val _summary = MutableStateFlow(OfflineSyncSummary())
    val summary: StateFlow<OfflineSyncSummary> = _summary.asStateFlow()

    private val _pendingTargetIds = MutableStateFlow<Set<String>>(emptySet())
    val pendingTargetIds: StateFlow<Set<String>> = _pendingTargetIds.asStateFlow()

    private var observeJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var boundConnectivityManager: ConnectivityManager? = null

    fun startObserving(scope: CoroutineScope, appContext: Context? = null) {
        observeJob?.cancel()
        scope.launch(Dispatchers.IO) {
            recoverStrandedSyncing()
        }
        observeJob = scope.launch {
            pendingSyncDao.observePendingForUser(userId).collect { list ->
                _pendingTargetIds.value = list.mapNotNull { it.targetEntityId.takeIf(String::isNotBlank) }.toSet()
                val cur = _summary.value
                _summary.value = cur.copy(
                    pendingCount = list.count { it.syncStatus != SyncStatus.FAILED },
                    failedCount = list.count { it.syncStatus == SyncStatus.FAILED },
                    lastSyncError = list.lastOrNull { it.lastError.isNotBlank() }?.lastError.orEmpty()
                )
            }
        }
        if (appContext != null && networkCallback == null) {
            runCatching {
                val cm = appContext.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                if (cm != null) {
                    val cb = object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            scope.launch(Dispatchers.IO) {
                                syncPending(forceRetryAll = false)
                            }
                        }
                    }
                    cm.registerDefaultNetworkCallback(cb)
                    boundConnectivityManager = cm
                    networkCallback = cb
                }
            }
        }
    }

    fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
        val cm = boundConnectivityManager
        val cb = networkCallback
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        boundConnectivityManager = null
        networkCallback = null
    }

    /**
     * Atomically reserves a mutation by its idempotency key BEFORE any local or remote mutation runs.
     * Returns true if this is a brand-new mutation, or false if the key already exists (duplicate!).
     */
    suspend fun tryReserveMutation(entity: PendingSyncMutationEntity): Boolean {
        val inserted = pendingSyncDao.insertIfAbsent(entity)
        refreshSummaryFromDb()
        return inserted != -1L
    }

    suspend fun getMutation(key: String): PendingSyncMutationEntity? = pendingSyncDao.getByKey(key)

    suspend fun getPendingMutationsSnapshot(): List<PendingSyncMutationEntity> =
        pendingSyncDao.getPendingForUserOnce(userId)

    suspend fun hasMutationForTarget(opType: String, targetId: String): Boolean {
        if (targetId.isBlank()) return false
        return pendingSyncDao.findByOperationAndTarget(userId, opType, targetId) != null
    }

    suspend fun markDispatchedPending(key: String) {
        val existing = pendingSyncDao.getByKey(key) ?: return
        if (existing.syncStatus == SyncStatus.SYNCED) return
        pendingSyncDao.updateAttemptState(
            key = key,
            dispatched = true,
            status = SyncStatus.LOCAL_QUEUED,
            attemptCount = existing.attemptCount + 1,
            lastAttemptAtMillis = nowMillis(),
            nextRetryAtMillis = 0L,
            lastError = ""
        )
        refreshSummaryFromDb()
    }

    suspend fun markSynced(key: String) {
        val existing = pendingSyncDao.getByKey(key)
        val alreadySynced = existing?.syncStatus == SyncStatus.SYNCED
        pendingSyncDao.markSynced(key, nowMillis())
        if (!alreadySynced) {
            runCatching { onMutationSyncedCallback(key) }
                .onFailure { err ->
                    android.util.Log.w("OfflineSync", "onMutationSyncedCallback failed for $key: ${err.message}")
                }
        }
        refreshSummaryFromDb()
    }

    suspend fun markRetryableFailure(key: String, errorMessage: String) {
        val existing = pendingSyncDao.getByKey(key) ?: return
        if (existing.syncStatus == SyncStatus.SYNCED) return
        val nextAttempt = existing.attemptCount + 1
        val backoffMs = computeBackoffMillis(nextAttempt)
        pendingSyncDao.updateAttemptState(
            key = key,
            dispatched = false,
            status = SyncStatus.FAILED,
            attemptCount = nextAttempt,
            lastAttemptAtMillis = nowMillis(),
            nextRetryAtMillis = nowMillis() + backoffMs,
            lastError = errorMessage.take(240)
        )
        refreshSummaryFromDb()
    }

    suspend fun refreshSummaryFromDb() {
        val pending = pendingSyncDao.getPendingForUserOnce(userId)
        _pendingTargetIds.value = pending.mapNotNull { it.targetEntityId.takeIf(String::isNotBlank) }.toSet()
        _summary.value = _summary.value.copy(
            pendingCount = pending.count { it.syncStatus != SyncStatus.FAILED },
            failedCount = pending.count { it.syncStatus == SyncStatus.FAILED },
            lastSyncError = pending.lastOrNull { it.lastError.isNotBlank() }?.lastError.orEmpty()
        )
    }

    /**
     * Drains queued & failed mutations cleanly after connectivity recovery or force-stop restart.
     * - If a mutation was already handed to Firestore SDK (`firestoreDispatched = true`), first waits
     *   for Firestore's offline queue flush (`waitForPendingRemoteWrites`) and verifies server presence
     *   so already-committed operations are promoted to SYNCED without duplicating writes.
     * - Otherwise (or if server confirms the doc is missing), replays idempotently from `payloadJson`.
     */
    /**
     * Reverts any rows stranded in SYNCING (e.g., due to process termination mid-replay) back
     * to LOCAL_QUEUED so they can be cleanly re-evaluated or retried.
     */
    suspend fun recoverStrandedSyncing(): Int {
        val pending = pendingSyncDao.getPendingForUserOnce(userId)
        var recovered = 0
        pending.filter { it.syncStatus == SyncStatus.SYNCING }.forEach { item ->
            pendingSyncDao.updateAttemptState(
                key = item.idempotencyKey,
                dispatched = item.firestoreDispatched,
                status = SyncStatus.LOCAL_QUEUED,
                attemptCount = item.attemptCount,
                lastAttemptAtMillis = item.lastAttemptAtMillis,
                nextRetryAtMillis = 0L,
                lastError = item.lastError
            )
            recovered++
        }
        if (recovered > 0) refreshSummaryFromDb()
        return recovered
    }

    suspend fun syncPending(forceRetryAll: Boolean = false): Int = syncMutex.withLock {
        recoverStrandedSyncing()
        val pending = pendingSyncDao.getPendingForUserOnce(userId)
        if (pending.isEmpty()) {
            refreshSummaryFromDb()
            return@withLock 0
        }
        if (!isNetworkAvailable()) {
            refreshSummaryFromDb()
            return@withLock 0
        }

        _summary.value = _summary.value.copy(isSyncing = true)
        var syncedCount = 0
        try {
            val hasDispatched = pending.any { it.firestoreDispatched }
            // A timeout is NOT proof that a dispatched write was rejected by the server.
            // Never replay a possibly-committed financial mutation while its outcome is unknown.
            val dispatchedWritesFlushed = if (hasDispatched) {
                gateway.waitForPendingRemoteWrites()
            } else true

            val now = nowMillis()
            for (item in pending) {
                if (!forceRetryAll && item.syncStatus == SyncStatus.FAILED && item.nextRetryAtMillis > now) {
                    continue
                }
                if (item.firestoreDispatched) {
                    if (!dispatchedWritesFlushed) {
                        markDispatchedPending(item.idempotencyKey)
                        continue
                    }
                    when (verifyDispatchedItemOnServer(item)) {
                        true -> {
                            markSynced(item.idempotencyKey)
                            syncedCount++
                            continue
                        }
                        null -> {
                            // Server read failed or timed out. Preserve dispatched state for later verification.
                            markDispatchedPending(item.idempotencyKey)
                            continue
                        }
                        false -> Unit // Server explicitly confirmed absence; replay is now safe.
                    }
                }

                pendingSyncDao.updateAttemptState(
                    key = item.idempotencyKey,
                    dispatched = false,
                    status = SyncStatus.SYNCING,
                    attemptCount = item.attemptCount,
                    lastAttemptAtMillis = nowMillis(),
                    nextRetryAtMillis = 0L,
                    lastError = item.lastError
                )

                val replayRes = gateway.replayMutation(userId, item)
                replayRes.onSuccess { outcome ->
                    if (outcome.syncedToServer) {
                        markSynced(item.idempotencyKey)
                        syncedCount++
                    } else if (outcome.dispatchedToCache) {
                        val flushed = gateway.waitForPendingRemoteWrites(timeoutMs = 3_000L)
                        if (flushed && verifyDispatchedItemOnServer(item.copy(firestoreDispatched = true))) {
                            markSynced(item.idempotencyKey)
                            syncedCount++
                        } else {
                            markDispatchedPending(item.idempotencyKey)
                        }
                    } else {
                        markRetryableFailure(
                            item.idempotencyKey,
                            outcome.errorMessage.ifBlank { "Sync confirmation pending" }
                        )
                    }
                }.onFailure { err ->
                    Log.w(SYNC_TAG, "Sync failed for ${item.operationType} (${item.idempotencyKey}): ${err.message}")
                    markRetryableFailure(item.idempotencyKey, err.localizedMessage ?: "Sync error")
                }
            }
        } finally {
            _summary.value = _summary.value.copy(isSyncing = false)
            refreshSummaryFromDb()
        }
        syncedCount
    }

    private suspend fun verifyDispatchedItemOnServer(item: PendingSyncMutationEntity): Boolean? {
        return when (item.operationType) {
            MutationOpType.CREATE_BILL -> {
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "bills", item.targetEntityId) == true
            }
            MutationOpType.RECORD_BILL_PAYMENT,
            MutationOpType.KHATA_ENTRY -> {
                val ledId = OfflineMutationPayloadCodec.decodeStringList(item.secondaryEntityIdsJson).firstOrNull()
                    ?: item.targetEntityId
                if (ledId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "ledger", ledId) == true
            }
            MutationOpType.NOTEBOOK_IMPORT -> {
                val ledIds = OfflineMutationPayloadCodec.decodeStringList(item.secondaryEntityIdsJson)
                if (ledIds.isEmpty()) true
                else {
                    val states = ledIds.map { gateway.checkDocumentSyncedOnServer(userId, "ledger", it) }
                    when {
                        states.any { it == null } -> null
                        states.any { it == false } -> false
                        else -> true
                    }
                }
            }
            MutationOpType.RETURN_EXCHANGE_BILL -> {
                // If bill status updated / reversal synced, waitForPendingRemoteWrites returning true + server doc check confirms
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "bills", item.targetEntityId) == true
            }
            MutationOpType.SAVE_PRODUCT -> {
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "products", item.targetEntityId) == true
            }
            MutationOpType.DELETE_PRODUCT -> {
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "products", item.targetEntityId)?.not()
            }
            MutationOpType.BULK_SAVE_PRODUCTS -> {
                val prodIds = OfflineMutationPayloadCodec.decodeStringList(item.secondaryEntityIdsJson)
                if (prodIds.isEmpty()) true
                else {
                    val states = prodIds.map { gateway.checkDocumentSyncedOnServer(userId, "products", it) }
                    when {
                        states.any { it == null } -> null
                        states.any { it == false } -> false
                        else -> true
                    }
                }
            }
            MutationOpType.SAVE_CUSTOMER -> {
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "customers", item.targetEntityId) == true
            }
            MutationOpType.SAVE_SUPPLIER -> {
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "suppliers", item.targetEntityId) == true
            }
            MutationOpType.CREATE_PO -> {
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "purchase_orders", item.targetEntityId) == true
            }
            MutationOpType.SAVE_EXPENSE -> {
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "expenses", item.targetEntityId) == true
            }
            MutationOpType.SAVE_STAFF -> {
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "staff", item.targetEntityId) == true
            }
            MutationOpType.SAVE_SETTINGS -> {
                gateway.checkDocumentSyncedOnServer(userId, "settings", "shop_profile")
            }
            MutationOpType.SAVE_UDHAAR_ACK -> {
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "udhaar_acknowledgements", item.targetEntityId) == true
            }
            MutationOpType.SAVE_UDHAAR_DISPUTE -> {
                if (item.targetEntityId.isBlank()) null
                else gateway.checkDocumentSyncedOnServer(userId, "udhaar_disputes", item.targetEntityId) == true
            }
            else -> {
                // Updates on existing docs (ADJUST_STOCK, UPDATE_PO_STATUS, SUPPLIER_PAYMENT, etc.)
                // Verified once waitForPendingRemoteWrites() succeeds above
                if (gateway.waitForPendingRemoteWrites(timeoutMs = 1_500L)) true else null
            }
        }
    }

    companion object {
        fun computeBackoffMillis(attemptCount: Int): Long {
            val idx = (attemptCount - 1).coerceIn(0, 4)
            return when (idx) {
                0 -> 5_000L
                1 -> 15_000L
                2 -> 45_000L
                3 -> 120_000L
                else -> 300_000L
            }
        }

        fun hasConnectivity(context: Context): Boolean = runCatching {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching true
            val net = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }
}
