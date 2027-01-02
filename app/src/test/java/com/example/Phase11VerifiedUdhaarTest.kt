package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.BackupRestorePlanner
import com.example.core.BiQueryIntent
import com.example.core.BusinessAnalysisEngine
import com.example.core.BusinessDataProvider
import com.example.core.CustomerAckPinEngine
import com.example.core.IdempotencyKeys
import com.example.core.MutationOpType
import com.example.core.OfflineMutationCoordinator
import com.example.core.OfflineMutationPayloadCodec
import com.example.core.OfflineSyncSummary
import com.example.core.PinVerifyOutcome
import com.example.core.RemoteDispatchOutcome
import com.example.core.RemoteMutationGateway
import com.example.core.SinchanIntentParser
import com.example.core.SinchanQueryEngine
import com.example.core.SmartBackupArchiveCodec
import com.example.core.SyncStatus
import com.example.core.UdhaarAckMethod
import com.example.core.UdhaarAckStatus
import com.example.core.UdhaarDisputeCategory
import com.example.core.UdhaarDisputeStatus
import com.example.core.UdhaarHistoryFilter
import com.example.core.UdhaarItemSnapshot
import com.example.core.VerifiedUdhaarEngine
import com.example.data.AppPrivateImageStore
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.LedgerEntry
import com.example.data.PendingSyncMutationEntity
import com.example.data.Product
import com.example.data.RefundRecord
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.SmartLocalDatabase
import com.example.data.SmartLocalMetadataSnapshot
import com.example.data.SmartMediaRepository
import com.example.data.UpiPaymentSnapshot
import com.example.data.encodeBillLine
import com.google.firebase.Timestamp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Date

private class Phase11FakeGateway : RemoteMutationGateway {
    val replayedOps = mutableListOf<String>()
    val serverDocs = mutableSetOf<String>()

    override suspend fun waitForPendingRemoteWrites(timeoutMs: Long): Boolean = true

    override suspend fun checkDocumentSyncedOnServer(uid: String, collection: String, docId: String): Boolean? =
        "$collection/$docId" in serverDocs

