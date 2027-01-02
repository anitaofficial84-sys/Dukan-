package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.VerifiedUdhaarRecordEntity
import com.example.data.UdhaarDisputeEntity

object UdhaarAckStatus {
    const val PENDING = "PENDING"
    const val VERIFIED = "VERIFIED"
    const val UNVERIFIED = "UNVERIFIED"
    const val CUSTOMER_DECLINED = "CUSTOMER_DECLINED"
    const val CANCELLED = "CANCELLED"
    const val SUPERSEDED = "SUPERSEDED"

    val ALL = listOf(PENDING, VERIFIED, UNVERIFIED, CUSTOMER_DECLINED, CANCELLED, SUPERSEDED)

    fun displayLabel(status: String): String = when (status.uppercase()) {
        VERIFIED -> "Verified Udhaar"
        UNVERIFIED -> "Unverified Credit"
        CUSTOMER_DECLINED -> "Customer Declined"
        CANCELLED -> "Cancelled"
        SUPERSEDED -> "Superseded"
        else -> "Pending Ack"
    }
}

object UdhaarAckMethod {
    const val NONE = "NONE"
    const val DIGITAL_SIGNATURE = "DIGITAL_SIGNATURE"
    const val CUSTOMER_PIN = "CUSTOMER_PIN"
    const val OTP_UNAVAILABLE = "OTP_UNAVAILABLE"
    const val CUSTOMER_DECLINED = "CUSTOMER_DECLINED"

    val ALL = listOf(NONE, DIGITAL_SIGNATURE, CUSTOMER_PIN, OTP_UNAVAILABLE, CUSTOMER_DECLINED)

    fun displayLabel(method: String): String = when (method.uppercase()) {
        DIGITAL_SIGNATURE -> "Digital Signature"
        CUSTOMER_PIN -> "Customer ACK PIN"
        OTP_UNAVAILABLE -> "OTP (Unavailable)"
        CUSTOMER_DECLINED -> "Customer Declined"
        else -> "None"
    }
}

object UdhaarDisputeCategory {
    const val QUANTITY_DISPUTE = "QUANTITY_DISPUTE"
    const val AMOUNT_DISPUTE = "AMOUNT_DISPUTE"
    const val INCORRECT_PRODUCT = "INCORRECT_PRODUCT"
    const val TRANSACTION_NOT_RECOGNIZED = "TRANSACTION_NOT_RECOGNIZED"
    const val OTHER_CLARIFICATION = "OTHER_CLARIFICATION"

    val ALL = listOf(
        QUANTITY_DISPUTE,
        AMOUNT_DISPUTE,
        INCORRECT_PRODUCT,
        TRANSACTION_NOT_RECOGNIZED,
        OTHER_CLARIFICATION
    )

    fun displayLabel(category: String): String = when (category.uppercase()) {
        QUANTITY_DISPUTE -> "Quantity Mismatch"
        AMOUNT_DISPUTE -> "Amount Mismatch"
        INCORRECT_PRODUCT -> "Incorrect Product"
        TRANSACTION_NOT_RECOGNIZED -> "Transaction Not Recognized"
        else -> "Other Clarification"
    }
}

object UdhaarDisputeStatus {
    const val OPEN = "OPEN"
    const val UNDER_REVIEW = "UNDER_REVIEW"
    const val RESOLVED = "RESOLVED"
    const val CLOSED = "CLOSED"

    val ALL = listOf(OPEN, UNDER_REVIEW, RESOLVED, CLOSED)

    fun displayLabel(status: String): String = when (status.uppercase()) {
        OPEN -> "Open Dispute"
        UNDER_REVIEW -> "Under Review"
        RESOLVED -> "Resolved"
        CLOSED -> "Closed"
        else -> status
    }
}

enum class UdhaarHistoryFilter(val label: String) {
    ALL("All"),
    VERIFIED("Verified"),
    UNVERIFIED("Unverified"),
    PENDING("Pending"),
    DISPUTED("Disputed"),
    PAID("Paid"),
    OUTSTANDING("Outstanding")
}

data class UdhaarItemSnapshot(
    val productId: String = "",
    val name: String = "",
    val variant: String = "",
    val unit: String = "pcs",
    val qty: Double = 0.0,
    val unitPrice: Double = 0.0,
    val gstPercent: Double = 0.0,
    val lineTotal: Double = 0.0
)

data class OtpProviderStatus(
    val isAvailable: Boolean = false,
    val statusLabel: String = "Unavailable — no SMS/WhatsApp verification provider configured",
    val detail: String = "OTP delivery cannot be performed because no live SMS or WhatsApp Business verification gateway is configured. Use Digital Signature, Customer ACK PIN, or save unverified instead."
)

data class PendingCreditCheckoutDraft(
    val attemptKey: String,
    val paymentMode: String,
    val manualDiscount: Double,
    val paidAmount: Double,
    val notes: String,
    val dueDays: Int,
    val splitCash: Double,
    val splitUpi: Double,
    val couponCode: String,
    val couponDiscount: Double,
    val pointsRedeemed: Int,
    val paymentReference: String,
    val partialPaidMode: String,
    val customer: Customer,
    val previousOutstandingBalance: Double,
    val subtotal: Double,
    val totalDiscount: Double,
    val taxAmount: Double,
    val grandTotal: Double,
    val paidNow: Double,
    val newCreditAmount: Double,
    val items: List<UdhaarItemSnapshot>,
    val previewBillNumber: String,
    val timestampMillis: Long
)

data class UdhaarReconciledSummary(
    val record: VerifiedUdhaarRecordEntity,
    val linkedBill: Bill?,
    val liveCustomerOutstanding: Double,
    val originalCreditAmount: Double,
    val paidSinceBill: Double,
    val returnedOrReversedAmount: Double,
    val currentBillRemainingDue: Double,
    val settlementStatusLabel: String,
    val isPaid: Boolean,
    val isPartialPaid: Boolean,
    val activeDisputeCount: Int,
    val totalDisputeCount: Int,
    val disputes: List<UdhaarDisputeEntity>,
    val versionChain: List<VerifiedUdhaarRecordEntity>
) {
    val hasOpenDispute: Boolean get() = activeDisputeCount > 0
}

sealed interface PinVerifyOutcome {
    data class Verified(val updatedEntity: com.example.data.CustomerAckPinEntity) : PinVerifyOutcome
    data class Mismatch(
        val updatedEntity: com.example.data.CustomerAckPinEntity,
        val attemptsRemaining: Int,
        val isNowLocked: Boolean
    ) : PinVerifyOutcome
    data class Locked(val remainingMillis: Long) : PinVerifyOutcome
    data object NotConfigured : PinVerifyOutcome
}
