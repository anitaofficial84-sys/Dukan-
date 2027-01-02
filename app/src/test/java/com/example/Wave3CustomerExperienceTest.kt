package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.BackupRestorePlanner
import com.example.core.DigitalReceiptBuilder
import com.example.core.LoyaltyEngine
import com.example.core.RetailBackupCodec
import com.example.core.SyncStatus
import com.example.core.WhatsAppOrderEngine
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.LoyaltyEvent
import com.example.data.LoyaltySettings
import com.example.data.Product
import com.example.data.RefundRecord
import com.example.data.RetailOpsSnapshot
import com.example.data.RetailOpsStore
import com.example.data.ShopBackupBundle
import com.example.data.ShopSettings
import com.example.data.SplitPaymentRecord
import com.example.data.WhatsAppOrderItem
import com.example.data.WhatsAppOrderRecord
import com.example.data.WhatsAppOrderStatus
import com.example.data.decodeRetailOpsJson
import com.example.ui.components.buildThermalReceiptText
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Wave3CustomerExperienceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    // --- Module 1: Loyalty & Rewards ---

    @Test
    fun loyaltyEngine_earnRulesAndRedemptionCaps_workAccurately() {
        val rules = LoyaltySettings(
            enabled = true,
            earnPointsPer100Rs = 2,
            minBillAmountForEarn = 200.0,
            pointValueInRupees = 1.0,
            maxRedeemPercentOfBill = 25
        )
        assertEquals(0, LoyaltyEngine.calculateEarnedPoints(150.0, rules))
        assertEquals(10, LoyaltyEngine.calculateEarnedPoints(550.0, rules))
        assertEquals(0, LoyaltyEngine.calculateEarnedPoints(550.0, rules, billStatus = "RETURNED"))
        assertEquals(0, LoyaltyEngine.calculateEarnedPoints(550.0, rules.copy(enabled = false)))

        // 25% of ₹400 = ₹100 max redeemable
        val tooHigh = LoyaltyEngine.validateBillRedemption(requestedPoints = 150, availablePoints = 300, billAmountBeforePoints = 400.0, settings = rules)
        assertFalse(tooHigh.isValid)
        assertEquals(100, tooHigh.maxAllowedPoints)

        val valid = LoyaltyEngine.validateBillRedemption(requestedPoints = 80, availablePoints = 300, billAmountBeforePoints = 400.0, settings = rules)
        assertTrue(valid.isValid)
        assertEquals(80.0, valid.discountRupees, 0.001)

        val overBal = LoyaltyEngine.validateStandaloneRedemption(requestedPoints = 50, availablePoints = 30, settings = rules)
        assertFalse(overBal.isValid)
    }

    @Test
    fun loyaltyEngine_checkoutAndReturnReversal_areIdempotent() {
        val customer = Customer(id = "c1", name = "Anita", loyaltyPoints = 40)
        val bill = Bill(id = "b1", billNumber = "INV-101", customerId = "c1", customerName = "Anita", totalAmount = 500.0, status = "PAID")
        val settings = LoyaltySettings(enabled = true, earnPointsPer100Rs = 1, minBillAmountForEarn = 100.0, pointValueInRupees = 1.0, maxRedeemPercentOfBill = 50)

        val checkoutEvents = LoyaltyEngine.buildCheckoutEvents(customer, bill, pointsRedeemed = 20, settings = settings, existingEvents = emptyList(), syncStatus = SyncStatus.LOCAL_QUEUED)
        assertEquals(2, checkoutEvents.size)
        assertEquals(-20, checkoutEvents.first { it.type == "REDEEM" }.pointsDelta)
        assertEquals(5, checkoutEvents.first { it.type == "EARN" }.pointsDelta)

        // Duplicate checkout replay -> 0 new events
        val replayCheckout = LoyaltyEngine.buildCheckoutEvents(customer, bill, pointsRedeemed = 20, settings = settings, existingEvents = checkoutEvents)
        assertTrue(replayCheckout.isEmpty())

        // Return bill -> reverses +5 earned (-5) AND restores 20 redeemed (+20), net delta = +15
        val (revEvents, netDelta) = LoyaltyEngine.buildReversalEventsForReturn(customer, bill, existingEvents = checkoutEvents, exchange = false, settings = settings)
        assertEquals(2, revEvents.size)
        assertEquals(15, netDelta)
        assertEquals(-5, revEvents.first { it.type == "REVERSAL_RETURN" }.pointsDelta)
        assertEquals(20, revEvents.first { it.type == "REVERSAL_REDEEM" }.pointsDelta)

        // Duplicate return reversal -> 0 events, 0 delta
        val (revReplay, replayDelta) = LoyaltyEngine.buildReversalEventsForReturn(customer, bill, existingEvents = checkoutEvents + revEvents, exchange = false, settings = settings)
        assertTrue(revReplay.isEmpty())
        assertEquals(0, replayDelta)
    }

    @Test
    fun loyaltyEngine_tierDerivationAndSummary() {
        val cust = Customer(id = "c2", name = "Vikram", loyaltyPoints = 120)
        val events = listOf(
            LoyaltyEvent(id = "e1", customerId = "c2", pointsDelta = 320, type = "EARN"),
            LoyaltyEvent(id = "e2", customerId = "c2", pointsDelta = -200, type = "REDEEM")
        )
        val summary = LoyaltyEngine.summarizeCustomer(cust, events, LoyaltySettings(pointValueInRupees = 1.5))
        assertEquals(LoyaltyEngine.Tier.GOLD, summary.tier)
        assertEquals(LoyaltyEngine.Tier.PLATINUM, summary.nextTier)
        assertEquals(180.0, summary.rupeeValue, 0.001)
    }

    // --- Module 2: WhatsApp Order Management ---

    @Test
    fun whatsappOrderEngine_parsesAgainstRealInventory_neverFabricatesUnknownItems() {
        val inventory = listOf(
            Product(id = "p1", name = "Tata Salt", variant = "1kg", unit = "pkt", sellingPrice = 28.0, stockQty = 5.0),
            Product(id = "p2", name = "Fortune Oil", variant = "1L", unit = "pouch", sellingPrice = 145.0, stockQty = 0.0),
            Product(id = "p3", name = "Sugar", variant = "Loose", unit = "kg", sellingPrice = 44.0, stockQty = 20.0)
        )
        val raw = """
            2 Tata Salt
            - Sugar - 3 kg
            1 Fortune Oil
            1 Mystery Imported Saffron
        """.trimIndent()

        val parsed = WhatsAppOrderEngine.parseOrderText(raw, inventory)
        assertEquals(3, parsed.matchedItems.size)
        assertEquals(1, parsed.unmatchedLines.size)
        assertTrue(parsed.unmatchedLines.first().contains("Mystery Imported Saffron"))
        assertEquals(2 * 28.0 + 3 * 44.0 + 1 * 145.0, parsed.estimatedTotal, 0.01)

        val order = WhatsAppOrderRecord(
            id = "wa1",
            orderNumber = "WA-001",
            customerName = "Ramesh",
            customerPhone = WhatsAppOrderEngine.sanitizePhoneDigits("+91 98765-43210"),
            rawMessage = raw,
            items = listOf(
                WhatsAppOrderItem("p1", "Tata Salt", "1kg", "pkt", 8.0, 28.0, true), // over stock (5)
                WhatsAppOrderItem("p2", "Fortune Oil", "1L", "pouch", 1.0, 145.0, true) // out of stock (0)
            ),
            status = WhatsAppOrderStatus.CONFIRMED
        )
        assertEquals("9876543210", order.customerPhone)

        val (cartItems, skipped) = WhatsAppOrderEngine.toPosCartItems(order, inventory)
        assertEquals(1, cartItems.size)
        assertEquals(5.0, cartItems.first().qty, 0.001) // capped to live stock
        assertEquals(2, skipped.size) // 1 capped warning + 1 out-of-stock skip

        val reply = WhatsAppOrderEngine.buildStatusReplyMessage(order, ShopSettings(shopName = "Shree Kirana", upiId = "shree@upi"))
        assertTrue(reply.contains("CONFIRMED"))
        assertTrue(reply.contains("after shopkeeper confirms receipt"))
    }

    @Test
    fun whatsappOrderEngine_lifecycleAndDuplicateKey() {
        assertTrue(WhatsAppOrderEngine.canTransition(WhatsAppOrderStatus.PENDING, WhatsAppOrderStatus.CONFIRMED))
        assertTrue(WhatsAppOrderEngine.canTransition(WhatsAppOrderStatus.CONFIRMED, WhatsAppOrderStatus.PACKED))
        assertTrue(WhatsAppOrderEngine.canTransition(WhatsAppOrderStatus.PACKED, WhatsAppOrderStatus.COMPLETED))
        assertFalse(WhatsAppOrderEngine.canTransition(WhatsAppOrderStatus.COMPLETED, WhatsAppOrderStatus.PENDING))

        val items = listOf(WhatsAppOrderItem("p1", "Salt", qty = 2.0, unitPrice = 28.0))
        val k1 = WhatsAppOrderEngine.buildIdempotencyKey("+91 98765 43210", "2 Salt", items)
        val k2 = WhatsAppOrderEngine.buildIdempotencyKey("9876543210", "  2 salt  ", items)
        assertEquals(k1, k2)
    }

    // --- Module 3: Digital Customer Receipt ---

    @Test
    fun digitalReceipt_reflectsActualTotalsSplitPaymentAndNeverClaimsBankVerified() {
        val shop = ShopSettings(shopName = "Apna Dukan", phone = "9999988888", gstNumber = "07AAAAA0000A1Z5", upiId = "apna@upi")
        val bill = Bill(
            id = "b99",
            billNumber = "INV-99",
            customerId = "c1",
            customerName = "Sunita",
            subtotal = 500.0,
            discount = 50.0,
            taxAmount = 22.5,
            totalAmount = 472.5,
            paidAmount = 300.0,
            dueAmount = 172.5,
            paymentMode = "PARTIAL",
            status = "PARTIAL",
            itemsSummary = listOf("p1|Atta|2|250.0|200.0|5.0")
        )
        val split = SplitPaymentRecord(
            billId = "b99", billNumber = "INV-99", customerId = "c1",
            cashAmount = 100.0, upiAmount = 200.0, creditAmount = 172.5,
            couponCode = "SAVE20", couponDiscount = 20.0, pointsRedeemed = 10,
            paymentReference = "UTR12345"
        )
        val loyalty = listOf(
            LoyaltyEvent(id = "le1", billId = "b99", type = "EARN", pointsDelta = 4),
            LoyaltyEvent(id = "le2", billId = "b99", type = "REDEEM", pointsDelta = -10)
        )

        val offlineModel = DigitalReceiptBuilder.buildModel(bill, shop, split, null, loyalty, isSyncPending = true)
        assertFalse(offlineModel.bankVerified)
        assertTrue(offlineModel.verificationLabel.contains("Not bank-verified"))
        assertTrue(offlineModel.verificationLabel.contains("Sync pending"))
        assertEquals(100.0, offlineModel.cashPaid, 0.001)
        assertEquals(200.0, offlineModel.upiPaid, 0.001)
        assertEquals(172.5, offlineModel.outstandingBalance, 0.001)
        assertEquals(4, offlineModel.pointsEarned)
        assertEquals(10, offlineModel.pointsRedeemed)

        val waText = DigitalReceiptBuilder.buildWhatsAppReceiptText(offlineModel)
        assertTrue(waText.contains("SAVE20"))
        assertTrue(waText.contains("Not bank-verified"))
        assertTrue(waText.contains("UTR12345"))

        val thermal = buildThermalReceiptText(bill, shop, split, RefundRecord(refundAmount = 0.0), loyalty, isSyncPending = true)
        assertTrue(thermal.contains("Not bank-verified"))
        assertTrue(thermal.contains("Pts Earned: +4 pts"))

        // Verify safe filename sanitization prevents path traversal
        val safePdfName = DigitalReceiptBuilder.sanitizeReceiptFileName("../INV/99", "pdf", epochSeconds = 12345L)
        assertFalse(safePdfName.contains("/"))
        assertFalse(safePdfName.contains(".."))
        assertEquals("receipt____INV_99_12345.pdf", safePdfName)

        // Verify returned/refunded receipt model accurately reflects refund & udhaar reversal
        val returnedModel = DigitalReceiptBuilder.buildModel(
            bill = bill.copy(status = "RETURNED", dueAmount = 0.0),
            shop = shop,
            splitPayment = split,
            refundRecord = RefundRecord(billId = "b99", billNumber = "INV-99", refundAmount = 300.0, udhaarReduced = 172.5),
            billLoyaltyEvents = loyalty
        )
        assertEquals(300.0, returnedModel.refundAmount, 0.001)
        assertEquals(172.5, returnedModel.udhaarReversed, 0.001)
        assertFalse(returnedModel.bankVerified)
        assertTrue(returnedModel.verificationLabel.contains("Not bank-verified"))

        // Verify offline PNG image generation under FileProvider path
        val pngFile = DigitalReceiptBuilder.generatePngFile(context, offlineModel).getOrThrow()
        assertTrue(pngFile.exists() && pngFile.length() > 0L)
        assertTrue(pngFile.canonicalPath.startsWith(File(context.filesDir, "dukan_media/receipts").canonicalPath))
        pngFile.delete()
    }

    // --- Persistence & Wave 2 Backup/Restore Compatibility ---

    @Test
    fun storeRoundtrip_legacyUpgrade_andWave2BackupRemapping() {
        // 1. Legacy RetailOps JSON (missing loyaltySettings, whatsappOrders, and new LoyaltyEvent fields)
        val legacyJson = JSONObject("""{"loyaltyEvents":[{"id":"old_l1","customerId":"old_c","pointsDelta":5,"type":"EARN","billNumber":"INV-1","note":"old","timestampMillis":1700000000000}]}""")
        val decodedLegacy = decodeRetailOpsJson(legacyJson)
        assertEquals(1, decodedLegacy.loyaltyEvents.size)
        assertTrue(decodedLegacy.loyaltySettings.enabled)
        assertTrue(decodedLegacy.whatsappOrders.isEmpty())
        assertEquals("SYNCED", decodedLegacy.loyaltyEvents.first().syncStatus)

        // 2. Full store save/load roundtrip
        val store = RetailOpsStore(context, "wave3_test_user")
        val snap = RetailOpsSnapshot(
            loyaltySettings = LoyaltySettings(enabled = true, earnPointsPer100Rs = 3, minBillAmountForEarn = 250.0, pointValueInRupees = 0.5, maxRedeemPercentOfBill = 40),
            loyaltyEvents = listOf(
                LoyaltyEvent(id = "l1", customerId = "old_c", customerName = "Raju", pointsDelta = 15, type = "EARN", billNumber = "INV-10", billId = "old_b", idempotencyKey = "idem_l1", syncStatus = SyncStatus.LOCAL_QUEUED)
            ),
            whatsappOrders = listOf(
                WhatsAppOrderRecord(
                    id = "wa_old", orderNumber = "WA-001", customerId = "old_c", customerName = "Raju",
                    customerPhone = "9876543210", items = listOf(WhatsAppOrderItem("old_p", "Salt", qty = 2.0, unitPrice = 28.0)),
                    linkedBillId = "old_b", idempotencyKey = "idem_wa1"
                )
            )
        )
        store.save(snap)
        val reloaded = store.load()
        assertEquals(3, reloaded.loyaltySettings.earnPointsPer100Rs)
        assertEquals("old_b", reloaded.loyaltyEvents.first().billId)
        assertEquals(SyncStatus.LOCAL_QUEUED, reloaded.loyaltyEvents.first().syncStatus)
        assertEquals(1, reloaded.whatsappOrders.size)

        // 3. Wave 2 backup encode/decode/preview + ID remapping
        val bundle = ShopBackupBundle(schemaVersion = 2, shop = ShopSettings(shopName = "Wave3 Mart"), retailOps = reloaded)
        val encoded = RetailBackupCodec.encodeBackupBundle(bundle)
        val parsed = RetailBackupCodec.parseAndValidateBackup(encoded).getOrThrow()
        val preview = RetailBackupCodec.buildBackupRestorePreview(parsed, emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(1, preview.loyaltyEventCount)
        assertEquals(1, preview.whatsappOrderCount)
        assertEquals(1, preview.pendingSyncRecordCount)

        val mergeOutcome = BackupRestorePlanner.remapAndMergeRetailOps(
            current = RetailOpsSnapshot(),
            incoming = parsed.retailOps,
            productIdMap = mapOf("old_p" to "new_p"),
            customerIdMap = mapOf("old_c" to "new_c"),
            supplierIdMap = emptyMap(),
            billIdMap = mapOf("old_b" to "new_b"),
            ledgerIdMap = emptyMap(),
            poIdMap = emptyMap()
        )
        assertEquals("new_c", mergeOutcome.merged.loyaltyEvents.first().customerId)
        assertEquals("new_b", mergeOutcome.merged.loyaltyEvents.first().billId)
        assertEquals(SyncStatus.LOCAL_QUEUED, mergeOutcome.merged.loyaltyEvents.first().syncStatus)
        assertEquals(1, mergeOutcome.pendingSyncPreservedCount)
        assertEquals("new_c", mergeOutcome.merged.whatsappOrders.first().customerId)
        assertEquals("new_b", mergeOutcome.merged.whatsappOrders.first().linkedBillId)
        assertEquals("new_p", mergeOutcome.merged.whatsappOrders.first().items.first().productId)
        assertEquals(3, mergeOutcome.merged.loyaltySettings.earnPointsPer100Rs)

        // Re-running merge is idempotent (0 duplicates)
        val replayMerge = BackupRestorePlanner.remapAndMergeRetailOps(
            current = mergeOutcome.merged,
            incoming = parsed.retailOps,
            productIdMap = mapOf("old_p" to "new_p"),
            customerIdMap = mapOf("old_c" to "new_c"),
            supplierIdMap = emptyMap(),
            billIdMap = mapOf("old_b" to "new_b"),
            ledgerIdMap = emptyMap(),
            poIdMap = emptyMap()
        )
        assertEquals(1, replayMerge.merged.loyaltyEvents.size)
        assertEquals(1, replayMerge.merged.whatsappOrders.size)
    }
}
