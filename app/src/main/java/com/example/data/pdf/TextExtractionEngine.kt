package com.example.data.pdf

import com.example.domain.model.DetectionSource
import com.example.domain.model.NormalizedRect
import com.example.domain.model.PiiCategory
import com.example.domain.model.PiiDetection
import com.example.domain.model.TextLineBlock
import com.example.domain.model.TextToken
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import kotlin.math.abs

data class PageTextExtraction(
    val pageIndex: Int,
    val lines: List<TextLineBlock>,
    val charCount: Int,
    val extraDetections: List<PiiDetection>
)

/**
 * Extracts digital PDF text with exact normalized bounding coordinates using PDFBox,
 * tags headers/footers, and captures annotation/form field values so nothing hides
 * outside the main body stream.
 */
class TextExtractionEngine {

    fun extractPage(document: PDDocument, pageIndex: Int): PageTextExtraction {
        val page = document.getPage(pageIndex)
        val mediaBox = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
        val pageW = mediaBox.width.coerceAtLeast(1f)
        val pageH = mediaBox.height.coerceAtLeast(1f)

        val collectedPositions = mutableListOf<CharPos>()

        val stripper = object : PDFTextStripper() {
            init {
                startPage = pageIndex + 1
                endPage = pageIndex + 1
                sortByPosition = true
            }

            override fun processTextPosition(text: TextPosition) {
                val unicode = text.unicode
                if (unicode.isNullOrEmpty()) return
                val x = (text.xDirAdj / pageW).coerceIn(0f, 1f)
                val yTop = ((text.yDirAdj - text.heightDir) / pageH).coerceIn(0f, 1f)
                val w = (text.widthDirAdj / pageW).coerceAtLeast(0.001f)
                val h = (text.heightDir / pageH).coerceAtLeast(0.006f)
                collectedPositions += CharPos(
                    ch = unicode,
                    left = x,
                    top = yTop,
                    right = (x + w).coerceIn(x, 1f),
                    bottom = (yTop + h).coerceIn(yTop, 1f),
                    spaceWidth = (text.widthOfSpace / pageW).coerceAtLeast(0.003f)
                )
            }
        }

        // Trigger stripper traversal cleanly
        ByteArrayOutputStream().use { out ->
            OutputStreamWriter(out, StandardCharsets.UTF_8).use { writer ->
                stripper.writeText(document, writer)
            }
        }

        val lines = groupIntoLines(collectedPositions)
        val charCount = lines.sumOf { it.text.length }

        // Detect sensitive annotations on this page (text comments, free-text, popup, widgets)
        val extraHits = mutableListOf<PiiDetection>()
        val annotations = runCatching { page.annotations }.getOrNull().orEmpty()
        for (annot in annotations) {
            val content = runCatching { annot.contents }.getOrNull()?.trim().orEmpty()
            val rectPdf = runCatching { annot.rectangle }.getOrNull()
            if (content.isNotEmpty() && rectPdf != null) {
                val normRect = pdfRectToNormalized(rectPdf, mediaBox)
                if (normRect.isValid()) {
                    extraHits += PiiDetection(
                        pageIndex = pageIndex,
                        text = content.take(80),
                        label = "Annotation / Comment",
                        category = PiiCategory.OTHER,
                        confidence = 0.85f,
                        source = DetectionSource.ANNOTATION,
                        rect = normRect.expand(0.004f, 0.004f),
                        isSelected = true
                    )
                }
            }
        }

        return PageTextExtraction(
            pageIndex = pageIndex,
            lines = lines,
            charCount = charCount,
            extraDetections = extraHits
        )
    }

    private fun pdfRectToNormalized(rect: PDRectangle, mediaBox: PDRectangle): NormalizedRect {
        val pageW = mediaBox.width.coerceAtLeast(1f)
        val pageH = mediaBox.height.coerceAtLeast(1f)
        val left = (rect.lowerLeftX - mediaBox.lowerLeftX) / pageW
        val right = (rect.upperRightX - mediaBox.lowerLeftX) / pageW
        // PDF origin is bottom-left; normalized UI origin is top-left
        val top = 1f - ((rect.upperRightY - mediaBox.lowerLeftY) / pageH)
        val bottom = 1f - ((rect.lowerLeftY - mediaBox.lowerLeftY) / pageH)
        return NormalizedRect(
            left = minOf(left, right),
            top = minOf(top, bottom),
            right = maxOf(left, right),
            bottom = maxOf(top, bottom)
        ).clamped()
    }

