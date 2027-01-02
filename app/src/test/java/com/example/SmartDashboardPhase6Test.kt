package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.BusinessAlertCategory
import com.example.core.DashboardDateRange
import com.example.core.DashboardPreferences
import com.example.core.DashboardQuickActionId
import com.example.core.DashboardSectionId
import com.example.core.OfflineSyncSummary
import com.example.core.SinchanQuestionId
import com.example.core.SmartDashboardRules
import com.example.core.buildSmartDashboardSnapshot
import com.example.core.istDateIso
import com.example.core.istStartOfDayMillis
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.DashboardPreferencesStore
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.RefundRecord
import com.example.data.SplitPaymentRecord
import com.example.data.StaffShiftRecord
import com.example.data.StockBatch
import com.example.data.Supplier
import com.example.data.SupplierPayment
import com.example.data.decodeDashboardPreferencesJson
import com.example.data.encodeBillLine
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
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SmartDashboardPhase6Test {

    private fun istMillis(isoDateTime: String): Long {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
        return sdf.parse(isoDateTime)!!.time
    }

    private fun ts(millis: Long): Timestamp = Timestamp(Date(millis))

    private fun sampleProduct(
        id: String,
        name: String,
        stockQty: Double = 10.0,
        minStock: Double = 5.0,
        purchasePrice: Double = 80.0,
        sellingPrice: Double = 100.0,
        expiryDate: String = ""
    ) = Product(
        id = id,
        name = name,
        unit = "pcs",
        purchasePrice = purchasePrice,
        sellingPrice = sellingPrice,
        stockQty = stockQty,
        minStock = minStock,
        expiryDate = expiryDate
    )

    @Test
    fun `sales collections credit and split payments are separated without double counting`() {
        val nowMs = istMillis("2027-01-10 14:00:00")
        val p1 = sampleProduct("p1", "Atta 5kg", purchasePrice = 180.0, sellingPrice = 220.0)
        val bills = listOf(
            // Pure cash sale
            Bill(
                id = "b_cash",
                billNumber = "B1",
                paymentMode = "CASH",
                totalAmount = 200.0,
                paidAmount = 200.0,
                dueAmount = 0.0,
                totalCost = 150.0,
                grossProfit = 50.0,
                itemsSummary = listOf(encodeBillLine(p1, 1.0, 200.0)),
                createdAt = ts(nowMs - 3600_000L)
            ),
            // Pure UPI sale
            Bill(
                id = "b_upi",
                billNumber = "B2",
                paymentMode = "UPI",
                totalAmount = 300.0,
                paidAmount = 300.0,
                dueAmount = 0.0,
                totalCost = 240.0,
                grossProfit = 60.0,
                itemsSummary = listOf(encodeBillLine(p1, 1.0, 300.0)),
                createdAt = ts(nowMs - 3000_000L)
            ),
            // Pure credit sale
            Bill(
                id = "b_credit",
                billNumber = "B3",
                customerId = "c1",
                paymentMode = "CREDIT",
                totalAmount = 400.0,
                paidAmount = 0.0,
                dueAmount = 400.0,
                totalCost = 320.0,
                grossProfit = 80.0,
                itemsSummary = listOf(encodeBillLine(p1, 1.0, 400.0)),
                createdAt = ts(nowMs - 2400_000L)
            ),
            // Split sale (cash 100 + upi 150 + credit 50 = 300). Even though paidAmount=250, split MUST NOT double count.
            Bill(
                id = "b_split",
                billNumber = "B4",
                customerId = "c1",
                paymentMode = "SPLIT",
                totalAmount = 300.0,
                paidAmount = 250.0,
                dueAmount = 50.0,
                totalCost = 210.0,
                grossProfit = 90.0,
                itemsSummary = listOf(encodeBillLine(p1, 1.0, 300.0)),
                createdAt = ts(nowMs - 1200_000L)
            )
        )
        val splits = listOf(
            SplitPaymentRecord(
                billId = "b_split",
                billNumber = "B4",
                cashAmount = 100.0,
                upiAmount = 150.0,
                creditAmount = 50.0,
                timestampMillis = nowMs - 1200_000L
            )
        )
        val ledger = listOf(
            // Old udhaar recovery via cash (adds to collection, NOT to today's sales!)
            LedgerEntry(
                id = "l1",
                customerId = "c1",
                customerName = "Ramesh",
                entryType = "PAYMENT",
                amount = 120.0,
                paymentMode = "CASH",
                createdAt = ts(nowMs - 600_000L)
            ),
            // Reversal entry must NOT be counted as collection
            LedgerEntry(
                id = "l2",
                customerId = "c1",
                customerName = "Ramesh",
                entryType = "PAYMENT",
                amount = 50.0,
                paymentMode = "UPI",
                note = "Reversal for cancelled bill",
                createdAt = ts(nowMs - 500_000L)
            )
        )
        val customers = listOf(
            Customer(id = "c1", name = "Ramesh", udhaarBalance = 450.0)
        )

        val snap = buildSmartDashboardSnapshot(
            products = listOf(p1),
            bills = bills,
            customers = customers,
            ledger = ledger,
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = listOf(Expense(id = "e1", title = "Tea", amount = 50.0, createdAt = ts(nowMs - 300_000L))),
            batches = emptyList(),
            refunds = emptyList(),
            supplierPayments = emptyList(),
            splitPayments = splits,
            staffShifts = emptyList(),
            detectedUpiPayments = emptyList(),
            syncSummary = OfflineSyncSummary(),
            nowMs = nowMs
        )

        val t = snap.todaySummary
        assertEquals(4, t.billCount)
        assertEquals(1200.0, t.netSales, 0.01) // 200+300+400+300 (udhaar recovery excluded!)
        assertEquals(300.0, t.cashBillCollections, 0.01) // 200 + 100 split
        assertEquals(120.0, t.udhaarRecoveredCash, 0.01)
        assertEquals(420.0, t.totalCashCollections, 0.01)
        assertEquals(450.0, t.totalUpiCollections, 0.01) // 300 + 150 split (reversal excluded!)
        assertEquals(450.0, t.creditSales, 0.01) // 400 + 50 split
        assertEquals(1, t.splitBillCount)
        assertEquals(100.0, t.splitCashTotal, 0.01)
        assertEquals(150.0, t.splitUpiTotal, 0.01)
        assertEquals(50.0, t.splitCreditTotal, 0.01)
        assertEquals(50.0, t.todayExpenses, 0.01)
        assertEquals(450.0, t.outstandingCustomerDues, 0.01)
        assertTrue(t.hasReliableCostData)
        assertEquals(280.0, t.grossProfit!!, 0.01) // 50+60+80+90
    }

    @Test
    fun `refunds and full returns exclude returned bills and adjust partial refunds once`() {
        val nowMs = istMillis("2027-01-10 16:00:00")
        val p1 = sampleProduct("p1", "Sugar", purchasePrice = 40.0, sellingPrice = 50.0)
        val bills = listOf(
            Bill(
                id = "b_ok",
                paymentMode = "CASH",
                status = "COMPLETED",
                totalAmount = 500.0,
                paidAmount = 500.0,
                totalCost = 400.0,
                grossProfit = 100.0,
                itemsSummary = listOf(encodeBillLine(p1, 10.0, 50.0)),
                createdAt = ts(nowMs - 2000_000L)
            ),
            Bill(
                id = "b_ret",
                paymentMode = "CASH",
                status = "RETURNED",
                totalAmount = 200.0,
                paidAmount = 200.0,
                totalCost = 160.0,
                grossProfit = 40.0,
                itemsSummary = listOf(encodeBillLine(p1, 4.0, 50.0)),
                createdAt = ts(nowMs - 1500_000L)
            )
        )
        val refunds = listOf(
            // Full return refund tied to b_ret (must NOT be subtracted again from b_ok)
            RefundRecord(id = "r1", billId = "b_ret", refundAmount = 200.0, timestampMillis = nowMs - 1400_000L),
            // Partial refund tied to b_ok (must be subtracted once)
            RefundRecord(id = "r2", billId = "b_ok", refundAmount = 50.0, timestampMillis = nowMs - 1000_000L)
        )

        val snap = buildSmartDashboardSnapshot(
            products = listOf(p1),
            bills = bills,
            customers = emptyList(),
            ledger = emptyList(),
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = emptyList(),
            batches = emptyList(),
            refunds = refunds,
            supplierPayments = emptyList(),
            splitPayments = emptyList(),
            staffShifts = emptyList(),
            detectedUpiPayments = emptyList(),
            syncSummary = OfflineSyncSummary(),
            nowMs = nowMs
        )

        assertEquals(1, snap.todaySummary.billCount)
        assertEquals(1, snap.todaySummary.returnedBillCount)
        assertEquals(500.0, snap.todaySummary.grossSales, 0.01)
        assertEquals(450.0, snap.todaySummary.netSales, 0.01) // 500 - 50 partial only
        assertEquals(50.0, snap.todaySummary.grossProfit!!, 0.01) // 100 - 50 partial
    }

    @Test
    fun `respects Asia Kolkata midnight boundary regardless of default JVM timezone`() {
        val originalTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val beforeMidnightIst = istMillis("2027-01-10 23:55:00")
            val afterMidnightIst = istMillis("2027-01-11 00:05:00")
            val nowMs = istMillis("2027-01-11 10:00:00")

            assertEquals("2027-01-10", istDateIso(beforeMidnightIst))
            assertEquals("2027-01-11", istDateIso(afterMidnightIst))
            assertEquals(istMillis("2027-01-11 00:00:00"), istStartOfDayMillis(nowMs))

            val p1 = sampleProduct("p1", "Milk", purchasePrice = 20.0, sellingPrice = 30.0)
            val snap = buildSmartDashboardSnapshot(
                products = listOf(p1),
                bills = listOf(
                    Bill(id = "yest", paymentMode = "CASH", totalAmount = 100.0, paidAmount = 100.0, totalCost = 70.0, grossProfit = 30.0, createdAt = ts(beforeMidnightIst)),
                    Bill(id = "today", paymentMode = "CASH", totalAmount = 250.0, paidAmount = 250.0, totalCost = 180.0, grossProfit = 70.0, createdAt = ts(afterMidnightIst))
                ),
                customers = emptyList(),
                ledger = emptyList(),
                suppliers = emptyList(),
                purchaseOrders = emptyList(),
                expenses = emptyList(),
                batches = emptyList(),
                refunds = emptyList(),
                supplierPayments = emptyList(),
                splitPayments = emptyList(),
                staffShifts = emptyList(),
                detectedUpiPayments = emptyList(),
                syncSummary = OfflineSyncSummary(),
                nowMs = nowMs
            )

            assertEquals(250.0, snap.todaySummary.netSales, 0.01)
            assertEquals(1, snap.todaySummary.billCount)
            assertEquals(100.0, snap.performance.todayVsYesterday.previousSales, 0.01)
            assertEquals(150.0, snap.performance.todayVsYesterday.salesDeltaPercent!!, 0.01)
        } finally {
            TimeZone.setDefault(originalTz)
        }
    }

    @Test
    fun `profit and stock value show unavailable when purchase cost is missing`() {
        val nowMs = istMillis("2027-01-10 12:00:00")
        val noCostProduct = sampleProduct("p1", "Loose Rice", stockQty = 25.0, purchasePrice = 0.0, sellingPrice = 60.0)
        val noCostBill = Bill(
            id = "b1",
            paymentMode = "CASH",
            totalAmount = 300.0,
            paidAmount = 300.0,
            totalCost = 0.0,
            grossProfit = 300.0,
            itemsSummary = listOf(encodeBillLine(noCostProduct, 5.0, 60.0)),
            createdAt = ts(nowMs - 100_000L)
        )

        val snap = buildSmartDashboardSnapshot(
            products = listOf(noCostProduct),
            bills = listOf(noCostBill),
            customers = emptyList(),
            ledger = emptyList(),
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = emptyList(),
            batches = emptyList(),
            refunds = emptyList(),
            supplierPayments = emptyList(),
            splitPayments = emptyList(),
            staffShifts = emptyList(),
            detectedUpiPayments = emptyList(),
            syncSummary = OfflineSyncSummary(),
            nowMs = nowMs
        )

        assertFalse(snap.todaySummary.hasReliableCostData)
        assertNull(snap.todaySummary.grossProfit)
        assertNull(snap.todaySummary.netProfit)
        assertEquals(1, snap.todaySummary.missingCostBillCount)
        assertFalse(snap.inventory.hasReliableStockCostData)
        assertNull(snap.inventory.stockCostValue)
        assertTrue(snap.sinchanAnswers[SinchanQuestionId.PERFORMANCE]!!.answerText.contains("unavailable", ignoreCase = true))
    }

    @Test
    fun `inventory alerts apply 15 day expiry and 30 day dead stock thresholds accurately`() {
        val nowMs = istMillis("2027-01-10 12:00:00")
        val products = listOf(
            sampleProduct("p_out", "Oil", stockQty = 0.0, minStock = 5.0),
            sampleProduct("p_low", "Soap", stockQty = 3.0, minStock = 5.0),
            sampleProduct("p_exp10", "Bread", stockQty = 6.0, expiryDate = "2027-01-20"), // <=15d
            sampleProduct("p_exp20", "Biscuits", stockQty = 8.0, expiryDate = "2027-01-30"), // >15d
            sampleProduct("p_expired", "Curd", stockQty = 4.0, minStock = 2.0, expiryDate = "2027-01-08") // expired
        )
        val batches = listOf(
            StockBatch(id = "bt1", productId = "p_low", qtyRemaining = 2.0, expiryDate = "2027-01-05")
        )
        // Only p_low sold in last 30 days -> all other stocked products are dead stock (30d)
        val bills = listOf(
            Bill(
                id = "b1",
                paymentMode = "CASH",
                totalAmount = 100.0,
                paidAmount = 100.0,
                totalCost = 70.0,
                grossProfit = 30.0,
                itemsSummary = listOf(encodeBillLine(products[1], 1.0, 100.0)),
                createdAt = ts(nowMs - 5L * SmartDashboardRules.ONE_DAY_MS)
            )
        )

        val snap = buildSmartDashboardSnapshot(
            products = products,
            bills = bills,
            customers = emptyList(),
            ledger = emptyList(),
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = emptyList(),
            batches = batches,
            refunds = emptyList(),
            supplierPayments = emptyList(),
            splitPayments = emptyList(),
            staffShifts = emptyList(),
            detectedUpiPayments = emptyList(),
            syncSummary = OfflineSyncSummary(),
            nowMs = nowMs
        )

        assertEquals(1, snap.inventory.outOfStockCount)
        assertEquals(1, snap.inventory.lowStockCount)
        assertEquals(1, snap.inventory.expiringSoonCount15d) // Bread only, not Biscuits
        assertEquals(1, snap.inventory.expiredProductCount)
        assertEquals(1, snap.inventory.expiredBatchCount)
        assertEquals(3, snap.inventory.deadStockCount30d) // p_exp10, p_exp20, p_expired
        assertEquals(2, snap.inventory.reorderSuggestionCount) // p_out + p_low
    }

    @Test
    fun `sales swing and expense spike alerts use 30 percent and 1_5x thresholds and explain why`() {
        val nowMs = istMillis("2027-01-10 15:00:00")
        val yestMs = istMillis("2027-01-09 15:00:00")
        val d2Ms = istMillis("2027-01-08 15:00:00")
        val bills = listOf(
            Bill(id = "y1", paymentMode = "CASH", totalAmount = 1000.0, paidAmount = 1000.0, totalCost = 800.0, grossProfit = 200.0, createdAt = ts(yestMs)),
            Bill(id = "t1", paymentMode = "CASH", totalAmount = 500.0, paidAmount = 500.0, totalCost = 400.0, grossProfit = 100.0, createdAt = ts(nowMs))
        )
        val expenses = listOf(
            Expense(id = "e_y", amount = 100.0, createdAt = ts(yestMs)),
            Expense(id = "e_d2", amount = 100.0, createdAt = ts(d2Ms)),
            Expense(id = "e_t", amount = 200.0, createdAt = ts(nowMs)) // 2.0x avg (exceeds 1.5x)
        )

        val snap = buildSmartDashboardSnapshot(
            products = emptyList(),
            bills = bills,
            customers = emptyList(),
            ledger = emptyList(),
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = expenses,
            batches = emptyList(),
            refunds = emptyList(),
            supplierPayments = emptyList(),
            splitPayments = emptyList(),
            staffShifts = listOf(StaffShiftRecord(id = "s1", status = "OPEN")),
            detectedUpiPayments = listOf(
                DetectedUpiPayment(id = "u1", amount = 350.0, status = DetectedPaymentStatus.PENDING_REVIEW)
            ),
            syncSummary = OfflineSyncSummary(pendingCount = 2, failedCount = 1, lastSyncError = "Timeout"),
            isOffline = true,
            nowMs = nowMs
        )

        // Unverified UPI notification MUST NOT be added to UPI collections
        assertEquals(0.0, snap.todaySummary.totalUpiCollections, 0.01)
        assertEquals(1, snap.todaySummary.unverifiedUpiAlertCount)
        assertEquals(2, snap.todaySummary.pendingSyncCount)
        assertEquals(1, snap.todaySummary.failedSyncCount)

        val categories = snap.alerts.map { it.category }.toSet()
        assertTrue(BusinessAlertCategory.SALES in categories)
        assertTrue(BusinessAlertCategory.EXPENSE in categories)
        assertTrue(BusinessAlertCategory.SYNC in categories)
        assertTrue(BusinessAlertCategory.PAYMENTS in categories)
        assertTrue(snap.alerts.all { it.whyAppeared.isNotBlank() })
        assertEquals("task_sync", snap.actionTasks.first().id)
    }

    @Test
    fun `dashboard customization preferences persist recover corruption and reset safely`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = DashboardPreferencesStore(ctx, "test_user_p6")
        store.resetToDefaults()

        val custom = DashboardPreferences(
            sectionOrder = listOf(DashboardSectionId.SINCHAN, DashboardSectionId.TODAY_SUMMARY, DashboardSectionId.INVENTORY),
            hiddenSections = setOf(DashboardSectionId.TODAY_SUMMARY, DashboardSectionId.RECENT_BILLS), // required must NOT hide
            selectedQuickActions = listOf(DashboardQuickActionId.POS_BILL, DashboardQuickActionId.SINCHAN),
            preferredDateRange = DashboardDateRange.WEEK_7D
        )
        store.save(custom)

        val loaded = store.load()
        assertEquals(DashboardDateRange.WEEK_7D, loaded.preferredDateRange)
        assertEquals(DashboardSectionId.SINCHAN, loaded.sectionOrder.first())
        assertTrue(DashboardSectionId.RECENT_BILLS in loaded.hiddenSections)
        assertFalse(DashboardSectionId.TODAY_SUMMARY in loaded.hiddenSections)
        assertEquals(listOf(DashboardQuickActionId.POS_BILL, DashboardQuickActionId.SINCHAN), loaded.selectedQuickActions)
        assertEquals(DashboardSectionId.entries.size, loaded.sectionOrder.size)

        // Unknown future enum IDs are ignored safely without crashing
        val decodedPartial = decodeDashboardPreferencesJson(
            JSONObject("""{"preferredDateRange":"UNKNOWN","sectionOrder":["FUTURE_CARD","ALERTS"],"hiddenSections":["NOPE"]}""")
        )
        assertEquals(DashboardDateRange.TODAY, decodedPartial.preferredDateRange)
        assertEquals(DashboardSectionId.ALERTS, decodedPartial.sectionOrder.first())

        val reset = store.resetToDefaults()
        assertEquals(DashboardDateRange.TODAY, reset.preferredDateRange)
        assertTrue(reset.hiddenSections.isEmpty())
    }

    @Test
    fun `empty shop and large catalog 1000 products 2000 bills perform accurately`() {
        val nowMs = istMillis("2027-01-10 13:00:00")
        val emptySnap = buildSmartDashboardSnapshot(
            products = emptyList(),
            bills = emptyList(),
            customers = emptyList(),
            ledger = emptyList(),
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = emptyList(),
            batches = emptyList(),
            refunds = emptyList(),
            supplierPayments = emptyList(),
            splitPayments = emptyList(),
            staffShifts = emptyList(),
            detectedUpiPayments = emptyList(),
            syncSummary = OfflineSyncSummary(),
            nowMs = nowMs
        )
        assertTrue(emptySnap.isEmptyShop)
        assertTrue(emptySnap.alerts.isEmpty())
        assertNotNull(emptySnap.sinchanAnswers[SinchanQuestionId.PERFORMANCE])
        assertFalse(emptySnap.sinchanAnswers[SinchanQuestionId.PERFORMANCE]!!.hasData)

        // Large catalog stress check
        val products = (1..1000).map { i ->
            sampleProduct("p$i", "Item $i", stockQty = if (i <= 20) 0.0 else 15.0, minStock = 5.0, purchasePrice = 50.0, sellingPrice = 70.0)
        }
        val bills = (1..2000).map { i ->
            val p = products[i % products.size]
            Bill(
                id = "b$i",
                paymentMode = if (i % 2 == 0) "CASH" else "UPI",
                totalAmount = 70.0,
                paidAmount = 70.0,
                totalCost = 50.0,
                grossProfit = 20.0,
                itemsSummary = listOf(encodeBillLine(p, 1.0, 70.0)),
                createdAt = ts(nowMs - (i % 10) * 60_000L)
            )
        }
        val startMs = System.currentTimeMillis()
        val bigSnap = buildSmartDashboardSnapshot(
            products = products,
            bills = bills,
            customers = listOf(Customer(id = "c1", name = "A", udhaarBalance = 100.0)),
            ledger = emptyList(),
            suppliers = listOf(Supplier(id = "s1", name = "Sup", outstandingBalance = 500.0)),
            purchaseOrders = listOf(PurchaseOrder(id = "po1", poNumber = "PO-1", supplierName = "Sup", totalAmount = 1000.0)),
            expenses = emptyList(),
            batches = emptyList(),
            refunds = emptyList(),
            supplierPayments = listOf(SupplierPayment(id = "sp1", supplierName = "Sup", amount = 200.0, timestampMillis = nowMs - 1000L)),
            splitPayments = emptyList(),
            staffShifts = emptyList(),
            detectedUpiPayments = emptyList(),
            syncSummary = OfflineSyncSummary(),
            nowMs = nowMs
        )
        val elapsedMs = System.currentTimeMillis() - startMs

        assertEquals(2000, bigSnap.todaySummary.billCount)
        assertEquals(140_000.0, bigSnap.todaySummary.netSales, 0.01)
        assertEquals(20, bigSnap.inventory.outOfStockCount)
        assertTrue("Expected fast aggregation under 3000ms, got ${elapsedMs}ms", elapsedMs < 3000L)
    }
}
