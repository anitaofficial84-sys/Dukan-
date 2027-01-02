package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.DetectedUpiPayment
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.OrderListSnapshot
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.RetailOpsSnapshot
import com.example.data.SmartLocalMetadataSnapshot
import com.example.data.StaffMember
import com.example.data.Supplier
import com.example.data.UpiPaymentAuditRecord
import com.example.data.UpiPaymentSnapshot
import com.example.data.decodeBillLine
import com.example.data.decodePoLine
import kotlin.math.abs

/**
 * Pure, deterministic planning and ID-remapping engine for backup & restore (Wave 2 / BLOCKER-4).
 *
 * Guarantees:
 * - Complete foreign-key remapping across products, suppliers, customers, bills, ledger entries,
 *   purchase orders, retail ops, order list, UPI audit logs, photos, and notebook entries.
 * - Non-lossy deduplication: legitimate repeated transactions are preserved; re-restoring the
 *   same backup is idempotent via deterministic Firestore document IDs.
 * - Historical timestamps are preserved cleanly within Firestore's `ts <= request.time` rule.
 * - Pending sync status is preserved safely on restored records without enqueuing stale mutations.
 * - Unrecoverable references are preserved and explicitly reported in warnings/lists.
 */
object BackupRestorePlanner {

    data class PlannedSupplier(val docId: String, val originalId: String, val supplier: Supplier)
    data class SupplierPlan(
        val toInsert: List<PlannedSupplier>,
        val supplierIdMap: Map<String, String>,
        val skippedDuplicateCount: Int
    )

    data class PlannedCustomer(val docId: String, val originalId: String, val customer: Customer)
    data class CustomerPlan(
        val toInsert: List<PlannedCustomer>,
        val customerIdMap: Map<String, String>,
        val skippedDuplicateCount: Int
    )

    data class PlannedProduct(val docId: String, val originalId: String, val product: Product)
    data class ProductPlan(
        val toInsert: List<PlannedProduct>,
        val productIdMap: Map<String, String>,
        val skippedDuplicateCount: Int,
        val unrecoverableReferences: List<String>
    )

    data class PlannedBill(
        val docId: String,
        val originalId: String,
        val bill: Bill,
        val wasCollisionRenamed: Boolean
    )
    data class BillPlan(
        val toInsert: List<PlannedBill>,
        val billIdMap: Map<String, String>,
        val skippedDuplicateCount: Int,
        val collisionCount: Int,
        val unrecoverableReferences: List<String>,
        val warnings: List<String>
    )

    data class PlannedLedger(val docId: String, val originalId: String, val entry: LedgerEntry)
    data class LedgerPlan(
        val toInsert: List<PlannedLedger>,
        val ledgerIdMap: Map<String, String>,
        val skippedDuplicateCount: Int,
        val unrecoverableReferences: List<String>
    )

    data class PlannedPo(
        val docId: String,
        val originalId: String,
        val po: PurchaseOrder,
        val wasCollisionRenamed: Boolean
    )
    data class PoPlan(
        val toInsert: List<PlannedPo>,
        val poIdMap: Map<String, String>,
        val skippedDuplicateCount: Int,
        val collisionCount: Int,
        val unrecoverableReferences: List<String>,
        val warnings: List<String>
    )

    data class PlannedExpense(val docId: String, val originalId: String, val expense: Expense)
    data class ExpensePlan(
        val toInsert: List<PlannedExpense>,
        val skippedDuplicateCount: Int
    )

    data class PlannedStaff(val docId: String, val originalId: String, val staff: StaffMember)
    data class StaffPlan(
        val toInsert: List<PlannedStaff>,
        val skippedDuplicateCount: Int,
        val staffIdMap: Map<String, String> = emptyMap()
    )

    data class LocalMergeOutcome<T>(
        val merged: T,
        val pendingSyncPreservedCount: Int,
        val unrecoverableReferences: List<String>,
        val warnings: List<String>
    )

    data class SmartMetadataRemapOutcome(
        val metadata: SmartLocalMetadataSnapshot,
        val unrecoverableReferences: List<String>,
        val warnings: List<String>
    )

    /**
     * Returns [rawMillis] if it is a valid historical timestamp strictly before `nowMillis - 1_000L`
     * (small clock-skew cushion for Firestore's `request.time` rule), else `null`.
     */
    fun safeHistoricalMillis(rawMillis: Long, nowMillis: Long = System.currentTimeMillis()): Long? {
        if (rawMillis <= 0L) return null
        val maxAllowed = nowMillis - 1_000L
        return if (rawMillis <= maxAllowed) rawMillis else null
    }

    fun customerMatchKey(c: Customer): String =
        "${c.name.trim().lowercase()}|${c.phone.filter(Char::isDigit)}"

    fun productNameVariantKey(p: Product): String =
        "${p.name.trim().lowercase()}|${p.variant.trim().lowercase()}"

    fun isSameFinancialBill(incoming: Bill, existing: Bill, mappedCustomerId: String): Boolean {
        if (incoming.id.isNotBlank() && existing.id.isNotBlank() && incoming.id == existing.id) return true
        if (!incoming.billNumber.trim().equals(existing.billNumber.trim(), ignoreCase = true)) return false
        val sameTotal = abs(roundTwo(incoming.totalAmount) - roundTwo(existing.totalAmount)) < 0.01
        val sameCustomer = existing.customerName.trim().equals(incoming.customerName.trim(), ignoreCase = true) ||
            (mappedCustomerId.isNotBlank() && existing.customerId == mappedCustomerId)
        val inMs = incoming.createdAt?.toDate()?.time ?: 0L
        val exMs = existing.createdAt?.toDate()?.time ?: 0L
        val sameTimestamp = (inMs == 0L || exMs == 0L) || abs(inMs - exMs) <= 60_000L
        return sameTotal && sameCustomer && sameTimestamp
    }

    fun isSamePurchaseOrder(incoming: PurchaseOrder, existing: PurchaseOrder, mappedSupplierId: String): Boolean {
        if (incoming.id.isNotBlank() && existing.id.isNotBlank() && incoming.id == existing.id) return true
        if (!incoming.poNumber.trim().equals(existing.poNumber.trim(), ignoreCase = true)) return false
        val sameTotal = abs(roundTwo(incoming.totalAmount) - roundTwo(existing.totalAmount)) < 0.01
        val sameSupplier = existing.supplierName.trim().equals(incoming.supplierName.trim(), ignoreCase = true) ||
            (mappedSupplierId.isNotBlank() && existing.supplierId == mappedSupplierId)
        val inMs = incoming.createdAt?.toDate()?.time ?: 0L
        val exMs = existing.createdAt?.toDate()?.time ?: 0L
        val sameTimestamp = (inMs == 0L || exMs == 0L) || abs(inMs - exMs) <= 60_000L
        return sameTotal && sameSupplier && sameTimestamp
    }

