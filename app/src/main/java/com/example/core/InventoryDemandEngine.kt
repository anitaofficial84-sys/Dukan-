package com.example.core

import com.example.data.Bill
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.RetailOpsSnapshot
import com.example.data.StockBatch
import com.example.data.StockMovement
import com.example.data.StockMovementType
import com.example.data.Supplier
import com.example.data.decodeBillLine
import com.example.data.decodePoLine
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Phase 8: Inventory Demand Intelligence Engine.
 * Pure local statistical & rule-based analysis using Asia/Kolkata business boundaries.
 * Zero external AI calls, zero DB migrations, zero fabricated figures.
 */
object InventoryDemandEngine {

    private val IST = TimeZone.getTimeZone("Asia/Kolkata")
    private val PACK_SIZE_REGEX = Regex("""(?i)(?:pack\s*of|box\s*of|case\s*of|x|×)\s*(\d+(?:\.\d+)?)""")

    private data class IndianFestivalWindow(
        val name: String,
        val monthZeroBased: Int,
        val startDay: Int,
        val endDay: Int
    )

    // Fixed/approximate recurring Indian festival windows evaluated strictly against real history
    private val FESTIVAL_WINDOWS = listOf(
        IndianFestivalWindow("Holi Window", Calendar.MARCH, 10, 28),
        IndianFestivalWindow("Raksha Bandhan Window", Calendar.AUGUST, 10, 30),
        IndianFestivalWindow("Navratri / Dussehra Window", Calendar.OCTOBER, 1, 20),
        IndianFestivalWindow("Diwali Window", Calendar.OCTOBER, 20, 31),
        IndianFestivalWindow("Diwali / Post-Diwali Window", Calendar.NOVEMBER, 1, 15)
    )

    private fun billTs(b: Bill): Long = b.createdAt?.toDate()?.time ?: b.updatedAt?.toDate()?.time ?: 0L
    private fun poTs(po: PurchaseOrder): Long = po.createdAt?.toDate()?.time ?: po.updatedAt?.toDate()?.time ?: 0L
    private fun prodCreatedTs(p: Product): Long = p.createdAt?.toDate()?.time ?: 0L

    private fun isCancelledBill(status: String): Boolean {
        val s = status.uppercase(Locale.US)
        return s == "CANCELLED" || s == "VOID"
    }

    private fun isReturnedBill(status: String): Boolean {
        val s = status.uppercase(Locale.US)
        return s == "RETURNED" || s == "EXCHANGED"
    }

    private fun isCancelledPo(status: String): Boolean {
        val s = status.uppercase(Locale.US)
        return s == "CANCELLED" || s == "VOID"
    }

    private fun isPendingPo(status: String): Boolean {
        val s = status.uppercase(Locale.US)
        return s == "ORDERED" || s == "PARTIAL" || s == "DRAFT" || s == "PENDING"
    }

