package com.example.core

import com.example.data.Customer
import com.example.data.Product
import com.example.data.Supplier
import java.util.Locale

/**
 * Component 2 of the Sinchan Business Brain: SinchanIntentParser.
 * Parses natural-language Hindi (Devanagari), Hinglish, and English business questions.
 * Detects date ranges, matches real products/customers/suppliers, and triggers ONE short
 * clarifying prompt when a query is ambiguous instead of guessing.
 */
object SinchanIntentParser {

    private val DEVANAGARI_REGEX = Regex("[\\u0900-\\u097F]")

    private val HINGLISH_MARKERS = listOf(
        "aaj", "kal", "meri", "mera", "mere", "kitni", "kitna", "kitne", "hua", "hui", "huye",
        "kaun", "kaunse", "kaisa", "kaisi", "kya", "batao", "dikhao", "karna", "karni", "karne",
        "karo", "nahi", "bik", "raha", "rahe", "badhi", "kam", "jyada", "zyada", "mahine",
        "hafte", "paisa", "udhaar", "udhar", "baaki", "baki", "dukan", "dookan", "mujhe", "sabse",
        "badi", "samasya", "paiso", "wale", "hone", "kis", "kisko", "jod", "jodo"
    )

    private val QTY_REGEX = Regex("""(\d+(?:\.\d+)?)""")

    fun detectLanguage(raw: String): BiLanguage {
        if (DEVANAGARI_REGEX.containsMatchIn(raw)) return BiLanguage.HINDI
        val tokens = raw.lowercase(Locale.US).split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        if (tokens.any { it in HINGLISH_MARKERS }) return BiLanguage.HINGLISH
        // Default per user preference: Hinglish when short/neutral, English when clearly English phrase
        val englishSignals = setOf(
            "what", "how", "which", "show", "much", "many", "today", "yesterday", "week",
            "month", "profit", "margin", "sales", "collection", "pending", "supplier",
            "customer", "expired", "expiring", "reorder", "compare", "biggest", "problem",
            "should", "expense", "expenses", "status", "loyalty", "best", "selling",
            "product", "products", "need", "restock", "restocking", "dead", "low", "shop",
            "summary", "report", "is", "are", "my"
        )
        return if (tokens.count { it in englishSignals } >= 2) {
            BiLanguage.ENGLISH
        } else {
            BiLanguage.HINGLISH
        }
    }

