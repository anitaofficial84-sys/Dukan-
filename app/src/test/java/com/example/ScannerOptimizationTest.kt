package com.example

import android.graphics.Bitmap
import com.example.core.ProductScanMatcher
import com.example.core.ScanMatchKind
import com.example.core.ScanMatchResult
import com.example.data.IdentifiedProduct
import com.example.data.Product
import com.example.data.ProductIdentifierGateway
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
class ScannerOptimizationTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun testBitmap(colorSeed: Int = 0xFF112233.toInt()): Bitmap =
        Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(colorSeed)
        }

    private fun sampleExistingProduct(): Product = Product(
        id = "prod_tata_salt",
        name = "Tata Salt 1kg",
        sku = "8904043901015",
        category = "Grocery",
        brand = "Tata",
        variant = "1kg",
        unit = "pkt",
        purchasePrice = 22.0,
        sellingPrice = 26.0,
        mrp = 28.0,
        gstPercent = 0.0,
        stockQty = 35.0,
        minStock = 5.0,
        damagedQty = 2.0,
        batchNo = "B-401",
        expiryDate = "2027-06-30",
        supplierId = "sup_1",
        supplierName = "Haryana Traders",
        priceHistory = listOf(
            "2026-12-01|Buy 22.0|Sell 26.0",
            "2026-10-15|Buy 21.0|Sell 25.0"
        )
    )

    private class FakeAiGateway(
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
    fun `scenario 1 - scanning existing product matches locally with zero AI calls`() = runTest {
        val existing = sampleExistingProduct()
        val fakeAi = FakeAiGateway {
            error("AI should not be called for an existing inventory barcode")
        }
        val vm = AiViewModel(
            aiRepository = fakeAi,
            barcodeReader = { "8904043901015" }
        )

        // 1A: Capture/Gallery scan path
        vm.identifyProduct(testBitmap(), products = listOf(existing), isOnline = true)
        advanceUntilIdle()

        val state = vm.visionState.value
        assertTrue("Expected VisionState.Success, got $state", state is VisionState.Success)
        val payload = (state as VisionState.Success).result
        assertEquals(ScanMatchKind.EXACT_BARCODE, payload.matchKind)
        assertFalse(payload.usedAi)
        assertEquals(existing.id, payload.matchedProduct?.id)
        assertEquals(35.0, payload.matchedProduct?.stockQty ?: 0.0, 0.001)
        assertEquals(22.0, payload.matchedProduct?.purchasePrice ?: 0.0, 0.001)
        assertEquals(2, payload.matchedProduct?.priceHistory?.size)
        assertEquals(0, fakeAi.callCount)

        // 1B: Live camera barcode path (with formatting spaces/dashes)
        vm.resetVision()
        vm.handleLiveBarcode(" 8904-0439-01015 ", frameBitmap = null, products = listOf(existing), isOnline = true)
        val liveState = vm.visionState.value as VisionState.Success
        assertEquals(ScanMatchKind.EXACT_BARCODE, liveState.result.matchKind)
        assertEquals(existing.id, liveState.result.matchedProduct?.id)
        assertEquals(0, fakeAi.callCount)
    }

    @Test
    fun `scenario 2 - scanning completely new product calls AI once and keeps exact barcode`() = runTest {
        val existing = sampleExistingProduct()
        val fakeAi = FakeAiGateway {
            IdentifiedProduct(
                name = "Parle-G Gold Biscuits",
                brand = "Parle",
                category = "Snacks",
                variant = "100g",
                unit = "pkt",
                estimatedMrp = 10.0,
                gstPercent = 18.0,
                skuHint = "",
                expiryDate = "2027-03-31",
                batchNo = "PG99"
            )
        }
        val vm = AiViewModel(
            aiRepository = fakeAi,
            barcodeReader = { "8901719110016" }
        )

        vm.identifyProduct(testBitmap(), products = listOf(existing), isOnline = true)
        advanceUntilIdle()

        val state = vm.visionState.value as VisionState.Success
        assertEquals(ScanMatchKind.NEW_PRODUCT, state.result.matchKind)
        assertTrue(state.result.usedAi)
        assertNull(state.result.matchedProduct)
        assertEquals("8901719110016", state.result.identified.skuHint)
        assertEquals("Parle-G Gold Biscuits", state.result.identified.name)
        assertEquals(1, fakeAi.callCount)
    }

    @Test
    fun `scenario 3 - repeated scans of same barcode hit cache or local DB without duplicate AI calls`() = runTest {
        val fakeAi = FakeAiGateway {
            IdentifiedProduct(
                name = "Amul Butter 100g",
                brand = "Amul",
                category = "Dairy",
                variant = "100g",
                unit = "pkt",
                estimatedMrp = 60.0,
                gstPercent = 12.0,
                skuHint = "8901262010023"
            )
        }
        val vm = AiViewModel(
            aiRepository = fakeAi,
            barcodeReader = { "8901262010023" }
        )

        // First scan of unknown barcode -> calls AI once
        vm.identifyProduct(testBitmap(1), products = emptyList(), isOnline = true)
        advanceUntilIdle()
        assertEquals(1, fakeAi.callCount)
        assertTrue(vm.visionState.value is VisionState.Success)

        // Second scan of the same barcode -> uses session cache, 0 extra AI calls
        vm.resetVision()
        vm.identifyProduct(testBitmap(2), products = emptyList(), isOnline = true)
        advanceUntilIdle()
        assertEquals(1, fakeAi.callCount)
        val cachedState = vm.visionState.value as VisionState.Success
        assertFalse(cachedState.result.usedAi)
        assertEquals("Amul Butter 100g", cachedState.result.identified.name)
    }

    @Test
    fun `scenario 4 - offline scan works for existing item and fails fast with barcode for new item`() = runTest {
        val existing = sampleExistingProduct()
        val fakeAi = FakeAiGateway { error("AI must never be invoked when offline") }
        val vm = AiViewModel(
            aiRepository = fakeAi,
            barcodeReader = { "8904043901015" }
        )

        // Existing product offline -> instant success
        vm.identifyProduct(testBitmap(), products = listOf(existing), isOnline = false)
        advanceUntilIdle()
        val hit = vm.visionState.value as VisionState.Success
        assertEquals(ScanMatchKind.EXACT_BARCODE, hit.result.matchKind)
        assertEquals(existing.id, hit.result.matchedProduct?.id)
        assertEquals(0, fakeAi.callCount)

        // Unknown product offline -> fails immediately with actionable offline error + barcode
        val vmUnknown = AiViewModel(
            aiRepository = fakeAi,
            barcodeReader = { "8909998887771" }
        )
        vmUnknown.identifyProduct(testBitmap(), products = listOf(existing), isOnline = false)
        advanceUntilIdle()
        val err = vmUnknown.visionState.value as VisionState.Error
        assertTrue(err.isOffline)
        assertEquals("8909998887771", err.detectedBarcode)
        assertTrue(err.canRetry)
        assertEquals(0, fakeAi.callCount)
    }

    @Test
    fun `scenario 5 - AI timeout exits loading cleanly and cancel stops in-flight scan`() = runTest {
        val slowAi = FakeAiGateway(delayMs = 5_000L) {
            IdentifiedProduct(
                name = "Maggi Noodles",
                brand = "Nestle",
                category = "Snacks",
                variant = "70g",
                unit = "pkt",
                estimatedMrp = 14.0,
                gstPercent = 18.0,
                skuHint = "8901058000115"
            )
        }
        val vmTimeout = AiViewModel(
            aiRepository = slowAi,
            barcodeReader = { "8901058000115" },
            aiTimeoutMs = 200L
        )

        vmTimeout.identifyProduct(testBitmap(), products = emptyList(), isOnline = true)
        advanceTimeBy(300L)
        advanceUntilIdle()

        val err = vmTimeout.visionState.value
        assertTrue("Expected timeout Error, got $err", err is VisionState.Error)
        err as VisionState.Error
        assertTrue(err.isTimeout)
        assertTrue(err.canRetry)
        assertEquals("8901058000115", err.detectedBarcode)

        // Cancel in-flight scan test
        val vmCancel = AiViewModel(
            aiRepository = FakeAiGateway(delayMs = 5_000L) {
                IdentifiedProduct("Late", "", "General", "", "pcs", 10.0, 5.0, "")
            },
            barcodeReader = { null },
            aiTimeoutMs = 10_000L
        )
        vmCancel.identifyProduct(testBitmap(), products = emptyList(), isOnline = true)
        advanceTimeBy(50L)
        assertTrue(vmCancel.visionState.value is VisionState.Loading)
        vmCancel.cancelScan()
        assertEquals(VisionState.Idle, vmCancel.visionState.value)
        advanceUntilIdle()
        assertEquals(VisionState.Idle, vmCancel.visionState.value)
    }

    @Test
    fun `scenario 6 - two scans initiated quickly trigger only one AI request`() = runTest {
        val fakeAi = FakeAiGateway(delayMs = 500L) {
            IdentifiedProduct(
                name = "Dettol Soap 75g",
                brand = "Dettol",
                category = "Personal Care",
                variant = "75g",
                unit = "pcs",
                estimatedMrp = 40.0,
                gstPercent = 18.0,
                skuHint = "8901396112204"
            )
        }
        val vm = AiViewModel(
            aiRepository = fakeAi,
            barcodeReader = { "8901396112204" }
        )

        val bmp = testBitmap()
        vm.identifyProduct(bmp, products = emptyList(), isOnline = true)
        advanceTimeBy(20L)
        // Second simultaneous trigger via capture & live barcode must be ignored
        vm.identifyProduct(bmp, products = emptyList(), isOnline = true)
        vm.handleLiveBarcode("8901396112204", bmp, products = emptyList(), isOnline = true)
        advanceUntilIdle()

        assertEquals(1, fakeAi.callCount)
        assertTrue(vm.visionState.value is VisionState.Success)
    }

    @Test
    fun `scenario 7 - duplicate guard and safe merge preserve stock prices and history`() {
        val existing = sampleExistingProduct()
        val products = listOf(
            existing,
            Product(
                id = "prod_amul",
                name = "Amul Gold Milk 500ml",
                sku = "8901262150019",
                variant = "500ml",
                stockQty = 12.0
            )
        )

        // Exact UPC-A <-> EAN-13 leading-zero equivalence
        val upcExisting = existing.copy(id = "prod_upc", sku = "012345678905")
        assertNotNull(ProductScanMatcher.findByBarcode(listOf(upcExisting), "0012345678905"))

        // Duplicate conflict check blocks creating second product with same barcode
        assertNotNull(ProductScanMatcher.hasDuplicateBarcodeConflict(products, "8904043901015", editingProductId = ""))
        // Editing the same product ID does not self-conflict
        assertNull(ProductScanMatcher.hasDuplicateBarcodeConflict(products, "8904043901015", editingProductId = existing.id))

        // Similar name without matching barcode yields PossibleNameMatch (never auto-merged)
        val similarResult = ProductScanMatcher.matchScannedProduct(
            products = products,
            identified = IdentifiedProduct(
                name = "Tata Salt 1kg",
                brand = "Tata",
                category = "Grocery",
                variant = "1kg",
                unit = "pkt",
                estimatedMrp = 30.0,
                gstPercent = 0.0,
                skuHint = "8909999999999"
            )
        )
        assertTrue(similarResult is ScanMatchResult.PossibleNameMatch)

        // Unrelated name does not match
        val unrelated = ProductScanMatcher.matchScannedProduct(
            products = products,
            identified = IdentifiedProduct(
                name = "Colgate Dental Cream",
                brand = "Colgate",
                category = "Personal Care",
                variant = "100g",
                unit = "pcs",
                estimatedMrp = 55.0,
                gstPercent = 18.0,
                skuHint = ""
            )
        )
        assertTrue(unrelated is ScanMatchResult.NewProduct)

        // Safe merge preserves stock, purchasePrice, sellingPrice, minStock, supplier & priceHistory
        val merged = ProductScanMatcher.mergeUpdateSafely(
            existing = existing,
            addStockQty = 10.0,
            editedPurchasePrice = null,
            editedSellingPrice = null,
            editedMrp = null,
            editedMinStock = null,
            editedSku = "",
            editedExpiry = "2028-01-31",
            editedBatch = "",
            editedSupplierId = "",
            editedSupplierName = ""
        )
        assertEquals(existing.id, merged.id)
        assertEquals(45.0, merged.stockQty, 0.001)
        assertEquals(22.0, merged.purchasePrice, 0.001)
        assertEquals(26.0, merged.sellingPrice, 0.001)
        assertEquals(28.0, merged.mrp, 0.001)
        assertEquals(5.0, merged.minStock, 0.001)
        assertEquals("sup_1", merged.supplierId)
        assertEquals("Haryana Traders", merged.supplierName)
        assertEquals("B-401", merged.batchNo)
        assertEquals("2028-01-31", merged.expiryDate)
        assertEquals(existing.priceHistory, merged.priceHistory)
    }
}
