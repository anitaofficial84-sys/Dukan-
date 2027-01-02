package com.example.core

import com.example.data.Bill
import com.example.data.BillLineParsed
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.LedgerEntry
import com.example.data.RefundRecord
import com.example.data.ShopSettings
import com.example.data.SplitPaymentRecord
import com.example.data.decodeBillLine
import kotlin.math.abs

const val CUSTOMER_LEDGER_MIGRATION_VERSION = 1

enum class CustomerTxFilter(val label: String) {
    ALL("All"),
    PURCHASES("Purchases"),
    CASH("Cash"),
    UPI("UPI"),
    CREDIT("Credit"),
    SPLIT("Split"),
    PAYMENTS("Payments"),
    REFUNDS("Refunds")
}

enum class CustomerDateRangeFilter(val label: String) {
    ALL("All Time"),
    TODAY("Today"),
    LAST_7_DAYS("7 Days"),
    LAST_30_DAYS("30 Days"),
    CUSTOM("Custom")
}

data class CustomerTimelineEntry(
    val record: CustomerTransactionRecord,
    val decodedItems: List<BillLineParsed>,
    val runningOutstandingAfter: Double,
    val linkedBill: Bill? = null
)

data class CustomerProfileSummary(
    val totalPurchases: Double = 0.0,
    val totalCashPaid: Double = 0.0,
    val totalUpiPaid: Double = 0.0,
    val totalCreditPurchases: Double = 0.0,
    val totalPaymentsReceived: Double = 0.0,
    val totalRefunds: Double = 0.0,
    val totalAdjustmentsNet: Double = 0.0,
    val openingBalance: Double = 0.0,
    val outstandingBalance: Double = 0.0,
    val transactionCount: Int = 0,
    val purchaseCount: Int = 0,
    val lastPurchaseMillis: Long? = null,
    val lastPurchaseBillNumber: String = ""
)

object CustomerKhataEngine {

    fun resolvePaymentMethodLabel(
        cashAmount: Double,
        upiAmount: Double,
        creditAmount: Double,
        fallbackMode: String = "CASH"
    ): String {
        val hasCash = cashAmount > 0.009
        val hasUpi = upiAmount > 0.009
        val hasCredit = creditAmount > 0.009
        return when {
            hasCash && hasUpi && hasCredit -> "SPLIT_CASH_UPI_CREDIT"
            hasCash && hasUpi -> "SPLIT_CASH_UPI"
            hasCash && hasCredit -> "SPLIT_CASH_CREDIT"
            hasUpi && hasCredit -> "SPLIT_UPI_CREDIT"
            hasCash -> "CASH"
            hasUpi -> "UPI"
            hasCredit -> "CREDIT"
            else -> when (fallbackMode.uppercase()) {
                "UPI" -> "UPI"
                "CREDIT" -> "CREDIT"
                else -> "CASH"
            }
        }
    }

    fun formatPaymentMethodDisplay(method: String): String = when (method.uppercase()) {
        "CASH" -> "Cash"
        "UPI" -> "UPI"
        "CREDIT", "UDHAAR" -> "Credit / Udhaar"
        "SPLIT_CASH_UPI" -> "Split (Cash + UPI)"
        "SPLIT_CASH_CREDIT" -> "Split (Cash + Credit)"
        "SPLIT_UPI_CREDIT" -> "Split (UPI + Credit)"
        "SPLIT_CASH_UPI_CREDIT" -> "Split (Cash + UPI + Credit)"
        "PARTIAL" -> "Partial Paid"
        else -> method
    }

    fun isSplitPaymentMethod(method: String): Boolean =
        method.uppercase().startsWith("SPLIT") || method.equals("PARTIAL", ignoreCase = true)

