package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.IdempotencyKeys
import com.example.core.MutationOpType
import com.example.core.OfflineMutationCoordinator
import com.example.core.OfflineMutationPayloadCodec
import com.example.core.RemoteDispatchOutcome
import com.example.core.RemoteMutationGateway
import com.example.core.SyncStatus
import com.example.data.Bill
import com.example.data.CartItem
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.NotebookImportEntryEntity
import com.example.data.PaymentAuditOrigin
import com.example.data.PendingSyncMutationEntity
import com.example.data.PoLineParsed
import com.example.data.Product
import com.example.data.RetailOpsSnapshot
import com.example.data.RetailOpsStore
import com.example.data.ShopSettings
import com.example.data.SmartLocalDatabase
import com.example.data.UpiPaymentAuditRecord
import com.example.data.UpiPaymentSnapshot
import com.example.data.UpiPaymentStore
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

private class FakeRemoteMutationGateway : RemoteMutationGateway {
    var waitResult: Boolean = true
    val serverDocs = mutableSetOf<String>()
    val unknownServerDocs = mutableSetOf<String>()
    val replayedKeys = mutableListOf<String>()
    var replayOutcomeByKey: (PendingSyncMutationEntity) -> Result<RemoteDispatchOutcome> = { m ->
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
    ): Boolean? {
        val path = "$collection/$docId"
        if (path in unknownServerDocs) return null
        return path in serverDocs
    }

