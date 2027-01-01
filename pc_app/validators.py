"""
Offline mathematical checksum and structural validators for Indian & global PII.
Zero external dependencies, zero network access, zero logging of input values.
"""
from __future__ import annotations

import re

_VERHOEFF_D = (
    (0, 1, 2, 3, 4, 5, 6, 7, 8, 9),
    (1, 2, 3, 4, 0, 6, 7, 8, 9, 5),
    (2, 3, 4, 0, 1, 7, 8, 9, 5, 6),
    (3, 4, 0, 1, 2, 8, 9, 5, 6, 7),
    (4, 0, 1, 2, 3, 9, 5, 6, 7, 8),
    (5, 9, 8, 7, 6, 0, 4, 3, 2, 1),
    (6, 5, 9, 8, 7, 1, 0, 4, 3, 2),
    (7, 6, 5, 9, 8, 2, 1, 0, 4, 3),
    (8, 7, 6, 5, 9, 3, 2, 1, 0, 4),
    (9, 8, 7, 6, 5, 4, 3, 2, 1, 0),
)

_VERHOEFF_P = (
    (0, 1, 2, 3, 4, 5, 6, 7, 8, 9),
    (1, 5, 7, 6, 2, 8, 3, 0, 9, 4),
    (5, 8, 0, 3, 7, 9, 6, 1, 4, 2),
    (8, 9, 1, 6, 0, 4, 3, 5, 2, 7),
    (9, 4, 5, 3, 1, 2, 6, 8, 7, 0),
    (4, 2, 8, 6, 5, 7, 3, 9, 0, 1),
    (2, 7, 9, 3, 8, 0, 6, 4, 1, 5),
    (7, 0, 4, 6, 9, 1, 3, 2, 5, 8),
)

_VALID_PAN_ENTITY_CHARS = frozenset("PCHATFBLJG")
_GSTIN_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"

_KNOWN_UPI_HANDLES = frozenset({
    "upi", "ybl", "ibl", "axl", "okaxis", "okhdfcbank", "okicici", "oksbi",
    "paytm", "pthdfc", "ptsbi", "ptaxis", "pticici", "apl", "rapl", "icici",
    "hdfcbank", "sbi", "axisbank", "kotak", "barodampay", "mahb", "cnrb",
    "fbl", "federal", "indus", "pnb", "unionbank", "boi", "jio", "freecharge",
    "airtel", "pingpay", "jupiteraxis", "naviaxis", "sliceaxis", "postbank",
})


def is_valid_aadhaar_verhoeff(raw: str) -> bool:
    """Validate 12-digit Aadhaar number using the UIDAI Verhoeff checksum."""
    digits = "".join(ch for ch in raw if ch.isdigit())
    if len(digits) != 12 or digits[0] in ("0", "1"):
        return False
    c = 0
    for idx, ch in enumerate(reversed(digits)):
        c = _VERHOEFF_D[c][_VERHOEFF_P[idx % 8][ord(ch) - 48]]
    return c == 0


def is_valid_pan_structure(raw: str) -> bool:
    """Validate 10-character Indian PAN format including 4th-char entity code."""
    pan = raw.strip().upper()
    if not re.fullmatch(r"[A-Z]{5}[0-9]{4}[A-Z]", pan):
        return False
    return pan[3] in _VALID_PAN_ENTITY_CHARS


def is_valid_gstin_checksum(raw: str) -> bool:
    """Validate 15-character Indian GSTIN using state code & mod-36 check digit."""
    gstin = raw.strip().upper()
    if not re.fullmatch(r"[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]", gstin):
        return False
    state_code = int(gstin[:2])
    if not (1 <= state_code <= 38):
        return False
    total = 0
    for idx in range(14):
        cp = _GSTIN_CHARS.find(gstin[idx])
        if cp < 0:
            return False
        product = cp * (1 if idx % 2 == 0 else 2)
        total += (product // 36) + (product % 36)
    check_cp = (36 - (total % 36)) % 36
    return _GSTIN_CHARS[check_cp] == gstin[14]


def is_valid_luhn(raw: str) -> bool:
    """Validate credit/debit card numbers using the Luhn checksum."""
    digits = "".join(ch for ch in raw if ch.isdigit())
    if not (13 <= len(digits) <= 19) or len(set(digits)) == 1:
        return False
    total = 0
    alternate = False
    for ch in reversed(digits):
        n = ord(ch) - 48
        if alternate:
            n *= 2
            if n > 9:
                n -= 9
        total += n
        alternate = not alternate
    return total % 10 == 0


def is_valid_ifsc_structure(raw: str) -> bool:
    """Validate Indian IFSC code structure (4 letters + '0' + 6 alphanumeric)."""
    return bool(re.fullmatch(r"[A-Z]{4}0[A-Z0-9]{6}", raw.strip().upper()))


def is_valid_indian_pin(raw: str) -> bool:
    """Validate 6-digit Indian PIN code (first digit 1..8)."""
    digits = "".join(ch for ch in raw if ch.isdigit())
    return len(digits) == 6 and digits[0] in "12345678"


def is_likely_upi_id(raw: str) -> bool:
    """Validate UPI VPA format while excluding regular email domains."""
    vpa = raw.strip().lower()
    if "@" not in vpa:
        return False
    local, handle = vpa.split("@", 1)
    if len(local) < 2 or "." in handle:
        return False
    return handle in _KNOWN_UPI_HANDLES
