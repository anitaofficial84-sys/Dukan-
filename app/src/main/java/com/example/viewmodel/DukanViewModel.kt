package com.example.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.BiActionPreview
import com.example.core.BiActionPreviewKind
import com.example.core.BiChatMessage
import com.example.core.BiDateRange
import com.example.core.BiDeepAnalysisReport
import com.example.core.BiInsight
import com.example.core.BiInsightStatus
import com.example.core.BiLanguage
import com.example.core.BillMatchType
import com.example.core.BusinessAnalysisEngine
import com.example.core.BusinessDataProvider
import com.example.core.CUSTOMER_LEDGER_MIGRATION_VERSION
import com.example.core.CustomerIntelDateRange
import com.example.core.CustomerIntelPreferences
import com.example.core.CustomerIntelligenceEngine
import com.example.core.CustomerIntelligenceReport
import com.example.core.CustomerKhataEngine
import com.example.core.DashboardDateRange
import com.example.core.DashboardPreferences
import com.example.core.DashboardQuickActionId
import com.example.core.DashboardSectionId
import com.example.core.DetailedBusinessAnalytics
import com.example.core.DukanUpiNotificationListener
import com.example.core.FefoEngine
import com.example.core.IdempotencyKeys
import com.example.core.InventoryDemandEngine
import com.example.core.InventoryIntelPreferences
import com.example.core.InventoryIntelligenceReport
import com.example.core.MutationOpType
import com.example.core.OfflineMutationCoordinator
import com.example.core.OfflineMutationPayloadCodec
import com.example.core.OfflineSyncSummary
import com.example.core.CustomerAckPinEngine
import com.example.core.PendingCreditCheckoutDraft
import com.example.core.PinVerifyOutcome
import com.example.core.RemoteDispatchOutcome
import com.example.core.RetailBackupCodec
import com.example.core.SinchanBiUiState
import com.example.core.SinchanIntentType
import com.example.core.SinchanParsedCommand
import com.example.core.SinchanQueryEngine
import com.example.core.SmartDashboardSnapshot
import com.example.core.SyncStatus
import com.example.core.UdhaarAckMethod
import com.example.core.UdhaarAckStatus
import com.example.core.UdhaarDisputeStatus
import com.example.core.UdhaarItemSnapshot
import com.example.core.UdhaarReconciledSummary
import com.example.core.UpiPaymentEngine
import com.example.core.VerifiedUdhaarEngine
import com.example.core.buildDetailedBusinessAnalytics
import com.example.core.buildGroundedAiContextSummary
import com.example.core.buildSmartDashboardSnapshot
import com.example.core.roundTwo
import com.example.data.BackupRestorePreview
import com.example.data.Bill
import com.example.data.CartItem
import com.example.data.DashboardPreferencesStore
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.example.data.PaymentAuditOrigin
import com.example.data.PendingSyncMutationEntity
import com.example.data.CustomerIntelPreferencesStore
import com.example.data.InventoryIntelPreferencesStore
import com.example.data.SinchanInsightHistoryStore
import com.example.data.UpiPaymentAuditRecord
import com.example.data.UpiPaymentSnapshot
import com.example.data.UpiPaymentStore
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.DiscountCoupon
import com.example.data.DukanRepository
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.LoyaltyEvent
import com.example.data.OrderListItem
import com.example.data.OrderListSnapshot
import com.example.data.OrderListStore
import com.example.data.PoLineParsed
import com.example.data.Product
import com.example.data.syncOrderListWithInventory
import com.example.data.PurchaseOrder
import com.example.data.RefundRecord
import com.example.data.ReminderLog
import com.example.data.ReorderSuggestion
import com.example.data.RetailOpsSnapshot
import com.example.data.RetailOpsStore
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.SmartMediaRepository
import com.example.data.SplitPaymentRecord
import com.example.data.StaffMember
import com.example.data.StockBatch
import com.example.data.StockMovement
import com.example.data.StockMovementType
import com.example.data.Supplier
import com.example.data.SupplierPayment
import com.example.data.UdhaarDisputeEntity
import com.example.data.UiState
import com.example.data.VerifiedUdhaarRecordEntity
import com.example.data.decodeBillLine
import com.example.data.decodePoLine
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.ceil

private const val TAG = "DukanVM"
private const val STOP_TIMEOUT_MS = 5000L

data class BusinessAnalytics(
    val todaySales: Double = 0.0,
    val todayGrossProfit: Double = 0.0,
    val todayExpenses: Double = 0.0,
    val todayNetProfit: Double = 0.0,
    val weekSales: Double = 0.0,
    val monthSales: Double = 0.0,
    val grossProfit: Double = 0.0,
    val totalExpenses: Double = 0.0,
    val netProfit: Double = 0.0,
    val totalUdhaar: Double = 0.0,
    val totalSupplierDue: Double = 0.0,
    val stockValuation: Double = 0.0,
    val bestSellers: List<Pair<String, Double>> = emptyList(),
    val slowMovers: List<Product> = emptyList(),
    val last7DaysSales: List<Pair<String, Double>> = emptyList(),
    val reorderSuggestions: List<ReorderSuggestion> = emptyList(),
    val lowStockCount: Int = 0,
    val expiringSoonCount: Int = 0,
    val activeBillCount: Int = 0
)

