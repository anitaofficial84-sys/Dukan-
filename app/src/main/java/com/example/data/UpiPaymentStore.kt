package com.example.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private const val UPI_PREFS_NAME = "dukan_upi_payment_prefs"
private const val KEY_ACTIVE_USER_ID = "active_upi_user_id"
private const val MAX_DETECTED_EVENTS = 250
private const val MAX_FINGERPRINTS = 800
private const val MAX_AUDIT_RECORDS = 600

/**
 * Durable on-device offline storage for UPI settings, notification deduplication fingerprints,
 * pending detected events, and payment confirmation audit records.
 * Uses synchronous commit() for idempotency writes so process restarts/reboots never lose state.
 */
class UpiPaymentStore(context: Context, userId: String) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(UPI_PREFS_NAME, Context.MODE_PRIVATE)
    private val safeUserId = userId.ifBlank { "default" }
    private val storageKey = "upi_$safeUserId"

    @Synchronized
    fun markActiveUser() {
        prefs.edit().putString(KEY_ACTIVE_USER_ID, safeUserId).commit()
    }

    @Synchronized
    fun load(): UpiPaymentSnapshot {
        val raw = prefs.getString(storageKey, null) ?: return UpiPaymentSnapshot()
        return runCatching { decodeUpiSnapshotJson(JSONObject(raw)) }
            .getOrDefault(UpiPaymentSnapshot())
    }

    @Synchronized
    fun save(snapshot: UpiPaymentSnapshot): Boolean {
        val trimmedFps = if (snapshot.processedFingerprints.size > MAX_FINGERPRINTS) {
            snapshot.processedFingerprints.toList().takeLast(MAX_FINGERPRINTS).toSet()
        } else {
            snapshot.processedFingerprints
        }
        val trimmed = snapshot.copy(
            detectedPayments = snapshot.detectedPayments.take(MAX_DETECTED_EVENTS),
            processedFingerprints = trimmedFps,
            auditHistory = snapshot.auditHistory.take(MAX_AUDIT_RECORDS)
        )
        return prefs.edit()
            .putString(storageKey, encodeUpiSnapshotJson(trimmed).toString())
            .commit()
    }

    /**
     * Atomically checks fingerprint idempotency and inserts a newly detected event if unseen.
     * Returns true if stored as new, false if rejected as duplicate or disabled.
     */
    @Synchronized
    fun tryRecordDetectedPayment(event: DetectedUpiPayment): Boolean {
        val current = load()
        if (!current.settings.detectionEnabled) return false
        if (event.fingerprint.isBlank()) return false
        if (event.fingerprint in current.processedFingerprints) return false
        if (current.detectedPayments.any { it.fingerprint == event.fingerprint }) return false

        val next = current.copy(
            detectedPayments = listOf(event) + current.detectedPayments,
            processedFingerprints = current.processedFingerprints + event.fingerprint
        )
        return save(next)
    }

    companion object {
        fun forActiveUser(context: Context): UpiPaymentStore {
            val prefs = context.applicationContext.getSharedPreferences(UPI_PREFS_NAME, Context.MODE_PRIVATE)
            val uid = prefs.getString(KEY_ACTIVE_USER_ID, "default").orEmpty().ifBlank { "default" }
            return UpiPaymentStore(context, uid)
        }

        fun clearActiveUserId(context: Context) {
            val prefs = context.applicationContext.getSharedPreferences(UPI_PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().remove(KEY_ACTIVE_USER_ID).commit()
        }
    }
}

fun encodeUpiSnapshotJson(snapshot: UpiPaymentSnapshot): JSONObject {
    val settingsObj = JSONObject().apply {
        put("payeeName", snapshot.settings.payeeName)
        put("upiId", snapshot.settings.upiId)
        put("detectionEnabled", snapshot.settings.detectionEnabled)
        put("privacyAcknowledged", snapshot.settings.privacyAcknowledged)
    }
    val detectedArr = JSONArray().apply {
        snapshot.detectedPayments.forEach { d ->
            put(
                JSONObject().apply {
                    put("id", d.id)
                    put("fingerprint", d.fingerprint)
                    put("amount", d.amount)
                    put("senderName", d.senderName)
                    put("sourcePackage", d.sourcePackage)
                    put("sourceLabel", d.sourceLabel)
                    put("notificationId", d.notificationId)
                    put("notificationKey", d.notificationKey)
                    put("notificationTag", d.notificationTag)
                    put("postTimeMillis", d.postTimeMillis)
                    put("detectedAtMillis", d.detectedAtMillis)
                    put("status", d.status.name)
                    put("matchedBillId", d.matchedBillId)
                    put("matchedBillNumber", d.matchedBillNumber)
                    put("matchedCustomerId", d.matchedCustomerId)
                    put("allocatedAmount", d.allocatedAmount)
                    put("confirmationTimestampMillis", d.confirmationTimestampMillis)
                    put("note", d.note)
                }
            )
        }
    }
    val fpArr = JSONArray().apply {
        snapshot.processedFingerprints.forEach { put(it) }
    }
    val auditArr = JSONArray().apply {
        snapshot.auditHistory.forEach { a ->
            put(
                JSONObject().apply {
                    put("id", a.id)
                    put("billId", a.billId)
                    put("billNumber", a.billNumber)
                    put("customerId", a.customerId)
                    put("customerName", a.customerName)
                    put("amountReceived", a.amountReceived)
                    put("paymentMethod", a.paymentMethod)
                    put("senderName", a.senderName)
                    put("notificationSource", a.notificationSource)
                    put("paymentReference", a.paymentReference)
                    put("transactionTimestampMillis", a.transactionTimestampMillis)
                    put("confirmationTimestampMillis", a.confirmationTimestampMillis)
                    put("origin", a.origin.name)
                    put("remainingOutstandingAfter", a.remainingOutstandingAfter)
                    put("fingerprint", a.fingerprint)
                    put("note", a.note)
                    put("idempotencyKey", a.idempotencyKey)
                    put("syncStatus", a.syncStatus)
                    put("bankVerified", a.bankVerified)
                }
            )
        }
    }
    return JSONObject().apply {
        put("settings", settingsObj)
        put("detectedPayments", detectedArr)
        put("processedFingerprints", fpArr)
        put("auditHistory", auditArr)
        put("lastServiceConnectedMillis", snapshot.lastServiceConnectedMillis)
    }
}

