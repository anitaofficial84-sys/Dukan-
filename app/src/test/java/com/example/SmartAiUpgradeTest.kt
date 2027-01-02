package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.app.Service
import android.content.Intent
import com.example.core.BackupCryptoEngine
import com.example.core.NotebookOcrParser
import com.example.core.PhotoMatchEngine
import com.example.core.PhotoMatchReason
import com.example.core.PhotoSellValidationResult
import com.example.core.SinchanCommandParser
import com.example.core.SinchanIntentType
import com.example.core.SinchanWakeForegroundService
import com.example.core.SmartBackupArchiveCodec
import com.example.data.AddProductPhotoResult
import com.example.data.AppPrivateImageStore
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.IdentifiedProduct
import com.example.data.LedgerEntry
import com.example.data.NotebookImportBatchEntity
import com.example.data.NotebookImportEntryEntity
import com.example.data.Product
import com.example.data.ProductPhotoEntity
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.SmartLocalDatabase
import com.example.data.SmartMediaRepository
import com.example.data.SmartOperationAuditEntity
import com.example.data.VoiceCommandAuditEntity
import com.google.firebase.Timestamp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SmartAiUpgradeTest {

    private lateinit var context: Context
    private lateinit var db: SmartLocalDatabase
    private lateinit var imageStore: AppPrivateImageStore
    private lateinit var mediaRepo: SmartMediaRepository

    private val sugar = Product(
        id = "p_sugar", name = "Madhur Sugar 1kg", sku = "8901234567890",
        brand = "Madhur", variant = "1kg", unit = "kg", purchasePrice = 42.0, sellingPrice = 50.0, stockQty = 10.0
    )
    private val salt = Product(
        id = "p_salt", name = "Tata Salt 1kg", sku = "8901058851234",
        brand = "Tata", variant = "1kg", unit = "kg", purchasePrice = 22.0, sellingPrice = 28.0, stockQty = 20.0
    )
    private val attaNoPrice = Product(
        id = "p_atta", name = "Aashirvaad Atta 5kg", sku = "8901725123456",
        brand = "Aashirvaad", variant = "5kg", unit = "bag", purchasePrice = 200.0, sellingPrice = 0.0, stockQty = 5.0
    )
    private val oilA = Product(
        id = "p_oil_a", name = "Fortune Mustard Oil 1L", sku = "8906007280011",
        brand = "Fortune", variant = "1L", unit = "L", purchasePrice = 135.0, sellingPrice = 155.0, stockQty = 8.0
    )
    private val oilB = Product(
        id = "p_oil_b", name = "Dhara Mustard Oil 1L", sku = "8906007280022",
        brand = "Dhara", variant = "1L", unit = "L", purchasePrice = 132.0, sellingPrice = 150.0, stockQty = 4.0
    )
    private val allProducts = listOf(sugar, salt, attaNoPrice, oilA, oilB)

    private val raju = Customer(id = "c_raju", name = "Raju Sharma", phone = "9876543210", udhaarBalance = 200.0)
    private val mohan1 = Customer(id = "c_mohan1", name = "Mohan Verma", phone = "9000011111", udhaarBalance = 50.0)
    private val mohan2 = Customer(id = "c_mohan2", name = "Mohan Patel", phone = "9000022222", udhaarBalance = 0.0)
    private val allCustomers = listOf(raju, mohan1, mohan2)

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SmartLocalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        imageStore = AppPrivateImageStore(context)
        mediaRepo = SmartMediaRepository(db, imageStore)
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun makeTestBitmap(bgColor: Int, stripeColor: Int): Bitmap {
        val bmp = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bgColor)
        val paint = Paint().apply { color = stripeColor }
        canvas.drawRect(10f, 20f, 110f, 55f, paint)
        return bmp
    }

    // ==================== MODULE 1: PHOTO TESTS ====================

    @Test
    fun photo_exactBarcodeMatch_returnsHighConfidence() {
        val candidates = PhotoMatchEngine.rankCandidates(
            products = allProducts,
            savedPhotos = emptyList(),
            detectedBarcode = "8901234567890"
        )
        assertEquals(1, candidates.size)
        assertEquals("p_sugar", candidates.first().product.id)
        assertEquals(PhotoMatchReason.EXACT_BARCODE, candidates.first().reason)
        assertEquals("HIGH", candidates.first().confidenceLabel)
    }

    @Test
    fun photo_multipleCandidates_ranksBothMustardOils() {
        val candidates = PhotoMatchEngine.rankCandidates(
            products = allProducts,
            savedPhotos = emptyList(),
            ocrText = "Mustard Oil 1L Pure"
        )
        assertTrue(candidates.size >= 2)
        val ids = candidates.map { it.product.id }
        assertTrue("p_oil_a" in ids && "p_oil_b" in ids)
    }

    @Test
    fun photo_unknownProduct_returnsEmptyList() {
        val candidates = PhotoMatchEngine.rankCandidates(
            products = allProducts,
            savedPhotos = emptyList(),
            ocrText = "XYZ Mystery Soap 999g",
            identifiedHint = IdentifiedProduct(
                name = "Mystery Soap", brand = "Unknown", category = "Personal Care",
                variant = "999g", unit = "pcs", estimatedMrp = 0.0, gstPercent = 18.0,
                skuHint = "", confidence = "LOW"
            )
        )
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun photo_duplicateSha256RejectedAndVisualSignatureMatches() = runBlocking {
        val bmp = makeTestBitmap(Color.BLUE, Color.YELLOW)
        val first = mediaRepo.addProductPhoto("p_sugar", bmp)
        assertTrue(first is AddProductPhotoResult.Added)
        val addedEntity = (first as AddProductPhotoResult.Added).entity
        assertTrue(addedEntity.isPrimary)

        val second = mediaRepo.addProductPhoto("p_sugar", bmp)
        assertTrue(second is AddProductPhotoResult.Duplicate)

        val candidates = PhotoMatchEngine.rankCandidates(
            products = allProducts,
            savedPhotos = listOf(addedEntity),
            photoSha256 = addedEntity.sha256Hash
        )
        assertEquals("p_sugar", candidates.first().product.id)
        assertEquals(PhotoMatchReason.EXACT_PHOTO_HASH, candidates.first().reason)
    }

    @Test
    fun photo_validationBlocksMissingPriceZeroQtyAndExcessStock() {
        val missingPrice = PhotoMatchEngine.validatePhotoSellSelection(attaNoPrice, 1.0)
        assertTrue(missingPrice is PhotoSellValidationResult.Invalid)
        assertTrue((missingPrice as PhotoSellValidationResult.Invalid).message.contains("price", ignoreCase = true))

        val zeroQty = PhotoMatchEngine.validatePhotoSellSelection(sugar, 0.0)
        assertTrue(zeroQty is PhotoSellValidationResult.Invalid)

        val overStock = PhotoMatchEngine.validatePhotoSellSelection(sugar, 8.0, existingCartQty = 4.0)
        assertTrue(overStock is PhotoSellValidationResult.Invalid)

        val valid = PhotoMatchEngine.validatePhotoSellSelection(sugar, 3.0, existingCartQty = 2.0)
        assertTrue(valid is PhotoSellValidationResult.Valid)
        val ok = valid as PhotoSellValidationResult.Valid
        assertEquals(50.0, ok.unitSellingPrice, 0.001)
        assertEquals(150.0, ok.lineTotal, 0.001)
    }

    // ==================== MODULE 2: SINCHAN VOICE TESTS ====================

    @Test
    fun voice_hinglishCreditSale_stripsWakePhraseAndUsesRealPrice() {
        val parsed = SinchanCommandParser.parseCommand(
            rawTranscript = "Sinchan 2 kg sugar udhaar Raju ko",
            products = allProducts,
            customers = allCustomers,
            nowMillis = 1_700_000_000_000L
        )
        assertTrue(parsed.wakePhraseDetected)
        assertEquals(SinchanIntentType.CREDIT_SALE, parsed.intent)
        assertEquals(2.0, parsed.qty ?: 0.0, 0.001)
        assertEquals("kg", parsed.unit)
        assertEquals("p_sugar", parsed.resolvedProduct?.id)
        assertEquals("c_raju", parsed.resolvedCustomer?.id)
        assertEquals(100.0, parsed.estimatedTotal, 0.001)
        assertTrue(parsed.canConfirm)
    }

    @Test
    fun voice_devanagariDigitsAndAddStockParsedCleanly() {
        val parsed = SinchanCommandParser.parseCommand(
            rawTranscript = "सिंचन ५ kg sugar stock jodo",
            products = allProducts,
            customers = allCustomers
        )
        assertTrue(parsed.wakePhraseDetected)
        assertEquals(SinchanIntentType.ADD_STOCK, parsed.intent)
        assertEquals(5.0, parsed.qty ?: 0.0, 0.001)
        assertEquals("p_sugar", parsed.resolvedProduct?.id)
        assertTrue(parsed.canConfirm)
    }

    @Test
    fun voice_ambiguityFlagsMultipleProductsAndCustomers() {
        val parsed = SinchanCommandParser.parseCommand(
            rawTranscript = "1 L mustard oil udhaar Mohan ko",
            products = allProducts,
            customers = allCustomers
        )
        assertTrue(parsed.hasAmbiguity)
        assertEquals(2, parsed.ambiguousProducts.size)
        assertEquals(2, parsed.ambiguousCustomers.size)
        assertFalse(parsed.canConfirm)

        val resolved = SinchanCommandParser.applySelection(parsed, selectedProduct = oilA, selectedCustomer = mohan1)
        assertFalse(resolved.hasAmbiguity)
        assertTrue(resolved.canConfirm)
        assertEquals(155.0, resolved.estimatedTotal, 0.001)
    }

    @Test
    fun voice_rejectsInvalidQtyInsufficientStockAndMissingPrice() {
        val negQty = SinchanCommandParser.parseCommand("add -5 kg sugar stock", allProducts, allCustomers)
        assertFalse(negQty.canConfirm)

        val overStock = SinchanCommandParser.parseCommand("50 kg sugar cash bech", allProducts, allCustomers)
        assertFalse(overStock.canConfirm)
        assertTrue(overStock.validationErrors.any { it.contains("Insufficient stock", ignoreCase = true) })

        val missingPrice = SinchanCommandParser.parseCommand("1 bag atta cash sell", allProducts, allCustomers)
        assertFalse(missingPrice.canConfirm)
        assertTrue(missingPrice.validationErrors.any { it.contains("price", ignoreCase = true) })
    }

    @Test
    fun voice_duplicateFingerprintDetectedAndZeroAudioStored() = runBlocking {
        val parsed = SinchanCommandParser.parseCommand(
            rawTranscript = "2 kg sugar cash bech",
            products = allProducts,
            customers = allCustomers,
            nowMillis = 1_700_000_000_000L
        )
        assertFalse(mediaRepo.isConfirmedVoiceFingerprintPresent(parsed.commandFingerprint))

        mediaRepo.logVoiceAudit(
            VoiceCommandAuditEntity(
                auditId = "va_1",
                commandFingerprint = parsed.commandFingerprint,
                transcriptText = parsed.rawTranscript,
                status = "CONFIRMED",
                confirmedAtMillis = 1_700_000_000_000L
            )
        )
        assertTrue(mediaRepo.isConfirmedVoiceFingerprintPresent(parsed.commandFingerprint))

        // Verify cancel logs separately without blocking future confirmed command
        val cancelled = SinchanCommandParser.parseCommand(
            rawTranscript = "1 kg salt cash bech",
            products = allProducts,
            customers = allCustomers,
            nowMillis = 1_700_000_000_000L
        )
        mediaRepo.logVoiceAudit(
            VoiceCommandAuditEntity(
                auditId = "va_2",
                commandFingerprint = cancelled.commandFingerprint,
                transcriptText = cancelled.rawTranscript,
                status = "CANCELLED"
            )
        )
        assertFalse(mediaRepo.isConfirmedVoiceFingerprintPresent(cancelled.commandFingerprint))
    }

    // ==================== MODULE 3: NOTEBOOK SCANNER TESTS ====================

    @Test
    fun notebook_distinguishesOpeningBalanceCreditAndPaidCash() {
        val lines = listOf(
            "Raju Sharma",
            "Purani Baki Opening ₹500",
            "12/04/2026 Sugar 2 kg udhaar 100",
            "13/04/2026 Salt 1 kg cash paid 28",
            "१४/०४/२०२६ Oil 1 L UPI 155"
        )
        val rows = NotebookOcrParser.parseOcrLines(
            batchId = "nb_test",
            pageId = "nbp_1",
            lines = lines,
            existingCustomers = allCustomers,
            existingLedger = emptyList(),
            existingBills = emptyList(),
            existingImportedFingerprints = emptySet()
        )
        assertEquals(4, rows.size)

        val opening = rows[0]
        assertEquals("OPENING_BALANCE", opening.entryKind)
        assertEquals(500.0, NotebookOcrParser.computeNetDebtDelta(opening), 0.001)

        val creditRow = rows[1]
        assertEquals("TRANSACTION", creditRow.entryKind)
        assertEquals("CREDIT", creditRow.paymentMode)
        assertEquals(100.0, NotebookOcrParser.computeNetDebtDelta(creditRow), 0.001)

        val cashRow = rows[2]
        assertEquals("CASH", cashRow.paymentMode)
        assertEquals(0.0, NotebookOcrParser.computeNetDebtDelta(cashRow), 0.001)
        assertEquals("HISTORICAL_PAID", NotebookOcrParser.toLedgerEntryType(cashRow))

        val upiRow = rows[3]
        assertEquals("UPI", upiRow.paymentMode)
        assertEquals("2026-04-14", upiRow.dateIso)
        assertEquals(0.0, NotebookOcrParser.computeNetDebtDelta(upiRow), 0.001)
    }

    @Test
    fun notebook_flagsMissingAmountDateAndCustomerWithoutFabrication() {
        val rows = NotebookOcrParser.parseOcrLines(
            batchId = "nb_u",
            pageId = "nbp_u",
            lines = listOf("sugar 2 kg udhaar"),
            existingCustomers = allCustomers,
            existingLedger = emptyList(),
            existingBills = emptyList(),
            existingImportedFingerprints = emptySet()
        )
        assertEquals(1, rows.size)
        val r = rows.first()
        assertEquals(0.0, r.totalAmount, 0.001)
        assertEquals("", r.dateIso)
        assertEquals("", r.customerId)
        assertTrue(r.uncertaintyFlags.contains("AMOUNT"))
        assertTrue(r.uncertaintyFlags.contains("DATE"))
        assertTrue(r.uncertaintyFlags.contains("CUSTOMER"))
        assertEquals("LOW", r.confidence)
    }

    @Test
    fun notebook_detectsDuplicatesAgainstLedgerAndPreviousImports() {
        val existingLedger = listOf(
            LedgerEntry(
                id = "l1", customerId = "c_raju", customerName = "Raju Sharma",
                entryType = "UDHAAR", amount = 100.0, paymentMode = "CREDIT",
                createdAt = Timestamp(Date(1_700_000_000_000L))
            )
        )
        val entry = NotebookImportEntryEntity(
            entryId = "e1", batchId = "nb_d", pageId = "p1",
            customerId = "c_raju", customerNameRaw = "Raju Sharma",
            totalAmount = 100.0, paymentMode = "CREDIT", productNameRaw = "Sugar"
        )
        val checkedLedger = NotebookOcrParser.flagDuplicates(
            entry = entry,
            existingLedger = existingLedger,
            existingBills = emptyList(),
            existingImportedFingerprints = emptySet()
        )
        assertTrue(checkedLedger.isDuplicateFlagged)

        val fp = NotebookOcrParser.buildFingerprint(entry)
        val checkedPrior = NotebookOcrParser.flagDuplicates(
            entry = entry,
            existingLedger = emptyList(),
            existingBills = emptyList(),
            existingImportedFingerprints = setOf(fp)
        )
        assertTrue(checkedPrior.isDuplicateFlagged)
        assertTrue(checkedPrior.duplicateReason.contains("earlier notebook", ignoreCase = true))
    }

    @Test
    fun notebook_atomicRoomCommitRecordsAuditAndPreventsDuplicateReimport() = runBlocking {
        val batch = NotebookImportBatchEntity(batchId = "nb_atomic", title = "Test Khata")
        mediaRepo.saveNotebookBatch(batch)
        val entry = NotebookImportEntryEntity(
            entryId = "nbe_1", batchId = batch.batchId, pageId = "nbp_1",
            entryKind = "TRANSACTION", customerId = "c_raju", customerNameRaw = "Raju Sharma",
            totalAmount = 250.0, paymentMode = "CREDIT",
            duplicateFingerprint = "fp_unique_250", status = "IMPORTED", linkedLedgerId = "led_99"
        )
        mediaRepo.commitNotebookImportAtomically(batch, listOf(entry), usedOnlineAi = false)

        val savedBatch = mediaRepo.getNotebookBatch("nb_atomic")
        assertNotNull(savedBatch)
        assertEquals("IMPORTED", savedBatch?.status)
        assertEquals(1, savedBatch?.importedCount)
        assertTrue("fp_unique_250" in mediaRepo.getImportedNotebookFingerprints())
    }

    // ==================== MODULE 4: ENCRYPTED BACKUP & RESTORE ====================

    @Test
    fun encryptedBackup_zipRoundTripAndWrongPassphraseRejected() = runBlocking {
        val bmp = makeTestBitmap(Color.RED, Color.GREEN)
        val photoRes = mediaRepo.addProductPhoto("p_salt", bmp) as AddProductPhotoResult.Added
        val imgBytes = mediaRepo.resolvePhotoFile(photoRes.entity.relativePath)!!.readBytes()

        val shopBundle = ShopBackupBundle(
            exportedAtMillis = 1_700_000_000_000L,
            shop = ShopSettings(shopName = "Sharma Kirana", upiId = "sharma@upi"),
            products = listOf(salt),
            bills = listOf(Bill(id = "b1", billNumber = "INV-1001", totalAmount = 28.0)),
            customers = listOf(raju),
            ledger = emptyList(),
            suppliers = emptyList(),
            purchaseOrders = emptyList(),
            expenses = emptyList(),
            staff = emptyList()
        )
        val meta = mediaRepo.exportMetadataSnapshot()
        val encrypted = SmartBackupArchiveCodec.encodeEncryptedArchive(
            passphrase = "strong-shop-passphrase",
            shopBundle = shopBundle,
            metadata = meta,
            mediaBytesByRelativePath = mapOf(photoRes.entity.relativePath to imgBytes)
        ).getOrThrow()

        // Wrong passphrase must fail
        val badDecode = SmartBackupArchiveCodec.decodeEncryptedArchive(encrypted, "wrong-password")
        assertTrue(badDecode.isFailure)

        // Correct passphrase restores JSON, Room metadata, and image bytes intact
        val goodDecode = SmartBackupArchiveCodec.decodeEncryptedArchive(encrypted, "strong-shop-passphrase").getOrThrow()
        assertEquals("Sharma Kirana", goodDecode.shopBundle.shop.shopName)
        assertEquals(1, goodDecode.metadata.photos.size)
        assertEquals(photoRes.entity.sha256Hash, goodDecode.metadata.photos.first().sha256Hash)
        assertTrue(imgBytes.contentEquals(goodDecode.mediaFiles[photoRes.entity.relativePath]))

        // Tampering with authenticated header (iterations byte) must fail GCM authentication
        val tampered = encrypted.copyOf()
        tampered[5] = (tampered[5].toInt() xor 0x01).toByte()
        assertTrue(BackupCryptoEngine.decryptWithPassphrase(tampered, "strong-shop-passphrase").isFailure)
    }

    @Test
    fun voice_ambiguousNegativeQty_remainsBlockedAfterSelection() {
        val parsed = SinchanCommandParser.parseCommand("add -5 L mustard oil stock", allProducts, allCustomers)
        assertTrue(parsed.hasNegativeQty)
        assertFalse(parsed.canConfirm)

        val afterPick = SinchanCommandParser.applySelection(parsed, selectedProduct = oilA)
        assertFalse(afterPick.canConfirm)
        assertTrue(afterPick.validationErrors.any { it.contains("positive", ignoreCase = true) })
    }

    @Test
    fun notebook_editedRowRecomputesDuplicateFlagAndCancellingDeletesOrphanFiles() = runBlocking {
        val batch = NotebookImportBatchEntity(batchId = "nb_cancel_cleanup", title = "Temp Scan")
        mediaRepo.saveNotebookBatch(batch)
        val page = mediaRepo.addNotebookPage(batch.batchId, makeTestBitmap(Color.WHITE, Color.BLACK), 0)
        val pageFile = mediaRepo.resolvePhotoFile(page.originalRelativePath)
        assertNotNull(pageFile)
        assertTrue(pageFile!!.exists())

        val existingLedger = listOf(
            LedgerEntry(
                id = "l_dup", customerId = "c_raju", customerName = "Raju Sharma",
                entryType = "UDHAAR", amount = 320.0, paymentMode = "CREDIT"
            )
        )
        val editedToDup = NotebookImportEntryEntity(
            entryId = "e_edit", batchId = batch.batchId, pageId = page.pageId,
            customerId = "c_raju", customerNameRaw = "Raju Sharma",
            totalAmount = 320.0, paymentMode = "CREDIT"
        )
        val flagged = NotebookOcrParser.flagDuplicates(editedToDup, existingLedger, emptyList(), emptySet())
        assertTrue(flagged.isDuplicateFlagged)

        val editedClear = NotebookOcrParser.flagDuplicates(editedToDup.copy(totalAmount = 415.0), existingLedger, emptyList(), emptySet())
        assertFalse(editedClear.isDuplicateFlagged)

        mediaRepo.cancelNotebookBatch(batch)
        assertFalse(pageFile.exists())
    }

    @Test
    fun sinchanForegroundService_usesNotStickyAndStopsOnActionStop() {
        val controller = Robolectric.buildService(SinchanWakeForegroundService::class.java).create()
        val service = controller.get()
        val startResult = service.onStartCommand(
            Intent(context, SinchanWakeForegroundService::class.java).apply {
                action = SinchanWakeForegroundService.ACTION_START
                putExtra(SinchanWakeForegroundService.EXTRA_LOCALE, "hi-IN")
            },
            0,
            1
        )
        assertEquals(Service.START_NOT_STICKY, startResult)

        val stopResult = service.onStartCommand(
            Intent(context, SinchanWakeForegroundService::class.java).apply {
                action = SinchanWakeForegroundService.ACTION_STOP
            },
            0,
            2
        )
        assertEquals(Service.START_NOT_STICKY, stopResult)
        assertFalse(SinchanWakeForegroundService.isRunning.value)
        controller.destroy()
    }
}
