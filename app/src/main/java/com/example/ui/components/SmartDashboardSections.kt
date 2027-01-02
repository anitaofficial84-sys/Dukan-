package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.BusinessPerformanceOverview
import com.example.core.CustomerSupplierOverview
import com.example.core.DashboardActionTarget
import com.example.core.DashboardDateRange
import com.example.core.DashboardTrendPoint
import com.example.core.PeriodComparison
import com.example.core.SmartDashboardRules
import com.example.core.SmartInventoryOverview
import com.example.core.TodayBusinessSummary
import com.example.core.formatDateShort
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.ui.theme.AccentOrange
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonError
import com.example.ui.theme.InterFamily
import com.example.ui.theme.PaleBlueContainer
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TealBlueDark
import com.example.ui.theme.TealBluePrimary
import kotlin.math.abs

private fun formatDeltaBadge(delta: Double?): String =
    delta?.let { "${if (it > 0) "+" else ""}${it.toInt()}%" } ?: "No baseline"

@Composable
private fun MetricPairTile(
    label: String,
    value: String,
    subtext: String? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    onClick: (() -> Unit)? = null,
    testTag: String? = null,
    modifier: Modifier = Modifier
) {
    val baseMod = modifier
        .heightIn(min = 56.dp)
        .let { if (testTag != null) it.testTag(testTag) else it }
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        onClick = onClick ?: {},
        enabled = onClick != null,
        modifier = baseMod
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                fontFamily = InterFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                fontFamily = InterFamily,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtext.isNullOrBlank()) {
                Text(
                    text = subtext,
                    fontFamily = InterFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Section A: Today's Business Summary — separates Sales, Collections, Credit, Split,
 * Expenses, Customer Dues, and Profit (shown as "Unavailable" when cost data is missing).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayBusinessSummaryCard(
    summary: TodayBusinessSummary,
    isOffline: Boolean,
    selectedRange: DashboardDateRange,
    onAction: (DashboardActionTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    val syncIcon = when {
        summary.failedSyncCount > 0 -> Icons.Default.SyncProblem
        isOffline -> Icons.Default.CloudOff
        summary.pendingSyncCount > 0 -> Icons.Default.CloudQueue
        else -> Icons.Default.CloudDone
    }
    val syncText = when {
        summary.failedSyncCount > 0 -> "${summary.failedSyncCount} sync failed"
        isOffline && summary.pendingSyncCount > 0 -> "Offline • ${summary.pendingSyncCount} queued"
        isOffline -> "Offline cached"
        summary.pendingSyncCount > 0 -> "${summary.pendingSyncCount} queued"
        else -> "Synced"
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        // Primary Aqua Gradient Hero Banner
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .softCardShadow(shape = CardShape28, elevation = 12.dp)
                .clip(CardShape28)
                .background(Brush.linearGradient(listOf(TealBluePrimary, TealBlueDark)))
                .drawBehind {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.09f),
                        radius = size.height * 0.85f,
                        center = Offset(size.width * 0.92f, size.height * 0.14f)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.06f),
                        radius = size.height * 0.55f,
                        center = Offset(size.width * 0.10f, size.height * 1.1f)
                    )
                }
                .clickable { onAction(DashboardActionTarget.PROFIT_REPORTS) }
                .padding(18.dp)
                .testTag("dashboard_today_hero_card")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Text(
                            text = "TODAY'S NET SALES",
                            fontFamily = InterFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                        Text(
                            text = summary.dateLabel.ifBlank { "Asia/Kolkata" },
                            fontFamily = InterFamily,
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.75f)
                        )
                    }
                    Surface(
                        color = if (summary.failedSyncCount > 0) CrimsonError.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(50.dp),
                        onClick = { onAction(DashboardActionTarget.DATA_HEALTH) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("dashboard_sync_pill")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(syncIcon, contentDescription = syncText, tint = Color.White, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = syncText,
                                fontFamily = InterFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = formatInr(summary.netSales),
                        fontFamily = InterFamily,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${summary.billCount} bill${if (summary.billCount == 1) "" else "s"}",
                            fontFamily = InterFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        if (summary.returnedBillCount > 0 || summary.returnsAndRefunds > 0.01) {
                            Text(
                                text = "Returns ${formatInr(summary.returnsAndRefunds)}",
                                fontFamily = InterFamily,
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(
                        text = "Collected ${formatInr(summary.totalCollections)}",
                        containerColor = Color.White.copy(alpha = 0.2f),
                        contentColor = Color.White
                    )
                    StatusPill(
                        text = "Credit ${formatInr(summary.creditSales)}",
                        containerColor = Color.White.copy(alpha = 0.16f),
                        contentColor = Color.White
                    )
                    if (summary.unverifiedUpiAlertCount > 0) {
                        StatusPill(
                            text = "${summary.unverifiedUpiAlertCount} unverified UPI alert(s)",
                            containerColor = AccentOrange,
                            contentColor = Color.White
                        )
                    }
                }
            }
        }

        // Compact white accounting breakdown card (Sales ≠ Collections ≠ Credit ≠ Dues)
        SoftCard(
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(14.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Money Breakdown",
                        fontFamily = InterFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Sales • Collections • Dues kept separate",
                        fontFamily = InterFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricPairTile(
                        label = "Cash Collected",
                        value = formatInr(summary.totalCashCollections),
                        subtext = "Bills ${formatInr(summary.cashBillCollections, false)} • Rec ${formatInr(summary.udhaarRecoveredCash, false)}",
                        valueColor = SuccessGreen,
                        containerColor = SuccessContainer.copy(alpha = 0.55f),
                        onClick = { onAction(DashboardActionTarget.CASH_CLOSING) },
                        modifier = Modifier.weight(1f)
                    )
                    MetricPairTile(
                        label = "UPI Collected*",
                        value = formatInr(summary.totalUpiCollections),
                        subtext = "Recorded • Not bank-verified",
                        valueColor = TealBlueDark,
                        containerColor = PaleBlueContainer.copy(alpha = 0.7f),
                        onClick = { onAction(DashboardActionTarget.UPI_ALERTS) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricPairTile(
                        label = "Credit Sales",
                        value = formatInr(summary.creditSales),
                        subtext = "Issued today (not cash)",
                        modifier = Modifier.weight(1f),
                        onClick = { onAction(DashboardActionTarget.KHATA_CUSTOMERS) }
                    )
                    MetricPairTile(
                        label = "Split Payments",
                        value = "${summary.splitBillCount} bill${if (summary.splitBillCount == 1) "" else "s"}",
                        subtext = if (summary.splitBillCount > 0) {
                            "C ${formatInr(summary.splitCashTotal, false)} • U ${formatInr(summary.splitUpiTotal, false)}"
                        } else "No split bills today",
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricPairTile(
                        label = "Today's Expenses",
                        value = formatInr(summary.todayExpenses),
                        subtext = if (summary.supplierPaymentsToday > 0.01) {
                            "Sup paid ${formatInr(summary.supplierPaymentsToday, false)}"
                        } else "Operating spend",
                        valueColor = if (summary.todayExpenses > 0.01) CrimsonError else MaterialTheme.colorScheme.onSurface,
                        onClick = { onAction(DashboardActionTarget.PROFIT_REPORTS) },
                        modifier = Modifier.weight(1f)
                    )
                    MetricPairTile(
                        label = "Customer Dues",
                        value = formatInr(summary.outstandingCustomerDues),
                        subtext = "Total unpaid udhaar",
                        onClick = { onAction(DashboardActionTarget.KHATA_CUSTOMERS) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Gross Profit honesty gate: show Unavailable when cost data is missing
                Surface(
                    color = if (summary.hasReliableCostData) SuccessContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("dashboard_gross_profit_row")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Today's Gross Profit",
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when {
                                    summary.billCount == 0 -> "No active bills recorded today"
                                    summary.hasReliableCostData -> "All ${summary.costCoveredBillCount} bill(s) have purchase cost"
                                    else -> "Unavailable — ${summary.missingCostBillCount} bill(s) missing cost data"
                                },
                                fontFamily = InterFamily,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = if (summary.hasReliableCostData && summary.grossProfit != null) {
                                formatInr(summary.grossProfit)
                            } else "Unavailable",
                            fontFamily = InterFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (summary.hasReliableCostData && summary.grossProfit != null) {
                                SuccessGreen
                            } else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * Section B: Business Performance — Day/Week/Month comparisons + compact 7-day trend bar chart.
 */
@Composable
fun BusinessPerformanceCard(
    performance: BusinessPerformanceOverview,
    selectedRange: DashboardDateRange,
    onSelectRange: (DashboardDateRange) -> Unit,
    onOpenReports: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeComparison = when (selectedRange) {
        DashboardDateRange.TODAY -> performance.todayVsYesterday
        DashboardDateRange.WEEK_7D -> performance.thisWeekVsLastWeek
        DashboardDateRange.MONTH_30D -> performance.thisMonthVsLastMonth
    }

    SoftCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth().testTag("dashboard_performance_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Business Performance",
                        fontFamily = InterFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${activeComparison.currentRangeLabel} vs ${activeComparison.previousRangeLabel} (IST)",
                        fontFamily = InterFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(50.dp),
                    onClick = onOpenReports,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            "Reports",
                            fontFamily = InterFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(3.dp))
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Open reports",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            // Preferred Date Range selector
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                DashboardDateRange.entries.forEach { range ->
                    val selected = range == selectedRange
                    Surface(
                        color = if (selected) AccentOrange else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50.dp),
                        onClick = { onSelectRange(range) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("perf_range_${range.name.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                            Text(
                                text = range.shortLabel,
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Highlighted comparison rows for Sales / Bills / Collections / Profit
            ComparisonMetricRow("Sales trend", formatInr(activeComparison.currentSales), formatInr(activeComparison.previousSales), activeComparison.salesDeltaPercent)
            ComparisonMetricRow("Bill count", "${activeComparison.currentBills}", "${activeComparison.previousBills}", activeComparison.billsDeltaPercent)
            ComparisonMetricRow("Collections", formatInr(activeComparison.currentCollections), formatInr(activeComparison.previousCollections), activeComparison.collectionsDeltaPercent)
            ComparisonMetricRow(
                label = "Gross profit",
                currentText = activeComparison.currentGrossProfit?.let { formatInr(it) } ?: "Unavailable",
                previousText = activeComparison.previousGrossProfit?.let { formatInr(it) } ?: "Unavailable",
                deltaPercent = activeComparison.profitDeltaPercent,
                mutedWhenUnavailable = !activeComparison.hasReliableCostData
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

            // All 3 compact period snapshots visible at once
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                CompactDeltaChip("Day", performance.todayVsYesterday, modifier = Modifier.weight(1f))
                CompactDeltaChip("Week", performance.thisWeekVsLastWeek, modifier = Modifier.weight(1f))
                CompactDeltaChip("Month", performance.thisMonthVsLastMonth, modifier = Modifier.weight(1f))
            }

            // Compact 7-day bar sparkline (no oversized chart)
            if (performance.trend7Days.isNotEmpty()) {
                CompactSalesSparkline(points = performance.trend7Days)
            }
        }
    }
}

@Composable
private fun ComparisonMetricRow(
    label: String,
    currentText: String,
    previousText: String,
    deltaPercent: Double?,
    mutedWhenUnavailable: Boolean = false
) {
    val isPos = (deltaPercent ?: 0.0) >= 0.0
    val badgeColor = when {
        deltaPercent == null -> MaterialTheme.colorScheme.surfaceVariant
        isPos -> SuccessContainer
        else -> CrimsonContainer
    }
    val badgeTextColor = when {
        deltaPercent == null -> MaterialTheme.colorScheme.onSurfaceVariant
        isPos -> SuccessGreen
        else -> CrimsonError
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontFamily = InterFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "$currentText  (prev: $previousText)",
                fontFamily = InterFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (mutedWhenUnavailable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Surface(color = badgeColor, shape = RoundedCornerShape(50.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                if (deltaPercent != null) {
                    Icon(
                        imageVector = if (isPos) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                        contentDescription = null,
                        tint = badgeTextColor,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                }
                Text(
                    text = formatDeltaBadge(deltaPercent),
                    fontFamily = InterFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeTextColor
                )
            }
        }
    }
}

@Composable
private fun CompactDeltaChip(
    title: String,
    comparison: PeriodComparison,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
        ) {
            Text(
                text = title,
                fontFamily = InterFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = formatInr(comparison.currentSales, showDecimals = false),
                fontFamily = InterFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = formatDeltaBadge(comparison.salesDeltaPercent),
                fontFamily = InterFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    comparison.salesDeltaPercent == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    comparison.salesDeltaPercent >= 0 -> SuccessGreen
                    else -> CrimsonError
                }
            )
        }
    }
}

@Composable
private fun CompactSalesSparkline(points: List<DashboardTrendPoint>) {
    val maxVal = points.maxOfOrNull { maxOf(it.sales, it.collections) }?.coerceAtLeast(1.0) ?: 1.0
    val hasAny = points.any { it.sales > 0.01 || it.collections > 0.01 }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "7-Day Sales Trend (IST)",
                fontFamily = InterFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!hasAny) {
                Text(
                    text = "No trend data yet",
                    fontFamily = InterFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            points.forEach { pt ->
                val frac = (pt.sales / maxVal).toFloat().coerceIn(if (pt.sales > 0) 0.12f else 0.04f, 1f)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.68f)
                            .height((34f * frac).dp)
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                            .background(if (pt.sales > 0) TealBluePrimary else MaterialTheme.colorScheme.outlineVariant)
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = pt.label.take(2),
                        fontFamily = InterFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Section C: Smart Inventory Overview — 15d expiry, 30d dead stock, out-of-stock, expired,
 * reorder suggestions, and reliable stock value gate. Every alert links to Inventory filter.
 */
@Composable
fun SmartInventoryOverviewCard(
    inventory: SmartInventoryOverview,
    onAction: (DashboardActionTarget) -> Unit,
    onPrepareReorderPo: () -> Unit,
    modifier: Modifier = Modifier
) {
    SoftCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth().testTag("dashboard_inventory_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Smart Inventory", fontFamily = InterFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "${inventory.totalProducts} SKUs • Exp ≤${SmartDashboardRules.EXPIRY_WARNING_DAYS}d • Dead ${SmartDashboardRules.DEAD_STOCK_DAYS}d",
                            fontFamily = InterFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Stock Value", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = inventory.stockCostValue?.let { formatInr(it, showDecimals = false) } ?: "Unavailable",
                        fontFamily = InterFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (inventory.hasReliableStockCostData) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (inventory.stockedProductCount > 0 && !inventory.hasReliableStockCostData) {
                Text(
                    text = "Cost value unavailable: ${inventory.missingCostProductCount} stocked item(s) lack purchase price.",
                    fontFamily = InterFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MetricPairTile(
                    label = "Low Stock",
                    value = "${inventory.lowStockCount}",
                    subtext = "Below min level",
                    valueColor = if (inventory.lowStockCount > 0) AccentOrange else MaterialTheme.colorScheme.onSurface,
                    onClick = { onAction(DashboardActionTarget.INVENTORY_LOW) },
                    testTag = "inv_tile_low_stock",
                    modifier = Modifier.weight(1f)
                )
                MetricPairTile(
                    label = "Out of Stock",
                    value = "${inventory.outOfStockCount}",
                    subtext = "0 remaining",
                    valueColor = if (inventory.outOfStockCount > 0) CrimsonError else MaterialTheme.colorScheme.onSurface,
                    containerColor = if (inventory.outOfStockCount > 0) CrimsonContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    onClick = { onAction(DashboardActionTarget.INVENTORY_OUT_OF_STOCK) },
                    testTag = "inv_tile_out_of_stock",
                    modifier = Modifier.weight(1f)
                )
                MetricPairTile(
                    label = "Exp ≤15d",
                    value = "${inventory.expiringSoonCount15d}",
                    subtext = "Check shelf",
                    valueColor = if (inventory.expiringSoonCount15d > 0) AccentOrange else MaterialTheme.colorScheme.onSurface,
                    onClick = { onAction(DashboardActionTarget.INVENTORY_EXPIRING_15) },
                    testTag = "inv_tile_expiring",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MetricPairTile(
                    label = "Expired Stock",
                    value = "${inventory.expiredProductCount + inventory.expiredBatchCount}",
                    subtext = "${inventory.expiredProductCount} SKU • ${inventory.expiredBatchCount} batch",
                    valueColor = if (inventory.expiredProductCount + inventory.expiredBatchCount > 0) CrimsonError else MaterialTheme.colorScheme.onSurface,
                    onClick = { onAction(DashboardActionTarget.INVENTORY_EXPIRED) },
                    testTag = "inv_tile_expired",
                    modifier = Modifier.weight(1f)
                )
                MetricPairTile(
                    label = "Dead Stock",
                    value = "${inventory.deadStockCount30d}",
                    subtext = "No sale in 30d",
                    onClick = { onAction(DashboardActionTarget.INVENTORY_DEAD_STOCK) },
                    testTag = "inv_tile_dead_stock",
                    modifier = Modifier.weight(1f)
                )
                MetricPairTile(
                    label = "Reorder List",
                    value = "${inventory.reorderSuggestionCount}",
                    subtext = "Suggested SKUs",
                    onClick = { onAction(DashboardActionTarget.INVENTORY_LOW) },
                    testTag = "inv_tile_reorder",
                    modifier = Modifier.weight(1f)
                )
            }

            if (inventory.topReorderSuggestions.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                inventory.topReorderSuggestions.take(3).forEach { sug ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onAction(
                                    if (sug.product.stockQty <= 0.001) DashboardActionTarget.INVENTORY_OUT_OF_STOCK
                                    else DashboardActionTarget.INVENTORY_LOW
                                )
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                sug.product.name,
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "Stock ${formatQty(sug.product.stockQty)} • Order ${formatQty(sug.suggestedQty)} ${sug.product.unit}" +
                                    if (sug.product.purchasePrice > 0.001) " (~${formatInr(sug.estimatedCost, false)})" else "",
                                fontFamily = InterFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            text = if (sug.product.stockQty <= 0.001) "Out" else if (sug.daysLeftEstimate > 0) "${sug.daysLeftEstimate}d left" else "Order",
                            containerColor = if (sug.product.stockQty <= 0.001) CrimsonContainer else MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = if (sug.product.stockQty <= 0.001) CrimsonError else MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }

                Button(
                    onClick = onPrepareReorderPo,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("smart_reorder_po_button")
                ) {
                    Icon(Icons.Default.LocalShipping, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Prepare Reorder Purchase Order", fontFamily = InterFamily, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/**
 * Section D: Customer & Supplier Overview — totals, active 30d customers, pending dues,
 * recent payments, supplier outstanding, recent PO activity & important dues.
 */
@Composable
fun CustomerSupplierOverviewCard(
    people: CustomerSupplierOverview,
    onAction: (DashboardActionTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    SoftCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth().testTag("dashboard_people_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.People, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Customers & Suppliers", fontFamily = InterFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MetricPairTile(
                    label = "Customers",
                    value = "${people.totalCustomers}",
                    subtext = "${people.activeCustomers30d} active (30d)",
                    onClick = { onAction(DashboardActionTarget.KHATA_CUSTOMERS) },
                    modifier = Modifier.weight(1f)
                )
                MetricPairTile(
                    label = "Customer Dues",
                    value = formatInr(people.pendingCustomerDues, showDecimals = false),
                    subtext = "${people.customersWithDuesCount} pending",
                    valueColor = if (people.pendingCustomerDues > 0.01) AccentOrange else SuccessGreen,
                    onClick = { onAction(DashboardActionTarget.KHATA_CUSTOMERS) },
                    modifier = Modifier.weight(1f)
                )
                MetricPairTile(
                    label = "Supplier Due",
                    value = formatInr(people.totalSupplierOutstanding, showDecimals = false),
                    subtext = "${people.suppliersWithDuesCount}/${people.totalSuppliers} pending",
                    valueColor = if (people.totalSupplierOutstanding > 0.01) CrimsonError else SuccessGreen,
                    onClick = { onAction(DashboardActionTarget.KHATA_SUPPLIERS) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (people.recentPayments.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Text("Recent Customer Payments", fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                people.recentPayments.take(3).forEach { pay ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pay.customerName, fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${pay.paymentMode}", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(formatInr(pay.amount), fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SuccessGreen)
                    }
                }
            }

            if (people.importantPendingSuppliers.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Text("Important Supplier Payments Due", fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                people.importantPendingSuppliers.take(3).forEach { sup ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onAction(DashboardActionTarget.KHATA_SUPPLIERS) }
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sup.name, fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(sup.category.ifBlank { "Supplier" }, fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(formatInr(sup.outstandingBalance), fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CrimsonError)
                    }
                }
            }

            if (people.recentPurchaseOrders.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Text("Recent Purchase Activity", fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                people.recentPurchaseOrders.take(3).forEach { po ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onAction(DashboardActionTarget.KHATA_SUPPLIERS) }
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${po.poNumber.ifBlank { "PO" }} • ${po.supplierName}", fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(11.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(3.dp))
                                Text("${formatDateShort(po.createdAt)} • ${po.status}", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(formatInr(po.totalAmount), fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
