package com.example

import com.example.data.pii.IndianValidators
import com.example.data.pii.PiiDetectionEngine
import com.example.domain.model.DetectionSensitivity
import com.example.domain.model.DetectionSource
import com.example.domain.model.NormalizedRect
import com.example.domain.model.PiiCategory
import com.example.domain.model.TextLineBlock
import com.example.domain.model.TextToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndianValidatorsAndPiiTest {

    private val engine = PiiDetectionEngine()

    private fun line(idx: Int, text: String): TextLineBlock {
        val top = 0.05f + idx * 0.04f
        val rect = NormalizedRect(0.05f, top, 0.90f, top + 0.025f)
        val parts = text.split(" ").filter { it.isNotEmpty() }
        val step = rect.width / parts.size.coerceAtLeast(1)
        val tokens = parts.mapIndexed { i, word ->
            TextToken(
                text = word,
                rect = NormalizedRect(rect.left + i * step, rect.top, rect.left + (i + 1) * step, rect.bottom),
                source = DetectionSource.PDF_TEXT
            )
        }
        return TextLineBlock(text = text, tokens = tokens, rect = rect, source = DetectionSource.PDF_TEXT)
    }

    @Test
    fun `validates PAN structure and entity type`() {
        assertTrue(IndianValidators.isValidPanStructure("ABCPE1234F"))
        assertTrue(IndianValidators.isValidPanStructure("AAACG0569P"))
        assertFalse(IndianValidators.isValidPanStructure("ABCXE1234F")) // Invalid 4th entity char
        assertFalse(IndianValidators.isValidPanStructure("1234567890"))
    }

    @Test
    fun `validates IFSC, PIN, UPI, and Luhn`() {
        assertTrue(IndianValidators.isValidIfscStructure("SBIN0001234"))
        assertFalse(IndianValidators.isValidIfscStructure("SBIN1001234")) // 5th char must be 0
        assertTrue(IndianValidators.isValidIndianPinCode("302001"))
        assertFalse(IndianValidators.isValidIndianPinCode("002001"))
        assertTrue(IndianValidators.isLikelyUpiId("sampleuser@okaxis"))
        assertFalse(IndianValidators.isLikelyUpiId("sampleuser@gmail.com"))
        // Synthetic Luhn-valid test card (4111...)
        assertTrue(IndianValidators.isValidLuhn("4111111111111111"))
        assertFalse(IndianValidators.isValidLuhn("4111111111111112"))
    }

    @Test
    fun `detects comprehensive synthetic Indian ITR and KYC PII categories`() {
        val sampleLines = listOf(
            line(0, "Assessee Name: Arjun Sample Sharma"),
            line(1, "Father's Name: Rajesh Sample Sharma"),
            line(2, "Mother's Name: Kavita Sample Sharma"),
            line(3, "Spouse Name: Meera Sample Sharma"),
            line(4, "DOB: 14/08/1989 Age: 36 Gender: Male"),
            line(5, "PAN: ABCPE1234F"),
            line(6, "Aadhaar: 4923 8124 9123"),
            line(7, "Voter ID: XYP7654321"),
            line(8, "Mobile: +91 98765 43210"),
            line(9, "Email: arjun.sample@example.in"),
            line(10, "Address: 42 Sample Enclave, MG Road, Jaipur, PIN 302001"),
            line(11, "TAN: DELA12345B"),
            line(12, "Assessment Year: 2025-26 Ack No: 987654321012345"),
            line(13, "DIN: ITBA/AST/2025-26/9988776655"),
            line(14, "Notice Ref: CPC/2025/44556677"),
            line(15, "Bank Account Number: 10293847561029"),
            line(16, "IFSC: SBIN0001234"),
            line(17, "UPI ID: arjunsample@okaxis"),
            line(18, "TXN Ref: UTR998877665544"),
            line(19, "Gross Total Income: Rs. 14,50,000.00"),
            line(20, "Employee ID: EMP-20489"),
            line(21, "Designation: Senior Analyst"),
            line(22, "Department: Finance Operations")
        )

        val hits = engine.detectOnPage(0, sampleLines, DetectionSensitivity.STANDARD)
        val categories = hits.map { it.category }.toSet()

        assertTrue("Expected PERSONAL", PiiCategory.PERSONAL in categories)
        assertTrue("Expected GOVT_ID", PiiCategory.GOVT_ID in categories)
        assertTrue("Expected FINANCIAL", PiiCategory.FINANCIAL in categories)
        assertTrue("Expected CONTACT", PiiCategory.CONTACT in categories)
        assertTrue("Expected EMPLOYMENT", PiiCategory.EMPLOYMENT in categories)
        assertTrue("Expected TAX", PiiCategory.TAX in categories)

        val texts = hits.map { it.text }
        assertTrue(texts.any { it.contains("ABCPE1234F") })
        assertTrue(texts.any { it.contains("4923 8124 9123") })
        assertTrue(texts.any { it.contains("arjun.sample@example.in") })
        assertTrue(texts.any { it.contains("SBIN0001234") })
        assertTrue(texts.any { it.contains("DELA12345B") })
        assertTrue(texts.any { it.contains("arjunsample@okaxis") })
        assertTrue(texts.any { it.contains("10293847561029") })
        assertTrue(texts.any { it.contains("EMP-20489") })
    }

    @Test
    fun `finds manual term across multiple pages`() {
        val pageMap = mapOf(
            0 to listOf(line(0, "Client SecretCode99 submitted form")),
            1 to listOf(line(2, "Repeated secretcode99 reference"))
        )
        val matches = engine.findManualTextMatches("SecretCode99", pageMap)
        assertEquals(2, matches.size)
        assertEquals(0, matches[0].pageIndex)
        assertEquals(1, matches[1].pageIndex)
    }
}
