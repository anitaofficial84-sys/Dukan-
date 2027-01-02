package com.example.core

import com.example.data.Customer
import com.example.data.Product
import java.security.MessageDigest

enum class SinchanIntentType {
    ADD_STOCK,
    CREDIT_SALE,
    PAID_SALE,
    TODAY_SALES,
    CHECK_STOCK,
    SHOW_KHATA,
    UNKNOWN
}

data class SinchanParsedCommand(
    val rawTranscript: String,
    val cleanedTranscript: String,
    val wakePhraseDetected: Boolean,
    val intent: SinchanIntentType,
    val qty: Double? = null,
    val unit: String = "",
    val unitMismatchWarning: String = "",
    val resolvedProduct: Product? = null,
    val ambiguousProducts: List<Product> = emptyList(),
    val resolvedCustomer: Customer? = null,
    val ambiguousCustomers: List<Customer> = emptyList(),
    val paymentModeHint: String = "CASH", // CASH | UPI | CREDIT
    val validationErrors: List<String> = emptyList(),
    val estimatedTotal: Double = 0.0,
    val commandFingerprint: String = "",
    val bucketTimestampMs: Long = 0L,
    val hasNegativeQty: Boolean = false
) {
    val hasAmbiguity: Boolean
        get() = ambiguousProducts.size > 1 || ambiguousCustomers.size > 1

    val requiresConfirmation: Boolean
        get() = intent in setOf(
            SinchanIntentType.ADD_STOCK,
            SinchanIntentType.CREDIT_SALE,
            SinchanIntentType.PAID_SALE
        )

    val canConfirm: Boolean
        get() = requiresConfirmation && validationErrors.isEmpty() && !hasAmbiguity
}

/**
 * Pure, deterministic offline parser for Sinchan Voice Assistant (Hindi, Hinglish, English).
 * Never fabricates missing products, customers, prices, or quantities.
 * Flags ambiguity and stock/price errors explicitly for shopkeeper confirmation.
 */
object SinchanCommandParser {
    private val WAKE_PREFIXES = listOf(
        "suno sinchan", "hey sinchan", "ok sinchan", "hi sinchan",
        "sinchan", "shinchan", "sinchain", "sunchan", "shinchin",
        "सुनो सिंचन", "अरे सिंचन", "सिंचन", "सिंछन"
    )

    private val DEVANAGARI_DIGITS = mapOf(
        '०' to '0', '१' to '1', '२' to '2', '३' to '3', '४' to '4',
        '५' to '5', '६' to '6', '७' to '7', '८' to '8', '९' to '9'
    )

    private val WORD_NUMBERS = mapOf(
        "ek" to 1.0, "एक" to 1.0, "one" to 1.0, "a" to 1.0,
        "do" to 2.0, "दो" to 2.0, "two" to 2.0,
        "teen" to 3.0, "tin" to 3.0, "तीन" to 3.0, "three" to 3.0,
        "char" to 4.0, "chaar" to 4.0, "चार" to 4.0, "four" to 4.0,
        "paanch" to 5.0, "panch" to 5.0, "पांच" to 5.0, "पाँच" to 5.0, "five" to 5.0,
        "chhe" to 6.0, "che" to 6.0, "छह" to 6.0, "six" to 6.0,
        "saat" to 7.0, "सात" to 7.0, "seven" to 7.0,
        "aath" to 8.0, "आठ" to 8.0, "eight" to 8.0,
        "nau" to 9.0, "नौ" to 9.0, "nine" to 9.0,
        "das" to 10.0, "दस" to 10.0, "ten" to 10.0,
        "bees" to 20.0, "बीस" to 20.0, "twenty" to 20.0,
        "pachas" to 50.0, "पचास" to 50.0, "fifty" to 50.0,
        "aadha" to 0.5, "adha" to 0.5, "आधा" to 0.5, "half" to 0.5,
        "dedh" to 1.5, "डेढ़" to 1.5, "dhai" to 2.5, "ढाई" to 2.5,
        "darjan" to 12.0, "dozen" to 12.0, "दर्जन" to 12.0
    )

