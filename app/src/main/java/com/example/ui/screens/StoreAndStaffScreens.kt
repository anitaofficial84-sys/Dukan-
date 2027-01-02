package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.DetailedBusinessAnalytics
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.core.shareTextMessage
import com.example.data.BackupRestorePreview
import com.example.data.Expense
import com.example.data.OrderListItem
import com.example.data.OrderListSnapshot
import com.example.data.Product
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.example.data.StaffMember
import com.example.data.Supplier
import com.example.data.UpiPaymentSnapshot
import com.example.ui.components.CardShape28
import com.example.ui.components.CircularIconBadge
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.debug.DebugAppCheckHubCard
import com.example.ui.debug.DebugAppCheckOverlay
import com.example.ui.theme.WhatsAppGreen
import com.example.viewmodel.AiTextState
import com.example.viewmodel.BusinessAnalytics

enum class MoreRoute { HUB, ORDER_LIST, UPI_SETTINGS, PROFIT, AI, SINCHAN_BI, INVENTORY_INTEL, CUSTOMER_INTEL, ONLINE_STORE, LOYALTY, WHATSAPP_ORDERS, STAFF, SHIFTS, HEALTH, SETTINGS }

@Composable
fun MoreHubScreen(
    route: MoreRoute,
    onChangeRoute: (MoreRoute) -> Unit,
    shop: ShopSettings,
    userEmail: String?,
    products: List<Product>,
    customers: List<com.example.data.Customer> = emptyList(),
    bills: List<com.example.data.Bill> = emptyList(),
    ledger: List<com.example.data.LedgerEntry> = emptyList(),
    suppliers: List<Supplier>,
    orderList: OrderListSnapshot,
    retailOps: RetailOpsSnapshot = RetailOpsSnapshot(),
    upiOps: UpiPaymentSnapshot = UpiPaymentSnapshot(),
    offlineSyncSummary: com.example.core.OfflineSyncSummary = com.example.core.OfflineSyncSummary(),
    notificationAccessEnabled: Boolean = false,
    isUpiServiceConnected: Boolean = false,
    expenses: List<Expense>,
    staff: List<StaffMember>,
    analytics: BusinessAnalytics,
    detailedAnalytics: DetailedBusinessAnalytics = DetailedBusinessAnalytics(),
    aiState: AiTextState,
    isOnline: Boolean = true,
    onAskAi: (String) -> Unit,
    onCancelAi: () -> Unit = {},
    onRetryAi: () -> Unit = {},
    onSaveExpense: (Expense) -> Unit,
    onToggleOnline: (Product) -> Unit,
    onSaveCoupon: (String, Double, Double, Double) -> Unit = { _, _, _, _ -> },
    onToggleCoupon: (String) -> Unit = {},
    onSaveStaff: (StaffMember) -> Unit,
    onSaveSettings: (ShopSettings) -> Unit,
    onSaveUpiSettings: (String, String) -> Unit = { _, _ -> },
    onSetUpiDetectionEnabled: (Boolean, Boolean) -> Unit = { _, _ -> },
    onOpenPaisaMila: () -> Unit = {},
    onReviewDetectedPayment: (DetectedUpiPayment) -> Unit = {},
    onDismissDetectedPayment: (String) -> Unit = {},
    onExportBackupJson: () -> String = { "{}" },
    onPreviewBackupJson: (String) -> Result<Pair<ShopBackupBundle, BackupRestorePreview>> = { Result.failure(IllegalStateException("Unavailable")) },
    onApplyBackupRestore: (ShopBackupBundle) -> Unit = {},
    onExportEncryptedArchive: (suspend (String) -> Result<ByteArray>)? = null,
    onRestoreEncryptedArchive: (suspend (ByteArray, String) -> Result<String>)? = null,
    onUpdateOrderQty: (String, Double) -> Unit,
    onSetMaintainQty: (String, Double, Double) -> Unit,
    onRemoveOrderItem: (String) -> Unit,
    onAddManualOrderItem: (String, String, Double, String, Double, Double, String, String, String) -> Unit,
    onAssignSupplier: (OrderListItem, Supplier?, String, String) -> Unit,
    onSaveLoyaltySettings: (com.example.data.LoyaltySettings) -> Unit = {},
    onConfirmLoyaltyPointChange: (com.example.data.Customer, Int, String, Boolean) -> Unit = { _, _, _, _ -> },
    onCreateWhatsAppOrder: (String, String, String, List<com.example.data.WhatsAppOrderItem>, List<String>, String, String) -> Boolean = { _, _, _, _, _, _, _ -> false },
    onUpdateWhatsAppOrderStatus: (String, com.example.data.WhatsAppOrderStatus) -> Unit = { _, _ -> },
    onLoadWhatsAppOrderIntoCart: (String) -> Pair<Int, List<String>> = { 0 to emptyList() },
    onDeleteWhatsAppOrder: (String) -> Unit = {},
    onRecordStaffAttendance: (StaffMember, String, String) -> Unit = { _, _, _ -> },
    onOpenShift: (String, String, Double, String) -> Boolean = { _, _, _, _ -> false },
    onCloseShift: (String, Double, String) -> Boolean = { _, _, _ -> false },
    onSaveExpenseBudget: (String, Double) -> Unit = { _, _ -> },
    onLoadPendingMutations: suspend () -> List<com.example.data.PendingSyncMutationEntity> = { emptyList() },
    onSyncPendingNow: () -> Unit = {},
    onOpenPhotoSell: () -> Unit = {},
    onOpenSinchan: () -> Unit = {},
    onOpenNotebookScanner: () -> Unit = {},
    sinchanBiState: com.example.core.SinchanBiUiState = com.example.core.SinchanBiUiState(isLoading = false),
    onAskSinchanBi: (String) -> Unit = {},
    onSelectSinchanBiDateRange: (com.example.core.BiDateRange) -> Unit = {},
    onToggleSinchanBiTts: (Boolean) -> Unit = {},
    onClearSinchanBiChat: () -> Unit = {},
    onDismissBiInsight: (String) -> Unit = {},
    onReviewBiInsight: (String) -> Unit = {},
    onNavigateBiTarget: (com.example.core.BiActionTarget) -> Unit = {},
    onExecuteSinchanBiAction: suspend (com.example.core.BiActionPreview) -> Result<String> = { Result.failure(IllegalStateException("Unavailable")) },
    inventoryIntelReport: com.example.core.InventoryIntelligenceReport = com.example.core.InventoryIntelligenceReport(),
    inventoryIntelPrefs: com.example.core.InventoryIntelPreferences = com.example.core.InventoryIntelPreferences(),
    onSaveInventoryIntelPrefs: (Int, Int) -> Unit = { _, _ -> },
    onApproveReorderPo: (com.example.core.SmartReorderPlan) -> Unit = {},
    onOpenProductInInventory: (String) -> Unit = {},
    customerIntelReport: com.example.core.CustomerIntelligenceReport = com.example.core.CustomerIntelligenceReport(),
    customerIntelPrefs: com.example.core.CustomerIntelPreferences = com.example.core.CustomerIntelPreferences(),
    onSelectCustomerIntelDateRange: (com.example.core.CustomerIntelDateRange, String, String) -> Unit = { _, _, _ -> },
    onSaveCustomerIntelPrefs: (com.example.core.CustomerIntelPreferences) -> Unit = {},
    onOpenCustomerInKhata: (String) -> Unit = {},
    onShowMessage: (String) -> Unit,
    onSignOut: () -> Unit
) {
    var showDebugAppCheck by remember { mutableStateOf(false) }

    when (route) {
        MoreRoute.ORDER_LIST -> OrderListScreen(
            shop = shop,
            orderList = orderList,
            products = products,
            suppliers = suppliers,
            onBack = { onChangeRoute(MoreRoute.HUB) },
            onUpdateQty = onUpdateOrderQty,
            onSetMaintainQty = onSetMaintainQty,
            onRemoveItem = onRemoveOrderItem,
            onAddManualItem = onAddManualOrderItem,
            onAssignSupplier = onAssignSupplier,
            onShowMessage = onShowMessage
        )
        MoreRoute.PROFIT -> ProfitAnalyticsScreen(
            analytics = analytics,
            detailed = detailedAnalytics,
            expenses = expenses,
            bills = bills,
            products = products,
            splitPayments = retailOps.splitPayments,
            expenseBudgets = retailOps.expenseBudgets,
            onSaveExpenseBudget = onSaveExpenseBudget,
            onShowMessage = onShowMessage,
            onBack = { onChangeRoute(MoreRoute.HUB) },
            onSaveExpense = onSaveExpense
        )
        MoreRoute.AI -> AiBusinessAssistantScreen(
            aiState = aiState,
            isOnline = isOnline,
            onAsk = onAskAi,
            onCancel = onCancelAi,
            onRetry = onRetryAi,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.SINCHAN_BI -> SinchanBiScreen(
            state = sinchanBiState,
            onAskQuery = onAskSinchanBi,
            onSelectDateRange = onSelectSinchanBiDateRange,
            onToggleTts = onToggleSinchanBiTts,
            onClearChat = onClearSinchanBiChat,
            onDismissInsight = onDismissBiInsight,
            onReviewInsight = onReviewBiInsight,
            onNavigateTarget = onNavigateBiTarget,
            onExecuteConfirmedAction = onExecuteSinchanBiAction,
            onShowMessage = onShowMessage,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.INVENTORY_INTEL -> InventoryIntelligenceScreen(
            report = inventoryIntelReport,
            preferences = inventoryIntelPrefs,
            onSavePreferences = onSaveInventoryIntelPrefs,
            onApproveReorderPo = onApproveReorderPo,
            onOpenProduct = onOpenProductInInventory,
            onShowMessage = onShowMessage,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.CUSTOMER_INTEL -> CustomerIntelligenceScreen(
            report = customerIntelReport,
            preferences = customerIntelPrefs,
            onSelectDateRange = onSelectCustomerIntelDateRange,
            onSavePreferences = onSaveCustomerIntelPrefs,
            onOpenCustomer = onOpenCustomerInKhata,
            onShowMessage = onShowMessage,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.ONLINE_STORE -> MiniOnlineStoreScreen(
            shop = shop,
            products = products,
            retailOps = retailOps,
            onToggleOnline = onToggleOnline,
            onSaveCoupon = onSaveCoupon,
            onToggleCoupon = onToggleCoupon,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.LOYALTY -> LoyaltyRewardsScreen(
            customers = customers,
            retailOps = retailOps,
            onSaveSettings = onSaveLoyaltySettings,
            onConfirmPointChange = onConfirmLoyaltyPointChange,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.WHATSAPP_ORDERS -> WhatsAppOrdersScreen(
            shop = shop,
            products = products,
            customers = customers,
            orders = retailOps.whatsappOrders,
            onCreateOrder = onCreateWhatsAppOrder,
            onUpdateStatus = onUpdateWhatsAppOrderStatus,
            onLoadIntoCart = onLoadWhatsAppOrderIntoCart,
            onDeleteOrder = onDeleteWhatsAppOrder,
            onShowMessage = onShowMessage,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.STAFF -> StaffScreen(
            staff = staff,
            attendance = retailOps.staffAttendance,
            onSaveStaff = onSaveStaff,
            onRecordAttendance = onRecordStaffAttendance,
            onOpenShifts = { onChangeRoute(MoreRoute.SHIFTS) },
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.SHIFTS -> CashDrawerShiftsScreen(
            staff = staff,
            shifts = retailOps.staffShifts,
            bills = bills,
            splitPayments = retailOps.splitPayments,
            refunds = retailOps.refundRecords,
            expenses = expenses,
            onOpenShift = onOpenShift,
            onCloseShift = onCloseShift,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.UPI_SETTINGS -> UpiPaymentSettingsScreen(
            shop = shop,
            upiOps = upiOps,
            notificationAccessEnabled = notificationAccessEnabled,
            isServiceConnected = isUpiServiceConnected,
            onSaveUpiSettings = onSaveUpiSettings,
            onSetDetectionEnabled = onSetUpiDetectionEnabled,
            onOpenPaisaMila = onOpenPaisaMila,
            onReviewDetected = onReviewDetectedPayment,
            onDismissDetected = onDismissDetectedPayment,
            onShowMessage = onShowMessage,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.HEALTH -> DataHealthScreen(
            shop = shop,
            products = products,
            bills = bills,
            customers = customers,
            ledger = ledger,
            suppliers = suppliers,
            retailOps = retailOps,
            upiOps = upiOps,
            offlineSyncSummary = offlineSyncSummary,
            onLoadPendingMutations = onLoadPendingMutations,
            onSyncNow = onSyncPendingNow,
            onShowMessage = onShowMessage,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.SETTINGS -> ShopSettingsScreen(
            shop = shop,
            userEmail = userEmail,
            onSave = onSaveSettings,
            onOpenUpiSettings = { onChangeRoute(MoreRoute.UPI_SETTINGS) },
            onOpenDataHealth = { onChangeRoute(MoreRoute.HEALTH) },
            onExportBackupJson = onExportBackupJson,
            onPreviewBackupJson = onPreviewBackupJson,
            onApplyBackupRestore = onApplyBackupRestore,
            onExportEncryptedArchive = onExportEncryptedArchive,
            onRestoreEncryptedArchive = onRestoreEncryptedArchive,
            onShowMessage = onShowMessage,
            onSignOut = onSignOut,
            onBack = { onChangeRoute(MoreRoute.HUB) }
        )
        MoreRoute.HUB -> {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 132.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    Column {
                        Text("Business Hub", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Every Wave 1–5 retailer & Smart AI tool — offline ready, backup safe",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                item {
                    HubCard(
                        icon = Icons.Default.Mic,
                        title = "Sinchan Voice Assistant",
                        subtitle = "Hindi / Hinglish voice stock updates & credit/cash billing",
                        onClick = onOpenSinchan,
                        testTag = "hub_sinchan_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.Default.Insights,
                        title = "Sinchan Business Intelligence",
                        subtitle = if (sinchanBiState.activeInsightCount > 0) {
                            "${sinchanBiState.activeInsightCount} active insight(s) • Offline Hindi/Hinglish/English Q&A"
                        } else {
                            "Offline Q&A, deep analysis & 6-point recommendations"
                        },
                        onClick = { onChangeRoute(MoreRoute.SINCHAN_BI) },
                        testTag = "hub_sinchan_bi_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        title = "Inventory Demand Intelligence",
                        subtitle = buildString {
                            if (inventoryIntelReport.health.isSufficientData && inventoryIntelReport.health.overallScore != null) {
                                append("Health ${inventoryIntelReport.health.overallScore}/100")
                            } else {
                                append("Local demand & forecast engine")
                            }
                            if (inventoryIntelReport.activeReorderSuggestions.isNotEmpty()) {
                                append(" • ${inventoryIntelReport.activeReorderSuggestions.size} reorder")
                            }
                            if (inventoryIntelReport.stockDiscrepancies.isNotEmpty()) {
                                append(" • ${inventoryIntelReport.stockDiscrepancies.size} check(s)")
                            }
                        },
                        onClick = { onChangeRoute(MoreRoute.INVENTORY_INTEL) },
                        testTag = "hub_inventory_intel_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.Default.CardGiftcard,
                        title = "Customer Relationship Intelligence",
                        subtitle = buildString {
                            append("${customerIntelReport.totalCustomers} customers")
                            if (customerIntelReport.repeatCustomers.isNotEmpty()) append(" • ${customerIntelReport.repeatCustomers.size} repeat")
                            if (customerIntelReport.atRiskCustomers.isNotEmpty()) append(" • ${customerIntelReport.atRiskCustomers.size} at risk")
                            if (customerIntelReport.offerSuggestions.isNotEmpty()) append(" • ${customerIntelReport.offerSuggestions.size} suggestion(s)")
                        },
                        onClick = { onChangeRoute(MoreRoute.CUSTOMER_INTEL) },
                        testTag = "hub_customer_intel_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.Default.CameraAlt,
                        title = "Photo Sell (Catalog Match)",
                        subtitle = "Snap a product photo to match catalog & add to POS cart",
                        onClick = onOpenPhotoSell,
                        testTag = "hub_photo_sell_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.Default.DocumentScanner,
                        title = "Paper Khata Notebook Scanner",
                        subtitle = "Devanagari + English multi-page OCR with duplicate checks",
                        onClick = onOpenNotebookScanner,
                        testTag = "hub_notebook_scanner_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.Default.LocalShipping,
                        title = "Order List (Low Stock)",
                        subtitle = if (orderList.items.isNotEmpty()) {
                            "${orderList.items.size} items ready • Send on WhatsApp by supplier"
                        } else {
                            "Auto-adds low-stock items • Offline & WhatsApp ready"
                        },
                        onClick = { onChangeRoute(MoreRoute.ORDER_LIST) },
                        testTag = "hub_order_list_card"
                    )
                }
                item {
                    val pendingUpiCount = upiOps.detectedPayments.count {
                        it.status == DetectedPaymentStatus.PENDING_REVIEW || it.status == DetectedPaymentStatus.UNMATCHED
                    }
                    HubCard(
                        icon = Icons.Default.QrCode2,
                        title = "Smart UPI, Dynamic QR & Alerts",
                        subtitle = buildString {
                            val activeVpa = upiOps.settings.upiId.ifBlank { shop.upiId }
                            if (activeVpa.isNotBlank()) append(activeVpa) else append("Set Merchant UPI ID")
                            append(" • Paisa Mila")
                            if (pendingUpiCount > 0) append(" • $pendingUpiCount pending")
                        },
                        onClick = { onChangeRoute(MoreRoute.UPI_SETTINGS) },
                        testTag = "hub_upi_settings_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        title = "Business Health, Profit & GST",
                        subtitle = "Today Net ${formatInr(analytics.todayNetProfit)} • GST CSV • Budgets • Dead stock",
                        onClick = { onChangeRoute(MoreRoute.PROFIT) },
                        testTag = "hub_profit_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.Default.AutoAwesome,
                        title = "Smart Business Assistant (AI)",
                        subtitle = "Read-only insights grounded in live bills, stock & prices",
                        onClick = { onChangeRoute(MoreRoute.AI) },
                        testTag = "hub_ai_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.Default.Storefront,
                        title = "Digital Catalogue & Offers",
                        subtitle = "${products.count { it.publishedOnline }} online • ${retailOps.coupons.count { it.isActive }} active coupons",
                        onClick = { onChangeRoute(MoreRoute.ONLINE_STORE) },
                        testTag = "hub_store_card"
                    )
                }
                item {
                    val activeMembers = customers.count { it.loyaltyPoints > 0 }
                    val totalPts = customers.sumOf { it.loyaltyPoints.coerceAtLeast(0) }
                    HubCard(
                        icon = Icons.Default.CardGiftcard,
                        title = "Loyalty & Rewards",
                        subtitle = "$activeMembers active member(s) • $totalPts pts • Confirmed redemption",
                        onClick = { onChangeRoute(MoreRoute.LOYALTY) },
                        testTag = "hub_loyalty_card"
                    )
                }
                item {
                    val pendingWa = retailOps.whatsappOrders.count {
                        it.status == com.example.data.WhatsAppOrderStatus.PENDING ||
                            it.status == com.example.data.WhatsAppOrderStatus.CONFIRMED ||
                            it.status == com.example.data.WhatsAppOrderStatus.PACKED
                    }
                    HubCard(
                        icon = Icons.Default.Forum,
                        title = "WhatsApp Orders",
                        subtitle = if (pendingWa > 0) "$pendingWa open order(s) • Match stock & reply via WhatsApp" else "Log pasted WhatsApp orders & convert to POS bill",
                        onClick = { onChangeRoute(MoreRoute.WHATSAPP_ORDERS) },
                        testTag = "hub_whatsapp_orders_card"
                    )
                }
                item {
                    val activeShift = retailOps.staffShifts.firstOrNull { it.status == "OPEN" }
                    HubCard(
                        icon = Icons.Default.PointOfSale,
                        title = "Cash Drawer Shifts",
                        subtitle = if (activeShift != null) {
                            "OPEN shift • ${activeShift.staffName} • Float ${formatInr(activeShift.openingCash)}"
                        } else {
                            "${retailOps.staffShifts.size} shift(s) • Reconcile till shortage / excess"
                        },
                        onClick = { onChangeRoute(MoreRoute.SHIFTS) },
                        testTag = "hub_shifts_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.Default.Badge,
                        title = "Staff Management",
                        subtitle = "${staff.size} staff members • Roles, attendance & salary estimate",
                        onClick = { onChangeRoute(MoreRoute.STAFF) },
                        testTag = "hub_staff_card"
                    )
                }
                item {
                    val syncStatusNote = when {
                        offlineSyncSummary.failedCount > 0 -> "${offlineSyncSummary.failedCount} failed sync • Action needed"
                        offlineSyncSummary.pendingCount > 0 -> "${offlineSyncSummary.pendingCount} pending cloud sync"
                        else -> "Outbox clear • Check stock, pricing & ledger health"
                    }
                    HubCard(
                        icon = Icons.Default.HealthAndSafety,
                        title = "Data Health & Sync",
                        subtitle = syncStatusNote,
                        onClick = { onChangeRoute(MoreRoute.HEALTH) },
                        testTag = "hub_health_card"
                    )
                }
                item {
                    HubCard(
                        icon = Icons.Default.Tune,
                        title = "Shop Profile & Encrypted Backup v2",
                        subtitle = "${shop.shopName} • Encrypted archive, JSON v2 & restore • ${userEmail ?: "Synced"}",
                        onClick = { onChangeRoute(MoreRoute.SETTINGS) },
                        testTag = "hub_settings_card"
                    )
                }
                item {
                    DebugAppCheckHubCard(onClick = { showDebugAppCheck = true })
                }
            }
        }
    }

    DebugAppCheckOverlay(
        visible = showDebugAppCheck,
        onDismiss = { showDebugAppCheck = false }
    )
}

@Composable
private fun HubCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit, testTag: String) {
    SoftCard(
        shape = CardShape28,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(16.dp)
        ) {
            CircularIconBadge(
                icon = icon,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                iconTint = MaterialTheme.colorScheme.primary,
                size = 46.dp,
                iconSize = 22.dp
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MiniOnlineStoreScreen(
    shop: ShopSettings,
    products: List<Product>,
    retailOps: RetailOpsSnapshot,
    onToggleOnline: (Product) -> Unit,
    onSaveCoupon: (String, Double, Double, Double) -> Unit,
    onToggleCoupon: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val liveProducts = remember(products) { products.filter { it.publishedOnline } }
    var shareAllAvailable by remember { mutableStateOf(false) }
    var showCouponDialog by remember { mutableStateOf(false) }

    val itemsToShare = remember(products, liveProducts, shareAllAvailable) {
        if (shareAllAvailable) products.filter { it.stockQty > 0 } else liveProducts
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Text("Digital Catalogue & Offers", style = MaterialTheme.typography.titleLarge)
            }
            TextButton(onClick = { showCouponDialog = true }, modifier = Modifier.testTag("add_coupon_button")) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Coupon")
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Include all in-stock items", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = shareAllAvailable, onCheckedChange = { shareAllAvailable = it })
                        }
                        Button(
                            onClick = {
                                val activeCoupons = retailOps.coupons.filter { it.isActive }
                                val catalogueText = buildString {
                                    appendLine("*${shop.shopName} — Digital Catalogue*")
                                    if (shop.phone.isNotBlank()) appendLine("Order on WhatsApp: ${shop.phone}")
                                    appendLine()
                                    itemsToShare.take(50).forEachIndexed { i, p ->
                                        appendLine("${i + 1}. ${p.name}${if (p.variant.isNotBlank()) " (${p.variant})" else ""} — ${formatInr(p.sellingPrice)} / ${p.unit}")
                                    }
                                    if (activeCoupons.isNotEmpty()) {
                                        appendLine("\n*Active Offers:*")
                                        activeCoupons.forEach { c ->
                                            val desc = if (c.discountPercent > 0) "${c.discountPercent.toInt()}% OFF" else "₹${c.flatDiscount.toInt()} OFF"
                                            appendLine("• Use *${c.code}* for $desc (Min order ₹${c.minBillAmount.toInt()})")
                                        }
                                    }
                                    if (shop.upiId.isNotBlank()) appendLine("\nPay via UPI: ${shop.upiId}")
                                }
                                shareTextMessage(context, "${shop.shopName} Catalogue", catalogueText)
                            },
                            enabled = itemsToShare.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Share Catalogue on WhatsApp (${itemsToShare.size} items)")
                        }
                    }
                }
            }

            if (retailOps.coupons.isNotEmpty()) {
                item {
                    Text("Discount Coupons (${retailOps.coupons.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(retailOps.coupons, key = { it.id }) { coupon ->
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(coupon.code, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    (if (coupon.discountPercent > 0) "${coupon.discountPercent.toInt()}% OFF" else "Flat ${formatInr(coupon.flatDiscount)} OFF") +
                                        " • Min Bill ${formatInr(coupon.minBillAmount)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = coupon.isActive, onCheckedChange = { onToggleCoupon(coupon.id) })
                        }
                    }
                }
            }

            if (products.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.Storefront,
                        title = "No catalogue items yet",
                        description = "Add products in Inventory to publish them to your WhatsApp mini online store."
                    )
                }
            } else {
                item {
                    Text("Catalogue Items (${products.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(products, key = { it.id }) { prod ->
                    SoftCard(
                        shape = CardShape28,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(prod.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("${formatInr(prod.sellingPrice)} • Stock ${formatQty(prod.stockQty)} ${prod.unit}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = prod.publishedOnline, onCheckedChange = { onToggleOnline(prod) })
                        }
                    }
                }
            }
        }
    }

    if (showCouponDialog) {
        var code by remember { mutableStateOf("") }
        var pct by remember { mutableStateOf("") }
        var flat by remember { mutableStateOf("") }
        var minBill by remember { mutableStateOf("200") }
        AlertDialog(
            onDismissRequest = { showCouponDialog = false },
            title = { Text("Create Offer Coupon") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(code, { code = it }, label = { Text("Coupon Code * (e.g. FEST10)") }, singleLine = true, modifier = Modifier.testTag("coupon_code_input"))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(pct, { pct = it }, label = { Text("Discount %") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(flat, { flat = it }, label = { Text("or Flat ₹") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(minBill, { minBill = it }, label = { Text("Minimum Bill ₹") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveCoupon(code, pct.toDoubleOrNull() ?: 0.0, flat.toDoubleOrNull() ?: 0.0, minBill.toDoubleOrNull() ?: 0.0)
                        showCouponDialog = false
                    },
                    enabled = code.isNotBlank() && ((pct.toDoubleOrNull() ?: 0.0) > 0.0 || (flat.toDoubleOrNull() ?: 0.0) > 0.0)
                ) { Text("Save Coupon") }
            },
            dismissButton = { TextButton(onClick = { showCouponDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun StaffScreen(
    staff: List<StaffMember>,
    attendance: List<com.example.data.StaffAttendanceEntry> = emptyList(),
    onSaveStaff: (StaffMember) -> Unit,
    onRecordAttendance: (StaffMember, String, String) -> Unit = { _, _, _ -> },
    onOpenShifts: () -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var showAdd by remember { mutableStateOf(false) }
    val yearMonth = remember { com.example.core.StaffOpsEngine.currentYearMonth() }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Text("Staff Management", style = MaterialTheme.typography.titleLarge)
            }
            TextButton(onClick = { showAdd = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add")
            }
        }
        if (staff.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Default.Badge,
                title = "No staff added",
                description = "Add cashiers, stock keepers, managers, and helpers to track daily attendance, role presets, and estimated payable salary.",
                primaryActionLabel = "Add Staff Member",
                onPrimaryAction = { showAdd = true }
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 132.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    OutlinedButton(
                        onClick = onOpenShifts,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("staff_open_shifts_btn")
                    ) {
                        Icon(Icons.Default.PointOfSale, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Cash Drawer Shifts")
                    }
                }
                items(staff, key = { it.id }) { m ->
                    val summary = remember(m, attendance, yearMonth) {
                        com.example.core.StaffOpsEngine.summarizeMonthlyAttendance(m, attendance, yearMonth)
                    }
                    val rolePreset = remember(m.role) {
                        com.example.core.StaffOpsEngine.presetForRole(m.role)
                    }
                    SoftCard(
                        shape = CardShape28,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(m.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${m.role} • ${m.permissions.ifBlank { rolePreset.defaultPermissions }} • ${formatInr(m.monthlySalary)}/mo",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        rolePreset.description,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(
                                    text = m.attendanceStatus,
                                    containerColor = if (m.attendanceStatus == "PRESENT") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = if (m.attendanceStatus == "PRESENT") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                                )
                            }
                            Text(
                                "$yearMonth: ${summary.presentDays}P • ${summary.absentDays}A • ${summary.leaveDays}L" +
                                    if (summary.estimatedPayableSalary > 0.0) " • Est. payable ${formatInr(summary.estimatedPayableSalary)}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("PRESENT", "ABSENT", "LEAVE").forEach { st ->
                                    FilterChip(
                                        selected = m.attendanceStatus == st,
                                        onClick = { onRecordAttendance(m, st, "") },
                                        label = { Text(st, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        var role by remember { mutableStateOf("CASHIER") }
        var salary by remember { mutableStateOf("") }
        val selectedPreset = remember(role) { com.example.core.StaffOpsEngine.presetForRole(role) }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Staff Member") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name *") }, singleLine = true)
                    OutlinedTextField(phone, { phone = it }, label = { Text("Phone") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(com.example.core.StaffOpsEngine.SUPPORTED_ROLES.filter { it != "OWNER" }) { r ->
                            FilterChip(
                                selected = role == r,
                                onClick = { role = r },
                                label = { Text(r.replace("_", " "), style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Text(
                        "Permissions: ${selectedPreset.defaultPermissions} — ${selectedPreset.description}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(salary, { salary = it }, label = { Text("Monthly Salary ₹") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveStaff(
                            StaffMember(
                                name = name.trim(),
                                phone = phone.trim(),
                                role = role,
                                permissions = selectedPreset.defaultPermissions,
                                monthlySalary = salary.toDoubleOrNull() ?: 0.0
                            )
                        )
                        showAdd = false
                    },
                    enabled = name.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ShopSettingsScreen(
    shop: ShopSettings,
    userEmail: String?,
    onSave: (ShopSettings) -> Unit,
    onOpenUpiSettings: () -> Unit = {},
    onOpenDataHealth: () -> Unit = {},
    onExportBackupJson: () -> String,
    onPreviewBackupJson: (String) -> Result<Pair<ShopBackupBundle, BackupRestorePreview>>,
    onApplyBackupRestore: (ShopBackupBundle) -> Unit,
    onExportEncryptedArchive: (suspend (String) -> Result<ByteArray>)? = null,
    onRestoreEncryptedArchive: (suspend (ByteArray, String) -> Result<String>)? = null,
    onShowMessage: (String) -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var shopName by remember(shop) { mutableStateOf(shop.shopName) }
    var ownerName by remember(shop) { mutableStateOf(shop.ownerName) }
    var phone by remember(shop) { mutableStateOf(shop.phone) }
    var address by remember(shop) { mutableStateOf(shop.address) }
    var upiId by remember(shop) { mutableStateOf(shop.upiId) }
    var gst by remember(shop) { mutableStateOf(shop.gstNumber) }
    var width by remember(shop) { mutableStateOf(shop.printerWidth) }
    var pendingRestore by remember { mutableStateOf<Pair<ShopBackupBundle, BackupRestorePreview>?>(null) }
    var showEncryptExportDialog by remember { mutableStateOf(false) }
    var encryptExportPassphrase by remember { mutableStateOf("") }
    var pendingEncryptedBytes by remember { mutableStateOf<ByteArray?>(null) }
    var decryptPassphrase by remember { mutableStateOf("") }
    val settingsScope = rememberCoroutineScope()

    val encryptedExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val pass = encryptExportPassphrase
        val fn = onExportEncryptedArchive
        if (uri != null && fn != null && pass.length >= 6) {
            settingsScope.launch {
                fn(pass).onSuccess { bytes ->
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                                ?: error("Unable to open output file")
                        }
                    }.onSuccess {
                        onShowMessage("Encrypted backup (with photos & audits) saved.")
                    }.onFailure {
                        onShowMessage("Encrypted export failed: ${it.localizedMessage ?: "error"}")
                    }
                }.onFailure {
                    onShowMessage("Encryption failed: ${it.localizedMessage ?: "error"}")
                }
            }
        }
    }

    val encryptedImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            settingsScope.launch {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("Unable to read backup file")
                    }
                }.onSuccess { bytes ->
                    decryptPassphrase = ""
                    pendingEncryptedBytes = bytes
                }.onFailure {
                    onShowMessage("Could not read file: ${it.localizedMessage ?: "error"}")
                }
            }
        }
    }

    val backupExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            settingsScope.launch {
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    onExportBackupJson()
                }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
                            ?: error("Unable to open output file")
                    }
                }.onSuccess {
                    onShowMessage("Full shop backup exported!")
                }.onFailure {
                    onShowMessage("Backup export failed: ${it.localizedMessage ?: "error"}")
                }
            }
        }
    }

    val backupImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            settingsScope.launch {
                val raw = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull().orEmpty()
                }
                if (raw.isBlank()) {
                    onShowMessage("Selected file is empty.")
                } else {
                    val previewed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        onPreviewBackupJson(raw)
                    }
                    previewed
                        .onSuccess { pair -> pendingRestore = pair }
                        .onFailure { err -> onShowMessage("Invalid backup file: ${err.localizedMessage ?: "corrupt format"}") }
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Shop Profile, Backup & Sync", style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedTextField(shopName, { shopName = it }, label = { Text("Shop Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            item {
                OutlinedTextField(ownerName, { ownerName = it }, label = { Text("Owner Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            item {
                OutlinedTextField(phone, { phone = it }, label = { Text("Shop Phone") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
            }
            item {
                OutlinedTextField(address, { address = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth())
            }
            item {
                OutlinedTextField(upiId, { upiId = it }, label = { Text("UPI ID (for receipts & reminders)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            item {
                OutlinedButton(
                    onClick = onOpenUpiSettings,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_open_upi_qr_button")
                ) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Configure Dynamic QR & Google Pay Alerts")
                }
            }
            item {
                OutlinedButton(
                    onClick = onOpenDataHealth,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_open_health_button")
                ) {
                    Icon(Icons.Default.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Data Health, Sync Queue & Diagnostics")
                }
            }
            item {
                OutlinedTextField(gst, { gst = it }, label = { Text("GSTIN (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Thermal Printer Paper Width", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("58mm", "80mm").forEach { w ->
                            FilterChip(selected = width == w, onClick = { width = w }, label = { Text(w) })
                        }
                    }
                }
            }
            item {
                Button(
                    onClick = {
                        onSave(shop.copy(shopName = shopName.trim(), ownerName = ownerName.trim(), phone = phone.trim(), address = address.trim(), upiId = upiId.trim(), gstNumber = gst.trim(), printerWidth = width))
                    },
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("Save Shop Profile", fontWeight = FontWeight.Bold) }
            }
            item {
                SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                        Text("Full Shop Backup & Safe Restore", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Export all products, batches, bills, Khata ledgers, suppliers, POs, and Order List as JSON. Restoring validates the schema first and previews duplicates without deleting existing data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { backupExporter.launch("dukan_backup_${System.currentTimeMillis() / 1000}.json") },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("export_backup_button")
                            ) {
                                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Export", maxLines = 1)
                            }
                            Button(
                                onClick = { backupImporter.launch(arrayOf("application/json", "text/*")) },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("import_backup_button")
                            ) {
                                Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Restore", maxLines = 1)
                            }
                        }
                        if (onExportEncryptedArchive != null && onRestoreEncryptedArchive != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Encrypted Full Backup (.dukanbak) — Includes Photos & Audits",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Product photos, notebook scan images, and local AI audit history are stored privately on this phone and WILL BE LOST if you uninstall the app. Export an encrypted backup regularly.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        encryptExportPassphrase = ""
                                        showEncryptExportDialog = true
                                    },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("export_encrypted_backup_btn")
                                ) { Text("Encrypted Export", maxLines = 1) }
                                Button(
                                    onClick = { encryptedImporter.launch(arrayOf("application/octet-stream", "*/*")) },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("restore_encrypted_backup_btn")
                                ) { Text("Encrypted Restore", maxLines = 1) }
                            }
                        }
                    }
                }
            }
            item {
                SoftCard(
                    shape = CardShape28,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                        Text("Multi-Device Cloud Sync Active", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("Signed in as ${userEmail ?: "Google Account"}. Sign in with the same Google account on tablet or another phone to sync live inventory, bills, and khata.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(
                            onClick = onSignOut,
                            shape = RoundedCornerShape(50.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth().testTag("sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sign Out")
                        }
                    }
                }
            }
        }
    }

    val previewPair = pendingRestore
    if (previewPair != null) {
        val (bundle, preview) = previewPair
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Preview Backup Restore") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Backup Shop: ${preview.shopName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    HorizontalDivider()
                    Text("Products: ${preview.newProductCount} new • ${preview.duplicateProductCount} existing skipped", style = MaterialTheme.typography.bodySmall)
                    val skippedBills = (preview.billCount - preview.newBillCount - preview.collisionBillCount).coerceAtLeast(0)
                    val billSuffix = if (preview.collisionBillCount > 0) " • ${preview.collisionBillCount} renamed" else ""
                    Text("Bills: ${preview.newBillCount} new$billSuffix • $skippedBills existing skipped", style = MaterialTheme.typography.bodySmall)
                    Text("Customers: ${preview.newCustomerCount} new • ${(preview.customerCount - preview.newCustomerCount).coerceAtLeast(0)} existing skipped", style = MaterialTheme.typography.bodySmall)
                    Text("Suppliers: ${preview.newSupplierCount} new • ${(preview.supplierCount - preview.newSupplierCount).coerceAtLeast(0)} existing skipped", style = MaterialTheme.typography.bodySmall)
                    if (preview.ledgerCount > 0) {
                        Text("Ledger: ${preview.newLedgerCount} new • ${preview.ledgerDuplicateCount} exact replay(s) skipped", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Extra Records: ${preview.stockBatchCount} stock batches, ${preview.orderListCount} order items", style = MaterialTheme.typography.bodySmall)
                    if (preview.upiAuditCount > 0 || preview.upiDetectedCount > 0) {
                        Text("UPI Records: ${preview.upiAuditCount} audits, ${preview.upiDetectedCount} detected", style = MaterialTheme.typography.bodySmall)
                    }
                    if (preview.loyaltyEventCount > 0 || preview.whatsappOrderCount > 0) {
                        Text(
                            "Customer Experience: ${preview.loyaltyEventCount} loyalty events, ${preview.whatsappOrderCount} WhatsApp orders",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (preview.staffAttendanceCount > 0 || preview.staffShiftCount > 0 || preview.expenseBudgetCount > 0) {
                        Text(
                            "Operations: ${preview.staffAttendanceCount} attendance logs, ${preview.staffShiftCount} shifts, ${preview.expenseBudgetCount} budgets",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (preview.pendingSyncRecordCount > 0) {
                        Text(
                            "Pending Sync Preserved: ${preview.pendingSyncRecordCount} (not blindly replayed)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (preview.warnings.isNotEmpty()) {
                        HorizontalDivider()
                        preview.warnings.forEach { w ->
                            Text("Note: $w", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onApplyBackupRestore(bundle)
                        pendingRestore = null
                    },
                    modifier = Modifier.testTag("confirm_backup_restore_button")
                ) { Text("Restore Safely") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } }
        )
    }

    if (showEncryptExportDialog) {
        AlertDialog(
            onDismissRequest = { showEncryptExportDialog = false },
            title = { Text("Set Backup Passphrase") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Protects your shop data, product photos, notebook scans, and audits with AES-256 encryption. Minimum 6 characters.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = encryptExportPassphrase,
                        onValueChange = { encryptExportPassphrase = it },
                        label = { Text("Passphrase (min 6 chars)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("encrypt_export_passphrase_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = encryptExportPassphrase.length >= 6,
                    onClick = {
                        showEncryptExportDialog = false
                        encryptedExporter.launch("dukan_full_${System.currentTimeMillis() / 1000}.dukanbak")
                    }
                ) { Text("Encrypt & Save") }
            },
            dismissButton = { TextButton(onClick = { showEncryptExportDialog = false }) { Text("Cancel") } }
        )
    }

    val encBytes = pendingEncryptedBytes
    if (encBytes != null && onRestoreEncryptedArchive != null) {
        AlertDialog(
            onDismissRequest = { pendingEncryptedBytes = null },
            title = { Text("Unlock Encrypted Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter the passphrase used when exporting this .dukanbak archive.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = decryptPassphrase,
                        onValueChange = { decryptPassphrase = it },
                        label = { Text("Passphrase") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("decrypt_restore_passphrase_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = decryptPassphrase.length >= 6,
                    onClick = {
                        val pass = decryptPassphrase
                        pendingEncryptedBytes = null
                        settingsScope.launch {
                            onRestoreEncryptedArchive(encBytes, pass)
                                .onSuccess { msg -> onShowMessage(msg) }
                                .onFailure { err -> onShowMessage("Restore failed: ${err.message ?: "wrong passphrase"}") }
                        }
                    }
                ) { Text("Decrypt & Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingEncryptedBytes = null }) { Text("Cancel") } }
        )
    }
}
