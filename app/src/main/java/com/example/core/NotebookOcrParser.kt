package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.LedgerEntry
import com.example.data.NotebookAiPageDraft
import com.example.data.NotebookImportEntryEntity
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Pure, testable parser & duplicate/reconciliation engine for Module 3 (Physical Khata Notebook Scanner).
 *
 * Guarantees:
 * - Never fabricates missing dates, amounts, quantities, or customer names.
 * - Flags uncertain fields clearly for manual review before import.
 * - Distinguishes OPENING_BALANCE from TRANSACTION entries.
 * - Historical CASH / UPI paid entries contribute 0.0 to customer outstanding credit debt.
 * - Detects duplicates against both previously imported notebook fingerprints and existing Khata ledger/bills.
 */
object NotebookOcrParser {
    private val DEVANAGARI_DIGITS = mapOf(
        '०' to '0', '१' to '1', '२' to '2', '३' to '3', '४' to '4',
        '५' to '5', '६' to '6', '७' to '7', '८' to '8', '९' to '9'
    )

    private val DATE_REGEX = Regex("""\b(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{2,4})\b""")
    private val QTY_REGEX = Regex(
        """(\d+(?:\.\d+)?)\s*(kg|kgs|kilo|g|gm|l|ltr|ml|pkt|pkts|pcs|pc|box|btl|bag|किलो|ग्राम|लीटर|पैकेट|पीस)\b""",
        RegexOption.IGNORE_CASE
    )
    private val AMOUNT_REGEX = Regex("""(?:rs\.?|₹|inr)?\s*(\d{1,6}(?:\.\d{1,2})?)\b""", RegexOption.IGNORE_CASE)

    private val OPENING_KEYWORDS = listOf(
        "opening", "pichla", "purana", "purani", "brought forward", "b/f", "bf",
        "पिछला", "पुरानी", "ओपनिंग", "पूर्व बाकी", "पिछली बाकी"
    )
    private val PAID_KEYWORDS = listOf(
        "paid", "cash", "nakad", "jama", "mila", "received", "recvd", "settled",
        "जमा", "नकद", "मिला", "मिले", "प्राप्त", "चुक्ता"
    )
    private val UPI_KEYWORDS = listOf("upi", "gpay", "phonepe", "paytm", "online", "यूपीआई", "ऑनलाइन")
    private val CREDIT_KEYWORDS = listOf("udhaar", "udhar", "credit", "due", "baki", "baaki", "उधार", "बाकी")