    override suspend fun replayMutation(uid: String, mutation: PendingSyncMutationEntity): Result<RemoteDispatchOutcome> {
        replayedOps += "${mutation.operationType}:${mutation.targetEntityId}"
        val col = when (mutation.operationType) {
            MutationOpType.SAVE_UDHAAR_ACK -> "verified_udhaar_records"
            MutationOpType.SAVE_UDHAAR_DISPUTE -> "udhaar_disputes"
            else -> "bills"
        }
        serverDocs += "$col/${mutation.targetEntityId}"
        return Result.success(
            RemoteDispatchOutcome(
                primaryDocId = mutation.targetEntityId,
                dispatchedToCache = true,
                syncedToServer = true
            )
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase11VerifiedUdhaarTest {

    private lateinit var context: Context
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        tempFiles.forEach { f ->
            f.delete()
            File("${f.absolutePath}-wal").delete()
            File("${f.absolutePath}-shm").delete()
        }
        tempFiles.clear()
    }

    private fun tempDbFile(name: String): File =
        File(context.cacheDir, "$name-${System.nanoTime()}.db").also { tempFiles.add(it) }

    @Test
    fun verifiedUdhaarRecord_separatesPreviousDueAndNewCredit_andHonestOtpCheck() {
        val otp = VerifiedUdhaarEngine.checkOtpProviderAvailability()
        assertFalse(otp.isAvailable)
        assertTrue(otp.statusLabel.contains("Unavailable", ignoreCase = true))

        val customer = Customer(id = "cust1", name = "Suresh Kirana", phone = "9876543210", udhaarBalance = 500.0)
        val items = listOf(
            UdhaarItemSnapshot("p1", "Tata Salt", "1kg", "pcs", 2.0, 28.0, 0.0, 56.0),
            UdhaarItemSnapshot("p2", "Fortune Oil", "1L", "btl", 1.0, 144.0, 0.0, 144.0)
        )

        // Customer ack WITHOUT shopkeeper confirmation stays PENDING (never VERIFIED)
        val pendingRes = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = "ack_1",
            userId = "shop_uid_1",
            billId = "bill_1",
            billNumber = "INV-1001",
            customer = customer,
            items = items,
            subtotal = 200.0,
            discountAmount = 0.0,
            taxAmount = 0.0,
            totalBillAmount = 200.0,
            paidAtBillTime = 50.0,
            previousOutstandingBalance = 500.0,
            newCreditAmount = 150.0,
            ackMethod = UdhaarAckMethod.CUSTOMER_PIN,
            customerAcknowledged = true,
            customerDeclined = false,
            shopkeeperUid = "",
            shopkeeperConfirmedAtMillis = 0L
        )
        assertTrue(pendingRes.isSuccess)
        val pendingRec = pendingRes.getOrThrow()
        assertEquals(UdhaarAckStatus.PENDING, pendingRec.status)
        assertEquals(500.0, pendingRec.previousOutstandingBalance, 0.01)
        assertEquals(150.0, pendingRec.newCreditAmount, 0.01)
        assertEquals(50.0, pendingRec.paidAtBillTime, 0.01)
        assertEquals("ACK-INV-1001-V1", pendingRec.receiptNumber)

        // Attempting VERIFIED without shopkeeper UID must fail
        val unauthedVerified = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = "ack_2",
            userId = "shop_uid_1",
            billId = "bill_1",
            billNumber = "INV-1001",
            customer = customer,
            items = items,
            subtotal = 200.0,
            discountAmount = 0.0,
            taxAmount = 0.0,
            totalBillAmount = 200.0,
            paidAtBillTime = 50.0,
            previousOutstandingBalance = 500.0,
            newCreditAmount = 150.0,
            ackMethod = UdhaarAckMethod.CUSTOMER_PIN,
            customerAcknowledged = true,
            customerDeclined = false,
            shopkeeperUid = "",
            shopkeeperConfirmedAtMillis = 123456L
        )
        assertTrue(unauthedVerified.isFailure)

        // Digital signature without path fails
        val missingSig = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = "ack_3",
            userId = "shop_uid_1",
            billId = "bill_1",
            billNumber = "INV-1001",
            customer = customer,
            items = items,
            subtotal = 200.0,
            discountAmount = 0.0,
            taxAmount = 0.0,
            totalBillAmount = 200.0,
            paidAtBillTime = 0.0,
            previousOutstandingBalance = 500.0,
            newCreditAmount = 200.0,
            ackMethod = UdhaarAckMethod.DIGITAL_SIGNATURE,
            customerAcknowledged = true,
            customerDeclined = false,
            signatureRelativePath = "",
            shopkeeperUid = "shop_uid_1",
            shopkeeperEmail = "owner@dukan.in",
            shopkeeperConfirmedAtMillis = 123456L
        )
        assertTrue(missingSig.isFailure)
    }

    @Test
    fun createAcknowledgementRecord_rejectsNonFiniteAndNegativeFinancialInputs() {
        val customer = Customer(id = "cust_validation", name = "Validation Customer")
        fun create(
            subtotal: Double = 10.0,
            paidAtBillTime: Double = 0.0,
            newCreditAmount: Double = 10.0,
            items: List<UdhaarItemSnapshot> = emptyList()
        ) = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = "ack_validation",
            userId = "shop_validation",
            billId = "bill_validation",
            billNumber = "INV-VALIDATION",
            customer = customer,
            items = items,
            subtotal = subtotal,
            discountAmount = 0.0,
            taxAmount = 0.0,
            totalBillAmount = 10.0,
            paidAtBillTime = paidAtBillTime,
            previousOutstandingBalance = 0.0,
            newCreditAmount = newCreditAmount,
            ackMethod = UdhaarAckMethod.NONE,
            customerAcknowledged = false,
            customerDeclined = false
        )

        assertTrue(create(newCreditAmount = Double.NaN).isFailure)
        assertTrue(create(subtotal = Double.POSITIVE_INFINITY).isFailure)
        assertTrue(create(paidAtBillTime = -1.0).isFailure)
        assertTrue(
            create(items = listOf(UdhaarItemSnapshot("p1", "Invalid qty", "", "pcs", Double.NaN, 2.0, 0.0, 2.0))).isFailure
        )
    }

    @Test
    fun reconcileSummary_doesNotDoubleCountLedgerRowsMirroredAsCustomerTransactions() {
        val customer = Customer(id = "cust_dedup", name = "Raju", udhaarBalance = 50.0)
        val record = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = "ack_dedup",
            userId = "shop_dedup",
            billId = "bill_dedup",
            billNumber = "INV-DEDUP",
            customer = customer,
            items = emptyList(),
            subtotal = 100.0,
            discountAmount = 0.0,
            taxAmount = 0.0,
            totalBillAmount = 100.0,
            paidAtBillTime = 0.0,
            previousOutstandingBalance = 0.0,
            newCreditAmount = 100.0,
            ackMethod = UdhaarAckMethod.NONE,
            customerAcknowledged = false,
            customerDeclined = false,
            saveAsUnverified = true,
            shopkeeperUid = "shop_dedup",
            shopkeeperConfirmedAtMillis = 100L
        ).getOrThrow()
        val txMirror = CustomerTransactionRecord(
            id = "tx_led_payment_1",
            sourceKey = "ledger:payment_1",
            customerId = customer.id,
            customerName = customer.name,
            billId = record.billId,
            billNumber = record.billNumber,
            txType = "PAYMENT",
            paidAmount = 50.0
        )
        val ledgerRow = LedgerEntry(
            id = "payment_1",
            customerId = customer.id,
            customerName = customer.name,
            entryType = "PAYMENT",
            amount = 50.0,
            paymentMode = "CASH",
            note = "Payment for ${record.billNumber}"
        )

        val summary = VerifiedUdhaarEngine.reconcileSummary(
            record = record,
            allRecords = listOf(record),
            bills = emptyList(),
            customers = listOf(customer),
            refunds = emptyList(),
            disputes = emptyList(),
            ledger = listOf(ledgerRow),
            customerTransactions = listOf(txMirror)
        )
        assertEquals(50.0, summary.paidSinceBill, 0.01)
        assertEquals(50.0, summary.currentBillRemainingDue, 0.01)
    }

    @Test
    fun createDisputeRecord_rejectsAcknowledgementFromAnotherShop() {
        val customer = Customer(id = "cust_owner", name = "Owner Customer")
        val foreignRecord = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = "ack_foreign",
            userId = "shop_a",
            billId = "bill_foreign",
            billNumber = "INV-FOREIGN",
            customer = customer,
            items = emptyList(),
            subtotal = 10.0,
            discountAmount = 0.0,
            taxAmount = 0.0,
            totalBillAmount = 10.0,
            paidAtBillTime = 0.0,
            previousOutstandingBalance = 0.0,
            newCreditAmount = 10.0,
            ackMethod = UdhaarAckMethod.NONE,
            customerAcknowledged = false,
            customerDeclined = false,
            saveAsUnverified = true,
            shopkeeperUid = "shop_a",
            shopkeeperConfirmedAtMillis = 100L
        ).getOrThrow()

        val result = VerifiedUdhaarEngine.createDisputeRecord(
            disputeId = "dispute_cross_shop",
            userId = "shop_b",
            record = foreignRecord,
            category = UdhaarDisputeCategory.OTHER_CLARIFICATION,
            description = "Cross-shop record test"
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun customerAckPin_hashesWithSalt_enforcesLockout_andAllowsShopkeeperReset() {
        val weak = CustomerAckPinEngine.createPinRecord("c1", "uid1", "1234")
        assertTrue(weak.isFailure)

        val now = 1_700_000_000_000L
        var stored = CustomerAckPinEngine.createPinRecord("c1", "uid1", "4829", nowMs = now).getOrThrow()
        assertNotEquals("4829", stored.pinHashBase64)
        assertFalse(stored.pinHashBase64.contains("4829"))
        assertTrue(stored.pinSaltBase64.isNotBlank())

        // Correct PIN passes
        val ok = CustomerAckPinEngine.verifyPin(stored, "4829", nowMs = now + 1000L)
        assertTrue(ok is PinVerifyOutcome.Verified)

        // 5 wrong attempts trigger 15-minute lockout
        repeat(4) { idx ->
            val miss = CustomerAckPinEngine.verifyPin(stored, "9999", nowMs = now + 2000L + idx)
            assertTrue(miss is PinVerifyOutcome.Mismatch)
            stored = (miss as PinVerifyOutcome.Mismatch).updatedEntity
            assertFalse(miss.isNowLocked)
        }
        val fifth = CustomerAckPinEngine.verifyPin(stored, "9999", nowMs = now + 3000L)
        assertTrue(fifth is PinVerifyOutcome.Mismatch)
        assertTrue((fifth as PinVerifyOutcome.Mismatch).isNowLocked)
        stored = fifth.updatedEntity

        val blockedEvenIfRight = CustomerAckPinEngine.verifyPin(stored, "4829", nowMs = now + 10_000L)
        assertTrue(blockedEvenIfRight is PinVerifyOutcome.Locked)

        // Shopkeeper session reset creates fresh salt/hash and clears lockout
        val reset = CustomerAckPinEngine.createPinRecord("c1", "uid1", "7391", nowMs = now + 20_000L).getOrThrow()
        assertNotEquals(stored.pinSaltBase64, reset.pinSaltBase64)
        assertTrue(CustomerAckPinEngine.verifyPin(reset, "7391", nowMs = now + 21_000L) is PinVerifyOutcome.Verified)
    }

    @Test
    fun signatureStore_writesLocalPngWithSha256_notRoomBlob(): Unit = runBlocking {
        val store = AppPrivateImageStore(context)
        val bmp = Bitmap.createBitmap(120, 60, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.WHITE)
        val saved = store.saveSignatureBitmap(bmp)
        assertTrue(saved.relativePath.startsWith("signatures/sig_"))
        assertTrue(saved.relativePath.endsWith(".png"))
        assertEquals(64, saved.sha256Hash.length)

        val resolved = store.resolveSafeFile(saved.relativePath)
        assertNotNull(resolved)
        assertTrue(resolved!!.exists())
        val bytes = resolved.readBytes()
        assertEquals(saved.sha256Hash, IdempotencyKeys.sha256Hex(bytes))
        resolved.delete()
    }

    @Test
    fun supersedeRevision_preservesImmutableV1_andReconcilesLiveRepaymentsAndDisputes() {
        val now = 1_750_000_000_000L
        val customer = Customer(id = "c1", name = "Meera Store", phone = "9988776655", udhaarBalance = 600.0)
        val v1Items = listOf(UdhaarItemSnapshot("p1", "Atta", "5kg", "bag", 1.0, 250.0, 0.0, 250.0))
        val v1 = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = "ack_v1",
            userId = "uid1",
            billId = "bill_99",
            billNumber = "INV-1099",
            billVersion = 1,
            customer = customer,
            items = v1Items,
            subtotal = 250.0,
            discountAmount = 0.0,
            taxAmount = 0.0,
            totalBillAmount = 250.0,
            paidAtBillTime = 0.0,
            previousOutstandingBalance = 350.0,
            newCreditAmount = 250.0,
            ackMethod = UdhaarAckMethod.DIGITAL_SIGNATURE,
            customerAcknowledged = true,
            customerDeclined = false,
            signatureRelativePath = "signatures/sig_abc.png",
            signatureSha256 = "abc123",
            shopkeeperUid = "uid1",
            shopkeeperEmail = "shop@test.com",
            shopkeeperConfirmedAtMillis = now,
            nowMillis = now
        ).getOrThrow()

        val v2Items = listOf(UdhaarItemSnapshot("p1", "Atta", "5kg", "bag", 2.0, 250.0, 0.0, 500.0))
        val (supersededV1, pendingV2) = VerifiedUdhaarEngine.createSupersededRevision(
            previousRecord = v1,
            newAckId = "ack_v2",
            updatedItems = v2Items,
            updatedSubtotal = 500.0,
            updatedDiscount = 0.0,
            updatedTax = 0.0,
            updatedTotalBillAmount = 500.0,
            updatedPaidAtBillTime = 100.0,
            updatedNewCreditAmount = 400.0,
            reason = "Added 1 more 5kg bag",
            nowMillis = now + 5_000L
        )

        // v1 snapshot numbers & signature stay untouched while status transitions to SUPERSEDED
        assertEquals(UdhaarAckStatus.SUPERSEDED, supersededV1.status)
        assertEquals("ack_v2", supersededV1.supersededByAckId)
        assertEquals(250.0, supersededV1.newCreditAmount, 0.01)
        assertEquals("signatures/sig_abc.png", supersededV1.signatureRelativePath)

        // v2 requires fresh customer + shopkeeper consent
        assertEquals(2, pendingV2.billVersion)
        assertEquals(UdhaarAckStatus.PENDING, pendingV2.status)
        assertEquals("ack_v1", pendingV2.supersedesAckId)
        assertEquals(400.0, pendingV2.newCreditAmount, 0.01)
        assertEquals(0L, pendingV2.customerAckAtMillis)
        assertEquals(0L, pendingV2.shopkeeperConfirmedAtMillis)

        // Log a dispute -> NEVER alters balances
        val dispute = VerifiedUdhaarEngine.createDisputeRecord(
            disputeId = "disp_1",
            userId = "uid1",
            record = pendingV2,
            category = UdhaarDisputeCategory.QUANTITY_DISPUTE,
            description = "Checking 2nd bag delivery",
            nowMillis = now + 6_000L
        ).getOrThrow()
        assertEquals(UdhaarDisputeStatus.OPEN, dispute.status)

        // Linked bill had subsequent payment of 150 + initial 100 = 250 paid, remaining 250
        val linkedBill = Bill(
            id = "bill_99",
            billNumber = "INV-1099",
            customerId = "c1",
            customerName = "Meera Store",
            totalAmount = 500.0,
            paidAmount = 250.0,
            dueAmount = 250.0,
            status = "PARTIAL_PAID"
        )
        val summary = VerifiedUdhaarEngine.reconcileSummary(
            record = pendingV2,
            allRecords = listOf(supersededV1, pendingV2),
            bills = listOf(linkedBill),
            customers = listOf(customer.copy(udhaarBalance = 600.0)),
            refunds = emptyList(),
            disputes = listOf(dispute)
        )
        assertEquals(400.0, summary.originalCreditAmount, 0.01)
        assertEquals(150.0, summary.paidSinceBill, 0.01)
        assertEquals(250.0, summary.currentBillRemainingDue, 0.01)
        assertEquals("PARTIAL", summary.settlementStatusLabel)
        assertEquals(1, summary.activeDisputeCount)
        assertEquals(2, summary.versionChain.size)
        assertTrue(VerifiedUdhaarEngine.matchesFilter(summary, UdhaarHistoryFilter.DISPUTED))
        assertTrue(VerifiedUdhaarEngine.matchesFilter(summary, UdhaarHistoryFilter.OUTSTANDING))

        // Shared receipt includes legal support disclaimer (never claims legal proof)
        val shareText = VerifiedUdhaarEngine.buildReceiptShareText(summary, ShopSettings(shopName = "Apna Kirana"))
        assertTrue(shareText.contains(VerifiedUdhaarEngine.LEGAL_SUPPORT_DISCLAIMER))
        assertFalse(shareText.contains("guarantees legal proof", ignoreCase = true))
    }

    @Test
    fun roomMigration_v2ToV3_andOfflineOutboxAndBackupRoundTrip_workEndToEnd() = runBlocking {
        val dbFile = tempDbFile("dukan_v2_to_v3")
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL("PRAGMA user_version = 2;")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `product_photos` (`id` TEXT NOT NULL, `productId` TEXT NOT NULL, `relativePath` TEXT NOT NULL, `sha256Hash` TEXT NOT NULL, `visualSignature` TEXT NOT NULL, `widthPx` INTEGER NOT NULL, `heightPx` INTEGER NOT NULL, `fileSizeBytes` INTEGER NOT NULL, `isPrimary` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_product_photos_productId` ON `product_photos` (`productId`)")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_product_photos_productId_sha256Hash` ON `product_photos` (`productId`, `sha256Hash`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_product_photos_sha256Hash` ON `product_photos` (`sha256Hash`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `notebook_import_batches` (`batchId` TEXT NOT NULL, `title` TEXT NOT NULL, `status` TEXT NOT NULL, `pageCount` INTEGER NOT NULL, `entryCount` INTEGER NOT NULL, `importedCount` INTEGER NOT NULL, `skippedDuplicateCount` INTEGER NOT NULL, `usedOnlineAi` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, `confirmedAtMillis` INTEGER NOT NULL, `notes` TEXT NOT NULL, PRIMARY KEY(`batchId`))")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_import_batches_status` ON `notebook_import_batches` (`status`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_import_batches_createdAtMillis` ON `notebook_import_batches` (`createdAtMillis`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `notebook_pages` (`pageId` TEXT NOT NULL, `batchId` TEXT NOT NULL, `pageOrder` INTEGER NOT NULL, `originalRelativePath` TEXT NOT NULL, `processedRelativePath` TEXT NOT NULL, `sha256Hash` TEXT NOT NULL, `rotationDegrees` INTEGER NOT NULL, `contrastLevel` REAL NOT NULL, `ocrSource` TEXT NOT NULL, `ocrConfidence` TEXT NOT NULL, `ocrTextHash` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, PRIMARY KEY(`pageId`))")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_pages_batchId` ON `notebook_pages` (`batchId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_pages_batchId_pageOrder` ON `notebook_pages` (`batchId`, `pageOrder`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `notebook_import_entries` (`entryId` TEXT NOT NULL, `batchId` TEXT NOT NULL, `pageId` TEXT NOT NULL, `entryKind` TEXT NOT NULL, `customerId` TEXT NOT NULL, `customerNameRaw` TEXT NOT NULL, `dateIso` TEXT NOT NULL, `productNameRaw` TEXT NOT NULL, `qty` REAL NOT NULL, `unit` TEXT NOT NULL, `totalAmount` REAL NOT NULL, `paidAmount` REAL NOT NULL, `paymentMode` TEXT NOT NULL, `balanceHint` REAL NOT NULL, `confidence` TEXT NOT NULL, `uncertaintyFlags` TEXT NOT NULL, `duplicateFingerprint` TEXT NOT NULL, `isDuplicateFlagged` INTEGER NOT NULL, `duplicateReason` TEXT NOT NULL, `status` TEXT NOT NULL, `linkedLedgerId` TEXT NOT NULL, `notes` TEXT NOT NULL, PRIMARY KEY(`entryId`))")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_import_entries_batchId` ON `notebook_import_entries` (`batchId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_import_entries_duplicateFingerprint` ON `notebook_import_entries` (`duplicateFingerprint`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_import_entries_customerId` ON `notebook_import_entries` (`customerId`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `voice_command_audits` (`auditId` TEXT NOT NULL, `commandFingerprint` TEXT NOT NULL, `transcriptText` TEXT NOT NULL, `locale` TEXT NOT NULL, `triggerMode` TEXT NOT NULL, `intentType` TEXT NOT NULL, `resolvedEntitySummary` TEXT NOT NULL, `status` TEXT NOT NULL, `resultMessage` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `confirmedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`auditId`))")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_voice_command_audits_createdAtMillis` ON `voice_command_audits` (`createdAtMillis`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_voice_command_audits_commandFingerprint` ON `voice_command_audits` (`commandFingerprint`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `smart_operation_audits` (`opId` TEXT NOT NULL, `source` TEXT NOT NULL, `targetEntityType` TEXT NOT NULL, `targetEntityId` TEXT NOT NULL, `summary` TEXT NOT NULL, `usedOnlineAi` INTEGER NOT NULL, `confirmedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`opId`))")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_smart_operation_audits_source` ON `smart_operation_audits` (`source`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_smart_operation_audits_confirmedAtMillis` ON `smart_operation_audits` (`confirmedAtMillis`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `pending_sync_mutations` (`idempotencyKey` TEXT NOT NULL, `userId` TEXT NOT NULL, `operationType` TEXT NOT NULL, `targetEntityType` TEXT NOT NULL, `targetEntityId` TEXT NOT NULL, `secondaryEntityIdsJson` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `syncStatus` TEXT NOT NULL, `firestoreDispatched` INTEGER NOT NULL, `bankVerified` INTEGER NOT NULL, `attemptCount` INTEGER NOT NULL, `lastAttemptAtMillis` INTEGER NOT NULL, `nextRetryAtMillis` INTEGER NOT NULL, `lastError` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `syncedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`idempotencyKey`))")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_sync_mutations_userId_syncStatus` ON `pending_sync_mutations` (`userId`, `syncStatus`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_sync_mutations_createdAtMillis` ON `pending_sync_mutations` (`createdAtMillis`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_sync_mutations_operationType_targetEntityId` ON `pending_sync_mutations` (`operationType`, `targetEntityId`)")
        sqlite.execSQL("INSERT INTO product_photos VALUES ('ph1','p1','products/p1.jpg','hash1','',100,100,2048,1,1000)")
        sqlite.close()

        val db = Room.databaseBuilder(context, SmartLocalDatabase::class.java, dbFile.absolutePath)
            .addMigrations(SmartLocalDatabase.MIGRATION_1_2, SmartLocalDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

        // Existing v2 rows survived non-destructively
        val existingPhotos = db.productPhotoDao().getAllPhotosOnce()
        assertEquals(1, existingPhotos.size)
        assertEquals("ph1", existingPhotos.first().id)

        // New Phase 11 tables work & outbox replays idempotently
        val cust = Customer(id = "c1", name = "Anil Traders", udhaarBalance = 300.0)
        val rec = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = "ack_m1",
            userId = "u_mig",
            billId = "b1",
            billNumber = "INV-2001",
            customer = cust,
            items = listOf(UdhaarItemSnapshot("p1", "Sugar", "", "kg", 2.0, 45.0, 0.0, 90.0)),
            subtotal = 90.0,
            discountAmount = 0.0,
            taxAmount = 0.0,
            totalBillAmount = 90.0,
            paidAtBillTime = 0.0,
            previousOutstandingBalance = 210.0,
            newCreditAmount = 90.0,
            ackMethod = UdhaarAckMethod.DIGITAL_SIGNATURE,
            customerAcknowledged = true,
            customerDeclined = false,
            signatureRelativePath = "signatures/sig_test.png",
            signatureSha256 = "deadbeef",
            shopkeeperUid = "u_mig",
            shopkeeperConfirmedAtMillis = 50_000L,
            nowMillis = 50_000L
        ).getOrThrow()

        db.verifiedUdhaarDao().upsertRecord(rec)
        val gw = Phase11FakeGateway()
        val coordinator = OfflineMutationCoordinator(
            pendingSyncDao = db.pendingSyncDao(),
            gateway = gw,
            userId = "u_mig",
            onMutationSyncedCallback = {},
            isNetworkAvailable = { true }
        )
        assertTrue(
            coordinator.tryReserveMutation(
                PendingSyncMutationEntity(
                    idempotencyKey = rec.idempotencyKey,
                    userId = "u_mig",
                    operationType = MutationOpType.SAVE_UDHAAR_ACK,
                    targetEntityType = "UDHAAR_ACK",
                    targetEntityId = rec.ackId,
                    payloadJson = OfflineMutationPayloadCodec.encodeVerifiedUdhaarRecord(rec),
                    syncStatus = SyncStatus.LOCAL_QUEUED
                )
            )
        )
        coordinator.syncPending(forceRetryAll = true)
        assertTrue("${MutationOpType.SAVE_UDHAAR_ACK}:${rec.ackId}" in gw.replayedOps)
        assertEquals(SyncStatus.SYNCED, db.pendingSyncDao().getByKey(rec.idempotencyKey)?.syncStatus)

        // Backup v2 round-trip + ID remapping + missing signature warning check
        val imageStore = AppPrivateImageStore(context)
        val smartRepo = SmartMediaRepository(db, imageStore)
        val pin = CustomerAckPinEngine.createPinRecord("c1", "u_mig", "8524").getOrThrow()
        smartRepo.saveCustomerAckPin(pin)
        val metaSnapshot = smartRepo.exportMetadataSnapshot()
        assertEquals(1, metaSnapshot.verifiedUdhaarRecords.size)
        assertEquals(1, metaSnapshot.customerAckPins.size)

        val encrypted = SmartBackupArchiveCodec.encodeEncryptedArchive(
            passphrase = "TestBackupPassword!9",
            shopBundle = ShopBackupBundle(customers = listOf(cust)),
            metadata = metaSnapshot,
            mediaBytesByRelativePath = mapOf("signatures/sig_test.png" to byteArrayOf(1, 2, 3, 4))
        ).getOrThrow()
        val decoded = SmartBackupArchiveCodec.decodeEncryptedArchive(encrypted, "TestBackupPassword!9").getOrThrow()
        assertEquals(2, decoded.metadataSchemaVersion)
        assertEquals(1, decoded.metadata.verifiedUdhaarRecords.size)
        assertEquals(1, decoded.metadata.customerAckPins.size)

        val remap = BackupRestorePlanner.remapSmartLocalMetadata(
            metadata = decoded.metadata,
            productIdMap = emptyMap(),
            customerIdMap = mapOf("c1" to "c_remapped"),
            billIdMap = mapOf("b1" to "b_remapped"),
            ledgerIdMap = emptyMap(),
            knownProductIds = emptySet(),
            restoredMediaPaths = emptySet(), // simulate missing signature file
            knownCustomerIds = setOf("c_remapped")
        )
        assertEquals("c_remapped", remap.metadata.verifiedUdhaarRecords.first().customerId)
        assertEquals("b_remapped", remap.metadata.verifiedUdhaarRecords.first().billId)
        assertEquals("c_remapped", remap.metadata.customerAckPins.first().customerId)
        assertTrue(remap.warnings.any { it.contains("signature", ignoreCase = true) })

        db.close()
    }

    @Test
    fun sinchanBi_answersAllPhase11VerifiedUdhaarQueriesUsingRealData() {
        val nowMs = System.currentTimeMillis()
        val c1 = Customer(id = "c1", name = "Raju Sharma", udhaarBalance = 500.0)
        val c2 = Customer(id = "c2", name = "Vikram", udhaarBalance = 200.0)
        val p1 = Product(id = "p1", name = "Tea Pack", sellingPrice = 100.0, purchasePrice = 80.0, stockQty = 10.0)
        val bills = listOf(
            Bill(
                id = "b_ver", billNumber = "INV-101", customerId = "c1", customerName = "Raju Sharma",
                totalAmount = 300.0, paidAmount = 180.0, dueAmount = 120.0, paymentMode = "PARTIAL",
                itemsSummary = listOf(encodeBillLine(p1, 3.0, 100.0)), createdAt = Timestamp(Date(nowMs - 3600_000L))
            ),
            Bill(
                id = "b_unv", billNumber = "INV-102", customerId = "c2", customerName = "Vikram",
                totalAmount = 200.0, paidAmount = 0.0, dueAmount = 200.0, paymentMode = "CREDIT",
                itemsSummary = listOf(encodeBillLine(p1, 2.0, 100.0)), createdAt = Timestamp(Date(nowMs - 7200_000L))
            )
        )
        val verifiedRec = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = "ack_ver", userId = "u1", billId = "b_ver", billNumber = "INV-101",
            customer = c1, items = listOf(UdhaarItemSnapshot("p1", "Tea Pack", "", "pcs", 3.0, 100.0, 0.0, 300.0)),
            subtotal = 300.0, discountAmount = 0.0, taxAmount = 0.0, totalBillAmount = 300.0,
            paidAtBillTime = 100.0, previousOutstandingBalance = 300.0, newCreditAmount = 200.0,
            ackMethod = UdhaarAckMethod.CUSTOMER_PIN, customerAcknowledged = true, customerDeclined = false,
            shopkeeperUid = "u1", shopkeeperConfirmedAtMillis = nowMs - 3500_000L, nowMillis = nowMs - 3600_000L
        ).getOrThrow()
        val unverifiedRec = VerifiedUdhaarEngine.createAcknowledgementRecord(
            ackId = "ack_unv", userId = "u1", billId = "b_unv", billNumber = "INV-102",
            customer = c2, items = listOf(UdhaarItemSnapshot("p1", "Tea Pack", "", "pcs", 2.0, 100.0, 0.0, 200.0)),
            subtotal = 200.0, discountAmount = 0.0, taxAmount = 0.0, totalBillAmount = 200.0,
            paidAtBillTime = 0.0, previousOutstandingBalance = 0.0, newCreditAmount = 200.0,
            ackMethod = UdhaarAckMethod.NONE, customerAcknowledged = false, customerDeclined = false,
            saveAsUnverified = true, shopkeeperUid = "u1", shopkeeperConfirmedAtMillis = nowMs - 7100_000L, nowMillis = nowMs - 7200_000L
        ).getOrThrow()
        val dispute = VerifiedUdhaarEngine.createDisputeRecord(
            disputeId = "disp_q", userId = "u1", record = verifiedRec,
            category = UdhaarDisputeCategory.AMOUNT_DISPUTE, description = "Confirm discount", nowMillis = nowMs
        ).getOrThrow()

        val ctx = BusinessDataProvider.buildContext(
            products = listOf(p1),
            bills = bills,
            customers = listOf(c1, c2),
            ledger = emptyList(),
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = emptyList(),
            retailOps = RetailOpsSnapshot(),
            upiOps = UpiPaymentSnapshot(),
            syncSummary = OfflineSyncSummary(),
            nowMs = nowMs,
            verifiedUdhaarRecords = listOf(verifiedRec, unverifiedRec),
            udhaarDisputes = listOf(dispute)
        )
        val report = BusinessAnalysisEngine.analyze(ctx)

        val q1 = SinchanIntentParser.parse("How much verified udhaar do I have?", listOf(p1), listOf(c1, c2), emptyList())
        assertEquals(BiQueryIntent.VERIFIED_UDHAAR_SUMMARY, q1.intent)
        val a1 = SinchanQueryEngine.executeParsed(q1, ctx, report)
        assertTrue(a1.text.contains("1") && a1.text.contains("200"))

        val q2 = SinchanIntentParser.parse("Which credit bills are unverified?", listOf(p1), listOf(c1, c2), emptyList())
        assertEquals(BiQueryIntent.UNVERIFIED_CREDIT_BILLS, q2.intent)
        val a2 = SinchanQueryEngine.executeParsed(q2, ctx, report)
        assertTrue(a2.blocks.any { it.body.contains("INV-102") } || a2.text.contains("INV-102"))

        val q3 = SinchanIntentParser.parse("Are there any disputed udhaar transactions?", listOf(p1), listOf(c1, c2), emptyList())
        assertEquals(BiQueryIntent.DISPUTED_UDHAAR, q3.intent)
        val a3 = SinchanQueryEngine.executeParsed(q3, ctx, report)
        assertTrue(a3.blocks.any { it.body.contains("INV-101") } || a3.text.contains("INV-101"))

        val q4 = SinchanIntentParser.parse("Which verified udhaar customers paid partially?", listOf(p1), listOf(c1, c2), emptyList())
        assertEquals(BiQueryIntent.PARTIAL_PAYMENT_CUSTOMERS, q4.intent)
        val a4 = SinchanQueryEngine.executeParsed(q4, ctx, report)
        assertTrue(a4.blocks.any { it.body.contains("Raju Sharma") } || a4.text.contains("Raju Sharma"))

        val q5 = SinchanIntentParser.parse("Show original acknowledged receipt for Raju Sharma", listOf(p1), listOf(c1, c2), emptyList())
        assertEquals(BiQueryIntent.UDHAAR_ORIGINAL_RECEIPT, q5.intent)
        val a5 = SinchanQueryEngine.executeParsed(q5, ctx, report)
        assertTrue(a5.blocks.any { it.body.contains("ACK-INV-101-V1") } || a5.text.contains("ACK-INV-101-V1"))
    }
}
