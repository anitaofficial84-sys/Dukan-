package com.example.data

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "DukanAiRepo"
private const val PRIMARY_TIMEOUT_MS = 15_000L
private const val FALLBACK_TIMEOUT_MS = 20_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

data class NotebookAiDraftRow(
    val entryKind: String = "TRANSACTION",
    val customerName: String = "",
    val dateIso: String = "",
    val productName: String = "",
    val qty: Double = 0.0,
    val unit: String = "",
    val totalAmount: Double = 0.0,
    val paidAmount: Double = 0.0,
    val paymentMode: String = "CREDIT",
    val balanceHint: Double = 0.0,
    val confidence: String = "LOW",
    val uncertaintyNote: String = ""
)

data class NotebookAiPageDraft(
    val rows: List<NotebookAiDraftRow>,
    val overallConfidence: String = "LOW",
    val notes: String = ""
)

interface ProductIdentifierGateway {
    suspend fun identifyProductFromBitmap(bitmap: Bitmap): IdentifiedProduct
}

class AiAssistantRepository : ProductIdentifierGateway {
    private val systemPrompt = content {
        text(
            "You are Dukan Smart Business Assistant for Indian neighborhood retailers (kirana, general store, apparel, medical, electronics). " +
                "Rules: " +
                "1) Rely STRICTLY on the live shop data provided. NEVER fabricate, estimate, or invent missing sales, profit, expiry, or supplier numbers. " +
                "2) If a requested metric has 0 or 'None recorded', explicitly tell the shopkeeper there is no recorded data for that item yet. " +
                "3) Clearly distinguish Revenue vs Gross Profit vs Net Profit when discussing profit. " +
                "4) You are read-only: NEVER claim you modified inventory, bills, or khata directly; instead give clear steps the retailer can confirm inside the app. " +
                "Give crisp, practical, bulleted answers with INR (₹) numbers under 220 words unless asked for details."
        )
    }

