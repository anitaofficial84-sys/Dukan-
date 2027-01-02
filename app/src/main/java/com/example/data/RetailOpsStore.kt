package com.example.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private const val OPS_PREFS_NAME = "dukan_retail_ops_prefs"
private const val MAX_MOVEMENTS = 600
private const val MAX_EVENTS = 400
private const val MAX_CUSTOMER_TX = 1200

class RetailOpsStore(context: Context, userId: String) {
    private val prefs = context.applicationContext.getSharedPreferences(OPS_PREFS_NAME, Context.MODE_PRIVATE)
    private val storageKey = "ops_${userId.ifBlank { "default" }}"

    @Synchronized
    fun load(): RetailOpsSnapshot {
        val raw = prefs.getString(storageKey, null) ?: return RetailOpsSnapshot()
        return runCatching { decodeRetailOpsJson(JSONObject(raw)) }
            .getOrDefault(RetailOpsSnapshot())
    }

    @Synchronized
    fun save(snapshot: RetailOpsSnapshot) {
        val trimmed = snapshot.copy(
            stockMovements = snapshot.stockMovements.take(MAX_MOVEMENTS),
            refundRecords = snapshot.refundRecords.take(MAX_EVENTS),
            supplierPayments = snapshot.supplierPayments.take(MAX_EVENTS),
            splitPayments = snapshot.splitPayments.take(MAX_EVENTS),
            loyaltyEvents = snapshot.loyaltyEvents.take(MAX_EVENTS),
            customerTransactions = snapshot.customerTransactions.take(MAX_CUSTOMER_TX),
            whatsappOrders = snapshot.whatsappOrders.take(MAX_EVENTS),
            staffAttendance = snapshot.staffAttendance.take(MAX_EVENTS * 2),
            staffShifts = snapshot.staffShifts.take(MAX_EVENTS),
            expenseBudgets = snapshot.expenseBudgets.take(40)
        )
        prefs.edit().putString(storageKey, encodeRetailOpsJson(trimmed).toString()).commit()
    }
}

