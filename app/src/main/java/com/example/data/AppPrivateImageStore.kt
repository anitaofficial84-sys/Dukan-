package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.os.Build
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max

data class StoredImageInfo(
    val relativePath: String,
    val absoluteFile: File,
    val sha256Hash: String,
    val visualSignature: String,
    val widthPx: Int,
    val heightPx: Int,
    val fileSizeBytes: Long
)

/**
 * Manages product & notebook photographs inside app-private local storage with:
 * - Zero broad storage permissions
 * - SHA-256 content deduplication (never writes identical duplicate files twice)
 * - Compact perceptual 8x8 luminance/color signature for local image-assisted matching
 * - Path traversal protection when resolving relative paths
 * - Safe image rotation, crop, and readability enhancement for handwritten notebook scans
 */
class AppPrivateImageStore(context: Context) {
    private val rootDir: File = File(context.applicationContext.filesDir, "dukan_media").apply { mkdirs() }
    val productsDir: File = File(rootDir, "products").apply { mkdirs() }
    val notebooksDir: File = File(rootDir, "notebooks").apply { mkdirs() }
    val signaturesDir: File = File(rootDir, "signatures").apply { mkdirs() }

    fun saveProductBitmap(bitmap: Bitmap, maxDimensionPx: Int = 1280, quality: Int = 84): StoredImageInfo =
        saveBitmapInternal(bitmap, subDir = "products", targetDir = productsDir, maxDimensionPx = maxDimensionPx, quality = quality)

    fun saveNotebookOriginalBitmap(bitmap: Bitmap, maxDimensionPx: Int = 1800, quality: Int = 88): StoredImageInfo =
        saveBitmapInternal(bitmap, subDir = "notebooks", targetDir = notebooksDir, maxDimensionPx = maxDimensionPx, quality = quality)

    fun saveNotebookProcessedBitmap(bitmap: Bitmap, maxDimensionPx: Int = 1800, quality: Int = 88): StoredImageInfo =
        saveBitmapInternal(bitmap, subDir = "notebooks", targetDir = notebooksDir, maxDimensionPx = maxDimensionPx, quality = quality)

