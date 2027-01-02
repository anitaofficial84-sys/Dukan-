package com.example.data

import java.util.UUID

data class StockBatch(
    val id: String = UUID.randomUUID().toString(),
    val productId: String = "",
    val batchNo: String = "",
    val expiryDate: String = "",
    val qtyRemaining: Double = 0.0,
    val purchasePrice: Double = 0.0,
    val receivedAtMillis: Long = System.currentTimeMillis(),
    val supplierName: String = "",
    val poId: String = ""
)

enum class StockMovementType {
    PURCHASE,
    SALE,
    RETURN,
    EXCHANGE,
    DAMAGED,
    EXPIRED,
    MANUAL_ADJUSTMENT
}

data class StockMovement(
    val id: String = UUID.randomUUID().toString(),
    val productId: String = "",
    val productName: String = "",
    val type: StockMovementType = StockMovementType.MANUAL_ADJUSTMENT,
    val qtyDelta: Double = 0.0,
    val previousStock: Double = 0.0,
    val newStock: Double = 0.0,
    val batchNo: String = "",
    val reason: String = "",
    val referenceId: String = "",
    val timestampMillis: Long = System.currentTimeMillis()
)

data class RefundRecord(
    val id: String = UUID.randomUUID().toString(),
    val billId: String = "",
    val billNumber: String = "",
    val customerId: String = "",
    val customerName: String = "Walk-in",
    val type: String = "RETURN",
    val refundAmount: Double = 0.0,
    val udhaarReduced: Double = 0.0,
    val paymentMode: String = "CASH",
    val note: String = "",
    val timestampMillis: Long = System.currentTimeMillis()
)

data class SupplierPayment(
    val id: String = UUID.randomUUID().toString(),
    val supplierId: String = "",
    val supplierName: String = "",
    val amount: Double = 0.0,
    val paymentMode: String = "UPI",
    val note: String = "",
    val poNumber: String = "",
    val timestampMillis: Long = System.currentTimeMillis()
)

data class SplitPaymentRecord(
    val billId: String = "",
    val billNumber: String = "",
    val customerId: String = "",
    val cashAmount: Double = 0.0,
    val upiAmount: Double = 0.0,
    val creditAmount: Double = 0.0,
    val couponCode: String = "",
    val couponDiscount: Double = 0.0,
    val pointsRedeemed: Int = 0,
    val paymentReference: String = "",
    val timestampMillis: Long = System.currentTimeMillis()
)

/**
 * Universal immutable customer transaction record preserving Cash, UPI, Credit,
 * Split, Payment, Refund, Opening Balance, and Auditable Adjustment events.
 */
data class CustomerTransactionRecord(
    val id: String = UUID.randomUUID().toString(),
    val sourceKey: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val billId: String = "",
    val billNumber: String = "",
    val txType: String = "PURCHASE", // PURCHASE, PAYMENT, REFUND, OPENING, ADJUSTMENT_CREDIT, ADJUSTMENT_DEBIT
    val timestampMillis: Long = System.currentTimeMillis(),
    val itemsSummary: List<String> = emptyList(),
    val subtotal: Double = 0.0,
    val discount: Double = 0.0,
    val taxAmount: Double = 0.0,
    val totalAmount: Double = 0.0,
    val paymentMethod: String = "CASH", // CASH, UPI, CREDIT, SPLIT_CASH_UPI, SPLIT_CASH_CREDIT, SPLIT_UPI_CREDIT, SPLIT_CASH_UPI_CREDIT
    val cashAmount: Double = 0.0,
    val upiAmount: Double = 0.0,
    val creditAmount: Double = 0.0,
    val paidAmount: Double = 0.0,
    val refundAmount: Double = 0.0,
    val creditReversedAmount: Double = 0.0,
    val paymentStatus: String = "PAID", // PAID, PARTIAL, UNPAID, REFUNDED, ADJUSTED
    val paymentReference: String = "",
    val note: String = "",
    val dueDays: Int = 0,
    val isAdjustment: Boolean = false,
    val reversesTxId: String = "",
    val idempotencyKey: String = "",
    val syncStatus: String = "SYNCED",
    val bankVerified: Boolean = false
)

data class DiscountCoupon(
    val id: String = UUID.randomUUID().toString(),
    val code: String = "",
    val discountPercent: Double = 0.0,
    val flatDiscount: Double = 0.0,
    val minBillAmount: Double = 0.0,
    val isActive: Boolean = true
)

data class LoyaltySettings(
    val enabled: Boolean = true,
    val earnPointsPer100Rs: Int = 1,
    val minBillAmountForEarn: Double = 100.0,
    val pointValueInRupees: Double = 1.0,
    val maxRedeemPercentOfBill: Int = 50
)

data class LoyaltyEvent(
    val id: String = UUID.randomUUID().toString(),
    val customerId: String = "",
    val customerName: String = "",
    val pointsDelta: Int = 0,
    val type: String = "EARN", // EARN | REDEEM | REVERSAL_RETURN | REVERSAL_REDEEM | MANUAL_ADJUST
    val billNumber: String = "",
    val billId: String = "",
    val note: String = "",
    val timestampMillis: Long = System.currentTimeMillis(),
    val idempotencyKey: String = "",
    val reversesEventId: String = "",
    val syncStatus: String = "SYNCED"
)