fun encodeRetailOpsJson(snapshot: RetailOpsSnapshot): JSONObject {
    val batches = JSONArray().apply {
        snapshot.stockBatches.forEach { b ->
            put(
                JSONObject().apply {
                    put("id", b.id)
                    put("productId", b.productId)
                    put("batchNo", b.batchNo)
                    put("expiryDate", b.expiryDate)
                    put("qtyRemaining", b.qtyRemaining)
                    put("purchasePrice", b.purchasePrice)
                    put("receivedAtMillis", b.receivedAtMillis)
                    put("supplierName", b.supplierName)
                    put("poId", b.poId)
                }
            )
        }
    }
    val movements = JSONArray().apply {
        snapshot.stockMovements.forEach { m ->
            put(
                JSONObject().apply {
                    put("id", m.id)
                    put("productId", m.productId)
                    put("productName", m.productName)
                    put("type", m.type.name)
                    put("qtyDelta", m.qtyDelta)
                    put("previousStock", m.previousStock)
                    put("newStock", m.newStock)
                    put("batchNo", m.batchNo)
                    put("reason", m.reason)
                    put("referenceId", m.referenceId)
                    put("timestampMillis", m.timestampMillis)
                }
            )
        }
    }
    val refunds = JSONArray().apply {
        snapshot.refundRecords.forEach { r ->
            put(
                JSONObject().apply {
                    put("id", r.id)
                    put("billId", r.billId)
                    put("billNumber", r.billNumber)
                    put("customerId", r.customerId)
                    put("customerName", r.customerName)
                    put("type", r.type)
                    put("refundAmount", r.refundAmount)
                    put("udhaarReduced", r.udhaarReduced)
                    put("paymentMode", r.paymentMode)
                    put("note", r.note)
                    put("timestampMillis", r.timestampMillis)
                }
            )
        }
    }
    val supPayments = JSONArray().apply {
        snapshot.supplierPayments.forEach { p ->
            put(
                JSONObject().apply {
                    put("id", p.id)
                    put("supplierId", p.supplierId)
                    put("supplierName", p.supplierName)
                    put("amount", p.amount)
                    put("paymentMode", p.paymentMode)
                    put("note", p.note)
                    put("poNumber", p.poNumber)
                    put("timestampMillis", p.timestampMillis)
                }
            )
        }
    }
    val splits = JSONArray().apply {
        snapshot.splitPayments.forEach { s ->
            put(
                JSONObject().apply {
                    put("billId", s.billId)
                    put("billNumber", s.billNumber)
                    put("customerId", s.customerId)
                    put("cashAmount", s.cashAmount)
                    put("upiAmount", s.upiAmount)
                    put("creditAmount", s.creditAmount)
                    put("couponCode", s.couponCode)
                    put("couponDiscount", s.couponDiscount)
                    put("pointsRedeemed", s.pointsRedeemed)
                    put("paymentReference", s.paymentReference)
                    put("timestampMillis", s.timestampMillis)
                }
            )
        }
    }
    val coupons = JSONArray().apply {
        snapshot.coupons.forEach { c ->
            put(
                JSONObject().apply {
                    put("id", c.id)
                    put("code", c.code)
                    put("discountPercent", c.discountPercent)
                    put("flatDiscount", c.flatDiscount)
                    put("minBillAmount", c.minBillAmount)
                    put("isActive", c.isActive)
                }
            )
        }
    }
    val loyalty = JSONArray().apply {
        snapshot.loyaltyEvents.forEach { e ->
            put(
                JSONObject().apply {
                    put("id", e.id)
                    put("customerId", e.customerId)
                    put("customerName", e.customerName)
                    put("pointsDelta", e.pointsDelta)
                    put("type", e.type)
                    put("billNumber", e.billNumber)
                    put("billId", e.billId)
                    put("note", e.note)
                    put("timestampMillis", e.timestampMillis)
                    put("idempotencyKey", e.idempotencyKey)
                    put("reversesEventId", e.reversesEventId)
                    put("syncStatus", e.syncStatus)
                }
            )
        }
    }
    val loyaltySettingsObj = JSONObject().apply {
        put("enabled", snapshot.loyaltySettings.enabled)
        put("earnPointsPer100Rs", snapshot.loyaltySettings.earnPointsPer100Rs)
        put("minBillAmountForEarn", snapshot.loyaltySettings.minBillAmountForEarn)
        put("pointValueInRupees", snapshot.loyaltySettings.pointValueInRupees)
        put("maxRedeemPercentOfBill", snapshot.loyaltySettings.maxRedeemPercentOfBill)
    }
    val waOrders = JSONArray().apply {
        snapshot.whatsappOrders.forEach { ord ->
            put(
                JSONObject().apply {
                    put("id", ord.id)
                    put("orderNumber", ord.orderNumber)
                    put("customerId", ord.customerId)
                    put("customerName", ord.customerName)
                    put("customerPhone", ord.customerPhone)
                    put("rawMessage", ord.rawMessage)
                    put("items", JSONArray().apply {
                        ord.items.forEach { item ->
                            put(
                                JSONObject().apply {
                                    put("productId", item.productId)
                                    put("name", item.name)
                                    put("variant", item.variant)
                                    put("unit", item.unit)
                                    put("qty", item.qty)
                                    put("unitPrice", item.unitPrice)
                                    put("matchedFromInventory", item.matchedFromInventory)
                                }
                            )
                        }
                    })
                    put("unmatchedLines", JSONArray(ord.unmatchedLines))
                    put("estimatedTotal", ord.estimatedTotal)
                    put("status", ord.status.name)
                    put("linkedBillId", ord.linkedBillId)
                    put("linkedBillNumber", ord.linkedBillNumber)
                    put("notes", ord.notes)
                    put("createdAtMillis", ord.createdAtMillis)
                    put("updatedAtMillis", ord.updatedAtMillis)
                    put("idempotencyKey", ord.idempotencyKey)
                }
            )
        }
    }
    val expiredMap = JSONObject().apply {
        snapshot.expiredQtyByProductId.forEach { (k, v) ->
            if (v > 0.0) put(k, v)
        }
    }
    val custTxs = JSONArray().apply {
        snapshot.customerTransactions.forEach { tx ->
            put(
                JSONObject().apply {
                    put("id", tx.id)
                    put("sourceKey", tx.sourceKey)
                    put("customerId", tx.customerId)
                    put("customerName", tx.customerName)
                    put("billId", tx.billId)
                    put("billNumber", tx.billNumber)
                    put("txType", tx.txType)
                    put("timestampMillis", tx.timestampMillis)
                    put("itemsSummary", JSONArray(tx.itemsSummary))
                    put("subtotal", tx.subtotal)
                    put("discount", tx.discount)
                    put("taxAmount", tx.taxAmount)
                    put("totalAmount", tx.totalAmount)
                    put("paymentMethod", tx.paymentMethod)
                    put("cashAmount", tx.cashAmount)
                    put("upiAmount", tx.upiAmount)
                    put("creditAmount", tx.creditAmount)
                    put("paidAmount", tx.paidAmount)
                    put("refundAmount", tx.refundAmount)
                    put("creditReversedAmount", tx.creditReversedAmount)
                    put("paymentStatus", tx.paymentStatus)
                    put("paymentReference", tx.paymentReference)
                    put("note", tx.note)
                    put("dueDays", tx.dueDays)
                    put("isAdjustment", tx.isAdjustment)
                    put("reversesTxId", tx.reversesTxId)
                    put("idempotencyKey", tx.idempotencyKey)
                    put("syncStatus", tx.syncStatus)
                    put("bankVerified", tx.bankVerified)
                }
            )
        }
    }
    val attendanceArr = JSONArray().apply {
        snapshot.staffAttendance.forEach { a ->
            put(
                JSONObject().apply {
                    put("id", a.id)
                    put("staffId", a.staffId)
                    put("staffName", a.staffName)
                    put("dateIso", a.dateIso)
                    put("status", a.status)
                    put("note", a.note)
                    put("updatedAtMillis", a.updatedAtMillis)
                }
            )
        }
    }
    val shiftsArr = JSONArray().apply {
        snapshot.staffShifts.forEach { s ->
            put(
                JSONObject().apply {
                    put("id", s.id)
                    put("staffId", s.staffId)
                    put("staffName", s.staffName)
                    put("dateIso", s.dateIso)
                    put("openedAtMillis", s.openedAtMillis)
                    put("closedAtMillis", s.closedAtMillis)
                    put("openingCash", s.openingCash)
                    put("cashSalesIn", s.cashSalesIn)
                    put("cashRefundsOut", s.cashRefundsOut)
                    put("cashExpensesOut", s.cashExpensesOut)
                    put("expectedClosingCash", s.expectedClosingCash)
                    put("actualClosingCash", s.actualClosingCash)
                    put("variance", s.variance)
                    put("status", s.status)
                    put("note", s.note)
                    put("idempotencyKey", s.idempotencyKey)
                }
            )
        }
    }
    val budgetsArr = JSONArray().apply {
        snapshot.expenseBudgets.forEach { b ->
            put(
                JSONObject().apply {
                    put("category", b.category)
                    put("monthlyLimit", b.monthlyLimit)
                }
            )
        }
    }
    return JSONObject().apply {
        put("stockBatches", batches)
        put("stockMovements", movements)
        put("refundRecords", refunds)
        put("supplierPayments", supPayments)
        put("splitPayments", splits)
        put("coupons", coupons)
        put("loyaltyEvents", loyalty)
        put("expiredQtyByProductId", expiredMap)
        put("customerTransactions", custTxs)
        put("customerLedgerMigratedVersion", snapshot.customerLedgerMigratedVersion)
        put("loyaltySettings", loyaltySettingsObj)
        put("whatsappOrders", waOrders)
        put("staffAttendance", attendanceArr)
        put("staffShifts", shiftsArr)
        put("expenseBudgets", budgetsArr)
    }
}