    private val UNIT_ALIASES = mapOf(
        "kg" to "kg", "kgs" to "kg", "kilo" to "kg", "किलो" to "kg", "किग्रा" to "kg",
        "g" to "g", "gm" to "g", "gms" to "g", "gram" to "g", "grams" to "g", "ग्राम" to "g",
        "l" to "L", "ltr" to "L", "litre" to "L", "liter" to "L", "लीटर" to "L",
        "ml" to "ml", "मिली" to "ml",
        "pkt" to "pkt", "pkts" to "pkt", "packet" to "pkt", "packets" to "pkt", "pack" to "pkt", "पैकेट" to "pkt",
        "pcs" to "pcs", "pc" to "pcs", "piece" to "pcs", "pieces" to "pcs", "पीस" to "pcs", "nag" to "pcs", "नग" to "pcs",
        "box" to "box", "boxes" to "box", "peti" to "box", "डिब्बा" to "box", "पेटी" to "box",
        "btl" to "btl", "bottle" to "btl", "bottles" to "btl", "बोतल" to "btl",
        "bag" to "bag", "bags" to "bag", "bori" to "bag", "बोरी" to "bag"
    )

    private val STOP_WORDS = setOf(
        "ka", "ki", "ke", "ko", "se", "me", "mein", "par", "ne", "de", "do", "diya", "diye",
        "bech", "becho", "becha", "add", "karo", "kar", "stock", "udhaar", "udhar", "credit",
        "cash", "upi", "paid", "nakad", "bill", "sale", "sell", "sold", "show", "dikhao",
        "batao", "kitna", "kitni", "hai", "baki", "baaki", "khata", "account", "check", "aaj",
        "today", "sales", "total", "bikri", "to", "for", "of", "the", "in", "by", "please",
        "का", "की", "के", "को", "से", "में", "पर", "ने", "दो", "दिया", "बेचो", "बेचा",
        "जोड़ो", "स्टॉक", "उधार", "नकद", "बिल", "दिखाओ", "बताओ", "कितना", "कितनी", "है",
        "बाकी", "खाता", "आज", "बिक्री", "सेल"
    )

    private val NEGATIVE_QTY_REGEX = Regex("(?<!\\d)-\\s*\\d+(?:\\.\\d+)?")
    private val NUMERIC_UNIT_REGEX = Regex(
        """(\d+(?:\.\d+)?)\s*(kg|kgs|kilo|g|gm|gms|gram|grams|l|ltr|litre|liter|ml|pkt|pkts|packet|packets|pack|pcs|pc|piece|pieces|nag|box|boxes|peti|btl|bottle|bottles|bag|bags|bori|किलो|ग्राम|लीटर|पैकेट|पीस|नग|डिब्बा|पेटी|बोतल|बोरी)?""",
        RegexOption.IGNORE_CASE
    )

    fun containsWakePhrase(transcript: String): Boolean {
        val norm = normalizeBasic(transcript)
        return WAKE_PREFIXES.any { norm.startsWith(it) || norm.contains(" $it ") }
    }

    fun stripWakePhrase(raw: String): Pair<String, Boolean> {
        val norm = normalizeBasic(raw)
        for (prefix in WAKE_PREFIXES.sortedByDescending { it.length }) {
            if (norm == prefix) return "" to true
            if (norm.startsWith("$prefix ")) {
                return norm.removePrefix(prefix).trim() to true
            }
        }
        return norm to false
    }