    private data class CharPos(
        val ch: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val spaceWidth: Float
    )

    private fun groupIntoLines(positions: List<CharPos>): List<TextLineBlock> {
        if (positions.isEmpty()) return emptyList()

        // Sort top-to-bottom, then left-to-right within same baseline band
        val sorted = positions.sortedBy { it.bottom }
        val lineBuckets = mutableListOf<MutableList<CharPos>>()

        for (pos in sorted) {
            val h = (pos.bottom - pos.top).coerceAtLeast(0.008f)
            val tolerance = maxOf(h * 0.6f, 0.008f)
            val targetBucket = lineBuckets.lastOrNull { bucket ->
                val avgBottom = bucket.map { it.bottom }.average().toFloat()
                abs(pos.bottom - avgBottom) <= tolerance
            }
            if (targetBucket != null) {
                targetBucket += pos
            } else {
                lineBuckets += mutableListOf(pos)
            }
        }

        val blocks = mutableListOf<TextLineBlock>()
        for (bucket in lineBuckets) {
            bucket.sortBy { it.left }
            val lineText = StringBuilder()
            val tokens = mutableListOf<TextToken>()

            val wordText = StringBuilder()
            var wLeft = 0f
            var wTop = 0f
            var wRight = 0f
            var wBottom = 0f

            fun flushWord() {
                if (wordText.isNotEmpty()) {
                    tokens += TextToken(
                        text = wordText.toString(),
                        rect = NormalizedRect(wLeft, wTop, wRight, wBottom).clamped(),
                        source = DetectionSource.PDF_TEXT
                    )
                    wordText.clear()
                }
            }

            var prev: CharPos? = null
            for (pos in bucket) {
                if (pos.ch.isBlank()) {
                    flushWord()
                    if (lineText.isNotEmpty() && !lineText.endsWith(" ")) {
                        lineText.append(' ')
                    }
                    prev = pos
                    continue
                }

                if (prev != null) {
                    val gap = pos.left - prev.right
                    val spaceThreshold = maxOf(prev.spaceWidth * 0.45f, 0.0045f)
                    if (gap > spaceThreshold) {
                        flushWord()
                        if (lineText.isNotEmpty() && !lineText.endsWith(" ")) {
                            lineText.append(' ')
                        }
                    }
                    // Insert extra visual gap markers for multi-column separation so context clipper works
                    if (gap > spaceThreshold * 5.0f && lineText.isNotEmpty()) {
                        lineText.append("  ")
                    }
                }

                if (wordText.isEmpty()) {
                    wLeft = pos.left
                    wTop = pos.top
                    wRight = pos.right
                    wBottom = pos.bottom
                } else {
                    wLeft = minOf(wLeft, pos.left)
                    wTop = minOf(wTop, pos.top)
                    wRight = maxOf(wRight, pos.right)
                    wBottom = maxOf(wBottom, pos.bottom)
                }
                wordText.append(pos.ch)
                lineText.append(pos.ch)
                prev = pos
            }
            flushWord()

            val finalText = lineText.toString().trim()
            if (finalText.isEmpty() || tokens.isEmpty()) continue

            val rect = NormalizedRect(
                left = tokens.minOf { it.rect.left },
                top = tokens.minOf { it.rect.top },
                right = tokens.maxOf { it.rect.right },
                bottom = tokens.maxOf { it.rect.bottom }
            ).clamped()

            val isHeaderOrFooter = rect.top < 0.08f || rect.bottom > 0.92f
            blocks += TextLineBlock(
                text = finalText,
                tokens = tokens,
                rect = rect,
                source = if (isHeaderOrFooter) DetectionSource.HEADER_FOOTER else DetectionSource.PDF_TEXT,
                isHeaderOrFooter = isHeaderOrFooter
            )
        }
        return blocks
    }
}
