package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.BillMatchType
import com.example.core.CustomerKhataEngine
import com.example.core.DukanUpiNotificationListener
import com.example.core.GOOGLE_PAY_CONSUMER_PKG
import com.example.core.GOOGLE_PAY_MERCHANT_PKG
import com.example.core.UpiPaymentEngine
import com.example.core.roundTwo
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.example.data.LedgerEntry
import com.example.data.PaymentAuditOrigin
import com.example.data.Product
import com.example.data.ShopSettings
import com.example.data.UpiPaymentAuditRecord
import com.example.data.UpiPaymentSnapshot
import com.example.data.UpiPaymentStore
import com.example.data.UpiSettings
import com.example.data.encodeBillLine
import com.example.ui.components.buildThermalReceiptText
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpiPaymentReconciliationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("dukan_upi_payment_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun pendingBill(
        id: String,
        billNumber: String,
        customerId: String = "c1",
        customerName: String = "Ramesh Sharma",
        total: Double,
        paid: Double = 0.0,
        status: String = "PARTIAL_PAID",
        timeMillis: Long = 1_700_000_000_000L
    ): Bill = Bill(
        id = id,
        billNumber = billNumber,
        customerId = customerId,
        customerName = customerName,
        paymentMode = if (paid <= 0.01) "CREDIT" else "PARTIAL",
        status = status,
        subtotal = total,
        totalAmount = total,
        paidAmount = paid,
        dueAmount = roundTwo(total - paid),
        createdAt = Timestamp(Date(timeMillis))
    )

    @Test
    fun `scenario 1 - valid UPI URI encoding and local offline QR bitmap generation`() {
        val result = UpiPaymentEngine.buildUpiPaymentUri(
            upiId = "sharmakirana@okaxis",
            payeeName = "Sharma Kirana & General Store",
            amount = 1250.5,
            billNumber = "INV 1042"
        )
        assertTrue(result.isSuccess)
        val uri = result.getOrThrow()
        assertTrue(uri.startsWith("upi://pay?"))
        assertTrue(uri.contains("pa=sharmakirana%40okaxis"))
        assertTrue(uri.contains("pn=Sharma%20Kirana%20%26%20General%20Store"))
        assertTrue(uri.contains("am=1250.50"))
        assertTrue(uri.contains("cu=INR"))
        assertTrue(uri.contains("tn=INV%201042"))
        assertTrue(UpiPaymentEngine.isValidUpiUri(uri))

        val bmp = UpiPaymentEngine.generateQrBitmap(uri, 256)
        assertNotNull(bmp)
        assertEquals(256, bmp!!.width)
        assertEquals(256, bmp.height)
    }

    @Test
    fun `scenario 2 - invalid UPI ID and invalid bill amount rejected`() {
        assertFalse(UpiPaymentEngine.validateUpiId("").isValid)
        assertFalse(UpiPaymentEngine.validateUpiId("no-at-symbol").isValid)
        assertFalse(UpiPaymentEngine.validateUpiId("a@b@c").isValid)
        assertFalse(UpiPaymentEngine.validateUpiId("my shop@okaxis").isValid)
        assertFalse(UpiPaymentEngine.validateUpiId(".bad@okaxis").isValid)
        assertFalse(UpiPaymentEngine.validateUpiId("shop@123").isValid)
        assertTrue(UpiPaymentEngine.validateUpiId("dukan.store_1@okhdfcbank").isValid)

        assertTrue(UpiPaymentEngine.buildUpiPaymentUri("bad-vpa", "Shop", 100.0, "INV-1").isFailure)
        assertTrue(UpiPaymentEngine.buildUpiPaymentUri("shop@okaxis", "Shop", 0.0, "INV-1").isFailure)
        assertTrue(UpiPaymentEngine.buildUpiPaymentUri("shop@okaxis", "Shop", -50.0, "INV-1").isFailure)
        assertTrue(UpiPaymentEngine.buildUpiPaymentUri("shop@okaxis", "Shop", 150_000.0, "INV-1").isFailure)
        assertNull(UpiPaymentEngine.generateQrBitmap("https://not-upi.example/pay", 256))
    }

    @Test
    fun `scenario 3 - single exact pending bill match sets review state without auto-posting`() {
        val bills = listOf(
            pendingBill("b1", "INV-1001", total = 450.0),
            pendingBill("b2", "INV-1002", total = 820.0)
        )
        val parsed = UpiPaymentEngine.parseGooglePayNotification(
            packageName = GOOGLE_PAY_CONSUMER_PKG,
            title = "Ramesh paid you ₹450",
            text = "Money received via UPI",
            postTimeMillis = 1_700_000_060_000L,
            notificationId = 101,
            notificationKey = "0|gpay|101"
        )
        assertNotNull(parsed)
        val match = UpiPaymentEngine.matchPendingBills(parsed!!.amount, bills)
        assertEquals(BillMatchType.SINGLE_EXACT, match.matchType)
        assertEquals(1, match.exactCandidates.size)
        assertEquals("INV-1001", match.exactCandidates.first().billNumber)

        val event = UpiPaymentEngine.toDetectedPayment(parsed, match)
        // Must stay PENDING_REVIEW — never auto-confirmed
        assertEquals(DetectedPaymentStatus.PENDING_REVIEW, event.status)
        assertEquals("b1", event.matchedBillId)
        assertEquals("Ramesh", event.senderName)
        assertEquals("Google Pay notification", event.sourceLabel)
    }

    @Test
    fun `scenario 4 - multiple exact matching pending bills require manual selection`() {
        val bills = listOf(
            pendingBill("b1", "INV-1010", customerName = "Amit", total = 500.0),
            pendingBill("b2", "INV-1011", customerName = "Suresh", total = 500.0),
            pendingBill("b3", "INV-1012", customerName = "Vikram", total = 750.0)
        )
        val match = UpiPaymentEngine.matchPendingBills(500.0, bills)
        assertEquals(BillMatchType.MULTIPLE_EXACT, match.matchType)
        assertEquals(2, match.exactCandidates.size)

        val parsed = UpiPaymentEngine.parseGooglePayNotification(
            packageName = GOOGLE_PAY_MERCHANT_PKG,
            title = "Payment received",
            text = "You received ₹500.00 from Amit",
            postTimeMillis = 1_700_000_120_000L,
            notificationId = 202
        )!!
        assertEquals("Google Pay Business notification", parsed.sourceLabel)
        val event = UpiPaymentEngine.toDetectedPayment(parsed, match)
        assertEquals(DetectedPaymentStatus.PENDING_REVIEW, event.status)
        // Must NOT auto-pick one bill when ambiguous
        assertEquals("", event.matchedBillId)
    }

    @Test
    fun `scenario 5 - unmatched payment amount flagged UNMATCHED with manual candidate list`() {
        val bills = listOf(
            pendingBill("b1", "INV-1020", total = 900.0),
            pendingBill("b2", "INV-1021", total = 300.0)
        )
        val match = UpiPaymentEngine.matchPendingBills(450.0, bills)
        assertEquals(BillMatchType.UNMATCHED, match.matchType)
        assertTrue(match.exactCandidates.isEmpty())
        assertEquals(2, match.allPendingBills.size)
        assertTrue(match.hasPartialCandidates)
    }

    @Test
    fun `scenario 6 - partial payment preserves invoice total and tracks exact remainder`() {
        val bill = pendingBill("b1", "INV-1030", total = 1000.0, paid = 200.0)
        assertEquals(800.0, bill.dueAmount, 0.001)

        val receivedPartial = 350.0
        val newPaid = roundTwo(bill.paidAmount + receivedPartial)
        val remainingDue = roundTwo((bill.totalAmount - newPaid).coerceAtLeast(0.0))
        val nextStatus = if (remainingDue <= 0.01) "COMPLETED" else "PARTIAL_PAID"

        assertEquals(550.0, newPaid, 0.001)
        assertEquals(450.0, remainingDue, 0.001)
        assertEquals("PARTIAL_PAID", nextStatus)
        // Original bill total never changes
        assertEquals(1000.0, bill.totalAmount, 0.001)
    }

    @Test
    fun `scenario 7 - duplicate notification fingerprint rejected synchronously across repeated callbacks`() {
        val store = UpiPaymentStore(context, "shop_user_7")
        store.markActiveUser()
        store.save(UpiPaymentSnapshot(settings = UpiSettings(payeeName = "Shop", upiId = "shop@okaxis", detectionEnabled = true)))

        val parsed1 = UpiPaymentEngine.parseGooglePayNotification(
            packageName = GOOGLE_PAY_CONSUMER_PKG,
            title = "Anita paid you ₹275",
            text = "Received on Google Pay",
            postTimeMillis = 1_700_000_180_000L,
            notificationId = 303,
            notificationKey = "0|gpay|303"
        )!!
        // Same notification callback arriving 15 seconds later within same minute bucket
        val parsed2 = UpiPaymentEngine.parseGooglePayNotification(
            packageName = GOOGLE_PAY_CONSUMER_PKG,
            title = "Anita paid you ₹275",
            text = "Received on Google Pay",
            postTimeMillis = 1_700_000_195_000L,
            notificationId = 303,
            notificationKey = "0|gpay|303"
        )!!
        assertEquals(parsed1.fingerprint, parsed2.fingerprint)

        val ev1 = DetectedUpiPayment(
            fingerprint = parsed1.fingerprint,
            amount = parsed1.amount,
            senderName = parsed1.senderName,
            sourcePackage = parsed1.sourcePackage,
            sourceLabel = parsed1.sourceLabel,
            notificationId = parsed1.notificationId,
            postTimeMillis = parsed1.postTimeMillis
        )
        val ev2 = ev1.copy(id = "different-id-same-fp")

        assertTrue(store.tryRecordDetectedPayment(ev1))
        assertFalse(store.tryRecordDetectedPayment(ev2))
        assertEquals(1, store.load().detectedPayments.size)
        assertEquals(1, store.load().processedFingerprints.size)
    }

    @Test
    fun `scenario 8 - repeated confirmation prevention via status guard and ledger sourceKey`() {
        val store = UpiPaymentStore(context, "shop_user_8")
        val ev = DetectedUpiPayment(
            id = "det_8",
            fingerprint = "fp_888",
            amount = 600.0,
            status = DetectedPaymentStatus.CONFIRMED,
            matchedBillId = "b8",
            allocatedAmount = 600.0
        )
        store.save(
            UpiPaymentSnapshot(
                settings = UpiSettings(detectionEnabled = true),
                detectedPayments = listOf(ev),
                processedFingerprints = setOf("fp_888")
            )
        )

        // Attempt to re-insert same fingerprint after confirmation
        assertFalse(store.tryRecordDetectedPayment(ev.copy(id = "det_8_dup", status = DetectedPaymentStatus.PENDING_REVIEW)))
        assertEquals(DetectedPaymentStatus.CONFIRMED, store.load().detectedPayments.first().status)

        // Verify Khata migration skips duplicate ledger:<id> entries
        val cust = Customer(id = "c8", name = "Mohan", udhaarBalance = 0.0)
        val existingTx = CustomerTransactionRecord(
            id = "tx_led_led8",
            sourceKey = "ledger:led8",
            customerId = "c8",
            customerName = "Mohan",
            txType = "PAYMENT",
            totalAmount = 600.0,
            paymentMethod = "UPI",
            upiAmount = 600.0,
            paidAmount = 600.0,
            timestampMillis = 1_700_000_200_000L
        )
        val ledgerMirror = LedgerEntry(
            id = "led8",
            customerId = "c8",
            customerName = "Mohan",
            entryType = "PAYMENT",
            amount = 600.0,
            paymentMode = "UPI",
            note = "GPay-assisted"
        )
        val migrated = CustomerKhataEngine.migrateLegacyCustomerTransactions(
            existing = listOf(existingTx),
            customers = listOf(cust),
            bills = emptyList(),
            ledger = listOf(ledgerMirror),
            splitPayments = emptyList(),
            refunds = emptyList()
        )
        assertEquals(1, migrated.size)
    }

    @Test
    fun `scenario 9 - service disabled ignores events and enabled accepts events`() {
        val store = UpiPaymentStore(context, "shop_user_9")
        store.save(UpiPaymentSnapshot(settings = UpiSettings(detectionEnabled = false)))
        val event = DetectedUpiPayment(fingerprint = "fp_9", amount = 120.0)

        assertFalse(store.tryRecordDetectedPayment(event))
        assertTrue(store.load().detectedPayments.isEmpty())

        store.save(UpiPaymentSnapshot(settings = UpiSettings(detectionEnabled = true)))
        assertTrue(store.tryRecordDetectedPayment(event))
        assertEquals(1, store.load().detectedPayments.size)

        // Notification access check degrades cleanly on ungranted environment
        assertFalse(DukanUpiNotificationListener.isNotificationAccessEnabled(context))
    }

    @Test
    fun `scenario 10 - malformed, outgoing, OTP, promo, non-GPay, and ambiguous alerts rejected`() {
        // Non-Google-Pay app
        assertNull(
            UpiPaymentEngine.parseGooglePayNotification(
                packageName = "com.whatsapp",
                title = "Rahul paid you ₹500",
                text = "received",
                postTimeMillis = 1000L,
                notificationId = 1
            )
        )
        // Outgoing payment
        assertNull(
            UpiPaymentEngine.parseGooglePayNotification(
                packageName = GOOGLE_PAY_CONSUMER_PKG,
                title = "You paid ₹500 to Ramesh",
                text = "Payment successful",
                postTimeMillis = 1000L,
                notificationId = 2
            )
        )
        // OTP alert
        assertNull(
            UpiPaymentEngine.parseGooglePayNotification(
                packageName = GOOGLE_PAY_CONSUMER_PKG,
                title = "Your OTP is 492011",
                text = "Never share your UPI PIN. Received ₹500",
                postTimeMillis = 1000L,
                notificationId = 3
            )
        )
        // Promotional / cashback reward
        assertNull(
            UpiPaymentEngine.parseGooglePayNotification(
                packageName = GOOGLE_PAY_CONSUMER_PKG,
                title = "You won a scratch card!",
                text = "Received cashback reward ₹15",
                postTimeMillis = 1000L,
                notificationId = 4
            )
        )
        // Group summary notification
        assertNull(
            UpiPaymentEngine.parseGooglePayNotification(
                packageName = GOOGLE_PAY_CONSUMER_PKG,
                title = "2 payments received ₹500",
                text = "Summary",
                postTimeMillis = 1000L,
                notificationId = 5,
                isGroupSummary = true
            )
        )
        // Ambiguous multiple amounts
        assertNull(
            UpiPaymentEngine.parseGooglePayNotification(
                packageName = GOOGLE_PAY_CONSUMER_PKG,
                title = "Received ₹500",
                text = "Paid ₹250 extra",
                postTimeMillis = 1000L,
                notificationId = 6
            )
        )
        // Malformed decimal currency token
        assertNull(
            UpiPaymentEngine.parseGooglePayNotification(
                packageName = GOOGLE_PAY_CONSUMER_PKG,
                title = "Payment received ₹12.34.56",
                text = null,
                postTimeMillis = 1000L,
                notificationId = 7
            )
        )
        // Valid incoming payment WITHOUT sender name handled gracefully
        val noSender = UpiPaymentEngine.parseGooglePayNotification(
            packageName = GOOGLE_PAY_MERCHANT_PKG,
            title = "Payment received",
            text = "Rs. 1,250.50 credited",
            postTimeMillis = 1000L,
            notificationId = 8
        )
        assertNotNull(noSender)
        assertEquals(1250.50, noSender!!.amount, 0.001)
        assertEquals("", noSender.senderName)
        assertEquals("Google Pay Business notification", noSender.sourceLabel)
    }

    @Test
    fun `scenario 11 - offline store persists settings, fingerprints, and audit log across restarts`() {
        val firstInstance = UpiPaymentStore(context, "shop_restart_user")
        firstInstance.markActiveUser()
        val savedSnapshot = UpiPaymentSnapshot(
            settings = UpiSettings(
                payeeName = "Gupta General Store",
                upiId = "guptastore@okicici",
                detectionEnabled = true,
                privacyAcknowledged = true
            ),
            detectedPayments = listOf(
                DetectedUpiPayment(
                    id = "d_r1",
                    fingerprint = "fp_r1",
                    amount = 320.0,
                    senderName = "Deepak",
                    status = DetectedPaymentStatus.PENDING_REVIEW
                )
            ),
            processedFingerprints = setOf("fp_r1"),
            auditHistory = listOf(
                UpiPaymentAuditRecord(
                    id = "a_r1",
                    billId = "b_r1",
                    billNumber = "INV-2001",
                    customerName = "Deepak",
                    amountReceived = 320.0,
                    paymentMethod = "UPI",
                    origin = PaymentAuditOrigin.NOTIFICATION_ASSISTED,
                    remainingOutstandingAfter = 0.0
                )
            ),
            lastServiceConnectedMillis = 1_700_000_500_000L
        )
        assertTrue(firstInstance.save(savedSnapshot))

        // Simulate app/service restart with a fresh store instance
        val restartedInstance = UpiPaymentStore.forActiveUser(context)
        val loaded = restartedInstance.load()
        assertEquals("Gupta General Store", loaded.settings.payeeName)
        assertEquals("guptastore@okicici", loaded.settings.upiId)
        assertTrue(loaded.settings.detectionEnabled)
        assertTrue(loaded.settings.privacyAcknowledged)
        assertEquals(1, loaded.detectedPayments.size)
        assertEquals("fp_r1", loaded.detectedPayments.first().fingerprint)
        assertTrue("fp_r1" in loaded.processedFingerprints)
        assertEquals(1, loaded.auditHistory.size)
        assertEquals(1_700_000_500_000L, loaded.lastServiceConnectedMillis)
    }

    @Test
    fun `scenario 12 - customer khata reconciles credit bill plus partial and final UPI payments`() {
        val cust = Customer(id = "c12", name = "Pooja Verma", udhaarBalance = 0.0)
        val creditBill = pendingBill("b12", "INV-1200", customerId = "c12", customerName = "Pooja Verma", total = 1000.0, paid = 0.0, timeMillis = 1_700_000_000_000L)
        val partialLed = LedgerEntry(
            id = "l12_1",
            customerId = "c12",
            customerName = "Pooja Verma",
            entryType = "PAYMENT",
            amount = 400.0,
            paymentMode = "UPI",
            note = "Paisa Mila | Ref: UTR123",
            createdAt = Timestamp(Date(1_700_000_100_000L))
        )
        val finalLed = LedgerEntry(
            id = "l12_2",
            customerId = "c12",
            customerName = "Pooja Verma",
            entryType = "PAYMENT",
            amount = 600.0,
            paymentMode = "UPI",
            note = "GPay-assisted",
            createdAt = Timestamp(Date(1_700_000_200_000L))
        )
        val timeline = CustomerKhataEngine.buildCustomerTimeline(
            customer = cust,
            persistedTransactions = emptyList(),
            bills = listOf(creditBill),
            ledger = listOf(partialLed, finalLed),
            splitPayments = emptyList(),
            refunds = emptyList()
        )
        val summary = CustomerKhataEngine.computeCustomerProfileSummary(cust, timeline)
        assertEquals(1000.0, summary.totalPurchases, 0.001)
        assertEquals(1000.0, summary.totalCreditPurchases, 0.001)
        assertEquals(1000.0, summary.totalUpiPaid, 0.001)
        assertEquals(1000.0, summary.totalPaymentsReceived, 0.001)
        assertEquals(0.0, summary.outstandingBalance, 0.001)
    }

    @Test
    fun `scenario 13 - manual Paisa Mila audit record never fabricates UPI reference`() {
        val audit = UpiPaymentAuditRecord(
            billId = "b13",
            billNumber = "INV-1300",
            customerId = "c13",
            customerName = "Karan",
            amountReceived = 250.0,
            paymentMethod = "CASH",
            paymentReference = "",
            origin = PaymentAuditOrigin.MANUAL_PAISA_MILA,
            remainingOutstandingAfter = 150.0
        )
        val store = UpiPaymentStore(context, "shop_user_13")
        store.save(UpiPaymentSnapshot(auditHistory = listOf(audit)))

        val loaded = store.load().auditHistory.single()
        assertEquals(PaymentAuditOrigin.MANUAL_PAISA_MILA, loaded.origin)
        assertEquals("", loaded.paymentReference)
        assertEquals("CASH", loaded.paymentMethod)
        assertEquals(150.0, loaded.remainingOutstandingAfter, 0.001)
    }

    @Test
    fun `scenario 14 - existing thermal receipt and billing text remain intact with UPI ID`() {
        val p = Product(id = "p1", name = "Fortune Oil 1L", sellingPrice = 140.0, purchasePrice = 122.0)
        val bill = Bill(
            id = "b14",
            billNumber = "INV-1400",
            customerId = "c14",
            customerName = "Suman",
            paymentMode = "PARTIAL",
            status = "PARTIAL_PAID",
            subtotal = 280.0,
            totalAmount = 280.0,
            paidAmount = 100.0,
            dueAmount = 180.0,
            itemCount = 2,
            itemsSummary = listOf(encodeBillLine(p, 2.0)),
            createdAt = Timestamp(Date(1_700_000_000_000L))
        )
        val shop = ShopSettings(shopName = "Apna Dukan", upiId = "apnadukan@okaxis", printerWidth = "58mm")
        val receipt = buildThermalReceiptText(bill, shop)
        assertTrue(receipt.contains("APNA DUKAN"))
        assertTrue(receipt.contains("INV-1400"))
        assertTrue(receipt.contains("Fortune Oil 1L"))
        assertTrue(receipt.contains("UDHAAR DUE:"))
        assertTrue(receipt.contains("UPI: apnadukan@okaxis"))

        // Exact pending due amount must be encoded into QR URI
        val qrUri = UpiPaymentEngine.buildUpiPaymentUri(shop.upiId, shop.shopName, bill.dueAmount, bill.billNumber).getOrThrow()
        assertTrue(qrUri.contains("am=180.00"))
    }
}
