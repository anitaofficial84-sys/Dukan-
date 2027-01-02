package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Metadata reference for a product photograph stored in app-private local storage.
 * Intentionally stores a relative file path and SHA-256 hash — NEVER raw image blobs.
 */
@Entity(
    tableName = "product_photos",
    indices = [
        Index(value = ["productId"]),
        Index(value = ["productId", "sha256Hash"], unique = true),
        Index(value = ["sha256Hash"])
    ]
)
data class ProductPhotoEntity(
    @PrimaryKey val id: String,
    val productId: String,
    val relativePath: String,
    val sha256Hash: String,
    val visualSignature: String = "",
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val fileSizeBytes: Long = 0L,
    val isPrimary: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "notebook_import_batches",
    indices = [Index(value = ["status"]), Index(value = ["createdAtMillis"])]
)
data class NotebookImportBatchEntity(
    @PrimaryKey val batchId: String,
    val title: String = "Khata Notebook Scan",
    val status: String = "DRAFT", // DRAFT | IMPORTED | CANCELLED
    val pageCount: Int = 0,
    val entryCount: Int = 0,
    val importedCount: Int = 0,
    val skippedDuplicateCount: Int = 0,
    val usedOnlineAi: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val confirmedAtMillis: Long = 0L,
    val notes: String = ""
)

@Entity(
    tableName = "notebook_pages",
    indices = [Index(value = ["batchId"]), Index(value = ["batchId", "pageOrder"])]
)
data class NotebookPageEntity(
    @PrimaryKey val pageId: String,
    val batchId: String,
    val pageOrder: Int,
    val originalRelativePath: String,
    val processedRelativePath: String = "",
    val sha256Hash: String,
    val rotationDegrees: Int = 0,
    val contrastLevel: Float = 1.0f,
    val ocrSource: String = "MLKIT_ON_DEVICE", // MLKIT_ON_DEVICE | FIREBASE_AI_CONSENTED
    val ocrConfidence: String = "MEDIUM", // HIGH | MEDIUM | LOW
    val ocrTextHash: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "notebook_import_entries",
    indices = [
        Index(value = ["batchId"]),
        Index(value = ["duplicateFingerprint"]),
        Index(value = ["customerId"])
    ]
)
data class NotebookImportEntryEntity(
    @PrimaryKey val entryId: String,
    val batchId: String,
    val pageId: String,
    val entryKind: String = "TRANSACTION", // TRANSACTION | OPENING_BALANCE
    val customerId: String = "",
    val customerNameRaw: String = "",
    val dateIso: String = "",
    val productNameRaw: String = "",
    val qty: Double = 0.0,
    val unit: String = "",
    val totalAmount: Double = 0.0,
    val paidAmount: Double = 0.0,
    val paymentMode: String = "CREDIT", // CREDIT | CASH | UPI | PARTIAL
    val balanceHint: Double = 0.0,
    val confidence: String = "LOW", // HIGH | MEDIUM | LOW
    val uncertaintyFlags: String = "", // comma-separated: DATE,AMOUNT,CUSTOMER,NAME,QTY
    val duplicateFingerprint: String = "",
    val isDuplicateFlagged: Boolean = false,
    val duplicateReason: String = "",
    val status: String = "REVIEW", // REVIEW | IMPORTED | SKIPPED | EXCLUDED
    val linkedLedgerId: String = "",
    val notes: String = ""
)

/**
 * Audit trail for Sinchan voice commands. Intentionally does NOT store raw audio bytes/files.
 */
@Entity(
    tableName = "voice_command_audits",
    indices = [Index(value = ["createdAtMillis"]), Index(value = ["commandFingerprint"])]
)
data class VoiceCommandAuditEntity(
    @PrimaryKey val auditId: String,
    val commandFingerprint: String,
    val transcriptText: String,
    val locale: String = "hi-IN",
    val triggerMode: String = "TAP_TO_TALK", // TAP_TO_TALK | IN_APP_WAKE | FGS_WAKE
    val intentType: String = "UNKNOWN",
    val resolvedEntitySummary: String = "",
    val status: String = "PREVIEW", // PREVIEW | CONFIRMED | CANCELLED | FAILED | INFO
    val resultMessage: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val confirmedAtMillis: Long = 0L
)

/**
 * Immutable append-only audit log for confirmed Smart AI operations across Photo Sell,
 * Sinchan Voice, and Physical Khata Notebook Import.
 */
