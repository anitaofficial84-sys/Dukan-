package com.example.core

import com.example.data.Bill
import com.example.data.Customer
import com.example.data.LoyaltyEvent
import com.example.data.LoyaltySettings
import kotlin.math.floor

/**
 * Pure, deterministic Loyalty & Rewards calculation engine (Wave 3).
 *
 * Guarantees:
 * - Points are calculated only from actual eligible transaction amounts.
 * - All EARN, REDEEM, and RETURN/EXCHANGE reversal events carry stable idempotency keys.
 * - Refunds/returns reverse earned points and restore redeemed points without dropping below zero.
 * - Redemption caps protect bill totals and always require explicit shopkeeper confirmation.
 */
object LoyaltyEngine {

    enum class Tier(val label: String, val minLifetimeEarned: Int) {
        BRONZE("Bronze", 0),
        SILVER("Silver", 100),
        GOLD("Gold", 300),
        PLATINUM("Platinum", 750)
    }

    data class CustomerLoyaltySummary(
        val customerId: String,
        val currentPoints: Int,
        val lifetimeEarned: Int,
        val lifetimeRedeemed: Int,
        val netReversed: Int,
        val rupeeValue: Double,
        val tier: Tier,
        val nextTier: Tier?,
        val pointsToNextTier: Int,
        val eventCount: Int
    )

    data class RedemptionValidation(
        val isValid: Boolean,
        val maxAllowedPoints: Int,
        val discountRupees: Double,
        val errorMessage: String = ""
    )

    fun sanitizeSettings(raw: LoyaltySettings): LoyaltySettings = raw.copy(
        earnPointsPer100Rs = raw.earnPointsPer100Rs.coerceIn(0, 20),
        minBillAmountForEarn = raw.minBillAmountForEarn.coerceIn(0.0, 100_000.0),
        pointValueInRupees = raw.pointValueInRupees.coerceIn(0.1, 10.0),
        maxRedeemPercentOfBill = raw.maxRedeemPercentOfBill.coerceIn(1, 100)
    )

    /**
     * Calculates loyalty points earned on an eligible bill total (net payable amount after discounts).
     */
    fun calculateEarnedPoints(
        eligibleAmount: Double,
        settings: LoyaltySettings,
        billStatus: String = "PAID"
    ): Int {
        val clean = sanitizeSettings(settings)
        if (!clean.enabled || clean.earnPointsPer100Rs <= 0) return 0
        if (billStatus == "RETURNED" || billStatus == "EXCHANGED") return 0
        if (!eligibleAmount.isFinite() || eligibleAmount < clean.minBillAmountForEarn || eligibleAmount <= 0.0) return 0
        return (floor(eligibleAmount / 100.0).toInt() * clean.earnPointsPer100Rs).coerceAtLeast(0)
    }

    /**
     * Maximum points redeemable on a bill given customer balance and configured cap.
     */
    fun maxRedeemablePointsForBill(
        availablePoints: Int,
        billAmountBeforePoints: Double,
        settings: LoyaltySettings
    ): Int {
        val clean = sanitizeSettings(settings)
        if (!clean.enabled || availablePoints <= 0 || billAmountBeforePoints <= 0.0 || !billAmountBeforePoints.isFinite()) {
            return 0
        }
        val maxRupeeDiscount = billAmountBeforePoints * (clean.maxRedeemPercentOfBill / 100.0)
        val capByBill = floor(maxRupeeDiscount / clean.pointValueInRupees).toInt().coerceAtLeast(0)
        return minOf(availablePoints, capByBill)
    }

    fun validateBillRedemption(
        requestedPoints: Int,
        availablePoints: Int,
        billAmountBeforePoints: Double,
        settings: LoyaltySettings
    ): RedemptionValidation {
        val clean = sanitizeSettings(settings)
        if (requestedPoints <= 0) {
            return RedemptionValidation(true, maxRedeemablePointsForBill(availablePoints, billAmountBeforePoints, clean), 0.0)
        }
        if (!clean.enabled) {
            return RedemptionValidation(false, 0, 0.0, "Loyalty program is currently paused.")
        }
        val maxAllowed = maxRedeemablePointsForBill(availablePoints, billAmountBeforePoints, clean)
        if (requestedPoints > availablePoints) {
            return RedemptionValidation(false, maxAllowed, 0.0, "Customer only has $availablePoints pts available.")
        }
        if (requestedPoints > maxAllowed) {
            return RedemptionValidation(
                false,
                maxAllowed,
                0.0,
                "Max $maxAllowed pts allowed on this bill (${clean.maxRedeemPercentOfBill}% cap)."
            )
        }
        val rupeeOff = roundTwo((requestedPoints * clean.pointValueInRupees).coerceAtMost(billAmountBeforePoints))
        return RedemptionValidation(true, maxAllowed, rupeeOff)
    }

