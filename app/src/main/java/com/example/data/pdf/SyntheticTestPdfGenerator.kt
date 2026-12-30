package com.example.data.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.data.local.SecureTempManager
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import java.io.File

/**
 * Generates a realistic 2-page synthetic Indian Income Tax (ITR) & KYC test PDF
 * using 100% FAKE synthetic data so users (and automated tests) can verify detection,
 * permanent redaction, metadata stripping, and post-redaction verification immediately.
 */
class SyntheticTestPdfGenerator(
    private val tempManager: SecureTempManager
) {

    fun generateSamplePdf(): File {
        val file = tempManager.createTempPdf("synthetic_itr_sample")
        val doc = PDDocument()
        try {
            // Populate metadata intentionally to verify MetadataSanitizer strips it
            val info = PDDocumentInformation().apply {
                title = "SYNTHETIC ITR-1 Sample Filing"
                author = "Arjun Fake Sharma"
                subject = "Synthetic Income Tax Test Document"
                keywords = "PAN, Aadhaar, Tax, Synthetic Test"
                creator = "Demo Tax Utility"
            }
            doc.documentInformation = info

            // ---- PAGE 1: Tax Filing Summary ----
            val p1 = PDPage(PDRectangle.A4)
            doc.addPage(p1)
            PDPageContentStream(doc, p1).use { cs ->
                // Header with PII to test header detection
                drawText(cs, PDType1Font.HELVETICA_BOLD, 10f, 48f, 800f, "SYNTHETIC SAMPLE (FAKE TEST DATA) - Ref No: ITR-DEMO-908172")
                drawText(cs, PDType1Font.HELVETICA_BOLD, 16f, 48f, 760f, "INCOME TAX ACKNOWLEDGEMENT - SAMPLE")
                drawText(cs, PDType1Font.HELVETICA, 10f, 48f, 742f, "Assessment Year: 2025-26    Ack No: 987654321012345")

                val lines = listOf(
                    "Assessee Name: Arjun Sample Sharma",
                    "Father's Name: Rajesh Sample Sharma",
                    "Mother's Name: Kavita Sample Sharma",
                    "Spouse Name: Meera Sample Sharma",
                    "DOB: 14/08/1989    Age: 36    Gender: Male",
                    "PAN: ABCPE1234F",
                    "Aadhaar: 4923 8124 9123",
                    "Voter ID: XYP7654321",
                    "Mobile: +91 98765 43210",
                    "WhatsApp: 9876543210",
                    "Email: arjun.sample@example.in",
                    "Address: 42 Sample Enclave, MG Road, Jaipur, PIN 302001",
                    "Emergency Contact: Vikram Sample - 9123456789",
                    "",
                    "TAX & FILING DETAILS",
                    "TAN: DELA12345B",
                    "DIN: ITBA/AST/2025-26/9988776655",
                    "Notice Ref: CPC/2025/44556677",
                    "Challan No: CHL-78291044",
                    "Gross Total Income: Rs. 14,50,000.00",
                    "Tax Refund: Rs. 18,450.00"
                )
                var y = 706f
                for (line in lines) {
                    if (line == "TAX & FILING DETAILS") {
                        drawText(cs, PDType1Font.HELVETICA_BOLD, 11f, 48f, y, line)
                    } else if (line.isNotEmpty()) {
                        drawText(cs, PDType1Font.HELVETICA, 10.5f, 48f, y, line)
                    }
                    y -= 22f
                }

                // Footer with PII
                drawText(cs, PDType1Font.HELVETICA, 9f, 48f, 38f, "Confidential Taxpayer Copy - PAN ABCPE1234F - Do Not Share")
            }

            // Add an annotation comment containing PII to verify annotation stripping
            val annot = PDAnnotationText().apply {
                contents = "Review note: Call arjun.sample@example.in regarding refund."
                rectangle = PDRectangle(420f, 680f, 24f, 24f)
            }
            p1.annotations = listOf(annot)

            // ---- PAGE 2: Banking, Employment & Signature Block ----
            val p2 = PDPage(PDRectangle.A4)
            doc.addPage(p2)
            val sigBitmap = createSyntheticSignatureBitmap()
            val sigImage = LosslessFactory.createFromImage(doc, sigBitmap)
            sigBitmap.recycle()

            PDPageContentStream(doc, p2).use { cs ->
                drawText(cs, PDType1Font.HELVETICA_BOLD, 15f, 48f, 760f, "BANKING & EMPLOYMENT RECORD - SAMPLE")
                val lines = listOf(
                    "Employer Name: Sample Tech Solutions Pvt Ltd",
                    "Employee ID: EMP-20489",
                    "Designation: Senior Analyst",
                    "Department: Finance Operations",
                    "Office Address: Plot 19 Tech Park, Sector 5, Pune, 411001",
                    "",
                    "BANK & REFUND DETAILS",
                    "Bank Name: State Sample Bank, Main Branch Jaipur",
                    "Account Number: 10293847561029",
                    "IFSC: SBIN0001234",
                    "UPI ID: arjunsample@okaxis",
                    "TXN Ref: UTR998877665544",
                    "Net Salary: Rs. 1,10,000.00",
                    "",
                    "This synthetic PDF contains fake test identifiers only.",
                    "Use it to verify detection, permanent pixel burn & metadata stripping."
                )
                var y = 716f
                for (line in lines) {
                    if (line == "BANK & REFUND DETAILS") {
                        drawText(cs, PDType1Font.HELVETICA_BOLD, 11f, 48f, y, line)
                    } else if (line.isNotEmpty()) {
                        drawText(cs, PDType1Font.HELVETICA, 10.5f, 48f, y, line)
                    }
                    y -= 23f
                }

                // Draw synthetic handwritten signature image above label
                cs.drawImage(sigImage, 60f, 165f, 170f, 52f)
                drawText(cs, PDType1Font.HELVETICA, 10f, 60f, 148f, "Authorised Signatory / Applicant Signature")
            }

            doc.save(file)
        } finally {
            runCatching { doc.close() }
        }
        return file
    }

    private fun drawText(
        cs: PDPageContentStream,
        font: PDType1Font,
        size: Float,
        x: Float,
        y: Float,
        text: String
    ) {
        cs.beginText()
        cs.setFont(font, size)
        cs.newLineAtOffset(x, y)
        cs.showText(text)
        cs.endText()
    }

    private fun createSyntheticSignatureBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(340, 104, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply {
            color = Color.rgb(18, 45, 130) // Blue ink
            strokeWidth = 5f
            style = Paint.Style.STROKE
            isAntiAlias = true
            strokeCap = Paint.Cap.ROUND
        }
        val path = android.graphics.Path().apply {
            moveTo(24f, 70f)
            quadTo(62f, 12f, 92f, 66f)
            quadTo(118f, 34f, 146f, 68f)
            quadTo(188f, 20f, 224f, 64f)
            quadTo(260f, 42f, 312f, 52f)
        }
        canvas.drawPath(path, paint)
        return bmp
    }
}
