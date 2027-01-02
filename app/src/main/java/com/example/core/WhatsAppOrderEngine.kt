package com.example.core

import com.example.data.CartItem
import com.example.data.Product
import com.example.data.ShopSettings
import com.example.data.WhatsAppOrderItem
import com.example.data.WhatsAppOrderRecord
import com.example.data.WhatsAppOrderStatus
import java.util.UUID

/**
 * Pure offline-first engine for WhatsApp Order Management (Wave 3).
 *
 * Uses official Android share-intent / `https://wa.me/` links only — never scrapes WhatsApp
 * or claims automatic message reading. Parses shopkeeper-pasted order text against actual
 * inventory without fabricating products or prices.
 */
object WhatsAppOrderEngine {

    data class ParseResult(
        val matchedItems: List<WhatsAppOrderItem>,
        val unmatchedLines: List<String>,
        val estimatedTotal: Double
    )

    private val leadingQtyRegex = Regex("""^\s*(\d+(?:\.\d+)?)\s*(?:x|X|\*|kg|g|gm|grm|l|ltr|litre|ml|pcs|pc|pkt|pack|box|bag|dozen|dz)?\s+(.+)$""")
    private val trailingQtyRegex = Regex("""^(.+?)\s*[-–:]\s*(\d+(?:\.\d+)?)\s*(?:x|X|kg|g|gm|l|ltr|ml|pcs|pc|pkt|pack|box|bag|dozen|dz)?\s*$""")
    private val bulletPrefixRegex = Regex("""^\s*(?:[-*•]|\d+[.)])\s+""")

    fun sanitizePhoneDigits(raw: String): String =
        raw.filter(Char::isDigit).let { digits ->
            when {
                digits.length == 12 && digits.startsWith("91") -> digits.drop(2)
                digits.length > 10 -> digits.takeLast(10)
                else -> digits
            }
        }

    fun generateOrderNumber(existingOrders: List<WhatsAppOrderRecord>, nowMillis: Long = System.currentTimeMillis()): String {
        val existingNums = existingOrders.map { it.orderNumber.uppercase() }.toSet()
        var seq = existingOrders.size + 1
        while (seq < existingOrders.size + 500) {
            val candidate = "WA-${seq.toString().padStart(3, '0')}"
            if (candidate !in existingNums) return candidate
            seq++
        }
        return "WA-${(nowMillis / 1000L) % 100000}"
    }

    /**
     * Parses pasted WhatsApp message lines strictly against real shop [inventory].
     * Unrecognized lines are placed into [ParseResult.unmatchedLines] and never fabricated.
     */
    fun parseOrderText(rawMessage: String, inventory: List<Product>): ParseResult {
        val matched = mutableListOf<WhatsAppOrderItem>()
        val unmatched = mutableListOf<String>()

        val lines = rawMessage
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }

        for (rawLine in lines) {
            val cleaned = rawLine.replace(bulletPrefixRegex, "").trim()
            if (cleaned.isBlank()) continue

            val (qty, query) = extractQtyAndQuery(cleaned)
            val best = findBestInventoryMatch(query, inventory)
            if (best != null && qty > 0.0) {
                matched += WhatsAppOrderItem(
                    productId = best.id,
                    name = best.name,
                    variant = best.variant,
                    unit = best.unit,
                    qty = roundTwo(qty),
                    unitPrice = roundTwo(best.sellingPrice),
                    matchedFromInventory = true
                )
            } else {
                unmatched += rawLine
            }
        }

