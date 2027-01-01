"""
Modular 100% offline PII Detection Engine for PDF Privacy Protector (PC Desktop).
Combines regex patterns, mathematical checksums (Verhoeff, PAN, GSTIN, Luhn),
context-aware label extraction (Indian ITR / KYC / banking / HR / family fields),
token-level bounding box mapping, deduplication, and manual term search.

Zero network calls. Zero PII logging. Pure Python standard library.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum
import re
import uuid
from typing import Callable, Dict, List, Optional, Sequence, Tuple

from validators import (
    is_likely_upi_id,
    is_valid_aadhaar_verhoeff,
    is_valid_gstin_checksum,
    is_valid_ifsc_structure,
    is_valid_indian_pin,
    is_valid_luhn,
    is_valid_pan_structure,
)


class PiiCategory(Enum):
    PERSONAL = ("Personal Identity", "Personal", "#DC2626")
    GOVT_ID = ("Government IDs", "Govt ID", "#9333EA")
    FINANCIAL = ("Financial Info", "Financial", "#D97706")
    CONTACT = ("Contact Details", "Contact", "#2563EB")
    EMPLOYMENT = ("Employment Info", "Employment", "#0D9488")
    TAX = ("Tax & ITR Details", "Tax / ITR", "#E11D48")
    OTHER = ("Visual & Other", "Visual / Other", "#475569")

    def __init__(self, display_name: str, short_name: str, color_hex: str) -> None:
        self.display_name = display_name
        self.short_name = short_name
        self.color_hex = color_hex


@dataclass(frozen=True)
class NormalizedRect:
    """Page-normalized rectangle in 0.0..1.0 coordinates (origin top-left)."""
    left: float
    top: float
    right: float
    bottom: float

    @property
    def width(self) -> float:
        return max(0.0, self.right - self.left)

    @property
    def height(self) -> float:
        return max(0.0, self.bottom - self.top)

    def area(self) -> float:
        return self.width * self.height

    def clamped(self) -> "NormalizedRect":
        return NormalizedRect(
            left=min(1.0, max(0.0, self.left)),
            top=min(1.0, max(0.0, self.top)),
            right=min(1.0, max(0.0, self.right)),
            bottom=min(1.0, max(0.0, self.bottom)),
        )

    def expand(self, pad_x: float, pad_y: float) -> "NormalizedRect":
        return NormalizedRect(
            self.left - pad_x,
            self.top - pad_y,
            self.right + pad_x,
            self.bottom + pad_y,
        ).clamped()

    def iou(self, other: "NormalizedRect") -> float:
        ix1 = max(self.left, other.left)
        iy1 = max(self.top, other.top)
        ix2 = min(self.right, other.right)
        iy2 = min(self.bottom, other.bottom)
        inter = max(0.0, ix2 - ix1) * max(0.0, iy2 - iy1)
        if inter <= 0.0:
            return 0.0
        union = self.area() + other.area() - inter
        return inter / union if union > 0.0 else 0.0

    def is_valid(self) -> bool:
        return self.width > 0.002 and self.height > 0.002


@dataclass
class TextToken:
    text: str
    rect: NormalizedRect
    source: str = "Digital Text"


@dataclass
class TextLineBlock:
    text: str
    tokens: List[TextToken]
    rect: NormalizedRect
    source: str = "Digital Text"
    is_header_footer: bool = False


@dataclass
class PiiDetection:
    page_index: int
    text: str
    label: str
    category: PiiCategory
    confidence: float
    source: str
    rect: NormalizedRect
    selected: bool = True
    checksum_verified: bool = False
    det_id: str = field(default_factory=lambda: uuid.uuid4().hex[:12])

    def masked_text(self) -> str:
        t = self.text.strip()
        if t.startswith("[") and t.endswith("]"):
            return t
        if len(t) <= 4:
            return "••••"
        return "•" * min(8, len(t) - 4) + t[-4:]


@dataclass(frozen=True)
class _PatternRule:
    rule_id: str
    label: str
    category: PiiCategory
    pattern: re.Pattern
    base_confidence: float
    validator: Optional[Callable[[str], bool]] = None
    invalid_penalty: float = 0.28
    reject_if_invalid: bool = False
    context_keywords: Tuple[str, ...] = ()
    capture_group: int = 0


@dataclass(frozen=True)
class _ContextRule:
    rule_id: str
    label: str
    category: PiiCategory
    pattern: re.Pattern
    confidence: float
    min_len: int = 2
    max_len: int = 110


_PATTERN_RULES: Tuple[_PatternRule, ...] = (
    # Tax & Indian ITR
    _PatternRule("gstin", "GSTIN", PiiCategory.TAX, re.compile(r"\b[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]\b"), 0.94, is_valid_gstin_checksum, 0.20),
    _PatternRule("tan", "TAN Number", PiiCategory.TAX, re.compile(r"(?i)(?:TAN\s*(?:No\.?|Number|:|-)?\s*)([A-Z]{4}[0-9]{5}[A-Z])\b"), 0.93, capture_group=1),
    _PatternRule("pan", "PAN Number", PiiCategory.GOVT_ID, re.compile(r"\b[A-Z]{5}[0-9]{4}[A-Z]\b"), 0.94, is_valid_pan_structure, 0.30),
    _PatternRule("itr_ack", "ITR Acknowledgement No.", PiiCategory.TAX, re.compile(r"\b[0-9]{15}\b"), 0.72, context_keywords=("ack", "acknowledgement", "acknowledgment", "itr", "return", "filing", "e-filing")),
    _PatternRule("din_tax", "DIN / Document ID No.", PiiCategory.TAX, re.compile(r"(?i)(?:DIN|Document Identification Number)\s*(?:No\.?|:|-)?\s*([A-Z0-9/\-]{8,28})"), 0.90, capture_group=1),
    _PatternRule("notice_ref", "Tax Notice / Ref No.", PiiCategory.TAX, re.compile(r"(?i)(?:Notice\s*(?:No\.?|Ref\.?|Number)|ITBA/[A-Z]+/[A-Z]+|CPC/\d+)\s*[:\-]?\s*([A-Z0-9/\-]{6,32})"), 0.86, capture_group=1),
    _PatternRule("challan_cin", "Tax Payment / Challan / BSR", PiiCategory.TAX, re.compile(r"(?i)(?:CIN|Challan\s*(?:No\.?|Number)|BSR\s*Code)\s*[:\-]?\s*([A-Z0-9\-]{6,24})"), 0.85, capture_group=1),
    _PatternRule("assessment_year", "Assessment Year", PiiCategory.TAX, re.compile(r"(?i)(?:A\.?Y\.?|Assessment\s+Year)\s*[:\-]?\s*([12][0-9]{3}\s*[-/]\s*(?:[0-9]{2}|[12][0-9]{3}))"), 0.76, capture_group=1),

    # Govt IDs
    _PatternRule("aadhaar", "Aadhaar Number", PiiCategory.GOVT_ID, re.compile(r"(?<![0-9])[2-9][0-9]{3}[\s\-]?[0-9]{4}[\s\-]?[0-9]{4}(?![0-9])"), 0.92, is_valid_aadhaar_verhoeff, 0.25),
    _PatternRule("aadhaar_masked", "Masked Aadhaar", PiiCategory.GOVT_ID, re.compile(r"(?i)(?:X{4}|\*{4})[\s\-](?:X{4}|\*{4})[\s\-][0-9]{4}\b"), 0.90),
    _PatternRule("passport_in", "Passport Number", PiiCategory.GOVT_ID, re.compile(r"(?i)(?:Passport\s*(?:No\.?|Number|:|-)?\s*)?\b([A-PR-WY][1-9][0-9]{6})\b"), 0.78, context_keywords=("passport", "republic of india", "place of issue", "date of expiry"), capture_group=1),
    _PatternRule("voter_id", "Voter ID / EPIC", PiiCategory.GOVT_ID, re.compile(r"\b[A-Z]{3}[0-9]{7}\b"), 0.85),
    _PatternRule("driving_license", "Driving Licence No.", PiiCategory.GOVT_ID, re.compile(r"\b[A-Z]{2}[\s\-]?[0-9]{2}[\s\-]?[12][0-9]{3}[0-9]{7}\b"), 0.88),
    _PatternRule("ration_card", "Ration Card No.", PiiCategory.GOVT_ID, re.compile(r"(?i)(?:Ration\s*Card\s*(?:No\.?|Number|:|-)?\s*)([A-Z0-9/\-]{8,20})"), 0.86, capture_group=1),
    _PatternRule("govt_emp_id", "Govt Employee ID", PiiCategory.GOVT_ID, re.compile(r"(?i)(?:PRAN|UAN|PPAN|GPF|CPF|ESI\s*No\.?|EPFO)\s*[:\-#]?\s*([A-Z0-9/\-]{6,18})"), 0.88, capture_group=1),

    # Financial
    _PatternRule("ifsc", "IFSC Code", PiiCategory.FINANCIAL, re.compile(r"\b[A-Z]{4}0[A-Z0-9]{6}\b"), 0.93, is_valid_ifsc_structure, reject_if_invalid=True),
    _PatternRule("card", "Credit / Debit Card No.", PiiCategory.FINANCIAL, re.compile(r"(?<![0-9])(?:[0-9]{4}[\s\-]?){3}[0-9]{1,7}(?![0-9])"), 0.95, is_valid_luhn, reject_if_invalid=True),
    _PatternRule("upi", "UPI ID", PiiCategory.FINANCIAL, re.compile(r"\b[a-zA-Z0-9._\-]{2,64}@[a-zA-Z]{2,20}\b"), 0.90, is_likely_upi_id, reject_if_invalid=True),
    _PatternRule("bank_account", "Bank Account Number", PiiCategory.FINANCIAL, re.compile(r"(?<![0-9])[0-9]{9,18}(?![0-9])"), 0.78, context_keywords=("a/c", "account", "acct", "bank", "savings", "current", "neft", "rtgs", "ifsc", "micr")),
    _PatternRule("txn_utr", "Transaction / UTR Ref", PiiCategory.FINANCIAL, re.compile(r"(?i)(?:UTR|TXN|Transaction\s*(?:ID|Ref|No\.?)|RRN|IMPS\s*Ref|NEFT\s*Ref)\s*[:\-#]?\s*([A-Z0-9]{8,24})"), 0.87, capture_group=1),
    _PatternRule("currency_income", "Income / Salary / Refund Amount", PiiCategory.FINANCIAL, re.compile(r"(?:Rs\.?|INR|₹)\s*[0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{2})?\b"), 0.68, context_keywords=("salary", "income", "gross", "net pay", "refund", "tax payable", "tds", "ctc", "earnings", "balance", "advance tax")),

    # Contact
    _PatternRule("email", "Email Address", PiiCategory.CONTACT, re.compile(r"\b[a-zA-Z0-9._%+\-]+@[a-zA-Z0-9.\-]+\.[a-zA-Z]{2,}\b"), 0.96),
    _PatternRule("mobile", "Mobile Number", PiiCategory.CONTACT, re.compile(r"(?<![0-9])(?:\+91[\s\-]?|0091[\s\-]?|91[\s\-])?[6-9][0-9]{4}[\s\-]?[0-9]{5}(?![0-9])"), 0.89),
    _PatternRule("whatsapp", "WhatsApp Number", PiiCategory.CONTACT, re.compile(r"(?i)(?:WhatsApp|WA)\s*(?:No\.?|Number|:|-)?\s*(\+?\d[\d\s\-]{8,14}\d)"), 0.91, capture_group=1),
    _PatternRule("landline", "Telephone Number", PiiCategory.CONTACT, re.compile(r"(?i)(?:Tel|Phone|Ph|Landline|Emergency\s*No\.?)\s*[:\-]?\s*([+]?[0-9][0-9\s\-()]{7,16}[0-9])"), 0.84, capture_group=1),
    _PatternRule("pin_code", "PIN Code", PiiCategory.CONTACT, re.compile(r"(?<![0-9])[1-8][0-9]{2}[\s]?[0-9]{3}(?![0-9])"), 0.72, is_valid_indian_pin, reject_if_invalid=True, context_keywords=("pin", "pincode", "postal", "zip", "address", "road", "nagar", "colony", "street", "city", "state", "district", "india")),

    # Personal
    _PatternRule("dob", "Date of Birth", PiiCategory.PERSONAL, re.compile(r"(?i)(?:DOB|D\.O\.B\.?|Date\s+of\s+Birth|Born)\s*[:\-]?\s*([0-3]?[0-9][\-/\.][0-1]?[0-9][\-/\.][12][0-9]{3}|[0-3]?[0-9]\s+[A-Za-z]{3,9}\s+[12][0-9]{3})"), 0.92, capture_group=1),
    _PatternRule("age", "Age", PiiCategory.PERSONAL, re.compile(r"(?i)\b(?:Age)\s*[:\-]?\s*([1-9][0-9]?|1[01][0-9])\s*(?:yrs?|years?)?\b"), 0.76, capture_group=1),
    _PatternRule("gender", "Gender", PiiCategory.PERSONAL, re.compile(r"(?i)\b(?:Gender|Sex)\s*[:\-]?\s*(Male|Female|Transgender|Other|M|F)\b"), 0.80, capture_group=1),

    # Employment
    _PatternRule("employee_id", "Employee ID / Code", PiiCategory.EMPLOYMENT, re.compile(r"(?i)(?:Emp(?:loyee)?\s*(?:ID|Code|No\.?|Number)|Staff\s*ID|Office\s*ID)\s*[:\-#]?\s*([A-Z0-9/\-]{3,18})"), 0.87, capture_group=1),

    # Other
    _PatternRule("confidential_ref", "Confidential Reference No.", PiiCategory.OTHER, re.compile(r"(?i)(?:Ref(?:erence)?\s*(?:No\.?|ID|Number)|Case\s*(?:No\.?|ID)|File\s*(?:No\.?|ID)|Token\s*No\.?)\s*[:\-#]?\s*([A-Z0-9/\-]{5,24})"), 0.68, capture_group=1),
)

_CONTEXT_RULES: Tuple[_ContextRule, ...] = (
    _ContextRule("father_name", "Father's Name", PiiCategory.PERSONAL, re.compile(r"(?i)(?:Father(?:'s|s)?\s+Name|S/O|D/O)\s*[:\-]?\s*([A-Za-z][A-Za-z .,'\-]{2,60})"), 0.88),
    _ContextRule("mother_name", "Mother's Name", PiiCategory.PERSONAL, re.compile(r"(?i)(?:Mother(?:'s|s)?\s+Name)\s*[:\-]?\s*([A-Za-z][A-Za-z .,'\-]{2,60})"), 0.88),
    _ContextRule("spouse_name", "Spouse Name", PiiCategory.PERSONAL, re.compile(r"(?i)(?:Spouse(?:'s|s)?\s+Name|Husband(?:'s|s)?\s+Name|Wife(?:'s|s)?\s+Name|W/O)\s*[:\-]?\s*([A-Za-z][A-Za-z .,'\-]{2,60})"), 0.88),
    _ContextRule("family_member", "Family Member / Nominee", PiiCategory.PERSONAL, re.compile(r"(?i)(?:Nominee(?:'s)?\s+Name|Guardian\s+Name|Family\s+Member)\s*[:\-]?\s*([A-Za-z][A-Za-z .,'\-]{2,60})"), 0.84),
    _ContextRule("taxpayer_name", "Taxpayer / Assessee Name", PiiCategory.TAX, re.compile(r"(?i)(?:Name\s+of\s+(?:the\s+)?(?:Assessee|Taxpayer|Deductee|Applicant)|Assessee\s+Name|Taxpayer\s+Name)\s*[:\-]?\s*([A-Za-z][A-Za-z .,'\-]{2,65})"), 0.90),
    _ContextRule("full_name", "Full Name", PiiCategory.PERSONAL, re.compile(r"(?i)(?:Full\s+Name|Employee\s+Name|Account\s+Holder(?:\s+Name)?|Holder\s+Name|Customer\s+Name|Client\s+Name|Cardholder\s+Name|(?<!Bank\s)(?<!Branch\s)(?<!Company\s)Name)\s*[:\-]\s*([A-Za-z][A-Za-z .,'\-]{2,55})"), 0.82),
    _ContextRule("initials", "Initials / Signatory", PiiCategory.PERSONAL, re.compile(r"(?i)(?:Initials|Authorised\s+Signatory|Authorized\s+Signatory|Signed\s+by)\s*[:\-]\s*([A-Za-z][A-Za-z .\-]{1,40})"), 0.78),
    _ContextRule("res_address", "Residential Address", PiiCategory.CONTACT, re.compile(r"(?i)(?:Residential\s+Address|Permanent\s+Address|Home\s+Address|Present\s+Address|Address\s+for\s+Communication|Mailing\s+Address|Address)\s*[:\-]\s*([^\n]{6,110})"), 0.85, min_len=6),
    _ContextRule("off_address", "Office Address", PiiCategory.CONTACT, re.compile(r"(?i)(?:Office\s+Address|Work\s+Address|Registered\s+Office|Business\s+Address)\s*[:\-]\s*([^\n]{6,110})"), 0.78, min_len=6),
    _ContextRule("emergency_contact", "Emergency Contact", PiiCategory.CONTACT, re.compile(r"(?i)(?:Emergency\s+Contact(?:\s+Person|\s+Name)?|Contact\s+Person)\s*[:\-]?\s*([^\n]{3,80})"), 0.85),
    _ContextRule("bank_branch", "Bank / Branch Detail", PiiCategory.FINANCIAL, re.compile(r"(?i)(?:Bank\s*(?:Name|&\s*Branch)?|Branch\s*(?:Name|Address)?)\s*[:\-]\s*([A-Za-z0-9][A-Za-z0-9 .,'&\-/]{3,70})"), 0.76, min_len=4),
    _ContextRule("salary_income", "Salary / Income Detail", PiiCategory.FINANCIAL, re.compile(r"(?i)(?:Gross\s+(?:Total\s+)?Income|Net\s+(?:Salary|Pay|Taxable\s+Income)|Total\s+Income|Annual\s+(?:Salary|Income)|Monthly\s+Salary|Basic\s+Salary|Refund\s+Due|Tax\s+Refund)\s*[:\-]\s*([^\n]{2,40})"), 0.82),
    _ContextRule("employer", "Employer Detail", PiiCategory.EMPLOYMENT, re.compile(r"(?i)(?:Employer(?:\s+Name)?|Organization|Organisation|Company\s+Name)\s*[:\-]\s*([A-Za-z0-9][A-Za-z0-9 .,'&\-]{2,65})"), 0.76),
    _ContextRule("designation", "Designation", PiiCategory.EMPLOYMENT, re.compile(r"(?i)(?:Designation|Job\s+Title|Position|Role)\s*[:\-]\s*([A-Za-z][A-Za-z .,&/\-]{2,45})"), 0.74),
    _ContextRule("department", "Department", PiiCategory.EMPLOYMENT, re.compile(r"(?i)(?:Department|Dept\.?|Division)\s*[:\-]\s*([A-Za-z0-9][A-Za-z0-9 .,&/\-]{2,45})"), 0.72),
    _ContextRule("service_record", "Service Record Ref", PiiCategory.EMPLOYMENT, re.compile(r"(?i)(?:Service\s+(?:Book|Record)\s*(?:No\.?|Ref\.?)?|Pension\s*(?:No\.?|ID))\s*[:\-]?\s*([A-Z0-9/\-]{4,24})"), 0.82),
    _ContextRule("tax_status", "Taxpayer Assessment Detail", PiiCategory.TAX, re.compile(r"(?i)(?:Ward/Circle|Jurisdiction|AO\s+Code|Form\s+Type|Filing\s+Section)\s*[:\-]\s*([^\n]{2,55})"), 0.74),
)

_STOP_WORDS = frozenset({"n/a", "na", "nil", "none", "not applicable", "yes", "no", "true", "false", "signature", "date", "place"})
_NEXT_LABEL_RE = re.compile(r"(?i)\s{2,}(?=(?:PAN|Aadhaar|DOB|Age|Gender|Sex|Mobile|Phone|Tel|Email|IFSC|Bank|Account|A/C|TAN|GSTIN|DIN|PIN|Address|Father|Mother|Spouse|Emp|ID|Date|Ack|Ref)\b)")
_GSTIN_SPAN_RE = re.compile(r"[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]")


class PiiDetectionEngine:
    """Offline PII scanner returning deduplicated detections with normalized boxes."""

    def detect_on_page(
        self,
        page_index: int,
        lines: Sequence[TextLineBlock],
        min_confidence: float = 0.55,
    ) -> List[PiiDetection]:
        if not lines:
            return []
        page_context = "\n".join(line.text for line in lines).lower()
        hits: List[PiiDetection] = []

        for line in lines:
            text = line.text
            if not text.strip():
                continue
            lower_line = text.lower()
            src = "Header / Footer" if line.is_header_footer else line.source

            for rule in _PATTERN_RULES:
                if rule.context_keywords:
                    has_line = any(k in lower_line for k in rule.context_keywords)
                    has_page = any(k in page_context for k in rule.context_keywords)
                    if not (has_line if rule.rule_id == "pin_code" else (has_line or has_page)):
                        continue
                for m in rule.pattern.finditer(text):
                    grp = rule.capture_group if rule.capture_group <= (m.lastindex or 0) else 0
                    start, end = m.span(grp)
                    value = m.group(grp).strip()
                    if not value:
                        continue
                    if rule.rule_id == "pan" and self._inside_gstin(text, start, end):
                        continue
                    if rule.rule_id == "aadhaar" and sum(c.isdigit() for c in value) != 12:
                        continue
                    if rule.rule_id == "mobile" and not (10 <= sum(c.isdigit() for c in value) <= 12):
                        continue

                    confidence = rule.base_confidence
                    verified = False
                    if rule.validator is not None:
                        if rule.validator(value):
                            verified = True
                            confidence = min(0.99, confidence + 0.05)
                        elif rule.reject_if_invalid:
                            continue
                        else:
                            confidence = max(0.25, confidence - rule.invalid_penalty)
                    if confidence < min_confidence:
                        continue

                    rect = self._map_span_to_rect(line, start, end)
                    if rect.is_valid():
                        hits.append(PiiDetection(
                            page_index=page_index,
                            text=value,
                            label=rule.label,
                            category=rule.category,
                            confidence=confidence,
                            source=src,
                            rect=rect.expand(0.004, 0.003),
                            selected=True,
                            checksum_verified=verified,
                        ))

            for ctx in _CONTEXT_RULES:
                for m in ctx.pattern.finditer(text):
                    raw_val = m.group(1)
                    if not raw_val:
                        continue
                    cleaned = raw_val.strip().strip(":-,;.")
                    clipped = _NEXT_LABEL_RE.split(cleaned, maxsplit=1)[0].strip().strip(",;:")
                    if not (ctx.min_len <= len(clipped) <= ctx.max_len):
                        continue
                    if not self._is_clean_value(clipped) or ctx.confidence < min_confidence:
                        continue
                    local_pos = m.group(0).find(clipped)
                    start = (m.start(0) + local_pos) if local_pos >= 0 else m.start(1)
                    end = start + len(clipped)
                    rect = self._map_span_to_rect(line, start, end)
                    if rect.is_valid():
                        hits.append(PiiDetection(
                            page_index=page_index,
                            text=clipped,
                            label=ctx.label,
                            category=ctx.category,
                            confidence=ctx.confidence,
                            source=src,
                            rect=rect.expand(0.004, 0.003),
                            selected=True,
                        ))

        return self.deduplicate(hits)

    def find_manual_term(
        self,
        term: str,
        page_lines: Dict[int, Sequence[TextLineBlock]],
    ) -> List[PiiDetection]:
        needle = term.strip()
        if len(needle) < 2:
            return []
        needle_low = needle.lower()
        results: List[PiiDetection] = []
        for page_index, lines in page_lines.items():
            for line in lines:
                hay = line.text.lower()
                idx = 0
                while idx < len(hay):
                    pos = hay.find(needle_low, idx)
                    if pos < 0:
                        break
                    end = pos + len(needle_low)
                    rect = self._map_span_to_rect(line, pos, end).expand(0.004, 0.003)
                    if rect.is_valid():
                        results.append(PiiDetection(
                            page_index=page_index,
                            text=line.text[pos:end],
                            label="Manual Term",
                            category=PiiCategory.OTHER,
                            confidence=1.0,
                            source="Manual Term",
                            rect=rect,
                            selected=True,
                        ))
                    idx = end
        return results

    @staticmethod
    def deduplicate(hits: Sequence[PiiDetection]) -> List[PiiDetection]:
        if len(hits) <= 1:
            return list(hits)
        ordered = sorted(
            hits,
            key=lambda h: (h.checksum_verified, h.confidence, len(h.text)),
            reverse=True,
        )
        kept: List[PiiDetection] = []
        for cand in ordered:
            dup = any(
                e.page_index == cand.page_index
                and e.rect.iou(cand.rect) >= 0.50
                and (
                    e.text.lower() == cand.text.lower()
                    or e.category == cand.category
                    or (cand.text.lower() in e.text.lower() and e.rect.iou(cand.rect) > 0.25)
                )
                for e in kept
            )
            if not dup:
                kept.append(cand)
        return sorted(kept, key=lambda h: (h.page_index, h.rect.top, h.rect.left))

    @staticmethod
    def _inside_gstin(text: str, start: int, end: int) -> bool:
        lo = max(0, start - 2)
        hi = min(len(text), end + 3)
        return (hi - lo >= 15) and bool(_GSTIN_SPAN_RE.search(text[lo:hi]))

    @staticmethod
    def _is_clean_value(value: str) -> bool:
        v = value.strip().strip(":-,;.")
        if len(v) < 2 or v.lower() in _STOP_WORDS:
            return False
        return not all(ch in "_.- " for ch in v)

    @staticmethod
    def _map_span_to_rect(line: TextLineBlock, start: int, end: int) -> NormalizedRect:
        if not line.tokens or not line.text:
            return line.rect
        matched: List[NormalizedRect] = []
        cursor = 0
        for tok in line.tokens:
            pos = line.text.find(tok.text, cursor)
            if pos >= 0:
                tok_end = pos + len(tok.text)
                if tok_end > start and pos < end:
                    matched.append(tok.rect)
                cursor = tok_end
        if matched:
            return NormalizedRect(
                left=min(r.left for r in matched),
                top=min(r.top for r in matched),
                right=max(r.right for r in matched),
                bottom=max(r.bottom for r in matched),
            ).clamped()
        total_len = max(1, len(line.text))
        fl = min(1.0, max(0.0, start / total_len))
        fr = min(1.0, max(fl + 0.01, end / total_len))
        w = line.rect.width
        return NormalizedRect(
            left=line.rect.left + w * fl,
            top=line.rect.top,
            right=line.rect.left + w * fr,
            bottom=line.rect.bottom,
        ).clamped()