    fun extractBillRefFromLedgerNote(note: String): String? {
        val clean = note.trim()
        return when {
            clean.startsWith("Credit from ") -> clean.removePrefix("Credit from ").trim().takeIf { it.isNotBlank() }
            clean.startsWith("Reversal for RETURN ") -> clean.removePrefix("Reversal for RETURN ").trim().takeIf { it.isNotBlank() }
            clean.startsWith("Reversal for EXCHANGED ") -> clean.removePrefix("Reversal for EXCHANGED ").trim().takeIf { it.isNotBlank() }
            clean.startsWith("Reversal for ") -> {
                val rest = clean.removePrefix("Reversal for ").trim()
                rest.substringAfter(' ', rest).trim().takeIf { it.isNotBlank() }
            }
            else -> null
        }
    }

    /**
     * Converts a POS Bill + optional SplitPaymentRecord into an immutable universal CustomerTransactionRecord.
     */
    fun recordFromBill(
        bill: Bill,
        split: SplitPaymentRecord? = null,
        paymentReference: String = "",
        dueDays: Int = 7
    ): CustomerTransactionRecord {
        val rawMode = bill.paymentMode.uppercase()
        val cashAmt: Double
        val upiAmt: Double
        val creditAmt: Double
        if (split != null && (split.cashAmount > 0.0 || split.upiAmount > 0.0 || split.creditAmount > 0.0)) {
            cashAmt = roundTwo(split.cashAmount.coerceAtLeast(0.0))
            upiAmt = roundTwo(split.upiAmount.coerceAtLeast(0.0))
            creditAmt = roundTwo(split.creditAmount.coerceAtLeast(0.0))
        } else {
            creditAmt = roundTwo(bill.dueAmount.coerceAtLeast(0.0))
            when (rawMode) {
                "UPI" -> {
                    upiAmt = roundTwo(bill.paidAmount.coerceAtLeast(0.0))
                    cashAmt = 0.0
                }
                "CREDIT" -> {
                    cashAmt = 0.0
                    upiAmt = 0.0
                }
                else -> {
                    cashAmt = roundTwo(bill.paidAmount.coerceAtLeast(0.0))
                    upiAmt = 0.0
                }
            }
        }
        val method = resolvePaymentMethodLabel(cashAmt, upiAmt, creditAmt, rawMode)
        val paidAmt = roundTwo((cashAmt + upiAmt).coerceAtLeast(0.0))
        val payStatus = when {
            creditAmt <= 0.01 && paidAmt >= bill.totalAmount - 0.01 -> "PAID"
            paidAmt <= 0.01 && creditAmt > 0.01 -> "UNPAID"
            creditAmt > 0.01 -> "PARTIAL"
            else -> "PAID"
        }
        val ts = bill.createdAt?.toDate()?.time
            ?: split?.timestampMillis?.takeIf { it > 0L }
            ?: System.currentTimeMillis()
        val sourceId = bill.id.ifBlank { bill.billNumber }
        val resolvedRef = paymentReference.ifBlank { split?.paymentReference.orEmpty() }.trim()
        return CustomerTransactionRecord(
            id = "tx_bill_$sourceId",
            sourceKey = "bill:$sourceId",
            customerId = bill.customerId,
            customerName = bill.customerName,
            billId = bill.id,
            billNumber = bill.billNumber,
            txType = "PURCHASE",
            timestampMillis = ts,
            itemsSummary = bill.itemsSummary,
            subtotal = roundTwo(bill.subtotal),
            discount = roundTwo(bill.discount),
            taxAmount = roundTwo(bill.taxAmount),
            totalAmount = roundTwo(bill.totalAmount),
            paymentMethod = method,
            cashAmount = cashAmt,
            upiAmount = upiAmt,
            creditAmount = creditAmt,
            paidAmount = paidAmt,
            paymentStatus = payStatus,
            paymentReference = resolvedRef,
            note = bill.notes,
            dueDays = if (creditAmt > 0.01) dueDays else 0
        )
    }