        val total = roundTwo(matched.sumOf { it.qty * it.unitPrice })
        return ParseResult(matched, unmatched, total)
    }

    private fun extractQtyAndQuery(line: String): Pair<Double, String> {
        val lead = leadingQtyRegex.matchEntire(line)
        if (lead != null) {
            val q = lead.groupValues[1].toDoubleOrNull()
            val name = lead.groupValues[2].trim()
            if (q != null && q > 0.0 && name.isNotBlank()) return q to name
        }
        val trail = trailingQtyRegex.matchEntire(line)
        if (trail != null) {
            val name = trail.groupValues[1].trim()
            val q = trail.groupValues[2].toDoubleOrNull()
            if (q != null && q > 0.0 && name.isNotBlank()) return q to name
        }
        return 1.0 to line
    }

    private fun findBestInventoryMatch(query: String, inventory: List<Product>): Product? {
        val qNorm = query.lowercase().replace(Regex("""[^a-z0-9\s]"""), " ").trim()
        if (qNorm.length < 2) return null
        val qTokens = qNorm.split(Regex("""\s+""")).filter { it.length >= 2 }.toSet()
        if (qTokens.isEmpty()) return null

        var bestProd: Product? = null
        var bestScore = 0.0

        for (p in inventory) {
            val pName = p.name.lowercase().replace(Regex("""[^a-z0-9\s]"""), " ").trim()
            val pVariant = p.variant.lowercase().replace(Regex("""[^a-z0-9\s]"""), " ").trim()
            val fullText = "$pName $pVariant".trim()
            if (fullText == qNorm || pName == qNorm) {
                return p
            }
            val score = when {
                fullText.contains(qNorm) -> 0.92
                qNorm.contains(pName) && pName.length >= 3 -> 0.85
                else -> {
                    val pTokens = fullText.split(Regex("""\s+""")).filter { it.length >= 2 }.toSet()
                    val overlap = qTokens.intersect(pTokens).size
                    if (overlap == 0) 0.0
                    else overlap.toDouble() / maxOf(qTokens.size, pTokens.size).toDouble()
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestProd = p
            }
        }
        return if (bestScore >= 0.50) bestProd else null
    }

    fun calculateOrderTotal(items: List<WhatsAppOrderItem>): Double =
        roundTwo(items.filter { it.qty > 0.0 && it.unitPrice >= 0.0 }.sumOf { it.qty * it.unitPrice })

    fun buildIdempotencyKey(customerPhone: String, rawMessage: String, items: List<WhatsAppOrderItem>): String {
        val itemSig = items.sortedBy { "${it.productId}|${it.name}" }
            .joinToString(";") { "${it.productId}:${it.qty}:${it.unitPrice}" }
        return IdempotencyKeys.sha256Hex("wa_order|${sanitizePhoneDigits(customerPhone)}|${rawMessage.trim().lowercase()}|$itemSig")
    }

    fun canTransition(from: WhatsAppOrderStatus, to: WhatsAppOrderStatus): Boolean = when (from) {
        WhatsAppOrderStatus.PENDING -> to in setOf(WhatsAppOrderStatus.CONFIRMED, WhatsAppOrderStatus.PACKED, WhatsAppOrderStatus.CANCELLED)
        WhatsAppOrderStatus.CONFIRMED -> to in setOf(WhatsAppOrderStatus.PACKED, WhatsAppOrderStatus.COMPLETED, WhatsAppOrderStatus.CANCELLED)
        WhatsAppOrderStatus.PACKED -> to in setOf(WhatsAppOrderStatus.COMPLETED, WhatsAppOrderStatus.CANCELLED)
        WhatsAppOrderStatus.COMPLETED -> false
        WhatsAppOrderStatus.CANCELLED -> to == WhatsAppOrderStatus.PENDING
    }

    /**
     * Converts matched inventory items in a WhatsApp order to POS [CartItem] entries while
     * respecting live inventory stock. Returns `(cartItems, skippedOutOfStockNames)`.
     */
    fun toPosCartItems(
        order: WhatsAppOrderRecord,
        inventory: List<Product>
    ): Pair<List<CartItem>, List<String>> {
        val byId = inventory.associateBy { it.id }
        val lines = mutableListOf<CartItem>()
        val skipped = mutableListOf<String>()
        for (item in order.items) {
            val prod = byId[item.productId]
            if (prod == null) {
                skipped += "${item.name} (not in inventory)"
                continue
            }
            if (prod.stockQty <= 0.0) {
                skipped += "${prod.name} (out of stock)"
                continue
            }
            val safeQty = item.qty.coerceAtMost(prod.stockQty)
            lines += CartItem(
                product = prod,
                qty = roundTwo(safeQty),
                customSellingPrice = if (prod.sellingPrice > 0.0) null else item.unitPrice.takeIf { it > 0.0 }
            )
            if (safeQty + 0.001 < item.qty) {
                skipped += "${prod.name} (capped to ${formatQty(safeQty)} in stock)"
            }
        }
        return lines to skipped
    }

    fun buildStatusReplyMessage(order: WhatsAppOrderRecord, shop: ShopSettings): String = buildString {
        appendLine("*${shop.shopName}* — Order ${order.orderNumber}")
        val greeting = order.customerName.trim().ifBlank { "Customer" }
        when (order.status) {
            WhatsAppOrderStatus.PENDING -> appendLine("Namaste $greeting, we received your order request and are checking stock:")
            WhatsAppOrderStatus.CONFIRMED -> appendLine("Namaste $greeting, your order is *CONFIRMED*:")
            WhatsAppOrderStatus.PACKED -> appendLine("Namaste $greeting, your order is *PACKED & READY*:")
            WhatsAppOrderStatus.COMPLETED -> appendLine("Namaste $greeting, thank you! Your order is *COMPLETED*${if (order.linkedBillNumber.isNotBlank()) " (Bill ${order.linkedBillNumber})" else ""}:")
            WhatsAppOrderStatus.CANCELLED -> appendLine("Namaste $greeting, your order ${order.orderNumber} has been cancelled.")
        }
        if (order.items.isNotEmpty()) {
            appendLine()
            order.items.forEachIndexed { idx, item ->
                val v = if (item.variant.isNotBlank()) " (${item.variant})" else ""
                val amt = roundTwo(item.qty * item.unitPrice)
                appendLine("${idx + 1}. ${item.name}$v x ${formatQty(item.qty)} = ${formatInr(amt, true)}")
            }
            appendLine()
            appendLine("*Estimated Total:* ${formatInr(calculateOrderTotal(order.items), true)}")
        }
        if (order.unmatchedLines.isNotEmpty() && order.status != WhatsAppOrderStatus.CANCELLED) {
            appendLine("\nItems to confirm availability:")
            order.unmatchedLines.forEach { appendLine("• $it") }
        }
        if (shop.upiId.isNotBlank() && (order.status == WhatsAppOrderStatus.CONFIRMED || order.status == WhatsAppOrderStatus.PACKED)) {
            appendLine("\nPay via UPI: ${shop.upiId}")
            appendLine("(Payment marked paid after shopkeeper confirms receipt.)")
        }
        if (shop.phone.isNotBlank()) appendLine("Call/WhatsApp: ${shop.phone}")
    }
}
