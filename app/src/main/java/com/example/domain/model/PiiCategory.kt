package com.example.domain.model

/**
 * Top-level PII categories covering personal identity, Indian government IDs,
 * financial data, contact details, employment records, tax/ITR details, and
 * visual/other confidential markers.
 */
enum class PiiCategory(
    val displayName: String,
    val shortName: String,
    val colorHex: Long
) {
    PERSONAL(
        displayName = "Personal Identity",
        shortName = "Personal",
        colorHex = 0xFFDC2626 // Crimson
    ),
    GOVT_ID(
        displayName = "Government IDs",
        shortName = "Govt ID",
        colorHex = 0xFF9333EA // Royal Violet
    ),
    FINANCIAL(
        displayName = "Financial Info",
        shortName = "Financial",
        colorHex = 0xFFD97706 // Amber
    ),
    CONTACT(
        displayName = "Contact Details",
        shortName = "Contact",
        colorHex = 0xFF2563EB // Sapphire Blue
    ),
    EMPLOYMENT(
        displayName = "Employment Info",
        shortName = "Employment",
        colorHex = 0xFF0D9488 // Deep Teal
    ),
    TAX(
        displayName = "Tax & ITR Details",
        shortName = "Tax / ITR",
        colorHex = 0xFFE11D48 // Rose Red
    ),
    OTHER(
        displayName = "Visual & Other",
        shortName = "Visual / Other",
        colorHex = 0xFF475569 // Slate
    )
}

/**
 * Detection source for transparency and post-redaction reporting.
 */
enum class DetectionSource(val label: String) {
    PDF_TEXT("Digital Text"),
    OCR("Offline OCR"),
    BARCODE_QR("QR / Barcode"),
    FACE_IMAGE("Face / Photo"),
    SIGNATURE_INK("Signature / Stamp"),
    HEADER_FOOTER("Header / Footer"),
    ANNOTATION("Annotation / Form"),
    MANUAL("Manual Region")
}