    /**
     * Non-destructive, idempotent migration of pre-existing customers, bills, split payments,
     * legacy ledger entries, and refunds into CustomerTransactionRecord entries.
     * Never deletes existing data and never duplicates bills or linked credit entries.
     */
    fun migrateLegacyCustomerTransactions(
        existing: List<CustomerTransactionRecord>,
        customers: List<Customer>,
        bills: List<Bill>,
        ledger: List<LedgerEntry>,
        splitPayments: List<SplitPaymentRecord>,
        refunds: List<RefundRecord>
    ): List<CustomerTransactionRecord> {
        val result = existing.toMutableList()
        val seenSourceKeys = result.mapNotNull { it.sourceKey.takeIf(String::isNotBlank) }.toMutableSet()
        val seenBillKeys = result.mapNotNull { it.billId.takeIf(String::isNotBlank) }.toMutableSet()
        val seenBillNumbers = result.filter { it.txType == "PURCHASE" && it.billNumber.isNotBlank() }
            .map { "${it.customerId}|${it.billNumber.trim().uppercase()}" }
            .toMutableSet()

        val splitByBillId = splitPayments.filter { it.billId.isNotBlank() }.associateBy { it.billId }
        val splitByBillNum = splitPayments.filter { it.billNumber.isNotBlank() }.associateBy { it.billNumber.uppercase() }

        // 1. Migrate all customer-linked Bills (Cash, UPI, Split, Partial, Credit)
        bills.filter { it.customerId.isNotBlank() }.forEach { b ->
            val billNumKey = b.billNumber.trim().uppercase()
            val srcKey = "bill:${b.id.ifBlank { b.billNumber }}"
            val custBillKey = "${b.customerId}|$billNumKey"
            val alreadyPresent = srcKey in seenSourceKeys ||
                (b.id.isNotBlank() && b.id in seenBillKeys) ||
                (billNumKey.isNotEmpty() && custBillKey in seenBillNumbers)

            if (!alreadyPresent) {
                val split = splitByBillId[b.id] ?: splitByBillNum[billNumKey]
                val rec = recordFromBill(b, split = split)
                result.add(rec)
                seenSourceKeys.add(srcKey)
                if (b.id.isNotBlank()) seenBillKeys.add(b.id)
                if (billNumKey.isNotEmpty()) seenBillNumbers.add(custBillKey)
            }
        }

        // 2. Migrate Refunds linked to customers
        val refundedBillsByCustomer = mutableMapOf<String, MutableSet<String>>()
        refunds.filter { it.customerId.isNotBlank() }.forEach { r ->
            val bn = r.billNumber.trim().uppercase()
            if (bn.isNotEmpty()) {
                refundedBillsByCustomer.getOrPut(r.customerId) { mutableSetOf() }.add(bn)
            }
            val srcKey = "refund:${r.billId.ifBlank { r.id }}"
            if (srcKey !in seenSourceKeys) {
                result.add(
                    CustomerTransactionRecord(
                        id = "tx_refund_${r.id}",
                        sourceKey = srcKey,
                        customerId = r.customerId,
                        customerName = r.customerName,
                        billId = r.billId,
                        billNumber = r.billNumber,
                        txType = "REFUND",
                        timestampMillis = r.timestampMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        totalAmount = roundTwo(r.refundAmount + r.udhaarReduced),
                        paymentMethod = r.paymentMode.ifBlank { "CASH" },
                        cashAmount = if (!r.paymentMode.equals("UPI", true)) roundTwo(r.refundAmount) else 0.0,
                        upiAmount = if (r.paymentMode.equals("UPI", true)) roundTwo(r.refundAmount) else 0.0,
                        refundAmount = roundTwo(r.refundAmount),
                        creditReversedAmount = roundTwo(r.udhaarReduced),
                        paymentStatus = "REFUNDED",
                        note = r.note.ifBlank { "${r.type} ${r.billNumber}" }
                    )
                )
                seenSourceKeys.add(srcKey)
            }
        }

        // 3. Migrate standalone Legacy Ledger entries (manual Udhaar, Got Paid, opening, adjustments)
        // Skip mirrored bill UDHAAR or bill return PAYMENT entries that already have Bill / Refund records!
        ledger.filter { it.customerId.isNotBlank() }.forEach { entry ->
            val entryKey = if (entry.id.isNotBlank()) "ledger:${entry.id}" else {
                val ts = entry.createdAt?.toDate()?.time ?: 0L
                "ledger_anon:${entry.customerId}:${entry.entryType}:${roundTwo(entry.amount)}:$ts:${entry.note.hashCode()}"
            }
            if (entryKey in seenSourceKeys) return@forEach

            val referencedBillNum = extractBillRefFromLedgerNote(entry.note)?.uppercase()
            val billAlreadyCarriesCredit = referencedBillNum != null && result.any {
                it.txType == "PURCHASE" &&
                    it.customerId == entry.customerId &&
                    it.billNumber.trim().equals(referencedBillNum, ignoreCase = true) &&
                    it.creditAmount > 0.01
            }
            val hasLinkedRefund = referencedBillNum != null &&
                referencedBillNum in refundedBillsByCustomer[entry.customerId].orEmpty()

            if (entry.entryType == "UDHAAR" && entry.note.startsWith("Credit from ") && billAlreadyCarriesCredit) {
                return@forEach // Already captured cleanly via Bill's creditAmount
            }
            if (entry.entryType == "PAYMENT" && entry.note.startsWith("Reversal for ") && hasLinkedRefund) {
                return@forEach // Already captured cleanly via RefundRecord's creditReversedAmount
            }
            // Check if a matching adjustment/payment tx was already recorded directly in local ops before Firestore ID returned
            val entryTs = entry.createdAt?.toDate()?.time ?: System.currentTimeMillis()
            val nearDuplicateLocal = result.any { tx ->
                tx.customerId == entry.customerId &&
                    (tx.sourceKey.startsWith("local_ledger:") || tx.isAdjustment) &&
                    tx.note.trim() == entry.note.trim() &&
                    abs(tx.timestampMillis - entryTs) <= 120_000L &&
                    (abs(tx.creditAmount - entry.amount) < 0.01 || abs(tx.paidAmount - entry.amount) < 0.01)
            }
            if (nearDuplicateLocal) return@forEach

            val isCreditAdj = entry.note.startsWith("ADJ-REV ")
            val isDebitAdj = entry.note.startsWith("ADJ-DEB ")
            val isOpening = entry.note.contains("Opening", ignoreCase = true)

            val tx = when {
                isCreditAdj -> CustomerTransactionRecord(
                    id = "tx_led_${entry.id.ifBlank { entryKey.hashCode().toString() }}",
                    sourceKey = entryKey,
                    customerId = entry.customerId,
                    customerName = entry.customerName,
                    txType = "ADJUSTMENT_CREDIT",
                    timestampMillis = entryTs,
                    totalAmount = roundTwo(entry.amount),
                    paymentMethod = entry.paymentMode.ifBlank { "CASH" },
                    creditReversedAmount = roundTwo(entry.amount),
                    paymentStatus = "ADJUSTED",
                    note = entry.note,
                    isAdjustment = true
                )
                isDebitAdj -> CustomerTransactionRecord(
                    id = "tx_led_${entry.id.ifBlank { entryKey.hashCode().toString() }}",
                    sourceKey = entryKey,
                    customerId = entry.customerId,
                    customerName = entry.customerName,
                    txType = "ADJUSTMENT_DEBIT",
                    timestampMillis = entryTs,
                    totalAmount = roundTwo(entry.amount),
                    paymentMethod = "CREDIT",
                    creditAmount = roundTwo(entry.amount),
                    paymentStatus = "ADJUSTED",
                    note = entry.note,
                    isAdjustment = true
                )
                entry.entryType == "PAYMENT" -> {
                    val isUpi = entry.paymentMode.equals("UPI", ignoreCase = true)
                    CustomerTransactionRecord(
                        id = "tx_led_${entry.id.ifBlank { entryKey.hashCode().toString() }}",
                        sourceKey = entryKey,
                        customerId = entry.customerId,
                        customerName = entry.customerName,
                        txType = "PAYMENT",
                        timestampMillis = entryTs,
                        totalAmount = roundTwo(entry.amount),
                        paymentMethod = if (isUpi) "UPI" else "CASH",
                        cashAmount = if (!isUpi) roundTwo(entry.amount) else 0.0,
                        upiAmount = if (isUpi) roundTwo(entry.amount) else 0.0,
                        paidAmount = roundTwo(entry.amount),
                        paymentStatus = "PAID",
                        note = entry.note
                    )
                }
                else -> CustomerTransactionRecord(
                    id = "tx_led_${entry.id.ifBlank { entryKey.hashCode().toString() }}",
                    sourceKey = entryKey,
                    customerId = entry.customerId,
                    customerName = entry.customerName,
                    txType = if (isOpening) "OPENING" else "PURCHASE",
                    timestampMillis = entryTs,
                    totalAmount = roundTwo(entry.amount),
                    paymentMethod = "CREDIT",
                    creditAmount = roundTwo(entry.amount),
                    paymentStatus = "UNPAID",
                    note = entry.note.ifBlank { "Manual Khata entry" },
                    dueDays = entry.dueDays
                )
            }
            result.add(tx)
            seenSourceKeys.add(entryKey)
        }

        // 4. Preserve any pre-migration un-ledgered opening Udhaar gap once per customer
        customers.filter { it.id.isNotBlank() && it.udhaarBalance > 0.01 }.forEach { cust ->
            val openingKey = "opening:${cust.id}"
            if (openingKey in seenSourceKeys) return@forEach
            val custTxs = result.filter { it.customerId == cust.id }
            val currentLedgerDebt = computeRawOutstandingFromRecords(custTxs)
            val gap = roundTwo(cust.udhaarBalance - currentLedgerDebt)
            if (gap > 0.01) {
                val earliestTs = custTxs.minOfOrNull { it.timestampMillis }?.minus(1_000L)
                    ?: cust.createdAt?.toDate()?.time
                    ?: System.currentTimeMillis()
                result.add(
                    CustomerTransactionRecord(
                        id = "tx_opening_${cust.id}",
                        sourceKey = openingKey,
                        customerId = cust.id,
                        customerName = cust.name,
                        txType = "OPENING",
                        timestampMillis = earliestTs,
                        totalAmount = gap,
                        paymentMethod = "CREDIT",
                        creditAmount = gap,
                        paymentStatus = "UNPAID",
                        note = "Migrated opening Khata balance"
                    )
                )
                seenSourceKeys.add(openingKey)
            }
        }

        return result.sortedByDescending { it.timestampMillis }
    }

