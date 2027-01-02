package com.example.core

import com.example.data.PoLineParsed
import com.example.data.decodeBillLine
import java.util.UUID

/**
 * Component 3 of the Sinchan Business Brain: SinchanQueryEngine.
 * Executes parsed Hindi/Hinglish/English questions against verified BusinessDataProvider
 * snapshots and BusinessAnalysisEngine reports without duplicating financial formulas.
 */
object SinchanQueryEngine {

    fun suggestedQuestions(): List<String> = listOf(
        "Aaj meri kitni sale hui?",
        "Aaj kitna paisa collect hua?",
        "Aaj ka profit kitna hai?",
        "Is mahine ka performance kaisa hai?",
        "Kal ke comparison mein sales kitni badhi?",
        "Kaunse products nahi bik rahe?",
        "Kaunse products reorder karne hain?",
        "Kitna customer udhaar pending hai?",
        "Kis supplier ka payment pending hai?",
        "Kaunse products expire hone wale hain?",
        "Meri shop mein sabse badi problem kya hai?",
        "Mujhe aaj kya karna chahiye?",
        "What should I purchase this week?",
        "Which products have increasing demand?",
        "Which supplier has the best recorded price?",
        "Which products have possible stock discrepancies?",
        "What is my inventory health?",
        "Mere regular customers kaun hain?",
        "Kaunse customers kaafi din se nahi aaye?",
        "Mere repeat customers kaun hain?",
        "Is month kitne naye customers aaye?",
        "Kin customers ko follow-up karna chahiye?",
        "How much verified udhaar do I have?",
        "Which credit bills are unverified?",
        "Are there any disputed udhaar transactions?"
    )

    fun answer(
        rawQuery: String,
        ctx: BiBusinessContext,
        report: BiDeepAnalysisReport,
        defaultRange: BiDateRange = BiDateRange.TODAY
    ): BiChatMessage {
        val parsed = SinchanIntentParser.parse(
            rawQuery = rawQuery,
            products = ctx.products,
            customers = ctx.customers,
            suppliers = ctx.suppliers,
            fallbackRange = defaultRange
        )
        return executeParsed(parsed, ctx, report)
    }

