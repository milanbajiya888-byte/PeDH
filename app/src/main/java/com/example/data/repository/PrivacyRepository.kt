package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.data.local.HistoryDao
import com.example.data.local.HistoryEntity
import com.example.data.local.SecureTempManager
import com.example.data.local.SettingsDataStore
import com.example.data.pdf.ImportResult
import com.example.data.pdf.OfflineOcrEngine
import com.example.data.pdf.PdfImportEngine
import com.example.data.pdf.PdfRedactionEngine
import com.example.data.pdf.RedactionVerifier
import com.example.data.pdf.SyntheticTestPdfGenerator
import com.example.data.pdf.TextExtractionEngine
import com.example.data.pii.PiiDetectionEngine
import com.example.domain.model.AppSettings
import com.example.domain.model.ImportedPdfInfo
import com.example.domain.model.PageAnalysisInfo
import com.example.domain.model.PiiCategory
import com.example.domain.model.PiiDetection
import com.example.domain.model.PrivacyError
import com.example.domain.model.ProcessingHistoryItem
import com.example.domain.model.ProcessingProgress
import com.example.domain.model.RedactionReport
import com.example.domain.model.TextLineBlock
import com.example.domain.model.VerificationStatus
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

data class AnalysisSession(
    val sourceFile: File,
    val info: ImportedPdfInfo,
    val detections: List<PiiDetection>,
    val pageLines: Map<Int, List<TextLineBlock>>,
    val pageReports: List<PageAnalysisInfo>,
    val warnings: List<String>
)

data class RedactionSession(
    val sanitizedFile: File,
    val report: RedactionReport
)

