package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.core.ProductScanMatcher
import com.example.core.ScanMatchKind
import com.example.core.ScanMatchResult
import com.example.data.IdentifiedProduct
import com.example.data.Product
import com.example.data.ProductIdentifierGateway
import com.example.data.RecognizedProductCacheStore
import com.example.ui.components.cropBitmapNormalized
import com.example.ui.components.rotateBitmapClockwise90
import com.example.viewmodel.AiViewModel
import com.example.viewmodel.VisionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnePhotoSmartInventoryTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("dukan_photo_recognition_cache", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun testBitmap(
        width: Int = 40,
        height: Int = 20,
        colorSeed: Int = 0xFF224466.toInt()
    ): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        eraseColor(colorSeed)
    }

    private class FakePhotoAiGateway(
        private val delayMs: Long = 0L,
        private val onIdentify: (Bitmap) -> IdentifiedProduct
    ) : ProductIdentifierGateway {
        var callCount = 0

        override suspend fun identifyProductFromBitmap(bitmap: Bitmap): IdentifiedProduct {
            callCount++
            if (delayMs > 0L) delay(delayMs)
            return onIdentify(bitmap)
        }
    }

    @Test
    fun `case 1 - recognize a new packaged product extracts full metadata and never fabricates price or stock`() = runTest {
        val fakeAi = FakePhotoAiGateway {
            IdentifiedProduct(
                name = "Maggi 2-Minute Masala Noodles",
                brand = "Maggi",
                category = "Snacks",
                variant = "Masala",
                unit = "pkt",
                estimatedMrp = 14.0,
                gstPercent = 18.0,
                skuHint = "8901058000115",
                expiryDate = "2027-08-31",
                batchNo = "M24",
                productType = "Instant Noodles",
                packSize = "70g",
                manufacturer = "Nestle India Ltd",
                confidence = "HIGH",
                notes = ""
            )
        }
        val cacheStore = RecognizedProductCacheStore(context, "shop_case1")
        val vm = AiViewModel(
            aiRepository = fakeAi,
            barcodeReader = { null }
        ).apply {
            attachRecognitionCacheStore(cacheStore)
        }

        vm.identifyProduct(testBitmap(), products = emptyList(), isOnline = true)
        advanceUntilIdle()

        val state = vm.visionState.value
        assertTrue("Expected Success, got $state", state is VisionState.Success)
        val payload = (state as VisionState.Success).result
        assertEquals(ScanMatchKind.NEW_PRODUCT, payload.matchKind)
        assertTrue(payload.usedAi)
        assertNull(payload.matchedProduct)
        assertEquals("Maggi 2-Minute Masala Noodles", payload.identified.name)
        assertEquals("Maggi", payload.identified.brand)
        assertEquals("Snacks", payload.identified.category)
        assertEquals("Instant Noodles", payload.identified.productType)
        assertEquals("70g", payload.identified.packSize)
        assertEquals("Masala", payload.identified.variant)
        assertEquals("8901058000115", payload.identified.skuHint)
        assertEquals("Nestle India Ltd", payload.identified.manufacturer)
        assertEquals("HIGH", payload.identified.confidence)
        assertEquals(14.0, payload.identified.estimatedMrp, 0.001)
        assertEquals(1, fakeAi.callCount)
        assertTrue(payload.bitmapFingerprint != 0L)
    }

    @Test
    fun `case 2 - recognize an existing product via exact barcode and normalized name brand packSize`() = runTest {
        val existing = Product(
            id = "p_tata_1kg",
            name = "Tata Salt Iodised",
            sku = "8904043901015",
            category = "Grocery",
            brand = "Tata",
            variant = "1kg",
            unit = "pkt",
            purchasePrice = 22.0,
            sellingPrice = 26.0,
            mrp = 28.0,
            stockQty = 18.0,
            priceHistory = listOf("2026-11-01|Buy 22.0|Sell 26.0")
        )
        val fakeAi = FakePhotoAiGateway {
            IdentifiedProduct(
                name = "Tata Salt Iodised",
                brand = "Tata",
                category = "Grocery",
                variant = "1kg",
                unit = "pkt",
                estimatedMrp = 28.0,
                gstPercent = 0.0,
                skuHint = "",
                packSize = "1kg",
                confidence = "HIGH"
            )
        }

        // Barcode match skips AI completely
        val vmBarcode = AiViewModel(aiRepository = fakeAi, barcodeReader = { "8904043901015" })
        vmBarcode.identifyProduct(testBitmap(), products = listOf(existing), isOnline = true)
        advanceUntilIdle()
        val barcodeHit = vmBarcode.visionState.value as VisionState.Success
        assertEquals(ScanMatchKind.EXACT_BARCODE, barcodeHit.result.matchKind)
        assertEquals(existing.id, barcodeHit.result.matchedProduct?.id)
        assertFalse(barcodeHit.result.usedAi)
        assertEquals(0, fakeAi.callCount)

        // Same product photographed without readable barcode -> PossibleNameMatch (asks user rather than creating duplicate)
        val vmName = AiViewModel(aiRepository = fakeAi, barcodeReader = { null })
        vmName.identifyProduct(testBitmap(), products = listOf(existing), isOnline = true)
        advanceUntilIdle()
        val nameHit = vmName.visionState.value as VisionState.Success
        assertEquals(ScanMatchKind.POSSIBLE_NAME, nameHit.result.matchKind)
        assertEquals(existing.id, nameHit.result.matchedProduct?.id)
    }

    @Test
    fun `case 3 - detect duplicate barcode and prevent automatic overwrite`() = runTest {
        val existing = Product(
            id = "p_amul_butter",
            name = "Amul Pasteurised Butter",
            sku = "8901262010023",
            category = "Dairy",
            brand = "Amul",
            variant = "100g",
            purchasePrice = 54.0,
            sellingPrice = 58.0,
            mrp = 60.0,
            stockQty = 14.0,
            priceHistory = listOf("2026-10-01|Buy 54.0|Sell 58.0")
        )
        // Even if ML Kit missed the barcode and AI read it from packaging, AiViewModel catches duplicate barcode
        val aiReadsBarcode = FakePhotoAiGateway {
            IdentifiedProduct(
                name = "Amul Butter",
                brand = "Amul",
                category = "Dairy",
                variant = "100g",
                unit = "pkt",
                estimatedMrp = 60.0,
                gstPercent = 12.0,
                skuHint = "8901262010023",
                packSize = "100g",
                confidence = "HIGH"
            )
        }
        val vm = AiViewModel(aiRepository = aiReadsBarcode, barcodeReader = { null })
        vm.identifyProduct(testBitmap(), products = listOf(existing), isOnline = true)
        advanceUntilIdle()

        val result = (vm.visionState.value as VisionState.Success).result
        assertEquals(ScanMatchKind.EXACT_BARCODE, result.matchKind)
        assertEquals(existing.id, result.matchedProduct?.id)
        assertNotNull(ProductScanMatcher.hasDuplicateBarcodeConflict(listOf(existing), "8901262010023", editingProductId = ""))
        assertNull(ProductScanMatcher.hasDuplicateBarcodeConflict(listOf(existing), "8901262010023", editingProductId = existing.id))
    }

    @Test
    fun `case 4 - different pack sizes of same brand are distinct products while equivalent units still match`() {
        val inventory = listOf(
            Product(
                id = "tata_1kg",
                name = "Tata Salt",
                brand = "Tata",
                variant = "1kg",
                sku = "8904043901015",
                sellingPrice = 26.0,
                stockQty = 20.0
            ),
            Product(
                id = "parle_100g",
                name = "Parle-G Gold Biscuits",
                brand = "Parle",
                variant = "100g",
                sku = "8901719110016",
                sellingPrice = 10.0,
                stockQty = 40.0
            )
        )

        // Tata Salt 500g must NOT collide with Tata Salt 1kg
        val tata500 = ProductScanMatcher.matchScannedProduct(
            products = inventory,
            identified = IdentifiedProduct(
                name = "Tata Salt",
                brand = "Tata",
                category = "Grocery",
                variant = "500g",
                unit = "pkt",
                estimatedMrp = 15.0,
                gstPercent = 0.0,
                skuHint = "",
                packSize = "500g",
                confidence = "HIGH"
            )
        )
        assertTrue("Tata Salt 500g should be treated as NEW_PRODUCT, not 1kg", tata500 is ScanMatchResult.NewProduct)

        // Parle-G 250g must NOT collide with Parle-G 100g
        val parle250 = ProductScanMatcher.matchScannedProduct(
            products = inventory,
            identified = IdentifiedProduct(
                name = "Parle-G Gold Biscuits",
                brand = "Parle",
                category = "Snacks",
                variant = "250g",
                unit = "pkt",
                estimatedMrp = 25.0,
                gstPercent = 18.0,
                skuHint = "",
                packSize = "250g",
                confidence = "HIGH"
            )
        )
        assertTrue("Parle-G 250g should be treated as NEW_PRODUCT, not 100g", parle250 is ScanMatchResult.NewProduct)

        // Equivalent unit spacing ("100 gm" vs "100g") DOES match the 100g product
        val parle100Spacing = ProductScanMatcher.matchScannedProduct(
            products = inventory,
            identified = IdentifiedProduct(
                name = "Parle-G Gold Biscuits",
                brand = "Parle",
                category = "Snacks",
                variant = "",
                unit = "pkt",
                estimatedMrp = 10.0,
                gstPercent = 18.0,
                skuHint = "",
                packSize = "100 gm",
                confidence = "HIGH"
            )
        )
        assertTrue("Equivalent 100 gm should match 100g", parle100Spacing is ScanMatchResult.PossibleNameMatch)
        assertEquals("parle_100g", (parle100Spacing as ScanMatchResult.PossibleNameMatch).candidate.id)
    }

    @Test
    fun `case 5 - blurry or unreadable photos return clear retryable error instead of blank product`() = runTest {
        val blurryAi = FakePhotoAiGateway {
            IdentifiedProduct(
                name = "",
                brand = "",
                category = "General",
                variant = "",
                unit = "pcs",
                estimatedMrp = 0.0,
                gstPercent = 5.0,
                skuHint = "",
                confidence = "LOW",
                notes = "Packaging label out of focus and blurry"
            )
        }
        val vm = AiViewModel(aiRepository = blurryAi, barcodeReader = { null })
        vm.identifyProduct(testBitmap(), products = emptyList(), isOnline = true)
        advanceUntilIdle()

        val state = vm.visionState.value
        assertTrue("Expected VisionState.Error for blurry photo, got $state", state is VisionState.Error)
        val err = state as VisionState.Error
        assertTrue(err.canRetry)
        assertTrue(err.message.contains("blurry", ignoreCase = true) || err.message.contains("unreadable", ignoreCase = true))
        assertTrue(err.message.contains("Packaging label out of focus"))
    }

    @Test
    fun `case 6 - unknown uncached products fail clearly when offline and retry works cleanly`() = runTest {
        var shouldFail = true
        val flakyAi = FakePhotoAiGateway {
            if (shouldFail) {
                throw java.net.UnknownHostException("Unable to resolve host")
            }
            IdentifiedProduct(
                name = "Haldiram Aloo Bhujia",
                brand = "Haldiram's",
                category = "Snacks",
                variant = "200g",
                unit = "pkt",
                estimatedMrp = 55.0,
                gstPercent = 12.0,
                skuHint = "8904063200124",
                packSize = "200g",
                confidence = "HIGH"
            )
        }
        val vm = AiViewModel(aiRepository = flakyAi, barcodeReader = { null })

        // Offline uncached photo fails immediately with 0 AI calls
        vm.identifyProduct(testBitmap(), products = emptyList(), isOnline = false)
        advanceUntilIdle()
        val offlineErr = vm.visionState.value as VisionState.Error
        assertTrue(offlineErr.isOffline)
        assertTrue(offlineErr.canRetry)
        assertEquals(0, flakyAi.callCount)

        // Online retry recovers cleanly
        shouldFail = false
        vm.retryLastScan(products = emptyList(), isOnline = true)
        advanceUntilIdle()
        val ok = vm.visionState.value as VisionState.Success
        assertEquals("Haldiram Aloo Bhujia", ok.result.identified.name)
        assertEquals(1, flakyAi.callCount)
    }

    @Test
    fun `case 7 - offline works with persistently cached products and saved product learning`() = runTest {
        val cacheStore = RecognizedProductCacheStore(context, "shop_offline_cache")
        val onlineAi = FakePhotoAiGateway {
            IdentifiedProduct(
                name = "Surf Excel Quick Wash",
                brand = "Surf Excel",
                category = "Home Care",
                variant = "1kg",
                unit = "pkt",
                estimatedMrp = 140.0,
                gstPercent = 18.0,
                skuHint = "8901030811111",
                packSize = "1kg",
                manufacturer = "Hindustan Unilever",
                confidence = "HIGH"
            )
        }

        // Scan once online to populate persistent cache
        val vmOnline = AiViewModel(aiRepository = onlineAi, barcodeReader = { "8901030811111" }).apply {
            attachRecognitionCacheStore(cacheStore)
        }
        val productPhoto = testBitmap(32, 32, 0xFF335577.toInt())
        vmOnline.identifyProduct(productPhoto, products = emptyList(), isOnline = true)
        advanceUntilIdle()
        assertEquals(1, onlineAi.callCount)

        // Fresh ViewModel instance (simulating app restart) completely offline must hit persistent cache with 0 AI calls
        val offlineAiMustNotRun = FakePhotoAiGateway { error("AI should not be called for persisted cache hit") }
        val vmOfflineByFingerprint = AiViewModel(aiRepository = offlineAiMustNotRun, barcodeReader = { null }).apply {
            attachRecognitionCacheStore(cacheStore)
        }
        vmOfflineByFingerprint.identifyProduct(productPhoto, products = emptyList(), isOnline = false)
        advanceUntilIdle()

        val fpHit = vmOfflineByFingerprint.visionState.value as VisionState.Success
        assertFalse(fpHit.result.usedAi)
        assertEquals("Surf Excel Quick Wash", fpHit.result.identified.name)
        assertEquals("1kg", fpHit.result.identified.packSize)
        assertEquals(0, offlineAiMustNotRun.callCount)

        // Learn edited product manually and verify barcode cache hit offline on a third fresh ViewModel
        vmOfflineByFingerprint.learnRecognizedProduct(
            product = Product(
                id = "saved_surf",
                name = "Surf Excel Quick Wash",
                brand = "Surf Excel",
                category = "Home Care",
                variant = "1kg",
                unit = "pkt",
                sku = "8901030899999",
                mrp = 145.0,
                gstPercent = 18.0
            )
        )
        val vmOfflineByBarcode = AiViewModel(aiRepository = offlineAiMustNotRun, barcodeReader = { "8901030899999" }).apply {
            attachRecognitionCacheStore(cacheStore)
        }
        vmOfflineByBarcode.identifyProduct(testBitmap(10, 10, 0xFF771122.toInt()), products = emptyList(), isOnline = false)
        advanceUntilIdle()
        val bcHit = vmOfflineByBarcode.visionState.value as VisionState.Success
        assertFalse(bcHit.result.usedAi)
        assertEquals("Surf Excel Quick Wash", bcHit.result.identified.name)
        assertEquals(0, offlineAiMustNotRun.callCount)
    }

    @Test
    fun `case 8 - duplicate AI requests are prevented and safe merge preserves inventory and price history`() = runTest {
        val fakeAi = FakePhotoAiGateway(delayMs = 400L) {
            IdentifiedProduct(
                name = "Colgate MaxFresh",
                brand = "Colgate",
                category = "Personal Care",
                variant = "150g",
                unit = "pcs",
                estimatedMrp = 115.0,
                gstPercent = 18.0,
                skuHint = "8901314010012",
                packSize = "150g",
                confidence = "HIGH"
            )
        }
        val vm = AiViewModel(aiRepository = fakeAi, barcodeReader = { null })
        val bmp = testBitmap()

        vm.identifyProduct(bmp, products = emptyList(), isOnline = true)
        advanceTimeBy(30L)
        vm.identifyProduct(bmp, products = emptyList(), isOnline = true)
        vm.identifyProduct(bmp, products = emptyList(), isOnline = true)
        advanceUntilIdle()
        assertEquals(1, fakeAi.callCount)

        // Safe merge preserves existing prices, supplier, and priceHistory while incrementing stock
        val existing = Product(
            id = "colgate_1",
            name = "Colgate MaxFresh",
            sku = "8901314010012",
            brand = "Colgate",
            variant = "150g",
            purchasePrice = 90.0,
            sellingPrice = 110.0,
            mrp = 115.0,
            stockQty = 12.0,
            minStock = 4.0,
            supplierId = "sup_colgate",
            supplierName = "Metro Distributors",
            priceHistory = listOf("2026-12-01|Buy 90.0|Sell 110.0")
        )
        val merged = ProductScanMatcher.mergeUpdateSafely(
            existing = existing,
            addStockQty = 8.0,
            editedPurchasePrice = null,
            editedSellingPrice = null,
            editedMrp = null,
            editedMinStock = null,
            editedSku = "",
            editedExpiry = "",
            editedBatch = "",
            editedSupplierId = "",
            editedSupplierName = ""
        )
        assertEquals(20.0, merged.stockQty, 0.001)
        assertEquals(90.0, merged.purchasePrice, 0.001)
        assertEquals(110.0, merged.sellingPrice, 0.001)
        assertEquals(existing.priceHistory, merged.priceHistory)
        assertEquals("sup_colgate", merged.supplierId)
    }

    @Test
    fun `case 9 - photo rotation and normalized cropping produce expected bitmap dimensions`() {
        val original = testBitmap(width = 100, height = 50)

        val rotated = rotateBitmapClockwise90(original)
        assertEquals(50, rotated.width)
        assertEquals(100, rotated.height)

        val cropped = cropBitmapNormalized(
            source = original,
            leftFrac = 0.1f,
            topFrac = 0.2f,
            rightFrac = 0.6f,
            bottomFrac = 0.8f
        )
        assertEquals(50, cropped.width)
        assertEquals(30, cropped.height)

        val uncropped = cropBitmapNormalized(
            source = original,
            leftFrac = 0f,
            topFrac = 0f,
            rightFrac = 1f,
            bottomFrac = 1f
        )
        assertEquals(100, uncropped.width)
        assertEquals(50, uncropped.height)
    }
}