    fun parseCommand(
        rawTranscript: String,
        products: List<Product>,
        customers: List<Customer>,
        nowMillis: Long = System.currentTimeMillis()
    ): SinchanParsedCommand {
        val convertedDigits = normalizeDigits(rawTranscript)
        val (cleaned, woke) = stripWakePhrase(convertedDigits)
        val lowered = cleaned.lowercase().trim()
        val bucketMs = (nowMillis / 10_000L) * 10_000L

        if (lowered.isBlank()) {
            return SinchanParsedCommand(
                rawTranscript = rawTranscript,
                cleanedTranscript = "",
                wakePhraseDetected = woke,
                intent = SinchanIntentType.UNKNOWN,
                validationErrors = listOf("I didn't hear a command. Try: '2 kg sugar udhaar Raju ko'."),
                bucketTimestampMs = bucketMs
            )
        }

        val intent = detectIntent(lowered)
        val paymentHint = when {
            lowered.containsAny("upi", "gpay", "google pay", "phonepe", "paytm", "यूपीआई", "ऑनलाइन") -> "UPI"
            intent == SinchanIntentType.CREDIT_SALE -> "CREDIT"
            else -> "CASH"
        }

        // Extract quantity & unit (check negative sign BEFORE normalizeBasic strips punctuation)
        val hasNegative = NEGATIVE_QTY_REGEX.containsMatchIn(convertedDigits)
        val (qty, unit) = extractQtyAndUnit(lowered)

        // Resolve matching products and customers from live records only
        val productMatches = matchProducts(lowered, products)
        val customerMatches = matchCustomers(lowered, customers)

        val resolvedProduct = if (productMatches.size == 1) productMatches.first() else null
        val resolvedCustomer = if (customerMatches.size == 1) customerMatches.first() else null

        val errors = mutableListOf<String>()
        var unitMismatchWarning = ""
        var estimatedTotal = 0.0

        when (intent) {
            SinchanIntentType.ADD_STOCK -> {
                if (hasNegative || qty == null || qty <= 0.0) {
                    errors.add("Specify a valid positive quantity to add stock.")
                }
                if (productMatches.isEmpty()) {
                    errors.add("Product not found in inventory. Say the exact item name.")
                }
                if (resolvedProduct != null && unit.isNotBlank() && resolvedProduct.unit.isNotBlank() &&
                    !unitsCompatible(unit, resolvedProduct.unit)
                ) {
                    unitMismatchWarning = "Spoken unit '$unit' differs from inventory unit '${resolvedProduct.unit}'."
                }
                if (resolvedProduct != null && qty != null && qty > 0.0) {
                    estimatedTotal = roundTwo(resolvedProduct.purchasePrice * qty)
                }
            }

            SinchanIntentType.CREDIT_SALE, SinchanIntentType.PAID_SALE -> {
                if (hasNegative || qty == null || qty <= 0.0) {
                    errors.add("Specify a valid positive quantity to bill.")
                }
                if (productMatches.isEmpty()) {
                    errors.add("Product not found in inventory.")
                }
                if (intent == SinchanIntentType.CREDIT_SALE && customerMatches.isEmpty()) {
                    errors.add("Select or say an existing customer for a credit (udhaar) sale.")
                }
                if (resolvedProduct != null) {
                    if (unit.isNotBlank() && resolvedProduct.unit.isNotBlank() && !unitsCompatible(unit, resolvedProduct.unit)) {
                        unitMismatchWarning = "Spoken unit '$unit' differs from inventory unit '${resolvedProduct.unit}'."
                    }
                    if (resolvedProduct.sellingPrice <= 0.0) {
                        errors.add("Selling price is missing for ${resolvedProduct.name}.")
                    }
                    if (qty != null && qty > 0.0) {
                        if (resolvedProduct.stockQty < qty - 1e-6) {
                            errors.add(
                                "Insufficient stock for ${resolvedProduct.name}: available ${roundTwo(resolvedProduct.stockQty)} ${resolvedProduct.unit}."
                            )
                        }
                        if (resolvedProduct.sellingPrice > 0.0) {
                            estimatedTotal = roundTwo(resolvedProduct.sellingPrice * qty)
                        }
                    }
                }
            }

            SinchanIntentType.CHECK_STOCK -> {
                if (productMatches.isEmpty()) {
                    errors.add("Which product's stock should I check?")
                }
            }

            SinchanIntentType.SHOW_KHATA -> {
                if (customerMatches.isEmpty()) {
                    errors.add("Which customer's Khata should I show?")
                }
            }

            SinchanIntentType.TODAY_SALES -> Unit

            SinchanIntentType.UNKNOWN -> {
                errors.add("Command not recognized. Try 'aaj ki बिक्री', 'check stock rice', 'add 10 pkt maggi', or '2 kg sugar udhaar Raju ko'.")
            }
        }

        val fp = buildFingerprint(
            intent = intent,
            productId = resolvedProduct?.id.orEmpty(),
            customerId = resolvedCustomer?.id.orEmpty(),
            qty = qty ?: 0.0,
            unit = unit.ifBlank { resolvedProduct?.unit.orEmpty() },
            paymentMode = paymentHint,
            cleanedTranscript = lowered,
            bucketMs = bucketMs
        )

        return SinchanParsedCommand(
            rawTranscript = rawTranscript,
            cleanedTranscript = cleaned,
            wakePhraseDetected = woke,
            intent = intent,
            qty = qty,
            unit = unit.ifBlank { resolvedProduct?.unit.orEmpty() },
            unitMismatchWarning = unitMismatchWarning,
            resolvedProduct = resolvedProduct,
            ambiguousProducts = if (productMatches.size > 1) productMatches else emptyList(),
            resolvedCustomer = resolvedCustomer,
            ambiguousCustomers = if (customerMatches.size > 1) customerMatches else emptyList(),
            paymentModeHint = paymentHint,
            validationErrors = errors,
            estimatedTotal = estimatedTotal,
            commandFingerprint = fp,
            bucketTimestampMs = bucketMs,
            hasNegativeQty = hasNegative
        )
    }

