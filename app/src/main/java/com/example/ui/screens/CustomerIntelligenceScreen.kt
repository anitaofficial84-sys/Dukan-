package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.CustomerIntelDateRange
import com.example.core.CustomerIntelPreferences
import com.example.core.CustomerIntelligenceReport
import com.example.core.CustomerOfferSuggestion
import com.example.core.formatInr
import com.example.core.shareTextMessage
import com.example.ui.components.CustomerLoyaltyOverviewCard
import com.example.ui.components.CustomerOfferSuggestionCard
import com.example.ui.components.CustomerProfileCard
import com.example.ui.components.CustomerRetentionTrendCard
import com.example.ui.components.CustomerTopProductCard
import com.example.ui.components.DashboardStatusBanner
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.SoftCard
import com.example.ui.theme.AccentOrange
import com.example.ui.theme.AccentOrangeContainer
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonError
import com.example.ui.theme.InterFamily
import com.example.ui.theme.PaleBlueContainer
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TealBlueDark

private enum class CustIntelTab(val label: String, val tag: String) {
    OVERVIEW("Overview", "cust_tab_overview"),
    NEW("New", "cust_tab_new"),
    REPEAT("Repeat", "cust_tab_repeat"),
    REGULAR("Regular", "cust_tab_regular"),
    AT_RISK("At Risk", "cust_tab_at_risk"),
    INACTIVE("Inactive", "cust_tab_inactive"),
    PRODUCTS("Top Items", "cust_tab_products"),
    PREFERENCES("Preferences", "cust_tab_preferences"),
    LOYALTY("Loyalty", "cust_tab_loyalty"),
    OFFERS("Offers", "cust_tab_offers"),
    TRENDS("Trends", "cust_tab_trends")
}

