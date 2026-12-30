package com.example.data.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.example.data.local.SecureTempManager
import com.example.domain.model.AppSettings
import com.example.domain.model.PiiDetection
import com.example.domain.model.ProcessingProgress
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class RedactionBuildResult(
    val outputFile: File,
    val warnings: List<String>
)

/**
 * Irreversible PDF redaction engine.
 *
 * SECURITY GUARANTEE:
 * Never overlays black boxes on top of original PDF text/vector streams.
 * Instead, every page is rasterized into a fresh pixel buffer, selected redaction
 * rectangles are permanently burned into the pixels (destroying underlying text
 * and image data), and a brand-new PDDocument is built containing ONLY the flattened
 * image XObjects. All original text layers, OCR layers, annotations, form fields,
 * vector paths, embedded attachments, outlines, thumbnails, and metadata are dropped.
 */
class PdfRedactionEngine(
    private val importEngine: PdfImportEngine,
    private val tempManager: SecureTempManager
) {

    suspend fun redactToNewPdf(
        sourcePdfFile: File,
        totalPages: Int,
        selectedDetections: List<PiiDetection>,
        settings: AppSettings,
        onProgress: (ProcessingProgress) -> Unit
    ): RedactionBuildResult = withContext(Dispatchers.IO) {
        val outputFile = tempManager.createTempPdf("sanitized")
        val warnings = mutableListOf<String>()
        val detectionsByPage = selectedDetections.groupBy { it.pageIndex }

        // Gather original page dimensions in PDF points so output page sizes match cleanly
        val pageSizes = mutableListOf<Pair<Float, Float>>()
        var sourceDoc: PDDocument? = null
        try {
            sourceDoc = PDDocument.load(sourcePdfFile)
            for (i in 0 until totalPages) {
                val box = sourceDoc.getPage(i).cropBox ?: sourceDoc.getPage(i).mediaBox ?: PDRectangle.A4
                val rotation = sourceDoc.getPage(i).rotation
                if (rotation == 90 || rotation == 270) {
                    pageSizes += box.height to box.width
                } else {
                    pageSizes += box.width to box.height
                }
            }
        } catch (_: Exception) {
            repeat(totalPages) { pageSizes += PDRectangle.A4.width to PDRectangle.A4.height }
        } finally {
            runCatching { sourceDoc?.close() }
        }

        val paint = Paint().apply {
            isAntiAlias = false // Hard pixel edge; zero blurred halo leakage
            style = Paint.Style.FILL
            color = settings.redactionColor.argb or (0xFF shl 24) // Enforce 100% opaque alpha
        }

        val newDoc = PDDocument()
        try {
            for (pageIndex in 0 until totalPages) {
                onProgress(
                    ProcessingProgress(
                        stage = "Permanent Redaction",
                        detail = "Flattening & burning redactions on page ${pageIndex + 1} of $totalPages",
                        currentPage = pageIndex + 1,
                        totalPages = totalPages,
                        detectionsSoFar = selectedDetections.size,
                        fraction = ((pageIndex.toFloat()) / totalPages.coerceAtLeast(1)) * 0.75f
                    )
                )

                val pageBitmap: Bitmap = importEngine.renderPageBitmap(
                    pdfFile = sourcePdfFile,
                    pageIndex = pageIndex,
                    targetDpi = settings.renderDpi,
                    maxDimensionPx = if (settings.renderDpi >= 300) 3200 else 2400
                ) ?: run {
                    warnings += "Page ${pageIndex + 1} could not be rendered at ${settings.renderDpi} DPI; retried fallback failed."
                    throw IllegalStateException("Failed to rasterize page ${pageIndex + 1} for safe redaction.")
                }

                try {
                    val canvas = Canvas(pageBitmap)
                    val bw = pageBitmap.width.toFloat()
                    val bh = pageBitmap.height.toFloat()

                    val pageBoxes = detectionsByPage[pageIndex].orEmpty()
                    for (item in pageBoxes) {
                        val r = item.rect.clamped()
                        // Slight extra pixel bleed prevents anti-aliased edge remnants
                        val padPx = 3f
                        val rectF = RectF(
                            (r.left * bw - padPx).coerceIn(0f, bw),
                            (r.top * bh - padPx).coerceIn(0f, bh),
                            (r.right * bw + padPx).coerceIn(0f, bw),
                            (r.bottom * bh + padPx).coerceIn(0f, bh)
                        )
                        canvas.drawRect(rectF, paint)
                    }

                    // Rebuild page in brand-new document using ONLY the flattened raster image
                    val (ptW, ptH) = pageSizes.getOrElse(pageIndex) { PDRectangle.A4.width to PDRectangle.A4.height }
                    val newPage = PDPage(PDRectangle(ptW, ptH))
                    newDoc.addPage(newPage)

                    val quality = when {
                        settings.renderDpi >= 300 -> 0.90f
                        settings.renderDpi >= 200 -> 0.86f
                        else -> 0.82f
                    }
                    val pdImage = JPEGFactory.createFromImage(newDoc, pageBitmap, quality)
                    PDPageContentStream(newDoc, newPage).use { stream ->
                        stream.drawImage(pdImage, 0f, 0f, ptW, ptH)
                    }
                } finally {
                    pageBitmap.recycle()
                }
            }

            onProgress(
                ProcessingProgress(
                    stage = "Metadata Sanitization",
                    detail = "Removing Author, Creator, XMP, Document ID, forms, and attachments",
                    currentPage = totalPages,
                    totalPages = totalPages,
                    detectionsSoFar = selectedDetections.size,
                    fraction = 0.82f
                )
            )
            MetadataSanitizer.sanitize(newDoc)
            newDoc.save(outputFile)
        } catch (e: OutOfMemoryError) {
            tempManager.secureDelete(outputFile)
            throw e
        } catch (e: Exception) {
            tempManager.secureDelete(outputFile)
            throw e
        } finally {
            runCatching { newDoc.close() }
        }

        RedactionBuildResult(
            outputFile = outputFile,
            warnings = warnings
        )
    }
}
