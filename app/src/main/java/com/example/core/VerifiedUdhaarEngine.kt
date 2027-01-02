package com.example.core

import com.example.data.Bill
import com.example.data.CartItem
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.LedgerEntry
import com.example.data.Product
import com.example.data.RefundRecord
import com.example.data.ShopSettings
import com.example.data.UdhaarDisputeEntity
import com.example.data.VerifiedUdhaarRecordEntity
import com.example.data.decodeBillLine
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

/**
 * Core domain engine for Phase 11: Verified Udhaar & Transaction Acknowledgement System.
 *
 * Design invariants:
 * - Supporting transaction evidence ONLY; never claims legal proof or guaranteed dispute prevention.
 * - Never fabricates OTPs or claims SMS/WhatsApp delivery without a real configured gateway.
 * - Never creates duplicate bill/ledger financial entries during acknowledgement.
 * - Original acknowledged snapshot remains immutable; subsequent edits supersede via billVersion + 1.
 * - Repayments & returns dynamically reconcile live balance without mutating historical acknowledgement.
 */
object VerifiedUdhaarEngine {

    const val LEGAL_SUPPORT_DISCLAIMER =
        "Supporting digital transaction record only. Does not constitute legal proof or prevent all disputes."

    const val DEFAULT_CONSENT_STATEMENT =
        "I confirm that I have reviewed the items, quantities, amounts, previous due, and new credit recorded above."

    fun checkOtpProviderAvailability(): OtpProviderStatus = OtpProviderStatus(isAvailable = false)

    fun encodeItemsSnapshotJson(items: List<UdhaarItemSnapshot>): String = JSONArray().apply {
        items.forEach { item ->
            put(JSONObject().apply {
                put("productId", item.productId)
                put("name", item.name)
                put("variant", item.variant)
                put("unit", item.unit)
                put("qty", roundTwo(item.qty))
                put("unitPrice", roundTwo(item.unitPrice))
                put("gstPercent", roundTwo(item.gstPercent))
                put("lineTotal", roundTwo(item.lineTotal))
            })
        }
    }.toString()

