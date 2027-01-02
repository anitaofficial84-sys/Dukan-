package com.example.core

import com.example.data.AppPrivateImageStore
import com.example.data.IdentifiedProduct
import com.example.data.Product
import com.example.data.ProductPhotoEntity

enum class PhotoMatchReason {
    EXACT_BARCODE,
    EXACT_PHOTO_HASH,
    VISUAL_SIMILARITY,
    NAME_BRAND_PACK,
    OCR_TOKEN_OVERLAP
}

data class PhotoMatchCandidate(
    val product: Product,
    val score: Double, // 0.0..1.0
    val confidenceLabel: String, // HIGH | MEDIUM | LOW
    val reason: PhotoMatchReason,
    val reasonText: String
)

sealed interface PhotoSellValidationResult {
    data class Valid(
        val product: Product,
        val qty: Double,
        val unitSellingPrice: Double,
        val lineTotal: Double
    ) : PhotoSellValidationResult

    data class Invalid(val message: String) : PhotoSellValidationResult
}

/**
 * Pure, testable matching & validation engine for Module 1 (Photo Selling).
 * Priority: Exact Barcode -> Exact Saved Photo Hash -> Visual Signature -> Product Name/Brand/Pack -> OCR Token Overlap.
 * Never fabricates selling prices or silently creates new products.
 */
