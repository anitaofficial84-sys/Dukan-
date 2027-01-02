package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PointOfSale
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.BiActionTarget
import com.example.core.DukanUpiNotificationListener
import com.example.core.cancelUdhaarReminders
import com.example.core.configureAppCheck
import com.example.core.performSignOut
import com.example.core.scheduleUdhaarReminders
import com.example.data.Bill
import com.example.data.DashboardPreferencesStore
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.example.data.CustomerIntelPreferencesStore
import com.example.data.DukanRepository
import com.example.data.InventoryIntelPreferencesStore
import com.example.data.OrderListStore
import com.example.data.PaymentAuditOrigin
import com.example.data.RecognizedProductCacheStore
import com.example.data.RetailOpsStore
import com.example.data.ShopSettings
import com.example.data.SinchanInsightHistoryStore
import com.example.data.UiState
import com.example.data.UpiPaymentStore
import com.example.ui.components.DetectedPaymentReviewDialog
import com.example.ui.components.DynamicUpiQrDialog
import com.example.ui.components.FloatingPillBottomBar
import com.example.ui.components.PaisaMilaDialog
import com.example.ui.components.ReceiptBottomSheet
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.InventoryScreen
import com.example.ui.screens.KhataScreen
import com.example.ui.screens.MoreHubScreen
import com.example.ui.screens.MoreRoute
import com.example.ui.screens.PosBillingScreen
import com.example.ui.theme.AccentOrange
import com.example.ui.theme.DukanTheme
import com.example.viewmodel.AiViewModel
import com.example.viewmodel.DukanViewModel
import com.example.viewmodel.isDeviceOnline
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        setContent {
            DukanTheme {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    DukanAppRoot()
                }
            }
        }
    }
}

private data class NavTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private val dukanTabs = listOf(
    NavTab("Home", Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    NavTab("POS", Icons.Filled.PointOfSale, Icons.Outlined.PointOfSale, "nav_pos"),
    NavTab("Stock", Icons.Filled.Inventory2, Icons.Outlined.Inventory2, "nav_stock"),
    NavTab("Khata", Icons.Filled.AccountBalanceWallet, Icons.Outlined.AccountBalanceWallet, "nav_khata"),
    NavTab("More", Icons.Filled.GridView, Icons.Outlined.GridView, "nav_more")
)

@Composable
private fun DukanAppRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            DukanAuthenticatedShell(
                currentUserId = user.uid,
                userEmail = user.email
            )
        }
    }
}

