package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.BiActionTarget
import com.example.core.BiDateRange
import com.example.core.BiQueryIntent
import com.example.core.BusinessAnalysisEngine
import com.example.core.BusinessDataProvider
import com.example.core.CustomerConfidence
import com.example.core.CustomerIntelDateRange
import com.example.core.CustomerIntelPreferences
import com.example.core.CustomerIntelligenceEngine
import com.example.core.CustomerOfferCategory
import com.example.core.CustomerSegment
import com.example.core.LoyaltyEngine
import com.example.core.OfflineSyncSummary
import com.example.core.SinchanIntentParser
import com.example.core.SinchanQueryEngine
import com.example.core.istStartOfDayMillis
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.CustomerIntelPreferencesStore
import com.example.data.CustomerTransactionRecord
import com.example.data.LedgerEntry
import com.example.data.LoyaltyEvent
import com.example.data.LoyaltySettings
import com.example.data.Product
import com.example.data.RefundRecord
import com.example.data.RetailOpsSnapshot
import com.example.data.SplitPaymentRecord
import com.example.data.UpiPaymentSnapshot
import com.example.data.encodeBillLine
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CustomerRelationshipIntelligencePhase9Test {

    private val ist = TimeZone.getTimeZone("Asia/Kolkata")
    private val oneDayMs = 86_400_000L

    private val baseNowMs: Long = Calendar.getInstance(ist).apply {
        set(2026, Calendar.MAY, 10, 14, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun daysAgoTs(daysAgo: Int, hour: Int = 11): Timestamp =
        Timestamp(Date(istStartOfDayMillis(baseNowMs - daysAgo * oneDayMs) + hour * 3_600_000L))

    private fun prod(
        id: String,
        name: String,
        category: String = "Grocery",
        cost: Double = 80.0,
        price: Double = 100.0
    ) = Product(id = id, name = name, category = category, purchasePrice = cost, sellingPrice = price)

    private fun cust(
        id: String,
        name: String,
        phone: String = "9876543210",
        udhaar: Double = 0.0,
        points: Int = 0,
        createdDaysAgo: Int = 90
    ) = Customer(
        id = id,
        name = name,
        phone = phone,
        udhaarBalance = udhaar,
        loyaltyPoints = points,
        createdAt = daysAgoTs(createdDaysAgo)
    )

    private fun bill(
        id: String,
        num: String,
        c: Customer,
        daysAgo: Int,
        items: List<Pair<Product, Double>>,
        paymentMode: String = "CASH",
        status: String = "COMPLETED",
        paidOverride: Double? = null,
        dueOverride: Double? = null,
        totalCostOverride: Double? = null
    ): Bill {
        val total = items.sumOf { (p, q) -> p.sellingPrice * q }
        val cost = totalCostOverride ?: items.sumOf { (p, q) -> p.purchasePrice * q }
        val due = dueOverride ?: if (paymentMode == "CREDIT") total else 0.0
        val paid = paidOverride ?: (total - due)
        return Bill(
            id = id,
            billNumber = num,
            customerId = c.id,
            customerName = c.name,
            paymentMode = paymentMode,
            status = status,
            subtotal = total,
            totalAmount = total,
            paidAmount = paid,
            dueAmount = due,
            totalCost = cost,
            itemsSummary = items.map { (p, q) -> encodeBillLine(p, q) },
            createdAt = daysAgoTs(daysAgo)
        )
    }

    @Test
    fun `customer purchase aggregation deduplicates bills and excludes cancelled and returned`() {
        val c = cust("c1", "Ramesh")
        val p = prod("p1", "Atta 5kg")
        val bills = listOf(
            bill("b1", "INV-1", c, 2, listOf(p to 2.0)),
            bill("b1", "INV-1", c, 2, listOf(p to 2.0)), // duplicate id
            bill("b2", "INV-1", c, 2, listOf(p to 2.0)), // duplicate signature
            bill("b3", "INV-3", c, 3, listOf(p to 1.0), status = "CANCELLED"),
            bill("b4", "INV-4", c, 4, listOf(p to 1.0), status = "RETURNED"),
            bill("b5", "INV-5", c, 5, listOf(p to 3.0))
        )
        val refunds = listOf(
            RefundRecord(id = "r1", billId = "b4", billNumber = "INV-4", customerId = c.id, refundAmount = 100.0, timestampMillis = baseNowMs - 3 * oneDayMs)
        )
        val rep = CustomerIntelligenceEngine.analyze(
            customers = listOf(c),
            bills = bills,
            products = listOf(p),
            retailOps = RetailOpsSnapshot(refundRecords = refunds),
            dateRange = CustomerIntelDateRange.LAST_30D,
            nowMs = baseNowMs
        )
        val prof = rep.profiles.single()
        assertEquals(2, rep.duplicateBillsSkipped)
        assertEquals(1, rep.cancelledBillsExcluded)
        assertEquals(2, prof.periodCompletedBills)
        assertEquals(500.0, prof.periodPurchaseValue, 0.001)
        assertEquals(100.0, prof.payments.refundTotal, 0.001)
        assertEquals(1, prof.payments.cancelledBillCount)
        assertEquals(1, prof.payments.returnedBillCount)
    }

    @Test
    fun `split payments reconcile cleanly and old balance repayments never count as sales`() {
        val c = cust("c1", "Suresh", udhaar = 300.0)
        val p = prod("p1", "Oil 1L", price = 500.0, cost = 420.0)
        val b = bill("b1", "INV-50", c, 1, listOf(p to 1.0), paymentMode = "SPLIT", paidOverride = 300.0, dueOverride = 200.0)
        val split = SplitPaymentRecord(
            billId = "b1",
            billNumber = "INV-50",
            customerId = c.id,
            cashAmount = 100.0,
            upiAmount = 200.0,
            creditAmount = 200.0,
            timestampMillis = baseNowMs - oneDayMs
        )
        val oldRepayment = LedgerEntry(
            id = "le1",
            customerId = c.id,
            customerName = c.name,
            entryType = "PAYMENT",
            amount = 400.0,
            paymentMode = "UPI",
            createdAt = daysAgoTs(2)
        )
        val txPaymentMirror = CustomerTransactionRecord(
            id = "tx1",
            customerId = c.id,
            txType = "PAYMENT",
            paidAmount = 400.0,
            timestampMillis = oldRepayment.createdAt!!.toDate().time
        )

        val rep = CustomerIntelligenceEngine.analyze(
            customers = listOf(c),
            bills = listOf(b),
            products = listOf(p),
            ledger = listOf(oldRepayment),
            retailOps = RetailOpsSnapshot(splitPayments = listOf(split), customerTransactions = listOf(txPaymentMirror)),
            nowMs = baseNowMs
        )
        val prof = rep.profiles.single()
        assertEquals(1, rep.splitBillsReconciled)
        assertEquals(500.0, prof.periodPurchaseValue, 0.001)
        assertEquals(100.0, prof.payments.cashPaid, 0.001)
        assertEquals(200.0, prof.payments.upiPaid, 0.001)
        assertEquals(200.0, prof.payments.creditSales, 0.001)
        assertEquals(400.0, prof.payments.oldBalancePayments, 0.001)
        assertEquals(400.0, rep.oldBalancePaymentsExcludedFromSales, 0.001)
    }

    @Test
    fun `segmentation guards against labeling single-bill or new customers inactive or regular`() {
        val cNew = cust("c_new", "New Buyer", createdDaysAgo = 10)
        val cOneOld = cust("c_one", "One Visit Old", createdDaysAgo = 120)
        val cRegular = cust("c_reg", "Regular Buyer", points = 40, createdDaysAgo = 90)
        val cInactive = cust("c_ina", "Inactive Buyer", createdDaysAgo = 150)
        val p = prod("p1", "Milk", price = 100.0)

        val bills = listOf(
            bill("bn1", "BN-1", cNew, 5, listOf(p to 1.0)),
            bill("bo1", "BO-1", cOneOld, 90, listOf(p to 1.0)),
            // Regular + Frequent + Loyalty + High Activity
            bill("br1", "BR-1", cRegular, 2, listOf(p to 10.0)),
            bill("br2", "BR-2", cRegular, 12, listOf(p to 10.0)),
            bill("br3", "BR-3", cRegular, 22, listOf(p to 10.0)),
            bill("br4", "BR-4", cRegular, 32, listOf(p to 10.0)),
            bill("br5", "BR-5", cRegular, 42, listOf(p to 10.0)),
            bill("br6", "BR-6", cRegular, 52, listOf(p to 10.0)),
            // Inactive (≥2 bills, ≥30d history, ≥60d idle)
            bill("bi1", "BI-1", cInactive, 120, listOf(p to 2.0)),
            bill("bi2", "BI-2", cInactive, 75, listOf(p to 2.0))
        )

        val rep = CustomerIntelligenceEngine.analyze(
            customers = listOf(cNew, cOneOld, cRegular, cInactive),
            bills = bills,
            products = listOf(p),
            prefs = CustomerIntelPreferences(highActivityMinSpend90d = 5000.0),
            nowMs = baseNowMs
        )

        val pNew = rep.profiles.first { it.customer.id == "c_new" }
        val pOne = rep.profiles.first { it.customer.id == "c_one" }
        val pReg = rep.profiles.first { it.customer.id == "c_reg" }
        val pIna = rep.profiles.first { it.customer.id == "c_ina" }

        assertTrue(pNew.segments.any { it.segment == CustomerSegment.NEW_CUSTOMER })
        assertFalse(pNew.segments.any { it.segment == CustomerSegment.INACTIVE_CUSTOMER })
        assertFalse("Single isolated bill must not be marked inactive", pOne.segments.any { it.segment == CustomerSegment.INACTIVE_CUSTOMER })
        assertFalse("Single isolated bill must not be marked regular", pOne.segments.any { it.segment == CustomerSegment.REGULAR_CUSTOMER })

        assertTrue(pReg.segments.any { it.segment == CustomerSegment.REGULAR_CUSTOMER })
        assertTrue(pReg.segments.any { it.segment == CustomerSegment.FREQUENT_CUSTOMER })
        assertTrue(pReg.segments.any { it.segment == CustomerSegment.HIGH_PURCHASE_ACTIVITY })
        assertTrue(pReg.segments.any { it.segment == CustomerSegment.LOYALTY_MEMBER })

        assertTrue(pIna.segments.any { it.segment == CustomerSegment.INACTIVE_CUSTOMER })
        assertTrue(rep.offerSuggestions.any { it.customerId == "c_ina" && it.category == CustomerOfferCategory.INACTIVE_FOLLOW_UP })
    }

    @Test
    fun `at-risk retention detection flags stretched interval and never claims cause`() {
        val c = cust("c_risk", "Amit", createdDaysAgo = 90)
        val p = prod("p1", "Tea 250g", price = 150.0)
        // Typically buys every 10 days; last bought 28 days ago (2.8x typical interval)
        val bills = listOf(
            bill("b1", "B-1", c, 58, listOf(p to 2.0)),
            bill("b2", "B-2", c, 48, listOf(p to 2.0)),
            bill("b3", "B-3", c, 38, listOf(p to 2.0)),
            bill("b4", "B-4", c, 28, listOf(p to 2.0))
        )

        val rep = CustomerIntelligenceEngine.analyze(
            customers = listOf(c),
            bills = bills,
            products = listOf(p),
            nowMs = baseNowMs
        )
        val prof = rep.profiles.single()
        assertTrue(prof.retention.isFlagged)
        assertTrue(prof.segments.any { it.segment == CustomerSegment.AT_RISK_CUSTOMER })
        assertTrue(prof.retention.disclaimer.contains("cannot know why", ignoreCase = true))
        assertTrue(prof.retention.suggestedFollowUp.contains("manual", ignoreCase = true))
    }

    @Test
    fun `product preferences combos and repeat reminders derived from actual bills`() {
        val c = cust("c1", "Priya", createdDaysAgo = 60)
        val pTea = prod("p_tea", "Tata Tea", category = "Beverages")
        val pSugar = prod("p_sug", "Sugar 1kg", category = "Staples")
        // Bought Tea + Sugar every 15 days; last bought 15 days ago -> reminder due!
        val bills = listOf(
            bill("b1", "B-1", c, 45, listOf(pTea to 1.0, pSugar to 1.0)),
            bill("b2", "B-2", c, 30, listOf(pTea to 1.0, pSugar to 1.0)),
            bill("b3", "B-3", c, 15, listOf(pTea to 1.0, pSugar to 1.0))
        )
        val rep = CustomerIntelligenceEngine.analyze(
            customers = listOf(c),
            bills = bills,
            products = listOf(pTea, pSugar),
            nowMs = baseNowMs
        )
        val prof = rep.profiles.single()
        assertEquals(2, prof.topProducts.size)
        assertTrue(prof.productCombos.any { it.coOccurrenceBills == 3 })
        assertTrue(prof.repeatRemindersDue.isNotEmpty())
        assertTrue(rep.offerSuggestions.any { it.category == CustomerOfferCategory.REPEAT_PURCHASE_REMINDER && it.requiresApproval })
    }

    @Test
    fun `customer lifetime value separates historical margin from future estimate and handles missing cost`() {
        val cCost = cust("c_cost", "With Cost", createdDaysAgo = 60)
        val cNoCost = cust("c_nocost", "No Cost", createdDaysAgo = 60)
        val pCost = prod("p1", "Soap", cost = 70.0, price = 100.0)
        val pNoCost = prod("p2", "Loose Item", cost = 0.0, price = 100.0)

        val bills = listOf(
            bill("bc1", "BC-1", cCost, 40, listOf(pCost to 2.0)),
            bill("bc2", "BC-2", cCost, 25, listOf(pCost to 2.0)),
            bill("bc3", "BC-3", cCost, 10, listOf(pCost to 2.0)),
            bill("bn1", "BN-1", cNoCost, 10, listOf(pNoCost to 2.0), totalCostOverride = 0.0)
        )

        val rep = CustomerIntelligenceEngine.analyze(
            customers = listOf(cCost, cNoCost),
            bills = bills,
            products = listOf(pCost, pNoCost),
            nowMs = baseNowMs
        )

        val vCost = rep.profiles.first { it.customer.id == "c_cost" }.value
        assertEquals(600.0, vCost.historicalCompletedValue, 0.001)
        assertTrue(vCost.hasReliableCost)
        assertEquals(180.0, vCost.historicalContributionMargin ?: 0.0, 0.001)
        assertNotNull(vCost.estimatedFuture90dValue)
        assertTrue(vCost.isEstimate)

        val vNoCost = rep.profiles.first { it.customer.id == "c_nocost" }.value
        assertEquals(200.0, vNoCost.historicalCompletedValue, 0.001)
        assertFalse(vNoCost.hasReliableCost)
        assertNull(vNoCost.historicalContributionMargin)
        assertNull(vNoCost.estimatedFuture90dValue)
        assertEquals(CustomerConfidence.INSUFFICIENT, vNoCost.futureConfidence)
        assertTrue(vNoCost.limitations.contains("cost missing", ignoreCase = true))
    }

    @Test
    fun `loyalty integration detects duplicate events and prevents duplicate checkout issuance`() {
        val c = cust("c1", "Kiran", points = 50, createdDaysAgo = 60)
        val p = prod("p1", "Rice", price = 500.0)
        val b = bill("b1", "INV-L1", c, 2, listOf(p to 1.0))
        val settings = LoyaltySettings(enabled = true, earnPointsPer100Rs = 2, pointValueInRupees = 1.0)

        val firstEvents = LoyaltyEngine.buildCheckoutEvents(c, b, 0, settings, emptyList(), nowMillis = baseNowMs)
        assertEquals(1, firstEvents.size)
        val retryEvents = LoyaltyEngine.buildCheckoutEvents(c, b, 0, settings, firstEvents, nowMillis = baseNowMs)
        assertTrue("Duplicate earn event must be prevented", retryEvents.isEmpty())

        // Simulate duplicate event in history -> Phase 9 flags it cleanly without mutating history
        val dupEvent = firstEvents.single().copy(id = "dup_id_2")
        val rep = CustomerIntelligenceEngine.analyze(
            customers = listOf(c),
            bills = listOf(b),
            products = listOf(p),
            retailOps = RetailOpsSnapshot(loyaltyEvents = firstEvents + dupEvent, loyaltySettings = settings),
            nowMs = baseNowMs
        )
        val prof = rep.profiles.single()
        assertEquals(1, prof.loyalty.duplicateEventsDetected)
        assertTrue(prof.loyalty.rewardEligible)
        assertEquals(1, rep.loyaltyOverview.duplicateEventsPreventedOrDetected)
        assertTrue(rep.offerSuggestions.any { it.category == CustomerOfferCategory.LOYALTY_REWARD_REMINDER })
    }

    @Test
    fun `preferences store isolates thresholds per user account`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val storeA = CustomerIntelPreferencesStore(ctx, "shop_a")
        val storeB = CustomerIntelPreferencesStore(ctx, "shop_b")
        storeA.reset()
        storeB.reset()

        storeA.save(CustomerIntelPreferences(regularMinBills90d = 5, inactiveDaysThreshold = 45))
        storeB.save(CustomerIntelPreferences(regularMinBills90d = 2, inactiveDaysThreshold = 90))

        assertEquals(5, storeA.load().regularMinBills90d)
        assertEquals(45, storeA.load().inactiveDaysThreshold)
        assertEquals(2, storeB.load().regularMinBills90d)
        assertEquals(90, storeB.load().inactiveDaysThreshold)
    }

    @Test
    fun `offline freshness and sinchan BI answer all phase 9 customer questions`() {
        val cReg = cust("c1", "Ramesh", points = 30, createdDaysAgo = 60)
        val cNew = cust("c2", "Neha", createdDaysAgo = 5)
        val cIna = cust("c3", "Mohan", createdDaysAgo = 120)
        val p = prod("p1", "Parle-G", price = 50.0)
        val bills = listOf(
            bill("b1", "B-1", cReg, 2, listOf(p to 4.0)),
            bill("b2", "B-2", cReg, 12, listOf(p to 4.0)),
            bill("b3", "B-3", cReg, 22, listOf(p to 4.0)),
            bill("bn1", "BN-1", cNew, 2, listOf(p to 1.0)),
            bill("bi1", "BI-1", cIna, 100, listOf(p to 2.0)),
            bill("bi2", "BI-2", cIna, 70, listOf(p to 2.0))
        )

        val ctx = BusinessDataProvider.buildContext(
            products = listOf(p),
            bills = bills,
            customers = listOf(cReg, cNew, cIna),
            ledger = emptyList(),
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = emptyList(),
            retailOps = RetailOpsSnapshot(),
            upiOps = UpiPaymentSnapshot(),
            syncSummary = OfflineSyncSummary(pendingCount = 1),
            isOffline = true,
            nowMs = baseNowMs
        )
        val report = BusinessAnalysisEngine.analyze(ctx)
        assertTrue(report.customerIntelligence.isOffline)
        assertTrue(report.customerIntelligence.freshnessLabel.contains("Offline", ignoreCase = true))

        val cases = listOf(
            "Mere regular customers kaun hain?" to BiQueryIntent.CUSTOMER_REGULAR,
            "Kaunse customers kaafi din se nahi aaye?" to BiQueryIntent.CUSTOMER_INACTIVE_LONG,
            "Mere repeat customers kaun hain?" to BiQueryIntent.CUSTOMER_REPEAT,
            "Kis customer ko kaunse products pasand hain?" to BiQueryIntent.CUSTOMER_PREFERENCES,
            "Is month kitne naye customers aaye?" to BiQueryIntent.CUSTOMER_NEW_THIS_MONTH,
            "Kis customer ki buying frequency kam hui?" to BiQueryIntent.CUSTOMER_DECLINING_FREQ,
            "Kin customers ko follow-up karna chahiye?" to BiQueryIntent.CUSTOMER_FOLLOW_UP
        )

        for ((q, expected) in cases) {
            val parsed = SinchanIntentParser.parse(q, ctx.products, ctx.customers, ctx.suppliers)
            assertEquals("Wrong intent for '$q'", expected, parsed.intent)
            val ans = SinchanQueryEngine.answer(q, ctx, report, BiDateRange.MONTH_30D)
            assertTrue("Expected text for '$q'", ans.text.isNotBlank())
            assertTrue("Expected 4 structured blocks for '$q'", ans.blocks.size >= 4)
            assertTrue("Expected link to CUSTOMER_INTELLIGENCE for '$q'", ans.links.any { it.target == BiActionTarget.CUSTOMER_INTELLIGENCE })
        }
    }
}
