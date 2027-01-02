package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.DashboardActionTarget
import com.example.core.DashboardDateRange
import com.example.core.DashboardPreferences
import com.example.core.DashboardQuickActionId
import com.example.core.DashboardSectionId
import com.example.core.DetailedBusinessAnalytics
import com.example.core.SmartDashboardSnapshot
import com.example.core.formatDateShort
import com.example.core.formatInr
import com.example.data.Bill
import com.example.data.PoLineParsed
import com.example.data.Product
import com.example.data.ShopSettings
import com.example.data.Supplier
import com.example.ui.components.BusinessAlertsCard
import com.example.ui.components.BusinessPerformanceCard
import com.example.ui.components.CardShape28
import com.example.ui.components.CircularIconBadge
import com.example.ui.components.CustomerSupplierOverviewCard
import com.example.ui.components.CustomizeDashboardSheet
import com.example.ui.components.DailyActionCenterCard
import com.example.ui.components.DashboardLoadingPlaceholder
import com.example.ui.components.DashboardStatusBanner
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.KpiTile
import com.example.ui.components.QuickActionChip
import com.example.ui.components.SectionHeader
import com.example.ui.components.SinchanDashboardCard
import com.example.ui.components.SmartInventoryOverviewCard
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.components.TodayBusinessSummaryCard
import com.example.ui.theme.InterFamily
import com.example.viewmodel.BusinessAnalytics

