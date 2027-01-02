package com.example.core

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrExtractionResult(
    val fullText: String,
    val latinText: String,
    val devanagariText: String,
    val lines: List<String>,
    val scriptSummary: String
)

/**
 * Fully offline on-device OCR wrapper powered by bundled ML Kit Text Recognition
 * (Latin + Devanagari scripts). Requires zero network connectivity and zero API keys.
 */
object LocalOcrEngine {
    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val devanagariRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    suspend fun extractLatinText(bitmap: Bitmap): Result<OcrExtractionResult> = runCatching {
        val image = InputImage.fromBitmap(bitmap, 0)
        val latin = processSuspend(latinRecognizer, image)
        val text = latin.text.trim()
        val lines = latin.textBlocks
            .flatMap { it.lines }
            .map { it.text.trim() }
            .filter { it.isNotBlank() }
        OcrExtractionResult(
            fullText = text,
            latinText = text,
            devanagariText = "",
            lines = lines,
            scriptSummary = if (text.isBlank()) "NONE" else "LATIN"
        )
    }

    suspend fun extractMixedScriptText(bitmap: Bitmap): Result<OcrExtractionResult> = runCatching {
        val image = InputImage.fromBitmap(bitmap, 0)
        val latinResult = runCatching { processSuspend(latinRecognizer, image) }.getOrNull()
        val devaResult = runCatching { processSuspend(devanagariRecognizer, image) }.getOrNull()

        val latinText = latinResult?.text?.trim().orEmpty()
        val devaText = devaResult?.text?.trim().orEmpty()

        val latinLines = latinResult?.textBlocks
            ?.flatMap { it.lines }
            ?.map { it.text.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val devaLines = devaResult?.textBlocks
            ?.flatMap { it.lines }
            ?.map { it.text.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()

        // Prefer Devanagari lines when they actually contain Devanagari script characters,
        // and keep unique Latin lines (such as English product names, digits, dates).
        val devaHasScript = devaLines.any { line -> line.any { ch -> ch in '\u0900'..'\u097F' } }
        val mergedLines = buildList {
            if (devaHasScript) {
                addAll(devaLines)
                latinLines.forEach { ll ->
                    val norm = ll.lowercase()
                    if (none { it.lowercase() == norm }) add(ll)
                }
            } else {
                addAll(latinLines)
                devaLines.forEach { dl ->
                    val norm = dl.lowercase()
                    if (none { it.lowercase() == norm }) add(dl)
                }
            }
        }
        val scriptSummary = when {
            devaHasScript && latinText.isNotBlank() -> "DEVANAGARI+LATIN"
            devaHasScript -> "DEVANAGARI"
            latinText.isNotBlank() -> "LATIN"
            else -> "NONE"
        }
        OcrExtractionResult(
            fullText = mergedLines.joinToString("\n"),
            latinText = latinText,
            devanagariText = devaText,
            lines = mergedLines,
            scriptSummary = scriptSummary
        )
    }

    private suspend fun processSuspend(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        image: InputImage
    ): Text = suspendCancellableCoroutine { cont ->
        recognizer.process(image)
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            .addOnFailureListener { error ->
                if (cont.isActive) cont.resumeWithException(error)
            }
    }
}