@Composable
private fun DukanAuthenticatedShell(
    currentUserId: String,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: DukanViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val dbId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                DukanViewModel(DukanRepository(db), currentUserId)
            }
        }
    )
    val aiViewModel: AiViewModel = viewModel(
        key = "ai_$currentUserId",
        factory = viewModelFactory {
            initializer { AiViewModel() }
        }
    )

    val productsState by viewModel.productsState.collectAsStateWithLifecycle()
    val billsState by viewModel.billsState.collectAsStateWithLifecycle()
    val customersState by viewModel.customersState.collectAsStateWithLifecycle()
    val ledgerState by viewModel.ledgerState.collectAsStateWithLifecycle()
    val suppliersState by viewModel.suppliersState.collectAsStateWithLifecycle()
    val poState by viewModel.purchaseOrdersState.collectAsStateWithLifecycle()
    val expensesState by viewModel.expensesState.collectAsStateWithLifecycle()
    val staffState by viewModel.staffState.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val reminderLogsState by viewModel.reminderLogsState.collectAsStateWithLifecycle()

    val products = (productsState as? UiState.Success)?.data.orEmpty()
    val bills = (billsState as? UiState.Success)?.data.orEmpty()
    val customers = (customersState as? UiState.Success)?.data.orEmpty()
    val ledger = (ledgerState as? UiState.Success)?.data.orEmpty()
    val suppliers = (suppliersState as? UiState.Success)?.data.orEmpty()
    val purchaseOrders = (poState as? UiState.Success)?.data.orEmpty()
    val expenses = (expensesState as? UiState.Success)?.data.orEmpty()
    val staff = (staffState as? UiState.Success)?.data.orEmpty()
    val shop = (settingsState as? UiState.Success)?.data ?: ShopSettings(shopName = "My Dukan")
    val reminderLogs = (reminderLogsState as? UiState.Success)?.data.orEmpty()

    val orderListStore = remember(currentUserId) {
        OrderListStore(context.applicationContext, currentUserId)
    }
    val retailOpsStore = remember(currentUserId) {
        RetailOpsStore(context.applicationContext, currentUserId)
    }
    val recognitionCacheStore = remember(currentUserId) {
        RecognizedProductCacheStore(context.applicationContext, currentUserId)
    }
    val upiPaymentStore = remember(currentUserId) {
        UpiPaymentStore(context.applicationContext, currentUserId)
    }
    val dashboardPrefsStore = remember(currentUserId) {
        DashboardPreferencesStore(context.applicationContext, currentUserId)
    }
    val sinchanBiStore = remember(currentUserId) {
        SinchanInsightHistoryStore(context.applicationContext, currentUserId)
    }
    val inventoryIntelPrefsStore = remember(currentUserId) {
        InventoryIntelPreferencesStore(context.applicationContext, currentUserId)
    }
    val customerIntelPrefsStore = remember(currentUserId) {
        CustomerIntelPreferencesStore(context.applicationContext, currentUserId)
    }
    LaunchedEffect(orderListStore) {
        viewModel.attachOrderListStore(orderListStore)
    }
    LaunchedEffect(retailOpsStore) {
        viewModel.attachRetailOpsStore(retailOpsStore)
    }
    LaunchedEffect(upiPaymentStore) {
        viewModel.attachUpiPaymentStore(upiPaymentStore)
    }
    LaunchedEffect(dashboardPrefsStore) {
        viewModel.attachDashboardPreferencesStore(dashboardPrefsStore)
        viewModel.setDashboardOfflineStatus(!isDeviceOnline(context))
    }
    LaunchedEffect(sinchanBiStore) {
        viewModel.attachSinchanInsightHistoryStore(sinchanBiStore)
    }
    LaunchedEffect(inventoryIntelPrefsStore) {
        viewModel.attachInventoryIntelPreferencesStore(inventoryIntelPrefsStore)
    }
    LaunchedEffect(customerIntelPrefsStore) {
        viewModel.attachCustomerIntelPreferencesStore(customerIntelPrefsStore)
    }
    LaunchedEffect(recognitionCacheStore) {
        aiViewModel.attachRecognitionCacheStore(recognitionCacheStore)
    }

    val smartLocalDb = remember(context) { com.example.data.SmartLocalDatabase.getInstance(context.applicationContext) }
    val imageStore = remember(context) { com.example.data.AppPrivateImageStore(context.applicationContext) }
    val smartMediaRepo = remember(smartLocalDb, imageStore) {
        com.example.data.SmartMediaRepository(smartLocalDb, imageStore)
    }
    LaunchedEffect(smartMediaRepo, userEmail) {
        viewModel.attachSmartMediaRepository(smartMediaRepo, userEmail.orEmpty())
    }
    val smartAiRepo = remember { com.example.data.AiAssistantRepository() }
    val allProductPhotos by remember(smartMediaRepo) { smartMediaRepo.observeAllPhotos() }
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val offlineCoordinator = remember(smartLocalDb, viewModel, currentUserId) {
        com.example.core.OfflineMutationCoordinator(
            pendingSyncDao = smartLocalDb.pendingSyncDao(),
            gateway = viewModel.repository,
            userId = currentUserId,
            onMutationSyncedCallback = { key -> viewModel.promoteLocalSyncStatus(key) },
            isNetworkAvailable = { isDeviceOnline(context) }
        )
    }
    LaunchedEffect(offlineCoordinator) {
        offlineCoordinator.startObserving(scope, context.applicationContext)
        viewModel.attachOfflineMutationCoordinator(offlineCoordinator)
    }
    DisposableEffect(offlineCoordinator) {
        onDispose { offlineCoordinator.stopObserving() }
    }

    var showPhotoSellDialog by remember { mutableStateOf(false) }
    var showSinchanDialog by remember { mutableStateOf(false) }
    var showNotebookScanner by remember { mutableStateOf(false) }

    var notificationAccessEnabled by remember(context) {
        mutableStateOf(DukanUpiNotificationListener.isNotificationAccessEnabled(context))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context, offlineCoordinator) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val enabled = DukanUpiNotificationListener.isNotificationAccessEnabled(context)
                notificationAccessEnabled = enabled
                if (enabled) {
                    DukanUpiNotificationListener.requestRebindIfEnabled(context)
                }
                viewModel.setDashboardOfflineStatus(!isDeviceOnline(context))
                scope.launch { offlineCoordinator.syncPending(forceRetryAll = false) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(currentUserId) {
        scheduleUdhaarReminders(context)
    }

    val cart by viewModel.cart.collectAsStateWithLifecycle()
    val selectedCustomer by viewModel.selectedCustomer.collectAsStateWithLifecycle()
    val analytics by viewModel.analytics.collectAsStateWithLifecycle()
    val detailedAnalytics by viewModel.detailedAnalytics.collectAsStateWithLifecycle()
    val smartDashboardSnapshot by viewModel.smartDashboardSnapshot.collectAsStateWithLifecycle()
    val dashboardPreferences by viewModel.dashboardPreferences.collectAsStateWithLifecycle()
    val sinchanBiState by viewModel.sinchanBiState.collectAsStateWithLifecycle()
    val inventoryIntelReport by viewModel.inventoryIntelligenceReport.collectAsStateWithLifecycle()
    val inventoryIntelPrefs by viewModel.inventoryIntelPrefs.collectAsStateWithLifecycle()
    val customerIntelReport by viewModel.customerIntelligenceReport.collectAsStateWithLifecycle()
    val customerIntelPrefs by viewModel.customerIntelPrefs.collectAsStateWithLifecycle()
    val isCheckingOut by viewModel.isCheckingOut.collectAsStateWithLifecycle()
    val lastCreatedBill by viewModel.lastCreatedBill.collectAsStateWithLifecycle()
    val orderList by viewModel.orderList.collectAsStateWithLifecycle()
    val retailOps by viewModel.retailOps.collectAsStateWithLifecycle()
    val upiOps by viewModel.upiOps.collectAsStateWithLifecycle()
    val offlineSyncSummary by viewModel.offlineSyncSummary.collectAsStateWithLifecycle()
    val pendingSyncTargetIds by viewModel.pendingSyncTargetIds.collectAsStateWithLifecycle()
    val verifiedUdhaarSummaries by viewModel.verifiedUdhaarSummaries.collectAsStateWithLifecycle()
    val isUpiServiceConnected by DukanUpiNotificationListener.isServiceConnected.collectAsStateWithLifecycle()

    val aiTextState by aiViewModel.assistantState.collectAsStateWithLifecycle()
    val visionState by aiViewModel.visionState.collectAsStateWithLifecycle()
    val poInvoiceState by aiViewModel.poInvoiceState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val pendingBills = remember(bills) {
        bills.filter { it.status != "RETURNED" && it.status != "EXCHANGED" && it.dueAmount > 0.01 }
    }
    val pendingDetectedPayments = remember(upiOps.detectedPayments) {
        upiOps.detectedPayments.filter {
            it.status == DetectedPaymentStatus.PENDING_REVIEW || it.status == DetectedPaymentStatus.UNMATCHED
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var moreRoute by remember { mutableStateOf(MoreRoute.HUB) }
    var navRequestCounter by remember { mutableIntStateOf(0) }
    var inventoryFilterRequest by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var inventoryActionRequest by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var khataTabRequest by remember { mutableStateOf<Triple<Int, Int, Boolean>?>(null) }
    var khataCustomerOpenRequest by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var activeReceiptBill by remember { mutableStateOf<Bill?>(null) }
    var qrDialogBill by remember { mutableStateOf<Bill?>(null) }
    var showPaisaMilaDialog by remember { mutableStateOf(false) }
    var paisaMilaInitialBill by remember { mutableStateOf<Bill?>(null) }
    var reviewingDetectedEvent by remember { mutableStateOf<DetectedUpiPayment?>(null) }
    var pendingCreditDraft by remember { mutableStateOf<com.example.core.PendingCreditCheckoutDraft?>(null) }
    var verifyExistingTarget by remember { mutableStateOf<Pair<Bill, com.example.data.Customer>?>(null) }
    var activeUdhaarReceiptAckId by remember { mutableStateOf<String?>(null) }
    var showVerifiedUdhaarRegistry by remember { mutableStateOf(false) }

    LaunchedEffect(lastCreatedBill) {
        if (lastCreatedBill != null) {
            activeReceiptBill = lastCreatedBill
            viewModel.clearLastBill()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = if (useRail) WindowInsets.safeDrawing else WindowInsets.statusBars,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = if (!useRail) {
                        Modifier
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(bottom = 104.dp)
                    } else {
                        Modifier
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            header = {
                                Spacer(Modifier.height(12.dp))
                                FloatingActionButton(
                                    onClick = { selectedTab = 1 },
                                    shape = CircleShape,
                                    containerColor = AccentOrange,
                                    contentColor = Color.White,
                                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
                                    modifier = Modifier
                                        .size(56.dp)
                                        .testTag("nav_pos")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "New Bill",
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                            },
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            dukanTabs.forEachIndexed { idx, tab ->
                                if (idx != 1) {
                                    NavigationRailItem(
                                        selected = selectedTab == idx,
                                        onClick = {
                                            selectedTab = idx
                                            if (idx == 4) moreRoute = MoreRoute.HUB
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = if (selectedTab == idx) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = { Text(tab.label) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag(tab.tag)
                                    )
                                }
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (offlineSyncSummary.hasPendingWork || offlineSyncSummary.isSyncing) {
                        OfflineSyncStatusBanner(
                            summary = offlineSyncSummary,
                            onSyncNow = viewModel::syncPendingNow
                        )
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (selectedTab) {
                        0 -> HomeDashboardScreen(
                            shop = shop,
                            products = products,
                            bills = bills,
                            suppliers = suppliers,
                            analytics = analytics,
                            detailedAnalytics = detailedAnalytics,
                            smartSnapshot = smartDashboardSnapshot,
                            dashboardPreferences = dashboardPreferences,
                            activeLoyaltyMembers = customers.count { it.loyaltyPoints > 0 },
                            totalLoyaltyPoints = customers.sumOf { it.loyaltyPoints.coerceAtLeast(0) },
                            pendingWhatsAppOrders = retailOps.whatsappOrders.count {
                                it.status == com.example.data.WhatsAppOrderStatus.PENDING ||
                                    it.status == com.example.data.WhatsAppOrderStatus.CONFIRMED ||
                                    it.status == com.example.data.WhatsAppOrderStatus.PACKED
                            },
                            pendingUpiAlerts = pendingDetectedPayments.size,
                            hasOpenShift = retailOps.staffShifts.any { it.status == "OPEN" },
                            pendingSyncCount = offlineSyncSummary.pendingCount,
                            failedSyncCount = offlineSyncSummary.failedCount,
                            onSelectDateRange = viewModel::setDashboardDateRange,
                            onToggleSection = viewModel::toggleDashboardSectionVisibility,
                            onMoveSection = viewModel::moveDashboardSection,
                            onToggleQuickAction = viewModel::toggleDashboardQuickAction,
                            onRestoreDashboardDefaults = viewModel::resetDashboardPreferences,
                            onGoToPos = { selectedTab = 1 },
                            onGoToInventory = { selectedTab = 2 },
                            onOpenInventoryFilter = { f ->
                                navRequestCounter++
                                inventoryFilterRequest = navRequestCounter to f
                                selectedTab = 2
                            },
                            onOpenAddProductPhoto = {
                                navRequestCounter++
                                inventoryActionRequest = navRequestCounter to "PHOTO"
                                selectedTab = 2
                            },
                            onOpenCsvImport = {
                                navRequestCounter++
                                inventoryActionRequest = navRequestCounter to "CSV"
                                selectedTab = 2
                            },
                            onGoToKhata = { selectedTab = 3 },
                            onGoToKhataSuppliers = {
                                navRequestCounter++
                                khataTabRequest = Triple(navRequestCounter, 2, false)
                                selectedTab = 3
                            },
                            onGoToAi = {
                                selectedTab = 4
                                moreRoute = MoreRoute.AI
                            },
                            onGoToProfit = {
                                selectedTab = 4
                                moreRoute = MoreRoute.PROFIT
                            },
                            onOpenPhotoSell = { showPhotoSellDialog = true },
                            onOpenSinchan = { showSinchanDialog = true },
                            onOpenSinchanBi = {
                                selectedTab = 4
                                moreRoute = MoreRoute.SINCHAN_BI
                            },
                            onOpenNotebookScanner = { showNotebookScanner = true },
                            onOpenPurchaseInvoiceScanner = {
                                navRequestCounter++
                                khataTabRequest = Triple(navRequestCounter, 2, true)
                                selectedTab = 3
                            },
                            onOpenWhatsAppOrders = {
                                selectedTab = 4
                                moreRoute = MoreRoute.WHATSAPP_ORDERS
                            },
                            onOpenLoyalty = {
                                selectedTab = 4
                                moreRoute = MoreRoute.LOYALTY
                            },
                            onOpenCashClosing = {
                                selectedTab = 4
                                moreRoute = MoreRoute.SHIFTS
                            },
                            onOpenUpiAlerts = {
                                selectedTab = 4
                                moreRoute = MoreRoute.UPI_SETTINGS
                            },
                            onOpenDataHealth = {
                                selectedTab = 4
                                moreRoute = MoreRoute.HEALTH
                            },
                            onOpenBackupSettings = {
                                selectedTab = 4
                                moreRoute = MoreRoute.SETTINGS
                            },
                            onOpenBill = { activeReceiptBill = it },
                            onDraftReorderPo = { sId, sName, lines ->
                                viewModel.createPurchaseOrder(sId, sName, lines, 0.0, "", "Smart Reorder auto-draft")
                                selectedTab = 3
                            }
                        )
                        1 -> PosBillingScreen(
                            products = products,
                            customers = customers,
                            bills = bills,
                            cart = cart,
                            selectedCustomer = selectedCustomer,
                            shop = shop,
                            ledger = ledger,
                            expenses = expenses,
                            retailOps = retailOps,
                            isCheckingOut = isCheckingOut,
                            onAddToCart = viewModel::addToCart,
                            onSetCartQty = viewModel::setCartQty,
                            onSetCartPrice = viewModel::setCartPrice,
                            onSelectCustomer = viewModel::selectCustomer,
                            onCreateCustomerInline = viewModel::createCustomerAndSelect,
                            onCheckout = viewModel::checkout,
                            onOpenBill = { activeReceiptBill = it },
                            onGoToInventory = { selectedTab = 2 },
                            pendingDetectedCount = pendingDetectedPayments.size,
                            onOpenPaisaMila = {
                                paisaMilaInitialBill = pendingBills.firstOrNull()
                                showPaisaMilaDialog = true
                            },
                            onReviewDetectedPayments = {
                                val first = pendingDetectedPayments.firstOrNull()
                                if (first != null) {
                                    reviewingDetectedEvent = first
                                } else {
                                    selectedTab = 4
                                    moreRoute = MoreRoute.UPI_SETTINGS
                                }
                            },
                            onOpenPhotoSell = { showPhotoSellDialog = true },
                            onOpenSinchan = { showSinchanDialog = true },
                            onBuildCreditDraft = viewModel::buildPendingCreditCheckoutDraft,
                            onRequestCreditVerification = { draft -> pendingCreditDraft = draft },
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                        )
                        2 -> InventoryScreen(
                            products = products,
                            suppliers = suppliers,
                            visionState = visionState,
                            retailOps = retailOps,
                            deadStockIds = detailedAnalytics.deadStock.map { it.id }.toSet(),
                            initialFilterRequest = inventoryFilterRequest,
                            initialActionRequest = inventoryActionRequest,
                            onLiveBarcodeDetected = { code, bmp ->
                                aiViewModel.handleLiveBarcode(code, bmp, products, isDeviceOnline(context))
                            },
                            onIdentifyPhoto = { bmp ->
                                aiViewModel.identifyProduct(bmp, products, isDeviceOnline(context))
                            },
                            onLearnRecognizedProduct = aiViewModel::learnRecognizedProduct,
                            onCancelScan = aiViewModel::cancelScan,
                            onRetryScan = {
                                aiViewModel.retryLastScan(products, isDeviceOnline(context))
                            },
                            onResetVision = aiViewModel::resetVision,
                            onSaveProduct = viewModel::saveProduct,
                            onSaveProductWithSupplier = viewModel::saveProductWithSupplier,
                            onBulkImport = viewModel::bulkImportProducts,
                            onAdjustStock = { p, newS, addDmg -> viewModel.adjustStock(p, newS, addDmg) },
                            onAdjustStockWithAudit = viewModel::adjustStock,
                            onAddStockBatch = { prod, batchNo, expiryDate, qty, cost ->
                                viewModel.addStockBatch(prod, batchNo, expiryDate, qty, cost)
                            },
                            onDeleteProduct = viewModel::deleteProduct,
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            onOpenInventoryIntel = {
                                selectedTab = 4
                                moreRoute = MoreRoute.INVENTORY_INTEL
                            },
                            productPhotoGalleryContent = { productId ->
                                val prodPhotos = allProductPhotos.filter { it.productId == productId }
                                com.example.ui.components.ProductPhotoGallerySection(
                                    productId = productId,
                                    photos = prodPhotos,
                                    resolveFile = smartMediaRepo::resolvePhotoFile,
                                    decodeUri = { uri -> imageStore.decodeUriToBitmap(context, uri) },
                                    onAddPhoto = { bmp ->
                                        scope.launch {
                                            when (val res = smartMediaRepo.addProductPhoto(productId, bmp)) {
                                                is com.example.data.AddProductPhotoResult.Added ->
                                                    snackbarHostState.showSnackbar("Product photo saved privately.")
                                                is com.example.data.AddProductPhotoResult.Duplicate ->
                                                    snackbarHostState.showSnackbar("Duplicate photo skipped (already saved for this product).")
                                                is com.example.data.AddProductPhotoResult.Error ->
                                                    snackbarHostState.showSnackbar(res.message)
                                            }
                                        }
                                    },
                                    onReplacePhoto = { oldPhoto, bmp ->
                                        scope.launch {
                                            when (val res = smartMediaRepo.replaceProductPhoto(oldPhoto, bmp)) {
                                                is com.example.data.AddProductPhotoResult.Added ->
                                                    snackbarHostState.showSnackbar("Product photo replaced.")
                                                is com.example.data.AddProductPhotoResult.Duplicate ->
                                                    snackbarHostState.showSnackbar("That photo is already attached to this product.")
                                                is com.example.data.AddProductPhotoResult.Error ->
                                                    snackbarHostState.showSnackbar(res.message)
                                            }
                                        }
                                    },
                                    onSetPrimary = { photo ->
                                        scope.launch { smartMediaRepo.setPrimaryPhoto(productId, photo.id) }
                                    },
                                    onDeletePhoto = { photo ->
                                        scope.launch {
                                            smartMediaRepo.deleteProductPhoto(photo)
                                            snackbarHostState.showSnackbar("Photo removed.")
                                        }
                                    }
                                )
                            }
                        )
                        3 -> KhataScreen(
                            shop = shop,
                            customers = customers,
                            ledger = ledger,
                            bills = bills,
                            suppliers = suppliers,
                            purchaseOrders = purchaseOrders,
                            products = products,
                            reminderLogs = reminderLogs,
                            retailOps = retailOps,
                            priceComparison = detailedAnalytics.purchasePriceComparison,
                            poInvoiceState = poInvoiceState,
                            onSaveCustomer = viewModel::saveCustomer,
                            onRecordKhata = viewModel::recordKhata,
                            onRecordAdjustment = viewModel::recordCustomerAdjustment,
                            onToggleAutoReminder = viewModel::toggleCustomerAutoReminder,
                            onSaveReminderTemplate = { tpl -> viewModel.saveReminderTemplate(shop, tpl) },
                            onReminderSent = { cust, note, channel, status, msg ->
                                viewModel.markReminderSent(cust, note, channel, status, msg)
                            },
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            onSaveSupplier = viewModel::saveSupplier,
                            onRecordSupplierPayment = { sup, amt, mode, note ->
                                viewModel.recordSupplierPayment(sup, amt, mode, note)
                            },
                            onScanPurchaseInvoice = { bmp ->
                                aiViewModel.scanPurchaseInvoice(bmp, isDeviceOnline(context))
                            },
                            onResetPoInvoiceScan = aiViewModel::resetPoInvoiceScan,
                            onOpenBill = { activeReceiptBill = it },
                            onCreatePo = viewModel::createPurchaseOrder,
                            onUpdatePoStatus = viewModel::updatePoStatus,
                            orderListCount = orderList.items.size,
                            onOpenOrderList = {
                                selectedTab = 4
                                moreRoute = MoreRoute.ORDER_LIST
                            },
                            onOpenNotebookScanner = { showNotebookScanner = true },
                            initialTabRequest = khataTabRequest,
                            initialCustomerOpenRequest = khataCustomerOpenRequest,
                            onOpenCustomerIntel = {
                                selectedTab = 4
                                moreRoute = MoreRoute.CUSTOMER_INTEL
                            },
                            verifiedUdhaarSummaries = verifiedUdhaarSummaries,
                            onOpenVerifiedUdhaarRegistry = { showVerifiedUdhaarRegistry = true },
                            onOpenVerifiedUdhaarReceipt = { sum -> activeUdhaarReceiptAckId = sum.record.ackId },
                            onVerifyExistingBill = { bill, cust -> verifyExistingTarget = bill to cust }
                        )
                        4 -> MoreHubScreen(
                            route = moreRoute,
                            onChangeRoute = { moreRoute = it },
                            shop = shop,
                            userEmail = userEmail,
                            products = products,
                            customers = customers,
                            suppliers = suppliers,
                            bills = bills,
                            ledger = ledger,
                            orderList = orderList,
                            retailOps = retailOps,
                            upiOps = upiOps,
                            offlineSyncSummary = offlineSyncSummary,
                            notificationAccessEnabled = notificationAccessEnabled,
                            isUpiServiceConnected = isUpiServiceConnected,
                            expenses = expenses,
                            staff = staff,
                            analytics = analytics,
                            detailedAnalytics = detailedAnalytics,
                            aiState = aiTextState,
                            isOnline = isDeviceOnline(context),
                            onAskAi = { q ->
                                aiViewModel.askBusinessAssistant(
                                    question = q,
                                    shopSnapshot = viewModel.buildBusinessContextSummary(),
                                    isOnline = isDeviceOnline(context)
                                )
                            },
                            onCancelAi = aiViewModel::cancelBusinessAssistant,
                            onRetryAi = {
                                aiViewModel.retryBusinessAssistant(
                                    shopSnapshot = viewModel.buildBusinessContextSummary(),
                                    isOnline = isDeviceOnline(context)
                                )
                            },
                            onSaveExpense = viewModel::saveExpense,
                            onToggleOnline = viewModel::toggleOnline,
                            onSaveCoupon = viewModel::saveCoupon,
                            onToggleCoupon = viewModel::toggleCoupon,
                            onSaveStaff = viewModel::saveStaff,
                            onSaveSettings = viewModel::saveSettings,
                            onSaveUpiSettings = viewModel::saveUpiSettings,
                            onSetUpiDetectionEnabled = viewModel::setUpiDetectionEnabled,
                            onOpenPaisaMila = {
                                paisaMilaInitialBill = pendingBills.firstOrNull()
                                showPaisaMilaDialog = true
                            },
                            onReviewDetectedPayment = { ev -> reviewingDetectedEvent = ev },
                            onDismissDetectedPayment = viewModel::dismissDetectedPayment,
                            onExportBackupJson = viewModel::exportShopBackupJson,
                            onPreviewBackupJson = viewModel::previewBackupJson,
                            onApplyBackupRestore = viewModel::applyBackupRestore,
                            onExportEncryptedArchive = { passphrase ->
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                        val bundle = viewModel.buildCurrentBackupBundle()
                                        val meta = smartMediaRepo.exportMetadataSnapshot()
                                        val paths = smartMediaRepo.exportReferencedMediaPaths(meta)
                                        val mediaMap = buildMap<String, ByteArray> {
                                            paths.forEach { rel ->
                                                val f = smartMediaRepo.resolvePhotoFile(rel)
                                                if (f != null && f.exists()) put(rel, f.readBytes())
                                            }
                                        }
                                        com.example.core.SmartBackupArchiveCodec.encodeEncryptedArchive(
                                            passphrase = passphrase,
                                            shopBundle = bundle,
                                            metadata = meta,
                                            mediaBytesByRelativePath = mediaMap
                                        ).getOrThrow()
                                    }
                                }
                            },
                            onRestoreEncryptedArchive = { encryptedBytes, passphrase ->
                                runCatching {
                                    val decoded = withContext(Dispatchers.IO) {
                                        com.example.core.SmartBackupArchiveCodec.decodeEncryptedArchive(
                                            encryptedBytes = encryptedBytes,
                                            passphrase = passphrase
                                        ).getOrThrow()
                                    }
                                    val outcome = viewModel.applyBackupRestoreAndAwait(decoded.shopBundle).getOrThrow()
                                    val knownProductIds = (products.map { it.id } + outcome.productIdMap.values).filter { it.isNotBlank() }.toSet()
                                    val knownCustomerIds = (customers.map { it.id } + outcome.customerIdMap.values).filter { it.isNotBlank() }.toSet()
                                    val (filesRestored, metaCount, metaOutcome) = withContext(Dispatchers.IO) {
                                        val newlyCreatedPaths = mutableListOf<String>()
                                        val verifiedPaths = mutableSetOf<String>()
                                        var files = 0
                                        for ((rel, bytes) in decoded.mediaFiles) {
                                            val expectedSha = decoded.mediaSha256ByPath[rel]
                                            val status = smartMediaRepo.restoreMediaFileVerified(rel, bytes, expectedSha)
                                            if (status == null) {
                                                smartMediaRepo.rollbackMediaFiles(newlyCreatedPaths)
                                                throw IllegalStateException("Media integrity check failed for '$rel'. Newly written files were rolled back.")
                                            }
                                            verifiedPaths += rel
                                            if (status) {
                                                newlyCreatedPaths += rel
                                                files++
                                            }
                                        }
                                        val remapResult = com.example.core.BackupRestorePlanner.remapSmartLocalMetadata(
                                            metadata = decoded.metadata,
                                            productIdMap = outcome.productIdMap,
                                            customerIdMap = outcome.customerIdMap,
                                            billIdMap = outcome.billIdMap,
                                            ledgerIdMap = outcome.ledgerIdMap,
                                            knownProductIds = knownProductIds,
                                            restoredMediaPaths = verifiedPaths,
                                            knownCustomerIds = knownCustomerIds
                                        )
                                        val meta = try {
                                            smartMediaRepo.restoreMetadataSnapshot(remapResult.metadata)
                                        } catch (e: Exception) {
                                            smartMediaRepo.rollbackMediaFiles(newlyCreatedPaths)
                                            throw IllegalStateException(
                                                "Database metadata restore failed; newly restored image files were rolled back. (${e.localizedMessage ?: "error"})",
                                                e
                                            )
                                        }
                                        Triple(files, meta, remapResult)
                                    }
                                    val unrecoverableCount = outcome.unrecoverableReferences.size + metaOutcome.unrecoverableReferences.size
                                    val notes = buildList {
                                        if (outcome.collisionCount > 0) add("${outcome.collisionCount} collision(s) renamed safely")
                                        if (outcome.pendingSyncRecordsPreserved > 0) add("${outcome.pendingSyncRecordsPreserved} pending sync record(s) kept without replay")
                                        if (unrecoverableCount > 0) add("$unrecoverableCount unlinked reference warning(s)")
                                        if (metaOutcome.warnings.isNotEmpty()) add("${metaOutcome.warnings.size} media warning(s)")
                                    }
                                    val suffix = if (notes.isEmpty()) "" else " (${notes.joinToString(", ")})"
                                    "Restored ${outcome.restoredCount} cloud records, $metaCount smart records, $filesRestored image file(s)$suffix."
                                }
                            },
                            onUpdateOrderQty = viewModel::updateOrderQty,
                            onSetMaintainQty = viewModel::setMaintainQty,
                            onRemoveOrderItem = viewModel::removeOrderItem,
                            onAddManualOrderItem = viewModel::addManualOrderItem,
                            onAssignSupplier = viewModel::assignSupplierToOrderItem,
                            onSaveLoyaltySettings = viewModel::saveLoyaltySettings,
                            onConfirmLoyaltyPointChange = viewModel::confirmLoyaltyPointChange,
                            onCreateWhatsAppOrder = viewModel::createWhatsAppOrder,
                            onUpdateWhatsAppOrderStatus = viewModel::updateWhatsAppOrderStatus,
                            onLoadWhatsAppOrderIntoCart = { orderId ->
                                val res = viewModel.loadWhatsAppOrderIntoCart(orderId)
                                if (res.first > 0) selectedTab = 1
                                res
                            },
                            onDeleteWhatsAppOrder = viewModel::deleteWhatsAppOrder,
                            onRecordStaffAttendance = viewModel::recordStaffAttendance,
                            onOpenShift = viewModel::openCashDrawerShift,
                            onCloseShift = viewModel::closeCashDrawerShift,
                            onSaveExpenseBudget = viewModel::saveExpenseBudget,
                            onLoadPendingMutations = viewModel::getPendingSyncMutationsSnapshot,
                            onSyncPendingNow = viewModel::syncPendingNow,
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            onOpenPhotoSell = { showPhotoSellDialog = true },
                            onOpenSinchan = { showSinchanDialog = true },
                            onOpenNotebookScanner = { showNotebookScanner = true },
                            sinchanBiState = sinchanBiState,
                            onAskSinchanBi = viewModel::askSinchanBi,
                            onSelectSinchanBiDateRange = viewModel::setSinchanBiDateRange,
                            onToggleSinchanBiTts = viewModel::setSinchanBiTtsEnabled,
                            onClearSinchanBiChat = viewModel::clearSinchanBiChat,
                            onDismissBiInsight = viewModel::dismissBiInsight,
                            onReviewBiInsight = viewModel::reviewBiInsight,
                            onNavigateBiTarget = { target ->
                                when (target) {
                                    BiActionTarget.INVENTORY_ALL -> { selectedTab = 2 }
                                    BiActionTarget.INVENTORY_LOW -> {
                                        navRequestCounter++
                                        inventoryFilterRequest = navRequestCounter to "LOW"
                                        selectedTab = 2
                                    }
                                    BiActionTarget.INVENTORY_OUT_OF_STOCK -> {
                                        navRequestCounter++
                                        inventoryFilterRequest = navRequestCounter to "OUT_OF_STOCK"
                                        selectedTab = 2
                                    }
                                    BiActionTarget.INVENTORY_EXPIRING_15 -> {
                                        navRequestCounter++
                                        inventoryFilterRequest = navRequestCounter to "EXPIRING_15"
                                        selectedTab = 2
                                    }
                                    BiActionTarget.INVENTORY_EXPIRED -> {
                                        navRequestCounter++
                                        inventoryFilterRequest = navRequestCounter to "EXPIRED"
                                        selectedTab = 2
                                    }
                                    BiActionTarget.INVENTORY_DEAD_STOCK -> {
                                        navRequestCounter++
                                        inventoryFilterRequest = navRequestCounter to "DEAD_STOCK"
                                        selectedTab = 2
                                    }
                                    BiActionTarget.KHATA_CUSTOMERS -> { selectedTab = 3 }
                                    BiActionTarget.KHATA_SUPPLIERS, BiActionTarget.DRAFT_REORDER_PO -> {
                                        navRequestCounter++
                                        khataTabRequest = Triple(navRequestCounter, 2, false)
                                        selectedTab = 3
                                    }
                                    BiActionTarget.UPI_ALERTS -> {
                                        selectedTab = 4
                                        moreRoute = MoreRoute.UPI_SETTINGS
                                    }
                                    BiActionTarget.CASH_CLOSING -> {
                                        selectedTab = 4
                                        moreRoute = MoreRoute.SHIFTS
                                    }
                                    BiActionTarget.PROFIT_REPORTS -> {
                                        selectedTab = 4
                                        moreRoute = MoreRoute.PROFIT
                                    }
                                    BiActionTarget.DATA_HEALTH -> {
                                        selectedTab = 4
                                        moreRoute = MoreRoute.HEALTH
                                    }
                                    BiActionTarget.LOYALTY -> {
                                        selectedTab = 4
                                        moreRoute = MoreRoute.LOYALTY
                                    }
                                    BiActionTarget.INVENTORY_INTELLIGENCE -> {
                                        selectedTab = 4
                                        moreRoute = MoreRoute.INVENTORY_INTEL
                                    }
                                    BiActionTarget.CUSTOMER_INTELLIGENCE -> {
                                        selectedTab = 4
                                        moreRoute = MoreRoute.CUSTOMER_INTEL
                                    }
                                    BiActionTarget.POS_BILLING -> { selectedTab = 1 }
                                    BiActionTarget.VERIFIED_UDHAAR -> { showVerifiedUdhaarRegistry = true }
                                }
                            },
                            onExecuteSinchanBiAction = viewModel::executeSinchanBiConfirmedAction,
                            inventoryIntelReport = inventoryIntelReport,
                            inventoryIntelPrefs = inventoryIntelPrefs,
                            onSaveInventoryIntelPrefs = viewModel::updateInventoryIntelPreferences,
                            onApproveReorderPo = { plan ->
                                viewModel.createPurchaseOrder(
                                    supplierId = plan.supplierId,
                                    supplierName = plan.supplierName.ifBlank { "Unassigned supplier" },
                                    lines = listOf(plan.toPoLine()),
                                    paidAmount = 0.0,
                                    invoiceRef = "INTEL-REORDER",
                                    notes = "[INVENTORY_INTEL_APPROVED] ${plan.inputsSummary} | ${plan.formulaExplanation}"
                                )
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        "Draft PO queued for ${plan.product.name} (${com.example.core.formatQty(plan.recommendedQty)} ${plan.product.unit})."
                                    )
                                }
                            },
                            onOpenProductInInventory = { productId ->
                                navRequestCounter++
                                inventoryActionRequest = navRequestCounter to "OPEN:$productId"
                                selectedTab = 2
                            },
                            customerIntelReport = customerIntelReport,
                            customerIntelPrefs = customerIntelPrefs,
                            onSelectCustomerIntelDateRange = viewModel::setCustomerIntelDateRange,
                            onSaveCustomerIntelPrefs = viewModel::updateCustomerIntelPreferences,
                            onOpenCustomerInKhata = { customerId ->
                                navRequestCounter++
                                khataCustomerOpenRequest = navRequestCounter to customerId
                                selectedTab = 3
                            },
                            onSignOut = {
                                com.example.data.UpiPaymentStore.clearActiveUserId(context)
                                com.example.core.SinchanWakeForegroundService.stop(context)
                                cancelUdhaarReminders(context)
                                performSignOut(credentialManager, scope)
                            }
                        )
                    }
                    }
                    }
                }

                if (!useRail) {
                    FloatingPillBottomBar(
                        selectedTab = selectedTab,
                        onSelectTab = { idx ->
                            selectedTab = idx
                            if (idx == 4) moreRoute = MoreRoute.HUB
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }

    val billForSheet = activeReceiptBill
    if (billForSheet != null) {
        val custPhone = customers.firstOrNull { it.id == billForSheet.customerId }?.phone
        val splitForBill = retailOps.splitPayments.firstOrNull {
            (billForSheet.id.isNotBlank() && it.billId == billForSheet.id) ||
                (billForSheet.billNumber.isNotBlank() && it.billNumber.equals(billForSheet.billNumber, ignoreCase = true))
        }
        val isBillSyncPending = billForSheet.id in pendingSyncTargetIds ||
            retailOps.customerTransactions.any {
                it.billId == billForSheet.id && it.syncStatus != com.example.core.SyncStatus.SYNCED
            }
        val refundForBill = retailOps.refundRecords.firstOrNull {
            (billForSheet.id.isNotBlank() && it.billId == billForSheet.id) ||
                (billForSheet.billNumber.isNotBlank() && it.billNumber.equals(billForSheet.billNumber, ignoreCase = true))
        }
        val loyaltyForBill = retailOps.loyaltyEvents.filter { ev ->
            (billForSheet.id.isNotBlank() && ev.billId == billForSheet.id) ||
                (billForSheet.billNumber.isNotBlank() && ev.billNumber.equals(billForSheet.billNumber, ignoreCase = true))
        }
        val udhaarForBill = verifiedUdhaarSummaries.firstOrNull { sum ->
            (billForSheet.id.isNotBlank() && sum.record.billId == billForSheet.id) ||
                (billForSheet.billNumber.isNotBlank() &&
                    sum.record.billNumber.equals(billForSheet.billNumber, ignoreCase = true) &&
                    sum.record.customerId == billForSheet.customerId)
        }
        val customerForBill = customers.firstOrNull { it.id == billForSheet.customerId }
        ReceiptBottomSheet(
            bill = billForSheet,
            shop = shop,
            customerPhone = custPhone,
            splitPayment = splitForBill,
            refundRecord = refundForBill,
            billLoyaltyEvents = loyaltyForBill,
            isSyncPending = isBillSyncPending,
            products = products,
            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
            onDismiss = { activeReceiptBill = null },
            onShowUpiQr = { qrDialogBill = billForSheet },
            onPaisaMila = {
                paisaMilaInitialBill = billForSheet
                activeReceiptBill = null
                showPaisaMilaDialog = true
            },
            onReturn = {
                viewModel.returnOrExchangeBill(billForSheet, exchange = false, note = "Customer return")
                activeReceiptBill = null
            },
            onExchange = {
                viewModel.returnOrExchangeBill(billForSheet, exchange = true, note = "Customer exchange")
                activeReceiptBill = null
            },
            udhaarSummary = udhaarForBill,
            onVerifyCreditBill = customerForBill?.let { cust ->
                {
                    activeReceiptBill = null
                    verifyExistingTarget = billForSheet to cust
                }
            },
            onOpenVerifiedUdhaarReceipt = { sum ->
                activeReceiptBill = null
                activeUdhaarReceiptAckId = sum.record.ackId
            }
        )
    }

    val billForQr = qrDialogBill
    if (billForQr != null) {
        DynamicUpiQrDialog(
            bill = billForQr,
            shop = shop,
            upiSettings = upiOps.settings,
            onOpenUpiSettings = {
                qrDialogBill = null
                activeReceiptBill = null
                selectedTab = 4
                moreRoute = MoreRoute.UPI_SETTINGS
            },
            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
            onDismiss = { qrDialogBill = null }
        )
    }

    if (showPaisaMilaDialog) {
        PaisaMilaDialog(
            pendingBills = pendingBills,
            initialBill = paisaMilaInitialBill,
            onDismiss = { showPaisaMilaDialog = false },
            onConfirm = { bill, amount, method, ref, note ->
                viewModel.confirmPaymentForBill(
                    bill = bill,
                    amountReceived = amount,
                    paymentMethod = method,
                    paymentReference = ref,
                    origin = PaymentAuditOrigin.MANUAL_PAISA_MILA,
                    note = note
                )
            }
        )
    }

    val eventToReview = reviewingDetectedEvent
    if (eventToReview != null) {
        DetectedPaymentReviewDialog(
            event = eventToReview,
            allBills = bills,
            customers = customers,
            onConfirmAllocation = { bill, amount, note ->
                viewModel.confirmPaymentForBill(
                    bill = bill,
                    amountReceived = amount,
                    paymentMethod = "UPI",
                    senderName = eventToReview.senderName,
                    notificationSource = eventToReview.sourceLabel,
                    detectedEventId = eventToReview.id,
                    fingerprint = eventToReview.fingerprint,
                    origin = PaymentAuditOrigin.NOTIFICATION_ASSISTED,
                    note = note
                )
            },
            onDismissEvent = { viewModel.dismissDetectedPayment(eventToReview.id) },
            onDismiss = { reviewingDetectedEvent = null }
        )
    }

    if (showPhotoSellDialog) {
        com.example.ui.components.PhotoSellDialog(
            products = products,
            savedPhotos = allProductPhotos,
            cart = cart,
            decodeUri = { uri -> imageStore.decodeUriToBitmap(context, uri) },
            onRequestOnlineAiFallback = { bmp ->
                runCatching { smartAiRepo.identifyProductFromBitmap(bmp) }
            },
            onConfirmAddToCart = { product, qty, usedOnlineAi ->
                viewModel.addToCart(product, qty)
                scope.launch {
                    smartMediaRepo.logOperationAudit(
                        source = "PHOTO_SELL",
                        targetEntityType = "BILL",
                        targetEntityId = product.id,
                        summary = "Added ${qty} ${product.unit} of ${product.name} to POS cart",
                        usedOnlineAi = usedOnlineAi
                    )
                    snackbarHostState.showSnackbar("Added $qty ${product.unit} of ${product.name} to bill")
                }
            },
            onDismiss = { showPhotoSellDialog = false }
        )
    }

    if (showSinchanDialog) {
        com.example.ui.components.SinchanVoiceDialog(
            products = products,
            customers = customers,
            bills = bills,
            isDuplicateCommand = { fp -> smartMediaRepo.isConfirmedVoiceFingerprintPresent(fp) },
            onExecuteConfirmedCommand = { parsed, locale, mode ->
                val res = viewModel.executeSinchanConfirmedCommand(parsed)
                res.map { (entityId, msg) ->
                    smartMediaRepo.logVoiceAudit(
                        com.example.data.VoiceCommandAuditEntity(
                            auditId = "va_${java.util.UUID.randomUUID().toString().take(12)}",
                            commandFingerprint = parsed.commandFingerprint,
                            transcriptText = parsed.rawTranscript.take(200),
                            locale = locale,
                            triggerMode = mode,
                            intentType = parsed.intent.name,
                            resolvedEntitySummary = listOfNotNull(parsed.resolvedProduct?.name, parsed.resolvedCustomer?.name).joinToString(" • "),
                            status = "CONFIRMED",
                            resultMessage = msg,
                            confirmedAtMillis = System.currentTimeMillis()
                        )
                    )
                    smartMediaRepo.logOperationAudit(
                        source = "VOICE_SINCHAN",
                        targetEntityType = if (parsed.intent == com.example.core.SinchanIntentType.ADD_STOCK) "PRODUCT" else "BILL",
                        targetEntityId = entityId,
                        summary = msg,
                        usedOnlineAi = false
                    )
                    snackbarHostState.showSnackbar(msg)
                    msg
                }.onFailure { err ->
                    smartMediaRepo.logVoiceAudit(
                        com.example.data.VoiceCommandAuditEntity(
                            auditId = "va_${java.util.UUID.randomUUID().toString().take(12)}",
                            commandFingerprint = parsed.commandFingerprint,
                            transcriptText = parsed.rawTranscript.take(200),
                            locale = locale,
                            triggerMode = mode,
                            intentType = parsed.intent.name,
                            resolvedEntitySummary = "",
                            status = "FAILED",
                            resultMessage = err.message.orEmpty()
                        )
                    )
                }
            },
            onAuditCancelledOrInfo = { parsed, locale, mode, status ->
                scope.launch {
                    smartMediaRepo.logVoiceAudit(
                        com.example.data.VoiceCommandAuditEntity(
                            auditId = "va_${java.util.UUID.randomUUID().toString().take(12)}",
                            commandFingerprint = parsed.commandFingerprint,
                            transcriptText = parsed.rawTranscript.take(200),
                            locale = locale,
                            triggerMode = mode,
                            intentType = parsed.intent.name,
                            resolvedEntitySummary = listOfNotNull(parsed.resolvedProduct?.name, parsed.resolvedCustomer?.name).joinToString(" • "),
                            status = status
                        )
                    )
                }
            },
            onOpenCustomerKhata = { _ -> selectedTab = 3 },
            onDismiss = { showSinchanDialog = false }
        )
    }

    if (showNotebookScanner) {
        com.example.ui.components.NotebookScannerSheet(
            customers = customers,
            existingLedger = ledger,
            existingBills = bills,
            resolvePhotoFile = smartMediaRepo::resolvePhotoFile,
            loadBitmap = smartMediaRepo::loadBitmap,
            decodeUri = { uri -> imageStore.decodeUriToBitmap(context, uri) },
            onCreateDraftBatch = { batch -> smartMediaRepo.saveNotebookBatch(batch) },
            onAddPage = { batchId, bmp, order -> smartMediaRepo.addNotebookPage(batchId, bmp, order) },
            onSaveProcessedPage = { page, bmp, rot, contrast ->
                smartMediaRepo.saveProcessedNotebookPage(page, bmp, rot, contrast)
            },
            onReorderPages = { list -> smartMediaRepo.reorderNotebookPages(list) },
            onDeletePage = { page -> smartMediaRepo.deleteNotebookPage(page) },
            onReplaceDraftEntries = { batchId, pageId, list ->
                smartMediaRepo.replaceDraftEntriesForPage(batchId, pageId, list)
            },
            onGetImportedFingerprints = { smartMediaRepo.getImportedNotebookFingerprints() },
            onRequestNotebookAiFallback = { bmp ->
                runCatching { smartAiRepo.parseNotebookPageFromBitmap(bmp) }
            },
            onCommitImport = { batch, rows, usedAi ->
                viewModel.commitNotebookImport(
                    batch = batch,
                    rows = rows,
                    usedOnlineAi = usedAi,
                    onLocalAtomicCommit = { finalized ->
                        smartMediaRepo.commitNotebookImportAtomically(batch, finalized, usedAi)
                    }
                ).map { (importedCount, synced) ->
                    val syncNote = if (synced) "Synced to cloud" else "Saved offline • cloud sync pending"
                    val msg = "Imported $importedCount notebook entry/entries into Customer Khata ($syncNote)."
                    snackbarHostState.showSnackbar(msg)
                    msg
                }
            },
            onCancelBatch = { batch -> smartMediaRepo.cancelNotebookBatch(batch) },
            onDismiss = { showNotebookScanner = false }
        )
    }

    val activeDraft = pendingCreditDraft
    val activeExistingPair = verifyExistingTarget
    if (activeDraft != null || activeExistingPair != null) {
        com.example.ui.components.VerifiedUdhaarFlowDialog(
            draft = activeDraft,
            existingBill = activeExistingPair?.first,
            existingCustomer = activeExistingPair?.second,
            products = products,
            shop = shop,
            shopkeeperUid = currentUserId,
            shopkeeperEmail = userEmail.orEmpty(),
            hasCustomerPin = viewModel::hasCustomerAckPin,
            getPinLockRemainingMs = viewModel::getCustomerAckPinLockRemainingMs,
            onSetupCustomerPin = viewModel::setupOrResetCustomerAckPin,
            onVerifyCustomerPin = viewModel::verifyCustomerAckPin,
            onSubmitCheckoutDraft = viewModel::commitCreditCheckoutWithUdhaarAck,
            onSubmitExistingBill = viewModel::acknowledgeExistingCreditBill,
            resolveSignatureFile = viewModel::resolveSignatureFile,
            onOpenReceiptDetail = { rec -> activeUdhaarReceiptAckId = rec.ackId },
            onDismiss = {
                pendingCreditDraft = null
                verifyExistingTarget = null
            }
        )
    }

    val activeAckId = activeUdhaarReceiptAckId
    if (activeAckId != null) {
        val liveSummary = verifiedUdhaarSummaries.firstOrNull { sum ->
            sum.record.ackId == activeAckId || sum.versionChain.any { it.ackId == activeAckId }
        }
        if (liveSummary != null) {
            com.example.ui.components.VerifiedUdhaarReceiptDialog(
                summary = liveSummary,
                shop = shop,
                resolveSignatureFile = viewModel::resolveSignatureFile,
                onConfirmPending = { rec ->
                    scope.launch {
                        viewModel.confirmPendingUdhaarAsShopkeeper(rec)
                            .onFailure { err -> snackbarHostState.showSnackbar(err.localizedMessage ?: "Confirmation failed") }
                    }
                },
                onVerifyNow = { rec ->
                    val billTarget = liveSummary.linkedBill ?: bills.firstOrNull { it.id == rec.billId }
                    val custTarget = customers.firstOrNull { it.id == rec.customerId }
                    if (billTarget != null && custTarget != null) {
                        activeUdhaarReceiptAckId = null
                        verifyExistingTarget = billTarget to custTarget
                    } else {
                        scope.launch { snackbarHostState.showSnackbar("Customer or bill record not available yet.") }
                    }
                },
                onReviseBill = { prev, items, disc, paid, reason ->
                    val res = viewModel.reviseAndSupersedeUdhaarBill(prev, items, disc, paid, reason)
                    res.onSuccess { newVer -> activeUdhaarReceiptAckId = newVer.ackId }
                    res
                },
                onRaiseDispute = viewModel::raiseUdhaarDispute,
                onUpdateDisputeStatus = viewModel::updateUdhaarDisputeStatus,
                onDismiss = { activeUdhaarReceiptAckId = null }
            )
        } else {
            activeUdhaarReceiptAckId = null
        }
    }

    if (showVerifiedUdhaarRegistry) {
        com.example.ui.components.VerifiedUdhaarRegistrySheet(
            summaries = verifiedUdhaarSummaries,
            onSelectSummary = { sum ->
                showVerifiedUdhaarRegistry = false
                activeUdhaarReceiptAckId = sum.record.ackId
            },
            onDismiss = { showVerifiedUdhaarRegistry = false }
        )
    }
}

@Composable
private fun OfflineSyncStatusBanner(
    summary: com.example.core.OfflineSyncSummary,
    onSyncNow: () -> Unit
) {
    val isFailed = summary.failedCount > 0 && !summary.isSyncing
    val container = if (isFailed) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val content = if (isFailed) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        color = container,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("offline_sync_banner")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (summary.isSyncing) Icons.Default.Sync else Icons.Default.CloudOff,
                    contentDescription = "Offline sync status",
                    tint = content,
                    modifier = Modifier.size(18.dp)
                )
                val statusText = when {
                    summary.isSyncing -> "Syncing ${summary.pendingCount + summary.failedCount} offline change(s)…"
                    summary.failedCount > 0 -> "${summary.failedCount} sync retry needed (${summary.pendingCount} queued)"
                    else -> "${summary.pendingCount} change(s) saved offline • Sync pending"
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = content
                )
            }
            TextButton(
                onClick = onSyncNow,
                enabled = !summary.isSyncing,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("offline_sync_now_button")
            ) {
                Text(if (summary.isSyncing) "Syncing…" else "Sync Now", color = content)
            }
        }
    }
}
