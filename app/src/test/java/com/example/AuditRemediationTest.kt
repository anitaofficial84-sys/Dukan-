package com.example

import com.example.core.BackupRestorePlanner
import com.example.core.DigitalReceiptBuilder
import com.example.core.NotebookOcrParser
import com.example.core.OfflineMutationPayloadCodec
import com.example.core.SinchanSpeechController
import com.example.data.AppPrivateImageStore
import com.example.data.Customer
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.NotebookImportEntryEntity
import com.example.data.RetailOpsSnapshot
import com.example.data.StaffAttendanceEntry
import com.example.data.StaffMember
import com.example.data.StaffShiftRecord
import com.google.firebase.Timestamp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuditRemediationTest {

    @Test
    fun sinchanRetryBackoff_isBoundedExponential() {
        assertEquals(400L, SinchanSpeechController.retryDelayMillis(0))
        assertEquals(800L, SinchanSpeechController.retryDelayMillis(1))
        assertEquals(1_600L, SinchanSpeechController.retryDelayMillis(2))
        assertEquals(3_000L, SinchanSpeechController.retryDelayMillis(3))
        assertEquals(3_000L, SinchanSpeechController.retryDelayMillis(99))
    }

    @Test
    fun appPrivateImageStore_computeInSampleSize_staysBounded() {
        assertEquals(1, AppPrivateImageStore.computeInSampleSize(1200, 900, 1800))
        assertEquals(2, AppPrivateImageStore.computeInSampleSize(3600, 2400, 1800))
        assertEquals(4, AppPrivateImageStore.computeInSampleSize(4000, 3000, 1280))
        assertEquals(1, AppPrivateImageStore.computeInSampleSize(0, 0, 1800))
    }

    @Test
    fun notebookOcrParser_blankDate_doesNotFalselyMatchUnrelatedLedgerEntry() {
        val ts = Timestamp(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse("2025-11-10")!!)
        val ledger = listOf(
            LedgerEntry(
                id = "l1",
                customerId = "c1",
                customerName = "Ramesh Gupta",
                entryType = "UDHAAR",
                amount = 250.0,
                paymentMode = "CREDIT",
                createdAt = ts
            )
        )
        val blankDateRow = NotebookImportEntryEntity(
            entryId = "e1",
            batchId = "b1",
            pageId = "p1",
            entryKind = "TRANSACTION",
            customerId = "c1",
            customerNameRaw = "Ramesh Gupta",
            dateIso = "",
            productNameRaw = "Sugar",
            totalAmount = 250.0,
            paymentMode = "CREDIT"
        )
        val differentDateRow = blankDateRow.copy(dateIso = "2025-11-11")
        val flaggedDifferentDate = NotebookOcrParser.flagDuplicates(differentDateRow, ledger, emptyList(), emptySet())
        assertFalse(flaggedDifferentDate.isDuplicateFlagged)

        // Blank date conservatively warns for manual review when customer + exact amount matches
        val flaggedBlank = NotebookOcrParser.flagDuplicates(blankDateRow, ledger, emptyList(), emptySet())
        assertTrue(flaggedBlank.isDuplicateFlagged)

        // Same date, customer, and amount should still be flagged
        val sameDateRow = blankDateRow.copy(dateIso = "2025-11-10")
        val flaggedSameDate = NotebookOcrParser.flagDuplicates(sameDateRow, ledger, emptyList(), emptySet())
        assertTrue(flaggedSameDate.isDuplicateFlagged)

        // Exact previously imported fingerprint should still be blocked even with blank date
        val fp = NotebookOcrParser.buildFingerprint(blankDateRow)
        val flaggedFp = NotebookOcrParser.flagDuplicates(blankDateRow, emptyList(), emptyList(), setOf(fp))
        assertTrue(flaggedFp.isDuplicateFlagged)
    }

    @Test
    fun notebookOcrParser_matchCustomer_avoidsFalseSubstringMatches() {
        val customers = listOf(
            Customer(id = "c1", name = "Ramesh Kumar"),
            Customer(id = "c2", name = "Mohan Verma")
        )
        assertNull(NotebookOcrParser.matchCustomer("Ram", customers))
        assertEquals("c1", NotebookOcrParser.matchCustomer("Ramesh Kumar", customers)?.id)
        assertEquals("c2", NotebookOcrParser.matchCustomer("Mohan Verma 500 udhaar", customers)?.id)
    }

    @Test
    fun backupRestorePlanner_preservesMaintenanceHistoricalPaidAndPartial() {
        val expensePlan = BackupRestorePlanner.planExpensesRestore(
            backupExpenses = listOf(
                Expense(id = "e1", title = "AC Service", category = "MAINTENANCE", amount = 850.0, paymentMode = "UPI")
            ),
            existingExpenses = emptyList()
        )
        assertEquals(1, expensePlan.toInsert.size)
        assertEquals("MAINTENANCE", expensePlan.toInsert.first().expense.category)

        val ledgerPlan = BackupRestorePlanner.planLedgerRestore(
            backupLedger = listOf(
                LedgerEntry(id = "l1", customerId = "c1", customerName = "A", entryType = "HISTORICAL_PAID", amount = 100.0, paymentMode = "PARTIAL")
            ),
            existingLedger = emptyList(),
            customerIdMap = mapOf("c1" to "c1_new"),
            knownCustomerIds = setOf("c1_new")
        )
        assertEquals(1, ledgerPlan.toInsert.size)
        assertEquals("HISTORICAL_PAID", ledgerPlan.toInsert.first().entry.entryType)
        assertEquals("PARTIAL", ledgerPlan.toInsert.first().entry.paymentMode)
    }

    @Test
    fun backupRestorePlanner_remapsStaffIdAcrossAttendanceAndShifts() {
        val staffPlan = BackupRestorePlanner.planStaffRestore(
            backupStaff = listOf(
                StaffMember(id = "old_s1", name = "Suresh", phone = "9876543210", role = "MANAGER")
            ),
            existingStaff = emptyList()
        )
        val mappedId = staffPlan.staffIdMap["old_s1"]
        assertNotNull(mappedId)
        assertEquals("MANAGER", staffPlan.toInsert.first().staff.role)

        val merge = BackupRestorePlanner.remapAndMergeRetailOps(
            current = RetailOpsSnapshot(),
            incoming = RetailOpsSnapshot(
                staffAttendance = listOf(
                    StaffAttendanceEntry(id = "a1", staffId = "old_s1", staffName = "Suresh", dateIso = "2026-01-01", status = "PRESENT")
                ),
                staffShifts = listOf(
                    StaffShiftRecord(id = "sh1", staffId = "old_s1", staffName = "Suresh", dateIso = "2026-01-01", openingCash = 1000.0)
                )
            ),
            productIdMap = emptyMap(),
            customerIdMap = emptyMap(),
            supplierIdMap = emptyMap(),
            billIdMap = emptyMap(),
            ledgerIdMap = emptyMap(),
            poIdMap = emptyMap(),
            staffIdMap = staffPlan.staffIdMap
        )
        assertEquals(mappedId, merge.merged.staffAttendance.first().staffId)
        assertEquals(mappedId, merge.merged.staffShifts.first().staffId)
    }

    @Test
    fun digitalReceiptBuilder_wrapLines_preservesFullVerificationNotice() {
        val notice = "Payment recorded by shopkeeper • Not bank-verified"
        val wrapped = DigitalReceiptBuilder.wrapLines(listOf(notice), maxChars = 46)
        assertTrue(wrapped.size >= 2)
        assertTrue(wrapped.all { it.length <= 46 })
        assertEquals(notice, wrapped.joinToString(" "))
    }

    @Test
    fun offlineMutationPayloadCodec_persistsLoyaltyOverrides() {
        val createJson = JSONObject(
            OfflineMutationPayloadCodec.encodeCreateBill(
                billId = "b1",
                ledgerId = "",
                cart = emptyList(),
                customer = null,
                paymentMode = "CASH",
                discountAmount = 0.0,
                paidAmountInput = 200.0,
                notes = "",
                billSequence = 1,
                dueDays = 7,
                pointsRedeemed = 0,
                nextBatchByProductId = emptyMap(),
                loyaltyPointsEarnedOverride = 4
            )
        )
        assertTrue(createJson.has("loyaltyPointsEarnedOverride"))
        assertEquals(4, createJson.getInt("loyaltyPointsEarnedOverride"))

        val returnJson = JSONObject(
            OfflineMutationPayloadCodec.encodeReturnOrExchange(
                ledgerId = "",
                bill = com.example.data.Bill(id = "b1", billNumber = "INV-1001"),
                productsById = emptyMap(),
                customer = null,
                exchange = false,
                note = "defective",
                loyaltyPointsDeltaOverride = -4
            )
        )
        assertEquals(-4, returnJson.getInt("loyaltyPointsDeltaOverride"))
    }
}
