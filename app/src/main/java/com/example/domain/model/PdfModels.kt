package com.example.domain.model

/**
 * Metadata of an imported PDF document before/during processing.
 */
data class ImportedPdfInfo(
    val displayName: String,
    val fileSizeBytes: Long,
    val pageCount: Int,
    val isEncrypted: Boolean,
    val isSyntheticSample: Boolean = false,
    val hasAttachments: Boolean = false,
    val attachmentCount: Int = 0,
    val annotationCount: Int = 0,
    val formFieldCount: Int = 0,
    val metadataKeys: List<String> = emptyList(),
    val hasXmpMetadata: Boolean = false
)

/**
 * Positioned text token extracted either from a PDF content stream or offline OCR.
 */
data class TextToken(
    val text: String,
    val rect: NormalizedRect,
    val source: DetectionSource
)

/**
 * Positioned text line with tokens for both regex and context-aware label matching.
 */
data class TextLineBlock(
    val text: String,
    val tokens: List<TextToken>,
    val rect: NormalizedRect,
    val source: DetectionSource,
    val isHeaderOrFooter: Boolean = false
)

/**
 * Result of analyzing a single PDF page. Failures are recorded explicitly and never swallowed.
 */
data class PageAnalysisInfo(
    val pageIndex: Int,
    val usedOcr: Boolean,
    val digitalCharCount: Int,
    val ocrCharCount: Int,
    val visualRegionsCount: Int,
    val qualityWarning: String? = null,
    val error: String? = null
)

/**
 * Live progress emitted during import, OCR/detection, redaction, and verification.
 */
data class ProcessingProgress(
    val stage: String,
    val detail: String,
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val detectionsSoFar: Int = 0,
    val fraction: Float = 0f,
    val warnings: List<String> = emptyList()
)

enum class VerificationStatus {
    VERIFIED,
    WARNING,
    FAILED
}

data class VerificationCheck(
    val title: String,
    val description: String,
    val status: VerificationStatus,
    val detail: String
)

data class VerificationReport(
    val overallStatus: VerificationStatus,
    val checks: List<VerificationCheck>,
    val extractedCharsAfterRedaction: Int,
    val leakedStringsCount: Int,
    val unverifiedItems: List<String>,
    val remainingMetadataKeys: List<String>,
    val remainingAttachments: Int,
    val remainingAnnotations: Int,
    val remainingFormFields: Int
)

data class RedactionReport(
    val originalFileName: String,
    val suggestedOutputName: String,
    val originalSizeBytes: Long,
    val sanitizedSizeBytes: Long,
    val totalPages: Int,
    val totalDetected: Int,
    val totalRedacted: Int,
    val totalSkippedByUser: Int,
    val categoryCounts: Map<PiiCategory, Int>,
    val pageWarnings: List<String>,
    val verification: VerificationReport
)

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class RedactionColorMode(val label: String, val argb: Int) {
    PURE_BLACK("Pure Black", 0xFF000000.toInt()),
    DARK_SLATE("Dark Slate", 0xFF0F172A.toInt())
}

enum class DetectionSensitivity(val label: String, val minConfidence: Float) {
    STANDARD("Balanced", 0.55f),
    STRICT("Maximum Privacy", 0.35f)
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val renderDpi: Int = 200,
    val redactionColor: RedactionColorMode = RedactionColorMode.PURE_BLACK,
    val sensitivity: DetectionSensitivity = DetectionSensitivity.STANDARD,
    val enableFaceDetection: Boolean = true,
    val enableQrDetection: Boolean = true,
    val enableSignatureDetection: Boolean = true,
    val saveMetadataHistory: Boolean = true,
    val maskTextInReview: Boolean = false
)

/**
 * Typed domain errors so the UI renders actionable offline recovery steps.
 */
sealed class PrivacyError(val userTitle: String, val userMessage: String) {
    data class PasswordProtected(val message: String = "This PDF is password-protected.") :
        PrivacyError("Password Required", message)

    data class WrongPassword(val message: String = "The password did not unlock this PDF. Please try again.") :
        PrivacyError("Incorrect Password", message)

    data class CorruptedFile(val message: String = "This file could not be read as a valid PDF.") :
        PrivacyError("Corrupted or Unsupported PDF", message)

    data class InsufficientStorage(val message: String = "Not enough free storage on device to process this PDF safely.") :
        PrivacyError("Low Storage Space", message)

    data class OutOfMemory(val message: String = "This PDF page is too large for available memory. Lower Redaction Quality DPI in Settings and retry.") :
        PrivacyError("Memory Limit Reached", message)

    data class ProcessingFailed(val message: String) :
        PrivacyError("Processing Error", message)
}

/**
 * Safe metadata-only processing history entry. Contains zero document text or PII.
 */
data class ProcessingHistoryItem(
    val id: Long,
    val fileName: String,
    val processedAtMillis: Long,
    val pageCount: Int,
    val detectedCount: Int,
    val redactedCount: Int,
    val verificationStatus: VerificationStatus,
    val redactedCategories: List<PiiCategory>
)
