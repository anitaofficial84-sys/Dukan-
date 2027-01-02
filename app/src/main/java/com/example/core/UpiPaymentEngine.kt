package com.example.core

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.Bill
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

const val GOOGLE_PAY_CONSUMER_PKG = "com.google.android.apps.nbu.paisa.user"
const val GOOGLE_PAY_MERCHANT_PKG = "com.google.android.apps.nbu.paisa.merchant"
val VERIFIED_GOOGLE_PAY_PACKAGES: Set<String> = setOf(
    GOOGLE_PAY_CONSUMER_PKG,
    GOOGLE_PAY_MERCHANT_PKG
)

data class UpiValidationResult(
    val isValid: Boolean,
    val errorMessage: String = ""
)

data class ParsedUpiNotification(
    val amount: Double,
    val senderName: String,
    val sourcePackage: String,
    val sourceLabel: String,
    val notificationId: Int,
    val notificationKey: String,
    val notificationTag: String,
    val postTimeMillis: Long,
    val fingerprint: String
)

enum class BillMatchType {
    SINGLE_EXACT,
    MULTIPLE_EXACT,
    UNMATCHED
}

data class BillMatchResult(
    val matchType: BillMatchType,
    val exactCandidates: List<Bill>,
    val allPendingBills: List<Bill>,
    val hasPartialCandidates: Boolean
)

object UpiPaymentEngine {

    private val VPA_REGEX = Regex("^[a-zA-Z0-9._-]{2,256}@[a-zA-Z][a-zA-Z0-9.-]{1,63}$")

    // Strictly reject outgoing, failed, pending, promotional, OTP, and security alert texts.
    private val REJECT_TERMS = listOf(
        "you paid",
        "paid to",
        "you sent",
        "sent to",
        "debited",
        "transferred to",
        "requested money",
        "payment request",
        "collect request",
        "autopay",
        "mandate",
        "declined",
        "failed",
        "unsuccessful",
        "pending",
        "otp",
        "one time password",
        "verification code",
        "mpin",
        "upi pin",
        "cvv",
        "scratch card",
        "cashback",
        "reward",
        "you won",
        "win ₹",
        "offer",
        "coupon",
        "refer and earn",
        "invite friends",
        "unlock",
        "bill reminder",
        "due soon",
        "recharge"
    )

    // Narrowly defined incoming payment confirmation markers.
    private val INCOMING_MARKERS = listOf(
        "paid you",
        "sent you",
        "received",
        "credited",
        "money received",
        "payment received"
    )

    // Matches INR currency tokens like ₹1,250.50, Rs. 500, Rs 250.00, INR 1000
    private val AMOUNT_TOKEN_REGEX = Regex(
        """(?<![A-Za-z0-9])(?:₹|Rs\.?|INR)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)(?![0-9.])""",
        RegexOption.IGNORE_CASE
    )

    private val SENDER_PAID_YOU_REGEX = Regex(
        """^([A-Za-z][A-Za-z0-9 .&'_-]{1,50}?)\s+(?:paid|sent)\s+you\b""",
        RegexOption.IGNORE_CASE
    )

    private val SENDER_FROM_REGEX = Regex(
        """\bfrom\s+([A-Za-z][A-Za-z0-9 .&'_-]{1,50}?)(?:\s+(?:via|on|using|to|ref|upi|utr|in|at)\b|[.,!|]|$)""",
        RegexOption.IGNORE_CASE
    )

    fun validateUpiId(raw: String): UpiValidationResult {
        val clean = raw.trim()
        if (clean.isEmpty()) {
            return UpiValidationResult(false, "Enter a Merchant UPI ID (for example: shop@okaxis).")
        }
        if (clean.contains(' ')) {
            return UpiValidationResult(false, "UPI ID cannot contain spaces.")
        }
        if (clean.count { it == '@' } != 1) {
            return UpiValidationResult(false, "UPI ID must contain exactly one '@' symbol.")
        }
        if (clean.startsWith('.') || clean.startsWith('-') || clean.contains("..")) {
            return UpiValidationResult(false, "UPI ID format looks invalid.")
        }
        if (!VPA_REGEX.matches(clean)) {
            return UpiValidationResult(false, "Use valid VPA format like merchant@okhdfcbank.")
        }
        return UpiValidationResult(true)
    }

