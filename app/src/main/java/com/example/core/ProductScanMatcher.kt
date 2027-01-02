package com.example.core

import com.example.data.IdentifiedProduct
import com.example.data.Product

enum class ScanMatchKind {
    EXACT_BARCODE,
    POSSIBLE_NAME,
    NEW_PRODUCT
}

sealed interface ScanMatchResult {
    data class ExactBarcodeMatch(
        val product: Product,
        val normalizedBarcode: String
    ) : ScanMatchResult

    data class PossibleNameMatch(
        val candidate: Product,
        val identified: IdentifiedProduct
    ) : ScanMatchResult

    data class NewProduct(
        val identified: IdentifiedProduct
    ) : ScanMatchResult
}

object ProductScanMatcher {
    private val STRIP_BARCODE_REGEX = Regex("[\\s\\-_]+")
    private val NON_ALNUM_SPACE_REGEX = Regex("[^a-z0-9\\s]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val PACK_SIZE_REGEX = Regex(
        """(\d+(?:\.\d+)?)\s*(kg|kgs|kilo|g|gm|gms|gram|grams|ml|l|ltr|litre|litres|pcs|pc|piece|pieces|pkt|pkts|pack|packs|box|btl|bottle|tab|tabs|cap|caps)\b""",
        RegexOption.IGNORE_CASE
    )

    fun normalizeBarcode(raw: String): String {
        val cleaned = raw.trim().replace(STRIP_BARCODE_REGEX, "")
        if (cleaned.length < 4) return ""
        return cleaned
    }

    fun barcodesMatch(a: String, b: String): Boolean {
        val na = normalizeBarcode(a)
        val nb = normalizeBarcode(b)
        if (na.isEmpty() || nb.isEmpty()) return false
        if (na.equals(nb, ignoreCase = true)) return true

        // Support UPC-A (12 digits) <-> EAN-13 leading-zero equivalence (13 digits)
        if (na.all { it.isDigit() } && nb.all { it.isDigit() } &&
            na.length in 12..14 && nb.length in 12..14
        ) {
            val ca = na.trimStart('0')
            val cb = nb.trimStart('0')
            if (ca.isNotEmpty() && ca == cb) return true
        }
        return false
    }

    fun findByBarcode(
        products: List<Product>,
        rawBarcode: String,
        excludeProductId: String = ""
    ): Product? {
        val normalized = normalizeBarcode(rawBarcode)
        if (normalized.isEmpty()) return null
        return products.firstOrNull { product ->
            product.id != excludeProductId &&
                product.sku.isNotBlank() &&
                barcodesMatch(product.sku, normalized)
        }
    }

    fun hasDuplicateBarcodeConflict(
        products: List<Product>,
        candidateSku: String,
        editingProductId: String
    ): Product? = findByBarcode(products, candidateSku, excludeProductId = editingProductId)

