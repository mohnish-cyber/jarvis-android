package com.jarvis.assistant.screen

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.jarvis.assistant.automation.JarvisAccessibilityService
import com.jarvis.core.domain.model.ElementBounds
import com.jarvis.core.domain.model.ScreenSnapshot
import com.jarvis.core.domain.security.PromptInjectionGuard
import com.jarvis.core.domain.security.PromptSanitizationResult
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class OcrBlockMatch(
    val text: String,
    val bounds: ElementBounds
)

data class ScreenAnalysisReport(
    val snapshot: ScreenSnapshot,
    val ocrText: String,
    val ocrBlocks: List<OcrBlockMatch>,
    val sanitizedSummaryPrompt: PromptSanitizationResult,
    val humanReadableSummary: String
)

/**
 * Combines Accessibility Node Tree inspection + On-Device ML Kit OCR (Latin & Devanagari, 100% offline)
 * + PromptInjectionGuard so screen text is strictly treated as passive untrusted data.
 */
class ScreenVisionAnalyzer {

    private val latinRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val devanagariRecognizer by lazy { TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()) }

    suspend fun runOfflineOcr(bitmap: Bitmap, includeDevanagari: Boolean = false): Pair<String, List<OcrBlockMatch>> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val latinRes = recognizeWithClient(latinRecognizer, image)
        if (!includeDevanagari) return latinRes

        val devRes = recognizeWithClient(devanagariRecognizer, image)
        val combinedText = listOf(latinRes.first, devRes.first).filter { it.isNotBlank() }.distinct().joinToString("\n")
        return combinedText to (latinRes.second + devRes.second)
    }

    suspend fun analyzeCurrentScreen(
        optionalScreenshot: Bitmap? = null,
        userQuestion: String = "What is on my screen?",
        includeDevanagariOcr: Boolean = false
    ): ScreenAnalysisReport {
        val a11y = JarvisAccessibilityService.current()
        val snap = a11y?.captureSnapshot() ?: JarvisAccessibilityService.latestSnapshot.value

        if (snap.isProtectedWindow) {
            val guarded = PromptInjectionGuard.sanitizeUntrustedText("screen", "[Protected sensitive application window]")
            return ScreenAnalysisReport(
                snapshot = snap,
                ocrText = "",
                ocrBlocks = emptyList(),
                sanitizedSummaryPrompt = guarded,
                humanReadableSummary = "Protected window detected (${snap.activePackage}). JARVIS does not inspect or capture banking, password, or lock screens."
            )
        }

        val (ocrText, ocrBlocks) = if (optionalScreenshot != null) {
            runOfflineOcr(optionalScreenshot, includeDevanagariOcr)
        } else {
            "" to emptyList()
        }

        val rawCombined = buildString {
            appendLine("Active app: ${snap.activePackage.ifBlank { "Unknown (enable Accessibility Service for live tree)" }}")
            if (snap.elements.isNotEmpty()) {
                appendLine("Visible interactive & labeled UI elements:")
                snap.elements.take(35).forEach { el ->
                    val flags = buildList {
                        if (el.clickable) add("clickable")
                        if (el.editable) add("input")
                        if (el.scrollable) add("scrollable")
                    }.joinToString(",")
                    appendLine("- ${el.bestLabel} [$flags]")
                }
            }
            if (ocrText.isNotBlank()) {
                appendLine("On-device OCR text:")
                appendLine(ocrText)
            }
        }

        val sanitized = PromptInjectionGuard.sanitizeUntrustedText("android_screen", rawCombined)
        val readable = buildString {
            appendLine("Screen Analysis (${snap.activePackage.ifBlank { "No active accessibility snapshot" }}):")
            appendLine("• Captured ${snap.elements.size} semantic UI elements${if (ocrText.isNotBlank()) " + ${ocrBlocks.size} OCR text blocks" else ""}.")
            if (sanitized.injectionDetected) {
                appendLine("• Security notice: Potential prompt-injection text on screen was neutralized (${sanitized.detectedPatterns.joinToString()}).")
            }
            val topLabels = snap.elements.map { it.bestLabel }.filter { it.isNotBlank() }.distinct().take(10)
            if (topLabels.isNotEmpty()) {
                appendLine("• Visible labels: ${topLabels.joinToString(" | ")}")
            } else if (ocrText.isNotBlank()) {
                appendLine("• OCR preview: ${ocrText.take(260)}")
            } else {
                appendLine("• Enable JARVIS Accessibility Service or grant one-shot Screen Capture for deeper inspection.")
            }
        }

        return ScreenAnalysisReport(
            snapshot = snap.copy(ocrText = ocrText),
            ocrText = ocrText,
            ocrBlocks = ocrBlocks,
            sanitizedSummaryPrompt = sanitized,
            humanReadableSummary = readable.trim()
        )
    }

    private suspend fun recognizeWithClient(
        client: com.google.mlkit.vision.text.TextRecognizer,
        image: InputImage
    ): Pair<String, List<OcrBlockMatch>> = suspendCancellableCoroutine { cont ->
        client.process(image)
            .addOnSuccessListener { result ->
                val blocks = result.textBlocks.mapNotNull { b ->
                    val box = b.boundingBox ?: return@mapNotNull null
                    OcrBlockMatch(
                        text = b.text,
                        bounds = ElementBounds(box.left, box.top, box.right, box.bottom)
                    )
                }
                if (cont.isActive) cont.resume(result.text to blocks)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume("" to emptyList())
            }
    }
}