    fun remapBillLineProductId(rawLine: String, productIdMap: Map<String, String>): Pair<String, Boolean> {
        val parsed = decodeBillLine(rawLine) ?: return rawLine to true
        if (parsed.productId.isBlank()) return rawLine to true
        val mapped = productIdMap[parsed.productId]
        return if (mapped != null) {
            val parts = rawLine.split("|").toMutableList()
            parts[0] = mapped
            parts.joinToString("|") to true
        } else {
            rawLine to false
        }
    }

    fun remapPoLineProductId(rawLine: String, productIdMap: Map<String, String>): Pair<String, Boolean> {
        val parsed = decodePoLine(rawLine) ?: return rawLine to true
        if (parsed.productId.isBlank()) return rawLine to true
        val mapped = productIdMap[parsed.productId]
        return if (mapped != null) {
            val parts = rawLine.split("|").toMutableList()
            parts[0] = mapped
            parts.joinToString("|") to true
        } else {
            rawLine to false
        }
    }

    private fun collisionSafeCode(base: String, existingUpper: Set<String>, maxLen: Int = 40): String {
        val cleanBase = base.trim().ifBlank { "BAK" }
        var attempt = 1
        while (attempt <= 999) {
            val suffix = "-R$attempt"
            val candidate = "${cleanBase.take((maxLen - suffix.length).coerceAtLeast(1))}$suffix"
            if (candidate.uppercase() !in existingUpper) return candidate
            attempt++
        }
        val hashSuffix = "-${IdempotencyKeys.sha256Hex("$base|${System.nanoTime()}").take(6).uppercase()}"
        return "${cleanBase.take((maxLen - hashSuffix.length).coerceAtLeast(1))}$hashSuffix"
    }

    fun planSuppliersRestore(
        backupSuppliers: List<Supplier>,
        existingSuppliers: List<Supplier>
    ): SupplierPlan {
        val idMap = mutableMapOf<String, String>()
        val byName = existingSuppliers.associateBy { it.name.trim().lowercase() }.toMutableMap()
        val byDocId = existingSuppliers.filter { it.id.isNotBlank() }.associateBy { it.id }.toMutableMap()
        val toInsert = mutableListOf<PlannedSupplier>()
        var skipped = 0

        backupSuppliers.forEachIndexed { idx, s ->
            val name = s.name.trim()
            if (name.isEmpty()) return@forEachIndexed
            val deterministicId = IdempotencyKeys.deterministicDocId(
                "rstsup",
                "${s.id}|${name.lowercase()}|${s.phone.filter(Char::isDigit)}|$idx"
            )
            val existing = byDocId[deterministicId]
                ?: (if (s.id.isNotBlank()) byDocId[s.id] else null)
                ?: byName[name.lowercase()]
            if (existing != null) {
                if (s.id.isNotBlank()) idMap[s.id] = existing.id
                skipped++
            } else {
                val mapped = s.copy(id = deterministicId, name = name)
                toInsert += PlannedSupplier(deterministicId, s.id, mapped)
                if (s.id.isNotBlank()) idMap[s.id] = deterministicId
                byName[name.lowercase()] = mapped
                byDocId[deterministicId] = mapped
            }
        }
        return SupplierPlan(toInsert, idMap, skipped)
    }

    fun planCustomersRestore(
        backupCustomers: List<Customer>,
        existingCustomers: List<Customer>
    ): CustomerPlan {
        val idMap = mutableMapOf<String, String>()
        val byKey = existingCustomers.associateBy(::customerMatchKey).toMutableMap()
        val byDocId = existingCustomers.filter { it.id.isNotBlank() }.associateBy { it.id }.toMutableMap()
        val toInsert = mutableListOf<PlannedCustomer>()
        var skipped = 0

        backupCustomers.forEachIndexed { idx, c ->
            val name = c.name.trim()
            if (name.isEmpty()) return@forEachIndexed
            val key = customerMatchKey(c)
            val deterministicId = IdempotencyKeys.deterministicDocId(
                "rstcust",
                "${c.id}|$key|${c.createdAt?.toDate()?.time ?: 0L}|$idx"
            )
            val existing = byDocId[deterministicId]
                ?: (if (c.id.isNotBlank()) byDocId[c.id] else null)
                ?: byKey[key]
            if (existing != null) {
                if (c.id.isNotBlank()) idMap[c.id] = existing.id
                skipped++
            } else {
                val mapped = c.copy(id = deterministicId, name = name)
                toInsert += PlannedCustomer(deterministicId, c.id, mapped)
                if (c.id.isNotBlank()) idMap[c.id] = deterministicId
                byKey[key] = mapped
                byDocId[deterministicId] = mapped
            }
        }
        return CustomerPlan(toInsert, idMap, skipped)
    }

    fun planProductsRestore(
        backupProducts: List<Product>,
        existingProducts: List<Product>,
        supplierIdMap: Map<String, String>,
        knownSupplierIds: Set<String>
    ): ProductPlan {
        val idMap = mutableMapOf<String, String>()
        val bySku = existingProducts
            .mapNotNull { p -> ProductScanMatcher.normalizeBarcode(p.sku).takeIf(String::isNotEmpty)?.let { it to p } }
            .toMap()
            .toMutableMap()
        val byNameVariant = existingProducts.associateBy(::productNameVariantKey).toMutableMap()
        val byDocId = existingProducts.filter { it.id.isNotBlank() }.associateBy { it.id }.toMutableMap()
        val toInsert = mutableListOf<PlannedProduct>()
        val unrecoverable = mutableListOf<String>()
        var skipped = 0

        backupProducts.forEachIndexed { idx, p ->
            val name = p.name.trim()
            if (name.isEmpty()) return@forEachIndexed
            val normSku = ProductScanMatcher.normalizeBarcode(p.sku)
            val nameKey = productNameVariantKey(p)
            val deterministicId = IdempotencyKeys.deterministicDocId(
                "rstprod",
                "${p.id}|$normSku|$nameKey|$idx"
            )
            val existing = byDocId[deterministicId]
                ?: (if (p.id.isNotBlank()) byDocId[p.id] else null)
                ?: (if (normSku.isNotEmpty()) bySku[normSku] else null)
                ?: byNameVariant[nameKey]
            if (existing != null) {
                if (p.id.isNotBlank()) idMap[p.id] = existing.id
                skipped++
            } else {
                val mappedSupplierId = when {
                    p.supplierId.isBlank() -> ""
                    p.supplierId in supplierIdMap -> supplierIdMap.getValue(p.supplierId)
                    p.supplierId in knownSupplierIds -> p.supplierId
                    else -> {
                        unrecoverable += "Product '$name' references missing supplier ID '${p.supplierId}'"
                        p.supplierId
                    }
                }
                val mapped = p.copy(id = deterministicId, name = name, supplierId = mappedSupplierId)
                toInsert += PlannedProduct(deterministicId, p.id, mapped)
                if (p.id.isNotBlank()) idMap[p.id] = deterministicId
                if (normSku.isNotEmpty()) bySku[normSku] = mapped
                byNameVariant[nameKey] = mapped
                byDocId[deterministicId] = mapped
            }
        }
        return ProductPlan(toInsert, idMap, skipped, unrecoverable)
    }

