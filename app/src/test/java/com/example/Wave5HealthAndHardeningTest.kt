package com.example

import com.example.core.OfflineSyncSummary
import com.example.core.ShopHealthAuditor
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.example.data.PendingSyncMutationEntity
import com.example.data.Product
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopSettings
import com.example.data.StaffShiftRecord
import com.example.data.StockBatch
import com.example.data.UpiPaymentSnapshot
import com.example.data.WhatsAppOrderRecord
import com.example.data.WhatsAppOrderStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Wave5HealthAndHardeningTest {

    @Test
    fun `healthy shop achieves score 100 and HEALTHY status`() {
        val now = 1_700_000_000_000L
        val report = ShopHealthAuditor.audit(
            shop = ShopSettings(shopName = "Gupta Kirana", upiId = "gupta@upi"),
            products = listOf(
                Product(id = "p1", name = "Atta", sku = "8901234567890", purchasePrice = 200.0, sellingPrice = 250.0, stockQty = 10.0)
            ),
            bills = listOf(Bill(id = "b1", billNumber = "INV-1", totalAmount = 250.0)),
            customers = listOf(Customer(id = "c1", name = "Ramesh", udhaarBalance = 100.0, loyaltyPoints = 5)),
            ledger = emptyList(),
            suppliers = emptyList(),
            retailOps = RetailOpsSnapshot(),
            upiOps = UpiPaymentSnapshot(),
            offlineSyncSummary = OfflineSyncSummary(),
            nowMillis = now
        )
        assertEquals(100, report.healthScore)
        assertEquals("HEALTHY", report.overallStatus)
        assertEquals(0, report.criticalCount)
        assertEquals(0, report.warningCount)
    }

    @Test
    fun `auditor detects negative stock duplicates cost inversion orphan batch expired stock and stale shift`() {
        val now = 1_700_000_000_000L
        val products = listOf(
            Product(id = "p1", name = "NegItem", sku = "8901112223334", purchasePrice = 10.0, sellingPrice = 15.0, stockQty = -2.0),
            Product(id = "p2", name = "BelowCost", sku = "8901112223334", purchasePrice = 50.0, sellingPrice = 40.0, stockQty = 5.0),
            Product(id = "p3", name = "NoPrice", sku = "8902223334445", purchasePrice = 20.0, sellingPrice = 0.0, stockQty = 3.0),
            Product(id = "p4", name = "ExpiredMilk", sku = "8903334445556", purchasePrice = 25.0, sellingPrice = 30.0, stockQty = 4.0, expiryDate = "2020-01-01")
        )
        val retailOps = RetailOpsSnapshot(
            stockBatches = listOf(StockBatch(id = "sb1", productId = "missing_prod", batchNo = "B9", qtyRemaining = 5.0)),
            staffShifts = listOf(
                StaffShiftRecord(id = "sh1", staffName = "Sohan", dateIso = "2023-11-14", openedAtMillis = now - 20L * 3_600_000L, status = "OPEN")
            ),
            whatsappOrders = listOf(
                WhatsAppOrderRecord(id = "w1", orderNumber = "WA-001", status = WhatsAppOrderStatus.PENDING)
            )
        )
        val upiOps = UpiPaymentSnapshot(
            detectedPayments = listOf(
                DetectedUpiPayment(id = "u1", amount = 250.0, status = DetectedPaymentStatus.PENDING_REVIEW)
            )
        )
        val report = ShopHealthAuditor.audit(
            shop = ShopSettings(shopName = "Test", upiId = "shop@upi"),
            products = products,
            bills = emptyList(),
            customers = listOf(Customer(id = "c1", name = "BadCust", udhaarBalance = -50.0, loyaltyPoints = -2)),
            ledger = emptyList(),
            suppliers = emptyList(),
            retailOps = retailOps,
            upiOps = upiOps,
            offlineSyncSummary = OfflineSyncSummary(failedCount = 2, lastSyncError = "Network timeout"),
            pendingMutations = listOf(
                PendingSyncMutationEntity(
                    idempotencyKey = "k1",
                    userId = "u1",
                    operationType = "CREATE_BILL",
                    targetEntityType = "BILL",
                    targetEntityId = "b1",
                    payloadJson = "{\"secret\":\"DO_NOT_LEAK\"}",
                    syncStatus = "FAILED",
                    attemptCount = 3,
                    lastError = "Network timeout"
                )
            ),
            nowMillis = now
        )
        assertEquals("ACTION_NEEDED", report.overallStatus)
        val ids = report.findings.map { it.id }.toSet()
        assertTrue("sync_failed" in ids)
        assertTrue("neg_stock" in ids)
        assertTrue("missing_price" in ids)
        assertTrue("below_cost" in ids)
        assertTrue("dup_barcode" in ids)
        assertTrue("orphan_batches" in ids)
        assertTrue("expired_stock" in ids)
        assertTrue("cust_negative" in ids)
        assertTrue("upi_pending" in ids)
        assertTrue("shift_stale" in ids)
        assertTrue("wa_open" in ids)
        assertEquals(1, report.queueRows.size)
    }

    @Test
    fun `sanitized diagnostics text excludes phones upi ids and mutation payloads`() {
        val report = ShopHealthAuditor.audit(
            shop = ShopSettings(shopName = "Secret Shop", phone = "9876543210", upiId = "secretvpa@okaxis"),
            products = emptyList(),
            bills = emptyList(),
            customers = listOf(Customer(id = "c1", name = "Amit", phone = "9998887776", udhaarBalance = 100.0)),
            ledger = emptyList(),
            suppliers = emptyList(),
            retailOps = RetailOpsSnapshot(),
            upiOps = UpiPaymentSnapshot(),
            offlineSyncSummary = OfflineSyncSummary(pendingCount = 1),
            pendingMutations = listOf(
                PendingSyncMutationEntity(
                    idempotencyKey = "k_secret",
                    userId = "u1",
                    operationType = "SAVE_CUSTOMER",
                    targetEntityType = "CUSTOMER",
                    targetEntityId = "c1",
                    payloadJson = "{\"phone\":\"9998887776\"}",
                    syncStatus = "LOCAL_QUEUED",
                    attemptCount = 1
                )
            )
        )
        val text = ShopHealthAuditor.buildSanitizedDiagnosticsText(report)
        assertFalse(text.contains("9876543210"))
        assertFalse(text.contains("9998887776"))
        assertFalse(text.contains("secretvpa@okaxis"))
        assertFalse(text.contains("k_secret"))
        assertFalse(text.contains("payloadJson"))
        assertTrue(text.contains("SAVE_CUSTOMER"))
        assertTrue(text.contains("never implies bank verification"))
    }
}
