package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.BackupCryptoEngine
import com.example.core.BackupRestorePlanner
import com.example.core.IdempotencyKeys
import com.example.core.RetailBackupCodec
import com.example.core.SmartBackupArchiveCodec
import com.example.core.SyncStatus
import com.example.data.AppPrivateImageStore
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.CustomerTransactionRecord
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.example.data.Expense
import com.example.data.LedgerEntry
import com.example.data.LoyaltyEvent
import com.example.data.NotebookImportBatchEntity
import com.example.data.NotebookImportEntryEntity
import com.example.data.NotebookPageEntity
import com.example.data.OrderListItem
import com.example.data.OrderListSnapshot
import com.example.data.PaymentAuditOrigin
import com.example.data.PendingSyncMutationEntity
import com.example.data.Product
import com.example.data.ProductPhotoEntity
import com.example.data.PurchaseOrder
import com.example.data.RefundRecord
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.SmartLocalDatabase
import com.example.data.SmartLocalMetadataSnapshot
import com.example.data.SmartMediaRepository
import com.example.data.SmartOperationAuditEntity
import com.example.data.SplitPaymentRecord
import com.example.data.StaffMember
import com.example.data.StockBatch
import com.example.data.StockMovement
import com.example.data.Supplier
import com.example.data.SupplierPayment
import com.example.data.UpiPaymentAuditRecord
import com.example.data.UpiPaymentSnapshot
import com.example.data.UpiSettings
import com.example.data.VoiceCommandAuditEntity
import com.google.firebase.Timestamp
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupRestoreIntegrityTest {

    private lateinit var context: Context
    private lateinit var db: SmartLocalDatabase
    private lateinit var imageStore: AppPrivateImageStore
    private lateinit var mediaRepo: SmartMediaRepository

    private val tsDay1 = Timestamp(Date(1_700_000_000_000L))
    private val tsDay2 = Timestamp(Date(1_700_086_400_000L))
    private val tsDay3 = Timestamp(Date(1_700_172_800_000L))

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SmartLocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        imageStore = AppPrivateImageStore(context)
        mediaRepo = SmartMediaRepository(db, imageStore)
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, "dukan_media").deleteRecursively()
    }

    @Test
    fun schemaV2_fullRoundtrip_preservesUpiOpsAndExactHistoricalTimestamps() {
        val bundle = ShopBackupBundle(
            schemaVersion = 2,
            exportedAtMillis = 1_700_500_000_000L,
            shop = ShopSettings(shopName = "Gupta Kirana", phone = "9876543210"),
            products = listOf(
                Product(
                    id = "p_old_1",
                    name = "Tata Salt",
                    variant = "1kg",
                    sku = "8901234567890",
                    supplierId = "s_old_1",
                    priceHistory = listOf("26", "28"),
                    createdAt = tsDay1,
                    updatedAt = tsDay2
                )
            ),
            customers = listOf(
                Customer(
                    id = "c_old_1",
                    name = "Ramesh",
                    phone = "9999900000",
                    lastAutoReminderAtMillis = 1_700_111_000_000L,
                    createdAt = tsDay1,
                    updatedAt = tsDay3
                )
            ),
            suppliers = listOf(
                Supplier(id = "s_old_1", name = "Metro Wholesale", phone = "9123456780", createdAt = tsDay1)
            ),
            bills = listOf(
                Bill(
                    id = "b_old_1",
                    billNumber = "INV-101",
                    customerId = "c_old_1",
                    customerName = "Ramesh",
                    totalAmount = 280.0,
                    itemsSummary = listOf("p_old_1|Tata Salt|10|28.0|1kg|pcs|0.0|0.0"),
                    createdAt = tsDay2
                )
            ),
            ledger = listOf(
                LedgerEntry(
                    id = "l_old_1",
                    customerId = "c_old_1",
                    customerName = "Ramesh",
                    entryType = "PAYMENT",
                    amount = 100.0,
                    paymentMode = "UPI",
                    note = "Part payment",
                    createdAt = tsDay2
                )
            ),
            upiOps = UpiPaymentSnapshot(
                settings = UpiSettings(payeeName = "Gupta Kirana", upiId = "gupta@upi", detectionEnabled = true),
                detectedPayments = listOf(
                    DetectedUpiPayment(
                        id = "det_1",
                        fingerprint = "fp_1",
                        amount = 100.0,
                        status = DetectedPaymentStatus.CONFIRMED,
                        matchedBillId = "b_old_1",
                        matchedCustomerId = "c_old_1"
                    )
                ),
                processedFingerprints = setOf("fp_1", "fp_2"),
                auditHistory = listOf(
                    UpiPaymentAuditRecord(
                        id = "aud_1",
                        billId = "b_old_1",
                        customerId = "c_old_1",
                        amountReceived = 100.0,
                        origin = PaymentAuditOrigin.NOTIFICATION_ASSISTED,
                        idempotencyKey = "idem_upi_1",
                        syncStatus = SyncStatus.LOCAL_QUEUED,
                        bankVerified = true // Should be downgraded to false on restore
                    )
                ),
                lastServiceConnectedMillis = 1_700_200_000_000L
            ),
            orderList = OrderListSnapshot(
                items = listOf(
                    OrderListItem(id = "ol_1", productId = "p_old_1", name = "Tata Salt", supplierId = "s_old_1", orderQty = 12.0)
                ),
                dismissedProductIds = setOf("p_old_1"),
                maintainQtyByProductId = mapOf("p_old_1" to 20.0)
            )
        )

        val encoded = RetailBackupCodec.encodeBackupBundle(bundle)
        val parsed = RetailBackupCodec.parseAndValidateBackup(encoded).getOrThrow()

        assertEquals(2, parsed.schemaVersion)
        assertEquals(tsDay1.toDate().time, parsed.products.first().createdAt?.toDate()?.time)
        assertEquals(tsDay2.toDate().time, parsed.products.first().updatedAt?.toDate()?.time)
        assertEquals(1_700_111_000_000L, parsed.customers.first().lastAutoReminderAtMillis)
        assertEquals(tsDay3.toDate().time, parsed.customers.first().updatedAt?.toDate()?.time)
        assertEquals(1, parsed.upiOps.auditHistory.size)
        assertEquals(1, parsed.upiOps.detectedPayments.size)
        assertEquals(setOf("fp_1", "fp_2"), parsed.upiOps.processedFingerprints)
        assertEquals("gupta@upi", parsed.upiOps.settings.upiId)
        assertEquals(1, parsed.orderList.items.size)
        assertEquals(20.0, parsed.orderList.maintainQtyByProductId["p_old_1"] ?: 0.0, 0.001)
    }

    @Test
    fun legacyV1Backup_parsesAndUpgradesCleanlyWithoutUpiOps() {
        val v1Json = """
            {
              "schemaVersion": 1,
              "exportedAtMillis": 1700000000000,
              "shop": {"shopName": "Old Dukan"},
              "products": [{"id": "p1", "name": "Sugar", "sku": "123456", "sellingPrice": 44.0, "createdAtMillis": 1699900000000}],
              "customers": [{"id": "c1", "name": "Sita", "phone": "9811111111", "createdAtMillis": 1699900000000}],
              "bills": [{"id": "b1", "billNumber": "INV-1", "customerId": "c1", "totalAmount": 88.0, "createdAtMillis": 1699910000000}]
            }
        """.trimIndent()

        val parsed = RetailBackupCodec.parseAndValidateBackup(v1Json).getOrThrow()
        assertEquals(1, parsed.schemaVersion)
        assertEquals("Old Dukan", parsed.shop.shopName)
        assertEquals(1, parsed.products.size)
        assertNull(parsed.products.first().updatedAt)
        assertEquals(1699900000000L, parsed.products.first().createdAt?.toDate()?.time)
        assertTrue(parsed.upiOps.auditHistory.isEmpty())
    }

    @Test
    fun malformedCorruptedAndUnsupportedBackups_areRejectedSafely() {
        assertTrue(RetailBackupCodec.parseAndValidateBackup("{not valid json").isFailure)
        assertTrue(RetailBackupCodec.parseAndValidateBackup("""{"schemaVersion": 99}""").isFailure)
        assertTrue(RetailBackupCodec.parseAndValidateBackup("""{"schemaVersion": 0}""").isFailure)
        assertTrue(RetailBackupCodec.parseAndValidateBackup("""{"schemaVersion": 2, "products": "wrong-type"}""").isFailure)
        assertTrue(RetailBackupCodec.parseAndValidateBackup("""{"schemaVersion": 2, "upiOps": [1,2,3]}""").isFailure)
    }

    @Test
    fun backupCryptoEngine_rejectsTruncatedAndCorruptedHeaders() {
        assertTrue(BackupCryptoEngine.decryptWithKeystore(byteArrayOf('D'.code.toByte(), 'K'.code.toByte(), 'L'.code.toByte(), '1'.code.toByte(), 5)).isFailure)
        assertTrue(BackupCryptoEngine.decryptWithPassphrase(byteArrayOf('D'.code.toByte(), 'K'.code.toByte(), 'B'.code.toByte(), '1'.code.toByte(), 0, 1, 0, 0), "secret123").isFailure)
        assertTrue(BackupCryptoEngine.decryptWithPassphrase(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11), "secret123").isFailure)

        val valid = BackupCryptoEngine.encryptWithPassphrase("hello-dukan".toByteArray(), "StrongPass1").getOrThrow()
        assertTrue(BackupCryptoEngine.decryptWithPassphrase(valid, "WrongPass1").isFailure)
        val tampered = valid.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 0xFF).toByte() }
        assertTrue(BackupCryptoEngine.decryptWithPassphrase(tampered, "StrongPass1").isFailure)
        assertArrayEquals("hello-dukan".toByteArray(), BackupCryptoEngine.decryptWithPassphrase(valid, "StrongPass1").getOrThrow())
    }

    @Test
    fun smartArchiveCodec_rejectsZipSlipAndTamperedMediaManifest() {
        // 1. Zip Slip path "../evil.txt"
        val slipZip = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry("shop_backup.json"))
                zos.write(RetailBackupCodec.encodeBackupBundle(ShopBackupBundle()).toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("media/../evil.jpg"))
                zos.write("bad".toByteArray())
                zos.closeEntry()
            }
            out.toByteArray()
        }
        val encSlip = BackupCryptoEngine.encryptWithPassphrase(slipZip, "pass1234").getOrThrow()
        assertTrue(SmartBackupArchiveCodec.decodeEncryptedArchive(encSlip, "pass1234").isFailure)

        // 2. Tampered media manifest checksum
        val badManifestZip = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry("shop_backup.json"))
                zos.write(RetailBackupCodec.encodeBackupBundle(ShopBackupBundle()).toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("media/products/p1.jpg"))
                zos.write("real-image-bytes".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("media_manifest.json"))
                zos.write(JSONObject().put("products/p1.jpg", "deadbeef").toString().toByteArray())
                zos.closeEntry()
            }
            out.toByteArray()
        }
        val encBad = BackupCryptoEngine.encryptWithPassphrase(badManifestZip, "pass1234").getOrThrow()
        assertTrue(SmartBackupArchiveCodec.decodeEncryptedArchive(encBad, "pass1234").isFailure)

        // 3. Corrupt smart_local_metadata.json
        val badMetaZip = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry("shop_backup.json"))
                zos.write(RetailBackupCodec.encodeBackupBundle(ShopBackupBundle()).toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("smart_local_metadata.json"))
                zos.write("{corrupt-meta".toByteArray())
                zos.closeEntry()
            }
            out.toByteArray()
        }
        val encBadMeta = BackupCryptoEngine.encryptWithPassphrase(badMetaZip, "pass1234").getOrThrow()
        assertTrue(SmartBackupArchiveCodec.decodeEncryptedArchive(encBadMeta, "pass1234").isFailure)

        // 4. Valid encrypted roundtrip with manifest SHA-256 verification
        val mediaBytes = "jpeg-data-sample".toByteArray()
        val encValid = SmartBackupArchiveCodec.encodeEncryptedArchive(
            passphrase = "pass1234",
            shopBundle = ShopBackupBundle(shop = ShopSettings(shopName = "Safe Store")),
            metadata = SmartLocalMetadataSnapshot(
                photos = listOf(
                    ProductPhotoEntity(
                        id = "ph_1",
                        productId = "p_old",
                        relativePath = "products/p1.jpg",
                        sha256Hash = IdempotencyKeys.sha256Hex(mediaBytes)
                    )
                ),
                notebookBatches = emptyList(),
                notebookPages = emptyList(),
                notebookEntries = emptyList(),
                voiceAudits = emptyList(),
                operationAudits = emptyList()
            ),
            mediaBytesByRelativePath = mapOf("products/p1.jpg" to mediaBytes)
        ).getOrThrow()
        val decoded = SmartBackupArchiveCodec.decodeEncryptedArchive(encValid, "pass1234").getOrThrow()
        assertEquals("Safe Store", decoded.shopBundle.shop.shopName)
        assertEquals(IdempotencyKeys.sha256Hex(mediaBytes), decoded.mediaSha256ByPath["products/p1.jpg"])
        assertArrayEquals(mediaBytes, decoded.mediaFiles["products/p1.jpg"])
    }

    @Test
    fun crossAccountIdRemapping_preservesEveryRelationshipAcrossAllStores() {
        val supPlan = BackupRestorePlanner.planSuppliersRestore(
            backupSuppliers = listOf(Supplier(id = "old_sup", name = "Bharat Traders", phone = "9000011111")),
            existingSuppliers = emptyList()
        )
        val newSupId = supPlan.supplierIdMap.getValue("old_sup")

        val custPlan = BackupRestorePlanner.planCustomersRestore(
            backupCustomers = listOf(Customer(id = "old_cust", name = "Mohan", phone = "9888877777", createdAt = tsDay1)),
            existingCustomers = emptyList()
        )
        val newCustId = custPlan.customerIdMap.getValue("old_cust")

        val prodPlan = BackupRestorePlanner.planProductsRestore(
            backupProducts = listOf(
                Product(id = "old_prod", name = "Atta", variant = "5kg", sku = "8909999999999", supplierId = "old_sup")
            ),
            existingProducts = emptyList(),
            supplierIdMap = supPlan.supplierIdMap,
            knownSupplierIds = setOf(newSupId)
        )
        val newProdId = prodPlan.productIdMap.getValue("old_prod")
        assertEquals(newSupId, prodPlan.toInsert.first().product.supplierId)

        val billPlan = BackupRestorePlanner.planBillsRestore(
            backupBills = listOf(
                Bill(
                    id = "old_bill",
                    billNumber = "INV-202",
                    customerId = "old_cust",
                    customerName = "Mohan",
                    totalAmount = 250.0,
                    itemsSummary = listOf("old_prod|Atta|1|250.0|5kg|bag|0.0|0.0"),
                    createdAt = tsDay2
                )
            ),
            existingBills = emptyList(),
            customerIdMap = custPlan.customerIdMap,
            productIdMap = prodPlan.productIdMap,
            knownCustomerIds = setOf(newCustId)
        )
        val newBillId = billPlan.billIdMap.getValue("old_bill")
        assertEquals(newCustId, billPlan.toInsert.first().bill.customerId)
        assertTrue(billPlan.toInsert.first().bill.itemsSummary.first().startsWith("$newProdId|"))

        val ledgerPlan = BackupRestorePlanner.planLedgerRestore(
            backupLedger = listOf(
                LedgerEntry(id = "old_led", customerId = "old_cust", customerName = "Mohan", entryType = "PAYMENT", amount = 100.0, createdAt = tsDay2)
            ),
            existingLedger = emptyList(),
            customerIdMap = custPlan.customerIdMap,
            knownCustomerIds = setOf(newCustId)
        )
        val newLedId = ledgerPlan.ledgerIdMap.getValue("old_led")
        assertEquals(newCustId, ledgerPlan.toInsert.first().entry.customerId)

        val poPlan = BackupRestorePlanner.planPurchaseOrdersRestore(
            backupPos = listOf(
                PurchaseOrder(
                    id = "old_po",
                    poNumber = "PO-55",
                    supplierId = "old_sup",
                    supplierName = "Bharat Traders",
                    totalAmount = 2000.0,
                    itemsSummary = listOf("old_prod|Atta|10|200.0|5kg|bag"),
                    createdAt = tsDay1
                )
            ),
            existingPos = emptyList(),
            supplierIdMap = supPlan.supplierIdMap,
            productIdMap = prodPlan.productIdMap,
            knownSupplierIds = setOf(newSupId)
        )
        val newPoId = poPlan.poIdMap.getValue("old_po")
        assertEquals(newSupId, poPlan.toInsert.first().po.supplierId)
        assertTrue(poPlan.toInsert.first().po.itemsSummary.first().startsWith("$newProdId|"))

        val retailOutcome = BackupRestorePlanner.remapAndMergeRetailOps(
            current = RetailOpsSnapshot(),
            incoming = RetailOpsSnapshot(
                stockBatches = listOf(StockBatch(id = "sb1", productId = "old_prod", poId = "old_po", batchNo = "B1")),
                stockMovements = listOf(StockMovement(id = "sm1", productId = "old_prod", referenceId = "old_bill")),
                refundRecords = listOf(RefundRecord(id = "rf1", customerId = "old_cust", billId = "old_bill")),
                supplierPayments = listOf(SupplierPayment(id = "sp1", supplierId = "old_sup", amount = 500.0)),
                splitPayments = listOf(SplitPaymentRecord(billId = "old_bill", billNumber = "INV-202", customerId = "old_cust")),
                loyaltyEvents = listOf(LoyaltyEvent(id = "ly1", customerId = "old_cust", pointsDelta = 10)),
                expiredQtyByProductId = mapOf("old_prod" to 2.0),
                customerTransactions = listOf(
                    CustomerTransactionRecord(
                        id = "tx1",
                        sourceKey = "bill:old_bill",
                        customerId = "old_cust",
                        billId = "old_bill",
                        syncStatus = SyncStatus.LOCAL_QUEUED,
                        bankVerified = true
                    ),
                    CustomerTransactionRecord(
                        id = "tx2",
                        sourceKey = "ledger:old_led",
                        customerId = "old_cust",
                        reversesTxId = "tx1",
                        syncStatus = SyncStatus.SYNCED,
                        bankVerified = true
                    )
                )
            ),
            productIdMap = prodPlan.productIdMap,
            customerIdMap = custPlan.customerIdMap,
            supplierIdMap = supPlan.supplierIdMap,
            billIdMap = billPlan.billIdMap,
            ledgerIdMap = ledgerPlan.ledgerIdMap,
            poIdMap = poPlan.poIdMap
        )
        assertEquals(newProdId, retailOutcome.merged.stockBatches.first().productId)
        assertEquals(newPoId, retailOutcome.merged.stockBatches.first().poId)
        assertEquals(newBillId, retailOutcome.merged.stockMovements.first().referenceId)
        assertEquals(newCustId, retailOutcome.merged.refundRecords.first().customerId)
        assertEquals(newBillId, retailOutcome.merged.refundRecords.first().billId)
        assertEquals(newSupId, retailOutcome.merged.supplierPayments.first().supplierId)
        assertEquals(newBillId, retailOutcome.merged.splitPayments.first().billId)
        assertEquals(newCustId, retailOutcome.merged.loyaltyEvents.first().customerId)
        assertEquals(2.0, retailOutcome.merged.expiredQtyByProductId[newProdId] ?: 0.0, 0.001)
        val restoredTx1 = retailOutcome.merged.customerTransactions.first { it.id == "tx1" }
        val restoredTx2 = retailOutcome.merged.customerTransactions.first { it.id == "tx2" }
        assertEquals("bill:$newBillId", restoredTx1.sourceKey)
        assertEquals(SyncStatus.LOCAL_QUEUED, restoredTx1.syncStatus)
        assertFalse(restoredTx1.bankVerified)
        assertEquals("ledger:$newLedId", restoredTx2.sourceKey)
        assertEquals("tx1", restoredTx2.reversesTxId)
        assertFalse(restoredTx2.bankVerified)
        assertEquals(1, retailOutcome.pendingSyncPreservedCount)

        val orderMerged = BackupRestorePlanner.remapAndMergeOrderList(
            current = OrderListSnapshot(),
            incoming = OrderListSnapshot(
                items = listOf(OrderListItem(id = "o1", productId = "old_prod", supplierId = "old_sup")),
                dismissedProductIds = setOf("old_prod"),
                maintainQtyByProductId = mapOf("old_prod" to 5.0)
            ),
            productIdMap = prodPlan.productIdMap,
            supplierIdMap = supPlan.supplierIdMap
        )
        assertEquals(newProdId, orderMerged.items.first().productId)
        assertEquals(newSupId, orderMerged.items.first().supplierId)
        assertTrue(newProdId in orderMerged.dismissedProductIds)
        assertEquals(5.0, orderMerged.maintainQtyByProductId[newProdId] ?: 0.0, 0.001)

        val upiOutcome = BackupRestorePlanner.remapAndMergeUpiOps(
            current = UpiPaymentSnapshot(),
            incoming = UpiPaymentSnapshot(
                settings = UpiSettings(upiId = "shop@upi", detectionEnabled = true),
                detectedPayments = listOf(DetectedUpiPayment(id = "d1", fingerprint = "f1", matchedBillId = "old_bill", matchedCustomerId = "old_cust")),
                auditHistory = listOf(UpiPaymentAuditRecord(id = "a1", billId = "old_bill", customerId = "old_cust", syncStatus = SyncStatus.LOCAL_QUEUED, bankVerified = true))
            ),
            billIdMap = billPlan.billIdMap,
            customerIdMap = custPlan.customerIdMap
        )
        assertFalse(upiOutcome.merged.settings.detectionEnabled)
        assertTrue(upiOutcome.warnings.any { it.contains("Notification Access") })
        assertEquals(newBillId, upiOutcome.merged.detectedPayments.first().matchedBillId)
        assertEquals(newCustId, upiOutcome.merged.detectedPayments.first().matchedCustomerId)
        assertEquals(newBillId, upiOutcome.merged.auditHistory.first().billId)
        assertEquals(newCustId, upiOutcome.merged.auditHistory.first().customerId)
        assertFalse(upiOutcome.merged.auditHistory.first().bankVerified)
        assertEquals(1, upiOutcome.pendingSyncPreservedCount)

        val metaOutcome = BackupRestorePlanner.remapSmartLocalMetadata(
            metadata = SmartLocalMetadataSnapshot(
                photos = listOf(ProductPhotoEntity("ph1", "old_prod", "products/a.jpg", "sha")),
                notebookBatches = emptyList(),
                notebookPages = emptyList(),
                notebookEntries = listOf(
                    NotebookImportEntryEntity(
                        entryId = "ne1", batchId = "nb1", pageId = "pg1",
                        customerId = "old_cust", linkedLedgerId = "old_led"
                    )
                ),
                voiceAudits = emptyList(),
                operationAudits = listOf(
                    SmartOperationAuditEntity("op1", "PHOTO_SELL", "BILL", "old_bill", "summary")
                )
            ),
            productIdMap = prodPlan.productIdMap,
            customerIdMap = custPlan.customerIdMap,
            billIdMap = billPlan.billIdMap,
            ledgerIdMap = ledgerPlan.ledgerIdMap,
            knownProductIds = setOf(newProdId),
            restoredMediaPaths = setOf("products/a.jpg"),
            knownCustomerIds = setOf(newCustId)
        )
        assertEquals(newProdId, metaOutcome.metadata.photos.first().productId)
        assertEquals(newCustId, metaOutcome.metadata.notebookEntries.first().customerId)
        assertEquals(newLedId, metaOutcome.metadata.notebookEntries.first().linkedLedgerId)
        assertEquals(newBillId, metaOutcome.metadata.operationAudits.first().targetEntityId)
        assertTrue(metaOutcome.unrecoverableReferences.isEmpty())
    }

    @Test
    fun nonLossyLedgerDeduplication_preservesRepeatedPaymentsAndSkipsExactReplay() {
        val payment1 = LedgerEntry(
            id = "legit_1", customerId = "c1", customerName = "Raju",
            entryType = "PAYMENT", amount = 500.0, paymentMode = "CASH",
            note = "Daily cash", createdAt = tsDay1
        )
        val payment2 = LedgerEntry(
            id = "legit_2", customerId = "c1", customerName = "Raju",
            entryType = "PAYMENT", amount = 500.0, paymentMode = "CASH",
            note = "Daily cash", createdAt = tsDay2
        )
        // Same timestamp, same amount, same note, DIFFERENT id (e.g. two separate 500 notes collected same minute)
        val payment3SameTs = payment1.copy(id = "legit_3")

        val firstPlan = BackupRestorePlanner.planLedgerRestore(
            backupLedger = listOf(payment1, payment2, payment3SameTs),
            existingLedger = emptyList(),
            customerIdMap = mapOf("c1" to "c_mapped"),
            knownCustomerIds = setOf("c_mapped")
        )
        assertEquals(3, firstPlan.toInsert.size)
        assertEquals(0, firstPlan.skippedDuplicateCount)

        // Exact replay after interrupted restore -> 0 new inserts!
        val committed = firstPlan.toInsert.map { it.entry }
        val replayPlan = BackupRestorePlanner.planLedgerRestore(
            backupLedger = listOf(payment1, payment2, payment3SameTs),
            existingLedger = committed,
            customerIdMap = mapOf("c1" to "c_mapped"),
            knownCustomerIds = setOf("c_mapped")
        )
        assertEquals(0, replayPlan.toInsert.size)
        assertEquals(3, replayPlan.skippedDuplicateCount)
    }

    @Test
    fun billAndPoCollisions_areRenamedSafelyWithoutDroppingRevenue() {
        val existingBill = Bill(id = "ex_b1", billNumber = "INV-101", customerId = "c_local", customerName = "Local", totalAmount = 100.0, createdAt = tsDay1)
        val collidingBill = Bill(id = "bak_b1", billNumber = "INV-101", customerId = "c_bak", customerName = "Other", totalAmount = 750.0, createdAt = tsDay2)

        val billPlan = BackupRestorePlanner.planBillsRestore(
            backupBills = listOf(collidingBill),
            existingBills = listOf(existingBill),
            customerIdMap = mapOf("c_bak" to "c_mapped"),
            productIdMap = emptyMap(),
            knownCustomerIds = setOf("c_mapped")
        )
        assertEquals(1, billPlan.toInsert.size)
        assertEquals(1, billPlan.collisionCount)
        assertNotEquals("INV-101", billPlan.toInsert.first().bill.billNumber)
        assertTrue(billPlan.toInsert.first().bill.billNumber.startsWith("INV-101-R"))
        assertEquals(750.0, billPlan.toInsert.first().bill.totalAmount, 0.001)
        assertTrue(billPlan.warnings.isNotEmpty())

        val existingPo = PurchaseOrder(id = "ex_p1", poNumber = "PO-10", supplierId = "s_local", totalAmount = 1000.0, createdAt = tsDay1)
        val collidingPo = PurchaseOrder(id = "bak_p1", poNumber = "PO-10", supplierId = "s_bak", totalAmount = 4500.0, createdAt = tsDay2)

        val poPlan = BackupRestorePlanner.planPurchaseOrdersRestore(
            backupPos = listOf(collidingPo),
            existingPos = listOf(existingPo),
            supplierIdMap = mapOf("s_bak" to "s_mapped"),
            productIdMap = emptyMap(),
            knownSupplierIds = setOf("s_mapped")
        )
        assertEquals(1, poPlan.toInsert.size)
        assertEquals(1, poPlan.collisionCount)
        assertTrue(poPlan.toInsert.first().po.poNumber.startsWith("PO-10-R"))
    }

    @Test
    fun unrecoverableReferences_arePreservedAndExplicitlyReported() {
        val metaOutcome = BackupRestorePlanner.remapSmartLocalMetadata(
            metadata = SmartLocalMetadataSnapshot(
                photos = listOf(ProductPhotoEntity("ph_orphan", "missing_prod", "products/missing.jpg", "sha")),
                notebookBatches = emptyList(),
                notebookPages = listOf(NotebookPageEntity("pg_orphan", "nb1", 0, "notebooks/missing.jpg", "", "sha")),
                notebookEntries = listOf(
                    NotebookImportEntryEntity(
                        entryId = "ne_orphan", batchId = "nb1", pageId = "pg_orphan",
                        customerId = "missing_cust", linkedLedgerId = ""
                    )
                ),
                voiceAudits = emptyList(),
                operationAudits = emptyList()
            ),
            productIdMap = emptyMap(),
            customerIdMap = emptyMap(),
            billIdMap = emptyMap(),
            ledgerIdMap = emptyMap(),
            knownProductIds = setOf("existing_p"),
            restoredMediaPaths = emptySet(),
            knownCustomerIds = setOf("existing_c")
        )
        // Records preserved, never silently deleted
        assertEquals(1, metaOutcome.metadata.photos.size)
        assertEquals("missing_prod", metaOutcome.metadata.photos.first().productId)
        assertEquals("missing_cust", metaOutcome.metadata.notebookEntries.first().customerId)
        assertEquals(2, metaOutcome.unrecoverableReferences.size)
        assertEquals(2, metaOutcome.warnings.size)
    }

    @Test
    fun mediaRestoreVerified_andRollback_preserveExistingFilesAndDoNotTouchWave1Outbox() = runBlocking {
        // Seed Wave 1 pending sync outbox row — restore MUST NOT alter or remove it
        val existingOutbox = PendingSyncMutationEntity(
            idempotencyKey = "idem_keep_1",
            userId = "uid_1",
            operationType = "CREATE_BILL",
            targetEntityType = "BILL",
            targetEntityId = "bill_local_1",
            payloadJson = "{}",
            syncStatus = SyncStatus.LOCAL_QUEUED,
            createdAtMillis = 1_700_000_000_000L
        )
        db.pendingSyncDao().upsert(existingOutbox)

        val preExistingBytes = "pre-existing-image".toByteArray()
        assertEquals(true, mediaRepo.restoreMediaFileVerified("products/existing.jpg", preExistingBytes, IdempotencyKeys.sha256Hex(preExistingBytes)))
        // Writing identical file again returns false (already existed, not newly created)
        assertEquals(false, mediaRepo.restoreMediaFileVerified("products/existing.jpg", preExistingBytes, IdempotencyKeys.sha256Hex(preExistingBytes)))

        val newBytes = "new-restored-image".toByteArray()
        val newSha = IdempotencyKeys.sha256Hex(newBytes)
        // Tampered checksum rejected -> null and file NOT created
        assertNull(mediaRepo.restoreMediaFileVerified("products/bad.jpg", newBytes, "0000badchecksum"))
        assertFalse(mediaRepo.resolvePhotoFile("products/bad.jpg")?.exists() == true)

        // Valid new file -> true, then rollback removes ONLY newly created file
        assertEquals(true, mediaRepo.restoreMediaFileVerified("products/new.jpg", newBytes, newSha))
        assertTrue(mediaRepo.resolvePhotoFile("products/new.jpg")?.exists() == true)
        mediaRepo.rollbackMediaFiles(listOf("products/new.jpg"))
        assertFalse(mediaRepo.resolvePhotoFile("products/new.jpg")?.exists() == true)
        assertTrue(mediaRepo.resolvePhotoFile("products/existing.jpg")?.exists() == true)

        // Transactional Room metadata restore
        val metaCount = mediaRepo.restoreMetadataSnapshot(
            SmartLocalMetadataSnapshot(
                photos = emptyList(),
                notebookBatches = listOf(NotebookImportBatchEntity("nb_1", "March Khata", "CONFIRMED")),
                notebookPages = emptyList(),
                notebookEntries = emptyList(),
                voiceAudits = listOf(VoiceCommandAuditEntity("va_1", "fp_v1", "Add 2 sugar")),
                operationAudits = emptyList()
            )
        )
        assertEquals(2, metaCount)

        // Wave 1 outbox row untouched
        val outboxAfter = db.pendingSyncDao().getPendingForUserOnce("uid_1")
        assertEquals(1, outboxAfter.size)
        assertEquals("idem_keep_1", outboxAfter.first().idempotencyKey)
        assertEquals(SyncStatus.LOCAL_QUEUED, outboxAfter.first().syncStatus)
    }

    @Test
    fun backupRulesXml_excludeRoomOutboxAndLargeMediaDirectories() {
        val backupXml = File("src/main/res/xml/backup_rules.xml")
            .takeIf { it.exists() } ?: File("app/src/main/res/xml/backup_rules.xml")
        val extractionXml = File("src/main/res/xml/data_extraction_rules.xml")
            .takeIf { it.exists() } ?: File("app/src/main/res/xml/data_extraction_rules.xml")

        val bText = backupXml.readText()
        val eText = extractionXml.readText()

        listOf(bText, eText).forEach { xml ->
            assertTrue(xml.contains("""<exclude domain="database" path="dukan_smart_local.db" />"""))
            assertTrue(xml.contains("""<exclude domain="database" path="dukan_smart_local.db-wal" />"""))
            assertTrue(xml.contains("""<exclude domain="file" path="dukan_media" />"""))
            assertTrue(xml.contains("""<exclude domain="file" path="dukan_keystore_encrypted" />"""))
            assertTrue(xml.contains("""<exclude domain="sharedpref" path="dukan_retail_ops_prefs.xml" />"""))
            assertTrue(xml.contains("""<exclude domain="sharedpref" path="dukan_order_list_prefs.xml" />"""))
            assertTrue(xml.contains("""<exclude domain="sharedpref" path="dukan_upi_payment_prefs.xml" />"""))
        }
        assertTrue(eText.contains("<cloud-backup>"))
        assertTrue(eText.contains("<device-transfer>"))
    }
}