    fun planBillsRestore(
        backupBills: List<Bill>,
        existingBills: List<Bill>,
        customerIdMap: Map<String, String>,
        productIdMap: Map<String, String>,
        knownCustomerIds: Set<String>
    ): BillPlan {
        val idMap = mutableMapOf<String, String>()
        val existingByDocId = existingBills.filter { it.id.isNotBlank() }.associateBy { it.id }.toMutableMap()
        val existingByNum = existingBills.groupBy { it.billNumber.trim().uppercase() }
            .mapValues { it.value.toMutableList() }
            .toMutableMap()
        val usedBillNumsUpper = existingBills.map { it.billNumber.trim().uppercase() }.toMutableSet()

        val toInsert = mutableListOf<PlannedBill>()
        val unrecoverable = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var skipped = 0
        var collisions = 0

        backupBills.forEachIndexed { idx, b ->
            val cleanBillNum = b.billNumber.trim().ifBlank { "INV-BAK-${idx + 1}" }.take(40)
            val mappedCustomerId = when {
                b.customerId.isBlank() -> ""
                b.customerId in customerIdMap -> customerIdMap.getValue(b.customerId)
                b.customerId in knownCustomerIds -> b.customerId
                else -> {
                    unrecoverable += "Bill '$cleanBillNum' references missing customer ID '${b.customerId}'"
                    b.customerId
                }
            }
            val createdMs = b.createdAt?.toDate()?.time ?: 0L
            val deterministicId = IdempotencyKeys.deterministicDocId(
                "rstbill",
                "${b.id}|${cleanBillNum.uppercase()}|$mappedCustomerId|${roundTwo(b.totalAmount)}|$createdMs|$idx"
            )
            val exactDoc = existingByDocId[deterministicId]
                ?: (if (b.id.isNotBlank()) existingByDocId[b.id] else null)
            if (exactDoc != null) {
                if (b.id.isNotBlank()) idMap[b.id] = exactDoc.id
                skipped++
                return@forEachIndexed
            }

            val numMatches = existingByNum[cleanBillNum.uppercase()].orEmpty()
            val trueDup = numMatches.firstOrNull { isSameFinancialBill(b, it, mappedCustomerId) }
            if (trueDup != null) {
                if (b.id.isNotBlank()) idMap[b.id] = trueDup.id
                skipped++
                return@forEachIndexed
            }

            val finalBillNum: String
            val wasCollision: Boolean
            if (numMatches.isNotEmpty()) {
                finalBillNum = collisionSafeCode(cleanBillNum, usedBillNumsUpper, maxLen = 40)
                wasCollision = true
                collisions++
                warnings += "Bill '$cleanBillNum' collided with an existing invoice of different value; preserved as '$finalBillNum'."
            } else {
                finalBillNum = cleanBillNum
                wasCollision = false
            }

            val remappedItems = b.itemsSummary.map { line ->
                val (remappedLine, ok) = remapBillLineProductId(line, productIdMap)
                if (!ok) {
                    val p = decodeBillLine(line)
                    if (p != null && p.productId.isNotBlank()) {
                        unrecoverable += "Bill '$finalBillNum' item '${p.name}' references missing product ID '${p.productId}'"
                    }
                }
                remappedLine
            }
            val notesWithAudit = if (wasCollision) {
                "[Restored from $cleanBillNum] ${b.notes}".trim().take(200)
            } else {
                b.notes.take(200)
            }
            val mappedBill = b.copy(
                id = deterministicId,
                billNumber = finalBillNum,
                customerId = mappedCustomerId,
                itemsSummary = remappedItems,
                notes = notesWithAudit
            )
            toInsert += PlannedBill(deterministicId, b.id, mappedBill, wasCollision)
            if (b.id.isNotBlank()) idMap[b.id] = deterministicId
            usedBillNumsUpper += finalBillNum.uppercase()
            existingByDocId[deterministicId] = mappedBill
            existingByNum.getOrPut(finalBillNum.uppercase()) { mutableListOf() }.add(mappedBill)
        }

        return BillPlan(toInsert, idMap, skipped, collisions, unrecoverable, warnings)
    }