    /**
     * Re-evaluates validation and fingerprint after shopkeeper resolves an ambiguous product/customer.
     */
    fun applySelection(
        parsed: SinchanParsedCommand,
        selectedProduct: Product? = parsed.resolvedProduct,
        selectedCustomer: Customer? = parsed.resolvedCustomer
    ): SinchanParsedCommand {
        val errors = mutableListOf<String>()
        val qty = parsed.qty
        val p = selectedProduct
        val c = selectedCustomer
        var unitWarning = ""
        var estTotal = 0.0

        when (parsed.intent) {
            SinchanIntentType.ADD_STOCK -> {
                if (parsed.hasNegativeQty || qty == null || qty <= 0.0) errors.add("Specify a valid positive quantity.")
                if (p == null) errors.add("Select a product.")
                if (p != null && qty != null && qty > 0.0 && !parsed.hasNegativeQty) {
                    estTotal = roundTwo(p.purchasePrice * qty)
                    if (parsed.unit.isNotBlank() && !unitsCompatible(parsed.unit, p.unit)) {
                        unitWarning = "Spoken unit '${parsed.unit}' differs from '${p.unit}'."
                    }
                }
            }
            SinchanIntentType.CREDIT_SALE, SinchanIntentType.PAID_SALE -> {
                if (parsed.hasNegativeQty || qty == null || qty <= 0.0) errors.add("Specify a valid positive quantity.")
                if (p == null) errors.add("Select a product.")
                if (parsed.intent == SinchanIntentType.CREDIT_SALE && c == null) {
                    errors.add("Select a customer for credit sale.")
                }
                if (p != null) {
                    if (p.sellingPrice <= 0.0) errors.add("Selling price is missing for ${p.name}.")
                    if (qty != null && qty > 0.0 && !parsed.hasNegativeQty) {
                        if (p.stockQty < qty - 1e-6) {
                            errors.add("Insufficient stock for ${p.name}: available ${roundTwo(p.stockQty)} ${p.unit}.")
                        }
                        if (p.sellingPrice > 0.0) estTotal = roundTwo(p.sellingPrice * qty)
                    }
                    if (parsed.unit.isNotBlank() && !unitsCompatible(parsed.unit, p.unit)) {
                        unitWarning = "Spoken unit '${parsed.unit}' differs from '${p.unit}'."
                    }
                }
            }
            SinchanIntentType.CHECK_STOCK -> if (p == null) errors.add("Select a product.")
            SinchanIntentType.SHOW_KHATA -> if (c == null) errors.add("Select a customer.")
            else -> errors.addAll(parsed.validationErrors)
        }

        val fp = buildFingerprint(
            intent = parsed.intent,
            productId = p?.id.orEmpty(),
            customerId = c?.id.orEmpty(),
            qty = qty ?: 0.0,
            unit = p?.unit ?: parsed.unit,
            paymentMode = parsed.paymentModeHint,
            cleanedTranscript = parsed.cleanedTranscript,
            bucketMs = parsed.bucketTimestampMs
        )

        return parsed.copy(
            resolvedProduct = p,
            ambiguousProducts = if (p != null) emptyList() else parsed.ambiguousProducts,
            resolvedCustomer = c,
            ambiguousCustomers = if (c != null) emptyList() else parsed.ambiguousCustomers,
            unit = p?.unit ?: parsed.unit,
            unitMismatchWarning = unitWarning,
            validationErrors = errors,
            estimatedTotal = estTotal,
            commandFingerprint = fp
        )
    }

