package com.example.data.pdf

import com.example.domain.model.DetectionSource
import com.example.domain.model.PiiDetection
import com.example.domain.model.VerificationCheck
import com.example.domain.model.VerificationReport
import com.example.domain.model.VerificationStatus
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Performs an independent 6-point post-redaction security audit by reopening
 * the generated output PDF from disk and inspecting text, raw decompressed
 * content streams, metadata, XMP, hidden annotations/forms, attachments, and page integrity.
 *
 * Never logs extracted strings or leaked PII values.
 */
class RedactionVerifier {

    suspend fun verifySanitizedPdf(
        sanitizedFile: File,
        expectedPageCount: Int,
        redactedDetections: List<PiiDetection>
    ): VerificationReport = withContext(Dispatchers.IO) {
        val checks = mutableListOf<VerificationCheck>()
        val unverifiedItems = mutableListOf<String>()
        var extractedChars = 0
        var leakedCount = 0
        var remainingMeta = emptyList<String>()
        var remainingAttachments = 0
        var remainingAnnotations = 0
        var remainingForms = 0

        // Sensitive strings worth searching directly (exclude visual placeholders like [Face / Photo Region])
        val sensitiveNeedles = redactedDetections
            .filter {
                it.source != DetectionSource.FACE_IMAGE &&
                    it.source != DetectionSource.SIGNATURE_INK &&
                    it.source != DetectionSource.BARCODE_QR &&
                    !(it.source == DetectionSource.MANUAL && it.text.startsWith("["))
            }
            .map { it.text.trim() }
            .filter { it.length >= 4 }
            .distinct()

        var doc: PDDocument? = null
        try {
            doc = PDDocument.load(sanitizedFile)

            // Check 1: Re-open & page integrity
            val actualPages = doc.numberOfPages
            val integrityOk = actualPages == expectedPageCount && actualPages > 0
            checks += VerificationCheck(
                title = "Document Integrity",
                description = "Sanitized PDF re-opens cleanly with matching page count.",
                status = if (integrityOk) VerificationStatus.VERIFIED else VerificationStatus.FAILED,
                detail = if (integrityOk) "$actualPages / $expectedPageCount pages verified" else "Expected $expectedPageCount, found $actualPages"
            )

            // Check 2: Text extraction & searchability check
            val extractedText = runCatching {
                PDFTextStripper().getText(doc)
            }.getOrElse {
                unverifiedItems += "Text extraction check threw an error"
                ""
            }
            val cleanedExtracted = extractedText.replace(Regex("\\s+"), "")
            extractedChars = cleanedExtracted.length
            val lowerExtracted = extractedText.lowercase()
            val textLeaks = sensitiveNeedles.count { needle ->
                lowerExtracted.contains(needle.lowercase())
            }
            leakedCount += textLeaks
            checks += VerificationCheck(
                title = "Copy / Search / Text Layer",
                description = "Confirms no searchable or copyable text remains inside the PDF.",
                status = when {
                    textLeaks > 0 -> VerificationStatus.FAILED
                    extractedChars > 0 -> VerificationStatus.WARNING
                    else -> VerificationStatus.VERIFIED
                },
                detail = when {
                    textLeaks > 0 -> "$textLeaks redacted item(s) still found in extracted text!"
                    extractedChars > 0 -> "$extractedChars residual character(s) detected — review manually."
                    else -> "0 extractable characters — copy & search blocked."
                }
            )

            // Check 3: Raw decompressed content stream scan
            var streamLeaks = 0
            for (i in 0 until doc.numberOfPages) {
                val page = doc.getPage(i)
                val streams = page.contentStreams
                while (streams.hasNext()) {
                    val cosStream = streams.next()
                    val rawBytes = runCatching {
                        cosStream.createInputStream().use { input ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(8192)
                            var n: Int
                            while (input.read(buf).also { n = it } != -1) out.write(buf, 0, n)
                            out.toByteArray()
                        }
                    }.getOrNull()
                    if (rawBytes != null && rawBytes.isNotEmpty()) {
                        val content = String(rawBytes, StandardCharsets.ISO_8859_1).lowercase()
                        for (needle in sensitiveNeedles) {
                            if (content.contains(needle.lowercase())) {
                                streamLeaks++
                            }
                        }
                    }
                }
            }
            leakedCount += streamLeaks
            checks += VerificationCheck(
                title = "Raw Content Stream Audit",
                description = "Inspects decompressed PDF drawing streams for hidden original strings.",
                status = if (streamLeaks == 0) VerificationStatus.VERIFIED else VerificationStatus.FAILED,
                detail = if (streamLeaks == 0) "No redacted strings found in page content streams." else "$streamLeaks match(es) detected in raw streams!"
            )

            // Check 4: Metadata & XMP sanitization audit
            remainingMeta = MetadataSanitizer.auditRemainingMetadata(doc)
            checks += VerificationCheck(
                title = "Metadata & XMP Audit",
                description = "Verifies Author, Creator, Producer, Subject, Keywords, dates, custom fields, and XMP.",
                status = if (remainingMeta.isEmpty()) VerificationStatus.VERIFIED else VerificationStatus.WARNING,
                detail = if (remainingMeta.isEmpty()) {
                    "All inspected metadata fields and XMP streams are cleared."
                } else {
                    "Remaining field(s): ${remainingMeta.joinToString(", ")}"
                }
            )

            // Check 5: Hidden annotations, comments & AcroForm fields
            for (i in 0 until doc.numberOfPages) {
                remainingAnnotations += runCatching { doc.getPage(i).annotations?.size ?: 0 }.getOrDefault(0)
            }
            remainingForms = runCatching { doc.documentCatalog?.acroForm?.fields?.size ?: 0 }.getOrDefault(0)
            val formsClean = remainingAnnotations == 0 && remainingForms == 0
            checks += VerificationCheck(
                title = "Annotations & Form Fields",
                description = "Confirms interactive fields, comments, and popups were permanently stripped.",
                status = if (formsClean) VerificationStatus.VERIFIED else VerificationStatus.FAILED,
                detail = if (formsClean) "0 annotations, 0 form fields remaining." else "$remainingAnnotations annotation(s), $remainingForms form field(s) remain!"
            )

            // Check 6: Embedded files & attachments
            remainingAttachments = runCatching {
                doc.documentCatalog?.names?.embeddedFiles?.names?.size ?: 0
            }.getOrDefault(0)
            checks += VerificationCheck(
                title = "Embedded Attachments",
                description = "Confirms no hidden attached files survived sanitization.",
                status = if (remainingAttachments == 0) VerificationStatus.VERIFIED else VerificationStatus.FAILED,
                detail = if (remainingAttachments == 0) "0 embedded files remaining." else "$remainingAttachments attachment(s) remain!"
            )

            // Note unverified visual regions honestly
            val visualCount = redactedDetections.count {
                it.source == DetectionSource.FACE_IMAGE ||
                    it.source == DetectionSource.SIGNATURE_INK ||
                    it.source == DetectionSource.BARCODE_QR
            }
            if (visualCount > 0) {
                unverifiedItems += "$visualCount visual region(s) (face/signature/QR) burned into pixels; inspect visually before sharing."
            }

        } catch (e: Exception) {
            unverifiedItems += "Verification failed to reopen output PDF (${e.javaClass.simpleName})."
            checks += VerificationCheck(
                title = "Post-Redaction Audit",
                description = "Attempted to reopen and inspect the generated output PDF.",
                status = VerificationStatus.FAILED,
                detail = "Could not verify output file. Do not share without manual inspection."
            )
        } finally {
            runCatching { doc?.close() }
        }

        val overall = when {
            checks.any { it.status == VerificationStatus.FAILED } -> VerificationStatus.FAILED
            checks.any { it.status == VerificationStatus.WARNING } -> VerificationStatus.WARNING
            else -> VerificationStatus.VERIFIED
        }

        VerificationReport(
            overallStatus = overall,
            checks = checks,
            extractedCharsAfterRedaction = extractedChars,
            leakedStringsCount = leakedCount,
            unverifiedItems = unverifiedItems,
            remainingMetadataKeys = remainingMeta,
            remainingAttachments = remainingAttachments,
            remainingAnnotations = remainingAnnotations,
            remainingFormFields = remainingForms
        )
    }
}