    override suspend fun replayMutation(
        uid: String,
        mutation: PendingSyncMutationEntity
    ): Result<RemoteDispatchOutcome> {
        replayedKeys += mutation.idempotencyKey
        return replayOutcomeByKey(mutation)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineDataIntegrityTest {

    private lateinit var context: Context
    private val tempDbFiles = mutableListOf<File>()

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun cleanup() {
        tempDbFiles.forEach { file ->
            file.delete()
            File("${file.absolutePath}-wal").delete()
            File("${file.absolutePath}-shm").delete()
        }
        tempDbFiles.clear()
    }

    private fun newTempDbFile(name: String): File =
        File(context.cacheDir, "$name-${System.nanoTime()}.db").also { tempDbFiles.add(it) }

    @Test
    fun roomMigration_v1ToV2_preservesExistingDataAndAddsOutboxTable() = runBlocking {
        val dbFile = newTempDbFile("dukan_v1_migrate")
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL("PRAGMA user_version = 1;")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `product_photos` (`id` TEXT NOT NULL, `productId` TEXT NOT NULL, `relativePath` TEXT NOT NULL, `sha256Hash` TEXT NOT NULL, `visualSignature` TEXT NOT NULL, `widthPx` INTEGER NOT NULL, `heightPx` INTEGER NOT NULL, `fileSizeBytes` INTEGER NOT NULL, `isPrimary` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_product_photos_productId` ON `product_photos` (`productId`)")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_product_photos_productId_sha256Hash` ON `product_photos` (`productId`, `sha256Hash`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_product_photos_sha256Hash` ON `product_photos` (`sha256Hash`)")

        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `notebook_import_batches` (`batchId` TEXT NOT NULL, `title` TEXT NOT NULL, `status` TEXT NOT NULL, `pageCount` INTEGER NOT NULL, `entryCount` INTEGER NOT NULL, `importedCount` INTEGER NOT NULL, `skippedDuplicateCount` INTEGER NOT NULL, `usedOnlineAi` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, `confirmedAtMillis` INTEGER NOT NULL, `notes` TEXT NOT NULL, PRIMARY KEY(`batchId`))"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_import_batches_status` ON `notebook_import_batches` (`status`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_import_batches_createdAtMillis` ON `notebook_import_batches` (`createdAtMillis`)")

        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `notebook_pages` (`pageId` TEXT NOT NULL, `batchId` TEXT NOT NULL, `pageOrder` INTEGER NOT NULL, `originalRelativePath` TEXT NOT NULL, `processedRelativePath` TEXT NOT NULL, `sha256Hash` TEXT NOT NULL, `rotationDegrees` INTEGER NOT NULL, `contrastLevel` REAL NOT NULL, `ocrSource` TEXT NOT NULL, `ocrConfidence` TEXT NOT NULL, `ocrTextHash` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, PRIMARY KEY(`pageId`))"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_pages_batchId` ON `notebook_pages` (`batchId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_pages_batchId_pageOrder` ON `notebook_pages` (`batchId`, `pageOrder`)")

        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `notebook_import_entries` (`entryId` TEXT NOT NULL, `batchId` TEXT NOT NULL, `pageId` TEXT NOT NULL, `entryKind` TEXT NOT NULL, `customerId` TEXT NOT NULL, `customerNameRaw` TEXT NOT NULL, `dateIso` TEXT NOT NULL, `productNameRaw` TEXT NOT NULL, `qty` REAL NOT NULL, `unit` TEXT NOT NULL, `totalAmount` REAL NOT NULL, `paidAmount` REAL NOT NULL, `paymentMode` TEXT NOT NULL, `balanceHint` REAL NOT NULL, `confidence` TEXT NOT NULL, `uncertaintyFlags` TEXT NOT NULL, `duplicateFingerprint` TEXT NOT NULL, `isDuplicateFlagged` INTEGER NOT NULL, `duplicateReason` TEXT NOT NULL, `status` TEXT NOT NULL, `linkedLedgerId` TEXT NOT NULL, `notes` TEXT NOT NULL, PRIMARY KEY(`entryId`))"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_import_entries_batchId` ON `notebook_import_entries` (`batchId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_import_entries_duplicateFingerprint` ON `notebook_import_entries` (`duplicateFingerprint`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_import_entries_customerId` ON `notebook_import_entries` (`customerId`)")

        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `voice_command_audits` (`auditId` TEXT NOT NULL, `commandFingerprint` TEXT NOT NULL, `transcriptText` TEXT NOT NULL, `locale` TEXT NOT NULL, `triggerMode` TEXT NOT NULL, `intentType` TEXT NOT NULL, `resolvedEntitySummary` TEXT NOT NULL, `status` TEXT NOT NULL, `resultMessage` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `confirmedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`auditId`))"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_voice_command_audits_createdAtMillis` ON `voice_command_audits` (`createdAtMillis`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_voice_command_audits_commandFingerprint` ON `voice_command_audits` (`commandFingerprint`)")

        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `smart_operation_audits` (`opId` TEXT NOT NULL, `source` TEXT NOT NULL, `targetEntityType` TEXT NOT NULL, `targetEntityId` TEXT NOT NULL, `summary` TEXT NOT NULL, `usedOnlineAi` INTEGER NOT NULL, `confirmedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`opId`))"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_smart_operation_audits_source` ON `smart_operation_audits` (`source`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_smart_operation_audits_confirmedAtMillis` ON `smart_operation_audits` (`confirmedAtMillis`)")

        sqlite.execSQL(
            "INSERT INTO product_photos VALUES ('ph1','prod_1','photos/ph1.jpg','hash_abc','sig_1',100,100,4096,1,1700000000000)"
        )
        sqlite.execSQL(
            "INSERT INTO smart_operation_audits VALUES ('op1','NOTEBOOK_IMPORT','BATCH','batch1','Imported 1',0,1700000001000)"
        )
        sqlite.close()

        val migratedDb = Room.databaseBuilder(context, SmartLocalDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*SmartLocalDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val photos = migratedDb.productPhotoDao().getAllPhotosOnce()
            val audits = migratedDb.smartAuditDao().getAllOperationAuditsOnce()
            assertEquals(1, photos.size)
            assertEquals("prod_1", photos.first().productId)
            assertEquals(1, audits.size)
            assertEquals("op1", audits.first().opId)

            val inserted = migratedDb.pendingSyncDao().insertIfAbsent(
                PendingSyncMutationEntity(
                    idempotencyKey = "bill_m1",
                    userId = "u1",
                    operationType = MutationOpType.CREATE_BILL,
                    targetEntityType = "BILL",
                    targetEntityId = "bill_abc",
                    payloadJson = "{}",
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            )
            assertTrue(inserted != -1L)
            assertEquals(1, migratedDb.pendingSyncDao().getPendingForUserOnce("u1").size)
        } finally {
            migratedDb.close()
        }
    }

    @Test
    fun offlineCommit_persistsLocalStoresAndOutbox_neverMarksBankVerified() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, SmartLocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val uid = "shop_offline_1"
            val retailStore = RetailOpsStore(context, uid)
            val upiStore = UpiPaymentStore(context, uid)
            val gateway = FakeRemoteMutationGateway()
            val coordinator = OfflineMutationCoordinator(
                pendingSyncDao = db.pendingSyncDao(),
                gateway = gateway,
                userId = uid,
                isNetworkAvailable = { false }
            )

            val payKey = IdempotencyKeys.forBillPayment("b1", "evt_gpay_99", "att_1")
            val reserved = coordinator.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = payKey,
                    userId = uid,
                    operationType = MutationOpType.RECORD_BILL_PAYMENT,
                    targetEntityType = "BILL",
                    targetEntityId = "b1",
                    secondaryEntityIdsJson = OfflineMutationPayloadCodec.encodeStringList(listOf("led_99")),
                    payloadJson = "{}",
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            )
            assertTrue(reserved)

            val audit = UpiPaymentAuditRecord(
                id = "aud_99",
                billId = "b1",
                billNumber = "INV-1001",
                customerId = "c1",
                customerName = "Raju",
                amountReceived = 250.0,
                paymentMethod = "UPI",
                origin = PaymentAuditOrigin.NOTIFICATION_ASSISTED,
                idempotencyKey = payKey,
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
            upiStore.save(UpiPaymentSnapshot(auditHistory = listOf(audit)))

            val tx = CustomerTransactionRecord(
                id = "tx_led_99",
                sourceKey = "ledger:led_99",
                customerId = "c1",
                customerName = "Raju",
                billId = "b1",
                billNumber = "INV-1001",
                txType = "PAYMENT",
                totalAmount = 250.0,
                paymentMethod = "UPI",
                upiAmount = 250.0,
                paidAmount = 250.0,
                paymentStatus = "PAID",
                idempotencyKey = payKey,
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
            retailStore.save(RetailOpsSnapshot(customerTransactions = listOf(tx)))

            coordinator.markDispatchedPending(payKey)

            val queued = db.pendingSyncDao().getByKey(payKey)
            assertNotNull(queued)
            assertEquals(SyncStatus.LOCAL_QUEUED, queued!!.syncStatus)
            assertFalse(queued.bankVerified)
            assertTrue(queued.firestoreDispatched)

            // Reload fresh store instances to prove durable synchronous disk commit
            val reloadedUpi = UpiPaymentStore(context, uid).load()
            val reloadedRetail = RetailOpsStore(context, uid).load()
            assertEquals(SyncStatus.LOCAL_QUEUED, reloadedUpi.auditHistory.first().syncStatus)
            assertFalse(reloadedUpi.auditHistory.first().bankVerified)
            assertEquals(SyncStatus.LOCAL_QUEUED, reloadedRetail.customerTransactions.first().syncStatus)
            assertFalse(reloadedRetail.customerTransactions.first().bankVerified)
        } finally {
            db.close()
        }
    }

    @Test
    fun idempotency_preventsDuplicateBillsPaymentsReturnsAndNotebookImports() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, SmartLocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val uid = "shop_idem_1"
            val coordinator = OfflineMutationCoordinator(
                pendingSyncDao = db.pendingSyncDao(),
                gateway = FakeRemoteMutationGateway(),
                userId = uid
            )

            // 1. Duplicate checkout with same client attempt key
            val billKey = IdempotencyKeys.forBill("attempt_42")
            assertTrue(
                coordinator.tryReserveMutation(
                    PendingSyncMutationEntity(
                        idempotencyKey = billKey,
                        userId = uid,
                        operationType = MutationOpType.CREATE_BILL,
                        targetEntityType = "BILL",
                        targetEntityId = IdempotencyKeys.deterministicDocId("bill", billKey),
                        payloadJson = "{}"
                    )
                )
            )
            assertFalse(
                coordinator.tryReserveMutation(
                    PendingSyncMutationEntity(
                        idempotencyKey = billKey,
                        userId = uid,
                        operationType = MutationOpType.CREATE_BILL,
                        targetEntityType = "BILL",
                        targetEntityId = IdempotencyKeys.deterministicDocId("bill", billKey),
                        payloadJson = "{}"
                    )
                )
            )

            // 2. Duplicate GPay notification confirmation (different attemptKey, same detectedEventId)
            val payKey1 = IdempotencyKeys.forBillPayment("b_5", "evt_gpay_1", "att_a")
            val payKey2 = IdempotencyKeys.forBillPayment("b_5", "evt_gpay_1", "att_b")
            assertEquals(payKey1, payKey2)
            assertTrue(
                coordinator.tryReserveMutation(
                    PendingSyncMutationEntity(
                        idempotencyKey = payKey1,
                        userId = uid,
                        operationType = MutationOpType.RECORD_BILL_PAYMENT,
                        targetEntityType = "BILL",
                        targetEntityId = "b_5",
                        payloadJson = "{}"
                    )
                )
            )
            assertFalse(
                coordinator.tryReserveMutation(
                    PendingSyncMutationEntity(
                        idempotencyKey = payKey2,
                        userId = uid,
                        operationType = MutationOpType.RECORD_BILL_PAYMENT,
                        targetEntityType = "BILL",
                        targetEntityId = "b_5",
                        payloadJson = "{}"
                    )
                )
            )

            // 3. Duplicate bill return
            val retKey = IdempotencyKeys.forReturnOrExchange("b_5", exchange = false)
            assertTrue(
                coordinator.tryReserveMutation(
                    PendingSyncMutationEntity(
                        idempotencyKey = retKey,
                        userId = uid,
                        operationType = MutationOpType.RETURN_EXCHANGE_BILL,
                        targetEntityType = "BILL",
                        targetEntityId = "b_5",
                        payloadJson = "{}"
                    )
                )
            )
            assertFalse(
                coordinator.tryReserveMutation(
                    PendingSyncMutationEntity(
                        idempotencyKey = retKey,
                        userId = uid,
                        operationType = MutationOpType.RETURN_EXCHANGE_BILL,
                        targetEntityType = "BILL",
                        targetEntityId = "b_5",
                        payloadJson = "{}"
                    )
                )
            )

            // 4. Duplicate notebook import batch
            val nbKey = IdempotencyKeys.forNotebookImport("batch_900")
            assertTrue(
                coordinator.tryReserveMutation(
                    PendingSyncMutationEntity(
                        idempotencyKey = nbKey,
                        userId = uid,
                        operationType = MutationOpType.NOTEBOOK_IMPORT,
                        targetEntityType = "BATCH",
                        targetEntityId = "batch_900",
                        payloadJson = "{}"
                    )
                )
            )
            assertFalse(
                coordinator.tryReserveMutation(
                    PendingSyncMutationEntity(
                        idempotencyKey = nbKey,
                        userId = uid,
                        operationType = MutationOpType.NOTEBOOK_IMPORT,
                        targetEntityType = "BATCH",
                        targetEntityId = "batch_900",
                        payloadJson = "{}"
                    )
                )
            )

            assertEquals(4, db.pendingSyncDao().getPendingForUserOnce(uid).size)
        } finally {
            db.close()
        }
    }

    @Test
    fun forceStopAndRestartRecovery_offlineQueueSurvivesAndPromotesWithoutDuplicateReplay() = runBlocking {
        val dbFile = newTempDbFile("force_stop_recovery")
        val uid = "shop_recover_1"
        val billKey = IdempotencyKeys.forBill("bill_offline_1")
        val billDocId = IdempotencyKeys.deterministicDocId("bill", billKey)
        val khataKey = IdempotencyKeys.forKhataEntry("cust_1", "khata_offline_1")
        val khataLedId = IdempotencyKeys.deterministicDocId("led", khataKey)

        // Phase 1: Pre-force-stop session (OFFLINE)
        val db1 = Room.databaseBuilder(context, SmartLocalDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*SmartLocalDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val gateway1 = FakeRemoteMutationGateway()
        val coord1 = OfflineMutationCoordinator(
            pendingSyncDao = db1.pendingSyncDao(),
            gateway = gateway1,
            userId = uid,
            isNetworkAvailable = { false }
        )

        coord1.tryReserveMutation(
            PendingSyncMutationEntity(
                idempotencyKey = billKey,
                userId = uid,
                operationType = MutationOpType.CREATE_BILL,
                targetEntityType = "BILL",
                targetEntityId = billDocId,
                payloadJson = """{"billId":"$billDocId"}""",
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
        )
        // Simulate Firestore SDK accepted into local cache before device was force-stopped
        coord1.markDispatchedPending(billKey)

        coord1.tryReserveMutation(
            PendingSyncMutationEntity(
                idempotencyKey = khataKey,
                userId = uid,
                operationType = MutationOpType.KHATA_ENTRY,
                targetEntityType = "CUSTOMER",
                targetEntityId = "cust_1",
                secondaryEntityIdsJson = OfflineMutationPayloadCodec.encodeStringList(listOf(khataLedId)),
                payloadJson = """{"ledgerId":"$khataLedId"}""",
                syncStatus = SyncStatus.LOCAL_QUEUED,
                bankVerified = false
            )
        )

        val retailStore1 = RetailOpsStore(context, uid)
        retailStore1.save(
            RetailOpsSnapshot(
                customerTransactions = listOf(
                    CustomerTransactionRecord(
                        id = "tx_b",
                        sourceKey = "bill:$billDocId",
                        customerId = "cust_1",
                        customerName = "Mohan",
                        billId = billDocId,
                        txType = "PURCHASE",
                        totalAmount = 100.0,
                        paymentMethod = "UPI",
                        upiAmount = 100.0,
                        idempotencyKey = billKey,
                        syncStatus = SyncStatus.LOCAL_QUEUED,
                        bankVerified = false
                    ),
                    CustomerTransactionRecord(
                        id = "tx_k",
                        sourceKey = "ledger:$khataLedId",
                        customerId = "cust_1",
                        customerName = "Mohan",
                        txType = "PAYMENT",
                        totalAmount = 50.0,
                        paymentMethod = "UPI",
                        upiAmount = 50.0,
                        idempotencyKey = khataKey,
                        syncStatus = SyncStatus.LOCAL_QUEUED,
                        bankVerified = false
                    )
                )
            )
        )
        db1.close() // Simulate force-stop / process termination

        // Phase 2: Restart session — still offline first, then connectivity returns
        var isOnline = false
        val db2 = Room.databaseBuilder(context, SmartLocalDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*SmartLocalDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val retailStore2 = RetailOpsStore(context, uid)
            val gateway2 = FakeRemoteMutationGateway().apply {
                // Firestore SDK cache flush delivered billDocId to server, khataLedId was NOT dispatched yet
                serverDocs += "bills/$billDocId"
            }
            val coord2 = OfflineMutationCoordinator(
                pendingSyncDao = db2.pendingSyncDao(),
                gateway = gateway2,
                userId = uid,
                onMutationSyncedCallback = { syncedKey ->
                    val snap = retailStore2.load()
                    retailStore2.save(
                        snap.copy(
                            customerTransactions = snap.customerTransactions.map { tx ->
                                if (tx.idempotencyKey == syncedKey) tx.copy(syncStatus = SyncStatus.SYNCED) else tx
                            }
                        )
                    )
                },
                isNetworkAvailable = { isOnline }
            )

            coord2.refreshSummaryFromDb()
            assertEquals(2, coord2.summary.value.pendingCount)
            assertEquals(0, coord2.syncPending(forceRetryAll = false))

            // Connectivity recovers
            isOnline = true
            val syncedCount = coord2.syncPending(forceRetryAll = false)
            assertEquals(2, syncedCount)

            // Dispatched bill verified on server -> NEVER replayed twice; undispatched khata -> replayed once
            assertFalse(billKey in gateway2.replayedKeys)
            assertEquals(listOf(khataKey), gateway2.replayedKeys)

            assertEquals(0, db2.pendingSyncDao().getPendingForUserOnce(uid).size)
            assertEquals(SyncStatus.SYNCED, db2.pendingSyncDao().getByKey(billKey)!!.syncStatus)
            assertEquals(SyncStatus.SYNCED, db2.pendingSyncDao().getByKey(khataKey)!!.syncStatus)

            val updatedTxs = RetailOpsStore(context, uid).load().customerTransactions
            assertTrue(updatedTxs.all { it.syncStatus == SyncStatus.SYNCED })
            // Critical safety invariant: remote sync NEVER claims bank verification
            assertTrue(updatedTxs.none { it.bankVerified })
        } finally {
            db2.close()
        }
    }

    @Test
    fun dispatchedMutation_unknownRemoteOutcome_neverReplaysUntilServerConfirmsAbsence() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, SmartLocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val uid = "shop_unknown_outcome"
            val docId = "bill_ambiguous_1"
            val key = IdempotencyKeys.forBill(docId)
            val gateway = FakeRemoteMutationGateway().apply {
                waitResult = false
                unknownServerDocs += "bills/$docId"
            }
            val coordinator = OfflineMutationCoordinator(
                pendingSyncDao = db.pendingSyncDao(),
                gateway = gateway,
                userId = uid,
                isNetworkAvailable = { true }
            )
            coordinator.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = uid,
                    operationType = MutationOpType.CREATE_BILL,
                    targetEntityType = "BILL",
                    targetEntityId = docId,
                    payloadJson = "{}",
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    firestoreDispatched = true,
                    bankVerified = false
                )
            )

            // A flush timeout is inconclusive: replay could duplicate a bill already accepted by Firestore.
            assertEquals(0, coordinator.syncPending())
            assertTrue(gateway.replayedKeys.isEmpty())
            assertTrue(db.pendingSyncDao().getByKey(key)!!.firestoreDispatched)

            // Even after the flush completes, an unavailable server read must not be treated as absence.
            gateway.waitResult = true
            assertEquals(0, coordinator.syncPending())
            assertTrue(gateway.replayedKeys.isEmpty())
            assertTrue(db.pendingSyncDao().getByKey(key)!!.firestoreDispatched)

            // Replay becomes safe only after the server explicitly confirms the document is absent.
            gateway.unknownServerDocs.clear()
            assertEquals(1, coordinator.syncPending())
            assertEquals(listOf(key), gateway.replayedKeys)
            assertEquals(SyncStatus.SYNCED, db.pendingSyncDao().getByKey(key)!!.syncStatus)
        } finally {
            db.close()
        }
    }

