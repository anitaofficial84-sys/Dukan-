package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.BiActionPreviewKind
import com.example.core.BiActionTarget
import com.example.core.BiDateRange
import com.example.core.BiQueryIntent
import com.example.core.BusinessAnalysisEngine
import com.example.core.BusinessDataProvider
import com.example.core.DemandTrendStatus
import com.example.core.ForecastConfidence
import com.example.core.ForecastMethod
import com.example.core.InventoryDemandEngine
import com.example.core.InventoryIntelPreferences
import com.example.core.OfflineSyncSummary
import com.example.core.SeasonalPatternKind
import com.example.core.SinchanIntentParser
import com.example.core.SinchanQueryEngine
import com.example.core.istDateIso
import com.example.core.istStartOfDayMillis
import com.example.data.Bill
import com.example.data.InventoryIntelPreferencesStore
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.RetailOpsSnapshot
import com.example.data.StockBatch
import com.example.data.StockMovement
import com.example.data.StockMovementType
import com.example.data.Supplier
import com.example.data.UpiPaymentSnapshot
import com.example.data.encodeBillLine
import com.example.data.encodePoLine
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
class InventoryDemandIntelligencePhase8Test {

    private val ist = TimeZone.getTimeZone("Asia/Kolkata")
    private val oneDayMs = 86_400_000L

