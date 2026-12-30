package com.example.data.pii

import com.example.domain.model.PiiCategory

/**
 * Structured regex rule definition for automatic PII extraction.
 */
data class PatternRule(
    val id: String,
    val label: String,
    val category: PiiCategory,
    val regex: Regex,
    val baseConfidence: Float,
    val validator: ((String) -> Boolean)? = null,
    val invalidPenalty: Float = 0.28f,
    val rejectIfInvalid: Boolean = false,
    val requireContextKeywords: List<String> = emptyList(),
    val captureGroup: Int = 0
)

/**
 * Comprehensive structured detection patterns covering Indian government IDs,
 * tax/ITR identifiers, financial instruments, contact details, employment IDs,
 * and personal identity dates/fields.
 */
object PiiPatterns {

    val rules: List<PatternRule> = listOf(
        // ---------------- TAX & INDIAN ITR IDENTIFIERS ----------------
        PatternRule(
            id = "gstin",
            label = "GSTIN",
            category = PiiCategory.TAX,
            regex = Regex("\\b[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]\\b"),
            baseConfidence = 0.94f,
            validator = IndianValidators::isValidGstinChecksum,
            invalidPenalty = 0.20f
        ),
        PatternRule(
            id = "tan",
            label = "TAN Number",
            category = PiiCategory.TAX,
            regex = Regex("(?i)(?:TAN\\s*(?:No\\.?|Number|:|-)?\\s*)([A-Z]{4}[0-9]{5}[A-Z])\\b"),
            baseConfidence = 0.93f,
            captureGroup = 1
        ),
        PatternRule(
            id = "pan_tax",
            label = "PAN Number",
            category = PiiCategory.GOVT_ID,
            regex = Regex("\\b[A-Z]{5}[0-9]{4}[A-Z]\\b"),
            baseConfidence = 0.94f,
            validator = IndianValidators::isValidPanStructure,
            invalidPenalty = 0.30f
        ),
        PatternRule(
            id = "itr_ack",
            label = "ITR Acknowledgement No.",
            category = PiiCategory.TAX,
            regex = Regex("\\b[0-9]{15}\\b"),
            baseConfidence = 0.72f,
            requireContextKeywords = listOf("ack", "acknowledgement", "acknowledgment", "itr", "return", "filing", "token", "e-filing")
        ),
        PatternRule(
            id = "din_tax",
            label = "DIN / Document ID No.",
            category = PiiCategory.TAX,
            regex = Regex("(?i)(?:DIN|Document Identification Number)\\s*(?:No\\.?|:|-)?\\s*([A-Z0-9/\\-]{8,28})"),
            baseConfidence = 0.90f,
            captureGroup = 1
        ),
        PatternRule(
            id = "notice_ref",
            label = "Tax Notice / Ref No.",
            category = PiiCategory.TAX,
            regex = Regex("(?i)(?:Notice\\s*(?:No\\.?|Ref\\.?|Number)|ITBA/[A-Z]+/[A-Z]+|CPC/\\d+)\\s*[:\\-]?\\s*([A-Z0-9/\\-]{6,32})"),
            baseConfidence = 0.86f,
            captureGroup = 1
        ),
        PatternRule(
            id = "challan_cin",
            label = "Tax Payment / Challan / BSR",
            category = PiiCategory.TAX,
            regex = Regex("(?i)(?:CIN|Challan\\s*(?:No\\.?|Number)|BSR\\s*Code)\\s*[:\\-]?\\s*([A-Z0-9\\-]{6,24})"),
            baseConfidence = 0.85f,
            captureGroup = 1
        ),
        PatternRule(
            id = "assessment_year",
            label = "Assessment Year Detail",
            category = PiiCategory.TAX,
            regex = Regex("(?i)(?:A\\.?Y\\.?|Assessment\\s+Year)\\s*[:\\-]?\\s*([12][0-9]{3}\\s*[-/]\\s*(?:[0-9]{2}|[12][0-9]{3}))"),
            baseConfidence = 0.76f,
            captureGroup = 1
        ),

        // ---------------- GOVERNMENT IDENTIFIERS ----------------
        PatternRule(
            id = "aadhaar",
            label = "Aadhaar Number",
            category = PiiCategory.GOVT_ID,
            regex = Regex("(?<![0-9])[2-9][0-9]{3}[\\s\\-]?[0-9]{4}[\\s\\-]?[0-9]{4}(?![0-9])"),
            baseConfidence = 0.92f,
            validator = IndianValidators::isValidAadhaarVerhoeff,
            invalidPenalty = 0.25f
        ),
        PatternRule(
            id = "aadhaar_masked",
            label = "Masked Aadhaar",
            category = PiiCategory.GOVT_ID,
            regex = Regex("(?i)(?:X{4}|\\*{4})[\\s\\-](?:X{4}|\\*{4})[\\s\\-][0-9]{4}\\b"),
            baseConfidence = 0.90f
        ),
        PatternRule(
            id = "passport_in",
            label = "Passport Number",
            category = PiiCategory.GOVT_ID,
            regex = Regex("(?i)(?:Passport\\s*(?:No\\.?|Number|:|-)?\\s*)?\\b([A-PR-WYa-pr-wy][1-9][0-9]{6})\\b"),
            baseConfidence = 0.78f,
            requireContextKeywords = listOf("passport", "republic of india", "place of issue", "date of expiry"),
            captureGroup = 1
        ),
        PatternRule(
            id = "voter_id_epic",
            label = "Voter ID / EPIC",
            category = PiiCategory.GOVT_ID,
            regex = Regex("\\b[A-Z]{3}[0-9]{7}\\b"),
            baseConfidence = 0.85f
        ),
        PatternRule(
            id = "driving_license",
            label = "Driving Licence No.",
            category = PiiCategory.GOVT_ID,
            regex = Regex("\\b[A-Z]{2}[\\s\\-]?[0-9]{2}[\\s\\-]?[12][0-9]{3}[0-9]{7}\\b"),
            baseConfidence = 0.88f
        ),
        PatternRule(
            id = "ration_card",
            label = "Ration Card Number",
            category = PiiCategory.GOVT_ID,
            regex = Regex("(?i)(?:Ration\\s*Card\\s*(?:No\\.?|Number|:|-)?\\s*)([A-Z0-9/\\-]{8,20})"),
            baseConfidence = 0.86f,
            captureGroup = 1
        ),
        PatternRule(
            id = "govt_emp_id",
            label = "Govt Employee ID",
            category = PiiCategory.GOVT_ID,
            regex = Regex("(?i)(?:PRAN|UAN|PPAN|GPF|CPF|ESI\\s*No\\.?|EPFO)\\s*[:\\-#]?\\s*([A-Z0-9/\\-]{6,18})"),
            baseConfidence = 0.88f,
            captureGroup = 1
        ),

        // ---------------- FINANCIAL INFORMATION ----------------
        PatternRule(
            id = "ifsc",
            label = "IFSC Code",
            category = PiiCategory.FINANCIAL,
            regex = Regex("\\b[A-Z]{4}0[A-Z0-9]{6}\\b"),
            baseConfidence = 0.93f,
            validator = IndianValidators::isValidIfscStructure,
            rejectIfInvalid = true
        ),
        PatternRule(
            id = "card_number",
            label = "Credit / Debit Card No.",
            category = PiiCategory.FINANCIAL,
            regex = Regex("(?<![0-9])(?:[0-9]{4}[\\s\\-]?){3}[0-9]{1,7}(?![0-9])"),
            baseConfidence = 0.95f,
            validator = IndianValidators::isValidLuhn,
            rejectIfInvalid = true
        ),
        PatternRule(
            id = "upi_id",
            label = "UPI ID",
            category = PiiCategory.FINANCIAL,
            regex = Regex("\\b[a-zA-Z0-9._\\-]{2,64}@[a-zA-Z]{2,20}\\b"),
            baseConfidence = 0.90f,
            validator = IndianValidators::isLikelyUpiId,
            rejectIfInvalid = true
        ),
        PatternRule(
            id = "bank_account",
            label = "Bank Account Number",
            category = PiiCategory.FINANCIAL,
            regex = Regex("(?<![0-9])[0-9]{9,18}(?![0-9])"),
            baseConfidence = 0.78f,
            requireContextKeywords = listOf("a/c", "account", "acct", "bank", "savings", "current", "neft", "rtgs", "ifsc", "iban", "micr")
        ),
        PatternRule(
            id = "txn_utr",
            label = "Transaction / UTR Ref",
            category = PiiCategory.FINANCIAL,
            regex = Regex("(?i)(?:UTR|TXN|Transaction\\s*(?:ID|Ref|No\\.?)|RRN|IMPS\\s*Ref|NEFT\\s*Ref)\\s*[:\\-#]?\\s*([A-Z0-9]{8,24})"),
            baseConfidence = 0.87f,
            captureGroup = 1
        ),
        PatternRule(
            id = "currency_income",
            label = "Income / Salary / Refund Amount",
            category = PiiCategory.FINANCIAL,
            regex = Regex("(?:Rs\\.?|INR|₹)\\s*[0-9]{1,3}(?:,[0-9]{2,3})*(?:\\.[0-9]{2})?\\b"),
            baseConfidence = 0.68f,
            requireContextKeywords = listOf("salary", "income", "gross", "net pay", "refund", "tax payable", "tds", "ctc", "earnings", "balance", "amount paid", "advance tax")
        ),

        // ---------------- CONTACT DETAILS ----------------
        PatternRule(
            id = "email",
            label = "Email Address",
            category = PiiCategory.CONTACT,
            regex = Regex("\\b[a-zA-Z0-9._%+\\-]+@[a-zA-Z0-9.\\-]+\\.[a-zA-Z]{2,}\\b"),
            baseConfidence = 0.96f
        ),
        PatternRule(
            id = "indian_mobile",
            label = "Mobile Number",
            category = PiiCategory.CONTACT,
            regex = Regex("(?<![0-9])(?:\\+91[\\s\\-]?|0091[\\s\\-]?|91[\\s\\-])?[6-9][0-9]{4}[\\s\\-]?[0-9]{5}(?![0-9])"),
            baseConfidence = 0.89f
        ),
        PatternRule(
            id = "whatsapp_mobile",
            label = "WhatsApp Number",
            category = PiiCategory.CONTACT,
            regex = Regex("(?i)(?:WhatsApp|WA)\\s*(?:No\\.?|Number|:|-)?\\s*(\\+?\\d[\\d\\s\\-]{8,14}\\d)"),
            baseConfidence = 0.91f,
            captureGroup = 1
        ),
        PatternRule(
            id = "landline_phone",
            label = "Telephone Number",
            category = PiiCategory.CONTACT,
            regex = Regex("(?i)(?:Tel|Phone|Ph|Landline|Emergency\\s*No\\.?)\\s*[:\\-]?\\s*([+]?[0-9][0-9\\s\\-()]{7,16}[0-9])"),
            baseConfidence = 0.84f,
            captureGroup = 1
        ),
        PatternRule(
            id = "pin_code",
            label = "PIN Code",
            category = PiiCategory.CONTACT,
            regex = Regex("(?<![0-9])[1-8][0-9]{2}[\\s]?[0-9]{3}(?![0-9])"),
            baseConfidence = 0.72f,
            validator = IndianValidators::isValidIndianPinCode,
            rejectIfInvalid = true,
            requireContextKeywords = listOf("pin", "pincode", "postal", "zip", "address", "road", "nagar", "colony", "street", "city", "state", "district", "india", "po ", "p.o.")
        ),

        // ---------------- PERSONAL IDENTITY ----------------
        PatternRule(
            id = "dob",
            label = "Date of Birth",
            category = PiiCategory.PERSONAL,
            regex = Regex("(?i)(?:DOB|D\\.O\\.B\\.?|Date\\s+of\\s+Birth|Born)\\s*[:\\-]?\\s*([0-3]?[0-9][\\-/\\.][0-1]?[0-9][\\-/\\.][12][0-9]{3}|[0-3]?[0-9]\\s+[A-Za-z]{3,9}\\s+[12][0-9]{3})"),
            baseConfidence = 0.92f,
            captureGroup = 1
        ),
        PatternRule(
            id = "age",
            label = "Age",
            category = PiiCategory.PERSONAL,
            regex = Regex("(?i)\\b(?:Age)\\s*[:\\-]?\\s*([1-9][0-9]?|1[01][0-9])\\s*(?:yrs?|years?)?\\b"),
            baseConfidence = 0.76f,
            captureGroup = 1
        ),
        PatternRule(
            id = "gender",
            label = "Gender",
            category = PiiCategory.PERSONAL,
            regex = Regex("(?i)\\b(?:Gender|Sex)\\s*[:\\-]?\\s*(Male|Female|Transgender|Other|M|F)\\b"),
            baseConfidence = 0.80f,
            captureGroup = 1
        ),

        // ---------------- EMPLOYMENT & PROFESSIONAL ----------------
        PatternRule(
            id = "employee_id",
            label = "Employee ID / Code",
            category = PiiCategory.EMPLOYMENT,
            regex = Regex("(?i)(?:Emp(?:loyee)?\\s*(?:ID|Code|No\\.?|Number)|Staff\\s*ID|Office\\s*ID)\\s*[:\\-#]?\\s*([A-Z0-9/\\-]{3,18})"),
            baseConfidence = 0.87f,
            captureGroup = 1
        ),

        // ---------------- CONFIDENTIAL REFERENCE ----------------
        PatternRule(
            id = "confidential_ref",
            label = "Confidential Reference No.",
            category = PiiCategory.OTHER,
            regex = Regex("(?i)(?:Ref(?:erence)?\\s*(?:No\\.?|ID|Number)|Case\\s*(?:No\\.?|ID)|File\\s*(?:No\\.?|ID)|Token\\s*No\\.?)\\s*[:\\-#]?\\s*([A-Z0-9/\\-]{5,24})"),
            baseConfidence = 0.68f,
            captureGroup = 1
        )
    )
}