    fun parseOcrLines(
        batchId: String,
        pageId: String,
        lines: List<String>,
        existingCustomers: List<Customer>,
        existingLedger: List<LedgerEntry>,
        existingBills: List<Bill>,
        existingImportedFingerprints: Set<String>
    ): List<NotebookImportEntryEntity> {
        var headerCustomerName = ""
        var headerCustomerId = ""
        val entries = mutableListOf<NotebookImportEntryEntity>()

        for (rawLine in lines) {
            val line = normalizeDigits(rawLine).trim()
            if (line.length < 3) continue
            val lower = line.lowercase()

            // Try to detect customer header line (e.g., "Raju Sharma", "Name: Mohan", "खाता - रमेश")
            val hasDigits = line.any { it.isDigit() }
            if (!hasDigits && line.length in 3..42 && !lower.containsAny(OPENING_KEYWORDS) && !lower.containsAny(PAID_KEYWORDS)) {
                val matched = matchCustomer(line, existingCustomers)
                if (matched != null) {
                    headerCustomerName = matched.name
                    headerCustomerId = matched.id
                    continue
                } else if (lower.startsWith("name") || lower.startsWith("khata") || lower.startsWith("खाता")) {
                    val extracted = line.substringAfter(":").substringAfter("-").trim()
                    if (extracted.isNotBlank()) {
                        val m2 = matchCustomer(extracted, existingCustomers)
                        headerCustomerName = m2?.name ?: extracted
                        headerCustomerId = m2?.id.orEmpty()
                        continue
                    }
                }
            }

            // Extract structured fields strictly without guessing missing values
            val dateIso = extractDateIso(line)
            val isOpening = lower.containsAny(OPENING_KEYWORDS)
            val isUpi = lower.containsAny(UPI_KEYWORDS)
            val isPaid = lower.containsAny(PAID_KEYWORDS)
            val isCredit = lower.containsAny(CREDIT_KEYWORDS)

            val (qty, unit) = extractQtyUnit(line)
            val strippedForAmount = DATE_REGEX.replace(line, " ").let { QTY_REGEX.replace(it, " ") }
            val numbers = AMOUNT_REGEX.findAll(strippedForAmount)
                .mapNotNull { it.groupValues[1].toDoubleOrNull() }
                .filter { it > 0.0 && it < 500_000.0 }
                .toList()

            val amount = numbers.lastOrNull() ?: 0.0
            if (amount <= 0.0 && dateIso.isEmpty() && !isOpening && qty <= 0.0) {
                continue // skip pure noise/borders
            }

            val inlineCustomer = matchCustomer(line, existingCustomers)
            val resolvedCustId = inlineCustomer?.id ?: headerCustomerId
            val resolvedCustName = inlineCustomer?.name ?: headerCustomerName

            val entryKind = if (isOpening) "OPENING_BALANCE" else "TRANSACTION"
            val paymentMode = when {
                isOpening -> "CREDIT"
                isUpi -> "UPI"
                isPaid && isCredit -> "PARTIAL"
                isPaid -> "CASH"
                else -> "CREDIT"
            }
            val paidAmount = when (paymentMode) {
                "CASH", "UPI" -> amount
                "PARTIAL" -> if (numbers.size >= 2) numbers.first().coerceAtMost(amount) else 0.0
                else -> 0.0
            }

            val cleanedDesc = cleanDescription(line, dateIso, resolvedCustName)
            val flags = buildUncertaintyFlags(
                entryKind = entryKind,
                customerName = resolvedCustName,
                dateIso = dateIso,
                productName = cleanedDesc,
                qty = qty,
                totalAmount = amount
            )

            val confidence = when {
                flags.isEmpty() -> "HIGH"
                flags.size == 1 && "QTY" in flags -> "HIGH"
                "AMOUNT" in flags || "CUSTOMER" in flags -> "LOW"
                else -> "MEDIUM"
            }

            val draft = NotebookImportEntryEntity(
                entryId = "nbe_${UUID.randomUUID().toString().take(12)}",
                batchId = batchId,
                pageId = pageId,
                entryKind = entryKind,
                customerId = resolvedCustId,
                customerNameRaw = resolvedCustName,
                dateIso = dateIso,
                productNameRaw = cleanedDesc,
                qty = qty,
                unit = unit,
                totalAmount = roundTwo(amount),
                paidAmount = roundTwo(paidAmount),
                paymentMode = paymentMode,
                confidence = confidence,
                uncertaintyFlags = flags.joinToString(","),
                status = "REVIEW",
                notes = rawLine.trim().take(160)
            )
            entries.add(
                flagDuplicates(
                    entry = draft,
                    existingLedger = existingLedger,
                    existingBills = existingBills,
                    existingImportedFingerprints = existingImportedFingerprints
                )
            )
        }
        return entries
    }

    fun fromAiDraft(
        batchId: String,
        pageId: String,
        draft: NotebookAiPageDraft,
        existingCustomers: List<Customer>,
        existingLedger: List<LedgerEntry>,
        existingBills: List<Bill>,
        existingImportedFingerprints: Set<String>
    ): List<NotebookImportEntryEntity> {
        return draft.rows.map { row ->
            val matched = matchCustomer(row.customerName, existingCustomers)
            val flags = buildUncertaintyFlags(
                entryKind = row.entryKind,
                customerName = matched?.name ?: row.customerName,
                dateIso = row.dateIso,
                productName = row.productName,
                qty = row.qty,
                totalAmount = row.totalAmount
            ).toMutableSet()
            if (row.uncertaintyNote.isNotBlank() && row.confidence == "LOW") {
                flags.add("REVIEW")
            }
            val entity = NotebookImportEntryEntity(
                entryId = "nbe_${UUID.randomUUID().toString().take(12)}",
                batchId = batchId,
                pageId = pageId,
                entryKind = if (row.entryKind == "OPENING_BALANCE") "OPENING_BALANCE" else "TRANSACTION",
                customerId = matched?.id.orEmpty(),
                customerNameRaw = matched?.name ?: row.customerName,
                dateIso = row.dateIso,
                productNameRaw = row.productName,
                qty = roundTwo(row.qty),
                unit = row.unit,
                totalAmount = roundTwo(row.totalAmount),
                paidAmount = roundTwo(row.paidAmount),
                paymentMode = row.paymentMode,
                balanceHint = roundTwo(row.balanceHint),
                confidence = row.confidence,
                uncertaintyFlags = flags.joinToString(","),
                status = "REVIEW",
                notes = row.uncertaintyNote.take(160)
            )
            flagDuplicates(entity, existingLedger, existingBills, existingImportedFingerprints)
        }
    }