    /**
     * NON-LOSSY ledger deduplication:
     * - Exact document ID (or deterministic restored ID) skips true replays idempotently.
     * - Otherwise matches by timestamp-qualified signature PLUS occurrence ordinal so two
     *   legitimate repeated payments (same customer, same amount, same note) are BOTH preserved.
     */
    fun planLedgerRestore(
        backupLedger: List<LedgerEntry>,
        existingLedger: List<LedgerEntry>,
        customerIdMap: Map<String, String>,
        knownCustomerIds: Set<String> = emptySet()
    ): LedgerPlan {
        val idMap = mutableMapOf<String, String>()
        val existingByDocId = existingLedger.filter { it.id.isNotBlank() }.associateBy { it.id }.toMutableMap()
        val existingBuckets = mutableMapOf<String, MutableList<LedgerEntry>>()
        existingLedger.forEach { ex ->
            existingBuckets.getOrPut(ledgerContentKey(ex.customerId, ex)) { mutableListOf() }.add(ex)
        }

        val incomingOccurrenceByKey = mutableMapOf<String, Int>()
        val toInsert = mutableListOf<PlannedLedger>()
        val unrecoverable = mutableListOf<String>()
        var skipped = 0

        backupLedger.forEachIndexed { idx, le ->
            val mappedCid = when {
                le.customerId.isBlank() -> ""
                le.customerId in customerIdMap -> customerIdMap.getValue(le.customerId)
                else -> le.customerId
            }
            if (mappedCid.isBlank()) {
                unrecoverable += "Ledger entry (${le.entryType} ₹${roundTwo(le.amount)}) has blank customerId and could not be linked."
                return@forEachIndexed
            }
            if (knownCustomerIds.isNotEmpty() && mappedCid !in knownCustomerIds && mappedCid !in customerIdMap.values) {
                unrecoverable += "Ledger entry (${le.entryType} ₹${roundTwo(le.amount)}) references missing customer ID '${le.customerId}'"
            }
            if (le.amount <= 0.0) {
                unrecoverable += "Ledger entry for '${le.customerName}' has non-positive amount (${le.amount}) and was skipped for Firestore rule compliance."
                return@forEachIndexed
            }

            val contentKey = ledgerContentKey(mappedCid, le)
            val occ = incomingOccurrenceByKey.getOrDefault(contentKey, 0)
            incomingOccurrenceByKey[contentKey] = occ + 1

            val deterministicId = IdempotencyKeys.deterministicDocId(
                "rstled",
                "${le.id}|$contentKey|$occ"
            )
            val existingById = existingByDocId[deterministicId]
                ?: (if (le.id.isNotBlank()) existingByDocId[le.id] else null)
            if (existingById != null) {
                if (le.id.isNotBlank()) idMap[le.id] = existingById.id
                skipped++
                return@forEachIndexed
            }

            // Only treat as duplicate when existing ledger already holds an entry with the EXACT
            // same customer, entryType, amount, paymentMode, timestamp, and note at this occurrence ordinal.
            val existingList = existingBuckets[contentKey].orEmpty()
            val matchedByOccurrence = existingList.getOrNull(occ)
            val hasExactTimestamp = (le.createdAt?.toDate()?.time ?: 0L) > 0L
            if (matchedByOccurrence != null && hasExactTimestamp) {
                if (le.id.isNotBlank()) idMap[le.id] = matchedByOccurrence.id
                skipped++
                return@forEachIndexed
            }

            val safeEntryType = if (le.entryType in listOf("UDHAAR", "PAYMENT", "HISTORICAL_PAID")) le.entryType else "UDHAAR"
            val safePayMode = if (le.paymentMode in listOf("CASH", "UPI", "CREDIT", "PARTIAL")) le.paymentMode else "CASH"
            val mapped = le.copy(
                id = deterministicId,
                customerId = mappedCid,
                entryType = safeEntryType,
                paymentMode = safePayMode,
                amount = roundTwo(le.amount),
                dueDays = le.dueDays.coerceIn(0, 365)
            )
            toInsert += PlannedLedger(deterministicId, le.id, mapped)
            if (le.id.isNotBlank()) idMap[le.id] = deterministicId
            existingByDocId[deterministicId] = mapped
        }
        return LedgerPlan(toInsert, idMap, skipped, unrecoverable)
    }

    private fun ledgerContentKey(mappedCid: String, le: LedgerEntry): String {
        val ms = le.createdAt?.toDate()?.time ?: 0L
        return "$mappedCid|${le.entryType}|${roundTwo(le.amount)}|${le.paymentMode}|$ms|${le.note.trim()}"
    }

    fun planPurchaseOrdersRestore(
        backupPos: List<PurchaseOrder>,
        existingPos: List<PurchaseOrder>,
        supplierIdMap: Map<String, String>,
        productIdMap: Map<String, String>,
        knownSupplierIds: Set<String>
    ): PoPlan {
        val idMap = mutableMapOf<String, String>()
        val existingByDocId = existingPos.filter { it.id.isNotBlank() }.associateBy { it.id }.toMutableMap()
        val existingByNum = existingPos.groupBy { it.poNumber.trim().uppercase() }
            .mapValues { it.value.toMutableList() }
            .toMutableMap()
        val usedPoNumsUpper = existingPos.map { it.poNumber.trim().uppercase() }.toMutableSet()

        val toInsert = mutableListOf<PlannedPo>()
        val unrecoverable = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var skipped = 0
        var collisions = 0

        backupPos.forEachIndexed { idx, po ->
            val cleanPoNum = po.poNumber.trim().ifBlank { "PO-BAK-${idx + 1}" }.take(40)
            val mappedSupId = when {
                po.supplierId.isBlank() -> "unknown_supplier"
                po.supplierId in supplierIdMap -> supplierIdMap.getValue(po.supplierId)
                po.supplierId in knownSupplierIds -> po.supplierId
                else -> {
                    unrecoverable += "PO '$cleanPoNum' references missing supplier ID '${po.supplierId}'"
                    po.supplierId
                }
            }
            val createdMs = po.createdAt?.toDate()?.time ?: 0L
            val deterministicId = IdempotencyKeys.deterministicDocId(
                "rstpo",
                "${po.id}|${cleanPoNum.uppercase()}|$mappedSupId|${roundTwo(po.totalAmount)}|$createdMs|$idx"
            )
            val exactDoc = existingByDocId[deterministicId]
                ?: (if (po.id.isNotBlank()) existingByDocId[po.id] else null)
            if (exactDoc != null) {
                if (po.id.isNotBlank()) idMap[po.id] = exactDoc.id
                skipped++
                return@forEachIndexed
            }

            val numMatches = existingByNum[cleanPoNum.uppercase()].orEmpty()
            val trueDup = numMatches.firstOrNull { isSamePurchaseOrder(po, it, mappedSupId) }
            if (trueDup != null) {
                if (po.id.isNotBlank()) idMap[po.id] = trueDup.id
                skipped++
                return@forEachIndexed
            }

            val finalPoNum: String
            val wasCollision: Boolean
            if (numMatches.isNotEmpty()) {
                finalPoNum = collisionSafeCode(cleanPoNum, usedPoNumsUpper, maxLen = 40)
                wasCollision = true
                collisions++
                warnings += "PO '$cleanPoNum' collided with an existing order of different value; preserved as '$finalPoNum'."
            } else {
                finalPoNum = cleanPoNum
                wasCollision = false
            }

            val remappedItems = po.itemsSummary.map { line ->
                val (remapped, ok) = remapPoLineProductId(line, productIdMap)
                if (!ok) {
                    val p = decodePoLine(line)
                    if (p != null && p.productId.isNotBlank()) {
                        unrecoverable += "PO '$finalPoNum' item '${p.name}' references missing product ID '${p.productId}'"
                    }
                }
                remapped
            }
            val safeStatus = if (po.status in listOf("ORDERED", "RECEIVED", "RETURNED")) po.status else "ORDERED"
            val mappedPo = po.copy(
                id = deterministicId,
                poNumber = finalPoNum,
                supplierId = mappedSupId,
                status = safeStatus,
                itemsSummary = remappedItems,
                notes = if (wasCollision) "[Restored from $cleanPoNum] ${po.notes}".trim().take(200) else po.notes.take(200)
            )
            toInsert += PlannedPo(deterministicId, po.id, mappedPo, wasCollision)
            if (po.id.isNotBlank()) idMap[po.id] = deterministicId
            usedPoNumsUpper += finalPoNum.uppercase()
            existingByDocId[deterministicId] = mappedPo
            existingByNum.getOrPut(finalPoNum.uppercase()) { mutableListOf() }.add(mappedPo)
        }

        return PoPlan(toInsert, idMap, skipped, collisions, unrecoverable, warnings)
    }