    /**
     * Generates a standards-compliant, URL-encoded dynamic UPI payment URI:
     * upi://pay?pa={UPI_ID}&pn={SHOP_NAME}&am={BILL_AMOUNT}&cu=INR&tn={BILL_NUMBER}
     */
    fun buildUpiPaymentUri(
        upiId: String,
        payeeName: String,
        amount: Double,
        billNumber: String
    ): Result<String> {
        val cleanUpi = upiId.trim()
        val vpaCheck = validateUpiId(cleanUpi)
        if (!vpaCheck.isValid) {
            return Result.failure(IllegalArgumentException(vpaCheck.errorMessage))
        }
        if (!amount.isFinite() || amount <= 0.009) {
            return Result.failure(IllegalArgumentException("Bill amount must be greater than ₹0."))
        }
        if (amount > 100_000.0) {
            return Result.failure(IllegalArgumentException("Single UPI QR amount exceeds ₹1,00,000 limit."))
        }
        val cleanPayee = payeeName.trim().ifBlank { "Dukan Store" }.take(60)
        val cleanNote = billNumber.trim().ifBlank { "Bill Payment" }.take(60)
        val formattedAmt = String.format(Locale.US, "%.2f", roundTwo(amount))

        val encodedPa = urlEncodeRfc3986(cleanUpi)
        val encodedPn = urlEncodeRfc3986(cleanPayee)
        val encodedTn = urlEncodeRfc3986(cleanNote)

        return Result.success(
            "upi://pay?pa=$encodedPa&pn=$encodedPn&am=$formattedAmt&cu=INR&tn=$encodedTn"
        )
    }