    fun normalizeName(raw: String): String =
        raw.lowercase()
            .replace(NON_ALNUM_SPACE_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    fun extractNormalizedPackSize(vararg sources: String): String {
        val combined = sources.filter { it.isNotBlank() }.joinToString(" ")
        val match = PACK_SIZE_REGEX.find(combined) ?: return ""
        val numRaw = match.groupValues[1]
        val numClean = if (numRaw.contains('.')) numRaw.trimEnd('0').trimEnd('.') else numRaw
        val unitClean = when (match.groupValues[2].lowercase()) {
            "kg", "kgs", "kilo" -> "kg"
            "g", "gm", "gms", "gram", "grams" -> "g"
            "ml" -> "ml"
            "l", "ltr", "litre", "litres" -> "l"
            "pc", "pcs", "piece", "pieces" -> "pcs"
            "pkt", "pkts", "pack", "packs" -> "pkt"
            "btl", "bottle" -> "btl"
            "tab", "tabs" -> "tabs"
            "cap", "caps" -> "caps"
            else -> match.groupValues[2].lowercase()
        }
        return "$numClean$unitClean"
    }

    private fun stripPackSizeTokens(raw: String): String =
        normalizeName(PACK_SIZE_REGEX.replace(raw, " "))

    fun buildProductSignature(name: String, brand: String, packSize: String): String {
        val base = stripPackSizeTokens(name)
        if (base.isEmpty()) return ""
        val normBrand = normalizeName(brand)
        val normPack = extractNormalizedPackSize(packSize, name)
        return "$normBrand|$base|$normPack"
    }

    private fun arePackSizesCompatible(
        candidate: Product,
        targetVariant: String,
        targetName: String
    ): Boolean {
        val candPack = extractNormalizedPackSize(candidate.variant, candidate.name)
        val targetPack = extractNormalizedPackSize(targetVariant, targetName)
        if (candPack.isNotEmpty() && targetPack.isNotEmpty()) {
            return candPack == targetPack
        }
        val candVarNorm = normalizeName(candidate.variant)
        val targetVarNorm = normalizeName(targetVariant)
        if (candVarNorm.isNotEmpty() && targetVarNorm.isNotEmpty()) {
            return candVarNorm == targetVarNorm
        }
        return true
    }

    private fun areBrandsCompatible(candidateBrand: String, targetBrand: String): Boolean {
        val cb = normalizeName(candidateBrand)
        val tb = normalizeName(targetBrand)
        if (cb.isEmpty() || tb.isEmpty()) return true
        return cb == tb || cb.contains(tb) || tb.contains(cb)
    }

    fun findPossibleNameMatch(
        products: List<Product>,
        name: String,
        variant: String = "",
        brand: String = "",
        packSize: String = "",
        excludeProductId: String = ""
    ): Product? {
        val targetName = normalizeName(name)
        if (targetName.isEmpty()) return null
        val mergedTargetVariant = listOf(packSize, variant).filter { it.isNotBlank() }.joinToString(" ")
        val targetBaseName = stripPackSizeTokens(name)
        val targetFullWithBrand = if (brand.isNotBlank() && !targetBaseName.contains(normalizeName(brand))) {
            normalizeName("$brand $targetBaseName")
        } else {
            targetBaseName
        }

        // Priority 1: Exact normalized name (or base name + brand) WITH compatible pack size/variant
        val exactNameMatches = products.filter { candidate ->
            if (candidate.id == excludeProductId) return@filter false
            if (!areBrandsCompatible(candidate.brand, brand)) return@filter false
            if (!arePackSizesCompatible(candidate, mergedTargetVariant, name)) return@filter false

            val candNorm = normalizeName(candidate.name)
            val candBase = stripPackSizeTokens(candidate.name)
            val candWithBrand = if (candidate.brand.isNotBlank() && !candBase.contains(normalizeName(candidate.brand))) {
                normalizeName("${candidate.brand} $candBase")
            } else {
                candBase
            }
            candNorm == targetName ||
                (candBase.isNotEmpty() && candBase == targetBaseName) ||
                (candWithBrand.isNotEmpty() && candWithBrand == targetFullWithBrand)
        }
        if (exactNameMatches.isNotEmpty()) {
            val targetVarNorm = normalizeName(mergedTargetVariant)
            return exactNameMatches.firstOrNull {
                val v = normalizeName(it.variant)
                targetVarNorm.isEmpty() || v.isEmpty() || v == targetVarNorm
            } ?: exactNameMatches.first()
        }

        // Priority 2: High token overlap (>= 0.85 Jaccard with >= 2 tokens) & compatible brand/pack size
        val targetTokens = targetFullWithBrand.split(" ").filter { it.length >= 2 }.toSet()
        if (targetTokens.size < 2) return null

        var bestMatch: Product? = null
        var bestScore = 0.0
        for (product in products) {
            if (product.id == excludeProductId) continue
            if (!areBrandsCompatible(product.brand, brand)) continue
            if (!arePackSizesCompatible(product, mergedTargetVariant, name)) continue

            val candBase = stripPackSizeTokens(product.name)
            val candFull = if (product.brand.isNotBlank() && !candBase.contains(normalizeName(product.brand))) {
                normalizeName("${product.brand} $candBase")
            } else {
                candBase
            }
            val candidateTokens = candFull.split(" ").filter { it.length >= 2 }.toSet()
            if (candidateTokens.size < 2) continue

            val intersection = targetTokens.intersect(candidateTokens).size
            val union = targetTokens.union(candidateTokens).size
            if (union == 0) continue
            val score = intersection.toDouble() / union.toDouble()
            if (score >= 0.85 && score > bestScore) {
                bestScore = score
                bestMatch = product
            }
        }
        return bestMatch
    }

    fun matchScannedProduct(
        products: List<Product>,
        identified: IdentifiedProduct
    ): ScanMatchResult {
        val barcode = normalizeBarcode(identified.skuHint)
        if (barcode.isNotEmpty()) {
            val barcodeMatch = findByBarcode(products, barcode)
            if (barcodeMatch != null) {
                return ScanMatchResult.ExactBarcodeMatch(barcodeMatch, barcode)
            }
        }
        val possibleName = findPossibleNameMatch(
            products = products,
            name = identified.name,
            variant = identified.variant,
            brand = identified.brand,
            packSize = identified.packSize
        )
        if (possibleName != null) {
            return ScanMatchResult.PossibleNameMatch(possibleName, identified)
        }
        return ScanMatchResult.NewProduct(identified)
    }

    fun productToIdentified(product: Product): IdentifiedProduct =
        IdentifiedProduct(
            name = product.name,
            brand = product.brand,
            category = product.category,
            variant = product.variant,
            unit = product.unit,
            estimatedMrp = product.mrp,
            gstPercent = product.gstPercent,
            skuHint = product.sku,
            expiryDate = product.expiryDate,
            batchNo = product.batchNo,
            packSize = extractNormalizedPackSize(product.variant, product.name),
            confidence = "HIGH"
        )

    fun mergeUpdateSafely(
        existing: Product,
        addStockQty: Double,
        editedPurchasePrice: Double?,
        editedSellingPrice: Double?,
        editedMrp: Double?,
        editedMinStock: Double?,
        editedSku: String,
        editedExpiry: String,
        editedBatch: String,
        editedSupplierId: String,
        editedSupplierName: String
    ): Product {
        val resolvedSell = editedSellingPrice?.takeIf { it > 0.0 } ?: existing.sellingPrice
        val resolvedCost = editedPurchasePrice?.takeIf { it > 0.0 } ?: existing.purchasePrice
        val resolvedMrp = editedMrp?.takeIf { it > 0.0 } ?: existing.mrp
        return existing.copy(
            stockQty = roundTwo((existing.stockQty + addStockQty.coerceAtLeast(0.0)).coerceAtLeast(0.0)),
            minStock = editedMinStock?.coerceAtLeast(0.0) ?: existing.minStock,
            purchasePrice = resolvedCost,
            sellingPrice = resolvedSell,
            mrp = resolvedMrp,
            sku = editedSku.trim().ifEmpty { existing.sku },
            expiryDate = editedExpiry.trim().ifEmpty { existing.expiryDate },
            batchNo = editedBatch.trim().ifEmpty { existing.batchNo },
            supplierId = editedSupplierId.ifEmpty { existing.supplierId },
            supplierName = editedSupplierName.ifEmpty { existing.supplierName },
            priceHistory = existing.priceHistory
        )
    }
}