    fun planExpensesRestore(
        backupExpenses: List<Expense>,
        existingExpenses: List<Expense>
    ): ExpensePlan {
        val existingByDocId = existingExpenses.filter { it.id.isNotBlank() }.associateBy { it.id }.toMutableMap()
        val existingBuckets = mutableMapOf<String, Int>()
        existingExpenses.forEach { ex ->
            val k = expenseKey(ex)
            existingBuckets[k] = existingBuckets.getOrDefault(k, 0) + 1
        }
        val incomingOcc = mutableMapOf<String, Int>()
        val toInsert = mutableListOf<PlannedExpense>()
        var skipped = 0

        backupExpenses.forEach { e ->
            val title = e.title.trim().take(100)
            if (title.isEmpty() || e.amount <= 0.0) return@forEach
            val k = expenseKey(e)
            val occ = incomingOcc.getOrDefault(k, 0)
            incomingOcc[k] = occ + 1

            val deterministicId = IdempotencyKeys.deterministicDocId("rstexp", "${e.id}|$k|$occ")
            if (deterministicId in existingByDocId || (e.id.isNotBlank() && e.id in existingByDocId)) {
                skipped++
                return@forEach
            }
            val hasTs = (e.createdAt?.toDate()?.time ?: 0L) > 0L
            if (hasTs && existingBuckets.getOrDefault(k, 0) > occ) {
                skipped++
                return@forEach
            }
            val safeCategory = if (e.category in listOf("RENT", "ELECTRICITY", "SALARY", "TRANSPORT", "PACKAGING", "MAINTENANCE", "OTHER")) e.category else "OTHER"
            val safeMode = if (e.paymentMode in listOf("CASH", "UPI", "CREDIT")) e.paymentMode else "CASH"
            val mapped = e.copy(
                id = deterministicId,
                title = title,
                category = safeCategory,
                paymentMode = safeMode,
                amount = roundTwo(e.amount)
            )
            toInsert += PlannedExpense(deterministicId, e.id, mapped)
            existingByDocId[deterministicId] = mapped
        }
        return ExpensePlan(toInsert, skipped)
    }

    private fun expenseKey(e: Expense): String {
        val ms = e.createdAt?.toDate()?.time ?: 0L
        return "${e.title.trim().lowercase()}|${e.category}|${roundTwo(e.amount)}|${e.paymentMode}|$ms"
    }

    fun planStaffRestore(
        backupStaff: List<StaffMember>,
        existingStaff: List<StaffMember>
    ): StaffPlan {
        val existingByDocId = existingStaff.filter { it.id.isNotBlank() }.associateBy { it.id }.toMutableMap()
        val existingByKey = existingStaff.associateBy(::staffKey).toMutableMap()
        val toInsert = mutableListOf<PlannedStaff>()
        val idMap = mutableMapOf<String, String>()
        var skipped = 0

        backupStaff.forEach { st ->
            val name = st.name.trim().take(100)
            if (name.isEmpty()) return@forEach
            val k = staffKey(st)
            val deterministicId = IdempotencyKeys.deterministicDocId("rststf", "${st.id}|$k")
            val existingMatch = existingByDocId[deterministicId]
                ?: (if (st.id.isNotBlank()) existingByDocId[st.id] else null)
                ?: existingByKey[k]
            if (existingMatch != null) {
                if (st.id.isNotBlank()) idMap[st.id] = existingMatch.id
                skipped++
                return@forEach
            }
            val safeRole = if (st.role in listOf("OWNER", "MANAGER", "CASHIER", "STOCK_KEEPER", "HELPER")) st.role else "CASHIER"
            val safeAtt = if (st.attendanceStatus in listOf("PRESENT", "ABSENT", "LEAVE")) st.attendanceStatus else "PRESENT"
            val mapped = st.copy(
                id = deterministicId,
                name = name,
                role = safeRole,
                attendanceStatus = safeAtt,
                monthlySalary = roundTwo(st.monthlySalary.coerceAtLeast(0.0)),
                salesTotal = roundTwo(st.salesTotal.coerceAtLeast(0.0))
            )
            toInsert += PlannedStaff(deterministicId, st.id, mapped)
            if (st.id.isNotBlank()) idMap[st.id] = deterministicId
            existingByDocId[deterministicId] = mapped
            existingByKey[k] = mapped
        }
        return StaffPlan(toInsert, skipped, idMap)
    }

    private fun staffKey(st: StaffMember): String {
        val digits = st.phone.filter(Char::isDigit)
        return if (digits.isNotBlank()) "${st.name.trim().lowercase()}|$digits"
        else "${st.name.trim().lowercase()}|${st.role}"
    }

