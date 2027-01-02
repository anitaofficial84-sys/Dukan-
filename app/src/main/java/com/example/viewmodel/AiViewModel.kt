package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.core.ProductScanMatcher
import com.example.core.ScanMatchKind
import com.example.core.ScanMatchResult
import com.example.data.AiAssistantRepository
import com.example.data.IdentifiedProduct
import com.example.data.ParsedPoInvoiceDraft
import com.example.data.Product
import com.example.data.ProductIdentifierGateway
import com.example.data.RecognizedProductCacheStore
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.resume

private const val TAG = "AiViewModel"
private const val DEFAULT_AI_TIMEOUT_MS = 35_000L
private const val MAX_CACHE_ENTRIES = 60

sealed interface AiTextState {
    data object Idle : AiTextState
    data object Loading : AiTextState
    data class Streaming(val text: String) : AiTextState
    data class Success(val text: String) : AiTextState
    data class Error(val message: String) : AiTextState
}

data class ScanResultPayload(
    val identified: IdentifiedProduct,
    val matchKind: ScanMatchKind,
    val matchedProduct: Product? = null,
    val usedAi: Boolean = false,
    val bitmapFingerprint: Long = 0L
)

sealed interface VisionState {
    data object Idle : VisionState
    data class Loading(
        val message: String = "Reading barcode…",
        val detectedBarcode: String = ""
    ) : VisionState

    data class Success(val result: ScanResultPayload) : VisionState
    data class Error(
        val message: String,
        val detectedBarcode: String = "",
        val isOffline: Boolean = false,
        val isTimeout: Boolean = false,
        val canRetry: Boolean = true
    ) : VisionState
}

fun isDeviceOnline(context: Context): Boolean {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

suspend fun detectBarcodeFromBitmap(bitmap: Bitmap): String? {
    val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128,
                Barcode.FORMAT_CODE_39,
                Barcode.FORMAT_CODE_93,
                Barcode.FORMAT_ITF,
                Barcode.FORMAT_CODABAR,
                Barcode.FORMAT_QR_CODE,
                Barcode.FORMAT_DATA_MATRIX
            )
            .build()
    )
    return suspendCancellableCoroutine { cont ->
        val input = InputImage.fromBitmap(bitmap, 0)
        scanner.process(input)
            .addOnSuccessListener { barcodes ->
                val raw = barcodes.firstNotNullOfOrNull { it.rawValue?.takeIf(String::isNotBlank) }
                if (cont.isActive) cont.resume(raw)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
            .addOnCanceledListener {
                if (cont.isActive) cont.resume(null)
            }
        cont.invokeOnCancellation {
            runCatching { scanner.close() }
        }
    }
}

sealed interface PoInvoiceScanState {
    data object Idle : PoInvoiceScanState
    data object Loading : PoInvoiceScanState
    data class Success(val draft: ParsedPoInvoiceDraft) : PoInvoiceScanState
    data class Error(val message: String) : PoInvoiceScanState
}

fun interface BusinessAssistantGateway {
    suspend fun streamAnswer(prompt: String, onChunk: (String) -> Unit): String
}