    fun saveSignatureBitmap(bitmap: Bitmap, maxDimensionPx: Int = 1024): StoredImageInfo {
        val scaled = downscaleIfNeeded(bitmap, maxDimensionPx)
        try {
            val pngBytes = ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }
            val sha256 = sha256Hex(pngBytes)
            val fileName = "sig_${sha256.take(24)}.png"
            val destFile = File(signaturesDir, fileName)
            if (!destFile.exists()) {
                destFile.outputStream().use { it.write(pngBytes) }
            }
            return StoredImageInfo(
                relativePath = "signatures/$fileName",
                absoluteFile = destFile,
                sha256Hash = sha256,
                visualSignature = "",
                widthPx = scaled.width,
                heightPx = scaled.height,
                fileSizeBytes = destFile.length()
            )
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    private fun saveBitmapInternal(
        bitmap: Bitmap,
        subDir: String,
        targetDir: File,
        maxDimensionPx: Int,
        quality: Int
    ): StoredImageInfo {
        val scaled = downscaleIfNeeded(bitmap, maxDimensionPx)
        try {
            val jpegBytes = ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(50, 95), out)
                out.toByteArray()
            }
            val sha256 = sha256Hex(jpegBytes)
            val fileName = "img_${sha256.take(24)}.jpg"
            val destFile = File(targetDir, fileName)
            if (!destFile.exists()) {
                destFile.outputStream().use { it.write(jpegBytes) }
            }
            val sig = computeVisualSignature(scaled)
            return StoredImageInfo(
                relativePath = "$subDir/$fileName",
                absoluteFile = destFile,
                sha256Hash = sha256,
                visualSignature = sig,
                widthPx = scaled.width,
                heightPx = scaled.height,
                fileSizeBytes = destFile.length()
            )
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    fun resolveSafeFile(relativePath: String): File? {
        if (relativePath.isBlank() || relativePath.contains("..")) return null
        val candidate = File(rootDir, relativePath).canonicalFile
        val rootCanonical = rootDir.canonicalFile
        return if (candidate.path.startsWith(rootCanonical.path + File.separator)) candidate else null
    }

    fun loadBitmap(relativePath: String): Bitmap? = loadBitmapSampled(relativePath, maxDimensionPx = 1800)

    fun loadBitmapSampled(relativePath: String, maxDimensionPx: Int): Bitmap? {
        val file = resolveSafeFile(relativePath) ?: return null
        if (!file.exists()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@runCatching null
            val scaled = downscaleIfNeeded(decoded, maxDimensionPx)
            if (scaled !== decoded && !decoded.isRecycled) decoded.recycle()
            scaled
        }.getOrNull()
    }

    fun deleteIfExists(relativePath: String): Boolean {
        val file = resolveSafeFile(relativePath) ?: return false
        return if (file.exists()) file.delete() else false
    }

    fun restoreRawBytes(relativePath: String, bytes: ByteArray): Boolean =
        restoreRawBytesVerified(relativePath, bytes, expectedSha256 = null) != null

    /**
     * Atomically writes restored image bytes via temp file + rename and verifies SHA-256 when provided.
     * Returns:
     * - `true` if a NEW file was written (caller should track for rollback if DB tx fails)
     * - `false` if an identical file already existed (never delete on rollback)
     * - `null` if path is unsafe, checksum failed, or write failed
     */
    fun restoreRawBytesVerified(
        relativePath: String,
        bytes: ByteArray,
        expectedSha256: String?
    ): Boolean? {
        if (relativePath.isBlank() || relativePath.contains("..") || relativePath.contains('\\') || relativePath.contains('\u0000')) {
            return null
        }
        val dest = resolveSafeFile(relativePath) ?: return null
        if (!expectedSha256.isNullOrBlank()) {
            val actual = sha256Hex(bytes)
            if (!actual.equals(expectedSha256, ignoreCase = true)) return null
        }
        dest.parentFile?.mkdirs()
        if (dest.exists()) {
            if (!expectedSha256.isNullOrBlank()) {
                val existingHash = runCatching { sha256Hex(dest.readBytes()) }.getOrDefault("")
                if (existingHash.equals(expectedSha256, ignoreCase = true)) return false
            } else {
                return false
            }
        }
        val tmp = File(dest.parentFile, ".tmp_${System.nanoTime()}_${dest.name}")
        return try {
            tmp.outputStream().use { out ->
                out.write(bytes)
                out.flush()
            }
            if (tmp.renameTo(dest)) {
                true
            } else {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
                true
            }
        } catch (_: Exception) {
            tmp.delete()
            null
        }
    }

    fun decodeUriToBitmap(context: Context, uri: Uri): Bitmap? =
        decodeUriToBitmapSampled(context, uri, maxDimensionPx = 1800)

    fun decodeUriToBitmapSampled(context: Context, uri: Uri, maxDimensionPx: Int): Bitmap? = runCatching {
        val safeMax = maxDimensionPx.coerceAtLeast(256)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decodedByApi28 = runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.isMutableRequired = true
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val longest = max(w, h)
                    if (longest > safeMax && w > 0 && h > 0) {
                        val ratio = safeMax.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (w * ratio).toInt().coerceAtLeast(1),
                            (h * ratio).toInt().coerceAtLeast(1)
                        )
                    }
                }
            }.getOrNull()
            if (decodedByApi28 != null && decodedByApi28.width > 0 && decodedByApi28.height > 0) {
                return@runCatching decodedByApi28
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, safeMax)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sampled = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        } ?: return@runCatching null
        val raw = downscaleIfNeeded(sampled, safeMax).also {
            if (it !== sampled && !sampled.isRecycled) sampled.recycle()
        }
        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
        val rotated = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> rotateBitmap(raw, 90)
            ExifInterface.ORIENTATION_ROTATE_180 -> rotateBitmap(raw, 180)
            ExifInterface.ORIENTATION_ROTATE_270 -> rotateBitmap(raw, 270)
            else -> raw
        }
        if (rotated !== raw && !raw.isRecycled) raw.recycle()
        rotated
    }.getOrNull()

    companion object {
        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun downscaleIfNeeded(src: Bitmap, maxDimensionPx: Int): Bitmap {
            val w = src.width
            val h = src.height
            val longest = max(w, h)
            if (longest <= maxDimensionPx || w <= 0 || h <= 0) return src
            val ratio = maxDimensionPx.toFloat() / longest.toFloat()
            val nw = (w * ratio).toInt().coerceAtLeast(1)
            val nh = (h * ratio).toInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(src, nw, nh, true)
        }

        fun rotateBitmap(src: Bitmap, degrees: Int): Bitmap {
            val norm = ((degrees % 360) + 360) % 360
            if (norm == 0) return src
            val matrix = Matrix().apply { postRotate(norm.toFloat()) }
            return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        }

        /**
         * Crops a bitmap using normalized [0f..1f] bounds so UI crop sliders stay resolution-independent.
         */
        fun cropNormalized(
            src: Bitmap,
            leftFraction: Float,
            topFraction: Float,
            rightFraction: Float,
            bottomFraction: Float
        ): Bitmap {
            val l = leftFraction.coerceIn(0f, 0.9f)
            val t = topFraction.coerceIn(0f, 0.9f)
            val r = rightFraction.coerceIn(l + 0.1f, 1f)
            val b = bottomFraction.coerceIn(t + 0.1f, 1f)
            val x = (src.width * l).toInt().coerceIn(0, src.width - 1)
            val y = (src.height * t).toInt().coerceIn(0, src.height - 1)
            val w = ((src.width * r).toInt() - x).coerceIn(1, src.width - x)
            val h = ((src.height * b).toInt() - y).coerceIn(1, src.height - y)
            return Bitmap.createBitmap(src, x, y, w, h)
        }

        /**
         * Enhances handwritten notebook legibility locally (grayscale-leaning contrast boost).
         */
        fun enhanceNotebookReadability(src: Bitmap, contrast: Float = 1.35f, brightness: Float = 12f): Bitmap {
            val out = Bitmap.createBitmap(src.width.coerceAtLeast(1), src.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val safeContrast = contrast.coerceIn(0.8f, 2.2f)
            val t = (-0.5f * safeContrast + 0.5f) * 255f + brightness
            val cm = ColorMatrix(
                floatArrayOf(
                    safeContrast, 0f, 0f, 0f, t,
                    0f, safeContrast, 0f, 0f, t,
                    0f, 0f, safeContrast, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(cm)
            }
            canvas.drawBitmap(src, 0f, 0f, paint)
            return out
        }

        /**
         * Compact 8x8 luminance difference signature (dHash) + 3-channel average color bucket
         * used for fast local duplicate/visual-candidate lookup without ML cloud calls.
         */
        fun computeInSampleSize(rawWidth: Int, rawHeight: Int, maxDimensionPx: Int): Int {
            val longest = max(rawWidth, rawHeight)
            if (longest <= maxDimensionPx || rawWidth <= 0 || rawHeight <= 0 || maxDimensionPx <= 0) return 1
            var sample = 1
            while ((longest / sample) > maxDimensionPx) {
                sample *= 2
            }
            return sample.coerceAtLeast(1)
        }

        fun computeVisualSignature(bitmap: Bitmap): String {
            return runCatching {
                val tiny = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
                try {
                    var bits = 0L
                    var rSum = 0L
                    var gSum = 0L
                    var bSum = 0L
                    var count = 0
                    for (y in 0 until 8) {
                        for (x in 0 until 8) {
                            val p1 = tiny.getPixel(x, y)
                            val p2 = tiny.getPixel(x + 1, y)
                            val l1 = 0.299 * Color.red(p1) + 0.587 * Color.green(p1) + 0.114 * Color.blue(p1)
                            val l2 = 0.299 * Color.red(p2) + 0.587 * Color.green(p2) + 0.114 * Color.blue(p2)
                            bits = (bits shl 1) or if (l1 > l2) 1L else 0L
                            rSum += Color.red(p1)
                            gSum += Color.green(p1)
                            bSum += Color.blue(p1)
                            count++
                        }
                    }
                    val rAvg = (rSum / count).toInt()
                    val gAvg = (gSum / count).toInt()
                    val bAvg = (bSum / count).toInt()
                    "${bits.toULong().toString(16).padStart(16, '0')}|$rAvg,$gAvg,$bAvg"
                } finally {
                    if (tiny !== bitmap && !tiny.isRecycled) {
                        tiny.recycle()
                    }
                }
            }.getOrDefault("")
        }

        /**
         * Returns a similarity score in [0.0, 1.0] between two visual signatures produced by [computeVisualSignature].
         */
        fun visualSimilarityScore(sigA: String, sigB: String): Double {
            if (sigA.isBlank() || sigB.isBlank()) return 0.0
            val aParts = sigA.split('|')
            val bParts = sigB.split('|')
            if (aParts.size != 2 || bParts.size != 2) return 0.0
            val hashA = aParts[0].toULongOrNull(16) ?: return 0.0
            val hashB = bParts[0].toULongOrNull(16) ?: return 0.0
            val hammingDist = (hashA xor hashB).countOneBits()
            val structScore = (1.0 - hammingDist / 64.0).coerceIn(0.0, 1.0)

            val rgbA = aParts[1].split(',').mapNotNull { it.toIntOrNull() }
            val rgbB = bParts[1].split(',').mapNotNull { it.toIntOrNull() }
            val colorScore = if (rgbA.size == 3 && rgbB.size == 3) {
                val diff = (abs(rgbA[0] - rgbB[0]) + abs(rgbA[1] - rgbB[1]) + abs(rgbA[2] - rgbB[2])) / (255.0 * 3.0)
                (1.0 - diff).coerceIn(0.0, 1.0)
            } else 0.0
            return (structScore * 0.72 + colorScore * 0.28).coerceIn(0.0, 1.0)
        }
    }
}