    fun isValidUpiUri(uri: String): Boolean {
        if (!uri.startsWith("upi://pay?")) return false
        val hasPa = uri.contains("pa=")
        val hasCu = uri.contains("cu=INR")
        val hasAm = uri.contains("am=")
        val amtStr = Regex("""[?&]am=([0-9]+(?:\.[0-9]{1,2})?)""").find(uri)?.groupValues?.get(1)
        val amt = amtStr?.toDoubleOrNull() ?: return false
        return hasPa && hasCu && hasAm && amt > 0.0
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
        if (!isValidUpiUri(content)) return null
        val safeSize = sizePx.coerceIn(200, 1024)
        return runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 2,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, safeSize, safeSize, hints)
            val pixels = IntArray(safeSize * safeSize)
            for (y in 0 until safeSize) {
                val offset = y * safeSize
                for (x in 0 until safeSize) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(pixels, safeSize, safeSize, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    /**
     * Parses a notification ONLY from a verified Google Pay package and ONLY if it matches
     * a narrowly defined incoming-payment format. Returns null for everything else.
     * Does NOT retain raw notification text.
     */
    fun parseGooglePayNotification(
        packageName: String,
        title: String?,
        text: String?,
        bigText: String? = null,
        subText: String? = null,
        postTimeMillis: Long,
        notificationId: Int,
        notificationKey: String = "",
        notificationTag: String = "",
        isGroupSummary: Boolean = false
    ): ParsedUpiNotification? {
        if (packageName !in VERIFIED_GOOGLE_PAY_PACKAGES) return null
        if (isGroupSummary) return null

        val parts = listOfNotNull(title, bigText?.takeIf { it.isNotBlank() } ?: text, subText)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null

        val combined = parts.joinToString(" ").replace(Regex("\\s+"), " ")
        val lower = combined.lowercase(Locale.ROOT)

        // Reject outgoing, failed, promotional, OTP, and unrelated messages first
        if (REJECT_TERMS.any { lower.contains(it) }) return null

        // Require an explicit incoming-payment phrase
        if (INCOMING_MARKERS.none { lower.contains(it) }) return null

        // Check for malformed currency tokens like "₹12.34.56" or "₹1,2"
        val malformed = Regex("""(?:₹|Rs\.?|INR)\s*[0-9,.]*[0-9]+\.[0-9]+\.[0-9]+""", RegexOption.IGNORE_CASE)
        if (malformed.containsMatchIn(combined)) return null

        val amountMatches = AMOUNT_TOKEN_REGEX.findAll(combined).toList()
        if (amountMatches.isEmpty()) return null

        val parsedAmounts = amountMatches.mapNotNull { m ->
            parseSafeInrAmount(m.groupValues[1])
        }.distinct()

        // Reject ambiguous notifications containing multiple distinct monetary amounts
        if (parsedAmounts.size != 1) return null
        val amount = parsedAmounts.first()
        if (amount <= 0.009 || amount > 1_000_000.0) return null

        val sender = extractSenderName(title?.trim().orEmpty(), combined)
        val sourceLabel = if (packageName == GOOGLE_PAY_MERCHANT_PKG) {
            "Google Pay Business notification"
        } else {
            "Google Pay notification"
        }
        val fp = buildNotificationFingerprint(
            packageName = packageName,
            notificationKey = notificationKey,
            notificationTag = notificationTag,
            notificationId = notificationId,
            amount = amount,
            senderName = sender,
            postTimeMillis = postTimeMillis
        )

        return ParsedUpiNotification(
            amount = amount,
            senderName = sender,
            sourcePackage = packageName,
            sourceLabel = sourceLabel,
            notificationId = notificationId,
            notificationKey = notificationKey.take(120),
            notificationTag = notificationTag.take(80),
            postTimeMillis = postTimeMillis,
            fingerprint = fp
        )
    }

    fun toDetectedPayment(
        parsed: ParsedUpiNotification,
        matchResult: BillMatchResult
    ): DetectedUpiPayment {
        val status = when (matchResult.matchType) {
            BillMatchType.SINGLE_EXACT, BillMatchType.MULTIPLE_EXACT -> DetectedPaymentStatus.PENDING_REVIEW
            BillMatchType.UNMATCHED -> DetectedPaymentStatus.UNMATCHED
        }
        val singleMatch = if (matchResult.matchType == BillMatchType.SINGLE_EXACT) {
            matchResult.exactCandidates.firstOrNull()
        } else null
        return DetectedUpiPayment(
            fingerprint = parsed.fingerprint,
            amount = parsed.amount,
            senderName = parsed.senderName,
            sourcePackage = parsed.sourcePackage,
            sourceLabel = parsed.sourceLabel,
            notificationId = parsed.notificationId,
            notificationKey = parsed.notificationKey,
            notificationTag = parsed.notificationTag,
            postTimeMillis = parsed.postTimeMillis,
            status = status,
            matchedBillId = singleMatch?.id.orEmpty(),
            matchedBillNumber = singleMatch?.billNumber.orEmpty(),
            matchedCustomerId = singleMatch?.customerId.orEmpty(),
            allocatedAmount = if (singleMatch != null) parsed.amount else 0.0
        )
    }

    fun matchPendingBills(amount: Double, bills: List<Bill>): BillMatchResult {
        val pending = bills
            .filter { it.status != "RETURNED" && it.status != "EXCHANGED" && it.dueAmount > 0.01 }
            .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }

        val exact = pending.filter { abs(it.dueAmount - amount) <= 0.01 }
        val matchType = when {
            exact.size == 1 -> BillMatchType.SINGLE_EXACT
            exact.size > 1 -> BillMatchType.MULTIPLE_EXACT
            else -> BillMatchType.UNMATCHED
        }
        val hasPartial = pending.any { it.dueAmount > amount + 0.01 }
        return BillMatchResult(
            matchType = matchType,
            exactCandidates = exact,
            allPendingBills = pending,
            hasPartialCandidates = hasPartial
        )
    }

    fun buildNotificationFingerprint(
        packageName: String,
        notificationKey: String,
        notificationTag: String,
        notificationId: Int,
        amount: Double,
        senderName: String,
        postTimeMillis: Long
    ): String {
        val amtFixed = String.format(Locale.US, "%.2f", roundTwo(amount))
        val normSender = senderName.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        // 60-second bucket prevents duplicate notification update ticks from creating a new event
        val timeBucket = if (postTimeMillis > 0L) postTimeMillis / 60_000L else 0L
        val raw = "$packageName|${notificationKey.trim()}|${notificationTag.trim()}|$notificationId|$amtFixed|$normSender|$timeBucket"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun parseSafeInrAmount(rawNumber: String): Double? {
        val trimmed = rawNumber.trim()
        if (trimmed.isEmpty()) return null
        // Validate Indian/International comma grouping when commas are present
        if (trimmed.contains(',')) {
            val intPart = trimmed.substringBefore('.')
            val validIndian = Regex("""^\d{1,2}(,\d{2})*,\d{3}$""").matches(intPart)
            val validIntl = Regex("""^\d{1,3}(,\d{3})+$""").matches(intPart)
            if (!validIndian && !validIntl) return null
        }
        val parsed = trimmed.replace(",", "").toDoubleOrNull() ?: return null
        if (!parsed.isFinite() || parsed <= 0.0) return null
        return roundTwo(parsed)
    }

    private fun extractSenderName(title: String, combined: String): String {
        val candidate = SENDER_PAID_YOU_REGEX.find(title)?.groupValues?.get(1)
            ?: SENDER_PAID_YOU_REGEX.find(combined)?.groupValues?.get(1)
            ?: SENDER_FROM_REGEX.find(combined)?.groupValues?.get(1)
            ?: ""
        val clean = candidate.trim().trimEnd('.', ',', '-', ':')
        val lower = clean.lowercase(Locale.ROOT)
        return when {
            clean.length < 2 -> ""
            lower in setOf("google pay", "gpay", "payment", "money", "you", "received", "upi") -> ""
            lower.contains("received") || lower.contains("credited") || lower.contains("payment") -> ""
            else -> clean.take(50)
        }
    }

    private fun urlEncodeRfc3986(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
}