    fun validateStandaloneRedemption(
        requestedPoints: Int,
        availablePoints: Int,
        settings: LoyaltySettings
    ): RedemptionValidation {
        val clean = sanitizeSettings(settings)
        if (!clean.enabled) {
            return RedemptionValidation(false, 0, 0.0, "Loyalty program is currently paused.")
        }
        if (requestedPoints <= 0) {
            return RedemptionValidation(false, availablePoints.coerceAtLeast(0), 0.0, "Enter points greater than zero.")
        }
        if (requestedPoints > availablePoints) {
            return RedemptionValidation(false, availablePoints.coerceAtLeast(0), 0.0, "Only $availablePoints pts available.")
        }
        return RedemptionValidation(
            isValid = true,
            maxAllowedPoints = availablePoints,
            discountRupees = roundTwo(requestedPoints * clean.pointValueInRupees)
        )
    }

    fun buildEarnEventIdempotencyKey(customerId: String, billIdOrNum: String): String =
        IdempotencyKeys.sha256Hex("loyalty_earn|$customerId|${billIdOrNum.trim().lowercase()}")

    fun buildRedeemEventIdempotencyKey(customerId: String, billIdOrNum: String): String =
        IdempotencyKeys.sha256Hex("loyalty_redeem|$customerId|${billIdOrNum.trim().lowercase()}")

    fun buildReturnReversalIdempotencyKey(customerId: String, billIdOrNum: String, kind: String): String =
        IdempotencyKeys.sha256Hex("loyalty_rev|$kind|$customerId|${billIdOrNum.trim().lowercase()}")

    fun buildCheckoutEvents(
        customer: Customer,
        bill: Bill,
        pointsRedeemed: Int,
        settings: LoyaltySettings,
        existingEvents: List<LoyaltyEvent>,
        syncStatus: String = SyncStatus.LOCAL_QUEUED,
        nowMillis: Long = System.currentTimeMillis()
    ): List<LoyaltyEvent> {
        if (customer.id.isBlank()) return emptyList()
        val clean = sanitizeSettings(settings)
        val billRef = bill.id.ifBlank { bill.billNumber }
        val existingKeys = existingEvents.mapNotNull { it.idempotencyKey.takeIf(String::isNotBlank) }.toSet()
        val out = mutableListOf<LoyaltyEvent>()

        val safeRedeemed = pointsRedeemed.coerceIn(0, customer.loyaltyPoints.coerceAtLeast(0))
        if (safeRedeemed > 0) {
            val redeemKey = buildRedeemEventIdempotencyKey(customer.id, billRef)
            if (redeemKey !in existingKeys) {
                val valueRs = roundTwo(safeRedeemed * clean.pointValueInRupees)
                out += LoyaltyEvent(
                    id = IdempotencyKeys.deterministicDocId("loy", redeemKey),
                    customerId = customer.id,
                    customerName = customer.name,
                    pointsDelta = -safeRedeemed,
                    type = "REDEEM",
                    billNumber = bill.billNumber,
                    billId = bill.id,
                    note = "Redeemed $safeRedeemed pts (${formatInr(valueRs, true)} off)",
                    timestampMillis = nowMillis,
                    idempotencyKey = redeemKey,
                    syncStatus = syncStatus
                )
            }
        }

        val earned = calculateEarnedPoints(bill.totalAmount, clean, bill.status)
        if (earned > 0) {
            val earnKey = buildEarnEventIdempotencyKey(customer.id, billRef)
            if (earnKey !in existingKeys) {
                out += LoyaltyEvent(
                    id = IdempotencyKeys.deterministicDocId("loy", earnKey),
                    customerId = customer.id,
                    customerName = customer.name,
                    pointsDelta = earned,
                    type = "EARN",
                    billNumber = bill.billNumber,
                    billId = bill.id,
                    note = "Earned on ${bill.billNumber} (${formatInr(bill.totalAmount, true)})",
                    timestampMillis = nowMillis,
                    idempotencyKey = earnKey,
                    syncStatus = syncStatus
                )
            }
        }
        return out
    }

