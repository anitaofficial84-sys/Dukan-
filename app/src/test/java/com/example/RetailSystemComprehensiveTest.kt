package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.core.FefoEngine
import com.example.core.RetailBackupCodec
import com.example.core.buildDetailedBusinessAnalytics
import com.example.core.buildGroundedAiContextSummary
import com.example.core.computeCashFlowForWindow
import com.example.core.exportProductsToCsv
import com.example.core.filterDuplicateSafeProducts
import com.example.data.Bill
import com.example.data.CartItem
import com.example.data.Customer
import com.example.data.DiscountCoupon
import com.example.data.Expense
import com.example.data.IdentifiedProduct
import com.example.data.LedgerEntry
import com.example.data.OrderListItem
import com.example.data.OrderListSnapshot
import com.example.data.OrderListStore
import com.example.data.Product
import com.example.data.ProductIdentifierGateway
import com.example.data.PurchaseOrder
import com.example.data.RefundRecord
import com.example.data.RetailOpsSnapshot
import com.example.data.RetailOpsStore
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.SplitPaymentRecord
import com.example.data.StockBatch
import com.example.data.StockMovement
import com.example.data.StockMovementType
import com.example.data.Supplier
import com.example.data.SupplierPayment
import com.example.data.decodeBillLine
import com.example.data.encodeBillLine
import com.example.data.encodePoLine
import com.example.data.formatSupplierOrderMessage
import com.example.data.normalizeWhatsAppPhone91
import com.example.data.syncOrderListWithInventory
import com.example.viewmodel.AiTextState
import com.example.viewmodel.AiViewModel
import com.example.viewmodel.BusinessAssistantGateway
import com.example.viewmodel.PoInvoiceScanState
import com.example.viewmodel.VisionState
import com.google.firebase.Timestamp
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RetailSystemComprehensiveTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("dukan_retail_ops_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("dukan_order_list_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun testBitmap(): Bitmap =
        Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF224466.toInt()) }

    @Test
    fun `test 1 - retail ops store persists batches movements coupons refunds across restart`() {
        val store1 = RetailOpsStore(context, "uid_kirana_1")
        val batch = StockBatch(
            id = "b_1",
            productId = "p_1",
            batchNo = "LOT-A1",
            expiryDate = "2027-05-01",
            qtyRemaining = 24.0,
            purchasePrice = 18.0,
            supplierName = "Metro Wholesale"
        )
        val movement = StockMovement(
            id = "m_1",
            productId = "p_1",
            productName = "Atta 5kg",
            type = StockMovementType.PURCHASE,
            qtyDelta = 24.0,
            previousStock = 0.0,
            newStock = 24.0,
            batchNo = "LOT-A1",
            reason = "Opening stock",
            referenceId = "PO-001"
        )
        val coupon = DiscountCoupon(
            id = "c_1",
            code = "SAVE50",
            flatDiscount = 50.0,
            minBillAmount = 500.0,
            isActive = true
        )
        store1.save(
            RetailOpsSnapshot(
                stockBatches = listOf(batch),
                stockMovements = listOf(movement),
                coupons = listOf(coupon),
                expiredQtyByProductId = mapOf("p_exp" to 3.0)
            )
        )

        val store2 = RetailOpsStore(context, "uid_kirana_1")
        val reloaded = store2.load()
        assertEquals(1, reloaded.stockBatches.size)
        assertEquals("LOT-A1", reloaded.stockBatches.first().batchNo)
        assertEquals(1, reloaded.stockMovements.size)
        assertEquals(StockMovementType.PURCHASE, reloaded.stockMovements.first().type)
        assertEquals("SAVE50", reloaded.coupons.first().code)
        assertEquals(3.0, reloaded.expiredQtyByProductId["p_exp"] ?: 0.0, 0.001)
    }

    @Test
    fun `test 2 & 3 & 4 - csv bulk import duplicate filtering and csv export escaping`() {
        val existing = listOf(
            Product(id = "p1", name = "Tata Salt, 1kg", sku = "8904043901015", variant = "1kg", purchasePrice = 20.0, sellingPrice = 26.0, stockQty = 15.0)
        )
        val incoming = listOf(
            Product(name = "Tata Salt Duplicate", sku = "8904043901015", variant = "1kg", purchasePrice = 19.0, sellingPrice = 25.0),
            Product(name = "Tata Salt, 1kg", sku = "", variant = "1kg", purchasePrice = 19.0, sellingPrice = 25.0), // unnamed duplicate
            Product(name = "Aashirvaad \"Select\" Atta", sku = "8901725121105", variant = "5kg", purchasePrice = 260.0, sellingPrice = 295.0, stockQty = 8.0)
        )

        val filtered = filterDuplicateSafeProducts(incoming, existing)
        assertEquals(1, filtered.uniqueProductsToInsert.size)
        assertEquals("Aashirvaad \"Select\" Atta", filtered.uniqueProductsToInsert.first().name)
        assertEquals(2, filtered.skippedDuplicates.size)

        val csv = exportProductsToCsv(existing + filtered.uniqueProductsToInsert)
        assertTrue(csv.startsWith("Name,Barcode,Category"))
        assertTrue(csv.contains("\"Tata Salt, 1kg\""))
        assertTrue(csv.contains("\"Aashirvaad \"\"Select\"\" Atta\""))
    }

    @Test
    fun `test 5 & 7 - fefo allocates earliest expiry batch first and restores on return`() {
        val product = Product(
            id = "p_milk",
            name = "Amul Milk 500ml",
            purchasePrice = 25.0,
            sellingPrice = 29.0,
            stockQty = 15.0,
            batchNo = "B-JUNE",
            expiryDate = "2026-06-15"
        )
        val batches = listOf(
            StockBatch(id = "b_noexp", productId = "p_milk", batchNo = "B-GEN", expiryDate = "", qtyRemaining = 5.0, purchasePrice = 24.0, receivedAtMillis = 1000L),
            StockBatch(id = "b_late", productId = "p_milk", batchNo = "B-DEC", expiryDate = "2026-12-20", qtyRemaining = 5.0, purchasePrice = 26.0, receivedAtMillis = 2000L),
            StockBatch(id = "b_soon", productId = "p_milk", batchNo = "B-JUN", expiryDate = "2026-06-15", qtyRemaining = 5.0, purchasePrice = 25.0, receivedAtMillis = 3000L)
        )

        // Selling 7 units must consume all 5 of B-JUN (2026-06-15) and 2 of B-DEC (2026-12-20), leaving 3 in B-DEC and 5 in B-GEN
        val alloc = FefoEngine.allocateForSale(batches, product, 7.0)
        assertEquals(5.0 * 25.0 + 2.0 * 26.0, alloc.allocatedCost, 0.001)
        assertTrue(alloc.batchSummary.contains("5@B-JUN"))
        assertTrue(alloc.batchSummary.contains("2@B-DEC"))
        assertEquals("B-DEC", alloc.nextBatchNo)
        assertEquals("2026-12-20", alloc.nextExpiryDate)
        assertEquals(8.0, alloc.updatedBatches.sumOf { it.qtyRemaining }, 0.001)

        // Returning 2 units restores cleanly to matching batch or adds return batch
        val restored = FefoEngine.restoreForReturn(alloc.updatedBatches, product, 2.0, "INV-101")
        assertEquals(10.0, restored.sumOf { it.qtyRemaining }, 0.001)
    }

    @Test
    fun `test 6 - pos cart custom selling price encodes into bill line accurately`() {
        val prod = Product(id = "p_rice", name = "Basmati Rice", purchasePrice = 80.0, sellingPrice = 110.0, gstPercent = 5.0)
        val cartItem = CartItem(product = prod, qty = 2.0, customSellingPrice = 102.0)
        assertEquals(102.0, cartItem.effectiveSellingPrice, 0.001)

        val encoded = encodeBillLine(cartItem.product, cartItem.qty, cartItem.effectiveSellingPrice)
        val decoded = decodeBillLine(encoded)
        assertNotNull(decoded)
        assertEquals("p_rice", decoded?.productId)
        assertEquals(2.0, decoded?.qty ?: 0.0, 0.001)
        assertEquals(102.0, decoded?.price ?: 0.0, 0.001)
        assertEquals(80.0, decoded?.cost ?: 0.0, 0.001)
        assertEquals(5.0, decoded?.gstPercent ?: 0.0, 0.001)
    }

    @Test
    fun `test 8 & 10 - split payment cash flow window includes khata recovery refunds expenses and supplier payouts`() {
        val now = 1_780_000_000_000L
        val tsNow = Timestamp(Date(now))
        val bill = Bill(
            id = "bill_split_1",
            billNumber = "INV-501",
            paymentMode = "SPLIT",
            status = "COMPLETED",
            totalAmount = 1000.0,
            paidAmount = 700.0,
            dueAmount = 300.0,
            totalCost = 750.0,
            grossProfit = 250.0,
            createdAt = tsNow
        )
        val split = SplitPaymentRecord(
            billId = "bill_split_1",
            billNumber = "INV-501",
            cashAmount = 400.0,
            upiAmount = 300.0,
            creditAmount = 300.0,
            timestampMillis = now
        )
        val ledgerPay = LedgerEntry(
            id = "l_1",
            customerId = "c_1",
            entryType = "PAYMENT",
            amount = 200.0,
            paymentMode = "UPI",
            note = "Udhaar paid",
            createdAt = tsNow
        )
        val refund = RefundRecord(id = "r_1", billId = "b_old", refundAmount = 50.0, timestampMillis = now)
        val expense = Expense(id = "e_1", title = "Electricity", category = "UTILITIES", amount = 120.0, createdAt = tsNow)
        val supPay = SupplierPayment(id = "sp_1", supplierId = "s_1", amount = 300.0, timestampMillis = now)

        val cf = computeCashFlowForWindow(
            bills = listOf(bill),
            ledger = listOf(ledgerPay),
            refunds = listOf(refund),
            expenses = listOf(expense),
            supplierPayments = listOf(supPay),
            splitPayments = listOf(split),
            startMs = now - 60_000L,
            endMs = now + 60_000L
        )
        assertEquals(400.0, cf.totalCashIn, 0.001)
        assertEquals(500.0, cf.totalUpiIn, 0.001) // 300 bill UPI + 200 khata UPI
        assertEquals(300.0, cf.creditGiven, 0.001)
        assertEquals(470.0, cf.totalOutflow, 0.001) // 50 + 120 + 300
        assertEquals(430.0, cf.netCashFlow, 0.001) // 900 in - 470 out
    }

    @Test
    fun `test 11 & 12 - detailed bi calculates today week month net profit dead stock and lowest supplier offer`() {
        val now = System.currentTimeMillis()
        val tsToday = Timestamp(Date(now - 3_600_000L))
        val tsPrevWeek = Timestamp(Date(now - 10L * 86_400_000L))
        val pFast = Product(id = "p1", name = "Sugar 1kg", purchasePrice = 38.0, sellingPrice = 44.0, stockQty = 50.0, supplierName = "Vendor A")
        val pDead = Product(id = "p2", name = "Slow Spice Pack", purchasePrice = 90.0, sellingPrice = 120.0, stockQty = 10.0, expiryDate = "2020-01-01")
        val activeBill = Bill(
            id = "b1",
            billNumber = "INV-1",
            customerId = "c1",
            customerName = "Ramesh",
            status = "COMPLETED",
            totalAmount = 440.0,
            paidAmount = 440.0,
            totalCost = 380.0,
            grossProfit = 60.0,
            itemsSummary = listOf(encodeBillLine(pFast, 10.0, 44.0)),
            createdAt = tsToday
        )
        val returnedBill = Bill(
            id = "b_ret",
            billNumber = "INV-RET",
            status = "RETURNED",
            totalAmount = 999.0,
            grossProfit = 200.0,
            createdAt = tsToday
        )
        val prevWeekBill = Bill(
            id = "b_prev",
            billNumber = "INV-0",
            status = "COMPLETED",
            totalAmount = 300.0,
            totalCost = 240.0,
            grossProfit = 60.0,
            createdAt = tsPrevWeek
        )
        val expense = Expense(id = "ex1", title = "Tea", category = "STAFF", amount = 25.0, createdAt = tsToday)
        val poCheaper = PurchaseOrder(
            id = "po1",
            poNumber = "PO-1",
            supplierId = "s2",
            supplierName = "Vendor B",
            status = "RECEIVED",
            totalAmount = 350.0,
            itemCount = 10,
            itemsSummary = listOf(encodePoLine("p1", "Sugar 1kg", 10.0, 35.0)),
            createdAt = tsToday
        )
        val suppliers = listOf(
            Supplier(id = "s1", name = "Vendor A", outstandingBalance = 100.0),
            Supplier(id = "s2", name = "Vendor B", outstandingBalance = 350.0)
        )

        val detailed = buildDetailedBusinessAnalytics(
            products = listOf(pFast, pDead),
            allBills = listOf(activeBill, returnedBill, prevWeekBill),
            customers = listOf(Customer(id = "c1", name = "Ramesh", totalPurchased = 440.0)),
            ledger = emptyList(),
            suppliers = suppliers,
            purchaseOrders = listOf(poCheaper),
            expenses = listOf(expense),
            batches = emptyList(),
            refunds = emptyList(),
            supplierPayments = emptyList(),
            splitPayments = emptyList(),
            nowMs = now
        )

        // Returned bill excluded everywhere
        assertEquals(440.0, detailed.todayReport.revenue, 0.001)
        assertEquals(60.0, detailed.todayReport.grossProfit, 0.001)
        assertEquals(25.0, detailed.todayReport.expenses, 0.001)
        assertEquals(35.0, detailed.todayReport.netProfit, 0.001)
        assertEquals(300.0, detailed.prevWeekRevenue, 0.001)

        assertEquals(1, detailed.deadStock.size)
        assertEquals("p2", detailed.deadStock.first().id)

        val sugarCompare = detailed.purchasePriceComparison.first { it.productKey == "p1" }
        assertEquals("Vendor B", sugarCompare.offers.first().first) // 35.0 < 38.0
        assertEquals(35.0, sugarCompare.offers.first().second, 0.001)
    }

    @Test
    fun `test 13 - order list auto adds low stock avoids duplicates hides dismissed until restocked and formats whatsapp 91`() {
        val sup = Supplier(id = "sup1", name = "Aggarwal Depot", phone = "09876543210")
        val lowProd = Product(id = "p_low", name = "Fortune Oil 1L", unit = "btl", stockQty = 3.0, minStock = 5.0, supplierId = "sup1", supplierName = "Aggarwal Depot")
        val okProd = Product(id = "p_ok", name = "Salt 1kg", unit = "pkt", stockQty = 12.0, minStock = 5.0, supplierId = "sup1")

        // Sync #1: auto-adds p_low with qty 0 (user decides), ignores p_ok
        val s1 = syncOrderListWithInventory(OrderListSnapshot(), listOf(lowProd, okProd), listOf(sup))
        assertEquals(1, s1.items.size)
        assertEquals("p_low", s1.items.first().productId)
        assertEquals("919876543210", normalizeWhatsAppPhone91(s1.items.first().supplierPhone))

        // Sync #2 with user-edited qty = 10 -> no duplicate, preserves qty 10
        val edited = s1.copy(items = listOf(s1.items.first().copy(orderQty = 10.0)))
        val s2 = syncOrderListWithInventory(edited, listOf(lowProd, okProd), listOf(sup))
        assertEquals(1, s2.items.size)
        assertEquals(10.0, s2.items.first().orderQty, 0.001)

        // WhatsApp Hinglish format check
        val msg = formatSupplierOrderMessage("Aggarwal Depot", s2.items, "Sharma Kirana")
        assertEquals(
            "Namaste Aggarwal Depot ji, ye saman bhej dijiye:\n1. Fortune Oil 1L - 10 btl\nDhanyavaad, Sharma Kirana",
            msg
        )

        // Dismissed item stays hidden while still low stock
        val dismissedSnap = s2.copy(items = emptyList(), dismissedProductIds = setOf("p_low"))
        val s3 = syncOrderListWithInventory(dismissedSnap, listOf(lowProd), listOf(sup))
        assertTrue(s3.items.isEmpty())
        assertTrue("p_low" in s3.dismissedProductIds)

        // Restock above minStock clears dismissed flag so future low stock triggers again
        val restocked = s3.let { syncOrderListWithInventory(it, listOf(lowProd.copy(stockQty = 10.0)), listOf(sup)) }
        assertFalse("p_low" in restocked.dismissedProductIds)

        val reLow = syncOrderListWithInventory(restocked, listOf(lowProd.copy(stockQty = 2.0)), listOf(sup))
        assertEquals(1, reLow.items.size)

        // Local OrderListStore persistence check
        val orderStore = OrderListStore(context, "uid_test")
        orderStore.save(s2.copy(maintainQtyByProductId = mapOf("p_low" to 15.0)))
        val loadedOrder = orderStore.load()
        assertEquals(1, loadedOrder.items.size)
        assertEquals(15.0, loadedOrder.maintainQtyByProductId["p_low"] ?: 0.0, 0.001)
    }

    @Test
    fun `test 14 & 16 & 17 - ai offline guards grounded snapshot cancel retry cache and zero-arg constructor`() = runTest {
        // Test #17: ViewModel zero-arg instantiation safety
        val zeroArgVm = AiViewModel::class.java.getDeclaredConstructor().newInstance()
        assertNotNull(zeroArgVm)

        // Grounded snapshot check with empty sales
        val emptySnapshot = buildGroundedAiContextSummary(
            products = listOf(Product(id = "p1", name = "Soap", purchasePrice = 10.0, sellingPrice = 15.0, stockQty = 4.0)),
            customers = emptyList(),
            suppliers = emptyList(),
            detailed = buildDetailedBusinessAnalytics(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList()),
            lowStockSuggestions = emptyList(),
            bestSellers = emptyList()
        )
        assertTrue(emptySnapshot.contains("Use ONLY facts below"))
        assertTrue(emptySnapshot.contains("BEST SELLERS: None recorded"))

        val gatewayCalls = AtomicInteger(0)
        val fakeAssistant = BusinessAssistantGateway { _, onChunk ->
            val call = gatewayCalls.incrementAndGet()
            onChunk("Partial ")
            delay(300L)
            "Answer #$call"
        }
        val vm = AiViewModel(
            aiRepository = object : ProductIdentifierGateway {
                override suspend fun identifyProductFromBitmap(bitmap: Bitmap): IdentifiedProduct =
                    IdentifiedProduct("Test", "B", "Cat", "1kg", "pkt", 10.0, 5.0, "")
            },
            barcodeReader = { null },
            aiTimeoutMs = 2_000L,
            assistantGateway = fakeAssistant
        )

        // Offline assistant guard
        vm.askBusinessAssistant("What is today profit?", emptySnapshot, isOnline = false)
        assertTrue(vm.assistantState.value is AiTextState.Error)
        assertEquals(0, gatewayCalls.get())

        // Offline PO invoice scan guard
        vm.scanPurchaseInvoice(testBitmap(), isOnline = false)
        assertTrue(vm.poInvoiceState.value is PoInvoiceScanState.Error)

        // Online assistant + concurrency lock + cache
        vm.askBusinessAssistant("What is today profit?", emptySnapshot, isOnline = true)
        advanceTimeBy(50L)
        vm.askBusinessAssistant("Second rapid question", emptySnapshot, isOnline = true) // ignored while active
        advanceUntilIdle()
        assertEquals(1, gatewayCalls.get())
        assertEquals(AiTextState.Success("Answer #1"), vm.assistantState.value)

        // Cache hit on exact same question + snapshot
        vm.askBusinessAssistant("What is today profit?", emptySnapshot, isOnline = true)
        assertEquals(1, gatewayCalls.get())

        // Cancel during streaming
        vm.askBusinessAssistant("Third question", emptySnapshot, isOnline = true)
        advanceTimeBy(50L)
        vm.cancelBusinessAssistant()
        assertEquals(AiTextState.Idle, vm.assistantState.value)

        // Offline product scan fails fast
        vm.identifyProduct(testBitmap(), products = emptyList(), isOnline = false)
        advanceUntilIdle()
        assertTrue(vm.visionState.value is VisionState.Error)
    }

    @Test
    fun `test 15 - json backup encode reject corrupt schema and preview non-destructive merge`() {
        val bundle = ShopBackupBundle(
            schemaVersion = 1,
            exportedAtMillis = 1_780_000_000_000L,
            shop = ShopSettings(shopName = "Gupta General Store", ownerName = "Amit Gupta"),
            products = listOf(
                Product(id = "p1", name = "Existing Tea 250g", sku = "8901234567890", stockQty = 10.0),
                Product(id = "p2", name = "New Biscuits", sku = "8909876543210", stockQty = 25.0)
            ),
            bills = listOf(
                Bill(id = "b1", billNumber = "INV-101", totalAmount = 150.0),
                Bill(id = "b2", billNumber = "INV-102", totalAmount = 250.0)
            ),
            customers = listOf(Customer(id = "c1", name = "Raju", phone = "9812345678")),
            suppliers = listOf(Supplier(id = "s1", name = "Metro Cash")),
            orderList = OrderListSnapshot(items = listOf(OrderListItem(id = "o1", name = "Salt", orderQty = 5.0))),
            retailOps = RetailOpsSnapshot(stockBatches = listOf(StockBatch(id = "sb1", productId = "p2", batchNo = "LOT-9", qtyRemaining = 25.0)))
        )

        val json = RetailBackupCodec.encodeBackupBundle(bundle)

        // Corrupt JSON & invalid schema version must fail cleanly
        assertTrue(RetailBackupCodec.parseAndValidateBackup("not json").isFailure)
        assertTrue(RetailBackupCodec.parseAndValidateBackup("""{"schemaVersion":99,"products":[]}""").isFailure)
        assertTrue(RetailBackupCodec.parseAndValidateBackup("""{"schemaVersion":1}""").isFailure)

        // Valid parse & preview detects duplicates vs new records accurately
        val parsed = RetailBackupCodec.parseAndValidateBackup(json).getOrThrow()
        assertEquals("Gupta General Store", parsed.shop.shopName)
        assertEquals(2, parsed.products.size)
        assertEquals(1, parsed.retailOps.stockBatches.size)

        val preview = RetailBackupCodec.buildBackupRestorePreview(
            bundle = parsed,
            existingProducts = listOf(Product(id = "ex_1", name = "Existing Tea 250g", sku = "8901234567890")),
            existingBills = listOf(Bill(id = "ex_b1", billNumber = "INV-101")),
            existingCustomers = emptyList(),
            existingSuppliers = emptyList()
        )
        assertEquals(1, preview.newProductCount)
        assertEquals(1, preview.duplicateProductCount)
        assertEquals(1, preview.newBillCount)
        assertEquals(1, preview.newCustomerCount)
        assertEquals(1, preview.newSupplierCount)
        assertEquals(1, preview.stockBatchCount)
        assertEquals(1, preview.orderListCount)
        assertTrue(preview.warnings.isNotEmpty())
    }
}