    /**
     * Builds the unified, deduplicated timeline for a single customer by combining persisted
     * transactions + any live in-flight Firestore bills/ledger/refunds not yet migrated,
     * and computes running outstanding debt after each chronological event.
     */
    fun buildCustomerTimeline(
        customer: Customer,
        persistedTransactions: List<CustomerTransactionRecord>,
        bills: List<Bill>,
        ledger: List<LedgerEntry>,
        splitPayments: List<SplitPaymentRecord>,
        refunds: List<RefundRecord>
    ): List<CustomerTimelineEntry> {
        val merged = migrateLegacyCustomerTransactions(
            existing = persistedTransactions.filter { it.customerId == customer.id },
            customers = listOf(customer),
            bills = bills.filter { it.customerId == customer.id },
            ledger = ledger.filter { it.customerId == customer.id },
            splitPayments = splitPayments,
            refunds = refunds.filter { it.customerId == customer.id }
        )
        val billById = bills.filter { it.id.isNotBlank() }.associateBy { it.id }
        val billByNumber = bills.filter { it.billNumber.isNotBlank() }.associateBy { it.billNumber.uppercase() }

        val ascending = merged.sortedWith(
            compareBy<CustomerTransactionRecord>(
                { it.timestampMillis },
                { if (it.txType == "OPENING") 0 else 1 },
                { it.id }
            )
        )

        var runningDebt = 0.0
        return ascending.map { tx ->
            runningDebt = applyTransactionToDebt(runningDebt, tx)
            val linked = billById[tx.billId] ?: billByNumber[tx.billNumber.uppercase()]
            CustomerTimelineEntry(
                record = tx,
                decodedItems = tx.itemsSummary.mapNotNull(::decodeBillLine),
                runningOutstandingAfter = runningDebt,
                linkedBill = linked
            )
        }
    }

