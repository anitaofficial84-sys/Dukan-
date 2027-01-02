package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class Product(
    @DocumentId val id: String = "",
    val name: String = "",
    val sku: String = "",
    val category: String = "General",
    val brand: String = "",
    val variant: String = "",
    val unit: String = "pcs",
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double = 0.0,
    val mrp: Double = 0.0,
    val gstPercent: Double = 0.0,
    val stockQty: Double = 0.0,
    val minStock: Double = 5.0,
    val damagedQty: Double = 0.0,
    val batchNo: String = "",
    val expiryDate: String = "",
    val supplierId: String = "",
    val supplierName: String = "",
    val priceHistory: List<String> = emptyList(),
    val publishedOnline: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Bill(
    @DocumentId val id: String = "",
    val billNumber: String = "",
    val customerId: String = "",
    val customerName: String = "Walk-in",
    val paymentMode: String = "CASH",
    val status: String = "COMPLETED",
    val subtotal: Double = 0.0,
    val discount: Double = 0.0,
    val taxAmount: Double = 0.0,
    val totalAmount: Double = 0.0,
    val paidAmount: Double = 0.0,
    val dueAmount: Double = 0.0,
    val totalCost: Double = 0.0,
    val grossProfit: Double = 0.0,
    val itemCount: Int = 0,
    val itemsSummary: List<String> = emptyList(),
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Customer(
    @DocumentId val id: String = "",
    val name: String = "",
    val phone: String = "",
    val groupName: String = "REGULAR",
    val discountPercent: Double = 0.0,
    val totalPurchased: Double = 0.0,
    val udhaarBalance: Double = 0.0,
    val loyaltyPoints: Int = 0,
    val lastReminderNote: String = "",
    val lastPurchaseNote: String = "",
    val autoReminderEnabled: Boolean = true,
    val dueDateMillis: Long = 0L,
    val duePeriodDays: Int = 7,
    val lastAutoReminderAtMillis: Long = 0L,
    val reminderMessageTemplate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LedgerEntry(
    @DocumentId val id: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val entryType: String = "UDHAAR",
    val amount: Double = 0.0,
    val paymentMode: String = "CASH",
    val note: String = "",
    val dueDays: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ReminderLog(
    @DocumentId val id: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val phone: String = "",
    val amount: Double = 0.0,
    val channel: String = "SMS",
    val status: String = "SENT",
    val message: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Supplier(
    @DocumentId val id: String = "",
    val name: String = "",
    val phone: String = "",
    val category: String = "",
    val address: String = "",
    val outstandingBalance: Double = 0.0,
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PurchaseOrder(
    @DocumentId val id: String = "",
    val poNumber: String = "",
    val supplierId: String = "",
    val supplierName: String = "",
    val status: String = "ORDERED",
    val totalAmount: Double = 0.0,
    val paidAmount: Double = 0.0,
    val dueAmount: Double = 0.0,
    val itemCount: Int = 0,
    val itemsSummary: List<String> = emptyList(),
    val invoiceRef: String = "",
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Expense(
    @DocumentId val id: String = "",
    val title: String = "",
    val category: String = "OTHER",
    val amount: Double = 0.0,
    val paymentMode: String = "CASH",
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StaffMember(
    @DocumentId val id: String = "",
    val name: String = "",
    val phone: String = "",
    val role: String = "CASHIER",
    val permissions: String = "POS",
    val attendanceStatus: String = "PRESENT",
    val monthlySalary: Double = 0.0,
    val salesTotal: Double = 0.0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ShopSettings(
    @DocumentId val id: String = "",
    val shopName: String = "My Dukan",
    val ownerName: String = "",
    val phone: String = "",
    val address: String = "",
    val upiId: String = "",
    val gstNumber: String = "",
    val printerWidth: String = "58mm",
    val reminderTemplate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CartItem(
    val product: Product,
    val qty: Double = 1.0,
    val customSellingPrice: Double? = null
) {
    val effectiveSellingPrice: Double
        get() = customSellingPrice ?: product.sellingPrice
}

data class ReorderSuggestion(
    val product: Product,
    val avgDailySales: Double,
    val suggestedQty: Double,
    val estimatedCost: Double,
    val daysLeftEstimate: Int
)

data class IdentifiedProduct(
    val name: String,
    val brand: String,
    val category: String,
    val variant: String,
    val unit: String,
    val estimatedMrp: Double,
    val gstPercent: Double,
    val skuHint: String,
    val expiryDate: String = "",
    val batchNo: String = "",
    val productType: String = "",
    val packSize: String = "",
    val manufacturer: String = "",
    val confidence: String = "HIGH",
    val notes: String = ""
)

data class BillLineParsed(
    val productId: String,
    val name: String,
    val qty: Double,
    val price: Double,
    val cost: Double,
    val gstPercent: Double
)

fun encodeBillLine(product: Product, qty: Double, effectivePrice: Double = product.sellingPrice): String =
    "${product.id}|${product.name.replace("|", " ")}|$qty|$effectivePrice|${product.purchasePrice}|${product.gstPercent}"

fun decodeBillLine(raw: String): BillLineParsed? {
    val parts = raw.split("|")
    if (parts.size < 6) return null
    return BillLineParsed(
        productId = parts[0],
        name = parts[1],
        qty = parts[2].toDoubleOrNull() ?: 0.0,
        price = parts[3].toDoubleOrNull() ?: 0.0,
        cost = parts[4].toDoubleOrNull() ?: 0.0,
        gstPercent = parts[5].toDoubleOrNull() ?: 0.0
    )
}

fun encodePoLine(productId: String, name: String, qty: Double, unitCost: Double): String =
    "$productId|${name.replace("|", " ")}|$qty|$unitCost"

data class PoLineParsed(
    val productId: String,
    val name: String,
    val qty: Double,
    val unitCost: Double
)

fun decodePoLine(raw: String): PoLineParsed? {
    val parts = raw.split("|")
    if (parts.size < 4) return null
    return PoLineParsed(
        productId = parts[0],
        name = parts[1],
        qty = parts[2].toDoubleOrNull() ?: 0.0,
        unitCost = parts[3].toDoubleOrNull() ?: 0.0
    )
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
