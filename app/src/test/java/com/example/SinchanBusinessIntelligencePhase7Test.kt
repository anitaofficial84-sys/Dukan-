package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.BiActionPreviewKind
import com.example.core.BiDateRange
import com.example.core.BiEvidenceKind
import com.example.core.BiInsightCategory
import com.example.core.BiInsightStatus
import com.example.core.BiLanguage
import com.example.core.BiQueryIntent
import com.example.core.BusinessAnalysisEngine
import com.example.core.BusinessDataProvider
import com.example.core.OfflineSyncSummary
import com.example.core.SinchanIntentParser
import com.example.core.SinchanMicState
import com.example.core.SinchanQueryEngine
import com.example.core.SinchanSpeechController
import com.example.core.SinchanTtsController
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.PoLineParsed
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.RefundRecord
import com.example.data.RetailOpsSnapshot
import com.example.data.SinchanInsightHistoryStore
import com.example.data.SplitPaymentRecord
import com.example.data.StockBatch
import com.example.data.Supplier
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SinchanBusinessIntelligencePhase7Test {

    private fun istMillis(isoDateTime: String): Long {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
        return sdf.parse(isoDateTime)!!.time
    }

    private fun ts(millis: Long): Timestamp = Timestamp(Date(millis))

    private fun product(
        id: String,
        name: String,
        stockQty: Double = 10.0,
        minStock: Double = 4.0,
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
    fun `intent parser supports Hindi Devanagari Hinglish and English with date ranges`() {
        val products = listOf(product("p1", "Parle-G Biscuit"))
        val customers = listOf(Customer(id = "c1", name = "Ramesh Sharma", udhaarBalance = 500.0))
        val suppliers = listOf(Supplier(id = "s1", name = "Sharma Wholesalers", outstandingBalance = 1200.0))

        val hinglish = SinchanIntentParser.parse("Aaj meri kitni sale hui?", products, customers, suppliers)
        assertEquals(BiLanguage.HINGLISH, hinglish.detectedLanguage)
        assertEquals(BiQueryIntent.TODAY_SALES, hinglish.intent)
        assertEquals(BiDateRange.TODAY, hinglish.dateRange)

        val hindi = SinchanIntentParser.parse("आज का प्रॉफिट कितना है?", products, customers, suppliers)
        assertEquals(BiLanguage.HINDI, hindi.detectedLanguage)
        assertEquals(BiQueryIntent.PROFIT_MARGIN, hindi.intent)

        val english = SinchanIntentParser.parse("How much customer udhaar is pending?", products, customers, suppliers)
        assertEquals(BiQueryIntent.CUSTOMER_UDHAAR, english.intent)

        val compare = SinchanIntentParser.parse("Kal ke comparison mein sales kitni badhi?", products, customers, suppliers)
        assertEquals(BiQueryIntent.PERIOD_COMPARISON, compare.intent)

        val monthPerf = SinchanIntentParser.parse("Is mahine ka performance kaisa hai?", products, customers, suppliers)
        assertEquals(BiQueryIntent.PERIOD_PERFORMANCE, monthPerf.intent)
        assertEquals(BiDateRange.MONTH_30D, monthPerf.dateRange)

        val reorder = SinchanIntentParser.parse("Which products need restocking?", products, customers, suppliers)
        assertEquals(BiLanguage.ENGLISH, reorder.detectedLanguage)
        assertEquals(BiQueryIntent.REORDER_LOW_STOCK, reorder.intent)

        val problem = SinchanIntentParser.parse("Meri shop mein sabse badi problem kya hai?", products, customers, suppliers)
        assertEquals(BiQueryIntent.TOP_PROBLEM, problem.intent)
    }

    @Test
    fun `ambiguous product or vague queries return one short clarification without guessing`() {
        val products = listOf(
            product("p1", "Tata Salt 1kg"),
            product("p2", "Tata Tea 250g")
        )
        val customers = listOf(
            Customer(id = "c1", name = "Amit Verma"),
            Customer(id = "c2", name = "Amit Gupta")
        )

        val multiProd = SinchanIntentParser.parse("Tata stock kitna hai?", products, customers, emptyList())
        assertTrue(multiProd.isAmbiguous)
        assertEquals(BiQueryIntent.CLARIFICATION_NEEDED, multiProd.intent)
        assertEquals(2, multiProd.candidates.size)

        val multiCust = SinchanIntentParser.parse("Amit ka udhaar batao", products, customers, emptyList())
        assertTrue(multiCust.isAmbiguous)
        assertEquals(BiQueryIntent.CLARIFICATION_NEEDED, multiCust.intent)
        assertEquals(2, multiCust.candidates.size)

        val vague = SinchanIntentParser.parse("hello", products, customers, emptyList())
        assertEquals(BiQueryIntent.CLARIFICATION_NEEDED, vague.intent)
        assertTrue(vague.candidates.isNotEmpty())
    }

    @Test
    fun `sales collections refunds and split payments match Phase 6 dashboard totals`() {
        val nowMs = istMillis("2027-01-10 15:00:00")
        val p1 = product("p1", "Atta 5kg", purchasePrice = 180.0, sellingPrice = 220.0)
        val bills = listOf(
            Bill(
                id = "b_cash", billNumber = "B1", paymentMode = "CASH",
                totalAmount = 200.0, paidAmount = 200.0, dueAmount = 0.0,
                totalCost = 150.0, grossProfit = 50.0,
                itemsSummary = listOf(encodeBillLine(p1, 1.0, 200.0)),
                createdAt = ts(nowMs - 3600_000L)
            ),
            Bill(
                id = "b_split", billNumber = "B2", paymentMode = "SPLIT",
                totalAmount = 500.0, paidAmount = 500.0, dueAmount = 0.0,
                totalCost = 400.0, grossProfit = 100.0,
                itemsSummary = listOf(encodeBillLine(p1, 2.0, 250.0)),
                createdAt = ts(nowMs - 1800_000L)
            ),
            Bill(
                id = "b_ret", billNumber = "B3", paymentMode = "CASH", status = "RETURNED",
                totalAmount = 300.0, paidAmount = 300.0,
                createdAt = ts(nowMs - 1200_000L)
            )
        )
        val splits = listOf(
            SplitPaymentRecord(billId = "b_split", cashAmount = 200.0, upiAmount = 300.0, creditAmount = 0.0)
        )
        val refunds = listOf(
            RefundRecord(
                billId = "b_cash",
                refundAmount = 50.0,
                paymentMode = "CASH",
                note = "Damaged",
                timestampMillis = nowMs - 900_000L
            )
        )
        val ctx = BusinessDataProvider.buildContextFromRaw(
            products = listOf(p1),
            bills = bills,
            retailOps = RetailOpsSnapshot(splitPayments = splits, refundRecords = refunds),
            nowMs = nowMs
        )
        val report = BusinessAnalysisEngine.analyze(ctx)

        assertEquals(ctx.dashboardSnapshot.todaySummary.netSales, report.salesToday.totalSales, 0.01)
        assertEquals(650.0, report.salesToday.totalSales, 0.01)
        assertEquals(ctx.dashboardSnapshot.todaySummary.totalCollections, report.salesToday.totalCollections, 0.01)
        assertEquals(2, report.salesToday.billCount)

        val msg = SinchanQueryEngine.answer("Aaj kitna paisa collect hua?", ctx, report)
        assertTrue(msg.text.contains("₹"))
        assertTrue(msg.text.contains("not bank-verified", ignoreCase = true) || msg.text.contains("bank-verified", ignoreCase = true))
    }

    @Test
    fun `profit blocks missing cost data flags below cost and low margin under 5 percent`() {
        val nowMs = istMillis("2027-01-10 14:00:00")
        val pNoCost = product("p_nocost", "Loose Sugar", purchasePrice = 0.0, sellingPrice = 45.0)
        val pBelow = product("p_below", "Old Oil", purchasePrice = 120.0, sellingPrice = 100.0)
        val pLowMargin = product("p_low", "Milk Pack", purchasePrice = 97.0, sellingPrice = 100.0)

        val billsNoCost = listOf(
            Bill(
                id = "b_miss", billNumber = "B1", paymentMode = "CASH",
                totalAmount = 90.0, paidAmount = 90.0, totalCost = 0.0, grossProfit = 0.0,
                itemsSummary = listOf(encodeBillLine(pNoCost, 2.0, 45.0)),
                createdAt = ts(nowMs - 600_000L)
            )
        )
        val ctxMissing = BusinessDataProvider.buildContextFromRaw(
            products = listOf(pNoCost, pBelow, pLowMargin),
            bills = billsNoCost,
            nowMs = nowMs
        )
        val reportMissing = BusinessAnalysisEngine.analyze(ctxMissing)
        assertFalse(reportMissing.profitToday.hasReliableOverallCost)
        assertNull(reportMissing.profitToday.grossProfit)
        assertEquals(1, reportMissing.profitToday.missingCostBillCount)
        assertTrue(reportMissing.profitToday.belowCostProducts.any { it.id == "p_below" })

        val msg = SinchanQueryEngine.answer("Aaj ka profit kitna hai?", ctxMissing, reportMissing)
        assertTrue(msg.blocks.any { it.kind == BiEvidenceKind.UNAVAILABLE_DATA })
        assertTrue(reportMissing.generatedInsights.any { it.category == BiInsightCategory.MISSING_COST_DATA })
        assertTrue(reportMissing.generatedInsights.any { it.category == BiInsightCategory.BELOW_COST })

        // Low-margin (<5%) with reliable cost
        val billsLow = listOf(
            Bill(
                id = "b_low", billNumber = "B2", paymentMode = "CASH",
                totalAmount = 100.0, paidAmount = 100.0, discount = 10.0, totalCost = 97.0, grossProfit = 3.0,
                itemsSummary = listOf(encodeBillLine(pLowMargin, 1.0, 100.0)),
                createdAt = ts(nowMs - 600_000L)
            )
        )
        val ctxLow = BusinessDataProvider.buildContextFromRaw(
            products = listOf(pLowMargin),
            bills = billsLow,
            nowMs = nowMs
        )
        val reportLow = BusinessAnalysisEngine.analyze(ctxLow)
        assertTrue(reportLow.profitToday.hasReliableOverallCost)
        assertEquals(3.0, reportLow.profitToday.grossProfit ?: -1.0, 0.01)
        assertEquals(10.0, reportLow.profitToday.totalDiscountImpact, 0.01)
        assertTrue(reportLow.profitToday.lowMarginProducts.any { it.productId == "p_low" })
        assertTrue(reportLow.generatedInsights.any { it.category == BiInsightCategory.LOW_MARGIN })
    }

    @Test
    fun `inventory dead stock expiry customer loyalty supplier prices and expense spike insights work`() {
        val nowMs = istMillis("2027-01-10 12:00:00")
        val pDead = product("p_dead", "Pickle Jar", stockQty = 8.0, minStock = 2.0)
        val pExpiring = product("p_exp", "Bread Loaf", stockQty = 5.0, minStock = 1.0, expiryDate = "2027-01-18")
        val pOut = product("p_out", "Maggi Pack", stockQty = 0.0, minStock = 10.0)

        val customers = listOf(
            Customer(id = "c1", name = "Sita Devi", udhaarBalance = 850.0, loyaltyPoints = 40),
            Customer(id = "c2", name = "Mohan Lal", udhaarBalance = 0.0, loyaltyPoints = 25)
        )
        val suppliers = listOf(
            Supplier(id = "s1", name = "Metro Dist", outstandingBalance = 1500.0),
            Supplier(id = "s2", name = "Apex Foods", outstandingBalance = 0.0)
        )
        val pos = listOf(
            PurchaseOrder(
                id = "po1", poNumber = "PO1", supplierId = "s1", supplierName = "Metro Dist",
                totalAmount = 1000.0, itemsSummary = listOf("p_out|Maggi Pack|10|100.0"),
                createdAt = ts(nowMs - 5L * 86_400_000L)
            ),
            PurchaseOrder(
                id = "po2", poNumber = "PO2", supplierId = "s2", supplierName = "Apex Foods",
                totalAmount = 1200.0, itemsSummary = listOf("p_out|Maggi Pack|10|120.0"),
                createdAt = ts(nowMs - 2L * 86_400_000L)
            )
        )
        val expenses = listOf(
            Expense(id = "e1", category = "Electricity", amount = 100.0, createdAt = ts(nowMs - 2L * 86_400_000L)),
            Expense(id = "e2", category = "Transport", amount = 100.0, createdAt = ts(nowMs - 3L * 86_400_000L)),
            Expense(id = "e_today", category = "Repair", amount = 400.0, createdAt = ts(nowMs - 3_600_000L))
        )
        val bills = listOf(
            Bill(
                id = "b_old", billNumber = "B1", customerId = "c2", paymentMode = "CASH",
                totalAmount = 300.0, paidAmount = 300.0, totalCost = 200.0, grossProfit = 100.0,
                createdAt = ts(nowMs - 40L * 86_400_000L)
            ),
            Bill(
                id = "b_c1", billNumber = "B2", customerId = "c1", paymentMode = "CASH",
                totalAmount = 150.0, paidAmount = 150.0, totalCost = 100.0, grossProfit = 50.0,
                createdAt = ts(nowMs - 10L * 86_400_000L)
            ),
            Bill(
                id = "b_c1_2", billNumber = "B3", customerId = "c1", paymentMode = "CASH",
                totalAmount = 200.0, paidAmount = 200.0, totalCost = 140.0, grossProfit = 60.0,
                createdAt = ts(nowMs - 5L * 86_400_000L)
            )
        )
        val batches = listOf(
            StockBatch(productId = "p_exp", batchNo = "B9", expiryDate = "2027-01-01", qtyRemaining = 2.0)
        )
        val ledger = listOf(
            LedgerEntry(customerId = "c1", entryType = "PAYMENT", amount = 300.0, createdAt = ts(nowMs - 4L * 86_400_000L))
        )

        val ctx = BusinessDataProvider.buildContextFromRaw(
            products = listOf(pDead, pExpiring, pOut),
            bills = bills,
            customers = customers,
            ledger = ledger,
            suppliers = suppliers,
            purchaseOrders = pos,
            expenses = expenses,
            retailOps = RetailOpsSnapshot(stockBatches = batches),
            syncSummary = OfflineSyncSummary(pendingCount = 1, failedCount = 1),
            isOffline = true,
            nowMs = nowMs
        )
        val report = BusinessAnalysisEngine.analyze(ctx)

        assertTrue(report.inventory.deadStock30d.any { it.id == "p_dead" })
        assertTrue(report.inventory.expiring15d.any { it.id == "p_exp" })
        assertEquals(1, report.inventory.expiredBatches.size)
        assertEquals(1, report.customers.repeatCustomersCount)
        assertEquals(2, report.customers.loyaltyMembersCount)
        assertEquals(65, report.customers.totalLoyaltyPoints)
        assertEquals(1, report.customers.recentRepaymentsCount)
        assertEquals(1500.0, report.suppliers.totalOutstanding, 0.01)
        assertTrue(report.suppliers.priceComparisons.isNotEmpty())
        assertTrue(report.expenses.isSpikeDetected)
        assertEquals(400.0, report.expenses.categoryTotals30d["REPAIR"] ?: 0.0, 0.01)

        // Neutral customer phrasing check
        val udhaarMsg = SinchanQueryEngine.answer("Kitna customer udhaar pending hai?", ctx, report)
        assertFalse(udhaarMsg.text.contains("dishonest", ignoreCase = true))
        assertFalse(udhaarMsg.text.contains("defaulter", ignoreCase = true))
        assertTrue(ctx.freshnessLabel.contains("Offline", ignoreCase = true))

        // Every recommendation has all 6 populated fields and isSuggestionOnly == true
        assertTrue(report.recommendations.isNotEmpty())
        report.recommendations.forEach { rec ->
            assertTrue(rec.isSuggestionOnly)
            assertTrue(rec.whatIsHappening.isNotBlank())
            assertTrue(rec.whyItHappened.isNotBlank())
            assertTrue(rec.supportingRecords.isNotEmpty())
            assertTrue(rec.suggestedAction.isNotBlank())
            assertTrue(rec.riskIfIgnored.isNotBlank())
            assertNotNull(rec.confidence)
        }
    }

    @Test
    fun `action queries return confirmation previews and never auto-execute`() {
        val nowMs = istMillis("2027-01-10 12:00:00")
        val pLow = product("p_low", "Surf Excel", stockQty = 1.0, minStock = 6.0, purchasePrice = 50.0, sellingPrice = 65.0)
        val sup = Supplier(id = "s1", name = "HUL Dist")
        val ctx = BusinessDataProvider.buildContextFromRaw(
            products = listOf(pLow),
            suppliers = listOf(sup),
            nowMs = nowMs
        )
        val report = BusinessAnalysisEngine.analyze(ctx)

        val poMsg = SinchanQueryEngine.answer("Draft reorder PO", ctx, report)
        val poPreview = requireNotNull(poMsg.actionPreview)
        assertEquals(BiActionPreviewKind.DRAFT_REORDER_PO, poPreview.kind)
        assertEquals(1, poPreview.poLines.size)

        val stockMsg = SinchanQueryEngine.answer("Add 5 Surf Excel", ctx, report)
        val stockPreview = requireNotNull(stockMsg.actionPreview)
        assertEquals(BiActionPreviewKind.ADD_STOCK, stockPreview.kind)
        assertEquals(5.0, stockPreview.qty, 0.01)
    }

    @Test
    fun `insight history prevents duplicates persists dismiss and isolates accounts`() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val storeA = SinchanInsightHistoryStore(appContext, "user_phase7_a")
        val storeB = SinchanInsightHistoryStore(appContext, "user_phase7_b")
        storeA.save(com.example.data.SinchanBiPersistedState())
        storeB.save(com.example.data.SinchanBiPersistedState())

        val nowMs = istMillis("2027-01-10 12:00:00")
        val ctx = BusinessDataProvider.buildContextFromRaw(
            products = listOf(product("p_out", "Oil", stockQty = 0.0, minStock = 5.0)),
            nowMs = nowMs
        )
        val report = BusinessAnalysisEngine.analyze(ctx)
        val firstMerge = storeA.mergeProactiveInsights(report.generatedInsights)
        val countAfterFirst = firstMerge.size
        assertTrue(countAfterFirst > 0)

        // Merging same day again must not duplicate fingerprints
        val secondMerge = storeA.mergeProactiveInsights(report.generatedInsights)
        assertEquals(countAfterFirst, secondMerge.size)

        // Dismiss one and confirm re-merge does not resurrect it
        val targetFp = firstMerge.first().fingerprint
        storeA.updateInsightStatus(targetFp, BiInsightStatus.DISMISSED)
        val afterDismissMerge = storeA.mergeProactiveInsights(report.generatedInsights)
        assertEquals(BiInsightStatus.DISMISSED, afterDismissMerge.first { it.fingerprint == targetFp }.status)

        // Chat & TTS persist in A and never leak into B
        val botMsg = SinchanQueryEngine.answer("Aaj meri kitni sale hui?", ctx, report)
        storeA.appendMessages(listOf(botMsg))
        storeA.setTtsEnabled(true)

        assertTrue(storeA.load().ttsEnabled)
        assertEquals(1, storeA.load().chatMessages.size)
        assertFalse(storeB.load().ttsEnabled)
        assertTrue(storeB.load().chatMessages.isEmpty())
        assertTrue(storeB.load().insightHistory.isEmpty())
    }

    @Test
    fun `voice and tts controllers degrade gracefully when engine unavailable`() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        var reportedError = false
        val speech = SinchanSpeechController(
            context = appContext,
            onFinalTranscript = {},
            onStatusOrError = { _, isErr -> if (isErr) reportedError = true }
        )
        speech.startListening("hi-IN", handsFree = false)
        assertTrue(speech.state.value == SinchanMicState.UNAVAILABLE || speech.state.value == SinchanMicState.ERROR || reportedError)
        speech.destroy()

        val tts = SinchanTtsController(appContext)
        val spoke = tts.speak("Test summary", "en-IN")
        // On Robolectric JVM without Android TTS service, speak safely returns false without crashing
        assertFalse(spoke)
        tts.shutdown()
    }
}
