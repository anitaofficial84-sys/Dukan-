package com.example.data

import java.util.UUID

data class UpiSettings(
    val payeeName: String = "",
    val upiId: String = "",
    val detectionEnabled: Boolean = false,
    val privacyAcknowledged: Boolean = false
)

enum class DetectedPaymentStatus {
    PENDING_REVIEW,
    UNMATCHED,
    CONFIRMED,
    DISMISSED
}

enum class PaymentAuditOrigin {
    MANUAL_PAISA_MILA,
    NOTIFICATION_ASSISTED
}

/**
 * Minimal local representation of a supported incoming Google Pay payment notification.
 * Intentionally does NOT store raw notification body text or unrelated metadata.
 */
data class DetectedUpiPayment(
    val id: String = UUID.randomUUID().toString(),
    val fingerprint: String = "",
    val amount: Double = 0.0,
    val senderName: String = "",
    val sourcePackage: String = "",
    val sourceLabel: String = "Google Pay notification",
    val notificationId: Int = 0,
    val notificationKey: String = "",
    val notificationTag: String = "",
    val postTimeMillis: Long = 0L,
    val detectedAtMillis: Long = System.currentTimeMillis(),
    val status: DetectedPaymentStatus = DetectedPaymentStatus.PENDING_REVIEW,
    val matchedBillId: String = "",
    val matchedBillNumber: String = "",
    val matchedCustomerId: String = "",
    val allocatedAmount: Double = 0.0,
    val confirmationTimestampMillis: Long = 0L,
    val note: String = ""
)

data class UpiPaymentAuditRecord(
    val id: String = UUID.randomUUID().toString(),
    val billId: String = "",
    val billNumber: String = "",
    val customerId: String = "",
    val customerName: String = "Walk-in",
    val amountReceived: Double = 0.0,
    val paymentMethod: String = "UPI",
    val senderName: String = "",
    val notificationSource: String = "",
    val paymentReference: String = "",
    val transactionTimestampMillis: Long = System.currentTimeMillis(),
    val confirmationTimestampMillis: Long = System.currentTimeMillis(),
    val origin: PaymentAuditOrigin = PaymentAuditOrigin.MANUAL_PAISA_MILA,
    val remainingOutstandingAfter: Double = 0.0,
    val fingerprint: String = "",
    val note: String = "",
    val idempotencyKey: String = "",
    val syncStatus: String = "SYNCED",
    val bankVerified: Boolean = false
)

data class UpiPaymentSnapshot(
    val settings: UpiSettings = UpiSettings(),
    val detectedPayments: List<DetectedUpiPayment> = emptyList(),
    val processedFingerprints: Set<String> = emptySet(),
    val auditHistory: List<UpiPaymentAuditRecord> = emptyList(),
    val lastServiceConnectedMillis: Long = 0L
)
