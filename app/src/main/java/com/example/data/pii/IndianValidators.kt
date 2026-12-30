package com.example.data.pii

/**
 * Offline mathematical checksum and structural validators for Indian & global identifiers.
 * Used to elevate confidence scores and eliminate false positives.
 */
object IndianValidators {

    // Verhoeff algorithm tables (used by UIDAI Aadhaar numbers)
    private val verhoeffD = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9),
        intArrayOf(1, 2, 3, 4, 0, 6, 7, 8, 9, 5),
        intArrayOf(2, 3, 4, 0, 1, 7, 8, 9, 5, 6),
        intArrayOf(3, 4, 0, 1, 2, 8, 9, 5, 6, 7),
        intArrayOf(4, 0, 1, 2, 3, 9, 5, 6, 7, 8),
        intArrayOf(5, 9, 8, 7, 6, 0, 4, 3, 2, 1),
        intArrayOf(6, 5, 9, 8, 7, 1, 0, 4, 3, 2),
        intArrayOf(7, 6, 5, 9, 8, 2, 1, 0, 4, 3),
        intArrayOf(8, 7, 6, 5, 9, 3, 2, 1, 0, 4),
        intArrayOf(9, 8, 7, 6, 5, 4, 3, 2, 1, 0)
    )

    private val verhoeffP = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9),
        intArrayOf(1, 5, 7, 6, 2, 8, 3, 0, 9, 4),
        intArrayOf(5, 8, 0, 3, 7, 9, 6, 1, 4, 2),
        intArrayOf(8, 9, 1, 6, 0, 4, 3, 5, 2, 7),
        intArrayOf(9, 4, 5, 3, 1, 2, 6, 8, 7, 0),
        intArrayOf(4, 2, 8, 6, 5, 7, 3, 9, 0, 1),
        intArrayOf(2, 7, 9, 3, 8, 0, 6, 4, 1, 5),
        intArrayOf(7, 0, 4, 6, 9, 1, 3, 2, 5, 8)
    )

    private val validPanEntityChars = setOf('P', 'C', 'H', 'F', 'A', 'T', 'B', 'L', 'J', 'G')
    private const val GSTIN_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"

    /**
     * Validates a 12-digit Aadhaar number using the Verhoeff checksum algorithm.
     */
    fun isValidAadhaarVerhoeff(raw: String): Boolean {
        val digits = raw.filter { it.isDigit() }
        if (digits.length != 12) return false
        if (digits[0] == '0' || digits[0] == '1') return false
        var c = 0
        val reversed = digits.reversed()
        for (i in reversed.indices) {
            val digit = reversed[i] - '0'
            c = verhoeffD[c][verhoeffP[i % 8][digit]]
        }
        return c == 0
    }

    /**
     * Validates a 10-character Indian PAN format including 4th-character entity code.
     */
    fun isValidPanStructure(raw: String): Boolean {
        val pan = raw.trim().uppercase()
        if (pan.length != 10) return false
        if (!pan.matches(Regex("^[A-Z]{5}[0-9]{4}[A-Z]$"))) return false
        return pan[3] in validPanEntityChars
    }

    /**
     * Validates a 15-character Indian GSTIN using state code + embedded PAN + mod-36 check digit.
     */
    fun isValidGstinChecksum(raw: String): Boolean {
        val gstin = raw.trim().uppercase()
        if (gstin.length != 15) return false
        if (!gstin.matches(Regex("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$"))) return false
        val stateCode = gstin.substring(0, 2).toIntOrNull() ?: return false
        if (stateCode !in 1..38) return false

        var sum = 0
        for (i in 0 until 14) {
            val codePoint = GSTIN_CHARS.indexOf(gstin[i])
            if (codePoint < 0) return false
            val factor = if (i % 2 == 0) 1 else 2
            val product = codePoint * factor
            sum += (product / 36) + (product % 36)
        }
        val checkCodePoint = (36 - (sum % 36)) % 36
        return GSTIN_CHARS[checkCodePoint] == gstin[14]
    }

    /**
     * Validates Credit / Debit card numbers using the Luhn checksum algorithm.
     */
    fun isValidLuhn(raw: String): Boolean {
        val digits = raw.filter { it.isDigit() }
        if (digits.length !in 13..19) return false
        // Reject trivially uniform strings like 0000000000000000
        if (digits.toSet().size == 1) return false
        var sum = 0
        var alternate = false
        for (i in digits.length - 1 downTo 0) {
            var n = digits[i] - '0'
            if (alternate) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alternate = !alternate
        }
        return sum % 10 == 0
    }

    /**
     * Checks IFSC code structure (4 letters + '0' + 6 alphanumeric).
     */
    fun isValidIfscStructure(raw: String): Boolean {
        val ifsc = raw.trim().uppercase()
        return ifsc.matches(Regex("^[A-Z]{4}0[A-Z0-9]{6}$"))
    }

    /**
     * Checks Indian PIN code (6 digits, starts 1..8).
     */
    fun isValidIndianPinCode(raw: String): Boolean {
        val pin = raw.filter { it.isDigit() }
        return pin.length == 6 && pin[0] in '1'..'8'
    }

    /**
     * Checks basic UPI VPA validity and filters common email domains so emails aren't misclassified as UPI.
     */
    fun isLikelyUpiId(raw: String): Boolean {
        val vpa = raw.trim().lowercase()
        val at = vpa.indexOf('@')
        if (at <= 1 || at >= vpa.length - 2) return false
        val handle = vpa.substring(at + 1)
        if (handle.contains('.')) return false // Email domains contain dots
        val knownHandles = setOf(
            "upi", "ybl", "ibl", "axl", "okaxis", "okhdfcbank", "okicici", "oksbi",
            "paytm", "pthdfc", "ptsbi", "ptaxis", "pticici", "apl", "rapl", "icici",
            "hdfcbank", "sbi", "axisbank", "kotak", "barodampay", "mahb", "cnrb",
            "fbl", "federal", "indus", "pnb", "unionbank", "boi", "jio", "freecharge",
            "airtel", "pingpay", "jupiteraxis", "naviaxis", "sliceaxis", "postbank"
        )
        return handle in knownHandles
    }
}