    private fun parseIsoToIstStartMillis(iso: String): Long? {
        if (iso.length < 10) return null
        return runCatching {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = IST
                isLenient = false
            }
            sdf.parse(iso.take(10))?.time
        }.getOrNull()
    }

    private fun daysBetweenIst(fromIso: String, toIso: String): Int? {
        val a = parseIsoToIstStartMillis(fromIso) ?: return null
        val b = parseIsoToIstStartMillis(toIso) ?: return null
        return ((b - a) / InventoryDemandRules.ONE_DAY_MS).toInt()
    }

    private fun extractPackSize(product: Product): Pair<Double, String> {
        val match = PACK_SIZE_REGEX.find("${product.name} ${product.variant}")
        val size = match?.groupValues?.get(1)?.toDoubleOrNull()
        return if (size != null && size > 1.0 && size <= 500.0) {
            size to "pack of ${formatQty(size)}"
        } else {
            1.0 to "1 ${product.unit.ifBlank { "unit" }}"
        }
    }

    private fun dayIndexFromToday(tsMs: Long, todayStart: Long): Int {
        if (tsMs <= 0L) return -9999
        val dayStart = istStartOfDayMillis(tsMs)
        return ((todayStart - dayStart) / InventoryDemandRules.ONE_DAY_MS).toInt()
    }

    fun analyze(
        products: List<Product>,
        bills: List<Bill>,
        suppliers: List<Supplier> = emptyList(),
        purchaseOrders: List<PurchaseOrder> = emptyList(),
        retailOps: RetailOpsSnapshot = RetailOpsSnapshot(),
        syncSummary: OfflineSyncSummary = OfflineSyncSummary(),
        prefs: InventoryIntelPreferences = InventoryIntelPreferences(),
        isOffline: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): InventoryIntelligenceReport {
        val normPrefs = prefs.normalized()
        val todayStart = istStartOfDayMillis(nowMs)
        val todayIso = istDateIso(nowMs)
        val expiry15Iso = istDateIso(todayStart + SmartDashboardRules.EXPIRY_WARNING_DAYS.toLong() * InventoryDemandRules.ONE_DAY_MS)

        // Deduplicate bills safely by id and (billNumber + rounded total + IST day)
        val seenIds = HashSet<String>()
        val seenSignatures = HashSet<String>()
        var duplicateBillsSkipped = 0
        var cancelledBillsExcluded = 0
        val cleanBills = mutableListOf<Bill>()

        for (b in bills) {
            if (b.id.isNotBlank() && !seenIds.add(b.id)) {
                duplicateBillsSkipped++
                continue
            }
            val ts = billTs(b)
            if (b.billNumber.isNotBlank() && ts > 0L) {
                val sig = "${b.billNumber.trim().uppercase(Locale.US)}|${roundTwo(b.totalAmount)}|${istDateIso(ts)}"
                if (!seenSignatures.add(sig)) {
                    duplicateBillsSkipped++
                    continue
                }
            }
            if (isCancelledBill(b.status) || isReturnedBill(b.status)) {
                cancelledBillsExcluded++
                continue
            }
            cleanBills.add(b)
        }

        // Daily product unit sales map: productId -> (dayOffsetFromToday -> netUnits)
        val dailySalesByProduct = mutableMapOf<String, MutableMap<Int, Double>>()
        val saleEventDaysByProduct = mutableMapOf<String, MutableSet<Int>>()
        val lastSaleTsByProduct = mutableMapOf<String, Long>()
        val earliestSaleTsByProduct = mutableMapOf<String, Long>()

        for (b in cleanBills) {
            val ts = billTs(b)
            if (ts <= 0L) continue
            val dayOffset = dayIndexFromToday(ts, todayStart)
            if (dayOffset < 0) continue
            for (raw in b.itemsSummary) {
                val line = decodeBillLine(raw) ?: continue
                if (line.productId.isBlank() || line.qty <= 0.0) continue
                val map = dailySalesByProduct.getOrPut(line.productId) { mutableMapOf() }
                map[dayOffset] = roundTwo((map[dayOffset] ?: 0.0) + line.qty)
                if (dayOffset < 30) {
                    saleEventDaysByProduct.getOrPut(line.productId) { mutableSetOf() }.add(dayOffset)
                }
                val prevLast = lastSaleTsByProduct[line.productId] ?: 0L
                if (ts > prevLast) lastSaleTsByProduct[line.productId] = ts
                val prevEarliest = earliestSaleTsByProduct[line.productId] ?: Long.MAX_VALUE
                if (ts < prevEarliest) earliestSaleTsByProduct[line.productId] = ts
            }
        }

        // Subtract partial RETURN/EXCHANGE movements from daily sales so refunds reduce net demand
        val returns30ByProduct = mutableMapOf<String, Double>()
        val movementsByProduct = retailOps.stockMovements.groupBy { it.productId }
        for (mv in retailOps.stockMovements) {
            if (mv.productId.isBlank()) continue
            if (mv.type == StockMovementType.RETURN || mv.type == StockMovementType.EXCHANGE) {
                val returnedQty = abs(mv.qtyDelta).coerceAtLeast(0.0)
                if (returnedQty <= 0.0) continue
                val dayOffset = dayIndexFromToday(mv.timestampMillis, todayStart)
                if (dayOffset in 0..29) {
                    returns30ByProduct[mv.productId] = roundTwo((returns30ByProduct[mv.productId] ?: 0.0) + returnedQty)
                }
                val map = dailySalesByProduct[mv.productId]
                if (map != null && dayOffset in 0..89) {
                    var remaining = returnedQty
                    val candidateDays = map.keys
                        .filter { it in dayOffset..89 && (map[it] ?: 0.0) > 0.0 }
                        .sorted()
                    for (d in candidateDays) {
                        if (remaining <= 0.0001) break
                        val cur = map[d] ?: 0.0
                        val deduct = minOf(cur, remaining)
                        map[d] = roundTwo((cur - deduct).coerceAtLeast(0.0))
                        remaining = roundTwo(remaining - deduct)
                    }
                }
            }
        }

        val batchesByProduct = retailOps.stockBatches.groupBy { it.productId }

        // Incoming pending purchase orders (exclude CANCELLED and RECEIVED)
        val cancelledPosExcluded = purchaseOrders.count { isCancelledPo(it.status) }
        val pendingPoQtyByProduct = mutableMapOf<String, Double>()
        val pendingPoNumbersByProduct = mutableMapOf<String, MutableList<String>>()
        for (po in purchaseOrders) {
            if (!isPendingPo(po.status)) continue
            for (raw in po.itemsSummary) {
                val line = decodePoLine(raw) ?: continue
                if (line.productId.isBlank() || line.qty <= 0.0) continue
                pendingPoQtyByProduct[line.productId] = roundTwo((pendingPoQtyByProduct[line.productId] ?: 0.0) + line.qty)
                val list = pendingPoNumbersByProduct.getOrPut(line.productId) { mutableListOf() }
                val label = po.poNumber.ifBlank { po.id.take(6) }
                if (label !in list) list.add(label)
            }
        }

        // Earliest history day observed across entire shop (to measure true history depth)
        val globalEarliestBillTs = cleanBills.map(::billTs).filter { it > 0L }.minOrNull() ?: 0L
        val globalHistoryDays = if (globalEarliestBillTs > 0L) {
            (dayIndexFromToday(globalEarliestBillTs, todayStart) + 1).coerceAtLeast(1)
        } else 0

        val demandList = mutableListOf<ProductDemandMetrics>()
        val forecasts = mutableListOf<ProductForecastBundle>()
        val reorderPlans = mutableListOf<SmartReorderPlan>()
        val seasonalList = mutableListOf<SeasonalDemandInsight>()
        val expiryWarnings = mutableListOf<ExpiryBeforeSellWarning>()
        val insufficientWarnings = mutableListOf<InsufficientDataWarning>()

        for (p in products) {
            val dayMap = dailySalesByProduct[p.id].orEmpty()
            val pMoves = movementsByProduct[p.id].orEmpty()
            val pBatches = batchesByProduct[p.id].orEmpty()

            val unitsToday = roundTwo(dayMap[0] ?: 0.0)
            val units7d = roundTwo((0..6).sumOf { dayMap[it] ?: 0.0 })
            val unitsPrev7d = roundTwo((7..13).sumOf { dayMap[it] ?: 0.0 })
            val units30d = roundTwo((0..29).sumOf { dayMap[it] ?: 0.0 })
            val unitsPrev30d = roundTwo((30..59).sumOf { dayMap[it] ?: 0.0 })
            val units90d = roundTwo((0..89).sumOf { dayMap[it] ?: 0.0 })
            val returned30d = returns30ByProduct[p.id] ?: 0.0
            val saleFreq30d = saleEventDaysByProduct[p.id]?.size ?: 0

            val createdTs = prodCreatedTs(p)
            val earliestProdTs = listOfNotNull(
                earliestSaleTsByProduct[p.id],
                createdTs.takeIf { it > 0L }
            ).minOrNull() ?: 0L

            val activeHistoryDays = when {
                earliestProdTs > 0L -> (dayIndexFromToday(earliestProdTs, todayStart) + 1).coerceIn(1, 365)
                globalHistoryDays > 0 && units90d > 0.0 -> globalHistoryDays.coerceAtMost(90)
                else -> 0
            }

            // Detect zero-stock periods in last 30 days using StockMovement snapshots (do NOT mistake stockout for zero demand)
            val zeroStockDays = detectZeroStockDaysLast30(p, pMoves, todayStart)
            val effectiveDays30 = (minOf(activeHistoryDays.coerceAtLeast(1), 30) - zeroStockDays).coerceAtLeast(1)
            val effectiveDays7 = (minOf(activeHistoryDays.coerceAtLeast(1), 7) - minOf(zeroStockDays, 6)).coerceAtLeast(1)

            val lastSaleTs = lastSaleTsByProduct[p.id]
            val daysSinceLastSale = lastSaleTs?.let { dayIndexFromToday(it, todayStart).coerceAtLeast(0) }

            val avgDailyDemand = when {
                units30d > 0.0 -> roundTwo(units30d / effectiveDays30.toDouble())
                units90d > 0.0 -> roundTwo(units90d / minOf(activeHistoryDays.coerceAtLeast(30), 90).toDouble())
                else -> 0.0
            }

            val change7dPct = pctChangeOrNull(units7d, unitsPrev7d)
            val change30dPct = pctChangeOrNull(units30d, unitsPrev30d)
            val recentAccel = if (unitsPrev7d > 0.01) {
                roundTwo(((units7d / 7.0) - (unitsPrev7d / 7.0)) / (unitsPrev7d / 7.0) * 100.0)
            } else null

            val isNewProduct = createdTs > 0L && dayIndexFromToday(createdTs, todayStart) < 7 && activeHistoryDays < 7
            val hasRecentPurchase90d = pMoves.any {
                it.type == StockMovementType.PURCHASE && dayIndexFromToday(it.timestampMillis, todayStart) in 0..89
            }
            val trendStatus = when {
                p.stockQty <= 0.001 && units30d > 0.0 -> DemandTrendStatus.ZERO_STOCK_PAUSED
                p.stockQty <= 0.001 && units90d <= 0.001 && !hasRecentPurchase90d && activeHistoryDays >= InventoryDemandRules.DISCONTINUED_IDLE_DAYS ->
                    DemandTrendStatus.DISCONTINUED_CANDIDATE
                isNewProduct && saleFreq30d < 2 -> DemandTrendStatus.NEW_PRODUCT
                units90d <= 0.001 -> DemandTrendStatus.NO_SALES
                change7dPct != null && change7dPct >= InventoryDemandRules.TREND_CHANGE_THRESHOLD_PERCENT -> DemandTrendStatus.INCREASING
                change7dPct != null && change7dPct <= -InventoryDemandRules.TREND_CHANGE_THRESHOLD_PERCENT -> DemandTrendStatus.DECLINING
                change30dPct != null && change30dPct >= InventoryDemandRules.TREND_CHANGE_THRESHOLD_PERCENT -> DemandTrendStatus.INCREASING
                change30dPct != null && change30dPct <= -InventoryDemandRules.TREND_CHANGE_THRESHOLD_PERCENT -> DemandTrendStatus.DECLINING
                else -> DemandTrendStatus.STABLE
            }

            // Day-of-week distribution when >= 28 days history exists
            val dowMap = if (activeHistoryDays >= InventoryDemandRules.MIN_DAYS_FOR_DOW) {
                computeDayOfWeekAvg(dayMap, todayStart, minOf(activeHistoryDays, 90))
            } else emptyMap()

            // Seasonal insights strictly from observed history
            val pSeasonal = detectSeasonalPatterns(p, dayMap, todayStart, activeHistoryDays)
            seasonalList.addAll(pSeasonal)
            val seasonalNote = pSeasonal.firstOrNull()?.let { "${it.patternKind.label}: +${it.changePercent.toInt()}%" }.orEmpty()

            val metrics = ProductDemandMetrics(
                product = p,
                unitsToday = unitsToday,
                units7d = units7d,
                unitsPrev7d = unitsPrev7d,
                units30d = units30d,
                unitsPrev30d = unitsPrev30d,
                units90d = units90d,
                unitsReturned30d = returned30d,
                salesFrequency30d = saleFreq30d,
                activeHistoryDays = activeHistoryDays,
                zeroStockDaysDetected = zeroStockDays,
                daysSinceLastSale = daysSinceLastSale,
                avgDailyDemand = avgDailyDemand,
                weeklyDemand = roundTwo(avgDailyDemand * 7.0),
                monthlyDemand = roundTwo(avgDailyDemand * 30.0),
                change7dPercent = change7dPct,
                change30dPercent = change30dPct,
                demandAccelerationPercent = recentAccel,
                trendStatus = trendStatus,
                dayOfWeekAvg = dowMap,
                seasonalNote = seasonalNote
            )
            demandList.add(metrics)

            // Forecasting (7d, 14d, 30d)
            val f7 = forecastProduct(p, dayMap, todayStart, activeHistoryDays, saleFreq30d, zeroStockDays, dowMap, 7, isOffline)
            val f14 = forecastProduct(p, dayMap, todayStart, activeHistoryDays, saleFreq30d, zeroStockDays, dowMap, 14, isOffline)
            val f30 = forecastProduct(p, dayMap, todayStart, activeHistoryDays, saleFreq30d, zeroStockDays, dowMap, 30, isOffline)
            forecasts.add(ProductForecastBundle(p, metrics, f7, f14, f30))

            if (!f7.isReliable) {
                insufficientWarnings.add(
                    InsufficientDataWarning(
                        productId = p.id,
                        productName = p.name,
                        reason = f7.limitations,
                        activeHistoryDays = activeHistoryDays,
                        salesEvents30d = saleFreq30d
                    )
                )
            }

            // Usable stock excludes expired & damaged stock
            val expiredQty = computeExpiredStockQty(p, pBatches, retailOps.expiredQtyByProductId[p.id] ?: 0.0, todayIso)
            val damagedQty = p.damagedQty.coerceAtLeast(0.0)
            val usableStock = roundTwo((p.stockQty - expiredQty - damagedQty).coerceAtLeast(0.0))
            val incomingQty = pendingPoQtyByProduct[p.id] ?: 0.0
            val pendingPoNums = pendingPoNumbersByProduct[p.id].orEmpty()

            // Reorder calculation
            val plan = buildReorderPlan(
                product = p,
                metrics = metrics,
                forecast7d = f7,
                usableStock = usableStock,
                expiredQty = expiredQty,
                damagedQty = damagedQty,
                incomingQty = incomingQty,
                pendingPoNums = pendingPoNums,
                suppliers = suppliers,
                prefs = normPrefs
            )
            reorderPlans.add(plan)

            // Expiry-before-sell warning
            val expiringInfo = computeExpiryBeforeSell(p, pBatches, todayIso, expiry15Iso, usableStock, avgDailyDemand)
            if (expiringInfo != null) expiryWarnings.add(expiringInfo)
        }

        // Supplier Price Intelligence (strictly equivalent product/unit/pack/variant, excluding CANCELLED POs)
        val supplierPriceComparisons = buildSupplierPriceComparisons(products, purchaseOrders)

        // Stock Discrepancy Intelligence (movement ledger vs recorded stockQty)
        val stockDiscrepancies = buildStockDiscrepancies(products, movementsByProduct, syncSummary.pendingCount)

        // Transparent Inventory Health Score
        val health = computeInventoryHealth(
            products = products,
            demandList = demandList,
            reorderPlans = reorderPlans,
            expiryWarnings = expiryWarnings,
            batchesByProduct = batchesByProduct,
            todayIso = todayIso
        )

        val freshness = when {
            isOffline && syncSummary.hasPendingWork -> "Offline • cached data (${syncSummary.pendingCount + syncSummary.failedCount} pending sync)"
            isOffline -> "Offline • cached local data"
            syncSummary.failedCount > 0 -> "${syncSummary.failedCount} sync failed • local records shown"
            syncSummary.pendingCount > 0 -> "${syncSummary.pendingCount} pending sync • local records shown"
            else -> "Synced • Local IST records ($todayIso)"
        }

        return InventoryIntelligenceReport(
            generatedAtMillis = nowMs,
            businessDateIso = todayIso,
            isOffline = isOffline,
            pendingSyncCount = syncSummary.pendingCount,
            failedSyncCount = syncSummary.failedCount,
            freshnessLabel = freshness,
            duplicateBillsSkipped = duplicateBillsSkipped,
            cancelledBillsExcluded = cancelledBillsExcluded,
            cancelledPosExcluded = cancelledPosExcluded,
            demandMetrics = demandList.sortedByDescending { it.units30d },
            increasingDemand = demandList.filter { it.trendStatus == DemandTrendStatus.INCREASING }
                .sortedByDescending { it.change7dPercent ?: it.change30dPercent ?: 0.0 },
            decliningDemand = demandList.filter { it.trendStatus == DemandTrendStatus.DECLINING }
                .sortedBy { it.change7dPercent ?: it.change30dPercent ?: 0.0 },
            forecasts = forecasts.sortedByDescending { it.forecast7d.predictedDemand ?: -1.0 },
            reorderPlans = reorderPlans.sortedWith(
                compareByDescending<SmartReorderPlan> { it.recommendedQty > 0.0 && !it.isBlockedByPendingPo }
                    .thenByDescending { it.recommendedQty }
            ),
            activeReorderSuggestions = reorderPlans.filter { it.recommendedQty > 0.0 && !it.isBlockedByPendingPo }
                .sortedWith(
                    compareByDescending<SmartReorderPlan> { it.usableStock <= 0.001 }
                        .thenByDescending { it.forecastDailyDemand }
                ),
            seasonalPatterns = seasonalList.sortedByDescending { it.changePercent },
            supplierPriceComparisons = supplierPriceComparisons,
            stockDiscrepancies = stockDiscrepancies.sortedByDescending { abs(it.difference) },
            expiryBeforeSellWarnings = expiryWarnings.sortedBy { it.daysToExpiry },
            health = health,
            insufficientDataWarnings = insufficientWarnings,
            leadTimeDaysUsed = normPrefs.defaultLeadTimeDays,
            reviewPeriodDaysUsed = normPrefs.reviewPeriodDays
        )
    }

    private fun detectZeroStockDaysLast30(
        product: Product,
        movements: List<StockMovement>,
        todayStart: Long
    ): Int {
        if (movements.isEmpty()) {
            // If currently out of stock and no movement log, mark conservatively as at least 1 day paused
            return if (product.stockQty <= 0.001) 1 else 0
        }
        val zeroDays = HashSet<Int>()
        for (mv in movements) {
            val offset = dayIndexFromToday(mv.timestampMillis, todayStart)
            if (offset in 0..29 && (mv.newStock <= 0.001 || mv.previousStock <= 0.001)) {
                zeroDays.add(offset)
            }
        }
        if (product.stockQty <= 0.001) zeroDays.add(0)
        return zeroDays.size.coerceAtMost(29)
    }

    private fun computeDayOfWeekAvg(
        dayMap: Map<Int, Double>,
        todayStart: Long,
        windowDays: Int
    ): Map<Int, Double> {
        val sums = mutableMapOf<Int, Double>()
        val counts = mutableMapOf<Int, Int>()
        val cal = Calendar.getInstance(IST)
        for (offset in 0 until windowDays) {
            cal.timeInMillis = todayStart - offset.toLong() * InventoryDemandRules.ONE_DAY_MS
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            sums[dow] = (sums[dow] ?: 0.0) + (dayMap[offset] ?: 0.0)
            counts[dow] = (counts[dow] ?: 0) + 1
        }
        return sums.mapValues { (dow, total) ->
            roundTwo(total / (counts[dow] ?: 1).toDouble())
        }
    }

    private fun forecastProduct(
        product: Product,
        dayMap: Map<Int, Double>,
        todayStart: Long,
        activeHistoryDays: Int,
        saleFreq30d: Int,
        zeroStockDays: Int,
        dowAvg: Map<Int, Double>,
        horizonDays: Int,
        isOffline: Boolean
    ): ProductDemandForecast {
        val nonZeroDays = (0 until minOf(activeHistoryDays.coerceAtLeast(1), 90)).count { (dayMap[it] ?: 0.0) > 0.001 }
        val minDays = InventoryDemandRules.MIN_HISTORY_DAYS_FOR_SMA
        val histAvg30 = if (activeHistoryDays > 0) {
            val span = minOf(activeHistoryDays, 30).coerceAtLeast(1)
            val adjSpan = (span - minOf(zeroStockDays, span - 1)).coerceAtLeast(1)
            roundTwo((0 until span).sumOf { dayMap[it] ?: 0.0 } / adjSpan.toDouble())
        } else 0.0

        if (activeHistoryDays < minDays || max(saleFreq30d, nonZeroDays) < InventoryDemandRules.MIN_SALE_EVENTS_FOR_FORECAST) {
            return ProductDemandForecast(
                product = product,
                horizonDays = horizonDays,
                predictedDemand = null,
                historicalAvgDaily = histAvg30,
                method = ForecastMethod.INSUFFICIENT_DATA,
                dataPeriodLabel = if (activeHistoryDays > 0) "$activeHistoryDays day(s) recorded" else "No sales history",
                activeHistoryDays = activeHistoryDays,
                confidence = ForecastConfidence.INSUFFICIENT,
                confidenceScore = 0,
                limitations = "Not enough historical data for a reliable forecast. Need at least $minDays days and ${InventoryDemandRules.MIN_SALE_EVENTS_FOR_FORECAST} sale days.",
                formulaExplanation = "No forecast generated to avoid misleading estimates.",
                isReliable = false,
                isGuaranteed = false
            )
        }

        val dailyRate: Double
        val method: ForecastMethod
        val formulaText: String
        val periodLabel: String

        when {
            activeHistoryDays >= InventoryDemandRules.MIN_DAYS_FOR_SES -> {
                val window = minOf(activeHistoryDays, 60)
                // Single Exponential Smoothing oldest -> newest (excluding zero-stock gap? Keep actual series oldest to newest)
                var smoothed = dayMap[window - 1] ?: 0.0
                val alpha = InventoryDemandRules.SES_ALPHA
                for (offset in (window - 2) downTo 0) {
                    val actual = dayMap[offset] ?: 0.0
                    smoothed = alpha * actual + (1.0 - alpha) * smoothed
                }
                val hasDowVariance = dowAvg.size == 7 && dowAvg.values.max() > dowAvg.values.min() * 1.2 && dowAvg.values.average() > 0.01
                if (hasDowVariance) {
                    val meanDow = dowAvg.values.average()
                    val cal = Calendar.getInstance(IST)
                    var horizonSum = 0.0
                    for (d in 1..horizonDays) {
                        cal.timeInMillis = todayStart + d.toLong() * InventoryDemandRules.ONE_DAY_MS
                        val factor = ((dowAvg[cal.get(Calendar.DAY_OF_WEEK)] ?: meanDow) / meanDow).coerceIn(0.6, 1.6)
                        horizonSum += smoothed * factor
                    }
                    dailyRate = (horizonSum / horizonDays.toDouble()).coerceAtLeast(0.0)
                    method = ForecastMethod.DOW_ADJUSTED_SMOOTHING
                    periodLabel = "Last $window days (IST)"
                    formulaText = "SES (α=$alpha) base=${roundTwo(smoothed)}/day × day-of-week factors over next $horizonDays day(s)."
                } else {
                    dailyRate = smoothed.coerceAtLeast(0.0)
                    method = ForecastMethod.EXPONENTIAL_SMOOTHING
                    periodLabel = "Last $window days (IST)"
                    formulaText = "SES: S_t = $alpha × Y_t + ${roundTwo(1.0 - alpha)} × S_(t-1) = ${roundTwo(dailyRate)}/day × $horizonDays."
                }
            }

            activeHistoryDays >= InventoryDemandRules.MIN_DAYS_FOR_WMA -> {
                val recent7 = (0..6).sumOf { dayMap[it] ?: 0.0 } / 7.0
                val prior7 = (7..13).sumOf { dayMap[it] ?: 0.0 } / 7.0
                dailyRate = ((recent7 * 2.0 + prior7 * 1.0) / 3.0).coerceAtLeast(0.0)
                method = ForecastMethod.WEIGHTED_MOVING_AVERAGE
                periodLabel = "Last 14 days (IST)"
                formulaText = "WMA: (2 × ${roundTwo(recent7)} + 1 × ${roundTwo(prior7)}) / 3 = ${roundTwo(dailyRate)}/day × $horizonDays."
            }

            else -> {
                val span = minOf(activeHistoryDays, 13).coerceAtLeast(minDays)
                val adjSpan = (span - minOf(zeroStockDays, span - 1)).coerceAtLeast(1)
                dailyRate = (0 until span).sumOf { dayMap[it] ?: 0.0 } / adjSpan.toDouble()
                method = ForecastMethod.SIMPLE_MOVING_AVERAGE
                periodLabel = "Last $span days (IST)"
                formulaText = "SMA: total sold / $adjSpan active day(s) = ${roundTwo(dailyRate)}/day × $horizonDays."
            }
        }

        val predicted = roundTwo((dailyRate * horizonDays).coerceAtLeast(0.0))

        // Consistency via coefficient of variation (CV) on last 14–30 days
        val cvSpan = minOf(activeHistoryDays, 30)
        val series = (0 until cvSpan).map { dayMap[it] ?: 0.0 }
        val mean = series.average()
        val variance = if (series.size > 1) series.sumOf { (it - mean) * (it - mean) } / series.size else 0.0
        val cv = if (mean > 0.01) sqrt(variance) / mean else 2.0

        val historyScore = when {
            activeHistoryDays >= 45 -> 45
            activeHistoryDays >= 28 -> 35
            activeHistoryDays >= 14 -> 25
            else -> 12
        }
        val consistencyScore = when {
            cv <= 0.7 -> 35
            cv <= 1.2 -> 24
            cv <= 1.8 -> 14
            else -> 6
        }
        val availabilityScore = when {
            zeroStockDays == 0 -> 20
            zeroStockDays <= 3 -> 12
            else -> 4
        }
        val totalScore = (historyScore + consistencyScore + availabilityScore).coerceIn(10, 100)
        val confidence = when {
            totalScore >= 75 -> ForecastConfidence.HIGH
            totalScore >= 50 -> ForecastConfidence.MEDIUM
            else -> ForecastConfidence.LOW
        }

        val limits = buildList {
            if (activeHistoryDays < 28) add("Short history ($activeHistoryDays d)")
            if (zeroStockDays > 0) add("$zeroStockDays zero-stock day(s) adjusted")
            if (cv > 1.2) add("Irregular daily sales variance")
            if (isOffline) add("Calculated from cached offline records")
            add("Estimate only — not guaranteed sales")
        }.joinToString(" • ")

        return ProductDemandForecast(
            product = product,
            horizonDays = horizonDays,
            predictedDemand = predicted,
            historicalAvgDaily = histAvg30,
            method = method,
            dataPeriodLabel = periodLabel,
            activeHistoryDays = activeHistoryDays,
            confidence = confidence,
            confidenceScore = totalScore,
            limitations = limits,
            formulaExplanation = formulaText,
            isReliable = true,
            isGuaranteed = false
        )
    }

    private fun computeExpiredStockQty(
        product: Product,
        batches: List<StockBatch>,
        explicitExpiredMapQty: Double,
        todayIso: String
    ): Double {
        val batchExpired = batches.filter {
            it.qtyRemaining > 0.001 && it.expiryDate.length >= 10 && it.expiryDate.take(10) < todayIso
        }.sumOf { it.qtyRemaining }
        val productLevelExpired = if (batches.isEmpty() && product.expiryDate.length >= 10 && product.expiryDate.take(10) < todayIso) {
            product.stockQty.coerceAtLeast(0.0)
        } else 0.0
        return roundTwo(maxOf(batchExpired, productLevelExpired, explicitExpiredMapQty.coerceAtLeast(0.0)))
    }

    private fun buildReorderPlan(
        product: Product,
        metrics: ProductDemandMetrics,
        forecast7d: ProductDemandForecast,
        usableStock: Double,
        expiredQty: Double,
        damagedQty: Double,
        incomingQty: Double,
        pendingPoNums: List<String>,
        suppliers: List<Supplier>,
        prefs: InventoryIntelPreferences
    ): SmartReorderPlan {
        val forecastDaily = if (forecast7d.isReliable && forecast7d.predictedDemand != null) {
            roundTwo(forecast7d.predictedDemand / 7.0)
        } else {
            metrics.avgDailyDemand
        }
        val leadDays = prefs.defaultLeadTimeDays
        val reviewDays = prefs.reviewPeriodDays
        val demandRate = maxOf(forecastDaily, metrics.avgDailyDemand)
        val safetyStock = roundTwo(maxOf(product.minStock, demandRate * InventoryDemandRules.SAFETY_STOCK_DAYS))
        val targetStock = roundTwo(maxOf(product.minStock, demandRate * (leadDays + reviewDays) + safetyStock))

        val (packSize, packLabel) = extractPackSize(product)
        val rawNeed = max(0.0, targetStock - usableStock - incomingQty)
        val recommendedQty = if (rawNeed <= 0.001) {
            0.0
        } else if (packSize > 1.0) {
            ceil(rawNeed / packSize) * packSize
        } else {
            ceil(rawNeed)
        }

        val isBlockedByPo = incomingQty > 0.001 && rawNeed <= 0.001
        val sup = suppliers.firstOrNull { it.id == product.supplierId }
            ?: suppliers.firstOrNull { it.name.equals(product.supplierName, ignoreCase = true) }
            ?: suppliers.firstOrNull()

        val estCost = if (product.purchasePrice > 0.001) roundTwo(recommendedQty * product.purchasePrice) else null
        val formula = "Target = ceil(${roundTwo(demandRate)}/day × (${leadDays}d lead + ${reviewDays}d review) + ${roundTwo(safetyStock)} safety) = ${roundTwo(targetStock)}. " +
            "Reorder = max(0, ${roundTwo(targetStock)} - ${roundTwo(usableStock)} usable - ${roundTwo(incomingQty)} incoming) = ${roundTwo(recommendedQty)}" +
            if (packSize > 1.0) " (rounded to $packLabel)." else "."
        val inputs = "Usable=${formatQty(usableStock)}, ExpiredExcl=${formatQty(expiredQty)}, DamagedExcl=${formatQty(damagedQty)}, IncomingPO=${formatQty(incomingQty)}, MinStock=${formatQty(product.minStock)}"

        return SmartReorderPlan(
            product = product,
            usableStock = usableStock,
            expiredStockExcluded = expiredQty,
            damagedStockExcluded = damagedQty,
            incomingPendingPoQty = incomingQty,
            pendingPoNumbers = pendingPoNums,
            avgDailyDemand = metrics.avgDailyDemand,
            forecastDailyDemand = forecastDaily,
            leadTimeDays = leadDays,
            reviewPeriodDays = reviewDays,
            safetyStock = safetyStock,
            targetStock = targetStock,
            recommendedQty = recommendedQty,
            packSize = packSize,
            packSizeLabel = packLabel,
            estimatedUnitCost = product.purchasePrice,
            estimatedTotalCost = estCost,
            supplierId = sup?.id ?: product.supplierId.ifBlank { "general_supplier" },
            supplierName = sup?.name ?: product.supplierName.ifBlank { "Primary Supplier" },
            formulaExplanation = formula,
            inputsSummary = inputs,
            isBlockedByPendingPo = isBlockedByPo,
            hasInsufficientHistory = !forecast7d.isReliable,
            confidence = forecast7d.confidence
        )
    }

    private fun detectSeasonalPatterns(
        product: Product,
        dayMap: Map<Int, Double>,
        todayStart: Long,
        activeHistoryDays: Int
    ): List<SeasonalDemandInsight> {
        val insights = mutableListOf<SeasonalDemandInsight>()
        val cal = Calendar.getInstance(IST)

        // 1. Weekend vs Weekday (requires >= 21 days observed history)
        if (activeHistoryDays >= InventoryDemandRules.MIN_DAYS_FOR_WEEKEND_PATTERN) {
            val span = minOf(activeHistoryDays, 90)
            var wkndSum = 0.0; var wkndCnt = 0
            var wkdySum = 0.0; var wkdyCnt = 0
            for (offset in 0 until span) {
                cal.timeInMillis = todayStart - offset.toLong() * InventoryDemandRules.ONE_DAY_MS
                val dow = cal.get(Calendar.DAY_OF_WEEK)
                val qty = dayMap[offset] ?: 0.0
                if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) {
                    wkndSum += qty; wkndCnt++
                } else {
                    wkdySum += qty; wkdyCnt++
                }
            }
            val wkndAvg = if (wkndCnt > 0) wkndSum / wkndCnt else 0.0
            val wkdyAvg = if (wkdyCnt > 0) wkdySum / wkdyCnt else 0.0
            if (wkndAvg > 0.3 && wkdyAvg > 0.05) {
                val lift = roundTwo(((wkndAvg - wkdyAvg) / wkdyAvg) * 100.0)
                if (lift >= InventoryDemandRules.SEASONAL_UPLIFT_PERCENT) {
                    insights.add(
                        SeasonalDemandInsight(
                            productId = product.id,
                            productName = product.name,
                            patternKind = SeasonalPatternKind.WEEKEND_SURGE,
                            periodLabel = "Sat–Sun ($wkndCnt days observed)",
                            comparisonPeriodLabel = "Mon–Fri ($wkdyCnt days observed)",
                            currentAvgDaily = roundTwo(wkndAvg),
                            baselineAvgDaily = roundTwo(wkdyAvg),
                            changePercent = lift,
                            confidence = if (span >= 45) ForecastConfidence.HIGH else ForecastConfidence.MEDIUM,
                            suggestedAction = "Keep extra buffer stock before Friday evening based on observed weekend uplift."
                        )
                    )
                }
            }
        }

        // 2. Month-Start (1st–7th) vs Rest-of-Month (requires >= 45 days history)
        if (activeHistoryDays >= InventoryDemandRules.MIN_DAYS_FOR_MONTH_PATTERN) {
            val span = minOf(activeHistoryDays, 90)
            var msSum = 0.0; var msCnt = 0
            var restSum = 0.0; var restCnt = 0
            for (offset in 0 until span) {
                cal.timeInMillis = todayStart - offset.toLong() * InventoryDemandRules.ONE_DAY_MS
                val dom = cal.get(Calendar.DAY_OF_MONTH)
                val qty = dayMap[offset] ?: 0.0
                if (dom in 1..7) { msSum += qty; msCnt++ } else { restSum += qty; restCnt++ }
            }
            val msAvg = if (msCnt >= 7) msSum / msCnt else 0.0
            val restAvg = if (restCnt >= 14) restSum / restCnt else 0.0
            if (msAvg > 0.3 && restAvg > 0.05) {
                val lift = roundTwo(((msAvg - restAvg) / restAvg) * 100.0)
                if (lift >= InventoryDemandRules.SEASONAL_UPLIFT_PERCENT) {
                    insights.add(
                        SeasonalDemandInsight(
                            productId = product.id,
                            productName = product.name,
                            patternKind = SeasonalPatternKind.MONTH_START_SURGE,
                            periodLabel = "1st–7th of month ($msCnt days)",
                            comparisonPeriodLabel = "8th–31st ($restCnt days)",
                            currentAvgDaily = roundTwo(msAvg),
                            baselineAvgDaily = roundTwo(restAvg),
                            changePercent = lift,
                            confidence = ForecastConfidence.MEDIUM,
                            suggestedAction = "Plan monthly replenishment ahead of the 1st of the month."
                        )
                    )
                }
            }
        }

        // 3. Indian Festival Window — only when enough real historical data falls inside AND outside the window
        if (activeHistoryDays >= 60) {
            val span = minOf(activeHistoryDays, 365)
            for (fw in FESTIVAL_WINDOWS) {
                var fSum = 0.0; var fCnt = 0
                var oSum = 0.0; var oCnt = 0
                for (offset in 0 until span) {
                    cal.timeInMillis = todayStart - offset.toLong() * InventoryDemandRules.ONE_DAY_MS
                    val m = cal.get(Calendar.MONTH)
                    val d = cal.get(Calendar.DAY_OF_MONTH)
                    val qty = dayMap[offset] ?: 0.0
                    if (m == fw.monthZeroBased && d in fw.startDay..fw.endDay) {
                        fSum += qty; fCnt++
                    } else {
                        oSum += qty; oCnt++
                    }
                }
                if (fCnt >= 5 && oCnt >= 20 && fSum > 0.0) {
                    val fAvg = fSum / fCnt
                    val oAvg = oSum / oCnt
                    if (oAvg > 0.05) {
                        val lift = roundTwo(((fAvg - oAvg) / oAvg) * 100.0)
                        if (lift >= InventoryDemandRules.SEASONAL_UPLIFT_PERCENT) {
                            insights.add(
                                SeasonalDemandInsight(
                                    productId = product.id,
                                    productName = product.name,
                                    patternKind = SeasonalPatternKind.FESTIVAL_WINDOW,
                                    periodLabel = "${fw.name} ($fCnt days)",
                                    comparisonPeriodLabel = "Other observed days ($oCnt days)",
                                    currentAvgDaily = roundTwo(fAvg),
                                    baselineAvgDaily = roundTwo(oAvg),
                                    changePercent = lift,
                                    confidence = if (fCnt >= 10) ForecastConfidence.MEDIUM else ForecastConfidence.LOW,
                                    suggestedAction = "Observed historical lift during ${fw.name}. Verify supplier lead time before preparing extra stock."
                                )
                            )
                        }
                    }
                }
            }
        }
        return insights
    }

    private fun buildSupplierPriceComparisons(
        products: List<Product>,
        purchaseOrders: List<PurchaseOrder>
    ): List<SupplierPriceComparisonItem> {
        val productById = products.associateBy { it.id }

        data class RawOffer(
            val supplierId: String,
            val supplierName: String,
            val unitCost: Double,
            val tsMs: Long
        )

        val grouped = mutableMapOf<String, MutableList<RawOffer>>()
        val metaByKey = mutableMapOf<String, Triple<Product, String, String>>() // product, variant, pack+unit

        for (po in purchaseOrders) {
            if (isCancelledPo(po.status)) continue
            val ts = poTs(po)
            val supName = po.supplierName.ifBlank { "Unnamed Supplier" }
            val supId = po.supplierId.ifBlank { supName.lowercase(Locale.US) }
            for (raw in po.itemsSummary) {
                val line = decodePoLine(raw) ?: continue
                val prod = productById[line.productId] ?: Product(id = line.productId, name = line.name, unit = "pcs")
                val normUnit = prod.unit.trim().lowercase(Locale.US).ifBlank { "pcs" }
                val normVariant = prod.variant.trim().lowercase(Locale.US)
                val (packSize, packLabel) = extractPackSize(prod)
                // Strictly comparable key: productId + unit + packSize + variant
                val key = "${prod.id}|$normUnit|${roundTwo(packSize)}|$normVariant"
                metaByKey[key] = Triple(prod, prod.variant.ifBlank { "Standard" }, if (packSize > 1.0) "$packLabel ($normUnit)" else normUnit)
                grouped.getOrPut(key) { mutableListOf() }.add(
                    RawOffer(supId, supName, line.unitCost, ts)
                )
            }
        }

        val results = mutableListOf<SupplierPriceComparisonItem>()
        for ((key, allOffers) in grouped) {
            val (prod, variant, unitPack) = metaByKey[key] ?: continue
            val bySupplier = allOffers.groupBy { it.supplierId }
            val anyMissing = allOffers.any { it.unitCost <= 0.001 }

            val offers = bySupplier.map { (supId, list) ->
                val sorted = list.sortedBy { it.tsMs }
                val priced = sorted.filter { it.unitCost > 0.001 }
                val latest = priced.lastOrNull()?.unitCost
                val previous = if (priced.size >= 2) priced[priced.size - 2].unitCost else null
                val avg = if (priced.isNotEmpty()) roundTwo(priced.map { it.unitCost }.average()) else null
                val pct = if (latest != null && previous != null && previous > 0.001) {
                    roundTwo(((latest - previous) / previous) * 100.0)
                } else null
                IntelSupplierPriceOffer(
                    supplierId = supId,
                    supplierName = sorted.last().supplierName,
                    previousPrice = previous,
                    latestPrice = latest,
                    averagePrice = avg,
                    priceChangePercent = pct,
                    lastPurchaseDateMs = sorted.last().tsMs,
                    purchaseCount = sorted.size,
                    packSizeAndUnit = unitPack,
                    hasMissingPrice = priced.isEmpty(),
                    isLowestComparable = false
                )
            }

            // Include product when compared across 2+ suppliers OR has price history/missing flag
            if (offers.size < 2 && offers.none { it.priceChangePercent != null || it.hasMissingPrice }) continue

            val minLatest = offers.mapNotNull { it.latestPrice }.minOrNull()
            val maxLatest = offers.mapNotNull { it.latestPrice }.maxOrNull()
            val marked = offers.map { o ->
                o.copy(isLowestComparable = minLatest != null && o.latestPrice != null && abs(o.latestPrice - minLatest) < 0.001)
            }.sortedBy { it.latestPrice ?: Double.MAX_VALUE }

            val spread = if (minLatest != null && maxLatest != null && minLatest > 0.001 && maxLatest > minLatest) {
                roundTwo(((maxLatest - minLatest) / minLatest) * 100.0)
            } else null

            results.add(
                SupplierPriceComparisonItem(
                    comparisonKey = key,
                    productId = prod.id,
                    productName = prod.name,
                    variant = variant,
                    unitAndPackSize = unitPack,
                    offers = marked,
                    lowestPrice = minLatest,
                    highestPrice = maxLatest,
                    spreadPercent = spread,
                    hasMissingPrices = anyMissing
                )
            )
        }
        return results.sortedByDescending { it.spreadPercent ?: 0.0 }
    }

    private fun buildStockDiscrepancies(
        products: List<Product>,
        movementsByProduct: Map<String, List<StockMovement>>,
        pendingSyncCount: Int
    ): List<StockDiscrepancyItem> {
        val list = mutableListOf<StockDiscrepancyItem>()
        for (p in products) {
            val moves = movementsByProduct[p.id]?.sortedBy { it.timestampMillis }.orEmpty()
            if (moves.isEmpty()) continue

            val opening = moves.first().previousStock
            var purchases = 0.0
            var sales = 0.0
            var returns = 0.0
            var damaged = 0.0
            var expired = 0.0
            var manual = 0.0

            for (m in moves) {
                when (m.type) {
                    StockMovementType.PURCHASE -> purchases += abs(m.qtyDelta)
                    StockMovementType.SALE -> sales += abs(m.qtyDelta)
                    StockMovementType.RETURN -> returns += abs(m.qtyDelta)
                    StockMovementType.EXCHANGE -> manual += m.qtyDelta
                    StockMovementType.DAMAGED -> damaged += abs(m.qtyDelta)
                    StockMovementType.EXPIRED -> expired += abs(m.qtyDelta)
                    StockMovementType.MANUAL_ADJUSTMENT -> manual += m.qtyDelta
                }
            }

            val expected = roundTwo(opening + purchases + returns - sales - damaged - expired + manual)
            val diff = roundTwo(p.stockQty - expected)
            if (abs(diff) <= InventoryDemandRules.DISCREPANCY_TOLERANCE) continue

            val explanations = buildList {
                if (pendingSyncCount > 0) add("Offline changes are still pending sync; reconcile after sync completes.")
                if (diff < 0) {
                    add("Recorded stock is lower than movement history — check for unlogged damaged/expired write-offs or missing manual adjustment notes.")
                } else {
                    add("Recorded stock is higher than movement history — check for an unrecorded opening stock edit, purchase receipt, or customer return.")
                }
                add("Confirm physically on shelf before recording any adjustment.")
            }

            list.add(
                StockDiscrepancyItem(
                    productId = p.id,
                    productName = p.name,
                    unit = p.unit,
                    openingStock = roundTwo(opening),
                    purchasesIn = roundTwo(purchases),
                    salesOut = roundTwo(sales),
                    returnsIn = roundTwo(returns),
                    damagedOut = roundTwo(damaged),
                    expiredOut = roundTwo(expired),
                    manualAdjustDelta = roundTwo(manual),
                    expectedStock = expected,
                    recordedStock = roundTwo(p.stockQty),
                    difference = diff,
                    lastUpdatedMillis = moves.last().timestampMillis,
                    relevantMovementCount = moves.size,
                    possibleExplanations = explanations
                )
            )
        }
        return list
    }

    private fun computeExpiryBeforeSell(
        product: Product,
        batches: List<StockBatch>,
        todayIso: String,
        expiry15Iso: String,
        usableStock: Double,
        avgDailyDemand: Double
    ): ExpiryBeforeSellWarning? {
        val soonBatches = batches.filter {
            it.qtyRemaining > 0.001 && it.expiryDate.length >= 10 && it.expiryDate.take(10) in todayIso..expiry15Iso
        }
        val (expQty, earliestIso) = if (soonBatches.isNotEmpty()) {
            soonBatches.sumOf { it.qtyRemaining } to soonBatches.minOf { it.expiryDate.take(10) }
        } else if (product.expiryDate.length >= 10 && product.expiryDate.take(10) in todayIso..expiry15Iso && usableStock > 0.001) {
            usableStock to product.expiryDate.take(10)
        } else {
            return null
        }

        val daysLeft = (daysBetweenIst(todayIso, earliestIso) ?: return null).coerceAtLeast(0)
        val expectedSell = roundTwo(avgDailyDemand * daysLeft)
        val atRisk = roundTwo((expQty - expectedSell).coerceAtLeast(0.0))
        if (atRisk <= 0.01) return null

        return ExpiryBeforeSellWarning(
            productId = product.id,
            productName = product.name,
            unit = product.unit,
            expiringQty = roundTwo(expQty),
            earliestExpiryIso = earliestIso,
            daysToExpiry = daysLeft,
            avgDailyDemand = avgDailyDemand,
            expectedSalesBeforeExpiry = expectedSell,
            atRiskQty = atRisk
        )
    }

    private fun computeInventoryHealth(
        products: List<Product>,
        demandList: List<ProductDemandMetrics>,
        reorderPlans: List<SmartReorderPlan>,
        expiryWarnings: List<ExpiryBeforeSellWarning>,
        batchesByProduct: Map<String, List<StockBatch>>,
        todayIso: String
    ): InventoryHealthBreakdown {
        val total = products.size
        val completeCount = products.count { it.purchasePrice > 0.001 && it.sellingPrice > 0.001 && it.minStock >= 0.0 }
        if (total == 0 || completeCount == 0) {
            return InventoryHealthBreakdown(
                overallScore = null,
                statusLabel = "Insufficient data",
                isSufficientData = false,
                factors = emptyList(),
                formulaExplanation = "Requires at least 1 product with recorded purchase & selling prices.",
                totalSkus = total,
                outOfStockCount = 0,
                excessStockCount = 0,
                expiringOrExpiredCount = 0,
                deadStockCount = 0,
                reorderCoveredCount = 0,
                completeRecordCount = completeCount
            )
        }

        val outCount = products.count { it.stockQty <= 0.001 }
        val excessCount = demandList.count { m ->
            m.avgDailyDemand > 0.01 && m.product.stockQty > m.avgDailyDemand * InventoryDemandRules.EXCESS_STOCK_DAYS_COVER
        }
        val expiredOrSoonIds = HashSet<String>()
        for (p in products) {
            val batches = batchesByProduct[p.id].orEmpty()
            val hasExpiredProd = p.stockQty > 0.001 && p.expiryDate.length >= 10 && p.expiryDate.take(10) < todayIso
            val hasExpiredBatch = batches.any { it.qtyRemaining > 0.001 && it.expiryDate.length >= 10 && it.expiryDate.take(10) < todayIso }
            if (hasExpiredProd || hasExpiredBatch) expiredOrSoonIds.add(p.id)
        }
        expiryWarnings.forEach { expiredOrSoonIds.add(it.productId) }
        val expCount = expiredOrSoonIds.size

        val deadCount = demandList.count { it.product.stockQty > 0.001 && it.units30d <= 0.001 }
        val needsReorderCount = reorderPlans.count { it.recommendedQty > 0.0 }
        val coveredCount = reorderPlans.count { it.recommendedQty <= 0.0 || it.isBlockedByPendingPo }

        fun pctGood(badCount: Int): Int = ((1.0 - (badCount.toDouble() / total.toDouble())) * 100.0).roundToInt().coerceIn(0, 100)

        val sStockout = pctGood(outCount)
        val sExcess = pctGood(excessCount)
        val sExpiry = pctGood(expCount)
        val sDead = pctGood(deadCount)
        val sReorder = ((coveredCount.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        val sComplete = ((completeCount.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)

        val overall = (
            sStockout * 0.25 +
                sExcess * 0.15 +
                sExpiry * 0.20 +
                sDead * 0.15 +
                sReorder * 0.15 +
                sComplete * 0.10
            ).roundToInt().coerceIn(0, 100)

        val status = when {
            overall >= 80 -> "Strong"
            overall >= 60 -> "Needs Attention"
            else -> "At Risk"
        }

        val factors = listOf(
            HealthFactorScore("Stockout Exposure", 25, sStockout, "$outCount/$total out of stock", "1 - (outOfStock / totalSKUs)"),
            HealthFactorScore("Expiry Exposure", 20, sExpiry, "$expCount/$total expired/at-risk", "1 - (expiredOrAtRisk / totalSKUs)"),
            HealthFactorScore("Excess Stock", 15, sExcess, "$excessCount/$total >90d cover", "1 - (excessSKUs / totalSKUs)"),
            HealthFactorScore("Dead Stock (30d)", 15, sDead, "$deadCount/$total zero-sale stocked", "1 - (deadSKUs / totalSKUs)"),
            HealthFactorScore("Reorder Coverage", 15, sReorder, "$coveredCount/$total covered ($needsReorderCount need PO)", "coveredSKUs / totalSKUs"),
            HealthFactorScore("Record Completeness", 10, sComplete, "$completeCount/$total cost+price complete", "completeSKUs / totalSKUs")
        )

        return InventoryHealthBreakdown(
            overallScore = overall,
            statusLabel = status,
            isSufficientData = true,
            factors = factors,
            formulaExplanation = "Weighted score = 25% Stockout + 20% Expiry + 15% Excess + 15% Dead + 15% Reorder + 10% Completeness.",
            totalSkus = total,
            outOfStockCount = outCount,
            excessStockCount = excessCount,
            expiringOrExpiredCount = expCount,
            deadStockCount = deadCount,
            reorderCoveredCount = coveredCount,
            completeRecordCount = completeCount
        )
    }

    private fun pctChangeOrNull(current: Double, previous: Double): Double? {
        if (previous <= 0.001) return null
        return roundTwo(((current - previous) / previous) * 100.0)
    }
}
