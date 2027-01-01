"""Pure-stdlib unit tests for the PC Desktop offline PII detection & validator engine."""
from __future__ import annotations

import unittest

from pii_engine import NormalizedRect, PiiCategory, PiiDetectionEngine, TextLineBlock, TextToken
from validators import (
    is_likely_upi_id,
    is_valid_aadhaar_verhoeff,
    is_valid_gstin_checksum,
    is_valid_ifsc_structure,
    is_valid_indian_pin,
    is_valid_luhn,
    is_valid_pan_structure,
)


def _make_line(idx: int, text: str) -> TextLineBlock:
    top = 0.05 + idx * 0.035
    rect = NormalizedRect(0.05, top, 0.92, top + 0.022)
    words = [w for w in text.split(" ") if w]
    step = rect.width / max(1, len(words))
    tokens = [
        TextToken(w, NormalizedRect(rect.left + i * step, rect.top, rect.left + (i + 1) * step, rect.bottom))
        for i, w in enumerate(words)
    ]
    return TextLineBlock(text=text, tokens=tokens, rect=rect)


class TestPcPiiEngine(unittest.TestCase):
    def setUp(self) -> None:
        self.engine = PiiDetectionEngine()

    def test_validators(self) -> None:
        self.assertTrue(is_valid_pan_structure("ABCPE1234F"))
        self.assertFalse(is_valid_pan_structure("ABCXE1234F"))
        self.assertTrue(is_valid_ifsc_structure("SBIN0001234"))
        self.assertFalse(is_valid_ifsc_structure("SBIN1001234"))
        self.assertTrue(is_valid_indian_pin("302001"))
        self.assertFalse(is_valid_indian_pin("002001"))
        self.assertTrue(is_likely_upi_id("demo@okaxis"))
        self.assertFalse(is_likely_upi_id("demo@gmail.com"))
        self.assertTrue(is_valid_luhn("4111111111111111"))
        self.assertFalse(is_valid_luhn("4111111111111112"))
        self.assertFalse(is_valid_aadhaar_verhoeff("012345678901"))
        self.assertFalse(is_valid_gstin_checksum("27ABCPE1234F1Z0"))

    def test_detects_all_major_indian_itr_categories(self) -> None:
        lines = [
            _make_line(0, "Assessee Name: Arjun Sample Sharma"),
            _make_line(1, "Father's Name: Rajesh Sample Sharma"),
            _make_line(2, "DOB: 14/08/1989 Age: 36 Gender: Male"),
            _make_line(3, "PAN: ABCPE1234F"),
            _make_line(4, "Aadhaar: 4923 8124 9123"),
            _make_line(5, "Voter ID: XYP7654321"),
            _make_line(6, "Mobile: +91 98765 43210"),
            _make_line(7, "Email: arjun.sample@example.in"),
            _make_line(8, "Address: 42 Sample Enclave, MG Road, Jaipur, PIN 302001"),
            _make_line(9, "TAN: DELA12345B"),
            _make_line(10, "Assessment Year: 2025-26 Ack No: 987654321012345"),
            _make_line(11, "DIN: ITBA/AST/2025-26/9988776655"),
            _make_line(12, "Bank Account Number: 10293847561029"),
            _make_line(13, "IFSC: SBIN0001234"),
            _make_line(14, "UPI ID: arjunsample@okaxis"),
            _make_line(15, "Gross Total Income: Rs. 14,50,000.00"),
            _make_line(16, "Employee ID: EMP-20489"),
            _make_line(17, "Designation: Senior Analyst"),
        ]
        hits = self.engine.detect_on_page(0, lines)
        cats = {h.category for h in hits}
        for required in (
            PiiCategory.PERSONAL,
            PiiCategory.GOVT_ID,
            PiiCategory.FINANCIAL,
            PiiCategory.CONTACT,
            PiiCategory.EMPLOYMENT,
            PiiCategory.TAX,
        ):
            self.assertIn(required, cats)

        values = [h.text for h in hits]
        for expected in ("ABCPE1234F", "4923 8124 9123", "DELA12345B", "SBIN0001234", "arjunsample@okaxis", "EMP-20489"):
            self.assertTrue(any(expected in v for v in values), f"Missing {expected} in {values}")

    def test_manual_search_and_masking(self) -> None:
        pages = {
            0: [_make_line(0, "Confidential Token ABC-99887")],
            2: [_make_line(1, "Repeat abc-99887 here")],
        }
        hits = self.engine.find_manual_term("ABC-99887", pages)
        self.assertEqual(len(hits), 2)
        self.assertEqual(hits[0].page_index, 0)
        self.assertEqual(hits[1].page_index, 2)
        self.assertTrue(hits[0].masked_text().endswith("9887"))
        self.assertNotIn("ABC-", hits[0].masked_text())


if __name__ == "__main__":
    unittest.main()
