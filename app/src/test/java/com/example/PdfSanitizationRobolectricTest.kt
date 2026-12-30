package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SecureTempManager
import com.example.data.pdf.MetadataSanitizer
import com.example.data.pdf.RedactionVerifier
import com.example.data.pdf.SyntheticTestPdfGenerator
import com.example.data.pdf.TextExtractionEngine
import com.example.domain.model.DetectionSource
import com.example.domain.model.NormalizedRect
import com.example.domain.model.PiiCategory
import com.example.domain.model.PiiDetection
import com.example.domain.model.VerificationStatus
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdfSanitizationRobolectricTest {

    private lateinit var context: Context
    private lateinit var tempManager: SecureTempManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        tempManager = SecureTempManager(context)
    }

    @Test
    fun `app name matches and zero metadata remains after MetadataSanitizer`() = runTest {
        assertEquals("PDF Privacy Protector", context.getString(R.string.app_name))

        val generator = SyntheticTestPdfGenerator(tempManager)
        val sample = generator.generateSamplePdf()
        val sanitizedFile = tempManager.createTempPdf("meta_test")

        try {
            PDDocument.load(sample).use { doc ->
                val beforeMeta = MetadataSanitizer.auditRemainingMetadata(doc)
                assertTrue("Sample PDF should start with metadata", beforeMeta.isNotEmpty())
                MetadataSanitizer.sanitize(doc)
                doc.save(sanitizedFile)
            }

            PDDocument.load(sanitizedFile).use { reopened ->
                val afterMeta = MetadataSanitizer.auditRemainingMetadata(reopened)
                assertTrue("Expected zero remaining metadata keys, got: $afterMeta", afterMeta.isEmpty())
                assertEquals(0, reopened.getPage(0).annotations.size)
            }
        } finally {
            tempManager.secureDelete(sample)
            tempManager.secureDelete(sanitizedFile)
        }
    }

    @Test
    fun `verifier detects leaked text in unsanitized pdf and verifies clean rebuilt pdf`() = runTest {
        val generator = SyntheticTestPdfGenerator(tempManager)
        val sample = generator.generateSamplePdf()
        val cleanFile = tempManager.createTempPdf("clean_rebuilt")
        val verifier = RedactionVerifier()

        val fakeHit = PiiDetection(
            pageIndex = 0,
            text = "ABCPE1234F",
            label = "PAN Number",
            category = PiiCategory.GOVT_ID,
            confidence = 0.99f,
            source = DetectionSource.PDF_TEXT,
            rect = NormalizedRect(0.1f, 0.2f, 0.4f, 0.23f)
        )

        try {
            // 1. Verifier MUST FAIL on the raw unsanitized sample PDF
            val failReport = verifier.verifySanitizedPdf(sample, expectedPageCount = 2, redactedDetections = listOf(fakeHit))
            assertEquals(VerificationStatus.FAILED, failReport.overallStatus)
            assertTrue(failReport.leakedStringsCount > 0)

            // 2. Verifier MUST PASS on a brand-new blank rebuilt sanitized PDF
            PDDocument().use { cleanDoc ->
                cleanDoc.addPage(PDPage(PDRectangle.A4))
                cleanDoc.addPage(PDPage(PDRectangle.A4))
                MetadataSanitizer.sanitize(cleanDoc)
                cleanDoc.save(cleanFile)
            }

            val passReport = verifier.verifySanitizedPdf(cleanFile, expectedPageCount = 2, redactedDetections = listOf(fakeHit))
            assertEquals(VerificationStatus.VERIFIED, passReport.overallStatus)
            assertEquals(0, passReport.leakedStringsCount)
            assertEquals(0, passReport.extractedCharsAfterRedaction)
            assertTrue(passReport.remainingMetadataKeys.isEmpty())
            assertEquals(0, passReport.remainingAnnotations)
            assertEquals(0, passReport.remainingAttachments)
        } finally {
            tempManager.secureDelete(sample)
            tempManager.secureDelete(cleanFile)
        }
    }

    @Test
    fun `text extraction extracts synthetic PAN and line positions`() {
        val generator = SyntheticTestPdfGenerator(tempManager)
        val sample = generator.generateSamplePdf()
        try {
            PDDocument.load(sample).use { doc ->
                val extractor = TextExtractionEngine()
                val page0 = extractor.extractPage(doc, 0)
                assertTrue(page0.charCount > 100)
                assertTrue(page0.lines.any { it.text.contains("ABCPE1234F") })
                assertTrue("Expected annotation comment captured", page0.extraDetections.isNotEmpty())
            }
        } finally {
            tempManager.secureDelete(sample)
        }
    }
}
