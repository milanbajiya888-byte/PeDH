package com.example.data.pii

import com.example.domain.model.DetectionSensitivity
import com.example.domain.model.DetectionSource
import com.example.domain.model.NormalizedRect
import com.example.domain.model.PiiCategory
import com.example.domain.model.PiiDetection
import com.example.domain.model.TextLineBlock

/**
 * Modular offline PII detection engine combining:
 * 1. Structured regex patterns with checksum validation (Verhoeff, Luhn, GSTIN mod-36, PAN entity)
 * 2. Context-aware label extraction (names, family, address, employer, tax details, salary)
 * 3. Token-level bounding box mapping so highlights and permanent pixel redactions align accurately
 * 4. Deduplication of overlapping hits (keeping highest confidence/specificity)
 */
class PiiDetectionEngine {

    /**
     * Scans all extracted text lines from a single page and returns deduplicated detections.
     */
    fun detectOnPage(
        pageIndex: Int,
        lines: List<TextLineBlock>,
        sensitivity: DetectionSensitivity = DetectionSensitivity.STANDARD
    ): List<PiiDetection> {
        if (lines.isEmpty()) return emptyList()

        // Page-level lowercase corpus gives context clues even when a label is on an adjacent line
        val pageContext = lines.joinToString("\n") { it.text }.lowercase()
        val rawHits = mutableListOf<PiiDetection>()

        for (line in lines) {
            val lineText = line.text
            if (lineText.isBlank()) continue
            val lowerLine = lineText.lowercase()

            // 1. Structured Regex Rules
            for (rule in PiiPatterns.rules) {
                if (rule.requireContextKeywords.isNotEmpty()) {
                    val hasLineContext = rule.requireContextKeywords.any { lowerLine.contains(it) }
                    val hasPageContext = rule.requireContextKeywords.any { pageContext.contains(it) }
                    // Require line context for generic short numeric values like PIN codes
                    val contextOk = if (rule.id == "pin_code") hasLineContext else (hasLineContext || hasPageContext)
                    if (!contextOk) continue
                }

                val matches = rule.regex.findAll(lineText)
                for (match in matches) {
                    val group = if (rule.captureGroup > 0 && rule.captureGroup < match.groups.size) {
                        match.groups[rule.captureGroup]
                    } else {
                        match.groups[0]
                    } ?: continue

                    val matchedValue = group.value.trim()
                    if (matchedValue.isEmpty()) continue

                    // Avoid false positive PAN matching inside a longer GSTIN
                    if (rule.id == "pan_tax" && isInsideGstin(lineText, group.range)) {
                        // Still add it if we want separate tracking? Better to keep GSTIN covering it cleanly.
                        continue
                    }

                    // Avoid false positive Aadhaar matching inside a 16-digit card or 15-digit ITR ack
                    if (rule.id == "aadhaar") {
                        val digits = matchedValue.filter { it.isDigit() }
                        if (digits.length != 12) continue
                    }

                    // Avoid short/noisy mobile matches matching dates or small numbers
                    if (rule.id == "indian_mobile") {
                        val digits = matchedValue.filter { it.isDigit() }
                        if (digits.length !in 10..12) continue
                    }

                    var confidence = rule.baseConfidence
                    var checksumVerified = false
                    if (rule.validator != null) {
                        val valid = rule.validator.invoke(matchedValue)
                        if (valid) {
                            checksumVerified = true
                            confidence = (confidence + 0.05f).coerceAtMost(0.99f)
                        } else if (rule.rejectIfInvalid) {
                            continue
                        } else {
                            confidence = (confidence - rule.invalidPenalty).coerceAtLeast(0.25f)
                        }
                    }

                    if (confidence < sensitivity.minConfidence) continue

                    val rect = mapSpanToRect(line, group.range)
                    if (!rect.isValid()) continue

                    val finalSource = if (line.isHeaderOrFooter) DetectionSource.HEADER_FOOTER else line.source
                    rawHits += PiiDetection(
                        pageIndex = pageIndex,
                        text = matchedValue,
                        label = rule.label,
                        category = rule.category,
                        confidence = confidence,
                        source = finalSource,
                        rect = rect.expand(0.004f, 0.003f),
                        isSelected = true,
                        isChecksumVerified = checksumVerified
                    )
                }
            }

            // 2. Context-Aware Label Rules
            for (ctxRule in ContextRules.rules) {
                val matches = ctxRule.pattern.findAll(lineText)
                for (match in matches) {
                    val valueGroup = if (match.groups.size > 1) match.groups[1] else null
                    val rawValue = valueGroup?.value ?: continue
                    val trimmedValue = rawValue.trim().trim(':', '-', ',', ';', '.')
                    if (trimmedValue.length !in ctxRule.minValueLength..ctxRule.maxValueLength) continue
                    if (!ContextRules.isCleanValue(trimmedValue)) continue

                    // Trim trailing sibling labels on the same line (e.g. "Name: John Doe  Age: 34")
                    val clippedValue = clipBeforeNextLabel(trimmedValue)
                    if (clippedValue.length < ctxRule.minValueLength) continue
                    if (!ContextRules.isCleanValue(clippedValue)) continue

                    if (ctxRule.confidence < sensitivity.minConfidence) continue

                    val localStart = match.value.indexOf(clippedValue).let { idx ->
                        if (idx >= 0) match.range.first + idx else valueGroup.range.first
                    }
                    val spanRange = localStart..(localStart + clippedValue.length - 1)
                    val rect = mapSpanToRect(line, spanRange)
                    if (!rect.isValid()) continue

                    val finalSource = if (line.isHeaderOrFooter) DetectionSource.HEADER_FOOTER else line.source
                    rawHits += PiiDetection(
                        pageIndex = pageIndex,
                        text = clippedValue,
                        label = ctxRule.label,
                        category = ctxRule.category,
                        confidence = ctxRule.confidence,
                        source = finalSource,
                        rect = rect.expand(0.004f, 0.003f),
                        isSelected = true
                    )
                }
            }
        }

        return deduplicate(rawHits)
    }