    fun parse(
        rawQuery: String,
        products: List<Product>,
        customers: List<Customer>,
        suppliers: List<Supplier>,
        fallbackRange: BiDateRange = BiDateRange.TODAY
    ): SinchanBiParsedQuery {
        val cleaned = rawQuery.trim()
        val norm = cleaned.lowercase(Locale.US)
        val lang = detectLanguage(cleaned)
        val (dateRange, explicitRange) = detectDateRange(norm, fallbackRange)

        // Match entities strictly from real local catalogs (no fabricated entities)
        val matchedProducts = matchProducts(norm, products)
        val matchedCustomers = matchCustomers(norm, customers)
        val matchedSuppliers = matchSuppliers(norm, suppliers)

        val singleProd = matchedProducts.singleOrNull()
        val singleCust = matchedCustomers.singleOrNull()
        val singleSup = matchedSuppliers.singleOrNull()

        // Explicit check for ambiguous multi-match entity lookups
        val asksEntity = hasAny(
            norm,
            "stock", "स्टॉक", "udhaar", "udhar", "उधार", "due", "khata", "खाता", "supplier", "सप्लायर",
            "price", "rate", "भाव", "bill", "बिल", "payment", "पेमेंट", "add", "जोड़", "jodo", "bikri", "margin"
        )
        if (asksEntity && matchedProducts.size > 1 && hasAny(norm, "stock", "स्टॉक", "price", "rate", "margin", "add", "जोड़", "jodo", "product")) {
            return clarify(
                rawQuery, norm, lang, dateRange, explicitRange,
                ambiguousProducts = matchedProducts,
                prompt = when (lang) {
                    BiLanguage.HINDI -> "कई मिलते-जुलते प्रोडक्ट मिले। आप किस प्रोडक्ट की बात कर रहे हैं?"
                    BiLanguage.ENGLISH -> "Multiple matching products found. Which product do you mean?"
                    BiLanguage.HINGLISH -> "Kai milte-julte products mile. Aap kis product ki baat kar rahe hain?"
                },
                candidates = matchedProducts.take(4).map {
                    BiQueryCandidate(it.name, "Check stock ${it.name}", "PRODUCT", it.id)
                }
            )
        }
        if (asksEntity && matchedCustomers.size > 1 && hasAny(norm, "udhaar", "udhar", "उधार", "khata", "खाता", "due", "customer", "ग्राहक", "bill", "payment")) {
            return clarify(
                rawQuery, norm, lang, dateRange, explicitRange,
                ambiguousCustomers = matchedCustomers,
                prompt = when (lang) {
                    BiLanguage.HINDI -> "कई ग्राहकों के नाम मेल खा रहे हैं। किस ग्राहक का खाता दिखाऊँ?"
                    BiLanguage.ENGLISH -> "Multiple customers match that name. Which customer should I check?"
                    BiLanguage.HINGLISH -> "Kai customers ke naam match kar rahe hain. Kis customer ka khata dikhaun?"
                },
                candidates = matchedCustomers.take(4).map {
                    BiQueryCandidate(it.name, "Customer ${it.name} ka udhaar", "CUSTOMER", it.id)
                }
            )
        }
        if (asksEntity && matchedSuppliers.size > 1 && hasAny(norm, "supplier", "सप्लायर", "payment", "पेमेंट", "due", "बाकी")) {
            return clarify(
                rawQuery, norm, lang, dateRange, explicitRange,
                ambiguousSuppliers = matchedSuppliers,
                prompt = when (lang) {
                    BiLanguage.HINDI -> "कई सप्लायर मेल खा रहे हैं। किस सप्लायर का विवरण चाहिए?"
                    BiLanguage.ENGLISH -> "Multiple suppliers match that name. Which supplier do you mean?"
                    BiLanguage.HINGLISH -> "Kai suppliers match kar rahe hain. Kis supplier ki detail chahiye?"
                },
                candidates = matchedSuppliers.take(4).map {
                    BiQueryCandidate(it.name, "Supplier ${it.name} payment", "SUPPLIER", it.id)
                }
            )
        }

        val intent = classifyIntent(norm, singleProd, singleCust, singleSup, explicitRange, dateRange)
        val qtyHint = if (intent == BiQueryIntent.ACTION_ADD_STOCK) {
            QTY_REGEX.find(norm)?.groupValues?.get(1)?.toDoubleOrNull()
        } else null

        // If user asked to add stock without specifying a product, ask one concise clarification
        if (intent == BiQueryIntent.ACTION_ADD_STOCK && singleProd == null) {
            val topProds = products.take(4)
            return clarify(
                rawQuery, norm, lang, dateRange, explicitRange,
                prompt = when (lang) {
                    BiLanguage.HINDI -> "स्टॉक जोड़ने के लिए कृपया प्रोडक्ट का नाम बताएं।"
                    BiLanguage.ENGLISH -> "Please tell me which product you want to add stock for."
                    BiLanguage.HINGLISH -> "Stock jodne ke liye please product ka naam batayein."
                },
                candidates = topProds.map {
                    BiQueryCandidate(it.name, "Add ${qtyHint?.toInt() ?: 1} ${it.name} stock", "PRODUCT", it.id)
                }
            )
        }

        // If query is completely vague/short ("status", "check", "batao", "hi"), ask one clarification
        if (intent == BiQueryIntent.UNKNOWN) {
            return clarify(
                rawQuery, norm, lang, dateRange, explicitRange,
                prompt = when (lang) {
                    BiLanguage.HINDI -> "आप क्या जानना चाहते हैं — आज की बिक्री, प्रॉफिट, स्टॉक अलर्ट, या उधार?"
                    BiLanguage.ENGLISH -> "What would you like to check: sales, profit, stock alerts, or pending dues?"
                    BiLanguage.HINGLISH -> "Aap kya check karna chahte hain — aaj ki sale, profit, stock alerts, ya udhaar?"
                },
                candidates = listOf(
                    BiQueryCandidate("Today's sales", "Aaj meri kitni sale hui?", "PROMPT", "sales"),
                    BiQueryCandidate("Today's profit", "Aaj ka profit kitna hai?", "PROMPT", "profit"),
                    BiQueryCandidate("Top problem", "Meri shop mein sabse badi problem kya hai?", "PROMPT", "problem"),
                    BiQueryCandidate("Restock list", "Kaunse products reorder karne hain?", "PROMPT", "reorder")
                )
            )
        }

        return SinchanBiParsedQuery(
            rawText = rawQuery,
            normalizedText = norm,
            detectedLanguage = lang,
            intent = intent,
            dateRange = dateRange,
            explicitDateRange = explicitRange,
            matchedProduct = singleProd,
            matchedCustomer = singleCust,
            matchedSupplier = singleSup,
            qtyHint = qtyHint
        )
    }