    fun applyTransactionToDebt(currentDebt: Double, tx: CustomerTransactionRecord): Double {
        val delta = when (tx.txType) {
            "OPENING", "PURCHASE" -> tx.creditAmount
            "PAYMENT" -> -tx.paidAmount
            "REFUND" -> -tx.creditReversedAmount
            "ADJUSTMENT_CREDIT" -> -tx.creditReversedAmount
            "ADJUSTMENT_DEBIT" -> tx.creditAmount
            else -> 0.0
        }
        return roundTwo((currentDebt + delta).coerceAtLeast(0.0))
    }

    fun computeRawOutstandingFromRecords(records: List<CustomerTransactionRecord>): Double {
        val sorted = records.sortedWith(
            compareBy<CustomerTransactionRecord>(
                { it.timestampMillis },
                { if (it.txType == "OPENING") 0 else 1 },
                { it.id }
            )
        )
        var debt = 0.0
        sorted.forEach { debt = applyTransactionToDebt(debt, it) }
        return roundTwo(debt)
    }

    fun computeCustomerProfileSummary(
        customer: Customer,
        timelineAsc: List<CustomerTimelineEntry>
    ): CustomerProfileSummary {
        var totalPurchases = 0.0
        var totalCashPaid = 0.0
        var totalUpiPaid = 0.0
        var totalCreditPurchases = 0.0
        var totalPaymentsReceived = 0.0
        var totalRefunds = 0.0
        var totalAdjustmentsNet = 0.0
        var openingBalance = 0.0
        var purchaseCount = 0
        var lastPurchaseMillis: Long? = null
        var lastPurchaseBillNumber = ""

        timelineAsc.forEach { item ->
            val tx = item.record
            when (tx.txType) {
                "OPENING" -> {
                    openingBalance = roundTwo(openingBalance + tx.creditAmount)
                }
                "PURCHASE" -> {
                    purchaseCount++
                    totalPurchases += tx.totalAmount
                    totalCashPaid += tx.cashAmount
                    totalUpiPaid += tx.upiAmount
                    totalCreditPurchases += tx.creditAmount
                    val prevLast = lastPurchaseMillis
                    if (prevLast == null || tx.timestampMillis >= prevLast) {
                        lastPurchaseMillis = tx.timestampMillis
                        lastPurchaseBillNumber = tx.billNumber
                    }
                }
                "PAYMENT" -> {
                    totalPaymentsReceived += tx.paidAmount
                    totalCashPaid += tx.cashAmount
                    totalUpiPaid += tx.upiAmount
                }
                "REFUND" -> {
                    totalRefunds += (tx.refundAmount + tx.creditReversedAmount)
                }
                "ADJUSTMENT_CREDIT" -> {
                    totalAdjustmentsNet -= tx.creditReversedAmount
                }
                "ADJUSTMENT_DEBIT" -> {
                    totalAdjustmentsNet += tx.creditAmount
                }
            }
        }

        val ledgerOutstanding = timelineAsc.lastOrNull()?.runningOutstandingAfter ?: roundTwo(customer.udhaarBalance)
        return CustomerProfileSummary(
            totalPurchases = roundTwo(totalPurchases),
            totalCashPaid = roundTwo(totalCashPaid),
            totalUpiPaid = roundTwo(totalUpiPaid),
            totalCreditPurchases = roundTwo(totalCreditPurchases),
            totalPaymentsReceived = roundTwo(totalPaymentsReceived),
            totalRefunds = roundTwo(totalRefunds),
            totalAdjustmentsNet = roundTwo(totalAdjustmentsNet),
            openingBalance = roundTwo(openingBalance),
            outstandingBalance = roundTwo(ledgerOutstanding),
            transactionCount = timelineAsc.size,
            purchaseCount = purchaseCount,
            lastPurchaseMillis = lastPurchaseMillis,
            lastPurchaseBillNumber = lastPurchaseBillNumber
        )
    }