fun decodeRetailOpsJson(root: JSONObject): RetailOpsSnapshot {
    val batches = buildList {
        val arr = root.optJSONArray("stockBatches") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                StockBatch(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    productId = o.optString("productId"),
                    batchNo = o.optString("batchNo"),
                    expiryDate = o.optString("expiryDate"),
                    qtyRemaining = o.optDouble("qtyRemaining", 0.0).coerceAtLeast(0.0),
                    purchasePrice = o.optDouble("purchasePrice", 0.0).coerceAtLeast(0.0),
                    receivedAtMillis = o.optLong("receivedAtMillis", 0L),
                    supplierName = o.optString("supplierName"),
                    poId = o.optString("poId")
                )
            )
        }
    }
    val movements = buildList {
        val arr = root.optJSONArray("stockMovements") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val type = runCatching {
                StockMovementType.valueOf(o.optString("type", "MANUAL_ADJUSTMENT"))
            }.getOrDefault(StockMovementType.MANUAL_ADJUSTMENT)
            add(
                StockMovement(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    productId = o.optString("productId"),
                    productName = o.optString("productName"),
                    type = type,
                    qtyDelta = o.optDouble("qtyDelta", 0.0),
                    previousStock = o.optDouble("previousStock", 0.0),
                    newStock = o.optDouble("newStock", 0.0),
                    batchNo = o.optString("batchNo"),
                    reason = o.optString("reason"),
                    referenceId = o.optString("referenceId"),
                    timestampMillis = o.optLong("timestampMillis", 0L)
                )
            )
        }
    }
    val refunds = buildList {
        val arr = root.optJSONArray("refundRecords") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                RefundRecord(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    billId = o.optString("billId"),
                    billNumber = o.optString("billNumber"),
                    customerId = o.optString("customerId"),
                    customerName = o.optString("customerName").ifBlank { "Walk-in" },
                    type = o.optString("type", "RETURN"),
                    refundAmount = o.optDouble("refundAmount", 0.0),
                    udhaarReduced = o.optDouble("udhaarReduced", 0.0),
                    paymentMode = o.optString("paymentMode", "CASH"),
                    note = o.optString("note"),
                    timestampMillis = o.optLong("timestampMillis", 0L)
                )
            )
        }
    }
    val supPayments = buildList {
        val arr = root.optJSONArray("supplierPayments") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                SupplierPayment(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    supplierId = o.optString("supplierId"),
                    supplierName = o.optString("supplierName"),
                    amount = o.optDouble("amount", 0.0),
                    paymentMode = o.optString("paymentMode", "UPI"),
                    note = o.optString("note"),
                    poNumber = o.optString("poNumber"),
                    timestampMillis = o.optLong("timestampMillis", 0L)
                )
            )
        }
    }
    val splits = buildList {
        val arr = root.optJSONArray("splitPayments") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                SplitPaymentRecord(
                    billId = o.optString("billId"),
                    billNumber = o.optString("billNumber"),
                    customerId = o.optString("customerId"),
                    cashAmount = o.optDouble("cashAmount", 0.0),
                    upiAmount = o.optDouble("upiAmount", 0.0),
                    creditAmount = o.optDouble("creditAmount", 0.0),
                    couponCode = o.optString("couponCode"),
                    couponDiscount = o.optDouble("couponDiscount", 0.0),
                    pointsRedeemed = o.optInt("pointsRedeemed", 0),
                    paymentReference = o.optString("paymentReference"),
                    timestampMillis = o.optLong("timestampMillis", 0L)
                )
            )
        }
    }
    val coupons = buildList {
        val arr = root.optJSONArray("coupons") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                DiscountCoupon(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    code = o.optString("code"),
                    discountPercent = o.optDouble("discountPercent", 0.0),
                    flatDiscount = o.optDouble("flatDiscount", 0.0),
                    minBillAmount = o.optDouble("minBillAmount", 0.0),
                    isActive = o.optBoolean("isActive", true)
                )
            )
        }
    }
    val loyalty = buildList {
        val arr = root.optJSONArray("loyaltyEvents") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                LoyaltyEvent(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    customerId = o.optString("customerId"),
                    customerName = o.optString("customerName"),
                    pointsDelta = o.optInt("pointsDelta", 0),
                    type = o.optString("type", "EARN"),
                    billNumber = o.optString("billNumber"),
                    billId = o.optString("billId"),
                    note = o.optString("note"),
                    timestampMillis = o.optLong("timestampMillis", 0L),
                    idempotencyKey = o.optString("idempotencyKey"),
                    reversesEventId = o.optString("reversesEventId"),
                    syncStatus = o.optString("syncStatus", "SYNCED").ifBlank { "SYNCED" }
                )
            )
        }
    }
    val lsObj = root.optJSONObject("loyaltySettings")
    val loyaltySettings = if (lsObj != null) {
        LoyaltySettings(
            enabled = lsObj.optBoolean("enabled", true),
            earnPointsPer100Rs = lsObj.optInt("earnPointsPer100Rs", 1).coerceIn(0, 20),
            minBillAmountForEarn = lsObj.optDouble("minBillAmountForEarn", 100.0).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 100.0,
            pointValueInRupees = lsObj.optDouble("pointValueInRupees", 1.0).takeIf(Double::isFinite)?.coerceIn(0.1, 10.0) ?: 1.0,
            maxRedeemPercentOfBill = lsObj.optInt("maxRedeemPercentOfBill", 50).coerceIn(1, 100)
        )
    } else LoyaltySettings()

    val waOrders = buildList {
        val arr = root.optJSONArray("whatsappOrders") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val itemsArr = o.optJSONArray("items") ?: JSONArray()
            val items = buildList {
                for (k in 0 until itemsArr.length()) {
                    val io = itemsArr.optJSONObject(k) ?: continue
                    add(
                        WhatsAppOrderItem(
                            productId = io.optString("productId"),
                            name = io.optString("name"),
                            variant = io.optString("variant"),
                            unit = io.optString("unit", "pcs").ifBlank { "pcs" },
                            qty = io.optDouble("qty", 1.0).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 1.0,
                            unitPrice = io.optDouble("unitPrice", 0.0).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0,
                            matchedFromInventory = io.optBoolean("matchedFromInventory", false)
                        )
                    )
                }
            }
            val unmatchedArr = o.optJSONArray("unmatchedLines") ?: JSONArray()
            val unmatched = buildList {
                for (k in 0 until unmatchedArr.length()) {
                    val line = unmatchedArr.optString(k)
                    if (line.isNotBlank()) add(line)
                }
            }
            val status = runCatching {
                WhatsAppOrderStatus.valueOf(o.optString("status", "PENDING"))
            }.getOrDefault(WhatsAppOrderStatus.PENDING)
            add(
                WhatsAppOrderRecord(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    orderNumber = o.optString("orderNumber"),
                    customerId = o.optString("customerId"),
                    customerName = o.optString("customerName"),
                    customerPhone = o.optString("customerPhone"),
                    rawMessage = o.optString("rawMessage"),
                    items = items,
                    unmatchedLines = unmatched,
                    estimatedTotal = o.optDouble("estimatedTotal", 0.0).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0,
                    status = status,
                    linkedBillId = o.optString("linkedBillId"),
                    linkedBillNumber = o.optString("linkedBillNumber"),
                    notes = o.optString("notes"),
                    createdAtMillis = o.optLong("createdAtMillis", 0L),
                    updatedAtMillis = o.optLong("updatedAtMillis", 0L),
                    idempotencyKey = o.optString("idempotencyKey")
                )
            )
        }
    }
    val expiredObj = root.optJSONObject("expiredQtyByProductId") ?: JSONObject()
    val expiredMap = buildMap {
        val keys = expiredObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = expiredObj.optDouble(k, 0.0)
            if (v > 0.0) put(k, v)
        }
    }
    val custTxs = buildList {
        val arr = root.optJSONArray("customerTransactions") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val itemsArr = o.optJSONArray("itemsSummary") ?: JSONArray()
            val items = buildList {
                for (k in 0 until itemsArr.length()) add(itemsArr.optString(k))
            }
            add(
                CustomerTransactionRecord(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    sourceKey = o.optString("sourceKey"),
                    customerId = o.optString("customerId"),
                    customerName = o.optString("customerName"),
                    billId = o.optString("billId"),
                    billNumber = o.optString("billNumber"),
                    txType = o.optString("txType", "PURCHASE").ifBlank { "PURCHASE" },
                    timestampMillis = o.optLong("timestampMillis", 0L),
                    itemsSummary = items,
                    subtotal = o.optDouble("subtotal", 0.0),
                    discount = o.optDouble("discount", 0.0),
                    taxAmount = o.optDouble("taxAmount", 0.0),
                    totalAmount = o.optDouble("totalAmount", 0.0),
                    paymentMethod = o.optString("paymentMethod", "CASH").ifBlank { "CASH" },
                    cashAmount = o.optDouble("cashAmount", 0.0),
                    upiAmount = o.optDouble("upiAmount", 0.0),
                    creditAmount = o.optDouble("creditAmount", 0.0),
                    paidAmount = o.optDouble("paidAmount", 0.0),
                    refundAmount = o.optDouble("refundAmount", 0.0),
                    creditReversedAmount = o.optDouble("creditReversedAmount", 0.0),
                    paymentStatus = o.optString("paymentStatus", "PAID").ifBlank { "PAID" },
                    paymentReference = o.optString("paymentReference"),
                    note = o.optString("note"),
                    dueDays = o.optInt("dueDays", 0),
                    isAdjustment = o.optBoolean("isAdjustment", false),
                    reversesTxId = o.optString("reversesTxId"),
                    idempotencyKey = o.optString("idempotencyKey"),
                    syncStatus = o.optString("syncStatus", "SYNCED").ifBlank { "SYNCED" },
                    bankVerified = o.optBoolean("bankVerified", false)
                )
            )
        }
    }
    val staffAttendance = buildList {
        val arr = root.optJSONArray("staffAttendance") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                StaffAttendanceEntry(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    staffId = o.optString("staffId"),
                    staffName = o.optString("staffName"),
                    dateIso = o.optString("dateIso"),
                    status = o.optString("status", "PRESENT").ifBlank { "PRESENT" },
                    note = o.optString("note"),
                    updatedAtMillis = o.optLong("updatedAtMillis", 0L)
                )
            )
        }
    }
    val staffShifts = buildList {
        val arr = root.optJSONArray("staffShifts") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                StaffShiftRecord(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    staffId = o.optString("staffId"),
                    staffName = o.optString("staffName").ifBlank { "Owner" },
                    dateIso = o.optString("dateIso"),
                    openedAtMillis = o.optLong("openedAtMillis", 0L),
                    closedAtMillis = o.optLong("closedAtMillis", 0L),
                    openingCash = o.optDouble("openingCash", 0.0).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0,
                    cashSalesIn = o.optDouble("cashSalesIn", 0.0).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0,
                    cashRefundsOut = o.optDouble("cashRefundsOut", 0.0).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0,
                    cashExpensesOut = o.optDouble("cashExpensesOut", 0.0).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0,
                    expectedClosingCash = o.optDouble("expectedClosingCash", 0.0).takeIf(Double::isFinite) ?: 0.0,
                    actualClosingCash = o.optDouble("actualClosingCash", 0.0).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0,
                    variance = o.optDouble("variance", 0.0).takeIf(Double::isFinite) ?: 0.0,
                    status = o.optString("status", "CLOSED").ifBlank { "CLOSED" },
                    note = o.optString("note"),
                    idempotencyKey = o.optString("idempotencyKey")
                )
            )
        }
    }
    val expenseBudgets = buildList {
        val arr = root.optJSONArray("expenseBudgets") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val cat = o.optString("category").trim().uppercase()
            val limit = o.optDouble("monthlyLimit", 0.0).takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0
            if (cat.isNotBlank() && limit > 0.0) {
                add(ExpenseCategoryBudget(category = cat, monthlyLimit = limit))
            }
        }
    }
    return RetailOpsSnapshot(
        stockBatches = batches,
        stockMovements = movements,
        refundRecords = refunds,
        supplierPayments = supPayments,
        splitPayments = splits,
        coupons = coupons,
        loyaltyEvents = loyalty,
        expiredQtyByProductId = expiredMap,
        customerTransactions = custTxs,
        customerLedgerMigratedVersion = root.optInt("customerLedgerMigratedVersion", 0),
        loyaltySettings = loyaltySettings,
        whatsappOrders = waOrders,
        staffAttendance = staffAttendance,
        staffShifts = staffShifts,
        expenseBudgets = expenseBudgets
    )
}
