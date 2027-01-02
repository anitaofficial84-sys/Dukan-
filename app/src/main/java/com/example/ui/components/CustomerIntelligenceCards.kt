package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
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
import com.example.core.CustomerConfidence
import com.example.core.CustomerIntelligenceProfile
import com.example.core.CustomerLoyaltyOverview
import com.example.core.CustomerOfferSuggestion
import com.example.core.CustomerRetentionTrendPoint
import com.example.core.CustomerSegment
import com.example.core.TopCustomerProductStat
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomerProfileCard(
    profile: CustomerIntelligenceProfile,
    onOpenCustomer: (String) -> Unit,
    showRetentionDetails: Boolean = false,
    showPreferencesDetails: Boolean = false
) {
    val c = profile.customer
    val isFlagged = profile.retention.isFlagged || profile.segments.any { it.segment == CustomerSegment.INACTIVE_CUSTOMER }
    SoftCard(
        shape = RoundedCornerShape(18.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isFlagged) AccentOrange.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cust_intel_card_${c.id}")
    ) {
        Surface(
            color = Color.Transparent,
            onClick = { onOpenCustomer(c.id) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = c.name,
                            fontFamily = InterFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                if (c.phone.isNotBlank()) append("${c.phone} • ")
                                append("${profile.lifetimeCompletedBills} completed bill(s)")
                                profile.daysSinceLastPurchase?.let { append(" • ${it}d ago") }
                            },
                            fontFamily = InterFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "Open customer history",
                        tint = TealBlueDark,
                        modifier = Modifier.size(20.dp)
                    )
                }

                if (profile.segments.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        profile.segments.forEach { seg ->
                            val (bg, fg) = segmentColors(seg.segment)
                            StatusPill(text = seg.segment.shortTag, containerColor = bg, contentColor = fg)
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    SmallStat("Period", formatInr(profile.periodPurchaseValue, false))
                    SmallStat("Lifetime", formatInr(profile.lifetimeCompletedValue, false))
                    SmallStat("Avg bill", formatInr(profile.avgBillValue, false))
                    SmallStat("Due", formatInr(profile.payments.outstandingBalance, false), highlight = profile.payments.outstandingBalance > 0.01)
                }

                // Value Separation: Historical vs Estimate
                Text(
                    text = buildString {
                        append("Hist. value: ${formatInr(profile.value.historicalCompletedValue, false)}")
                        if (profile.value.hasReliableCost && profile.value.historicalContributionMargin != null) {
                            append(" • Margin: ${formatInr(profile.value.historicalContributionMargin, false)}")
                        } else {
                            append(" • Margin: N/A (cost missing)")
                        }
                        if (profile.value.estimatedFuture90dValue != null) {
                            append(" • Est. 90d: ${formatInr(profile.value.estimatedFuture90dValue, false)} (${profile.value.futureConfidence.label})")
                        }
                    },
                    fontFamily = InterFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = profile.payments.paymentBehaviourNote,
                    fontFamily = InterFamily,
                    fontSize = 10.sp,
                    color = TealBlueDark
                )

                if (showRetentionDetails && profile.retention.reason.isNotBlank()) {
                    Surface(
                        color = if (profile.retention.isFlagged) AccentOrangeContainer.copy(alpha = 0.55f) else PaleBlueContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(8.dp)) {
                            if (profile.retention.isFlagged) {
                                Icon(Icons.Default.WarningAmber, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(profile.retention.reason, fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
                                Text("${profile.retention.evidenceSummary} • ${profile.retention.disclaimer}", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                if (showPreferencesDetails && profile.topProducts.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Text(
                        text = "Top items: " + profile.topProducts.take(4).joinToString(", ") {
                            "${it.productName} (${it.purchaseCount}x)"
                        },
                        fontFamily = InterFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (profile.productCombos.isNotEmpty()) {
                        Text(
                            text = "Bought together: " + profile.productCombos.take(2).joinToString("; ") {
                                "${it.productA} + ${it.productB} (${it.coOccurrenceBills}x)"
                            },
                            fontFamily = InterFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (profile.repeatRemindersDue.isNotEmpty()) {
                        Text(
                            text = "Repeat reminder due: ${profile.repeatRemindersDue.first().productName} (${profile.repeatRemindersDue.first().reminderReason})",
                            fontFamily = InterFamily,
                            fontSize = 10.sp,
                            color = AccentOrange,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

private fun segmentColors(seg: CustomerSegment): Pair<Color, Color> = when (seg) {
    CustomerSegment.NEW_CUSTOMER -> PaleBlueContainer to TealBlueDark
    CustomerSegment.REGULAR_CUSTOMER -> SuccessContainer to SuccessGreen
    CustomerSegment.FREQUENT_CUSTOMER -> SuccessContainer to SuccessGreen
    CustomerSegment.HIGH_PURCHASE_ACTIVITY -> PaleBlueContainer to TealBlueDark
    CustomerSegment.RETURNING_CUSTOMER -> SuccessContainer to SuccessGreen
    CustomerSegment.AT_RISK_CUSTOMER -> AccentOrangeContainer to AccentOrange
    CustomerSegment.INACTIVE_CUSTOMER -> CrimsonContainer to CrimsonError
    CustomerSegment.LOYALTY_MEMBER -> AccentOrangeContainer to AccentOrange
}

@Composable
private fun SmallStat(label: String, value: String, highlight: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, fontFamily = InterFamily, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            fontFamily = InterFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (highlight) CrimsonError else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun CustomerLoyaltyOverviewCard(overview: CustomerLoyaltyOverview) {
    SoftCard(
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().testTag("cust_intel_loyalty_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Star, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Loyalty & Rewards Overview", fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                StatusPill("${overview.loyaltyMembersCount} members", AccentOrangeContainer, AccentOrange)
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                SmallStat("Active pts", "${overview.totalPointsOutstanding}")
                SmallStat("Value", formatInr(overview.totalPointsRupeeValue, false))
                SmallStat("Earned", "${overview.totalPointsEarned}")
                SmallStat("Redeemed", "${overview.totalPointsRedeemed}")
            }
            Text(
                text = "${overview.rewardEligibleCount} customer(s) eligible for rewards • ${overview.expiryRuleNote}",
                fontFamily = InterFamily,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (overview.duplicateEventsPreventedOrDetected > 0) {
                Text(
                    text = "Audit note: ${overview.duplicateEventsPreventedOrDetected} duplicate loyalty event(s) flagged for review.",
                    fontFamily = InterFamily,
                    fontSize = 10.sp,
                    color = CrimsonError
                )
            }
        }
    }
}

@Composable
fun CustomerOfferSuggestionCard(
    offer: CustomerOfferSuggestion,
    onPreviewShare: (CustomerOfferSuggestion) -> Unit,
    onOpenCustomer: (String) -> Unit
) {
    val (cBg, cFg) = when (offer.confidence) {
        CustomerConfidence.HIGH -> SuccessContainer to SuccessGreen
        CustomerConfidence.MEDIUM -> AccentOrangeContainer to AccentOrange
        else -> PaleBlueContainer to TealBlueDark
    }
    SoftCard(
        shape = RoundedCornerShape(18.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, AccentOrange.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth().testTag("cust_offer_${offer.id}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(14.dp)) {
            Surface(color = Color.Transparent, onClick = { onOpenCustomer(offer.customerId) }, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CardGiftcard, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(offer.title, fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("${offer.customerName} • ${offer.category.label}", fontFamily = InterFamily, fontSize = 11.sp, color = TealBlueDark)
                    }
                    StatusPill(offer.confidence.label, cBg, cFg)
                }
            }
            Text(offer.reason, fontFamily = InterFamily, fontSize = 12.sp)
            Text("Evidence: ${offer.supportingEvidence}", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            offer.estimatedImpactText?.let {
                Text("Impact (estimate): $it", fontFamily = InterFamily, fontSize = 10.sp, color = TealBlueDark)
            }
            Text("Suggestion only — no automatic discount, coupon, or message.", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(
                onClick = { onPreviewShare(offer) },
                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cust_offer_preview_${offer.id}")
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Review & Share Suggestion", fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun CustomerTopProductCard(stat: TopCustomerProductStat) {
    SoftCard(shape = RoundedCornerShape(16.dp), containerColor = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.padding(14.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stat.productName, fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("${stat.category} • ${stat.uniqueCustomers} customer(s) • ${formatQty(stat.totalQty)} units", fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(formatInr(stat.totalRevenue, false), fontFamily = InterFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TealBlueDark)
        }
    }
}

@Composable
fun CustomerRetentionTrendCard(trends: List<CustomerRetentionTrendPoint>) {
    val maxActive = (trends.maxOfOrNull { it.activeCustomers } ?: 1).coerceAtLeast(1)
    SoftCard(shape = RoundedCornerShape(18.dp), containerColor = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().testTag("cust_intel_trends_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(14.dp)) {
            Text("Retention Trends (Rolling 30-Day Buckets)", fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            trends.forEach { pt ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("${pt.label} (${pt.rangeStartIso.takeLast(5)}..${pt.rangeEndIso.takeLast(5)})", fontFamily = InterFamily, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text("${pt.activeCustomers} active (${pt.returningCustomers} ret, ${pt.newCustomers} new)", fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LinearProgressIndicator(
                        progress = { (pt.activeCustomers.toFloat() / maxActive.toFloat()).coerceIn(0f, 1f) },
                        color = TealBlueDark,
                        trackColor = PaleBlueContainer,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