    private fun assistantConfig(level: ThinkingLevel) = generationConfig {
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryAssistant by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = assistantConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackAssistant by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = assistantConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private val productSchema = Schema.obj(
        properties = mapOf(
            "name" to Schema.string(description = "Clean product name as shown on front packaging, or empty string if unreadable/blurry"),
            "brand" to Schema.string(description = "Brand name if clearly visible, else empty string"),
            "category" to Schema.string(description = "Short retail category like Grocery, Dairy, Snacks, Beverages, Personal Care, Household, General"),
            "productType" to Schema.string(description = "Specific product type e.g. Biscuits, Bath Soap, Cooking Oil, Instant Noodles, Toothpaste, else empty string"),
            "packSize" to Schema.string(description = "Printed net weight/volume/count e.g. 500g, 1L, 100ml, 6 pcs, else empty string"),
            "variant" to Schema.string(description = "Flavour, scent, colour or variant e.g. Masala, Aloe Vera, Gold, Lemon, else empty string"),
            "unit" to Schema.string(description = "One of pcs, pkt, kg, L, box, btl"),
            "manufacturer" to Schema.string(description = "Manufacturer company name ONLY if clearly printed on pack, else empty string"),
            "estimatedMrp" to Schema.double(description = "Clearly printed MRP in INR ONLY if readable, else 0"),
            "gstPercent" to Schema.double(description = "Typical Indian GST slab: 0, 5, 12, or 18"),
            "skuHint" to Schema.string(description = "Clearly visible barcode digits ONLY if printed/readable, else empty string"),
            "expiryDate" to Schema.string(description = "Printed expiry or best-before date converted to ISO YYYY-MM-DD (e.g. 08/26 -> 2026-08-31). Empty string if unreadable."),
            "batchNo" to Schema.string(description = "Printed batch or lot number ONLY if clearly readable, else empty string"),
            "confidence" to Schema.string(description = "One of HIGH, MEDIUM, LOW based on packaging & text clarity"),
            "notes" to Schema.string(description = "Short note ONLY if blurry, dark, cropped, or unsure; else empty string")
        )
    )

    private val invoiceSchema = Schema.obj(
        properties = mapOf(
            "supplierName" to Schema.string(description = "Wholesaler or distributor name printed on top of bill, or empty string"),
            "invoiceRef" to Schema.string(description = "Invoice number or bill reference, or empty string"),
            "items" to Schema.array(
                Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Line item product name"),
                        "qty" to Schema.double(description = "Quantity billed"),
                        "unitCost" to Schema.double(description = "Unit cost price per unit in INR")
                    )
                )
            )
        )
    )

    private fun visionConfig(level: ThinkingLevel, schema: Schema = productSchema) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = schema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryVision by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = visionConfig(ThinkingLevel.LOW, productSchema)
        )
    }

    private val fallbackVision by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = visionConfig(ThinkingLevel.MINIMAL, productSchema)
        )
    }

    private val primaryInvoiceVision by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = visionConfig(ThinkingLevel.LOW, invoiceSchema)
        )
    }

    private val notebookSchema = Schema.obj(
        properties = mapOf(
            "overallConfidence" to Schema.string(description = "One of HIGH, MEDIUM, LOW"),
            "notes" to Schema.string(description = "Short note if handwriting is blurry, cut off, or ambiguous; else empty string"),
            "rows" to Schema.array(
                Schema.obj(
                    properties = mapOf(
                        "entryKind" to Schema.string(description = "OPENING_BALANCE if old/brought-forward baki/balance, else TRANSACTION"),
                        "customerName" to Schema.string(description = "Customer name written on row/header, or empty string if unclear"),
                        "dateIso" to Schema.string(description = "ISO YYYY-MM-DD date ONLY if clearly written, else empty string"),
                        "productName" to Schema.string(description = "Item description if written, else empty string"),
                        "qty" to Schema.double(description = "Numeric quantity if clearly written, else 0"),
                        "unit" to Schema.string(description = "Unit e.g. kg, g, L, pkt, pcs, or empty string"),
                        "totalAmount" to Schema.double(description = "Entry amount in INR ONLY if clearly readable, else 0"),
                        "paidAmount" to Schema.double(description = "Paid/received/jama amount in INR ONLY if clearly written, else 0"),
                        "paymentMode" to Schema.string(description = "One of CREDIT, CASH, UPI, PARTIAL"),
                        "balanceHint" to Schema.double(description = "Running balance shown on page if readable, else 0"),
                        "confidence" to Schema.string(description = "One of HIGH, MEDIUM, LOW"),
                        "uncertaintyNote" to Schema.string(description = "Explain any ambiguous digit/word, else empty string")
                    )
                )
            )
        )
    )

    private val fallbackInvoiceVision by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = visionConfig(ThinkingLevel.MINIMAL, invoiceSchema)
        )
    }

    private val primaryNotebookVision by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = visionConfig(ThinkingLevel.LOW, notebookSchema)
        )
    }

    private val fallbackNotebookVision by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = visionConfig(ThinkingLevel.MINIMAL, notebookSchema)
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary AI model timed out; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary AI model transient failure; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamBusinessAnswer(
        prompt: String,
        onChunk: (String) -> Unit
    ): String = runWithFallback(primaryAssistant, fallbackAssistant) { model ->
        val sb = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                sb.append(delta)
                onChunk(sb.toString())
            }
        }
        sb.toString()
    }

    override suspend fun identifyProductFromBitmap(bitmap: Bitmap): IdentifiedProduct {
        val prompt = content {
            image(bitmap)
            text(
                "Analyze this retail product packaging photo using OCR + visual recognition for an Indian shop inventory catalog. " +
                    "STRICT RULES: " +
                    "1) Do NOT guess or fabricate missing fields. Return empty string or 0 if a field is not clearly visible. " +
                    "2) If the photo is blurry, too dark, obstructed, or does not clearly show a product, set confidence='LOW' and name=''. " +
                    "3) Extract printed product name, brand, category, productType, packSize (exact net weight/volume like 70g, 1L), variant/flavour, unit (pcs/pkt/kg/L/box/btl), manufacturer (only if clearly printed), visible barcode digits (skuHint), printed MRP in INR (0 if unseen), typical GST %, batchNo, and expiryDate (YYYY-MM-DD)."
            )
        }
        val jsonRaw = runWithFallback(primaryVision, fallbackVision) { model ->
            val sb = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            sb.toString()
        }
        if (jsonRaw.isBlank()) {
            throw IllegalStateException("Empty product identification response")
        }
        val obj = JSONObject(jsonRaw)
        val packSize = obj.optString("packSize", "").trim()
        val variantRaw = obj.optString("variant", "").trim()
        val combinedVariant = listOf(packSize, variantRaw)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" • ")
        return IdentifiedProduct(
            name = obj.optString("name", "").trim(),
            brand = obj.optString("brand", "").trim(),
            category = obj.optString("category", "General").trim().ifEmpty { "General" },
            variant = combinedVariant,
            unit = obj.optString("unit", "pcs").trim().ifEmpty { "pcs" },
            estimatedMrp = obj.optDouble("estimatedMrp", 0.0).coerceAtLeast(0.0),
            gstPercent = obj.optDouble("gstPercent", 5.0).coerceIn(0.0, 28.0),
            skuHint = obj.optString("skuHint", "").trim(),
            expiryDate = obj.optString("expiryDate", "").trim(),
            batchNo = obj.optString("batchNo", "").trim(),
            productType = obj.optString("productType", "").trim(),
            packSize = packSize.ifEmpty { variantRaw },
            manufacturer = obj.optString("manufacturer", "").trim(),
            confidence = obj.optString("confidence", "HIGH").trim().uppercase().ifEmpty { "HIGH" },
            notes = obj.optString("notes", "").trim()
        )
    }

    suspend fun parsePurchaseInvoiceFromBitmap(bitmap: Bitmap): ParsedPoInvoiceDraft {
        val prompt = content {
            image(bitmap)
            text(
                "Extract supplier name, invoice number, and purchased line items (name, quantity, unit cost price in INR) from this wholesale purchase bill/invoice photo."
            )
        }
        val jsonRaw = runWithFallback(primaryInvoiceVision, fallbackInvoiceVision) { model ->
            val sb = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            sb.toString()
        }
        if (jsonRaw.isBlank()) {
            throw IllegalStateException("Empty invoice OCR response")
        }
        val obj = JSONObject(jsonRaw)
        val itemsArr = obj.optJSONArray("items") ?: org.json.JSONArray()
        val parsedLines = buildList {
            for (i in 0 until itemsArr.length()) {
                val itemObj = itemsArr.optJSONObject(i) ?: continue
                val n = itemObj.optString("name").trim()
                val q = itemObj.optDouble("qty", 0.0)
                val cost = itemObj.optDouble("unitCost", 0.0)
                if (n.isNotEmpty() && q > 0.0) {
                    add(PoLineParsed(productId = "", name = n, qty = q, unitCost = cost.coerceAtLeast(0.0)))
                }
            }
        }
        return ParsedPoInvoiceDraft(
            supplierName = obj.optString("supplierName", "").trim(),
            invoiceRef = obj.optString("invoiceRef", "").trim(),
            items = parsedLines
        )
    }

    suspend fun parseNotebookPageFromBitmap(bitmap: Bitmap): NotebookAiPageDraft {
        val prompt = content {
            image(bitmap)
            text(
                "Transcribe this physical Indian kirana shop Khata (credit ledger) notebook page written in Hindi, Devanagari, Hinglish, or English. " +
                    "STRICT ANTI-FABRICATION RULES: " +
                    "1) NEVER guess unclear digits, dates, amounts, or customer names. Leave empty string or 0 if unsure and explain in uncertaintyNote. " +
                    "2) Distinguish OPENING_BALANCE (old/brought-forward 'baki'/'pichla'/'पुरानी बाकी'/'ओपनिंग') from regular TRANSACTION entries. " +
                    "3) Distinguish paid/cash/UPI/received ('nakad'/'jama'/'mila'/'paid'/'नकद'/'जमा') from credit/udhaar ('udhaar'/'due'/'उधार'/'बाकी'). " +
                    "4) Output rows as suggestions for manual shopkeeper review only."
            )
        }
        val jsonRaw = runWithFallback(primaryNotebookVision, fallbackNotebookVision) { model ->
            val sb = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            sb.toString()
        }
        if (jsonRaw.isBlank()) {
            throw IllegalStateException("Empty notebook OCR response")
        }
        val obj = JSONObject(jsonRaw)
        val rowsArr = obj.optJSONArray("rows") ?: org.json.JSONArray()
        val rows = buildList {
            for (i in 0 until rowsArr.length()) {
                val r = rowsArr.optJSONObject(i) ?: continue
                add(
                    NotebookAiDraftRow(
                        entryKind = r.optString("entryKind", "TRANSACTION").trim().uppercase().let {
                            if (it == "OPENING_BALANCE") "OPENING_BALANCE" else "TRANSACTION"
                        },
                        customerName = r.optString("customerName", "").trim(),
                        dateIso = r.optString("dateIso", "").trim(),
                        productName = r.optString("productName", "").trim(),
                        qty = r.optDouble("qty", 0.0).takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0,
                        unit = r.optString("unit", "").trim(),
                        totalAmount = r.optDouble("totalAmount", 0.0).takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0,
                        paidAmount = r.optDouble("paidAmount", 0.0).takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0,
                        paymentMode = r.optString("paymentMode", "CREDIT").trim().uppercase().let {
                            if (it in setOf("CREDIT", "CASH", "UPI", "PARTIAL")) it else "CREDIT"
                        },
                        balanceHint = r.optDouble("balanceHint", 0.0).takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0,
                        confidence = r.optString("confidence", "LOW").trim().uppercase().let {
                            if (it in setOf("HIGH", "MEDIUM", "LOW")) it else "LOW"
                        },
                        uncertaintyNote = r.optString("uncertaintyNote", "").trim()
                    )
                )
            }
        }
        return NotebookAiPageDraft(
            rows = rows,
            overallConfidence = obj.optString("overallConfidence", "LOW").trim().uppercase().ifBlank { "LOW" },
            notes = obj.optString("notes", "").trim()
        )
    }
}
