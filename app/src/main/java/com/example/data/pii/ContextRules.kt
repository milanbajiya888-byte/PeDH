package com.example.data.pii

import com.example.domain.model.PiiCategory

/**
 * Context-aware label extractor for unstructured fields whose values have no fixed regex
 * (e.g., Full Name, Father's Name, Mother's Name, Spouse Name, Address, Employer,
 * Designation, Department, Emergency Contact, Taxpayer Name, Bank Branch, Salary/Income).
 */
data class ContextRule(
    val id: String,
    val label: String,
    val category: PiiCategory,
    val pattern: Regex,
    val confidence: Float,
    val minValueLength: Int = 2,
    val maxValueLength: Int = 110
)

object ContextRules {

    val rules: List<ContextRule> = listOf(
        // Personal & Family names
        ContextRule(
            id = "father_name",
            label = "Father's Name",
            category = PiiCategory.PERSONAL,
            pattern = Regex("(?i)(?:Father(?:'s|s)?\\s+Name|S/O|D/O)\\s*[:\\-]?\\s*([A-Za-z][A-Za-z .,'\\-]{2,60})"),
            confidence = 0.88f
        ),
        ContextRule(
            id = "mother_name",
            label = "Mother's Name",
            category = PiiCategory.PERSONAL,
            pattern = Regex("(?i)(?:Mother(?:'s|s)?\\s+Name)\\s*[:\\-]?\\s*([A-Za-z][A-Za-z .,'\\-]{2,60})"),
            confidence = 0.88f
        ),
        ContextRule(
            id = "spouse_name",
            label = "Spouse Name",
            category = PiiCategory.PERSONAL,
            pattern = Regex("(?i)(?:Spouse(?:'s|s)?\\s+Name|Husband(?:'s|s)?\\s+Name|Wife(?:'s|s)?\\s+Name|W/O)\\s*[:\\-]?\\s*([A-Za-z][A-Za-z .,'\\-]{2,60})"),
            confidence = 0.88f
        ),
        ContextRule(
            id = "family_member",
            label = "Family Member / Nominee",
            category = PiiCategory.PERSONAL,
            pattern = Regex("(?i)(?:Nominee(?:'s)?\\s+Name|Guardian\\s+Name|Family\\s+Member)\\s*[:\\-]?\\s*([A-Za-z][A-Za-z .,'\\-]{2,60})"),
            confidence = 0.84f
        ),
        ContextRule(
            id = "taxpayer_name",
            label = "Taxpayer / Assessee Name",
            category = PiiCategory.TAX,
            pattern = Regex("(?i)(?:Name\\s+of\\s+(?:the\\s+)?(?:Assessee|Taxpayer|Deductee|Applicant)|Assessee\\s+Name|Taxpayer\\s+Name)\\s*[:\\-]?\\s*([A-Za-z][A-Za-z .,'\\-]{2,65})"),
            confidence = 0.90f
        ),
        ContextRule(
            id = "full_name",
            label = "Full Name",
            category = PiiCategory.PERSONAL,
            pattern = Regex("(?i)(?:Full\\s+Name|Employee\\s+Name|Account\\s+Holder(?:\\s+Name)?|Holder\\s+Name|Customer\\s+Name|Client\\s+Name|Cardholder\\s+Name|(?<!Bank\\s)(?<!Branch\\s)(?<!Company\\s)Name)\\s*[:\\-]\\s*([A-Za-z][A-Za-z .,'\\-]{2,55})"),
            confidence = 0.82f
        ),
        ContextRule(
            id = "initials",
            label = "Initials / Signatory",
            category = PiiCategory.PERSONAL,
            pattern = Regex("(?i)(?:Initials|Authorised\\s+Signatory|Authorized\\s+Signatory|Signed\\s+by)\\s*[:\\-]\\s*([A-Za-z][A-Za-z .\\-]{1,40})"),
            confidence = 0.78f
        ),

        // Contact & Address
        ContextRule(
            id = "residential_address",
            label = "Residential Address",
            category = PiiCategory.CONTACT,
            pattern = Regex("(?i)(?:Residential\\s+Address|Permanent\\s+Address|Home\\s+Address|Present\\s+Address|Address\\s+for\\s+Communication|Mailing\\s+Address|Address)\\s*[:\\-]\\s*([^\\n]{6,110})"),
            confidence = 0.85f,
            minValueLength = 6
        ),
        ContextRule(
            id = "office_address",
            label = "Office Address",
            category = PiiCategory.CONTACT,
            pattern = Regex("(?i)(?:Office\\s+Address|Work\\s+Address|Registered\\s+Office|Business\\s+Address)\\s*[:\\-]\\s*([^\\n]{6,110})"),
            confidence = 0.78f,
            minValueLength = 6
        ),
        ContextRule(
            id = "emergency_contact",
            label = "Emergency Contact",
            category = PiiCategory.CONTACT,
            pattern = Regex("(?i)(?:Emergency\\s+Contact(?:\\s+Person|\\s+Name)?|Contact\\s+Person)\\s*[:\\-]?\\s*([^\\n]{3,80})"),
            confidence = 0.85f
        ),

        // Financial context
        ContextRule(
            id = "bank_branch",
            label = "Bank / Branch Detail",
            category = PiiCategory.FINANCIAL,
            pattern = Regex("(?i)(?:Bank\\s*(?:Name|&\\s*Branch)?|Branch\\s*(?:Name|Address)?)\\s*[:\\-]\\s*([A-Za-z0-9][A-Za-z0-9 .,'&\\-/]{3,70})"),
            confidence = 0.76f,
            minValueLength = 4
        ),
        ContextRule(
            id = "salary_income",
            label = "Salary / Income Detail",
            category = PiiCategory.FINANCIAL,
            pattern = Regex("(?i)(?:Gross\\s+(?:Total\\s+)?Income|Net\\s+(?:Salary|Pay|Taxable\\s+Income)|Total\\s+Income|Annual\\s+(?:Salary|Income)|Monthly\\s+Salary|Basic\\s+Salary|Refund\\s+Due|Tax\\s+Refund)\\s*[:\\-]\\s*([^\\n]{2,40})"),
            confidence = 0.82f
        ),

        // Employment & Professional
        ContextRule(
            id = "employer_name",
            label = "Employer Detail",
            category = PiiCategory.EMPLOYMENT,
            pattern = Regex("(?i)(?:Employer(?:\\s+Name)?|Organization|Organisation|Company\\s+Name)\\s*[:\\-]\\s*([A-Za-z0-9][A-Za-z0-9 .,'&\\-]{2,65})"),
            confidence = 0.76f
        ),
        ContextRule(
            id = "designation",
            label = "Designation",
            category = PiiCategory.EMPLOYMENT,
            pattern = Regex("(?i)(?:Designation|Job\\s+Title|Position|Role)\\s*[:\\-]\\s*([A-Za-z][A-Za-z .,&/\\-]{2,45})"),
            confidence = 0.74f
        ),
        ContextRule(
            id = "department",
            label = "Department",
            category = PiiCategory.EMPLOYMENT,
            pattern = Regex("(?i)(?:Department|Dept\\.?|Division)\\s*[:\\-]\\s*([A-Za-z0-9][A-Za-z0-9 .,&/\\-]{2,45})"),
            confidence = 0.72f
        ),
        ContextRule(
            id = "service_record",
            label = "Service Record Ref",
            category = PiiCategory.EMPLOYMENT,
            pattern = Regex("(?i)(?:Service\\s+(?:Book|Record)\\s*(?:No\\.?|Ref\\.?)?|Pension\\s*(?:No\\.?|ID))\\s*[:\\-]?\\s*([A-Z0-9/\\-]{4,24})"),
            confidence = 0.82f
        ),

        // Tax Assessment context
        ContextRule(
            id = "tax_status",
            label = "Taxpayer Assessment Detail",
            category = PiiCategory.TAX,
            pattern = Regex("(?i)(?:Ward/Circle|Jurisdiction|AO\\s+Code|Form\\s+Type|Filing\\s+Section)\\s*[:\\-]\\s*([^\\n]{2,55})"),
            confidence = 0.74f
        )
    )

    private val stopWords = setOf(
        "n/a", "na", "nil", "none", "not applicable", "yes", "no", "true", "false", "signature", "date", "place"
    )

    fun isCleanValue(raw: String): Boolean {
        val trimmed = raw.trim().trim(':', '-', ',', ';', '.')
        if (trimmed.length < 2) return false
        if (trimmed.lowercase() in stopWords) return false
        // Skip blank underscore form lines like "________"
        if (trimmed.all { it == '_' || it == '.' || it == '-' || it == ' ' }) return false
        return true
    }
}
