package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.InventoryIntelPreferences
import com.example.core.InventoryIntelligenceReport
import com.example.core.SmartReorderPlan
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.ui.components.DashboardStatusBanner
import com.example.ui.components.DemandTrendCard
import com.example.ui.components.DiscrepancyCard
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ExpiryBeforeSellCard
import com.example.ui.components.ForecastReorderCard
import com.example.ui.components.InsufficientDataCard
import com.example.ui.components.InventoryHealthCard
import com.example.ui.components.SeasonalPatternCard
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.components.SupplierPriceCard
import com.example.ui.theme.AccentOrange
import com.example.ui.theme.AccentOrangeContainer
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonError
import com.example.ui.theme.InterFamily
import com.example.ui.theme.PaleBlueContainer
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TealBlueDark

private enum class IntelSectionTab(val label: String, val tag: String) {
    OVERVIEW("Overview", "intel_tab_overview"),
    TRENDS("Trends", "intel_tab_trends"),
    FORECAST("Forecast", "intel_tab_forecast"),
    SEASONAL("Seasonal", "intel_tab_seasonal"),
    PRICES("Prices", "intel_tab_prices"),
    DISCREPANCIES("Discrepancies", "intel_tab_discrepancies"),
    HEALTH("Health", "intel_tab_health")
}

