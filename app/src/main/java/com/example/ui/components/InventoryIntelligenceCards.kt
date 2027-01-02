package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Preview
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.DemandTrendStatus
import com.example.core.ExpiryBeforeSellWarning
import com.example.core.ForecastConfidence
import com.example.core.InsufficientDataWarning
import com.example.core.InventoryHealthBreakdown
import com.example.core.ProductDemandMetrics
import com.example.core.ProductForecastBundle
import com.example.core.SeasonalDemandInsight
import com.example.core.SmartReorderPlan
import com.example.core.StockDiscrepancyItem
import com.example.core.SupplierPriceComparisonItem
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.ui.theme.AccentOrange
import com.example.ui.theme.AccentOrangeContainer
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonError
import com.example.ui.theme.InterFamily
import com.example.ui.theme.PaleBlueContainer
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TealBlueDark

@Composable
fun DemandTrendCard(
    metrics: ProductDemandMetrics,
    onOpenProduct: (String) -> Unit
) {
    val (badgeBg, badgeFg) = when (metrics.trendStatus) {
        DemandTrendStatus.INCREASING -> SuccessContainer to SuccessGreen
        DemandTrendStatus.DECLINING -> CrimsonContainer to CrimsonError
        DemandTrendStatus.ZERO_STOCK_PAUSED -> AccentOrangeContainer to AccentOrange
        DemandTrendStatus.NEW_PRODUCT -> PaleBlueContainer to TealBlueDark
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    SoftCard(
        shape = RoundedCornerShape(18.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().testTag("intel_demand_${metrics.product.id}")
    ) {
        Surface(color = Color.Transparent, onClick = { onOpenProduct(metrics.product.id) }, modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(metrics.product.name, fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "Stock: ${formatQty(metrics.product.stockQty)} ${metrics.product.unit} • Last sale: ${metrics.daysSinceLastSale?.let { "${it}d ago" } ?: "never"}",
                            fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    StatusPill(text = metrics.trendStatus.label, containerColor = badgeBg, contentColor = badgeFg)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricChip("7d", formatQty(metrics.units7d), metrics.change7dPercent)
                    MetricChip("30d", formatQty(metrics.units30d), metrics.change30dPercent)
                    MetricChip("90d", formatQty(metrics.units90d), null)
                    MetricChip("Avg/d", formatQty(metrics.avgDailyDemand), null)
                }
                if (metrics.zeroStockDaysDetected > 0 || metrics.unitsReturned30d > 0.0) {
                    Text(
                        buildString {
                            if (metrics.zeroStockDaysDetected > 0) append("${metrics.zeroStockDaysDetected} out-of-stock day(s) adjusted. ")
                            if (metrics.unitsReturned30d > 0.0) append("${formatQty(metrics.unitsReturned30d)} returned in 30d.")
                        },
                        fontFamily = InterFamily, fontSize = 10.sp, color = AccentOrange
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricChip(label: String, value: String, deltaPct: Double?) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, fontFamily = InterFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (deltaPct != null) {
                val up = deltaPct >= 0
                Icon(
                    if (up) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                    contentDescription = null,
                    tint = if (up) SuccessGreen else CrimsonError,
                    modifier = Modifier.size(13.dp)
                )
                Text("${if (up) "+" else ""}${deltaPct.toInt()}%", fontFamily = InterFamily, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = if (up) SuccessGreen else CrimsonError)
            }
        }
    }
}

@Composable
fun ForecastReorderCard(
    bundle: ProductForecastBundle,
    plan: SmartReorderPlan?,
    onOpenProduct: (String) -> Unit,
    onPreviewPo: (SmartReorderPlan) -> Unit
) {
    val f7 = bundle.forecast7d
    val f14 = bundle.forecast14d
    val f30 = bundle.forecast30d
    val (cBg, cFg) = when (f7.confidence) {
        ForecastConfidence.HIGH -> SuccessContainer to SuccessGreen
        ForecastConfidence.MEDIUM -> AccentOrangeContainer to AccentOrange
        ForecastConfidence.LOW -> PaleBlueContainer to TealBlueDark
        ForecastConfidence.INSUFFICIENT -> CrimsonContainer to CrimsonError
    }

    SoftCard(
        shape = RoundedCornerShape(18.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (plan != null && plan.recommendedQty > 0.0 && !plan.isBlockedByPendingPo) AccentOrange.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag("intel_forecast_${bundle.product.id}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(14.dp)) {
            Surface(color = Color.Transparent, onClick = { onOpenProduct(bundle.product.id) }, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(bundle.product.name, fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${f7.method.label} • ${f7.dataPeriodLabel}", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusPill(text = f7.confidence.label, containerColor = cBg, contentColor = cFg)
                }
            }

            if (!f7.isReliable) {
                Surface(color = CrimsonContainer.copy(alpha = 0.45f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(f7.limitations, fontFamily = InterFamily, fontSize = 11.sp, color = CrimsonError, modifier = Modifier.padding(8.dp))
                }
            } else {
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    ForecastHorizonPill("7d est.", "${formatQty(f7.predictedDemand ?: 0.0)}")
                    ForecastHorizonPill("14d est.", "${formatQty(f14.predictedDemand ?: 0.0)}")
                    ForecastHorizonPill("30d est.", "${formatQty(f30.predictedDemand ?: 0.0)}")
                    ForecastHorizonPill("Hist/d", formatQty(f7.historicalAvgDaily))
                }
                Text(f7.formulaExplanation, fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(f7.limitations, fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (plan != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Text(plan.inputsSummary, fontFamily = InterFamily, fontSize = 10.sp, color = TealBlueDark)
                Text(plan.formulaExplanation, fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (plan.isBlockedByPendingPo) {
                    StatusPill(
                        text = "Covered by pending PO: ${plan.pendingPoNumbers.joinToString(", ")}",
                        containerColor = PaleBlueContainer,
                        contentColor = TealBlueDark
                    )
                } else if (plan.recommendedQty > 0.0) {
                    Button(
                        onClick = { onPreviewPo(plan) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("intel_reorder_btn_${bundle.product.id}")
                    ) {
                        Icon(Icons.Default.Preview, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Preview PO: +${formatQty(plan.recommendedQty)} ${bundle.product.unit}" +
                                (plan.estimatedTotalCost?.let { " (${formatInr(it, false)})" } ?: ""),
                            fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ForecastHorizonPill(label: String, value: String) {
    Surface(color = PaleBlueContainer.copy(alpha = 0.55f), shape = RoundedCornerShape(10.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(label, fontFamily = InterFamily, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TealBlueDark)
        }
    }
}

@Composable
fun SeasonalPatternCard(item: SeasonalDemandInsight, onOpenProduct: (String) -> Unit) {
    SoftCard(shape = RoundedCornerShape(18.dp), containerColor = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Surface(color = Color.Transparent, onClick = { onOpenProduct(item.productId) }, modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text(item.productName, fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    StatusPill(text = "+${item.changePercent.toInt()}% observed", containerColor = SuccessContainer, contentColor = SuccessGreen)
                }
                Text("${item.patternKind.label} • ${item.periodLabel} vs ${item.comparisonPeriodLabel}", fontFamily = InterFamily, fontSize = 11.sp, color = TealBlueDark)
                Text("Observed avg: ${formatQty(item.currentAvgDaily)}/day vs baseline ${formatQty(item.baselineAvgDaily)}/day • Confidence: ${item.confidence.label}", fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Observed pattern (not a guaranteed prediction): ${item.suggestedAction}", fontFamily = InterFamily, fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun SupplierPriceCard(item: SupplierPriceComparisonItem, onOpenProduct: (String) -> Unit) {
    SoftCard(shape = RoundedCornerShape(18.dp), containerColor = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Surface(color = Color.Transparent, onClick = { onOpenProduct(item.productId) }, modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.productName, fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("${item.variant} • ${item.unitAndPackSize}", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    item.spreadPercent?.let {
                        StatusPill(text = "${it.toInt()}% spread", containerColor = AccentOrangeContainer, contentColor = AccentOrange)
                    }
                }
                item.offers.forEach { o ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(o.supplierName + if (o.isLowestComparable) " (Lowest recorded)" else "", fontFamily = InterFamily, fontSize = 12.sp, fontWeight = if (o.isLowestComparable) FontWeight.Bold else FontWeight.Medium, color = if (o.isLowestComparable) SuccessGreen else MaterialTheme.colorScheme.onSurface)
                            Text("${o.purchaseCount} PO(s) • Avg ${o.averagePrice?.let(::formatInr) ?: "N/A"} • Prev ${o.previousPrice?.let(::formatInr) ?: "N/A"}", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            o.latestPrice?.let(::formatInr) ?: "Missing price",
                            fontFamily = InterFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (o.hasMissingPrice) CrimsonError else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Text("Cancelled POs excluded. Lowest comparable price is shown for review only — never auto-selected.", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun DiscrepancyCard(item: StockDiscrepancyItem, onOpenProduct: (String) -> Unit) {
    SoftCard(shape = RoundedCornerShape(18.dp), containerColor = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, AccentOrange.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth()) {
        Surface(color = Color.Transparent, onClick = { onOpenProduct(item.productId) }, modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(item.productName, fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    StatusPill(text = "Diff ${if (item.difference > 0) "+" else ""}${formatQty(item.difference)}", containerColor = AccentOrangeContainer, contentColor = AccentOrange)
                }
                Text("Expected: ${formatQty(item.expectedStock)} ${item.unit} • Recorded: ${formatQty(item.recordedStock)} ${item.unit} (${item.relevantMovementCount} movements)", fontFamily = InterFamily, fontSize = 12.sp)
                Text("Open=${formatQty(item.openingStock)}, Buy=${formatQty(item.purchasesIn)}, Sale=-${formatQty(item.salesOut)}, Ret=+${formatQty(item.returnsIn)}, Dmg=-${formatQty(item.damagedOut)}, Exp=-${formatQty(item.expiredOut)}, Adj=${formatQty(item.manualAdjustDelta)}", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                item.possibleExplanations.forEach { exp ->
                    Text("• $exp", fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun ExpiryBeforeSellCard(item: ExpiryBeforeSellWarning, onOpenProduct: (String) -> Unit) {
    SoftCard(shape = RoundedCornerShape(18.dp), containerColor = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Surface(color = Color.Transparent, onClick = { onOpenProduct(item.productId) }, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.padding(14.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.productName, fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("${formatQty(item.expiringQty)} ${item.unit} expires ${item.earliestExpiryIso} (${item.daysToExpiry}d) • Expected sale ${formatQty(item.expectedSalesBeforeExpiry)}", fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusPill(text = "${formatQty(item.atRiskQty)} risk", containerColor = CrimsonContainer, contentColor = CrimsonError)
            }
        }
    }
}

@Composable
fun InventoryHealthCard(health: InventoryHealthBreakdown) {
    SoftCard(shape = RoundedCornerShape(22.dp), containerColor = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().testTag("intel_health_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text("Inventory Health Score", fontFamily = InterFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(health.statusLabel, fontFamily = InterFamily, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (health.isSufficientData && health.overallScore != null) {
                    val col = when {
                        health.overallScore >= 80 -> SuccessGreen
                        health.overallScore >= 60 -> AccentOrange
                        else -> CrimsonError
                    }
                    Text("${health.overallScore}/100", fontFamily = InterFamily, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = col)
                } else {
                    StatusPill("Insufficient data", CrimsonContainer, CrimsonError)
                }
            }
            Text(health.formulaExplanation, fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            health.factors.forEach { f ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("${f.name} (${f.weightPercent}%)", fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("${f.score}/100 • ${f.underlyingCountText}", fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LinearProgressIndicator(
                        progress = { f.score / 100f },
                        color = if (f.score >= 80) SuccessGreen else if (f.score >= 60) AccentOrange else CrimsonError,
                        trackColor = PaleBlueContainer,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
fun InsufficientDataCard(warning: InsufficientDataWarning, onOpenProduct: (String) -> Unit) {
    SoftCard(shape = RoundedCornerShape(16.dp), containerColor = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Surface(color = Color.Transparent, onClick = { onOpenProduct(warning.productId) }, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                Icon(Icons.Default.Info, contentDescription = null, tint = TealBlueDark, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(warning.productName, fontFamily = InterFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(warning.reason, fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