    fun buildFingerprint(entry: NotebookImportEntryEntity): String {
        val custKey = entry.customerId.ifBlank { entry.customerNameRaw.lowercase().trim() }
        val descKey = entry.productNameRaw.lowercase().replace(Regex("\\s+"), " ").trim().take(40)
        val raw = "${entry.entryKind}|$custKey|${entry.dateIso}|${roundTwo(entry.totalAmount)}|${entry.paymentMode}|$descKey"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun flagDuplicates(
        entry: NotebookImportEntryEntity,
        existingLedger: List<LedgerEntry>,
        existingBills: List<Bill>,
        existingImportedFingerprints: Set<String>
    ): NotebookImportEntryEntity {
        val fp = buildFingerprint(entry)
        if (fp in existingImportedFingerprints) {
            return entry.copy(
                duplicateFingerprint = fp,
                isDuplicateFlagged = true,
                duplicateReason = "Already imported from an earlier notebook scan"
            )
        }
        // Check existing Khata ledger entries for same customer + exact amount (+ same date if present)
        val ledgerMatch = existingLedger.firstOrNull { le ->
            val sameCust = (entry.customerId.isNotBlank() && le.customerId == entry.customerId) ||
                (entry.customerNameRaw.isNotBlank() && le.customerName.equals(entry.customerNameRaw, ignoreCase = true))
            val sameAmount = entry.totalAmount > 0.0 && kotlin.math.abs(le.amount - entry.totalAmount) < 0.01
            val dateMatches = if (entry.dateIso.isNotBlank() && le.createdAt != null) {
                formatIso(le.createdAt.toDate()) == entry.dateIso
            } else true
            sameCust && sameAmount && dateMatches
        }
        if (ledgerMatch != null) {
            return entry.copy(
                duplicateFingerprint = fp,
                isDuplicateFlagged = true,
                duplicateReason = "Possible match with existing Khata entry (${ledgerMatch.entryType} ₹${roundTwo(ledgerMatch.amount)})"
            )
        }
        val billMatch = existingBills.firstOrNull { bill ->
            val sameCust = (entry.customerId.isNotBlank() && bill.customerId == entry.customerId) ||
                (entry.customerNameRaw.isNotBlank() && bill.customerName.equals(entry.customerNameRaw, ignoreCase = true))
            val sameAmount = entry.totalAmount > 0.0 && kotlin.math.abs(bill.totalAmount - entry.totalAmount) < 0.01
            val dateMatches = if (entry.dateIso.isNotBlank() && bill.createdAt != null) {
                formatIso(bill.createdAt.toDate()) == entry.dateIso
            } else true
            sameCust && sameAmount && dateMatches
        }
        if (billMatch != null) {
            return entry.copy(
                duplicateFingerprint = fp,
                isDuplicateFlagged = true,
                duplicateReason = "Possible match with bill ${billMatch.billNumber} (₹${roundTwo(billMatch.totalAmount)})"
            )
        }
        return entry.copy(
            duplicateFingerprint = fp,
            isDuplicateFlagged = false,
            duplicateReason = ""
        )
    }

    /**
     * Exact Khata debt delta contributed by one notebook import entry.
     * CRITICAL RULE:
     * - Historical CASH / UPI paid purchases MUST return 0.0 (never increase outstanding debt!).
     * - OPENING_BALANCE returns the full positive balance amount.
     * - CREDIT returns totalAmount.
     * - PARTIAL returns (totalAmount - paidAmount).coerceAtLeast(0.0).
     */
    fun computeNetDebtDelta(entry: NotebookImportEntryEntity): Double {
        if (entry.totalAmount <= 0.0) return 0.0
        return when {
            entry.entryKind == "OPENING_BALANCE" -> roundTwo(entry.totalAmount)
            entry.paymentMode == "CASH" || entry.paymentMode == "UPI" -> 0.0
            entry.paymentMode == "PARTIAL" -> roundTwo((entry.totalAmount - entry.paidAmount).coerceAtLeast(0.0))
            else -> roundTwo(entry.totalAmount)
        }
    }

    /**
     * Maps a confirmed notebook import entry to the existing Dukan LedgerEntry type.
     */
    fun toLedgerEntryType(entry: NotebookImportEntryEntity): String = when {
        entry.entryKind == "OPENING_BALANCE" -> "UDHAAR"
        entry.paymentMode == "CASH" || entry.paymentMode == "UPI" -> "HISTORICAL_PAID"
        else -> "UDHAAR"
    }

    fun matchCustomer(rawName: String, customers: List<Customer>): Customer? {
        val norm = rawName.lowercase().replace(Regex("\\s+"), " ").trim()
        if (norm.length < 2) return null
        // 1. Exact full-name match
        customers.firstOrNull { it.name.lowercase().replace(Regex("\\s+"), " ").trim() == norm }?.let { return it }
        // 2. Whole-token match (prevents "Ram" matching "Ramesh")
        val inputTokens = norm.split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length >= 2 }.toSet()
        return customers
            .filter { c ->
                val cNorm = c.name.lowercase().replace(Regex("\\s+"), " ").trim()
                if (cNorm.length < 2) return@filter false
                val cTokens = cNorm.split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length >= 2 }.toSet()
                cTokens.isNotEmpty() && (cTokens.all { it in inputTokens } || (inputTokens.size >= 2 && inputTokens.all { it in cTokens }))
            }
            .maxByOrNull { it.name.length }
    }

    private fun extractDateIso(line: String): String {
        val match = DATE_REGEX.find(line) ?: return ""
        val d = match.groupValues[1].toIntOrNull() ?: return ""
        val m = match.groupValues[2].toIntOrNull() ?: return ""
        var y = match.groupValues[3].toIntOrNull() ?: return ""
        if (y < 100) y += 2000
        if (d !in 1..31 || m !in 1..12 || y !in 2015..2035) return ""
        return "%04d-%02d-%02d".format(y, m, d)
    }

    private fun extractQtyUnit(line: String): Pair<Double, String> {
        val match = QTY_REGEX.find(line) ?: return 0.0 to ""
        val num = match.groupValues[1].toDoubleOrNull() ?: return 0.0 to ""
        val rawUnit = match.groupValues[2].lowercase()
        val unit = when (rawUnit) {
            "kg", "kgs", "kilo", "किलो" -> "kg"
            "g", "gm", "ग्राम" -> "g"
            "l", "ltr", "लीटर" -> "L"
            "ml" -> "ml"
            "pkt", "pkts", "पैकेट" -> "pkt"
            "pc", "pcs", "पीस" -> "pcs"
            "btl" -> "btl"
            "box" -> "box"
            "bag" -> "bag"
            else -> rawUnit
        }
        return roundTwo(num) to unit
    }

    private fun buildUncertaintyFlags(
        entryKind: String,
        customerName: String,
        dateIso: String,
        productName: String,
        qty: Double,
        totalAmount: Double
    ): List<String> = buildList {
        if (customerName.isBlank()) add("CUSTOMER")
        if (totalAmount <= 0.0) add("AMOUNT")
        if (dateIso.isBlank() && entryKind != "OPENING_BALANCE") add("DATE")
        if (productName.isBlank() && entryKind != "OPENING_BALANCE") add("NAME")
        if (qty <= 0.0 && entryKind != "OPENING_BALANCE") add("QTY")
    }

    private fun cleanDescription(line: String, dateIso: String, customerName: String): String {
        var s = DATE_REGEX.replace(line, " ")
        s = QTY_REGEX.replace(s, " ")
        if (customerName.isNotBlank()) s = s.replace(customerName, " ", ignoreCase = true)
        s = s.replace(Regex("(?:rs\\.?|₹|inr)\\s*\\d+(?:\\.\\d+)?", RegexOption.IGNORE_CASE), " ")
        s = s.replace(Regex("\\b\\d+(?:\\.\\d+)?\\b"), " ")
        s = s.replace(Regex("[\\-:]+"), " ").replace(Regex("\\s+"), " ").trim()
        return s.take(60)
    }

    private fun normalizeDigits(raw: String): String =
        buildString(raw.length) {
            for (ch in raw) append(DEVANAGARI_DIGITS[ch] ?: ch)
        }

    private fun formatIso(date: Date): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)

    private fun String.containsAny(keywords: List<String>): Boolean =
        keywords.any { this.contains(it, ignoreCase = true) }
}