object PhotoMatchEngine {
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "net", "wt", "weight", "mrp", "rs", "inr",
        "best", "before", "expiry", "exp", "mfd", "mfg", "batch", "pack", "new", "india",
        "ltd", "pvt", "inc", "free", "extra", "off", "save", "only", "incl", "taxes", "all"
    )

    fun rankCandidates(
        products: List<Product>,
        savedPhotos: List<ProductPhotoEntity>,
        detectedBarcode: String = "",
        photoSha256: String = "",
        visualSignature: String = "",
        ocrText: String = "",
        identifiedHint: IdentifiedProduct? = null,
        maxResults: Int = 6
    ): List<PhotoMatchCandidate> {
        if (products.isEmpty()) return emptyList()
        val productsById = products.associateBy { it.id }
        val bestByProductId = linkedMapOf<String, PhotoMatchCandidate>()

        fun recordCandidate(candidate: PhotoMatchCandidate) {
            val existing = bestByProductId[candidate.product.id]
            if (existing == null || candidate.score > existing.score) {
                bestByProductId[candidate.product.id] = candidate
            }
        }

        // 1. Exact barcode match (highest confidence)
        val normBarcode = ProductScanMatcher.normalizeBarcode(detectedBarcode.ifBlank { identifiedHint?.skuHint.orEmpty() })
        if (normBarcode.isNotEmpty()) {
            val matched = ProductScanMatcher.findByBarcode(products, normBarcode)
            if (matched != null) {
                recordCandidate(
                    PhotoMatchCandidate(
                        product = matched,
                        score = 1.0,
                        confidenceLabel = "HIGH",
                        reason = PhotoMatchReason.EXACT_BARCODE,
                        reasonText = "Exact barcode match ($normBarcode)"
                    )
                )
            }
        }

        // 2. Exact saved product photo SHA-256 hash match
        if (photoSha256.isNotBlank()) {
            savedPhotos
                .filter { it.sha256Hash.equals(photoSha256, ignoreCase = true) }
                .forEach { photo ->
                    val prod = productsById[photo.productId] ?: return@forEach
                    recordCandidate(
                        PhotoMatchCandidate(
                            product = prod,
                            score = 0.98,
                            confidenceLabel = "HIGH",
                            reason = PhotoMatchReason.EXACT_PHOTO_HASH,
                            reasonText = "Matches saved catalog photo"
                        )
                    )
                }
        }

        // 3. Visual signature similarity against saved catalog photos
        if (visualSignature.isNotBlank() && savedPhotos.isNotEmpty()) {
            savedPhotos.forEach { photo ->
                if (photo.visualSignature.isBlank()) return@forEach
                val prod = productsById[photo.productId] ?: return@forEach
                val sim = AppPrivateImageStore.visualSimilarityScore(visualSignature, photo.visualSignature)
                if (sim >= 0.72) {
                    val label = when {
                        sim >= 0.88 -> "HIGH"
                        sim >= 0.78 -> "MEDIUM"
                        else -> "LOW"
                    }
                    recordCandidate(
                        PhotoMatchCandidate(
                            product = prod,
                            score = (sim * 0.94).coerceIn(0.65, 0.94),
                            confidenceLabel = label,
                            reason = PhotoMatchReason.VISUAL_SIMILARITY,
                            reasonText = "Visual photo match (${(sim * 100).toInt()}%)"
                        )
                    )
                }
            }
        }

        // 4. Structured AI/hint match by name, brand, pack size
        if (identifiedHint != null && identifiedHint.name.isNotBlank()) {
            val possible = ProductScanMatcher.findPossibleNameMatch(
                products = products,
                name = identifiedHint.name,
                variant = identifiedHint.variant,
                brand = identifiedHint.brand,
                packSize = identifiedHint.packSize
            )
            if (possible != null) {
                val baseScore = when (identifiedHint.confidence.uppercase()) {
                    "HIGH" -> 0.90
                    "MEDIUM" -> 0.78
                    else -> 0.62
                }
                recordCandidate(
                    PhotoMatchCandidate(
                        product = possible,
                        score = baseScore,
                        confidenceLabel = identifiedHint.confidence.uppercase().ifBlank { "MEDIUM" },
                        reason = PhotoMatchReason.NAME_BRAND_PACK,
                        reasonText = "Name/brand/pack match"
                    )
                )
            }
        }

        // 5. OCR token overlap across product name, brand, variant, category, SKU
        val combinedText = listOfNotNull(
            ocrText,
            identifiedHint?.name,
            identifiedHint?.brand,
            identifiedHint?.packSize,
            identifiedHint?.variant
        ).filter { it.isNotBlank() }.joinToString(" ")

        val queryTokens = tokenizeMeaningful(combinedText)
        val queryPack = ProductScanMatcher.extractNormalizedPackSize(combinedText)

        if (queryTokens.isNotEmpty()) {
            products.forEach { prod ->
                val prodTokens = tokenizeMeaningful("${prod.name} ${prod.brand} ${prod.variant}")
                if (prodTokens.isEmpty()) return@forEach

                val nameTokens = tokenizeMeaningful(prod.name)
                val overlap = prodTokens.intersect(queryTokens)
                if (overlap.isEmpty()) return@forEach

                val coverageOfProduct = overlap.size.toDouble() / prodTokens.size.toDouble()
                val nameCoverage = if (nameTokens.isNotEmpty()) {
                    nameTokens.intersect(queryTokens).size.toDouble() / nameTokens.size.toDouble()
                } else 0.0

                // Boost when pack size matches; lightly penalize when both have conflicting pack sizes
                val prodPack = ProductScanMatcher.extractNormalizedPackSize(prod.variant, prod.name)
                val packAdjustment = when {
                    queryPack.isNotEmpty() && prodPack.isNotEmpty() && queryPack == prodPack -> 0.12
                    queryPack.isNotEmpty() && prodPack.isNotEmpty() && queryPack != prodPack -> -0.18
                    else -> 0.0
                }

                // Require meaningful signal so single generic tokens don't flood false positives
                val rawScore = (coverageOfProduct * 0.52 + nameCoverage * 0.36 + packAdjustment)
                val enoughSignal = overlap.size >= 2 || (prodTokens.size == 1 && nameCoverage == 1.0 && overlap.first().length >= 4)
                if (enoughSignal && rawScore >= 0.42) {
                    val capped = rawScore.coerceIn(0.42, 0.89)
                    val label = when {
                        capped >= 0.78 -> "HIGH"
                        capped >= 0.60 -> "MEDIUM"
                        else -> "LOW"
                    }
                    recordCandidate(
                        PhotoMatchCandidate(
                            product = prod,
                            score = capped,
                            confidenceLabel = label,
                            reason = PhotoMatchReason.OCR_TOKEN_OVERLAP,
                            reasonText = "Matched text: ${overlap.take(3).joinToString(", ")}"
                        )
                    )
                }
            }
        }

        return bestByProductId.values
            .sortedWith(compareByDescending<PhotoMatchCandidate> { it.score }.thenBy { it.product.name.lowercase() })
            .take(maxResults.coerceAtLeast(1))
    }

    /**
     * Validates a confirmed Photo-to-Bill selection before routing into the existing POS cart.
     */
    fun validatePhotoSellSelection(
        product: Product,
        requestedQty: Double,
        existingCartQty: Double = 0.0
    ): PhotoSellValidationResult {
        if (product.id.isBlank()) {
            return PhotoSellValidationResult.Invalid("Selected product is invalid.")
        }
        if (requestedQty.isNaN() || requestedQty <= 0.0) {
            return PhotoSellValidationResult.Invalid("Quantity must be greater than 0.")
        }
        if (product.sellingPrice <= 0.0) {
            return PhotoSellValidationResult.Invalid(
                "Selling price is missing for ${product.name}. Update inventory price before billing."
            )
        }
        val combinedQty = roundTwo(existingCartQty + requestedQty)
        if (product.stockQty <= 0.0) {
            return PhotoSellValidationResult.Invalid("${product.name} is out of stock (0 ${product.unit}).")
        }
        if (combinedQty > product.stockQty + 1e-6) {
            val remaining = roundTwo((product.stockQty - existingCartQty).coerceAtLeast(0.0))
            return PhotoSellValidationResult.Invalid(
                "Insufficient stock for ${product.name}. Available to add: $remaining ${product.unit}."
            )
        }
        val unitPrice = roundTwo(product.sellingPrice)
        return PhotoSellValidationResult.Valid(
            product = product,
            qty = roundTwo(requestedQty),
            unitSellingPrice = unitPrice,
            lineTotal = roundTwo(unitPrice * requestedQty)
        )
    }

    private fun tokenizeMeaningful(raw: String): Set<String> {
        val norm = ProductScanMatcher.normalizeName(raw)
        if (norm.isBlank()) return emptySet()
        return norm.split(" ")
            .filter { it.length >= 2 && it !in STOP_WORDS && !it.all { ch -> ch.isDigit() } }
            .toSet()
    }
}