    /**
     * Computes idempotent reversal events when a bill is returned or exchanged:
     * - Reverses any points previously EARNED on that bill.
     * - Restores any points previously REDEEMED on that bill.
     * Returns `(newEvents, netPointsDeltaForCustomer)`.
     */
    fun buildReversalEventsForReturn(
        customer: Customer,
        bill: Bill,
        existingEvents: List<LoyaltyEvent>,
        exchange: Boolean,
        settings: LoyaltySettings,
        syncStatus: String = SyncStatus.LOCAL_QUEUED,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<List<LoyaltyEvent>, Int> {
        if (customer.id.isBlank()) return emptyList<LoyaltyEvent>() to 0
        val billRef = bill.id.ifBlank { bill.billNumber }
        val existingKeys = existingEvents.mapNotNull { it.idempotencyKey.takeIf(String::isNotBlank) }.toSet()
        val label = if (exchange) "Exchange" else "Return"

        val matchingBillEvents = existingEvents.filter { ev ->
            ev.customerId == customer.id &&
                ((bill.id.isNotBlank() && ev.billId == bill.id) ||
                    (bill.billNumber.isNotBlank() && ev.billNumber.equals(bill.billNumber, ignoreCase = true)))
        }

        val earnedEvent = matchingBillEvents.firstOrNull { it.type == "EARN" && it.pointsDelta > 0 }
        val redeemedEvent = matchingBillEvents.firstOrNull { it.type == "REDEEM" && it.pointsDelta < 0 }

        // Fallback if bill predates billId tagging on LoyaltyEvent: derive conservative earned points
        val earnedToReverse = earnedEvent?.pointsDelta
            ?: if (matchingBillEvents.none { it.type == "REVERSAL_RETURN" }) {
                calculateEarnedPoints(bill.totalAmount, settings, "PAID")
            } else 0
        val redeemedToRestore = if (redeemedEvent != null) -redeemedEvent.pointsDelta else 0

        val out = mutableListOf<LoyaltyEvent>()
        var netDelta = 0

        if (earnedToReverse > 0) {
            val revEarnKey = buildReturnReversalIdempotencyKey(customer.id, billRef, "EARN")
            val alreadyReversed = revEarnKey in existingKeys ||
                matchingBillEvents.any { it.type == "REVERSAL_RETURN" }
            if (!alreadyReversed) {
                out += LoyaltyEvent(
                    id = IdempotencyKeys.deterministicDocId("loy", revEarnKey),
                    customerId = customer.id,
                    customerName = customer.name,
                    pointsDelta = -earnedToReverse,
                    type = "REVERSAL_RETURN",
                    billNumber = bill.billNumber,
                    billId = bill.id,
                    note = "Reversed earned pts for $label ${bill.billNumber}",
                    timestampMillis = nowMillis,
                    idempotencyKey = revEarnKey,
                    reversesEventId = earnedEvent?.id.orEmpty(),
                    syncStatus = syncStatus
                )
                netDelta -= earnedToReverse
            }
        }

        if (redeemedToRestore > 0) {
            val revRedeemKey = buildReturnReversalIdempotencyKey(customer.id, billRef, "REDEEM")
            val alreadyRestored = revRedeemKey in existingKeys ||
                matchingBillEvents.any { it.type == "REVERSAL_REDEEM" }
            if (!alreadyRestored) {
                out += LoyaltyEvent(
                    id = IdempotencyKeys.deterministicDocId("loy", revRedeemKey),
                    customerId = customer.id,
                    customerName = customer.name,
                    pointsDelta = redeemedToRestore,
                    type = "REVERSAL_REDEEM",
                    billNumber = bill.billNumber,
                    billId = bill.id,
                    note = "Restored redeemed pts for $label ${bill.billNumber}",
                    timestampMillis = nowMillis,
                    idempotencyKey = revRedeemKey,
                    reversesEventId = redeemedEvent?.id.orEmpty(),
                    syncStatus = syncStatus
                )
                netDelta += redeemedToRestore
            }
        }

        return out to netDelta
    }

    fun deriveTier(lifetimeEarned: Int): Tier = when {
        lifetimeEarned >= Tier.PLATINUM.minLifetimeEarned -> Tier.PLATINUM
        lifetimeEarned >= Tier.GOLD.minLifetimeEarned -> Tier.GOLD
        lifetimeEarned >= Tier.SILVER.minLifetimeEarned -> Tier.SILVER
        else -> Tier.BRONZE
    }

    fun summarizeCustomer(
        customer: Customer,
        allEvents: List<LoyaltyEvent>,
        settings: LoyaltySettings
    ): CustomerLoyaltySummary {
        val clean = sanitizeSettings(settings)
        val events = allEvents.filter { it.customerId == customer.id }
        val lifetimeEarned = events.filter { it.type == "EARN" && it.pointsDelta > 0 }.sumOf { it.pointsDelta }
        val lifetimeRedeemed = events.filter { it.type == "REDEEM" && it.pointsDelta < 0 }.sumOf { -it.pointsDelta }
        val netReversed = events.filter { it.type == "REVERSAL_RETURN" || it.type == "REVERSAL_REDEEM" }.sumOf { it.pointsDelta }
        val current = customer.loyaltyPoints.coerceAtLeast(0)
        val tier = deriveTier(maxOf(lifetimeEarned, current))
        val nextTier = Tier.entries.firstOrNull { it.minLifetimeEarned > maxOf(lifetimeEarned, current) }
        val ptsToNext = nextTier?.let { (it.minLifetimeEarned - maxOf(lifetimeEarned, current)).coerceAtLeast(0) } ?: 0
        return CustomerLoyaltySummary(
            customerId = customer.id,
            currentPoints = current,
            lifetimeEarned = lifetimeEarned,
            lifetimeRedeemed = lifetimeRedeemed,
            netReversed = netReversed,
            rupeeValue = roundTwo(current * clean.pointValueInRupees),
            tier = tier,
            nextTier = nextTier,
            pointsToNextTier = ptsToNext,
            eventCount = events.size
        )
    }
}