    private val baseNowMs: Long = Calendar.getInstance(ist).apply {
        set(2026, Calendar.APRIL, 15, 14, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun daysAgoTs(daysAgo: Int, hour: Int = 12): Timestamp {
        val ms = istStartOfDayMillis(baseNowMs - daysAgo * oneDayMs) + hour * 3_600_000L
        return Timestamp(Date(ms))
    }

    private fun daysAheadIso(daysAhead: Int): String =
        istDateIso(baseNowMs + daysAhead * oneDayMs)

    private fun product(
        id: String,
        name: String,
        stockQty: Double = 20.0,
        minStock: Double = 5.0,
        damagedQty: Double = 0.0,
        purchasePrice: Double = 50.0,
        sellingPrice: Double = 60.0,
        unit: String = "pcs",
        variant: String = "Standard",
        expiryDate: String = "",
        supplierId: String = "s1",
        supplierName: String = "Alpha Traders",
        createdDaysAgo: Int = 45
    ) = Product(
        id = id,
        name = name,
        unit = unit,
        variant = variant,
        purchasePrice = purchasePrice,
        sellingPrice = sellingPrice,
        stockQty = stockQty,
        minStock = minStock,
        damagedQty = damagedQty,
        expiryDate = expiryDate,
        supplierId = supplierId,
        supplierName = supplierName,
        createdAt = daysAgoTs(createdDaysAgo)
    )

    private fun bill(
        id: String,
        billNumber: String,
        daysAgo: Int,
        product: Product,
        qty: Double,
        status: String = "COMPLETED"
    ): Bill = Bill(
        id = id,
        billNumber = billNumber,
        itemsSummary = listOf(encodeBillLine(product, qty)),
        totalAmount = product.sellingPrice * qty,
        paidAmount = product.sellingPrice * qty,
        dueAmount = 0.0,
        paymentMode = "CASH",
        status = status,
        createdAt = daysAgoTs(daysAgo)
    )

    @Test
    fun `demand aggregation handles duplicate bills and cancelled or returned bills`() {
        val p = product("p1", "Tata Salt 1kg", stockQty = 50.0)
        val bills = listOf(
            bill("b1", "INV-001", 1, p, 4.0),
            bill("b1", "INV-001", 1, p, 4.0), // exact duplicate id
            bill("b2", "INV-001", 1, p, 4.0), // duplicate signature (same number + total + day)
            bill("b3", "INV-003", 2, p, 5.0, status = "CANCELLED"),
            bill("b4", "INV-004", 3, p, 3.0, status = "RETURNED"),
            bill("b5", "INV-005", 4, p, 6.0)
        )

        val report = InventoryDemandEngine.analyze(
            products = listOf(p),
            bills = bills,
            nowMs = baseNowMs
        )

        val metrics = report.demandMetrics.single()
        assertEquals(2, report.duplicateBillsSkipped)
        assertEquals(2, report.cancelledBillsExcluded)
        assertEquals(10.0, metrics.units7d, 0.001)
        assertEquals(10.0, metrics.units30d, 0.001)
        assertEquals(10.0, metrics.units90d, 0.001)
    }

    @Test
    fun `partial return movements subtract from net demand`() {
        val p = product("p1", "Amul Milk 500ml", stockQty = 30.0)
        val bills = listOf(
            bill("b1", "INV-10", 1, p, 10.0),
            bill("b2", "INV-11", 5, p, 10.0)
        )
        val ops = RetailOpsSnapshot(
            stockMovements = listOf(
                StockMovement(
                    id = "m1",
                    productId = "p1",
                    productName = p.name,
                    type = StockMovementType.RETURN,
                    qtyDelta = 3.0,
                    previousStock = 20.0,
                    newStock = 23.0,
                    timestampMillis = baseNowMs - 2 * oneDayMs
                )
            )
        )

        val report = InventoryDemandEngine.analyze(
            products = listOf(p),
            bills = bills,
            retailOps = ops,
            nowMs = baseNowMs
        )

        val metrics = report.demandMetrics.single()
        assertEquals(3.0, metrics.unitsReturned30d, 0.001)
        assertEquals(17.0, metrics.units30d, 0.001)
    }

    @Test
    fun `zero stock period is marked paused instead of zero demand`() {
        val p = product("p1", "Maggi Pack", stockQty = 0.0, minStock = 5.0)
        val bills = (10..20).map { d -> bill("b_$d", "INV-$d", d, p, 4.0) }
        val stockoutMovements = listOf(
            StockMovement(
                id = "m_out",
                productId = "p1",
                productName = p.name,
                type = StockMovementType.SALE,
                qtyDelta = -4.0,
                previousStock = 4.0,
                newStock = 0.0,
                timestampMillis = baseNowMs - 9 * oneDayMs
            )
        )

        val report = InventoryDemandEngine.analyze(
            products = listOf(p),
            bills = bills,
            retailOps = RetailOpsSnapshot(stockMovements = stockoutMovements),
            nowMs = baseNowMs
        )

        val metrics = report.demandMetrics.single()
        assertEquals(DemandTrendStatus.ZERO_STOCK_PAUSED, metrics.trendStatus)
        assertTrue("Expected zero-stock days detected > 0", metrics.zeroStockDaysDetected > 0)
        assertTrue("Adjusted avgDailyDemand should stay positive", metrics.avgDailyDemand > 1.0)
        assertFalse("Zero-stock paused product must not be flagged declining", report.decliningDemand.any { it.product.id == "p1" })
    }

    @Test
    fun `new product with insufficient history shows exact insufficient message`() {
        val p = product("p_new", "New Masala", stockQty = 15.0, createdDaysAgo = 2)
        val bills = listOf(bill("b1", "INV-1", 1, p, 2.0))

        val report = InventoryDemandEngine.analyze(
            products = listOf(p),
            bills = bills,
            nowMs = baseNowMs
        )

        val fc = report.forecasts.single().forecast7d
        assertFalse(fc.isReliable)
        assertNull(fc.predictedDemand)
        assertEquals(ForecastMethod.INSUFFICIENT_DATA, fc.method)
        assertEquals(ForecastConfidence.INSUFFICIENT, fc.confidence)
        assertTrue(fc.limitations.contains("Not enough historical data for a reliable forecast."))
        assertEquals(1, report.insufficientDataWarnings.size)
    }

    @Test
    fun `forecast engine selects SMA WMA and SES or DOW based on history length`() {
        val pSma = product("p_sma", "SMA Item", createdDaysAgo = 8)
        val pWma = product("p_wma", "WMA Item", createdDaysAgo = 18)
        val pSes = product("p_ses", "SES Item", createdDaysAgo = 35)

        val bills = buildList {
            for (d in 1..7) add(bill("s_$d", "S-$d", d, pSma, 2.0))
            for (d in 1..17) add(bill("w_$d", "W-$d", d, pWma, 3.0))
            for (d in 1..32) add(bill("e_$d", "E-$d", d, pSes, 4.0))
        }

        val report = InventoryDemandEngine.analyze(
            products = listOf(pSma, pWma, pSes),
            bills = bills,
            nowMs = baseNowMs
        )

        val fSma = report.forecasts.first { it.product.id == "p_sma" }
        val fWma = report.forecasts.first { it.product.id == "p_wma" }
        val fSes = report.forecasts.first { it.product.id == "p_ses" }

        assertEquals(ForecastMethod.SIMPLE_MOVING_AVERAGE, fSma.forecast7d.method)
        assertTrue(fSma.forecast7d.isReliable)
        assertFalse(fSma.forecast7d.isGuaranteed)
        assertNotNull(fSma.forecast7d.predictedDemand)
        assertNotNull(fSma.forecast14d.predictedDemand)
        assertNotNull(fSma.forecast30d.predictedDemand)

        assertEquals(ForecastMethod.WEIGHTED_MOVING_AVERAGE, fWma.forecast7d.method)
        assertTrue(fWma.forecast7d.isReliable)

        assertTrue(
            fSes.forecast7d.method == ForecastMethod.EXPONENTIAL_SMOOTHING ||
                fSes.forecast7d.method == ForecastMethod.DOW_ADJUSTED_SMOOTHING
        )
        assertTrue(fSes.forecast7d.isReliable)
        assertEquals(ForecastConfidence.HIGH, fSes.forecast7d.confidence)
    }

    @Test
    fun `smart reorder excludes expired and damaged stock and rounds to pack size`() {
        val p = product(
            id = "p_pack",
            name = "Biscuit Pack of 12",
            stockQty = 10.0,
            damagedQty = 2.0,
            purchasePrice = 10.0,
            sellingPrice = 15.0,
            createdDaysAgo = 35
        )
        val bills = (1..28).map { d -> bill("b_$d", "B-$d", d, p, 3.0) }
        val ops = RetailOpsSnapshot(
            stockBatches = listOf(
                StockBatch(id = "bt_exp", productId = "p_pack", batchNo = "B1", expiryDate = daysAheadIso(-2), qtyRemaining = 4.0),
                StockBatch(id = "bt_ok", productId = "p_pack", batchNo = "B2", expiryDate = daysAheadIso(60), qtyRemaining = 6.0)
            )
        )

        val report = InventoryDemandEngine.analyze(
            products = listOf(p),
            bills = bills,
            retailOps = ops,
            prefs = InventoryIntelPreferences(defaultLeadTimeDays = 2, reviewPeriodDays = 7),
            nowMs = baseNowMs
        )

        val plan = report.reorderPlans.single()
        assertEquals(4.0, plan.expiredStockExcluded, 0.001)
        assertEquals(2.0, plan.damagedStockExcluded, 0.001)
        assertEquals(4.0, plan.usableStock, 0.001) // 10 - 4 expired - 2 damaged
        assertEquals(12.0, plan.packSize, 0.001)
        assertTrue(plan.recommendedQty > 0.0)
        assertEquals(0.0, plan.recommendedQty % 12.0, 0.001)
        assertFalse(plan.isBlockedByPendingPo)
    }

    @Test
    fun `pending PO coverage blocks duplicate reorder while cancelled PO is ignored`() {
        val p = product("p1", "Cooking Oil 1L", stockQty = 2.0, createdDaysAgo = 30)
        val bills = (1..20).map { d -> bill("b_$d", "B-$d", d, p, 2.0) }

        val pendingPo = PurchaseOrder(
            id = "po_open",
            poNumber = "PO-101",
            supplierId = "s1",
            supplierName = "Alpha Traders",
            status = "ORDERED",
            itemsSummary = listOf(encodePoLine("p1", p.name, 50.0, 120.0)),
            createdAt = daysAgoTs(1)
        )
        val cancelledPo = PurchaseOrder(
            id = "po_cancel",
            poNumber = "PO-102",
            supplierId = "s1",
            supplierName = "Alpha Traders",
            status = "CANCELLED",
            itemsSummary = listOf(encodePoLine("p1", p.name, 100.0, 110.0)),
            createdAt = daysAgoTs(1)
        )

        val reportBlocked = InventoryDemandEngine.analyze(
            products = listOf(p),
            bills = bills,
            purchaseOrders = listOf(pendingPo),
            nowMs = baseNowMs
        )
        val planBlocked = reportBlocked.reorderPlans.single()
        assertTrue(planBlocked.isBlockedByPendingPo)
        assertEquals(0.0, planBlocked.recommendedQty, 0.001)
        assertEquals(listOf("PO-101"), planBlocked.pendingPoNumbers)

        val reportCancelled = InventoryDemandEngine.analyze(
            products = listOf(p),
            bills = bills,
            purchaseOrders = listOf(cancelledPo),
            nowMs = baseNowMs
        )
        val planCancelled = reportCancelled.reorderPlans.single()
        assertFalse(planCancelled.isBlockedByPendingPo)
        assertEquals(0.0, planCancelled.incomingPendingPoQty, 0.001)
        assertTrue(planCancelled.recommendedQty > 0.0)
        assertEquals(1, reportCancelled.cancelledPosExcluded)
    }

    @Test
    fun `seasonal weekend surge detected only with sufficient history and uplift`() {
        val p = product("p_wk", "Cold Drink 750ml", stockQty = 40.0, createdDaysAgo = 40)
        val bills = (1..30).map { d ->
            val cal = Calendar.getInstance(ist).apply { timeInMillis = baseNowMs - d * oneDayMs }
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            val isWeekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY
            bill("wk_$d", "WK-$d", d, p, if (isWeekend) 10.0 else 2.0)
        }

        val report = InventoryDemandEngine.analyze(
            products = listOf(p),
            bills = bills,
            nowMs = baseNowMs
        )

        val weekend = report.seasonalPatterns.firstOrNull { it.patternKind == SeasonalPatternKind.WEEKEND_SURGE }
        assertNotNull(weekend)
        assertTrue(weekend!!.isObservedNotPrediction)
        assertTrue(weekend.changePercent >= 25.0)
    }

    @Test
    fun `supplier price comparison matches strict unit pack variant and excludes cancelled POs`() {
        val p = product("p1", "Sugar", unit = "kg", variant = "Pack of 5", purchasePrice = 0.0)
        val pOtherUnit = product("p1_alt", "Sugar", unit = "g", variant = "500g")
        val suppliers = listOf(
            Supplier(id = "s1", name = "Alpha Traders"),
            Supplier(id = "s2", name = "Beta Foods")
        )
        val pos = listOf(
            PurchaseOrder(
                id = "po1", poNumber = "PO-1", supplierId = "s1", supplierName = "Alpha Traders", status = "RECEIVED",
                itemsSummary = listOf(encodePoLine("p1", "Sugar", 10.0, 220.0)), createdAt = daysAgoTs(10)
            ),
            PurchaseOrder(
                id = "po2", poNumber = "PO-2", supplierId = "s1", supplierName = "Alpha Traders", status = "RECEIVED",
                itemsSummary = listOf(encodePoLine("p1", "Sugar", 10.0, 210.0)), createdAt = daysAgoTs(3)
            ),
            PurchaseOrder(
                id = "po3", poNumber = "PO-3", supplierId = "s2", supplierName = "Beta Foods", status = "RECEIVED",
                itemsSummary = listOf(encodePoLine("p1", "Sugar", 10.0, 200.0)), createdAt = daysAgoTs(2)
            ),
            PurchaseOrder(
                id = "po4", poNumber = "PO-4", supplierId = "s1", supplierName = "Alpha Traders", status = "CANCELLED",
                itemsSummary = listOf(encodePoLine("p1", "Sugar", 10.0, 150.0)), createdAt = daysAgoTs(1)
            ),
            PurchaseOrder(
                id = "po5", poNumber = "PO-5", supplierId = "s2", supplierName = "Beta Foods", status = "RECEIVED",
                itemsSummary = listOf(encodePoLine("p1_alt", "Sugar", 10.0, 25.0)), createdAt = daysAgoTs(1)
            )
        )

        val report = InventoryDemandEngine.analyze(
            products = listOf(p, pOtherUnit),
            bills = emptyList(),
            suppliers = suppliers,
            purchaseOrders = pos,
            nowMs = baseNowMs
        )

        val comp = report.supplierPriceComparisons.first { it.productId == "p1" }
        assertEquals(2, comp.offers.size)
        assertEquals(200.0, comp.lowestPrice ?: 0.0, 0.001)
        assertTrue(comp.offers.first { it.supplierId == "s2" }.isLowestComparable)
        assertFalse(comp.offers.first { it.supplierId == "s1" }.isLowestComparable)
        assertEquals(210.0, comp.offers.first { it.supplierId == "s1" }.latestPrice ?: 0.0, 0.001)
        assertEquals(220.0, comp.offers.first { it.supplierId == "s1" }.previousPrice ?: 0.0, 0.001)
        assertEquals(1, report.cancelledPosExcluded)
    }

    @Test
    fun `stock discrepancy detection uses neutral explanations without misconduct accusations`() {
        val p = product("p1", "Atta 5kg", stockQty = 12.0, createdDaysAgo = 30)
        val movements = listOf(
            StockMovement(
                id = "m1", productId = "p1", productName = p.name, type = StockMovementType.PURCHASE,
                qtyDelta = 10.0, previousStock = 10.0, newStock = 20.0, timestampMillis = baseNowMs - 5 * oneDayMs
            ),
            StockMovement(
                id = "m2", productId = "p1", productName = p.name, type = StockMovementType.SALE,
                qtyDelta = -4.0, previousStock = 20.0, newStock = 16.0, timestampMillis = baseNowMs - 2 * oneDayMs
            )
        )

        val report = InventoryDemandEngine.analyze(
            products = listOf(p),
            bills = emptyList(),
            retailOps = RetailOpsSnapshot(stockMovements = movements),
            nowMs = baseNowMs
        )

        val disc = report.stockDiscrepancies.single()
        assertEquals(16.0, disc.expectedStock, 0.001)
        assertEquals(12.0, disc.recordedStock, 0.001)
        assertEquals(-4.0, disc.difference, 0.001)
        val combined = disc.possibleExplanations.joinToString(" ").lowercase()
        assertFalse("Must never label theft", combined.contains("theft"))
        assertFalse("Must never label stealing", combined.contains("steal"))
        assertFalse("Must never label misconduct", combined.contains("misconduct"))
    }

    @Test
    fun `inventory health reports insufficient data when empty and computes weighted score otherwise`() {
        val emptyReport = InventoryDemandEngine.analyze(
            products = emptyList(),
            bills = emptyList(),
            nowMs = baseNowMs
        )
        assertFalse(emptyReport.health.isSufficientData)
        assertNull(emptyReport.health.overallScore)
        assertEquals("Insufficient data", emptyReport.health.statusLabel)

        val noCostProduct = product("p_nc", "Unknown Cost Item", purchasePrice = 0.0, sellingPrice = 0.0)
        val noCostReport = InventoryDemandEngine.analyze(
            products = listOf(noCostProduct),
            bills = emptyList(),
            nowMs = baseNowMs
        )
        assertFalse(noCostReport.health.isSufficientData)

        val healthyProduct = product("p_ok", "Healthy Item", stockQty = 20.0, minStock = 5.0, expiryDate = daysAheadIso(90))
        val bills = (1..10).map { d -> bill("h_$d", "H-$d", d, healthyProduct, 2.0) }
        val healthyReport = InventoryDemandEngine.analyze(
            products = listOf(healthyProduct),
            bills = bills,
            nowMs = baseNowMs
        )
        assertTrue(healthyReport.health.isSufficientData)
        assertNotNull(healthyReport.health.overallScore)
        assertEquals(6, healthyReport.health.factors.size)
        assertEquals(100, healthyReport.health.factors.sumOf { it.weightPercent })
    }

    @Test
    fun `offline mode updates freshness label and sinchan BI answers phase 8 questions`() {
        val p = product("p1", "Parle-G", stockQty = 4.0, expiryDate = daysAheadIso(5), createdDaysAgo = 30)
        val bills = (1..20).map { d -> bill("b_$d", "B-$d", d, p, 3.0) }
        val movements = listOf(
            StockMovement(
                id = "m1", productId = "p1", productName = p.name, type = StockMovementType.PURCHASE,
                qtyDelta = 10.0, previousStock = 0.0, newStock = 10.0, timestampMillis = baseNowMs - 4 * oneDayMs
            )
        )
        val pos = listOf(
            PurchaseOrder(
                id = "po1", poNumber = "PO-1", supplierId = "s1", supplierName = "Alpha Traders", status = "RECEIVED",
                itemsSummary = listOf(encodePoLine("p1", p.name, 20.0, 9.0)), createdAt = daysAgoTs(4)
            )
        )
        val ops = RetailOpsSnapshot(
            stockBatches = listOf(StockBatch(id = "bt1", productId = "p1", expiryDate = daysAheadIso(3), qtyRemaining = 25.0)),
            stockMovements = movements
        )

        val offlineReport = InventoryDemandEngine.analyze(
            products = listOf(p),
            bills = bills,
            purchaseOrders = pos,
            retailOps = ops,
            syncSummary = OfflineSyncSummary(pendingCount = 2, failedCount = 1),
            isOffline = true,
            nowMs = baseNowMs
        )
        assertTrue(offlineReport.isOffline)
        assertTrue(offlineReport.freshnessLabel.contains("Offline", ignoreCase = true))
        assertTrue(offlineReport.expiryBeforeSellWarnings.isNotEmpty())

        // Sinchan BI integration check for all Phase 8 intents
        val ctx = BusinessDataProvider.buildContext(
            products = listOf(p),
            bills = bills,
            customers = emptyList(),
            ledger = emptyList(),
            suppliers = listOf(Supplier(id = "s1", name = "Alpha Traders")),
            purchaseOrders = pos,
            expenses = emptyList(),
            retailOps = ops,
            upiOps = UpiPaymentSnapshot(),
            syncSummary = OfflineSyncSummary(),
            isOffline = true,
            nowMs = baseNowMs
        )
        val analysis = BusinessAnalysisEngine.analyze(ctx)

        val queries = listOf(
            "What should I reorder based on forecast?" to BiQueryIntent.INVENTORY_FORECAST_REORDER,
            "Which products have increasing demand?" to BiQueryIntent.INCREASING_DEMAND,
            "Which supplier gave the best price for Parle-G?" to BiQueryIntent.BEST_SUPPLIER_PRICE,
            "Are there any stock discrepancies?" to BiQueryIntent.STOCK_DISCREPANCY,
            "Which stock may expire before it sells?" to BiQueryIntent.EXPIRY_BEFORE_SELL,
            "What is my inventory health score?" to BiQueryIntent.INVENTORY_HEALTH
        )

        for ((q, expectedIntent) in queries) {
            val parsed = SinchanIntentParser.parse(q, ctx.products, ctx.customers, ctx.suppliers)
            assertEquals("Wrong intent for '$q'", expectedIntent, parsed.intent)
            val answer = SinchanQueryEngine.answer(q, ctx, analysis, BiDateRange.MONTH_30D)
            assertTrue("Expected non-empty text for '$q'", answer.text.isNotBlank())
            assertTrue("Expected 5-part structured blocks for '$q'", answer.blocks.size >= 4)
            assertTrue(
                "Expected navigation link to INVENTORY_INTELLIGENCE for '$q'",
                answer.links.any { it.target == BiActionTarget.INVENTORY_INTELLIGENCE }
            )
            if (expectedIntent == BiQueryIntent.INVENTORY_FORECAST_REORDER) {
                assertNotNull(answer.actionPreview)
                assertEquals(BiActionPreviewKind.DRAFT_REORDER_PO, answer.actionPreview!!.kind)
            }
        }
    }

    @Test
    fun `preferences store isolates lead time and review period per user`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val storeA = InventoryIntelPreferencesStore(ctx, "user_alpha")
        val storeB = InventoryIntelPreferencesStore(ctx, "user_beta")
        storeA.reset()
        storeB.reset()

        storeA.save(InventoryIntelPreferences(defaultLeadTimeDays = 5, reviewPeriodDays = 10))
        storeB.save(InventoryIntelPreferences(defaultLeadTimeDays = 1, reviewPeriodDays = 4))

        assertEquals(5, storeA.load().defaultLeadTimeDays)
        assertEquals(10, storeA.load().reviewPeriodDays)
        assertEquals(1, storeB.load().defaultLeadTimeDays)
        assertEquals(4, storeB.load().reviewPeriodDays)
    }
}