    fun filterCustomerTimeline(
        timeline: List<CustomerTimelineEntry>,
        typeFilter: CustomerTxFilter,
        dateFilter: CustomerDateRangeFilter,
        customFromIso: String = "",
        customToIso: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): List<CustomerTimelineEntry> {
        val todayStart = istStartOfDayMillis(nowMillis)
        val todayEnd = istEndOfDayMillis(nowMillis)
        val startMs: Long?
        val endMs: Long?
        when (dateFilter) {
            CustomerDateRangeFilter.ALL -> {
                startMs = null; endMs = null
            }
            CustomerDateRangeFilter.TODAY -> {
                startMs = todayStart; endMs = todayEnd
            }
            CustomerDateRangeFilter.LAST_7_DAYS -> {
                startMs = todayStart - 6L * 86_400_000L; endMs = todayEnd
            }
            CustomerDateRangeFilter.LAST_30_DAYS -> {
                startMs = todayStart - 29L * 86_400_000L; endMs = todayEnd
            }
            CustomerDateRangeFilter.CUSTOM -> {
                startMs = parseIstIsoDateStartMillis(customFromIso)
                endMs = parseIstIsoDateEndMillis(customToIso)
            }
        }

        return timeline.filter { entry ->
            val tx = entry.record
            val dateOk = (startMs == null || tx.timestampMillis >= startMs) &&
                (endMs == null || tx.timestampMillis <= endMs)
            if (!dateOk) return@filter false

            when (typeFilter) {
                CustomerTxFilter.ALL -> true
                CustomerTxFilter.PURCHASES -> tx.txType == "PURCHASE"
                CustomerTxFilter.CASH -> tx.cashAmount > 0.009 || (tx.txType == "PURCHASE" && tx.paymentMethod == "CASH")
                CustomerTxFilter.UPI -> tx.upiAmount > 0.009 || tx.paymentMethod == "UPI"
                CustomerTxFilter.CREDIT -> tx.creditAmount > 0.009 || tx.paymentMethod == "CREDIT"
                CustomerTxFilter.SPLIT -> isSplitPaymentMethod(tx.paymentMethod)
                CustomerTxFilter.PAYMENTS -> tx.txType == "PAYMENT"
                CustomerTxFilter.REFUNDS -> tx.txType == "REFUND"
            }
        }
    }

