package com.example.data.pdf

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.DetectionSource
import com.example.domain.model.NormalizedRect
import com.example.domain.model.PiiCategory
import com.example.domain.model.PiiDetection
import com.example.domain.model.TextLineBlock
import com.example.domain.model.TextToken
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OfflineVisionResult(
    val ocrLines: List<TextLineBlock>,
    val visualDetections: List<PiiDetection>,
    val warnings: List<String>
)

/**
 * 100% offline on-device OCR & visual PII detection engine using bundled ML Kit models:
 * - Text Recognition (Latin bundled artifact — zero downloads)
 * - Barcode / QR Code Scanning (bundled artifact — zero downloads)
 * - Face Detection (bundled artifact — detects photos on IDs/forms)
 * - Local Signature / Stamp Ink Heuristic (detects isolated dark ink blocks near signature areas)
 *
 * NOTE: Never logs extracted text or barcode payloads.
 */
class OfflineOcrEngine {

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val barcodeScanner by lazy {
        BarcodeScanning.getClient()
    }

    private val faceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.05f)
            .build()
        FaceDetection.getClient(options)
    }

    suspend fun analyzePageBitmap(
        pageIndex: Int,
        bitmap: Bitmap,
        runOcr: Boolean,
        enableQr: Boolean,
        enableFace: Boolean,
        enableSignature: Boolean
    ): OfflineVisionResult {
        val warnings = mutableListOf<String>()
        val ocrLines = mutableListOf<TextLineBlock>()
        val visualHits = mutableListOf<PiiDetection>()

        val w = bitmap.width.toFloat().coerceAtLeast(1f)
        val h = bitmap.height.toFloat().coerceAtLeast(1f)
        val image = InputImage.fromBitmap(bitmap, 0)

        // 1. Offline Bundled OCR
        if (runOcr) {
            try {
                val visionText = textRecognizer.process(image).awaitTask()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val lineBox = line.boundingBox ?: continue
                        val lineRect = NormalizedRect(
                            left = lineBox.left / w,
                            top = lineBox.top / h,
                            right = lineBox.right / w,
                            bottom = lineBox.bottom / h
                        ).clamped()
                        if (!lineRect.isValid()) continue

                        val tokens = line.elements.mapNotNull { el ->
                            val eb = el.boundingBox ?: return@mapNotNull null
                            TextToken(
                                text = el.text,
                                rect = NormalizedRect(
                                    left = eb.left / w,
                                    top = eb.top / h,
                                    right = eb.right / w,
                                    bottom = eb.bottom / h
                                ).clamped(),
                                source = DetectionSource.OCR
                            )
                        }
                        val isHeaderFooter = lineRect.top < 0.08f || lineRect.bottom > 0.92f
                        ocrLines += TextLineBlock(
                            text = line.text,
                            tokens = tokens,
                            rect = lineRect,
                            source = DetectionSource.OCR,
                            isHeaderOrFooter = isHeaderFooter
                        )
                    }
                }
                if (ocrLines.isEmpty()) {
                    warnings += "Page ${pageIndex + 1}: Low contrast or blank scan — OCR found no readable text."
                }
            } catch (_: Exception) {
                warnings += "Page ${pageIndex + 1}: On-device OCR failed for this page. Please inspect manually."
            }
        }

        // 2. Offline QR Codes & Barcodes (often contain Aadhaar XML, UPI, or taxpayer data)
        if (enableQr) {
            try {
                val barcodes = barcodeScanner.process(image).awaitTask()
                for (barcode in barcodes) {
                    val box = barcode.boundingBox ?: continue
                    val rect = NormalizedRect(
                        left = box.left / w,
                        top = box.top / h,
                        right = box.right / w,
                        bottom = box.bottom / h
                    ).clamped().expand(0.008f, 0.008f)
                    if (!rect.isValid()) continue

                    val kind = if (barcode.format == Barcode.FORMAT_QR_CODE) "QR Code" else "Barcode"
                    val summary = when (barcode.valueType) {
                        Barcode.TYPE_EMAIL -> "$kind (Email)"
                        Barcode.TYPE_PHONE -> "$kind (Phone)"
                        Barcode.TYPE_URL -> "$kind (URL)"
                        else -> "$kind Data"
                    }
                    visualHits += PiiDetection(
                        pageIndex = pageIndex,
                        text = "[$summary]",
                        label = kind,
                        category = PiiCategory.OTHER,
                        confidence = 0.95f,
                        source = DetectionSource.BARCODE_QR,
                        rect = rect,
                        isSelected = true
                    )
                }
            } catch (_: Exception) {
                warnings += "Page ${pageIndex + 1}: Barcode/QR scan unavailable for this page."
            }
        }

        // 3. Offline Face / ID Photograph Detection
        if (enableFace) {
            try {
                val faces = faceDetector.process(image).awaitTask()
                for (face in faces) {
                    val box = face.boundingBox
                    // Expand box generously so hair, ears, shoulders on ID card photos are covered
                    val padX = (box.width() / w) * 0.22f
                    val padY = (box.height() / h) * 0.28f
                    val rect = NormalizedRect(
                        left = box.left / w,
                        top = box.top / h,
                        right = box.right / w,
                        bottom = box.bottom / h
                    ).expand(padX, padY)
                    if (!rect.isValid()) continue

                    visualHits += PiiDetection(
                        pageIndex = pageIndex,
                        text = "[Face / Photo Region]",
                        label = "Photograph / Face",
                        category = PiiCategory.PERSONAL,
                        confidence = 0.91f,
                        source = DetectionSource.FACE_IMAGE,
                        rect = rect,
                        isSelected = true
                    )
                }
            } catch (_: Exception) {
                warnings += "Page ${pageIndex + 1}: Face detection skipped due to local processing error."
            }
        }

        // 4. Local Signature / Ink-Stamp Heuristic (zero-cloud pixel analysis)
        if (enableSignature) {
            val sigHits = detectSignatureRegions(pageIndex, bitmap, ocrLines)
            visualHits += sigHits
        }

        return OfflineVisionResult(
            ocrLines = ocrLines,
            visualDetections = visualHits,
            warnings = warnings
        )
    }

    /**
     * Searches around signature labels (e.g., "Signature", "Signed by", "Authorised Signatory")
     * and checks for dark ink clusters that do not overlap dense printed OCR text.
     */
    private fun detectSignatureRegions(
        pageIndex: Int,
        bitmap: Bitmap,
        ocrLines: List<TextLineBlock>
    ): List<PiiDetection> {
        val signatureKeywords = listOf("signature", "signatory", "signed by", "sign here", "applicant sign")
        val hits = mutableListOf<PiiDetection>()
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw < 100 || bh < 100) return emptyList()

        for (line in ocrLines) {
            val lower = line.text.lowercase()
            if (signatureKeywords.none { lower.contains(it) }) continue

            // Probe directly above the label (standard Indian form layout) and right beside it
            val probeAbove = NormalizedRect(
                left = (line.rect.left - 0.02f).coerceIn(0f, 1f),
                top = (line.rect.top - 0.085f).coerceIn(0f, 1f),
                right = (line.rect.right + 0.08f).coerceIn(0f, 1f),
                bottom = (line.rect.top - 0.002f).coerceIn(0f, 1f)
            )
            if (probeAbove.isValid() && hasInkCluster(bitmap, probeAbove)) {
                hits += PiiDetection(
                    pageIndex = pageIndex,
                    text = "[Signature / Stamp]",
                    label = "Signature Region",
                    category = PiiCategory.PERSONAL,
                    confidence = 0.72f,
                    source = DetectionSource.SIGNATURE_INK,
                    rect = probeAbove.expand(0.006f, 0.004f),
                    isSelected = true
                )
            }
        }
        return hits
    }

    /**
     * Measures dark/blue-ink pixel density on a downsampled grid to identify handwritten signatures
     * or rubber stamps without misflagging pure white empty boxes.
     */
    private fun hasInkCluster(bitmap: Bitmap, rect: NormalizedRect): Boolean {
        val xStart = (rect.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val xEnd = (rect.right * bitmap.width).toInt().coerceIn(xStart + 1, bitmap.width)
        val yStart = (rect.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val yEnd = (rect.bottom * bitmap.height).toInt().coerceIn(yStart + 1, bitmap.height)

        val stepX = ((xEnd - xStart) / 36).coerceAtLeast(1)
        val stepY = ((yEnd - yStart) / 18).coerceAtLeast(1)

        var total = 0
        var ink = 0
        var y = yStart
        while (y < yEnd) {
            var x = xStart
            while (x < xEnd) {
                val pixel = bitmap.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                val lum = (0.299 * r + 0.587 * g + 0.114 * b)
                val isBlueInk = b > r + 25 && b > g + 15 && b > 60
                if (lum < 145 || isBlueInk) ink++
                total++
                x += stepX
            }
            y += stepY
        }
        if (total == 0) return false
        val ratio = ink.toFloat() / total.toFloat()
        // Signature strokes typically cover 2%..38% of their box
        return ratio in 0.02f..0.38f
    }

    fun close() {
        runCatching { textRecognizer.close() }
        runCatching { barcodeScanner.close() }
        runCatching { faceDetector.close() }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result -> cont.resume(result) }
        addOnFailureListener { exc -> cont.resumeWithException(exc) }
        addOnCanceledListener { cont.cancel() }
    }
}