    private fun detectDateRange(norm: String, fallback: BiDateRange): Pair<BiDateRange, Boolean> = when {
        hasAny(norm, "kal", "yesterday", "कल", "beete kal") && !hasAny(norm, "comparison", "compare", "vs", "मुकाबले", "तुलना") ->
            BiDateRange.YESTERDAY to true
        hasAny(norm, "aaj", "today", "आज") ->
            BiDateRange.TODAY to true
        hasAny(norm, "hafte", "hafta", "week", "7 day", "7d", "7 din", "सप्ताह", "हफ्ता", "हफ्ते") ->
            BiDateRange.WEEK_7D to true
        hasAny(norm, "mahine", "mahina", "month", "30 day", "30d", "30 din", "महीना", "महीने") ->
            BiDateRange.MONTH_30D to true
        hasAny(norm, "all time", "overall", "total history", "sabhi", "कुल अब तक") ->
            BiDateRange.ALL_TIME to true
        else -> fallback to false
    }

    private fun classifyIntent(
        norm: String,
        product: Product?,
        customer: Customer?,
        supplier: Supplier?,
        explicitRange: Boolean,
        dateRange: BiDateRange
    ): BiQueryIntent {
        // Explicit confirmation-gated actions
        if (hasAny(norm, "draft po", "create po", "po banao", "order banao", "purchase order banao")) {
            return BiQueryIntent.ACTION_DRAFT_PO
        }
        if (hasAny(norm, "add stock", "stock add", "stock jodo", "stock badhao", "स्टॉक जोड़") ||
            (product != null && hasAny(norm, "add ", "jodo", "जोड़ो") && QTY_REGEX.containsMatchIn(norm))
        ) {
            return BiQueryIntent.ACTION_ADD_STOCK
        }

        // Top problem / daily priorities
        if (hasAny(norm, "sabse badi problem", "biggest problem", "main problem", "kya dikkat", "samasya", "समस्या", "दिक्कत", "issue", "problem")) {
            return BiQueryIntent.TOP_PROBLEM
        }
        if (hasAny(norm, "kya karna chahiye", "what should i do", "daily priority", "priorities", "aaj kya karu", "aaj kya karoon", "needs attention", "attention", "क्या करना चाहिए", "ध्यान")) {
            return BiQueryIntent.DAILY_PRIORITIES
        }

        // Sync / offline health
        if (hasAny(norm, "sync", "offline", "outbox", "सिंक", "ऑफ़लाइन")) {
            return BiQueryIntent.SYNC_STATUS
        }

        // Phase 8 Inventory Demand Intelligence intents
        if (hasAny(norm, "inventory health", "stock health", "health score", "स्टॉक हेल्थ")) {
            return BiQueryIntent.INVENTORY_HEALTH
        }
        if (hasAny(norm, "discrepanc", "mismatch", "stock differ", "expected stock", "gadbadi", "antar", "मिसमैच", "गड़बड़ी", "अंतर")) {
            return BiQueryIntent.STOCK_DISCREPANCY
        }
        if (hasAny(norm, "expire before", "before they sell", "before it sells", "before selling", "bikne se pehle expire", "बिकने से पहले एक्सपायर")) {
            return BiQueryIntent.EXPIRY_BEFORE_SELL
        }
        if (hasAny(norm, "best recorded price", "best price", "cheapest price", "lowest rate", "best rate", "sabse sasta", "sasta rate", "best supplier", "cheapest supplier", "sasta supplier", "price compar", "supplier price", "lowest price", "सस्ता सप्लायर", "भाव तुलना")) {
            return BiQueryIntent.BEST_SUPPLIER_PRICE
        }
        if (hasAny(norm, "increasing demand", "rising demand", "demand badh", "demand up", "growing demand", "मांग बढ़", "डिमांड बढ़")) {
            return BiQueryIntent.INCREASING_DEMAND
        }
        if (hasAny(norm, "losing demand", "falling demand", "declin", "gir", "ghat", "drop", "kam bik", "कम बिक्री", "गिरावट", "मांग घट")) {
            return BiQueryIntent.DECLINING_PRODUCTS
        }
        if (hasAny(norm, "purchase this week", "how much stock should i reorder", "how much to reorder", "forecast", "will need restocking", "is hafte kya kharid", "kitna reorder", "kitna mangau", "अनुमान", "कितना मंगवा")) {
            return BiQueryIntent.INVENTORY_FORECAST_REORDER
        }

        // Phase 9 Customer Relationship Intelligence intents
        if (hasAny(norm, "buying frequency kam", "frequency kam", "frequency drop", "less frequently", "buying frequency down", "kam kharid", "frequency reduced", "खरीदारी कम", "फ्रीक्वेंसी कम")) {
            return BiQueryIntent.CUSTOMER_DECLINING_FREQ
        }
        if (hasAny(norm, "follow-up", "follow up", "followup", "contact करना", "संपर्क", "kis customer ko follow", "kin customers ko follow", "should i follow")) {
            return BiQueryIntent.CUSTOMER_FOLLOW_UP
        }
        if (hasAny(norm, "kaunse products pasand", "product preference", "favorite product", "favourite product", "what products does", "which products does", "kya pasand", "पसंद", "कौनसे प्रोडक्ट पसंद")) {
            return BiQueryIntent.CUSTOMER_PREFERENCES
        }
        if (hasAny(norm, "naye customer", "new customer", "kitne naye", "new customers", "नए ग्राहक", "नये ग्राहक")) {
            return BiQueryIntent.CUSTOMER_NEW_THIS_MONTH
        }
        if (hasAny(norm, "kaafi din se nahi aaye", "kafi din se nahi", "inactive customer", "haven't visited", "not visited", "nahi aaye", "नहीं आए", "काफी दिन से नहीं")) {
            return BiQueryIntent.CUSTOMER_INACTIVE_LONG
        }
        if (hasAny(norm, "repeat customer", "repeat purchase", "baar baar", "bar bar", "रिपीट ग्राहक", "बार बार")) {
            return BiQueryIntent.CUSTOMER_REPEAT
        }
        if (hasAny(norm, "regular customer", "loyal customer", "frequent customer", "मेरे रेगुलर", "रेगुलर ग्राहक", "नियमित ग्राहक")) {
            return BiQueryIntent.CUSTOMER_REGULAR
        }

        // Phase 11 Verified Udhaar & Acknowledgement queries (placed before generic CUSTOMER_UDHAAR / CUSTOMER_DETAIL)
        if (hasAny(norm, "dispute", "disputed", "jhagda", "vivad", "takrar", "विवाद", "झगड़ा") ||
            (hasAny(norm, "udhaar", "udhar", "credit", "ack") && hasAny(norm, "discrepanc", "mismatch"))
        ) {
            return BiQueryIntent.DISPUTED_UDHAAR
        }
        if (hasAny(norm, "original ack", "original acknowledgement", "original acknowledgment", "original receipt", "acknowledgement receipt", "acknowledgment receipt", "udhaar receipt", "ack receipt", "pichli raseed", "मूल रसीद", "स्वीकृति रसीद")) {
            return BiQueryIntent.UDHAAR_ORIGINAL_RECEIPT
        }
        if (hasAny(norm, "partial payment", "partially paid", "paid partially", "partial paid", "part payment", "aadha jama", "thoda jama", "आंशिक भुगतान") &&
            hasAny(norm, "verified", "udhaar", "udhar", "credit", "ack", "customer")
        ) {
            return BiQueryIntent.PARTIAL_PAYMENT_CUSTOMERS
        }
        if (hasAny(norm, "unverified", "without ack", "bina verify", "bina ack", "बिना वेरीफाई", "असत्यापित")) {
            return BiQueryIntent.UNVERIFIED_CREDIT_BILLS
        }
        if (hasAny(norm, "not acknowledged", "not ack", "unacknowledged", "pending ack", "acknowledgement pending", "acknowledgment pending", "ack pending", "declined", "स्वीकृति बाकी", "स्वीकार नहीं") ||
            (hasAny(norm, "acknowledg", "acknowledge", "स्वीकार") && hasAny(norm, "not", "nahi", "pending", "baaki", "baki", "नहीं", "बाकी"))
        ) {
            return BiQueryIntent.PENDING_UDHAAR_ACK
        }
        if (hasAny(norm, "verified udhaar", "verified credit", "verified ledger", "acknowledged udhaar", "वेरीफाइड उधार")) {
            return if (hasAny(norm, "aaj", "today", "आज")) {
                BiQueryIntent.TODAY_VERIFIED_UDHAAR
            } else {
                BiQueryIntent.VERIFIED_UDHAAR_SUMMARY
            }
        }

        // Expiry
        if (hasAny(norm, "expire", "expiry", "expiring", "एक्सपायर", "एक्सपायरी")) {
            return BiQueryIntent.EXPIRY_CHECK
        }

        // Dead stock / not selling
        if (hasAny(norm, "nahi bik", "not selling", "dead stock", "slow mover", "slow moving", "नहीं बिक", "डेड स्टॉक", "band bikri")) {
            return BiQueryIntent.DEAD_STOCK
        }

        // Reorder / low stock
        if (hasAny(norm, "reorder", "restock", "low stock", "out of stock", "khatam", "manga", "mangana", "रीऑर्डर", "खत्म", "कम स्टॉक")) {
            return BiQueryIntent.REORDER_LOW_STOCK
        }

        // Best sellers
        if (hasAny(norm, "best sell", "top sell", "top product", "zyada bik", "jyada bik", "sabse zyada", "ज़्यादा बिक", "सबसे ज्यादा", "बेस्ट")) {
            return BiQueryIntent.BEST_SELLERS
        }

        // Profit & margin
        if (hasAny(norm, "profit", "margin", "kamai", "munafa", "fayda", "loss", "below cost", "प्रॉफिट", "मार्जिन", "मुनाफा", "कमाई", "घाटा", "नुकसान")) {
            return BiQueryIntent.PROFIT_MARGIN
        }

        // Expenses
        if (hasAny(norm, "expense", "kharch", "kharcha", "spending", "खर्च", "खर्चा")) {
            return BiQueryIntent.EXPENSE_ANALYSIS
        }

        // Loyalty
        if (hasAny(norm, "loyalty", "reward", "points", "लॉयल्टी", "पॉइंट")) {
            return BiQueryIntent.LOYALTY_SUMMARY
        }

        // Collections
        if (hasAny(norm, "collect", "vasool", "vasooli", "mila", "received", "paisa collect", "collection", "कैश", "कलेक्ट", "वसूली", "कितना पैसा")) {
            return BiQueryIntent.COLLECTIONS
        }

        // Comparisons
        if (hasAny(norm, "compar", "vs", "badhi", "badha", "mukable", "tulna", "तुलना", "मुकाबले", "कितनी बढ़ी", "changed", "difference")) {
            return BiQueryIntent.PERIOD_COMPARISON
        }

        // Specific entity matches
        if (supplier != null) return BiQueryIntent.SUPPLIER_DETAIL
        if (hasAny(norm, "supplier", "distributor", "vyapari", "सप्लायर", "डीलर", "किस सप्लायर")) {
            return BiQueryIntent.SUPPLIER_DUES
        }

        if (customer != null) return BiQueryIntent.CUSTOMER_DETAIL
        if (hasAny(norm, "udhaar", "udhar", "khata", "customer due", "dues", "pending payment", "baaki", "baki", "उधार", "खाता", "बाकी", "ग्राहक")) {
            return BiQueryIntent.CUSTOMER_UDHAAR
        }

        if (product != null) return BiQueryIntent.PRODUCT_DETAIL

        // Transactions / bills
        if (hasAny(norm, "transaction", "last bill", "recent bill", "kitne bill", "bills", "रसीद", "लेनदेन")) {
            return BiQueryIntent.TRANSACTION_LOOKUP
        }

        // Sales & period performance
        if (hasAny(norm, "performance", "report", "kaisa hai", "kaisi hai", "summary", "कैसा है", "कैसी है", "रिपोर्ट", "परफॉरमेंस")) {
            return if (explicitRange && dateRange != BiDateRange.TODAY) BiQueryIntent.PERIOD_PERFORMANCE else BiQueryIntent.PERIOD_PERFORMANCE
        }
        if (hasAny(norm, "sale", "sales", "bikri", "sell", "revenue", "सेल", "बिक्री")) {
            return if (explicitRange && dateRange != BiDateRange.TODAY && dateRange != BiDateRange.YESTERDAY) {
                BiQueryIntent.PERIOD_PERFORMANCE
            } else {
                BiQueryIntent.TODAY_SALES
            }
        }

        return BiQueryIntent.UNKNOWN
    }