class PrivacyRepository(
    private val context: Context,
    private val tempManager: SecureTempManager,
    private val importEngine: PdfImportEngine,
    private val textExtractor: TextExtractionEngine,
    private val ocrEngine: OfflineOcrEngine,
    private val piiEngine: PiiDetectionEngine,
    private val redactionEngine: PdfRedactionEngine,
    private val verifier: RedactionVerifier,
    private val sampleGenerator: SyntheticTestPdfGenerator,
    private val historyDao: HistoryDao,
    val settingsStore: SettingsDataStore
) {

    val recentHistory: Flow<List<ProcessingHistoryItem>> = historyDao.observeRecent().map { entities ->
        entities.map { entity ->
            ProcessingHistoryItem(
                id = entity.id,
                fileName = entity.fileName,
                processedAtMillis = entity.processedAtMillis,
                pageCount = entity.pageCount,
                detectedCount = entity.detectedCount,
                redactedCount = entity.redactedCount,
                verificationStatus = runCatching {
                    VerificationStatus.valueOf(entity.verificationStatus)
                }.getOrDefault(VerificationStatus.WARNING),
                redactedCategories = entity.redactedCategoriesCsv
                    .split(",")
                    .mapNotNull { name ->
                        runCatching { PiiCategory.valueOf(name.trim()) }.getOrNull()
                    }
            )
        }
    }

    suspend fun importUri(uri: Uri, password: String? = null): ImportResult {
        return importEngine.importFromUri(uri, password)
    }

    suspend fun inspectExistingFile(file: File, displayName: String, password: String? = null): ImportResult {
        return importEngine.inspectPdfFile(file, displayName, password)
    }

    suspend fun generateSyntheticSample(): ImportResult = withContext(Dispatchers.IO) {
        try {
            val sampleFile = sampleGenerator.generateSamplePdf()
            importEngine.inspectPdfFile(
                file = sampleFile,
                displayName = "Synthetic_ITR_Sample.pdf",
                isSyntheticSample = true
            )
        } catch (e: Exception) {
            ImportResult.Failure(PrivacyError.ProcessingFailed("Could not generate sample PDF (${e.javaClass.simpleName})."))
        }
    }

    /**
     * Runs full offline analysis: digital text extraction, bundled ML Kit OCR (when a page
     * appears scanned or low-text), QR/barcode scanning, face/photo detection, signature ink
     * heuristics, and modular PII detection with deduplication.
     */
    suspend fun analyzeDocument(
        sourceFile: File,
        info: ImportedPdfInfo,
        settings: AppSettings,
        onProgress: (ProcessingProgress) -> Unit
    ): Result<AnalysisSession> = withContext(Dispatchers.IO) {
        val allDetections = mutableListOf<PiiDetection>()
        val pageLinesMap = mutableMapOf<Int, List<TextLineBlock>>()
        val pageReports = mutableListOf<PageAnalysisInfo>()
        val warnings = mutableListOf<String>()

        var doc: PDDocument? = null
        try {
            doc = PDDocument.load(sourceFile)
            val totalPages = doc.numberOfPages

            if (info.hasAttachments) {
                warnings += "${info.attachmentCount} embedded attachment(s) detected — all attachments will be stripped on redaction."
            }
            if (info.formFieldCount > 0) {
                warnings += "${info.formFieldCount} interactive form field(s) detected — form layer will be permanently flattened."
            }
            if (info.annotationCount > 0) {
                warnings += "${info.annotationCount} annotation(s)/comment(s) detected — all annotations will be removed."
            }

            for (pageIndex in 0 until totalPages) {
                onProgress(
                    ProcessingProgress(
                        stage = "Scanning Document",
                        detail = "Extracting text & inspecting page ${pageIndex + 1} of $totalPages",
                        currentPage = pageIndex + 1,
                        totalPages = totalPages,
                        detectionsSoFar = allDetections.size,
                        fraction = (pageIndex.toFloat() / totalPages.coerceAtLeast(1)) * 0.92f,
                        warnings = warnings.toList()
                    )
                )

                var digitalLines = emptyList<TextLineBlock>()
                var digitalChars = 0
                var extraAnnotHits = emptyList<PiiDetection>()
                var pageError: String? = null

                try {
                    val extraction = textExtractor.extractPage(doc, pageIndex)
                    digitalLines = extraction.lines
                    digitalChars = extraction.charCount
                    extraAnnotHits = extraction.extraDetections
                } catch (_: Exception) {
                    pageError = "Digital text extraction failed on page ${pageIndex + 1}; falling back to offline OCR."
                    warnings += pageError
                }

                // Render page bitmap for offline OCR/QR/face/signature inspection
                val needsOcr = digitalChars < 60 || pageError != null
                val wantsVision = settings.enableQrDetection || settings.enableFaceDetection || settings.enableSignatureDetection

                var ocrLines = emptyList<TextLineBlock>()
                var visualHits = emptyList<PiiDetection>()
                if (needsOcr || wantsVision) {
                    val scanDpi = if (needsOcr) 200 else 150
                    val bitmap = importEngine.renderPageBitmap(sourceFile, pageIndex, targetDpi = scanDpi, maxDimensionPx = 2200)
                    if (bitmap != null) {
                        try {
                            onProgress(
                                ProcessingProgress(
                                    stage = if (needsOcr) "Offline OCR & Vision" else "Visual PII Scan",
                                    detail = "Analyzing page ${pageIndex + 1} of $totalPages locally on device",
                                    currentPage = pageIndex + 1,
                                    totalPages = totalPages,
                                    detectionsSoFar = allDetections.size,
                                    fraction = ((pageIndex + 0.5f) / totalPages.coerceAtLeast(1)) * 0.92f,
                                    warnings = warnings.toList()
                                )
                            )
                            val vision = ocrEngine.analyzePageBitmap(
                                pageIndex = pageIndex,
                                bitmap = bitmap,
                                runOcr = needsOcr,
                                enableQr = settings.enableQrDetection,
                                enableFace = settings.enableFaceDetection,
                                enableSignature = settings.enableSignatureDetection
                            )
                            ocrLines = vision.ocrLines
                            visualHits = vision.visualDetections
                            warnings += vision.warnings
                        } finally {
                            bitmap.recycle()
                        }
                    } else {
                        val msg = "Page ${pageIndex + 1}: Could not render image for visual/OCR scan (low memory or unsupported page)."
                        warnings += msg
                        pageError = pageError ?: msg
                    }
                }

                val combinedLines = (digitalLines + ocrLines)
                pageLinesMap[pageIndex] = combinedLines

                val textHits = piiEngine.detectOnPage(pageIndex, combinedLines, settings.sensitivity)
                val merged = piiEngine.deduplicate(textHits + visualHits + extraAnnotHits)
                allDetections += merged

                pageReports += PageAnalysisInfo(
                    pageIndex = pageIndex,
                    usedOcr = needsOcr,
                    digitalCharCount = digitalChars,
                    ocrCharCount = ocrLines.sumOf { it.text.length },
                    visualRegionsCount = visualHits.size,
                    qualityWarning = if (needsOcr && ocrLines.isEmpty()) "Low readability scan" else null,
                    error = pageError
                )
            }

            onProgress(
                ProcessingProgress(
                    stage = "Analysis Complete",
                    detail = "Found ${allDetections.size} sensitive item(s) across ${info.pageCount} page(s)",
                    currentPage = info.pageCount,
                    totalPages = info.pageCount,
                    detectionsSoFar = allDetections.size,
                    fraction = 1f,
                    warnings = warnings.toList()
                )
            )

            Result.success(
                AnalysisSession(
                    sourceFile = sourceFile,
                    info = info,
                    detections = allDetections,
                    pageLines = pageLinesMap,
                    pageReports = pageReports,
                    warnings = warnings
                )
            )
        } catch (e: OutOfMemoryError) {
            Result.failure(Exception(PrivacyError.OutOfMemory().userMessage, e))
        } catch (e: Exception) {
            Result.failure(Exception("Document analysis failed (${e.javaClass.simpleName}).", e))
        } finally {
            runCatching { doc?.close() }
        }
    }

    fun searchManualTerm(
        term: String,
        pageLines: Map<Int, List<TextLineBlock>>
    ): List<PiiDetection> {
        return piiEngine.findManualTextMatches(term, pageLines)
    }

    suspend fun renderPreviewPage(pdfFile: File, pageIndex: Int): Bitmap? = withContext(Dispatchers.IO) {
        importEngine.renderPageBitmap(pdfFile, pageIndex, targetDpi = 135, maxDimensionPx = 1400)
    }

    suspend fun redactAndVerify(
        session: AnalysisSession,
        allDetections: List<PiiDetection>,
        settings: AppSettings,
        onProgress: (ProcessingProgress) -> Unit
    ): Result<RedactionSession> = withContext(Dispatchers.IO) {
        try {
            val selected = allDetections.filter { it.isSelected }
            val buildResult = redactionEngine.redactToNewPdf(
                sourcePdfFile = session.sourceFile,
                totalPages = session.info.pageCount,
                selectedDetections = selected,
                settings = settings,
                onProgress = onProgress
            )

            onProgress(
                ProcessingProgress(
                    stage = "Security Verification",
                    detail = "Reopening output PDF to verify zero leaked text, streams, or metadata",
                    currentPage = session.info.pageCount,
                    totalPages = session.info.pageCount,
                    detectionsSoFar = selected.size,
                    fraction = 0.92f
                )
            )

            val verification = verifier.verifySanitizedPdf(
                sanitizedFile = buildResult.outputFile,
                expectedPageCount = session.info.pageCount,
                redactedDetections = selected
            )

            val categoryCounts = selected.groupingBy { it.category }.eachCount()
            val baseName = session.info.displayName.removeSuffix(".pdf").removeSuffix(".PDF")
            val suggestedName = "${baseName}_REDACTED.pdf"

            val report = RedactionReport(
                originalFileName = session.info.displayName,
                suggestedOutputName = suggestedName,
                originalSizeBytes = session.info.fileSizeBytes,
                sanitizedSizeBytes = buildResult.outputFile.length(),
                totalPages = session.info.pageCount,
                totalDetected = allDetections.size,
                totalRedacted = selected.size,
                totalSkippedByUser = (allDetections.size - selected.size).coerceAtLeast(0),
                categoryCounts = categoryCounts,
                pageWarnings = (session.warnings + buildResult.warnings).distinct(),
                verification = verification
            )

            // Save strictly metadata-only history if enabled by user
            val latestSettings = settingsStore.settings.first()
            if (latestSettings.saveMetadataHistory) {
                historyDao.insert(
                    HistoryEntity(
                        fileName = if (session.info.isSyntheticSample) {
                            "Synthetic_ITR_Sample.pdf"
                        } else {
                            // Keep only safe base filename without directory path
                            session.info.displayName.take(64)
                        },
                        processedAtMillis = System.currentTimeMillis(),
                        pageCount = report.totalPages,
                        detectedCount = report.totalDetected,
                        redactedCount = report.totalRedacted,
                        verificationStatus = verification.overallStatus.name,
                        redactedCategoriesCsv = categoryCounts.keys.joinToString(",") { it.name }
                    )
                )
            }

            onProgress(
                ProcessingProgress(
                    stage = "Complete",
                    detail = "Verification finished: ${verification.overallStatus.name}",
                    currentPage = session.info.pageCount,
                    totalPages = session.info.pageCount,
                    detectionsSoFar = selected.size,
                    fraction = 1f
                )
            )

            Result.success(RedactionSession(buildResult.outputFile, report))
        } catch (e: OutOfMemoryError) {
            Result.failure(Exception(PrivacyError.OutOfMemory().userMessage, e))
        } catch (e: Exception) {
            Result.failure(Exception("Redaction failed (${e.javaClass.simpleName}). Original file was left untouched.", e))
        }
    }

    /**
     * Streams the sanitized PDF to the user-chosen SAF destination URI.
     */
    suspend fun exportToUri(sanitizedFile: File, targetUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val out = context.contentResolver.openOutputStream(targetUri, "wt")
                ?: return@withContext Result.failure(Exception("Could not open destination file for writing."))
            out.use { outStream ->
                FileInputStream(sanitizedFile).use { inStream ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (inStream.read(buffer).also { read = it } != -1) {
                        outStream.write(buffer, 0, read)
                    }
                    outStream.flush()
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception("Failed to save sanitized PDF (${e.javaClass.simpleName}).", e))
        }
    }

    fun secureDeleteFile(file: File?) {
        tempManager.secureDelete(file)
    }

    fun wipeAllTempFiles() {
        tempManager.wipeAllTempFiles()
    }

    fun tempUsageBytes(): Long = tempManager.tempUsageBytes()

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        historyDao.clearAll()
    }

    fun closeResources() {
        ocrEngine.close()
    }
}
