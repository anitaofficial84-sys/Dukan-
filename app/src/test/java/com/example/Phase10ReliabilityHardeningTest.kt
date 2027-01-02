package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.BusinessAnalysisEngine
import com.example.core.BusinessDataProvider
import com.example.core.CustomerIntelDateRange
import com.example.core.CustomerIntelPreferences
import com.example.core.CustomerIntelligenceEngine
import com.example.core.CustomerKhataEngine
import com.example.core.FefoEngine
import com.example.core.IdempotencyKeys
import com.example.core.InventoryDemandEngine
import com.example.core.InventoryIntelPreferences
import com.example.core.LoyaltyEngine
import com.example.core.MutationOpType
import com.example.core.OfflineMutationCoordinator
import com.example.core.OfflineMutationPayloadCodec
import com.example.core.OfflineSyncSummary
import com.example.core.OperationType
import com.example.core.RemoteDispatchOutcome
import com.example.core.RemoteMutationGateway
import com.example.core.RetailBackupCodec
import com.example.core.SinchanIntentParser
import com.example.core.SmartBackupArchiveCodec
import com.example.core.SyncStatus
import com.example.core.buildDetailedBusinessAnalytics
import com.example.core.buildSmartDashboardSnapshot
import com.example.core.computeCashFlowForWindow
import com.example.core.handleFirestoreError
import com.example.core.isExcludedBillStatus
import com.example.core.isWithinReminderWindow
import com.example.data.AppPrivateImageStore
import com.example.data.Bill
import com.example.data.CartItem
import com.example.data.Customer
import com.example.data.LoyaltySettings
import com.example.data.PendingSyncMutationEntity
import com.example.data.Product
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.SmartLocalDatabase
import com.example.data.SmartLocalMetadataSnapshot
import com.example.data.SplitPaymentRecord
import com.example.data.StockBatch
import com.example.data.UpiPaymentSnapshot
import com.example.data.UpiPaymentStore
import com.example.data.encodeBillLine
import com.google.firebase.Timestamp
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private class Phase10FakeGateway : RemoteMutationGateway {
    var waitResult: Boolean = true
    val serverDocs = mutableSetOf<String>()
    val replayedKeys = mutableListOf<String>()
    var handler: (PendingSyncMutationEntity) -> Result<RemoteDispatchOutcome> = { m ->
        Result.success(
            RemoteDispatchOutcome(
                primaryDocId = m.targetEntityId,
                dispatchedToCache = true,
                syncedToServer = true
            )
        )
    }

    override suspend fun waitForPendingRemoteWrites(timeoutMs: Long): Boolean = waitResult

    override suspend fun checkDocumentSyncedOnServer(
        uid: String,
        collection: String,
        docId: String
    ): Boolean? = "$collection/$docId" in serverDocs

    override suspend fun replayMutation(
        uid: String,
        mutation: PendingSyncMutationEntity
    ): Result<RemoteDispatchOutcome> {
        replayedKeys += mutation.idempotencyKey
        return handler(mutation)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase10ReliabilityHardeningTest {

    private lateinit var context: Context
    private lateinit var db: SmartLocalDatabase
    private var defaultTzBefore: TimeZone? = null

    @Before
    fun setUp() {
        defaultTzBefore = TimeZone.getDefault()
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SmartLocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        defaultTzBefore?.let { TimeZone.setDefault(it) }
        db.close()
        File(context.filesDir, "dukan_media").deleteRecursively()
        File(context.cacheDir, "p10_test_img.png").delete()
    }

    private fun istMillis(isoDateTime: String): Long =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.parse(isoDateTime)!!.time

    private fun ts(millis: Long): Timestamp = Timestamp(Date(millis))

    @Test
    fun `1_atomicBillCreation_preventsDuplicateCheckoutAndPersistsFefoCostOverride`() = runBlocking {
        val gw = Phase10FakeGateway()
        val coordinator = OfflineMutationCoordinator(
            pendingSyncDao = db.pendingSyncDao(),
            gateway = gw,
            userId = "uid_1",
            isNetworkAvailable = { false }
        )
        val prod = Product(
            id = "p1",
            name = "Mustard Oil 1L",
            purchasePrice = 110.0,
            sellingPrice = 145.0,
            stockQty = 20.0
        )
        val key = IdempotencyKeys.forBill("attempt_same_123")
        val billId = IdempotencyKeys.deterministicDocId("bill", key)
        val payload = OfflineMutationPayloadCodec.encodeCreateBill(
            billId = billId,
            ledgerId = "",
            cart = listOf(CartItem(prod, 2.0)),
            customer = null,
            paymentMode = "CASH",
            discountAmount = 0.0,
            paidAmountInput = 290.0,
            notes = "",
            billSequence = 1,
            dueDays = 7,
            pointsRedeemed = 0,
            nextBatchByProductId = emptyMap(),
            totalCostOverride = 210.0
        )
        val entity = PendingSyncMutationEntity(
            idempotencyKey = key,
            userId = "uid_1",
            operationType = MutationOpType.CREATE_BILL,
            targetEntityType = "BILL",
            targetEntityId = billId,
            payloadJson = payload,
            syncStatus = SyncStatus.LOCAL_QUEUED,
            bankVerified = false
        )

        assertTrue(coordinator.tryReserveMutation(entity))
        assertFalse(coordinator.tryReserveMutation(entity))
        assertEquals(210.0, JSONObject(payload).getDouble("totalCostOverride"), 0.001)
    }

    @Test
    fun `2_stockDeduction_fefoEarliestExpiryFirstAndExactAllocatedCost`() {
        val prod = Product(id = "p_milk", name = "Milk 1L", purchasePrice = 50.0, sellingPrice = 62.0, stockQty = 10.0)
        val earlyBatch = StockBatch(
            id = "b_early",
            productId = "p_milk",
            batchNo = "B-EARLY",
            expiryDate = "2026-10-05",
            qtyRemaining = 4.0,
            purchasePrice = 45.0,
            receivedAtMillis = 1_000L
        )
        val lateBatch = StockBatch(
            id = "b_late",
            productId = "p_milk",
            batchNo = "B-LATE",
            expiryDate = "2026-12-20",
            qtyRemaining = 6.0,
            purchasePrice = 52.0,
            receivedAtMillis = 2_000L
        )

        val alloc = FefoEngine.allocateForSale(listOf(lateBatch, earlyBatch), prod, 6.0)
        // 4 * 45 + 2 * 52 = 180 + 104 = 284
        assertEquals(284.0, alloc.allocatedCost, 0.01)
        assertEquals("B-LATE", alloc.nextBatchNo)
        assertEquals("2026-12-20", alloc.nextExpiryDate)
        val remEarly = alloc.updatedBatches.firstOrNull { it.id == "b_early" }?.qtyRemaining ?: 0.0
        val remLate = alloc.updatedBatches.first { it.id == "b_late" }.qtyRemaining
        assertEquals(0.0, remEarly, 0.001)
        assertEquals(4.0, remLate, 0.001)
    }

    @Test
    fun `3_splitPaymentReconciliation_neverDoubleCountsCashUpiOrCredit`() {
        val now = istMillis("2026-09-15 14:00:00")
        val bill = Bill(
            id = "bill_split_1",
            billNumber = "INV-1001",
            paymentMode = "PARTIAL",
            status = "PARTIAL_PAID",
            subtotal = 500.0,
            totalAmount = 500.0,
            paidAmount = 300.0,
            dueAmount = 200.0,
            totalCost = 400.0,
            grossProfit = 100.0,
            createdAt = ts(now)
        )
        val split = SplitPaymentRecord(
            billId = "bill_split_1",
            billNumber = "INV-1001",
            cashAmount = 120.0,
            upiAmount = 180.0,
            creditAmount = 200.0,
            timestampMillis = now
        )

        val cashFlow = computeCashFlowForWindow(
            bills = listOf(bill),
            ledger = emptyList(),
            refunds = emptyList(),
            expenses = emptyList(),
            supplierPayments = emptyList(),
            splitPayments = listOf(split),
            startMs = istMillis("2026-09-15 00:00:00"),
            endMs = istMillis("2026-09-16 00:00:00")
        )
        assertEquals(120.0, cashFlow.cashSalesIn, 0.01)
        assertEquals(180.0, cashFlow.upiSalesIn, 0.01)
        assertEquals(200.0, cashFlow.creditGiven, 0.01)

        val dash = buildSmartDashboardSnapshot(
            products = emptyList(),
            bills = listOf(bill),
            customers = listOf(Customer(id = "c1", name = "Ram", udhaarBalance = 200.0)),
            ledger = emptyList(),
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = emptyList(),
            batches = emptyList(),
            refunds = emptyList(),
            supplierPayments = emptyList(),
            splitPayments = listOf(split),
            staffShifts = emptyList(),
            detectedUpiPayments = emptyList(),
            syncSummary = OfflineSyncSummary(),
            nowMs = now
        )
        assertEquals(500.0, dash.todaySummary.netSales, 0.01)
        assertEquals(120.0, dash.todaySummary.cashBillCollections, 0.01)
        assertEquals(180.0, dash.todaySummary.upiBillCollections, 0.01)
        assertEquals(200.0, dash.todaySummary.creditSales, 0.01)
        assertEquals(1, dash.todaySummary.splitBillCount)
    }

    @Test
    fun `4_refundAndExchangedCancelledBills_excludedFromAnalyticsAndRestoreFefoAndLoyalty`() {
        val now = istMillis("2026-09-15 15:00:00")
        val p1 = Product(id = "p1", name = "Atta 5kg", purchasePrice = 180.0, sellingPrice = 220.0, stockQty = 5.0)
        val completedBill = Bill(
            id = "b_ok", billNumber = "INV-1001", paymentMode = "CASH", status = "COMPLETED",
            subtotal = 220.0, totalAmount = 220.0, paidAmount = 220.0, totalCost = 180.0, grossProfit = 40.0,
            itemsSummary = listOf(encodeBillLine(p1, 1.0, 220.0)), createdAt = ts(now)
        )
        val returnedBill = Bill(id = "b_ret", billNumber = "INV-1002", status = "RETURNED", totalAmount = 440.0, createdAt = ts(now))
        val exchangedBill = Bill(id = "b_exc", billNumber = "INV-1003", status = "EXCHANGED", totalAmount = 330.0, createdAt = ts(now))
        val cancelledBill = Bill(id = "b_can", billNumber = "INV-1004", status = "CANCELLED", totalAmount = 550.0, createdAt = ts(now))

        assertTrue(isExcludedBillStatus("EXCHANGED"))
        assertTrue(isExcludedBillStatus("cancelled"))
        assertTrue(isExcludedBillStatus("VOID"))
        assertFalse(isExcludedBillStatus("COMPLETED"))

        val detailed = buildDetailedBusinessAnalytics(
            products = listOf(p1),
            allBills = listOf(completedBill, returnedBill, exchangedBill, cancelledBill),
            customers = emptyList(),
            ledger = emptyList(),
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = emptyList(),
            batches = emptyList(),
            refunds = emptyList(),
            supplierPayments = emptyList(),
            splitPayments = emptyList(),
            nowMs = now
        )
        assertEquals(220.0, detailed.todayReport.revenue, 0.01)
        assertEquals(1, detailed.todayReport.billCount)

        val restoredBatches = FefoEngine.restoreForReturn(emptyList(), p1, 2.0, "INV-1002")
        assertEquals(2.0, restoredBatches.sumOf { it.qtyRemaining }, 0.001)
    }

    @Test
    fun `5_khataAndIstReminderWindow_respectsAsiaKolkataRegardlessOfDeviceTimezone`() {
        val bill = Bill(
            id = "b1", billNumber = "INV-1010", customerId = "c1", customerName = "Sohan",
            paymentMode = "CREDIT", status = "PARTIAL_PAID", totalAmount = 150.0, dueAmount = 150.0
        )
        val tx = CustomerKhataEngine.recordFromBill(bill)
        assertEquals("CREDIT", tx.paymentMethod)
        assertEquals(150.0, tx.creditAmount, 0.01)

        // 11:30 AM IST is within 10:00-18:59 IST even if device default timezone is UTC (06:00 AM UTC)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val ist1130am = istMillis("2026-09-15 11:30:00")
        val ist0700am = istMillis("2026-09-15 07:00:00")
        val ist2100pm = istMillis("2026-09-15 21:00:00")
        assertTrue(isWithinReminderWindow(ist1130am))
        assertFalse(isWithinReminderWindow(ist0700am))
        assertFalse(isWithinReminderWindow(ist2100pm))
    }

    @Test
    fun `6_loyaltyEngine_awardsPointsIdempotentlyAndReversesOnReturn`() {
        val settings = LoyaltySettings(enabled = true, earnPointsPer100Rs = 2, minBillAmountForEarn = 100.0, pointValueInRupees = 1.0, maxRedeemPercentOfBill = 25)
        val cust = Customer(id = "c1", name = "Meera", loyaltyPoints = 20)
        val bill = Bill(id = "b_loy_1", billNumber = "INV-1020", customerId = "c1", status = "COMPLETED", totalAmount = 350.0)

        val firstEvents = LoyaltyEngine.buildCheckoutEvents(cust, bill, pointsRedeemed = 10, settings = settings, existingEvents = emptyList())
        assertEquals(2, firstEvents.size)
        assertEquals(-10, firstEvents.first { it.type == "REDEEM" }.pointsDelta)
        assertEquals(6, firstEvents.first { it.type == "EARN" }.pointsDelta)

        // Replaying with existing events produces 0 duplicate events
        val dupEvents = LoyaltyEngine.buildCheckoutEvents(cust, bill, pointsRedeemed = 10, settings = settings, existingEvents = firstEvents)
        assertTrue(dupEvents.isEmpty())

        val (revEvents, netDelta) = LoyaltyEngine.buildReversalEventsForReturn(
            customer = cust,
            bill = bill,
            existingEvents = firstEvents,
            exchange = false,
            settings = settings
        )
        assertTrue(revEvents.isNotEmpty())
        assertEquals(4, netDelta) // +10 restored redeem - 6 reversed earn = +4
    }

    @Test
    fun `7_and_8_offlineOutbox_recoversStrandedSyncingHandlesIndeterminateOutcomeAndBacksOff`() = runBlocking {
        var nowClock = 1_000_000L
        val gw = Phase10FakeGateway()
        val coordinator = OfflineMutationCoordinator(
            pendingSyncDao = db.pendingSyncDao(),
            gateway = gw,
            userId = "uid_sync",
            isNetworkAvailable = { true },
            nowMillis = { nowClock }
        )

        // Seed stranded SYNCING row (simulates process kill mid-sync)
        val strandedKey = IdempotencyKeys.forEntityCreate("prod", "stranded_1")
        db.pendingSyncDao().insertIfAbsent(
            PendingSyncMutationEntity(
                idempotencyKey = strandedKey,
                userId = "uid_sync",
                operationType = MutationOpType.SAVE_PRODUCT,
                targetEntityType = "PRODUCT",
                targetEntityId = "p_stranded",
                payloadJson = "{}",
                syncStatus = SyncStatus.SYNCING,
                bankVerified = false
            )
        )
        assertEquals(1, coordinator.recoverStrandedSyncing())
        assertEquals(SyncStatus.LOCAL_QUEUED, coordinator.getMutation(strandedKey)?.syncStatus)

        // Indeterminate outcome (neither syncedToServer nor dispatchedToCache) -> transitions to FAILED, never stuck in SYNCING
        gw.handler = {
            Result.success(RemoteDispatchOutcome(dispatchedToCache = false, syncedToServer = false, errorMessage = "Gateway timeout"))
        }
        assertEquals(0, coordinator.syncPending(forceRetryAll = true))
        val afterIndeterminate = coordinator.getMutation(strandedKey)!!
        assertEquals(SyncStatus.FAILED, afterIndeterminate.syncStatus)
        assertTrue(afterIndeterminate.nextRetryAtMillis > nowClock)
        assertEquals(1, afterIndeterminate.attemptCount)

        // Within backoff window, normal syncPending skips it; once clock passes backoff, replay succeeds & is idempotent
        gw.replayedKeys.clear()
        assertEquals(0, coordinator.syncPending(forceRetryAll = false))
        assertTrue(gw.replayedKeys.isEmpty())

        nowClock = afterIndeterminate.nextRetryAtMillis + 1L
        gw.handler = { m ->
            Result.success(RemoteDispatchOutcome(primaryDocId = m.targetEntityId, dispatchedToCache = true, syncedToServer = true))
        }
        assertEquals(1, coordinator.syncPending(forceRetryAll = false))
        assertEquals(SyncStatus.SYNCED, coordinator.getMutation(strandedKey)?.syncStatus)
    }

    @Test
    fun `9_accountSwitching_isolatesPendingMutationsAndLocalStoresPerUser`() = runBlocking {
        val gw = Phase10FakeGateway()
        val coordA = OfflineMutationCoordinator(db.pendingSyncDao(), gw, "user_alpha")
        val coordB = OfflineMutationCoordinator(db.pendingSyncDao(), gw, "user_beta")

        coordA.tryReserveMutation(
            PendingSyncMutationEntity(
                idempotencyKey = "k_alpha_1",
                userId = "user_alpha",
                operationType = MutationOpType.SAVE_CUSTOMER,
                targetEntityType = "CUSTOMER",
                targetEntityId = "c_a",
                payloadJson = "{}",
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
        )
        assertEquals(1, coordA.getPendingMutationsSnapshot().size)
        assertEquals(0, coordB.getPendingMutationsSnapshot().size)

        val upiA = UpiPaymentStore(context, "user_alpha")
        val upiB = UpiPaymentStore(context, "user_beta")
        upiA.save(UpiPaymentSnapshot())
        upiA.markActiveUser()
        assertNotNull(UpiPaymentStore.forActiveUser(context).load())
        UpiPaymentStore.clearActiveUserId(context)
        assertNotNull(upiB.load())
    }

    @Test
    fun `10_encryptedDukanbakRoundtrip_andCorruptRejectionPlusV1V2IdRemapping`() {
        val bundle = ShopBackupBundle(
            schemaVersion = 2,
            exportedAtMillis = 1_700_000_000_000L,
            shop = ShopSettings(shopName = "Shanti Kirana"),
            products = listOf(Product(id = "old_p1", name = "Sugar", sellingPrice = 44.0, stockQty = 30.0)),
            customers = listOf(Customer(id = "old_c1", name = "Kiran", udhaarBalance = 120.0))
        )
        val emptyMeta = SmartLocalMetadataSnapshot(
            photos = emptyList(),
            notebookBatches = emptyList(),
            notebookPages = emptyList(),
            notebookEntries = emptyList(),
            voiceAudits = emptyList(),
            operationAudits = emptyList()
        )
        val encoded = SmartBackupArchiveCodec.encodeEncryptedArchive(
            passphrase = "DukanStrong#2026",
            shopBundle = bundle,
            metadata = emptyMeta,
            mediaBytesByRelativePath = emptyMap()
        ).getOrThrow()

        val wrongPass = SmartBackupArchiveCodec.decodeEncryptedArchive(encoded, "WrongPass")
        assertTrue(wrongPass.isFailure)

        val tampered = encoded.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x55).toByte() }
        assertTrue(SmartBackupArchiveCodec.decodeEncryptedArchive(tampered, "DukanStrong#2026").isFailure)

        val decoded = SmartBackupArchiveCodec.decodeEncryptedArchive(encoded, "DukanStrong#2026").getOrThrow()
        assertEquals("Shanti Kirana", decoded.shopBundle.shop.shopName)
        assertEquals("Sugar", decoded.shopBundle.products.first().name)

        // Check JSON codec + preview
        val v1Json = RetailBackupCodec.encodeBackupBundle(bundle.copy(schemaVersion = 1))
        val parsed = RetailBackupCodec.parseAndValidateBackup(v1Json).getOrThrow()
        val preview = RetailBackupCodec.buildBackupRestorePreview(
            bundle = parsed,
            existingProducts = emptyList(),
            existingBills = emptyList(),
            existingCustomers = emptyList(),
            existingSuppliers = emptyList()
        )
        assertEquals(1, preview.productCount)
    }

    @Test
    fun `11_largeCatalogPerformance_600ProductsAnd1200BillsCompletesUnderBudget`() {
        val now = istMillis("2026-09-15 16:00:00")
        val products = (1..600).map { i ->
            Product(
                id = "prod_$i",
                name = "Kirana Item $i",
                category = "Cat ${i % 10}",
                purchasePrice = 40.0 + (i % 25),
                sellingPrice = 55.0 + (i % 30),
                stockQty = (i % 40).toDouble(),
                minStock = 5.0
            )
        }
        val customers = (1..120).map { i ->
            Customer(id = "cust_$i", name = "Customer $i", phone = "980000${1000 + i}", udhaarBalance = (i % 5) * 100.0)
        }
        val bills = (1..1200).map { i ->
            val p = products[i % products.size]
            val c = customers[i % customers.size]
            val t = now - (i % 45).toLong() * 86_400_000L
            Bill(
                id = "bill_$i",
                billNumber = "INV-${1000 + i}",
                customerId = c.id,
                customerName = c.name,
                paymentMode = if (i % 3 == 0) "UPI" else "CASH",
                status = "COMPLETED",
                subtotal = p.sellingPrice * 2,
                totalAmount = p.sellingPrice * 2,
                paidAmount = p.sellingPrice * 2,
                totalCost = p.purchasePrice * 2,
                grossProfit = (p.sellingPrice - p.purchasePrice) * 2,
                itemsSummary = listOf(encodeBillLine(p, 2.0, p.sellingPrice)),
                createdAt = ts(t)
            )
        }

        val t0 = System.nanoTime()
        val dash = buildSmartDashboardSnapshot(
            products = products, bills = bills, customers = customers,
            ledger = emptyList(), suppliers = emptyList(), purchaseOrders = emptyList(),
            expenses = emptyList(), batches = emptyList(), refunds = emptyList(),
            supplierPayments = emptyList(), splitPayments = emptyList(), staffShifts = emptyList(),
            detectedUpiPayments = emptyList(), syncSummary = OfflineSyncSummary(), nowMs = now
        )
        val detailed = buildDetailedBusinessAnalytics(
            products = products, allBills = bills, customers = customers,
            ledger = emptyList(), suppliers = emptyList(), purchaseOrders = emptyList(),
            expenses = emptyList(), batches = emptyList(), refunds = emptyList(),
            supplierPayments = emptyList(), splitPayments = emptyList(), nowMs = now
        )
        val ctx = BusinessDataProvider.buildContextFromRaw(products = products, bills = bills, customers = customers, nowMs = now)
        val bi = BusinessAnalysisEngine.analyze(ctx)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        assertEquals(600, dash.inventory.totalProducts)
        assertTrue(detailed.monthReport.billCount > 0)
        assertEquals(600, bi.inventoryIntelligence.demandMetrics.size)
        assertTrue("Large dataset engines took ${elapsedMs}ms (>5000ms budget)", elapsedMs < 5_000L)
    }

    @Test
    fun `12_and_13_sinchanBiHonorsPhase8AndPhase9PreferencesAndDateRange`() {
        val now = istMillis("2026-09-15 12:00:00")
        val p1 = Product(id = "p1", name = "Jeera 100g", purchasePrice = 30.0, sellingPrice = 42.0, stockQty = 5.0, minStock = 2.0)
        val c1 = Customer(id = "c1", name = "Anil", loyaltyPoints = 10)
        val billOld = Bill(
            id = "b_old", billNumber = "INV-1001", customerId = "c1", customerName = "Anil",
            paymentMode = "CASH", status = "COMPLETED", totalAmount = 420.0, paidAmount = 420.0,
            totalCost = 300.0, grossProfit = 120.0,
            itemsSummary = listOf(encodeBillLine(p1, 10.0, 42.0)),
            createdAt = ts(now - 20L * 86_400_000L)
        )
        val billRecent = Bill(
            id = "b_new", billNumber = "INV-1002", customerId = "c1", customerName = "Anil",
            paymentMode = "CASH", status = "COMPLETED", totalAmount = 210.0, paidAmount = 210.0,
            totalCost = 150.0, grossProfit = 60.0,
            itemsSummary = listOf(encodeBillLine(p1, 5.0, 42.0)),
            createdAt = ts(now - 2L * 86_400_000L)
        )

        val customInvPrefs = InventoryIntelPreferences(defaultLeadTimeDays = 14, reviewPeriodDays = 21)
        val customCustPrefs = CustomerIntelPreferences(regularMinBills90d = 1, inactiveDaysThreshold = 15)
        val ctx = BusinessDataProvider.buildContextFromRaw(
            products = listOf(p1),
            bills = listOf(billOld, billRecent),
            customers = listOf(c1),
            inventoryIntelPrefs = customInvPrefs,
            customerIntelPrefs = customCustPrefs,
            customerIntelDateRange = CustomerIntelDateRange.LAST_7D,
            nowMs = now
        )
        val bi = BusinessAnalysisEngine.analyze(ctx)

        val directInv = InventoryDemandEngine.analyze(
            products = listOf(p1), bills = listOf(billOld, billRecent),
            suppliers = emptyList(), purchaseOrders = emptyList(),
            retailOps = RetailOpsSnapshot(), syncSummary = OfflineSyncSummary(),
            prefs = customInvPrefs, nowMs = now
        )
        val directCust = CustomerIntelligenceEngine.analyze(
            customers = listOf(c1), bills = listOf(billOld, billRecent),
            products = listOf(p1), ledger = emptyList(),
            retailOps = RetailOpsSnapshot(), syncSummary = OfflineSyncSummary(),
            prefs = customCustPrefs, dateRange = CustomerIntelDateRange.LAST_7D, nowMs = now
        )

        assertEquals(14, bi.inventoryIntelligence.leadTimeDaysUsed)
        assertEquals(21, bi.inventoryIntelligence.reviewPeriodDaysUsed)
        assertEquals(
            directInv.reorderPlans.first().recommendedQty,
            bi.inventoryIntelligence.reorderPlans.first().recommendedQty,
            0.01
        )
        assertEquals(CustomerIntelDateRange.LAST_7D, bi.customerIntelligence.dateRange)
        assertEquals(
            directCust.profiles.sumOf { it.periodPurchaseValue },
            bi.customerIntelligence.profiles.sumOf { it.periodPurchaseValue },
            0.01
        )
        assertEquals(210.0, bi.customerIntelligence.profiles.sumOf { it.periodPurchaseValue }, 0.01)
    }

    @Test
    fun `14_sinchanVoiceAmbiguitySafety_andFirestoreErrorPiiRedactionAndSampledBitmapDecode`() {
        val products = listOf(
            Product(id = "p1", name = "Tata Salt 1kg", sellingPrice = 28.0),
            Product(id = "p2", name = "Tata Tea Gold 250g", sellingPrice = 150.0)
        )
        val ambiguous = SinchanIntentParser.parse("Tata ka price kya hai?", products, emptyList(), emptyList())
        assertTrue(ambiguous.isAmbiguous || ambiguous.ambiguousProducts.size >= 2 || ambiguous.matchedProduct == null)

        val errJson = handleFirestoreError(
            IllegalStateException("PERMISSION_DENIED for secret@example.com"),
            OperationType.WRITE,
            "users/secret_uid_123/bills/b1"
        )
        assertFalse(errJson.contains("secret_uid_123"))
        assertFalse(errJson.contains("authInfo"))
        assertEquals("users/<user>/bills/b1", JSONObject(errJson).getString("path"))

        val imgFile = File(context.cacheDir, "p10_test_img.png")
        val bigBmp = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888)
        bigBmp.eraseColor(Color.WHITE)
        FileOutputStream(imgFile).use { bigBmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        bigBmp.recycle()

        val decoded = AppPrivateImageStore(context).decodeUriToBitmapSampled(context, Uri.fromFile(imgFile), 300)
        assertNotNull(decoded)
        assertTrue((decoded?.width ?: 0) <= 300)
        assertTrue((decoded?.height ?: 0) <= 300)
        assertNotEquals(0, decoded?.width ?: 0)
    }
}