class DukanViewModel(
    val repository: DukanRepository,
    val currentUserId: String
) : ViewModel() {

    private fun <T> Flow<T>.toUiStateFlow(label: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Error observing $label", root)
                emit(UiState.Error(root.localizedMessage ?: "Failed to load $label"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val productsState: StateFlow<UiState<List<Product>>> =
        repository.observeProducts(currentUserId).toUiStateFlow("products")
    val billsState: StateFlow<UiState<List<Bill>>> =
        repository.observeBills(currentUserId).toUiStateFlow("bills")
    val customersState: StateFlow<UiState<List<Customer>>> =
        repository.observeCustomers(currentUserId).toUiStateFlow("customers")
    val ledgerState: StateFlow<UiState<List<LedgerEntry>>> =
        repository.observeLedger(currentUserId).toUiStateFlow("ledger")
    val suppliersState: StateFlow<UiState<List<Supplier>>> =
        repository.observeSuppliers(currentUserId).toUiStateFlow("suppliers")
    val purchaseOrdersState: StateFlow<UiState<List<PurchaseOrder>>> =
        repository.observePurchaseOrders(currentUserId).toUiStateFlow("purchase orders")
    val expensesState: StateFlow<UiState<List<Expense>>> =
        repository.observeExpenses(currentUserId).toUiStateFlow("expenses")
    val staffState: StateFlow<UiState<List<StaffMember>>> =
        repository.observeStaff(currentUserId).toUiStateFlow("staff")
    val settingsState: StateFlow<UiState<ShopSettings?>> =
        repository.observeSettings(currentUserId).toUiStateFlow("settings")
    val reminderLogsState: StateFlow<UiState<List<ReminderLog>>> =
        repository.observeReminderLogs(currentUserId).toUiStateFlow("reminder history")

    private val _cart = MutableStateFlow<List<CartItem>>(emptyList())
    val cart: StateFlow<List<CartItem>> = _cart.asStateFlow()

    private val _selectedCustomer = MutableStateFlow<Customer?>(null)
    val selectedCustomer: StateFlow<Customer?> = _selectedCustomer.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _lastCreatedBill = MutableStateFlow<Bill?>(null)
    val lastCreatedBill: StateFlow<Bill?> = _lastCreatedBill.asStateFlow()

    private val _isCheckingOut = MutableStateFlow(false)
    val isCheckingOut: StateFlow<Boolean> = _isCheckingOut.asStateFlow()

    private val inFlightReturnBillIds = mutableSetOf<String>()

    private var orderListStore: OrderListStore? = null
    private var orderListSyncJob: Job? = null
    private val _orderList = MutableStateFlow(OrderListSnapshot())
    val orderList: StateFlow<OrderListSnapshot> = _orderList.asStateFlow()

    private var retailOpsStore: RetailOpsStore? = null
    private var customerMigrationJob: Job? = null
    private val _retailOps = MutableStateFlow(RetailOpsSnapshot())
    val retailOps: StateFlow<RetailOpsSnapshot> = _retailOps.asStateFlow()

    private var upiPaymentStore: UpiPaymentStore? = null
    private var upiListenerJob: Job? = null
    private var upiBillMatchJob: Job? = null
    private val _upiOps = MutableStateFlow(UpiPaymentSnapshot())
    val upiOps: StateFlow<UpiPaymentSnapshot> = _upiOps.asStateFlow()
    private val confirmingPaymentKeys = mutableSetOf<String>()
    private val confirmingSinchanKeys = mutableSetOf<String>()

    private val _activeWhatsAppOrderId = MutableStateFlow<String?>(null)
    val activeWhatsAppOrderId: StateFlow<String?> = _activeWhatsAppOrderId.asStateFlow()

    private var offlineCoordinator: OfflineMutationCoordinator? = null
    private var syncSummaryJob: Job? = null
    private var syncTargetIdsJob: Job? = null
    private val _offlineSyncSummary = MutableStateFlow(OfflineSyncSummary())
    val offlineSyncSummary: StateFlow<OfflineSyncSummary> = _offlineSyncSummary.asStateFlow()

    private val _pendingSyncTargetIds = MutableStateFlow<Set<String>>(emptySet())
    val pendingSyncTargetIds: StateFlow<Set<String>> = _pendingSyncTargetIds.asStateFlow()

    private var smartMediaRepo: SmartMediaRepository? = null
    private var currentUserEmail: String = ""
    private var udhaarObserveJob: Job? = null
    private var disputeObserveJob: Job? = null
    private val _verifiedUdhaarRecords = MutableStateFlow<List<VerifiedUdhaarRecordEntity>>(emptyList())
    val verifiedUdhaarRecords: StateFlow<List<VerifiedUdhaarRecordEntity>> = _verifiedUdhaarRecords.asStateFlow()
    private val _udhaarDisputes = MutableStateFlow<List<UdhaarDisputeEntity>>(emptyList())
    val udhaarDisputes: StateFlow<List<UdhaarDisputeEntity>> = _udhaarDisputes.asStateFlow()

    private var dashboardPreferencesStore: DashboardPreferencesStore? = null
    private val _dashboardPreferences = MutableStateFlow(DashboardPreferences())
    val dashboardPreferences: StateFlow<DashboardPreferences> = _dashboardPreferences.asStateFlow()

    private val _isDashboardOffline = MutableStateFlow(false)

    fun attachSmartMediaRepository(repo: SmartMediaRepository, userEmail: String = "") {
        currentUserEmail = userEmail.trim()
        if (smartMediaRepo === repo && udhaarObserveJob?.isActive == true && disputeObserveJob?.isActive == true) {
            return
        }
        smartMediaRepo = repo
        udhaarObserveJob?.cancel()
        udhaarObserveJob = viewModelScope.launch {
            repo.observeVerifiedUdhaar(currentUserId).collect { list ->
                _verifiedUdhaarRecords.value = list
            }
        }
        disputeObserveJob?.cancel()
        disputeObserveJob = viewModelScope.launch {
            repo.observeDisputes(currentUserId).collect { list ->
                _udhaarDisputes.value = list
            }
        }
    }

    fun resolveSignatureFile(relativePath: String): java.io.File? =
        smartMediaRepo?.resolvePhotoFile(relativePath)

    fun attachDashboardPreferencesStore(store: DashboardPreferencesStore) {
        if (dashboardPreferencesStore === store) return
        dashboardPreferencesStore = store
        _dashboardPreferences.value = store.load()
    }

    fun setDashboardOfflineStatus(isOffline: Boolean) {
        if (_isDashboardOffline.value != isOffline) {
            _isDashboardOffline.value = isOffline
        }
    }

    private fun updateDashboardPreferences(transform: (DashboardPreferences) -> DashboardPreferences) {
        val next = transform(_dashboardPreferences.value).normalized()
        _dashboardPreferences.value = dashboardPreferencesStore?.save(next) ?: next
    }

    fun setDashboardDateRange(range: DashboardDateRange) {
        updateDashboardPreferences { it.copy(preferredDateRange = range) }
    }

    fun toggleDashboardSectionVisibility(section: DashboardSectionId) {
        if (!section.isOptional) return
        updateDashboardPreferences { cur ->
            val hidden = cur.hiddenSections.toMutableSet()
            if (section in hidden) hidden.remove(section) else hidden.add(section)
            cur.copy(hiddenSections = hidden)
        }
    }

    fun moveDashboardSection(section: DashboardSectionId, directionDelta: Int) {
        updateDashboardPreferences { cur ->
            val order = cur.normalized().sectionOrder.toMutableList()
            val idx = order.indexOf(section)
            val targetIdx = (idx + directionDelta).coerceIn(0, order.lastIndex)
            if (idx >= 0 && targetIdx != idx) {
                order.removeAt(idx)
                order.add(targetIdx, section)
            }
            cur.copy(sectionOrder = order)
        }
    }

    fun toggleDashboardQuickAction(action: DashboardQuickActionId) {
        updateDashboardPreferences { cur ->
            val list = cur.selectedQuickActions.toMutableList()
            if (action in list) {
                if (list.size <= 1) return@updateDashboardPreferences cur
                list.remove(action)
            } else {
                list.add(action)
            }
            cur.copy(selectedQuickActions = list)
        }
    }

    fun resetDashboardPreferences() {
        _dashboardPreferences.value = dashboardPreferencesStore?.resetToDefaults() ?: DashboardPreferences()
        _messages.tryEmit("Dashboard layout restored to default.")
    }

    private var sinchanInsightHistoryStore: SinchanInsightHistoryStore? = null
    private val _sinchanBiChat = MutableStateFlow<List<BiChatMessage>>(emptyList())
    private val _sinchanBiInsights = MutableStateFlow<List<BiInsight>>(emptyList())
    private val _sinchanBiTtsEnabled = MutableStateFlow(false)
    private val _sinchanBiDateRange = MutableStateFlow(BiDateRange.TODAY)

    fun attachSinchanInsightHistoryStore(store: SinchanInsightHistoryStore) {
        if (sinchanInsightHistoryStore === store) return
        sinchanInsightHistoryStore = store
        val loaded = store.load()
        _sinchanBiChat.value = loaded.chatMessages
        _sinchanBiInsights.value = loaded.insightHistory
        _sinchanBiTtsEnabled.value = loaded.ttsEnabled
    }

    fun setSinchanBiDateRange(range: BiDateRange) {
        _sinchanBiDateRange.value = range
    }

    fun setSinchanBiTtsEnabled(enabled: Boolean) {
        _sinchanBiTtsEnabled.value = enabled
        sinchanInsightHistoryStore?.setTtsEnabled(enabled)
    }

    fun dismissBiInsight(fingerprint: String) {
        val updated = sinchanInsightHistoryStore?.updateInsightStatus(fingerprint, BiInsightStatus.DISMISSED)
            ?: _sinchanBiInsights.value.map {
                if (it.fingerprint == fingerprint) it.copy(status = BiInsightStatus.DISMISSED) else it
            }
        _sinchanBiInsights.value = updated
    }

    fun reviewBiInsight(fingerprint: String) {
        val updated = sinchanInsightHistoryStore?.updateInsightStatus(fingerprint, BiInsightStatus.REVIEWED)
            ?: _sinchanBiInsights.value.map {
                if (it.fingerprint == fingerprint) it.copy(status = BiInsightStatus.REVIEWED) else it
            }
        _sinchanBiInsights.value = updated
    }

    fun clearSinchanBiChat() {
        _sinchanBiChat.value = sinchanInsightHistoryStore?.clearChat() ?: emptyList()
    }

    fun askSinchanBi(rawQuery: String) {
        val clean = rawQuery.trim()
        if (clean.isBlank()) return
        viewModelScope.launch(Dispatchers.Default) {
            val ctx = buildCurrentBiContext(dashOverride = smartDashboardSnapshot.value)
            val report = BusinessAnalysisEngine.analyze(ctx)
            val userMsg = BiChatMessage(
                id = "usr_${UUID.randomUUID().toString().take(8)}",
                isUser = true,
                text = clean,
                language = BiLanguage.HINGLISH,
                timestampMillis = ctx.nowMs
            )
            val botMsg = SinchanQueryEngine.answer(
                rawQuery = clean,
                ctx = ctx,
                report = report,
                defaultRange = _sinchanBiDateRange.value
            )
            val newList = sinchanInsightHistoryStore?.appendMessages(listOf(userMsg, botMsg))
                ?: (_sinchanBiChat.value + listOf(userMsg, botMsg))
            _sinchanBiChat.value = newList
        }
    }

    private fun buildCurrentBiContext(dashOverride: SmartDashboardSnapshot? = null): com.example.core.BiBusinessContext {
        val loading = productsState.value is UiState.Loading || billsState.value is UiState.Loading
        val errorMsg = listOfNotNull(
            (productsState.value as? UiState.Error)?.message,
            (billsState.value as? UiState.Error)?.message,
            (customersState.value as? UiState.Error)?.message,
            (expensesState.value as? UiState.Error)?.message
        ).firstOrNull()
        val custRangePair = _customerIntelCustomRange.value
        return BusinessDataProvider.buildContext(
            products = (productsState.value as? UiState.Success)?.data.orEmpty(),
            bills = (billsState.value as? UiState.Success)?.data.orEmpty(),
            customers = (customersState.value as? UiState.Success)?.data.orEmpty(),
            ledger = (ledgerState.value as? UiState.Success)?.data.orEmpty(),
            suppliers = (suppliersState.value as? UiState.Success)?.data.orEmpty(),
            purchaseOrders = (purchaseOrdersState.value as? UiState.Success)?.data.orEmpty(),
            expenses = (expensesState.value as? UiState.Success)?.data.orEmpty(),
            retailOps = _retailOps.value,
            upiOps = _upiOps.value,
            syncSummary = _offlineSyncSummary.value,
            existingDashboardSnapshot = dashOverride,
            inventoryIntelPrefs = _inventoryIntelPrefs.value,
            customerIntelPrefs = _customerIntelPrefs.value,
            customerIntelDateRange = _customerIntelDateRange.value,
            customerIntelCustomStartIso = custRangePair.first,
            customerIntelCustomEndIso = custRangePair.second,
            isOffline = _isDashboardOffline.value,
            isLoading = loading,
            errorMessage = errorMsg,
            verifiedUdhaarRecords = _verifiedUdhaarRecords.value,
            udhaarDisputes = _udhaarDisputes.value
        )
    }

    suspend fun executeSinchanBiConfirmedAction(preview: BiActionPreview): Result<String> {
        return when (preview.kind) {
            BiActionPreviewKind.DRAFT_REORDER_PO -> {
                if (preview.poLines.isEmpty()) {
                    Result.failure(IllegalArgumentException("No reorder items in preview."))
                } else {
                    createPurchaseOrder(
                        supplierId = preview.supplierId.ifBlank { "general_supplier" },
                        supplierName = preview.supplierName.ifBlank { "Primary Supplier" },
                        lines = preview.poLines,
                        paidAmount = 0.0,
                        invoiceRef = "SINCHAN-REORDER",
                        notes = "[SINCHAN_BI_CONFIRMED] Draft reorder PO for ${preview.poLines.size} low/out-of-stock item(s)"
                    )
                    Result.success("Confirmed draft PO queued for ${preview.poLines.size} item(s). Check Khata > Suppliers.")
                }
            }

            BiActionPreviewKind.ADD_STOCK -> {
                val product = (productsState.value as? UiState.Success)?.data
                    ?.firstOrNull { it.id == preview.productId }
                    ?: return Result.failure(IllegalArgumentException("${preview.productName} is no longer in inventory."))
                val parsed = SinchanParsedCommand(
                    rawTranscript = "add ${preview.qty} ${preview.productName}",
                    cleanedTranscript = "add ${preview.qty} ${preview.productName}",
                    wakePhraseDetected = false,
                    intent = SinchanIntentType.ADD_STOCK,
                    resolvedProduct = product,
                    qty = preview.qty,
                    commandFingerprint = "bi_${preview.id}"
                )
                executeSinchanConfirmedCommand(parsed).map { it.second }
            }
        }
    }

    private var inventoryIntelPrefsStore: InventoryIntelPreferencesStore? = null
    private val _inventoryIntelPrefs = MutableStateFlow(InventoryIntelPreferences())
    val inventoryIntelPrefs: StateFlow<InventoryIntelPreferences> = _inventoryIntelPrefs.asStateFlow()

    fun attachInventoryIntelPreferencesStore(store: InventoryIntelPreferencesStore) {
        if (inventoryIntelPrefsStore === store) return
        inventoryIntelPrefsStore = store
        _inventoryIntelPrefs.value = store.load()
    }

    fun updateInventoryIntelPreferences(leadTimeDays: Int, reviewPeriodDays: Int) {
        val next = InventoryIntelPreferences(leadTimeDays, reviewPeriodDays).normalized()
        _inventoryIntelPrefs.value = inventoryIntelPrefsStore?.save(next) ?: next
    }

    private var customerIntelPrefsStore: CustomerIntelPreferencesStore? = null
    private val _customerIntelPrefs = MutableStateFlow(CustomerIntelPreferences())
    val customerIntelPrefs: StateFlow<CustomerIntelPreferences> = _customerIntelPrefs.asStateFlow()

    private val _customerIntelDateRange = MutableStateFlow(CustomerIntelDateRange.LAST_30D)
    val customerIntelDateRange: StateFlow<CustomerIntelDateRange> = _customerIntelDateRange.asStateFlow()

    private val _customerIntelCustomRange = MutableStateFlow("" to "")
    val customerIntelCustomRange: StateFlow<Pair<String, String>> = _customerIntelCustomRange.asStateFlow()

    fun attachCustomerIntelPreferencesStore(store: CustomerIntelPreferencesStore) {
        if (customerIntelPrefsStore === store) return
        customerIntelPrefsStore = store
        _customerIntelPrefs.value = store.load()
    }

    fun updateCustomerIntelPreferences(prefs: CustomerIntelPreferences) {
        val next = prefs.normalized()
        _customerIntelPrefs.value = customerIntelPrefsStore?.save(next) ?: next
    }

    fun setCustomerIntelDateRange(
        range: CustomerIntelDateRange,
        customStartIso: String = _customerIntelCustomRange.value.first,
        customEndIso: String = _customerIntelCustomRange.value.second
    ) {
        _customerIntelDateRange.value = range
        if (range == CustomerIntelDateRange.CUSTOM) {
            _customerIntelCustomRange.value = customStartIso to customEndIso
        }
    }

    fun attachOfflineMutationCoordinator(coordinator: OfflineMutationCoordinator) {
        if (offlineCoordinator === coordinator && syncSummaryJob?.isActive == true) return
        offlineCoordinator = coordinator
        syncSummaryJob?.cancel()
        syncSummaryJob = viewModelScope.launch {
            coordinator.summary.collect { _offlineSyncSummary.value = it }
        }
        syncTargetIdsJob?.cancel()
        syncTargetIdsJob = viewModelScope.launch {
            coordinator.pendingTargetIds.collect { _pendingSyncTargetIds.value = it }
        }
        viewModelScope.launch {
            coordinator.refreshSummaryFromDb()
            coordinator.syncPending(forceRetryAll = false)
        }
    }

    fun syncPendingNow() {
        viewModelScope.launch {
            val coord = offlineCoordinator ?: return@launch
            val synced = coord.syncPending(forceRetryAll = true)
            val s = _offlineSyncSummary.value
            when {
                synced > 0 && !s.hasPendingWork -> _messages.tryEmit("All pending offline changes synced to cloud.")
                synced > 0 -> _messages.tryEmit("Synced $synced pending change(s).")
                !s.hasPendingWork -> _messages.tryEmit("All shop records are already synced.")
                else -> _messages.tryEmit("Offline or sync pending (${s.pendingCount + s.failedCount} remaining). Check connection.")
            }
        }
    }

    fun promoteLocalSyncStatus(idempotencyKey: String) {
        if (idempotencyKey.isBlank()) return
        if (_retailOps.value.customerTransactions.any { it.idempotencyKey == idempotencyKey && it.syncStatus != SyncStatus.SYNCED }) {
            commitRetailOps { cur ->
                cur.copy(
                    customerTransactions = cur.customerTransactions.map { tx ->
                        if (tx.idempotencyKey == idempotencyKey) {
                            // Never mark bankVerified=true merely because cloud sync succeeded
                            tx.copy(syncStatus = SyncStatus.SYNCED)
                        } else tx
                    }
                )
            }
        }
        if (_upiOps.value.auditHistory.any { it.idempotencyKey == idempotencyKey && it.syncStatus != SyncStatus.SYNCED }) {
            commitUpiOps { cur ->
                cur.copy(
                    auditHistory = cur.auditHistory.map { a ->
                        if (a.idempotencyKey == idempotencyKey) {
                            a.copy(syncStatus = SyncStatus.SYNCED)
                        } else a
                    }
                )
            }
        }
        if (_retailOps.value.loyaltyEvents.any { it.idempotencyKey == idempotencyKey && it.syncStatus != SyncStatus.SYNCED }) {
            markLoyaltyEventsSynced(setOf(idempotencyKey))
        }
        val matchedAck = _verifiedUdhaarRecords.value.filter { it.idempotencyKey == idempotencyKey && it.syncStatus != SyncStatus.SYNCED }
        val matchedDisputes = _udhaarDisputes.value.filter { it.idempotencyKey == idempotencyKey && it.syncStatus != SyncStatus.SYNCED }
        if (matchedAck.isNotEmpty() || matchedDisputes.isNotEmpty()) {
            val repo = smartMediaRepo
            if (repo != null) {
                viewModelScope.launch {
                    matchedAck.forEach { repo.markVerifiedUdhaarSynced(it.ackId, SyncStatus.SYNCED) }
                    matchedDisputes.forEach { repo.markDisputeSynced(it.disputeId) }
                }
            }
        }
    }

    suspend fun getPendingSyncMutationsSnapshot(): List<PendingSyncMutationEntity> {
        return offlineCoordinator?.getPendingMutationsSnapshot().orEmpty()
    }

    private fun buildAsyncSyncHandler(idempotencyKey: String): (Boolean, String?) -> Unit = { ok, err ->
        val coord = offlineCoordinator
        if (coord != null) {
            viewModelScope.launch {
                if (ok) coord.markSynced(idempotencyKey)
                else coord.markRetryableFailure(idempotencyKey, err ?: "Sync error")
            }
        }
    }

    private suspend fun settleDispatchOutcome(idempotencyKey: String, outcome: RemoteDispatchOutcome) {
        val coord = offlineCoordinator ?: return
        if (outcome.syncedToServer) {
            coord.markSynced(idempotencyKey)
        } else if (outcome.dispatchedToCache) {
            coord.markDispatchedPending(idempotencyKey)
        }
    }

    fun attachUpiPaymentStore(store: UpiPaymentStore) {
        if (upiPaymentStore === store && upiListenerJob?.isActive == true) return
        upiPaymentStore = store
        store.markActiveUser()
        _upiOps.value = store.load()

        upiListenerJob?.cancel()
        upiListenerJob = viewModelScope.launch {
            DukanUpiNotificationListener.detectedEvents.collect {
                val refreshed = store.load()
                _upiOps.value = refreshed
                reconcilePendingDetectionsWithBills()
                val latestAmt = refreshed.detectedPayments.firstOrNull()?.amount ?: 0.0
                if (latestAmt > 0.0) {
                    _messages.tryEmit("Google Pay alert detected: ${com.example.core.formatInr(latestAmt, true)} — review to confirm")
                }
            }
        }

        upiBillMatchJob?.cancel()
        upiBillMatchJob = viewModelScope.launch {
            billsState.collect { bState ->
                if (bState is UiState.Success) {
                    reconcilePendingDetectionsWithBills()
                }
            }
        }
    }

    private fun commitUpiOps(transform: (UpiPaymentSnapshot) -> UpiPaymentSnapshot) {
        val next = transform(_upiOps.value)
        _upiOps.value = next
        upiPaymentStore?.save(next)
    }

    private fun reconcilePendingDetectionsWithBills() {
        val bills = (billsState.value as? UiState.Success)?.data ?: return
        val current = _upiOps.value
        var changed = false
        val updated = current.detectedPayments.map { event ->
            if (event.status == DetectedPaymentStatus.CONFIRMED || event.status == DetectedPaymentStatus.DISMISSED) {
                event
            } else {
                val match = UpiPaymentEngine.matchPendingBills(event.amount, bills)
                val nextStatus = when (match.matchType) {
                    BillMatchType.SINGLE_EXACT, BillMatchType.MULTIPLE_EXACT -> DetectedPaymentStatus.PENDING_REVIEW
                    BillMatchType.UNMATCHED -> DetectedPaymentStatus.UNMATCHED
                }
                val single = if (match.matchType == BillMatchType.SINGLE_EXACT) match.exactCandidates.firstOrNull() else null
                val nextEvent = event.copy(
                    status = nextStatus,
                    matchedBillId = single?.id.orEmpty(),
                    matchedBillNumber = single?.billNumber.orEmpty(),
                    matchedCustomerId = single?.customerId.orEmpty()
                )
                if (nextEvent != event) {
                    changed = true
                    nextEvent
                } else event
            }
        }
        if (changed) {
            commitUpiOps { it.copy(detectedPayments = updated) }
        }
    }

    fun saveUpiSettings(payeeName: String, upiId: String) {
        val check = UpiPaymentEngine.validateUpiId(upiId)
        if (!check.isValid) {
            _messages.tryEmit(check.errorMessage)
            return
        }
        commitUpiOps { cur ->
            cur.copy(
                settings = cur.settings.copy(
                    payeeName = payeeName.trim().ifBlank { "My Dukan" },
                    upiId = upiId.trim()
                )
            )
        }
        _messages.tryEmit("UPI ID saved locally on this device")
    }

    fun setUpiDetectionEnabled(enabled: Boolean, privacyAcknowledged: Boolean) {
        commitUpiOps { cur ->
            cur.copy(
                settings = cur.settings.copy(
                    detectionEnabled = enabled,
                    privacyAcknowledged = privacyAcknowledged
                )
            )
        }
        _messages.tryEmit(if (enabled) "Google Pay alert detection enabled" else "Google Pay alert detection paused")
    }

    fun dismissDetectedPayment(eventId: String) {
        commitUpiOps { cur ->
            cur.copy(
                detectedPayments = cur.detectedPayments.map { d ->
                    if (d.id == eventId && d.status != DetectedPaymentStatus.CONFIRMED) {
                        d.copy(status = DetectedPaymentStatus.DISMISSED)
                    } else d
                }
            )
        }
        _messages.tryEmit("Payment alert dismissed")
    }

    /**
     * Confirms a payment against a pending bill (from either manual "Paisa Mila" or a reviewed
     * Google Pay notification). Prevents double-tap/duplicate confirmations and keeps bill,
     * Customer Khata ledger, and local audit history strictly consistent.
     */
    fun confirmPaymentForBill(
        bill: Bill,
        amountReceived: Double,
        paymentMethod: String,
        paymentReference: String = "",
        senderName: String = "",
        notificationSource: String = "",
        detectedEventId: String = "",
        fingerprint: String = "",
        origin: PaymentAuditOrigin = PaymentAuditOrigin.MANUAL_PAISA_MILA,
        note: String = "",
        clientAttemptKey: String = ""
    ) {
        val safeAmt = roundTwo(amountReceived.coerceAtMost(bill.dueAmount.coerceAtLeast(0.0)))
        if (safeAmt <= 0.009) {
            _messages.tryEmit("Received amount must be greater than ₹0.")
            return
        }
        if (amountReceived > bill.dueAmount + 0.01) {
            _messages.tryEmit("Amount exceeds pending due (${com.example.core.formatInr(bill.dueAmount, true)}). Please review manually.")
            return
        }
        if (bill.status == "RETURNED" || bill.status == "EXCHANGED") {
            _messages.tryEmit("Cannot record payment on returned or exchanged bill.")
            return
        }

        val lockKey = detectedEventId.ifBlank { "manual:${bill.id}:${safeAmt}" }
        synchronized(confirmingPaymentKeys) {
            if (lockKey in confirmingPaymentKeys) {
                _messages.tryEmit("Payment confirmation already in progress…")
                return
            }
            if (detectedEventId.isNotBlank()) {
                val existing = _upiOps.value.detectedPayments.firstOrNull { it.id == detectedEventId }
                if (existing?.status == DetectedPaymentStatus.CONFIRMED) {
                    _messages.tryEmit("This payment notification was already confirmed.")
                    return
                }
            }
            confirmingPaymentKeys.add(lockKey)
        }

        val customer = (customersState.value as? UiState.Success)?.data.orEmpty()
            .firstOrNull { it.id == bill.customerId && bill.customerId.isNotBlank() }
        val cleanRef = paymentReference.trim()
        val auditNote = listOf(
            note.trim(),
            if (origin == PaymentAuditOrigin.NOTIFICATION_ASSISTED) "GPay-assisted" else "Paisa Mila",
            if (cleanRef.isNotBlank()) "Ref: $cleanRef" else ""
        ).filter { it.isNotBlank() }.joinToString(" | ")
        val txTimestamp = detectedEventId.takeIf { it.isNotBlank() }?.let { id ->
            _upiOps.value.detectedPayments.firstOrNull { it.id == id }?.postTimeMillis
        }?.takeIf { it > 0L } ?: System.currentTimeMillis()
        val confirmedAt = System.currentTimeMillis()
        val remainingDue = roundTwo((bill.dueAmount - safeAmt).coerceAtLeast(0.0))

        val attemptKey = clientAttemptKey.ifBlank { UUID.randomUUID().toString().replace("-", "").take(16) }
        val idempotencyKey = IdempotencyKeys.forBillPayment(bill.id, detectedEventId, attemptKey)
        val preallocatedLedgerId = if (customer != null && customer.id.isNotBlank()) {
            IdempotencyKeys.deterministicDocId("led", idempotencyKey)
        } else ""

        viewModelScope.launch {
            try {
                // 1. Enforce idempotency BEFORE mutating any local or remote state
                val reserved = offlineCoordinator?.tryReserveMutation(
                    PendingSyncMutationEntity(
                        idempotencyKey = idempotencyKey,
                        userId = currentUserId,
                        operationType = MutationOpType.RECORD_BILL_PAYMENT,
                        targetEntityType = "BILL",
                        targetEntityId = bill.id,
                        secondaryEntityIdsJson = if (preallocatedLedgerId.isNotBlank()) {
                            OfflineMutationPayloadCodec.encodeStringList(listOf(preallocatedLedgerId))
                        } else "",
                        payloadJson = OfflineMutationPayloadCodec.encodeRecordBillPayment(
                            ledgerId = preallocatedLedgerId,
                            bill = bill,
                            customer = customer,
                            amountReceived = safeAmt,
                            paymentMethod = paymentMethod,
                            note = auditNote
                        ),
                        syncStatus = SyncStatus.LOCAL_QUEUED,
                        bankVerified = false
                    )
                ) ?: true
                if (!reserved) {
                    _messages.tryEmit("Duplicate payment confirmation prevented.")
                    return@launch
                }

                // 2. Persist local audit & Khata records synchronously BEFORE attempting remote sync
                val audit = UpiPaymentAuditRecord(
                    billId = bill.id,
                    billNumber = bill.billNumber,
                    customerId = bill.customerId,
                    customerName = bill.customerName,
                    amountReceived = safeAmt,
                    paymentMethod = paymentMethod.uppercase(),
                    senderName = senderName.trim(),
                    notificationSource = notificationSource.trim(),
                    paymentReference = cleanRef,
                    transactionTimestampMillis = txTimestamp,
                    confirmationTimestampMillis = confirmedAt,
                    origin = origin,
                    remainingOutstandingAfter = remainingDue,
                    fingerprint = fingerprint,
                    note = auditNote,
                    idempotencyKey = idempotencyKey,
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
                commitUpiOps { cur ->
                    val nextDetected = if (detectedEventId.isNotBlank()) {
                        cur.detectedPayments.map { d ->
                            if (d.id == detectedEventId) {
                                d.copy(
                                    status = DetectedPaymentStatus.CONFIRMED,
                                    matchedBillId = bill.id,
                                    matchedBillNumber = bill.billNumber,
                                    matchedCustomerId = bill.customerId,
                                    allocatedAmount = safeAmt,
                                    confirmationTimestampMillis = confirmedAt,
                                    note = auditNote
                                )
                            } else d
                        }
                    } else cur.detectedPayments
                    cur.copy(
                        detectedPayments = nextDetected,
                        auditHistory = listOf(audit) + cur.auditHistory
                    )
                }

                if (bill.customerId.isNotBlank() && preallocatedLedgerId.isNotBlank()) {
                    val srcKey = "ledger:$preallocatedLedgerId"
                    val isUpi = paymentMethod.equals("UPI", ignoreCase = true)
                    val tx = CustomerTransactionRecord(
                        id = "tx_led_$preallocatedLedgerId",
                        sourceKey = srcKey,
                        customerId = bill.customerId,
                        customerName = bill.customerName,
                        billId = bill.id,
                        billNumber = bill.billNumber,
                        txType = "PAYMENT",
                        timestampMillis = confirmedAt,
                        totalAmount = safeAmt,
                        paymentMethod = if (isUpi) "UPI" else "CASH",
                        cashAmount = if (!isUpi) safeAmt else 0.0,
                        upiAmount = if (isUpi) safeAmt else 0.0,
                        paidAmount = safeAmt,
                        paymentStatus = if (remainingDue <= 0.01) "PAID" else "PARTIAL",
                        paymentReference = cleanRef,
                        note = auditNote,
                        idempotencyKey = idempotencyKey,
                        syncStatus = SyncStatus.LOCAL_QUEUED,
                        bankVerified = false
                    )
                    commitRetailOps { cur ->
                        if (cur.customerTransactions.any { it.sourceKey == srcKey }) cur
                        else cur.copy(customerTransactions = listOf(tx) + cur.customerTransactions)
                    }
                }

                // 3. Dispatch to Firestore offline cache / server asynchronously
                val remLabel = if (remainingDue <= 0.01) "Fully settled" else "Remaining due ${com.example.core.formatInr(remainingDue, true)}"
                repository.recordBillPaymentWithSync(
                    uid = currentUserId,
                    bill = bill,
                    customer = customer,
                    amountReceived = safeAmt,
                    paymentMethod = paymentMethod,
                    note = auditNote,
                    ledgerIdOverride = preallocatedLedgerId,
                    onLaterResolved = buildAsyncSyncHandler(idempotencyKey)
                ).onSuccess { (_, _, outcome) ->
                    settleDispatchOutcome(idempotencyKey, outcome)
                    val statusSuffix = if (outcome.syncedToServer) "Synced" else "Saved offline • sync pending"
                    _messages.tryEmit("Confirmed ${com.example.core.formatInr(safeAmt, true)} on ${bill.billNumber} • $remLabel ($statusSuffix, not bank-verified)")
                }.onFailure { err ->
                    offlineCoordinator?.markRetryableFailure(idempotencyKey, err.localizedMessage ?: "Sync error")
                    _messages.tryEmit("Confirmed locally on ${bill.billNumber} • $remLabel (sync retry queued, not bank-verified)")
                }
            } finally {
                synchronized(confirmingPaymentKeys) {
                    confirmingPaymentKeys.remove(lockKey)
                }
            }
        }
    }

    fun attachRetailOpsStore(store: RetailOpsStore) {
        if (retailOpsStore === store && customerMigrationJob?.isActive == true) return
        retailOpsStore = store
        _retailOps.value = store.load()
        customerMigrationJob?.cancel()
        customerMigrationJob = viewModelScope.launch {
            combine(customersState, billsState, ledgerState) { cState, bState, lState ->
                if (cState is UiState.Success && bState is UiState.Success && lState is UiState.Success) {
                    Triple(cState.data, bState.data, lState.data)
                } else null
            }.collect { triple ->
                val (customers, bills, ledger) = triple ?: return@collect
                val cur = _retailOps.value
                val migrated = CustomerKhataEngine.migrateLegacyCustomerTransactions(
                    existing = cur.customerTransactions,
                    customers = customers,
                    bills = bills,
                    ledger = ledger,
                    splitPayments = cur.splitPayments,
                    refunds = cur.refundRecords
                )
                if (migrated.size != cur.customerTransactions.size ||
                    cur.customerLedgerMigratedVersion < CUSTOMER_LEDGER_MIGRATION_VERSION
                ) {
                    commitRetailOps { latest ->
                        val mergedLatest = CustomerKhataEngine.migrateLegacyCustomerTransactions(
                            existing = latest.customerTransactions,
                            customers = customers,
                            bills = bills,
                            ledger = ledger,
                            splitPayments = latest.splitPayments,
                            refunds = latest.refundRecords
                        )
                        latest.copy(
                            customerTransactions = mergedLatest,
                            customerLedgerMigratedVersion = CUSTOMER_LEDGER_MIGRATION_VERSION
                        )
                    }
                }
            }
        }
    }

    private fun commitRetailOps(transform: (RetailOpsSnapshot) -> RetailOpsSnapshot) {
        val next = transform(_retailOps.value)
        _retailOps.value = next
        retailOpsStore?.save(next)
    }

    fun attachOrderListStore(store: OrderListStore) {
        if (orderListStore === store && orderListSyncJob?.isActive == true) return
        orderListStore = store
        _orderList.value = store.load()
        orderListSyncJob?.cancel()
        orderListSyncJob = viewModelScope.launch {
            combine(productsState, suppliersState) { pState, sState ->
                val products = (pState as? UiState.Success)?.data
                val suppliers = (sState as? UiState.Success)?.data.orEmpty()
                products to suppliers
            }.collect { (products, suppliers) ->
                if (products != null) {
                    val synced = syncOrderListWithInventory(_orderList.value, products, suppliers)
                    if (synced != _orderList.value) {
                        commitOrderList(synced)
                    }
                }
            }
        }
    }

    private fun commitOrderList(next: OrderListSnapshot) {
        _orderList.value = next
        orderListStore?.save(next)
    }

    fun updateOrderQty(itemId: String, newQty: Double) {
        val safeQty = roundTwo(newQty.coerceAtLeast(0.0))
        val next = _orderList.value.copy(
            items = _orderList.value.items.map { item ->
                if (item.id == itemId) item.copy(orderQty = safeQty) else item
            }
        )
        commitOrderList(next)
    }

    fun setMaintainQty(productId: String, targetMaintainQty: Double, currentStock: Double) {
        if (productId.isBlank()) return
        val safeTarget = roundTwo(targetMaintainQty.coerceAtLeast(0.0))
        val nextMaintain = _orderList.value.maintainQtyByProductId.toMutableMap()
        if (safeTarget > 0.0) {
            nextMaintain[productId] = safeTarget
        } else {
            nextMaintain.remove(productId)
        }
        val nextItems = _orderList.value.items.map { item ->
            if (item.productId == productId && safeTarget > 0.0) {
                item.copy(orderQty = roundTwo((safeTarget - currentStock).coerceAtLeast(0.0)))
            } else item
        }
        commitOrderList(
            _orderList.value.copy(
                items = nextItems,
                maintainQtyByProductId = nextMaintain
            )
        )
        _messages.tryEmit(if (safeTarget > 0.0) "Maintain level set to $safeTarget" else "Maintain level cleared")
    }

    fun removeOrderItem(itemId: String) {
        val target = _orderList.value.items.firstOrNull { it.id == itemId } ?: return
        val nextDismissed = _orderList.value.dismissedProductIds.toMutableSet()
        if (!target.isManual && target.productId.isNotBlank()) {
            nextDismissed.add(target.productId)
        }
        val next = _orderList.value.copy(
            items = _orderList.value.items.filterNot { it.id == itemId },
            dismissedProductIds = nextDismissed
        )
        commitOrderList(next)
        val msg = if (!target.isManual) {
            "Removed ${target.name} — won't re-add until restocked"
        } else {
            "Removed ${target.name}"
        }
        _messages.tryEmit(msg)
    }

    fun addManualOrderItem(
        name: String,
        unit: String,
        qty: Double,
        productId: String = "",
        currentStock: Double = 0.0,
        minStock: Double = 5.0,
        supplierId: String = "",
        supplierName: String = "",
        supplierPhone: String = ""
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        val safeQty = roundTwo(qty.coerceAtLeast(0.0))
        val current = _orderList.value
        val existingIdx = current.items.indexOfFirst {
            (productId.isNotBlank() && it.productId == productId) ||
                (it.productId.isBlank() && it.name.equals(cleanName, ignoreCase = true) &&
                    it.supplierName.equals(supplierName.trim(), ignoreCase = true))
        }
        val nextDismissed = current.dismissedProductIds.toMutableSet()
        if (productId.isNotBlank()) nextDismissed.remove(productId)

        val nextItems = current.items.toMutableList()
        if (existingIdx >= 0) {
            val old = nextItems[existingIdx]
            nextItems[existingIdx] = old.copy(
                orderQty = safeQty,
                supplierId = supplierId.ifBlank { old.supplierId },
                supplierName = supplierName.trim().ifBlank { old.supplierName },
                supplierPhone = supplierPhone.trim().ifBlank { old.supplierPhone }
            )
            _messages.tryEmit("Updated ${old.name} in Order List")
        } else {
            nextItems.add(
                OrderListItem(
                    productId = productId,
                    name = cleanName,
                    unit = unit.trim().ifEmpty { "pcs" },
                    currentStock = currentStock,
                    minStock = minStock,
                    orderQty = safeQty,
                    supplierId = supplierId,
                    supplierName = supplierName.trim(),
                    supplierPhone = supplierPhone.trim(),
                    isManual = productId.isBlank()
                )
            )
            _messages.tryEmit("Added $cleanName to Order List")
        }
        commitOrderList(current.copy(items = nextItems, dismissedProductIds = nextDismissed))
    }

    fun assignSupplierToOrderItem(
        item: OrderListItem,
        existingSupplier: Supplier?,
        newSupplierName: String,
        newSupplierPhone: String
    ) {
        viewModelScope.launch {
            var resolvedId = existingSupplier?.id.orEmpty()
            val resolvedName = existingSupplier?.name ?: newSupplierName.trim()
            val resolvedPhone = existingSupplier?.phone ?: newSupplierPhone.trim()
            if (resolvedName.isBlank()) return@launch

            var supKeyToSettle = ""
            var supOutcome: RemoteDispatchOutcome? = null

            if (existingSupplier == null && newSupplierName.isNotBlank()) {
                val sup = Supplier(name = resolvedName, phone = resolvedPhone)
                val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
                val supKey = IdempotencyKeys.forEntityCreate("sup", attempt)
                resolvedId = IdempotencyKeys.deterministicDocId("sup", supKey)
                val reservedSup = offlineCoordinator?.tryReserveMutation(
                    PendingSyncMutationEntity(
                        idempotencyKey = supKey,
                        userId = currentUserId,
                        operationType = MutationOpType.SAVE_SUPPLIER,
                        targetEntityType = "SUPPLIER",
                        targetEntityId = resolvedId,
                        payloadJson = OfflineMutationPayloadCodec.encodeSupplier(sup).toString(),
                        syncStatus = SyncStatus.LOCAL_QUEUED,
                        bankVerified = false
                    )
                ) ?: true
                if (reservedSup) {
                    supKeyToSettle = supKey
                    repository.saveSupplierWithSync(
                        uid = currentUserId,
                        supplier = sup,
                        docIdOverride = resolvedId,
                        onLaterResolved = buildAsyncSyncHandler(supKey)
                    ).onSuccess { (_, outcome) ->
                        supOutcome = outcome
                    }.onFailure { err ->
                        offlineCoordinator?.markRetryableFailure(supKey, err.localizedMessage ?: "Sync error")
                    }
                }
            }

            val nextItems = _orderList.value.items.map {
                if (it.id == item.id) {
                    it.copy(
                        supplierId = resolvedId,
                        supplierName = resolvedName,
                        supplierPhone = resolvedPhone
                    )
                } else it
            }
            commitOrderList(_orderList.value.copy(items = nextItems))
            val resolvedSupOutcome = supOutcome
            if (supKeyToSettle.isNotBlank() && resolvedSupOutcome != null) {
                settleDispatchOutcome(supKeyToSettle, resolvedSupOutcome)
            }

            // Also link this supplier onto the live inventory Product so future drops auto-group
            if (item.productId.isNotBlank()) {
                val prod = (productsState.value as? UiState.Success)?.data
                    ?.firstOrNull { it.id == item.productId }
                if (prod != null) {
                    val updatedProd = prod.copy(supplierId = resolvedId, supplierName = resolvedName)
                    val pAttempt = UUID.randomUUID().toString().replace("-", "").take(16)
                    val pKey = IdempotencyKeys.forEntityCreate("prodlink_${prod.id}", pAttempt)
                    val reservedProd = offlineCoordinator?.tryReserveMutation(
                        PendingSyncMutationEntity(
                            idempotencyKey = pKey,
                            userId = currentUserId,
                            operationType = MutationOpType.SAVE_PRODUCT,
                            targetEntityType = "PRODUCT",
                            targetEntityId = prod.id,
                            payloadJson = OfflineMutationPayloadCodec.encodeProduct(updatedProd).toString(),
                            syncStatus = SyncStatus.LOCAL_QUEUED,
                            bankVerified = false
                        )
                    ) ?: true
                    if (reservedProd) {
                        repository.saveProductWithSync(
                            uid = currentUserId,
                            product = updatedProd,
                            onLaterResolved = buildAsyncSyncHandler(pKey)
                        ).onSuccess { (_, outcome) ->
                            settleDispatchOutcome(pKey, outcome)
                        }.onFailure { err ->
                            offlineCoordinator?.markRetryableFailure(pKey, err.localizedMessage ?: "Sync error")
                        }
                    }
                }
            }
            _messages.tryEmit("Assigned $resolvedName to ${item.name}")
        }
    }

    fun saveProductWithSupplier(product: Product, newSupplierName: String, newSupplierPhone: String) {
        if (newSupplierName.isBlank()) {
            saveProduct(product)
            return
        }
        viewModelScope.launch {
            val cleanName = newSupplierName.trim()
            val cleanPhone = newSupplierPhone.trim()
            val existingSup = (suppliersState.value as? UiState.Success)?.data
                ?.firstOrNull { it.name.trim().equals(cleanName, ignoreCase = true) }

            val supId: String
            var supKeyToSettle = ""
            var supOutcome: RemoteDispatchOutcome? = null

            if (existingSup != null) {
                supId = existingSup.id
                if (cleanPhone.isNotBlank() && existingSup.phone != cleanPhone) {
                    val updSup = existingSup.copy(phone = cleanPhone)
                    val sAttempt = UUID.randomUUID().toString().replace("-", "").take(16)
                    val sKey = IdempotencyKeys.forEntityCreate("supupd_${existingSup.id}", sAttempt)
                    if (offlineCoordinator?.tryReserveMutation(
                            PendingSyncMutationEntity(
                                idempotencyKey = sKey,
                                userId = currentUserId,
                                operationType = MutationOpType.SAVE_SUPPLIER,
                                targetEntityType = "SUPPLIER",
                                targetEntityId = existingSup.id,
                                payloadJson = OfflineMutationPayloadCodec.encodeSupplier(updSup).toString(),
                                syncStatus = SyncStatus.LOCAL_QUEUED,
                                bankVerified = false
                            )
                        ) ?: true
                    ) {
                        supKeyToSettle = sKey
                        repository.saveSupplierWithSync(
                            uid = currentUserId,
                            supplier = updSup,
                            onLaterResolved = buildAsyncSyncHandler(sKey)
                        ).onSuccess { (_, outcome) -> supOutcome = outcome }
                            .onFailure { offlineCoordinator?.markRetryableFailure(sKey, it.localizedMessage ?: "Sync error") }
                    }
                }
            } else {
                val newSup = Supplier(name = cleanName, phone = cleanPhone)
                val sAttempt = UUID.randomUUID().toString().replace("-", "").take(16)
                val sKey = IdempotencyKeys.forEntityCreate("sup", sAttempt)
                supId = IdempotencyKeys.deterministicDocId("sup", sKey)
                if (offlineCoordinator?.tryReserveMutation(
                        PendingSyncMutationEntity(
                            idempotencyKey = sKey,
                            userId = currentUserId,
                            operationType = MutationOpType.SAVE_SUPPLIER,
                            targetEntityType = "SUPPLIER",
                            targetEntityId = supId,
                            payloadJson = OfflineMutationPayloadCodec.encodeSupplier(newSup).toString(),
                            syncStatus = SyncStatus.LOCAL_QUEUED,
                            bankVerified = false
                        )
                    ) ?: true
                ) {
                    supKeyToSettle = sKey
                    repository.saveSupplierWithSync(
                        uid = currentUserId,
                        supplier = newSup,
                        docIdOverride = supId,
                        onLaterResolved = buildAsyncSyncHandler(sKey)
                    ).onSuccess { (_, outcome) -> supOutcome = outcome }
                        .onFailure { offlineCoordinator?.markRetryableFailure(sKey, it.localizedMessage ?: "Sync error") }
                }
            }
            val resolvedSupOutcome = supOutcome
            if (supKeyToSettle.isNotBlank() && resolvedSupOutcome != null) {
                settleDispatchOutcome(supKeyToSettle, resolvedSupOutcome)
            }

            val savedProduct = product.copy(supplierId = supId, supplierName = cleanName)
            val pAttempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val pKey = if (product.id.isBlank()) {
                IdempotencyKeys.forEntityCreate("prod", pAttempt)
            } else {
                IdempotencyKeys.forEntityCreate("produpd_${product.id}", pAttempt)
            }
            val prodId = product.id.ifBlank { IdempotencyKeys.deterministicDocId("prod", pKey) }

            val reservedProd = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = pKey,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_PRODUCT,
                    targetEntityType = "PRODUCT",
                    targetEntityId = prodId,
                    payloadJson = OfflineMutationPayloadCodec.encodeProduct(savedProduct).toString(),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reservedProd) {
                _messages.tryEmit("Duplicate product save prevented.")
                return@launch
            }

            // Commit opening batch & movement locally BEFORE dispatching remote write
            if (product.id.isBlank() && savedProduct.stockQty > 0.0) {
                val batch = StockBatch(
                    productId = prodId,
                    batchNo = savedProduct.batchNo.ifBlank { "OPENING" },
                    expiryDate = savedProduct.expiryDate,
                    qtyRemaining = roundTwo(savedProduct.stockQty),
                    purchasePrice = savedProduct.purchasePrice,
                    supplierName = cleanName
                )
                val mov = StockMovement(
                    productId = prodId,
                    productName = savedProduct.name,
                    type = StockMovementType.PURCHASE,
                    qtyDelta = roundTwo(savedProduct.stockQty),
                    previousStock = 0.0,
                    newStock = roundTwo(savedProduct.stockQty),
                    batchNo = batch.batchNo,
                    reason = "Opening stock"
                )
                commitRetailOps { cur ->
                    cur.copy(
                        stockBatches = listOf(batch) + cur.stockBatches,
                        stockMovements = listOf(mov) + cur.stockMovements
                    )
                }
            }

            repository.saveProductWithSync(
                uid = currentUserId,
                product = savedProduct,
                docIdOverride = prodId,
                onLaterResolved = buildAsyncSyncHandler(pKey)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(pKey, outcome)
                val suffix = if (outcome.syncedToServer) "" else " (saved offline • sync pending)"
                _messages.tryEmit(
                    if (product.id.isBlank()) "Product & supplier saved$suffix" else "Product updated$suffix"
                )
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(pKey, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to save product")
            }
        }
    }

    val detailedAnalytics: StateFlow<DetailedBusinessAnalytics> = combine(
        productsState, billsState, customersState, ledgerState, suppliersState, purchaseOrdersState, expensesState, retailOps
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val products = (values[0] as? UiState.Success<List<Product>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val bills = (values[1] as? UiState.Success<List<Bill>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val customers = (values[2] as? UiState.Success<List<Customer>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val ledger = (values[3] as? UiState.Success<List<LedgerEntry>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val suppliers = (values[4] as? UiState.Success<List<Supplier>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val pos = (values[5] as? UiState.Success<List<PurchaseOrder>>)?.data.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val expenses = (values[6] as? UiState.Success<List<Expense>>)?.data.orEmpty()
        val ops = values[7] as RetailOpsSnapshot
        buildDetailedBusinessAnalytics(
            products = products,
            allBills = bills,
            customers = customers,
            ledger = ledger,
            suppliers = suppliers,
            purchaseOrders = pos,
            expenses = expenses,
            batches = ops.stockBatches,
            refunds = ops.refundRecords,
            supplierPayments = ops.supplierPayments,
            splitPayments = ops.splitPayments
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DetailedBusinessAnalytics())

    private data class DashboardStreamBatchA(
        val products: UiState<List<Product>>,
        val bills: UiState<List<Bill>>,
        val customers: UiState<List<Customer>>,
        val ledger: UiState<List<LedgerEntry>>
    )

    private data class DashboardStreamBatchB(
        val suppliers: UiState<List<Supplier>>,
        val purchaseOrders: UiState<List<PurchaseOrder>>,
        val expenses: UiState<List<Expense>>
    )

    private data class DashboardPrefsAndNetwork(
        val prefs: DashboardPreferences,
        val isOffline: Boolean
    )

    private val dashboardBatchA = combine(
        productsState, billsState, customersState, ledgerState
    ) { p, b, c, l -> DashboardStreamBatchA(p, b, c, l) }

    private val dashboardBatchB = combine(
        suppliersState, purchaseOrdersState, expensesState
    ) { s, po, e -> DashboardStreamBatchB(s, po, e) }

    private val dashboardPrefsAndNet = combine(
        dashboardPreferences, _isDashboardOffline
    ) { p, o -> DashboardPrefsAndNetwork(p, o) }

    val smartDashboardSnapshot: StateFlow<SmartDashboardSnapshot> = combine(
        dashboardBatchA,
        dashboardBatchB,
        retailOps,
        upiOps,
        combine(offlineSyncSummary, dashboardPrefsAndNet) { s, pn -> s to pn }
    ) { batchA, batchB, ops, upi, syncAndPrefs ->
        val (syncSummary, prefsNet) = syncAndPrefs
        val loading = batchA.products is UiState.Loading || batchA.bills is UiState.Loading
        val errorMsg = listOfNotNull(
            (batchA.products as? UiState.Error)?.message,
            (batchA.bills as? UiState.Error)?.message,
            (batchA.customers as? UiState.Error)?.message,
            (batchB.expenses as? UiState.Error)?.message
        ).firstOrNull()

        buildSmartDashboardSnapshot(
            products = (batchA.products as? UiState.Success)?.data.orEmpty(),
            bills = (batchA.bills as? UiState.Success)?.data.orEmpty(),
            customers = (batchA.customers as? UiState.Success)?.data.orEmpty(),
            ledger = (batchA.ledger as? UiState.Success)?.data.orEmpty(),
            suppliers = (batchB.suppliers as? UiState.Success)?.data.orEmpty(),
            purchaseOrders = (batchB.purchaseOrders as? UiState.Success)?.data.orEmpty(),
            expenses = (batchB.expenses as? UiState.Success)?.data.orEmpty(),
            batches = ops.stockBatches,
            refunds = ops.refundRecords,
            supplierPayments = ops.supplierPayments,
            splitPayments = ops.splitPayments,
            staffShifts = ops.staffShifts,
            detectedUpiPayments = upi.detectedPayments,
            syncSummary = syncSummary,
            selectedRange = prefsNet.prefs.preferredDateRange,
            isLoading = loading,
            isOffline = prefsNet.isOffline,
            errorMessage = errorMsg
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            SmartDashboardSnapshot(isLoading = true)
        )

    private data class InvIntelInputs(
        val batchA: DashboardStreamBatchA,
        val batchB: DashboardStreamBatchB,
        val ops: RetailOpsSnapshot
    )

    private val invIntelStreamInputs = combine(
        dashboardBatchA, dashboardBatchB, retailOps
    ) { a, b, o -> InvIntelInputs(a, b, o) }

    val inventoryIntelligenceReport: StateFlow<InventoryIntelligenceReport> = combine(
        invIntelStreamInputs,
        offlineSyncSummary,
        _inventoryIntelPrefs,
        _isDashboardOffline
    ) { inputs, sync, prefs, isOff ->
        InventoryDemandEngine.analyze(
            products = (inputs.batchA.products as? UiState.Success)?.data.orEmpty(),
            bills = (inputs.batchA.bills as? UiState.Success)?.data.orEmpty(),
            suppliers = (inputs.batchB.suppliers as? UiState.Success)?.data.orEmpty(),
            purchaseOrders = (inputs.batchB.purchaseOrders as? UiState.Success)?.data.orEmpty(),
            retailOps = inputs.ops,
            syncSummary = sync,
            prefs = prefs,
            isOffline = isOff
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            InventoryIntelligenceReport()
        )

    private data class CustIntelFilter(
        val prefs: CustomerIntelPreferences,
        val range: CustomerIntelDateRange,
        val custom: Pair<String, String>,
        val isOffline: Boolean
    )

    private val custIntelFilterFlow = combine(
        _customerIntelPrefs,
        _customerIntelDateRange,
        _customerIntelCustomRange,
        _isDashboardOffline
    ) { p, r, c, off -> CustIntelFilter(p, r, c, off) }

    val customerIntelligenceReport: StateFlow<CustomerIntelligenceReport> = combine(
        invIntelStreamInputs,
        offlineSyncSummary,
        custIntelFilterFlow
    ) { inputs, sync, filter ->
        CustomerIntelligenceEngine.analyze(
            customers = (inputs.batchA.customers as? UiState.Success)?.data.orEmpty(),
            bills = (inputs.batchA.bills as? UiState.Success)?.data.orEmpty(),
            products = (inputs.batchA.products as? UiState.Success)?.data.orEmpty(),
            ledger = (inputs.batchA.ledger as? UiState.Success)?.data.orEmpty(),
            retailOps = inputs.ops,
            syncSummary = sync,
            prefs = filter.prefs,
            dateRange = filter.range,
            customStartIso = filter.custom.first,
            customEndIso = filter.custom.second,
            isOffline = filter.isOffline
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            CustomerIntelligenceReport()
        )

    private data class BiUiControls(
        val chat: List<BiChatMessage>,
        val insights: List<BiInsight>,
        val ttsEnabled: Boolean,
        val dateRange: BiDateRange
    )

    private val biUiControls = combine(
        _sinchanBiChat,
        _sinchanBiInsights,
        _sinchanBiTtsEnabled,
        _sinchanBiDateRange
    ) { chat, ins, tts, range -> BiUiControls(chat, ins, tts, range) }

    private val biIntelSettingsFlow = combine(
        _inventoryIntelPrefs,
        _customerIntelPrefs,
        _customerIntelDateRange,
        _customerIntelCustomRange
    ) { invP, custP, custR, custCustom ->
        listOf(invP, custP, custR, custCustom)
    }

    private val biUdhaarSignalFlow = combine(
        _verifiedUdhaarRecords,
        _udhaarDisputes
    ) { records, disputes -> records to disputes }

    val verifiedUdhaarSummaries: StateFlow<List<UdhaarReconciledSummary>> = combine(
        _verifiedUdhaarRecords,
        _udhaarDisputes,
        dashboardBatchA,
        retailOps
    ) { records, disputes, batchA, ops ->
        val bills = (batchA.bills as? UiState.Success)?.data.orEmpty()
        val customers = (batchA.customers as? UiState.Success)?.data.orEmpty()
        val ledger = (batchA.ledger as? UiState.Success)?.data.orEmpty()
        VerifiedUdhaarEngine.latestRecordsByBill(records).map { rec ->
            VerifiedUdhaarEngine.reconcileSummary(
                record = rec,
                allRecords = records,
                bills = bills,
                customers = customers,
                refunds = ops.refundRecords,
                disputes = disputes,
                ledger = ledger,
                customerTransactions = ops.customerTransactions
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val sinchanBiState: StateFlow<SinchanBiUiState> = combine(
        smartDashboardSnapshot,
        biUiControls,
        biIntelSettingsFlow,
        biUdhaarSignalFlow
    ) { dash, controls, _, _ ->
        val ctx = buildCurrentBiContext(dashOverride = dash)
        val report = BusinessAnalysisEngine.analyze(ctx)
        val mergedInsights = if (ctx.isLoading) {
            controls.insights
        } else {
            sinchanInsightHistoryStore?.mergeProactiveInsights(report.generatedInsights)
                ?: report.generatedInsights
        }
        val activeCnt = mergedInsights.count { it.status == BiInsightStatus.ACTIVE }
        SinchanBiUiState(
            isLoading = ctx.isLoading,
            isOffline = ctx.isOffline,
            errorMessage = ctx.errorMessage,
            freshnessLabel = ctx.freshnessLabel,
            businessDateIso = report.businessDateIso,
            report = report,
            chatMessages = controls.chat,
            insights = mergedInsights,
            activeInsightCount = activeCnt,
            selectedDateRange = controls.dateRange,
            ttsEnabled = controls.ttsEnabled,
            suggestedQuestions = SinchanQueryEngine.suggestedQuestions(),
            pendingSyncCount = ctx.syncSummary.pendingCount,
            failedSyncCount = ctx.syncSummary.failedCount
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            SinchanBiUiState(
                isLoading = true,
                suggestedQuestions = SinchanQueryEngine.suggestedQuestions()
            )
        )

    val analytics: StateFlow<BusinessAnalytics> = combine(
        productsState, billsState, customersState, suppliersState, expensesState
    ) { pState, bState, cState, sState, eState ->
        val products = (pState as? UiState.Success)?.data.orEmpty()
        val bills = (bState as? UiState.Success)?.data.orEmpty().filter {
            !com.example.core.isExcludedBillStatus(it.status)
        }
        val customers = (cState as? UiState.Success)?.data.orEmpty()
        val suppliers = (sState as? UiState.Success)?.data.orEmpty()
        val expenses = (eState as? UiState.Success)?.data.orEmpty()
        computeAnalytics(products, bills, customers, suppliers, expenses)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), BusinessAnalytics())

    private fun computeAnalytics(
        products: List<Product>,
        bills: List<Bill>,
        customers: List<Customer>,
        suppliers: List<Supplier>,
        expenses: List<Expense>
    ): BusinessAnalytics {
        val nowMs = System.currentTimeMillis()
        val startOfToday = com.example.core.istStartOfDayMillis(nowMs)
        val weekAgo = startOfToday - 6L * 86_400_000L
        val monthAgo = startOfToday - 29L * 86_400_000L

        var todaySales = 0.0
        var todayGrossProfit = 0.0
        var weekSales = 0.0
        var monthSales = 0.0
        var grossProfit = 0.0
        val soldQtyByProduct = mutableMapOf<String, Double>()
        val soldRevenueByName = mutableMapOf<String, Double>()

        val dayBuckets = (6 downTo 0).map { offset ->
            val dayStart = startOfToday - offset.toLong() * 86_400_000L
            val label = com.example.core.istDayOfWeekShort(dayStart)
            Triple(dayStart, dayStart + 86_400_000L, label)
        }
        val dayTotals = MutableList(7) { 0.0 }

        bills.forEach { bill ->
            val t = (bill.createdAt ?: Timestamp.now()).toDate().time
            if (t >= startOfToday) {
                todaySales += bill.totalAmount
                todayGrossProfit += bill.grossProfit
            }
            if (t >= weekAgo) weekSales += bill.totalAmount
            if (t >= monthAgo) monthSales += bill.totalAmount
            grossProfit += bill.grossProfit
            dayBuckets.forEachIndexed { idx, (start, end, _) ->
                if (t in start until end) dayTotals[idx] += bill.totalAmount
            }
            bill.itemsSummary.forEach { raw ->
                val line = decodeBillLine(raw) ?: return@forEach
                soldQtyByProduct[line.productId] = (soldQtyByProduct[line.productId] ?: 0.0) + line.qty
                soldRevenueByName[line.name] = (soldRevenueByName[line.name] ?: 0.0) + (line.qty * line.price)
            }
        }

        val todayExpenses = expenses.filter {
            (it.createdAt ?: Timestamp.now()).toDate().time >= startOfToday
        }.sumOf { it.amount }
        val totalExpenses = expenses.sumOf { it.amount }
        val stockValuation = products.sumOf { it.stockQty * it.purchasePrice }
        val lowStock = products.filter { it.stockQty <= it.minStock }
        val reorderSuggestions = lowStock.map { prod ->
            val sold30 = soldQtyByProduct[prod.id] ?: 0.0
            val avgDaily = (sold30 / 30.0).coerceAtLeast(0.0)
            val targetCover = maxOf(prod.minStock * 2.0, avgDaily * 14.0, 10.0)
            val suggested = ceil((targetCover - prod.stockQty).coerceAtLeast(prod.minStock.coerceAtLeast(5.0)))
            val daysLeft = if (avgDaily > 0.01) (prod.stockQty / avgDaily).toInt() else 0
            ReorderSuggestion(
                product = prod,
                avgDailySales = roundTwo(avgDaily),
                suggestedQty = suggested,
                estimatedCost = roundTwo(suggested * prod.purchasePrice),
                daysLeftEstimate = daysLeft
            )
        }.sortedBy { it.daysLeftEstimate }

        val slowMovers = products
            .filter { (soldQtyByProduct[it.id] ?: 0.0) <= 0.5 && it.stockQty > 0 }
            .sortedByDescending { it.stockQty * it.purchasePrice }
            .take(6)

        val todayIso = com.example.core.istDateIso(nowMs)
        val thirtyDaysAheadIso = com.example.core.istDateIso(nowMs + 30L * 86_400_000L)
        val expiringSoonCount = products.count {
            it.expiryDate.length >= 10 && it.expiryDate.take(10) in todayIso..thirtyDaysAheadIso && it.stockQty > 0
        }

        return BusinessAnalytics(
            todaySales = roundTwo(todaySales),
            todayGrossProfit = roundTwo(todayGrossProfit),
            todayExpenses = roundTwo(todayExpenses),
            todayNetProfit = roundTwo(todayGrossProfit - todayExpenses),
            weekSales = roundTwo(weekSales),
            monthSales = roundTwo(monthSales),
            grossProfit = roundTwo(grossProfit),
            totalExpenses = roundTwo(totalExpenses),
            netProfit = roundTwo(grossProfit - totalExpenses),
            totalUdhaar = roundTwo(customers.sumOf { it.udhaarBalance }),
            totalSupplierDue = roundTwo(suppliers.sumOf { it.outstandingBalance }),
            stockValuation = roundTwo(stockValuation),
            bestSellers = soldRevenueByName.entries.sortedByDescending { it.value }.take(5).map { it.key to roundTwo(it.value) },
            slowMovers = slowMovers,
            last7DaysSales = dayBuckets.mapIndexed { idx, (_, _, label) -> label to roundTwo(dayTotals[idx]) },
            reorderSuggestions = reorderSuggestions,
            lowStockCount = lowStock.size,
            expiringSoonCount = expiringSoonCount,
            activeBillCount = bills.size
        )
    }

    fun selectCustomer(customer: Customer?) {
        _selectedCustomer.value = customer
    }

    fun addToCart(product: Product, qty: Double = 1.0) {
        val current = _cart.value.toMutableList()
        val idx = current.indexOfFirst { it.product.id == product.id }
        if (idx >= 0) {
            current[idx] = current[idx].copy(qty = roundTwo(current[idx].qty + qty))
        } else {
            current.add(CartItem(product, roundTwo(qty)))
        }
        _cart.value = current
    }

    fun setCartQty(productId: String, qty: Double) {
        if (qty <= 0.0) {
            _cart.value = _cart.value.filterNot { it.product.id == productId }
        } else {
            _cart.value = _cart.value.map {
                if (it.product.id == productId) it.copy(qty = roundTwo(qty)) else it
            }
        }
    }

    fun setCartPrice(productId: String, newSellingPrice: Double) {
        val safePrice = roundTwo(newSellingPrice.coerceAtLeast(0.0))
        _cart.value = _cart.value.map {
            if (it.product.id == productId) it.copy(customSellingPrice = safePrice) else it
        }
    }

    fun clearCart() {
        _cart.value = emptyList()
        _selectedCustomer.value = null
        _activeWhatsAppOrderId.value = null
    }

    private fun nextInvoiceSequence(bills: List<Bill>): Int {
        val maxParsedSuffix = bills.mapNotNull { b ->
            Regex("""^INV-(\d+)$""", RegexOption.IGNORE_CASE)
                .matchEntire(b.billNumber.trim())
                ?.groupValues?.getOrNull(1)
                ?.toIntOrNull()
        }.maxOrNull() ?: 1000
        return maxOf(bills.size, (maxParsedSuffix - 1000).coerceAtLeast(0)) + 1
    }

    fun clearLastBill() {
        _lastCreatedBill.value = null
    }

    fun checkout(
        paymentMode: String,
        discountAmount: Double,
        paidAmount: Double,
        notes: String,
        dueDays: Int = 7,
        splitCash: Double = 0.0,
        splitUpi: Double = 0.0,
        couponCode: String = "",
        couponDiscount: Double = 0.0,
        pointsRedeemed: Int = 0,
        paymentReference: String = "",
        partialPaidMode: String = "CASH",
        clientAttemptKey: String = ""
    ) {
        viewModelScope.launch {
            executeCheckoutInternal(
                paymentMode = paymentMode,
                discountAmount = discountAmount,
                paidAmount = paidAmount,
                notes = notes,
                dueDays = dueDays,
                splitCash = splitCash,
                splitUpi = splitUpi,
                couponCode = couponCode,
                couponDiscount = couponDiscount,
                pointsRedeemed = pointsRedeemed,
                paymentReference = paymentReference,
                partialPaidMode = partialPaidMode,
                clientAttemptKey = clientAttemptKey,
                suppressLastCreatedBill = false
            )
        }
    }

    private suspend fun executeCheckoutInternal(
        paymentMode: String,
        discountAmount: Double,
        paidAmount: Double,
        notes: String,
        dueDays: Int = 7,
        splitCash: Double = 0.0,
        splitUpi: Double = 0.0,
        couponCode: String = "",
        couponDiscount: Double = 0.0,
        pointsRedeemed: Int = 0,
        paymentReference: String = "",
        partialPaidMode: String = "CASH",
        clientAttemptKey: String = "",
        suppressLastCreatedBill: Boolean = false
    ): Bill? {
        val rawItems = _cart.value
        if (rawItems.isEmpty() || _isCheckingOut.value) return null
        _isCheckingOut.value = true
        try {
            val latestProductsList = (productsState.value as? UiState.Success)?.data
            val latestProductsById = latestProductsList?.associateBy { it.id }.orEmpty()
            if (latestProductsList != null) {
                val missingIds = rawItems.mapNotNull { item ->
                    item.product.id.takeIf { it.isNotBlank() && latestProductsById[it] == null }
                }.toSet()
                if (missingIds.isNotEmpty()) {
                    _cart.value = rawItems.filterNot { it.product.id in missingIds }
                    _messages.tryEmit("Removed deleted item(s) from cart. Please review and try again.")
                    return null
                }
            }
            val items = rawItems.map { item ->
                val fresh = latestProductsById[item.product.id]
                if (fresh != null) item.copy(product = fresh) else item
            }
            val billCount = nextInvoiceSequence((billsState.value as? UiState.Success)?.data.orEmpty())
            val customer = _selectedCustomer.value

            // Run FEFO allocation locally before committing bill
            var workingBatches = _retailOps.value.stockBatches
            val nextBatchByProductId = mutableMapOf<String, Pair<String, String>>()
            val fefoMovements = mutableListOf<StockMovement>()
            var totalFefoCost = 0.0
            items.forEach { cartItem ->
                val alloc = FefoEngine.allocateForSale(workingBatches, cartItem.product, cartItem.qty)
                workingBatches = alloc.updatedBatches
                totalFefoCost += alloc.allocatedCost
                if (cartItem.product.id.isNotBlank()) {
                    nextBatchByProductId[cartItem.product.id] = alloc.nextBatchNo to alloc.nextExpiryDate
                    val nextStock = roundTwo((cartItem.product.stockQty - cartItem.qty).coerceAtLeast(0.0))
                    fefoMovements += StockMovement(
                        productId = cartItem.product.id,
                        productName = cartItem.product.name,
                        type = StockMovementType.SALE,
                        qtyDelta = -roundTwo(cartItem.qty),
                        previousStock = cartItem.product.stockQty,
                        newStock = nextStock,
                        batchNo = alloc.batchSummary.ifBlank { cartItem.product.batchNo },
                        reason = "POS Sale INV-${1000 + billCount}",
                        referenceId = "INV-${1000 + billCount}"
                    )
                }
            }

            val cleanRef = paymentReference.trim()
            val loyaltySettingsSanitized = com.example.core.LoyaltyEngine.sanitizeSettings(_retailOps.value.loyaltySettings)
            val loyaltyDiscount = if (pointsRedeemed > 0) {
                roundTwo(pointsRedeemed * loyaltySettingsSanitized.pointValueInRupees)
            } else 0.0
            val totalDiscount = roundTwo(discountAmount + couponDiscount + loyaltyDiscount)
            val effectiveNote = buildString {
                if (notes.isNotBlank()) append(notes.trim())
                if (paymentMode == "SPLIT") {
                    if (isNotEmpty()) append(" | ")
                    val parts = buildList {
                        if (splitCash > 0.009) add("Cash ₹${splitCash.toInt()}")
                        if (splitUpi > 0.009) add("UPI ₹${splitUpi.toInt()}")
                    }.joinToString(" + ")
                    if (parts.isNotEmpty()) append("Split $parts")
                }
                if (cleanRef.isNotBlank()) {
                    if (isNotEmpty()) append(" | ")
                    append("Ref: $cleanRef")
                }
                if (couponCode.isNotBlank()) {
                    if (isNotEmpty()) append(" | ")
                    append("Coupon $couponCode")
                }
                if (pointsRedeemed > 0) {
                    if (isNotEmpty()) append(" | ")
                    append("Redeemed $pointsRedeemed pts")
                }
            }
            val effectivePaid = if (paymentMode == "SPLIT") roundTwo(splitCash + splitUpi) else paidAmount
            val repoPaymentMode = if (paymentMode == "SPLIT") "PARTIAL" else paymentMode

            val attemptKey = clientAttemptKey.ifBlank { UUID.randomUUID().toString().replace("-", "").take(16) }
            val idempotencyKey = IdempotencyKeys.forBill(attemptKey)
            val preallocatedBillId = IdempotencyKeys.deterministicDocId("bill", idempotencyKey)
            val preallocatedLedgerId = if (customer != null && customer.id.isNotBlank()) {
                IdempotencyKeys.deterministicDocId("led", idempotencyKey)
            } else ""

            val subtotal = roundTwo(items.sumOf { it.effectiveSellingPrice * it.qty })
            val totalCost = if (totalFefoCost > 0.0) roundTwo(totalFefoCost) else roundTwo(items.sumOf { it.product.purchasePrice * it.qty })
            val safeDiscount = roundTwo(totalDiscount.coerceIn(0.0, subtotal))
            val taxableRatio = if (subtotal > 0) (subtotal - safeDiscount) / subtotal else 1.0
            val taxAmount = roundTwo(items.sumOf { (it.effectiveSellingPrice * it.qty * taxableRatio) * (it.product.gstPercent / 100.0) })
            val totalAmount = roundTwo((subtotal - safeDiscount + taxAmount).coerceAtLeast(0.0))
            val grossProfit = roundTwo((subtotal - safeDiscount) - totalCost)
            val fsMode = when (repoPaymentMode.uppercase()) {
                "CASH", "UPI", "CREDIT", "PARTIAL" -> repoPaymentMode.uppercase()
                else -> "PARTIAL"
            }
            val computedPaid = when (fsMode) {
                "CREDIT" -> 0.0
                "PARTIAL" -> roundTwo(effectivePaid.coerceIn(0.0, totalAmount))
                else -> totalAmount
            }
            val computedDue = roundTwo((totalAmount - computedPaid).coerceAtLeast(0.0))
            val billNumber = "INV-${1000 + billCount}"
            val expectedBill = Bill(
                id = preallocatedBillId,
                billNumber = billNumber,
                customerId = customer?.id.orEmpty(),
                customerName = customer?.name ?: "Walk-in",
                paymentMode = fsMode,
                status = if (computedDue > 0.01) "PARTIAL_PAID" else "COMPLETED",
                subtotal = subtotal,
                discount = safeDiscount,
                taxAmount = taxAmount,
                totalAmount = totalAmount,
                paidAmount = computedPaid,
                dueAmount = computedDue,
                totalCost = totalCost,
                grossProfit = grossProfit,
                itemCount = items.sumOf { it.qty.toInt().coerceAtLeast(1) },
                itemsSummary = items.take(100).map { com.example.data.encodeBillLine(it.product, it.qty, it.effectiveSellingPrice) },
                notes = effectiveNote.trim()
            )

            val precomputedLoyaltyUpdates = if (customer != null && customer.id.isNotBlank()) {
                com.example.core.LoyaltyEngine.buildCheckoutEvents(
                    customer = customer,
                    bill = expectedBill,
                    pointsRedeemed = pointsRedeemed,
                    settings = _retailOps.value.loyaltySettings,
                    existingEvents = _retailOps.value.loyaltyEvents,
                    syncStatus = SyncStatus.LOCAL_QUEUED
                )
            } else emptyList()
            val earnedForRepo = precomputedLoyaltyUpdates.firstOrNull { it.type == "EARN" }?.pointsDelta ?: 0

            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = idempotencyKey,
                    userId = currentUserId,
                    operationType = MutationOpType.CREATE_BILL,
                    targetEntityType = "BILL",
                    targetEntityId = preallocatedBillId,
                    secondaryEntityIdsJson = if (preallocatedLedgerId.isNotBlank()) {
                        OfflineMutationPayloadCodec.encodeStringList(listOf(preallocatedLedgerId))
                    } else "",
                    payloadJson = OfflineMutationPayloadCodec.encodeCreateBill(
                        billId = preallocatedBillId,
                        ledgerId = preallocatedLedgerId,
                        cart = items,
                        customer = customer,
                        paymentMode = repoPaymentMode,
                        discountAmount = totalDiscount,
                        paidAmountInput = effectivePaid,
                        notes = effectiveNote,
                        billSequence = billCount,
                        dueDays = dueDays,
                        pointsRedeemed = pointsRedeemed,
                        nextBatchByProductId = nextBatchByProductId,
                        loyaltyPointsEarnedOverride = earnedForRepo,
                        totalCostOverride = totalCost
                    ),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) {
                _messages.tryEmit("Duplicate checkout prevented.")
                return null
            }

            val splitRecord = when (paymentMode) {
                "SPLIT" -> SplitPaymentRecord(
                    billId = expectedBill.id,
                    billNumber = expectedBill.billNumber,
                    customerId = customer?.id.orEmpty(),
                    cashAmount = roundTwo(splitCash),
                    upiAmount = roundTwo(splitUpi),
                    creditAmount = expectedBill.dueAmount,
                    couponCode = couponCode,
                    couponDiscount = couponDiscount,
                    pointsRedeemed = pointsRedeemed,
                    paymentReference = cleanRef
                )
                "PARTIAL" -> SplitPaymentRecord(
                    billId = expectedBill.id,
                    billNumber = expectedBill.billNumber,
                    customerId = customer?.id.orEmpty(),
                    cashAmount = if (!partialPaidMode.equals("UPI", true)) expectedBill.paidAmount else 0.0,
                    upiAmount = if (partialPaidMode.equals("UPI", true)) expectedBill.paidAmount else 0.0,
                    creditAmount = expectedBill.dueAmount,
                    couponCode = couponCode,
                    couponDiscount = couponDiscount,
                    pointsRedeemed = pointsRedeemed,
                    paymentReference = cleanRef
                )
                else -> SplitPaymentRecord(
                    billId = expectedBill.id,
                    billNumber = expectedBill.billNumber,
                    customerId = customer?.id.orEmpty(),
                    cashAmount = if (expectedBill.paymentMode == "CASH") expectedBill.paidAmount else 0.0,
                    upiAmount = if (expectedBill.paymentMode == "UPI") expectedBill.paidAmount else 0.0,
                    creditAmount = expectedBill.dueAmount,
                    couponCode = couponCode,
                    couponDiscount = couponDiscount,
                    pointsRedeemed = pointsRedeemed,
                    paymentReference = cleanRef
                )
            }
            val loyaltyUpdates = precomputedLoyaltyUpdates
            val custTx = if (customer != null && customer.id.isNotBlank()) {
                CustomerKhataEngine.recordFromBill(
                    bill = expectedBill,
                    split = splitRecord,
                    paymentReference = cleanRef,
                    dueDays = dueDays
                ).copy(
                    idempotencyKey = idempotencyKey,
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            } else null

            commitRetailOps { cur ->
                val nextSplits = if (cur.splitPayments.any { it.billId == expectedBill.id && expectedBill.id.isNotBlank() }) {
                    cur.splitPayments
                } else {
                    listOf(splitRecord) + cur.splitPayments
                }
                val nextCustTxs = if (custTx != null && cur.customerTransactions.none {
                        it.sourceKey == custTx.sourceKey ||
                            (custTx.billId.isNotBlank() && it.billId == custTx.billId && it.txType == "PURCHASE")
                    }
                ) {
                    listOf(custTx) + cur.customerTransactions
                } else {
                    cur.customerTransactions
                }
                cur.copy(
                    stockBatches = workingBatches,
                    stockMovements = fefoMovements + cur.stockMovements,
                    splitPayments = nextSplits,
                    loyaltyEvents = loyaltyUpdates + cur.loyaltyEvents,
                    customerTransactions = nextCustTxs
                )
            }

            val pendingWaOrderId = _activeWhatsAppOrderId.value
            val loyaltyIdemKeys = loyaltyUpdates.mapNotNull { it.idempotencyKey.takeIf(String::isNotBlank) }.toSet()
            if (!suppressLastCreatedBill) {
                _lastCreatedBill.value = expectedBill
            }
            if (!pendingWaOrderId.isNullOrBlank()) {
                linkWhatsAppOrderToBill(pendingWaOrderId, expectedBill)
            }
            clearCart()

            viewModelScope.launch {
                repository.createBillWithSync(
                    uid = currentUserId,
                    cart = items,
                    customer = customer,
                    paymentMode = repoPaymentMode,
                    discountAmount = totalDiscount,
                    paidAmountInput = effectivePaid,
                    notes = effectiveNote,
                    billSequence = billCount,
                    dueDays = dueDays,
                    pointsRedeemed = pointsRedeemed,
                    nextBatchByProductId = nextBatchByProductId,
                    billIdOverride = preallocatedBillId,
                    ledgerIdOverride = preallocatedLedgerId,
                    loyaltyPointsEarnedOverride = earnedForRepo,
                    totalCostOverride = totalCost,
                    onLaterResolved = { ok, err ->
                        buildAsyncSyncHandler(idempotencyKey)(ok, err)
                        if (ok && loyaltyIdemKeys.isNotEmpty()) {
                            markLoyaltyEventsSynced(loyaltyIdemKeys)
                        }
                    }
                ).onSuccess { (bill, outcome) ->
                    settleDispatchOutcome(idempotencyKey, outcome)
                    if (outcome.syncedToServer && loyaltyIdemKeys.isNotEmpty()) {
                        markLoyaltyEventsSynced(loyaltyIdemKeys)
                    }
                    val suffix = if (outcome.syncedToServer) "saved!" else "saved offline • sync pending"
                    _messages.tryEmit("Bill ${bill.billNumber} $suffix")
                }.onFailure { err ->
                    offlineCoordinator?.markRetryableFailure(idempotencyKey, err.localizedMessage ?: "Sync error")
                    _messages.tryEmit("Bill ${expectedBill.billNumber} saved locally • sync retry queued")
                }
            }
            return expectedBill
        } finally {
            _isCheckingOut.value = false
        }
    }

    fun saveProduct(product: Product) {
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = if (product.id.isBlank()) {
                IdempotencyKeys.forEntityCreate("prod", attempt)
            } else {
                IdempotencyKeys.forEntityCreate("produpd_${product.id}", attempt)
            }
            val prodId = product.id.ifBlank { IdempotencyKeys.deterministicDocId("prod", key) }
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_PRODUCT,
                    targetEntityType = "PRODUCT",
                    targetEntityId = prodId,
                    payloadJson = OfflineMutationPayloadCodec.encodeProduct(product).toString(),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) {
                _messages.tryEmit("Duplicate product save prevented.")
                return@launch
            }

            if (product.id.isBlank() && product.stockQty > 0.0) {
                val batch = StockBatch(
                    productId = prodId,
                    batchNo = product.batchNo.ifBlank { "OPENING" },
                    expiryDate = product.expiryDate,
                    qtyRemaining = roundTwo(product.stockQty),
                    purchasePrice = product.purchasePrice,
                    supplierName = product.supplierName
                )
                val mov = StockMovement(
                    productId = prodId,
                    productName = product.name,
                    type = StockMovementType.PURCHASE,
                    qtyDelta = roundTwo(product.stockQty),
                    previousStock = 0.0,
                    newStock = roundTwo(product.stockQty),
                    batchNo = batch.batchNo,
                    reason = "Opening stock"
                )
                commitRetailOps { cur ->
                    cur.copy(
                        stockBatches = listOf(batch) + cur.stockBatches,
                        stockMovements = listOf(mov) + cur.stockMovements
                    )
                }
            }

            repository.saveProductWithSync(
                uid = currentUserId,
                product = product,
                docIdOverride = prodId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(key, outcome)
                val suffix = if (outcome.syncedToServer) "" else " (saved offline • sync pending)"
                _messages.tryEmit(if (product.id.isBlank()) "Product added$suffix" else "Product updated$suffix")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to save product")
            }
        }
    }

    fun bulkImportProducts(products: List<Product>) {
        val existing = (productsState.value as? UiState.Success)?.data.orEmpty()
        val filtered = com.example.core.filterDuplicateSafeProducts(products, existing)
        val uniqueItems = filtered.uniqueProductsToInsert
        val skipped = filtered.skippedDuplicates.size
        if (uniqueItems.isEmpty()) {
            _messages.tryEmit(if (skipped > 0) "All $skipped products already exist." else "No products to import.")
            return
        }
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("bulkprod", attempt)
            val docIds = uniqueItems.indices.map { idx ->
                IdempotencyKeys.deterministicDocId("prod", "${key}_$idx")
            }
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.BULK_SAVE_PRODUCTS,
                    targetEntityType = "PRODUCT",
                    targetEntityId = docIds.firstOrNull().orEmpty(),
                    secondaryEntityIdsJson = OfflineMutationPayloadCodec.encodeStringList(docIds),
                    payloadJson = OfflineMutationPayloadCodec.encodeBulkProducts(uniqueItems, docIds),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) {
                _messages.tryEmit("Duplicate bulk import prevented.")
                return@launch
            }
            repository.bulkSaveProductsWithSync(
                uid = currentUserId,
                items = uniqueItems,
                existingProducts = emptyList(),
                docIdsOverride = docIds,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (saved, _, outcome) ->
                settleDispatchOutcome(key, outcome)
                val suffix = if (outcome.syncedToServer) "" else " • sync pending"
                val msg = if (skipped > 0) {
                    "Imported $saved products ($skipped duplicate barcodes skipped)$suffix"
                } else {
                    "Imported $saved products$suffix"
                }
                _messages.tryEmit(msg)
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Bulk import failed")
            }
        }
    }

    fun adjustStock(
        product: Product,
        newStock: Double,
        addDamaged: Double = 0.0,
        addExpired: Double = 0.0,
        reason: String = ""
    ) {
        val prev = product.stockQty
        val safeNew = roundTwo(newStock.coerceAtLeast(0.0))
        val delta = roundTwo(safeNew - prev)
        val movType = when {
            addExpired > 0.0 -> StockMovementType.EXPIRED
            addDamaged > 0.0 -> StockMovementType.DAMAGED
            else -> StockMovementType.MANUAL_ADJUSTMENT
        }
        val cleanReason = reason.ifBlank {
            when (movType) {
                StockMovementType.EXPIRED -> "Marked expired stock"
                StockMovementType.DAMAGED -> "Marked damaged stock"
                else -> "Manual stock correction"
            }
        }
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("adj_${product.id}", attempt)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.ADJUST_STOCK,
                    targetEntityType = "PRODUCT",
                    targetEntityId = product.id,
                    payloadJson = OfflineMutationPayloadCodec.encodeAdjustStock(product, safeNew, addDamaged),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch

            commitRetailOps { cur ->
                val nextExpired = cur.expiredQtyByProductId.toMutableMap()
                if (addExpired > 0.0) {
                    nextExpired[product.id] = roundTwo((nextExpired[product.id] ?: 0.0) + addExpired)
                }
                val updatedBatches = if (delta < 0.0) {
                    FefoEngine.allocateForSale(cur.stockBatches, product, -delta).updatedBatches
                } else if (delta > 0.0) {
                    FefoEngine.restoreForReturn(cur.stockBatches, product, delta, "ADJ")
                } else {
                    cur.stockBatches
                }
                val mov = StockMovement(
                    productId = product.id,
                    productName = product.name,
                    type = movType,
                    qtyDelta = delta,
                    previousStock = prev,
                    newStock = safeNew,
                    batchNo = product.batchNo,
                    reason = cleanReason
                )
                cur.copy(
                    stockBatches = updatedBatches,
                    stockMovements = listOf(mov) + cur.stockMovements,
                    expiredQtyByProductId = nextExpired
                )
            }

            repository.adjustStockWithSync(
                uid = currentUserId,
                product = product,
                newStock = safeNew,
                addDamaged = addDamaged,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { outcome ->
                settleDispatchOutcome(key, outcome)
                val suffix = if (outcome.syncedToServer) "" else " (saved offline • sync pending)"
                _messages.tryEmit("Stock updated for ${product.name}$suffix")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to update stock")
            }
        }
    }

    fun addStockBatch(
        product: Product,
        batchNo: String,
        expiryDate: String,
        qty: Double,
        purchasePrice: Double,
        supplierName: String = ""
    ) {
        if (qty <= 0.0 || product.id.isBlank()) return
        val safeQty = roundTwo(qty)
        val prev = product.stockQty
        val nextStock = roundTwo(prev + safeQty)
        val resolvedBatchNo = batchNo.ifBlank { "LOT-${System.currentTimeMillis() % 10000}" }
        val updated = product.copy(
            stockQty = nextStock,
            purchasePrice = if (purchasePrice > 0.0) roundTwo(purchasePrice) else product.purchasePrice,
            batchNo = product.batchNo.ifBlank { resolvedBatchNo },
            expiryDate = product.expiryDate.ifBlank { expiryDate }
        )
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("batch_${product.id}", attempt)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_PRODUCT,
                    targetEntityType = "PRODUCT",
                    targetEntityId = product.id,
                    payloadJson = OfflineMutationPayloadCodec.encodeProduct(updated).toString(),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch

            val newBatch = StockBatch(
                productId = product.id,
                batchNo = resolvedBatchNo,
                expiryDate = expiryDate,
                qtyRemaining = safeQty,
                purchasePrice = if (purchasePrice > 0.0) roundTwo(purchasePrice) else product.purchasePrice,
                supplierName = supplierName.ifBlank { product.supplierName }
            )
            val mov = StockMovement(
                productId = product.id,
                productName = product.name,
                type = StockMovementType.PURCHASE,
                qtyDelta = safeQty,
                previousStock = prev,
                newStock = nextStock,
                batchNo = newBatch.batchNo,
                reason = "New batch added${if (expiryDate.isNotBlank()) " (Exp: $expiryDate)" else ""}"
            )
            commitRetailOps { cur ->
                cur.copy(
                    stockBatches = listOf(newBatch) + cur.stockBatches,
                    stockMovements = listOf(mov) + cur.stockMovements
                )
            }

            repository.saveProductWithSync(
                uid = currentUserId,
                product = updated,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(key, outcome)
                val suffix = if (outcome.syncedToServer) "" else " • sync pending"
                _messages.tryEmit("Added batch ${newBatch.batchNo} (+$safeQty ${product.unit})$suffix")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to add batch")
            }
        }
    }

    fun toggleOnline(product: Product) {
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("online_${product.id}", attempt)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.TOGGLE_PRODUCT_ONLINE,
                    targetEntityType = "PRODUCT",
                    targetEntityId = product.id,
                    payloadJson = OfflineMutationPayloadCodec.encodeProduct(product).toString(),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch
            repository.toggleProductOnlineWithSync(
                uid = currentUserId,
                product = product,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { outcome ->
                settleDispatchOutcome(key, outcome)
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to update visibility")
            }
        }
    }

    fun deleteProduct(productId: String) {
        _cart.value = _cart.value.filterNot { it.product.id == productId }
        viewModelScope.launch {
            val key = IdempotencyKeys.forEntityCreate("delprod", productId)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.DELETE_PRODUCT,
                    targetEntityType = "PRODUCT",
                    targetEntityId = productId,
                    payloadJson = """{"productId":"$productId"}""",
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch
            repository.deleteProductWithSync(
                uid = currentUserId,
                productId = productId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { outcome ->
                settleDispatchOutcome(key, outcome)
                _messages.tryEmit(if (outcome.syncedToServer) "Product deleted" else "Product deletion queued offline")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to delete product")
            }
        }
    }

    fun returnOrExchangeBill(bill: Bill, exchange: Boolean, note: String) {
        if (bill.status == "RETURNED" || bill.status == "EXCHANGED") {
            _messages.tryEmit("This bill was already returned or exchanged.")
            return
        }
        if (bill.id.isNotBlank() && !inFlightReturnBillIds.add(bill.id)) {
            return
        }
        val products = (productsState.value as? UiState.Success)?.data.orEmpty().associateBy { it.id }
        val customer = (customersState.value as? UiState.Success)?.data.orEmpty()
            .firstOrNull { it.id == bill.customerId && bill.customerId.isNotBlank() }
        val actualUdhaarReduced = if (customer != null && customer.id.isNotBlank()) {
            roundTwo(bill.dueAmount.coerceAtMost(customer.udhaarBalance).coerceAtLeast(0.0))
        } else 0.0
        val actualCashOrUpiRefund = if (bill.paidAmount <= 0.0 && bill.dueAmount <= 0.0 && !bill.paymentMode.equals("CREDIT", true)) {
            roundTwo((bill.totalAmount - actualUdhaarReduced).coerceAtLeast(0.0))
        } else {
            roundTwo(bill.paidAmount.coerceIn(0.0, bill.totalAmount))
        }
        val origSplit = _retailOps.value.splitPayments.firstOrNull {
            (bill.id.isNotBlank() && it.billId == bill.id) ||
                (bill.billNumber.isNotBlank() && it.billNumber.equals(bill.billNumber, ignoreCase = true))
        }
        val refundMode = if (bill.paymentMode.equals("UPI", true) ||
            (origSplit != null && origSplit.upiAmount > origSplit.cashAmount)
        ) "UPI" else "CASH"

        val idempotencyKey = IdempotencyKeys.forReturnOrExchange(bill.id, exchange)
        val preallocatedLedgerId = if (customer != null && customer.id.isNotBlank() && actualUdhaarReduced > 0.01) {
            IdempotencyKeys.deterministicDocId("led", idempotencyKey)
        } else ""
        val (precomputedRevEvents, precomputedLoyaltyDelta) = if (customer != null && customer.id.isNotBlank()) {
            com.example.core.LoyaltyEngine.buildReversalEventsForReturn(
                customer = customer,
                bill = bill,
                existingEvents = _retailOps.value.loyaltyEvents,
                exchange = exchange,
                settings = _retailOps.value.loyaltySettings,
                syncStatus = SyncStatus.LOCAL_QUEUED
            )
        } else emptyList<LoyaltyEvent>() to 0

        viewModelScope.launch {
            try {
                val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = idempotencyKey,
                    userId = currentUserId,
                    operationType = MutationOpType.RETURN_EXCHANGE_BILL,
                    targetEntityType = "BILL",
                    targetEntityId = bill.id,
                    secondaryEntityIdsJson = if (preallocatedLedgerId.isNotBlank()) {
                        OfflineMutationPayloadCodec.encodeStringList(listOf(preallocatedLedgerId))
                    } else "",
                    payloadJson = OfflineMutationPayloadCodec.encodeReturnOrExchange(
                        ledgerId = preallocatedLedgerId,
                        bill = bill,
                        productsById = products,
                        customer = customer,
                        exchange = exchange,
                        note = note,
                        loyaltyPointsDeltaOverride = precomputedLoyaltyDelta
                    ),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) {
                _messages.tryEmit("Return/exchange already recorded for ${bill.billNumber}.")
                return@launch
            }

            // Persist local refund, stock movements, loyalty reversals, and Khata reversal synchronously first
            var loyaltyReversalDelta = precomputedLoyaltyDelta
            var revIdemKeys: Set<String> = precomputedRevEvents.mapNotNull { it.idempotencyKey.takeIf(String::isNotBlank) }.toSet()
            commitRetailOps { cur ->
                var nextBatches = cur.stockBatches
                val movements = mutableListOf<StockMovement>()
                bill.itemsSummary.forEach { raw ->
                    val line = decodeBillLine(raw) ?: return@forEach
                    val prod = products[line.productId] ?: return@forEach
                    nextBatches = FefoEngine.restoreForReturn(nextBatches, prod, line.qty, bill.billNumber)
                    movements += StockMovement(
                        productId = prod.id,
                        productName = prod.name,
                        type = if (exchange) StockMovementType.EXCHANGE else StockMovementType.RETURN,
                        qtyDelta = roundTwo(line.qty),
                        previousStock = prod.stockQty,
                        newStock = roundTwo(prod.stockQty + line.qty),
                        batchNo = prod.batchNo,
                        reason = "${if (exchange) "Exchange" else "Return"} ${bill.billNumber}",
                        referenceId = bill.id
                    )
                }
                val (revEvents, netDelta) = if (customer != null && customer.id.isNotBlank()) {
                    com.example.core.LoyaltyEngine.buildReversalEventsForReturn(
                        customer = customer,
                        bill = bill,
                        existingEvents = cur.loyaltyEvents,
                        exchange = exchange,
                        settings = cur.loyaltySettings,
                        syncStatus = SyncStatus.LOCAL_QUEUED
                    )
                } else emptyList<LoyaltyEvent>() to 0
                loyaltyReversalDelta = netDelta
                revIdemKeys = revEvents.mapNotNull { it.idempotencyKey.takeIf(String::isNotBlank) }.toSet()

                val refund = RefundRecord(
                    billId = bill.id,
                    billNumber = bill.billNumber,
                    customerId = bill.customerId,
                    customerName = bill.customerName,
                    type = if (exchange) "EXCHANGE" else "RETURN",
                    refundAmount = actualCashOrUpiRefund,
                    udhaarReduced = actualUdhaarReduced,
                    paymentMode = refundMode,
                    note = note
                )
                val refundSrcKey = "refund:${bill.id.ifBlank { refund.id }}"
                val refundTx = if (bill.customerId.isNotBlank() && cur.customerTransactions.none { it.sourceKey == refundSrcKey }) {
                    CustomerTransactionRecord(
                        id = "tx_refund_${refund.id}",
                        sourceKey = refundSrcKey,
                        customerId = bill.customerId,
                        customerName = bill.customerName,
                        billId = bill.id,
                        billNumber = bill.billNumber,
                        txType = "REFUND",
                        timestampMillis = refund.timestampMillis,
                        itemsSummary = bill.itemsSummary,
                        totalAmount = roundTwo(actualCashOrUpiRefund + actualUdhaarReduced),
                        paymentMethod = refundMode,
                        cashAmount = if (refundMode != "UPI") actualCashOrUpiRefund else 0.0,
                        upiAmount = if (refundMode == "UPI") actualCashOrUpiRefund else 0.0,
                        refundAmount = actualCashOrUpiRefund,
                        creditReversedAmount = actualUdhaarReduced,
                        paymentStatus = "REFUNDED",
                        note = note.ifBlank { "${refund.type} ${bill.billNumber}" },
                        idempotencyKey = idempotencyKey,
                        syncStatus = SyncStatus.LOCAL_QUEUED,
                        bankVerified = false
                    )
                } else null
                val nextRefunds = if (cur.refundRecords.any { it.billId == bill.id && bill.id.isNotBlank() }) {
                    cur.refundRecords
                } else {
                    listOf(refund) + cur.refundRecords
                }
                val nextCustTxs = if (refundTx != null) {
                    listOf(refundTx) + cur.customerTransactions
                } else {
                    cur.customerTransactions
                }
                cur.copy(
                    stockBatches = nextBatches,
                    stockMovements = movements + cur.stockMovements,
                    refundRecords = nextRefunds,
                    loyaltyEvents = revEvents + cur.loyaltyEvents,
                    customerTransactions = nextCustTxs
                )
            }

            repository.returnOrExchangeBillWithSync(
                uid = currentUserId,
                bill = bill,
                productsById = products,
                customer = customer,
                exchange = exchange,
                note = note,
                ledgerIdOverride = preallocatedLedgerId,
                loyaltyPointsDeltaOverride = loyaltyReversalDelta,
                onLaterResolved = { ok, err ->
                    buildAsyncSyncHandler(idempotencyKey)(ok, err)
                    if (ok && revIdemKeys.isNotEmpty()) {
                        markLoyaltyEventsSynced(revIdemKeys)
                    }
                }
            ).onSuccess { outcome ->
                settleDispatchOutcome(idempotencyKey, outcome)
                if (outcome.syncedToServer && revIdemKeys.isNotEmpty()) {
                    markLoyaltyEventsSynced(revIdemKeys)
                }
                val suffix = if (outcome.syncedToServer) "" else " (saved offline • sync pending)"
                _messages.tryEmit(
                    if (exchange) "Marked exchanged, stock & Khata reconciled$suffix"
                    else "Bill returned, stock & Khata reconciled$suffix"
                )
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(idempotencyKey, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Return sync retry queued")
            }
            } finally {
                if (bill.id.isNotBlank()) {
                    inFlightReturnBillIds.remove(bill.id)
                }
            }
        }
    }

    fun saveCustomer(customer: Customer) {
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = if (customer.id.isBlank()) {
                IdempotencyKeys.forEntityCreate("cust", attempt)
            } else {
                IdempotencyKeys.forEntityCreate("custupd_${customer.id}", attempt)
            }
            val custId = customer.id.ifBlank { IdempotencyKeys.deterministicDocId("cust", key) }
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_CUSTOMER,
                    targetEntityType = "CUSTOMER",
                    targetEntityId = custId,
                    payloadJson = OfflineMutationPayloadCodec.encodeCustomer(customer).toString(),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) {
                _messages.tryEmit("Duplicate customer save prevented.")
                return@launch
            }

            if (customer.id.isBlank() && customer.udhaarBalance > 0.01) {
                val openKey = "opening:$custId"
                commitRetailOps { cur ->
                    if (cur.customerTransactions.any { it.sourceKey == openKey }) cur
                    else cur.copy(
                        customerTransactions = listOf(
                            CustomerTransactionRecord(
                                id = "tx_opening_$custId",
                                sourceKey = openKey,
                                customerId = custId,
                                customerName = customer.name.trim(),
                                txType = "OPENING",
                                totalAmount = roundTwo(customer.udhaarBalance),
                                paymentMethod = "CREDIT",
                                creditAmount = roundTwo(customer.udhaarBalance),
                                paymentStatus = "UNPAID",
                                note = "Opening Khata balance",
                                dueDays = customer.duePeriodDays,
                                idempotencyKey = key,
                                syncStatus = SyncStatus.LOCAL_QUEUED,
                                bankVerified = false
                            )
                        ) + cur.customerTransactions
                    )
                }
            }

            repository.saveCustomerWithSync(
                uid = currentUserId,
                customer = customer,
                docIdOverride = custId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(key, outcome)
                _messages.tryEmit(if (outcome.syncedToServer) "Customer saved" else "Customer saved offline • sync pending")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to save customer")
            }
        }
    }

    fun createCustomerAndSelect(customer: Customer, onCreated: (Customer) -> Unit = {}) {
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("cust", attempt)
            val custId = customer.id.ifBlank { IdempotencyKeys.deterministicDocId("cust", key) }
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_CUSTOMER,
                    targetEntityType = "CUSTOMER",
                    targetEntityId = custId,
                    payloadJson = OfflineMutationPayloadCodec.encodeCustomer(customer).toString(),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) {
                _messages.tryEmit("Duplicate customer creation prevented.")
                return@launch
            }

            val saved = customer.copy(id = custId)
            _selectedCustomer.value = saved
            if (saved.udhaarBalance > 0.01) {
                val openKey = "opening:$custId"
                commitRetailOps { cur ->
                    if (cur.customerTransactions.any { it.sourceKey == openKey }) cur
                    else cur.copy(
                        customerTransactions = listOf(
                            CustomerTransactionRecord(
                                id = "tx_opening_$custId",
                                sourceKey = openKey,
                                customerId = custId,
                                customerName = saved.name.trim(),
                                txType = "OPENING",
                                totalAmount = roundTwo(saved.udhaarBalance),
                                paymentMethod = "CREDIT",
                                creditAmount = roundTwo(saved.udhaarBalance),
                                paymentStatus = "UNPAID",
                                note = "Opening Khata balance",
                                dueDays = saved.duePeriodDays,
                                idempotencyKey = key,
                                syncStatus = SyncStatus.LOCAL_QUEUED,
                                bankVerified = false
                            )
                        ) + cur.customerTransactions
                    )
                }
            }
            onCreated(saved)

            repository.saveCustomerWithSync(
                uid = currentUserId,
                customer = customer,
                docIdOverride = custId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(key, outcome)
                val suffix = if (outcome.syncedToServer) "" else " (saved offline • sync pending)"
                _messages.tryEmit("Customer ${saved.name} added & linked$suffix")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to add customer")
            }
        }
    }

    fun recordKhata(
        customer: Customer,
        entryType: String,
        amount: Double,
        mode: String,
        note: String,
        dueDays: Int = 7,
        paymentReference: String = "",
        clientAttemptKey: String = ""
    ) {
        if (amount <= 0.0 || customer.id.isBlank()) return
        val cleanRef = paymentReference.trim()
        val combinedNote = if (cleanRef.isNotBlank() && !note.contains(cleanRef)) {
            listOf(note.trim(), "Ref: $cleanRef").filter { it.isNotBlank() }.joinToString(" | ")
        } else {
            note.trim()
        }
        val attemptKey = clientAttemptKey.ifBlank { UUID.randomUUID().toString().replace("-", "").take(16) }
        val key = IdempotencyKeys.forKhataEntry(customer.id, attemptKey)
        val preallocatedLedgerId = IdempotencyKeys.deterministicDocId("led", key)

        viewModelScope.launch {
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.KHATA_ENTRY,
                    targetEntityType = "CUSTOMER",
                    targetEntityId = customer.id,
                    secondaryEntityIdsJson = OfflineMutationPayloadCodec.encodeStringList(listOf(preallocatedLedgerId)),
                    payloadJson = OfflineMutationPayloadCodec.encodeKhataEntry(
                        ledgerId = preallocatedLedgerId,
                        customer = customer,
                        entryType = entryType,
                        amount = amount,
                        paymentMode = mode,
                        note = combinedNote,
                        dueDays = dueDays
                    ),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) {
                _messages.tryEmit("Duplicate Khata entry prevented.")
                return@launch
            }

            val safeAmt = roundTwo(amount)
            val srcKey = "ledger:$preallocatedLedgerId"
            val isPayment = entryType == "PAYMENT"
            val isUpi = mode.equals("UPI", ignoreCase = true)
            val tx = CustomerTransactionRecord(
                id = "tx_led_$preallocatedLedgerId",
                sourceKey = srcKey,
                customerId = customer.id,
                customerName = customer.name,
                txType = if (isPayment) "PAYMENT" else "PURCHASE",
                totalAmount = safeAmt,
                paymentMethod = if (isPayment) (if (isUpi) "UPI" else "CASH") else "CREDIT",
                cashAmount = if (isPayment && !isUpi) safeAmt else 0.0,
                upiAmount = if (isPayment && isUpi) safeAmt else 0.0,
                creditAmount = if (!isPayment) safeAmt else 0.0,
                paidAmount = if (isPayment) safeAmt else 0.0,
                paymentStatus = if (isPayment) "PAID" else "UNPAID",
                paymentReference = cleanRef,
                note = combinedNote.ifBlank { if (isPayment) "Khata payment received" else "Manual Khata Udhaar" },
                dueDays = if (!isPayment) dueDays else 0,
                idempotencyKey = key,
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
            commitRetailOps { cur ->
                if (cur.customerTransactions.any { it.sourceKey == srcKey }) cur
                else cur.copy(customerTransactions = listOf(tx) + cur.customerTransactions)
            }

            repository.recordKhataEntryWithSync(
                uid = currentUserId,
                customer = customer,
                entryType = entryType,
                amount = amount,
                paymentMode = mode,
                note = combinedNote,
                dueDays = dueDays,
                ledgerIdOverride = preallocatedLedgerId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(key, outcome)
                val suffix = if (outcome.syncedToServer) "" else " • saved offline (sync pending)"
                val msg = (if (isPayment) "Payment recorded" else "Udhaar added • due in $dueDays days") + suffix
                _messages.tryEmit(msg)
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to record entry")
            }
        }
    }

    fun recordCustomerAdjustment(
        customer: Customer,
        targetTx: CustomerTransactionRecord,
        isCreditAdjustment: Boolean,
        amount: Double,
        paymentMode: String,
        reason: String
    ) {
        if (amount <= 0.0 || customer.id.isBlank()) return
        val safeAmt = roundTwo(amount)
        val cleanReason = reason.trim().ifBlank { "Manual ledger correction" }
        val refLabel = targetTx.billNumber.ifBlank { targetTx.id.take(10) }
        val prefix = if (isCreditAdjustment) "ADJ-REV" else "ADJ-DEB"
        val ledgerNote = "$prefix $refLabel: $cleanReason".take(200)
        val entryType = if (isCreditAdjustment) "PAYMENT" else "UDHAAR"
        val mode = if (isCreditAdjustment) (if (paymentMode.equals("UPI", true)) "UPI" else "CASH") else "CREDIT"

        val attemptKey = UUID.randomUUID().toString().replace("-", "").take(16)
        val key = IdempotencyKeys.forKhataEntry(customer.id, "adj_${targetTx.id}_$attemptKey")
        val preallocatedLedgerId = IdempotencyKeys.deterministicDocId("led", key)

        viewModelScope.launch {
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.KHATA_ENTRY,
                    targetEntityType = "CUSTOMER",
                    targetEntityId = customer.id,
                    secondaryEntityIdsJson = OfflineMutationPayloadCodec.encodeStringList(listOf(preallocatedLedgerId)),
                    payloadJson = OfflineMutationPayloadCodec.encodeKhataEntry(
                        ledgerId = preallocatedLedgerId,
                        customer = customer,
                        entryType = entryType,
                        amount = safeAmt,
                        paymentMode = mode,
                        note = ledgerNote,
                        dueDays = customer.duePeriodDays
                    ),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch

            val srcKey = "ledger:$preallocatedLedgerId"
            val tx = CustomerTransactionRecord(
                id = "tx_led_$preallocatedLedgerId",
                sourceKey = srcKey,
                customerId = customer.id,
                customerName = customer.name,
                billId = targetTx.billId,
                billNumber = targetTx.billNumber,
                txType = if (isCreditAdjustment) "ADJUSTMENT_CREDIT" else "ADJUSTMENT_DEBIT",
                totalAmount = safeAmt,
                paymentMethod = mode,
                creditAmount = if (!isCreditAdjustment) safeAmt else 0.0,
                creditReversedAmount = if (isCreditAdjustment) safeAmt else 0.0,
                paymentStatus = "ADJUSTED",
                note = ledgerNote,
                isAdjustment = true,
                reversesTxId = targetTx.id,
                idempotencyKey = key,
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
            commitRetailOps { cur ->
                if (cur.customerTransactions.any { it.sourceKey == srcKey }) cur
                else cur.copy(customerTransactions = listOf(tx) + cur.customerTransactions)
            }

            repository.recordKhataEntryWithSync(
                uid = currentUserId,
                customer = customer,
                entryType = entryType,
                amount = safeAmt,
                paymentMode = mode,
                note = ledgerNote,
                dueDays = customer.duePeriodDays,
                ledgerIdOverride = preallocatedLedgerId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(key, outcome)
                val suffix = if (outcome.syncedToServer) "" else " • sync pending"
                _messages.tryEmit("Auditable adjustment entry recorded$suffix")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Adjustment failed")
            }
        }
    }

    fun toggleCustomerAutoReminder(customer: Customer, enabled: Boolean) {
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("rem_${customer.id}", attempt)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SET_AUTO_REMINDER,
                    targetEntityType = "CUSTOMER",
                    targetEntityId = customer.id,
                    payloadJson = OfflineMutationPayloadCodec.encodeAutoReminder(customer, enabled),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch
            repository.setCustomerAutoReminderWithSync(
                uid = currentUserId,
                customer = customer,
                enabled = enabled,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { outcome ->
                settleDispatchOutcome(key, outcome)
                _messages.tryEmit(if (enabled) "Auto reminder ON for ${customer.name}" else "Auto reminder OFF for ${customer.name}")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to update reminder toggle")
            }
        }
    }

    fun saveReminderTemplate(currentShop: ShopSettings, template: String) {
        val exists = (settingsState.value as? UiState.Success)?.data != null
        val nextShop = currentShop.copy(reminderTemplate = template)
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("settings_rem", attempt)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_SETTINGS,
                    targetEntityType = "SETTINGS",
                    targetEntityId = "shop_profile",
                    payloadJson = OfflineMutationPayloadCodec.encodeSettingsMutation(nextShop, exists),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch
            repository.saveShopSettingsWithSync(
                uid = currentUserId,
                settings = nextShop,
                exists = exists,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { outcome ->
                settleDispatchOutcome(key, outcome)
                _messages.tryEmit("Reminder message saved")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to save reminder message")
            }
        }
    }

    fun markReminderSent(
        customer: Customer,
        note: String,
        channel: String = "WHATSAPP",
        status: String = "SENT",
        message: String = ""
    ) {
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("remsent_${customer.id}", attempt)
            val logId = if (message.isNotBlank()) IdempotencyKeys.deterministicDocId("remlog", key) else ""
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.MARK_REMINDER_SENT,
                    targetEntityType = "CUSTOMER",
                    targetEntityId = customer.id,
                    secondaryEntityIdsJson = if (logId.isNotBlank()) {
                        OfflineMutationPayloadCodec.encodeStringList(listOf(logId))
                    } else "",
                    payloadJson = OfflineMutationPayloadCodec.encodeMarkReminderSent(
                        logId = logId,
                        customer = customer,
                        note = note,
                        channel = channel,
                        status = status,
                        message = message
                    ),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch
            repository.markReminderSentWithSync(
                uid = currentUserId,
                customer = customer,
                note = note,
                channel = channel,
                status = status,
                message = message,
                logIdOverride = logId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { outcome ->
                settleDispatchOutcome(key, outcome)
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
            }
        }
    }

    fun saveSupplier(supplier: Supplier) {
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = if (supplier.id.isBlank()) {
                IdempotencyKeys.forEntityCreate("sup", attempt)
            } else {
                IdempotencyKeys.forEntityCreate("supupd_${supplier.id}", attempt)
            }
            val supId = supplier.id.ifBlank { IdempotencyKeys.deterministicDocId("sup", key) }
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_SUPPLIER,
                    targetEntityType = "SUPPLIER",
                    targetEntityId = supId,
                    payloadJson = OfflineMutationPayloadCodec.encodeSupplier(supplier).toString(),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch
            repository.saveSupplierWithSync(
                uid = currentUserId,
                supplier = supplier,
                docIdOverride = supId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(key, outcome)
                _messages.tryEmit(if (outcome.syncedToServer) "Supplier saved" else "Supplier saved offline • sync pending")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to save supplier")
            }
        }
    }

    fun recordSupplierPayment(
        supplier: Supplier,
        amount: Double,
        paymentMode: String,
        note: String,
        poNumber: String = ""
    ) {
        if (amount <= 0.0) return
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("suppay_${supplier.id}", attempt)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SUPPLIER_PAYMENT,
                    targetEntityType = "SUPPLIER",
                    targetEntityId = supplier.id,
                    payloadJson = OfflineMutationPayloadCodec.encodeSupplierPayment(supplier, amount),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch

            val payment = SupplierPayment(
                supplierId = supplier.id,
                supplierName = supplier.name,
                amount = roundTwo(amount),
                paymentMode = paymentMode,
                note = note.trim(),
                poNumber = poNumber
            )
            commitRetailOps { cur ->
                cur.copy(supplierPayments = listOf(payment) + cur.supplierPayments)
            }

            repository.recordSupplierPaymentWithSync(
                uid = currentUserId,
                supplier = supplier,
                amount = amount,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { outcome ->
                settleDispatchOutcome(key, outcome)
                val suffix = if (outcome.syncedToServer) "" else " • sync pending"
                _messages.tryEmit("Paid ${com.example.core.formatInr(amount)} to ${supplier.name}$suffix")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Supplier payment failed")
            }
        }
    }

    fun createPurchaseOrder(
        supplierId: String,
        supplierName: String,
        lines: List<PoLineParsed>,
        paidAmount: Double,
        invoiceRef: String,
        notes: String
    ) {
        val seq = ((purchaseOrdersState.value as? UiState.Success)?.data?.size ?: 0) + 1
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("po", attempt)
            val poId = IdempotencyKeys.deterministicDocId("po", key)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.CREATE_PO,
                    targetEntityType = "PURCHASE_ORDER",
                    targetEntityId = poId,
                    payloadJson = OfflineMutationPayloadCodec.encodeCreatePo(
                        poId = poId,
                        supplierId = supplierId,
                        supplierName = supplierName,
                        lines = lines,
                        paidAmount = paidAmount,
                        invoiceRef = invoiceRef,
                        notes = notes,
                        poSequence = seq
                    ),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch
            repository.createPurchaseOrderWithSync(
                uid = currentUserId,
                supplierId = supplierId,
                supplierName = supplierName,
                lines = lines,
                paidAmount = paidAmount,
                invoiceRef = invoiceRef,
                notes = notes,
                poSequence = seq,
                poIdOverride = poId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(key, outcome)
                _messages.tryEmit(if (outcome.syncedToServer) "Purchase order created" else "Purchase order saved offline • sync pending")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to create PO")
            }
        }
    }

    fun updatePoStatus(po: PurchaseOrder, newStatus: String) {
        if (po.status == newStatus) return
        val products = (productsState.value as? UiState.Success)?.data.orEmpty().associateBy { it.id }
        val supplier = (suppliersState.value as? UiState.Success)?.data.orEmpty().firstOrNull { it.id == po.supplierId }
        val key = "postatus_${po.id}_${po.status}_to_$newStatus"
        viewModelScope.launch {
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.UPDATE_PO_STATUS,
                    targetEntityType = "PURCHASE_ORDER",
                    targetEntityId = po.id,
                    payloadJson = OfflineMutationPayloadCodec.encodeUpdatePoStatus(po, newStatus, products, supplier),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) {
                _messages.tryEmit("PO status update already applied.")
                return@launch
            }

            if (newStatus == "RECEIVED" && po.status == "ORDERED") {
                commitRetailOps { cur ->
                    val newBatches = mutableListOf<StockBatch>()
                    val newMovements = mutableListOf<StockMovement>()
                    po.itemsSummary.forEach { raw ->
                        val line = decodePoLine(raw) ?: return@forEach
                        val prod = products[line.productId]
                        val batchNo = po.invoiceRef.ifBlank { po.poNumber }
                        if (prod != null) {
                            newBatches += StockBatch(
                                productId = prod.id,
                                batchNo = batchNo,
                                expiryDate = prod.expiryDate,
                                qtyRemaining = roundTwo(line.qty),
                                purchasePrice = roundTwo(line.unitCost),
                                supplierName = po.supplierName,
                                poId = po.id
                            )
                            newMovements += StockMovement(
                                productId = prod.id,
                                productName = prod.name,
                                type = StockMovementType.PURCHASE,
                                qtyDelta = roundTwo(line.qty),
                                previousStock = prod.stockQty,
                                newStock = roundTwo(prod.stockQty + line.qty),
                                batchNo = batchNo,
                                reason = "PO ${po.poNumber} received from ${po.supplierName}",
                                referenceId = po.id
                            )
                        }
                    }
                    cur.copy(
                        stockBatches = newBatches + cur.stockBatches,
                        stockMovements = newMovements + cur.stockMovements
                    )
                }
            } else if (newStatus == "RETURNED" && po.status == "RECEIVED") {
                commitRetailOps { cur ->
                    val movements = mutableListOf<StockMovement>()
                    po.itemsSummary.forEach { raw ->
                        val line = decodePoLine(raw) ?: return@forEach
                        val prod = products[line.productId] ?: return@forEach
                        movements += StockMovement(
                            productId = prod.id,
                            productName = prod.name,
                            type = StockMovementType.RETURN,
                            qtyDelta = -roundTwo(line.qty),
                            previousStock = prod.stockQty,
                            newStock = roundTwo((prod.stockQty - line.qty).coerceAtLeast(0.0)),
                            batchNo = po.poNumber,
                            reason = "Purchase Return ${po.poNumber}",
                            referenceId = po.id
                        )
                    }
                    cur.copy(stockMovements = movements + cur.stockMovements)
                }
            }

            repository.updatePurchaseOrderStatusWithSync(
                uid = currentUserId,
                po = po,
                newStatus = newStatus,
                productsById = products,
                supplier = supplier,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { outcome ->
                settleDispatchOutcome(key, outcome)
                val suffix = if (outcome.syncedToServer) "" else " • sync pending"
                val msg = when (newStatus) {
                    "RECEIVED" -> "Goods received, batch & stock updated!$suffix"
                    "RETURNED" -> "Purchase returned, stock & supplier balance updated$suffix"
                    else -> "PO updated$suffix"
                }
                _messages.tryEmit(msg)
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to update PO")
            }
        }
    }

    fun saveCoupon(code: String, discountPercent: Double, flatDiscount: Double, minBill: Double) {
        val clean = code.trim().uppercase()
        if (clean.isEmpty()) return
        commitRetailOps { cur ->
            val existing = cur.coupons.filterNot { it.code.equals(clean, ignoreCase = true) }
            val next = DiscountCoupon(
                code = clean,
                discountPercent = discountPercent.coerceIn(0.0, 90.0),
                flatDiscount = flatDiscount.coerceAtLeast(0.0),
                minBillAmount = minBill.coerceAtLeast(0.0),
                isActive = true
            )
            cur.copy(coupons = listOf(next) + existing)
        }
        _messages.tryEmit("Coupon $clean saved")
    }

    fun toggleCoupon(couponId: String) {
        commitRetailOps { cur ->
            cur.copy(
                coupons = cur.coupons.map { c ->
                    if (c.id == couponId) c.copy(isActive = !c.isActive) else c
                }
            )
        }
    }

    fun saveExpense(expense: Expense) {
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("exp", attempt)
            val expId = IdempotencyKeys.deterministicDocId("exp", key)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_EXPENSE,
                    targetEntityType = "EXPENSE",
                    targetEntityId = expId,
                    payloadJson = OfflineMutationPayloadCodec.encodeExpense(expense).toString(),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch
            repository.saveExpenseWithSync(
                uid = currentUserId,
                expense = expense,
                docIdOverride = expId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(key, outcome)
                _messages.tryEmit(if (outcome.syncedToServer) "Expense logged" else "Expense logged offline • sync pending")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to log expense")
            }
        }
    }

    fun saveStaff(member: StaffMember) {
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = if (member.id.isBlank()) {
                IdempotencyKeys.forEntityCreate("staff", attempt)
            } else {
                IdempotencyKeys.forEntityCreate("staffupd_${member.id}", attempt)
            }
            val staffId = member.id.ifBlank { IdempotencyKeys.deterministicDocId("staff", key) }
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_STAFF,
                    targetEntityType = "STAFF",
                    targetEntityId = staffId,
                    payloadJson = OfflineMutationPayloadCodec.encodeStaff(member).toString(),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch
            repository.saveStaffWithSync(
                uid = currentUserId,
                member = member,
                docIdOverride = staffId,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(key, outcome)
                _messages.tryEmit(if (outcome.syncedToServer) "Staff updated" else "Staff saved offline • sync pending")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to save staff")
            }
        }
    }

    fun saveSettings(settings: ShopSettings) {
        val exists = (settingsState.value as? UiState.Success)?.data != null
        viewModelScope.launch {
            val attempt = UUID.randomUUID().toString().replace("-", "").take(16)
            val key = IdempotencyKeys.forEntityCreate("settings", attempt)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_SETTINGS,
                    targetEntityType = "SETTINGS",
                    targetEntityId = "shop_profile",
                    payloadJson = OfflineMutationPayloadCodec.encodeSettingsMutation(settings, exists),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) return@launch
            repository.saveShopSettingsWithSync(
                uid = currentUserId,
                settings = settings,
                exists = exists,
                onLaterResolved = buildAsyncSyncHandler(key)
            ).onSuccess { outcome ->
                settleDispatchOutcome(key, outcome)
                _messages.tryEmit(if (outcome.syncedToServer) "Shop settings saved" else "Shop settings saved offline • sync pending")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                _messages.tryEmit(err.localizedMessage ?: "Failed to save settings")
            }
        }
    }

    fun exportShopBackupJson(): String {
        val bundle = buildCurrentBackupBundle()
        return RetailBackupCodec.encodeBackupBundle(bundle)
    }

    fun previewBackupJson(json: String): Result<Pair<ShopBackupBundle, BackupRestorePreview>> {
        val parsed = RetailBackupCodec.parseAndValidateBackup(json)
        return parsed.map { bundle ->
            val preview = RetailBackupCodec.buildBackupRestorePreview(
                bundle = bundle,
                existingProducts = (productsState.value as? UiState.Success)?.data.orEmpty(),
                existingBills = (billsState.value as? UiState.Success)?.data.orEmpty(),
                existingCustomers = (customersState.value as? UiState.Success)?.data.orEmpty(),
                existingSuppliers = (suppliersState.value as? UiState.Success)?.data.orEmpty(),
                existingLedger = (ledgerState.value as? UiState.Success)?.data.orEmpty()
            )
            bundle to preview
        }
    }

    fun applyBackupRestore(bundle: ShopBackupBundle) {
        viewModelScope.launch {
            applyBackupRestoreAndAwait(bundle)
                .onSuccess { outcome ->
                    val extras = buildList {
                        if (outcome.collisionCount > 0) add("${outcome.collisionCount} collision(s) preserved safely")
                        if (outcome.pendingSyncRecordsPreserved > 0) add("${outcome.pendingSyncRecordsPreserved} pending record(s) kept without replay")
                        if (outcome.unrecoverableReferences.isNotEmpty()) add("${outcome.unrecoverableReferences.size} unlinked ref warning(s)")
                    }
                    val suffix = if (extras.isEmpty()) "" else " (${extras.joinToString(", ")})"
                    _messages.tryEmit("Restored ${outcome.restoredCount} records safely$suffix")
                }
                .onFailure { _messages.tryEmit(it.localizedMessage ?: "Restore failed") }
        }
    }

    suspend fun applyBackupRestoreAndAwait(bundle: ShopBackupBundle): Result<DukanRepository.RestoreBackupOutcome> {
        val products = (productsState.value as? UiState.Success)?.data.orEmpty()
        val bills = (billsState.value as? UiState.Success)?.data.orEmpty()
        val customers = (customersState.value as? UiState.Success)?.data.orEmpty()
        val suppliers = (suppliersState.value as? UiState.Success)?.data.orEmpty()
        val ledger = (ledgerState.value as? UiState.Success)?.data.orEmpty()
        val purchaseOrders = (purchaseOrdersState.value as? UiState.Success)?.data.orEmpty()
        val expenses = (expensesState.value as? UiState.Success)?.data.orEmpty()
        val staff = (staffState.value as? UiState.Success)?.data.orEmpty()
        val currentShop = (settingsState.value as? UiState.Success)?.data

        // Snapshot local stores before remote/local restore for atomic rollback on local failure.
        // Never touch pending_sync_mutations outbox (Wave 1 invariant).
        val preRetailOps = _retailOps.value
        val preOrderList = _orderList.value
        val preUpiOps = _upiOps.value

        val remoteResult = repository.restoreBackupWithMapping(
            uid = currentUserId,
            bundle = bundle,
            existingProducts = products,
            existingBills = bills,
            existingCustomers = customers,
            existingSuppliers = suppliers,
            existingLedger = ledger,
            existingPurchaseOrders = purchaseOrders,
            existingExpenses = expenses,
            existingStaff = staff,
            currentShopSettings = currentShop
        )
        val outcome = remoteResult.getOrElse { return Result.failure(it) }

        return try {
            val retailMerge = com.example.core.BackupRestorePlanner.remapAndMergeRetailOps(
                current = preRetailOps,
                incoming = bundle.retailOps,
                productIdMap = outcome.productIdMap,
                customerIdMap = outcome.customerIdMap,
                supplierIdMap = outcome.supplierIdMap,
                billIdMap = outcome.billIdMap,
                ledgerIdMap = outcome.ledgerIdMap,
                poIdMap = outcome.poIdMap,
                staffIdMap = outcome.staffIdMap,
                committedBillIds = outcome.billIdMap.values.toSet(),
                committedLedgerIds = outcome.ledgerIdMap.values.toSet()
            )
            val orderMerged = com.example.core.BackupRestorePlanner.remapAndMergeOrderList(
                current = preOrderList,
                incoming = bundle.orderList,
                productIdMap = outcome.productIdMap,
                supplierIdMap = outcome.supplierIdMap
            )
            val upiMerge = com.example.core.BackupRestorePlanner.remapAndMergeUpiOps(
                current = preUpiOps,
                incoming = bundle.upiOps,
                billIdMap = outcome.billIdMap,
                customerIdMap = outcome.customerIdMap
            )

            // Apply synchronously via commit()-backed stores; roll back all 3 if any write throws.
            _retailOps.value = retailMerge.merged
            retailOpsStore?.save(retailMerge.merged)

            _orderList.value = orderMerged
            orderListStore?.save(orderMerged)

            _upiOps.value = upiMerge.merged
            upiPaymentStore?.save(upiMerge.merged)

            Result.success(
                outcome.copy(
                    pendingSyncRecordsPreserved = retailMerge.pendingSyncPreservedCount + upiMerge.pendingSyncPreservedCount,
                    unrecoverableReferences = (outcome.unrecoverableReferences + retailMerge.unrecoverableReferences + upiMerge.unrecoverableReferences).distinct(),
                    warnings = (outcome.warnings + retailMerge.warnings + upiMerge.warnings).distinct()
                )
            )
        } catch (e: Exception) {
            // Roll back local stores to exact pre-restore state so partial local writes never persist.
            runCatching {
                _retailOps.value = preRetailOps
                retailOpsStore?.save(preRetailOps)
            }
            runCatching {
                _orderList.value = preOrderList
                orderListStore?.save(preOrderList)
            }
            runCatching {
                _upiOps.value = preUpiOps
                upiPaymentStore?.save(preUpiOps)
            }
            Result.failure(
                IllegalStateException(
                    "Local restore failed and local stores were rolled back safely. Cloud writes are idempotent—retry the backup safely. (${e.localizedMessage ?: "error"})",
                    e
                )
            )
        }
    }

    fun buildCurrentBackupBundle(): ShopBackupBundle = ShopBackupBundle(
        schemaVersion = com.example.core.CURRENT_BACKUP_SCHEMA_VERSION,
        exportedAtMillis = System.currentTimeMillis(),
        shop = (settingsState.value as? UiState.Success)?.data ?: ShopSettings(),
        products = (productsState.value as? UiState.Success)?.data.orEmpty(),
        bills = (billsState.value as? UiState.Success)?.data.orEmpty(),
        customers = (customersState.value as? UiState.Success)?.data.orEmpty(),
        ledger = (ledgerState.value as? UiState.Success)?.data.orEmpty(),
        suppliers = (suppliersState.value as? UiState.Success)?.data.orEmpty(),
        purchaseOrders = (purchaseOrdersState.value as? UiState.Success)?.data.orEmpty(),
        expenses = (expensesState.value as? UiState.Success)?.data.orEmpty(),
        staff = (staffState.value as? UiState.Success)?.data.orEmpty(),
        orderList = _orderList.value,
        retailOps = _retailOps.value,
        upiOps = _upiOps.value
    )

    suspend fun executeSinchanConfirmedCommand(
        parsed: com.example.core.SinchanParsedCommand
    ): Result<Pair<String, String>> {
        if (!parsed.canConfirm) {
            return Result.failure(
                IllegalArgumentException(
                    parsed.validationErrors.firstOrNull() ?: "Command cannot be confirmed."
                )
            )
        }
        val parsedProduct = parsed.resolvedProduct
            ?: return Result.failure(IllegalArgumentException("Select a valid product."))
        val product = (productsState.value as? UiState.Success)?.data
            ?.firstOrNull { it.id == parsedProduct.id }
            ?: return Result.failure(IllegalArgumentException("${parsedProduct.name} is no longer in inventory."))
        val qty = parsed.qty ?: return Result.failure(IllegalArgumentException("Invalid quantity."))

        val fp = parsed.commandFingerprint.ifBlank { UUID.randomUUID().toString() }
        synchronized(confirmingSinchanKeys) {
            if (fp in confirmingSinchanKeys) {
                return Result.failure(IllegalStateException("Voice command is already being processed."))
            }
            confirmingSinchanKeys.add(fp)
        }

        try {
            return when (parsed.intent) {
                com.example.core.SinchanIntentType.ADD_STOCK -> {
                    val newStock = roundTwo(product.stockQty + qty)
                    val key = IdempotencyKeys.forEntityCreate("sinchan_stock_${product.id}", fp)
                    val reserved = offlineCoordinator?.tryReserveMutation(
                        PendingSyncMutationEntity(
                            idempotencyKey = key,
                            userId = currentUserId,
                            operationType = MutationOpType.ADJUST_STOCK,
                            targetEntityType = "PRODUCT",
                            targetEntityId = product.id,
                            payloadJson = OfflineMutationPayloadCodec.encodeAdjustStock(product, newStock, 0.0),
                            syncStatus = SyncStatus.LOCAL_QUEUED,
                            bankVerified = false
                        )
                    ) ?: true
                    if (!reserved) {
                        return Result.failure(IllegalStateException("Duplicate voice stock update prevented."))
                    }

                    // Persist local movement BEFORE attempting remote sync
                    commitRetailOps { cur ->
                        cur.copy(
                            stockMovements = listOf(
                                StockMovement(
                                    productId = product.id,
                                    productName = product.name,
                                    type = StockMovementType.MANUAL_ADJUSTMENT,
                                    qtyDelta = roundTwo(qty),
                                    previousStock = product.stockQty,
                                    newStock = newStock,
                                    reason = "Sinchan Voice Confirmed"
                                )
                            ) + cur.stockMovements
                        )
                    }

                    val dispatchRes = repository.adjustStockWithSync(
                        uid = currentUserId,
                        product = product,
                        newStock = newStock,
                        onLaterResolved = buildAsyncSyncHandler(key)
                    )
                    dispatchRes.onSuccess { outcome ->
                        settleDispatchOutcome(key, outcome)
                    }.onFailure { err ->
                        offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                    }
                    val synced = dispatchRes.getOrNull()?.syncedToServer == true
                    val statusSuffix = if (synced) "Synced." else "Saved offline (sync pending)."
                    Result.success(
                        product.id to "Added ${roundTwo(qty)} ${product.unit} to ${product.name} (Stock now $newStock). $statusSuffix"
                    )
                }

                com.example.core.SinchanIntentType.CREDIT_SALE,
                com.example.core.SinchanIntentType.PAID_SALE -> {
                    if (product.sellingPrice <= 0.0) {
                        return Result.failure(IllegalArgumentException("Selling price is missing for ${product.name}."))
                    }
                    if (product.stockQty < qty - 1e-6) {
                        return Result.failure(IllegalArgumentException("Insufficient stock for ${product.name}."))
                    }
                    val isCredit = parsed.intent == com.example.core.SinchanIntentType.CREDIT_SALE
                    val customer = parsed.resolvedCustomer?.let { parsedCust ->
                        (customersState.value as? UiState.Success)?.data
                            ?.firstOrNull { it.id == parsedCust.id }
                            ?: parsedCust
                    }
                    if (isCredit && customer == null) {
                        return Result.failure(IllegalArgumentException("Select a customer for credit sale."))
                    }
                    val mode = if (isCredit) "CREDIT" else parsed.paymentModeHint
                    val billCount = nextInvoiceSequence((billsState.value as? UiState.Success)?.data.orEmpty())
                    val safeQty = roundTwo(qty)
                    val cart = listOf(CartItem(product = product, qty = safeQty))
                    val noteText = "[SINCHAN_VOICE] ${parsed.cleanedTranscript.take(80)}"
                    val paidInput = if (isCredit) 0.0 else roundTwo(product.sellingPrice * safeQty)

                    val key = IdempotencyKeys.forBill("sinchan_$fp")
                    val billId = IdempotencyKeys.deterministicDocId("bill", key)
                    val ledgerId = if (customer != null && customer.id.isNotBlank()) {
                        IdempotencyKeys.deterministicDocId("led", key)
                    } else ""

                    val reserved = offlineCoordinator?.tryReserveMutation(
                        PendingSyncMutationEntity(
                            idempotencyKey = key,
                            userId = currentUserId,
                            operationType = MutationOpType.CREATE_BILL,
                            targetEntityType = "BILL",
                            targetEntityId = billId,
                            secondaryEntityIdsJson = if (ledgerId.isNotBlank()) {
                                OfflineMutationPayloadCodec.encodeStringList(listOf(ledgerId))
                            } else "",
                            payloadJson = OfflineMutationPayloadCodec.encodeCreateBill(
                                billId = billId,
                                ledgerId = ledgerId,
                                cart = cart,
                                customer = customer,
                                paymentMode = mode,
                                discountAmount = 0.0,
                                paidAmountInput = paidInput,
                                notes = noteText,
                                billSequence = billCount,
                                dueDays = 7,
                                pointsRedeemed = 0,
                                nextBatchByProductId = emptyMap()
                            ),
                            syncStatus = SyncStatus.LOCAL_QUEUED,
                            bankVerified = false
                        )
                    ) ?: true
                    if (!reserved) {
                        return Result.failure(IllegalStateException("Duplicate voice bill prevented."))
                    }

                    val subtotal = roundTwo(product.sellingPrice * safeQty)
                    val taxAmount = roundTwo(subtotal * (product.gstPercent / 100.0))
                    val totalAmount = roundTwo(subtotal + taxAmount)
                    val totalCost = roundTwo(product.purchasePrice * safeQty)
                    val dueAmount = if (isCredit) totalAmount else 0.0
                    val paidAmount = if (isCredit) 0.0 else totalAmount
                    val billNumber = "INV-${1000 + billCount}"
                    val expectedBill = Bill(
                        id = billId,
                        billNumber = billNumber,
                        customerId = customer?.id.orEmpty(),
                        customerName = customer?.name ?: "Walk-in",
                        paymentMode = mode.uppercase(),
                        status = if (dueAmount > 0.01) "PARTIAL_PAID" else "COMPLETED",
                        subtotal = subtotal,
                        taxAmount = taxAmount,
                        totalAmount = totalAmount,
                        paidAmount = paidAmount,
                        dueAmount = dueAmount,
                        totalCost = totalCost,
                        grossProfit = roundTwo(subtotal - totalCost),
                        itemCount = safeQty.toInt().coerceAtLeast(1),
                        itemsSummary = listOf(com.example.data.encodeBillLine(product, safeQty, product.sellingPrice)),
                        notes = noteText
                    )
                    val custTx = if (customer != null && customer.id.isNotBlank()) {
                        CustomerKhataEngine.recordFromBill(bill = expectedBill).copy(
                            idempotencyKey = key,
                            syncStatus = SyncStatus.LOCAL_QUEUED,
                            bankVerified = false
                        )
                    } else null

                    // Commit local movement & Khata record BEFORE attempting remote sync
                    commitRetailOps { cur ->
                        val nextCustTxs = if (custTx != null && cur.customerTransactions.none { it.sourceKey == custTx.sourceKey }) {
                            listOf(custTx) + cur.customerTransactions
                        } else cur.customerTransactions
                        cur.copy(
                            stockMovements = listOf(
                                StockMovement(
                                    productId = product.id,
                                    productName = product.name,
                                    type = StockMovementType.SALE,
                                    qtyDelta = -safeQty,
                                    previousStock = product.stockQty,
                                    newStock = roundTwo((product.stockQty - qty).coerceAtLeast(0.0)),
                                    reason = "Sinchan Voice Sale $billNumber",
                                    referenceId = billNumber
                                )
                            ) + cur.stockMovements,
                            customerTransactions = nextCustTxs
                        )
                    }
                    _lastCreatedBill.value = expectedBill

                    val dispatchRes = repository.createBillWithSync(
                        uid = currentUserId,
                        cart = cart,
                        customer = customer,
                        paymentMode = mode,
                        discountAmount = 0.0,
                        paidAmountInput = paidInput,
                        notes = noteText,
                        billSequence = billCount,
                        billIdOverride = billId,
                        ledgerIdOverride = ledgerId,
                        onLaterResolved = buildAsyncSyncHandler(key)
                    )
                    dispatchRes.onSuccess { (_, outcome) ->
                        settleDispatchOutcome(key, outcome)
                    }.onFailure { err ->
                        offlineCoordinator?.markRetryableFailure(key, err.localizedMessage ?: "Sync error")
                    }
                    val synced = dispatchRes.getOrNull()?.second?.syncedToServer == true
                    val statusSuffix = if (synced) "Synced." else "Saved offline (sync pending)."
                    Result.success(
                        expectedBill.id to "Created $billNumber (₹${roundTwo(expectedBill.totalAmount)}, $mode). $statusSuffix"
                    )
                }

                else -> Result.failure(IllegalArgumentException("Unsupported voice action."))
            }
        } finally {
            synchronized(confirmingSinchanKeys) {
                confirmingSinchanKeys.remove(fp)
            }
        }
    }

    suspend fun commitNotebookImport(
        batch: com.example.data.NotebookImportBatchEntity,
        rows: List<com.example.data.NotebookImportEntryEntity>,
        usedOnlineAi: Boolean,
        onLocalAtomicCommit: suspend (List<com.example.data.NotebookImportEntryEntity>) -> Unit
    ): Result<Pair<Int, Boolean>> {
        val customersById = (customersState.value as? UiState.Success)?.data.orEmpty().associateBy { it.id }
        val eligible = rows.filter { it.status != "EXCLUDED" && it.totalAmount > 0.0 }
        for (row in eligible) {
            val cust = customersById[row.customerId]
            if (cust == null || cust.id.isBlank()) {
                return Result.failure(
                    IllegalArgumentException(
                        "Link an existing customer for ₹${row.totalAmount} (${row.customerNameRaw.ifBlank { "Unassigned" }}) before importing."
                    )
                )
            }
        }

        val idempotencyKey = IdempotencyKeys.forNotebookImport(batch.batchId)
        val preallocatedLedgerIds = eligible.associate { row ->
            row.entryId to IdempotencyKeys.forNotebookRowLedger(
                batchId = batch.batchId,
                entryId = row.entryId,
                fingerprint = row.duplicateFingerprint
            )
        }
        val reserved = offlineCoordinator?.tryReserveMutation(
            PendingSyncMutationEntity(
                idempotencyKey = idempotencyKey,
                userId = currentUserId,
                operationType = MutationOpType.NOTEBOOK_IMPORT,
                targetEntityType = "BATCH",
                targetEntityId = batch.batchId,
                secondaryEntityIdsJson = OfflineMutationPayloadCodec.encodeStringList(preallocatedLedgerIds.values.toList()),
                payloadJson = OfflineMutationPayloadCodec.encodeNotebookImport(
                    batchId = batch.batchId,
                    rows = eligible,
                    customersById = customersById,
                    preallocatedLedgerIds = preallocatedLedgerIds
                ),
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
        ) ?: true
        if (!reserved) {
            return Result.failure(IllegalStateException("Notebook batch ${batch.batchId} was already imported."))
        }

        val finalized = rows.map { row ->
            val linkedId = preallocatedLedgerIds[row.entryId].orEmpty()
            when {
                row.status == "EXCLUDED" -> row
                linkedId.isNotBlank() -> row.copy(status = "IMPORTED", linkedLedgerId = linkedId)
                else -> row.copy(status = "SKIPPED")
            }
        }
        val importedRows = finalized.filter { it.status == "IMPORTED" && it.linkedLedgerId.isNotBlank() }

        // 1. Commit Room batch, entries & SmartOperationAudit atomically BEFORE attempting remote sync
        onLocalAtomicCommit(finalized)

        // 2. Append CustomerTransactionRecord entries locally in RetailOpsStore BEFORE attempting remote sync
        if (importedRows.isNotEmpty()) {
            commitRetailOps { cur ->
                val seenKeys = cur.customerTransactions.map { it.sourceKey }.toMutableSet()
                val added = mutableListOf<CustomerTransactionRecord>()
                importedRows.forEach { row ->
                    val lid = row.linkedLedgerId
                    val srcKey = "ledger:$lid"
                    if (srcKey !in seenKeys) {
                        val cust = customersById[row.customerId]
                        val delta = com.example.core.NotebookOcrParser.computeNetDebtDelta(row)
                        val mode = row.paymentMode.uppercase()
                        added += CustomerTransactionRecord(
                            id = "tx_led_$lid",
                            sourceKey = srcKey,
                            customerId = row.customerId,
                            customerName = cust?.name ?: row.customerNameRaw,
                            txType = if (row.entryKind == "OPENING_BALANCE") "OPENING" else "PURCHASE",
                            totalAmount = roundTwo(row.totalAmount),
                            paymentMethod = mode,
                            cashAmount = if (mode == "CASH") roundTwo(row.totalAmount) else if (mode == "PARTIAL") roundTwo(row.paidAmount) else 0.0,
                            upiAmount = if (mode == "UPI") roundTwo(row.totalAmount) else 0.0,
                            creditAmount = roundTwo(delta),
                            paidAmount = if (mode == "CASH" || mode == "UPI") roundTwo(row.totalAmount) else if (mode == "PARTIAL") roundTwo(row.paidAmount) else 0.0,
                            paymentStatus = if (delta <= 0.01) "PAID" else if (row.paidAmount > 0.01) "PARTIAL" else "UNPAID",
                            note = "[NOTEBOOK_IMPORT:${batch.batchId}] ${row.productNameRaw.ifBlank { "Paper Khata Entry" }}",
                            idempotencyKey = idempotencyKey,
                            syncStatus = SyncStatus.LOCAL_QUEUED,
                            bankVerified = false
                        )
                        seenKeys.add(srcKey)
                    }
                }
                if (added.isEmpty()) cur else cur.copy(customerTransactions = added + cur.customerTransactions)
            }
        }

        // 3. Dispatch to Firestore offline cache / server asynchronously
        val dispatchRes = repository.commitNotebookImportEntriesWithSync(
            uid = currentUserId,
            batchId = batch.batchId,
            rows = importedRows,
            customersById = customersById,
            preallocatedLedgerIds = preallocatedLedgerIds,
            onLaterResolved = buildAsyncSyncHandler(idempotencyKey)
        )
        dispatchRes.onSuccess { (_, outcome) ->
            settleDispatchOutcome(idempotencyKey, outcome)
        }.onFailure { err ->
            offlineCoordinator?.markRetryableFailure(idempotencyKey, err.localizedMessage ?: "Sync error")
        }
        val synced = dispatchRes.getOrNull()?.second?.syncedToServer == true
        return Result.success(importedRows.size to synced)
    }

    fun buildBusinessContextSummary(): String {
        val a = analytics.value
        val d = detailedAnalytics.value
        val products = (productsState.value as? UiState.Success)?.data.orEmpty()
        val customers = (customersState.value as? UiState.Success)?.data.orEmpty()
        val suppliers = (suppliersState.value as? UiState.Success)?.data.orEmpty()
        return buildGroundedAiContextSummary(
            products = products,
            customers = customers,
            suppliers = suppliers,
            detailed = d,
            lowStockSuggestions = a.reorderSuggestions,
            bestSellers = a.bestSellers
        )
    }

    // --- Wave 3: Customer Loyalty & Rewards ---

    fun saveLoyaltySettings(settings: com.example.data.LoyaltySettings) {
        val sanitized = com.example.core.LoyaltyEngine.sanitizeSettings(settings)
        commitRetailOps { cur -> cur.copy(loyaltySettings = sanitized) }
        _messages.tryEmit("Loyalty program settings saved.")
    }

    /**
     * Shopkeeper-confirmed standalone loyalty redemption or adjustment.
     * Records an auditable LoyaltyEvent locally and syncs updated customer points via Wave 1 outbox.
     */
    fun confirmLoyaltyPointChange(
        customer: Customer,
        pointsDelta: Int,
        note: String,
        isRedemption: Boolean
    ) {
        if (customer.id.isBlank() || pointsDelta == 0) return
        viewModelScope.launch {
            val cleanSettings = com.example.core.LoyaltyEngine.sanitizeSettings(_retailOps.value.loyaltySettings)
            if (isRedemption) {
                val requested = kotlin.math.abs(pointsDelta)
                val check = com.example.core.LoyaltyEngine.validateStandaloneRedemption(
                    requestedPoints = requested,
                    availablePoints = customer.loyaltyPoints,
                    settings = cleanSettings
                )
                if (!check.isValid) {
                    _messages.tryEmit(check.errorMessage)
                    return@launch
                }
            }
            val newBalance = (customer.loyaltyPoints + pointsDelta).coerceAtLeast(0)
            val actualDelta = newBalance - customer.loyaltyPoints
            if (actualDelta == 0) {
                _messages.tryEmit("No change in loyalty points.")
                return@launch
            }
            val attempt = UUID.randomUUID().toString().replace("-", "").take(12)
            val idemKey = IdempotencyKeys.sha256Hex("loyalty_manual|${customer.id}|$actualDelta|${note.trim()}|$attempt")
            val updatedCustomer = customer.copy(loyaltyPoints = newBalance)
            val reserved = offlineCoordinator?.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = idemKey,
                    userId = currentUserId,
                    operationType = MutationOpType.SAVE_CUSTOMER,
                    targetEntityType = "CUSTOMER",
                    targetEntityId = customer.id,
                    payloadJson = OfflineMutationPayloadCodec.encodeCustomer(updatedCustomer).toString(),
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            ) ?: true
            if (!reserved) {
                _messages.tryEmit("Duplicate loyalty update prevented.")
                return@launch
            }

            val event = LoyaltyEvent(
                id = IdempotencyKeys.deterministicDocId("loy", idemKey),
                customerId = customer.id,
                customerName = customer.name,
                pointsDelta = actualDelta,
                type = if (isRedemption) "REDEEM" else "MANUAL_ADJUST",
                note = note.trim().ifBlank {
                    if (isRedemption) "Reward redeemed (${kotlin.math.abs(actualDelta)} pts)"
                    else "Manual adjustment"
                }.take(160),
                idempotencyKey = idemKey,
                syncStatus = SyncStatus.LOCAL_QUEUED
            )
            commitRetailOps { cur ->
                cur.copy(loyaltyEvents = listOf(event) + cur.loyaltyEvents)
            }

            repository.saveCustomerWithSync(
                uid = currentUserId,
                customer = updatedCustomer,
                onLaterResolved = { ok, err ->
                    buildAsyncSyncHandler(idemKey)(ok, err)
                    if (ok) {
                        commitRetailOps { cur ->
                            cur.copy(
                                loyaltyEvents = cur.loyaltyEvents.map { ev ->
                                    if (ev.idempotencyKey == idemKey) ev.copy(syncStatus = SyncStatus.SYNCED) else ev
                                }
                            )
                        }
                    }
                }
            ).onSuccess { (_, outcome) ->
                settleDispatchOutcome(idemKey, outcome)
                if (outcome.syncedToServer) {
                    commitRetailOps { cur ->
                        cur.copy(
                            loyaltyEvents = cur.loyaltyEvents.map { ev ->
                                if (ev.idempotencyKey == idemKey) ev.copy(syncStatus = SyncStatus.SYNCED) else ev
                            }
                        )
                    }
                }
                val suffix = if (outcome.syncedToServer) "" else " (saved offline • sync pending)"
                _messages.tryEmit("${customer.name} loyalty updated to $newBalance pts$suffix")
            }.onFailure { err ->
                offlineCoordinator?.markRetryableFailure(idemKey, err.localizedMessage ?: "Sync error")
                _messages.tryEmit("Loyalty saved locally • sync retry queued")
            }
        }
    }

    // --- Wave 3: WhatsApp Order Management ---

    fun createWhatsAppOrder(
        customerName: String,
        customerPhone: String,
        rawMessage: String,
        items: List<com.example.data.WhatsAppOrderItem>,
        unmatchedLines: List<String>,
        notes: String = "",
        linkedCustomerId: String = ""
    ): Boolean {
        val cleanPhone = com.example.core.WhatsAppOrderEngine.sanitizePhoneDigits(customerPhone)
        val cleanName = customerName.trim().ifBlank { if (cleanPhone.isNotBlank()) "WhatsApp $cleanPhone" else "WhatsApp Customer" }
        val idemKey = com.example.core.WhatsAppOrderEngine.buildIdempotencyKey(cleanPhone, rawMessage, items)
        var created = false
        commitRetailOps { cur ->
            if (cur.whatsappOrders.any { it.idempotencyKey == idemKey && it.status != com.example.data.WhatsAppOrderStatus.CANCELLED }) {
                return@commitRetailOps cur
            }
            val now = System.currentTimeMillis()
            val order = com.example.data.WhatsAppOrderRecord(
                id = IdempotencyKeys.deterministicDocId("waord", idemKey),
                orderNumber = com.example.core.WhatsAppOrderEngine.generateOrderNumber(cur.whatsappOrders, now),
                customerId = linkedCustomerId,
                customerName = cleanName,
                customerPhone = cleanPhone,
                rawMessage = rawMessage.trim().take(1500),
                items = items,
                unmatchedLines = unmatchedLines,
                estimatedTotal = com.example.core.WhatsAppOrderEngine.calculateOrderTotal(items),
                status = com.example.data.WhatsAppOrderStatus.PENDING,
                notes = notes.trim().take(300),
                createdAtMillis = now,
                updatedAtMillis = now,
                idempotencyKey = idemKey
            )
            created = true
            cur.copy(whatsappOrders = listOf(order) + cur.whatsappOrders)
        }
        _messages.tryEmit(if (created) "WhatsApp order logged locally." else "Duplicate WhatsApp order prevented.")
        return created
    }

    fun updateWhatsAppOrderStatus(orderId: String, nextStatus: com.example.data.WhatsAppOrderStatus) {
        var updated = false
        commitRetailOps { cur ->
            cur.copy(
                whatsappOrders = cur.whatsappOrders.map { ord ->
                    if (ord.id == orderId && com.example.core.WhatsAppOrderEngine.canTransition(ord.status, nextStatus)) {
                        updated = true
                        ord.copy(status = nextStatus, updatedAtMillis = System.currentTimeMillis())
                    } else ord
                }
            )
        }
        if (updated) _messages.tryEmit("Order marked ${nextStatus.label}.")
    }

    private fun markLoyaltyEventsSynced(idempotencyKeys: Set<String>) {
        if (idempotencyKeys.isEmpty()) return
        commitRetailOps { cur ->
            var changed = false
            val updated = cur.loyaltyEvents.map { ev ->
                if (ev.idempotencyKey in idempotencyKeys && ev.syncStatus != SyncStatus.SYNCED) {
                    changed = true
                    ev.copy(syncStatus = SyncStatus.SYNCED)
                } else ev
            }
            if (changed) cur.copy(loyaltyEvents = updated) else cur
        }
    }

    fun loadWhatsAppOrderIntoCart(orderId: String): Pair<Int, List<String>> {
        val order = _retailOps.value.whatsappOrders.firstOrNull { it.id == orderId } ?: return 0 to listOf("Order not found")
        val products = (productsState.value as? UiState.Success)?.data.orEmpty()
        val (cartItems, skipped) = com.example.core.WhatsAppOrderEngine.toPosCartItems(order, products)
        if (cartItems.isEmpty()) {
            _messages.tryEmit("No in-stock inventory items matched this order.")
            return 0 to skipped
        }
        _cart.value = cartItems
        _activeWhatsAppOrderId.value = order.id
        // Auto-link matching customer in POS if available
        val customers = (customersState.value as? UiState.Success)?.data.orEmpty()
        val matchedCust = customers.firstOrNull {
            (order.customerId.isNotBlank() && it.id == order.customerId) ||
                (order.customerPhone.isNotBlank() && com.example.core.WhatsAppOrderEngine.sanitizePhoneDigits(it.phone) == order.customerPhone)
        }
        if (matchedCust != null) {
            _selectedCustomer.value = matchedCust
        }
        val suffix = if (skipped.isNotEmpty()) " (${skipped.size} item warning(s))" else ""
        _messages.tryEmit("Loaded ${cartItems.size} item(s) from ${order.orderNumber} into POS cart$suffix.")
        return cartItems.size to skipped
    }

    fun linkWhatsAppOrderToBill(orderId: String, bill: Bill) {
        commitRetailOps { cur ->
            cur.copy(
                whatsappOrders = cur.whatsappOrders.map { ord ->
                    if (ord.id == orderId) {
                        ord.copy(
                            status = com.example.data.WhatsAppOrderStatus.COMPLETED,
                            linkedBillId = bill.id,
                            linkedBillNumber = bill.billNumber,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    } else ord
                }
            )
        }
    }

    fun deleteWhatsAppOrder(orderId: String) {
        commitRetailOps { cur ->
            cur.copy(whatsappOrders = cur.whatsappOrders.filterNot { it.id == orderId })
        }
        _messages.tryEmit("WhatsApp order removed.")
    }

    // --- Wave 4: Staff Attendance, Cash Drawer Shifts & Expense Budgets ---

    fun recordStaffAttendance(staff: StaffMember, status: String, note: String = "") {
        val updatedStaff = staff.copy(attendanceStatus = status.uppercase())
        saveStaff(updatedStaff)
        commitRetailOps { cur ->
            cur.copy(
                staffAttendance = com.example.core.StaffOpsEngine.upsertDailyAttendance(
                    existing = cur.staffAttendance,
                    staff = updatedStaff,
                    status = status,
                    note = note
                )
            )
        }
        _messages.tryEmit("${staff.name} marked ${status.uppercase()} for today.")
    }

    fun openCashDrawerShift(staffId: String, staffName: String, openingCash: Double, note: String = ""): Boolean {
        val result = com.example.core.StaffOpsEngine.openShift(
            existingShifts = _retailOps.value.staffShifts,
            staffId = staffId,
            staffName = staffName,
            openingCash = openingCash,
            note = note
        )
        return result.fold(
            onSuccess = { shift ->
                commitRetailOps { cur ->
                    cur.copy(staffShifts = listOf(shift) + cur.staffShifts)
                }
                _messages.tryEmit("Cash drawer shift opened (${com.example.core.formatInr(shift.openingCash, true)}).")
                true
            },
            onFailure = { err ->
                _messages.tryEmit(err.localizedMessage ?: "Could not open shift.")
                false
            }
        )
    }

    fun closeCashDrawerShift(shiftId: String, actualClosingCash: Double, note: String = ""): Boolean {
        val current = _retailOps.value.staffShifts.firstOrNull { it.id == shiftId } ?: return false
        val bills = (billsState.value as? UiState.Success)?.data.orEmpty()
        val expenses = (expensesState.value as? UiState.Success)?.data.orEmpty()
        val result = com.example.core.StaffOpsEngine.closeShift(
            shift = current,
            actualClosingCash = actualClosingCash,
            bills = bills,
            splitPayments = _retailOps.value.splitPayments,
            refunds = _retailOps.value.refundRecords,
            expenses = expenses,
            note = note
        )
        return result.fold(
            onSuccess = { closed ->
                commitRetailOps { cur ->
                    cur.copy(
                        staffShifts = cur.staffShifts.map { if (it.id == shiftId) closed else it }
                    )
                }
                val label = com.example.core.StaffOpsEngine.varianceLabel(closed.variance)
                _messages.tryEmit("Shift closed • $label")
                true
            },
            onFailure = { err ->
                _messages.tryEmit(err.localizedMessage ?: "Could not close shift.")
                false
            }
        )
    }

    fun saveExpenseBudget(category: String, monthlyLimit: Double) {
        val cleanCat = category.trim().uppercase().ifBlank { "OTHER" }
        val safeLimit = roundTwo(monthlyLimit.coerceAtLeast(0.0))
        commitRetailOps { cur ->
            val others = cur.expenseBudgets.filterNot { it.category.equals(cleanCat, ignoreCase = true) }
            val next = if (safeLimit > 0.0) {
                others + com.example.data.ExpenseCategoryBudget(cleanCat, safeLimit)
            } else others
            cur.copy(expenseBudgets = next.sortedBy { it.category })
        }
        _messages.tryEmit(
            if (safeLimit > 0.0) "Monthly budget set for $cleanCat: ${com.example.core.formatInr(safeLimit)}"
            else "Budget removed for $cleanCat."
        )
    }

    // --- Phase 11: Verified Udhaar & Transaction Acknowledgement System ---

    fun buildPendingCreditCheckoutDraft(
        paymentMode: String,
        manualDiscount: Double,
        paidAmount: Double,
        notes: String,
        dueDays: Int,
        splitCash: Double,
        splitUpi: Double,
        couponCode: String,
        couponDiscount: Double,
        pointsRedeemed: Int,
        paymentReference: String,
        partialPaidMode: String
    ): PendingCreditCheckoutDraft? {
        val customer = _selectedCustomer.value ?: return null
        val rawItems = _cart.value
        if (rawItems.isEmpty()) return null
        val latestProductsById = (productsState.value as? UiState.Success)?.data
            ?.associateBy { it.id }.orEmpty()
        val items = rawItems.map { item ->
            val fresh = latestProductsById[item.product.id]
            if (fresh != null) item.copy(product = fresh) else item
        }
        val billCount = nextInvoiceSequence((billsState.value as? UiState.Success)?.data.orEmpty())
        val previewBillNumber = "INV-${1000 + billCount}"
        val loyaltySettingsSanitized = com.example.core.LoyaltyEngine.sanitizeSettings(_retailOps.value.loyaltySettings)
        val loyaltyDiscount = if (pointsRedeemed > 0) {
            roundTwo(pointsRedeemed * loyaltySettingsSanitized.pointValueInRupees)
        } else 0.0
        val totalDiscount = roundTwo(manualDiscount + couponDiscount + loyaltyDiscount)
        val subtotal = roundTwo(items.sumOf { it.effectiveSellingPrice * it.qty })
        val safeDiscount = roundTwo(totalDiscount.coerceIn(0.0, subtotal))
        val taxableRatio = if (subtotal > 0) (subtotal - safeDiscount) / subtotal else 1.0
        val taxAmount = roundTwo(items.sumOf { (it.effectiveSellingPrice * it.qty * taxableRatio) * (it.product.gstPercent / 100.0) })
        val grandTotal = roundTwo((subtotal - safeDiscount + taxAmount).coerceAtLeast(0.0))
        val paidNow = when (paymentMode.uppercase()) {
            "CREDIT" -> 0.0
            "SPLIT" -> roundTwo((splitCash + splitUpi).coerceIn(0.0, grandTotal))
            "PARTIAL" -> roundTwo(paidAmount.coerceIn(0.0, grandTotal))
            else -> grandTotal
        }
        val newCredit = roundTwo((grandTotal - paidNow).coerceAtLeast(0.0))
        if (newCredit <= 0.01) return null
        return PendingCreditCheckoutDraft(
            attemptKey = UUID.randomUUID().toString().replace("-", "").take(16),
            paymentMode = paymentMode,
            manualDiscount = manualDiscount,
            paidAmount = paidAmount,
            notes = notes,
            dueDays = dueDays,
            splitCash = splitCash,
            splitUpi = splitUpi,
            couponCode = couponCode,
            couponDiscount = couponDiscount,
            pointsRedeemed = pointsRedeemed,
            paymentReference = paymentReference,
            partialPaidMode = partialPaidMode,
            customer = customer,
            previousOutstandingBalance = roundTwo(customer.udhaarBalance.coerceAtLeast(0.0)),
            subtotal = subtotal,
            totalDiscount = safeDiscount,
            taxAmount = taxAmount,
            grandTotal = grandTotal,
            paidNow = paidNow,
            newCreditAmount = newCredit,
            items = VerifiedUdhaarEngine.snapshotsFromCart(items),
            previewBillNumber = previewBillNumber,
            timestampMillis = System.currentTimeMillis()
        )
    }

    suspend fun hasCustomerAckPin(customerId: String): Boolean {
        val repo = smartMediaRepo ?: return false
        if (customerId.isBlank() || currentUserId.isBlank()) return false
        return repo.getCustomerAckPin(currentUserId, customerId) != null
    }

    suspend fun getCustomerAckPinLockRemainingMs(customerId: String): Long {
        val repo = smartMediaRepo ?: return 0L
        if (customerId.isBlank() || currentUserId.isBlank()) return 0L
        val stored = repo.getCustomerAckPin(currentUserId, customerId) ?: return 0L
        return (stored.lockedUntilMillis - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    suspend fun setupOrResetCustomerAckPin(customerId: String, rawPin: String): Result<Unit> {
        val repo = smartMediaRepo
            ?: return Result.failure(IllegalStateException("Local security store is not ready."))
        if (currentUserId.isBlank()) {
            return Result.failure(IllegalStateException("Shopkeeper sign-in required to set or reset Customer ACK PIN."))
        }
        val entity = CustomerAckPinEngine.createPinRecord(
            customerId = customerId,
            userId = currentUserId,
            rawPin = rawPin
        ).getOrElse { return Result.failure(it) }
        repo.saveCustomerAckPin(entity)
        return Result.success(Unit)
    }

    suspend fun verifyCustomerAckPin(customerId: String, candidatePin: String): Result<PinVerifyOutcome> {
        val repo = smartMediaRepo
            ?: return Result.failure(IllegalStateException("Local security store is not ready."))
        if (currentUserId.isBlank()) {
            return Result.failure(IllegalStateException("Authenticated session required."))
        }
        val stored = repo.getCustomerAckPin(currentUserId, customerId)
        val outcome = CustomerAckPinEngine.verifyPin(stored, candidatePin)
        when (outcome) {
            is PinVerifyOutcome.Verified -> repo.saveCustomerAckPin(outcome.updatedEntity)
            is PinVerifyOutcome.Mismatch -> repo.saveCustomerAckPin(outcome.updatedEntity)
            else -> Unit
        }
        return Result.success(outcome)
    }

    private suspend fun persistAndSyncUdhaarRecord(
        record: VerifiedUdhaarRecordEntity,
        forceUpdate: Boolean,
        customSyncKey: String = ""
    ) {
        val repo = smartMediaRepo ?: return
        val syncKey = customSyncKey.ifBlank { record.idempotencyKey }
        repo.saveVerifiedUdhaar(record)
        val reserved = offlineCoordinator?.tryReserveMutation(
            PendingSyncMutationEntity(
                idempotencyKey = syncKey,
                userId = currentUserId,
                operationType = MutationOpType.SAVE_UDHAAR_ACK,
                targetEntityType = "UDHAAR_ACK",
                targetEntityId = record.ackId,
                secondaryEntityIdsJson = OfflineMutationPayloadCodec.encodeStringList(listOf(record.billId)),
                payloadJson = OfflineMutationPayloadCodec.encodeVerifiedUdhaarRecord(record, forceUpdate = forceUpdate),
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
        ) ?: true
        if (reserved) {
            viewModelScope.launch {
                repository.saveVerifiedUdhaarWithSync(
                    uid = currentUserId,
                    record = record,
                    forceUpdate = forceUpdate,
                    onLaterResolved = { ok, err ->
                        buildAsyncSyncHandler(syncKey)(ok, err)
                        if (ok) {
                            viewModelScope.launch { repo.markVerifiedUdhaarSynced(record.ackId, SyncStatus.SYNCED) }
                        }
                    }
                ).onSuccess { outcome ->
                    settleDispatchOutcome(syncKey, outcome)
                    if (outcome.syncedToServer) {
                        repo.markVerifiedUdhaarSynced(record.ackId, SyncStatus.SYNCED)
                    }
                }.onFailure { err ->
                    offlineCoordinator?.markRetryableFailure(syncKey, err.localizedMessage ?: "Sync error")
                }
            }
        }
    }

    suspend fun commitCreditCheckoutWithUdhaarAck(
        draft: PendingCreditCheckoutDraft,
        ackMethod: String,
        signatureBitmap: Bitmap?,
        consentStatement: String,
        customerAcknowledged: Boolean,
        shopkeeperConfirmed: Boolean,
        saveAsUnverified: Boolean,
        customerDeclined: Boolean,
        cancelWithoutCredit: Boolean,
        notes: String = ""
    ): Result<Pair<Bill?, VerifiedUdhaarRecordEntity?>> {
        if (customerDeclined && cancelWithoutCredit) {
            _messages.tryEmit("Credit bill cancelled — no udhaar or bill was created.")
            return Result.success(null to null)
        }
        val repo = smartMediaRepo
            ?: return Result.failure(IllegalStateException("Local Verified Udhaar storage is not initialized."))
        if (currentUserId.isBlank()) {
            return Result.failure(IllegalStateException("Authenticated shopkeeper session required."))
        }

        // Validate signature / method BEFORE creating the bill so failed validation never creates partial credit!
        if (!customerDeclined && !saveAsUnverified && shopkeeperConfirmed) {
            if (ackMethod == UdhaarAckMethod.DIGITAL_SIGNATURE && signatureBitmap == null) {
                return Result.failure(IllegalArgumentException("Customer signature is required for Digital Signature verification."))
            }
            if (ackMethod !in listOf(UdhaarAckMethod.DIGITAL_SIGNATURE, UdhaarAckMethod.CUSTOMER_PIN)) {
                return Result.failure(IllegalArgumentException("Select Digital Signature or Customer ACK PIN to verify."))
            }
        }

        val loyaltySettingsSanitized = com.example.core.LoyaltyEngine.sanitizeSettings(_retailOps.value.loyaltySettings)
        val loyaltyDiscount = if (draft.pointsRedeemed > 0) {
            roundTwo(draft.pointsRedeemed * loyaltySettingsSanitized.pointValueInRupees)
        } else 0.0
        val createdBill = executeCheckoutInternal(
            paymentMode = draft.paymentMode,
            discountAmount = roundTwo((draft.totalDiscount - draft.couponDiscount - loyaltyDiscount).coerceAtLeast(0.0)),
            paidAmount = draft.paidAmount,
            notes = draft.notes,
            dueDays = draft.dueDays,
            splitCash = draft.splitCash,
            splitUpi = draft.splitUpi,
            couponCode = draft.couponCode,
            couponDiscount = draft.couponDiscount,
            pointsRedeemed = draft.pointsRedeemed,
            paymentReference = draft.paymentReference,
            partialPaidMode = draft.partialPaidMode,
            clientAttemptKey = draft.attemptKey,
            suppressLastCreatedBill = true
        ) ?: return Result.failure(IllegalStateException("Could not save credit bill — cart empty or checkout busy."))

        val sigInfo = if (ackMethod == UdhaarAckMethod.DIGITAL_SIGNATURE && signatureBitmap != null && !customerDeclined && !saveAsUnverified) {
            repo.saveSignatureBitmap(signatureBitmap)
        } else null

        val now = System.currentTimeMillis()
        val ackId = IdempotencyKeys.forUdhaarAck(createdBill.id, 1, draft.attemptKey)
        val recordRes = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = ackId,
            userId = currentUserId,
            billId = createdBill.id,
            billNumber = createdBill.billNumber,
            billVersion = 1,
            customer = draft.customer,
            items = draft.items,
            subtotal = createdBill.subtotal,
            discountAmount = createdBill.discount,
            taxAmount = createdBill.taxAmount,
            totalBillAmount = createdBill.totalAmount,
            paidAtBillTime = createdBill.paidAmount,
            previousOutstandingBalance = draft.previousOutstandingBalance,
            newCreditAmount = createdBill.dueAmount,
            ackMethod = ackMethod,
            customerAcknowledged = customerAcknowledged,
            customerDeclined = customerDeclined,
            saveAsUnverified = saveAsUnverified,
            consentStatement = consentStatement,
            signatureRelativePath = sigInfo?.relativePath.orEmpty(),
            signatureSha256 = sigInfo?.sha256Hash.orEmpty(),
            customerAckAtMillis = if (customerAcknowledged || customerDeclined) now else 0L,
            shopkeeperUid = if (shopkeeperConfirmed) currentUserId else "",
            shopkeeperEmail = if (shopkeeperConfirmed) currentUserEmail else "",
            shopkeeperConfirmedAtMillis = if (shopkeeperConfirmed) now else 0L,
            notes = notes,
            nowMillis = now
        )
        val record = recordRes.getOrElse { return Result.failure(it) }
        persistAndSyncUdhaarRecord(record, forceUpdate = false)
        _messages.tryEmit(
            when (record.status) {
                UdhaarAckStatus.VERIFIED -> "${createdBill.billNumber} saved with Verified Udhaar (${record.receiptNumber})."
                UdhaarAckStatus.UNVERIFIED -> "${createdBill.billNumber} saved as Unverified Credit."
                UdhaarAckStatus.CUSTOMER_DECLINED -> "${createdBill.billNumber} saved • Customer declined ack."
                else -> "${createdBill.billNumber} saved • Pending shopkeeper confirmation."
            }
        )
        return Result.success(createdBill to record)
    }

    suspend fun acknowledgeExistingCreditBill(
        bill: Bill,
        customer: Customer,
        ackMethod: String,
        signatureBitmap: Bitmap?,
        consentStatement: String,
        customerAcknowledged: Boolean,
        shopkeeperConfirmed: Boolean,
        saveAsUnverified: Boolean,
        customerDeclined: Boolean,
        notes: String = ""
    ): Result<VerifiedUdhaarRecordEntity> {
        val repo = smartMediaRepo
            ?: return Result.failure(IllegalStateException("Local Verified Udhaar storage is not initialized."))
        if (bill.dueAmount <= 0.01) {
            return Result.failure(IllegalArgumentException("Bill ${bill.billNumber} has no remaining credit due."))
        }
        val existingLatest = _verifiedUdhaarRecords.value
            .filter { it.billId == bill.id && it.status != UdhaarAckStatus.SUPERSEDED }
            .maxByOrNull { it.billVersion }

        if (existingLatest != null && existingLatest.status == UdhaarAckStatus.VERIFIED) {
            return Result.failure(IllegalStateException("Bill ${bill.billNumber} already has a Verified Udhaar acknowledgement (${existingLatest.receiptNumber})."))
        }

        val sigInfo = if (ackMethod == UdhaarAckMethod.DIGITAL_SIGNATURE && signatureBitmap != null && !customerDeclined && !saveAsUnverified) {
            repo.saveSignatureBitmap(signatureBitmap)
        } else null

        val now = System.currentTimeMillis()
        if (existingLatest != null) {
            val prevStatus = existingLatest.status
            val nextStatus = when {
                customerDeclined -> UdhaarAckStatus.CUSTOMER_DECLINED
                saveAsUnverified -> UdhaarAckStatus.UNVERIFIED
                customerAcknowledged && shopkeeperConfirmed -> UdhaarAckStatus.VERIFIED
                customerAcknowledged -> UdhaarAckStatus.PENDING
                else -> UdhaarAckStatus.UNVERIFIED
            }
            if (nextStatus == UdhaarAckStatus.VERIFIED &&
                ackMethod == UdhaarAckMethod.DIGITAL_SIGNATURE &&
                sigInfo == null &&
                existingLatest.signatureRelativePath.isBlank()
            ) {
                return Result.failure(IllegalArgumentException("Customer signature is required for Digital Signature verification."))
            }
            val updated = existingLatest.copy(
                status = nextStatus,
                ackMethod = if (customerDeclined) UdhaarAckMethod.CUSTOMER_DECLINED else ackMethod,
                signatureRelativePath = sigInfo?.relativePath ?: existingLatest.signatureRelativePath,
                signatureSha256 = sigInfo?.sha256Hash ?: existingLatest.signatureSha256,
                customerAckAtMillis = if (customerAcknowledged || customerDeclined) now else existingLatest.customerAckAtMillis,
                shopkeeperUid = if (shopkeeperConfirmed) currentUserId else existingLatest.shopkeeperUid,
                shopkeeperEmail = if (shopkeeperConfirmed) currentUserEmail else existingLatest.shopkeeperEmail,
                shopkeeperConfirmedAtMillis = if (shopkeeperConfirmed) now else existingLatest.shopkeeperConfirmedAtMillis,
                notes = notes.trim().ifBlank { existingLatest.notes }.take(240),
                syncStatus = SyncStatus.LOCAL_QUEUED,
                updatedAtMillis = now
            )
            val updateKey = IdempotencyKeys.sha256Hex("uack_upd|${updated.ackId}|$prevStatus|$nextStatus|$now")
            persistAndSyncUdhaarRecord(updated, forceUpdate = true, customSyncKey = updateKey)
            _messages.tryEmit("Updated ${updated.receiptNumber} -> ${UdhaarAckStatus.displayLabel(updated.status)}.")
            return Result.success(updated)
        }

        val products = (productsState.value as? UiState.Success)?.data.orEmpty()
        val prevDue = roundTwo((customer.udhaarBalance - bill.dueAmount).coerceAtLeast(0.0))
        val ackId = IdempotencyKeys.forUdhaarAck(bill.id, 1, UUID.randomUUID().toString().take(12))
        val record = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = ackId,
            userId = currentUserId,
            billId = bill.id,
            billNumber = bill.billNumber,
            billVersion = 1,
            customer = customer,
            items = VerifiedUdhaarEngine.snapshotsFromBill(bill, products),
            subtotal = bill.subtotal,
            discountAmount = bill.discount,
            taxAmount = bill.taxAmount,
            totalBillAmount = bill.totalAmount,
            paidAtBillTime = bill.paidAmount,
            previousOutstandingBalance = prevDue,
            newCreditAmount = bill.dueAmount,
            ackMethod = ackMethod,
            customerAcknowledged = customerAcknowledged,
            customerDeclined = customerDeclined,
            saveAsUnverified = saveAsUnverified,
            consentStatement = consentStatement,
            signatureRelativePath = sigInfo?.relativePath.orEmpty(),
            signatureSha256 = sigInfo?.sha256Hash.orEmpty(),
            customerAckAtMillis = if (customerAcknowledged || customerDeclined) now else 0L,
            shopkeeperUid = if (shopkeeperConfirmed) currentUserId else "",
            shopkeeperEmail = if (shopkeeperConfirmed) currentUserEmail else "",
            shopkeeperConfirmedAtMillis = if (shopkeeperConfirmed) now else 0L,
            notes = notes,
            nowMillis = now
        ).getOrElse { return Result.failure(it) }

        persistAndSyncUdhaarRecord(record, forceUpdate = false)
        _messages.tryEmit("Saved ${record.receiptNumber} (${UdhaarAckStatus.displayLabel(record.status)}).")
        return Result.success(record)
    }

    suspend fun confirmPendingUdhaarAsShopkeeper(record: VerifiedUdhaarRecordEntity): Result<VerifiedUdhaarRecordEntity> {
        if (currentUserId.isBlank()) {
            return Result.failure(IllegalStateException("Shopkeeper sign-in required."))
        }
        if (record.status != UdhaarAckStatus.PENDING || record.customerAckAtMillis <= 0L) {
            return Result.failure(IllegalStateException("Record must have customer acknowledgement before shopkeeper confirmation."))
        }
        val now = System.currentTimeMillis()
        val updated = record.copy(
            status = UdhaarAckStatus.VERIFIED,
            shopkeeperUid = currentUserId,
            shopkeeperEmail = currentUserEmail,
            shopkeeperConfirmedAtMillis = now,
            updatedAtMillis = now,
            syncStatus = SyncStatus.LOCAL_QUEUED
        )
        val syncKey = IdempotencyKeys.sha256Hex("uack_confirm|${record.ackId}|$now")
        persistAndSyncUdhaarRecord(updated, forceUpdate = true, customSyncKey = syncKey)
        _messages.tryEmit("Shopkeeper confirmed ${updated.receiptNumber}.")
        return Result.success(updated)
    }

    suspend fun reviseAndSupersedeUdhaarBill(
        previousRecord: VerifiedUdhaarRecordEntity,
        updatedItems: List<UdhaarItemSnapshot>,
        updatedDiscount: Double,
        updatedPaidAtBill: Double,
        reason: String
    ): Result<VerifiedUdhaarRecordEntity> {
        val repo = smartMediaRepo
            ?: return Result.failure(IllegalStateException("Local Verified Udhaar storage is not initialized."))
        if (updatedItems.isEmpty()) {
            return Result.failure(IllegalArgumentException("Revised bill must contain at least one item."))
        }
        val cleanReason = reason.trim()
        if (cleanReason.length < 3) {
            return Result.failure(IllegalArgumentException("Enter a brief reason for this bill revision."))
        }
        val subtotal = roundTwo(updatedItems.sumOf { it.lineTotal })
        val safeDiscount = roundTwo(updatedDiscount.coerceIn(0.0, subtotal))
        val taxableRatio = if (subtotal > 0.0) (subtotal - safeDiscount) / subtotal else 1.0
        val tax = roundTwo(updatedItems.sumOf { (it.lineTotal * taxableRatio) * (it.gstPercent / 100.0) })
        val total = roundTwo((subtotal - safeDiscount + tax).coerceAtLeast(0.0))
        val safePaid = roundTwo(updatedPaidAtBill.coerceIn(0.0, total))
        val newCredit = roundTwo((total - safePaid).coerceAtLeast(0.0))
        if (newCredit <= 0.01) {
            return Result.failure(IllegalArgumentException("Revised bill credit must be greater than ₹0."))
        }

        val now = System.currentTimeMillis()
        val nextVer = previousRecord.billVersion + 1
        val newAckId = IdempotencyKeys.forUdhaarAck(previousRecord.billId, nextVer, UUID.randomUUID().toString().take(12))
        val (supersededOld, newPending) = VerifiedUdhaarEngine.createSupersededRevision(
            previousRecord = previousRecord,
            newAckId = newAckId,
            updatedItems = updatedItems,
            updatedSubtotal = subtotal,
            updatedDiscount = safeDiscount,
            updatedTax = tax,
            updatedTotalBillAmount = total,
            updatedPaidAtBillTime = safePaid,
            updatedNewCreditAmount = newCredit,
            reason = cleanReason,
            nowMillis = now
        )
        repo.supersedeAndSaveNewVersion(supersededOld, newPending)

        val supKey = IdempotencyKeys.sha256Hex("uack_sup|${supersededOld.ackId}|$newAckId")
        persistAndSyncUdhaarRecord(supersededOld, forceUpdate = true, customSyncKey = supKey)
        persistAndSyncUdhaarRecord(newPending, forceUpdate = false)

        _messages.tryEmit("Created v${newPending.billVersion} (${newPending.receiptNumber}). Previous v${previousRecord.billVersion} marked Superseded.")
        return Result.success(newPending)
    }

    suspend fun raiseUdhaarDispute(
        record: VerifiedUdhaarRecordEntity,
        category: String,
        description: String
    ): Result<UdhaarDisputeEntity> {
        val repo = smartMediaRepo
            ?: return Result.failure(IllegalStateException("Local Verified Udhaar storage is not initialized."))
        val attempt = UUID.randomUUID().toString().replace("-", "").take(12)
        val disputeId = IdempotencyKeys.forUdhaarDispute(record.ackId, attempt)
        val dispute = VerifiedUdhaarEngine.createDisputeRecord(
            disputeId = disputeId,
            userId = currentUserId,
            record = record,
            category = category,
            description = description
        ).getOrElse { return Result.failure(it) }

        repo.saveDispute(dispute)
        val reserved = offlineCoordinator?.tryReserveMutation(
            PendingSyncMutationEntity(
                idempotencyKey = dispute.idempotencyKey,
                userId = currentUserId,
                operationType = MutationOpType.SAVE_UDHAAR_DISPUTE,
                targetEntityType = "UDHAAR_DISPUTE",
                targetEntityId = dispute.disputeId,
                secondaryEntityIdsJson = OfflineMutationPayloadCodec.encodeStringList(listOf(dispute.ackId)),
                payloadJson = OfflineMutationPayloadCodec.encodeUdhaarDispute(dispute, forceUpdate = false),
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
        ) ?: true
        if (reserved) {
            viewModelScope.launch {
                repository.saveUdhaarDisputeWithSync(
                    uid = currentUserId,
                    dispute = dispute,
                    forceUpdate = false,
                    onLaterResolved = { ok, err ->
                        buildAsyncSyncHandler(dispute.idempotencyKey)(ok, err)
                        if (ok) viewModelScope.launch { repo.markDisputeSynced(dispute.disputeId) }
                    }
                ).onSuccess { outcome ->
                    settleDispatchOutcome(dispute.idempotencyKey, outcome)
                    if (outcome.syncedToServer) repo.markDisputeSynced(dispute.disputeId)
                }.onFailure { err ->
                    offlineCoordinator?.markRetryableFailure(dispute.idempotencyKey, err.localizedMessage ?: "Sync error")
                }
            }
        }
        _messages.tryEmit("Dispute logged for ${record.billNumber}. Financial balance unchanged.")
        return Result.success(dispute)
    }

    suspend fun updateUdhaarDisputeStatus(
        dispute: UdhaarDisputeEntity,
        nextStatus: String,
        resolutionNotes: String
    ): Result<UdhaarDisputeEntity> {
        val repo = smartMediaRepo
            ?: return Result.failure(IllegalStateException("Local Verified Udhaar storage is not initialized."))
        val now = System.currentTimeMillis()
        val updated = VerifiedUdhaarEngine.updateDisputeStatus(
            dispute = dispute,
            nextStatus = nextStatus,
            resolutionNotes = resolutionNotes,
            nowMillis = now
        )
        repo.saveDispute(updated)
        val syncKey = IdempotencyKeys.sha256Hex("udisp_upd|${updated.disputeId}|$nextStatus|$now")
        val reserved = offlineCoordinator?.tryReserveMutation(
            PendingSyncMutationEntity(
                idempotencyKey = syncKey,
                userId = currentUserId,
                operationType = MutationOpType.SAVE_UDHAAR_DISPUTE,
                targetEntityType = "UDHAAR_DISPUTE",
                targetEntityId = updated.disputeId,
                secondaryEntityIdsJson = OfflineMutationPayloadCodec.encodeStringList(listOf(updated.ackId)),
                payloadJson = OfflineMutationPayloadCodec.encodeUdhaarDispute(updated, forceUpdate = true),
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
        ) ?: true
        if (reserved) {
            viewModelScope.launch {
                repository.saveUdhaarDisputeWithSync(
                    uid = currentUserId,
                    dispute = updated,
                    forceUpdate = true,
                    onLaterResolved = { ok, err ->
                        buildAsyncSyncHandler(syncKey)(ok, err)
                        if (ok) viewModelScope.launch { repo.markDisputeSynced(updated.disputeId) }
                    }
                ).onSuccess { outcome ->
                    settleDispatchOutcome(syncKey, outcome)
                    if (outcome.syncedToServer) repo.markDisputeSynced(updated.disputeId)
                }.onFailure { err ->
                    offlineCoordinator?.markRetryableFailure(syncKey, err.localizedMessage ?: "Sync error")
                }
            }
        }
        _messages.tryEmit("Dispute marked ${UdhaarDisputeStatus.displayLabel(updated.status)}.")
        return Result.success(updated)
    }
}


