package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.BackupRestorePlanner
import com.example.core.DigitalReceiptBuilder
import com.example.core.RetailBackupCodec
import com.example.core.RetailReportEngine
import com.example.core.StaffOpsEngine
import com.example.data.Bill
import com.example.data.Expense
import com.example.data.ExpenseCategoryBudget
import com.example.data.Product
import com.example.data.RefundRecord
import com.example.data.RetailOpsSnapshot
import com.example.data.RetailOpsStore
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.SplitPaymentRecord
import com.example.data.StaffAttendanceEntry
import com.example.data.StaffMember
import com.example.data.StaffShiftRecord
import com.example.data.decodeRetailOpsJson
import com.example.data.encodeRetailOpsJson
import com.google.firebase.Timestamp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Wave4OperationsReportsTest {

    @Test
    fun `digitalReceipt resolves live product variant and unit when catalog supplied`() {
        val product = Product(id = "p1", name = "Aashirvaad Atta", variant = "5kg", unit = "bag", sellingPrice = 250.0, gstPercent = 5.0)
        val bill = Bill(
            id = "b1",
            billNumber = "INV-1042",
            customerName = "Ramesh",
            paymentMode = "CASH",
            status = "COMPLETED",
            subtotal = 500.0,
            taxAmount = 25.0,
            totalAmount = 525.0,
            paidAmount = 525.0,
            itemsSummary = listOf("p1|Aashirvaad Atta|2|250.0|200.0|5.0"),
            createdAt = Timestamp(Date(1_700_000_000_000L))
        )
        val model = DigitalReceiptBuilder.buildModel(
            bill = bill,
            shop = ShopSettings(shopName = "Gupta Kirana"),
            products = listOf(product)
        )
        assertEquals(1, model.lines.size)
        assertEquals("5kg", model.lines[0].variant)
        assertEquals("bag", model.lines[0].unit)
        assertFalse(model.bankVerified)
    }

    @Test
    fun `gstSummary excludes returned bills splits cgst sgst and applies discount ratio`() {
        val now = 1_700_000_000_000L
        val activeBill = Bill(
            id = "b1",
            billNumber = "INV-1",
            status = "COMPLETED",
            subtotal = 1000.0,
            discount = 100.0, // 10% bill discount -> ratio = 0.9
            taxAmount = 99.0,
            totalAmount = 999.0,
            paidAmount = 999.0,
            itemsSummary = listOf(
                "p1|Dal|1|500.0|400.0|5.0",   // taxable 450, tax 22.50
                "p2|Soap|1|500.0|350.0|18.0"  // taxable 450, tax 81.00
            ),
            createdAt = Timestamp(Date(now))
        )
        val returnedBill = activeBill.copy(id = "b2", billNumber = "INV-2", status = "RETURNED")

        val report = RetailReportEngine.buildGstSummary(
            bills = listOf(activeBill, returnedBill),
            label = "Today",
            startMillis = now - 10_000L,
            endMillis = now + 10_000L
        )
        assertEquals(1, report.billCount)
        assertEquals(1, report.excludedReturnCount)
        assertEquals(2, report.buckets.size)
        assertEquals(900.0, report.totalTaxable, 0.01)
        assertEquals(103.50, report.totalTax, 0.01)
        assertEquals(51.75, report.totalCgst, 0.01)
        assertEquals(51.75, report.totalSgst, 0.01)
    }

    @Test
    fun `csvExports neutralize formula injection and save under reports dir`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("'=SUM(A1:A2)", RetailReportEngine.safeCsvCell("=SUM(A1:A2)"))
        assertEquals("'+cmd", RetailReportEngine.safeCsvCell("+cmd"))
        assertEquals("'@hack", RetailReportEngine.safeCsvCell("@hack"))

        val bills = listOf(
            Bill(
                id = "b1",
                billNumber = "INV-99",
                customerName = "=EVIL",
                paymentMode = "UPI",
                subtotal = 100.0,
                totalAmount = 105.0,
                paidAmount = 105.0,
                status = "COMPLETED",
                createdAt = Timestamp(Date(1_700_000_000_000L))
            )
        )
        val csv = RetailReportEngine.buildSalesRegisterCsv(bills)
        assertTrue(csv.contains("'=EVIL"))
        assertTrue(csv.contains("NO (local record)"))

        val file = RetailReportEngine.saveReportCsvFile(ctx, "../../unsafe/sales", csv).getOrThrow()
        try {
            assertTrue(file.exists())
            assertTrue(file.parentFile?.name == "reports")
            assertFalse(file.name.contains("/"))
            assertTrue(file.readText().contains("INV-99"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `expenseBudgets detect ok warning and exceeded states accurately`() {
        val now = 1_700_000_000_000L
        val expenses = listOf(
            Expense(title = "Shop Rent", category = "RENT", amount = 11000.0, createdAt = Timestamp(Date(now))),
            Expense(title = "Light Bill", category = "ELECTRICITY", amount = 1700.0, createdAt = Timestamp(Date(now))),
            Expense(title = "Bags", category = "PACKAGING", amount = 300.0, createdAt = Timestamp(Date(now)))
        )
        val budgets = listOf(
            ExpenseCategoryBudget("RENT", 10000.0),
            ExpenseCategoryBudget("ELECTRICITY", 2000.0),
            ExpenseCategoryBudget("PACKAGING", 1000.0)
        )
        val evaluated = RetailReportEngine.evaluateExpenseBudgets(expenses, budgets, now - 5_000L, now + 5_000L)
        assertEquals(RetailReportEngine.BudgetAlertState.EXCEEDED, evaluated.first { it.category == "RENT" }.state)
        assertEquals(RetailReportEngine.BudgetAlertState.WARNING, evaluated.first { it.category == "ELECTRICITY" }.state)
        assertEquals(RetailReportEngine.BudgetAlertState.OK, evaluated.first { it.category == "PACKAGING" }.state)
    }

    @Test
    fun `staffAttendance upsert is idempotent per day and salary estimate calculates accurately`() {
        val staff = StaffMember(id = "st1", name = "Sohan", role = "CASHIER", monthlySalary = 9000.0)
        val day1 = StaffOpsEngine.upsertDailyAttendance(emptyList(), staff, "ABSENT", "2026-12-01")
        // Toggle same day -> updates instead of duplicating
        val day1Updated = StaffOpsEngine.upsertDailyAttendance(day1, staff, "PRESENT", "2026-12-01")
        assertEquals(1, day1Updated.size)
        assertEquals("PRESENT", day1Updated[0].status)

        val day2 = StaffOpsEngine.upsertDailyAttendance(day1Updated, staff, "LEAVE", "2026-12-02")
        val day3 = StaffOpsEngine.upsertDailyAttendance(day2, staff, "ABSENT", "2026-12-03")
        val summary = StaffOpsEngine.summarizeMonthlyAttendance(staff, day3, "2026-12", daysBasis = 30)
        assertEquals(1, summary.presentDays)
        assertEquals(1, summary.leaveDays)
        assertEquals(1, summary.absentDays)
        assertEquals(3, summary.recordedDays)
        // (1 present + 1 leave) / 30 * 9000 = 600
        assertEquals(600.0, summary.estimatedPayableSalary, 0.01)
    }

    @Test
    fun `cashDrawerShift prevents double open and computes exact shortage variance honestly`() {
        val startMs = 1_700_000_000_000L
        val endMs = startMs + 3_600_000L
        val shift = StaffOpsEngine.openShift(
            existingShifts = emptyList(),
            staffId = "st1",
            staffName = "Sohan",
            openingCash = 2000.0,
            nowMillis = startMs
        ).getOrThrow()

        // Duplicate open rejected
        val second = StaffOpsEngine.openShift(listOf(shift), "st1", "Sohan", 500.0, nowMillis = startMs + 1000L)
        assertTrue(second.isFailure)

        val bills = listOf(
            Bill(id = "b1", paymentMode = "CASH", paidAmount = 1500.0, totalAmount = 1500.0, createdAt = Timestamp(Date(startMs + 1000L))),
            Bill(id = "b2", paymentMode = "UPI", paidAmount = 800.0, totalAmount = 800.0, createdAt = Timestamp(Date(startMs + 2000L))),
            Bill(id = "b3", paymentMode = "PARTIAL", paidAmount = 500.0, totalAmount = 1000.0, createdAt = Timestamp(Date(startMs + 3000L)))
        )
        val splits = listOf(
            SplitPaymentRecord(billId = "b3", cashAmount = 300.0, upiAmount = 200.0, creditAmount = 500.0)
        )
        val refunds = listOf(
            RefundRecord(id = "r1", refundAmount = 200.0, paymentMode = "CASH", timestampMillis = startMs + 4000L)
        )
        val expenses = listOf(
            Expense(id = "e1", title = "Tea", amount = 100.0, paymentMode = "CASH", createdAt = Timestamp(Date(startMs + 5000L)))
        )

        // Expected = 2000 + (1500 + 300) - 200 - 100 = 3500
        val closed = StaffOpsEngine.closeShift(
            shift = shift,
            actualClosingCash = 3450.0,
            bills = bills,
            splitPayments = splits,
            refunds = refunds,
            expenses = expenses,
            nowMillis = endMs
        ).getOrThrow()

        assertEquals("CLOSED", closed.status)
        assertEquals(1800.0, closed.cashSalesIn, 0.01)
        assertEquals(200.0, closed.cashRefundsOut, 0.01)
        assertEquals(100.0, closed.cashExpensesOut, 0.01)
        assertEquals(3500.0, closed.expectedClosingCash, 0.01)
        assertEquals(-50.0, closed.variance, 0.01)
        assertTrue(StaffOpsEngine.varianceLabel(closed.variance).contains("Shortage"))
    }

    @Test
    fun `retailOpsStore legacy upgrade roundtrip and wave2 backup restore deduplicate wave4 records`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        // Legacy JSON missing all Wave 4 keys upgrades safely
        val legacy = decodeRetailOpsJson(JSONObject("{}"))
        assertTrue(legacy.staffAttendance.isEmpty())
        assertTrue(legacy.staffShifts.isEmpty())
        assertTrue(legacy.expenseBudgets.isEmpty())

        val att = StaffAttendanceEntry(id = "att1", staffId = "st1", staffName = "Sohan", dateIso = "2026-12-30", status = "PRESENT")
        val shift = StaffShiftRecord(id = "shf1", staffId = "st1", staffName = "Sohan", dateIso = "2026-12-30", openingCash = 1000.0, status = "CLOSED", idempotencyKey = "k1")
        val budget = ExpenseCategoryBudget("RENT", 12000.0)
        val snap = RetailOpsSnapshot(staffAttendance = listOf(att), staffShifts = listOf(shift), expenseBudgets = listOf(budget))

        val decoded = decodeRetailOpsJson(encodeRetailOpsJson(snap))
        assertEquals(1, decoded.staffAttendance.size)
        assertEquals(1, decoded.staffShifts.size)
        assertEquals(12000.0, decoded.expenseBudgets.first().monthlyLimit, 0.01)

        val store = RetailOpsStore(ctx, "wave4_test_user")
        store.save(snap)
        assertEquals(1, store.load().staffShifts.size)

        val bundle = ShopBackupBundle(schemaVersion = 2, retailOps = snap)
        val preview = RetailBackupCodec.buildBackupRestorePreview(bundle, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(1, preview.staffAttendanceCount)
        assertEquals(1, preview.staffShiftCount)
        assertEquals(1, preview.expenseBudgetCount)

        // Restore merge twice -> idempotent, zero duplicates
        val merged1 = BackupRestorePlanner.remapAndMergeRetailOps(
            current = RetailOpsSnapshot(),
            incoming = snap,
            productIdMap = emptyMap(),
            customerIdMap = emptyMap(),
            supplierIdMap = emptyMap(),
            billIdMap = emptyMap(),
            ledgerIdMap = emptyMap(),
            poIdMap = emptyMap()
        ).merged
        val merged2 = BackupRestorePlanner.remapAndMergeRetailOps(
            current = merged1,
            incoming = snap,
            productIdMap = emptyMap(),
            customerIdMap = emptyMap(),
            supplierIdMap = emptyMap(),
            billIdMap = emptyMap(),
            ledgerIdMap = emptyMap(),
            poIdMap = emptyMap()
        ).merged
        assertEquals(1, merged2.staffAttendance.size)
        assertEquals(1, merged2.staffShifts.size)
        assertEquals(1, merged2.expenseBudgets.size)
    }
}