    fun remapAndMergeRetailOps(
        current: RetailOpsSnapshot,
        incoming: RetailOpsSnapshot,
        productIdMap: Map<String, String>,
        customerIdMap: Map<String, String>,
        supplierIdMap: Map<String, String>,
        billIdMap: Map<String, String>,
        ledgerIdMap: Map<String, String>,
        poIdMap: Map<String, String>,
        staffIdMap: Map<String, String> = emptyMap(),
        committedBillIds: Set<String> = emptySet(),
        committedLedgerIds: Set<String> = emptySet()
    ): LocalMergeOutcome<RetailOpsSnapshot> {
        val unrecoverable = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var pendingPreserved = 0

        val existingBatchIds = current.stockBatches.map { it.id }.toSet()
        val existingMovIds = current.stockMovements.map { it.id }.toSet()
        val existingRefundIds = current.refundRecords.map { it.id }.toSet()
        val existingSupPayIds = current.supplierPayments.map { it.id }.toSet()
        val existingSplitKeys = current.splitPayments.map { "${it.billId}|${it.billNumber}" }.toSet()
        val existingLoyaltyIds = current.loyaltyEvents.map { it.id }.toSet()
        val existingCouponCodes = current.coupons.map { it.code.uppercase() }.toSet()

        val mappedBatches = incoming.stockBatches
            .filter { it.id !in existingBatchIds }
            .map { b ->
                val newProd = productIdMap[b.productId] ?: b.productId
                val newPo = if (b.poId.isNotBlank()) poIdMap[b.poId] ?: b.poId else ""
                if (b.productId.isNotBlank() && b.productId !in productIdMap) {
                    unrecoverable += "Stock batch '${b.batchNo}' references unmapped product ID '${b.productId}'"
                }
                b.copy(productId = newProd, poId = newPo)
            }

        val mappedMovements = incoming.stockMovements
            .filter { it.id !in existingMovIds }
            .map { m ->
                val newProd = productIdMap[m.productId] ?: m.productId
                val newRef = billIdMap[m.referenceId] ?: poIdMap[m.referenceId] ?: m.referenceId
                m.copy(productId = newProd, referenceId = newRef)
            }

        val mappedRefunds = incoming.refundRecords
            .filter { it.id !in existingRefundIds }
            .map { r ->
                val newCust = customerIdMap[r.customerId] ?: r.customerId
                val newBill = billIdMap[r.billId] ?: r.billId
                r.copy(customerId = newCust, billId = newBill)
            }

        val mappedSupPayments = incoming.supplierPayments
            .filter { it.id !in existingSupPayIds }
            .map { sp ->
                val newSup = supplierIdMap[sp.supplierId] ?: sp.supplierId
                sp.copy(supplierId = newSup)
            }

        val mappedSplits = incoming.splitPayments
            .map { s ->
                s.copy(
                    billId = billIdMap[s.billId] ?: s.billId,
                    customerId = customerIdMap[s.customerId] ?: s.customerId
                )
            }
            .filter { "${it.billId}|${it.billNumber}" !in existingSplitKeys }

        val existingLoyaltyIdemKeys = current.loyaltyEvents.mapNotNull { it.idempotencyKey.takeIf(String::isNotBlank) }.toSet()
        val mappedLoyalty = incoming.loyaltyEvents
            .filter { it.id !in existingLoyaltyIds && (it.idempotencyKey.isBlank() || it.idempotencyKey !in existingLoyaltyIdemKeys) }
            .map { le ->
                val safeSync = if (le.syncStatus != SyncStatus.SYNCED) {
                    pendingPreserved++
                    le.syncStatus
                } else SyncStatus.SYNCED
                le.copy(
                    customerId = customerIdMap[le.customerId] ?: le.customerId,
                    billId = if (le.billId.isNotBlank()) billIdMap[le.billId] ?: le.billId else "",
                    syncStatus = safeSync
                )
            }

        val existingWaIds = current.whatsappOrders.map { it.id }.toSet()
        val existingWaIdemKeys = current.whatsappOrders.mapNotNull { it.idempotencyKey.takeIf(String::isNotBlank) }.toSet()
        val mappedWaOrders = incoming.whatsappOrders
            .filter { it.id !in existingWaIds && (it.idempotencyKey.isBlank() || it.idempotencyKey !in existingWaIdemKeys) }
            .map { ord ->
                ord.copy(
                    customerId = if (ord.customerId.isNotBlank()) customerIdMap[ord.customerId] ?: ord.customerId else "",
                    linkedBillId = if (ord.linkedBillId.isNotBlank()) billIdMap[ord.linkedBillId] ?: ord.linkedBillId else "",
                    items = ord.items.map { item ->
                        item.copy(
                            productId = if (item.productId.isNotBlank()) productIdMap[item.productId] ?: item.productId else ""
                        )
                    }
                )
            }

        val defaultSettings = com.example.data.LoyaltySettings()
        val mergedLoyaltySettings = if (current.loyaltySettings == defaultSettings && incoming.loyaltySettings != defaultSettings) {
            incoming.loyaltySettings
        } else {
            current.loyaltySettings
        }

        val mergedExpired = current.expiredQtyByProductId.toMutableMap()
        incoming.expiredQtyByProductId.forEach { (oldPid, qty) ->
            if (qty > 0.0) {
                val newPid = productIdMap[oldPid] ?: oldPid
                if (newPid !in mergedExpired) mergedExpired[newPid] = qty
            }
        }

        // Remap CustomerTransactionRecord sourceKeys and preserve non-lossy identity & safe sync status
        val existingTxIds = current.customerTransactions.map { it.id }.toMutableSet()
        val existingTxSourceKeys = current.customerTransactions.mapNotNull {
            it.sourceKey.takeIf(String::isNotBlank)
        }.toMutableSet()
        val existingIdemKeys = current.customerTransactions.mapNotNull {
            it.idempotencyKey.takeIf(String::isNotBlank)
        }.toMutableSet()

        val txIdMap = mutableMapOf<String, String>()
        val mappedTxs = incoming.customerTransactions.mapNotNull { tx ->
            val newCustId = customerIdMap[tx.customerId] ?: tx.customerId
            val newBillId = if (tx.billId.isNotBlank()) billIdMap[tx.billId] ?: tx.billId else ""
            val newSourceKey = remapCustomerTxSourceKey(tx.sourceKey, billIdMap, ledgerIdMap)
            if (tx.id in existingTxIds) return@mapNotNull null
            if (newSourceKey.isNotBlank() && newSourceKey in existingTxSourceKeys) return@mapNotNull null
            if (tx.idempotencyKey.isNotBlank() && tx.idempotencyKey in existingIdemKeys) return@mapNotNull null

            val backingCommitted = (newBillId.isNotBlank() && newBillId in committedBillIds) ||
                (newSourceKey.startsWith("ledger:") && newSourceKey.removePrefix("ledger:") in committedLedgerIds)
            val safeSyncStatus = when {
                tx.syncStatus == SyncStatus.SYNCED -> SyncStatus.SYNCED
                backingCommitted -> SyncStatus.SYNCED
                else -> {
                    pendingPreserved++
                    tx.syncStatus
                }
            }
            val updated = tx.copy(
                customerId = newCustId,
                billId = newBillId,
                sourceKey = newSourceKey,
                syncStatus = safeSyncStatus,
                bankVerified = false // Never fabricate bank verification during restore
            )
            txIdMap[tx.id] = updated.id
            existingTxIds += updated.id
            if (newSourceKey.isNotBlank()) existingTxSourceKeys += newSourceKey
            if (tx.idempotencyKey.isNotBlank()) existingIdemKeys += tx.idempotencyKey
            updated
        }.map { tx ->
            if (tx.reversesTxId.isNotBlank() && tx.reversesTxId in txIdMap) {
                tx.copy(reversesTxId = txIdMap.getValue(tx.reversesTxId))
            } else tx
        }

        if (pendingPreserved > 0) {
            warnings += "$pendingPreserved customer transaction(s) retained their pre-backup pending sync flag and were NOT replayed into the active outbox."
        }

        val existingAttendanceKeys = current.staffAttendance.map { "${it.staffId}|${it.dateIso}" }.toSet()
        val mappedAttendance = incoming.staffAttendance
            .map { a ->
                val remappedStaffId = if (a.staffId.isNotBlank()) staffIdMap[a.staffId] ?: a.staffId else ""
                a.copy(staffId = remappedStaffId)
            }
            .filter { a ->
                "${a.staffId}|${a.dateIso}" !in existingAttendanceKeys && current.staffAttendance.none { it.id == a.id }
            }
        val existingShiftIds = current.staffShifts.map { it.id }.toSet()
        val existingShiftKeys = current.staffShifts.mapNotNull { it.idempotencyKey.takeIf(String::isNotBlank) }.toSet()
        val mappedShifts = incoming.staffShifts
            .map { s ->
                val remappedStaffId = if (s.staffId.isNotBlank()) staffIdMap[s.staffId] ?: s.staffId else ""
                s.copy(staffId = remappedStaffId)
            }
            .filter { s ->
                s.id !in existingShiftIds && (s.idempotencyKey.isBlank() || s.idempotencyKey !in existingShiftKeys)
            }
        val existingBudgetCats = current.expenseBudgets.map { it.category.uppercase() }.toSet()
        val mappedBudgets = incoming.expenseBudgets.filter { b ->
            b.monthlyLimit > 0.0 && b.category.uppercase() !in existingBudgetCats
        }

        val merged = current.copy(
            stockBatches = current.stockBatches + mappedBatches,
            stockMovements = current.stockMovements + mappedMovements,
            refundRecords = current.refundRecords + mappedRefunds,
            supplierPayments = current.supplierPayments + mappedSupPayments,
            splitPayments = current.splitPayments + mappedSplits,
            coupons = current.coupons + incoming.coupons.filter { it.code.uppercase() !in existingCouponCodes },
            loyaltyEvents = current.loyaltyEvents + mappedLoyalty,
            expiredQtyByProductId = mergedExpired,
            customerTransactions = current.customerTransactions + mappedTxs,
            loyaltySettings = mergedLoyaltySettings,
            whatsappOrders = current.whatsappOrders + mappedWaOrders,
            staffAttendance = current.staffAttendance + mappedAttendance,
            staffShifts = current.staffShifts + mappedShifts,
            expenseBudgets = current.expenseBudgets + mappedBudgets
        )
        return LocalMergeOutcome(merged, pendingPreserved, unrecoverable, warnings)
    }