    fun buildComprehensiveCustomerStatement(
        customer: Customer,
        shop: ShopSettings,
        allTimelineAsc: List<CustomerTimelineEntry>,
        filteredTimelineAsc: List<CustomerTimelineEntry>,
        periodLabel: String = "All Time"
    ): String {
        val summary = computeCustomerProfileSummary(customer, filteredTimelineAsc)
        val firstFiltered = filteredTimelineAsc.firstOrNull()
        val openingInPeriod = if (firstFiltered != null) {
            val idx = allTimelineAsc.indexOfFirst { it.record.id == firstFiltered.record.id }
            if (idx > 0) allTimelineAsc[idx - 1].runningOutstandingAfter else 0.0
        } else {
            allTimelineAsc.lastOrNull()?.runningOutstandingAfter ?: summary.outstandingBalance
        }
        val closingInPeriod = filteredTimelineAsc.lastOrNull()?.runningOutstandingAfter ?: openingInPeriod

        return buildString {
            appendLine("*Customer Account Statement — ${shop.shopName}*")
            appendLine("Customer: ${customer.name}${if (customer.phone.isNotBlank()) " (${customer.phone})" else ""}")
            appendLine("Period: $periodLabel (IST / Asia/Kolkata)")
            appendLine("Generated: ${formatDateTimeIst(System.currentTimeMillis())}")
            appendLine("--------------------------------")
            appendLine("Opening Outstanding Balance: ${formatInr(openingInPeriod, true)}")
            appendLine("Total Purchases (${summary.purchaseCount}): ${formatInr(summary.totalPurchases, true)}")
            appendLine("Total Cash Paid: ${formatInr(summary.totalCashPaid, true)}")
            appendLine("Total UPI Paid: ${formatInr(summary.totalUpiPaid, true)}")
            appendLine("Total Credit Billed: ${formatInr(summary.totalCreditPurchases, true)}")
            appendLine("Udhaar Payments Received: ${formatInr(summary.totalPaymentsReceived, true)}")
            if (summary.totalRefunds > 0.0) {
                appendLine("Total Refunds & Reversals: ${formatInr(summary.totalRefunds, true)}")
            }
            appendLine("*Closing Outstanding Balance: ${formatInr(closingInPeriod, true)}*")
            appendLine("--------------------------------")
            if (filteredTimelineAsc.isEmpty()) {
                appendLine("No transactions in this period.")
            } else {
                appendLine("*Transaction History (${filteredTimelineAsc.size}):*")
                filteredTimelineAsc.forEachIndexed { index, entry ->
                    val tx = entry.record
                    val dt = formatDateTimeIst(tx.timestampMillis)
                    val method = formatPaymentMethodDisplay(tx.paymentMethod)
                    val header = when (tx.txType) {
                        "PURCHASE" -> "${index + 1}. PURCHASE ${tx.billNumber.ifBlank { "" }} • $dt • $method • Total ${formatInr(tx.totalAmount, true)} (Paid ${formatInr(tx.paidAmount, true)}, Credit ${formatInr(tx.creditAmount, true)}) [${tx.paymentStatus}]"
                        "PAYMENT" -> "${index + 1}. PAYMENT RECEIVED • $dt • $method • ${formatInr(tx.paidAmount, true)}"
                        "REFUND" -> "${index + 1}. REFUND ${tx.billNumber} • $dt • Refund ${formatInr(tx.refundAmount, true)}, Credit Reversed ${formatInr(tx.creditReversedAmount, true)}"
                        "OPENING" -> "${index + 1}. OPENING BALANCE • $dt • ${formatInr(tx.creditAmount, true)}"
                        "ADJUSTMENT_CREDIT" -> "${index + 1}. CREDIT ADJUSTMENT • $dt • -${formatInr(tx.creditReversedAmount, true)}"
                        "ADJUSTMENT_DEBIT" -> "${index + 1}. DEBIT ADJUSTMENT • $dt • +${formatInr(tx.creditAmount, true)}"
                        else -> "${index + 1}. ${tx.txType} • $dt • ${formatInr(tx.totalAmount, true)}"
                    }
                    appendLine(header)
                    if (entry.decodedItems.isNotEmpty()) {
                        val itemLine = entry.decodedItems.joinToString(", ") {
                            "${it.name} x${formatQty(it.qty)} (${formatInr(it.qty * it.price, true)})"
                        }
                        appendLine("   Items: $itemLine")
                    }
                    if (tx.paymentReference.isNotBlank()) {
                        appendLine("   Ref: ${tx.paymentReference}")
                    }
                    if (tx.note.isNotBlank()) {
                        appendLine("   Note: ${tx.note}")
                    }
                    appendLine("   Balance After: ${formatInr(entry.runningOutstandingAfter, true)}")
                }
            }
            if (shop.upiId.isNotBlank() && closingInPeriod > 0.01) {
                appendLine("\nPay via UPI: ${shop.upiId}")
            }
        }
    }
}