    private fun detectIntent(text: String): SinchanIntentType {
        if (text.containsAny("aaj ki", "aaj ka", "today sale", "today's sale", "todays sale", "total sale", "bikri", "आज की बिक्री", "आज की सेल", "आज का सेल")) {
            return SinchanIntentType.TODAY_SALES
        }
        if (text.containsAny("khata", "account", "ledger", "balance dikhao", "baaki dikhao", "खाता", "हिसाब")) {
            return SinchanIntentType.SHOW_KHATA
        }
        if (text.containsAny("check stock", "stock check", "stock kitna", "kitna bacha", "kitna stock", "stock batao", "स्टॉक कितना", "कितना बचा", "स्टॉक बताओ")) {
            return SinchanIntentType.CHECK_STOCK
        }
        if (text.containsAny("add stock", "stock add", "stock jodo", "stock badhao", "stock mein daalo", "aaya", "खरीदा", "स्टॉक जोड़ो", "स्टॉक बढ़ाओ", "स्टॉक में डालो", "add ")) {
            return SinchanIntentType.ADD_STOCK
        }
        if (text.containsAny("udhaar", "udhar", "credit", "baaki", "baki", "उधार", "बाकी")) {
            return SinchanIntentType.CREDIT_SALE
        }
        if (text.containsAny("cash", "upi", "paid", "nakad", "bech", "sell", "sold", "bill", "sale", "नकद", "यूपीआई", "बेच", "बिल")) {
            return SinchanIntentType.PAID_SALE
        }
        return SinchanIntentType.UNKNOWN
    }

    private fun extractQtyAndUnit(text: String): Pair<Double?, String> {
        val numericMatch = NUMERIC_UNIT_REGEX.find(text)
        if (numericMatch != null) {
            val rawNum = numericMatch.groupValues[1].toDoubleOrNull()
            val rawUnit = numericMatch.groupValues[2].lowercase()
            val normUnit = UNIT_ALIASES[rawUnit].orEmpty()
            return rawNum to normUnit
        }
        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        for (i in tokens.indices) {
            val tok = tokens[i].trim(',', '.', '!', '?', '₹')
            val wordNum = WORD_NUMBERS[tok]
            if (wordNum != null) {
                val nextTok = tokens.getOrNull(i + 1)?.trim(',', '.', '!', '?')?.lowercase().orEmpty()
                val nextUnit = UNIT_ALIASES[nextTok].orEmpty()
                return wordNum to nextUnit
            }
        }
        return null to ""
    }