    private fun remapCustomerTxSourceKey(
        rawKey: String,
        billIdMap: Map<String, String>,
        ledgerIdMap: Map<String, String>
    ): String = when {
        rawKey.startsWith("bill:") -> {
            val oldId = rawKey.removePrefix("bill:")
            "bill:${billIdMap[oldId] ?: oldId}"
        }
        rawKey.startsWith("refund:") -> {
            val oldId = rawKey.removePrefix("refund:")
            "refund:${billIdMap[oldId] ?: oldId}"
        }
        rawKey.startsWith("ledger:") -> {
            val oldId = rawKey.removePrefix("ledger:")
            "ledger:${ledgerIdMap[oldId] ?: oldId}"
        }
        else -> rawKey
    }

    fun remapAndMergeOrderList(
        current: OrderListSnapshot,
        incoming: OrderListSnapshot,
        productIdMap: Map<String, String>,
        supplierIdMap: Map<String, String>
    ): OrderListSnapshot {
        val existingIds = current.items.map { it.id }.toSet()
        val existingProdIds = current.items.mapNotNull { it.productId.takeIf(String::isNotBlank) }.toSet()
        val mappedItems = incoming.items
            .map { item ->
                item.copy(
                    productId = if (item.productId.isNotBlank()) productIdMap[item.productId] ?: item.productId else "",
                    supplierId = if (item.supplierId.isNotBlank()) supplierIdMap[item.supplierId] ?: item.supplierId else ""
                )
            }
            .filter { item ->
                item.id !in existingIds && (item.productId.isBlank() || item.productId !in existingProdIds)
            }
        val mappedDismissed = current.dismissedProductIds + incoming.dismissedProductIds.map {
            productIdMap[it] ?: it
        }
        val mappedMaintain = current.maintainQtyByProductId.toMutableMap()
        incoming.maintainQtyByProductId.forEach { (oldPid, qty) ->
            if (qty > 0.0) {
                val newPid = productIdMap[oldPid] ?: oldPid
                if (newPid !in mappedMaintain) mappedMaintain[newPid] = qty
            }
        }
        return current.copy(
            items = current.items + mappedItems,
            dismissedProductIds = mappedDismissed,
            maintainQtyByProductId = mappedMaintain
        )
    }