enum class WhatsAppOrderStatus(val label: String) {
    PENDING("Pending"),
    CONFIRMED("Confirmed"),
    PACKED("Packed"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled")
}

data class WhatsAppOrderItem(
    val productId: String = "",
    val name: String = "",
    val variant: String = "",
    val unit: String = "pcs",
    val qty: Double = 1.0,
    val unitPrice: Double = 0.0,
    val matchedFromInventory: Boolean = false
)

data class WhatsAppOrderRecord(
    val id: String = UUID.randomUUID().toString(),
    val orderNumber: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val customerPhone: String = "",
    val rawMessage: String = "",
    val items: List<WhatsAppOrderItem> = emptyList(),
    val unmatchedLines: List<String> = emptyList(),
    val estimatedTotal: Double = 0.0,
    val status: WhatsAppOrderStatus = WhatsAppOrderStatus.PENDING,
    val linkedBillId: String = "",
    val linkedBillNumber: String = "",
    val notes: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val idempotencyKey: String = ""
)

data class StaffAttendanceEntry(
    val id: String = UUID.randomUUID().toString(),
    val staffId: String = "",
    val staffName: String = "",
    val dateIso: String = "", // yyyy-MM-dd
    val status: String = "PRESENT", // PRESENT | ABSENT | LEAVE
    val note: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class StaffShiftRecord(
    val id: String = UUID.randomUUID().toString(),
    val staffId: String = "",
    val staffName: String = "Owner",
    val dateIso: String = "",
    val openedAtMillis: Long = System.currentTimeMillis(),
    val closedAtMillis: Long = 0L,
    val openingCash: Double = 0.0,
    val cashSalesIn: Double = 0.0,
    val cashRefundsOut: Double = 0.0,
    val cashExpensesOut: Double = 0.0,
    val expectedClosingCash: Double = 0.0,
    val actualClosingCash: Double = 0.0,
    val variance: Double = 0.0,
    val status: String = "OPEN", // OPEN | CLOSED
    val note: String = "",
    val idempotencyKey: String = ""
)

data class ExpenseCategoryBudget(
    val category: String = "OTHER",
    val monthlyLimit: Double = 0.0
)

data class RetailOpsSnapshot(
    val stockBatches: List<StockBatch> = emptyList(),
    val stockMovements: List<StockMovement> = emptyList(),
    val refundRecords: List<RefundRecord> = emptyList(),
    val supplierPayments: List<SupplierPayment> = emptyList(),
    val splitPayments: List<SplitPaymentRecord> = emptyList(),
    val coupons: List<DiscountCoupon> = emptyList(),
    val loyaltyEvents: List<LoyaltyEvent> = emptyList(),
    val expiredQtyByProductId: Map<String, Double> = emptyMap(),
    val customerTransactions: List<CustomerTransactionRecord> = emptyList(),
    val customerLedgerMigratedVersion: Int = 0,
    val loyaltySettings: LoyaltySettings = LoyaltySettings(),
    val whatsappOrders: List<WhatsAppOrderRecord> = emptyList(),
    val staffAttendance: List<StaffAttendanceEntry> = emptyList(),
    val staffShifts: List<StaffShiftRecord> = emptyList(),
    val expenseBudgets: List<ExpenseCategoryBudget> = emptyList()
)

data class ParsedPoInvoiceDraft(
    val supplierName: String = "",
    val invoiceRef: String = "",
    val items: List<PoLineParsed> = emptyList(),
    val rawNotes: String = ""
)

data class BackupRestorePreview(
    val schemaVersion: Int = 1,
    val exportedAtMillis: Long = 0L,
    val shopName: String = "",
    val productCount: Int = 0,
    val newProductCount: Int = 0,
    val duplicateProductCount: Int = 0,
    val billCount: Int = 0,
    val newBillCount: Int = 0,
    val customerCount: Int = 0,
    val newCustomerCount: Int = 0,
    val supplierCount: Int = 0,
    val newSupplierCount: Int = 0,
    val purchaseOrderCount: Int = 0,
    val expenseCount: Int = 0,
    val staffCount: Int = 0,
    val ledgerCount: Int = 0,
    val stockBatchCount: Int = 0,
    val stockMovementCount: Int = 0,
    val refundCount: Int = 0,
    val supplierPaymentCount: Int = 0,
    val orderListCount: Int = 0,
    val warnings: List<String> = emptyList(),
    val upiAuditCount: Int = 0,
    val upiDetectedCount: Int = 0,
    val collisionBillCount: Int = 0,
    val pendingSyncRecordCount: Int = 0,
    val ledgerDuplicateCount: Int = 0,
    val newLedgerCount: Int = 0,
    val loyaltyEventCount: Int = 0,
    val whatsappOrderCount: Int = 0,
    val staffAttendanceCount: Int = 0,
    val staffShiftCount: Int = 0,
    val expenseBudgetCount: Int = 0
)

data class ShopBackupBundle(
    val schemaVersion: Int = 2,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val shop: ShopSettings = ShopSettings(),
    val products: List<Product> = emptyList(),
    val bills: List<Bill> = emptyList(),
    val customers: List<Customer> = emptyList(),
    val ledger: List<LedgerEntry> = emptyList(),
    val suppliers: List<Supplier> = emptyList(),
    val purchaseOrders: List<PurchaseOrder> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val staff: List<StaffMember> = emptyList(),
    val orderList: OrderListSnapshot = OrderListSnapshot(),
    val retailOps: RetailOpsSnapshot = RetailOpsSnapshot(),
    val upiOps: UpiPaymentSnapshot = UpiPaymentSnapshot()
)
