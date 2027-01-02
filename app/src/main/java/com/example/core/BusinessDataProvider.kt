package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.DetectedUpiPayment
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.Product
import com.example.data.PurchaseOrder
import com.example.data.RetailOpsSnapshot
import com.example.data.Supplier
import com.example.data.UdhaarDisputeEntity
import com.example.data.UpiPaymentSnapshot
import com.example.data.VerifiedUdhaarRecordEntity

/**
 * Component 1 of the Sinchan Business Brain: BusinessDataProvider.
 * Assembles one verified, immutable local snapshot from existing repositories/stores
 * and reuses Phase 6 SmartDashboardEngine directly so financial figures never diverge.
 */
object BusinessDataProvider {

    fun buildContext(
        products: List<Product>,
        bills: List<Bill>,
        customers: List<Customer>,
        ledger: List<LedgerEntry>,
        suppliers: List<Supplier>,
        purchaseOrders: List<PurchaseOrder>,
        expenses: List<Expense>,
        retailOps: RetailOpsSnapshot,
        upiOps: UpiPaymentSnapshot,
        syncSummary: OfflineSyncSummary,
        existingDashboardSnapshot: SmartDashboardSnapshot? = null,
        inventoryIntelPrefs: InventoryIntelPreferences = InventoryIntelPreferences(),
        customerIntelPrefs: CustomerIntelPreferences = CustomerIntelPreferences(),
        customerIntelDateRange: CustomerIntelDateRange = CustomerIntelDateRange.LAST_30D,
        customerIntelCustomStartIso: String = "",
        customerIntelCustomEndIso: String = "",
        isOffline: Boolean = false,
        isLoading: Boolean = false,
        errorMessage: String? = null,
        nowMs: Long = System.currentTimeMillis(),
        verifiedUdhaarRecords: List<VerifiedUdhaarRecordEntity> = emptyList(),
        udhaarDisputes: List<UdhaarDisputeEntity> = emptyList()
    ): BiBusinessContext {
        val dash = existingDashboardSnapshot ?: buildSmartDashboardSnapshot(
            products = products,
            bills = bills,
            customers = customers,
            ledger = ledger,
            suppliers = suppliers,
            purchaseOrders = purchaseOrders,
            expenses = expenses,
            batches = retailOps.stockBatches,
            refunds = retailOps.refundRecords,
            supplierPayments = retailOps.supplierPayments,
            splitPayments = retailOps.splitPayments,
            staffShifts = retailOps.staffShifts,
            detectedUpiPayments = upiOps.detectedPayments,
            syncSummary = syncSummary,
            isLoading = isLoading,
            isOffline = isOffline,
            errorMessage = errorMessage,
            nowMs = nowMs
        )

        return BiBusinessContext(
            products = products,
            bills = bills,
            customers = customers,
            ledger = ledger,
            suppliers = suppliers,
            purchaseOrders = purchaseOrders,
            expenses = expenses,
            batches = retailOps.stockBatches,
            movements = retailOps.stockMovements,
            refunds = retailOps.refundRecords,
            supplierPayments = retailOps.supplierPayments,
            splitPayments = retailOps.splitPayments,
            staffShifts = retailOps.staffShifts,
            detectedUpiPayments = upiOps.detectedPayments,
            customerTransactions = retailOps.customerTransactions,
            loyaltyEvents = retailOps.loyaltyEvents,
            loyaltySettings = retailOps.loyaltySettings,
            syncSummary = syncSummary,
            dashboardSnapshot = dash,
            inventoryIntelPrefs = inventoryIntelPrefs,
            customerIntelPrefs = customerIntelPrefs,
            customerIntelDateRange = customerIntelDateRange,
            customerIntelCustomStartIso = customerIntelCustomStartIso,
            customerIntelCustomEndIso = customerIntelCustomEndIso,
            isOffline = isOffline,
            isLoading = isLoading,
            errorMessage = errorMessage,
            nowMs = nowMs,
            verifiedUdhaarRecords = verifiedUdhaarRecords,
            udhaarDisputes = udhaarDisputes
        )
    }

    /** Convenience overload for direct unit testing without wrapper snapshots. */
    fun buildContextFromRaw(
        products: List<Product> = emptyList(),
        bills: List<Bill> = emptyList(),
        customers: List<Customer> = emptyList(),
        ledger: List<LedgerEntry> = emptyList(),
        suppliers: List<Supplier> = emptyList(),
        purchaseOrders: List<PurchaseOrder> = emptyList(),
        expenses: List<Expense> = emptyList(),
        retailOps: RetailOpsSnapshot = RetailOpsSnapshot(),
        detectedUpiPayments: List<DetectedUpiPayment> = emptyList(),
        syncSummary: OfflineSyncSummary = OfflineSyncSummary(),
        inventoryIntelPrefs: InventoryIntelPreferences = InventoryIntelPreferences(),
        customerIntelPrefs: CustomerIntelPreferences = CustomerIntelPreferences(),
        customerIntelDateRange: CustomerIntelDateRange = CustomerIntelDateRange.LAST_30D,
        customerIntelCustomStartIso: String = "",
        customerIntelCustomEndIso: String = "",
        isOffline: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
        verifiedUdhaarRecords: List<VerifiedUdhaarRecordEntity> = emptyList(),
        udhaarDisputes: List<UdhaarDisputeEntity> = emptyList()
    ): BiBusinessContext = buildContext(
        products = products,
        bills = bills,
        customers = customers,
        ledger = ledger,
        suppliers = suppliers,
        purchaseOrders = purchaseOrders,
        expenses = expenses,
        retailOps = retailOps,
        upiOps = UpiPaymentSnapshot(detectedPayments = detectedUpiPayments),
        syncSummary = syncSummary,
        existingDashboardSnapshot = null,
        inventoryIntelPrefs = inventoryIntelPrefs,
        customerIntelPrefs = customerIntelPrefs,
        customerIntelDateRange = customerIntelDateRange,
        customerIntelCustomStartIso = customerIntelCustomStartIso,
        customerIntelCustomEndIso = customerIntelCustomEndIso,
        isOffline = isOffline,
        nowMs = nowMs,
        verifiedUdhaarRecords = verifiedUdhaarRecords,
        udhaarDisputes = udhaarDisputes
    )
}