@Composable
fun HomeDashboardScreen(
    shop: ShopSettings,
    products: List<Product>,
    bills: List<Bill>,
    suppliers: List<Supplier>,
    analytics: BusinessAnalytics,
    detailedAnalytics: DetailedBusinessAnalytics = DetailedBusinessAnalytics(),
    smartSnapshot: SmartDashboardSnapshot = SmartDashboardSnapshot(isLoading = false),
    dashboardPreferences: DashboardPreferences = DashboardPreferences(),
    activeLoyaltyMembers: Int = 0,
    totalLoyaltyPoints: Int = 0,
    pendingWhatsAppOrders: Int = 0,
    pendingUpiAlerts: Int = 0,
    hasOpenShift: Boolean = false,
    pendingSyncCount: Int = 0,
    failedSyncCount: Int = 0,
    onSelectDateRange: (DashboardDateRange) -> Unit = {},
    onToggleSection: (DashboardSectionId) -> Unit = {},
    onMoveSection: (DashboardSectionId, Int) -> Unit = { _, _ -> },
    onToggleQuickAction: (DashboardQuickActionId) -> Unit = {},
    onRestoreDashboardDefaults: () -> Unit = {},
    onGoToPos: () -> Unit,
    onGoToInventory: () -> Unit,
    onOpenInventoryFilter: (String) -> Unit = { onGoToInventory() },
    onOpenAddProductPhoto: () -> Unit = onGoToInventory,
    onOpenCsvImport: () -> Unit = onGoToInventory,
    onGoToKhata: () -> Unit,
    onGoToKhataSuppliers: () -> Unit = onGoToKhata,
    onGoToAi: () -> Unit,
    onGoToProfit: () -> Unit,
    onOpenPhotoSell: () -> Unit = onGoToPos,
    onOpenSinchan: () -> Unit = onGoToPos,
    onOpenSinchanBi: () -> Unit = onGoToAi,
    onOpenNotebookScanner: () -> Unit = onGoToKhata,
    onOpenPurchaseInvoiceScanner: () -> Unit = onGoToKhata,
    onOpenWhatsAppOrders: () -> Unit = onGoToKhata,
    onOpenLoyalty: () -> Unit = onGoToKhata,
    onOpenCashClosing: () -> Unit = onGoToProfit,
    onOpenUpiAlerts: () -> Unit = onGoToProfit,
    onOpenDataHealth: () -> Unit = onGoToProfit,
    onOpenBackupSettings: () -> Unit = onGoToProfit,
    onOpenBill: (Bill) -> Unit,
    onDraftReorderPo: (String, String, List<PoLineParsed>) -> Unit
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var showCustomizeSheet by remember { mutableStateOf(false) }

    val draftReorderAction = remember(smartSnapshot.inventory.topReorderSuggestions, analytics.reorderSuggestions, suppliers) {
        {
            val candidates = smartSnapshot.inventory.topReorderSuggestions.ifEmpty {
                analytics.reorderSuggestions
            }
            if (candidates.isNotEmpty()) {
                val firstSup = suppliers.firstOrNull()
                val lines = candidates.take(10).map {
                    PoLineParsed(
                        productId = it.product.id,
                        name = it.product.name,
                        qty = it.suggestedQty,
                        unitCost = it.product.purchasePrice
                    )
                }
                onDraftReorderPo(
                    firstSup?.id ?: "general_supplier",
                    firstSup?.name ?: "Primary Supplier",
                    lines
                )
            } else {
                onOpenInventoryFilter("LOW")
            }
        }
    }

    val handleActionTarget: (DashboardActionTarget) -> Unit = { target ->
        when (target) {
            DashboardActionTarget.CASH_CLOSING -> onOpenCashClosing()
            DashboardActionTarget.UPI_ALERTS -> onOpenUpiAlerts()
            DashboardActionTarget.INVENTORY_ALL -> onGoToInventory()
            DashboardActionTarget.INVENTORY_LOW -> onOpenInventoryFilter("LOW")
            DashboardActionTarget.INVENTORY_OUT_OF_STOCK -> onOpenInventoryFilter("OUT_OF_STOCK")
            DashboardActionTarget.INVENTORY_EXPIRING_15 -> onOpenInventoryFilter("EXPIRING_15")
            DashboardActionTarget.INVENTORY_EXPIRED -> onOpenInventoryFilter("EXPIRED")
            DashboardActionTarget.INVENTORY_DEAD_STOCK -> onOpenInventoryFilter("DEAD_STOCK")
            DashboardActionTarget.KHATA_CUSTOMERS -> onGoToKhata()
            DashboardActionTarget.KHATA_SUPPLIERS -> onGoToKhataSuppliers()
            DashboardActionTarget.REORDER_PO -> draftReorderAction()
            DashboardActionTarget.DATA_HEALTH -> onOpenDataHealth()
            DashboardActionTarget.PROFIT_REPORTS -> onGoToProfit()
            DashboardActionTarget.POS_BILLING -> onGoToPos()
            DashboardActionTarget.WHATSAPP_ORDERS -> onOpenWhatsAppOrders()
        }
    }

    val visibleSections = remember(dashboardPreferences) {
        dashboardPreferences.visibleSections()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideTablet = maxWidth >= 720.dp

        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 114.dp + navBarBottom
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // Editorial Top Header with Customize & Ask AI / Sinchan chips
            item(key = "header") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = shop.shopName.ifBlank { "My Dukan" },
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val syncSubtitle = when {
                            failedSyncCount > 0 -> "$failedSyncCount sync failed"
                            smartSnapshot.isOffline -> "Offline • local cache"
                            pendingSyncCount > 0 -> "$pendingSyncCount pending sync"
                            else -> "Cloud synced"
                        }
                        Text(
                            text = "${products.size} SKUs • $syncSubtitle",
                            fontFamily = InterFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(50.dp),
                            onClick = { showCustomizeSheet = true },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("home_customize_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Customize Dashboard",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Layout",
                                    fontFamily = InterFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(50.dp),
                            onClick = onGoToAi,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("home_ai_chip")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = "Ask AI",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "AI",
                                    fontFamily = InterFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            if (smartSnapshot.errorMessage != null) {
                item(key = "error_banner") {
                    DashboardStatusBanner(
                        message = "Some records failed to refresh: ${smartSnapshot.errorMessage}. Showing available local data.",
                        isError = true
                    )
                }
            } else if (smartSnapshot.isOffline) {
                item(key = "offline_banner") {
                    DashboardStatusBanner(
                        message = "You are offline. All dashboard metrics reflect locally stored data; pending changes sync automatically when online."
                    )
                }
            }

            if (smartSnapshot.isLoading) {
                item(key = "loading_state") {
                    DashboardLoadingPlaceholder()
                }
            }

            // Render visible sections in user-customized order
            visibleSections.forEach { sectionId ->
                item(key = "section_${sectionId.name}") {
                    when (sectionId) {
                        DashboardSectionId.TODAY_SUMMARY -> {
                            TodayBusinessSummaryCard(
                                summary = smartSnapshot.todaySummary,
                                isOffline = smartSnapshot.isOffline,
                                selectedRange = dashboardPreferences.preferredDateRange,
                                onAction = handleActionTarget
                            )
                        }

                        DashboardSectionId.ACTION_CENTER -> {
                            DailyActionCenterCard(
                                tasks = smartSnapshot.actionTasks,
                                onAction = handleActionTarget
                            )
                        }

                        DashboardSectionId.ALERTS -> {
                            BusinessAlertsCard(
                                alerts = smartSnapshot.alerts,
                                onAction = handleActionTarget
                            )
                        }

                        DashboardSectionId.SINCHAN -> {
                            SinchanDashboardCard(
                                answers = smartSnapshot.sinchanAnswers,
                                onOpenVoiceSinchan = onOpenSinchan,
                                onOpenSinchanBi = onOpenSinchanBi
                            )
                        }

                        DashboardSectionId.QUICK_ACTIONS -> {
                            CustomizableQuickActionsGrid(
                                selectedActions = dashboardPreferences.selectedQuickActions,
                                pendingUpiAlerts = pendingUpiAlerts,
                                isWideTablet = isWideTablet,
                                onOpenPhotoSell = onOpenPhotoSell,
                                onOpenSinchan = onOpenSinchan,
                                onOpenNotebookScanner = onOpenNotebookScanner,
                                onOpenWhatsAppOrders = onOpenWhatsAppOrders,
                                onOpenLoyalty = onOpenLoyalty,
                                onOpenCashClosing = onOpenCashClosing,
                                onOpenUpiAlerts = onOpenUpiAlerts,
                                onOpenAddProductPhoto = onOpenAddProductPhoto,
                                onGoToPos = onGoToPos,
                                onGoToInventory = onGoToInventory
                            )
                        }

                        DashboardSectionId.PERFORMANCE -> {
                            BusinessPerformanceCard(
                                performance = smartSnapshot.performance,
                                selectedRange = dashboardPreferences.preferredDateRange,
                                onSelectRange = onSelectDateRange,
                                onOpenReports = onGoToProfit
                            )
                        }

                        DashboardSectionId.INVENTORY -> {
                            SmartInventoryOverviewCard(
                                inventory = smartSnapshot.inventory,
                                onAction = handleActionTarget,
                                onPrepareReorderPo = draftReorderAction
                            )
                        }

                        DashboardSectionId.CUSTOMER_SUPPLIER -> {
                            CustomerSupplierOverviewCard(
                                people = smartSnapshot.people,
                                onAction = handleActionTarget
                            )
                        }

                        DashboardSectionId.SMART_TOOLS -> {
                            SmartDukanToolsSection(
                                totalLoyaltyPoints = totalLoyaltyPoints,
                                activeLoyaltyMembers = activeLoyaltyMembers,
                                pendingWhatsAppOrders = pendingWhatsAppOrders,
                                hasOpenShift = hasOpenShift,
                                pendingSyncCount = pendingSyncCount,
                                failedSyncCount = failedSyncCount,
                                isWideTablet = isWideTablet,
                                onOpenLoyalty = onOpenLoyalty,
                                onOpenWhatsAppOrders = onOpenWhatsAppOrders,
                                onOpenPurchaseInvoiceScanner = onOpenPurchaseInvoiceScanner,
                                onOpenCashClosing = onOpenCashClosing,
                                onGoToProfit = onGoToProfit,
                                onOpenDataHealth = onOpenDataHealth,
                                onOpenBackupSettings = onOpenBackupSettings
                            )
                        }

                        DashboardSectionId.RECENT_BILLS -> {
                            RecentBillsSection(
                                bills = bills,
                                onGoToPos = onGoToPos,
                                onOpenBill = onOpenBill
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCustomizeSheet) {
        CustomizeDashboardSheet(
            preferences = dashboardPreferences,
            onDismiss = { showCustomizeSheet = false },
            onSelectDateRange = onSelectDateRange,
            onToggleSection = onToggleSection,
            onMoveSection = onMoveSection,
            onToggleQuickAction = onToggleQuickAction,
            onRestoreDefaults = onRestoreDashboardDefaults
        )
    }
}

@Composable
private fun CustomizableQuickActionsGrid(
    selectedActions: List<DashboardQuickActionId>,
    pendingUpiAlerts: Int,
    isWideTablet: Boolean,
    onOpenPhotoSell: () -> Unit,
    onOpenSinchan: () -> Unit,
    onOpenNotebookScanner: () -> Unit,
    onOpenWhatsAppOrders: () -> Unit,
    onOpenLoyalty: () -> Unit,
    onOpenCashClosing: () -> Unit,
    onOpenUpiAlerts: () -> Unit,
    onOpenAddProductPhoto: () -> Unit,
    onGoToPos: () -> Unit,
    onGoToInventory: () -> Unit
) {
    val cols = if (isWideTablet) 5 else 4
    val rows = remember(selectedActions, cols) { selectedActions.chunked(cols) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        rows.forEach { rowItems ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max)
            ) {
                rowItems.forEach { actionId ->
                    val (icon, isSecondary, isAlert, click, tag) = when (actionId) {
                        DashboardQuickActionId.PHOTO_SELL -> ActionSpec(Icons.Default.CameraAlt, false, false, onOpenPhotoSell, "quick_photo_sell")
                        DashboardQuickActionId.SINCHAN -> ActionSpec(Icons.Default.Mic, true, false, onOpenSinchan, "quick_sinchan")
                        DashboardQuickActionId.SCAN_KHATA -> ActionSpec(Icons.Default.DocumentScanner, false, false, onOpenNotebookScanner, "quick_scan_khata")
                        DashboardQuickActionId.WA_ORDERS -> ActionSpec(Icons.Default.Forum, false, false, onOpenWhatsAppOrders, "quick_whatsapp_orders")
                        DashboardQuickActionId.LOYALTY -> ActionSpec(Icons.Default.CardGiftcard, false, false, onOpenLoyalty, "quick_loyalty")
                        DashboardQuickActionId.CASH_CLOSE -> ActionSpec(Icons.Default.PointOfSale, false, false, onOpenCashClosing, "quick_cash_closing")
                        DashboardQuickActionId.UPI_ALERTS -> ActionSpec(Icons.Default.QrCode2, false, pendingUpiAlerts > 0, onOpenUpiAlerts, "quick_upi_alerts")
                        DashboardQuickActionId.ADD_PHOTO -> ActionSpec(Icons.Default.Inventory2, false, false, onOpenAddProductPhoto, "quick_photo_ai")
                        DashboardQuickActionId.POS_BILL -> ActionSpec(Icons.Default.AddShoppingCart, true, false, onGoToPos, "quick_new_bill")
                        DashboardQuickActionId.INVENTORY -> ActionSpec(Icons.Default.Storefront, false, false, onGoToInventory, "quick_inventory")
                    }
                    QuickActionChip(
                        label = actionId.label,
                        icon = icon,
                        tint = when {
                            isAlert -> MaterialTheme.colorScheme.error
                            isSecondary -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.primary
                        },
                        containerColor = when {
                            isAlert -> MaterialTheme.colorScheme.errorContainer
                            isSecondary -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.primaryContainer
                        },
                        onClick = click,
                        modifier = Modifier.weight(1f).fillMaxHeight().testTag(tag)
                    )
                }
                repeat(cols - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

private data class ActionSpec(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val isSecondary: Boolean,
    val isAlert: Boolean,
    val onClick: () -> Unit,
    val testTag: String
)

@Composable
private fun SmartDukanToolsSection(
    totalLoyaltyPoints: Int,
    activeLoyaltyMembers: Int,
    pendingWhatsAppOrders: Int,
    hasOpenShift: Boolean,
    pendingSyncCount: Int,
    failedSyncCount: Int,
    isWideTablet: Boolean,
    onOpenLoyalty: () -> Unit,
    onOpenWhatsAppOrders: () -> Unit,
    onOpenPurchaseInvoiceScanner: () -> Unit,
    onOpenCashClosing: () -> Unit,
    onGoToProfit: () -> Unit,
    onOpenDataHealth: () -> Unit,
    onOpenBackupSettings: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        SectionHeader(
            title = "Smart Dukan Tools",
            subtitle = "All Wave 1–5 features in one place"
        )
        if (isWideTablet) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                KpiTile(label = "Loyalty & Rewards", value = "$totalLoyaltyPoints pts", subtext = "$activeLoyaltyMembers active", icon = Icons.Default.CardGiftcard, tint = MaterialTheme.colorScheme.primary, containerTint = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_loyalty"), onClick = onOpenLoyalty)
                KpiTile(label = "WhatsApp Orders", value = "$pendingWhatsAppOrders open", subtext = "Convert to bill", icon = Icons.Default.Forum, tint = if (pendingWhatsAppOrders > 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary, containerTint = if (pendingWhatsAppOrders > 0) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_whatsapp"), onClick = onOpenWhatsAppOrders)
                KpiTile(label = "Scan Bill / PO", value = "Invoice OCR", subtext = "Auto-draft PO", icon = Icons.Default.DocumentScanner, tint = MaterialTheme.colorScheme.primary, containerTint = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_invoice_scan"), onClick = onOpenPurchaseInvoiceScanner)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                KpiTile(label = "Daily Cash Close", value = if (hasOpenShift) "Shift Open" else "Ready", subtext = "Till float & diff", icon = Icons.Default.PointOfSale, tint = if (hasOpenShift) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary, containerTint = if (hasOpenShift) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_cash_close"), onClick = onOpenCashClosing)
                KpiTile(label = "Business Health", value = "GST & CSV", subtext = "Budgets & P&L", icon = Icons.Default.HealthAndSafety, tint = MaterialTheme.colorScheme.primary, containerTint = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_business_health"), onClick = onGoToProfit)
                KpiTile(label = "Sync & Backup v2", value = if (failedSyncCount > 0) "$failedSyncCount failed" else if (pendingSyncCount > 0) "$pendingSyncCount queued" else "All synced", subtext = "Encrypted backup", icon = Icons.Default.CloudDone, tint = if (failedSyncCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, containerTint = if (failedSyncCount > 0) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_backup_sync"), onClick = if (failedSyncCount > 0 || pendingSyncCount > 0) onOpenDataHealth else onOpenBackupSettings)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                KpiTile(label = "Loyalty & Rewards", value = "$totalLoyaltyPoints pts", subtext = "$activeLoyaltyMembers active member(s)", icon = Icons.Default.CardGiftcard, tint = MaterialTheme.colorScheme.primary, containerTint = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_loyalty"), onClick = onOpenLoyalty)
                KpiTile(label = "WhatsApp Orders", value = "$pendingWhatsAppOrders open", subtext = "Parse & convert to bill", icon = Icons.Default.Forum, tint = if (pendingWhatsAppOrders > 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary, containerTint = if (pendingWhatsAppOrders > 0) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_whatsapp"), onClick = onOpenWhatsAppOrders)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                KpiTile(label = "Scan Bill / PO", value = "Invoice OCR", subtext = "Auto-draft supplier PO", icon = Icons.Default.DocumentScanner, tint = MaterialTheme.colorScheme.primary, containerTint = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_invoice_scan"), onClick = onOpenPurchaseInvoiceScanner)
                KpiTile(label = "Daily Cash Close", value = if (hasOpenShift) "Shift Open" else "Ready", subtext = "Till float, diff & shifts", icon = Icons.Default.PointOfSale, tint = if (hasOpenShift) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary, containerTint = if (hasOpenShift) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_cash_close"), onClick = onOpenCashClosing)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                KpiTile(label = "Business Health", value = "GST & CSV", subtext = "Budgets, margins & P&L", icon = Icons.Default.HealthAndSafety, tint = MaterialTheme.colorScheme.primary, containerTint = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_business_health"), onClick = onGoToProfit)
                KpiTile(label = "Sync & Backup v2", value = if (failedSyncCount > 0) "$failedSyncCount failed" else if (pendingSyncCount > 0) "$pendingSyncCount queued" else "All synced", subtext = "Encrypted backup & health", icon = Icons.Default.CloudDone, tint = if (failedSyncCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, containerTint = if (failedSyncCount > 0) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.weight(1f).testTag("home_card_backup_sync"), onClick = if (failedSyncCount > 0 || pendingSyncCount > 0) onOpenDataHealth else onOpenBackupSettings)
            }
        }
    }
}

@Composable
private fun RecentBillsSection(
    bills: List<Bill>,
    onGoToPos: () -> Unit,
    onOpenBill: (Bill) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        SectionHeader(
            title = "Recent Bills",
            subtitle = if (bills.isEmpty()) "Start your first one-tap sale" else "Tap any bill for receipt, WhatsApp share, or return"
        )
        if (bills.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Default.ReceiptLong,
                title = "No bills recorded yet",
                description = "Add products to your catalogue and tap POS Billing to generate GST receipts with Cash, UPI, or Khata credit.",
                primaryActionLabel = "Open POS Billing",
                onPrimaryAction = onGoToPos
            )
        } else {
            bills.take(8).forEach { bill ->
                SoftCard(
                    shape = CardShape28,
                    onClick = { onOpenBill(bill) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            CircularIconBadge(
                                icon = Icons.Default.Storefront,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                iconTint = MaterialTheme.colorScheme.primary,
                                size = 42.dp,
                                iconSize = 19.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    "${bill.billNumber} • ${bill.customerName}",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "${formatDateShort(bill.createdAt)} • ${bill.paymentMode}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                formatInr(bill.totalAmount),
                                fontFamily = InterFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            StatusPill(
                                text = bill.status.replace("_", " "),
                                containerColor = when (bill.status) {
                                    "RETURNED" -> MaterialTheme.colorScheme.errorContainer
                                    "PARTIAL_PAID" -> MaterialTheme.colorScheme.secondaryContainer
                                    else -> MaterialTheme.colorScheme.primaryContainer
                                },
                                contentColor = when (bill.status) {
                                    "RETURNED" -> MaterialTheme.colorScheme.error
                                    "PARTIAL_PAID" -> MaterialTheme.colorScheme.secondary
                                    else -> MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
