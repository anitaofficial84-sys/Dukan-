package com.example.core

import java.security.MessageDigest

object SyncStatus {
    const val LOCAL_QUEUED = "LOCAL_QUEUED"
    const val SYNCING = "SYNCING"
    const val SYNCED = "SYNCED"
    const val FAILED = "FAILED"
}

object MutationOpType {
    const val CREATE_BILL = "CREATE_BILL"
    const val RECORD_BILL_PAYMENT = "RECORD_BILL_PAYMENT"
    const val RETURN_EXCHANGE_BILL = "RETURN_EXCHANGE_BILL"
    const val KHATA_ENTRY = "KHATA_ENTRY"
    const val NOTEBOOK_IMPORT = "NOTEBOOK_IMPORT"
    const val SAVE_PRODUCT = "SAVE_PRODUCT"
    const val ADJUST_STOCK = "ADJUST_STOCK"
    const val TOGGLE_PRODUCT_ONLINE = "TOGGLE_PRODUCT_ONLINE"
    const val DELETE_PRODUCT = "DELETE_PRODUCT"
    const val BULK_SAVE_PRODUCTS = "BULK_SAVE_PRODUCTS"
    const val SAVE_CUSTOMER = "SAVE_CUSTOMER"
    const val SET_AUTO_REMINDER = "SET_AUTO_REMINDER"
    const val MARK_REMINDER_SENT = "MARK_REMINDER_SENT"
    const val SAVE_SUPPLIER = "SAVE_SUPPLIER"
    const val CREATE_PO = "CREATE_PO"
    const val UPDATE_PO_STATUS = "UPDATE_PO_STATUS"
    const val SUPPLIER_PAYMENT = "SUPPLIER_PAYMENT"
    const val SAVE_EXPENSE = "SAVE_EXPENSE"
    const val SAVE_STAFF = "SAVE_STAFF"
    const val SAVE_SETTINGS = "SAVE_SETTINGS"
    const val SAVE_UDHAAR_ACK = "SAVE_UDHAAR_ACK"
    const val SAVE_UDHAAR_DISPUTE = "SAVE_UDHAAR_DISPUTE"
}

data class OfflineSyncSummary(
    val pendingCount: Int = 0,
    val failedCount: Int = 0,
    val isSyncing: Boolean = false,
    val lastSyncError: String = ""
) {
    val hasPendingWork: Boolean
        get() = pendingCount > 0 || failedCount > 0
}

data class RemoteDispatchOutcome(
    val primaryDocId: String = "",
    val secondaryIds: Map<String, String> = emptyMap(),
    val dispatchedToCache: Boolean = false,
    val syncedToServer: Boolean = false,
    val errorMessage: String = ""
)

object IdempotencyKeys {
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(raw: String): String = sha256Hex(raw.toByteArray(Charsets.UTF_8))

    /**
     * Generates a Firestore-rules-compliant deterministic document ID:
     * matches ^[a-zA-Z0-9_-]{1,128}$ (see firestore.rules isValidId).
     */
    fun deterministicDocId(prefix: String, idempotencyKey: String): String {
        val safePrefix = prefix.replace(Regex("[^a-zA-Z0-9_-]"), "").ifBlank { "doc" }.take(16)
        return "${safePrefix}_${sha256Hex(idempotencyKey).take(24)}"
    }

    fun forBill(clientAttemptKey: String): String =
        "bill_${clientAttemptKey.ifBlank { java.util.UUID.randomUUID().toString() }}"

    fun forBillPayment(billId: String, detectedEventId: String, clientAttemptKey: String): String =
        if (detectedEventId.isNotBlank()) {
            "pay_evt_${billId}_${detectedEventId}"
        } else {
            "pay_man_${billId}_${clientAttemptKey.ifBlank { java.util.UUID.randomUUID().toString() }}"
        }

    fun forReturnOrExchange(billId: String, exchange: Boolean): String =
        "ret_${billId}_${if (exchange) "EXCHANGE" else "RETURN"}"

    fun forNotebookImport(batchId: String): String =
        "nb_import_$batchId"

    fun forNotebookRowLedger(batchId: String, entryId: String, fingerprint: String): String =
        deterministicDocId("nbled", "$batchId|$entryId|$fingerprint")

    fun forKhataEntry(customerId: String, clientAttemptKey: String): String =
        "khata_${customerId}_${clientAttemptKey.ifBlank { java.util.UUID.randomUUID().toString() }}"

    fun forEntityCreate(prefix: String, clientAttemptKey: String): String =
        "${prefix}_${clientAttemptKey.ifBlank { java.util.UUID.randomUUID().toString() }}"

    fun forUdhaarAck(billId: String, version: Int, attemptKey: String): String =
        deterministicDocId("uack", "$billId|$version|$attemptKey")

    fun forUdhaarDispute(ackId: String, attemptKey: String): String =
        deterministicDocId("udisp", "$ackId|$attemptKey")
}