    /**
     * Checks if a matched text range sits directly inside a 15-character GSTIN string.
     */
    private fun isInsideGstin(lineText: String, range: IntRange): Boolean {
        val start = (range.first - 2).coerceAtLeast(0)
        val end = (range.last + 3).coerceAtMost(lineText.length - 1)
        if (end - start + 1 < 15) return false
        val window = lineText.substring(start, end + 1)
        return Regex("[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]").containsMatchIn(window)
    }

    /**
     * Stops a context value from swallowing the next column's label on multi-column forms.
     */
    private fun clipBeforeNextLabel(value: String): String {
        val splitMarkers = Regex(
            "(?i)\\s{2,}(?=(?:PAN|Aadhaar|DOB|Age|Gender|Sex|Mobile|Phone|Tel|Email|IFSC|Bank|Account|A/C|TAN|GSTIN|DIN|PIN|Address|Father|Mother|Spouse|Emp|ID|Date|Ack|Ref)\\b)"
        )
        val parts = value.split(splitMarkers, limit = 2)
        return parts.firstOrNull()?.trim()?.trim(',', ';', ':') ?: value
    }

    /**
     * Maps a character range inside a line to an exact normalized bounding box by
     * intersecting character spans with token rectangles (or interpolating cleanly).
     */
    private fun mapSpanToRect(line: TextLineBlock, charRange: IntRange): NormalizedRect {
        if (line.tokens.isEmpty() || line.text.isEmpty()) return line.rect

        val matchedRects = mutableListOf<NormalizedRect>()
        var cursor = 0
        for (token in line.tokens) {
            val foundAt = line.text.indexOf(token.text, startIndex = cursor)
            if (foundAt >= 0) {
                val tokenEnd = foundAt + token.text.length - 1
                if (tokenEnd >= charRange.first && foundAt <= charRange.last) {
                    matchedRects += token.rect
                }
                cursor = foundAt + token.text.length
            }
        }

        if (matchedRects.isNotEmpty()) {
            return NormalizedRect(
                left = matchedRects.minOf { it.left },
                top = matchedRects.minOf { it.top },
                right = matchedRects.maxOf { it.right },
                bottom = matchedRects.maxOf { it.bottom }
            ).clamped()
        }

        // Proportional fallback based on line character indices
        val len = line.text.length.coerceAtLeast(1).toFloat()
        val fLeft = (charRange.first / len).coerceIn(0f, 1f)
        val fRight = ((charRange.last + 1) / len).coerceIn(fLeft + 0.01f, 1f)
        val w = line.rect.width
        return NormalizedRect(
            left = line.rect.left + w * fLeft,
            top = line.rect.top,
            right = line.rect.left + w * fRight,
            bottom = line.rect.bottom
        ).clamped()
    }

    /**
     * Deduplicates overlapping detections on the same page while preferring checksum-verified
     * or higher-confidence more-specific matches.
     */
    fun deduplicate(hits: List<PiiDetection>): List<PiiDetection> {
        if (hits.size <= 1) return hits
        val sorted = hits.sortedWith(
            compareByDescending<PiiDetection> { it.isChecksumVerified }
                .thenByDescending { it.confidence }
                .thenByDescending { it.text.length }
        )
        val kept = mutableListOf<PiiDetection>()
        for (candidate in sorted) {
            val isDuplicate = kept.any { existing ->
                val samePage = existing.pageIndex == candidate.pageIndex
                if (!samePage) return@any false
                val rectOverlap = existing.rect.overlaps(candidate.rect, threshold = 0.50f)
                val sameNormalizedText = existing.text.equals(candidate.text, ignoreCase = true)
                val contained = existing.text.contains(candidate.text, ignoreCase = true) &&
                    existing.rect.iou(candidate.rect) > 0.25f
                (rectOverlap && (sameNormalizedText || existing.category == candidate.category || contained))
            }
            if (!isDuplicate) {
                kept += candidate
            }
        }
        return kept.sortedWith(compareBy({ it.pageIndex }, { it.rect.top }, { it.rect.left }))
    }

    /**
     * Finds all occurrences of a user-entered manual string across extracted page lines.
     */
    fun findManualTextMatches(
        query: String,
        pageLines: Map<Int, List<TextLineBlock>>
    ): List<PiiDetection> {
        val needle = query.trim()
        if (needle.length < 2) return emptyList()
        val results = mutableListOf<PiiDetection>()
        for ((pageIndex, lines) in pageLines) {
            for (line in lines) {
                var start = 0
                while (start < line.text.length) {
                    val idx = line.text.indexOf(needle, startIndex = start, ignoreCase = true)
                    if (idx < 0) break
                    val range = idx..(idx + needle.length - 1)
                    val rect = mapSpanToRect(line, range).expand(0.004f, 0.003f)
                    if (rect.isValid()) {
                        results += PiiDetection(
                            pageIndex = pageIndex,
                            text = line.text.substring(idx, idx + needle.length),
                            label = "Manual Term",
                            category = PiiCategory.OTHER,
                            confidence = 1.0f,
                            source = DetectionSource.MANUAL,
                            rect = rect,
                            isSelected = true
                        )
                    }
                    start = idx + needle.length
                }
            }
        }
        return results
    }
}