    fun executeParsed(
        parsed: SinchanBiParsedQuery,
        ctx: BiBusinessContext,
        report: BiDeepAnalysisReport
    ): BiChatMessage {
        val lang = parsed.detectedLanguage
        val dash = ctx.dashboardSnapshot
        val t = dash.todaySummary
        val fresh = ctx.freshnessLabel
        val msgId = "bi_${UUID.randomUUID().toString().take(8)}"

        if (parsed.intent == BiQueryIntent.CLARIFICATION_NEEDED) {
            return SinchanResponseFormatter.formatMessage(
                id = msgId,
                lang = lang,
                intent = parsed.intent,
                dateRange = parsed.dateRange,
                headline = parsed.clarificationPrompt,
                blocks = listOf(
                    BiAnswerBlock(
                        BiEvidenceKind.UNAVAILABLE_DATA,
                        SinchanResponseFormatter.tr(lang, "Clear karne ki zaroorat", "स्पष्टीकरण आवश्यक", "Clarification needed"),
                        parsed.clarificationPrompt
                    )
                ),
                basis = "Ambiguity guard: no guess made.",
                freshness = fresh,
                candidates = parsed.candidates,
                ttsSummary = parsed.clarificationPrompt,
                nowMs = ctx.nowMs
            )
        }

        return when (parsed.intent) {
            BiQueryIntent.TODAY_SALES -> {
                val isYest = parsed.dateRange == BiDateRange.YESTERDAY
                val perf = dash.performance.todayVsYesterday
                val salesAmt = if (isYest) perf.previousSales else t.netSales
                val billCnt = if (isYest) perf.previousBills else t.billCount
                val headline = if (isYest) {
                    SinchanResponseFormatter.tr(
                        lang,
                        "Kal (${perf.previousRangeLabel}) net sales ${formatInr(salesAmt)} thi ($billCnt bills).",
                        "कल (${perf.previousRangeLabel}) कुल नेट बिक्री ${formatInr(salesAmt)} थी ($billCnt बिल)।",
                        "Yesterday (${perf.previousRangeLabel}) net sales were ${formatInr(salesAmt)} across $billCnt bill(s)."
                    )
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "Aaj (${t.dateLabel}) net sales ${formatInr(t.netSales)} hai across ${t.billCount} bill(s).",
                        "आज (${t.dateLabel}) कुल नेट बिक्री ${formatInr(t.netSales)} है (${t.billCount} बिल)।",
                        "Today's net sales (${t.dateLabel}) are ${formatInr(t.netSales)} across ${t.billCount} bill(s)."
                    )
                }
                val blocks = buildList {
                    add(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Net Sales", "${formatInr(salesAmt)} • $billCnt active bill(s)"))
                    if (!isYest) {
                        add(BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Collections vs Credit", "Collected ${formatInr(t.totalCollections)} • Credit issued ${formatInr(t.creditSales)} • Returns ${formatInr(t.returnsAndRefunds)}"))
                        if (t.billCount > 0) {
                            add(BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Average Bill Value", formatInr(report.salesToday.averageBillValue)))
                        }
                    }
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = parsed.dateRange,
                    headline = headline, blocks = blocks,
                    basis = "Source: active non-returned bills minus partial refunds in Asia/Kolkata.",
                    freshness = fresh,
                    followUps = listOf("Aaj kitna paisa collect hua?", "Aaj ka profit kitna hai?", "Kal ke comparison mein sales kitni badhi?"),
                    links = listOf(BiNavigationLink("Open Reports", BiActionTarget.PROFIT_REPORTS), BiNavigationLink("Open POS", BiActionTarget.POS_BILLING)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.COLLECTIONS -> {
                val headline = SinchanResponseFormatter.tr(
                    lang,
                    "Aaj total ${formatInr(t.totalCollections)} collect hua: Cash ${formatInr(t.totalCashCollections)}, UPI ${formatInr(t.totalUpiCollections)} (recorded, not bank-verified).",
                    "आज कुल ${formatInr(t.totalCollections)} प्राप्त हुए: नकद ${formatInr(t.totalCashCollections)}, UPI ${formatInr(t.totalUpiCollections)} (बैंक-सत्यापित नहीं)।",
                    "Today's recorded collections total ${formatInr(t.totalCollections)}: Cash ${formatInr(t.totalCashCollections)}, UPI ${formatInr(t.totalUpiCollections)} (not bank-verified)."
                )
                val blocks = listOf(
                    BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Cash Collections", "Bills ${formatInr(t.cashBillCollections)} + Udhaar recovery ${formatInr(t.udhaarRecoveredCash)} = ${formatInr(t.totalCashCollections)}"),
                    BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "UPI Collections (unverified)", "Bills ${formatInr(t.upiBillCollections)} + Udhaar recovery ${formatInr(t.udhaarRecoveredUpi)} = ${formatInr(t.totalUpiCollections)}"),
                    BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Split & Credit Kept Separate", "${t.splitBillCount} split bill(s) • Credit issued ${formatInr(t.creditSales)}")
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = headline, blocks = blocks,
                    basis = "Split payments override bill paidAmount to avoid double counting. Unverified UPI notifications (${t.unverifiedUpiAlertCount}) are excluded.",
                    freshness = fresh,
                    followUps = listOf("Kitna customer udhaar pending hai?", "Aaj meri kitni sale hui?"),
                    links = listOf(BiNavigationLink("UPI Alerts", BiActionTarget.UPI_ALERTS), BiNavigationLink("Cash Closing", BiActionTarget.CASH_CLOSING)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.PROFIT_MARGIN -> {
                val pIntel = if (parsed.dateRange == BiDateRange.MONTH_30D || parsed.dateRange == BiDateRange.ALL_TIME) report.profit30d else report.profitToday
                val rangeLbl = if (pIntel === report.profit30d) "30 days" else "Today"
                val headline = if (pIntel.hasReliableOverallCost && pIntel.grossProfit != null) {
                    SinchanResponseFormatter.tr(
                        lang,
                        "$rangeLbl gross profit ${formatInr(pIntel.grossProfit)} hai; expenses ke baad net profit ${formatInr(pIntel.netProfitAfterExpenses ?: 0.0)}.",
                        "$rangeLbl का ग्रॉस प्रॉफिट ${formatInr(pIntel.grossProfit)} है और खर्चों के बाद नेट प्रॉफिट ${formatInr(pIntel.netProfitAfterExpenses ?: 0.0)} है।",
                        "$rangeLbl gross profit is ${formatInr(pIntel.grossProfit)}; net profit after expenses is ${formatInr(pIntel.netProfitAfterExpenses ?: 0.0)}."
                    )
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "$rangeLbl ka profit calculate karna abhi unavailable hai kyunki ${pIntel.missingCostBillCount}/${pIntel.totalActiveBillCount} bills mein purchase cost missing hai.",
                        "$rangeLbl का प्रॉफिट अभी उपलब्ध नहीं है क्योंकि ${pIntel.missingCostBillCount}/${pIntel.totalActiveBillCount} बिलों में खरीद लागत दर्ज नहीं है।",
                        "Profit for $rangeLbl is unavailable because ${pIntel.missingCostBillCount} of ${pIntel.totalActiveBillCount} active bill(s) are missing reliable purchase-cost data."
                    )
                }
                val blocks = buildList {
                    if (pIntel.hasReliableOverallCost && pIntel.grossProfit != null) {
                        add(BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Gross / Net Profit", "Gross ${formatInr(pIntel.grossProfit)} • Net ${formatInr(pIntel.netProfitAfterExpenses ?: 0.0)}"))
                    } else {
                        add(BiAnswerBlock(BiEvidenceKind.UNAVAILABLE_DATA, "Missing Cost Data", "Purchase cost is 0 or missing on ${pIntel.missingCostBillCount} bill(s). No estimated margin fabricated."))
                    }
                    if (pIntel.totalDiscountImpact > 0.01) {
                        add(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Discount Impact", formatInr(pIntel.totalDiscountImpact)))
                    }
                    if (pIntel.belowCostProducts.isNotEmpty()) {
                        add(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Selling Below Cost", pIntel.belowCostProducts.take(4).joinToString(", ") { it.name }))
                    }
                    if (pIntel.lowMarginProducts.isNotEmpty()) {
                        add(BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Low Margin (<5%)", pIntel.lowMarginProducts.take(4).joinToString(", ") { "${it.productName} (${it.marginPercent}%)" }))
                    }
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = parsed.dateRange,
                    headline = headline, blocks = blocks,
                    basis = "Evaluated strictly from bill lines & product purchase prices in IST. Zero-cost bills block profit calculation instead of showing fake 100% margin.",
                    freshness = fresh,
                    references = pIntel.belowCostProducts.take(3).map { it.name },
                    followUps = listOf("Kaunse products reorder karne hain?", "Meri shop mein sabse badi problem kya hai?"),
                    links = listOf(BiNavigationLink("Profit Reports", BiActionTarget.PROFIT_REPORTS), BiNavigationLink("Update Costs", BiActionTarget.INVENTORY_ALL)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.PERIOD_PERFORMANCE -> {
                val (sIntel, comp) = when (parsed.dateRange) {
                    BiDateRange.WEEK_7D -> report.sales7d to dash.performance.thisWeekVsLastWeek
                    BiDateRange.MONTH_30D, BiDateRange.ALL_TIME -> report.sales30d to dash.performance.thisMonthVsLastMonth
                    else -> report.salesToday to dash.performance.todayVsYesterday
                }
                val deltaStr = comp.salesDeltaPercent?.let { "${if (it > 0) "+" else ""}${it.toInt()}%" } ?: "no baseline"
                val headline = SinchanResponseFormatter.tr(
                    lang,
                    "${comp.currentRangeLabel}: sales ${formatInr(sIntel.totalSales)} ($deltaStr vs previous period), ${sIntel.billCount} bills, avg bill ${formatInr(sIntel.averageBillValue)}.",
                    "${comp.currentRangeLabel}: बिक्री ${formatInr(sIntel.totalSales)} (पिछली अवधि की तुलना में $deltaStr), ${sIntel.billCount} बिल, औसत बिल ${formatInr(sIntel.averageBillValue)}।",
                    "${comp.currentRangeLabel}: sales ${formatInr(sIntel.totalSales)} ($deltaStr vs previous period), ${sIntel.billCount} bill(s), average bill ${formatInr(sIntel.averageBillValue)}."
                )
                val blocks = buildList {
                    add(BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Sales & Collections", "Sales ${formatInr(sIntel.totalSales)} • Collections ${formatInr(sIntel.totalCollections)} • Credit ${formatInr(sIntel.creditSales)}"))
                    if (sIntel.bestSellers.isNotEmpty()) {
                        add(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Top Products", sIntel.bestSellers.take(3).joinToString(", ") { "${it.productName} (${formatInr(it.revenue, false)})" }))
                    }
                    if (sIntel.decliningProducts.isNotEmpty()) {
                        add(BiAnswerBlock(BiEvidenceKind.ESTIMATED_TREND, "Declining Products (≥25% drop)", sIntel.decliningProducts.take(3).joinToString(", ") { "${it.productName} (${it.deltaPercent?.toInt()}%)" }))
                    }
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = parsed.dateRange,
                    headline = headline, blocks = blocks,
                    basis = "Compared ${comp.currentRangeLabel} vs ${comp.previousRangeLabel} (Asia/Kolkata). Top product share: ${sIntel.topProductConcentrationPercent}%.",
                    freshness = fresh,
                    followUps = listOf("Kaunse products nahi bik rahe?", "Aaj ka profit kitna hai?"),
                    links = listOf(BiNavigationLink("Full Reports", BiActionTarget.PROFIT_REPORTS)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.PERIOD_COMPARISON -> {
                val comp = when (parsed.dateRange) {
                    BiDateRange.WEEK_7D -> dash.performance.thisWeekVsLastWeek
                    BiDateRange.MONTH_30D -> dash.performance.thisMonthVsLastMonth
                    else -> dash.performance.todayVsYesterday
                }
                val headline = if (!comp.hasPreviousBaseline) {
                    SinchanResponseFormatter.tr(
                        lang,
                        "${comp.previousRangeLabel} mein koi recorded sale nahi thi, isliye percentage comparison unavailable hai.",
                        "${comp.previousRangeLabel} में कोई रिकॉर्डेड बिक्री नहीं थी, इसलिए प्रतिशत तुलना उपलब्ध नहीं है।",
                        "There is no baseline data in ${comp.previousRangeLabel}, so percentage change is unavailable."
                    )
                } else {
                    val delta = comp.salesDeltaPercent?.let { "${if (it > 0) "+" else ""}${it.toInt()}%" } ?: "unavailable"
                    SinchanResponseFormatter.tr(
                        lang,
                        "${comp.label}: ${formatInr(comp.currentSales)} vs ${formatInr(comp.previousSales)} ($delta). Bills: ${comp.currentBills} vs ${comp.previousBills}.",
                        "${comp.label}: ${formatInr(comp.currentSales)} बनाम ${formatInr(comp.previousSales)} ($delta)। बिल: ${comp.currentBills} बनाम ${comp.previousBills}।",
                        "${comp.label}: ${formatInr(comp.currentSales)} vs ${formatInr(comp.previousSales)} ($delta). Bills: ${comp.currentBills} vs ${comp.previousBills}."
                    )
                }
                val blocks = listOf(
                    if (comp.hasPreviousBaseline) {
                        BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Collections Delta", "${formatInr(comp.currentCollections)} vs ${formatInr(comp.previousCollections)}")
                    } else {
                        BiAnswerBlock(BiEvidenceKind.UNAVAILABLE_DATA, "Missing Baseline", "Previous period had 0 active bills/sales.")
                    }
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = parsed.dateRange,
                    headline = headline, blocks = blocks,
                    basis = "Asia/Kolkata boundaries: ${comp.currentRangeLabel} vs ${comp.previousRangeLabel}.",
                    freshness = fresh,
                    followUps = listOf("Is mahine ka performance kaisa hai?", "Meri shop mein sabse badi problem kya hai?"),
                    links = listOf(BiNavigationLink("Open Reports", BiActionTarget.PROFIT_REPORTS)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.BEST_SELLERS -> {
                val list = report.sales30d.bestSellers
                val headline = if (list.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Pichle 30 din mein koi billed product sale nahi mili.", "पिछले 30 दिनों में कोई बिल की गई बिक्री नहीं मिली।", "No billed product sales recorded in the last 30 days.")
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "Top sellers (30d): ${list.take(4).joinToString(", ") { "${it.productName} (${formatInr(it.revenue, false)})" }}.",
                        "टॉप सेलिंग प्रोडक्ट (30 दिन): ${list.take(4).joinToString(", ") { "${it.productName} (${formatInr(it.revenue, false)})" }}।",
                        "Top sellers (30d): ${list.take(4).joinToString(", ") { "${it.productName} (${formatInr(it.revenue, false)})" }}."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.MONTH_30D,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Sales Concentration", "Top product represents ${report.sales30d.topProductConcentrationPercent}% of billed item revenue.")),
                    basis = "Aggregated from active non-returned bill lines across last 30 IST days.",
                    freshness = fresh,
                    references = list.take(4).map { it.productName },
                    followUps = listOf("Kaunse products nahi bik rahe?", "Aaj ka profit kitna hai?"),
                    links = listOf(BiNavigationLink("Open Inventory", BiActionTarget.INVENTORY_ALL)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.DECLINING_PRODUCTS -> {
                val dec = report.sales7d.decliningProducts
                val headline = if (dec.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Kisi bhi product mein ≥25% 7-day sales decline nahi mila.", "किसी भी प्रोडक्ट में पिछले 7 दिनों में ≥25% बिक्री गिरावट नहीं दिखी।", "No products declined by ≥25% compared with the previous 7-day period.")
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "${dec.size} product(s) ki 7-day sale ≥25% giri hai: ${dec.take(4).joinToString(", ") { "${it.productName} (${it.deltaPercent?.toInt()}%)" }}.",
                        "${dec.size} प्रोडक्ट की 7-दिन की बिक्री ≥25% गिरी है: ${dec.take(4).joinToString(", ") { "${it.productName} (${it.deltaPercent?.toInt()}%)" }}।",
                        "${dec.size} product(s) declined ≥25% in the last 7 days: ${dec.take(4).joinToString(", ") { "${it.productName} (${it.deltaPercent?.toInt()}%)" }}."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.WEEK_7D,
                    headline = headline,
                    blocks = listOf(
                        BiAnswerBlock(BiEvidenceKind.ESTIMATED_TREND, "7-Day Comparison", if (dec.isEmpty()) "No decline alerts triggered." else dec.take(4).joinToString("; ") { "${it.productName}: ${formatInr(it.currentRevenue, false)} vs ${formatInr(it.previousRevenue, false)}" }),
                        BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "Suggestion", "Check shelf availability and recent purchase prices before reordering.")
                    ),
                    basis = "Balanced threshold: ≥25% drop comparing last 7 IST days vs prior 7 IST days.",
                    freshness = fresh,
                    references = dec.take(4).map { it.productName },
                    links = listOf(BiNavigationLink("Check Inventory", BiActionTarget.INVENTORY_ALL)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.DEAD_STOCK -> {
                val dead = report.inventory.deadStock30d
                val headline = if (dead.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Pichle 30 din mein koi dead stock nahi hai.", "पिछले 30 दिनों में कोई डेड स्टॉक नहीं मिला।", "No dead stock detected in the last 30 days.")
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "${dead.size} stocked product(s) pichle 30 din mein nahi bike: ${dead.take(4).joinToString(", ") { it.name }}.",
                        "पिछले 30 दिनों में ${dead.size} स्टॉक प्रोडक्ट नहीं बिके: ${dead.take(4).joinToString(", ") { it.name }}।",
                        "${dead.size} stocked product(s) had zero sales in the last 30 days: ${dead.take(4).joinToString(", ") { it.name }}."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.MONTH_30D,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "Suggestion", "Pause repeat ordering and check display placement or expiry dates first.")),
                    basis = "Checked ${ctx.products.size} SKU(s) against active bill lines in last 30 IST days.",
                    freshness = fresh,
                    references = dead.take(4).map { it.name },
                    links = listOf(BiNavigationLink("Open Dead Stock", BiActionTarget.INVENTORY_DEAD_STOCK)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.REORDER_LOW_STOCK, BiQueryIntent.ACTION_DRAFT_PO -> {
                val sug = dash.inventory.topReorderSuggestions
                val headline = if (sug.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Sabhi products apni minimum stock limit se upar hain.", "सभी प्रोडक्ट न्यूनतम स्टॉक स्तर से ऊपर हैं।", "All tracked products are above their minimum stock threshold.")
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "${dash.inventory.reorderSuggestionCount} product(s) reorder karne hain (${report.inventory.outOfStockCount} out, ${report.inventory.lowStockCount} low): ${sug.take(4).joinToString(", ") { "${it.product.name} (+${formatQty(it.suggestedQty)})" }}.",
                        "${dash.inventory.reorderSuggestionCount} प्रोडक्ट रीऑर्डर करने हैं (${report.inventory.outOfStockCount} खत्म, ${report.inventory.lowStockCount} कम): ${sug.take(4).joinToString(", ") { "${it.product.name} (+${formatQty(it.suggestedQty)})" }}।",
                        "${dash.inventory.reorderSuggestionCount} product(s) need restocking (${report.inventory.outOfStockCount} out, ${report.inventory.lowStockCount} low): ${sug.take(4).joinToString(", ") { "${it.product.name} (+${formatQty(it.suggestedQty)})" }}."
                    )
                }
                val preview = if (sug.isNotEmpty()) {
                    val sup = ctx.suppliers.firstOrNull()
                    val poLines = sug.take(8).map { PoLineParsed(it.product.id, it.product.name, it.suggestedQty, it.product.purchasePrice) }
                    val est = roundTwo(poLines.sumOf { it.qty * it.unitCost })
                    BiActionPreview(
                        id = "prev_po_${ctx.nowMs}",
                        title = "Draft Reorder Purchase Order",
                        description = "Prepare a local DRAFT PO for ${poLines.size} low/out-of-stock item(s) under ${sup?.name ?: "Primary Supplier"}.",
                        impactSummary = "Creates PO draft only after your confirmation. No money deducted. Est. cost: ${if (est > 0.01) formatInr(est) else "Unavailable"}.",
                        kind = BiActionPreviewKind.DRAFT_REORDER_PO,
                        supplierId = sup?.id ?: "general_supplier",
                        supplierName = sup?.name ?: "Primary Supplier",
                        estimatedCost = est,
                        poLines = poLines
                    )
                } else null
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "Suggestion Only", "Tap Preview Draft PO below to review and confirm manually before saving.")),
                    basis = "Min-stock comparison + 30-day sales velocity across ${ctx.products.size} SKU(s).",
                    freshness = fresh,
                    references = sug.take(4).map { it.product.name },
                    links = listOf(BiNavigationLink("Low Stock", BiActionTarget.INVENTORY_LOW), BiNavigationLink("Out of Stock", BiActionTarget.INVENTORY_OUT_OF_STOCK)),
                    actionPreview = preview,
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.EXPIRY_CHECK -> {
                val exp = report.inventory.expiring15d
                val expired = report.inventory.expiredProducts
                val headline = if (exp.isEmpty() && expired.isEmpty() && report.inventory.expiredBatches.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Agle 15 din mein koi product expire nahi ho raha hai.", "अगले 15 दिनों में कोई प्रोडक्ट एक्सपायर नहीं हो रहा है।", "No stocked products are expired or expiring within the next 15 days.")
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "${expired.size + report.inventory.expiredBatches.size} expired aur ${exp.size} products agle 15 din mein expire hone wale hain.",
                        "${expired.size + report.inventory.expiredBatches.size} एक्सपायर और ${exp.size} प्रोडक्ट अगले 15 दिनों में एक्सपायर होने वाले हैं।",
                        "${expired.size + report.inventory.expiredBatches.size} expired record(s) and ${exp.size} product(s) expiring within 15 days."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = headline,
                    blocks = listOf(
                        BiAnswerBlock(
                            BiEvidenceKind.ACTUAL_FACT,
                            "Expiry Dates (IST)",
                            (expired.take(3).map { "Expired: ${it.name} (${it.expiryDate})" } + exp.take(3).map { "Soon: ${it.name} (${it.expiryDate})" })
                                .joinToString("; ").ifBlank { "No matching records" }
                        )
                    ),
                    basis = "Compared against ${report.businessDateIso} (Asia/Kolkata), window = 15 days.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Open Expiring", BiActionTarget.INVENTORY_EXPIRING_15), BiNavigationLink("Open Expired", BiActionTarget.INVENTORY_EXPIRED)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.CUSTOMER_UDHAAR -> {
                val c = report.customers
                val headline = SinchanResponseFormatter.tr(
                    lang,
                    "Total customer udhaar pending ${formatInr(c.totalPendingDues)} hai across ${c.customersWithDues.size} customer account(s).",
                    "कुल बकाया ग्राहक उधार ${formatInr(c.totalPendingDues)} है (${c.customersWithDues.size} ग्राहक खाते)।",
                    "Total pending customer dues are ${formatInr(c.totalPendingDues)} across ${c.customersWithDues.size} account(s)."
                )
                val blocks = buildList {
                    add(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Top Pending Balances", c.customersWithDues.take(4).joinToString(", ") { "${it.name}: ${formatInr(it.udhaarBalance)}" }.ifBlank { "None pending" }))
                    add(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Recent Repayments (30d)", "${c.recentRepaymentsCount} payment(s) totaling ${formatInr(c.recentRepaymentsTotal)}"))
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline, blocks = blocks,
                    basis = "Read directly from customer Khata balances (${c.totalCustomers} customers). No character/risk labeling applied.",
                    freshness = fresh,
                    references = c.customersWithDues.take(4).map { it.name },
                    links = listOf(BiNavigationLink("Open Khata", BiActionTarget.KHATA_CUSTOMERS)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.CUSTOMER_DETAIL -> {
                val cust = parsed.matchedCustomer!!
                val bills = ctx.bills.filter { it.customerId == cust.id && it.status != "RETURNED" }
                val headline = "${cust.name}: pending udhaar ${formatInr(cust.udhaarBalance)}, ${bills.size} bill(s), loyalty ${cust.loyaltyPoints} pts."
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline,
                    blocks = listOf(
                        BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Account Record", "Total billed ${formatInr(bills.sumOf { it.totalAmount })} • Paid ${formatInr(bills.sumOf { it.paidAmount })} • Balance ${formatInr(cust.udhaarBalance)}")
                    ),
                    basis = "Local customer record and linked non-returned bills.",
                    freshness = fresh,
                    references = listOf(cust.name),
                    links = listOf(BiNavigationLink("Open Khata", BiActionTarget.KHATA_CUSTOMERS)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.LOYALTY_SUMMARY -> {
                val c = report.customers
                val headline = SinchanResponseFormatter.tr(
                    lang,
                    "${c.loyaltyMembersCount} customers ke paas total ${c.totalLoyaltyPoints} loyalty points active hain.",
                    "${c.loyaltyMembersCount} ग्राहकों के पास कुल ${c.totalLoyaltyPoints} लॉयल्टी पॉइंट्स हैं।",
                    "${c.loyaltyMembersCount} customer(s) hold a total of ${c.totalLoyaltyPoints} active loyalty points."
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Repeat Buyers", "${c.repeatCustomersCount} customer(s) have 2+ billed purchases.")),
                    basis = "Derived from local customer loyalty balances and bill counts.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Open Loyalty", BiActionTarget.LOYALTY)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.SUPPLIER_DUES -> {
                val s = report.suppliers
                val headline = if (s.pendingSuppliers.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Kisi bhi supplier ka payment pending nahi hai.", "किसी भी सप्लायर का पेमेंट बाकी नहीं है।", "No pending supplier payments recorded.")
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "Total supplier dues ${formatInr(s.totalOutstanding)} hain (${s.pendingSuppliers.size} supplier): ${s.pendingSuppliers.take(4).joinToString(", ") { "${it.name} (${formatInr(it.outstandingBalance, false)})" }}.",
                        "कुल सप्लायर बकाया ${formatInr(s.totalOutstanding)} है (${s.pendingSuppliers.size} सप्लायर)।",
                        "Pending supplier payments total ${formatInr(s.totalOutstanding)} across ${s.pendingSuppliers.size} supplier(s)."
                    )
                }
                val blocks = buildList {
                    if (s.priceComparisons.isNotEmpty()) {
                        add(BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Supplier Price Spread", s.priceComparisons.take(2).joinToString("; ") { "${it.productName}: ${it.lowestSupplier} ${formatInr(it.lowestPrice)} vs ${it.highestSupplier} ${formatInr(it.highestPrice)}" }))
                    }
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline, blocks = blocks,
                    basis = "Read from local supplier accounts and non-returned purchase orders.",
                    freshness = fresh,
                    references = s.pendingSuppliers.take(4).map { it.name },
                    links = listOf(BiNavigationLink("Open Suppliers", BiActionTarget.KHATA_SUPPLIERS)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.SUPPLIER_DETAIL -> {
                val sup = parsed.matchedSupplier!!
                val pos = ctx.purchaseOrders.filter { it.supplierId == sup.id || it.supplierName.equals(sup.name, true) }
                val headline = "${sup.name}: pending payment ${formatInr(sup.outstandingBalance)}, ${pos.size} PO(s) totaling ${formatInr(pos.sumOf { it.totalAmount })}."
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Supplier Record", "Phone: ${sup.phone.ifBlank { "Not set" }} • Category: ${sup.category.ifBlank { "General" }}")),
                    basis = "Local supplier record and matching purchase orders.",
                    freshness = fresh,
                    references = listOf(sup.name),
                    links = listOf(BiNavigationLink("Open Suppliers", BiActionTarget.KHATA_SUPPLIERS)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.EXPENSE_ANALYSIS -> {
                val e = report.expenses
                val headline = SinchanResponseFormatter.tr(
                    lang,
                    "Aaj expenses ${formatInr(e.todayExpenses)}, 7d ${formatInr(e.weekExpenses)}, aur 30d ${formatInr(e.monthExpenses)} hain." +
                        if (e.isSpikeDetected) " Aaj unusual spike detected hai (≥1.5× avg ${formatInr(e.avgDailyBaseline)})." else "",
                    "आज का खर्च ${formatInr(e.todayExpenses)}, 7 दिन ${formatInr(e.weekExpenses)}, और 30 दिन ${formatInr(e.monthExpenses)} है।",
                    "Expenses: Today ${formatInr(e.todayExpenses)}, 7d ${formatInr(e.weekExpenses)}, 30d ${formatInr(e.monthExpenses)}." +
                        if (e.isSpikeDetected) " Spike detected today (≥1.5× avg ${formatInr(e.avgDailyBaseline)})." else ""
                )
                val catStr = e.categoryTotals30d.entries.sortedByDescending { it.value }.take(4).joinToString(", ") { "${it.key} ${formatInr(it.value, false)}" }
                val blocks = buildList {
                    add(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Top Categories (30d)", catStr.ifBlank { "No expenses logged" }))
                    add(
                        e.expenseToProfitRatioPercent?.let {
                            BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Expense vs Gross Profit (30d)", "$it% of gross profit")
                        } ?: BiAnswerBlock(BiEvidenceKind.UNAVAILABLE_DATA, "Profit Impact", "Unavailable — incomplete cost data on 30d bills.")
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.MONTH_30D,
                    headline = headline, blocks = blocks,
                    basis = "Balanced spike rule: ≥1.5× previous 7-day active daily average.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("View Expenses", BiActionTarget.PROFIT_REPORTS)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.PRODUCT_DETAIL -> {
                val p = parsed.matchedProduct!!
                val sold30 = ctx.bills
                    .filter { it.status != "RETURNED" && it.status != "EXCHANGED" }
                    .flatMap { it.itemsSummary.mapNotNull(::decodeBillLine) }
                    .filter { it.productId == p.id }
                    .sumOf { it.qty }
                val marginBlock = if (p.purchasePrice > 0.001 && p.sellingPrice > 0.001) {
                    val m = roundTwo(((p.sellingPrice - p.purchasePrice) / p.sellingPrice) * 100.0)
                    BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Unit Margin", "${formatInr(p.sellingPrice - p.purchasePrice)} ($m%)")
                } else {
                    BiAnswerBlock(BiEvidenceKind.UNAVAILABLE_DATA, "Unit Margin", "Unavailable — purchase price not recorded.")
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = "${p.name}: stock ${formatQty(p.stockQty)} ${p.unit} (min ${formatQty(p.minStock)}), selling ${formatInr(p.sellingPrice)}, buy ${if (p.purchasePrice > 0.001) formatInr(p.purchasePrice) else "missing"}.",
                    blocks = listOf(marginBlock, BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Billed Qty / Expiry", "Qty in loaded bills: ${formatQty(sold30)} • Expiry: ${p.expiryDate.ifBlank { "Not set" }}")),
                    basis = "Local product record and bill lines.",
                    freshness = fresh,
                    references = listOf(p.name),
                    links = listOf(BiNavigationLink("Open Inventory", BiActionTarget.INVENTORY_ALL)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.ACTION_ADD_STOCK -> {
                val p = parsed.matchedProduct!!
                val qty = (parsed.qtyHint ?: 1.0).coerceAtLeast(1.0)
                val preview = BiActionPreview(
                    id = "prev_stock_${p.id}_${ctx.nowMs}",
                    title = "Add Stock: ${p.name}",
                    description = "Increase stock of ${p.name} from ${formatQty(p.stockQty)} to ${formatQty(p.stockQty + qty)} ${p.unit}.",
                    impactSummary = "Creates a confirmed PURCHASE stock adjustment and offline-durable sync mutation.",
                    kind = BiActionPreviewKind.ADD_STOCK,
                    productId = p.id,
                    productName = p.name,
                    qty = qty,
                    unit = p.unit
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = SinchanResponseFormatter.tr(
                        lang,
                        "${p.name} mein ${formatQty(qty)} ${p.unit} stock jodne se pehle confirm karein.",
                        "${p.name} में ${formatQty(qty)} ${p.unit} स्टॉक जोड़ने से पहले पुष्टि करें।",
                        "Please review and confirm adding ${formatQty(qty)} ${p.unit} to ${p.name}."
                    ),
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "Confirmation Required", "Sinchan never modifies stock automatically.")),
                    basis = "Preview generated from local catalog record.",
                    freshness = fresh,
                    references = listOf(p.name),
                    actionPreview = preview,
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.TRANSACTION_LOOKUP -> {
                val recent = ctx.bills.take(4)
                val headline = if (recent.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Abhi koi bill record nahi hai.", "अभी कोई बिल रिकॉर्ड नहीं है।", "No bills recorded yet.")
                } else {
                    "Latest ${recent.size} bill(s): ${recent.joinToString(", ") { "${it.billNumber} (${formatInr(it.totalAmount, false)} ${it.paymentMode})" }}."
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Loaded Bills", "${ctx.bills.size} bill(s) available locally.")),
                    basis = "Direct bill snapshot ordered newest first.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Open POS", BiActionTarget.POS_BILLING)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.SYNC_STATUS -> {
                val s = ctx.syncSummary
                val headline = SinchanResponseFormatter.tr(
                    lang,
                    if (s.failedCount > 0) "${s.failedCount} sync failed aur ${s.pendingCount} queued hain." else if (s.pendingCount > 0) "${s.pendingCount} local changes sync queue mein hain." else "Sab local changes synced hain.",
                    if (s.failedCount > 0) "${s.failedCount} सिंक फेल और ${s.pendingCount} कतार में हैं।" else if (s.pendingCount > 0) "${s.pendingCount} लोकल बदलाव सिंक कतार में हैं।" else "सभी लोकल बदलाव सिंक हो चुके हैं।",
                    if (s.failedCount > 0) "${s.failedCount} failed and ${s.pendingCount} queued sync mutations." else if (s.pendingCount > 0) "${s.pendingCount} local change(s) queued for sync." else "All local mutations are synced."
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Network", if (ctx.isOffline) "Offline mode (cached local records)" else "Online")),
                    basis = "Read from Room pending_sync_mutations summary.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Data Health", BiActionTarget.DATA_HEALTH)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.TOP_PROBLEM -> {
                val topRec = report.recommendations.firstOrNull()
                val headline = if (topRec == null) {
                    SinchanResponseFormatter.tr(
                        lang,
                        "Abhi aapki shop mein koi badi risk/problem detect nahi hui.",
                        "अभी आपकी दुकान में कोई बड़ी समस्या नहीं मिली।",
                        "No major business problems detected from your current local records."
                    )
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "Sabse badi priority: ${topRec.title}. ${topRec.whatIsHappening}",
                        "सबसे बड़ी समस्या/प्राथमिकता: ${topRec.title}। ${topRec.whatIsHappening}",
                        "Top priority issue: ${topRec.title}. ${topRec.whatIsHappening}"
                    )
                }
                val blocks = if (topRec != null) listOf(
                    BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Evidence", topRec.supportingRecords.joinToString("; ")),
                    BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "Suggested Action", topRec.suggestedAction)
                ) else emptyList()
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = headline, blocks = blocks,
                    basis = "Ranked across ${report.recommendations.size} rule-based recommendation(s).",
                    freshness = fresh,
                    followUps = listOf("Mujhe aaj kya karna chahiye?", "Kaunse products reorder karne hain?"),
                    links = if (topRec != null) listOf(BiNavigationLink(topRec.actionLabel, topRec.actionTarget)) else emptyList(),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.DAILY_PRIORITIES -> {
                val tasks = dash.actionTasks.take(4)
                val headline = if (tasks.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Aaj sab clear hai — koi urgent task pending nahi hai.", "आज सब ठीक है — कोई ज़रूरी काम बाकी नहीं है।", "All clear today — no urgent tasks pending.")
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "Aaj ki top priorities: ${tasks.joinToString("; ") { "${it.title} (${it.badgeText})" }}.",
                        "आज की मुख्य प्राथमिकताएँ: ${tasks.joinToString("; ") { "${it.title} (${it.badgeText})" }}।",
                        "Today's top priorities: ${tasks.joinToString("; ") { "${it.title} (${it.badgeText})" }}."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "Next Steps", "Review the Recommendations & Insights tabs for full supporting records.")),
                    basis = "Derived from ${dash.actionTasks.size} prioritized Daily Action Center task(s).",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Open Inventory", BiActionTarget.INVENTORY_LOW), BiNavigationLink("Cash Closing", BiActionTarget.CASH_CLOSING)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.INVENTORY_FORECAST_REORDER -> {
                val invRep = report.inventoryIntelligence
                val active = invRep.activeReorderSuggestions
                val headline = if (active.isEmpty()) {
                    SinchanResponseFormatter.tr(
                        lang,
                        "Is hafte koi naya purchase reorder urgent nahi hai (usable stock + pending PO target cover kar rahe hain).",
                        "इस हफ्ते किसी नए रीऑर्डर की तुरंत ज़रूरत नहीं है।",
                        "No new purchase reorder is urgently required this week based on usable stock and incoming pending POs."
                    )
                } else {
                    val summary = active.take(4).joinToString(", ") { "${it.product.name} (+${formatQty(it.recommendedQty)} ${it.product.unit})" }
                    SinchanResponseFormatter.tr(
                        lang,
                        "${active.size} product(s) is hafte reorder ke liye suggested hain: $summary.",
                        "इस हफ्ते ${active.size} प्रोडक्ट रीऑर्डर के लिए सुझाए गए हैं: $summary।",
                        "${active.size} product(s) are suggested for reorder this week: $summary."
                    )
                }
                val top = active.firstOrNull()
                val preview = if (active.isNotEmpty()) {
                    val firstSup = active.first()
                    val lines = active.take(8).map { it.toPoLine() }
                    val est = roundTwo(lines.sumOf { it.qty * it.unitCost })
                    BiActionPreview(
                        id = "prev_p8_po_${ctx.nowMs}",
                        title = "Draft Forecast Reorder PO",
                        description = "Prepare a local DRAFT PO for ${lines.size} item(s) using demand forecast (${invRep.leadTimeDaysUsed}d lead + ${invRep.reviewPeriodDaysUsed}d review).",
                        impactSummary = "Requires your manual confirmation before creating PO. No stock or money changed automatically. Est. cost: ${if (est > 0.01) formatInr(est) else "Unavailable"}.",
                        kind = BiActionPreviewKind.DRAFT_REORDER_PO,
                        supplierId = firstSup.supplierId,
                        supplierName = firstSup.supplierName,
                        estimatedCost = est,
                        poLines = lines
                    )
                } else null
                val blocks = listOf(
                    BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "1. Detected & 2. Historical Evidence", if (top != null) top.inputsSummary else "Evaluated ${invRep.reorderPlans.size} SKU(s) with expired/damaged stock excluded."),
                    BiAnswerBlock(if (top?.hasInsufficientHistory == false) BiEvidenceKind.ESTIMATED_TREND else BiEvidenceKind.UNAVAILABLE_DATA, "3. Forecast / Formula", top?.formulaExplanation ?: "No SKU fell below target stock after counting pending incoming POs."),
                    BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "4. Confidence", top?.confidence?.label ?: "Complete"),
                    BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "5. Recommended Action", "Review in Inventory Intelligence before approving a draft Purchase Order.")
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.WEEK_7D,
                    headline = headline, blocks = blocks,
                    basis = "Max(0, target - usable - incomingPendingPO). Expired & damaged stock excluded. ${invRep.freshnessLabel}.",
                    freshness = invRep.freshnessLabel,
                    links = listOf(BiNavigationLink("Inventory Intel", BiActionTarget.INVENTORY_INTELLIGENCE)),
                    actionPreview = preview,
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.INCREASING_DEMAND -> {
                val invRep = report.inventoryIntelligence
                val inc = invRep.increasingDemand
                val headline = if (inc.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Abhi kisi product mein ≥20% demand increase detect nahi hui.", "अभी किसी प्रोडक्ट में ≥20% मांग वृद्धि नहीं मिली।", "No products currently show a ≥20% demand increase from historical sales.")
                } else {
                    val topStr = inc.take(4).joinToString(", ") { "${it.product.name} (+${(it.change7dPercent ?: it.change30dPercent ?: 0.0).toInt()}%)" }
                    SinchanResponseFormatter.tr(lang, "${inc.size} product(s) ki demand badh rahi hai: $topStr.", "${inc.size} प्रोडक्ट की मांग बढ़ रही है: $topStr।", "${inc.size} product(s) show increasing demand: $topStr.")
                }
                val top = inc.firstOrNull()
                val blocks = listOf(
                    BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "1. Detected & 2. Historical Evidence", if (top != null) "${top.product.name}: 7d=${formatQty(top.units7d)} vs prev 7d=${formatQty(top.unitsPrev7d)} (${top.activeHistoryDays}d history)." else "Checked ${invRep.demandMetrics.size} SKU(s)."),
                    BiAnswerBlock(BiEvidenceKind.ESTIMATED_TREND, "3. Trend Calculation", "Demand change ≥20% vs previous comparable IST period (zero-stock pauses excluded)."),
                    BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "4. Confidence", if (top != null && top.activeHistoryDays >= 14) "Medium/High" else "Low (short history)"),
                    BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "5. Recommended Action", "Check stock cover & reorder suggestions to avoid stockout.")
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.WEEK_7D,
                    headline = headline, blocks = blocks,
                    basis = "Historical IST bill lines minus returns. ${invRep.freshnessLabel}.",
                    freshness = invRep.freshnessLabel,
                    links = listOf(BiNavigationLink("Inventory Intel", BiActionTarget.INVENTORY_INTELLIGENCE)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.BEST_SUPPLIER_PRICE -> {
                val comps = report.inventoryIntelligence.supplierPriceComparisons
                val best = comps.firstOrNull { it.lowestPrice != null }
                val headline = if (best == null) {
                    SinchanResponseFormatter.tr(lang, "Equivalent unit/pack size ke liye multiple supplier prices abhi recorded nahi hain.", "समान यूनिट/पैक साइज़ के लिए एकाधिक सप्लायर भाव अभी उपलब्ध नहीं हैं।", "Not enough comparable supplier purchase prices recorded yet for the same product, unit, and pack size.")
                } else {
                    val lowOffer = best.offers.first { it.isLowestComparable }
                    SinchanResponseFormatter.tr(lang, "${best.productName} (${best.unitAndPackSize}): sabse kam recorded rate ${lowOffer.supplierName} ka ${formatInr(lowOffer.latestPrice ?: 0.0)} hai.", "${best.productName} (${best.unitAndPackSize}): सबसे कम रिकॉर्डेड भाव ${lowOffer.supplierName} का ${formatInr(lowOffer.latestPrice ?: 0.0)} है।", "${best.productName} (${best.unitAndPackSize}): lowest recorded comparable price is ${formatInr(lowOffer.latestPrice ?: 0.0)} from ${lowOffer.supplierName}.")
                }
                val blocks = listOf(
                    BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "1. Detected & 2. Historical Evidence", if (best != null) best.offers.joinToString("; ") { "${it.supplierName}: ${it.latestPrice?.let(::formatInr) ?: "missing"}" } else "Requires non-cancelled PO lines with matching unit/variant."),
                    BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "3. Spread Calculation", if (best?.spreadPercent != null) "Price spread: ${best.spreadPercent}% across comparable offers." else "Only single/missing comparable offer."),
                    BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "4. Confidence", if (best != null && !best.hasMissingPrices) "High (recorded PO lines)" else "Low (missing prices)"),
                    BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "5. Recommended Action", "Compare terms manually — Sinchan never auto-selects a supplier.")
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline, blocks = blocks,
                    basis = "Cancelled POs excluded. Matched strictly on productId + unit + pack size + variant.",
                    freshness = report.inventoryIntelligence.freshnessLabel,
                    links = listOf(BiNavigationLink("Compare Prices", BiActionTarget.INVENTORY_INTELLIGENCE)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.STOCK_DISCREPANCY -> {
                val discs = report.inventoryIntelligence.stockDiscrepancies
                val headline = if (discs.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Movement history aur recorded stock mein koi mismatch detect nahi hua.", "मूवमेंट हिस्ट्री और दर्ज स्टॉक में कोई अंतर नहीं मिला।", "No stock discrepancies detected between movement history and recorded stock.")
                } else {
                    val summary = discs.take(3).joinToString(", ") { "${it.productName} (diff ${if (it.difference > 0) "+" else ""}${formatQty(it.difference)})" }
                    SinchanResponseFormatter.tr(lang, "${discs.size} product(s) mein possible stock mismatch mila: $summary.", "${discs.size} प्रोडक्ट में संभावित स्टॉक अंतर मिला: $summary।", "${discs.size} product(s) have possible stock discrepancies: $summary.")
                }
                val top = discs.firstOrNull()
                val blocks = listOf(
                    BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "1. Detected & 2. Evidence", if (top != null) "Expected ${formatQty(top.expectedStock)} vs recorded ${formatQty(top.recordedStock)} (${top.relevantMovementCount} movements)." else "All tracked products match their movement log within 0.01."),
                    BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "3. Calculation", "Opening + Purchases + Returns − Sales − Damaged − Expired + Manual Adjustments."),
                    BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "4. Confidence", if (report.inventoryIntelligence.pendingSyncCount > 0) "Low (pending sync exists)" else "Medium (verify shelf count)"),
                    BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "5. Recommended Action", "Investigate physically before any adjustment. Mismatches are NOT labeled as theft or misconduct.")
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline, blocks = blocks,
                    basis = "Neutral audit comparing StockMovement log vs Product.stockQty.",
                    freshness = report.inventoryIntelligence.freshnessLabel,
                    links = listOf(BiNavigationLink("Review Discrepancies", BiActionTarget.INVENTORY_INTELLIGENCE)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.EXPIRY_BEFORE_SELL -> {
                val warn = report.inventoryIntelligence.expiryBeforeSellWarnings
                val headline = if (warn.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Current demand ke hisaab se koi stocked item expiry se pehle unsold rehne ke risk mein nahi dikh raha.", "वर्तमान मांग के अनुसार कोई उत्पाद एक्सपायरी से पहले बिना बिके रहने के जोखिम में नहीं है।", "Based on current demand, no expiring items are projected to go unsold before expiry.")
                } else {
                    val summary = warn.take(3).joinToString(", ") { "${it.productName} (${formatQty(it.atRiskQty)} at risk)" }
                    SinchanResponseFormatter.tr(lang, "${warn.size} product(s) expire hone se pehle nahi bik sakte: $summary.", "${warn.size} प्रोडक्ट एक्सपायर होने से पहले बिना बिके रह सकते हैं: $summary।", "${warn.size} product(s) may expire before selling out: $summary.")
                }
                val top = warn.firstOrNull()
                val blocks = listOf(
                    BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "1. Detected & 2. Evidence", if (top != null) "${top.productName}: ${formatQty(top.expiringQty)} expires ${top.earliestExpiryIso} (${top.daysToExpiry}d left)." else "Checked 15-day IST expiry window."),
                    BiAnswerBlock(BiEvidenceKind.ESTIMATED_TREND, "3. Calculation", if (top != null) "Avg ${formatQty(top.avgDailyDemand)}/day × ${top.daysToExpiry}d = ${formatQty(top.expectedSalesBeforeExpiry)} expected sales; ${formatQty(top.atRiskQty)} at risk." else "Expected sales cover expiring quantities."),
                    BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "4. Confidence", "Estimate based on recent daily demand rate."),
                    BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "5. Recommended Action", "Prioritize FEFO shelf display or consider manual clearance discount.")
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.WEEK_7D,
                    headline = headline, blocks = blocks,
                    basis = "Compared expiring usable stock vs avgDailyDemand × daysToExpiry (IST).",
                    freshness = report.inventoryIntelligence.freshnessLabel,
                    links = listOf(BiNavigationLink("Inventory Intel", BiActionTarget.INVENTORY_INTELLIGENCE), BiNavigationLink("Expiring Stock", BiActionTarget.INVENTORY_EXPIRING_15)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.INVENTORY_HEALTH -> {
                val h = report.inventoryIntelligence.health
                val headline = if (!h.isSufficientData || h.overallScore == null) {
                    SinchanResponseFormatter.tr(lang, "Inventory health score abhi Insufficient data hai — products mein purchase aur selling price add karein.", "इन्वेंट्री हेल्थ स्कोर अभी अपर्याप्त डेटा (Insufficient data) है।", "Inventory health score is currently Insufficient data — add purchase and selling prices to your products.")
                } else {
                    SinchanResponseFormatter.tr(lang, "Inventory Health Score: ${h.overallScore}/100 (${h.statusLabel}).", "इन्वेंट्री हेल्थ स्कोर: ${h.overallScore}/100 (${h.statusLabel})।", "Inventory Health Score: ${h.overallScore}/100 (${h.statusLabel}).")
                }
                val blocks = listOf(
                    BiAnswerBlock(if (h.isSufficientData) BiEvidenceKind.CALCULATED_METRIC else BiEvidenceKind.UNAVAILABLE_DATA, "1. Score & 2. Underlying Counts", "Out=${h.outOfStockCount}, ExpiryRisk=${h.expiringOrExpiredCount}, Excess=${h.excessStockCount}, Dead30d=${h.deadStockCount}, Covered=${h.reorderCoveredCount}/${h.totalSkus}."),
                    BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "3. Formula", h.formulaExplanation),
                    BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "4. Completeness", "${h.completeRecordCount}/${h.totalSkus} SKU(s) have complete cost & selling price."),
                    BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "5. Recommended Action", "Open Inventory Intelligence to inspect each factor and improve weakest area first.")
                )
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = headline, blocks = blocks,
                    basis = h.formulaExplanation,
                    freshness = report.inventoryIntelligence.freshnessLabel,
                    links = listOf(BiNavigationLink("Inventory Intel", BiActionTarget.INVENTORY_INTELLIGENCE)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.CUSTOMER_REGULAR -> {
                val rep = report.customerIntelligence
                val list = rep.regularCustomers
                val headline = if (list.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Abhi koi regular customer (≥${rep.preferencesUsed.regularMinBills90d} bills in 90d) record nahi hua.", "अभी कोई नियमित ग्राहक (90 दिन में ≥${rep.preferencesUsed.regularMinBills90d} बिल) नहीं मिला।", "No regular customers yet (requires ≥${rep.preferencesUsed.regularMinBills90d} completed bills in 90 days).")
                } else {
                    val names = list.take(5).joinToString(", ") { "${it.customer.name} (${it.billsLast90d} bills)" }
                    SinchanResponseFormatter.tr(lang, "${list.size} regular customer(s): $names.", "${list.size} नियमित ग्राहक: $names।", "${list.size} regular customer(s): $names.")
                }
                buildCustIntelMessage(msgId, lang, parsed.intent, BiDateRange.MONTH_30D, headline, "Last 90 days", "${list.size} customer(s) met ≥${rep.preferencesUsed.regularMinBills90d} completed bills.", "Rule: ≥${rep.preferencesUsed.regularMinBills90d} completed bills in 90d (cancelled & repayments excluded).", if (list.isNotEmpty()) "High (verified completed bills)" else "Medium (limited history)", "Consider a polite thank-you note in Customer Intelligence (no auto-messages).", rep.freshnessLabel, ctx.nowMs)
            }
            BiQueryIntent.CUSTOMER_INACTIVE_LONG -> {
                val rep = report.customerIntelligence
                val list = rep.inactiveCustomers
                val headline = if (list.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Sufficient history wale kisi bhi customer ko ≥${rep.preferencesUsed.inactiveDaysThreshold} din se inactive nahi paya gaya.", "पर्याप्त इतिहास वाला कोई भी ग्राहक ≥${rep.preferencesUsed.inactiveDaysThreshold} दिनों से निष्क्रिय नहीं है।", "No established customers have been inactive for ≥${rep.preferencesUsed.inactiveDaysThreshold} days.")
                } else {
                    val names = list.take(5).joinToString(", ") { "${it.customer.name} (${it.daysSinceLastPurchase ?: 0}d)" }
                    SinchanResponseFormatter.tr(lang, "${list.size} customer(s) kaafi din se nahi aaye: $names.", "${list.size} ग्राहक काफी दिनों से नहीं आए: $names।", "${list.size} customer(s) have not purchased in ≥${rep.preferencesUsed.inactiveDaysThreshold} days: $names.")
                }
                buildCustIntelMessage(msgId, lang, parsed.intent, BiDateRange.ALL_TIME, headline, "All recorded history", list.take(3).joinToString("; ") { "${it.customer.name}: ${it.lifetimeCompletedBills} prior bills, last ${it.daysSinceLastPurchase ?: 0}d ago" }.ifBlank { "Guarded: 1-bill/new customers are never marked inactive." }, "Rule: ≥2 bills, ≥${rep.preferencesUsed.minHistoryDaysForInactive}d history & ≥${rep.preferencesUsed.inactiveDaysThreshold}d idle.", "Medium — app cannot know why visits paused.", "Review optional check-in suggestion manually; nothing is sent automatically.", rep.freshnessLabel, ctx.nowMs)
            }
            BiQueryIntent.CUSTOMER_REPEAT -> {
                val rep = report.customerIntelligence
                val list = rep.repeatCustomers
                val headline = if (list.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Abhi koi repeat customer (≥2 completed bills) record nahi hai.", "अभी कोई रिपीट ग्राहक (≥2 पूर्ण बिल) नहीं है।", "No repeat customers recorded yet (requires ≥2 completed bills).")
                } else {
                    val names = list.take(5).joinToString(", ") { "${it.customer.name} (${it.lifetimeCompletedBills}x)" }
                    SinchanResponseFormatter.tr(lang, "${list.size} repeat customer(s): $names.", "${list.size} रिपीट ग्राहक: $names।", "${list.size} repeat customer(s): $names.")
                }
                val topCombo = list.flatMap { it.productCombos }.firstOrNull()
                val ev = if (topCombo != null) "Top combo: ${topCombo.productA} + ${topCombo.productB} (${topCombo.coOccurrenceBills} bills)." else "Counted from completed bills only."
                buildCustIntelMessage(msgId, lang, parsed.intent, BiDateRange.ALL_TIME, headline, "All recorded history", ev, "Rule: ≥2 distinct completed bills per customer.", if (list.isNotEmpty()) "High" else "Low", "Open Customer Intelligence to check repeat purchase reminders.", rep.freshnessLabel, ctx.nowMs)
            }
            BiQueryIntent.CUSTOMER_PREFERENCES -> {
                val rep = report.customerIntelligence
                val target = parsed.matchedCustomer?.let { mc -> rep.profiles.firstOrNull { it.customer.id == mc.id } }
                    ?: rep.profiles.firstOrNull { it.topProducts.isNotEmpty() }
                val headline = if (target == null || target.topProducts.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Product preferences dikhane ke liye customer-linked bills abhi kaafi nahi hain.", "प्रोडक्ट पसंद दिखाने के लिए अभी पर्याप्त ग्राहक बिल नहीं हैं।", "Not enough customer-linked bills yet to determine product preferences.")
                } else {
                    val prods = target.topProducts.take(4).joinToString(", ") { "${it.productName} (${it.purchaseCount}x)" }
                    SinchanResponseFormatter.tr(lang, "${target.customer.name} ke top products: $prods.", "${target.customer.name} के पसंदीदा प्रोडक्ट: $prods।", "${target.customer.name} most frequently buys: $prods.")
                }
                val ev = target?.let { t ->
                    val cats = t.categoryPreferences.entries.take(3).joinToString(", ") { "${it.key} (${it.value})" }
                    "Categories: ${cats.ifBlank { "General" }}. Due reminders: ${t.repeatRemindersDue.size}."
                } ?: "No line-item matches found."
                buildCustIntelMessage(msgId, lang, parsed.intent, BiDateRange.ALL_TIME, headline, "All recorded history", ev, "Aggregated from completed bill line items (cancelled/returned excluded).", if (target != null && target.lifetimeCompletedBills >= 3) "High" else "Low", "Keep preferred items stocked; never auto-added to bills.", rep.freshnessLabel, ctx.nowMs)
            }
            BiQueryIntent.CUSTOMER_NEW_THIS_MONTH -> {
                val rep = report.customerIntelligence
                val list = rep.newCustomers
                val headline = if (list.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Pichle ${rep.preferencesUsed.newCustomerWindowDays} din mein koi naya customer add/record nahi hua.", "पिछले ${rep.preferencesUsed.newCustomerWindowDays} दिनों में कोई नया ग्राहक नहीं जुड़ा।", "No new customers recorded in the last ${rep.preferencesUsed.newCustomerWindowDays} days.")
                } else {
                    val names = list.take(5).joinToString(", ") { it.customer.name }
                    SinchanResponseFormatter.tr(lang, "Pichle ${rep.preferencesUsed.newCustomerWindowDays} din mein ${list.size} naye customer(s): $names.", "पिछले ${rep.preferencesUsed.newCustomerWindowDays} दिनों में ${list.size} नए ग्राहक: $names।", "${list.size} new customer(s) in the last ${rep.preferencesUsed.newCustomerWindowDays} days: $names.")
                }
                buildCustIntelMessage(msgId, lang, parsed.intent, BiDateRange.MONTH_30D, headline, "Last ${rep.preferencesUsed.newCustomerWindowDays} days", "${list.size}/${rep.totalCustomers} total customers meet new-customer criteria.", "Rule: ≤${rep.preferencesUsed.newCustomerWindowDays}d relationship history & ≤2 completed bills.", "High (local creation/first-bill dates)", "Welcome new customers politely on their next visit.", rep.freshnessLabel, ctx.nowMs)
            }
            BiQueryIntent.CUSTOMER_DECLINING_FREQ -> {
                val rep = report.customerIntelligence
                val list = rep.atRiskCustomers
                val headline = if (list.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Abhi kisi repeat customer ki buying frequency mein bada decline detect nahi hua.", "अभी किसी रिपीट ग्राहक की खरीदारी फ्रीक्वेंसी में बड़ी गिरावट नहीं मिली।", "No repeat customers currently show a significant frequency or spend drop.")
                } else {
                    val names = list.take(4).joinToString(", ") { "${it.customer.name} (${it.daysSinceLastPurchase ?: 0}d)" }
                    SinchanResponseFormatter.tr(lang, "${list.size} customer(s) ki buying frequency kam hui hai: $names.", "${list.size} ग्राहकों की खरीदारी फ्रीक्वेंसी कम हुई है: $names।", "${list.size} customer(s) show reduced buying frequency: $names.")
                }
                val top = list.firstOrNull()
                val ev = if (top != null) "${top.customer.name}: ${top.retention.reason}" else "Checked ${rep.repeatCustomers.size} repeat customer(s)."
                buildCustIntelMessage(msgId, lang, parsed.intent, BiDateRange.MONTH_30D, headline, "30d vs prior 30d & typical interval", ev, "Rule: gap ≥${rep.preferencesUsed.atRiskIntervalMultiplier}x typical interval OR 30d spend drop ≥25% (≥2 bills).", top?.retention?.confidence?.label ?: "Insufficient", "App cannot know why visits declined — review manually before any outreach.", rep.freshnessLabel, ctx.nowMs)
            }
            BiQueryIntent.CUSTOMER_FOLLOW_UP -> {
                val rep = report.customerIntelligence
                val offers = rep.offerSuggestions
                val headline = if (offers.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Abhi koi urgent follow-up suggestion nahi hai.", "अभी कोई तत्काल फ़ॉलो-अप सुझाव नहीं है।", "No customer follow-up suggestions are currently triggered by history.")
                } else {
                    val top = offers.take(4).joinToString(", ") { "${it.customerName} (${it.category.label})" }
                    SinchanResponseFormatter.tr(lang, "${offers.size} follow-up suggestion(s): $top.", "${offers.size} फ़ॉलो-अप सुझाव: $top।", "${offers.size} suggestion-only follow-up(s): $top.")
                }
                val first = offers.firstOrNull()
                val ev = first?.let { "${it.title} — ${it.supportingEvidence}" } ?: "Zero qualifying signals."
                buildCustIntelMessage(msgId, lang, parsed.intent, BiDateRange.MONTH_30D, headline, rep.dateRangeLabel, ev, "Derived from repeat intervals, loyalty balance, idle days & regular frequency.", first?.confidence?.label ?: "Medium", "Shopkeeper approval required before sharing via Android/WhatsApp intent.", rep.freshnessLabel, ctx.nowMs)
            }

            BiQueryIntent.VERIFIED_UDHAAR_SUMMARY -> {
                val latest = VerifiedUdhaarEngine.latestRecordsByBill(ctx.verifiedUdhaarRecords)
                val verified = latest.filter { it.status == UdhaarAckStatus.VERIFIED }
                val reconciled = verified.map {
                    VerifiedUdhaarEngine.reconcileSummary(it, ctx.verifiedUdhaarRecords, ctx.bills, ctx.customers, ctx.refunds, ctx.udhaarDisputes, ctx.ledger, ctx.customerTransactions)
                }
                val origTotal = roundTwo(reconciled.sumOf { it.originalCreditAmount })
                val remTotal = roundTwo(reconciled.sumOf { it.currentBillRemainingDue })
                val unverifiedCount = latest.count { it.status == UdhaarAckStatus.UNVERIFIED || it.status == UdhaarAckStatus.CUSTOMER_DECLINED }
                val headline = if (verified.isEmpty()) {
                    SinchanResponseFormatter.tr(
                        lang,
                        "Abhi koi Verified Udhaar record nahi hai.",
                        "अभी कोई वेरीफाइड उधार रिकॉर्ड नहीं है।",
                        "No Verified Udhaar acknowledgement records saved yet."
                    )
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "${verified.size} Verified Udhaar bill(s): original credit ${formatInr(origTotal)}, live remaining due ${formatInr(remTotal)}.",
                        "${verified.size} वेरीफाइड उधार बिल: मूल उधार ${formatInr(origTotal)}, वर्तमान बकाया ${formatInr(remTotal)}।",
                        "${verified.size} Verified Udhaar bill(s): original acknowledged credit ${formatInr(origTotal)}, current live remaining due ${formatInr(remTotal)}."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline,
                    blocks = listOf(
                        BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Verified vs Unverified", "${verified.size} verified • $unverifiedCount unverified/declined • ${ctx.udhaarDisputes.count { it.status in listOf(UdhaarDisputeStatus.OPEN, UdhaarDisputeStatus.UNDER_REVIEW) }} open dispute(s)"),
                        BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Live Reconciliation", "Paid since bill: ${formatInr(reconciled.sumOf { it.paidSinceBill })} • Remaining due: ${formatInr(remTotal)}")
                    ),
                    basis = "Derived from latest non-superseded verified_udhaar_records reconciled against bills & refunds.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Verified Udhaar", BiActionTarget.VERIFIED_UDHAAR), BiNavigationLink("Open Khata", BiActionTarget.KHATA_CUSTOMERS)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.UNVERIFIED_CREDIT_BILLS -> {
                val latestByBillId = VerifiedUdhaarEngine.latestRecordsByBill(ctx.verifiedUdhaarRecords).associateBy { it.billId }
                val creditBills = ctx.bills.filter { b ->
                    b.status !in setOf("RETURNED", "EXCHANGED") &&
                        (b.dueAmount > 0.01 || b.paymentMode.uppercase() in setOf("CREDIT", "PARTIAL"))
                }
                val unverifiedBills = creditBills.filter { b ->
                    val rec = latestByBillId[b.id]
                    rec == null || rec.status in setOf(UdhaarAckStatus.UNVERIFIED, UdhaarAckStatus.CUSTOMER_DECLINED, UdhaarAckStatus.CANCELLED)
                }
                val totalAmt = roundTwo(unverifiedBills.sumOf { it.dueAmount.coerceAtLeast(0.0) })
                val headline = if (unverifiedBills.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Sabhi credit bills verified ya pending ack mein hain.", "सभी उधार बिल सत्यापित या लंबित स्वीकृति में हैं।", "All current credit bills are either Verified or awaiting acknowledgement.")
                } else {
                    val sample = unverifiedBills.take(4).joinToString(", ") { "${it.billNumber} (${it.customerName}: ${formatInr(it.dueAmount, false)})" }
                    SinchanResponseFormatter.tr(
                        lang,
                        "${unverifiedBills.size} credit bill(s) unverified hain (due ${formatInr(totalAmt)}): $sample.",
                        "${unverifiedBills.size} उधार बिल असत्यापित हैं (बकाया ${formatInr(totalAmt)}): $sample।",
                        "${unverifiedBills.size} credit bill(s) are unverified (${formatInr(totalAmt)} due): $sample."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline,
                    blocks = listOf(
                        BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Unverified Credit Bills", unverifiedBills.take(5).joinToString("; ") { "${it.billNumber} • ${it.customerName} (${formatInr(it.dueAmount)})" }.ifBlank { "None" }),
                        BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "Next Step", "Open a bill's receipt or Customer History to request customer acknowledgement manually.")
                    ),
                    basis = "Cross-checked ${creditBills.size} credit-bearing bill(s) against latest verified_udhaar_records.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Verified Udhaar", BiActionTarget.VERIFIED_UDHAAR)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.PENDING_UDHAAR_ACK -> {
                val latest = VerifiedUdhaarEngine.latestRecordsByBill(ctx.verifiedUdhaarRecords)
                val pending = latest.filter { it.status == UdhaarAckStatus.PENDING || it.status == UdhaarAckStatus.CUSTOMER_DECLINED }
                val latestIds = latest.map { it.billId }.toSet()
                val creditWithoutRecord = ctx.bills.filter {
                    it.id !in latestIds && it.dueAmount > 0.01 && it.status !in setOf("RETURNED", "EXCHANGED")
                }
                val headline = if (pending.isEmpty() && creditWithoutRecord.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Koi bhi udhaar acknowledgement pending ya declined nahi hai.", "कोई भी उधार स्वीकृति लंबित या अस्वीकृत नहीं है।", "No credit bills have pending or declined customer acknowledgements.")
                } else {
                    val names = (pending.map { "${it.customerName} (${it.billNumber}: ${UdhaarAckStatus.displayLabel(it.status)})" } +
                        creditWithoutRecord.map { "${it.customerName} (${it.billNumber}: No Ack)" }).take(5).joinToString(", ")
                    SinchanResponseFormatter.tr(
                        lang,
                        "${pending.size + creditWithoutRecord.size} credit bill(s) par customer acknowledgement nahi mila: $names.",
                        "${pending.size + creditWithoutRecord.size} उधार बिल पर ग्राहक की स्वीकृति नहीं मिली है: $names।",
                        "${pending.size + creditWithoutRecord.size} credit bill(s) lack customer acknowledgement: $names."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Breakdown", "${pending.count { it.status == UdhaarAckStatus.PENDING }} pending • ${pending.count { it.status == UdhaarAckStatus.CUSTOMER_DECLINED }} customer declined • ${creditWithoutRecord.size} without record")),
                    basis = "Checked latest acknowledgement state and credit bills.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Verified Udhaar", BiActionTarget.VERIFIED_UDHAAR)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.TODAY_VERIFIED_UDHAAR -> {
                val latest = VerifiedUdhaarEngine.latestRecordsByBill(ctx.verifiedUdhaarRecords)
                val todayIso = formatIsoDateIst(ctx.nowMs)
                val todayVerified = latest.filter {
                    it.status == UdhaarAckStatus.VERIFIED && formatIsoDateIst(it.createdAtMillis) == todayIso
                }
                val totalCredit = roundTwo(todayVerified.sumOf { it.newCreditAmount })
                val headline = if (todayVerified.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Aaj abhi tak koi Verified Udhaar confirm nahi hua hai.", "आज अभी तक कोई वेरीफाइड उधार कन्फर्म नहीं हुआ है।", "No Verified Udhaar acknowledgements recorded today yet.")
                } else {
                    SinchanResponseFormatter.tr(
                        lang,
                        "Aaj ${todayVerified.size} Verified Udhaar record hue, total new credit ${formatInr(totalCredit)}.",
                        "आज ${todayVerified.size} वेरीफाइड उधार रिकॉर्ड हुए, कुल नया उधार ${formatInr(totalCredit)}।",
                        "Today: ${todayVerified.size} Verified Udhaar acknowledgement(s) totaling ${formatInr(totalCredit)} in new credit."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.TODAY,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Today's Verified Bills (IST)", todayVerified.take(5).joinToString("; ") { "${it.billNumber} (${it.customerName}: ${formatInr(it.newCreditAmount)})" }.ifBlank { "None today" })),
                    basis = "Filtered Verified Udhaar records by today's Asia/Kolkata date.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Verified Udhaar", BiActionTarget.VERIFIED_UDHAAR)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.DISPUTED_UDHAAR -> {
                val disputes = ctx.udhaarDisputes.sortedByDescending { it.openedAtMillis }
                val active = disputes.filter { it.status in listOf(UdhaarDisputeStatus.OPEN, UdhaarDisputeStatus.UNDER_REVIEW) }
                val headline = if (disputes.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Koi disputed udhaar transaction record nahi hai.", "कोई विवादित उधार लेनदेन दर्ज नहीं है।", "No disputed udhaar transactions are currently logged.")
                } else {
                    val sample = (active.ifEmpty { disputes }).take(3).joinToString(", ") { "${it.billNumber} (${it.customerName}: ${UdhaarDisputeCategory.displayLabel(it.category)})" }
                    SinchanResponseFormatter.tr(
                        lang,
                        "${disputes.size} dispute(s) logged (${active.size} active/open): $sample.",
                        "${disputes.size} विवाद दर्ज हैं (${active.size} सक्रिय): $sample।",
                        "${disputes.size} udhaar dispute(s) logged (${active.size} active): $sample."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Dispute Audit", "${active.size} open/under review • ${disputes.size - active.size} resolved/closed. Balances are never auto-adjusted by disputes.")),
                    basis = "Read directly from udhaar_disputes.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Review Disputes", BiActionTarget.VERIFIED_UDHAAR)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.UDHAAR_ORIGINAL_RECEIPT -> {
                val latest = VerifiedUdhaarEngine.latestRecordsByBill(ctx.verifiedUdhaarRecords)
                val target = when {
                    parsed.matchedCustomer != null -> latest.firstOrNull { it.customerId == parsed.matchedCustomer.id }
                    else -> latest.firstOrNull { rec ->
                        rec.billNumber.isNotBlank() && parsed.normalizedText.contains(rec.billNumber.lowercase())
                    } ?: latest.firstOrNull { it.status == UdhaarAckStatus.VERIFIED } ?: latest.firstOrNull()
                }
                val headline = if (target == null) {
                    SinchanResponseFormatter.tr(lang, "Is query ke liye koi Verified Udhaar acknowledgement receipt nahi mili.", "इस प्रश्न के लिए कोई उधार स्वीकृति रसीद नहीं मिली।", "No Verified Udhaar acknowledgement receipt found matching your query.")
                } else {
                    val items = VerifiedUdhaarEngine.decodeItemsSnapshotJson(target.itemsSnapshotJson)
                    "${target.receiptNumber} (${target.billNumber} v${target.billVersion}, ${UdhaarAckStatus.displayLabel(target.status)}): ${target.customerName}, ${items.size} item(s), bill ${formatInr(target.totalBillAmount)}, new credit ${formatInr(target.newCreditAmount)}, prev due ${formatInr(target.previousOutstandingBalance)}."
                }
                val blocks = if (target != null) {
                    val sum = VerifiedUdhaarEngine.reconcileSummary(target, ctx.verifiedUdhaarRecords, ctx.bills, ctx.customers, ctx.refunds, ctx.udhaarDisputes, ctx.ledger, ctx.customerTransactions)
                    listOf(
                        BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "Original Snapshot (${formatDateTimeIst(target.createdAtMillis)} IST)", "Method: ${UdhaarAckMethod.displayLabel(target.ackMethod)} • Items: ${VerifiedUdhaarEngine.decodeItemsSnapshotJson(target.itemsSnapshotJson).take(4).joinToString(", ") { "${it.name} x${formatQty(it.qty)}" }}"),
                        BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Live Balance Reconciliation", "Paid since bill: ${formatInr(sum.paidSinceBill)} • Bill remaining due: ${formatInr(sum.currentBillRemainingDue)} (${sum.settlementStatusLabel})")
                    )
                } else {
                    listOf(BiAnswerBlock(BiEvidenceKind.UNAVAILABLE_DATA, "Not Found", "No acknowledgement record exists for that bill or customer yet."))
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline,
                    blocks = blocks,
                    basis = VerifiedUdhaarEngine.LEGAL_SUPPORT_DISCLAIMER,
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Verified Udhaar", BiActionTarget.VERIFIED_UDHAAR)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.PARTIAL_PAYMENT_CUSTOMERS -> {
                val latest = VerifiedUdhaarEngine.latestRecordsByBill(ctx.verifiedUdhaarRecords)
                val partials = latest
                    .filter { it.status == UdhaarAckStatus.VERIFIED }
                    .map { VerifiedUdhaarEngine.reconcileSummary(it, ctx.verifiedUdhaarRecords, ctx.bills, ctx.customers, ctx.refunds, ctx.udhaarDisputes, ctx.ledger, ctx.customerTransactions) }
                    .filter { it.isPartialPaid }
                val headline = if (partials.isEmpty()) {
                    SinchanResponseFormatter.tr(lang, "Abhi kisi Verified Udhaar bill par partial repayment record nahi hui hai.", "अभी किसी वेरीफाइड उधार बिल पर आंशिक भुगतान दर्ज नहीं हुआ है।", "No Verified Udhaar bills currently show partial repayment status.")
                } else {
                    val sample = partials.take(4).joinToString(", ") { "${it.record.customerName} (${it.record.billNumber}: paid ${formatInr(it.paidSinceBill, false)}, due ${formatInr(it.currentBillRemainingDue, false)})" }
                    SinchanResponseFormatter.tr(
                        lang,
                        "${partials.size} customer(s) ne Verified Udhaar par partial payment kiya hai: $sample.",
                        "${partials.size} ग्राहकों ने वेरीफाइड उधार पर आंशिक भुगतान किया है: $sample।",
                        "${partials.size} customer(s) made partial payments on Verified Udhaar bills: $sample."
                    )
                }
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = BiDateRange.ALL_TIME,
                    headline = headline,
                    blocks = listOf(BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "Partial Settlements", partials.take(5).joinToString("; ") { "${it.record.customerName}: ${formatInr(it.paidSinceBill)} paid / ${formatInr(it.currentBillRemainingDue)} left" }.ifBlank { "None" })),
                    basis = "Original acknowledged credit preserved; repayments reconciled against linked bills.",
                    freshness = fresh,
                    links = listOf(BiNavigationLink("Verified Udhaar", BiActionTarget.VERIFIED_UDHAAR)),
                    nowMs = ctx.nowMs
                )
            }

            BiQueryIntent.CLARIFICATION_NEEDED, BiQueryIntent.UNKNOWN -> {
                SinchanResponseFormatter.formatMessage(
                    id = msgId, lang = lang, intent = parsed.intent, dateRange = parsed.dateRange,
                    headline = "Aap kya check karna chahte hain — sales, profit, stock alerts, ya udhaar?",
                    blocks = emptyList(),
                    basis = "No guess made.",
                    freshness = fresh,
                    nowMs = ctx.nowMs
                )
            }
        }
    }

    private fun buildCustIntelMessage(
        id: String,
        lang: BiLanguage,
        intent: BiQueryIntent,
        range: BiDateRange,
        headline: String,
        dateRangeText: String,
        evidence: String,
        rule: String,
        confidenceAndLimits: String,
        nextAction: String,
        freshness: String,
        nowMs: Long
    ): BiChatMessage = SinchanResponseFormatter.formatMessage(
        id = id,
        lang = lang,
        intent = intent,
        dateRange = range,
        headline = headline,
        blocks = listOf(
            BiAnswerBlock(BiEvidenceKind.ACTUAL_FACT, "1. Detected & 2. Evidence", evidence),
            BiAnswerBlock(BiEvidenceKind.CALCULATED_METRIC, "3. Date Range & 4. Rule", "$dateRangeText — $rule"),
            BiAnswerBlock(BiEvidenceKind.ESTIMATED_TREND, "5. Confidence & Limitations", confidenceAndLimits),
            BiAnswerBlock(BiEvidenceKind.RECOMMENDATION, "6. Suggested Next Action", nextAction)
        ),
        basis = "$rule $freshness",
        freshness = freshness,
        links = listOf(BiNavigationLink("Customer Intel", BiActionTarget.CUSTOMER_INTELLIGENCE)),
        nowMs = nowMs
    )
}