    fun decodeItemsSnapshotJson(raw: String): List<UdhaarItemSnapshot> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        UdhaarItemSnapshot(
                            productId = o.optString("productId"),
                            name = o.optString("name"),
                            variant = o.optString("variant"),
                            unit = o.optString("unit", "pcs"),
                            qty = o.optDouble("qty", 0.0),
                            unitPrice = o.optDouble("unitPrice", 0.0),
                            gstPercent = o.optDouble("gstPercent", 0.0),
                            lineTotal = o.optDouble("lineTotal", 0.0)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun snapshotsFromCart(cart: List<CartItem>): List<UdhaarItemSnapshot> =
        cart.map { item ->
            val unitPrice = roundTwo(item.effectiveSellingPrice)
            UdhaarItemSnapshot(
                productId = item.product.id,
                name = item.product.name,
                variant = item.product.variant,
                unit = item.product.unit.ifBlank { "pcs" },
                qty = roundTwo(item.qty),
                unitPrice = unitPrice,
                gstPercent = roundTwo(item.product.gstPercent),
                lineTotal = roundTwo(unitPrice * item.qty)
            )
        }

    fun snapshotsFromBill(bill: Bill, products: List<Product> = emptyList()): List<UdhaarItemSnapshot> {
        val byId = products.associateBy { it.id }
        return bill.itemsSummary.mapNotNull { raw ->
            val parsed = decodeBillLine(raw) ?: return@mapNotNull null
            val prod = byId[parsed.productId]
            UdhaarItemSnapshot(
                productId = parsed.productId,
                name = parsed.name,
                variant = prod?.variant.orEmpty(),
                unit = prod?.unit?.ifBlank { "pcs" } ?: "pcs",
                qty = roundTwo(parsed.qty),
                unitPrice = roundTwo(parsed.price),
                gstPercent = roundTwo(parsed.gstPercent),
                lineTotal = roundTwo(parsed.qty * parsed.price)
            )
        }
    }

    fun buildReceiptNumber(billNumber: String, billVersion: Int, ackId: String): String {
        val cleanBill = billNumber.trim().ifBlank { ackId.take(8).uppercase(Locale.US) }
        return "ACK-$cleanBill-V${billVersion.coerceAtLeast(1)}"
    }

    /**
     * Builds an immutable acknowledgement record from a POS draft or an existing credit bill.
     * Requires shopkeeper session UID when status is [UdhaarAckStatus.VERIFIED] or [UdhaarAckStatus.UNVERIFIED].
     */
    fun createAcknowledgementRecord(
        ackId: String,
        userId: String,
        billId: String,
        billNumber: String,
        billVersion: Int = 1,
        customer: Customer,
        items: List<UdhaarItemSnapshot>,
        subtotal: Double,
        discountAmount: Double,
        taxAmount: Double,
        totalBillAmount: Double,
        paidAtBillTime: Double,
        previousOutstandingBalance: Double,
        newCreditAmount: Double,
        ackMethod: String,
        customerAcknowledged: Boolean,
        customerDeclined: Boolean,
        saveAsUnverified: Boolean = false,
        consentStatement: String = DEFAULT_CONSENT_STATEMENT,
        signatureRelativePath: String = "",
        signatureSha256: String = "",
        customerAckAtMillis: Long = 0L,
        shopkeeperUid: String = "",
        shopkeeperEmail: String = "",
        shopkeeperConfirmedAtMillis: Long = 0L,
        supersedesAckId: String = "",
        notes: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): Result<VerifiedUdhaarRecordEntity> {
        if (userId.isBlank()) {
            return Result.failure(IllegalStateException("Authenticated user session required."))
        }
        if (customer.id.isBlank()) {
            return Result.failure(IllegalArgumentException("Verified Udhaar requires a linked customer."))
        }
        val monetaryInputs = listOf(
            subtotal, discountAmount, taxAmount, totalBillAmount,
            paidAtBillTime, previousOutstandingBalance, newCreditAmount
        )
        if (monetaryInputs.any { !it.isFinite() || it < 0.0 }) {
            return Result.failure(IllegalArgumentException("Udhaar amounts must be finite, non-negative numbers."))
        }
        if (items.any { item ->
                !item.qty.isFinite() || item.qty <= 0.0 ||
                    !item.unitPrice.isFinite() || item.unitPrice < 0.0 ||
                    !item.gstPercent.isFinite() || item.gstPercent !in 0.0..100.0 ||
                    !item.lineTotal.isFinite() || item.lineTotal < 0.0
            }) {
            return Result.failure(IllegalArgumentException("Udhaar item quantities, prices, and GST must be valid finite values."))
        }
        if (newCreditAmount <= 0.01) {
            return Result.failure(IllegalArgumentException("Credit amount must be greater than ₹0."))
        }

        val resolvedStatus = when {
            customerDeclined -> UdhaarAckStatus.CUSTOMER_DECLINED
            saveAsUnverified -> {
                if (shopkeeperUid.isBlank()) {
                    return Result.failure(IllegalStateException("Shopkeeper sign-in required to confirm unverified credit save."))
                }
                UdhaarAckStatus.UNVERIFIED
            }
            customerAcknowledged && shopkeeperConfirmedAtMillis > 0L -> {
                if (shopkeeperUid.isBlank()) {
                    return Result.failure(IllegalStateException("Shopkeeper sign-in required to confirm Verified Udhaar."))
                }
                if (ackMethod !in listOf(UdhaarAckMethod.DIGITAL_SIGNATURE, UdhaarAckMethod.CUSTOMER_PIN)) {
                    return Result.failure(IllegalArgumentException("Select Digital Signature or Customer PIN to verify."))
                }
                if (ackMethod == UdhaarAckMethod.DIGITAL_SIGNATURE && signatureRelativePath.isBlank()) {
                    return Result.failure(IllegalArgumentException("Customer signature is required for Digital Signature verification."))
                }
                UdhaarAckStatus.VERIFIED
            }
            customerAcknowledged -> UdhaarAckStatus.PENDING
            else -> UdhaarAckStatus.UNVERIFIED
        }

        val resolvedMethod = when {
            customerDeclined -> UdhaarAckMethod.CUSTOMER_DECLINED
            resolvedStatus == UdhaarAckStatus.UNVERIFIED && !customerAcknowledged -> UdhaarAckMethod.NONE
            else -> ackMethod
        }

        val entity = VerifiedUdhaarRecordEntity(
            ackId = ackId,
            userId = userId,
            billId = billId,
            billNumber = billNumber.ifBlank { "DRAFT" },
            billVersion = billVersion.coerceAtLeast(1),
            customerId = customer.id,
            customerName = customer.name,
            customerPhone = customer.phone,
            status = resolvedStatus,
            ackMethod = resolvedMethod,
            itemsSnapshotJson = encodeItemsSnapshotJson(items),
            subtotal = roundTwo(subtotal.coerceAtLeast(0.0)),
            discountAmount = roundTwo(discountAmount.coerceAtLeast(0.0)),
            taxAmount = roundTwo(taxAmount.coerceAtLeast(0.0)),
            totalBillAmount = roundTwo(totalBillAmount.coerceAtLeast(0.0)),
            paidAtBillTime = roundTwo(paidAtBillTime.coerceAtLeast(0.0)),
            previousOutstandingBalance = roundTwo(previousOutstandingBalance.coerceAtLeast(0.0)),
            newCreditAmount = roundTwo(newCreditAmount.coerceAtLeast(0.0)),
            consentStatement = consentStatement.ifBlank { DEFAULT_CONSENT_STATEMENT },
            signatureRelativePath = signatureRelativePath,
            signatureSha256 = signatureSha256,
            customerAckAtMillis = if (customerAcknowledged || customerDeclined) {
                customerAckAtMillis.takeIf { it > 0L } ?: nowMillis
            } else 0L,
            shopkeeperUid = if (shopkeeperConfirmedAtMillis > 0L) shopkeeperUid else "",
            shopkeeperEmail = if (shopkeeperConfirmedAtMillis > 0L) shopkeeperEmail else "",
            shopkeeperConfirmedAtMillis = shopkeeperConfirmedAtMillis,
            supersedesAckId = supersedesAckId,
            supersededByAckId = "",
            supersededReason = "",
            receiptNumber = buildReceiptNumber(billNumber, billVersion, ackId),
            notes = notes.trim().take(240),
            syncStatus = SyncStatus.LOCAL_QUEUED,
            idempotencyKey = IdempotencyKeys.sha256Hex("udhaar_ack|$billId|$billVersion|$ackId"),
            createdAtMillis = nowMillis,
            updatedAtMillis = nowMillis
        )
        return Result.success(entity)
    }

    /**
     * Marks an earlier acknowledgement as SUPERSEDED without mutating any original snapshot numbers,
     * items, signatures, or timestamps, and produces a fresh version requiring new customer + shopkeeper consent.
     */
    fun createSupersededRevision(
        previousRecord: VerifiedUdhaarRecordEntity,
        newAckId: String,
        updatedItems: List<UdhaarItemSnapshot>,
        updatedSubtotal: Double,
        updatedDiscount: Double,
        updatedTax: Double,
        updatedTotalBillAmount: Double,
        updatedPaidAtBillTime: Double,
        updatedNewCreditAmount: Double,
        reason: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<VerifiedUdhaarRecordEntity, VerifiedUdhaarRecordEntity> {
        val cleanReason = reason.trim().ifBlank { "Bill revised by shopkeeper" }.take(200)
        val supersededOld = previousRecord.copy(
            status = UdhaarAckStatus.SUPERSEDED,
            supersededByAckId = newAckId,
            supersededReason = cleanReason,
            updatedAtMillis = nowMillis,
            syncStatus = SyncStatus.LOCAL_QUEUED
        )
        val nextVersion = previousRecord.billVersion + 1
        val newDraft = VerifiedUdhaarRecordEntity(
            ackId = newAckId,
            userId = previousRecord.userId,
            billId = previousRecord.billId,
            billNumber = previousRecord.billNumber,
            billVersion = nextVersion,
            customerId = previousRecord.customerId,
            customerName = previousRecord.customerName,
            customerPhone = previousRecord.customerPhone,
            status = UdhaarAckStatus.PENDING,
            ackMethod = UdhaarAckMethod.NONE,
            itemsSnapshotJson = encodeItemsSnapshotJson(updatedItems),
            subtotal = roundTwo(updatedSubtotal.coerceAtLeast(0.0)),
            discountAmount = roundTwo(updatedDiscount.coerceAtLeast(0.0)),
            taxAmount = roundTwo(updatedTax.coerceAtLeast(0.0)),
            totalBillAmount = roundTwo(updatedTotalBillAmount.coerceAtLeast(0.0)),
            paidAtBillTime = roundTwo(updatedPaidAtBillTime.coerceAtLeast(0.0)),
            previousOutstandingBalance = previousRecord.previousOutstandingBalance,
            newCreditAmount = roundTwo(updatedNewCreditAmount.coerceAtLeast(0.0)),
            consentStatement = DEFAULT_CONSENT_STATEMENT,
            signatureRelativePath = "",
            signatureSha256 = "",
            customerAckAtMillis = 0L,
            shopkeeperUid = "",
            shopkeeperEmail = "",
            shopkeeperConfirmedAtMillis = 0L,
            supersedesAckId = previousRecord.ackId,
            supersededByAckId = "",
            supersededReason = "",
            receiptNumber = buildReceiptNumber(previousRecord.billNumber, nextVersion, newAckId),
            notes = "Revision v$nextVersion: $cleanReason".take(240),
            syncStatus = SyncStatus.LOCAL_QUEUED,
            idempotencyKey = IdempotencyKeys.sha256Hex("udhaar_ack|${previousRecord.billId}|$nextVersion|$newAckId"),
            createdAtMillis = nowMillis,
            updatedAtMillis = nowMillis
        )
        return supersededOld to newDraft
    }

    /**
     * Returns only current (latest non-superseded) acknowledgement records by billId.
     * Falls back cleanly if multiple revisions exist for the same bill.
     */
    fun latestRecordsByBill(records: List<VerifiedUdhaarRecordEntity>): List<VerifiedUdhaarRecordEntity> {
        if (records.isEmpty()) return emptyList()
        return records
            .groupBy { it.billId.ifBlank { it.ackId } }
            .values
            .map { versions ->
                val nonSuperseded = versions.filter { it.status != UdhaarAckStatus.SUPERSEDED }
                (if (nonSuperseded.isNotEmpty()) nonSuperseded else versions)
                    .maxWith(compareBy<VerifiedUdhaarRecordEntity> { it.billVersion }.thenBy { it.updatedAtMillis })
            }
            .sortedByDescending { it.createdAtMillis }
    }

    fun reconcileSummary(
        record: VerifiedUdhaarRecordEntity,
        allRecords: List<VerifiedUdhaarRecordEntity>,
        bills: List<Bill>,
        customers: List<Customer>,
        refunds: List<RefundRecord>,
        disputes: List<UdhaarDisputeEntity>,
        ledger: List<LedgerEntry> = emptyList(),
        customerTransactions: List<CustomerTransactionRecord> = emptyList()
    ): UdhaarReconciledSummary {
        val linkedBill = bills.firstOrNull {
            (record.billId.isNotBlank() && it.id == record.billId) ||
                (record.billNumber.isNotBlank() && it.billNumber.equals(record.billNumber, true) && it.customerId == record.customerId)
        }
        val liveCustomer = customers.firstOrNull { it.id == record.customerId }
        val origCredit = roundTwo(record.newCreditAmount.coerceAtLeast(0.0))

        val billRefundCreditReversed = roundTwo(
            refunds.filter {
                (record.billId.isNotBlank() && it.billId == record.billId) ||
                    (record.billNumber.isNotBlank() && it.billNumber.equals(record.billNumber, true) && it.customerId == record.customerId)
            }.sumOf { it.udhaarReduced.coerceAtLeast(0.0) }
        )

        val currentBillRemainingDue: Double
        val paidSinceBill: Double
        if (linkedBill != null) {
            val statusUp = linkedBill.status.uppercase(Locale.US)
            if (statusUp == "RETURNED" || statusUp == "EXCHANGED") {
                currentBillRemainingDue = 0.0
                paidSinceBill = roundTwo((linkedBill.paidAmount - record.paidAtBillTime).coerceAtLeast(0.0))
            } else {
                currentBillRemainingDue = roundTwo(linkedBill.dueAmount.coerceAtLeast(0.0))
                paidSinceBill = roundTwo((linkedBill.paidAmount - record.paidAtBillTime).coerceAtLeast(0.0))
            }
        } else {
            // If linked bill not loaded (e.g. historical local record), derive from ledger/tx payments for that customer if exact bill ref exists
            val matchedTransactions = customerTransactions.filter {
                it.customerId == record.customerId &&
                    it.txType == "PAYMENT" &&
                    record.billId.isNotBlank() && it.billId == record.billId
            }
            // CustomerTransactionRecord is the local mirror of the same ledger document.
            // Count the Firestore ledger row only when no local mirror references its stable ID.
            val mirroredLedgerIds = matchedTransactions.mapNotNull { tx ->
                tx.sourceKey.takeIf { it.startsWith("ledger:") }
                    ?.removePrefix("ledger:")
                    ?.takeIf(String::isNotBlank)
            }.toSet()
            val ledgerOnlyPayments = ledger.filter {
                it.customerId == record.customerId &&
                    it.entryType.equals("PAYMENT", true) &&
                    !it.note.startsWith("Reversal for", true) &&
                    record.billNumber.isNotBlank() &&
                    it.note.contains(record.billNumber, ignoreCase = true) &&
                    it.id !in mirroredLedgerIds
            }
            val matchedPayments = matchedTransactions.sumOf { it.paidAmount.coerceAtLeast(0.0) } +
                ledgerOnlyPayments.sumOf { it.amount.coerceAtLeast(0.0) }
            paidSinceBill = roundTwo(matchedPayments)
            currentBillRemainingDue = roundTwo((origCredit - paidSinceBill - billRefundCreditReversed).coerceAtLeast(0.0))
        }

        val liveCustDue = roundTwo(liveCustomer?.udhaarBalance ?: currentBillRemainingDue)
        val isReturned = linkedBill?.status.orEmpty().uppercase(Locale.US) in setOf("RETURNED", "EXCHANGED")
        val isPaid = !isReturned && currentBillRemainingDue <= 0.01
        val isPartialPaid = !isReturned && currentBillRemainingDue > 0.01 && paidSinceBill > 0.01

        val settlementLabel = when {
            isReturned -> "RETURNED"
            isPaid -> "PAID"
            isPartialPaid -> "PARTIAL"
            else -> "OUTSTANDING"
        }

        val relatedDisputes = disputes.filter {
            it.ackId == record.ackId ||
                (record.billId.isNotBlank() && it.billId == record.billId)
        }.sortedByDescending { it.openedAtMillis }

        val activeDisputeCount = relatedDisputes.count {
            it.status in listOf(UdhaarDisputeStatus.OPEN, UdhaarDisputeStatus.UNDER_REVIEW)
        }

        val chain = allRecords
            .filter {
                (record.billId.isNotBlank() && it.billId == record.billId) ||
                    it.ackId == record.ackId
            }
            .sortedBy { it.billVersion }

        return UdhaarReconciledSummary(
            record = record,
            linkedBill = linkedBill,
            liveCustomerOutstanding = liveCustDue,
            originalCreditAmount = origCredit,
            paidSinceBill = paidSinceBill,
            returnedOrReversedAmount = billRefundCreditReversed,
            currentBillRemainingDue = currentBillRemainingDue,
            settlementStatusLabel = settlementLabel,
            isPaid = isPaid,
            isPartialPaid = isPartialPaid,
            activeDisputeCount = activeDisputeCount,
            totalDisputeCount = relatedDisputes.size,
            disputes = relatedDisputes,
            versionChain = chain
        )
    }

    fun matchesFilter(summary: UdhaarReconciledSummary, filter: UdhaarHistoryFilter): Boolean =
        when (filter) {
            UdhaarHistoryFilter.ALL -> true
            UdhaarHistoryFilter.VERIFIED -> summary.record.status == UdhaarAckStatus.VERIFIED
            UdhaarHistoryFilter.UNVERIFIED ->
                summary.record.status == UdhaarAckStatus.UNVERIFIED ||
                    summary.record.status == UdhaarAckStatus.CUSTOMER_DECLINED ||
                    summary.record.status == UdhaarAckStatus.CANCELLED
            UdhaarHistoryFilter.PENDING -> summary.record.status == UdhaarAckStatus.PENDING
            UdhaarHistoryFilter.DISPUTED -> summary.totalDisputeCount > 0
            UdhaarHistoryFilter.PAID -> summary.isPaid
            UdhaarHistoryFilter.OUTSTANDING -> summary.currentBillRemainingDue > 0.01
        }

    fun buildReceiptShareText(
        summary: UdhaarReconciledSummary,
        shop: ShopSettings
    ): String {
        val r = summary.record
        val items = decodeItemsSnapshotJson(r.itemsSnapshotJson)
        return buildString {
            appendLine("=== VERIFIED UDHAAR ACKNOWLEDGEMENT RECEIPT ===")
            appendLine(shop.shopName.ifBlank { "My Dukan" })
            if (shop.phone.isNotBlank()) appendLine("Shop Ph: ${shop.phone}")
            appendLine("Receipt #: ${r.receiptNumber}")
            appendLine("Bill #: ${r.billNumber} (v${r.billVersion}) • ${UdhaarAckStatus.displayLabel(r.status)}")
            appendLine("Date/Time: ${formatDateTimeIst(r.createdAtMillis)} IST")
            appendLine("Customer: ${r.customerName}${if (r.customerPhone.isNotBlank()) " (${r.customerPhone})" else ""}")
            appendLine("----------------------------------------")
            items.forEach { item ->
                val v = if (item.variant.isNotBlank()) " (${item.variant})" else ""
                appendLine("${item.name}$v")
                appendLine("  ${formatQty(item.qty)} ${item.unit} x ${formatInr(item.unitPrice, true)} = ${formatInr(item.lineTotal, true)}")
            }
            appendLine("----------------------------------------")
            appendLine("Subtotal:         ${formatInr(r.subtotal, true)}")
            if (r.discountAmount > 0.009) appendLine("Discount:        -${formatInr(r.discountAmount, true)}")
            if (r.taxAmount > 0.009) appendLine("GST Tax:          ${formatInr(r.taxAmount, true)}")
            appendLine("Bill Total:       ${formatInr(r.totalBillAmount, true)}")
            appendLine("Paid at Billing:  ${formatInr(r.paidAtBillTime, true)}")
            appendLine("Previous Due:     ${formatInr(r.previousOutstandingBalance, true)}")
            appendLine("New Credit Added: ${formatInr(r.newCreditAmount, true)}")
            appendLine("----------------------------------------")
            appendLine("Customer Ack:     ${UdhaarAckMethod.displayLabel(r.ackMethod)}")
            if (r.customerAckAtMillis > 0L) {
                appendLine("Ack Timestamp:    ${formatDateTimeIst(r.customerAckAtMillis)} IST")
                appendLine("Consent: \"${r.consentStatement}\"")
            }
            if (r.signatureSha256.isNotBlank()) {
                appendLine("Signature Hash:   ${r.signatureSha256.take(16)}...")
            }
            if (r.shopkeeperConfirmedAtMillis > 0L) {
                val shopkeeperLabel = r.shopkeeperEmail.ifBlank { r.shopkeeperUid }
                appendLine("Shopkeeper Conf.: $shopkeeperLabel at ${formatDateTimeIst(r.shopkeeperConfirmedAtMillis)} IST")
            }
            appendLine("----------------------------------------")
            appendLine("Live Repayment Reconciliation:")
            appendLine("  Paid Since Bill:     ${formatInr(summary.paidSinceBill, true)}")
            if (summary.returnedOrReversedAmount > 0.009) {
                appendLine("  Returned/Reversed:   ${formatInr(summary.returnedOrReversedAmount, true)}")
            }
            appendLine("  Current Bill Due:    ${formatInr(summary.currentBillRemainingDue, true)} (${summary.settlementStatusLabel})")
            appendLine("  Customer Total Due:  ${formatInr(summary.liveCustomerOutstanding, true)}")
            if (summary.totalDisputeCount > 0) {
                appendLine("Disputes Logged: ${summary.totalDisputeCount} (${summary.activeDisputeCount} active)")
            }
            if (r.supersededByAckId.isNotBlank()) {
                appendLine("SUPERSEDED BY: ${r.supersededByAckId} (${r.supersededReason})")
            }
            appendLine("----------------------------------------")
            appendLine(LEGAL_SUPPORT_DISCLAIMER)
        }
    }

    /**
     * Builds a Dispute record without modifying the original acknowledgement or customer financial balance.
     */
    fun createDisputeRecord(
        disputeId: String,
        userId: String,
        record: VerifiedUdhaarRecordEntity,
        category: String,
        description: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<UdhaarDisputeEntity> {
        if (userId.isBlank()) {
            return Result.failure(IllegalStateException("Authenticated session required."))
        }
        if (record.userId != userId) {
            return Result.failure(IllegalArgumentException("Acknowledgement belongs to a different shop account."))
        }
        val cleanDesc = description.trim()
        if (cleanDesc.length < 3) {
            return Result.failure(IllegalArgumentException("Enter a brief description of the discrepancy (min 3 characters)."))
        }
        val safeCategory = if (category in UdhaarDisputeCategory.ALL) category else UdhaarDisputeCategory.OTHER_CLARIFICATION
        return Result.success(
            UdhaarDisputeEntity(
                disputeId = disputeId,
                userId = userId,
                ackId = record.ackId,
                billId = record.billId,
                billNumber = record.billNumber,
                billVersion = record.billVersion,
                customerId = record.customerId,
                customerName = record.customerName,
                category = safeCategory,
                status = UdhaarDisputeStatus.OPEN,
                description = cleanDesc.take(400),
                resolutionNotes = "",
                openedAtMillis = nowMillis,
                updatedAtMillis = nowMillis,
                resolvedAtMillis = 0L,
                syncStatus = SyncStatus.LOCAL_QUEUED,
                idempotencyKey = IdempotencyKeys.sha256Hex("udhaar_disp|${record.ackId}|$disputeId")
            )
        )
    }

    fun updateDisputeStatus(
        dispute: UdhaarDisputeEntity,
        nextStatus: String,
        resolutionNotes: String,
        nowMillis: Long = System.currentTimeMillis()
    ): UdhaarDisputeEntity {
        val safeStatus = if (nextStatus in UdhaarDisputeStatus.ALL) nextStatus else dispute.status
        val isTerminal = safeStatus == UdhaarDisputeStatus.RESOLVED || safeStatus == UdhaarDisputeStatus.CLOSED
        return dispute.copy(
            status = safeStatus,
            resolutionNotes = resolutionNotes.trim().ifBlank { dispute.resolutionNotes }.take(400),
            updatedAtMillis = nowMillis,
            resolvedAtMillis = if (isTerminal) nowMillis else 0L,
            syncStatus = SyncStatus.LOCAL_QUEUED
        )
    }
}