fun decodeUpiSnapshotJson(root: JSONObject): UpiPaymentSnapshot {
    val sObj = root.optJSONObject("settings") ?: JSONObject()
    val settings = UpiSettings(
        payeeName = sObj.optString("payeeName"),
        upiId = sObj.optString("upiId"),
        detectionEnabled = sObj.optBoolean("detectionEnabled", false),
        privacyAcknowledged = sObj.optBoolean("privacyAcknowledged", false)
    )
    val detected = buildList {
        val arr = root.optJSONArray("detectedPayments") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val status = runCatching {
                DetectedPaymentStatus.valueOf(o.optString("status", DetectedPaymentStatus.PENDING_REVIEW.name))
            }.getOrDefault(DetectedPaymentStatus.PENDING_REVIEW)
            add(
                DetectedUpiPayment(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    fingerprint = o.optString("fingerprint"),
                    amount = o.optDouble("amount", 0.0).coerceAtLeast(0.0),
                    senderName = o.optString("senderName"),
                    sourcePackage = o.optString("sourcePackage"),
                    sourceLabel = o.optString("sourceLabel", "Google Pay notification"),
                    notificationId = o.optInt("notificationId", 0),
                    notificationKey = o.optString("notificationKey"),
                    notificationTag = o.optString("notificationTag"),
                    postTimeMillis = o.optLong("postTimeMillis", 0L),
                    detectedAtMillis = o.optLong("detectedAtMillis", 0L),
                    status = status,
                    matchedBillId = o.optString("matchedBillId"),
                    matchedBillNumber = o.optString("matchedBillNumber"),
                    matchedCustomerId = o.optString("matchedCustomerId"),
                    allocatedAmount = o.optDouble("allocatedAmount", 0.0).coerceAtLeast(0.0),
                    confirmationTimestampMillis = o.optLong("confirmationTimestampMillis", 0L),
                    note = o.optString("note")
                )
            )
        }
    }
    val fps = buildSet {
        val arr = root.optJSONArray("processedFingerprints") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val fp = arr.optString(i)
            if (fp.isNotBlank()) add(fp)
        }
    }
    val audits = buildList {
        val arr = root.optJSONArray("auditHistory") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val origin = runCatching {
                PaymentAuditOrigin.valueOf(o.optString("origin", PaymentAuditOrigin.MANUAL_PAISA_MILA.name))
            }.getOrDefault(PaymentAuditOrigin.MANUAL_PAISA_MILA)
            add(
                UpiPaymentAuditRecord(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    billId = o.optString("billId"),
                    billNumber = o.optString("billNumber"),
                    customerId = o.optString("customerId"),
                    customerName = o.optString("customerName").ifBlank { "Walk-in" },
                    amountReceived = o.optDouble("amountReceived", 0.0).coerceAtLeast(0.0),
                    paymentMethod = o.optString("paymentMethod", "UPI"),
                    senderName = o.optString("senderName"),
                    notificationSource = o.optString("notificationSource"),
                    paymentReference = o.optString("paymentReference"),
                    transactionTimestampMillis = o.optLong("transactionTimestampMillis", 0L),
                    confirmationTimestampMillis = o.optLong("confirmationTimestampMillis", 0L),
                    origin = origin,
                    remainingOutstandingAfter = o.optDouble("remainingOutstandingAfter", 0.0).coerceAtLeast(0.0),
                    fingerprint = o.optString("fingerprint"),
                    note = o.optString("note"),
                    idempotencyKey = o.optString("idempotencyKey"),
                    syncStatus = o.optString("syncStatus", "SYNCED").ifBlank { "SYNCED" },
                    bankVerified = o.optBoolean("bankVerified", false)
                )
            )
        }
    }
    return UpiPaymentSnapshot(
        settings = settings,
        detectedPayments = detected,
        processedFingerprints = fps,
        auditHistory = audits,
        lastServiceConnectedMillis = root.optLong("lastServiceConnectedMillis", 0L)
    )
}