    private fun matchProducts(text: String, products: List<Product>): List<Product> {
        val tokens = tokenize(text)
        val exactNameMatches = products.filter { p ->
            val pNorm = normalizeBasic(p.name)
            pNorm.length >= 2 && text.contains(pNorm)
        }
        if (exactNameMatches.isNotEmpty()) {
            // If a longer exact name encompasses a shorter one (e.g. "Tata Salt 1kg" vs "Salt"), prefer specificity
            val maxLen = exactNameMatches.maxOf { normalizeBasic(it.name).length }
            val top = exactNameMatches.filter { normalizeBasic(it.name).length == maxLen }
            return if (top.size == 1 && exactNameMatches.size > 1) {
                exactNameMatches.sortedByDescending { normalizeBasic(it.name).length }
                    .takeIf { it.first().name.length > it[1].name.length + 3 }
                    ?.let { listOf(it.first()) }
                    ?: exactNameMatches.take(5)
            } else {
                exactNameMatches.take(5)
            }
        }

        // Token-based fuzzy lookup (handles Hindi transliteration or partial names like "sugar", "atta", "maggi")
        val scored = products.mapNotNull { p ->
            val pTokens = tokenize("${p.name} ${p.brand} ${p.variant}")
            if (pTokens.isEmpty()) return@mapNotNull null
            val hit = tokens.intersect(pTokens).size
            if (hit == 0) return@mapNotNull null
            val nameTokens = tokenize(p.name)
            val nameHit = tokens.intersect(nameTokens).size
            val score = (hit.toDouble() / pTokens.size.toDouble()) + (nameHit * 0.4)
            p to score
        }.sortedByDescending { it.second }

        if (scored.isEmpty()) return emptyList()
        val bestScore = scored.first().second
        val contenders = scored.filter { it.second >= bestScore - 0.15 && it.second >= 0.45 }.map { it.first }
        return contenders.take(5)
    }

    private fun matchCustomers(text: String, customers: List<Customer>): List<Customer> {
        val exact = customers.filter { c ->
            val cNorm = normalizeBasic(c.name)
            cNorm.length >= 2 && text.contains(cNorm)
        }
        if (exact.isNotEmpty()) return exact.take(5)

        val tokens = tokenize(text)
        val firstWordMatches = customers.filter { c ->
            val cTokens = tokenize(c.name)
            cTokens.any { tok -> tok.length >= 3 && tok in tokens }
        }
        return firstWordMatches.take(5)
    }

    private fun unitsCompatible(spoken: String, inventory: String): Boolean {
        val a = UNIT_ALIASES[spoken.lowercase()] ?: spoken.lowercase()
        val b = UNIT_ALIASES[inventory.lowercase()] ?: inventory.lowercase()
        if (a == b) return true
        // Allow weight-family / volume-family note
        val weight = setOf("kg", "g")
        val volume = setOf("L", "ml")
        if (a in weight && b in weight) return false // explicitly warn so shopkeeper doesn't bill 500kg instead of 500g!
        if (a in volume && b in volume) return false
        return false
    }

    private fun normalizeDigits(raw: String): String =
        buildString(raw.length) {
            for (ch in raw) append(DEVANAGARI_DIGITS[ch] ?: ch)
        }

    private fun normalizeBasic(raw: String): String =
        raw.lowercase()
            .replace(Regex("[^a-z0-9\\u0900-\\u097F\\s.]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun tokenize(raw: String): Set<String> =
        normalizeBasic(raw).split(" ")
            .filter { it.length >= 2 && it !in STOP_WORDS && !it.all { ch -> ch.isDigit() || ch == '.' } }
            .toSet()

    private fun String.containsAny(vararg needles: String): Boolean =
        needles.any { this.contains(it, ignoreCase = true) }

    private fun buildFingerprint(
        intent: SinchanIntentType,
        productId: String,
        customerId: String,
        qty: Double,
        unit: String,
        paymentMode: String,
        cleanedTranscript: String,
        bucketMs: Long
    ): String {
        val raw = "$intent|$productId|$customerId|${roundTwo(qty)}|$unit|$paymentMode|${cleanedTranscript.take(60)}|$bucketMs"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }
}