    @Test
    fun failedRemoteWrite_recordsBackoff_preservesLocalData_andRecoversOnSyncNow() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, SmartLocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val uid = "shop_fail_1"
            var clockMs = 1_000_000L
            var shouldFail = true
            val gateway = FakeRemoteMutationGateway().apply {
                replayOutcomeByKey = { m ->
                    if (shouldFail) Result.failure(RuntimeException("Simulated transient network error"))
                    else Result.success(RemoteDispatchOutcome(primaryDocId = m.targetEntityId, dispatchedToCache = true, syncedToServer = true))
                }
            }
            val coordinator = OfflineMutationCoordinator(
                pendingSyncDao = db.pendingSyncDao(),
                gateway = gateway,
                userId = uid,
                isNetworkAvailable = { true },
                nowMillis = { clockMs }
            )

            val key = IdempotencyKeys.forKhataEntry("cust_2", "fail_case_1")
            coordinator.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = key,
                    userId = uid,
                    operationType = MutationOpType.KHATA_ENTRY,
                    targetEntityType = "CUSTOMER",
                    targetEntityId = "cust_2",
                    payloadJson = "{}",
                    syncStatus = SyncStatus.LOCAL_QUEUED,
                    bankVerified = false
                )
            )

            // Initial sync fails -> marked FAILED with backoff
            assertEquals(0, coordinator.syncPending(forceRetryAll = false))
            val failedRow = db.pendingSyncDao().getByKey(key)!!
            assertEquals(SyncStatus.FAILED, failedRow.syncStatus)
            assertEquals(1, failedRow.attemptCount)
            assertTrue(failedRow.nextRetryAtMillis > clockMs)
            assertTrue(failedRow.lastError.contains("Simulated transient"))

            // Normal sync before backoff expires does NOT hammer server
            val countBeforeBackoff = gateway.replayedKeys.size
            coordinator.syncPending(forceRetryAll = false)
            assertEquals(countBeforeBackoff, gateway.replayedKeys.size)

            // Manual "Sync Now" (forceRetryAll = true) recovers once network succeeds
            shouldFail = false
            assertEquals(1, coordinator.syncPending(forceRetryAll = true))
            val recoveredRow = db.pendingSyncDao().getByKey(key)!!
            assertEquals(SyncStatus.SYNCED, recoveredRow.syncStatus)
            assertEquals("", recoveredRow.lastError)
        } finally {
            db.close()
        }
    }

    @Test
    fun payloadCodecAndDeterministicIds_roundtripAndComplyWithFirestoreRules() {
        val trickyInputs = listOf(
            "nb_1:row:with spaces/and$%^",
            "very_long_key_" + "x".repeat(200),
            "hindi_रामू_123"
        )
        val firestoreIdRegex = Regex("^[a-zA-Z0-9_-]{1,128}$")
        trickyInputs.forEach { raw ->
            val docId = IdempotencyKeys.deterministicDocId("nbled", raw)
            assertTrue("Invalid docId: $docId", firestoreIdRegex.matches(docId))
        }

        val prod = Product(id = "p1", name = "Atta", sellingPrice = 240.0, stockQty = 5.0)
        val cust = Customer(id = "c1", name = "Raju", udhaarBalance = 100.0)
        val billPayload = JSONObject(
            OfflineMutationPayloadCodec.encodeCreateBill(
                billId = "bill_123",
                ledgerId = "led_123",
                cart = listOf(CartItem(prod, 2.0, customSellingPrice = 235.0)),
                customer = cust,
                paymentMode = "PARTIAL",
                discountAmount = 10.0,
                paidAmountInput = 200.0,
                notes = "Test",
                billSequence = 5,
                dueDays = 14,
                pointsRedeemed = 5,
                nextBatchByProductId = mapOf("p1" to ("B1" to "2027-01-01"))
            )
        )
        assertEquals("bill_123", billPayload.getString("billId"))
        assertEquals(235.0, billPayload.getJSONArray("cart").getJSONObject(0).getDouble("customSellingPrice"), 0.01)

        val poPayload = JSONObject(
            OfflineMutationPayloadCodec.encodeCreatePo(
                poId = "po_1",
                supplierId = "s1",
                supplierName = "Metro",
                lines = listOf(PoLineParsed("p1", "Atta", 10.0, 210.0)),
                paidAmount = 500.0,
                invoiceRef = "M-99",
                notes = "Weekly",
                poSequence = 3
            )
        )
        val decodedLines = OfflineMutationPayloadCodec.decodePoLines(poPayload.getJSONArray("lines"))
        assertEquals(1, decodedLines.size)
        assertEquals("Atta", decodedLines.first().name)

        val nbJson = JSONObject(
            OfflineMutationPayloadCodec.encodeNotebookImport(
                batchId = "b_1",
                rows = listOf(
                    NotebookImportEntryEntity(
                        entryId = "e1",
                        batchId = "b_1",
                        pageId = "pg1",
                        customerId = "c1",
                        customerNameRaw = "Raju",
                        totalAmount = 150.0,
                        paymentMode = "CREDIT",
                        duplicateFingerprint = "fp1"
                    )
                ),
                customersById = mapOf("c1" to cust),
                preallocatedLedgerIds = mapOf("e1" to "led_e1")
            )
        )
        assertEquals("led_e1", nbJson.getJSONArray("rows").getJSONObject(0).getString("linkedLedgerId"))

        val settingsJson = JSONObject(
            OfflineMutationPayloadCodec.encodeSettingsMutation(ShopSettings(shopName = "Shree Kirana"), exists = true)
        )
        assertEquals("Shree Kirana", OfflineMutationPayloadCodec.decodeSettings(settingsJson.getJSONObject("settings")).shopName)
        assertTrue(settingsJson.getBoolean("exists"))
    }

    @Test
    fun pendingTargetIdsFlow_tracksUnconfirmedBillsUntilSynced() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, SmartLocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val uid = "shop_targets"
            val coordinator = OfflineMutationCoordinator(
                pendingSyncDao = db.pendingSyncDao(),
                gateway = FakeRemoteMutationGateway(),
                userId = uid
            )
            val billKey = IdempotencyKeys.forBill("t1")
            val billId = IdempotencyKeys.deterministicDocId("bill", billKey)
            coordinator.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = billKey,
                    userId = uid,
                    operationType = MutationOpType.CREATE_BILL,
                    targetEntityType = "BILL",
                    targetEntityId = billId,
                    payloadJson = "{}"
                )
            )
            assertTrue(billId in coordinator.pendingTargetIds.value)
            coordinator.markSynced(billKey)
            assertFalse(billId in coordinator.pendingTargetIds.value)
        } finally {
            db.close()
        }
    }
}