@Entity(
    tableName = "smart_operation_audits",
    indices = [Index(value = ["source"]), Index(value = ["confirmedAtMillis"])]
)
data class SmartOperationAuditEntity(
    @PrimaryKey val opId: String,
    val source: String, // PHOTO_SELL | VOICE_SINCHAN | NOTEBOOK_IMPORT | PHOTO_CATALOG
    val targetEntityType: String, // BILL | PRODUCT | LEDGER | CUSTOMER | BATCH
    val targetEntityId: String,
    val summary: String,
    val usedOnlineAi: Boolean = false,
    val confirmedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Durable offline-first outbox entry persisted in Room BEFORE attempting remote Firestore sync.
 * Separates local commit success from remote sync status and enforces idempotency keys to
 * prevent duplicate bills, payments, or notebook imports across retries and force-stops.
 */
@Entity(
    tableName = "pending_sync_mutations",
    indices = [
        Index(value = ["userId", "syncStatus"]),
        Index(value = ["createdAtMillis"]),
        Index(value = ["operationType", "targetEntityId"])
    ]
)
data class PendingSyncMutationEntity(
    @PrimaryKey val idempotencyKey: String,
    val userId: String,
    val operationType: String,
    val targetEntityType: String,
    val targetEntityId: String = "",
    val secondaryEntityIdsJson: String = "",
    val payloadJson: String = "",
    val syncStatus: String = "LOCAL_QUEUED", // LOCAL_QUEUED | SYNCING | SYNCED | FAILED
    val firestoreDispatched: Boolean = false,
    val bankVerified: Boolean = false,
    val attemptCount: Int = 0,
    val lastAttemptAtMillis: Long = 0L,
    val nextRetryAtMillis: Long = 0L,
    val lastError: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val syncedAtMillis: Long = 0L
)

/**
 * Consent-based digital acknowledgement record for a credit-bearing bill.
 * Serves as supporting transaction evidence only; does not mutate financial balances on its own.
 */
@Entity(
    tableName = "verified_udhaar_records",
    indices = [
        Index(value = ["userId"]),
        Index(value = ["billId"]),
        Index(value = ["customerId"]),
        Index(value = ["status"]),
        Index(value = ["createdAtMillis"]),
        Index(value = ["billId", "billVersion"])
    ]
)
data class VerifiedUdhaarRecordEntity(
    @PrimaryKey val ackId: String,
    val userId: String,
    val billId: String,
    val billNumber: String = "",
    val billVersion: Int = 1,
    val customerId: String,
    val customerName: String = "",
    val customerPhone: String = "",
    val status: String = "PENDING",
    val ackMethod: String = "NONE",
    val itemsSnapshotJson: String = "[]",
    val subtotal: Double = 0.0,
    val discountAmount: Double = 0.0,
    val taxAmount: Double = 0.0,
    val totalBillAmount: Double = 0.0,
    val paidAtBillTime: Double = 0.0,
    val previousOutstandingBalance: Double = 0.0,
    val newCreditAmount: Double = 0.0,
    val consentStatement: String = "",
    val signatureRelativePath: String = "",
    val signatureSha256: String = "",
    val customerAckAtMillis: Long = 0L,
    val shopkeeperUid: String = "",
    val shopkeeperEmail: String = "",
    val shopkeeperConfirmedAtMillis: Long = 0L,
    val supersedesAckId: String = "",
    val supersededByAckId: String = "",
    val supersededReason: String = "",
    val receiptNumber: String = "",
    val notes: String = "",
    val syncStatus: String = "LOCAL_QUEUED",
    val idempotencyKey: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Dispute / clarification record linked to a Verified Udhaar acknowledgement.
 * Logged strictly without mutating original acknowledgement snapshots or customer balances.
 */
@Entity(
    tableName = "udhaar_disputes",
    indices = [
        Index(value = ["userId"]),
        Index(value = ["ackId"]),
        Index(value = ["billId"]),
        Index(value = ["customerId"]),
        Index(value = ["status"]),
        Index(value = ["openedAtMillis"])
    ]
)
data class UdhaarDisputeEntity(
    @PrimaryKey val disputeId: String,
    val userId: String,
    val ackId: String,
    val billId: String = "",
    val billNumber: String = "",
    val billVersion: Int = 1,
    val customerId: String,
    val customerName: String = "",
    val category: String = "OTHER_CLARIFICATION",
    val status: String = "OPEN",
    val description: String = "",
    val resolutionNotes: String = "",
    val openedAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val resolvedAtMillis: Long = 0L,
    val syncStatus: String = "LOCAL_QUEUED",
    val idempotencyKey: String = ""
)

/**
 * Per-customer salted PBKDF2-HMAC-SHA256 hash for local Transaction ACK PIN verification.
 * Never stores plaintext PINs and is never synced to cloud in plaintext or hash form.
 */
@Entity(
    tableName = "customer_ack_pins",
    primaryKeys = ["userId", "customerId"],
    indices = [
        Index(value = ["userId"])
    ]
)
data class CustomerAckPinEntity(
    val customerId: String,
    val userId: String,
    val pinSaltBase64: String,
    val pinHashBase64: String,
    val failedAttempts: Int = 0,
    val lockedUntilMillis: Long = 0L,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)