@Composable
fun InventoryIntelligenceScreen(
    report: InventoryIntelligenceReport,
    preferences: InventoryIntelPreferences,
    onSavePreferences: (Int, Int) -> Unit,
    onApproveReorderPo: (SmartReorderPlan) -> Unit,
    onOpenProduct: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var activeTab by rememberSaveable { mutableStateOf(IntelSectionTab.OVERVIEW) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var poPreviewPlan by remember { mutableStateOf<SmartReorderPlan?>(null) }

    val planByProductId = remember(report.reorderPlans) {
        report.reorderPlans.associateBy { it.product.id }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("inventory_intel_screen")
    ) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("intel_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back"
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Inventory Intelligence",
                    fontFamily = InterFamily,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${report.freshnessLabel} • Lead ${report.leadTimeDaysUsed}d / Review ${report.reviewPeriodDaysUsed}d",
                    fontFamily = InterFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = { showSettingsDialog = true },
                modifier = Modifier.testTag("intel_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = "Adjust lead time and review period",
                    tint = TealBlueDark
                )
            }
        }

        // Offline / sync awareness banner
        if (report.isOffline || report.failedSyncCount > 0 || report.pendingSyncCount > 0) {
            val msg = buildString {
                if (report.isOffline) {
                    append("Offline mode: forecasts & analytics use cached local records.")
                } else {
                    append("Sync notice: ")
                }
                if (report.pendingSyncCount > 0) {
                    append(" ${report.pendingSyncCount} pending change(s).")
                }
                if (report.failedSyncCount > 0) {
                    append(" ${report.failedSyncCount} sync failure(s).")
                }
            }.trim()
            DashboardStatusBanner(
                message = msg,
                isError = report.failedSyncCount > 0,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // Scrollable section filter chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(IntelSectionTab.entries, key = { it.name }) { tab ->
                FilterChip(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    label = {
                        Text(
                            text = tab.label,
                            fontFamily = InterFamily,
                            fontSize = 12.sp,
                            fontWeight = if (activeTab == tab) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tab.tag)
                )
            }
        }

        // Content list
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 128.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            when (activeTab) {
                IntelSectionTab.OVERVIEW -> {
                    item {
                        InventoryHealthCard(health = report.health)
                    }
                    item {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OverviewCountTile(
                                label = "Rising",
                                count = report.increasingDemand.size,
                                bg = SuccessContainer,
                                fg = SuccessGreen,
                                onClick = { activeTab = IntelSectionTab.TRENDS },
                                modifier = Modifier.weight(1f)
                            )
                            OverviewCountTile(
                                label = "Reorder",
                                count = report.activeReorderSuggestions.size,
                                bg = AccentOrangeContainer,
                                fg = AccentOrange,
                                onClick = { activeTab = IntelSectionTab.FORECAST },
                                modifier = Modifier.weight(1f)
                            )
                            OverviewCountTile(
                                label = "Checks",
                                count = report.stockDiscrepancies.size,
                                bg = if (report.stockDiscrepancies.isNotEmpty()) CrimsonContainer else PaleBlueContainer,
                                fg = if (report.stockDiscrepancies.isNotEmpty()) CrimsonError else TealBlueDark,
                                onClick = { activeTab = IntelSectionTab.DISCREPANCIES },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (report.duplicateBillsSkipped > 0 || report.cancelledBillsExcluded > 0 || report.cancelledPosExcluded > 0) {
                        item {
                            SoftCard(
                                shape = RoundedCornerShape(14.dp),
                                containerColor = PaleBlueContainer.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Data hygiene: skipped ${report.duplicateBillsSkipped} duplicate bill(s), excluded ${report.cancelledBillsExcluded} cancelled/void bill(s) and ${report.cancelledPosExcluded} cancelled PO(s).",
                                    fontFamily = InterFamily,
                                    fontSize = 11.sp,
                                    color = TealBlueDark,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }

                    // D. Top Reorder Suggestions
                    if (report.activeReorderSuggestions.isNotEmpty()) {
                        item {
                            SectionHeaderRow(
                                title = "D. Priority Reorder Suggestions",
                                actionLabel = "View all (${report.activeReorderSuggestions.size})",
                                onAction = { activeTab = IntelSectionTab.FORECAST }
                            )
                        }
                        items(report.activeReorderSuggestions.take(3), key = { "ov_reorder_${it.product.id}" }) { plan ->
                            val bundle = report.forecasts.firstOrNull { it.product.id == plan.product.id }
                            if (bundle != null) {
                                ForecastReorderCard(
                                    bundle = bundle,
                                    plan = plan,
                                    onOpenProduct = onOpenProduct,
                                    onPreviewPo = { poPreviewPlan = it }
                                )
                            }
                        }
                    }

                    // Expiry-Before-Sell risk
                    if (report.expiryBeforeSellWarnings.isNotEmpty()) {
                        item {
                            SectionHeaderRow(
                                title = "Expiry-Before-Sell Warnings",
                                actionLabel = "${report.expiryBeforeSellWarnings.size} at risk",
                                onAction = { activeTab = IntelSectionTab.HEALTH }
                            )
                        }
                        items(report.expiryBeforeSellWarnings.take(3), key = { "ov_exp_${it.productId}" }) { warning ->
                            ExpiryBeforeSellCard(item = warning, onOpenProduct = onOpenProduct)
                        }
                    }

                    // G. Top Stock Discrepancies
                    if (report.stockDiscrepancies.isNotEmpty()) {
                        item {
                            SectionHeaderRow(
                                title = "G. Stock Discrepancies (Review)",
                                actionLabel = "View all (${report.stockDiscrepancies.size})",
                                onAction = { activeTab = IntelSectionTab.DISCREPANCIES }
                            )
                        }
                        items(report.stockDiscrepancies.take(2), key = { "ov_disc_${it.productId}" }) { item ->
                            DiscrepancyCard(item = item, onOpenProduct = onOpenProduct)
                        }
                    }

                    // I. Top Insufficient Data Warnings
                    if (report.insufficientDataWarnings.isNotEmpty()) {
                        item {
                            SectionHeaderRow(
                                title = "I. Insufficient Data Warnings",
                                actionLabel = "View all (${report.insufficientDataWarnings.size})",
                                onAction = { activeTab = IntelSectionTab.HEALTH }
                            )
                        }
                        items(report.insufficientDataWarnings.take(3), key = { "ov_insuff_${it.productId}" }) { w ->
                            InsufficientDataCard(warning = w, onOpenProduct = onOpenProduct)
                        }
                    }

                    if (report.demandMetrics.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Default.Inventory2,
                                title = "No products yet",
                                description = "Add products and record bills to unlock local demand intelligence, forecasting, and reorder suggestions."
                            )
                        }
                    }
                }

                IntelSectionTab.TRENDS -> {
                    item {
                        SectionHeaderRow(
                            title = "B. Increasing Demand (${report.increasingDemand.size})",
                            actionLabel = null,
                            onAction = null
                        )
                    }
                    if (report.increasingDemand.isEmpty()) {
                        item {
                            CompactEmptyNote("No products show ≥20% demand acceleration in the current window.")
                        }
                    } else {
                        items(report.increasingDemand, key = { "inc_${it.product.id}" }) { m ->
                            DemandTrendCard(metrics = m, onOpenProduct = onOpenProduct)
                        }
                    }

                    item {
                        SectionHeaderRow(
                            title = "C. Declining Demand (${report.decliningDemand.size})",
                            actionLabel = null,
                            onAction = null
                        )
                    }
                    if (report.decliningDemand.isEmpty()) {
                        item {
                            CompactEmptyNote("No products show ≥20% demand decline (excluding out-of-stock pauses).")
                        }
                    } else {
                        items(report.decliningDemand, key = { "dec_${it.product.id}" }) { m ->
                            DemandTrendCard(metrics = m, onOpenProduct = onOpenProduct)
                        }
                    }

                    item {
                        SectionHeaderRow(
                            title = "A. All Product Demand Trends (${report.demandMetrics.size})",
                            actionLabel = null,
                            onAction = null
                        )
                    }
                    if (report.demandMetrics.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.AutoMirrored.Filled.TrendingUp,
                                title = "No demand history",
                                description = "Sales history will appear here once bills are recorded."
                            )
                        }
                    } else {
                        items(report.demandMetrics, key = { "all_${it.product.id}" }) { m ->
                            DemandTrendCard(metrics = m, onOpenProduct = onOpenProduct)
                        }
                    }
                }

                IntelSectionTab.FORECAST -> {
                    item {
                        SoftCard(
                            shape = RoundedCornerShape(14.dp),
                            containerColor = PaleBlueContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Local statistical forecasts (SMA / WMA / Exponential Smoothing / Day-of-Week) are estimates, never guaranteed sales. Reorder POs always require your confirmation.",
                                fontFamily = InterFamily,
                                fontSize = 11.sp,
                                color = TealBlueDark,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    item {
                        SectionHeaderRow(
                            title = "D. Forecast & Reorder Suggestions (${report.forecasts.size})",
                            actionLabel = "${report.activeReorderSuggestions.size} actionable",
                            onAction = null
                        )
                    }
                    if (report.forecasts.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Default.Analytics,
                                title = "No forecasts available",
                                description = "Add products and record sales across multiple days to generate 7d, 14d, and 30d forecasts."
                            )
                        }
                    } else {
                        val sorted = report.forecasts.sortedWith(
                            compareByDescending<com.example.core.ProductForecastBundle> {
                                val p = planByProductId[it.product.id]
                                p != null && p.recommendedQty > 0.0 && !p.isBlockedByPendingPo
                            }.thenByDescending { it.demand.avgDailyDemand }
                        )
                        items(sorted, key = { "fc_${it.product.id}" }) { bundle ->
                            ForecastReorderCard(
                                bundle = bundle,
                                plan = planByProductId[bundle.product.id],
                                onOpenProduct = onOpenProduct,
                                onPreviewPo = { poPreviewPlan = it }
                            )
                        }
                    }
                }

                IntelSectionTab.SEASONAL -> {
                    item {
                        SectionHeaderRow(
                            title = "E. Observed Seasonal & Festival Patterns (${report.seasonalPatterns.size})",
                            actionLabel = null,
                            onAction = null
                        )
                    }
                    if (report.seasonalPatterns.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Default.CalendarMonth,
                                title = "No seasonal patterns yet",
                                description = "Seasonal uplift detection requires at least 21 days of real sales history for weekends, 45 days for month-start/end, or historical sales during Indian festival windows."
                            )
                        }
                    } else {
                        items(
                            report.seasonalPatterns,
                            key = { "seas_${it.productId}_${it.patternKind.name}_${it.periodLabel}" }
                        ) { insight ->
                            SeasonalPatternCard(item = insight, onOpenProduct = onOpenProduct)
                        }
                    }
                }

                IntelSectionTab.PRICES -> {
                    item {
                        SectionHeaderRow(
                            title = "F. Supplier Price Comparison (${report.supplierPriceComparisons.size})",
                            actionLabel = null,
                            onAction = null
                        )
                    }
                    if (report.supplierPriceComparisons.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Default.CompareArrows,
                                title = "No comparable supplier prices",
                                description = "Record non-cancelled purchase orders with unit costs to compare prices across strictly matching unit, pack size, and variant."
                            )
                        }
                    } else {
                        items(report.supplierPriceComparisons, key = { "sp_${it.comparisonKey}" }) { item ->
                            SupplierPriceCard(item = item, onOpenProduct = onOpenProduct)
                        }
                    }
                }

                IntelSectionTab.DISCREPANCIES -> {
                    item {
                        SoftCard(
                            shape = RoundedCornerShape(14.dp),
                            containerColor = AccentOrangeContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Stock mismatches are neutral reconciliation prompts comparing recorded stock against stock movements. The app never auto-adjusts stock or assumes cause — please verify physically before editing.",
                                fontFamily = InterFamily,
                                fontSize = 11.sp,
                                color = AccentOrange,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    item {
                        SectionHeaderRow(
                            title = "G. Stock Discrepancies (${report.stockDiscrepancies.size})",
                            actionLabel = null,
                            onAction = null
                        )
                    }
                    if (report.stockDiscrepancies.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Default.FactCheck,
                                title = "No discrepancies found",
                                description = "All products with stock movement logs match their recorded stock quantities within tolerance."
                            )
                        }
                    } else {
                        items(report.stockDiscrepancies, key = { "disc_${it.productId}" }) { item ->
                            DiscrepancyCard(item = item, onOpenProduct = onOpenProduct)
                        }
                    }
                }

                IntelSectionTab.HEALTH -> {
                    item {
                        InventoryHealthCard(health = report.health)
                    }
                    if (report.expiryBeforeSellWarnings.isNotEmpty()) {
                        item {
                            SectionHeaderRow(
                                title = "Expiry-Before-Sell Risks (${report.expiryBeforeSellWarnings.size})",
                                actionLabel = null,
                                onAction = null
                            )
                        }
                        items(report.expiryBeforeSellWarnings, key = { "h_exp_${it.productId}" }) { warning ->
                            ExpiryBeforeSellCard(item = warning, onOpenProduct = onOpenProduct)
                        }
                    }
                    item {
                        SectionHeaderRow(
                            title = "I. Insufficient Data Warnings (${report.insufficientDataWarnings.size})",
                            actionLabel = null,
                            onAction = null
                        )
                    }
                    if (report.insufficientDataWarnings.isEmpty()) {
                        item {
                            CompactEmptyNote("All products currently have sufficient historical records for forecasting.")
                        }
                    } else {
                        items(report.insufficientDataWarnings, key = { "h_insuff_${it.productId}" }) { w ->
                            InsufficientDataCard(warning = w, onOpenProduct = onOpenProduct)
                        }
                    }
                }
            }
        }
    }

    // Settings dialog: Lead Time & Review Period
    if (showSettingsDialog) {
        var leadText by remember(preferences) { mutableStateOf(preferences.defaultLeadTimeDays.toString()) }
        var reviewText by remember(preferences) { mutableStateOf(preferences.reviewPeriodDays.toString()) }
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = {
                Text(
                    "Reorder Parameters",
                    fontFamily = InterFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Stored locally per user account. Used to compute target stock = demand × (lead time + review period) + safety stock.",
                        fontFamily = InterFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = leadText,
                        onValueChange = { leadText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Default Lead Time (days, 0–60)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("intel_lead_time_input")
                    )
                    OutlinedTextField(
                        value = reviewText,
                        onValueChange = { reviewText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Review Period (days, 1–60)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("intel_review_period_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val lead = leadText.toIntOrNull()?.coerceIn(0, 60) ?: preferences.defaultLeadTimeDays
                        val review = reviewText.toIntOrNull()?.coerceIn(1, 60) ?: preferences.reviewPeriodDays
                        onSavePreferences(lead, review)
                        showSettingsDialog = false
                        onShowMessage("Updated lead time (${lead}d) & review period (${review}d).")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("intel_save_prefs_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSettingsDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Reorder PO confirmation dialog (manual approval required)
    val preview = poPreviewPlan
    if (preview != null) {
        AlertDialog(
            onDismissRequest = { poPreviewPlan = null },
            title = {
                Text(
                    "Confirm Draft Purchase Order",
                    fontFamily = InterFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        preview.product.name,
                        fontFamily = InterFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Supplier: ${preview.supplierName.ifBlank { "Unassigned supplier" }}",
                        fontFamily = InterFamily,
                        fontSize = 12.sp,
                        color = TealBlueDark
                    )
                    HorizontalDivider()
                    Text(
                        "Quantity: ${formatQty(preview.recommendedQty)} ${preview.product.unit}" +
                            if (preview.packSize > 1.0) " (${preview.packSizeLabel})" else "",
                        fontFamily = InterFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Est. Unit Cost: ${if (preview.estimatedUnitCost > 0.0) formatInr(preview.estimatedUnitCost) else "Unavailable"}",
                        fontFamily = InterFamily,
                        fontSize = 12.sp
                    )
                    Text(
                        "Est. Total: ${preview.estimatedTotalCost?.let { formatInr(it) } ?: "Unavailable"}",
                        fontFamily = InterFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        preview.inputsSummary,
                        fontFamily = InterFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        preview.formulaExplanation,
                        fontFamily = InterFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Creates a local-first draft PO (paid ₹0). No stock is added until you receive the PO.",
                        fontFamily = InterFamily,
                        fontSize = 11.sp,
                        color = AccentOrange
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onApproveReorderPo(preview)
                        poPreviewPlan = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("intel_confirm_po_button")
                ) {
                    Text("Confirm Draft PO")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { poPreviewPlan = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun OverviewCountTile(
    label: String,
    count: Int,
    bg: Color,
    fg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(16.dp),
        onClick = onClick,
        modifier = modifier.heightIn(min = 64.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
        ) {
            Text(
                text = count.toString(),
                fontFamily = InterFamily,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = fg
            )
            Text(
                text = label,
                fontFamily = InterFamily,
                fontSize = 11.sp,
                color = fg
            )
        }
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    actionLabel: String?,
    onAction: (() -> Unit)?
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
    ) {
        Text(
            text = title,
            fontFamily = InterFamily,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        if (!actionLabel.isNullOrBlank()) {
            if (onAction != null) {
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = actionLabel,
                        fontFamily = InterFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TealBlueDark
                    )
                }
            } else {
                StatusPill(
                    text = actionLabel,
                    containerColor = PaleBlueContainer,
                    contentColor = TealBlueDark
                )
            }
        }
    }
}

@Composable
private fun CompactEmptyNote(text: String) {
    SoftCard(
        shape = RoundedCornerShape(14.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = TealBlueDark,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                fontFamily = InterFamily,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
