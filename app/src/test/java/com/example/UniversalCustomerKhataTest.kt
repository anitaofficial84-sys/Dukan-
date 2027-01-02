package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.CUSTOMER_LEDGER_MIGRATION_VERSION
import com.example.core.CustomerDateRangeFilter
import com.example.core.CustomerKhataEngine
import com.example.core.CustomerTxFilter
import com.example.core.RetailBackupCodec
import com.example.core.formatDateTimeIst
import com.example.core.formatIsoDateIst
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.LedgerEntry
import com.example.data.Product
import com.example.data.RefundRecord
import com.example.data.RetailOpsSnapshot
import com.example.data.RetailOpsStore
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.SplitPaymentRecord
import com.example.data.encodeBillLine
import com.google.firebase.Timestamp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalCustomerKhataTest {

    private lateinit var context: Context
    private lateinit var previousTz: TimeZone

    private val atta = Product(id = "p1", name = "Aashirvaad Atta 5kg", sellingPrice = 250.0, purchasePrice = 220.0)
    private val sugar = Product(id = "p2", name = "Sugar 1kg", sellingPrice = 48.0, purchasePrice = 42.0)
    private val tea = Product(id = "p3", name = "Tata Tea Gold 250g", sellingPrice = 150.0, purchasePrice = 130.0)

    @Before
    fun setUp() {
        previousTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("dukan_retail_ops_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(previousTz)
    }

    private fun testCustomer(id: String = "c1", name: String = "Ramesh Sharma", udhaar: Double = 0.0): Customer =
        Customer(id = id, name = name, phone = "9876543210", groupName = "REGULAR", udhaarBalance = udhaar)

    @Test
    fun `scenario 1 - cash purchase linked to customer records history with zero debt`() {
        val cust = testCustomer()
        val bill = Bill(
            id = "b_cash_1",
            billNumber = "INV-1001",
            customerId = cust.id,
            customerName = cust.name,
            paymentMode = "CASH",
            status = "COMPLETED",
            subtotal = 298.0,
            totalAmount = 298.0,
            paidAmount = 298.0,
            dueAmount = 0.0,
            itemCount = 2,
            itemsSummary = listOf(encodeBillLine(atta, 1.0), encodeBillLine(sugar, 1.0)),
            createdAt = Timestamp(Date(1_760_000_000_000L))
        )

        val record = CustomerKhataEngine.recordFromBill(bill)
        assertEquals("CASH", record.paymentMethod)
        assertEquals(298.0, record.cashAmount, 0.01)
        assertEquals(0.0, record.upiAmount, 0.01)
        assertEquals(0.0, record.creditAmount, 0.01)
        assertEquals("PAID", record.paymentStatus)

        val timeline = CustomerKhataEngine.buildCustomerTimeline(
            customer = cust,
            persistedTransactions = listOf(record),
            bills = listOf(bill),
            ledger = emptyList(),
            splitPayments = emptyList(),
            refunds = emptyList()
        )
        assertEquals(1, timeline.size)
        assertEquals(0.0, timeline.first().runningOutstandingAfter, 0.01)

        val summary = CustomerKhataEngine.computeCustomerProfileSummary(cust, timeline)
        assertEquals(298.0, summary.totalPurchases, 0.01)
        assertEquals(298.0, summary.totalCashPaid, 0.01)
        assertEquals(0.0, summary.outstandingBalance, 0.01)
    }

    @Test
    fun `scenario 2 - upi purchase linked to customer preserves UTR and zero debt`() {
        val cust = testCustomer()
        val bill = Bill(
            id = "b_upi_1",
            billNumber = "INV-1002",
            customerId = cust.id,
            customerName = cust.name,
            paymentMode = "UPI",
            status = "COMPLETED",
            subtotal = 150.0,
            totalAmount = 150.0,
            paidAmount = 150.0,
            dueAmount = 0.0,
            itemCount = 1,
            itemsSummary = listOf(encodeBillLine(tea, 1.0)),
            createdAt = Timestamp(Date(1_760_010_000_000L))
        )
        val split = SplitPaymentRecord(
            billId = bill.id,
            billNumber = bill.billNumber,
            customerId = cust.id,
            upiAmount = 150.0,
            paymentReference = "UTR42991008812"
        )

        val record = CustomerKhataEngine.recordFromBill(bill, split, paymentReference = "UTR42991008812")
        assertEquals("UPI", record.paymentMethod)
        assertEquals(150.0, record.upiAmount, 0.01)
        assertEquals("UTR42991008812", record.paymentReference)

        val timeline = CustomerKhataEngine.buildCustomerTimeline(
            customer = cust,
            persistedTransactions = listOf(record),
            bills = listOf(bill),
            ledger = emptyList(),
            splitPayments = listOf(split),
            refunds = emptyList()
        )
        val summary = CustomerKhataEngine.computeCustomerProfileSummary(cust, timeline)
        assertEquals(150.0, summary.totalUpiPaid, 0.01)
        assertEquals(0.0, summary.outstandingBalance, 0.01)
    }

    @Test
    fun `scenario 3 - full credit purchase increases customer debt accurately`() {
        val cust = testCustomer(udhaar = 500.0)
        val bill = Bill(
            id = "b_cr_1",
            billNumber = "INV-1003",
            customerId = cust.id,
            customerName = cust.name,
            paymentMode = "CREDIT",
            status = "PARTIAL_PAID",
            subtotal = 500.0,
            totalAmount = 500.0,
            paidAmount = 0.0,
            dueAmount = 500.0,
            itemCount = 2,
            itemsSummary = listOf(encodeBillLine(atta, 2.0)),
            createdAt = Timestamp(Date(1_760_020_000_000L))
        )
        val linkedLedger = LedgerEntry(
            id = "l_cr_1",
            customerId = cust.id,
            customerName = cust.name,
            entryType = "UDHAAR",
            amount = 500.0,
            paymentMode = "CREDIT",
            note = "Credit from INV-1003",
            createdAt = bill.createdAt
        )

        val timeline = CustomerKhataEngine.buildCustomerTimeline(
            customer = cust,
            persistedTransactions = emptyList(),
            bills = listOf(bill),
            ledger = listOf(linkedLedger),
            splitPayments = emptyList(),
            refunds = emptyList()
        )
        // Must NOT duplicate INV-1003 credit from ledger entry!
        assertEquals(1, timeline.size)
        assertEquals("UNPAID", timeline.first().record.paymentStatus)
        assertEquals(500.0, timeline.first().runningOutstandingAfter, 0.01)
    }

    @Test
    fun `scenario 4 - partial credit payment reduces outstanding balance properly`() {
        val cust = testCustomer(udhaar = 300.0)
        val t1 = 1_760_000_000_000L
        val t2 = 1_760_050_000_000L
        val creditBill = Bill(
            id = "b_cr_2",
            billNumber = "INV-1004",
            customerId = cust.id,
            customerName = cust.name,
            paymentMode = "CREDIT",
            totalAmount = 500.0,
            paidAmount = 0.0,
            dueAmount = 500.0,
            createdAt = Timestamp(Date(t1))
        )
        val payment = LedgerEntry(
            id = "l_pay_1",
            customerId = cust.id,
            customerName = cust.name,
            entryType = "PAYMENT",
            amount = 200.0,
            paymentMode = "UPI",
            note = "Partial settlement | Ref: UPI9911",
            createdAt = Timestamp(Date(t2))
        )

        val timeline = CustomerKhataEngine.buildCustomerTimeline(
            customer = cust,
            persistedTransactions = emptyList(),
            bills = listOf(creditBill),
            ledger = listOf(payment),
            splitPayments = emptyList(),
            refunds = emptyList()
        )
        assertEquals(2, timeline.size)
        assertEquals(500.0, timeline[0].runningOutstandingAfter, 0.01)
        assertEquals(300.0, timeline[1].runningOutstandingAfter, 0.01)

        val summary = CustomerKhataEngine.computeCustomerProfileSummary(cust, timeline)
        assertEquals(500.0, summary.totalCreditPurchases, 0.01)
        assertEquals(200.0, summary.totalPaymentsReceived, 0.01)
        assertEquals(200.0, summary.totalUpiPaid, 0.01)
        assertEquals(300.0, summary.outstandingBalance, 0.01)
    }

    @Test
    fun `scenario 5 - split cash plus upi plus credit purchase reconciles to invoice total`() {
        val cust = testCustomer(udhaar = 150.0)
        val bill = Bill(
            id = "b_split_1",
            billNumber = "INV-1005",
            customerId = cust.id,
            customerName = cust.name,
            paymentMode = "PARTIAL",
            status = "PARTIAL_PAID",
            subtotal = 600.0,
            discount = 50.0,
            totalAmount = 550.0,
            paidAmount = 400.0,
            dueAmount = 150.0,
            itemCount = 3,
            itemsSummary = listOf(encodeBillLine(atta, 2.0), encodeBillLine(tea, 1.0)),
            createdAt = Timestamp(Date(1_760_060_000_000L))
        )
        val split = SplitPaymentRecord(
            billId = bill.id,
            billNumber = bill.billNumber,
            customerId = cust.id,
            cashAmount = 150.0,
            upiAmount = 250.0,
            creditAmount = 150.0,
            paymentReference = "SPLITUTR77"
        )

        val tx = CustomerKhataEngine.recordFromBill(bill, split, paymentReference = "SPLITUTR77")
        assertEquals("SPLIT_CASH_UPI_CREDIT", tx.paymentMethod)
        assertEquals(150.0, tx.cashAmount, 0.01)
        assertEquals(250.0, tx.upiAmount, 0.01)
        assertEquals(150.0, tx.creditAmount, 0.01)
        assertEquals(400.0, tx.paidAmount, 0.01)
        assertEquals(tx.totalAmount, tx.cashAmount + tx.upiAmount + tx.creditAmount, 0.01)
        assertEquals("PARTIAL", tx.paymentStatus)

        val timeline = CustomerKhataEngine.buildCustomerTimeline(
            customer = cust,
            persistedTransactions = listOf(tx),
            bills = listOf(bill),
            ledger = emptyList(),
            splitPayments = listOf(split),
            refunds = emptyList()
        )
        val summary = CustomerKhataEngine.computeCustomerProfileSummary(cust, timeline)
        assertEquals(550.0, summary.totalPurchases, 0.01)
        assertEquals(150.0, summary.totalCashPaid, 0.01)
        assertEquals(250.0, summary.totalUpiPaid, 0.01)
        assertEquals(150.0, summary.totalCreditPurchases, 0.01)
        assertEquals(150.0, summary.outstandingBalance, 0.01)
    }

    @Test
    fun `scenario 6 - multiple purchases across cash upi split and credit preserve exact totals and last purchase`() {
        val cust = testCustomer(udhaar = 100.0)
        val t1 = 1_760_000_000_000L
        val t2 = 1_760_100_000_000L
        val t3 = 1_760_200_000_000L
        val b1 = Bill(id = "b1", billNumber = "INV-1", customerId = cust.id, customerName = cust.name, paymentMode = "CASH", totalAmount = 100.0, paidAmount = 100.0, createdAt = Timestamp(Date(t1)))
        val b2 = Bill(id = "b2", billNumber = "INV-2", customerId = cust.id, customerName = cust.name, paymentMode = "UPI", totalAmount = 200.0, paidAmount = 200.0, createdAt = Timestamp(Date(t2)))
        val b3 = Bill(id = "b3", billNumber = "INV-3", customerId = cust.id, customerName = cust.name, paymentMode = "PARTIAL", totalAmount = 300.0, paidAmount = 200.0, dueAmount = 100.0, createdAt = Timestamp(Date(t3)))
        val s3 = SplitPaymentRecord(billId = "b3", billNumber = "INV-3", customerId = cust.id, cashAmount = 50.0, upiAmount = 150.0, creditAmount = 100.0, timestampMillis = t3)

        val timeline = CustomerKhataEngine.buildCustomerTimeline(
            customer = cust,
            persistedTransactions = emptyList(),
            bills = listOf(b1, b2, b3),
            ledger = emptyList(),
            splitPayments = listOf(s3),
            refunds = emptyList()
        )
        val summary = CustomerKhataEngine.computeCustomerProfileSummary(cust, timeline)
        assertEquals(3, summary.purchaseCount)
        assertEquals(3, summary.transactionCount)
        assertEquals(600.0, summary.totalPurchases, 0.01)
        assertEquals(150.0, summary.totalCashPaid, 0.01)
        assertEquals(350.0, summary.totalUpiPaid, 0.01)
        assertEquals(100.0, summary.totalCreditPurchases, 0.01)
        assertEquals(100.0, summary.outstandingBalance, 0.01)
        assertEquals("INV-3", summary.lastPurchaseBillNumber)
        assertEquals(t3, summary.lastPurchaseMillis)
    }

    @Test
    fun `scenario 7 - refund and returned items reconcile credit reversal separately from cash refund`() {
        val cust = testCustomer(udhaar = 0.0)
        val t1 = 1_760_000_000_000L
        val t2 = 1_760_050_000_000L
        val t3 = 1_760_100_000_000L

        val txPurchase = CustomerTransactionRecord(
            id = "tx_bill_b_ret",
            sourceKey = "bill:b_ret",
            customerId = cust.id,
            customerName = cust.name,
            billId = "b_ret",
            billNumber = "INV-2001",
            txType = "PURCHASE",
            timestampMillis = t1,
            totalAmount = 500.0,
            paymentMethod = "CREDIT",
            creditAmount = 500.0,
            paymentStatus = "UNPAID"
        )
        val txPayment = CustomerTransactionRecord(
            id = "tx_led_p1",
            sourceKey = "ledger:p1",
            customerId = cust.id,
            customerName = cust.name,
            txType = "PAYMENT",
            timestampMillis = t2,
            totalAmount = 300.0,
            paymentMethod = "CASH",
            cashAmount = 300.0,
            paidAmount = 300.0,
            paymentStatus = "PAID"
        )
        val refund = RefundRecord(
            id = "ref_1",
            billId = "b_ret",
            billNumber = "INV-2001",
            customerId = cust.id,
            customerName = cust.name,
            type = "RETURN",
            refundAmount = 300.0,
            udhaarReduced = 200.0,
            paymentMode = "CASH",
            note = "Customer returned unopened bags",
            timestampMillis = t3
        )
        val ledgerReversal = LedgerEntry(
            id = "led_rev_1",
            customerId = cust.id,
            customerName = cust.name,
            entryType = "PAYMENT",
            amount = 200.0,
            paymentMode = "CASH",
            note = "Reversal for RETURN INV-2001",
            createdAt = Timestamp(Date(t3))
        )

        val timeline = CustomerKhataEngine.buildCustomerTimeline(
            customer = cust,
            persistedTransactions = listOf(txPurchase, txPayment),
            bills = emptyList(),
            ledger = listOf(ledgerReversal),
            splitPayments = emptyList(),
            refunds = listOf(refund)
        )
        // Must have 3 entries (Purchase + Payment + Refund); Reversal ledger entry must be deduplicated!
        assertEquals(3, timeline.size)
        assertEquals(0.0, timeline.last().runningOutstandingAfter, 0.01)

        val summary = CustomerKhataEngine.computeCustomerProfileSummary(cust, timeline)
        assertEquals(500.0, summary.totalRefunds, 0.01)
        assertEquals(0.0, summary.outstandingBalance, 0.01)
    }

    @Test
    fun `scenario 8 - app restart persists universal customer transactions and backup round trip`() {
        val store1 = RetailOpsStore(context, "uid_cust_restart")
        val tx1 = CustomerTransactionRecord(
            id = "tx_b1",
            sourceKey = "bill:b1",
            customerId = "c1",
            customerName = "Sita Devi",
            billId = "b1",
            billNumber = "INV-501",
            txType = "PURCHASE",
            timestampMillis = 1_760_300_000_000L,
            itemsSummary = listOf(encodeBillLine(atta, 1.0), encodeBillLine(sugar, 2.0)),
            subtotal = 346.0,
            totalAmount = 346.0,
            paymentMethod = "SPLIT_CASH_UPI_CREDIT",
            cashAmount = 100.0,
            upiAmount = 146.0,
            creditAmount = 100.0,
            paidAmount = 246.0,
            paymentStatus = "PARTIAL",
            paymentReference = "UTR889900"
        )
        val snap = RetailOpsSnapshot(
            customerTransactions = listOf(tx1),
            customerLedgerMigratedVersion = CUSTOMER_LEDGER_MIGRATION_VERSION
        )
        store1.save(snap)

        // Simulate app restart with fresh Store instance
        val store2 = RetailOpsStore(context, "uid_cust_restart")
        val reloaded = store2.load()
        assertEquals(1, reloaded.customerTransactions.size)
        assertEquals(CUSTOMER_LEDGER_MIGRATION_VERSION, reloaded.customerLedgerMigratedVersion)
        val rTx = reloaded.customerTransactions.first()
        assertEquals("INV-501", rTx.billNumber)
        assertEquals("SPLIT_CASH_UPI_CREDIT", rTx.paymentMethod)
        assertEquals(100.0, rTx.cashAmount, 0.01)
        assertEquals(146.0, rTx.upiAmount, 0.01)
        assertEquals(100.0, rTx.creditAmount, 0.01)
        assertEquals("UTR889900", rTx.paymentReference)

        // Also verify full JSON backup export/import keeps universal history intact
        val bundle = ShopBackupBundle(shop = ShopSettings(shopName = "Gupta Kirana"), retailOps = reloaded)
        val json = RetailBackupCodec.encodeBackupBundle(bundle)
        val parsed = RetailBackupCodec.parseAndValidateBackup(json).getOrThrow()
        assertEquals(1, parsed.retailOps.customerTransactions.size)
        assertEquals("UTR889900", parsed.retailOps.customerTransactions.first().paymentReference)
    }

    @Test
    fun `scenario 9 - ist date range and payment method filtering work accurately`() {
        val cust = testCustomer()
        val now = 1_760_500_000_000L // fixed IST anchor
        val todayIso = formatIsoDateIst(now)
        val sevenDaysAgo = now - 6L * 86_400_000L
        val fortyDaysAgo = now - 40L * 86_400_000L

        val txOld = CustomerTransactionRecord(
            id = "tx_old", sourceKey = "bill:old", customerId = cust.id, customerName = cust.name,
            billNumber = "INV-OLD", txType = "PURCHASE", timestampMillis = fortyDaysAgo,
            totalAmount = 100.0, paymentMethod = "CASH", cashAmount = 100.0, paidAmount = 100.0
        )
        val txWeek = CustomerTransactionRecord(
            id = "tx_week", sourceKey = "bill:week", customerId = cust.id, customerName = cust.name,
            billNumber = "INV-WK", txType = "PURCHASE", timestampMillis = sevenDaysAgo,
            totalAmount = 200.0, paymentMethod = "UPI", upiAmount = 200.0, paidAmount = 200.0
        )
        val txToday = CustomerTransactionRecord(
            id = "tx_today", sourceKey = "bill:today", customerId = cust.id, customerName = cust.name,
            billNumber = "INV-TD", txType = "PURCHASE", timestampMillis = now,
            totalAmount = 300.0, paymentMethod = "SPLIT_CASH_CREDIT", cashAmount = 100.0, creditAmount = 200.0, paidAmount = 100.0
        )

        val timeline = CustomerKhataEngine.buildCustomerTimeline(
            customer = cust,
            persistedTransactions = listOf(txOld, txWeek, txToday),
            bills = emptyList(), ledger = emptyList(), splitPayments = emptyList(), refunds = emptyList()
        )

        val todayOnly = CustomerKhataEngine.filterCustomerTimeline(
            timeline, CustomerTxFilter.ALL, CustomerDateRangeFilter.TODAY, nowMillis = now
        )
        assertEquals(listOf("INV-TD"), todayOnly.map { it.record.billNumber })

        val last7 = CustomerKhataEngine.filterCustomerTimeline(
            timeline, CustomerTxFilter.ALL, CustomerDateRangeFilter.LAST_7_DAYS, nowMillis = now
        )
        assertEquals(listOf("INV-WK", "INV-TD"), last7.map { it.record.billNumber })

        val last30Upi = CustomerKhataEngine.filterCustomerTimeline(
            timeline, CustomerTxFilter.UPI, CustomerDateRangeFilter.LAST_30_DAYS, nowMillis = now
        )
        assertEquals(listOf("INV-WK"), last30Upi.map { it.record.billNumber })

        val splitOnly = CustomerKhataEngine.filterCustomerTimeline(
            timeline, CustomerTxFilter.SPLIT, CustomerDateRangeFilter.ALL, nowMillis = now
        )
        assertEquals(listOf("INV-TD"), splitOnly.map { it.record.billNumber })

        val customToday = CustomerKhataEngine.filterCustomerTimeline(
            timeline, CustomerTxFilter.ALL, CustomerDateRangeFilter.CUSTOM,
            customFromIso = todayIso, customToIso = todayIso, nowMillis = now
        )
        assertEquals(listOf("INV-TD"), customToday.map { it.record.billNumber })

        val formattedIst = formatDateTimeIst(now)
        assertTrue(formattedIst.isNotBlank())
    }

    @Test
    fun `scenario 10 - customer outstanding balance reconciles strictly from ledger plus auditable adjustments`() {
        val cust = testCustomer(udhaar = 350.0)
        val t1 = 1_760_000_000_000L
        val t2 = 1_760_010_000_000L
        val t3 = 1_760_020_000_000L
        val t4 = 1_760_030_000_000L

        val recs = listOf(
            CustomerTransactionRecord(
                id = "tx1", sourceKey = "bill:1", customerId = cust.id, customerName = cust.name,
                billNumber = "INV-1", txType = "PURCHASE", timestampMillis = t1,
                totalAmount = 500.0, paymentMethod = "CASH", cashAmount = 500.0, paidAmount = 500.0
            ),
            CustomerTransactionRecord(
                id = "tx2", sourceKey = "bill:2", customerId = cust.id, customerName = cust.name,
                billNumber = "INV-2", txType = "PURCHASE", timestampMillis = t2,
                totalAmount = 400.0, paymentMethod = "CREDIT", creditAmount = 400.0
            ),
            CustomerTransactionRecord(
                id = "tx3", sourceKey = "ledger:3", customerId = cust.id, customerName = cust.name,
                billNumber = "INV-2", txType = "ADJUSTMENT_CREDIT", timestampMillis = t3,
                totalAmount = 50.0, paymentMethod = "CASH", creditReversedAmount = 50.0,
                note = "ADJ-REV INV-2: Weighing discount correction", isAdjustment = true, reversesTxId = "tx2"
            ),
            CustomerTransactionRecord(
                id = "tx4", sourceKey = "bill:4", customerId = cust.id, customerName = cust.name,
                billNumber = "INV-4", txType = "PURCHASE", timestampMillis = t4,
                totalAmount = 250.0, paymentMethod = "UPI", upiAmount = 250.0, paidAmount = 250.0
            )
        )

        val timeline = CustomerKhataEngine.buildCustomerTimeline(
            customer = cust,
            persistedTransactions = recs,
            bills = emptyList(), ledger = emptyList(), splitPayments = emptyList(), refunds = emptyList()
        )
        assertEquals(0.0, timeline[0].runningOutstandingAfter, 0.01)
        assertEquals(400.0, timeline[1].runningOutstandingAfter, 0.01)
        assertEquals(350.0, timeline[2].runningOutstandingAfter, 0.01)
        assertEquals(350.0, timeline[3].runningOutstandingAfter, 0.01) // UPI purchase left debt at 350!

        val statement = CustomerKhataEngine.buildComprehensiveCustomerStatement(
            customer = cust,
            shop = ShopSettings(shopName = "Apna Kirana", upiId = "shop@upi"),
            allTimelineAsc = timeline,
            filteredTimelineAsc = timeline
        )
        assertTrue(statement.contains("Apna Kirana"))
        assertTrue(statement.contains("Closing Outstanding Balance:"))
        assertTrue(statement.contains("CREDIT ADJUSTMENT"))
    }

    @Test
    fun `scenario 11 - existing customer ledger migration is idempotent and preserves opening balance gaps`() {
        // Pre-existing customer had ₹650 udhaar: ₹400 from INV-90 (with ledger "Credit from INV-90"),
        // ₹100 paid, plus ₹350 historical un-ledgered opening balance -> net 400 - 100 + 350 = 650
        val legacyCust = testCustomer(id = "cust_legacy", name = "Mohan Verma", udhaar = 650.0)
        val b90 = Bill(
            id = "b_90", billNumber = "INV-90", customerId = legacyCust.id, customerName = legacyCust.name,
            paymentMode = "CREDIT", totalAmount = 400.0, paidAmount = 0.0, dueAmount = 400.0,
            createdAt = Timestamp(Date(1_760_000_000_000L))
        )
        val bCash = Bill(
            id = "b_91", billNumber = "INV-91", customerId = legacyCust.id, customerName = legacyCust.name,
            paymentMode = "CASH", totalAmount = 120.0, paidAmount = 120.0, dueAmount = 0.0,
            createdAt = Timestamp(Date(1_760_010_000_000L))
        )
        val l90 = LedgerEntry(
            id = "led_90", customerId = legacyCust.id, customerName = legacyCust.name,
            entryType = "UDHAAR", amount = 400.0, paymentMode = "CREDIT", note = "Credit from INV-90",
            createdAt = Timestamp(Date(1_760_000_000_000L))
        )
        val lPay = LedgerEntry(
            id = "led_pay", customerId = legacyCust.id, customerName = legacyCust.name,
            entryType = "PAYMENT", amount = 100.0, paymentMode = "CASH", note = "Part payment",
            createdAt = Timestamp(Date(1_760_020_000_000L))
        )

        val pass1 = CustomerKhataEngine.migrateLegacyCustomerTransactions(
            existing = emptyList(),
            customers = listOf(legacyCust),
            bills = listOf(b90, bCash),
            ledger = listOf(l90, lPay),
            splitPayments = emptyList(),
            refunds = emptyList()
        )
        // Expected: OPENING(350) + b90(400 credit) + bCash(120 cash) + lPay(-100) = 4 records (l90 skipped!)
        assertEquals(4, pass1.size)
        assertEquals(650.0, CustomerKhataEngine.computeRawOutstandingFromRecords(pass1), 0.01)
        assertNotNull(pass1.firstOrNull { it.txType == "OPENING" && it.creditAmount == 350.0 })

        // Running migration a second time MUST produce the exact same records without duplication
        val pass2 = CustomerKhataEngine.migrateLegacyCustomerTransactions(
            existing = pass1,
            customers = listOf(legacyCust),
            bills = listOf(b90, bCash),
            ledger = listOf(l90, lPay),
            splitPayments = emptyList(),
            refunds = emptyList()
        )
        assertEquals(pass1.size, pass2.size)
        assertEquals(650.0, CustomerKhataEngine.computeRawOutstandingFromRecords(pass2), 0.01)
    }

    @Test
    fun `scenario 12 - prevents duplicate transaction recording when same bill or payment appears twice`() {
        val cust = testCustomer(udhaar = 250.0)
        val bill = Bill(
            id = "b_dup",
            billNumber = "INV-777",
            customerId = cust.id,
            customerName = cust.name,
            paymentMode = "CREDIT",
            totalAmount = 250.0,
            dueAmount = 250.0,
            createdAt = Timestamp(Date(1_760_000_000_000L))
        )
        val txAlreadyRecorded = CustomerKhataEngine.recordFromBill(bill)
        val duplicateBillFromFirestore = bill.copy()
        val mirrorCreditEntry = LedgerEntry(
            id = "led_dup_777",
            customerId = cust.id,
            customerName = cust.name,
            entryType = "UDHAAR",
            amount = 250.0,
            paymentMode = "CREDIT",
            note = "Credit from INV-777",
            createdAt = bill.createdAt
        )

        val migrated = CustomerKhataEngine.migrateLegacyCustomerTransactions(
            existing = listOf(txAlreadyRecorded),
            customers = listOf(cust),
            bills = listOf(duplicateBillFromFirestore),
            ledger = listOf(mirrorCreditEntry),
            splitPayments = emptyList(),
            refunds = emptyList()
        )
        assertEquals(1, migrated.size)
        assertFalse(migrated.any { it.txType == "OPENING" })
        assertEquals(250.0, CustomerKhataEngine.computeRawOutstandingFromRecords(migrated), 0.01)
    }
}