    private fun matchProducts(norm: String, products: List<Product>): List<Product> {
        if (products.isEmpty()) return emptyList()
        val exact = products.filter { p ->
            val n = p.name.trim().lowercase(Locale.US)
            n.length >= 3 && norm.contains(n)
        }
        if (exact.isNotEmpty()) return exact.distinctBy { it.id }

        val queryTokens = norm.split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 3 && it !in GENERIC_WORDS }
        if (queryTokens.isEmpty()) return emptyList()
        return products.filter { p ->
            val pTokens = p.name.lowercase(Locale.US).split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 3 }
            queryTokens.any { qt -> pTokens.any { pt -> pt == qt || (qt.length >= 4 && pt.contains(qt)) } }
        }.distinctBy { it.id }
    }

    private fun matchCustomers(norm: String, customers: List<Customer>): List<Customer> {
        if (customers.isEmpty()) return emptyList()
        val exact = customers.filter { c ->
            val n = c.name.trim().lowercase(Locale.US)
            n.length >= 3 && norm.contains(n)
        }
        if (exact.isNotEmpty()) return exact.distinctBy { it.id }
        val queryTokens = norm.split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 3 && it !in GENERIC_WORDS }
        if (queryTokens.isEmpty()) return emptyList()
        return customers.filter { c ->
            val cTokens = c.name.lowercase(Locale.US).split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 3 }
            queryTokens.any { qt -> cTokens.any { ct -> ct == qt } }
        }.distinctBy { it.id }
    }

    private fun matchSuppliers(norm: String, suppliers: List<Supplier>): List<Supplier> {
        if (suppliers.isEmpty()) return emptyList()
        val exact = suppliers.filter { s ->
            val n = s.name.trim().lowercase(Locale.US)
            n.length >= 3 && norm.contains(n)
        }
        if (exact.isNotEmpty()) return exact.distinctBy { it.id }
        val queryTokens = norm.split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 3 && it !in GENERIC_WORDS }
        if (queryTokens.isEmpty()) return emptyList()
        return suppliers.filter { s ->
            val sTokens = s.name.lowercase(Locale.US).split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 3 }
            queryTokens.any { qt -> sTokens.any { st -> st == qt } }
        }.distinctBy { it.id }
    }

    private fun clarify(
        raw: String,
        norm: String,
        lang: BiLanguage,
        range: BiDateRange,
        explicitRange: Boolean,
        ambiguousProducts: List<Product> = emptyList(),
        ambiguousCustomers: List<Customer> = emptyList(),
        ambiguousSuppliers: List<Supplier> = emptyList(),
        prompt: String,
        candidates: List<BiQueryCandidate>
    ) = SinchanBiParsedQuery(
        rawText = raw,
        normalizedText = norm,
        detectedLanguage = lang,
        intent = BiQueryIntent.CLARIFICATION_NEEDED,
        dateRange = range,
        explicitDateRange = explicitRange,
        ambiguousProducts = ambiguousProducts,
        ambiguousCustomers = ambiguousCustomers,
        ambiguousSuppliers = ambiguousSuppliers,
        clarificationPrompt = prompt,
        candidates = candidates
    )

    private fun hasAny(text: String, vararg keys: String): Boolean =
        keys.any { text.contains(it, ignoreCase = true) }

    private val GENERIC_WORDS = setOf(
        "aaj", "kal", "meri", "mera", "mere", "kitni", "kitna", "kitne", "sale", "sales",
        "profit", "margin", "stock", "product", "products", "customer", "customers",
        "supplier", "suppliers", "payment", "payments", "pending", "udhaar", "udhar",
        "khata", "bill", "bills", "expire", "expiry", "reorder", "check", "show", "tell",
        "what", "how", "which", "batao", "dikhao", "hai", "hain", "hua", "hui", "karo",
        "karna", "karne", "nahi", "bik", "raha", "rahe", "month", "week", "today", "mahine",
        "hafte", "price", "rate", "expense", "expenses", "kharcha", "dues", "add", "jodo",
        "verified", "unverified", "disputed", "dispute", "acknowledgement", "acknowledgment",
        "acknowledged", "receipt", "original", "partial", "payment", "for", "whose"
    )
}