    fun remapAndMergeUpiOps(
        current: UpiPaymentSnapshot,
        incoming: UpiPaymentSnapshot,
        billIdMap: Map<String, String>,
        customerIdMap: Map<String, String>
    ): LocalMergeOutcome<UpiPaymentSnapshot> {
        val warnings = mutableListOf<String>()
        var pendingPreserved = 0

        val mergedSettings = if (current.settings.upiId.isBlank() && incoming.settings.upiId.isNotBlank()) {
            // Never silently enable notification listener on another phone without user re-granting OS access
            if (incoming.settings.detectionEnabled) {
                warnings += "UPI ID restored. Please re-enable Google Pay Notification Access in Settings if needed on this device."
            }
            incoming.settings.copy(detectionEnabled = false)
        } else {
            current.settings
        }

        val existingDetIds = current.detectedPayments.map { it.id }.toSet()
        val existingDetFps = current.detectedPayments.mapNotNull { it.fingerprint.takeIf(String::isNotBlank) }.toSet()
        val mappedDetected: List<DetectedUpiPayment> = incoming.detectedPayments
            .filter { it.id !in existingDetIds && (it.fingerprint.isBlank() || it.fingerprint !in existingDetFps) }
            .map { d ->
                d.copy(
                    matchedBillId = if (d.matchedBillId.isNotBlank()) billIdMap[d.matchedBillId] ?: d.matchedBillId else "",
                    matchedCustomerId = if (d.matchedCustomerId.isNotBlank()) customerIdMap[d.matchedCustomerId] ?: d.matchedCustomerId else ""
                )
            }

        val existingAuditIds = current.auditHistory.map { it.id }.toSet()
        val existingAuditIdem = current.auditHistory.mapNotNull { it.idempotencyKey.takeIf(String::isNotBlank) }.toSet()
        val mappedAudits: List<UpiPaymentAuditRecord> = incoming.auditHistory
            .filter { it.id !in existingAuditIds && (it.idempotencyKey.isBlank() || it.idempotencyKey !in existingAuditIdem) }
            .map { a ->
                if (a.syncStatus != SyncStatus.SYNCED) pendingPreserved++
                a.copy(
                    billId = if (a.billId.isNotBlank()) billIdMap[a.billId] ?: a.billId else "",
                    customerId = if (a.customerId.isNotBlank()) customerIdMap[a.customerId] ?: a.customerId else "",
                    bankVerified = false // Never promote unverified notification/manual payment to bank-verified
                )
            }

        if (pendingPreserved > 0) {
            warnings += "$pendingPreserved UPI audit record(s) retained their pending sync flag without replaying stale mutations."
        }

        val merged = UpiPaymentSnapshot(
            settings = mergedSettings,
            detectedPayments = current.detectedPayments + mappedDetected,
            processedFingerprints = current.processedFingerprints + incoming.processedFingerprints,
            auditHistory = current.auditHistory + mappedAudits,
            lastServiceConnectedMillis = maxOf(current.lastServiceConnectedMillis, incoming.lastServiceConnectedMillis)
        )
        return LocalMergeOutcome(merged, pendingPreserved, emptyList(), warnings)
    }

    fun remapSmartLocalMetadata(
        metadata: SmartLocalMetadataSnapshot,
        productIdMap: Map<String, String>,
        customerIdMap: Map<String, String>,
        billIdMap: Map<String, String>,
        ledgerIdMap: Map<String, String>,
        knownProductIds: Set<String>,
        restoredMediaPaths: Set<String>,
        knownCustomerIds: Set<String> = emptySet()
    ): SmartMetadataRemapOutcome {
        val unrecoverable = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val remappedPhotos = metadata.photos.map { ph ->
            val mappedPid = productIdMap[ph.productId] ?: ph.productId
            if (ph.productId.isNotBlank() && ph.productId !in productIdMap && ph.productId !in knownProductIds) {
                unrecoverable += "Photo '${ph.id}' references missing product ID '${ph.productId}' (record preserved)."
            }
            if (ph.relativePath.isNotBlank() && ph.relativePath !in restoredMediaPaths) {
                warnings += "Image file missing from archive for photo '${ph.id}': ${ph.relativePath}"
            }
            ph.copy(productId = mappedPid)
        }

        val remappedEntries = metadata.notebookEntries.map { entry ->
            val mappedCust = if (entry.customerId.isNotBlank()) customerIdMap[entry.customerId] ?: entry.customerId else ""
            val mappedLed = if (entry.linkedLedgerId.isNotBlank()) ledgerIdMap[entry.linkedLedgerId] ?: entry.linkedLedgerId else ""
            if (entry.customerId.isNotBlank() && entry.customerId !in customerIdMap && entry.customerId !in knownCustomerIds) {
                unrecoverable += "Notebook entry '${entry.entryId}' references unmapped customer ID '${entry.customerId}' (record preserved)."
            }
            entry.copy(
                customerId = mappedCust,
                linkedLedgerId = mappedLed
            )
        }

        val remappedOpAudits = metadata.operationAudits.map { op ->
            val mappedTarget = when (op.targetEntityType) {
                "PRODUCT" -> productIdMap[op.targetEntityId] ?: op.targetEntityId
                "CUSTOMER" -> customerIdMap[op.targetEntityId] ?: op.targetEntityId
                "BILL" -> billIdMap[op.targetEntityId] ?: op.targetEntityId
                "LEDGER" -> ledgerIdMap[op.targetEntityId] ?: op.targetEntityId
                else -> op.targetEntityId
            }
            op.copy(targetEntityId = mappedTarget)
        }

        metadata.notebookPages.forEach { pg ->
            if (pg.originalRelativePath.isNotBlank() && pg.originalRelativePath !in restoredMediaPaths) {
                warnings += "Notebook page image missing from archive: ${pg.originalRelativePath}"
            }
        }

        val remappedUdhaar = metadata.verifiedUdhaarRecords.map { rec ->
            val mappedCust = if (rec.customerId.isNotBlank()) customerIdMap[rec.customerId] ?: rec.customerId else ""
            val mappedBill = if (rec.billId.isNotBlank()) billIdMap[rec.billId] ?: rec.billId else ""
            if (rec.customerId.isNotBlank() && rec.customerId !in customerIdMap && rec.customerId !in knownCustomerIds) {
                unrecoverable += "Verified Udhaar '${rec.receiptNumber}' references unmapped customer ID '${rec.customerId}' (preserved)."
            }
            if (rec.signatureRelativePath.isNotBlank() && rec.signatureRelativePath !in restoredMediaPaths) {
                warnings += "Signature image missing from archive for '${rec.receiptNumber}': ${rec.signatureRelativePath}"
            }
            rec.copy(
                customerId = mappedCust,
                billId = mappedBill
            )
        }

        val remappedDisputes = metadata.udhaarDisputes.map { disp ->
            val mappedCust = if (disp.customerId.isNotBlank()) customerIdMap[disp.customerId] ?: disp.customerId else ""
            val mappedBill = if (disp.billId.isNotBlank()) billIdMap[disp.billId] ?: disp.billId else ""
            disp.copy(
                customerId = mappedCust,
                billId = mappedBill
            )
        }

        val remappedPins = metadata.customerAckPins.map { pin ->
            val mappedCust = if (pin.customerId.isNotBlank()) customerIdMap[pin.customerId] ?: pin.customerId else ""
            pin.copy(customerId = mappedCust)
        }

        return SmartMetadataRemapOutcome(
            metadata = metadata.copy(
                photos = remappedPhotos,
                notebookEntries = remappedEntries,
                operationAudits = remappedOpAudits,
                verifiedUdhaarRecords = remappedUdhaar,
                udhaarDisputes = remappedDisputes,
                customerAckPins = remappedPins
            ),
            unrecoverableReferences = unrecoverable,
            warnings = warnings
        )
    }
}