class AiViewModel @JvmOverloads constructor(
    private val aiRepository: ProductIdentifierGateway = AiAssistantRepository(),
    private val barcodeReader: suspend (Bitmap) -> String? = ::detectBarcodeFromBitmap,
    private val aiTimeoutMs: Long = DEFAULT_AI_TIMEOUT_MS,
    private val assistantGateway: BusinessAssistantGateway? = null
) : ViewModel() {

    private val _assistantState = MutableStateFlow<AiTextState>(AiTextState.Idle)
    val assistantState: StateFlow<AiTextState> = _assistantState.asStateFlow()

    private val _visionState = MutableStateFlow<VisionState>(VisionState.Idle)
    val visionState: StateFlow<VisionState> = _visionState.asStateFlow()

    private val _poInvoiceState = MutableStateFlow<PoInvoiceScanState>(PoInvoiceScanState.Idle)
    val poInvoiceState: StateFlow<PoInvoiceScanState> = _poInvoiceState.asStateFlow()

    private var identifyJob: Job? = null
    private var askJob: Job? = null
    private var invoiceJob: Job? = null
    private var lastAttemptedBitmap: Bitmap? = null
    private var lastDetectedBarcode: String = ""
    private var lastAssistantQuestion: String = ""

    private val barcodeCache = LinkedHashMap<String, IdentifiedProduct>(MAX_CACHE_ENTRIES, 0.75f, true)
    private val imageCache = LinkedHashMap<Long, IdentifiedProduct>(MAX_CACHE_ENTRIES, 0.75f, true)
    private val assistantCache = LinkedHashMap<String, String>(30, 0.75f, true)
    private var recognitionCacheStore: RecognizedProductCacheStore? = null

    fun attachRecognitionCacheStore(store: RecognizedProductCacheStore) {
        if (recognitionCacheStore === store) return
        recognitionCacheStore = store
    }

    fun learnRecognizedProduct(
        product: Product,
        identified: IdentifiedProduct? = null,
        fingerprint: Long = 0L
    ) {
        val normBarcode = ProductScanMatcher.normalizeBarcode(product.sku.ifBlank { identified?.skuHint.orEmpty() })
        val learned = (identified ?: ProductScanMatcher.productToIdentified(product)).copy(
            name = product.name.trim(),
            brand = product.brand.trim(),
            category = product.category.trim().ifEmpty { "General" },
            variant = product.variant.trim(),
            unit = product.unit.trim().ifEmpty { "pcs" },
            estimatedMrp = if (product.mrp > 0.0) product.mrp else (identified?.estimatedMrp ?: 0.0),
            gstPercent = product.gstPercent,
            skuHint = normBarcode,
            expiryDate = product.expiryDate.trim(),
            batchNo = product.batchNo.trim(),
            packSize = identified?.packSize?.ifBlank { product.variant.trim() } ?: product.variant.trim(),
            confidence = "HIGH"
        )
        cacheResult(normBarcode, fingerprint, learned)
    }

    fun askBusinessAssistant(
        question: String,
        shopSnapshot: String,
        isOnline: Boolean = true,
        forceRefresh: Boolean = false
    ) {
        val cleanQ = question.trim()
        if (cleanQ.isBlank()) return
        if (askJob?.isActive == true) return
        lastAssistantQuestion = cleanQ

        val cacheKey = "${cleanQ.lowercase()}|${shopSnapshot.hashCode()}"
        if (!forceRefresh) {
            assistantCache[cacheKey]?.let { cached ->
                _assistantState.value = AiTextState.Success(cached)
                return
            }
        }

        if (!isOnline) {
            _assistantState.value = AiTextState.Error(
                "Offline: Connect to the internet to ask Smart Business Assistant. Offline analytics & reports remain available in Profit & BI."
            )
            return
        }

        val gateway: BusinessAssistantGateway = assistantGateway ?: run {
            val repo = aiRepository as? AiAssistantRepository
            if (repo != null) {
                BusinessAssistantGateway { p, onChunk -> repo.streamBusinessAnswer(p, onChunk) }
            } else {
                _assistantState.value = AiTextState.Error("Business assistant is unavailable right now.")
                return
            }
        }

        askJob = viewModelScope.launch {
            _assistantState.value = AiTextState.Loading
            try {
                val prompt = "Live shop snapshot:\n$shopSnapshot\n\nRetailer question: $cleanQ"
                val final = withTimeout(aiTimeoutMs) {
                    gateway.streamAnswer(prompt) { partial ->
                        _assistantState.value = AiTextState.Streaming(partial)
                    }
                }
                if (final.isNotBlank()) {
                    assistantCache[cacheKey] = final
                    while (assistantCache.size > 30) {
                        val eldest = assistantCache.keys.firstOrNull() ?: break
                        assistantCache.remove(eldest)
                    }
                    _assistantState.value = AiTextState.Success(final)
                } else {
                    _assistantState.value = AiTextState.Error("The assistant didn't send a reply. Please try asking again.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI assistant timed out", e)
                _assistantState.value = AiTextState.Error("That took too long. Please check your connection and try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI assistant failed", e)
                _assistantState.value = AiTextState.Error(friendlyAiErrorMessage(e, isVision = false))
            }
        }
    }

    fun cancelBusinessAssistant() {
        askJob?.cancel()
        askJob = null
        _assistantState.value = AiTextState.Idle
    }

    fun retryBusinessAssistant(shopSnapshot: String, isOnline: Boolean) {
        if (lastAssistantQuestion.isNotBlank()) {
            askBusinessAssistant(lastAssistantQuestion, shopSnapshot, isOnline, forceRefresh = true)
        }
    }

    fun scanPurchaseInvoice(bitmap: Bitmap, isOnline: Boolean) {
        if (invoiceJob?.isActive == true) return
        if (!isOnline) {
            _poInvoiceState.value = PoInvoiceScanState.Error("Offline: Connect to scan a purchase invoice photo, or enter items manually.")
            return
        }
        val repo = aiRepository as? AiAssistantRepository
        if (repo == null) {
            _poInvoiceState.value = PoInvoiceScanState.Error("Invoice scanner unavailable.")
            return
        }
        invoiceJob = viewModelScope.launch {
            _poInvoiceState.value = PoInvoiceScanState.Loading
            try {
                val draft = withTimeout(aiTimeoutMs) { repo.parsePurchaseInvoiceFromBitmap(bitmap) }
                if (draft.items.isEmpty()) {
                    _poInvoiceState.value = PoInvoiceScanState.Error("Could not read line items from that bill. Try a clearer photo or enter manually.")
                } else {
                    _poInvoiceState.value = PoInvoiceScanState.Success(draft)
                }
            } catch (e: TimeoutCancellationException) {
                _poInvoiceState.value = PoInvoiceScanState.Error("Invoice scan timed out. Please retry or enter manually.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _poInvoiceState.value = PoInvoiceScanState.Error(friendlyAiErrorMessage(e, isVision = true))
            }
        }
    }

    fun resetPoInvoiceScan() {
        invoiceJob?.cancel()
        invoiceJob = null
        _poInvoiceState.value = PoInvoiceScanState.Idle
    }

    /**
     * Local-first live barcode handler called from CameraX ImageAnalysis.
     * - If barcode exists in local inventory: emits instant match with zero AI calls.
     * - If already loading or same barcode is cached: avoids concurrent/duplicate AI requests.
     * - If offline for an unknown barcode: fails immediately with actionable manual-add option.
     */
    fun handleLiveBarcode(
        rawBarcode: String,
        frameBitmap: Bitmap?,
        products: List<Product>,
        isOnline: Boolean
    ) {
        val barcode = ProductScanMatcher.normalizeBarcode(rawBarcode)
        if (barcode.isEmpty()) return

        // 1. Local-first product lookup ALWAYS wins, even offline or during another lookup.
        val localMatch = ProductScanMatcher.findByBarcode(products, barcode)
        if (localMatch != null) {
            identifyJob?.cancel()
            identifyJob = null
            lastDetectedBarcode = barcode
            _visionState.value = VisionState.Success(
                ScanResultPayload(
                    identified = ProductScanMatcher.productToIdentified(localMatch),
                    matchKind = ScanMatchKind.EXACT_BARCODE,
                    matchedProduct = localMatch,
                    usedAi = false
                )
            )
            return
        }

        // 2. Prevent multiple simultaneous requests for a scan.
        if (identifyJob?.isActive == true || _visionState.value is VisionState.Loading) {
            return
        }

        lastDetectedBarcode = barcode
        if (frameBitmap != null) {
            lastAttemptedBitmap = frameBitmap
        }

        // 3. Session + persistent cache check for repeated scans of the same unknown barcode.
        val cached = barcodeCache[barcode] ?: recognitionCacheStore?.findByBarcode(barcode)?.also {
            barcodeCache[barcode] = it
        }
        if (cached != null) {
            emitMatchedResult(products, cached, usedAi = false, fingerprint = 0L)
            return
        }

        // 4. Offline pre-check before touching AI.
        if (!isOnline) {
            _visionState.value = VisionState.Error(
                message = "Offline: Barcode $barcode is not in your inventory or local cache. Internet is required for AI recognition, or tap Add Manually.",
                detectedBarcode = barcode,
                isOffline = true,
                canRetry = true
            )
            return
        }

        if (frameBitmap == null) {
            _visionState.value = VisionState.Error(
                message = "New barcode $barcode detected. Tap shutter to capture label details or add manually.",
                detectedBarcode = barcode,
                canRetry = false
            )
            return
        }

        launchAiIdentification(
            bitmap = frameBitmap,
            detectedBarcode = barcode,
            products = products,
            fingerprint = computeBitmapFingerprint(frameBitmap)
        )
    }

    /**
     * Captures/Gallery scan entry point:
     * 1. Runs on-device ML Kit barcode detection first.
     * 2. Immediately checks local inventory by barcode/GTIN.
     * 3. Checks session scan cache to prevent duplicate API calls.
     * 4. Pre-checks internet connectivity before calling AI.
     * 5. Prevents simultaneous requests and enforces a bounded timeout.
     */
    fun identifyProduct(
        bitmap: Bitmap,
        products: List<Product> = emptyList(),
        isOnline: Boolean = true,
        forceRefresh: Boolean = false
    ) {
        if (identifyJob?.isActive == true || _visionState.value is VisionState.Loading) {
            return
        }

        lastAttemptedBitmap = bitmap
        lastDetectedBarcode = ""

        identifyJob = viewModelScope.launch {
            _visionState.value = VisionState.Loading(message = "Reading barcode locally…")
            try {
                val rawBarcode = runCatching { barcodeReader(bitmap) }.getOrNull().orEmpty()
                val detectedBarcode = ProductScanMatcher.normalizeBarcode(rawBarcode)
                lastDetectedBarcode = detectedBarcode

                // 1. Local-first barcode lookup
                if (detectedBarcode.isNotEmpty()) {
                    _visionState.value = VisionState.Loading(
                        message = "Checking inventory for $detectedBarcode…",
                        detectedBarcode = detectedBarcode
                    )
                    val localMatch = ProductScanMatcher.findByBarcode(products, detectedBarcode)
                    if (localMatch != null) {
                        _visionState.value = VisionState.Success(
                            ScanResultPayload(
                                identified = ProductScanMatcher.productToIdentified(localMatch),
                                matchKind = ScanMatchKind.EXACT_BARCODE,
                                matchedProduct = localMatch,
                                usedAi = false
                            )
                        )
                        return@launch
                    }

                    // 2. Repeated-scan cache hit by barcode (session + persistent cache)
                    if (!forceRefresh) {
                        val cachedByBarcode = barcodeCache[detectedBarcode]
                            ?: recognitionCacheStore?.findByBarcode(detectedBarcode)?.also {
                                barcodeCache[detectedBarcode] = it
                            }
                        if (cachedByBarcode != null) {
                            emitMatchedResult(products, cachedByBarcode, usedAi = false, fingerprint = 0L)
                            return@launch
                        }
                    }
                }

                // 3. Repeated-scan cache hit by bitmap fingerprint (session + persistent cache)
                val fingerprint = computeBitmapFingerprint(bitmap)
                if (!forceRefresh && fingerprint != 0L) {
                    val cachedByImage = imageCache[fingerprint]
                        ?: recognitionCacheStore?.findByFingerprint(fingerprint)?.also {
                            imageCache[fingerprint] = it
                        }
                    if (cachedByImage != null) {
                        val merged = if (detectedBarcode.isNotEmpty()) {
                            cachedByImage.copy(skuHint = detectedBarcode)
                        } else {
                            cachedByImage
                        }
                        emitMatchedResult(products, merged, usedAi = false, fingerprint = fingerprint)
                        return@launch
                    }
                }

                // 4. Fail fast if offline
                if (!isOnline) {
                    _visionState.value = VisionState.Error(
                        message = if (detectedBarcode.isNotEmpty()) {
                            "Internet required for AI recognition: barcode $detectedBarcode isn't in your local inventory or cache yet. Connect online or tap Add Manually."
                        } else {
                            "Internet is required for AI photo recognition of new products. Connect to the internet, or scan an existing barcode / add manually."
                        },
                        detectedBarcode = detectedBarcode,
                        isOffline = true,
                        canRetry = true
                    )
                    return@launch
                }

                // 5. Call AI only for genuinely unknown / un-cached products
                runAiPipeline(
                    bitmap = bitmap,
                    detectedBarcode = detectedBarcode,
                    products = products,
                    fingerprint = fingerprint
                )
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (_visionState.value is VisionState.Loading) {
                    _visionState.value = VisionState.Idle
                }
            }
        }
    }

    private fun launchAiIdentification(
        bitmap: Bitmap,
        detectedBarcode: String,
        products: List<Product>,
        fingerprint: Long
    ) {
        identifyJob = viewModelScope.launch {
            try {
                runAiPipeline(
                    bitmap = bitmap,
                    detectedBarcode = detectedBarcode,
                    products = products,
                    fingerprint = fingerprint
                )
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (_visionState.value is VisionState.Loading) {
                    _visionState.value = VisionState.Idle
                }
            }
        }
    }

    private suspend fun runAiPipeline(
        bitmap: Bitmap,
        detectedBarcode: String,
        products: List<Product>,
        fingerprint: Long
    ) {
        _visionState.value = VisionState.Loading(
            message = if (detectedBarcode.isNotEmpty()) {
                "New barcode $detectedBarcode — identifying product…"
            } else {
                "Identifying product, MRP & expiry…"
            },
            detectedBarcode = detectedBarcode
        )
        try {
            val aiRaw = withTimeout(aiTimeoutMs) {
                aiRepository.identifyProductFromBitmap(bitmap)
            }
            val finalBarcode = detectedBarcode.ifEmpty {
                ProductScanMatcher.normalizeBarcode(aiRaw.skuHint)
            }
            val identified = aiRaw.copy(skuHint = finalBarcode)

            // Check local match again in case AI extracted a barcode ML Kit missed
            if (finalBarcode.isNotEmpty()) {
                val lateBarcodeMatch = ProductScanMatcher.findByBarcode(products, finalBarcode)
                if (lateBarcodeMatch != null) {
                    _visionState.value = VisionState.Success(
                        ScanResultPayload(
                            identified = identified.copy(skuHint = lateBarcodeMatch.sku.ifBlank { finalBarcode }),
                            matchKind = ScanMatchKind.EXACT_BARCODE,
                            matchedProduct = lateBarcodeMatch,
                            usedAi = true
                        )
                    )
                    return
                }
            }

            if (identified.name.isBlank()) {
                _visionState.value = VisionState.Error(
                    message = if (finalBarcode.isNotEmpty()) {
                        "Read barcode $finalBarcode, but packaging text was blurry or unreadable. Retry with a clearer photo or add manually."
                    } else {
                        val reason = identified.notes.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                        "Photo looks blurry or unreadable$reason. Retake/crop closer to the front label or add manually."
                    },
                    detectedBarcode = finalBarcode,
                    canRetry = true
                )
                return
            }

            cacheResult(finalBarcode, fingerprint, identified)
            emitMatchedResult(products, identified, usedAi = true, fingerprint = fingerprint)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Vision identification timed out", e)
            _visionState.value = VisionState.Error(
                message = if (detectedBarcode.isNotEmpty()) {
                    "Timed out reading label for $detectedBarcode. Tap Retry or Add Manually."
                } else {
                    "Reading that photo took too long. Please retry or add manually."
                },
                detectedBarcode = detectedBarcode,
                isTimeout = true,
                canRetry = true
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Vision identification failed", e)
            _visionState.value = VisionState.Error(
                message = friendlyAiErrorMessage(e, isVision = true),
                detectedBarcode = detectedBarcode,
                isOffline = isOfflineException(e),
                isTimeout = isTimeoutException(e),
                canRetry = true
            )
        }
    }

    private fun cacheResult(barcode: String, fingerprint: Long, identified: IdentifiedProduct) {
        if (barcode.isNotEmpty()) {
            barcodeCache[barcode] = identified
            while (barcodeCache.size > MAX_CACHE_ENTRIES) {
                val eldest = barcodeCache.keys.firstOrNull() ?: break
                barcodeCache.remove(eldest)
            }
        }
        if (fingerprint != 0L) {
            imageCache[fingerprint] = identified
            while (imageCache.size > MAX_CACHE_ENTRIES) {
                val eldest = imageCache.keys.firstOrNull() ?: break
                imageCache.remove(eldest)
            }
        }
        recognitionCacheStore?.put(barcode, fingerprint, identified)
    }

    private fun emitMatchedResult(
        products: List<Product>,
        identified: IdentifiedProduct,
        usedAi: Boolean,
        fingerprint: Long
    ) {
        val matchResult = ProductScanMatcher.matchScannedProduct(products, identified)
        val payload = when (matchResult) {
            is ScanMatchResult.ExactBarcodeMatch -> ScanResultPayload(
                identified = identified.copy(skuHint = matchResult.normalizedBarcode),
                matchKind = ScanMatchKind.EXACT_BARCODE,
                matchedProduct = matchResult.product,
                usedAi = usedAi,
                bitmapFingerprint = fingerprint
            )
            is ScanMatchResult.PossibleNameMatch -> ScanResultPayload(
                identified = identified,
                matchKind = ScanMatchKind.POSSIBLE_NAME,
                matchedProduct = matchResult.candidate,
                usedAi = usedAi,
                bitmapFingerprint = fingerprint
            )
            is ScanMatchResult.NewProduct -> ScanResultPayload(
                identified = identified,
                matchKind = ScanMatchKind.NEW_PRODUCT,
                matchedProduct = null,
                usedAi = usedAi,
                bitmapFingerprint = fingerprint
            )
        }
        _visionState.value = VisionState.Success(payload)
    }

    fun cancelScan() {
        identifyJob?.cancel()
        identifyJob = null
        _visionState.value = VisionState.Idle
    }

    fun retryLastScan(products: List<Product>, isOnline: Boolean) {
        val bmp = lastAttemptedBitmap
        val barcode = lastDetectedBarcode
        _visionState.value = VisionState.Idle
        if (bmp != null) {
            identifyProduct(bmp, products = products, isOnline = isOnline, forceRefresh = true)
        } else if (barcode.isNotEmpty()) {
            handleLiveBarcode(barcode, frameBitmap = null, products = products, isOnline = isOnline)
        }
    }

    fun resetVision() {
        identifyJob?.cancel()
        identifyJob = null
        _visionState.value = VisionState.Idle
    }

    private fun computeBitmapFingerprint(bitmap: Bitmap): Long = runCatching {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return@runCatching 0L
        var hash = (w.toLong() shl 32) xor h.toLong()
        val steps = 6
        for (sy in 0 until steps) {
            val y = ((sy + 0.5f) * h / steps).toInt().coerceIn(0, h - 1)
            for (sx in 0 until steps) {
                val x = ((sx + 0.5f) * w / steps).toInt().coerceIn(0, w - 1)
                hash = hash * 31L + bitmap.getPixel(x, y).toLong()
            }
        }
        if (hash == 0L) 1L else hash
    }.getOrDefault(0L)

    private fun isOfflineException(error: Throwable): Boolean {
        val causes = generateSequence(error) { it.cause }.toList()
        val msg = causes.joinToString(" ") { it.message.orEmpty() }.lowercase()
        return causes.any { it is UnknownHostException || it is ConnectException || it is IOException } ||
            "unable to resolve host" in msg ||
            "no internet" in msg ||
            "offline" in msg ||
            "network" in msg
    }

    private fun isTimeoutException(error: Throwable): Boolean {
        val causes = generateSequence(error) { it.cause }.toList()
        val msg = causes.joinToString(" ") { it.message.orEmpty() }.lowercase()
        return causes.any { it is RequestTimeoutException || it is SocketTimeoutException || it is TimeoutCancellationException } ||
            "timeout" in msg ||
            "timed out" in msg ||
            "deadline exceeded" in msg
    }

    private fun friendlyAiErrorMessage(error: Exception, isVision: Boolean): String {
        val causes = generateSequence<Throwable>(error) { it.cause }.toList()
        val combinedMessage = causes.joinToString(" ") { it.message.orEmpty() }.lowercase()

        return when {
            causes.any { it is QuotaExceededException } ||
                "429" in combinedMessage ||
                "quota" in combinedMessage ||
                "rate limit" in combinedMessage ||
                "resource_exhausted" in combinedMessage ||
                "resource exhausted" in combinedMessage ||
                "too many requests" in combinedMessage -> {
                if (isVision) {
                    "Photo AI is busy right now. Please try again in a minute."
                } else {
                    "The assistant is busy right now. Please try again in a minute."
                }
            }

            isTimeoutException(error) -> {
                if (isVision) {
                    "Reading that photo took too long. Please check your connection and try again."
                } else {
                    "That took too long. Please check your connection and try again."
                }
            }

            isOfflineException(error) || "connection" in combinedMessage -> {
                if (isVision) {
                    "Can't scan this photo right now. Please check your internet connection and try again."
                } else {
                    "Can't reach the assistant right now. Please check your internet connection and try again."
                }
            }

            "app check" in combinedMessage ||
                "attestation" in combinedMessage ||
                "appcheck" in combinedMessage -> {
                if (BuildConfig.DEBUG) {
                    Log.w(
                        TAG,
                        "App Check rejected in debug build. Open Logcat and filter by " +
                            "'DebugAppCheckProvider' or 'AppCheckInit' to copy the debug token, " +
                            "then add it in Firebase Console > App Check > Apps > Manage debug tokens."
                    )
                }
                if (isVision) {
                    "Photo AI couldn't verify this app right now. Please try again in a moment."
                } else {
                    "The assistant couldn't verify this app right now. Please try again in a moment."
                }
            }

            causes.any { it is ServerException } ||
                "401" in combinedMessage ||
                "403" in combinedMessage ||
                "503" in combinedMessage ||
                "504" in combinedMessage ||
                "unauthorized" in combinedMessage ||
                "unauthenticated" in combinedMessage ||
                "permission" in combinedMessage ||
                "unavailable" in combinedMessage ||
                "overloaded" in combinedMessage -> {
                if (isVision) {
                    "Photo AI is temporarily unavailable. Please try again shortly."
                } else {
                    "The assistant is temporarily unavailable. Please try again shortly."
                }
            }

            isVision -> "Couldn't read that photo right now. Please try again with a clearer shot."
            else -> "Sorry, the assistant couldn't answer right now. Please try again in a moment."
        }
    }
}