@Composable
fun CustomerIntelligenceScreen(
    report: CustomerIntelligenceReport,
    preferences: CustomerIntelPreferences,
    onSelectDateRange: (CustomerIntelDateRange, String, String) -> Unit,
    onSavePreferences: (CustomerIntelPreferences) -> Unit,
    onOpenCustomer: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    var activeTab by rememberSaveable { mutableStateOf(CustIntelTab.OVERVIEW) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showCustomDateDialog by remember { mutableStateOf(false) }
    var offerToReview by remember { mutableStateOf<CustomerOfferSuggestion?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("customer_intel_screen")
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
                modifier = Modifier.testTag("cust_intel_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Customer Intelligence",
                    fontFamily = InterFamily,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${report.freshnessLabel} • ${report.dateRangeLabel}",
                    fontFamily = InterFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = { showSettingsDialog = true },
                modifier = Modifier.testTag("cust_intel_settings_button")
            ) {
                Icon(Icons.Default.Tune, contentDescription = "Configure segment thresholds", tint = TealBlueDark)
            }
        }

        // Offline / sync awareness banner
        if (report.isOffline || report.failedSyncCount > 0 || report.pendingSyncCount > 0) {
            val msg = buildString {
                if (report.isOffline) append("Offline mode: using cached local customer records.")
                else append("Sync notice:")
                if (report.pendingSyncCount > 0) append(" ${report.pendingSyncCount} pending.")
                if (report.failedSyncCount > 0) append(" ${report.failedSyncCount} failed.")
            }.trim()
            DashboardStatusBanner(
                message = msg,
                isError = report.failedSyncCount > 0,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }

        // Date range filter chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(CustomerIntelDateRange.entries, key = { it.name }) { range ->
                FilterChip(
                    selected = report.dateRange == range,
                    onClick = {
                        if (range == CustomerIntelDateRange.CUSTOM) {
                            showCustomDateDialog = true
                        } else {
                            onSelectDateRange(range, report.customStartIso, report.customEndIso)
                        }
                    },
                    leadingIcon = if (range == CustomerIntelDateRange.CUSTOM) {
                        { Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(15.dp)) }
                    } else null,
                    label = {
                        Text(range.shortLabel, fontFamily = InterFamily, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("cust_range_${range.name.lowercase()}")
                )
            }
        }

        // Section chips A–K
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(CustIntelTab.entries, key = { it.name }) { tab ->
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
                    modifier = Modifier.heightIn(min = 48.dp).testTag(tab.tag)
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 128.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            when (activeTab) {
                CustIntelTab.OVERVIEW -> {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            CustCountTile("Total", report.totalCustomers, PaleBlueContainer, TealBlueDark, { }, Modifier.weight(1f))
                            CustCountTile("Active", report.activeCustomersInRange, SuccessContainer, SuccessGreen, { }, Modifier.weight(1f))
                            CustCountTile("Repeat", report.repeatCustomers.size, SuccessContainer, SuccessGreen, { activeTab = CustIntelTab.REPEAT }, Modifier.weight(1f))
                            CustCountTile("At Risk", report.atRiskCustomers.size, AccentOrangeContainer, AccentOrange, { activeTab = CustIntelTab.AT_RISK }, Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            CustCountTile("New", report.newCustomers.size, PaleBlueContainer, TealBlueDark, { activeTab = CustIntelTab.NEW }, Modifier.weight(1f))
                            CustCountTile("Regular", report.regularCustomers.size, SuccessContainer, SuccessGreen, { activeTab = CustIntelTab.REGULAR }, Modifier.weight(1f))
                            CustCountTile("Inactive", report.inactiveCustomers.size, CrimsonContainer, CrimsonError, { activeTab = CustIntelTab.INACTIVE }, Modifier.weight(1f))
                            CustCountTile("Offers", report.offerSuggestions.size, AccentOrangeContainer, AccentOrange, { activeTab = CustIntelTab.OFFERS }, Modifier.weight(1f))
                        }
                    }
                    if (report.duplicateBillsSkipped > 0 || report.cancelledBillsExcluded > 0 || report.oldBalancePaymentsExcludedFromSales > 0.01) {
                        item {
                            SoftCard(shape = RoundedCornerShape(14.dp), containerColor = PaleBlueContainer.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "Accuracy check: skipped ${report.duplicateBillsSkipped} dup bill(s), excluded ${report.cancelledBillsExcluded} cancelled bill(s), reconciled ${report.splitBillsReconciled} split bill(s), kept ${formatInr(report.oldBalancePaymentsExcludedFromSales, false)} old-due repayments separate from sales.",
                                    fontFamily = InterFamily,
                                    fontSize = 11.sp,
                                    color = TealBlueDark,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                    item {
                        CustomerLoyaltyOverviewCard(overview = report.loyaltyOverview)
                    }
                    if (report.retentionTrends.isNotEmpty()) {
                        item { CustomerRetentionTrendCard(trends = report.retentionTrends) }
                    }
                    if (report.offerSuggestions.isNotEmpty()) {
                        item {
                            CustSectionHeader("Suggested Follow-Ups (${report.offerSuggestions.size})", "View all") {
                                activeTab = CustIntelTab.OFFERS
                            }
                        }
                        items(report.offerSuggestions.take(2), key = { "ov_of_${it.id}" }) { offer ->
                            CustomerOfferSuggestionCard(offer, onPreviewShare = { offerToReview = it }, onOpenCustomer = onOpenCustomer)
                        }
                    }
                    if (report.profiles.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Default.Group,
                                title = "No customers yet",
                                description = "Add customers and link bills in POS to unlock local buying behaviour, segmentation, and retention insights."
                            )
                        }
                    } else {
                        item { CustSectionHeader("Top Customers in Period", null, null) }
                        items(report.profiles.take(5), key = { "ov_c_${it.customer.id}" }) { profile ->
                            CustomerProfileCard(profile = profile, onOpenCustomer = onOpenCustomer)
                        }
                    }
                }

                CustIntelTab.NEW -> {
                    item { CustSectionHeader("B. New Customers (${report.newCustomers.size})", null, null) }
                    if (report.newCustomers.isEmpty()) {
                        item { EmptyStatePanel(Icons.Default.Group, "No new customers", "No customers match ≤${preferences.newCustomerWindowDays}d history and ≤2 bills.") }
                    } else {
                        items(report.newCustomers, key = { "new_${it.customer.id}" }) { CustomerProfileCard(it, onOpenCustomer) }
                    }
                }

                CustIntelTab.REPEAT -> {
                    item { CustSectionHeader("C. Repeat Customers (${report.repeatCustomers.size})", null, null) }
                    if (report.repeatCustomers.isEmpty()) {
                        item { EmptyStatePanel(Icons.Default.Group, "No repeat customers", "Customers with 2 or more completed bills appear here.") }
                    } else {
                        items(report.repeatCustomers, key = { "rep_${it.customer.id}" }) { CustomerProfileCard(it, onOpenCustomer) }
                    }
                }

                CustIntelTab.REGULAR -> {
                    item { CustSectionHeader("D. Regular Customers (${report.regularCustomers.size})", null, null) }
                    if (report.regularCustomers.isEmpty()) {
                        item { EmptyStatePanel(Icons.Default.Group, "No regular customers", "Requires ≥${preferences.regularMinBills90d} completed bills in 90 days.") }
                    } else {
                        items(report.regularCustomers, key = { "reg_${it.customer.id}" }) { CustomerProfileCard(it, onOpenCustomer) }
                    }
                }

                CustIntelTab.AT_RISK -> {
                    item { CustSectionHeader("E. At-Risk Customers (${report.atRiskCustomers.size})", null, null) }
                    if (report.atRiskCustomers.isEmpty()) {
                        item { EmptyStatePanel(Icons.Default.Group, "No at-risk flags", "No repeat customers currently show an extended gap or ≥25% spend drop.") }
                    } else {
                        items(report.atRiskCustomers, key = { "risk_${it.customer.id}" }) {
                            CustomerProfileCard(it, onOpenCustomer, showRetentionDetails = true)
                        }
                    }
                }

                CustIntelTab.INACTIVE -> {
                    item { CustSectionHeader("F. Inactive Customers (${report.inactiveCustomers.size})", null, null) }
                    if (report.inactiveCustomers.isEmpty()) {
                        item { EmptyStatePanel(Icons.Default.Group, "No inactive customers", "Only established customers (≥2 bills, ≥${preferences.minHistoryDaysForInactive}d history, ≥${preferences.inactiveDaysThreshold}d idle) are flagged.") }
                    } else {
                        items(report.inactiveCustomers, key = { "ina_${it.customer.id}" }) {
                            CustomerProfileCard(it, onOpenCustomer, showRetentionDetails = true)
                        }
                    }
                }

                CustIntelTab.PRODUCTS -> {
                    item { CustSectionHeader("G. Top Purchased Products (${report.topPurchasedProducts.size})", null, null) }
                    if (report.topPurchasedProducts.isEmpty()) {
                        item { EmptyStatePanel(Icons.Default.ShoppingBag, "No customer-linked product sales", "Link bills to customers in POS to see top items.") }
                    } else {
                        items(report.topPurchasedProducts, key = { "tp_${it.productId}_${it.productName}" }) {
                            CustomerTopProductCard(it)
                        }
                    }
                }

                CustIntelTab.PREFERENCES -> {
                    val prefProfiles = report.profiles.filter { it.topProducts.isNotEmpty() }
                    item { CustSectionHeader("H. Customer Purchase Preferences (${prefProfiles.size})", null, null) }
                    if (prefProfiles.isEmpty()) {
                        item { EmptyStatePanel(Icons.Default.ShoppingBag, "No preferences yet", "Record itemized customer bills to surface repeat combos & reminders.") }
                    } else {
                        items(prefProfiles, key = { "pref_${it.customer.id}" }) {
                            CustomerProfileCard(it, onOpenCustomer, showPreferencesDetails = true)
                        }
                    }
                }

                CustIntelTab.LOYALTY -> {
                    item { CustomerLoyaltyOverviewCard(overview = report.loyaltyOverview) }
                    item { CustSectionHeader("I. Loyalty Members (${report.loyaltyMembers.size})", null, null) }
                    if (report.loyaltyMembers.isEmpty()) {
                        item { EmptyStatePanel(Icons.Default.Star, "No loyalty members yet", "Customers with earned or active loyalty points appear here.") }
                    } else {
                        items(report.loyaltyMembers, key = { "loy_${it.customer.id}" }) {
                            CustomerProfileCard(it, onOpenCustomer)
                        }
                    }
                }

                CustIntelTab.OFFERS -> {
                    item { CustSectionHeader("J. Suggested Customer Offers (${report.offerSuggestions.size})", null, null) }
                    if (report.offerSuggestions.isEmpty()) {
                        item { EmptyStatePanel(Icons.Default.CardGiftcard, "No suggestions right now", "Suggestions appear only when supported by real purchase or loyalty records.") }
                    } else {
                        items(report.offerSuggestions, key = { "of_${it.id}" }) { offer ->
                            CustomerOfferSuggestionCard(offer, onPreviewShare = { offerToReview = it }, onOpenCustomer = onOpenCustomer)
                        }
                    }
                }

                CustIntelTab.TRENDS -> {
                    item { CustomerRetentionTrendCard(trends = report.retentionTrends) }
                    item {
                        SoftCard(shape = RoundedCornerShape(14.dp), containerColor = PaleBlueContainer.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Privacy note: analytics run strictly on local customer/bill records. Zero external AI calls, zero bulk automated messages, and zero sensitive profiling.",
                                fontFamily = InterFamily,
                                fontSize = 11.sp,
                                color = TealBlueDark,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Configurable Segment Thresholds Dialog
    if (showSettingsDialog) {
        var newDays by remember(preferences) { mutableStateOf(preferences.newCustomerWindowDays.toString()) }
        var regMin by remember(preferences) { mutableStateOf(preferences.regularMinBills90d.toString()) }
        var freqMin by remember(preferences) { mutableStateOf(preferences.frequentMinBills90d.toString()) }
        var highSpend by remember(preferences) { mutableStateOf(preferences.highActivityMinSpend90d.toInt().toString()) }
        var inactiveDays by remember(preferences) { mutableStateOf(preferences.inactiveDaysThreshold.toString()) }

        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("Segment Thresholds", fontFamily = InterFamily, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Saved locally per user account. Changes update segments immediately.", fontFamily = InterFamily, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = newDays, onValueChange = { newDays = it.filter(Char::isDigit).take(2) }, label = { Text("New Customer window (days)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = regMin, onValueChange = { regMin = it.filter(Char::isDigit).take(2) }, label = { Text("Regular min bills (90d)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = freqMin, onValueChange = { freqMin = it.filter(Char::isDigit).take(2) }, label = { Text("Frequent min bills (90d)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = highSpend, onValueChange = { highSpend = it.filter(Char::isDigit).take(7) }, label = { Text("High Activity spend ₹ (90d)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = inactiveDays, onValueChange = { inactiveDays = it.filter(Char::isDigit).take(3) }, label = { Text("Inactive idle threshold (days)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val updated = preferences.copy(
                            newCustomerWindowDays = newDays.toIntOrNull() ?: preferences.newCustomerWindowDays,
                            regularMinBills90d = regMin.toIntOrNull() ?: preferences.regularMinBills90d,
                            frequentMinBills90d = freqMin.toIntOrNull() ?: preferences.frequentMinBills90d,
                            highActivityMinSpend90d = highSpend.toDoubleOrNull() ?: preferences.highActivityMinSpend90d,
                            inactiveDaysThreshold = inactiveDays.toIntOrNull() ?: preferences.inactiveDaysThreshold
                        ).normalized()
                        onSavePreferences(updated)
                        showSettingsDialog = false
                        onShowMessage("Segment thresholds updated.")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSettingsDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            }
        )
    }

    // Custom Date Range Dialog (yyyy-MM-dd IST)
    if (showCustomDateDialog) {
        var startIso by remember { mutableStateOf(report.customStartIso.ifBlank { report.businessDateIso }) }
        var endIso by remember { mutableStateOf(report.customEndIso.ifBlank { report.businessDateIso }) }
        AlertDialog(
            onDismissRequest = { showCustomDateDialog = false },
            title = { Text("Custom Date Range (IST)", fontFamily = InterFamily, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = startIso, onValueChange = { startIso = it.take(10) }, label = { Text("Start date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = endIso, onValueChange = { endIso = it.take(10) }, label = { Text("End date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSelectDateRange(CustomerIntelDateRange.CUSTOM, startIso.trim(), endIso.trim())
                        showCustomDateDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDateDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            }
        )
    }

    // Opt-in Offer Review & Share Dialog (never sends automatically)
    val reviewOffer = offerToReview
    if (reviewOffer != null) {
        var editableMsg by remember(reviewOffer) { mutableStateOf(reviewOffer.suggestedOfferText) }
        AlertDialog(
            onDismissRequest = { offerToReview = null },
            title = { Text("Approve & Share Suggestion", fontFamily = InterFamily, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("To: ${reviewOffer.customerName} ${if (reviewOffer.customerPhone.isNotBlank()) "(${reviewOffer.customerPhone})" else "(no phone saved)"}", fontFamily = InterFamily, fontSize = 12.sp, color = TealBlueDark)
                    Text(reviewOffer.reason, fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = editableMsg,
                        onValueChange = { editableMsg = it },
                        label = { Text("Message preview (edit before sharing)") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Opens Android share sheet / official WhatsApp link only after you tap Share.", fontFamily = InterFamily, fontSize = 10.sp, color = AccentOrange)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        shareTextMessage(
                            context = context,
                            title = reviewOffer.title,
                            message = editableMsg,
                            phone = reviewOffer.customerPhone.ifBlank { null }
                        )
                        offerToReview = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("cust_offer_share_confirm")
                ) { Text("Share") }
            },
            dismissButton = {
                TextButton(onClick = { offerToReview = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CustCountTile(
    label: String,
    count: Int,
    bg: Color,
    fg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(color = bg, shape = RoundedCornerShape(14.dp), onClick = onClick, modifier = modifier.heightIn(min = 58.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center, modifier = Modifier.padding(6.dp)) {
            Text(count.toString(), fontFamily = InterFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = fg)
            Text(label, fontFamily = InterFamily, fontSize = 10.sp, color = fg, maxLines = 1)
        }
    }
}

@Composable
private fun CustSectionHeader(title: String, actionLabel: String?, onAction: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Text(title, fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(actionLabel, fontFamily = InterFamily, fontSize = 12.sp, color = TealBlueDark, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
